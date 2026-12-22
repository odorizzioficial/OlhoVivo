package com.odorizzi.olhovivo.netip

/**
 * Um quadro no formato das câmeras Xiongmai (vídeo ao vivo e arquivos do
 * cartão). [type]: 0xFC quadro-chave, 0xFD quadro P, 0xFA áudio, 0xF9 info,
 * 0xFE foto. [codec]: 2 = H.264, 3 = H.265, 0x0E = G.711 A-law (áudio).
 */
class XmFrame(
    val type: Int,
    val codec: Int,
    val fps: Int,
    val width: Int,
    val height: Int,
    val data: ByteArray
) {
    val isKey: Boolean get() = type == 0xFC
    val isVideo: Boolean get() = type == 0xFC || type == 0xFD
    val isAudio: Boolean get() = type == 0xFA
}

/**
 * Remonta os quadros a partir de pedaços de bytes de qualquer tamanho.
 * Cabeçalhos (documentação "码流帧格式"):
 *   00 00 01 FC  T F W H  data(4)  len(4)  → quadro-chave (16 bytes)
 *   00 00 01 FD  len(4)                    → quadro P (8 bytes)
 *   00 00 01 FA  T S len(2)                → áudio (8 bytes)
 *   00 00 01 F9  T N len(2)                → informação (8 bytes)
 *   00 00 01 FE  igual ao FC               → foto
 * Comprimentos em little-endian.
 */
class XmFrameParser {
    private var buf = ByteArray(256 * 1024)
    private var start = 0
    private var end = 0

    // Último quadro-chave: o quadro P herda codec e tamanho dele.
    private var codec = 2
    private var fps = 25
    private var width = 0
    private var height = 0

    fun feed(chunk: ByteArray, length: Int = chunk.size, emit: (XmFrame) -> Unit) {
        ensure(length)
        System.arraycopy(chunk, 0, buf, end, length)
        end += length
        while (true) {
            val frame = next() ?: break
            emit(frame)
        }
        if (start == end) {
            start = 0
            end = 0
        }
    }

    private fun ensure(extra: Int) {
        if (end + extra <= buf.size) return
        val live = end - start
        if (live + extra <= buf.size && start > 0) {
            System.arraycopy(buf, start, buf, 0, live)
        } else {
            val bigger = ByteArray(maxOf(buf.size * 2, live + extra + 1024))
            System.arraycopy(buf, start, bigger, 0, live)
            buf = bigger
        }
        start = 0
        end = live
    }

    private fun u8(i: Int) = buf[i].toInt() and 0xFF
    private fun le16(i: Int) = u8(i) or (u8(i + 1) shl 8)
    private fun le32(i: Int) = u8(i) or (u8(i + 1) shl 8) or (u8(i + 2) shl 16) or (u8(i + 3) shl 24)

    private fun isMarker(i: Int): Boolean {
        if (u8(i) != 0 || u8(i + 1) != 0 || u8(i + 2) != 1) return false
        val t = u8(i + 3)
        return t == 0xF9 || t == 0xFA || t == 0xFC || t == 0xFD || t == 0xFE
    }

    private fun next(): XmFrame? {
        // Sincroniza no próximo cabeçalho conhecido.
        while (end - start >= 4 && !isMarker(start)) start++
        if (end - start < 8) return null
        val type = u8(start + 3)
        val headerLen: Int
        val length: Int
        var frameCodec = codec
        when (type) {
            0xFC, 0xFE -> {
                if (end - start < 16) return null
                headerLen = 16
                val t = u8(start + 4)
                val w = ((((t shr 4) and 0x03) shl 8) or u8(start + 6)) * 8
                val h = ((((t shr 6) and 0x03) shl 8) or u8(start + 7)) * 8
                length = le32(start + 12)
                if (type == 0xFC) {
                    codec = t and 0x0F
                    fps = (u8(start + 5) and 0x1F).coerceAtLeast(1)
                    width = w
                    height = h
                    frameCodec = codec
                }
            }
            0xFD -> {
                headerLen = 8
                length = le32(start + 4)
            }
            0xFA -> {
                headerLen = 8
                frameCodec = u8(start + 4)
                length = le16(start + 6)
            }
            else -> {
                headerLen = 8
                length = le16(start + 6)
            }
        }
        if (length < 0 || length > 8 * 1024 * 1024) {
            start += 4 // cabeçalho falso: procura o próximo
            return next()
        }
        if (end - start < headerLen + length) return null
        val data = buf.copyOfRange(start + headerLen, start + headerLen + length)
        start += headerLen + length
        return XmFrame(type, frameCodec, fps, width, height, data)
    }
}

/** Ajudantes para H.264/H.265 em formato Annex-B (com 00 00 01). */
object Nal {

    /** Divide em NALs (sem o código de início). */
    fun split(data: ByteArray): List<ByteArray> {
        val starts = mutableListOf<Int>()
        var i = 0
        while (i + 3 <= data.size) {
            if (data[i].toInt() == 0 && data[i + 1].toInt() == 0 && data[i + 2].toInt() == 1) {
                starts.add(i + 3)
                i += 3
            } else {
                i++
            }
        }
        return starts.mapIndexed { idx, s ->
            var e = if (idx + 1 < starts.size) starts[idx + 1] - 3 else data.size
            // remove o zero extra de "00 00 00 01"
            while (e > s && data[e - 1].toInt() == 0 && idx + 1 < starts.size) e--
            data.copyOfRange(s, e)
        }.filter { it.isNotEmpty() }
    }

    private val START = byteArrayOf(0, 0, 0, 1)

    fun withStart(nal: ByteArray) = START + nal

    /** csd-0 (e csd-1 no H.264) a partir de um quadro-chave. Null se não houver parâmetros. */
    fun csd(keyFrame: ByteArray, hevc: Boolean): List<ByteArray>? {
        val nals = split(keyFrame)
        return if (hevc) {
            val params = nals.filter { ((it[0].toInt() shr 1) and 0x3F) in 32..34 }
            if (params.isEmpty()) null else listOf(params.fold(ByteArray(0)) { acc, n -> acc + withStart(n) })
        } else {
            val sps = nals.firstOrNull { (it[0].toInt() and 0x1F) == 7 }
            val pps = nals.firstOrNull { (it[0].toInt() and 0x1F) == 8 }
            if (sps == null || pps == null) null else listOf(withStart(sps), withStart(pps))
        }
    }
}

/** Decodificador G.711 A-law → PCM 16 bits (g711.c da Sun). */
object Alaw {
    private val table = ShortArray(256) { decode(it) }

    private fun decode(value: Int): Short {
        var a = value xor 0x55
        var t = (a and 0x0F) shl 4
        val seg = (a and 0x70) shr 4
        when (seg) {
            0 -> t += 8
            1 -> t += 0x108
            else -> {
                t += 0x108
                t = t shl (seg - 1)
            }
        }
        a = if ((a and 0x80) != 0) t else -t
        return a.toShort()
    }

    fun toPcm(alaw: ByteArray): ShortArray = ShortArray(alaw.size) { table[alaw[it].toInt() and 0xFF] }
}
