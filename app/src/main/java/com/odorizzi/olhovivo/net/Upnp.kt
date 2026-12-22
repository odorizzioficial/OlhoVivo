package com.odorizzi.olhovivo.net

import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import java.io.IOException
import java.net.DatagramPacket
import java.net.DatagramSocket
import java.net.HttpURLConnection
import java.net.InetAddress
import java.net.SocketTimeoutException
import java.net.URL

/**
 * Abre portas no roteador de casa pelo UPnP (IGD), sem precisar entrar na
 * página do roteador. Funciona só quando o celular está no Wi-Fi de casa e o
 * roteador está com o UPnP ligado (o padrão na maioria).
 */
object Upnp {

    class Gateway(val controlUrl: String, val serviceType: String)

    class NotAvailable(message: String) : IOException(message)

    /** Procura o roteador na rede (SSDP). */
    suspend fun findGateway(): Gateway = withContext(Dispatchers.IO) {
        val targets = listOf(
            "urn:schemas-upnp-org:device:InternetGatewayDevice:1",
            "urn:schemas-upnp-org:device:InternetGatewayDevice:2",
            "urn:schemas-upnp-org:service:WANIPConnection:1"
        )
        val locations = mutableSetOf<String>()
        DatagramSocket().use { sock ->
            sock.soTimeout = 1_500
            val addr = InetAddress.getByName("239.255.255.250")
            for (st in targets) {
                val msg = "M-SEARCH * HTTP/1.1\r\nHOST: 239.255.255.250:1900\r\nMAN: \"ssdp:discover\"\r\nMX: 2\r\nST: $st\r\n\r\n"
                val bytes = msg.toByteArray()
                sock.send(DatagramPacket(bytes, bytes.size, addr, 1900))
            }
            val buf = ByteArray(2048)
            val end = System.currentTimeMillis() + 3_000
            while (System.currentTimeMillis() < end) {
                try {
                    val p = DatagramPacket(buf, buf.size)
                    sock.receive(p)
                    val text = String(p.data, 0, p.length)
                    Regex("(?im)^location:\\s*(\\S+)").find(text)?.groupValues?.get(1)?.let { locations += it }
                } catch (_: SocketTimeoutException) {
                    break
                }
            }
        }
        for (loc in locations) {
            val gw = runCatching { parseDescription(loc) }.getOrNull()
            if (gw != null) return@withContext gw
        }
        throw NotAvailable("Roteador com UPnP não encontrado. Ligue o UPnP no roteador ou abra as portas manualmente.")
    }

    private fun parseDescription(location: String): Gateway? {
        val xml = http(location, null, null)
        val services = Regex("(?s)<service>(.*?)</service>").findAll(xml).map { it.groupValues[1] }
        for (svc in services) {
            val type = Regex("<serviceType>(.*?)</serviceType>").find(svc)?.groupValues?.get(1) ?: continue
            if (!type.contains("WANIPConnection") && !type.contains("WANPPPConnection")) continue
            val control = Regex("<controlURL>(.*?)</controlURL>").find(svc)?.groupValues?.get(1) ?: continue
            return Gateway(URL(URL(location), control).toString(), type)
        }
        return null
    }

    suspend fun externalIp(gw: Gateway): String = withContext(Dispatchers.IO) {
        val reply = soap(gw, "GetExternalIPAddress", "")
        Regex("<NewExternalIPAddress>(.*?)</NewExternalIPAddress>").find(reply)?.groupValues?.get(1)
            ?: throw NotAvailable("O roteador não informou o IP público")
    }

    suspend fun addMapping(gw: Gateway, externalPort: Int, internalHost: String, internalPort: Int, description: String) =
        withContext(Dispatchers.IO) {
            soap(
                gw, "AddPortMapping",
                "<NewRemoteHost></NewRemoteHost>" +
                    "<NewExternalPort>$externalPort</NewExternalPort>" +
                    "<NewProtocol>TCP</NewProtocol>" +
                    "<NewInternalPort>$internalPort</NewInternalPort>" +
                    "<NewInternalClient>$internalHost</NewInternalClient>" +
                    "<NewEnabled>1</NewEnabled>" +
                    "<NewPortMappingDescription>$description</NewPortMappingDescription>" +
                    "<NewLeaseDuration>0</NewLeaseDuration>"
            )
            Unit
        }

    suspend fun deleteMapping(gw: Gateway, externalPort: Int) = withContext(Dispatchers.IO) {
        runCatching {
            soap(gw, "DeletePortMapping",
                "<NewRemoteHost></NewRemoteHost><NewExternalPort>$externalPort</NewExternalPort><NewProtocol>TCP</NewProtocol>")
        }
        Unit
    }

    /** IP público "de verdade"? (CGNAT da operadora e IPs privados não funcionam de fora.) */
    fun isPublic(ip: String): Boolean {
        val p = ip.split('.').mapNotNull { it.toIntOrNull() }
        if (p.size != 4) return false
        return when {
            p[0] == 10 -> false
            p[0] == 192 && p[1] == 168 -> false
            p[0] == 172 && p[1] in 16..31 -> false
            p[0] == 100 && p[1] in 64..127 -> false // CGNAT
            p[0] == 0 || p[0] == 127 -> false
            else -> true
        }
    }

    private fun soap(gw: Gateway, action: String, args: String): String {
        val body = "<?xml version=\"1.0\"?>" +
            "<s:Envelope xmlns:s=\"http://schemas.xmlsoap.org/soap/envelope/\" s:encodingStyle=\"http://schemas.xmlsoap.org/soap/encoding/\">" +
            "<s:Body><u:$action xmlns:u=\"${gw.serviceType}\">$args</u:$action></s:Body></s:Envelope>"
        return http(gw.controlUrl, body, "\"${gw.serviceType}#$action\"")
    }

    private fun http(url: String, body: String?, soapAction: String?): String {
        val conn = URL(url).openConnection() as HttpURLConnection
        conn.connectTimeout = 3_000
        conn.readTimeout = 5_000
        try {
            if (body != null) {
                conn.requestMethod = "POST"
                conn.doOutput = true
                conn.setRequestProperty("Content-Type", "text/xml; charset=\"utf-8\"")
                soapAction?.let { conn.setRequestProperty("SOAPAction", it) }
                conn.outputStream.use { it.write(body.toByteArray()) }
            }
            val code = conn.responseCode
            val stream = if (code in 200..299) conn.inputStream else conn.errorStream
            val text = stream?.bufferedReader()?.use { it.readText() }.orEmpty()
            if (code !in 200..299) {
                val err = Regex("<errorDescription>(.*?)</errorDescription>").find(text)?.groupValues?.get(1)
                throw NotAvailable("O roteador recusou: ${err ?: "erro $code"}")
            }
            return text
        } finally {
            conn.disconnect()
        }
    }
}
