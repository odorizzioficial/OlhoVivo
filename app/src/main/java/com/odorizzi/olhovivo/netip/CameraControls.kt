package com.odorizzi.olhovivo.netip

import com.odorizzi.olhovivo.data.Camera
import com.odorizzi.olhovivo.onvif.OnvifClient
import com.odorizzi.olhovivo.onvif.OnvifImaging
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import org.json.JSONArray
import org.json.JSONObject
import java.util.Locale

/** O que a câmera permite controlar da tela principal (null = a câmera não tem). */
data class CameraFeatures(
    val loading: Boolean = true,
    val netip: Boolean = false,
    /** 0 automático, 1 colorida, 2 infravermelho (preto e branco). */
    val dayNight: Int? = null,
    /** Luz branca: Auto, KeepOpen, Close, Intelligent, Timing... */
    val whiteLight: String? = null,
    val motionDetect: Boolean? = null,
    val alarmSound: Boolean? = null,
    val trackKey: String? = null,
    val tracking: Boolean? = null,
    val tour: Boolean = false,
    val talk: Boolean = false,
    /** Câmeras só ONVIF: AUTO, ON (dia) ou OFF (noite). */
    val onvifIrCut: String? = null,
    /** Rede que a câmera usa: "Wi-Fi • NomeDaRede" ou "Cabo". */
    val network: String? = null,
    val error: String = ""
)

/** Leitura e mudança rápida das funções mais usadas (visão noturna, alarme, rastreamento...). */
object CameraControls {

    suspend fun load(camera: Camera): CameraFeatures = withContext(Dispatchers.IO) {
        var error = ""
        if (NetipPool.likely(camera) || NetipPool.supports(camera)) {
            try {
                return@withContext NetipPool.use(camera) { c ->
                    val param = first(c.getConfig("Camera.Param"))
                    val white = c.getConfig("Camera.WhiteLight") as? JSONObject
                    val detect = c.getConfig("Detect") as? JSONObject
                    val motion = first(detect?.opt("MotionDetect"))
                    val trackKey = detect?.keys()?.asSequence()?.firstOrNull { it.contains("Track", ignoreCase = true) }
                    val track = trackKey?.let { first(detect?.opt(it)) }
                    val preview = c.systemFunction()?.optJSONObject("PreviewFunction")
                    val handler = motion?.optJSONObject("EventHandler")
                    val wifi = runCatching { c.getConfig("NetWork.Wifi") as? JSONObject }.getOrNull()
                    val wifiOn = wifi?.let { w -> enabled(w) || (w.optString("SSID").isNotBlank() && NetipClient.hexIp(w.optString("HostIP")) == camera.host) } == true
                    val network = when {
                        wifiOn -> "Wi-Fi" + (wifi?.optString("SSID")?.takeIf { it.isNotBlank() }?.let { " • $it" } ?: "")
                        wifi != null || param != null -> "Cabo"
                        else -> null
                    }
                    CameraFeatures(
                        loading = false,
                        netip = true,
                        dayNight = param?.optString("DayNightColor")?.let { hexInt(it) },
                        whiteLight = white?.optString("WorkMode")?.ifBlank { null },
                        motionDetect = motion?.let { enabled(it) },
                        alarmSound = handler?.takeIf { it.has("VoiceEnable") }?.optBoolean("VoiceEnable"),
                        trackKey = trackKey,
                        tracking = track?.let { enabled(it) },
                        tour = preview?.optBoolean("Tour") == true,
                        talk = preview?.optBoolean("Talk", true) != false,
                        network = network
                    )
                }
            } catch (e: CancellationException) {
                throw e
            } catch (e: NetipException) {
                error = e.message.orEmpty()
            } catch (_: Exception) {
            }
        }
        try {
            val o = OnvifClient(camera.host, camera.onvifPort.takeIf { it > 0 } ?: 80, camera.username, camera.password)
            o.connect()
            val token = o.videoSourceToken()
            val img = if (token != null && o.imagingUrl.isNotBlank()) o.imaging(token) else null
            CameraFeatures(loading = false, onvifIrCut = img?.irCut, error = error)
        } catch (e: CancellationException) {
            throw e
        } catch (_: Exception) {
            CameraFeatures(loading = false, error = error)
        }
    }

    suspend fun setDayNight(camera: Camera, mode: Int) = NetipPool.use(camera) { c ->
        val value = c.getConfig("Camera.Param") ?: throw NetipException(102, NetipClient.message(102))
        first(value)?.put("DayNightColor", hex(mode))
        c.setConfig("Camera.Param", value)
    }

    suspend fun setWhiteLight(camera: Camera, mode: String) = NetipPool.use(camera) { c ->
        val value = c.getConfig("Camera.WhiteLight") as? JSONObject ?: throw NetipException(102, NetipClient.message(102))
        value.put("WorkMode", mode)
        c.setConfig("Camera.WhiteLight", value)
    }

    /** Alarme sonoro = a câmera fala/toca quando detecta movimento (liga a detecção junto). */
    suspend fun setAlarmSound(camera: Camera, on: Boolean) = NetipPool.use(camera) { c ->
        val value = c.getConfig("Detect.MotionDetect") ?: throw NetipException(102, NetipClient.message(102))
        val motion = first(value) ?: throw NetipException(102, NetipClient.message(102))
        if (on) setEnabled(motion, true)
        motion.optJSONObject("EventHandler")?.put("VoiceEnable", on)
        c.setConfig("Detect.MotionDetect", value)
    }

    suspend fun setTracking(camera: Camera, key: String, on: Boolean) = NetipPool.use(camera) { c ->
        val name = "Detect.$key"
        val value = c.getConfig(name) ?: throw NetipException(102, NetipClient.message(102))
        first(value)?.let { setEnabled(it, on) }
        c.setConfig(name, value)
    }

    suspend fun setOnvifIrCut(camera: Camera, mode: String) = withContext(Dispatchers.IO) {
        val o = OnvifClient(camera.host, camera.onvifPort.takeIf { it > 0 } ?: 80, camera.username, camera.password)
        o.connect()
        val token = o.videoSourceToken() ?: throw IllegalStateException("Sem fonte de vídeo ONVIF")
        o.setImaging(token, OnvifImaging(irCut = mode))
    }

    /**
     * Grava e confere relendo da câmera (algumas aceitam o comando e ignoram
     * valores fora do limite). Tenta também o formato por canal ("Nome.[0]").
     * Devolve false se a câmera não ficou com os valores enviados.
     */
    fun saveVerified(c: NetipClient, name: String, value: Any): Boolean {
        c.setConfig(name, value)
        val back = c.getConfig(name) ?: return true
        if (matches(value, back)) return true
        if (value is JSONArray && value.length() > 0) {
            runCatching { c.setConfig("$name.[0]", value.get(0)) }
            val again = c.getConfig(name) ?: return true
            return matches(value, again)
        }
        return false
    }

    fun matches(sent: Any?, got: Any?): Boolean = when {
        sent is JSONObject && got is JSONObject -> sent.keys().asSequence().all { k -> matches(sent.opt(k), got.opt(k)) }
        sent is JSONArray && got is JSONArray ->
            (0 until minOf(sent.length(), got.length())).all { matches(sent.opt(it), got.opt(it)) }
        sent is Number && got is Number -> sent.toDouble() == got.toDouble()
        else -> sent.toString() == got.toString()
    }

    // ---------- ajudantes de JSON ----------

    /** Primeiro item de um array por canal, ou o próprio objeto. */
    fun first(value: Any?): JSONObject? = when (value) {
        is JSONArray -> value.optJSONObject(0)
        is JSONObject -> value
        else -> null
    }

    fun enabled(o: JSONObject): Boolean = when (val v = o.opt("Enable")) {
        is Boolean -> v
        is Number -> v.toInt() != 0
        is String -> v == "1" || v.equals("true", ignoreCase = true)
        else -> false
    }

    /** Mantém o tipo que a câmera usa (true/false ou 1/0). */
    fun setEnabled(o: JSONObject, on: Boolean) {
        if (o.opt("Enable") is Number) o.put("Enable", if (on) 1 else 0) else o.put("Enable", on)
    }

    fun hexInt(text: String): Int? = text.removePrefix("0x").removePrefix("0X").toIntOrNull(16) ?: text.toIntOrNull()

    fun hex(value: Int): String = String.format(Locale.US, "0x%08X", value)
}
