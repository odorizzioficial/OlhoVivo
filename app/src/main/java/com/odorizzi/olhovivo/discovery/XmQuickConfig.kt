package com.odorizzi.olhovivo.discovery

import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.isActive
import kotlinx.coroutines.withContext
import java.net.DatagramPacket
import java.net.DatagramSocket
import java.net.InetAddress
import java.util.zip.CRC32

/**
 * "Configuração rápida" das câmeras Xiongmai (ICSee/Xmeye): a câmera em modo
 * de configuração escuta o Wi-Fi e entende o nome e a senha da rede escondidos
 * nos endereços de pacotes multicast. É o mesmo jeito que o app do fabricante
 * usa quando a câmera ainda não tem Wi-Fi.
 *
 * Atenção: a senha vai pelo ar sem criptografia forte (só enquanto configura).
 * Baseado no estudo aberto xmquickconfig (forfuncsake, github).
 */
object XmQuickConfig {

    fun encode(ssid: String, password: String): List<String> {
        val s = ssid.toByteArray(Charsets.UTF_8)
        val p = password.toByteArray(Charsets.UTF_8)
        require(s.isNotEmpty()) { "Nome da rede vazio" }
        val out = mutableListOf("226.0.1.2", "226.1.2.3", "226.2.3.4")
        val lp = p.size
        out += "226.32.$lp.$lp"

        // Senha: cada byte XOR (0x50 + posição), dois por pacote.
        val enc = ByteArray(lp)
        var i = 0
        while (i < lp) {
            enc[i] = (p[i].toInt() xor (0x50 + i)).toByte()
            i++
            var b = 0
            if (i < lp) {
                b = (p[i].toInt() xor (0x50 + i)) and 0xFF
                enc[i] = b.toByte()
            }
            out += "226.${64 + i / 2}.$b.${enc[i - 1].toInt() and 0xFF}"
            i++
        }
        val crcP = CRC32().apply { update(enc) }.value
        out += "226.96.${(crcP shr 8) and 0xFF}.${crcP and 0xFF}"
        out += "226.97.${(crcP shr 24) and 0xFF}.${(crcP shr 16) and 0xFF}"

        val ls = s.size
        out += "226.16.$ls.$ls"
        i = 0
        while (i < ls) {
            val a = s[i].toInt() and 0xFF
            i++
            val b = if (i < ls) s[i].toInt() and 0xFF else 0
            out += "226.${48 + i / 2}.$b.$a"
            i++
        }
        val crcS = CRC32().apply { update(s) }.value
        out += "226.80.${(crcS shr 8) and 0xFF}.${crcS and 0xFF}"
        out += "226.81.${(crcS shr 24) and 0xFF}.${(crcS shr 16) and 0xFF}"
        out += "226.112.35.35"
        return out
    }

    /** Repete a sequência por [seconds] segundos (a câmera precisa ouvir algumas vezes). */
    suspend fun send(ssid: String, password: String, seconds: Int = 40, onProgress: (Float) -> Unit = {}) =
        withContext(Dispatchers.IO) {
            val addrs = encode(ssid, password).map { InetAddress.getByName(it) }
            val payload = byteArrayOf('a'.code.toByte())
            val end = System.currentTimeMillis() + seconds * 1000L
            val start = System.currentTimeMillis()
            DatagramSocket().use { sock ->
                while (isActive && System.currentTimeMillis() < end) {
                    for (a in addrs) {
                        runCatching { sock.send(DatagramPacket(payload, payload.size, a, 1234)) }
                    }
                    onProgress(((System.currentTimeMillis() - start).toFloat() / (end - start)).coerceIn(0f, 1f))
                    delay(100)
                }
            }
        }
}
