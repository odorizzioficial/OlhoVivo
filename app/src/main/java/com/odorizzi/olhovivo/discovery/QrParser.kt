package com.odorizzi.olhovivo.discovery

import android.net.Uri
import com.odorizzi.olhovivo.data.Brand

sealed interface QrContent {
    data class RtspUrl(val url: String) : QrContent
    data class Address(val ip: String) : QrContent
    /** Número de série / ID da etiqueta (ICSee, Yoosee, Intelbras...). */
    data class Serial(val serial: String, val brand: Brand) : QrContent
    /**
     * Código de compartilhamento da nuvem do fabricante (ex.: ICSee
     * "d.jfapp.net/...?shareKey="). Ele só funciona nos servidores deles e não
     * traz IP nem série: o app procura as câmeras dessa marca na rede.
     */
    data class CloudShare(val brand: Brand, val raw: String) : QrContent
    data class Unknown(val raw: String) : QrContent
}

/**
 * Entende o QR Code da etiqueta das câmeras. Os apps oficiais usam esse
 * código para achar a câmera na nuvem deles; aqui ele serve para reconhecer
 * a câmera certa na sua rede (as ICSee/Xmeye respondem com o mesmo número).
 */
object QrParser {

    private val ipRegex = Regex("\\b((?:25[0-5]|2[0-4]\\d|1?\\d?\\d)(?:\\.(?:25[0-5]|2[0-4]\\d|1?\\d?\\d)){3})\\b")

    fun parse(raw: String): QrContent {
        val text = raw.trim()
        Regex("rtsps?://\\S+", RegexOption.IGNORE_CASE).find(text)?.let { return QrContent.RtspUrl(it.value) }

        val lower = text.lowercase()
        val cloudBrand = when {
            "jfapp" in lower || "xmeye" in lower || "xmcsrv" in lower || "icsee" in lower || "csee" in lower -> Brand.ICSEE
            "yoosee" in lower || "gwell" in lower || "cloudlinks" in lower -> Brand.YOOSEE
            "mibo" in lower || "intelbras" in lower -> Brand.INTELBRAS
            else -> null
        }
        if (cloudBrand != null && Regex("(?i)(sharekey|share_key|sharecode|token|invite)").containsMatchIn(text)) {
            return QrContent.CloudShare(cloudBrand, text)
        }

        // Parâmetros comuns: sn=, id=, serial=, deviceid=, uid=
        val fromParams = runCatching {
            if (text.contains("://")) {
                val uri = Uri.parse(text)
                listOf("sn", "SN", "serial", "id", "ID", "deviceid", "devid", "uid", "UID")
                    .firstNotNullOfOrNull { uri.getQueryParameter(it)?.takeIf { v -> v.isNotBlank() } }
            } else null
        }.getOrNull()
            ?: Regex("(?i)(?:sn|serial|id|uid|deviceid|devid)\\s*[:=]\\s*([A-Za-z0-9-]{5,40})").find(text)?.groupValues?.get(1)

        if (fromParams != null) return QrContent.Serial(fromParams, guessBrand(fromParams, text))
        ipRegex.find(text)?.let { return QrContent.Address(it.groupValues[1]) }
        if (text.matches(Regex("[A-Za-z0-9-]{5,40}"))) return QrContent.Serial(text, guessBrand(text, text))
        return QrContent.Unknown(text)
    }

    private fun guessBrand(serial: String, whole: String): Brand {
        val w = whole.lowercase()
        return when {
            "yoosee" in w || "gwell" in w -> Brand.YOOSEE
            "intelbras" in w || "mibo" in w -> Brand.INTELBRAS
            "xmeye" in w || "icsee" in w || "xmcsrv" in w -> Brand.ICSEE
            serial.matches(Regex("[0-9a-fA-F]{16}")) -> Brand.ICSEE
            serial.matches(Regex("\\d{6,10}")) -> Brand.YOOSEE
            else -> Brand.ONVIF
        }
    }
}
