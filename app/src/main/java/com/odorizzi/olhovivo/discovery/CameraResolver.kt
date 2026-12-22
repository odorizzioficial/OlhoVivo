package com.odorizzi.olhovivo.discovery

import android.net.Uri
import com.odorizzi.olhovivo.data.Brand
import com.odorizzi.olhovivo.data.Camera
import com.odorizzi.olhovivo.data.StreamOption
import com.odorizzi.olhovivo.onvif.OnvifAuthException
import com.odorizzi.olhovivo.onvif.OnvifClient
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext

/** O que a pessoa preencheu no formulário. */
data class CameraInput(
    val id: String? = null,
    val name: String,
    val brand: Brand,
    val host: String,
    val rtspPort: Int = 554,
    val onvifPort: Int = 0,
    val channel: Int = 1,
    val username: String,
    val password: String,
    val customUrl: String = "",
    val serial: String = "",
    val lenses: Int = 0
)

sealed interface ResolveResult {
    data class Ok(val camera: Camera, val note: String) : ResolveResult
    data class Fail(val message: String) : ResolveResult
}

/**
 * Descobre o endereço de vídeo certo para uma câmera: primeiro pergunta por
 * ONVIF (funciona em quase todas e já informa o fluxo principal, o leve e o
 * PTZ); se não der, usa o endereço RTSP padrão do fabricante.
 */
object CameraResolver {

    suspend fun resolve(input: CameraInput): ResolveResult = withContext(Dispatchers.IO) {
        val host = cleanHost(input.host)
        val name = input.name.trim()

        if (input.brand == Brand.RTSP) return@withContext resolveCustom(input, name)
        if (host.isBlank()) return@withContext ResolveResult.Fail("Informe o IP da câmera.")

        var authError = false
        val ports = (listOf(input.onvifPort).filter { it > 0 } + input.brand.onvifPorts).distinct()
        for (port in ports) {
            if (!NetworkDiscovery.isOpen(host, port, 700)) continue
            try {
                val client = OnvifClient(host, port, input.username, input.password)
                client.connect()
                val profiles = client.profiles()
                val video = profiles.filter { it.playable }.ifEmpty { profiles }
                if (video.isEmpty()) continue
                // Principal = maior resolução. Leve = o próximo perfil de vídeo da
                // câmera (o "substream"), e não o menor de todos, que às vezes é
                // um terceiro fluxo especial que trava.
                val main = video.maxBy { it.width * it.height }
                val sub = video.filter { it.token != main.token && it.width * it.height < main.width * main.height }
                    .maxByOrNull { it.width * it.height }
                val mainUri = client.streamUri(main.token)
                val subUri = sub?.let { runCatching { client.streamUri(it.token) }.getOrNull() }.orEmpty()
                val streams = video.sortedByDescending { it.width * it.height }.take(4).mapNotNull { p ->
                    val uri = when (p.token) {
                        main.token -> mainUri
                        sub?.token -> subUri.ifBlank { null }
                        else -> runCatching { client.streamUri(p.token) }.getOrNull()
                    } ?: return@mapNotNull null
                    StreamOption(Camera.stripCredentials(uri), p.width, p.height)
                }.distinctBy { it.url }
                val info = client.deviceInfo()
                val ptzProfile = profiles.firstOrNull { it.hasPtz }
                val brand = if (input.brand == Brand.ONVIF) {
                    NetworkDiscovery.guessBrand("${info.manufacturer} ${info.model}", port)
                } else input.brand
                val label = name.ifBlank { listOf(info.manufacturer, info.model).filter { it.isNotBlank() }.joinToString(" ").ifBlank { "Câmera $host" } }
                val camera = Camera(
                    id = input.id ?: java.util.UUID.randomUUID().toString(),
                    name = label,
                    brand = brand,
                    host = host,
                    rtspPort = input.rtspPort,
                    onvifPort = port,
                    channel = input.channel,
                    username = input.username,
                    password = input.password,
                    mainUrl = Camera.stripCredentials(mainUri),
                    subUrl = Camera.stripCredentials(subUri),
                    source = "ONVIF",
                    ptzUrl = if (ptzProfile != null) client.ptzUrl else "",
                    profileToken = ptzProfile?.token.orEmpty(),
                    serial = input.serial.ifBlank { info.serial },
                    lenses = input.lenses,
                    streams = streams
                )
                val res = if (main.height > 0) " (${main.width}x${main.height})" else ""
                return@withContext ResolveResult.Ok(camera, "Encontrada por ONVIF na porta $port$res")
            } catch (e: CancellationException) {
                throw e
            } catch (e: OnvifAuthException) {
                authError = true
            } catch (_: Exception) {
                // tenta a próxima porta / o endereço padrão
            }
        }

        val urls = templates(input.brand, host, input.rtspPort, input.channel, input.username, input.password)
            ?: return@withContext ResolveResult.Fail(
                if (authError) "Usuário ou senha incorretos."
                else "A câmera não respondeu por ONVIF. Escolha a marca (Intelbras, ICSee, Yoosee…) ou use uma URL RTSP personalizada."
            )
        if (!NetworkDiscovery.isOpen(host, input.rtspPort, 1_500)) {
            return@withContext ResolveResult.Fail(
                "Nada respondeu em $host:${input.rtspPort}. Confira o IP e se o celular está no mesmo Wi-Fi da câmera."
            )
        }
        ResolveResult.Ok(
            Camera(
                id = input.id ?: java.util.UUID.randomUUID().toString(),
                name = name.ifBlank { "Câmera $host" },
                brand = input.brand,
                host = host,
                rtspPort = input.rtspPort,
                onvifPort = input.onvifPort,
                channel = input.channel,
                username = input.username,
                password = input.password,
                mainUrl = urls.first,
                subUrl = urls.second,
                source = "RTSP padrão",
                serial = input.serial,
                lenses = input.lenses
            ),
            if (authError) "ONVIF recusou a senha; usando o endereço RTSP padrão da marca."
            else "Usando o endereço RTSP padrão da marca."
        )
    }

    /**
     * Atualiza a lista de qualidades de uma câmera já salva (por ONVIF), sem
     * mexer no resto. Devolve null se a câmera não respondeu.
     */
    suspend fun refreshStreams(camera: Camera): Camera? = withContext(Dispatchers.IO) {
        if (camera.brand == Brand.RTSP) return@withContext null
        val ports = (listOf(camera.onvifPort).filter { it > 0 } + camera.brand.onvifPorts).distinct()
        for (port in ports) {
            if (!NetworkDiscovery.isOpen(camera.host, port, 700)) continue
            try {
                val client = OnvifClient(camera.host, port, camera.username, camera.password)
                client.connect()
                val profiles = client.profiles().filter { it.playable }
                if (profiles.isEmpty()) continue
                val streams = profiles.sortedByDescending { it.width * it.height }.take(4).mapNotNull { p ->
                    runCatching { StreamOption(Camera.stripCredentials(client.streamUri(p.token)), p.width, p.height) }.getOrNull()
                }.distinctBy { it.url }
                if (streams.isEmpty()) continue
                val ptzProfile = profiles.firstOrNull { it.hasPtz }
                return@withContext camera.copy(
                    streams = streams,
                    mainUrl = streams.first().url,
                    subUrl = streams.getOrNull(1)?.url ?: camera.subUrl,
                    onvifPort = port,
                    ptzUrl = if (ptzProfile != null && client.ptzUrl.isNotBlank()) client.ptzUrl else camera.ptzUrl,
                    profileToken = ptzProfile?.token ?: camera.profileToken
                )
            } catch (e: CancellationException) {
                throw e
            } catch (_: Exception) {
            }
        }
        null
    }

    private fun resolveCustom(input: CameraInput, name: String): ResolveResult {
        val url = input.customUrl.trim()
        if (!url.startsWith("rtsp://", ignoreCase = true) && !url.startsWith("rtsps://", ignoreCase = true)) {
            return ResolveResult.Fail("A URL precisa começar com rtsp://")
        }
        val parsed = Uri.parse(url)
        // Se a URL já trouxe usuário:senha, eles viram os campos da câmera.
        val info = parsed.userInfo.orEmpty()
        val user = input.username.ifBlank { info.substringBefore(':', "") }
        val pass = input.password.ifBlank { if (info.contains(':')) info.substringAfter(':') else "" }
        val host = parsed.host.orEmpty()
        return ResolveResult.Ok(
            Camera(
                id = input.id ?: java.util.UUID.randomUUID().toString(),
                name = name.ifBlank { "Câmera $host" },
                brand = Brand.RTSP,
                host = host,
                rtspPort = if (parsed.port > 0) parsed.port else 554,
                username = user,
                password = pass,
                mainUrl = Camera.stripCredentials(url),
                source = "URL manual",
                serial = input.serial,
                lenses = input.lenses
            ),
            "URL RTSP personalizada"
        )
    }

    /** Endereços RTSP padrão de cada fabricante: principal e leve (substream). */
    fun templates(brand: Brand, host: String, port: Int, ch: Int, user: String, pass: String): Pair<String, String>? {
        val base = "rtsp://$host:$port"
        return when (brand) {
            Brand.INTELBRAS ->
                "$base/cam/realmonitor?channel=$ch&subtype=0" to "$base/cam/realmonitor?channel=$ch&subtype=1"
            Brand.ICSEE, Brand.XMEYE ->
                "$base/user=$user&password=$pass&channel=$ch&stream=0.sdp?real_stream" to
                    "$base/user=$user&password=$pass&channel=$ch&stream=1.sdp?real_stream"
            Brand.YOOSEE -> "$base/onvif1" to "$base/onvif2"
            Brand.HIKVISION -> "$base/Streaming/Channels/${ch}01" to "$base/Streaming/Channels/${ch}02"
            Brand.TAPO -> "$base/stream1" to "$base/stream2"
            Brand.ONVIF, Brand.RTSP -> null
        }
    }

    fun cleanHost(raw: String): String = raw.trim()
        .removePrefix("http://").removePrefix("https://").removePrefix("rtsp://")
        .substringBefore('/').substringBefore(':')
}
