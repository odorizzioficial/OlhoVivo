package com.odorizzi.olhovivo.p2p

import android.content.Context
import android.os.Handler
import android.os.Looper
import android.util.Log
import android.view.View
import android.widget.FrameLayout
import com.lib.MsgContent
import com.lib.SDKCONST
import com.manager.device.DeviceManager
import com.manager.device.media.MediaManager
import com.manager.device.media.attribute.PlayerAttribute
import com.manager.device.media.monitor.MonitorManager
import com.odorizzi.olhovivo.data.Camera
import com.odorizzi.olhovivo.netip.XmFrame
import com.odorizzi.olhovivo.netip.XmFrameParser

/**
 * Os quadros de vídeo/áudio crus que chegam pela nuvem, sem o SDK decodificar
 * nem desenhar. Eles vão para o mesmo decodificador e a mesma tela do Wi-Fi
 * (escolher lente, zoom por lente, gravar e foto funcionam igual).
 *
 * O SDK entrega os dados antes de decodificar (modo "MEDIA_DATA_USER_AND_NO_DEC").
 * Aceita tanto o formato de quadros da Xiongmai (00 00 01 FC...) quanto
 * H.264/H.265 puro (00 00 00 01...).
 */
class CloudRaw(
    private val context: Context,
    private val camera: Camera,
    private val mainStream: Boolean,
    private val onFrame: (XmFrame) -> Unit
) {
    private val main = Handler(Looper.getMainLooper())
    private var monitor: MonitorManager? = null
    private val parser = XmFrameParser()
    private var xmFormat: Boolean? = null
    private var lastCodec = 2

    @Volatile
    var failed: Int = 0
        private set

    /** Chame depois de [Cloud.login] ter dado certo. */
    fun start() = main.post {
        runCatching {
            val m = DeviceManager.getInstance().createMonitorPlayer(FrameLayout(context), camera.serial)
            monitor = m
            m.setChnId((camera.channel - 1).coerceAtLeast(0))
            m.setStreamType(if (mainStream) SDKCONST.StreamType.Main else SDKCONST.StreamType.Extra)
            m.setPlayMode(2) // dados antes de decodificar, sem o SDK desenhar
            m.setOnMediaManagerListener(listener)
            m.startMonitor()
        }.onFailure {
            Log.w("OlhoVivoCloud", "raw start", it)
            failed = -1
        }
    }

    fun stop() = main.post {
        runCatching { monitor?.stopPlay() }
        runCatching { monitor?.destroyPlay() }
        monitor = null
    }

    private val listener = object : MediaManager.OnMediaOriginalDataListener {
        override fun onOrignalData(attribute: PlayerAttribute<*>?, arg2: Int, arg3: Int, data: ByteArray?, length: Int, str: String?) {
            val bytes = data ?: return
            val len = if (length in 1..bytes.size) length else bytes.size
            runCatching { handle(bytes, len, arg2) }
        }

        override fun onMediaPlayState(attribute: PlayerAttribute<*>?, state: Int) = Unit
        override fun onFailed(attribute: PlayerAttribute<*>?, msgId: Int, errorId: Int) {
            failed = if (errorId != 0) errorId else -1
        }

        override fun onShowRateAndTime(attribute: PlayerAttribute<*>?, isShowTime: Boolean, time: String?, rate: Long) = Unit
        override fun onVideoBufferEnd(attribute: PlayerAttribute<*>?, ex: MsgContent?) = Unit
        override fun onPlayStateClick(view: View?) = Unit
    }

    private fun handle(bytes: ByteArray, len: Int, kind: Int) {
        if (xmFormat == null && len >= 4) {
            xmFormat = bytes[0] == 0.toByte() && bytes[1] == 0.toByte() && bytes[2] == 1.toByte() &&
                (bytes[3].toInt() and 0xFF) in setOf(0xFC, 0xFD, 0xFA, 0xF9, 0xFE)
        }
        if (xmFormat == true) {
            parser.feed(bytes, len) { onFrame(it) }
            return
        }
        // H.264 / H.265 puro: descobre o tipo pelo primeiro NAL.
        val data = if (len == bytes.size) bytes else bytes.copyOf(len)
        val nal = firstNal(data) ?: return
        val first = data[nal].toInt() and 0xFF
        val hevcType = (first shr 1) and 0x3F
        val avcType = first and 0x1F
        val hevc = when {
            hevcType in 32..34 -> true // VPS/SPS/PPS do H.265
            avcType == 7 || avcType == 8 -> false
            else -> lastCodec == 3
        }
        lastCodec = if (hevc) 3 else 2
        val key = if (hevc) hevcType in 16..21 || hevcType in 32..34 else avcType == 5 || avcType == 7
        onFrame(XmFrame(if (key) 0xFC else 0xFD, lastCodec, 25, 0, 0, data))
    }

    private fun firstNal(d: ByteArray): Int? {
        var i = 0
        while (i + 3 < d.size && i < 64) {
            if (d[i] == 0.toByte() && d[i + 1] == 0.toByte()) {
                if (d[i + 2] == 1.toByte()) return i + 3
                if (d[i + 2] == 0.toByte() && d[i + 3] == 1.toByte()) return i + 4
            }
            i++
        }
        return null
    }
}
