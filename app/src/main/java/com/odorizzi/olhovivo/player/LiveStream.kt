package com.odorizzi.olhovivo.player

import android.content.Context
import android.net.Uri
import androidx.annotation.OptIn
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.media3.common.C
import androidx.media3.common.MediaItem
import androidx.media3.common.PlaybackException
import androidx.media3.common.Player
import androidx.media3.common.VideoSize
import androidx.media3.common.util.UnstableApi
import androidx.media3.exoplayer.DefaultLoadControl
import androidx.media3.exoplayer.DefaultRenderersFactory
import androidx.media3.exoplayer.ExoPlayer
import androidx.media3.exoplayer.rtsp.RtspMediaSource
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch

enum class LiveStatus { CONNECTING, LIVE, ERROR, PAUSED }

/**
 * Um fluxo ao vivo de uma câmera.
 *
 * Para abrir rápido e não travar em "Conectando":
 *  - buffer mínimo (a imagem aparece assim que chega o primeiro quadro-chave);
 *  - sem som, a faixa de áudio nem é pedida (muitas câmeras anunciam áudio e
 *    não mandam nada, e o player ficava esperando por ele);
 *  - se o fluxo leve não abrir em [FALLBACK_AFTER_MS], troca sozinho para o
 *    principal ([fallbackUrl]);
 *  - se nada chegar, reconecta com espera crescente.
 */
@OptIn(UnstableApi::class)
class LiveStream(
    context: Context,
    override val url: String,
    private val forceTcp: Boolean,
    muted: Boolean,
    private val scope: CoroutineScope,
    private val fallbackUrl: String? = null
) : CameraStream {
    private var _status by mutableStateOf(LiveStatus.CONNECTING)
    private var _resolution by mutableStateOf("")
    private var _errorMessage by mutableStateOf("")
    private var _videoWidth by mutableIntStateOf(0)
    private var _videoHeight by mutableIntStateOf(0)

    override val status: LiveStatus
        get() = _status
    override val resolution: String
        get() = _resolution
    override val errorMessage: String
        get() = _errorMessage
    override val videoWidth: Int
        get() = _videoWidth
    override val videoHeight: Int
        get() = _videoHeight
    /** true depois de trocar sozinho para o fluxo principal. */
    var usingFallback by mutableStateOf(false)
        private set

    private var activeUrl = url
    private var everLive = false
    private var isMuted = muted

    val player: ExoPlayer = ExoPlayer.Builder(
        context.applicationContext,
        DefaultRenderersFactory(context.applicationContext).setEnableDecoderFallback(true)
    )
        .setLoadControl(
            DefaultLoadControl.Builder()
                .setBufferDurationsMs(500, 2_000, 0, 0)
                .setPrioritizeTimeOverSizeThresholds(true)
                .build()
        )
        .build()

    private var retryJob: Job? = null
    private var watchdog: Job? = null
    private var attempts = 0
    private var released = false

    init {
        applyAudio()
        player.addListener(object : Player.Listener {
            override fun onPlaybackStateChanged(playbackState: Int) {
                when (playbackState) {
                    Player.STATE_READY -> {
                        _status = LiveStatus.LIVE
                        _errorMessage = ""
                        attempts = 0
                        everLive = true
                        watchdog?.cancel()
                    }
                    Player.STATE_BUFFERING -> if (_status != LiveStatus.LIVE) _status = LiveStatus.CONNECTING
                    Player.STATE_ENDED -> scheduleRetry()
                    else -> Unit
                }
            }

            override fun onPlayerError(error: PlaybackException) {
                _status = LiveStatus.ERROR
                _errorMessage = describe(error)
                if (!tryFallback()) scheduleRetry()
            }

            override fun onVideoSizeChanged(videoSize: VideoSize) {
                if (videoSize.height > 0 && videoSize.width > 0) {
                    val w = (videoSize.width * videoSize.pixelWidthHeightRatio).toInt()
                    _videoWidth = w
                    _videoHeight = videoSize.height
                    _resolution = label(w, videoSize.height)
                }
            }
        })
        start()
    }

    private fun start() {
        if (released) return
        if (activeUrl.isBlank()) {
            _status = LiveStatus.ERROR
            _errorMessage = "Câmera sem endereço de vídeo. Edite e teste a conexão."
            return
        }
        val source = RtspMediaSource.Factory()
            .setForceUseRtpTcp(forceTcp)
            .setTimeoutMs(6_000)
            .createMediaSource(MediaItem.fromUri(Uri.parse(activeUrl)))
        player.setMediaSource(source)
        player.playWhenReady = true
        player.prepare()
        if (_status != LiveStatus.ERROR) _status = LiveStatus.CONNECTING
        startWatchdog()
    }

    /** Se não ficar ao vivo a tempo: tenta o fluxo principal ou reconecta. */
    private fun startWatchdog() {
        watchdog?.cancel()
        watchdog = scope.launch {
            delay(if (!everLive && fallbackUrl != null && !usingFallback) FALLBACK_AFTER_MS else STALL_AFTER_MS)
            if (released || status == LiveStatus.LIVE || status == LiveStatus.PAUSED) return@launch
            if (!tryFallback()) {
                player.stop()
                scheduleRetry()
            }
        }
    }

    private fun tryFallback(): Boolean {
        val fb = fallbackUrl
        if (everLive || usingFallback || fb.isNullOrBlank() || fb == activeUrl) return false
        usingFallback = true
        activeUrl = fb
        retryJob?.cancel()
        player.stop()
        _status = LiveStatus.CONNECTING
        start()
        return true
    }

    private fun scheduleRetry() {
        if (released) return
        retryJob?.cancel()
        attempts++
        val wait = (1_500L * attempts).coerceAtMost(15_000L)
        retryJob = scope.launch {
            delay(wait)
            if (!released && status != LiveStatus.PAUSED) start()
        }
    }

    override fun reconnect() {
        retryJob?.cancel()
        attempts = 0
        _status = LiveStatus.CONNECTING
        player.stop()
        start()
    }

    /** Sem som a faixa de áudio é desligada (economiza e evita travar esperando áudio). */
    override fun setMuted(muted: Boolean) {
        if (muted == isMuted) return
        isMuted = muted
        applyAudio()
        // A faixa de áudio só é combinada com a câmera ao conectar: para ligar
        // o som, reconecta (leva um instante, mas garante o áudio).
        if (!muted && status == LiveStatus.LIVE) reconnect()
    }

    private var boost: android.media.audiofx.LoudnessEnhancer? = null

    /** Acima de 50% o ExoPlayer não passa de 100%: amplifica com o LoudnessEnhancer do Android. */
    private fun applyBoost(gain: Float) {
        runCatching {
            if (gain <= 1f) {
                boost?.enabled = false
                return
            }
            val session = player.audioSessionId
            if (session == 0) return
            val fx = boost ?: android.media.audiofx.LoudnessEnhancer(session).also { boost = it }
            // ganho 2x ≈ +6 dB
            fx.setTargetGain((602 * kotlin.math.log2(gain.toDouble())).toInt().coerceIn(0, 602))
            fx.enabled = true
        }
    }

    private fun applyAudio() {
        val gain = com.odorizzi.olhovivo.App.settings.value.cameraGain
        player.volume = if (isMuted) 0f else gain.coerceAtMost(1f)
        applyBoost(if (isMuted) 1f else gain)
        player.trackSelectionParameters = player.trackSelectionParameters.buildUpon()
            .setTrackTypeDisabled(C.TRACK_TYPE_AUDIO, isMuted)
            .build()
    }

    /** App foi para o fundo: larga a conexão para não gastar rede e bateria. */
    override fun pause() {
        retryJob?.cancel()
        watchdog?.cancel()
        _status = LiveStatus.PAUSED
        player.stop()
    }

    override fun resume() {
        if (status == LiveStatus.PAUSED) {
            _status = LiveStatus.CONNECTING
            start()
        }
    }

    override fun release() {
        if (released) return
        released = true
        runCatching { boost?.release() }
        boost = null
        retryJob?.cancel()
        watchdog?.cancel()
        player.release()
    }

    override fun setSurface(surface: android.view.Surface?) {
        player.setVideoSurface(surface)
    }

    companion object {
        private const val FALLBACK_AFTER_MS = 7_000L
        private const val STALL_AFTER_MS = 15_000L

        fun label(w: Int, h: Int): String {
            // Câmeras de duas lentes mandam as imagens empilhadas: vale a largura.
            val p = if (w.toFloat() / h < 1.2f) w * 9 / 16 else h
            return when {
                p >= 2000 -> "4K"
                p >= 1400 -> "2K"
                p >= 1280 -> "3MP"
                p >= 1000 -> "1080p"
                p >= 700 -> "720p"
                else -> "${p}p"
            }
        }

        fun describe(error: PlaybackException): String {
            val text = generateSequence<Throwable>(error) { it.cause }
                .mapNotNull { it.message }.joinToString(" ").lowercase()
            return when {
                "401" in text || "unauthorized" in text -> "Usuário ou senha incorretos"
                "404" in text || "not found" in text -> "Endereço de vídeo não encontrado na câmera"
                "refused" in text || "unreachable" in text || "timed out" in text || "timeout" in text ||
                    error.errorCode == PlaybackException.ERROR_CODE_IO_NETWORK_CONNECTION_FAILED ||
                    error.errorCode == PlaybackException.ERROR_CODE_IO_NETWORK_CONNECTION_TIMEOUT ->
                    "Câmera fora do ar ou em outra rede"
                error.errorCode == PlaybackException.ERROR_CODE_DECODER_INIT_FAILED ||
                    error.errorCode == PlaybackException.ERROR_CODE_DECODING_FORMAT_UNSUPPORTED ->
                    "Formato de vídeo não suportado por este celular"
                else -> "Sem sinal da câmera"
            }
        }
    }
}
