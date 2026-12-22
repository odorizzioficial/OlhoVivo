package com.odorizzi.olhovivo.floating

import android.accessibilityservice.AccessibilityService
import android.content.Context
import android.media.AudioManager
import android.os.Handler
import android.os.Looper
import android.os.SystemClock
import android.view.KeyEvent
import android.view.WindowManager
import android.view.accessibility.AccessibilityEvent
import com.odorizzi.olhovivo.App
import com.odorizzi.olhovivo.player.LensView

/**
 * Câmera flutuante pelo atalho dos botões de volume. Este serviço de
 * acessibilidade só faz duas coisas:
 *  1. percebe volume + e volume − apertados juntos (em qualquer tela);
 *  2. mostra o menu de câmeras/lentes e a janela flutuante com o vídeo.
 * Ele não lê o conteúdo das telas (canRetrieveWindowContent = false).
 *
 * Para o volume não "pular" na tela ao fazer o atalho, cada aperto de volume
 * espera um instante pelo outro botão. Se o outro não vier, o app muda o
 * volume ele mesmo, como o Android faria.
 */
class FloatingCameraService : AccessibilityService() {

    private val main = Handler(Looper.getMainLooper())
    private var ui: FloatingUi? = null
    private lateinit var audio: AudioManager

    private var upDownAt = 0L
    private var downDownAt = 0L
    private var upHeld = false
    private var downHeld = false
    private var comboActive = false
    /** Tecla que já virou "volume normal" (as repetições de segurar mudam o volume). */
    private var passthroughKey = 0
    private var pendingKey = 0
    private val pendingAdjust = Runnable { firePending() }

    override fun onServiceConnected() {
        super.onServiceConnected()
        instance = this
        audio = getSystemService(AudioManager::class.java)
        ui = FloatingUi(this, getSystemService(WindowManager::class.java), WindowManager.LayoutParams.TYPE_ACCESSIBILITY_OVERLAY) { }
    }

    override fun onAccessibilityEvent(event: AccessibilityEvent?) = Unit
    override fun onInterrupt() = Unit

    fun showPicker(only: String? = null) = ui?.showPicker(only)
    fun open(cameraId: String, lens: LensView) = ui?.open(cameraId, lens)

    private fun adjust(code: Int) {
        val dir = if (code == KeyEvent.KEYCODE_VOLUME_UP) AudioManager.ADJUST_RAISE else AudioManager.ADJUST_LOWER
        runCatching { audio.adjustSuggestedStreamVolume(dir, AudioManager.USE_DEFAULT_STREAM_TYPE, AudioManager.FLAG_SHOW_UI) }
    }

    private fun firePending() {
        val key = pendingKey
        pendingKey = 0
        if (key == 0 || comboActive) return
        adjust(key)
        // Continua segurado: as repetições seguintes mudam o volume direto.
        if ((key == KeyEvent.KEYCODE_VOLUME_UP && upHeld) || (key == KeyEvent.KEYCODE_VOLUME_DOWN && downHeld)) {
            passthroughKey = key
        }
    }

    override fun onKeyEvent(event: KeyEvent): Boolean {
        val code = event.keyCode
        if (code != KeyEvent.KEYCODE_VOLUME_UP && code != KeyEvent.KEYCODE_VOLUME_DOWN) return false
        if (!App.settings.value.volumeShortcut) return false
        val now = SystemClock.uptimeMillis()
        val isUp = code == KeyEvent.KEYCODE_VOLUME_UP

        when (event.action) {
            KeyEvent.ACTION_DOWN -> {
                if (event.repeatCount > 0) {
                    if (comboActive) return true
                    if (passthroughKey == code) adjust(code)
                    return true
                }
                if (isUp) { upHeld = true; upDownAt = now } else { downHeld = true; downDownAt = now }
                val otherHeld = if (isUp) downHeld else upHeld
                val otherAt = if (isUp) downDownAt else upDownAt
                // Os dois juntos (até meio segundo de diferença) = atalho.
                if (otherHeld && now - otherAt < COMBO_WINDOW_MS) {
                    main.removeCallbacks(pendingAdjust)
                    pendingKey = 0
                    passthroughKey = 0
                    comboActive = true
                    main.post { showPicker() }
                    return true
                }
                main.removeCallbacks(pendingAdjust)
                pendingKey = code
                main.postDelayed(pendingAdjust, WAIT_OTHER_MS)
                return true
            }
            KeyEvent.ACTION_UP -> {
                if (isUp) upHeld = false else downHeld = false
                if (comboActive) {
                    if (!upHeld && !downHeld) comboActive = false
                    return true
                }
                if (pendingKey == code) {
                    // Toque rápido: muda o volume agora.
                    main.removeCallbacks(pendingAdjust)
                    firePending()
                }
                if (passthroughKey == code) passthroughKey = 0
                return true
            }
        }
        return false
    }

    override fun onDestroy() {
        main.removeCallbacks(pendingAdjust)
        ui?.closeAll()
        ui = null
        if (instance === this) instance = null
        super.onDestroy()
    }

    companion object {
        private const val WAIT_OTHER_MS = 220L
        private const val COMBO_WINDOW_MS = 500L

        @Volatile
        var instance: FloatingCameraService? = null
            private set

        fun isRunning(context: Context): Boolean = instance != null
    }
}
