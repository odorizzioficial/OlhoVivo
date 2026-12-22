package com.odorizzi.olhovivo.onvif

import android.util.Base64
import java.io.IOException
import java.net.HttpURLConnection
import java.net.URI
import java.net.URL
import java.security.MessageDigest
import java.security.SecureRandom
import java.text.SimpleDateFormat
import java.util.Calendar
import java.util.Date
import java.util.Locale
import java.util.TimeZone

class OnvifAuthException : IOException("Usuário ou senha ONVIF incorretos")

data class OnvifProfile(
    val token: String,
    val name: String,
    val width: Int,
    val height: Int,
    val hasPtz: Boolean,
    /** H264, H265, JPEG... (vazio se a câmera não informar) */
    val encoding: String = ""
) {
    /** MJPEG não toca por RTSP no Media3: esse perfil nunca é escolhido. */
    val playable: Boolean get() = !encoding.equals("JPEG", ignoreCase = true)
}

/** Ajustes de imagem ONVIF (0..100 na maioria das câmeras). IrCut: ON = dia, OFF = noite, AUTO. */
data class OnvifImaging(
    val brightness: Float? = null,
    val saturation: Float? = null,
    val contrast: Float? = null,
    val sharpness: Float? = null,
    val irCut: String? = null
)

data class OnvifInfo(
    val manufacturer: String = "",
    val model: String = "",
    val serial: String = ""
)

/**
 * Cliente ONVIF mínimo (Profile S): informações do aparelho, perfis de vídeo,
 * endereço RTSP de cada perfil e movimento PTZ. Fala SOAP 1.2 por HTTP com
 * autenticação WS-UsernameToken (senha em digest), o que todas as câmeras
 * ONVIF aceitam — Intelbras, Hikvision, Dahua, ICSee/Xmeye, Yoosee, Tapo...
 *
 * [host] é o IP usado para falar com a câmera: muitas devolvem endereços com
 * outro IP (de fábrica), então o host das respostas é trocado por este.
 */
class OnvifClient(
    private val host: String,
    private val port: Int,
    private val user: String,
    private val pass: String
) {
    val deviceUrl = "http://$host:$port/onvif/device_service"

    /** Diferença entre o relógio da câmera e o do celular (o digest usa a hora). */
    private var clockOffsetMs = 0L

    var mediaUrl: String = deviceUrl
        private set
    var ptzUrl: String = ""
        private set
    var imagingUrl: String = ""
        private set

    /** Conecta: acerta o relógio e descobre os serviços de mídia e PTZ. */
    fun connect() {
        runCatching { syncClock() }
        val caps = call(
            deviceUrl,
            """<GetCapabilities xmlns="http://www.onvif.org/ver10/device/wsdl"><Category>All</Category></GetCapabilities>"""
        )
        section(caps, "Media")?.let { tag(it, "XAddr") }?.let { mediaUrl = fixHost(it) }
        section(caps, "PTZ")?.let { tag(it, "XAddr") }?.let { ptzUrl = fixHost(it) }
        section(caps, "Imaging")?.let { tag(it, "XAddr") }?.let { imagingUrl = fixHost(it) }
    }

    fun deviceInfo(): OnvifInfo = runCatching {
        val r = call(deviceUrl, """<GetDeviceInformation xmlns="http://www.onvif.org/ver10/device/wsdl"/>""")
        OnvifInfo(
            manufacturer = tag(r, "Manufacturer").orEmpty(),
            model = tag(r, "Model").orEmpty(),
            serial = tag(r, "SerialNumber").orEmpty()
        )
    }.getOrDefault(OnvifInfo())

    fun profiles(): List<OnvifProfile> {
        val r = call(mediaUrl, """<GetProfiles xmlns="http://www.onvif.org/ver10/media/wsdl"/>""")
        val rx = Regex("<((?:[\\w-]+:)?)Profiles\\b([^>]*)>(.*?)</\\1Profiles>", RegexOption.DOT_MATCHES_ALL)
        return rx.findAll(r).mapNotNull { m ->
            val token = Regex("token=\"([^\"]+)\"").find(m.groupValues[2])?.groupValues?.get(1)
                ?: return@mapNotNull null
            val body = m.groupValues[3]
            val encoder = section(body, "VideoEncoderConfiguration") ?: body
            val res = section(encoder, "Resolution") ?: section(body, "Resolution") ?: body
            OnvifProfile(
                token = token,
                name = tag(body, "Name").orEmpty(),
                width = tag(res, "Width")?.toIntOrNull() ?: 0,
                height = tag(res, "Height")?.toIntOrNull() ?: 0,
                hasPtz = body.contains("PTZConfiguration"),
                encoding = tag(encoder, "Encoding").orEmpty()
            )
        }.toList()
    }

    fun streamUri(profileToken: String): String {
        val r = call(
            mediaUrl,
            """<GetStreamUri xmlns="http://www.onvif.org/ver10/media/wsdl"><StreamSetup><Stream xmlns="http://www.onvif.org/ver10/schema">RTP-Unicast</Stream><Transport xmlns="http://www.onvif.org/ver10/schema"><Protocol>RTSP</Protocol></Transport></StreamSetup><ProfileToken>${esc(profileToken)}</ProfileToken></GetStreamUri>"""
        )
        val uri = tag(r, "Uri") ?: throw IOException("A câmera não informou o endereço RTSP")
        return fixHost(unescape(uri))
    }

    /** Velocidades de -1 a 1. Zoom 0 = só gira. */
    fun move(ptz: String, profileToken: String, x: Float, y: Float, zoom: Float) {
        val pan = if (x != 0f || y != 0f)
            """<PanTilt x="$x" y="$y" xmlns="http://www.onvif.org/ver10/schema"/>""" else ""
        val z = if (zoom != 0f) """<Zoom x="$zoom" xmlns="http://www.onvif.org/ver10/schema"/>""" else ""
        call(
            ptz,
            """<ContinuousMove xmlns="http://www.onvif.org/ver20/ptz/wsdl"><ProfileToken>${esc(profileToken)}</ProfileToken><Velocity>$pan$z</Velocity></ContinuousMove>"""
        )
    }

    /** Salva a posição atual como o preset [number] (o token vira o número). */
    fun setPreset(ptz: String, profileToken: String, number: Int) {
        call(ptz, """<SetPreset xmlns="http://www.onvif.org/ver20/ptz/wsdl"><ProfileToken>${esc(profileToken)}</ProfileToken><PresetName>P$number</PresetName><PresetToken>$number</PresetToken></SetPreset>""")
    }

    fun gotoPreset(ptz: String, profileToken: String, number: Int) {
        call(ptz, """<GotoPreset xmlns="http://www.onvif.org/ver20/ptz/wsdl"><ProfileToken>${esc(profileToken)}</ProfileToken><PresetToken>$number</PresetToken></GotoPreset>""")
    }

    fun removePreset(ptz: String, profileToken: String, number: Int) {
        call(ptz, """<RemovePreset xmlns="http://www.onvif.org/ver20/ptz/wsdl"><ProfileToken>${esc(profileToken)}</ProfileToken><PresetToken>$number</PresetToken></RemovePreset>""")
    }

    // ---------- Imagem (dia/noite, brilho...) ----------

    fun videoSourceToken(): String? {
        val r = call(mediaUrl, """<GetVideoSources xmlns="http://www.onvif.org/ver10/media/wsdl"/>""")
        return Regex("<(?:[\\w-]+:)?VideoSources\\b[^>]*token=\"([^\"]+)\"").find(r)?.groupValues?.get(1)
    }

    fun imaging(sourceToken: String): OnvifImaging {
        val url = imagingUrl.ifBlank { throw IOException("A câmera não tem ajustes de imagem por ONVIF") }
        val r = call(url, """<GetImagingSettings xmlns="http://www.onvif.org/ver20/imaging/wsdl"><VideoSourceToken>${esc(sourceToken)}</VideoSourceToken></GetImagingSettings>""")
        return OnvifImaging(
            brightness = tag(r, "Brightness")?.toFloatOrNull(),
            saturation = tag(r, "ColorSaturation")?.toFloatOrNull(),
            contrast = tag(r, "Contrast")?.toFloatOrNull(),
            sharpness = tag(r, "Sharpness")?.toFloatOrNull(),
            irCut = tag(r, "IrCutFilter")
        )
    }

    /** Grava só o que não for null (na ordem que o padrão ONVIF exige). */
    fun setImaging(sourceToken: String, s: OnvifImaging) {
        val url = imagingUrl.ifBlank { throw IOException("A câmera não tem ajustes de imagem por ONVIF") }
        val ns = "http://www.onvif.org/ver10/schema"
        val body = buildString {
            s.brightness?.let { append("<Brightness xmlns=\"$ns\">$it</Brightness>") }
            s.saturation?.let { append("<ColorSaturation xmlns=\"$ns\">$it</ColorSaturation>") }
            s.contrast?.let { append("<Contrast xmlns=\"$ns\">$it</Contrast>") }
            s.irCut?.let { append("<IrCutFilter xmlns=\"$ns\">$it</IrCutFilter>") }
            s.sharpness?.let { append("<Sharpness xmlns=\"$ns\">$it</Sharpness>") }
        }
        call(url, """<SetImagingSettings xmlns="http://www.onvif.org/ver20/imaging/wsdl"><VideoSourceToken>${esc(sourceToken)}</VideoSourceToken><ImagingSettings>$body</ImagingSettings><ForcePersistence>true</ForcePersistence></SetImagingSettings>""")
    }

    // ---------- Sistema ----------

    fun reboot() {
        call(deviceUrl, """<SystemReboot xmlns="http://www.onvif.org/ver10/device/wsdl"/>""")
    }

    /** Acerta o relógio da câmera com o do celular (fuso incluído). */
    fun setClock() {
        val now = Calendar.getInstance(TimeZone.getTimeZone("UTC"))
        val offsetH = TimeZone.getDefault().getOffset(System.currentTimeMillis()) / 3_600_000
        val tz = "GMT" + (if (offsetH <= 0) "+" else "-") + kotlin.math.abs(offsetH)
        val ns = "http://www.onvif.org/ver10/schema"
        call(
            deviceUrl,
            """<SetSystemDateAndTime xmlns="http://www.onvif.org/ver10/device/wsdl"><DateTimeType>Manual</DateTimeType><DaylightSavings>false</DaylightSavings><TimeZone><TZ xmlns="$ns">$tz</TZ></TimeZone><UTCDateTime><Date xmlns="$ns"><Year>${now.get(Calendar.YEAR)}</Year><Month>${now.get(Calendar.MONTH) + 1}</Month><Day>${now.get(Calendar.DAY_OF_MONTH)}</Day></Date><Time xmlns="$ns"><Hour>${now.get(Calendar.HOUR_OF_DAY)}</Hour><Minute>${now.get(Calendar.MINUTE)}</Minute><Second>${now.get(Calendar.SECOND)}</Second></Time></UTCDateTime></SetSystemDateAndTime>"""
        )
    }

    fun stop(ptz: String, profileToken: String) {
        call(
            ptz,
            """<Stop xmlns="http://www.onvif.org/ver20/ptz/wsdl"><ProfileToken>${esc(profileToken)}</ProfileToken><PanTilt>true</PanTilt><Zoom>true</Zoom></Stop>"""
        )
    }

    private fun syncClock() {
        val r = call(
            deviceUrl,
            """<GetSystemDateAndTime xmlns="http://www.onvif.org/ver10/device/wsdl"/>""",
            auth = false
        )
        val utc = section(r, "UTCDateTime") ?: return
        val year = tag(utc, "Year")?.toIntOrNull() ?: return
        val cal = Calendar.getInstance(TimeZone.getTimeZone("UTC")).apply {
            clear()
            set(
                year,
                (tag(utc, "Month")?.toIntOrNull() ?: 1) - 1,
                tag(utc, "Day")?.toIntOrNull() ?: 1,
                tag(utc, "Hour")?.toIntOrNull() ?: 0,
                tag(utc, "Minute")?.toIntOrNull() ?: 0,
                tag(utc, "Second")?.toIntOrNull() ?: 0
            )
        }
        clockOffsetMs = cal.timeInMillis - System.currentTimeMillis()
    }

    private fun securityHeader(): String {
        val nonce = ByteArray(16).also { SecureRandom().nextBytes(it) }
        val created = SimpleDateFormat("yyyy-MM-dd'T'HH:mm:ss'Z'", Locale.US).apply {
            timeZone = TimeZone.getTimeZone("UTC")
        }.format(Date(System.currentTimeMillis() + clockOffsetMs))
        val sha = MessageDigest.getInstance("SHA-1")
        sha.update(nonce)
        sha.update(created.toByteArray(Charsets.UTF_8))
        sha.update(pass.toByteArray(Charsets.UTF_8))
        val digest = Base64.encodeToString(sha.digest(), Base64.NO_WRAP)
        val nonceB64 = Base64.encodeToString(nonce, Base64.NO_WRAP)
        return """<s:Header><Security s:mustUnderstand="1" xmlns="http://docs.oasis-open.org/wss/2004/01/oasis-200401-wss-wssecurity-secext-1.0.xsd"><UsernameToken><Username>${esc(user)}</Username><Password Type="http://docs.oasis-open.org/wss/2004/01/oasis-200401-wss-username-token-profile-1.0#PasswordDigest">$digest</Password><Nonce EncodingType="http://docs.oasis-open.org/wss/2004/01/oasis-200401-wss-soap-message-security-1.0#Base64Binary">$nonceB64</Nonce><Created xmlns="http://docs.oasis-open.org/wss/2004/01/oasis-200401-wss-wssecurity-utility-1.0.xsd">$created</Created></UsernameToken></Security></s:Header>"""
    }

    private fun call(url: String, body: String, auth: Boolean = true): String {
        val header = if (auth && user.isNotEmpty()) securityHeader() else ""
        val envelope =
            """<?xml version="1.0" encoding="UTF-8"?><s:Envelope xmlns:s="http://www.w3.org/2003/05/soap-envelope">$header<s:Body>$body</s:Body></s:Envelope>"""
        val conn = (URL(url).openConnection() as HttpURLConnection).apply {
            requestMethod = "POST"
            connectTimeout = 4_000
            readTimeout = 6_000
            doOutput = true
            setRequestProperty("Content-Type", "application/soap+xml; charset=utf-8")
        }
        try {
            conn.outputStream.use { it.write(envelope.toByteArray(Charsets.UTF_8)) }
            val code = conn.responseCode
            val text = (if (code in 200..299) conn.inputStream else conn.errorStream)
                ?.bufferedReader(Charsets.UTF_8)?.use { it.readText() }.orEmpty()
            if (code == 401 || text.contains("NotAuthorized") || text.contains("FailedAuthentication")) {
                throw OnvifAuthException()
            }
            if (code !in 200..299) throw IOException("ONVIF HTTP $code")
            return text
        } finally {
            conn.disconnect()
        }
    }

    /** Troca o host do endereço devolvido pela câmera pelo IP que realmente responde. */
    private fun fixHost(url: String): String = runCatching {
        val u = URI(url.trim())
        if (u.host == null) return url
        URI(u.scheme, u.userInfo, host, u.port, u.rawPath, null, null).toString().let { base ->
            // rawPath/rawQuery evitam codificar de novo caracteres já codificados
            val withPath = base.substringBefore('?')
            if (u.rawQuery != null) "$withPath?${u.rawQuery}" else withPath
        }
    }.getOrDefault(url)

    companion object {
        /** Conteúdo da primeira tag com este nome (ignora o prefixo de namespace). */
        fun tag(xml: String, name: String): String? =
            Regex("<(?:[\\w-]+:)?$name(?:\\s[^>]*)?>([^<]*)</(?:[\\w-]+:)?$name>")
                .find(xml)?.groupValues?.get(1)?.trim()

        /** Trecho entre <X> e </X> (com ou sem prefixo). */
        fun section(xml: String, name: String): String? =
            Regex("<((?:[\\w-]+:)?)$name(?:\\s[^>]*)?>(.*?)</\\1$name>", RegexOption.DOT_MATCHES_ALL)
                .find(xml)?.groupValues?.get(2)

        fun unescape(s: String) = s.replace("&amp;", "&").replace("&lt;", "<")
            .replace("&gt;", ">").replace("&quot;", "\"").replace("&apos;", "'")

        fun esc(s: String) = s.replace("&", "&amp;").replace("<", "&lt;")
            .replace(">", "&gt;").replace("\"", "&quot;")
    }
}
