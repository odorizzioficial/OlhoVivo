package com.odorizzi.olhovivo.player

import android.content.Context
import android.graphics.SurfaceTexture
import android.media.MediaCodec
import android.media.MediaCodecInfo
import android.media.MediaFormat
import android.media.MediaMuxer
import android.opengl.EGL14
import android.opengl.EGLExt
import android.opengl.EGLSurface
import android.opengl.GLES11Ext
import android.opengl.GLES20
import android.opengl.GLSurfaceView
import android.os.Handler
import android.os.Looper
import android.view.Surface
import java.nio.ByteBuffer
import java.nio.ByteOrder
import java.io.File
import java.nio.FloatBuffer
import java.util.concurrent.atomic.AtomicBoolean
import javax.microedition.khronos.egl.EGL10
import javax.microedition.khronos.egl.EGLConfig
import javax.microedition.khronos.egl.EGLDisplay
import javax.microedition.khronos.opengles.GL10

/** O que mostrar de uma câmera de duas lentes. */
enum class LensView { BOTH, TOP, BOTTOM }

/**
 * Tela do vídeo em tela cheia, desenhada com OpenGL.
 *
 * Um único decodificador alimenta a tela e o desenho recorta a imagem como
 * for preciso, sem custo extra:
 *  - câmera de uma lente: imagem inteira;
 *  - duas lentes em pé: uma em cima da outra (como a câmera manda);
 *  - duas lentes deitado: uma ao lado da outra;
 *  - só a lente de cima ou só a de baixo: recorte ampliado.
 *
 * Tem duas "entradas" (slots): enquanto uma mostra o vídeo, a outra já vai
 * conectando a outra qualidade. Trocar HD/SD vira um corte seco, sem tela preta.
 */
class LensGlView(context: Context) : GLSurfaceView(context) {

    private val renderer = LensRenderer(this)

    /** Chamado (na thread principal) quando a superfície de um slot está pronta para o player. */
    var onSurfaceReady: ((slot: Int, surface: Surface) -> Unit)?
        get() = renderer.onSurfaceReady
        set(value) {
            renderer.onSurfaceReady = value
        }

    init {
        setEGLContextClientVersion(2)
        // Configuração "gravável": permite gravar o vídeo da tela em MP4.
        setEGLConfigChooser(RecordableConfigChooser())
        setRenderer(renderer)
        renderMode = RENDERMODE_WHEN_DIRTY
    }

    fun surface(slot: Int): Surface? = renderer.surfaces[slot]

    /** Qual slot aparece e o tamanho do vídeo dele. */
    fun show(slot: Int, videoWidth: Int, videoHeight: Int) {
        renderer.activeSlot = slot
        if (videoWidth > 0 && videoHeight > 0) {
            renderer.videoWidth = videoWidth
            renderer.videoHeight = videoHeight
        }
        requestRender()
    }

    /**
     * Zoom de pinça de uma lente: [lensIndex] 0 = lente de cima (ou câmera de
     * uma lente), 1 = lente de baixo. Cada lente tem o seu zoom.
     * [zoom] 1..8, [panX]/[panY] de -1 a 1 (posição dentro da imagem).
     */
    fun setZoom(lensIndex: Int, zoom: Float, panX: Float, panY: Float) {
        val i = lensIndex.coerceIn(0, 1)
        renderer.zooms[i] = zoom.coerceIn(1f, 8f)
        renderer.pansX[i] = panX.coerceIn(-1f, 1f)
        renderer.pansY[i] = panY.coerceIn(-1f, 1f)
        requestRender()
    }

    /** Zera o zoom das duas lentes. */
    fun resetZoom() {
        for (i in 0..1) {
            renderer.zooms[i] = 1f
            renderer.pansX[i] = 0f
            renderer.pansY[i] = 0f
        }
        requestRender()
    }

    fun setLayout(dual: Boolean, lens: LensView) {
        renderer.dual = dual
        renderer.lens = lens
        requestRender()
    }

    /** Começa a gravar o que está na tela num MP4 (sem som). [onResult] na thread principal. */
    fun startRecording(file: File, onResult: (Boolean) -> Unit) {
        queueEvent { renderer.startRecording(file, onResult) }
    }

    /** Termina a gravação. [onDone] recebe o arquivo (ou null se nada foi gravado). */
    fun stopRecording(onDone: (File?) -> Unit) {
        queueEvent { renderer.stopRecording(onDone) }
    }

    /** Solta as superfícies (depois que os players já foram soltos). */
    fun releaseSurfaces() {
        renderer.releaseAll()
    }
}

private class LensRenderer(private val view: GLSurfaceView) : GLSurfaceView.Renderer {

    private val main = Handler(Looper.getMainLooper())

    @Volatile var onSurfaceReady: ((Int, Surface) -> Unit)? = null
    @Volatile var activeSlot = 0
    @Volatile var videoWidth = 16
    @Volatile var videoHeight = 9
    @Volatile var dual = false
    @Volatile var lens = LensView.BOTH
    /** Zoom e posição por lente (0 = de cima / única, 1 = de baixo). */
    val zooms = floatArrayOf(1f, 1f)
    val pansX = floatArrayOf(0f, 0f)
    val pansY = floatArrayOf(0f, 0f)

    val surfaces = arrayOfNulls<Surface>(SLOTS)
    private val textures = arrayOfNulls<SurfaceTexture>(SLOTS)
    private val texIds = IntArray(SLOTS)
    private val frameReady = Array(SLOTS) { AtomicBoolean(false) }
    private val stMatrix = Array(SLOTS) { FloatArray(16).also { android.opengl.Matrix.setIdentityM(it, 0) } }

    private var program = 0
    private var aPos = 0
    private var aTex = 0
    private var uTexMatrix = 0
    private var uTex = 0
    private var viewW = 1
    private var viewH = 1

    private val posBuffer: FloatBuffer = floatBuffer(floatArrayOf(-1f, -1f, 1f, -1f, -1f, 1f, 1f, 1f))
    private val texBuffer: FloatBuffer = floatBuffer(FloatArray(8))

    override fun onSurfaceCreated(gl: GL10?, config: EGLConfig?) {
        program = buildProgram(VERTEX, FRAGMENT)
        aPos = GLES20.glGetAttribLocation(program, "aPos")
        aTex = GLES20.glGetAttribLocation(program, "aTex")
        uTexMatrix = GLES20.glGetUniformLocation(program, "uTexMatrix")
        uTex = GLES20.glGetUniformLocation(program, "sTex")

        GLES20.glGenTextures(SLOTS, texIds, 0)
        for (i in 0 until SLOTS) {
            GLES20.glBindTexture(GLES11Ext.GL_TEXTURE_EXTERNAL_OES, texIds[i])
            GLES20.glTexParameteri(GLES11Ext.GL_TEXTURE_EXTERNAL_OES, GLES20.GL_TEXTURE_MIN_FILTER, GLES20.GL_LINEAR)
            GLES20.glTexParameteri(GLES11Ext.GL_TEXTURE_EXTERNAL_OES, GLES20.GL_TEXTURE_MAG_FILTER, GLES20.GL_LINEAR)
            GLES20.glTexParameteri(GLES11Ext.GL_TEXTURE_EXTERNAL_OES, GLES20.GL_TEXTURE_WRAP_S, GLES20.GL_CLAMP_TO_EDGE)
            GLES20.glTexParameteri(GLES11Ext.GL_TEXTURE_EXTERNAL_OES, GLES20.GL_TEXTURE_WRAP_T, GLES20.GL_CLAMP_TO_EDGE)

            val oldTexture = textures[i]
            val oldSurface = surfaces[i]
            val st = SurfaceTexture(texIds[i])
            st.setOnFrameAvailableListener {
                frameReady[i].set(true)
                view.requestRender()
            }
            val surface = Surface(st)
            textures[i] = st
            surfaces[i] = surface
            // O player passa para a superfície nova antes de a antiga ser solta.
            main.post {
                onSurfaceReady?.invoke(i, surface)
                oldSurface?.release()
                oldTexture?.release()
            }
        }
    }

    override fun onSurfaceChanged(gl: GL10?, width: Int, height: Int) {
        viewW = maxOf(1, width)
        viewH = maxOf(1, height)
    }

    override fun onDrawFrame(gl: GL10?) {
        // Consome os quadros dos dois slots (senão o que está "em espera" trava).
        for (i in 0 until SLOTS) {
            if (frameReady[i].getAndSet(false)) {
                runCatching {
                    textures[i]?.updateTexImage()
                    textures[i]?.getTransformMatrix(stMatrix[i])
                }
            }
        }
        GLES20.glViewport(0, 0, viewW, viewH)
        GLES20.glClearColor(0f, 0f, 0f, 1f)
        GLES20.glClear(GLES20.GL_COLOR_BUFFER_BIT)

        val slot = activeSlot
        GLES20.glUseProgram(program)
        GLES20.glActiveTexture(GLES20.GL_TEXTURE0)
        GLES20.glBindTexture(GLES11Ext.GL_TEXTURE_EXTERNAL_OES, texIds[slot])
        GLES20.glUniform1i(uTex, 0)
        GLES20.glUniformMatrix4fv(uTexMatrix, 1, false, stMatrix[slot], 0)

        tiles().forEach { drawTile(it) }

        if (encoder != null) recordFrame(slot)
    }

    // ---------------- Gravação (MediaCodec + MediaMuxer) ----------------

    private var encoder: MediaCodec? = null
    private var muxer: MediaMuxer? = null
    private var encSurface: EGLSurface? = null
    private var encInputSurface: Surface? = null
    private var recFile: File? = null
    private var recW = 0
    private var recH = 0
    private var recStart = 0L
    private var track = -1
    private var muxerStarted = false
    private var framesWritten = 0
    private val bufferInfo = MediaCodec.BufferInfo()

    fun startRecording(file: File, onResult: (Boolean) -> Unit) {
        if (encoder != null) {
            main.post { onResult(false) }
            return
        }
        try {
            val aspect = contentAspect()
            var w: Int
            var h: Int
            if (aspect >= 1f) {
                w = minOf(1920, videoWidth.coerceAtLeast(640))
                h = (w / aspect).toInt()
            } else {
                h = minOf(1920, videoHeight.coerceAtLeast(640))
                w = (h * aspect).toInt()
            }
            w = (w / 16) * 16
            h = (h / 16) * 16
            val format = MediaFormat.createVideoFormat(MediaFormat.MIMETYPE_VIDEO_AVC, w, h).apply {
                setInteger(MediaFormat.KEY_COLOR_FORMAT, MediaCodecInfo.CodecCapabilities.COLOR_FormatSurface)
                setInteger(MediaFormat.KEY_BIT_RATE, 6_000_000)
                setInteger(MediaFormat.KEY_FRAME_RATE, 25)
                setInteger(MediaFormat.KEY_I_FRAME_INTERVAL, 1)
            }
            val enc = MediaCodec.createEncoderByType(MediaFormat.MIMETYPE_VIDEO_AVC)
            enc.configure(format, null, null, MediaCodec.CONFIGURE_FLAG_ENCODE)
            val input = enc.createInputSurface()
            enc.start()

            val display = EGL14.eglGetCurrentDisplay()
            val attribs = intArrayOf(
                EGL14.EGL_RED_SIZE, 8, EGL14.EGL_GREEN_SIZE, 8, EGL14.EGL_BLUE_SIZE, 8, EGL14.EGL_ALPHA_SIZE, 8,
                EGL14.EGL_RENDERABLE_TYPE, EGL14.EGL_OPENGL_ES2_BIT, EGL_RECORDABLE_ANDROID, 1, EGL14.EGL_NONE
            )
            val configs = arrayOfNulls<android.opengl.EGLConfig>(1)
            val num = IntArray(1)
            EGL14.eglChooseConfig(display, attribs, 0, configs, 0, 1, num, 0)
            val config = configs[0] ?: throw IllegalStateException("Sem configuração EGL para gravar")
            val surface = EGL14.eglCreateWindowSurface(display, config, input, intArrayOf(EGL14.EGL_NONE), 0)
            if (surface == null || surface == EGL14.EGL_NO_SURFACE) throw IllegalStateException("Superfície de gravação falhou")

            encoder = enc
            encInputSurface = input
            encSurface = surface
            muxer = MediaMuxer(file.absolutePath, MediaMuxer.OutputFormat.MUXER_OUTPUT_MPEG_4)
            recFile = file
            recW = w
            recH = h
            recStart = System.nanoTime()
            track = -1
            muxerStarted = false
            framesWritten = 0
            main.post { onResult(true) }
            view.requestRender()
        } catch (t: Throwable) {
            releaseRecorder()
            runCatching { file.delete() }
            main.post { onResult(false) }
        }
    }

    private fun recordFrame(slot: Int) {
        val surface = encSurface ?: return
        val display = EGL14.eglGetCurrentDisplay()
        val context = EGL14.eglGetCurrentContext()
        val draw = EGL14.eglGetCurrentSurface(EGL14.EGL_DRAW)
        val read = EGL14.eglGetCurrentSurface(EGL14.EGL_READ)
        if (!EGL14.eglMakeCurrent(display, surface, surface, context)) return
        GLES20.glViewport(0, 0, recW, recH)
        GLES20.glClearColor(0f, 0f, 0f, 1f)
        GLES20.glClear(GLES20.GL_COLOR_BUFFER_BIT)
        GLES20.glUseProgram(program)
        GLES20.glActiveTexture(GLES20.GL_TEXTURE0)
        GLES20.glBindTexture(GLES11Ext.GL_TEXTURE_EXTERNAL_OES, texIds[slot])
        GLES20.glUniform1i(uTex, 0)
        GLES20.glUniformMatrix4fv(uTexMatrix, 1, false, stMatrix[slot], 0)
        // Mesmo recorte da tela, no tamanho do vídeo gravado (deitado = lado a lado).
        tilesFor(recW, recH).forEach { drawTile(it, recH) }
        EGLExt.eglPresentationTimeANDROID(display, surface, System.nanoTime() - recStart)
        EGL14.eglSwapBuffers(display, surface)
        EGL14.eglMakeCurrent(display, draw, read, context)
        drain(endOfStream = false)
    }

    private fun drain(endOfStream: Boolean) {
        val enc = encoder ?: return
        val mux = muxer ?: return
        if (endOfStream) runCatching { enc.signalEndOfInputStream() }
        var idle = 0
        while (true) {
            val index = enc.dequeueOutputBuffer(bufferInfo, if (endOfStream) 10_000L else 0L)
            if (index == MediaCodec.INFO_TRY_AGAIN_LATER) {
                if (!endOfStream || ++idle > 100) break
            } else if (index == MediaCodec.INFO_OUTPUT_FORMAT_CHANGED) {
                if (!muxerStarted) {
                    track = mux.addTrack(enc.outputFormat)
                    mux.start()
                    muxerStarted = true
                }
            } else if (index >= 0) {
                val data = enc.getOutputBuffer(index)
                if ((bufferInfo.flags and MediaCodec.BUFFER_FLAG_CODEC_CONFIG) != 0) bufferInfo.size = 0
                if (bufferInfo.size > 0 && muxerStarted && data != null) {
                    data.position(bufferInfo.offset)
                    data.limit(bufferInfo.offset + bufferInfo.size)
                    mux.writeSampleData(track, data, bufferInfo)
                    framesWritten++
                }
                enc.releaseOutputBuffer(index, false)
                if ((bufferInfo.flags and MediaCodec.BUFFER_FLAG_END_OF_STREAM) != 0) break
            }
        }
    }

    fun stopRecording(onDone: (File?) -> Unit) {
        val file = recFile
        if (encoder == null || file == null) {
            main.post { onDone(null) }
            return
        }
        runCatching { drain(endOfStream = true) }
        val ok = framesWritten > 0
        releaseRecorder()
        if (!ok) runCatching { file.delete() }
        main.post { onDone(if (ok) file else null) }
    }

    private fun releaseRecorder() {
        runCatching { encoder?.stop() }
        runCatching { encoder?.release() }
        encoder = null
        runCatching { if (muxerStarted) muxer?.stop() }
        runCatching { muxer?.release() }
        muxer = null
        muxerStarted = false
        encSurface?.let { s -> runCatching { EGL14.eglDestroySurface(EGL14.eglGetCurrentDisplay(), s) } }
        encSurface = null
        runCatching { encInputSurface?.release() }
        encInputSurface = null
        recFile = null
    }

    /** Retângulo de destino (px da tela, origem no topo), recorte de origem (0..1, origem no topo) e a lente. */
    private class Tile(val x: Float, val y: Float, val w: Float, val h: Float,
                       val sx0: Float, val sy0: Float, val sx1: Float, val sy1: Float, val lens: Int = 0)

    private fun tiles(): List<Tile> = tilesFor(viewW, viewH)

    private fun tilesFor(areaW: Int, areaH: Int): List<Tile> = rawTiles(areaW, areaH).map { applyZoom(it) }

    /** Recorta a área de origem conforme o zoom e a posição. */
    private fun applyZoom(t: Tile): Tile {
        val z = zooms[t.lens]
        if (z <= 1.001f) return t
        val w = (t.sx1 - t.sx0) / z
        val h = (t.sy1 - t.sy0) / z
        val cx = (t.sx0 + t.sx1) / 2f + pansX[t.lens] * ((t.sx1 - t.sx0) - w) / 2f
        val cy = (t.sy0 + t.sy1) / 2f + pansY[t.lens] * ((t.sy1 - t.sy0) - h) / 2f
        return Tile(t.x, t.y, t.w, t.h, cx - w / 2f, cy - h / 2f, cx + w / 2f, cy + h / 2f, t.lens)
    }

    private fun rawTiles(areaW: Int, areaH: Int): List<Tile> {
        val frameAspect = videoWidth.toFloat() / videoHeight.coerceAtLeast(1)
        val halfAspect = frameAspect * 2f
        return when {
            !dual -> fit(areaW, areaH, frameAspect) { x, y, w, h -> listOf(Tile(x, y, w, h, 0f, 0f, 1f, 1f)) }
            lens == LensView.TOP -> fit(areaW, areaH, halfAspect) { x, y, w, h -> listOf(Tile(x, y, w, h, 0f, 0f, 1f, 0.5f)) }
            lens == LensView.BOTTOM -> fit(areaW, areaH, halfAspect) { x, y, w, h -> listOf(Tile(x, y, w, h, 0f, 0.5f, 1f, 1f, 1)) }
            areaW > areaH -> fit(areaW, areaH, halfAspect * 2f) { x, y, w, h ->
                listOf(
                    Tile(x, y, w / 2f, h, 0f, 0f, 1f, 0.5f, 0),
                    Tile(x + w / 2f, y, w / 2f, h, 0f, 0.5f, 1f, 1f, 1)
                )
            }
            // Em pé: uma sobre a outra, cada uma com o seu zoom.
            else -> fit(areaW, areaH, frameAspect) { x, y, w, h ->
                listOf(
                    Tile(x, y, w, h / 2f, 0f, 0f, 1f, 0.5f, 0),
                    Tile(x, y + h / 2f, w, h / 2f, 0f, 0.5f, 1f, 1f, 1)
                )
            }
        }
    }

    /** Encaixa um conteúdo com esta proporção no centro da tela, sem cortar. */
    private inline fun fit(areaW: Int, areaH: Int, aspect: Float, build: (Float, Float, Float, Float) -> List<Tile>): List<Tile> {
        val areaAspect = areaW.toFloat() / areaH
        return if (areaAspect > aspect) {
            val h = areaH.toFloat()
            val w = h * aspect
            build((areaW - w) / 2f, 0f, w, h)
        } else {
            val w = areaW.toFloat()
            val h = w / aspect
            build(0f, (areaH - h) / 2f, w, h)
        }
    }

    /** Proporção do conteúdo como está sendo mostrado (para o tamanho da gravação). */
    private fun contentAspect(): Float {
        val fa = videoWidth.toFloat() / videoHeight.coerceAtLeast(1)
        return when {
            !dual -> fa
            lens != LensView.BOTH -> fa * 2f
            viewW > viewH -> fa * 4f
            else -> fa
        }
    }

    private fun drawTile(t: Tile, areaH: Int = viewH) {
        GLES20.glViewport(
            t.x.toInt(),
            (areaH - t.y - t.h).toInt(),
            t.w.toInt().coerceAtLeast(1),
            t.h.toInt().coerceAtLeast(1)
        )
        // Coordenadas de textura têm origem embaixo: inverte o recorte em y.
        val u0 = t.sx0
        val u1 = t.sx1
        val v0 = 1f - t.sy1
        val v1 = 1f - t.sy0
        texBuffer.clear()
        texBuffer.put(floatArrayOf(u0, v0, u1, v0, u0, v1, u1, v1))
        texBuffer.position(0)
        posBuffer.position(0)

        GLES20.glEnableVertexAttribArray(aPos)
        GLES20.glVertexAttribPointer(aPos, 2, GLES20.GL_FLOAT, false, 0, posBuffer)
        GLES20.glEnableVertexAttribArray(aTex)
        GLES20.glVertexAttribPointer(aTex, 2, GLES20.GL_FLOAT, false, 0, texBuffer)
        GLES20.glDrawArrays(GLES20.GL_TRIANGLE_STRIP, 0, 4)
        GLES20.glDisableVertexAttribArray(aPos)
        GLES20.glDisableVertexAttribArray(aTex)
    }

    fun releaseAll() {
        for (i in 0 until SLOTS) {
            surfaces[i]?.release()
            textures[i]?.release()
            surfaces[i] = null
            textures[i] = null
        }
    }

    companion object {
        const val SLOTS = 2
        const val EGL_RECORDABLE_ANDROID = 0x3142

        private const val VERTEX = """
            attribute vec4 aPos;
            attribute vec4 aTex;
            uniform mat4 uTexMatrix;
            varying vec2 vTex;
            void main() {
                gl_Position = aPos;
                vTex = (uTexMatrix * aTex).xy;
            }
        """

        private const val FRAGMENT = """
            #extension GL_OES_EGL_image_external : require
            precision mediump float;
            varying vec2 vTex;
            uniform samplerExternalOES sTex;
            void main() {
                gl_FragColor = texture2D(sTex, vTex);
            }
        """

        private fun floatBuffer(data: FloatArray): FloatBuffer =
            ByteBuffer.allocateDirect(data.size * 4).order(ByteOrder.nativeOrder()).asFloatBuffer().apply {
                put(data)
                position(0)
            }

        private fun compile(type: Int, source: String): Int {
            val shader = GLES20.glCreateShader(type)
            GLES20.glShaderSource(shader, source.trimIndent())
            GLES20.glCompileShader(shader)
            return shader
        }

        private fun buildProgram(vertex: String, fragment: String): Int {
            val p = GLES20.glCreateProgram()
            GLES20.glAttachShader(p, compile(GLES20.GL_VERTEX_SHADER, vertex))
            GLES20.glAttachShader(p, compile(GLES20.GL_FRAGMENT_SHADER, fragment))
            GLES20.glLinkProgram(p)
            return p
        }
    }
}

/** Escolhe uma configuração EGL RGBA8888 que também sirva para gravar (EGL_RECORDABLE_ANDROID). */
private class RecordableConfigChooser : GLSurfaceView.EGLConfigChooser {
    override fun chooseConfig(egl: EGL10, display: EGLDisplay): EGLConfig {
        val base = intArrayOf(
            EGL10.EGL_RED_SIZE, 8, EGL10.EGL_GREEN_SIZE, 8, EGL10.EGL_BLUE_SIZE, 8, EGL10.EGL_ALPHA_SIZE, 8,
            EGL10.EGL_RENDERABLE_TYPE, 4 /* EGL_OPENGL_ES2_BIT */
        )
        val withRecordable = base + intArrayOf(LensRenderer.EGL_RECORDABLE_ANDROID, 1, EGL10.EGL_NONE)
        return choose(egl, display, withRecordable) ?: choose(egl, display, base + intArrayOf(EGL10.EGL_NONE))
            ?: throw IllegalStateException("Nenhuma configuração EGL disponível")
    }

    private fun choose(egl: EGL10, display: EGLDisplay, attribs: IntArray): EGLConfig? {
        val configs = arrayOfNulls<EGLConfig>(1)
        val num = IntArray(1)
        if (!egl.eglChooseConfig(display, attribs, configs, 1, num) || num[0] == 0) return null
        return configs[0]
    }
}
