package com.odorizzi.olhovivo.netip

import org.json.JSONArray
import org.json.JSONObject
import java.io.BufferedInputStream
import java.io.Closeable
import java.io.DataInputStream
import java.io.IOException
import java.io.OutputStream
import java.net.InetSocketAddress
import java.net.Socket
import java.nio.ByteBuffer
import java.nio.ByteOrder
import java.security.MessageDigest
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale
import java.util.Timer
import java.util.TimerTask

class NetipException(val code: Int, message: String) : IOException(message)

/**
 * Protocolo nativo das câmeras Xiongmai (ICSee, Xmeye e muitas "genéricas"),
 * na porta TCP 34567. É o mesmo que o app ICSee usa: uma conexão fixa, então
 * os comandos de PTZ chegam na hora, e dá acesso a todas as configurações da
 * câmera (imagem, visão noturna, alarme, gravação, codificação...).
 *
 * Referência: documentação do protocolo e a biblioteca python-dvr (MIT).
 *
 * Todas as funções bloqueiam: chame fora da thread principal.
 */
class NetipClient(
    val host: String,
    val user: String,
    private val pass: String,
    val port: Int = DEFAULT_PORT,
    /** false na conexão de fala, que tem uma thread própria lendo tudo. */
    private val readReplies: Boolean = true,
    /**
     * Fora de casa pela nuvem P2P: os mesmos comandos JSON vão pelo SDK da
     * JFTech, então todas as funções e ajustes funcionam igual ao Wi-Fi.
     */
    private val cloud: com.odorizzi.olhovivo.data.Camera? = null
) : Closeable {

    private var socket: Socket? = null
    private var input: DataInputStream? = null
    private var output: OutputStream? = null
    private val lock = Any()
    private var session = 0
    private var sequence = 0
    private var keepAliveTimer: Timer? = null

    @Volatile
    var closed = false
        private set

    val connected: Boolean get() = if (cloud != null) !closed else socket?.isConnected == true && !closed

    val sessionId: String get() = String.format(Locale.US, "0x%08X", session)

    /** Conecta e faz login. Lança [NetipException] com a mensagem certa (senha errada etc.). */
    fun connect(timeoutMs: Int = 4_000) {
        if (cloud != null) {
            if (!com.odorizzi.olhovivo.p2p.Cloud.loginBlocking(cloud)) {
                throw NetipException(101, "Não conectou pela nuvem (código ${com.odorizzi.olhovivo.p2p.Cloud.lastError})")
            }
            return
        }
        val s = Socket()
        s.receiveBufferSize = 512 * 1024
        s.connect(InetSocketAddress(host, port), timeoutMs)
        s.soTimeout = 8_000
        s.tcpNoDelay = true
        socket = s
        input = DataInputStream(BufferedInputStream(s.getInputStream(), 64 * 1024))
        output = s.getOutputStream()

        val login = JSONObject()
            .put("EncryptType", "MD5")
            .put("LoginType", "DVRIP-Web")
            .put("PassWord", sofiaHash(pass))
            .put("UserName", user)
        val reply = try {
            sendAndRead(LOGIN, login)
        } catch (e: IOException) {
            close()
            throw e
        }
        val ret = reply.optInt("Ret", 101)
        if (ret !in OK_CODES) {
            close()
            throw NetipException(ret, message(ret))
        }
        session = reply.optString("SessionID").removePrefix("0x").removePrefix("0X").toLongOrNull(16)?.toInt() ?: 0
        val alive = reply.optInt("AliveInterval", 20).coerceIn(5, 60)
        startKeepAlive(alive)
    }

    private fun startKeepAlive(seconds: Int) {
        keepAliveTimer?.cancel()
        keepAliveTimer = Timer("netip-keepalive", true).apply {
            schedule(object : TimerTask() {
                override fun run() {
                    try {
                        val body = JSONObject().put("Name", "KeepAlive").put("SessionID", sessionId)
                        if (readReplies) sendAndRead(KEEP_ALIVE, body) else send(KEEP_ALIVE, body)
                    } catch (_: Exception) {
                        close()
                    }
                }
            }, seconds * 1_000L, seconds * 1_000L)
        }
    }

    // ---------------- Comandos genéricos ----------------

    /** Envia {"Name": name, name: value} e devolve a resposta inteira. */
    fun command(name: String, code: Int, value: Any? = null): JSONObject {
        val body = JSONObject().put("Name", name).put("SessionID", sessionId)
        if (value != null) body.put(name, value)
        return sendAndRead(code, body)
    }

    /** Lê uma configuração (ex.: "Camera", "Detect", "Simplify.Encode"). Null se a câmera não tiver. */
    fun getConfig(name: String, code: Int = CONFIG_GET): Any? {
        val reply = command(name, code)
        val ret = reply.optInt("Ret", 101)
        if (ret !in OK_CODES) return null
        return reply.opt(name)
    }

    /** Grava uma configuração. Lança [NetipException] se a câmera recusar. */
    fun setConfig(name: String, value: Any, code: Int = CONFIG_SET) {
        val reply = command(name, code, value)
        val ret = reply.optInt("Ret", 101)
        if (ret !in OK_CODES) throw NetipException(ret, message(ret))
    }

    fun systemInfo(): JSONObject? = getConfig("SystemInfo", SYSINFO) as? JSONObject
    fun storageInfo(): JSONArray? = getConfig("StorageInfo", SYSINFO) as? JSONArray
    fun systemFunction(): JSONObject? = getConfig("SystemFunction", ABILITY) as? JSONObject

    // ---------------- PTZ ----------------

    /**
     * Movimento contínuo: [start] = true começa a mover, false para.
     * Comandos: DirectionUp/Down/Left/Right, ZoomTile (aproximar), ZoomWide (afastar).
     */
    fun ptz(command: String, start: Boolean, step: Int = 5, channel: Int = 0, preset: Int? = null) {
        command("OPPTZControl", PTZ, ptzBody(command, start, step, channel, preset))
    }
    // ---------------- Sistema ----------------

    fun time(): String = command("OPTimeQuery", TIME_QUERY).optString("OPTimeQuery")

    fun setTime(date: Date = Date()) {
        val text = SimpleDateFormat("yyyy-MM-dd HH:mm:ss", Locale.US).format(date)
        val reply = command("OPTimeSetting", SYSMANAGER, text)
        val ret = reply.optInt("Ret", 101)
        if (ret !in OK_CODES) throw NetipException(ret, message(ret))
    }

    /**
     * Reinicia. A câmera só reinicia uns 10 s depois de responder e CANCELA se
     * a conexão cair antes disso, então a conexão fica aberta até ela sair.
     */
    fun reboot() {
        val reply = command("OPMachine", SYSMANAGER, JSONObject().put("Action", "Reboot"))
        val ret = reply.optInt("Ret", 101)
        if (ret !in OK_CODES) throw NetipException(ret, message(ret))
        keepAliveTimer?.cancel()
        val end = System.currentTimeMillis() + 15_000
        runCatching {
            socket?.soTimeout = 1_000
            while (System.currentTimeMillis() < end) {
                try {
                    if (input?.read() == -1) break
                } catch (_: java.net.SocketTimeoutException) {
                    // ainda ligada: continua esperando
                }
            }
        }
        close()
    }

    // ---------------- Fala (celular → câmera) ----------------

    private val audioFormat: JSONObject
        get() = JSONObject()
            .put("BitRate", 128)
            .put("EncodeType", "G711_ALAW")
            .put("SampleBit", 8)
            .put("SampleRate", 8)

    /** Abre o canal de fala. Use numa conexão só para isso (readReplies = false depois). */
    fun talkStart() {
        var reply = command("OPTalk", TALK_REQ, JSONObject().put("Action", "Claim").put("AudioFormat", audioFormat))
        if (reply.optInt("Ret", 101) !in OK_CODES) {
            reply = command("OPTalk", TALK_CLAIM, JSONObject().put("Action", "Claim").put("AudioFormat", audioFormat))
        }
        val claimRet = reply.optInt("Ret", 101)
        if (claimRet !in OK_CODES && claimRet != 503) throw NetipException(claimRet, message(claimRet))
        val start = command("OPTalk", TALK_REQ, JSONObject().put("Action", "Start").put("AudioFormat", audioFormat))
        val ret = start.optInt("Ret", 101)
        if (ret !in OK_CODES && ret != 503) throw NetipException(ret, message(ret))
    }

    /** Envia um pedaço de áudio G.711 A-law 8 kHz (de preferência 320 bytes = 40 ms). */
    fun talkSend(alaw: ByteArray) {
        val frame = ByteBuffer.allocate(8 + alaw.size).order(ByteOrder.LITTLE_ENDIAN)
        frame.put(0x00).put(0x00).put(0x01).put(0xFA.toByte())
        frame.put(0x0E) // G711A
        frame.put(0x02) // 8 kHz
        frame.putShort(alaw.size.toShort())
        frame.put(alaw)
        writePacket(TALK_DATA, frame.array())
    }

    fun talkStop() {
        runCatching {
            send(TALK_REQ, JSONObject().put("Name", "OPTalk").put("SessionID", sessionId)
                .put("OPTalk", JSONObject().put("Action", "Stop").put("AudioFormat", audioFormat)))
        }
    }

    /** Lê e descarta tudo que a câmera mandar (usado pela conexão de fala). */
    fun drainForever() {
        val inp = input ?: return
        val buf = ByteArray(4096)
        runCatching {
            socket?.soTimeout = 0
            while (!closed) {
                if (inp.read(buf) < 0) break
            }
        }
    }

    // ---------------- Vídeo ao vivo (OPMonitor) ----------------

    /**
     * Pede o vídeo ao vivo nesta conexão ("Main" = principal, "Extra1" = leve).
     * Depois disso, chame [readPacket] em laço: os dados chegam com id 1412.
     */
    fun monitorStart(streamType: String, channel: Int = 0) {
        val params = JSONObject()
            .put("Channel", channel)
            .put("CombinMode", "NONE")
            .put("StreamType", streamType)
            .put("TransMode", "TCP")
        val claim = command("OPMonitor", MONITOR_CLAIM, JSONObject().put("Action", "Claim").put("Parameter", params))
        val ret = claim.optInt("Ret", 101)
        if (ret !in OK_CODES) throw NetipException(ret, message(ret))
        send(
            MONITOR_REQ,
            JSONObject().put("Name", "OPMonitor").put("SessionID", sessionId)
                .put("OPMonitor", JSONObject().put("Action", "Start").put("Parameter", params))
        )
    }

    fun setReadTimeout(ms: Int) {
        socket?.soTimeout = ms
    }

    /** Um pacote cru: id da mensagem e dados. */
    fun readPacket(): Pair<Int, ByteArray> {
        if (cloud != null) throw IOException("Não disponível pela nuvem")
        val inp = input ?: throw IOException("Sem conexão com a câmera")
        val header = ByteArray(20)
        inp.readFully(header)
        val bb = ByteBuffer.wrap(header).order(ByteOrder.LITTLE_ENDIAN)
        val id = bb.getShort(14).toInt() and 0xFFFF
        val len = bb.getInt(16)
        if (len < 0 || len > 16 * 1024 * 1024) throw IOException("Pacote inválido da câmera")
        val data = ByteArray(len)
        inp.readFully(data)
        return id to data
    }

    // ---------------- Gravações do cartão ----------------

    /** Lista vídeos ("h264") ou fotos ("jpg") do cartão entre duas datas "yyyy-MM-dd HH:mm:ss". */
    fun findFiles(begin: String, end: String, type: String = "h264", channel: Int = 0): List<JSONObject> {
        val result = mutableListOf<JSONObject>()
        var from = begin
        repeat(8) {
            val query = JSONObject()
                .put("BeginTime", from)
                .put("Channel", channel)
                .put("DriverTypeMask", "0x0000FFFF")
                .put("EndTime", end)
                .put("Event", "*")
                .put("StreamType", "0x00000000")
                .put("Type", type)
            val reply = command("OPFileQuery", FILE_QUERY, query)
            if (reply.optInt("Ret", 101) != 100) return result
            val arr = reply.optJSONArray("OPFileQuery") ?: return result
            val before = result.size
            for (i in 0 until arr.length()) {
                val f = arr.optJSONObject(i) ?: continue
                if (result.none { it.optString("FileName") == f.optString("FileName") }) result.add(f)
            }
            if (arr.length() < 64 || result.size == before) return result
            from = arr.optJSONObject(arr.length() - 1)?.optString("BeginTime") ?: return result
        }
        return result
    }

    /**
     * Baixa um arquivo do cartão (formato de quadros da câmera) para [out].
     * Use uma conexão só para isso.
     */
    fun download(file: JSONObject, out: java.io.OutputStream, onBytes: (Long) -> Unit) {
        val name = file.optString("FileName")
        val begin = file.optString("BeginTime")
        val end = file.optString("EndTime")
        fun param() = JSONObject()
            .put("PlayMode", "ByName")
            .put("FileName", name)
            .put("StreamType", 0)
            .put("Value", 0)
            .put("TransMode", "TCP")
        fun body(action: String) = JSONObject().put("Name", "OPPlayBack").put("SessionID", sessionId)
            .put("OPPlayBack", JSONObject().put("Action", action).put("Parameter", param()).put("StartTime", begin).put("EndTime", end))

        val claim = command("OPPlayBack", PLAY_CLAIM, JSONObject().put("Action", "Claim").put("Parameter", param())
            .put("StartTime", begin).put("EndTime", end))
        val ret = claim.optInt("Ret", 101)
        if (ret !in OK_CODES) throw NetipException(ret, message(ret))
        send(PLAY_REQ, body("DownloadStart"))
        setReadTimeout(15_000)
        var total = 0L
        try {
            while (true) {
                val (id, data) = readPacket()
                when (id) {
                    DOWNLOAD_DATA, PLAY_DATA -> {
                        if (data.isEmpty()) break
                        out.write(data)
                        total += data.size
                        onBytes(total)
                    }
                    PLAY_EOF -> break
                    PLAY_REQ + 1 -> {
                        val r = runCatching { parse(data).optInt("Ret", 100) }.getOrDefault(100)
                        if (r !in OK_CODES) throw NetipException(r, message(r))
                    }
                    else -> Unit
                }
            }
        } catch (e: java.net.SocketTimeoutException) {
            if (total == 0L) throw e
        }
        runCatching { send(PLAY_REQ, body("DownloadStop")) }
    }

    /** Apaga todas as gravações do cartão (formata a parte de dados). */
    fun clearCard() {
        val reply = command("OPStorageManager", DISK_MANAGER,
            JSONObject().put("Action", "Clear").put("PartNo", 0).put("SerialNo", 0).put("Type", "Data"))
        val ret = reply.optInt("Ret", 101)
        if (ret !in OK_CODES) throw NetipException(ret, message(ret))
    }

    /**
     * Foto do momento (JPEG), pedida à câmera sem abrir vídeo. Null se a
     * câmera não souber tirar foto por este comando. Só na rede (não pela nuvem).
     */
    fun snapshot(channel: Int = 0): ByteArray? = synchronized(lock) {
        if (cloud != null) return null
        send(SNAP_REQ, JSONObject().put("Name", "OPSNAP").put("SessionID", sessionId)
            .put("OPSNAP", JSONObject().put("Channel", channel)))
        val inp = input ?: throw IOException("Sem conexão com a câmera")
        repeat(16) {
            val header = ByteArray(20)
            inp.readFully(header)
            val bb = ByteBuffer.wrap(header).order(ByteOrder.LITTLE_ENDIAN)
            val replyId = bb.getShort(14).toInt() and 0xFFFF
            val len = bb.getInt(16)
            if (len < 0 || len > 8 * 1024 * 1024) throw IOException("Resposta inválida da câmera")
            val data = ByteArray(len)
            inp.readFully(data)
            if (replyId == SNAP_REQ + 1 || replyId == SNAP_REQ) {
                val start = (0 until minOf(data.size - 1, 64)).firstOrNull {
                    data[it] == 0xFF.toByte() && data[it + 1] == 0xD8.toByte()
                } ?: return null
                return if (start == 0) data else data.copyOfRange(start, data.size)
            }
        }
        return null
    }

    // ---------------- Baixo nível ----------------

    fun send(msgId: Int, body: JSONObject) {
        if (cloud != null) {
            val name = body.optString("Name")
            com.odorizzi.olhovivo.p2p.Cloud.request(cloud.serial, msgId, name, body, waitReply = false)
            return
        }
        writePacket(msgId, body.toString().toByteArray(Charsets.UTF_8) + byteArrayOf(0x0A, 0x00))
    }

    private fun writePacket(msgId: Int, payload: ByteArray) {
        val out = output ?: throw IOException("Sem conexão com a câmera")
        val buf = ByteBuffer.allocate(20 + payload.size).order(ByteOrder.LITTLE_ENDIAN)
        buf.put(0xFF.toByte()).put(0).put(0).put(0)
        synchronized(this) {
            buf.putInt(session)
            buf.putInt(sequence++)
            buf.put(0).put(0)
            buf.putShort(msgId.toShort())
            buf.putInt(payload.size)
            buf.put(payload)
            out.write(buf.array())
            out.flush()
        }
    }

    private fun sendAndRead(msgId: Int, body: JSONObject): JSONObject = synchronized(lock) {
        if (cloud != null) {
            return com.odorizzi.olhovivo.p2p.Cloud.request(cloud.serial, msgId, body.optString("Name"), body)
                ?: throw IOException("A câmera não respondeu pela nuvem")
        }
        send(msgId, body)
        val inp = input ?: throw IOException("Sem conexão com a câmera")
        // A câmera pode intercalar alarmes: espera a resposta deste pedido (id + 1).
        repeat(16) {
            val header = ByteArray(20)
            inp.readFully(header)
            val bb = ByteBuffer.wrap(header).order(ByteOrder.LITTLE_ENDIAN)
            val replyId = bb.getShort(14).toInt() and 0xFFFF
            val len = bb.getInt(16)
            if (len < 0 || len > 8 * 1024 * 1024) throw IOException("Resposta inválida da câmera")
            val data = ByteArray(len)
            inp.readFully(data)
            if (replyId == msgId + 1 || replyId == msgId) return parse(data)
        }
        throw IOException("A câmera não respondeu ao comando")
    }

    override fun close() {
        if (closed) return
        closed = true
        keepAliveTimer?.cancel()
        runCatching { socket?.close() }
    }

    companion object {
        /** {"Command": ..., "Parameter": {...}} do OPPTZControl. */
        fun ptzBody(command: String, start: Boolean, step: Int = 5, channel: Int = 0, preset: Int? = null): JSONObject {
            val param = JSONObject()
                .put("AUX", JSONObject().put("Number", 0).put("Status", "On"))
                .put("Channel", channel)
                .put("MenuOpts", "Enter")
                .put("POINT", JSONObject().put("bottom", 0).put("left", 0).put("right", 0).put("top", 0))
                .put("Pattern", "SetBegin")
                .put("Preset", preset ?: if (start) 65535 else -1)
                .put("Step", step)
                .put("Tour", if (command.contains("Tour")) 1 else 0)
            return JSONObject().put("Command", command).put("Parameter", param)
        }

        const val DEFAULT_PORT = 34567

        const val LOGIN = 1000
        const val KEEP_ALIVE = 1006
        const val SYSINFO = 1020
        const val CONFIG_SET = 1040
        const val CONFIG_GET = 1042
        const val ABILITY = 1360
        const val PTZ = 1400
        const val TALK_REQ = 1430
        const val TALK_DATA = 1432
        const val TALK_CLAIM = 1434
        const val SYSMANAGER = 1450
        const val TIME_QUERY = 1452
        const val MONITOR_REQ = 1410
        const val MONITOR_DATA = 1412
        const val MONITOR_CLAIM = 1413
        const val PLAY_REQ = 1420
        const val PLAY_DATA = 1422
        const val PLAY_EOF = 1423
        const val PLAY_CLAIM = 1424
        const val DOWNLOAD_DATA = 1426
        const val FILE_QUERY = 1440
        const val DISK_MANAGER = 1460
        const val SNAP_REQ = 1560

        private val OK_CODES = setOf(100, 150, 515)

        fun message(code: Int): String = when (code) {
            101 -> "Erro desconhecido na câmera"
            102 -> "A câmera não suporta essa função"
            103 -> "Pedido não aceito pela câmera"
            104, 207 -> "Este usuário já está conectado"
            105 -> "Sessão expirada, tente de novo"
            106, 203 -> "Usuário ou senha incorretos"
            205 -> "Usuário bloqueado por excesso de tentativas. Espere alguns minutos."
            206 -> "Usuário bloqueado na câmera"
            208 -> "Usuário não existe"
            503 -> "A fala já está aberta"
            504 -> "A fala não está aberta"
            607 -> "Precisa reiniciar a câmera para aplicar"
            else -> "A câmera respondeu com erro $code"
        }

        /** Hash de senha das câmeras Xiongmai: MD5 reduzido a 8 caracteres. */
        fun sofiaHash(password: String): String {
            val md5 = MessageDigest.getInstance("MD5").digest(password.toByteArray(Charsets.UTF_8))
            val chars = "0123456789ABCDEFGHIJKLMNOPQRSTUVWXYZabcdefghijklmnopqrstuvwxyz"
            return buildString {
                for (i in 0 until 8) {
                    val n = ((md5[2 * i].toInt() and 0xFF) + (md5[2 * i + 1].toInt() and 0xFF)) % 62
                    append(chars[n])
                }
            }
        }

        fun parse(data: ByteArray): JSONObject {
            var end = data.size
            while (end > 0 && (data[end - 1].toInt() == 0 || data[end - 1].toInt() == 0x0A)) end--
            val raw = String(data, 0, end, Charsets.UTF_8)
            val clean = buildString(raw.length) {
                raw.forEach { c -> if (c >= ' ' || c == '\t' || c == '\n' || c == '\r') append(c) }
            }
            val start = clean.indexOf('{')
            if (start < 0) return JSONObject().put("Ret", 101)
            return JSONObject(clean.substring(start))
        }

        /** "0x0A01A8C0" (little-endian) → "192.168.1.10". */
        fun hexIp(hex: String): String {
            val v = hex.removePrefix("0x").removePrefix("0X").toLongOrNull(16) ?: return hex
            return listOf(v and 0xFF, (v shr 8) and 0xFF, (v shr 16) and 0xFF, (v shr 24) and 0xFF).joinToString(".")
        }
    }
}
