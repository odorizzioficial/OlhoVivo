package com.odorizzi.olhovivo.netip

import android.util.Log
import com.odorizzi.olhovivo.App
import com.odorizzi.olhovivo.data.Camera
import org.json.JSONArray
import org.json.JSONObject

/**
 * Volume do alto-falante da própria câmera ("fVideo.Volume"): é ele que fala
 * "conectando", "Wi-Fi conectado" etc. (e toca a sua voz no "Falar").
 */
object CameraSpeaker {

    /** Grava o volume (0 a 100) na câmera. True se a câmera aceitou. */
    suspend fun apply(camera: Camera, target: Camera = camera, volume: Int): Boolean = runCatching {
        NetipPool.use(target) { c ->
            val cfg = c.getConfig("fVideo.Volume") ?: return@use false
            val v = volume.coerceIn(0, 100)
            fun fix(o: JSONObject) { o.put("LeftVolume", v); o.put("RightVolume", v) }
            when (cfg) {
                is JSONArray -> for (i in 0 until cfg.length()) cfg.optJSONObject(i)?.let(::fix)
                is JSONObject -> fix(cfg)
                else -> return@use false
            }
            c.setConfig("fVideo.Volume", cfg)
            true
        }
    }.onFailure { Log.w("OlhoVivoSpeaker", "apply ${camera.name}", it) }.getOrDefault(false)

    /** Grava o volume do Ajustes se esta câmera ainda não está com ele. */
    suspend fun syncIfNeeded(camera: Camera, target: Camera = camera) {
        val want = App.settings.value.speakerVolume
        if (!NetipPool.likely(camera) || camera.speakerApplied == want) return
        if (apply(camera, target, want)) {
            App.cameras.get(camera.id)?.let { App.cameras.upsert(it.copy(speakerApplied = want)) }
        }
    }
}
