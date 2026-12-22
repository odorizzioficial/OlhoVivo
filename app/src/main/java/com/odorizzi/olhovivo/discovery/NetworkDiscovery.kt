package com.odorizzi.olhovivo.discovery

import android.content.Context
import android.net.ConnectivityManager
import android.net.wifi.WifiManager
import android.util.Log
import com.odorizzi.olhovivo.data.Brand
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitAll
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.sync.Semaphore
import kotlinx.coroutines.sync.withPermit
import kotlinx.coroutines.withContext
import org.json.JSONObject
import java.net.DatagramPacket
import java.net.DatagramSocket
import java.net.Inet4Address
import java.net.InetAddress
import java.net.InetSocketAddress
import java.net.Socket
import java.net.SocketTimeoutException
import java.net.URLDecoder
import java.util.UUID

/** Uma câmera encontrada na rede, ainda sem senha. */
data class FoundCamera(
    val ip: String,
    val name: String,
    val brand: Brand,
    /** Como foi achada: "ONVIF", "Xmeye", "RTSP". */
    val via: String,
    val onvifPort: Int = 0,
    val serial: String = "",
    val mac: String = ""
)

/**
 * Procura câmeras na rede Wi-Fi de três jeitos ao mesmo tempo e junta tudo
 * por IP:
 *  1. ONVIF WS-Discovery (multicast 239.255.255.250:3702) — Intelbras,
 *     Hikvision, Dahua, Tapo, Yoosee, ICSee e quase todas as outras.
 *  2. Busca do protocolo NETIP (broadcast UDP 34569) — ICSee / Xmeye, que
 *     respondem com o número de série (o mesmo do QR Code da etiqueta).
 *  3. Varredura rápida da porta RTSP 554 — pega o que sobrar (ex.: Yoosee
 *     com ONVIF desligado).
 */
object NetworkDiscovery {

    private const val TAG = "NetworkDiscovery"

    suspend fun scan(context: Context, onProgress: (Float) -> Unit = {}): List<FoundCamera> =
        withContext(Dispatchers.IO) {
            val wifi = context.applicationContext.getSystemService(WifiManager::class.java)
            val lock = runCatching { wifi?.createMulticastLock("olhovivo-discovery")?.apply { setReferenceCounted(false); acquire() } }.getOrNull()
            try {
                coroutineScope {
                    val onvif = async { runCatching { onvifProbe() }.getOrElse { Log.w(TAG, "ONVIF", it); emptyList() } }
                    val xmeye = async { runCatching { xmeyeProbe() }.getOrElse { Log.w(TAG, "Xmeye", it); emptyList() } }
                    val rtsp = async { runCatching { portScan(context, onProgress) }.getOrElse { Log.w(TAG, "Scan", it); emptyList() } }
                    merge(onvif.await(), xmeye.await(), rtsp.await())
                }
            } finally {
                runCatching { lock?.release() }
            }
        }

    private fun merge(vararg lists: List<FoundCamera>): List<FoundCamera> {
        val byIp = LinkedHashMap<String, FoundCamera>()
        // Ordem de prioridade: Xmeye (tem série), ONVIF (tem nome), RTSP.
        val ordered = listOf(lists[1], lists[0], lists[2])
        ordered.forEach { list ->
            list.forEach { cam ->
                val old = byIp[cam.ip]
                byIp[cam.ip] = if (old == null) cam else old.copy(
                    onvifPort = if (old.onvifPort == 0) cam.onvifPort else old.onvifPort,
                    serial = old.serial.ifBlank { cam.serial },
                    name = if (old.via == "RTSP") cam.name else old.name
                )
            }
        }
        return byIp.values.sortedBy { ipSortKey(it.ip) }
    }

    private fun ipSortKey(ip: String): Long =
        ip.split('.').fold(0L) { acc, p -> acc * 256 + (p.toLongOrNull() ?: 0L) }

    // ---------- 1. ONVIF WS-Discovery ----------

    private fun onvifProbe(): List<FoundCamera> {
        val found = mutableListOf<FoundCamera>()
        DatagramSocket().use { socket ->
            socket.soTimeout = 600
            val group = InetAddress.getByName("239.255.255.250")
            listOf(probe(withType = true), probe(withType = false)).forEach { msg ->
                val bytes = msg.toByteArray(Charsets.UTF_8)
                repeat(2) { socket.send(DatagramPacket(bytes, bytes.size, group, 3702)) }
            }
            val buf = ByteArray(16 * 1024)
            val end = System.currentTimeMillis() + 3_500
            while (System.currentTimeMillis() < end) {
                val packet = DatagramPacket(buf, buf.size)
                try {
                    socket.receive(packet)
                } catch (_: SocketTimeoutException) {
                    continue
                }
                val text = String(packet.data, 0, packet.length, Charsets.UTF_8)
                parseOnvif(text, packet.address.hostAddress.orEmpty())?.let { found.add(it) }
            }
        }
        return found.distinctBy { it.ip }
    }

    private fun probe(withType: Boolean): String {
        val types = if (withType) "<d:Types>dn:NetworkVideoTransmitter</d:Types>" else ""
        return """<?xml version="1.0" encoding="UTF-8"?><e:Envelope xmlns:e="http://www.w3.org/2003/05/soap-envelope" xmlns:w="http://schemas.xmlsoap.org/ws/2004/08/addressing" xmlns:d="http://schemas.xmlsoap.org/ws/2005/04/discovery" xmlns:dn="http://www.onvif.org/ver10/network/wsdl"><e:Header><w:MessageID>uuid:${UUID.randomUUID()}</w:MessageID><w:To e:mustUnderstand="true">urn:schemas-xmlsoap-org:ws:2005:04:discovery</w:To><w:Action e:mustUnderstand="true">http://schemas.xmlsoap.org/ws/2005/04/discovery/Probe</w:Action></e:Header><e:Body><d:Probe>$types</d:Probe></e:Body></e:Envelope>"""
    }

    private fun parseOnvif(xml: String, fromIp: String): FoundCamera? {
        if (!xml.contains("ProbeMatch")) return null
        val xaddrs = Regex("<(?:[\\w-]+:)?XAddrs>([^<]+)<").find(xml)?.groupValues?.get(1).orEmpty()
        val scopes = Regex("<(?:[\\w-]+:)?Scopes[^>]*>([^<]+)<").find(xml)?.groupValues?.get(1).orEmpty()
        // Prefere o XAddr com o IP de quem respondeu.
        val addr = xaddrs.split(' ').map { it.trim() }.filter { it.startsWith("http") }
            .let { list -> list.firstOrNull { it.contains(fromIp) } ?: list.firstOrNull() }
        val port = addr?.let { Regex("://[^/:]+:(\\d+)").find(it)?.groupValues?.get(1)?.toIntOrNull() } ?: 80
        val ip = fromIp.ifBlank { addr?.let { Regex("://([^/:]+)").find(it)?.groupValues?.get(1) }.orEmpty() }
        if (ip.isBlank()) return null
        fun scope(key: String) = Regex("onvif://www\\.onvif\\.org/$key/([^\\s]+)").find(scopes)
            ?.groupValues?.get(1)?.let { runCatching { URLDecoder.decode(it, "UTF-8") }.getOrDefault(it) }
            ?.replace('_', ' ')
        val name = scope("name").orEmpty()
        val hardware = scope("hardware").orEmpty()
        val label = listOf(name, hardware).filter { it.isNotBlank() }.distinct().joinToString(" ")
            .ifBlank { "Câmera ONVIF" }
        return FoundCamera(ip = ip, name = label, brand = guessBrand("$label $scopes", port), via = "ONVIF", onvifPort = port)
    }

    fun guessBrand(text: String, onvifPort: Int = 0): Brand {
        val t = text.lowercase()
        return when {
            "intelbras" in t || "mibo" in t || t.contains(Regex("\\bvip[ -]?\\d")) || t.contains(Regex("\\bim[ -]?\\d")) -> Brand.INTELBRAS
            "hikvision" in t || "ezviz" in t -> Brand.HIKVISION
            "tapo" in t || "tp-link" in t -> Brand.TAPO
            "yoosee" in t || "gwell" in t -> Brand.YOOSEE
            "xmeye" in t || "icsee" in t || "xiongmai" in t || "netip" in t -> Brand.XMEYE
            onvifPort == 8899 -> Brand.ICSEE
            onvifPort == 5000 -> Brand.YOOSEE
            onvifPort == 2020 -> Brand.TAPO
            else -> Brand.ONVIF
        }
    }

    // ---------- 2. NETIP (ICSee / Xmeye) ----------

    private fun xmeyeProbe(): List<FoundCamera> {
        val found = mutableListOf<FoundCamera>()
        val socket = runCatching {
            DatagramSocket(null as java.net.SocketAddress?).apply {
                reuseAddress = true
                broadcast = true
                bind(InetSocketAddress(34569))
            }
        }.getOrElse { DatagramSocket().apply { broadcast = true } }
        socket.use { s ->
            s.soTimeout = 600
            // Cabeçalho de 20 bytes, mensagem 1530 (0x05FA) = "quem está aí?"
            val header = ByteArray(20).apply {
                this[0] = 0xFF.toByte()
                this[14] = 0xFA.toByte()
                this[15] = 0x05
            }
            val target = InetAddress.getByName("255.255.255.255")
            repeat(3) { s.send(DatagramPacket(header, header.size, target, 34569)) }
            val buf = ByteArray(8 * 1024)
            val end = System.currentTimeMillis() + 3_000
            while (System.currentTimeMillis() < end) {
                val packet = DatagramPacket(buf, buf.size)
                try {
                    s.receive(packet)
                } catch (_: SocketTimeoutException) {
                    continue
                }
                if (packet.length <= 20) continue
                val text = String(packet.data, 20, packet.length - 20, Charsets.UTF_8).trim('\u0000', '\n', ' ')
                val json = runCatching { JSONObject(text.substring(text.indexOf('{'))) }.getOrNull() ?: continue
                val net = json.optJSONObject("NetWork.NetCommon") ?: continue
                val ip = hexIp(net.optString("HostIP")) ?: packet.address.hostAddress ?: continue
                found.add(
                    FoundCamera(
                        ip = ip,
                        name = net.optString("HostName").ifBlank { "Câmera ICSee / Xmeye" },
                        brand = Brand.ICSEE,
                        via = "Xmeye",
                        onvifPort = 8899,
                        serial = net.optString("SN"),
                        mac = net.optString("MAC")
                    )
                )
            }
        }
        return found.distinctBy { it.ip }
    }

    /** "0x0A01A8C0" (little-endian) → "192.168.1.10". */
    private fun hexIp(hex: String): String? {
        val v = hex.removePrefix("0x").removePrefix("0X").toLongOrNull(16) ?: return null
        if (v == 0L) return null
        return listOf(v and 0xFF, (v shr 8) and 0xFF, (v shr 16) and 0xFF, (v shr 24) and 0xFF).joinToString(".")
    }

    // ---------- 3. Varredura da porta RTSP ----------

    private suspend fun portScan(context: Context, onProgress: (Float) -> Unit): List<FoundCamera> {
        val (myIp, prefix) = localIpv4(context) ?: return emptyList()
        // Redes maiores que /24 ficam limitadas à faixa do próprio celular.
        val effectivePrefix = maxOf(prefix, 24)
        val mask = if (effectivePrefix == 0) 0L else (0xFFFFFFFFL shl (32 - effectivePrefix)) and 0xFFFFFFFFL
        val me = ipToLong(myIp)
        val network = me and mask
        val count = ((mask.inv() and 0xFFFFFFFFL) - 1).toInt().coerceIn(0, 254)
        val hosts = (1..count).map { network + it }.filter { it != me }
        val sem = Semaphore(48)
        var done = 0
        return coroutineScope {
            hosts.map { h ->
                async {
                    sem.withPermit {
                        val ip = longToIp(h)
                        val rtsp = isOpen(ip, 554)
                        val netip = if (rtsp) false else isOpen(ip, 34567)
                        synchronized(this@NetworkDiscovery) {
                            done++
                            onProgress(done.toFloat() / hosts.size)
                        }
                        when {
                            rtsp -> FoundCamera(ip, "Câmera RTSP", Brand.ONVIF, "RTSP")
                            netip -> FoundCamera(ip, "Câmera ICSee / Xmeye", Brand.ICSEE, "Xmeye", onvifPort = 8899)
                            else -> null
                        }
                    }
                }
            }.awaitAll().filterNotNull()
        }
    }

    fun isOpen(ip: String, port: Int, timeoutMs: Int = 350): Boolean = try {
        Socket().use { it.connect(InetSocketAddress(ip, port), timeoutMs) }
        true
    } catch (_: Exception) {
        false
    }

    /** IPv4 do celular na rede atual e o tamanho da máscara. */
    fun localIpv4(context: Context): Pair<String, Int>? {
        val cm = context.getSystemService(ConnectivityManager::class.java) ?: return null
        val props = cm.getLinkProperties(cm.activeNetwork) ?: return null
        val link = props.linkAddresses.firstOrNull { it.address is Inet4Address && !it.address.isLoopbackAddress }
            ?: return null
        return link.address.hostAddress.orEmpty() to link.prefixLength
    }

    private fun ipToLong(ip: String): Long = ipSortKey(ip)

    private fun longToIp(v: Long): String =
        listOf((v shr 24) and 0xFF, (v shr 16) and 0xFF, (v shr 8) and 0xFF, v and 0xFF).joinToString(".")
}
