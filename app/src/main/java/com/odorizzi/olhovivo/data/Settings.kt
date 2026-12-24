package com.odorizzi.olhovivo.data

import android.content.Context
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import java.security.MessageDigest
import java.security.SecureRandom

enum class ThemeMode { SYSTEM, LIGHT, DARK }

/** Como a lista de câmeras mostra cada uma: ao vivo, última imagem parada ou lista compacta. */
enum class PreviewMode { LIVE, STATIC, LIST }

/** Idioma do app (português do Brasil é o padrão). */
enum class AppLanguage(val code: String, val label: String) {
    PT_BR("pt", "Português (Brasil)"),
    EN("en", "English"),
    ES("es", "Español")
}

data class AppSettings(
    /** Desbloqueio com digital, rosto, PIN/padrão/senha do celular. */
    val biometricEnabled: Boolean = false,
    /** PIN próprio do OlhoVivo (guardado só como hash). Vazio = sem PIN. */
    val pinHash: String = "",
    val pinSalt: String = "",
    val pinLength: Int = 0,
    val lockOnLeave: Boolean = true,
    /** Tempo fora do app até pedir o desbloqueio: 0 = imediato, 10, 15 ou 30 segundos. */
    val lockDelaySec: Int = 0,
    val previewMode: PreviewMode = PreviewMode.STATIC,
    val language: AppLanguage = AppLanguage.PT_BR,
    /** Atalho volume + e − juntos para a câmera flutuante. */
    val volumeShortcut: Boolean = true,
    /** Ao sair do app pela tela de uma câmera, ela continua numa janela flutuante. */
    val floatOnLeave: Boolean = false,
    val gridColumns: Int = 1,
    val useSubstream: Boolean = true,
    val rtspTcp: Boolean = true,
    val startMuted: Boolean = true,
    /** Volume do som que vem da câmera no app, 0 a 100. 50 = volume original; acima disso amplifica. */
    val cameraVolume: Int = 100,
    /** Volume do alto-falante da própria câmera (voz "conectando", "Wi-Fi conectado"...), 0 a 100. */
    val speakerVolume: Int = 50,
    /** Vídeo pelo protocolo nativo nas câmeras ICSee/Xmeye (mais rápido). */
    val nativeVideo: Boolean = true,
    val themeMode: ThemeMode = ThemeMode.SYSTEM,
    val dynamicColor: Boolean = false,
    val onboardedNotifications: Boolean = false
) {
    val hasPin: Boolean get() = pinHash.isNotBlank()
    /** Ganho do som da câmera: 0 a 2 (50% = 1, o volume original). */
    val cameraGain: Float get() = cameraVolume.coerceIn(0, 100) / 50f
    val hasLock: Boolean get() = biometricEnabled || hasPin
}

class SettingsRepository(context: Context) {
    private val prefs = context.applicationContext.getSharedPreferences("settings", Context.MODE_PRIVATE)
    private val _state = MutableStateFlow(read())
    val state: StateFlow<AppSettings> = _state.asStateFlow()
    val value: AppSettings get() = _state.value

    fun update(change: (AppSettings) -> AppSettings) {
        val next = change(_state.value)
        _state.value = next
        write(next)
    }

    // ---------- PIN próprio ----------

    fun setPin(pin: String) {
        val salt = ByteArray(16).also { SecureRandom().nextBytes(it) }.joinToString("") { "%02x".format(it) }
        update { it.copy(pinSalt = salt, pinHash = hash(salt, pin), pinLength = pin.length) }
    }

    fun clearPin() = update { it.copy(pinSalt = "", pinHash = "", pinLength = 0) }

    fun checkPin(pin: String): Boolean {
        val s = value
        return s.hasPin && hash(s.pinSalt, pin) == s.pinHash
    }

    private fun hash(salt: String, pin: String): String =
        MessageDigest.getInstance("SHA-256").digest((salt + pin).toByteArray())
            .joinToString("") { "%02x".format(it) }

    private fun read() = AppSettings(
        biometricEnabled = prefs.getBoolean("biometricEnabled", false),
        pinHash = prefs.getString("pinHash", "").orEmpty(),
        pinSalt = prefs.getString("pinSalt", "").orEmpty(),
        pinLength = prefs.getInt("pinLength", 0),
        lockOnLeave = prefs.getBoolean("lockOnLeave", true),
        lockDelaySec = prefs.getInt("lockDelaySec", 0),
        previewMode = if (!prefs.getBoolean("previewStaticV2", false)) PreviewMode.STATIC
            else runCatching { PreviewMode.valueOf(prefs.getString("previewMode", "STATIC")!!) }.getOrDefault(PreviewMode.STATIC),
        language = runCatching { AppLanguage.valueOf(prefs.getString("language", "PT_BR")!!) }.getOrDefault(AppLanguage.PT_BR),
        volumeShortcut = prefs.getBoolean("volumeShortcut", true),
        floatOnLeave = prefs.getBoolean("floatOnLeave", false),
        gridColumns = prefs.getInt("gridColumns", 1),
        useSubstream = prefs.getBoolean("useSubstream", true),
        rtspTcp = prefs.getBoolean("rtspTcp", true),
        startMuted = prefs.getBoolean("startMuted", true),
        cameraVolume = prefs.getInt("camVolume", 100).coerceIn(0, 100),
        speakerVolume = prefs.getInt("speakerVolume", 50).coerceIn(0, 100),
        nativeVideo = prefs.getBoolean("nativeVideo", true),
        themeMode = runCatching { ThemeMode.valueOf(prefs.getString("themeMode", "SYSTEM")!!) }
            .getOrDefault(ThemeMode.SYSTEM),
        dynamicColor = prefs.getBoolean("dynamicColor", false),
        onboardedNotifications = prefs.getBoolean("onboardedNotifications", false)
    )

    private fun write(s: AppSettings) {
        prefs.edit()
            .putBoolean("biometricEnabled", s.biometricEnabled)
            .putString("pinHash", s.pinHash)
            .putString("pinSalt", s.pinSalt)
            .putInt("pinLength", s.pinLength)
            .putBoolean("lockOnLeave", s.lockOnLeave)
            .putInt("lockDelaySec", s.lockDelaySec)
            .putString("previewMode", s.previewMode.name)
            .putBoolean("previewStaticV2", true)
            .putString("language", s.language.name)
            .putBoolean("volumeShortcut", s.volumeShortcut)
            .putBoolean("floatOnLeave", s.floatOnLeave)
            .putInt("gridColumns", s.gridColumns)
            .putBoolean("useSubstream", s.useSubstream)
            .putBoolean("rtspTcp", s.rtspTcp)
            .putBoolean("startMuted", s.startMuted)
            .putInt("camVolume", s.cameraVolume)
            .putInt("speakerVolume", s.speakerVolume)
            .putBoolean("nativeVideo", s.nativeVideo)
            .putString("themeMode", s.themeMode.name)
            .putBoolean("dynamicColor", s.dynamicColor)
            .putBoolean("onboardedNotifications", s.onboardedNotifications)
            .apply()
    }
}
