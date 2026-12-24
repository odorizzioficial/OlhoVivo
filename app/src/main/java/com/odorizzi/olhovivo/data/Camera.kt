package com.odorizzi.olhovivo.data

import android.net.Uri
import org.json.JSONArray
import org.json.JSONObject
import java.util.UUID

/**
 * Marca / protocolo da câmera. Cada uma tem a porta ONVIF mais comum e o
 * endereço RTSP padrão do fabricante, usado quando o ONVIF não responde.
 */
enum class Brand(
    val label: String,
    val protocolLabel: String,
    val onvifPorts: List<Int>,
    val defaultUser: String
) {
    ONVIF("ONVIF Universal (Automático)", "ONVIF", listOf(80, 8899, 5000, 2020, 8080, 8000), "admin"),
    INTELBRAS("Intelbras (iM / Mibo / VIP)", "Intelbras", listOf(80, 8080), "admin"),
    ICSEE("ICSee (NETIP)", "ICSee", listOf(8899, 80), "admin"),
    XMEYE("Xmeye (NETIP)", "Xmeye", listOf(8899, 80), "admin"),
    YOOSEE("Yoosee (RTSP)", "Yoosee", listOf(5000, 80), "admin"),
    HIKVISION("Hikvision / EZVIZ", "Hikvision", listOf(80, 8000), "admin"),
    TAPO("TP-Link Tapo", "Tapo", listOf(2020), ""),
    RTSP("URL RTSP personalizada", "RTSP", emptyList(), "");

    /** Rótulo curto para os filtros. */
    val chip: String get() = protocolLabel

    companion object {
        fun from(name: String?): Brand = entries.firstOrNull { it.name == name } ?: ONVIF
    }
}

/** Um fluxo de vídeo da câmera (perfil ONVIF), do maior para o menor. */
data class StreamOption(val url: String, val width: Int = 0, val height: Int = 0) {
    /** UHD, FHD, HD ou SD (câmeras de duas lentes contam a largura de uma lente). */
    val label: String get() = qualityLabel(width, height)

    fun toJson(): JSONObject = JSONObject().put("url", url).put("w", width).put("h", height)

    companion object {
        fun fromJson(o: JSONObject) = StreamOption(o.optString("url"), o.optInt("w"), o.optInt("h"))

        fun qualityLabel(w: Int, h: Int): String {
            if (w <= 0 || h <= 0) return ""
            // Pelo total de pixels: câmeras de 2 lentes empilham as imagens
            // (ex.: 2560×2880 = 2 × 4 MP = "4K" na caixa).
            val px = w.toLong() * h
            return when {
                px >= 7_000_000 -> "4K"
                px >= 3_000_000 -> "2K"
                px >= 1_900_000 -> "FHD"
                px >= 800_000 -> "HD"
                else -> "SD"
            }
        }
    }
}

data class Camera(
    val id: String = UUID.randomUUID().toString(),
    val name: String,
    val brand: Brand,
    val host: String,
    val rtspPort: Int = 554,
    /** 0 = descobrir sozinho. */
    val onvifPort: Int = 0,
    val channel: Int = 1,
    val username: String = "",
    val password: String = "",
    /** Endereços já resolvidos, sem usuário/senha embutidos. */
    val mainUrl: String = "",
    val subUrl: String = "",
    /** Como a URL foi descoberta: "ONVIF", "RTSP padrão" ou "URL manual". */
    val source: String = "",
    val ptzUrl: String = "",
    val profileToken: String = "",
    val serial: String = "",
    /** Senha de acesso pela nuvem (câmeras novas do ICSee). Lida em casa, usada na rua. */
    val cloudToken: String = "",
    /** Volume do alto-falante que o app já gravou nesta câmera (-1 = nunca). */
    val speakerApplied: Int = -1,
    /** 0 = descobrir pela imagem, 1 = uma lente, 2 = duas lentes (imagens empilhadas). */
    val lenses: Int = 0,
    /** Todos os fluxos que a câmera oferece (para escolher UHD / FHD / SD). */
    val streams: List<StreamOption> = emptyList(),
    /** Inverte os botões do PTZ (para câmeras montadas de outro jeito). */
    val ptzInvertX: Boolean = false,
    val ptzInvertY: Boolean = false,
    /** Porta do protocolo nativo (ICSee/Xmeye) na rede de casa. */
    val netipPort: Int = 34567,
    /**
     * Acesso fora de casa (dados móveis): endereço público ou DDNS da casa e
     * as portas liberadas no roteador. Vazio = só na rede local (ou por VPN).
     */
    val remoteHost: String = "",
    val remoteNetipPort: Int = 34567,
    val remoteRtspPort: Int = 554,
    /** true = portas abertas pelo app (UPnP): o IP público é atualizado sozinho em casa. */
    val remoteAuto: Boolean = false,
    /** Posições salvas do PTZ (números de preset na câmera). */
    val presets: List<Int> = emptyList(),
    /** Velocidade do PTZ, 1 (devagar) a 8 (rápido). Padrão: metade. */
    val ptzSpeed: Int = 4,
    /** true = os botões + e − usam o zoom óptico da câmera; false = zoom digital na imagem. */
    val opticalZoom: Boolean = false,
    val updatedAt: Long = System.currentTimeMillis()
) {
    val hasPtz: Boolean get() = ptzUrl.isNotBlank() && profileToken.isNotBlank()

    /**
     * Qualidades para o seletor da tela da câmera, da maior para a menor, já
     * com nome (UHD/FHD/HD/SD). Sem a lista de perfis, usa principal e leve.
     */
    fun qualities(): List<Pair<String, StreamOption>> {
        val list = streams.filter { it.url.isNotBlank() }.distinctBy { it.url }
            .sortedByDescending { it.width * it.height }
            .ifEmpty {
                listOfNotNull(
                    StreamOption(mainUrl).takeIf { mainUrl.isNotBlank() },
                    StreamOption(subUrl).takeIf { subUrl.isNotBlank() && subUrl != mainUrl }
                )
            }
        val used = mutableSetOf<String>()
        return list.mapIndexed { i, s ->
            var name = s.label.ifBlank { if (i == 0) "HD" else "SD" }
            if (name in used) name = if (i == list.lastIndex) "SD" else "$name ${i + 1}"
            used += name
            name to s
        }
    }

    /** A mesma câmera com outro IP (troca o IP também nos endereços de vídeo e PTZ). */
    fun withHost(newHost: String): Camera {
        fun fix(u: String) = if (u.isBlank()) u else u.replace("//$host:", "//$newHost:").replace("//$host/", "//$newHost/")
        return copy(
            host = newHost,
            mainUrl = fix(mainUrl),
            subUrl = fix(subUrl),
            ptzUrl = fix(ptzUrl),
            streams = streams.map { it.copy(url = fix(it.url)) }
        )
    }

    /** Tem endereço para fora de casa configurado. */
    val hasRemote: Boolean get() = remoteHost.isNotBlank()

    /** Esta cópia já aponta para o endereço de fora de casa. */
    val isRemoteView: Boolean get() = hasRemote && host == remoteHost

    /**
     * A mesma câmera vista de fora de casa: troca o IP pelo endereço público
     * e as portas pelas liberadas no roteador. Só para conectar; não salve.
     */
    fun remoteView(): Camera {
        if (!hasRemote || isRemoteView) return this
        return copy(
            host = remoteHost,
            netipPort = remoteNetipPort,
            rtspPort = remoteRtspPort,
            mainUrl = toRemoteUrl(mainUrl),
            subUrl = toRemoteUrl(subUrl),
            streams = streams.map { it.copy(url = toRemoteUrl(it.url)) }
        )
    }

    /** Esta cópia conecta pela nuvem P2P (número de série), não por IP. */
    val isCloudView: Boolean get() = host.startsWith(CLOUD_PREFIX)

    /** A mesma câmera vista pela nuvem P2P. Só para conectar; não salve. */
    fun cloudView(): Camera = if (isCloudView) this else copy(host = CLOUD_PREFIX + serial)

    /** rtsp://IP-local:554/x → rtsp://endereço-externo:porta-externa/x */
    fun toRemoteUrl(u: String): String {
        if (!hasRemote || u.isBlank()) return u
        val schemeEnd = u.indexOf("://")
        if (schemeEnd < 0) return u
        val rest = u.substring(schemeEnd + 3)
        val slash = rest.indexOf('/').let { if (it < 0) rest.length else it }
        val authority = rest.substring(0, slash)
        val at = authority.lastIndexOf('@')
        val cred = if (at >= 0) authority.substring(0, at + 1) else ""
        val hostPort = if (at >= 0) authority.substring(at + 1) else authority
        if (hostPort.substringBefore(':') != host) return u
        return u.substring(0, schemeEnd + 3) + cred + "$remoteHost:$remoteRtspPort" + rest.substring(slash)
    }

    /** URL de um fluxo da lista, com usuário e senha. */
    fun playUrlOf(option: StreamOption): String {
        val base = option.url.trim()
        if (base.isBlank()) return ""
        if (base.contains("user=", ignoreCase = true) || username.isBlank()) return base
        return withCredentials(base, username, password)
    }

    /** Linha de detalhe do cartão: "192.168.1.45 • Intelbras ONVIF". */
    val detail: String
        get() = buildString {
            append(host)
            append(" • ")
            append(brand.protocolLabel)
            if (source == "ONVIF" && brand != Brand.ONVIF) append(" ONVIF")
            if (source == "RTSP padrão" && brand != Brand.RTSP) append(" RTSP")
        }

    /**
     * Endereço para tocar, com usuário e senha no formato que cada fabricante
     * aceita. [sub] = segundo fluxo (mais leve) quando existir.
     */
    fun playUrl(sub: Boolean): String {
        val base = (if (sub) subUrl.ifBlank { mainUrl } else mainUrl).trim()
        if (base.isBlank()) return ""
        // Xmeye/ICSee já levam usuário e senha dentro do caminho.
        if (base.contains("user=", ignoreCase = true) || username.isBlank()) return base
        return withCredentials(base, username, password)
    }

    fun toJson(): JSONObject = JSONObject().apply {
        put("id", id)
        put("name", name)
        put("brand", brand.name)
        put("host", host)
        put("rtspPort", rtspPort)
        put("onvifPort", onvifPort)
        put("channel", channel)
        put("username", username)
        put("password", password)
        put("mainUrl", mainUrl)
        put("subUrl", subUrl)
        put("source", source)
        put("ptzUrl", ptzUrl)
        put("profileToken", profileToken)
        put("serial", serial)
        put("cloudToken", cloudToken)
        put("speakerApplied", speakerApplied)
        put("lenses", lenses)
        put("ptzInvertX", ptzInvertX)
        put("ptzInvertY", ptzInvertY)
        put("netipPort", netipPort)
        put("remoteHost", remoteHost)
        put("remoteNetipPort", remoteNetipPort)
        put("remoteRtspPort", remoteRtspPort)
        put("remoteAuto", remoteAuto)
        put("presets", JSONArray().apply { presets.forEach { put(it) } })
        put("ptzSpeed", ptzSpeed)
        put("opticalZoom", opticalZoom)
        put("streams", JSONArray().apply { streams.forEach { put(it.toJson()) } })
        put("updatedAt", updatedAt)
    }

    companion object {
        const val CLOUD_PREFIX = "p2p:"
        fun fromJson(o: JSONObject): Camera = Camera(
            id = o.optString("id").ifBlank { UUID.randomUUID().toString() },
            name = o.optString("name"),
            brand = Brand.from(o.optString("brand")),
            host = o.optString("host"),
            rtspPort = o.optInt("rtspPort", 554),
            onvifPort = o.optInt("onvifPort", 0),
            channel = o.optInt("channel", 1),
            username = o.optString("username"),
            password = o.optString("password"),
            mainUrl = o.optString("mainUrl"),
            subUrl = o.optString("subUrl"),
            source = o.optString("source"),
            ptzUrl = o.optString("ptzUrl"),
            profileToken = o.optString("profileToken"),
            serial = o.optString("serial"),
            cloudToken = o.optString("cloudToken"),
            speakerApplied = o.optInt("speakerApplied", -1),
            lenses = o.optInt("lenses", 0),
            ptzInvertX = o.optBoolean("ptzInvertX", false),
            ptzInvertY = o.optBoolean("ptzInvertY", false),
            netipPort = o.optInt("netipPort", 34567),
            remoteHost = o.optString("remoteHost"),
            remoteNetipPort = o.optInt("remoteNetipPort", 34567),
            remoteRtspPort = o.optInt("remoteRtspPort", 554),
            remoteAuto = o.optBoolean("remoteAuto", false),
            presets = o.optJSONArray("presets")?.let { arr -> (0 until arr.length()).map { arr.optInt(it) } } ?: emptyList(),
            ptzSpeed = o.optInt("ptzSpeed", 4).coerceIn(1, 8),
            opticalZoom = o.optBoolean("opticalZoom", false),
            streams = o.optJSONArray("streams")?.let { arr ->
                (0 until arr.length()).mapNotNull { i -> arr.optJSONObject(i)?.let { StreamOption.fromJson(it) } }
            } ?: emptyList(),
            updatedAt = o.optLong("updatedAt", 0L)
        )

        /** rtsp://host/x → rtsp://user:senha@host/x (troca credenciais que já existam). */
        fun withCredentials(url: String, user: String, pass: String): String {
            val schemeEnd = url.indexOf("://")
            if (schemeEnd < 0) return url
            val scheme = url.substring(0, schemeEnd)
            var rest = url.substring(schemeEnd + 3)
            val slash = rest.indexOf('/').let { if (it < 0) rest.length else it }
            val authority = rest.substring(0, slash)
            val at = authority.lastIndexOf('@')
            if (at >= 0) rest = authority.substring(at + 1) + rest.substring(slash)
            val cred = Uri.encode(user) + if (pass.isNotEmpty()) ":" + Uri.encode(pass) else ""
            return "$scheme://$cred@$rest"
        }

        /** Mesma URL sem usuário/senha (para guardar e mostrar). */
        fun stripCredentials(url: String): String {
            val schemeEnd = url.indexOf("://")
            if (schemeEnd < 0) return url
            val rest = url.substring(schemeEnd + 3)
            val slash = rest.indexOf('/').let { if (it < 0) rest.length else it }
            val authority = rest.substring(0, slash)
            val at = authority.lastIndexOf('@')
            if (at < 0) return url
            return url.substring(0, schemeEnd + 3) + authority.substring(at + 1) + rest.substring(slash)
        }
    }
}
