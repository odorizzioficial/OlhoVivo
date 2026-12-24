package com.odorizzi.olhovivo.ai

import android.content.Context
import android.media.AudioAttributes
import android.os.Bundle
import android.speech.tts.TextToSpeech
import android.util.Log
import java.util.Locale

/**
 * Voz do aviso, no alto-falante do CELULAR (volume de alarme). Guarda as
 * frases pedidas antes de o motor de voz terminar de abrir, então a primeira
 * frase não se perde.
 */
class PhoneVoice(context: Context) {
    private val pending = mutableListOf<Pair<String, Float>>()
    @Volatile private var ready = false
    private var tts: TextToSpeech? = null

    init {
        tts = TextToSpeech(context.applicationContext) { status ->
            synchronized(pending) {
                ready = status == TextToSpeech.SUCCESS
                if (!ready) { Log.w("OlhoVivoAI", "TTS falhou: $status"); return@TextToSpeech }
                val t = tts ?: return@TextToSpeech
                val br = Locale("pt", "BR")
                if (t.isLanguageAvailable(br) >= TextToSpeech.LANG_AVAILABLE) t.language = br
                t.setAudioAttributes(
                    AudioAttributes.Builder().setUsage(AudioAttributes.USAGE_ALARM)
                        .setContentType(AudioAttributes.CONTENT_TYPE_SPEECH).build()
                )
                pending.forEach { (s, v) -> say(t, s, v) }
                pending.clear()
            }
        }
    }

    fun speak(text: String, volume: Float) {
        synchronized(pending) {
            val t = tts
            if (ready && t != null) say(t, text, volume) else pending += text to volume
        }
    }

    /** Vozes em português instaladas no celular (as "naturais" do Google vêm primeiro). */
    fun voices(): List<android.speech.tts.Voice> = runCatching {
        tts?.voices.orEmpty().filter { it.locale.language == "pt" && !it.features.orEmpty().contains(TextToSpeech.Engine.KEY_FEATURE_NOT_INSTALLED) }
            .sortedWith(compareByDescending<android.speech.tts.Voice> { it.locale.country == "BR" }.thenByDescending { it.quality }.thenBy { it.isNetworkConnectionRequired }.thenBy { it.name })
    }.getOrDefault(emptyList())

    val isReady: Boolean get() = ready

    private fun say(t: TextToSpeech, text: String, volume: Float) {
        val ai = AiStore.value
        if (ai.voiceName.isNotBlank() && t.voice?.name != ai.voiceName) {
            t.voices?.firstOrNull { it.name == ai.voiceName }?.let { runCatching { t.voice = it } }
        }
        t.setSpeechRate((ai.voiceRate.coerceIn(50, 150)) / 100f)
        val params = Bundle().apply { putFloat(TextToSpeech.Engine.KEY_PARAM_VOLUME, volume.coerceIn(0.1f, 1f)) }
        t.speak(text, TextToSpeech.QUEUE_ADD, params, "ai-${System.nanoTime()}")
    }

    fun shutdown() { runCatching { tts?.shutdown() }; tts = null }

    companion object {
        @Volatile private var shared: PhoneVoice? = null
        /** Uma voz para o app inteiro (botão "Testar a voz"). */
        fun get(context: Context): PhoneVoice =
            shared ?: synchronized(this) { shared ?: PhoneVoice(context).also { shared = it } }
    }
}
