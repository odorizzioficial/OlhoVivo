package com.odorizzi.olhovivo.p2p

import android.content.Context
import android.util.Log
import android.view.View
import android.widget.FrameLayout
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import com.lib.MsgContent
import com.lib.SDKCONST
import com.manager.device.DeviceManager
import com.manager.device.media.MediaManager
import com.manager.device.media.attribute.PlayerAttribute
import com.manager.device.media.monitor.MonitorManager
import com.odorizzi.olhovivo.data.Camera
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import java.io.File

/**
 * Vídeo ao vivo pela nuvem P2P (fora de casa). O próprio SDK decodifica e
 * desenha numa view dele, que fica dentro de [view].
 */
class CloudPlayer(
    private val context: Context,
    private val camera: Camera,
    private val scope: CoroutineScope,
    hq: Boolean,
    muted: Boolean
) {
    enum class Status { CONNECTING, LIVE, FAILED }

    val view: FrameLayout = FrameLayout(context).apply {
        setBackgroundColor(android.graphics.Color.BLACK)
    }

    var status by mutableStateOf(Status.CONNECTING)
        private set
    var error by mutableStateOf("")
        private set
    var hq by mutableStateOf(hq)
        private set
    private var mutedState = mutableStateOf(muted)
    val muted: Boolean get() = mutedState.value

    private var monitor: MonitorManager? = null
    private var job: Job? = null
    private var released = false

    fun start() {
        job?.cancel()
        status = Status.CONNECTING
        job = scope.launch(Dispatchers.Main) {
            if (!Cloud.login(camera)) {
                error = when {
                    Cloud.online == 0 -> "A câmera está offline na nuvem. Ela precisa estar ligada e com internet."
                    camera.cloudToken.isBlank() -> "Abra esta câmera uma vez no Wi-Fi de casa (com o app atualizado) para liberar o acesso de fora. Código ${Cloud.lastError}"
                    else -> "Não conectou pela nuvem (código ${Cloud.lastError}, estado ${Cloud.online}). Confira a senha da câmera."
                }
                status = Status.FAILED
                return@launch
            }
            if (released) return@launch
            runCatching { play() }.onFailure {
                Log.w("OlhoVivoCloud", "play", it)
                error = "Erro ao abrir o vídeo pela nuvem"
                status = Status.FAILED
            }
            // Sem imagem em 25 s: tenta mais uma vez.
            delay(25_000)
            if (status == Status.CONNECTING && !released) {
                Cloud.forget(camera.serial)
                restart()
            }
        }
    }

    private fun play() {
        val m = monitor ?: DeviceManager.getInstance().createMonitorPlayer(view, camera.serial).also { monitor = it }
        m.setChnId((camera.channel - 1).coerceAtLeast(0))
        m.setStreamType(if (hq) SDKCONST.StreamType.Main else SDKCONST.StreamType.Extra)
        m.setVideoFullScreen(false)
        m.setOnMediaManagerListener(listener)
        m.startMonitor()
        if (!muted) m.openVoiceBySound()
    }

    private fun restart() {
        runCatching { monitor?.stopPlay() }
        start()
    }

    private val listener = object : MediaManager.OnMediaManagerListener {
        override fun onMediaPlayState(attribute: PlayerAttribute<*>?, state: Int) {
            if (state == SDKCONST.PlayState.MPS_PLAYING) status = Status.LIVE
        }

        override fun onFailed(attribute: PlayerAttribute<*>?, msgId: Int, errorId: Int) {
            error = "Falha no vídeo pela nuvem ($errorId)"
            status = Status.FAILED
        }

        override fun onShowRateAndTime(attribute: PlayerAttribute<*>?, isShowTime: Boolean, time: String?, rate: Long) = Unit
        override fun onVideoBufferEnd(attribute: PlayerAttribute<*>?, ex: MsgContent?) {
            status = Status.LIVE
        }

        override fun onPlayStateClick(view: View?) = Unit
    }

    fun setMuted(value: Boolean) {
        mutedState.value = value
        val m = monitor ?: return
        if (value) m.closeVoiceBySound() else m.openVoiceBySound()
    }

    fun setQuality(high: Boolean) {
        if (high == hq) return
        hq = high
        val m = monitor ?: return
        status = Status.CONNECTING
        runCatching {
            m.stopPlay()
            m.setStreamType(if (high) SDKCONST.StreamType.Main else SDKCONST.StreamType.Extra)
            m.startMonitor()
            if (!muted) m.openVoiceBySound()
        }
    }

    fun pause() {
        runCatching { monitor?.pausePlay() }
    }

    fun resume() {
        runCatching { monitor?.rePlay() }
    }

    fun retry() {
        Cloud.forget(camera.serial)
        restart()
    }

    /** Foto: arquivo JPG numa pasta temporária, ou null. */
    fun capture(): File? {
        val dir = File(context.cacheDir, "cloud").apply { mkdirs() }
        val path = runCatching { monitor?.capture(dir.absolutePath) }.getOrNull() ?: return null
        return File(path).takeIf { it.exists() && it.length() > 0 }
    }

    fun startRecord(): Boolean {
        val dir = File(context.cacheDir, "cloud").apply { mkdirs() }
        return runCatching { monitor?.startRecord(dir.absolutePath) == true }.getOrDefault(false)
    }

    /** Termina a gravação: arquivo MP4 ou null. */
    fun stopRecord(): File? {
        val path = runCatching { monitor?.stopRecord() }.getOrNull() ?: return null
        return File(path).takeIf { it.exists() && it.length() > 0 }
    }

    val isRecording: Boolean get() = runCatching { monitor?.isRecord == true }.getOrDefault(false)

    fun release() {
        released = true
        job?.cancel()
        runCatching { monitor?.stopPlay() }
        runCatching { monitor?.destroyPlay() }
        monitor = null
    }
}

/**
 * A nuvem P2P com a mesma cara dos outros fluxos, para a tela da câmera ser
 * igual em casa e na rua. O vídeo é desenhado pelo próprio SDK em [player].view
 * (por isso [setSurface] não faz nada).
 */
class CloudStream(val player: CloudPlayer) : com.odorizzi.olhovivo.player.CameraStream {
    override val url: String get() = if (player.hq) "cloud:main" else "cloud:extra"
    override val status: com.odorizzi.olhovivo.player.LiveStatus
        get() = when (player.status) {
            CloudPlayer.Status.LIVE -> com.odorizzi.olhovivo.player.LiveStatus.LIVE
            CloudPlayer.Status.CONNECTING -> com.odorizzi.olhovivo.player.LiveStatus.CONNECTING
            CloudPlayer.Status.FAILED -> com.odorizzi.olhovivo.player.LiveStatus.ERROR
        }
    override val resolution: String get() = if (player.hq) "HD" else "SD"
    override val errorMessage: String get() = player.error
    override val videoWidth: Int get() = 0
    override val videoHeight: Int get() = 0

    init {
        player.start()
    }

    override fun setSurface(surface: android.view.Surface?) = Unit
    override fun setMuted(muted: Boolean) = player.setMuted(muted)
    override fun reconnect() = player.retry()
    override fun pause() = player.pause()
    override fun resume() = player.resume()
    override fun release() = player.release()
}
