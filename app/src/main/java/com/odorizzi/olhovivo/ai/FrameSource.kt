package com.odorizzi.olhovivo.ai

import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.media.MediaCodec
import android.media.MediaFormat
import android.util.Log
import com.odorizzi.olhovivo.data.Camera
import com.odorizzi.olhovivo.netip.Nal
import com.odorizzi.olhovivo.netip.NetipClient
import com.odorizzi.olhovivo.netip.NetipPool
import com.odorizzi.olhovivo.netip.XmFrame
import com.odorizzi.olhovivo.netip.XmFrameParser
import java.io.Closeable
import java.nio.ByteBuffer

/**
 * Pega uma imagem da câmera de cada vez, sem tela e sem segurar decodificador:
 * 1) pede uma foto (comando OPSNAP), que é leve e não abre vídeo;
 * 2) se a câmera não souber tirar foto, lê o fluxo leve e decodifica só o
 *    último quadro-chave, abrindo e fechando o decodificador na hora.
 */
class FrameSource(private val camera: Camera) : Closeable {

    private var snapClient: NetipClient? = null
    private var snapWorks: Boolean? = null
    private var snapFails = 0

    // modo fluxo
    private var streamClient: NetipClient? = null
    private var streamThread: Thread? = null
    @Volatile private var lastKey: XmFrame? = null
    @Volatile private var closed = false

    /** True se a câmera está na rede local (o vigia não roda pela nuvem). */
    fun reachable(): Boolean = !com.odorizzi.olhovivo.net.Reach.resolveNow(camera).isCloudView

    /** Uma imagem reduzida (largura até [maxW]) ou null. Bloqueia: chame fora da thread da tela. */
    fun grab(maxW: Int = 640): Bitmap? {
        if (snapWorks != false) {
            val jpeg = runCatching { snap() }.onFailure {
                Log.w(TAG, "snap ${camera.name}", it)
                runCatching { snapClient?.close() }; snapClient = null
            }.getOrNull()
            if (jpeg != null) {
                snapWorks = true; snapFails = 0
                return decodeJpeg(jpeg, maxW)
            }
            if (snapWorks == null && ++snapFails >= 3) {
                Log.i(TAG, "${camera.name}: sem foto por comando, usando o vídeo leve")
                snapWorks = false
                runCatching { snapClient?.close() }; snapClient = null
            }
            if (snapWorks != false) return null
        }
        ensureStream()
        val key = lastKey ?: return null
        lastKey = null
        return decodeKey(key, maxW)
    }

    private fun snap(): ByteArray? {
        val c = snapClient?.takeIf { it.connected } ?: NetipPool.newClient(camera).also {
            it.connect(); snapClient = it
        }
        return c.snapshot()
    }

    private fun ensureStream() {
        if (streamThread?.isAlive == true || closed) return
        streamThread = Thread({
            while (!closed) {
                var c: NetipClient? = null
                try {
                    c = NetipPool.newClient(camera, readReplies = false)
                    c.connect()
                    streamClient = c
                    c.monitorStart("Extra1")
                    c.setReadTimeout(10_000)
                    val parser = XmFrameParser()
                    while (!closed) {
                        val (id, data) = c.readPacket()
                        if (id != NetipClient.MONITOR_DATA || data.isEmpty()) continue
                        parser.feed(data) { f -> if (f.isKey) lastKey = f }
                    }
                } catch (e: Exception) {
                    if (!closed) Log.w(TAG, "stream ${camera.name}", e)
                } finally {
                    runCatching { c?.close() }
                    streamClient = null
                }
                if (!closed) runCatching { Thread.sleep(5_000) }
            }
        }, "ai-stream").apply { isDaemon = true; start() }
    }

    override fun close() {
        closed = true
        runCatching { snapClient?.close() }
        runCatching { streamClient?.close() }
        streamThread?.interrupt()
    }

    companion object {
        private const val TAG = "OlhoVivoAI"

        fun decodeJpeg(jpeg: ByteArray, maxW: Int): Bitmap? {
            val bounds = BitmapFactory.Options().apply { inJustDecodeBounds = true }
            BitmapFactory.decodeByteArray(jpeg, 0, jpeg.size, bounds)
            if (bounds.outWidth <= 0) return null
            var sample = 1
            while (bounds.outWidth / (sample * 2) >= maxW) sample *= 2
            val opts = BitmapFactory.Options().apply { inSampleSize = sample; inPreferredConfig = Bitmap.Config.ARGB_8888 }
            return BitmapFactory.decodeByteArray(jpeg, 0, jpeg.size, opts)
        }

        /** Decodifica um quadro-chave sozinho e devolve a imagem. O decodificador é fechado na hora. */
        fun decodeKey(key: XmFrame, maxW: Int): Bitmap? {
            val hevc = key.codec == 3
            val mime = if (hevc) MediaFormat.MIMETYPE_VIDEO_HEVC else MediaFormat.MIMETYPE_VIDEO_AVC
            val w = if (key.width > 0) key.width else 640
            val h = if (key.height > 0) key.height else 360
            val format = MediaFormat.createVideoFormat(mime, w, h)
            Nal.csd(key.data, hevc)?.forEachIndexed { i, b -> format.setByteBuffer("csd-$i", ByteBuffer.wrap(b)) }
            format.setInteger(MediaFormat.KEY_MAX_INPUT_SIZE, maxOf(1024 * 1024, key.data.size + 1024))
            val dec = runCatching { MediaCodec.createDecoderByType(mime) }.getOrNull() ?: return null
            try {
                dec.configure(format, null, null, 0)
                dec.start()
                val info = MediaCodec.BufferInfo()
                var fed = false
                var eos = false
                val until = System.currentTimeMillis() + 1_500
                while (System.currentTimeMillis() < until) {
                    if (!eos) {
                        val i = dec.dequeueInputBuffer(20_000)
                        if (i >= 0) {
                            if (!fed) {
                                val buf = dec.getInputBuffer(i)!!
                                buf.clear(); buf.put(key.data)
                                dec.queueInputBuffer(i, 0, key.data.size, 0, 0)
                                fed = true
                            } else {
                                dec.queueInputBuffer(i, 0, 0, 0, MediaCodec.BUFFER_FLAG_END_OF_STREAM)
                                eos = true
                            }
                        }
                    }
                    val o = dec.dequeueOutputBuffer(info, 20_000)
                    if (o >= 0) {
                        if (info.size > 0) {
                            val bmp = dec.getOutputImage(o)?.use { WatchService.yuvToBitmap(it, maxW) }
                            dec.releaseOutputBuffer(o, false)
                            if (bmp != null) return bmp
                        } else {
                            dec.releaseOutputBuffer(o, false)
                        }
                        if (info.flags and MediaCodec.BUFFER_FLAG_END_OF_STREAM != 0) break
                    }
                }
                return null
            } catch (e: Exception) {
                Log.w(TAG, "decodeKey", e)
                return null
            } finally {
                runCatching { dec.stop() }
                runCatching { dec.release() }
            }
        }
    }
}
