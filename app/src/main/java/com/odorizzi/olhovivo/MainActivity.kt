package com.odorizzi.olhovivo

import android.content.Intent
import android.os.Bundle
import android.os.SystemClock
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import com.odorizzi.olhovivo.floating.Floating
import androidx.compose.runtime.mutableStateOf
import androidx.compose.ui.Modifier
import androidx.fragment.app.FragmentActivity
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.odorizzi.olhovivo.auth.Biometric
import com.odorizzi.olhovivo.ui.screens.LockScreen
import com.odorizzi.olhovivo.ui.screens.MainScreen
import com.odorizzi.olhovivo.ui.theme.OlhoVivoTheme
import com.odorizzi.olhovivo.update.UpdateNav

/**
 * FragmentActivity (e não ComponentActivity) porque o BiometricPrompt precisa
 * dela. Fluxo: desbloqueio (se ligado: digital/rosto/senha do celular ou PIN) → câmeras.
 */
/** Navegação vinda de fora da tela principal (atalhos, notificações, bloqueio). */
object AppNav {
    /** Página de Ajustes a abrir (ex.: "floating"). */
    val settingsPage = kotlinx.coroutines.flow.MutableStateFlow<String?>(null)
    /** true = bloquear o app agora. */
    val lockNow = kotlinx.coroutines.flow.MutableStateFlow(false)
    /** Câmera aberta na tela da câmera (id, lente), para "continuar flutuando ao sair". */
    val liveCamera = kotlinx.coroutines.flow.MutableStateFlow<Pair<String, com.odorizzi.olhovivo.player.LensView>?>(null)
}

class MainActivity : FragmentActivity() {

    private val locked = mutableStateOf(false)
    private var stoppedAt = 0L

    override fun onResume() {
        super.onResume()
        // Vigia com IA: garante que está rodando se estiver ligado.
        com.odorizzi.olhovivo.ai.WatchService.sync(this)
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        enableEdgeToEdge()
        super.onCreate(savedInstanceState)
        val unlockedBefore = savedInstanceState?.getBoolean(KEY_UNLOCKED, false) ?: false
        locked.value = shouldUseLock() && !unlockedBefore
        handleIntent(intent)

        setContent {
            val settings by App.settings.state.collectAsStateWithLifecycle()
            val lockNow by AppNav.lockNow.collectAsStateWithLifecycle()
            val account by com.odorizzi.olhovivo.auth.GoogleAccount.state.collectAsStateWithLifecycle()
            LaunchedEffect(lockNow) {
                if (lockNow) {
                    if (shouldUseLock()) locked.value = true
                    AppNav.lockNow.value = false
                }
            }
            OlhoVivoTheme(mode = settings.themeMode, dynamicColor = settings.dynamicColor) {
                Surface(modifier = Modifier.fillMaxSize(), color = MaterialTheme.colorScheme.background) {
                    // Trocar o idioma redesenha tudo com os textos novos.
                    key(settings.language) {
                        if (locked.value && settings.hasLock) {
                            LockScreen(onUnlocked = { locked.value = false })
                        } else if (account.mode == com.odorizzi.olhovivo.auth.GoogleAccount.Mode.UNSET) {
                            com.odorizzi.olhovivo.ui.screens.WelcomeScreen()
                        } else {
                            MainScreen()
                            com.odorizzi.olhovivo.ui.screens.AskPermissionsOnce()
                        }
                    }
                }
            }
        }
    }

    private fun shouldUseLock(): Boolean {
        val s = App.settings.value
        return s.hasPin || (s.biometricEnabled && Biometric.isAvailable(this))
    }

    override fun onStart() {
        super.onStart()
        val s = App.settings.value
        if (stoppedAt > 0 && s.lockOnLeave && shouldUseLock() &&
            SystemClock.elapsedRealtime() - stoppedAt >= s.lockDelaySec * 1_000L
        ) {
            locked.value = true
        }
        stoppedAt = 0L
    }

    /** Saiu do app (botão início) vendo uma câmera: ela continua flutuando, se ligado. */
    override fun onUserLeaveHint() {
        super.onUserLeaveHint()
        val live = AppNav.liveCamera.value ?: return
        if (App.settings.value.floatOnLeave && Floating.canShow(this)) {
            Floating.open(this, live.first, live.second)
        }
    }

    override fun onStop() {
        super.onStop()
        if (!isChangingConfigurations) stoppedAt = SystemClock.elapsedRealtime()
    }

    override fun onSaveInstanceState(outState: Bundle) {
        super.onSaveInstanceState(outState)
        outState.putBoolean(KEY_UNLOCKED, !locked.value)
    }

    override fun onNewIntent(intent: Intent) {
        super.onNewIntent(intent)
        setIntent(intent)
        handleIntent(intent)
    }

    private fun handleIntent(intent: Intent?) {
        if (intent?.getBooleanExtra(UpdateNav.EXTRA_ABRIR_ATUALIZACAO, false) == true) {
            UpdateNav.abrir.value = true
        }
        if (intent?.action == ACTION_FLOAT_SETTINGS) {
            AppNav.settingsPage.value = "floating"
        }
    }

    companion object {
        private const val KEY_UNLOCKED = "unlocked"
        const val ACTION_FLOAT_SETTINGS = "com.odorizzi.olhovivo.FLOAT_SETTINGS"
    }
}
