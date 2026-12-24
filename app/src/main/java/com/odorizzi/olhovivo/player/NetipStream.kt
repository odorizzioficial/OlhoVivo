package com.odorizzi.olhovivo.player

import android.media.AudioAttributes
import android.media.AudioFormat
import android.media.AudioTrack
import android.media.MediaCodec
import android.media.MediaFormat
import android.os.Build
import android.os.Handler
import android.os.Looper
import android.view.Surface
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import com.odorizzi.olhovivo.data.Camera
import com.odorizzi.olhovivo.netip.Alaw
import com.odorizzi.olhovivo.netip.Nal
import com.odorizzi.olhovivo.netip.NetipClient
import com.odorizzi.olhovivo.netip.NetipException
import com.odorizzi.olhovivo.netip.XmFrame
import com.odorizzi.olhovivo.netip.XmFrameParser
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import java.nio.ByteBuffer

/**
 * Vídeo ao vivo pelo protocolo nativo das câmeras ICSee/Xmeye — o mesmo
 * caminho do app ICSee. Os quadros chegam pela conexão TCP e vão direto para
 * o decodificador de hardware, que mostra cada quadro assim que fica pronto:
 * sem buffer de rede, sem esperar relógio. Resultado: imagem que acompanha o
 * PTZ sem travar e atraso mínimo.
 *
 * [streamType]: "Main" (máxima) ou "Extra1" (leve).
 */
class NetipStream(
    private val camera: Camera,
    private val streamType: String,
    muted: Boolean,
    private val scope: CoroutineScope
) : CameraStream {

    override val url: String = "netip://${camera.host}/$streamType"

    private var _status by mutableStateOf(LiveStatus.CONNECTING)
    private var _resolution by mutableStateOf("")
    private var _error by mutableStateOf("")
    private var _w by mutableIntStateOf(0)
    private var _h by mutableIntStateOf(0)
    override val status: LiveStatus get() = _status
    override val resolution: String get() = _resolution
    override val errorMessage: String get() = _error
    override val videoWidth: Int get() = _w
    override val videoHeight: Int get() = _h

    /** true depois do primeiro quadro na tela (usado para cair para RTSP se nunca abrir). */
    var everLive = false
        private set

    private val main = Handler(Looper.getMainLooper())
    private val appContext: android.content.Context get() = com.odorizzi.olhovivo.p2p.Cloud.appContext

    @Volatile private var surface: Surface? = null

    /**
     * Modo "só imagens" (Vigia com IA): sem tela, cada quadro decodificado vai
     * para [imageSink] (YUV_420_888). A imagem é fechada logo depois.
     */
    @Volatile var imageSink: ((android.media.Image) -> Unit)? = null
    private var reader: android.media.ImageReader? = null
    private var readerThread: android.os.HandlerThread? = null

    private fun imageSurface(w: Int, h: Int): Surface? {
        val sink = imageSink ?: return null
        reader?.let { r -> if (r.width == w && r.height == h) return r.surface }
        runCatching { reader?.close() }
        val t = readerThread ?: android.os.HandlerThread("netip-images").also { it.start(); readerThread = it }
        val r = android.media.ImageReader.newInstance(w, h, android.graphics.ImageFormat.YUV_420_888, 3)
        r.setOnImageAvailableListener({ ir ->
            val img = runCatching { ir.acquireLatestImage() }.getOrNull() ?: return@setOnImageAvailableListener
            try { sink(img) } catch (_: Throwable) { } finally { runCatching { img.close() } }
        }, android.os.Handler(t.looper))
        reader = r
        return r.surface
    }

    @Volatile private var muted = muted
    @Volatile private var released = false
    @Volatile private var generation = 0

    private var client: NetipClient? = null
    private var retryJob: Job? = null
    private var attempts = 0

    // Decodificador (mexido só pela thread de leitura, exceto setOutputSurface)
    @Volatile private var codec: MediaCodec? = null
    private var outputThread: Thread? = null
    private var codecHevc = false
    @Volatile private var needKey = true
    private var audio: AudioTrack? = null

    init {
        start()
    }

    private companion object {
        /** Quadros na fila antes de descartar (≈ 2 s a 30 fps). */
        const val MAX_QUEUE = 60
        /** Mais que isto ao chegar um quadro-chave = atrasado; recomeça dele. */
        const val LIVE_EDGE = 8
    }

    private fun post(block: () -> Unit) {
        main.post { if (!released) block() }
    }

    private fun start() {
        if (released) return
        val gen = ++generation
        Thread({ run(gen) }, "netip-video").apply { isDaemon = true }.start()
    }

    /** Fora de casa pela nuvem P2P: os quadros vêm do SDK, o resto é igual. */
    private fun runCloud(gen: Int, target: Camera) {
        var raw: com.odorizzi.olhovivo.p2p.CloudRaw? = null
        try {
            if (!com.odorizzi.olhovivo.p2p.Cloud.loginBlocking(target)) {
                throw NetipException(101, "Não conectou pela nuvem (código ${com.odorizzi.olhovivo.p2p.Cloud.lastError})")
            }
            if (gen != generation) return
            needKey = true
            val frames = java.util.concurrent.LinkedBlockingQueue<XmFrame>(MAX_QUEUE)
            val lastAt = java.util.concurrent.atomic.AtomicLong(System.currentTimeMillis())
            raw = com.odorizzi.olhovivo.p2p.CloudRaw(appContext, target, streamType == "Main") { frame ->
                lastAt.set(System.currentTimeMillis())
                when {
                    frame.isAudio -> playAudio(frame.data)
                    frame.isVideo -> {
                        if (frame.isKey && frames.size > LIVE_EDGE) frames.clear()
                        if (!frames.offer(frame)) {
                            frames.clear()
                            if (frame.isKey) frames.offer(frame) else needKey = true
                        }
                    }
                }
            }
            raw.start()
            val started = System.currentTimeMillis()
            while (gen == generation && !released) {
                val f = frames.poll(500, java.util.concurrent.TimeUnit.MILLISECONDS)
                if (f != null) handle(f, gen)
                val idle = System.currentTimeMillis() - lastAt.get()
                if (raw.failed != 0) throw NetipException(101, "Falha no vídeo pela nuvem (${raw.failed})")
                if (!everLive && System.currentTimeMillis() - started > 15_000) throw java.net.SocketTimeoutException()
                if (everLive && idle > 12_000) throw java.net.SocketTimeoutException()
            }
        } catch (e: Exception) {
            if (gen == generation && !released) {
                val msg = (e as? NetipException)?.message ?: "Sem sinal da câmera pela nuvem"
                post {
                    _status = LiveStatus.ERROR
                    _error = msg
                    scheduleRetry()
                }
            }
        } finally {
            raw?.stop()
            if (gen == generation || released) releaseCodec()
        }
    }

    private fun run(gen: Int) {
        val target = com.odorizzi.olhovivo.net.Reach.resolveNow(camera)
        if (target.isCloudView) {
            runCloud(gen, target)
            return
        }
        var c: NetipClient? = null
        try {
            c = com.odorizzi.olhovivo.netip.NetipPool.newClient(camera, readReplies = false)
            c.connect()
            if (gen != generation) return
            client = c
            c.monitorStart(streamType)
            c.setReadTimeout(10_000)
            val parser = XmFrameParser()
            needKey = true
            // A rede só lê e enfileira; outra thread decodifica. Assim o
            // decodificador nunca segura a leitura (sem engasgos nem atraso).
            val frames = java.util.concurrent.LinkedBlockingQueue<XmFrame>(MAX_QUEUE)
            val decoder = Thread({
                try {
                    while (gen == generation && !released) {
                        val f = frames.poll(500, java.util.concurrent.TimeUnit.MILLISECONDS) ?: continue
                        handle(f, gen)
                    }
                } catch (_: InterruptedException) {
                }
            }, "netip-decode").apply { isDaemon = true; priority = Thread.MAX_PRIORITY; start() }
            try {
                while (gen == generation && !released) {
                    val (id, data) = c.readPacket()
                    if (id != NetipClient.MONITOR_DATA || data.isEmpty()) continue
                    parser.feed(data) { frame ->
                        when {
                            frame.isAudio -> playAudio(frame.data)
                            frame.isVideo -> {
                                // Atrasou (rede ou celular lento): pula direto para o ao vivo.
                                if (frame.isKey && frames.size > LIVE_EDGE) frames.clear()
                                if (!frames.offer(frame)) {
                                    frames.clear()
                                    if (frame.isKey) frames.offer(frame) else needKey = true
                                }
                            }
                        }
                    }
                }
            } finally {
                decoder.interrupt()
            }
        } catch (e: Exception) {
            if (gen == generation && !released) {
                val msg = when (e) {
                    is NetipException -> e.message.orEmpty()
                    is java.net.SocketTimeoutException -> "A câmera parou de mandar imagem"
                    is java.net.ConnectException, is java.net.NoRouteToHostException -> "Câmera fora do ar ou em outra rede"
                    else -> "Sem sinal da câmera"
                }
                post {
                    _status = LiveStatus.ERROR
                    _error = msg
                    scheduleRetry()
                }
            }
        } finally {
            runCatching { c?.close() }
            if (gen == generation || released) releaseCodec()
        }
    }

    private fun handle(frame: XmFrame, gen: Int) {
        if (gen != generation) return
        when {
            frame.isVideo -> {
                if (frame.isKey) {
                    val hevc = frame.codec == 3
                    if (codec == null || hevc != codecHevc) createCodec(frame)
                    needKey = false
                } else if (needKey) {
                    return
                }
                queue(frame.data)
            }
        }
    }

    private fun createCodec(key: XmFrame) {
        val w = if (key.width > 0) key.width else 1920
        val h = if (key.height > 0) key.height else 1080
        val s = surface ?: (if (key.width > 0 && key.height > 0) imageSurface(w, h) else null)
            ?: return // sem tela ainda: espera o próximo quadro-chave
        releaseCodec()
        val hevc = key.codec == 3
        val mime = if (hevc) MediaFormat.MIMETYPE_VIDEO_HEVC else MediaFormat.MIMETYPE_VIDEO_AVC
        val format = MediaFormat.createVideoFormat(mime, w, h)
        Nal.csd(key.data, hevc)?.forEachIndexed { i, bytes ->
            format.setByteBuffer("csd-$i", ByteBuffer.wrap(bytes))
        }
        format.setInteger(MediaFormat.KEY_MAX_INPUT_SIZE, maxOf(2 * 1024 * 1024, w * h))
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.R) format.setInteger(MediaFormat.KEY_LOW_LATENCY, 1)
        format.setInteger(MediaFormat.KEY_PRIORITY, 0)
        val dec = MediaCodec.createDecoderByType(mime)
        dec.configure(format, s, null, 0)
        dec.start()
        codec = dec
        codecHevc = hevc
        startOutput(dec)
    }

    /** Mostra cada quadro decodificado na hora (sem esperar relógio). */
    private fun startOutput(dec: MediaCodec) {
        val info = MediaCodec.BufferInfo()
        outputThread = Thread({
            var first = true
            while (codec === dec) {
                val index = try {
                    dec.dequeueOutputBuffer(info, 20_000)
                } catch (_: Exception) {
                    break
                }
                when {
                    index >= 0 -> {
                        runCatching { dec.releaseOutputBuffer(index, true) }
                        if (first) {
                            first = false
                            everLive = true
                            post {
                                _status = LiveStatus.LIVE
                                _error = ""
                                attempts = 0
                            }
                        }
                    }
                    index == MediaCodec.INFO_OUTPUT_FORMAT_CHANGED -> {
                        val f = runCatching { dec.outputFormat }.getOrNull() ?: continue
                        var w = f.getInteger(MediaFormat.KEY_WIDTH)
                        var h = f.getInteger(MediaFormat.KEY_HEIGHT)
                        if (f.containsKey("crop-right") && f.containsKey("crop-left")) {
                            w = f.getInteger("crop-right") - f.getInteger("crop-left") + 1
                        }
                        if (f.containsKey("crop-bottom") && f.containsKey("crop-top")) {
                            h = f.getInteger("crop-bottom") - f.getInteger("crop-top") + 1
                        }
                        post {
                            _w = w
                            _h = h
                            _resolution = LiveStream.label(w, h)
                        }
                    }
                }
            }
        }, "netip-render").apply { isDaemon = true; start() }
    }

    private fun queue(data: ByteArray) {
        val dec = codec ?: return
        try {
            val index = dec.dequeueInputBuffer(40_000)
            if (index < 0) {
                // Decodificador cheio: pula até o próximo quadro-chave (sem imagem quebrada).
                needKey = true
                return
            }
            val buffer = dec.getInputBuffer(index) ?: return
            if (data.size > buffer.capacity()) {
                dec.queueInputBuffer(index, 0, 0, System.nanoTime() / 1000, 0)
                needKey = true
                return
            }
            buffer.clear()
            buffer.put(data)
            dec.queueInputBuffer(index, 0, data.size, System.nanoTime() / 1000, 0)
        } catch (_: Exception) {
            needKey = true
        }
    }

    @Synchronized
    private fun releaseCodec() {
        val dec = codec ?: return
        codec = null
        runCatching { outputThread?.join(200) }
        outputThread = null
        runCatching { dec.stop() }
        runCatching { dec.release() }
    }

    // ---------- Áudio ----------

    private fun playAudio(alaw: ByteArray) {
        if (muted) return
        val track = audio ?: createAudio() ?: return
        val pcm = applyGain(Alaw.toPcm(alaw))
        runCatching { track.write(pcm, 0, pcm.size, AudioTrack.WRITE_NON_BLOCKING) }
    }

    /** Volume do som da câmera (Ajustes > Vídeo): abaixa ou amplifica, sem estourar. */
    private fun applyGain(pcm: ShortArray): ShortArray {
        val gain = com.odorizzi.olhovivo.App.settings.value.cameraGain
        if (gain == 1f) return pcm
        for (i in pcm.indices) {
            pcm[i] = (pcm[i] * gain).toInt().coerceIn(Short.MIN_VALUE.toInt(), Short.MAX_VALUE.toInt()).toShort()
        }
        return pcm
    }

    private fun createAudio(): AudioTrack? = runCatching {
        val min = AudioTrack.getMinBufferSize(8000, AudioFormat.CHANNEL_OUT_MONO, AudioFormat.ENCODING_PCM_16BIT)
        AudioTrack.Builder()
            .setAudioAttributes(
                AudioAttributes.Builder()
                    .setUsage(AudioAttributes.USAGE_MEDIA)
                    .setContentType(AudioAttributes.CONTENT_TYPE_SPEECH)
                    .build()
            )
            .setAudioFormat(
                AudioFormat.Builder()
                    .setSampleRate(8000)
                    .setEncoding(AudioFormat.ENCODING_PCM_16BIT)
                    .setChannelMask(AudioFormat.CHANNEL_OUT_MONO)
                    .build()
            )
            .setBufferSizeInBytes(maxOf(min, 8000))
            .setTransferMode(AudioTrack.MODE_STREAM)
            .build()
            .also {
                it.play()
                audio = it
            }
    }.getOrNull()

    // ---------- Controle ----------

    private fun scheduleRetry() {
        if (released) return
        retryJob?.cancel()
        attempts++
        val wait = (1_500L * attempts).coerceAtMost(15_000L)
        retryJob = scope.launch {
            delay(wait)
            if (!released && _status != LiveStatus.PAUSED) {
                _status = LiveStatus.CONNECTING
                start()
            }
        }
    }

    private fun stopWorker() {
        generation++
        runCatching { client?.close() }
        client = null
        Thread { releaseCodec() }.start()
    }

    override fun setSurface(surface: Surface?) {
        this.surface = surface
        val dec = codec
        if (surface != null && dec != null) {
            runCatching { dec.setOutputSurface(surface) }.onFailure { needKey = true; Thread { releaseCodec() }.start() }
        }
    }

    override fun setMuted(muted: Boolean) {
        this.muted = muted
        if (muted) {
            runCatching { audio?.pause(); audio?.flush() }
        } else {
            runCatching { audio?.play() }
        }
    }

    override fun reconnect() {
        retryJob?.cancel()
        attempts = 0
        stopWorker()
        _status = LiveStatus.CONNECTING
        start()
    }

    override fun pause() {
        retryJob?.cancel()
        _status = LiveStatus.PAUSED
        stopWorker()
    }

    override fun resume() {
        if (_status == LiveStatus.PAUSED) {
            _status = LiveStatus.CONNECTING
            start()
        }
    }

    override fun release() {
        if (released) return
        released = true
        retryJob?.cancel()
        stopWorker()
        runCatching { audio?.release() }
        audio = null
        imageSink = null
        val r = reader
        reader = null
        val t = readerThread
        readerThread = null
        // Fecha depois do decodificador parar de mandar quadros.
        main.postDelayed({ runCatching { r?.close() }; runCatching { t?.quitSafely() } }, 800)
    }
}
