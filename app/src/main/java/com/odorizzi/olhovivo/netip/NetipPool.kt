package com.odorizzi.olhovivo.netip

import android.annotation.SuppressLint
import android.media.AudioFormat
import android.media.AudioRecord
import android.media.MediaRecorder
import com.odorizzi.olhovivo.data.Brand
import com.odorizzi.olhovivo.data.Camera
import com.odorizzi.olhovivo.discovery.NetworkDiscovery
import com.odorizzi.olhovivo.net.Reach
import com.odorizzi.olhovivo.onvif.OnvifClient
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.channels.Channel
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext

/**
 * Uma conexão NETIP por câmera, reaproveitada pela tela da câmera, pelo PTZ
 * e pelas configurações. Reconecta sozinha se cair.
 */
object NetipPool {
    private val clients = mutableMapOf<String, NetipClient>()
    private val mutex = Mutex()

    /** A câmera fala o protocolo nativo? (ICSee/Xmeye, ou porta 34567 aberta) */
    suspend fun supports(camera: Camera): Boolean = withContext(Dispatchers.IO) {
        val target = Reach.resolveNow(camera)
        target.isCloudView || NetworkDiscovery.isOpen(target.host, target.netipPort, 800)
    }

    fun likely(camera: Camera): Boolean =
        camera.brand == Brand.ICSEE || camera.brand == Brand.XMEYE || camera.onvifPort == 8899

    /**
     * Conexão nova (não compartilhada) já no endereço certo: rede de casa ou,
     * fora dela, o endereço externo configurado. Bloqueia: use fora da thread principal.
     */
    fun newClient(camera: Camera, readReplies: Boolean = true): NetipClient {
        val target = Reach.resolveNow(camera)
        return NetipClient(target.host, camera.username.ifBlank { "admin" }, camera.password,
            port = target.netipPort, readReplies = readReplies,
            cloud = target.takeIf { it.isCloudView })
    }

    suspend fun get(camera: Camera): NetipClient = withContext(Dispatchers.IO) {
        mutex.withLock {
            clients[camera.id]?.takeIf { it.connected }?.let { return@withLock it }
            clients.remove(camera.id)?.close()
            val c = newClient(camera)
            c.connect()
            clients[camera.id] = c
            c
        }
    }

    /** Roda um bloco com a conexão; se ela tiver caído, reconecta e tenta mais uma vez. */
    suspend fun <T> use(camera: Camera, block: (NetipClient) -> T): T = withContext(Dispatchers.IO) {
        try {
            block(get(camera))
        } catch (e: NetipException) {
            throw e
        } catch (e: Exception) {
            mutex.withLock { clients.remove(camera.id)?.close() }
            block(get(camera))
        }
    }

    suspend fun release(cameraId: String) {
        mutex.withLock { clients.remove(cameraId)?.close() }
    }
}

/**
 * PTZ sem atraso: os comandos entram numa fila e são enviados em ordem por uma
 * única conexão já aberta (como o app ICSee faz). Assim o "parar" nunca chega
 * antes do "mover", que era o que dava as travadas.
 *
 * A velocidade vem de [speed] (1 a 8; o padrão é a metade, 4).
 */
class PtzController(private val camera: Camera, parent: CoroutineScope) {

    private sealed interface Cmd {
        data class Move(val netip: String, val x: Float, val y: Float, val zoom: Float) : Cmd
        data object Stop : Cmd
        data class Tour(val start: Boolean) : Cmd
        data class Preset(val action: String, val number: Int) : Cmd
    }

    /** 1 (devagar) a 8 (rápido). */
    @Volatile
    var speed: Int = camera.ptzSpeed.coerceIn(1, 8)

    private val scope = CoroutineScope(parent.coroutineContext + SupervisorJob() + Dispatchers.IO)
    private val queue = Channel<Cmd>(Channel.UNLIMITED)
    private var lastNetip: String? = null
    private var onvif: OnvifClient? = null
    private var useNetip = NetipPool.likely(camera)
    /** Fora de casa pela nuvem P2P: os mesmos comandos, enviados pelo SDK. */
    private val cloud = camera.isCloudView
    private val worker: Job

    init {
        worker = scope.launch {
            // Já deixa a conexão pronta antes do primeiro toque.
            runCatching { prepare() }
            for (cmd in queue) {
                if (!isActive) break
                runCatching { run(cmd) }
            }
        }
    }

    private suspend fun prepare() {
        if (cloud) return
        if (useNetip) {
            useNetip = runCatching { NetipPool.get(camera) }.isSuccess
        }
        if (!useNetip && camera.hasPtz) {
            onvif = OnvifClient(camera.host, camera.onvifPort, camera.username, camera.password).also { it.connect() }
        }
    }

    private suspend fun run(cmd: Cmd) {
        val step = speed.coerceIn(1, 8)
        if (cloud) {
            val sn = camera.serial
            fun send(command: String, start: Boolean, preset: Int? = null) =
                com.odorizzi.olhovivo.p2p.Cloud.command(sn, NetipClient.PTZ, "OPPTZControl", NetipClient.ptzBody(command, start, step, preset = preset))
            when (cmd) {
                is Cmd.Move -> { lastNetip = cmd.netip; send(cmd.netip, true) }
                Cmd.Stop -> send(lastNetip ?: "DirectionUp", false)
                is Cmd.Tour -> send(if (cmd.start) "StartTour" else "StopTour", cmd.start)
                is Cmd.Preset -> send(cmd.action, true, cmd.number)
            }
            return
        }
        if (useNetip) {
            when (cmd) {
                is Cmd.Move -> {
                    lastNetip = cmd.netip
                    NetipPool.use(camera) { it.ptz(cmd.netip, start = true, step = step) }
                }
                Cmd.Stop -> {
                    val last = lastNetip ?: "DirectionUp"
                    NetipPool.use(camera) { it.ptz(last, start = false, step = step) }
                }
                is Cmd.Tour -> NetipPool.use(camera) { it.ptz(if (cmd.start) "StartTour" else "StopTour", start = cmd.start) }
                is Cmd.Preset -> NetipPool.use(camera) { it.ptz(cmd.action, start = true, step = step, preset = cmd.number) }
            }
        } else {
            val client = onvif ?: return
            val v = step / 8f
            when (cmd) {
                is Cmd.Move -> client.move(camera.ptzUrl, camera.profileToken, cmd.x * v, cmd.y * v, cmd.zoom * v)
                Cmd.Stop -> client.stop(camera.ptzUrl, camera.profileToken)
                is Cmd.Tour -> Unit
                is Cmd.Preset -> when (cmd.action) {
                    "SetPreset" -> client.setPreset(camera.ptzUrl, camera.profileToken, cmd.number)
                    "GotoPreset" -> client.gotoPreset(camera.ptzUrl, camera.profileToken, cmd.number)
                    else -> client.removePreset(camera.ptzUrl, camera.profileToken, cmd.number)
                }
            }
        }
    }

    /**
     * Nestas câmeras o comando nativo "DirectionLeft" gira para o lado oposto
     * do que se vê na tela; por isso a seta da esquerda manda "DirectionRight".
     * As opções "Inverter" da câmera trocam de novo, se algum modelo for diferente.
     */
    private fun pan(toLeft: Boolean) {
        val left = toLeft xor camera.ptzInvertX
        queue.trySend(Cmd.Move(if (left) "DirectionRight" else "DirectionLeft", if (left) -1f else 1f, 0f, 0f))
    }

    private fun tilt(toUp: Boolean) {
        val up = toUp xor camera.ptzInvertY
        queue.trySend(Cmd.Move(if (up) "DirectionUp" else "DirectionDown", 0f, if (up) 1f else -1f, 0f))
    }

    fun up() = tilt(true)
    fun down() = tilt(false)
    fun left() = pan(true)
    fun right() = pan(false)
    /** Zoom óptico (só câmeras com lente motorizada). */
    fun zoomIn() = queue.trySend(Cmd.Move("ZoomTile", 0f, 0f, 1f))
    fun zoomOut() = queue.trySend(Cmd.Move("ZoomWide", 0f, 0f, -1f))
    fun stop() = queue.trySend(Cmd.Stop)
    fun tour(start: Boolean) = queue.trySend(Cmd.Tour(start))

    /** Posições salvas (presets), pelo número. */
    fun savePreset(number: Int) = queue.trySend(Cmd.Preset("SetPreset", number))
    fun gotoPreset(number: Int) = queue.trySend(Cmd.Preset("GotoPreset", number))
    fun clearPreset(number: Int) = queue.trySend(Cmd.Preset("ClearPreset", number))

    fun close() {
        queue.close()
        worker.cancel()
    }
}

/**
 * Fala do celular para a câmera (o "telefone" do ICSee). Abre uma conexão só
 * para isso, grava o microfone a 8 kHz e manda em G.711 A-law, o formato que
 * essas câmeras aceitam.
 */
class TalkSession(private val camera: Camera) {

    @Volatile
    private var running = false
    private var client: NetipClient? = null
    private var recorder: AudioRecord? = null

    /** Precisa da permissão RECORD_AUDIO já concedida. Bloqueia: chame fora da thread principal. */
    @SuppressLint("MissingPermission")
    /** Fora de casa pela nuvem: a fala vai pelo SDK. */
    private var viaCloud = false

    fun start() {
        val target = Reach.resolveNow(camera)
        if (target.isCloudView) {
            if (!com.odorizzi.olhovivo.p2p.Cloud.talkStart(target)) throw IllegalStateException("Não deu para falar pela nuvem")
            viaCloud = true
            running = true
            return
        }
        viaCloud = false
        val c = NetipPool.newClient(camera, readReplies = false)
        c.connect()
        c.talkStart()
        client = c
        Thread({ c.drainForever() }, "talk-drain").apply { isDaemon = true }.start()

        val minBuf = AudioRecord.getMinBufferSize(8000, AudioFormat.CHANNEL_IN_MONO, AudioFormat.ENCODING_PCM_16BIT)
        val rec = AudioRecord(
            MediaRecorder.AudioSource.VOICE_COMMUNICATION, 8000,
            AudioFormat.CHANNEL_IN_MONO, AudioFormat.ENCODING_PCM_16BIT, maxOf(minBuf, 640 * 4)
        )
        if (rec.state != AudioRecord.STATE_INITIALIZED) {
            rec.release()
            c.talkStop()
            c.close()
            throw IllegalStateException("Microfone indisponível")
        }
        recorder = rec
        running = true
        rec.startRecording()
        Thread({
            val pcm = ShortArray(320) // 40 ms
            while (running) {
                val n = rec.read(pcm, 0, pcm.size)
                if (n <= 0) continue
                val alaw = ByteArray(n)
                for (i in 0 until n) alaw[i] = linearToAlaw(pcm[i].toInt())
                runCatching { c.talkSend(alaw) }.onFailure { running = false }
            }
        }, "talk-mic").apply { isDaemon = true }.start()
    }

    fun stop() {
        if (viaCloud) {
            viaCloud = false
            running = false
            com.odorizzi.olhovivo.p2p.Cloud.talkStop()
            return
        }
        running = false
        runCatching { recorder?.stop() }
        runCatching { recorder?.release() }
        recorder = null
        client?.talkStop()
        client?.close()
        client = null
    }

    companion object {
        private val SEG_END = intArrayOf(0x1F, 0x3F, 0x7F, 0xFF, 0x1FF, 0x3FF, 0x7FF, 0xFFF)

        /** Codificador G.711 A-law (ITU-T, mesmo algoritmo do g711.c da Sun), PCM 16 bits → 8 bits. */
        fun linearToAlaw(sample: Int): Byte {
            var pcm = sample shr 3
            val mask: Int
            if (pcm >= 0) {
                mask = 0xD5
            } else {
                mask = 0x55
                pcm = -pcm - 1
            }
            var seg = 0
            while (seg < 8 && pcm > SEG_END[seg]) seg++
            if (seg >= 8) return (0x7F xor mask).toByte()
            val aval = (seg shl 4) or (if (seg < 2) (pcm shr 1) and 0x0F else (pcm shr seg) and 0x0F)
            return (aval xor mask).toByte()
        }
    }
}
