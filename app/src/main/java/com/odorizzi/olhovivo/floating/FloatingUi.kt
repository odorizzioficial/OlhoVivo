package com.odorizzi.olhovivo.floating

import android.annotation.SuppressLint
import android.content.Context
import android.content.res.Configuration
import android.graphics.PixelFormat
import android.graphics.Typeface
import android.graphics.drawable.GradientDrawable
import android.util.TypedValue
import android.view.GestureDetector
import android.view.Gravity
import android.view.MotionEvent
import android.view.ScaleGestureDetector
import android.view.View
import android.view.ViewGroup
import android.view.WindowManager
import android.widget.FrameLayout
import android.widget.LinearLayout
import android.widget.ScrollView
import android.widget.TextView
import com.odorizzi.olhovivo.App
import com.odorizzi.olhovivo.data.Camera
import com.odorizzi.olhovivo.net.Reach
import com.odorizzi.olhovivo.netip.NetipPool
import com.odorizzi.olhovivo.player.CameraStream
import com.odorizzi.olhovivo.player.LensGlView
import com.odorizzi.olhovivo.player.LensView
import com.odorizzi.olhovivo.player.LiveStatus
import com.odorizzi.olhovivo.player.LiveStream
import com.odorizzi.olhovivo.player.NetipStream
import com.odorizzi.olhovivo.player.ThumbCache
import com.odorizzi.olhovivo.util.t
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.delay
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch

/**
 * Menu de câmeras e janela flutuante. Usado pelo serviço de acessibilidade
 * (atalho de volume) e pelo serviço de sobreposição (bloco de Configurações
 * rápidas, atalhos do ícone, botão "Flutuar" e "continuar flutuando ao sair").
 */
class FloatingUi(
    private val context: Context,
    private val wm: WindowManager,
    private val windowType: Int,
    /** Chamado quando não sobra nenhuma janela aberta. */
    private val onEmpty: () -> Unit
) {
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Main.immediate)
    private var picker: View? = null
    private var popup: FloatingPopup? = null
    private var switching = false

    val isEmpty: Boolean get() = picker == null && popup == null

    private val dark: Boolean
        get() = (context.resources.configuration.uiMode and Configuration.UI_MODE_NIGHT_MASK) == Configuration.UI_MODE_NIGHT_YES

    private fun dp(v: Int) = TypedValue.applyDimension(TypedValue.COMPLEX_UNIT_DIP, v.toFloat(), context.resources.displayMetrics).toInt()

    fun params(w: Int, h: Int) = WindowManager.LayoutParams(
        w, h, windowType,
        WindowManager.LayoutParams.FLAG_NOT_FOCUSABLE or
            WindowManager.LayoutParams.FLAG_NOT_TOUCH_MODAL or
            WindowManager.LayoutParams.FLAG_LAYOUT_IN_SCREEN,
        PixelFormat.TRANSLUCENT
    )

    private fun closePicker() {
        picker?.let { runCatching { wm.removeView(it) } }
        picker = null
        if (isEmpty) onEmpty()
    }

    fun closeAll() {
        picker?.let { runCatching { wm.removeView(it) } }
        picker = null
        popup?.close()
        popup = null
        scope.cancel()
    }

    private fun chip(text: String, primary: Boolean, onClick: () -> Unit) = TextView(context).apply {
        this.text = text
        setTextSize(TypedValue.COMPLEX_UNIT_SP, 14f)
        setTypeface(typeface, Typeface.BOLD)
        setTextColor(if (primary) 0xFFFFFFFF.toInt() else if (dark) 0xFFD0DAFF.toInt() else 0xFF0040A8.toInt())
        setPadding(dp(14), dp(8), dp(14), dp(8))
        background = GradientDrawable().apply {
            cornerRadius = dp(20).toFloat()
            setColor(if (primary) 0xFF0040A8.toInt() else if (dark) 0xFF2B3550.toInt() else 0xFFE3E8FF.toInt())
        }
        setOnClickListener { onClick() }
    }

    private fun isDual(camera: Camera): Boolean = when (camera.lenses) {
        2 -> true
        1 -> false
        else -> ThumbCache.peek(camera.id)?.let { it.width.toFloat() / it.height < 1.2f }
            ?: runCatching {
                val f = java.io.File(java.io.File(context.cacheDir, "thumbs"), "${camera.id}.jpg")
                val o = android.graphics.BitmapFactory.Options().apply { inJustDecodeBounds = true }
                android.graphics.BitmapFactory.decodeFile(f.absolutePath, o)
                // Sem miniatura ainda: mostra as opções de lente mesmo assim.
                o.outWidth <= 0 || o.outWidth.toFloat() / o.outHeight < 1.2f
            }.getOrDefault(true)
    }

    @SuppressLint("ClickableViewAccessibility")
    fun showPicker(only: String? = null) {
        if (picker != null) closePicker()
        val all = App.cameras.cameras.value
        val one = only?.let { id -> all.firstOrNull { it.id == id } }
        // Atalho de uma câmera de uma lente só: abre direto.
        if (one != null && !isDual(one)) {
            open(one.id, LensView.BOTH)
            return
        }
        val cameras = if (one != null) listOf(one) else all
        val fg = if (dark) 0xFFE2E2EB.toInt() else 0xFF1A1B22.toInt()
        val sub = if (dark) 0xFFC3C6D5.toInt() else 0xFF434653.toInt()

        val root = FrameLayout(context).apply {
            setBackgroundColor(0x99000000.toInt())
            setOnClickListener { closePicker() }
        }
        val panel = LinearLayout(context).apply {
            orientation = LinearLayout.VERTICAL
            isClickable = true
            setPadding(dp(20), dp(20), dp(20), dp(12))
            background = GradientDrawable().apply {
                cornerRadius = dp(28).toFloat()
                setColor(if (dark) 0xFF1E1F26.toInt() else 0xFFFAF8FF.toInt())
            }
        }
        panel.addView(TextView(context).apply {
            text = t("Câmera flutuante")
            setTextSize(TypedValue.COMPLEX_UNIT_SP, 20f)
            setTypeface(typeface, Typeface.BOLD)
            setTextColor(fg)
        })
        panel.addView(TextView(context).apply {
            text = if (cameras.isEmpty()) t("Nenhuma câmera no OlhoVivo ainda.") else t("Escolha a câmera e a lente")
            setTextSize(TypedValue.COMPLEX_UNIT_SP, 14f)
            setTextColor(sub)
            setPadding(0, dp(4), 0, dp(12))
        })
        val list = LinearLayout(context).apply { orientation = LinearLayout.VERTICAL }
        cameras.forEach { cam ->
            val row = LinearLayout(context).apply {
                orientation = LinearLayout.VERTICAL
                setPadding(0, dp(8), 0, dp(8))
            }
            row.addView(TextView(context).apply {
                text = cam.name
                setTextSize(TypedValue.COMPLEX_UNIT_SP, 16f)
                setTypeface(typeface, Typeface.BOLD)
                setTextColor(fg)
            })
            val buttons = LinearLayout(context).apply {
                orientation = LinearLayout.HORIZONTAL
                setPadding(0, dp(6), 0, 0)
            }
            fun add(label: String, primary: Boolean, lens: LensView) {
                buttons.addView(chip(label, primary) { open(cam.id, lens) }, LinearLayout.LayoutParams(
                    ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT
                ).apply { marginEnd = dp(8) })
            }
            if (isDual(cam)) {
                add(t("Lente 1"), true, LensView.TOP)
                add(t("Lente 2"), true, LensView.BOTTOM)
                add(t("Ambas"), false, LensView.BOTH)
            } else {
                add(t("Abrir"), true, LensView.BOTH)
            }
            row.addView(buttons)
            list.addView(row)
        }
        val scroll = ScrollView(context).apply { addView(list) }
        panel.addView(scroll, LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, 0, 1f))
        panel.addView(TextView(context).apply {
            text = t("Fechar")
            gravity = Gravity.END
            setTextSize(TypedValue.COMPLEX_UNIT_SP, 15f)
            setTypeface(typeface, Typeface.BOLD)
            setTextColor(if (dark) 0xFFB3C5FF.toInt() else 0xFF0040A8.toInt())
            setPadding(dp(8), dp(14), dp(8), dp(6))
            setOnClickListener { closePicker() }
        })
        val metrics = context.resources.displayMetrics
        val maxH = (metrics.heightPixels * 0.7f).toInt()
        val wanted = dp(130) + cameras.size.coerceAtLeast(1) * dp(84)
        root.addView(panel, FrameLayout.LayoutParams(dp(340).coerceAtMost(metrics.widthPixels - dp(32)), minOf(maxH, wanted), Gravity.CENTER))
        picker = root
        runCatching { wm.addView(root, params(WindowManager.LayoutParams.MATCH_PARENT, WindowManager.LayoutParams.MATCH_PARENT)) }
            .onFailure { picker = null; if (isEmpty) onEmpty() }
    }

    fun open(cameraId: String, lens: LensView) {
        val camera = App.cameras.get(cameraId) ?: return
        picker?.let { runCatching { wm.removeView(it) } }
        picker = null
        val old = popup
        popup = null
        switching = true
        old?.close()
        switching = false
        var created: FloatingPopup? = null
        created = runCatching {
            FloatingPopup(context, wm, camera, lens, scope, ::params) {
                if (popup === created) popup = null
                if (isEmpty && !switching) onEmpty()
            }
        }.getOrNull()
        popup = created
        if (isEmpty) onEmpty()
    }
}

/**
 * A janela flutuante: vídeo (com o recorte da lente), arrastar para mover,
 * pinça para mudar o tamanho, dois toques para SD ⇄ HD, ✕ para fechar.
 * Posição e tamanho ficam salvos.
 */
@SuppressLint("ClickableViewAccessibility")
private class FloatingPopup(
    private val context: Context,
    private val wm: WindowManager,
    private val camera: Camera,
    private var lens: LensView,
    private val scope: CoroutineScope,
    params: (Int, Int) -> WindowManager.LayoutParams,
    private val onClosed: () -> Unit
) {
    private val prefs = context.getSharedPreferences("floating", Context.MODE_PRIVATE)
    private val metrics = context.resources.displayMetrics
    private val minW = (160 * metrics.density).toInt()
    private val root = FrameLayout(context)
    private val gl = LensGlView(context)
    private var stream: CameraStream? = null
    /** Fora de casa sem portas abertas: vídeo pela nuvem P2P. */
    private var cloud: com.odorizzi.olhovivo.p2p.CloudPlayer? = null
    private var target: Camera = camera
    private var hq = false
    private var aspect = 16f / 9f
    private var watcher: Job? = null
    private var closed = false
    private val lp: WindowManager.LayoutParams

    init {
        val w = prefs.getInt("w", (metrics.widthPixels * 0.6f).toInt()).coerceIn(minW, metrics.widthPixels)
        lp = params(w, (w / aspect).toInt()).apply {
            gravity = Gravity.TOP or Gravity.START
            x = prefs.getInt("x", metrics.widthPixels - w - (16 * metrics.density).toInt())
            y = prefs.getInt("y", (120 * metrics.density).toInt())
        }
        root.setBackgroundColor(0xFF000000.toInt())
        root.addView(gl, FrameLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT))

        val touch = View(context)
        root.addView(touch, FrameLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT))
        val close = TextView(context).apply {
            text = "✕"
            setTextColor(0xFFFFFFFF.toInt())
            setTextSize(TypedValue.COMPLEX_UNIT_SP, 16f)
            gravity = Gravity.CENTER
            background = GradientDrawable().apply {
                shape = GradientDrawable.OVAL
                setColor(0x99000000.toInt())
            }
            setOnClickListener { close() }
        }
        val s = (30 * metrics.density).toInt()
        root.addView(close, FrameLayout.LayoutParams(s, s, Gravity.TOP or Gravity.END).apply {
            val m = (6 * metrics.density).toInt()
            setMargins(m, m, m, m)
        })

        // Trocar de lente sem fechar a janela: Lente 1 → Lente 2 → Ambas.
        val lensBtn = TextView(context).apply {
            text = lensLabel()
            setTextColor(0xFFFFFFFF.toInt())
            setTextSize(TypedValue.COMPLEX_UNIT_SP, 12f)
            gravity = Gravity.CENTER
            val p = (8 * metrics.density).toInt()
            setPadding(p, p / 2, p, p / 2)
            background = GradientDrawable().apply {
                cornerRadius = 40 * metrics.density
                setColor(0x99000000.toInt())
            }
            visibility = if (camera.lenses == 1) View.GONE else View.VISIBLE
        }
        lensBtn.setOnClickListener {
            lens = when (lens) {
                LensView.TOP -> LensView.BOTTOM
                LensView.BOTTOM -> LensView.BOTH
                else -> LensView.TOP
            }
            lensBtn.text = lensLabel()
            if (stream != null) watch()
        }
        root.addView(lensBtn, FrameLayout.LayoutParams(ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT, Gravity.TOP or Gravity.START).apply {
            val m = (6 * metrics.density).toInt()
            setMargins(m, m, m, m)
        })

        addActionMenu()

        gl.onSurfaceReady = { slot, surface -> if (slot == 0) stream?.setSurface(surface) }
        setupGestures(touch)
        wm.addView(root, lp)
        scope.launch {
            // Em casa usa o IP local; fora dela, o endereço externo.
            target = Reach.resolve(camera)
            if (closed) return@launch
            if (target.isCloudView) {
                val p = com.odorizzi.olhovivo.p2p.CloudPlayer(context, target, scope, hq, true)
                root.addView(p.view, 1, FrameLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT))
                cloud = p
                p.start()
                return@launch
            }
            stream = openStream()
            gl.surface(0)?.let { stream?.setSurface(it) }
            watch()
        }
    }

    private fun openStream(): CameraStream {
        val native = App.settings.value.nativeVideo && NetipPool.likely(camera)
        return if (native) {
            NetipStream(camera, if (hq) "Main" else "Extra1", true, scope)
        } else {
            val url = target.playUrl(sub = !hq)
            LiveStream(context, url, App.settings.value.rtspTcp, true, scope,
                fallbackUrl = target.playUrl(sub = false).takeIf { it != url })
        }
    }

    /** Acompanha o tamanho do vídeo para acertar a proporção da janela e o recorte da lente. */
    private fun watch() {
        watcher?.cancel()
        watcher = scope.launch {
            var lastW = -1
            var lastH = -1
            while (isActive) {
                val st = stream ?: break
                val w = st.videoWidth
                val h = st.videoHeight
                if (w > 0 && h > 0 && (w != lastW || h != lastH)) {
                    lastW = w
                    lastH = h
                    val dual = when (camera.lenses) {
                        2 -> true
                        1 -> false
                        else -> st.looksDual()
                    }
                    gl.show(0, w, h)
                    gl.setLayout(dual, if (dual) lens else LensView.BOTH)
                    val fa = w.toFloat() / h
                    aspect = if (dual && lens != LensView.BOTH) fa * 2f else fa
                    lp.height = (lp.width / aspect).toInt()
                    runCatching { wm.updateViewLayout(root, lp) }
                }
                if (st.status == LiveStatus.ERROR) delay(1_000) else delay(300)
            }
        }
    }

    private fun setupGestures(view: View) {
        var downX = 0f
        var downY = 0f
        var startX = 0
        var startY = 0
        var scaling = false
        val scale = ScaleGestureDetector(context, object : ScaleGestureDetector.SimpleOnScaleGestureListener() {
            override fun onScaleBegin(detector: ScaleGestureDetector): Boolean {
                scaling = true
                return true
            }

            override fun onScale(detector: ScaleGestureDetector): Boolean {
                val newW = (lp.width * detector.scaleFactor).toInt().coerceIn(minW, metrics.widthPixels)
                lp.width = newW
                lp.height = (newW / aspect).toInt()
                runCatching { wm.updateViewLayout(root, lp) }
                return true
            }
        })
        val taps = GestureDetector(context, object : GestureDetector.SimpleOnGestureListener() {
            override fun onDoubleTap(e: MotionEvent): Boolean {
                switchQuality()
                return true
            }
        })
        view.setOnTouchListener { _, e ->
            scale.onTouchEvent(e)
            taps.onTouchEvent(e)
            when (e.actionMasked) {
                MotionEvent.ACTION_DOWN -> {
                    scaling = false
                    downX = e.rawX
                    downY = e.rawY
                    startX = lp.x
                    startY = lp.y
                }
                MotionEvent.ACTION_MOVE -> if (!scaling && e.pointerCount == 1) {
                    lp.x = (startX + (e.rawX - downX)).toInt().coerceIn(-lp.width / 2, metrics.widthPixels - lp.width / 2)
                    lp.y = (startY + (e.rawY - downY)).toInt().coerceIn(0, metrics.heightPixels - lp.height / 2)
                    runCatching { wm.updateViewLayout(root, lp) }
                }
                MotionEvent.ACTION_UP, MotionEvent.ACTION_CANCEL -> save()
            }
            true
        }
    }

    // ---------- Botão flutuante: foto e gravação ----------
    private var recording = false
    private var recordStart = 0L
    private var recTicker: Job? = null
    private lateinit var fab: TextView
    private lateinit var menu: LinearLayout
    private lateinit var recItem: TextView

    private fun toast(text: String) =
        android.widget.Toast.makeText(context, text, android.widget.Toast.LENGTH_SHORT).show()

    private fun pill(text: String, onClick: () -> Unit) = TextView(context).apply {
        this.text = text
        setTextColor(0xFFFFFFFF.toInt())
        setTextSize(TypedValue.COMPLEX_UNIT_SP, 13f)
        setTypeface(typeface, Typeface.BOLD)
        val p = (10 * metrics.density).toInt()
        setPadding(p, p / 2, p, p / 2)
        background = GradientDrawable().apply { cornerRadius = 40 * metrics.density; setColor(0xCC000000.toInt()) }
        setOnClickListener { onClick() }
    }

    private fun addActionMenu() {
        val m = (6 * metrics.density).toInt()
        val size = (34 * metrics.density).toInt()
        menu = LinearLayout(context).apply {
            orientation = LinearLayout.HORIZONTAL
            visibility = View.GONE
        }
        menu.addView(pill("📷 " + t("Foto")) { takePhoto(); menu.visibility = View.GONE },
            LinearLayout.LayoutParams(ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT).apply { marginEnd = m })
        recItem = pill("⏺ " + t("Gravar")) { toggleRecord(); menu.visibility = View.GONE }
        menu.addView(recItem)
        root.addView(menu, FrameLayout.LayoutParams(ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT, Gravity.BOTTOM or Gravity.END).apply {
            setMargins(m, m, size + m * 2, m)
        })
        fab = TextView(context).apply {
            text = "⋯"
            setTextColor(0xFFFFFFFF.toInt())
            setTextSize(TypedValue.COMPLEX_UNIT_SP, 18f)
            gravity = Gravity.CENTER
            background = GradientDrawable().apply { shape = GradientDrawable.OVAL; setColor(0x99000000.toInt()) }
            setOnClickListener { menu.visibility = if (menu.visibility == View.VISIBLE) View.GONE else View.VISIBLE }
        }
        root.addView(fab, FrameLayout.LayoutParams(size, size, Gravity.BOTTOM or Gravity.END).apply { setMargins(m, m, m, m) })
    }

    private fun takePhoto() {
        scope.launch {
            val c = cloud
            val bmp = if (c != null) {
                val f = kotlinx.coroutines.withContext(Dispatchers.IO) { c.capture() }
                f?.let { kotlinx.coroutines.withContext(Dispatchers.IO) { android.graphics.BitmapFactory.decodeFile(it.absolutePath) } }.also { f?.delete() }
            } else com.odorizzi.olhovivo.util.Snapshot.capture(gl)
            if (bmp == null) { toast(t("Espere a imagem aparecer")); return@launch }
            val ok = com.odorizzi.olhovivo.util.Snapshot.save(context, bmp, camera.name)
            toast(if (ok) t("Foto salva em Imagens/OlhoVivo") else t("Não foi possível salvar a foto"))
        }
    }

    private fun toggleRecord() {
        if (recording) { stopRecord(); return }
        val c = cloud
        if (c != null) {
            if (c.startRecord()) onRecording(true) else toast(t("Não deu para gravar"))
            return
        }
        if (stream?.status != LiveStatus.LIVE) { toast(t("Espere a imagem aparecer")); return }
        val file = java.io.File(context.cacheDir, "rec_${System.currentTimeMillis()}.mp4")
        gl.startRecording(file) { ok ->
            scope.launch { if (ok) onRecording(true) else toast(t("Este celular não conseguiu gravar")) }
        }
    }

    private fun onRecording(on: Boolean) {
        recording = on
        recTicker?.cancel()
        if (on) {
            recordStart = System.currentTimeMillis()
            recItem.text = "⏹ " + t("Parar")
            recTicker = scope.launch {
                while (isActive && recording) {
                    val sec = (System.currentTimeMillis() - recordStart) / 1000
                    fab.text = String.format(java.util.Locale.US, "%d:%02d", sec / 60, sec % 60)
                    fab.setTextSize(TypedValue.COMPLEX_UNIT_SP, 10f)
                    (fab.background as? GradientDrawable)?.setColor(0xCCD32F2F.toInt())
                    delay(500)
                }
            }
        } else {
            recItem.text = "⏺ " + t("Gravar")
            fab.text = "⋯"
            fab.setTextSize(TypedValue.COMPLEX_UNIT_SP, 18f)
            (fab.background as? GradientDrawable)?.setColor(0x99000000.toInt())
        }
    }

    private fun stopRecord() {
        val c = cloud
        onRecording(false)
        if (c != null) {
            scope.launch {
                val file = kotlinx.coroutines.withContext(Dispatchers.IO) { c.stopRecord() }
                val ok = file != null && com.odorizzi.olhovivo.util.Snapshot.saveVideo(context, file, camera.name)
                file?.delete()
                toast(if (ok) t("Vídeo salvo em Mídia") else t("Nada foi gravado"))
            }
            return
        }
        gl.stopRecording { file ->
            App.scope.launch {
                val ok = file != null && com.odorizzi.olhovivo.util.Snapshot.saveVideo(context, file, camera.name)
                toast(if (ok) t("Vídeo salvo em Filmes/OlhoVivo") else t("Nada foi gravado"))
            }
        }
    }

    private fun lensLabel(): String = when (lens) {
        LensView.TOP -> t("Lente 1")
        LensView.BOTTOM -> t("Lente 2")
        else -> t("Ambas")
    }

    private fun switchQuality() {
        cloud?.let { hq = !hq; it.setQuality(hq); return }
        val old = stream ?: return
        hq = !hq
        stream = openStream()
        gl.surface(0)?.let { stream?.setSurface(it) }
        old.release()
        watch()
    }

    private fun save() {
        prefs.edit().putInt("x", lp.x).putInt("y", lp.y).putInt("w", lp.width).apply()
    }

    fun close() {
        if (closed) return
        closed = true
        if (recording) stopRecord()
        save()
        watcher?.cancel()
        stream?.release()
        cloud?.release()
        runCatching { wm.removeView(root) }
        gl.releaseSurfaces()
        onClosed()
    }
}
