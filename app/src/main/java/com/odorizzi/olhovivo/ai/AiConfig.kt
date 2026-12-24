package com.odorizzi.olhovivo.ai

import android.content.Context
import android.graphics.RectF
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import org.json.JSONArray
import org.json.JSONObject

/** O que a IA pode reconhecer (nomes do modelo COCO → como falamos). */
enum class AiTarget(val label: String, val spoken: String, val plural: String, val coco: Set<String>) {
    PERSON("Pessoa", "uma pessoa", "pessoas", setOf("person")),
    CAT("Gato", "um gato", "gatos", setOf("cat")),
    DOG("Cachorro", "um cachorro", "cachorros", setOf("dog")),
    VEHICLE("Carro ou moto", "um veículo", "veículos", setOf("car", "truck", "bus", "motorcycle")),
    BICYCLE("Bicicleta", "uma bicicleta", "bicicletas", setOf("bicycle")),
    BIRD("Pássaro", "um pássaro", "pássaros", setOf("bird"));

    companion object {
        fun of(coco: String): AiTarget? = entries.firstOrNull { coco in it.coco }
    }
}

/** Modelos offline (baixados uma vez, rodam no celular sem internet). */
enum class AiModel(val label: String, val detail: String, val url: String, val file: String) {
    FAST(
        "Rápido", "≈ 4,6 MB • leve, ideal para várias câmeras",
        "https://storage.googleapis.com/download.tensorflow.org/models/tflite/task_library/object_detection/android/lite-model_efficientdet_lite0_detection_metadata_1.tflite",
        "det_lite0_v2.tflite"
    ),
    ACCURATE(
        "Preciso", "≈ 7,6 MB • enxerga melhor de longe, gasta mais bateria",
        "https://storage.googleapis.com/download.tensorflow.org/models/tflite/task_library/object_detection/android/lite-model_efficientdet_lite2_detection_metadata_1.tflite",
        "det_lite2_v2.tflite"
    )
}

/** IA da nuvem, opcional: descreve a cena com uma frase (chave da própria pessoa). */
enum class AiCloud(val label: String, val defaultModel: String, val keyHint: String) {
    NONE("Desligada (só offline)", "", ""),
    GEMINI("Google Gemini", "gemini-2.5-flash-lite", "Chave em aistudio.google.com/apikey"),
    CLAUDE("Anthropic Claude", "claude-opus-5-6", "Chave em platform.claude.com"),
    OPENAI("OpenAI ChatGPT", "gpt-4o-mini", "Chave em platform.openai.com/api-keys")
}

/** Configuração da IA de uma câmera. A área é guardada de 0 a 1 (vale para qualquer resolução). */
data class AiCamera(
    val enabled: Boolean = false,
    val zone: RectF = RectF(0f, 0f, 1f, 1f),
    val targets: Set<AiTarget> = setOf(AiTarget.PERSON),
    /** Avisar quando uma pessoa ficar parada na área por este tempo (0 = não avisar). */
    val loiterSec: Int = 20,
    /** Nome da área, falado no aviso (ex.: "portão"). */
    val zoneName: String = "",
) {
    fun toJson(): JSONObject = JSONObject()
        .put("enabled", enabled)
        .put("zone", JSONArray().put(zone.left.toDouble()).put(zone.top.toDouble()).put(zone.right.toDouble()).put(zone.bottom.toDouble()))
        .put("targets", JSONArray().apply { targets.forEach { put(it.name) } })
        .put("loiterSec", loiterSec)
        .put("zoneName", zoneName)

    companion object {
        fun fromJson(o: JSONObject): AiCamera {
            val z = o.optJSONArray("zone")
            val zone = if (z != null && z.length() == 4)
                RectF(z.optDouble(0).toFloat(), z.optDouble(1).toFloat(), z.optDouble(2).toFloat(), z.optDouble(3).toFloat())
            else RectF(0f, 0f, 1f, 1f)
            val t = o.optJSONArray("targets")
            val targets = if (t == null) setOf(AiTarget.PERSON)
            else (0 until t.length()).mapNotNull { i -> runCatching { AiTarget.valueOf(t.optString(i)) }.getOrNull() }.toSet()
            return AiCamera(
                enabled = o.optBoolean("enabled"),
                zone = zone,
                targets = targets,
                loiterSec = o.optInt("loiterSec", 20),
                zoneName = o.optString("zoneName")
            )
        }
    }
}

data class AiSettings(
    val enabled: Boolean = false,
    val model: AiModel = AiModel.FAST,
    val voice: Boolean = true,
    val notify: Boolean = true,
    /** Volume da voz do aviso, 0 a 100. */
    val voiceVolume: Int = 100,
    /** Confiança mínima (0 a 100) para contar uma detecção. */
    val minScore: Int = 50,
    /** Tempo mínimo entre dois avisos iguais da mesma câmera. */
    val cooldownSec: Int = 30,
    /** Voz escolhida do celular (nome do Android), vazio = padrão. */
    val voiceName: String = "",
    /** Velocidade da fala, 50 a 150 (%). */
    val voiceRate: Int = 100,
    /** Contar o que a pessoa faz: andando, parada, se abaixando, segurando algo. */
    val detailed: Boolean = true,
    val cloud: AiCloud = AiCloud.NONE,
    val cloudKey: String = "",
    val cloudModel: String = "",
    val cameras: Map<String, AiCamera> = emptyMap()
) {
    fun camera(id: String): AiCamera = cameras[id] ?: AiCamera()
    val cloudModelOrDefault: String get() = cloudModel.ifBlank { cloud.defaultModel }
}

/** Ajustes da IA. Ficam nas preferências "ai" (que entram no backup). */
object AiStore {
    private const val PREFS = "ai"
    private val _state = MutableStateFlow(AiSettings())
    val state: StateFlow<AiSettings> = _state.asStateFlow()
    val value: AiSettings get() = _state.value
    private lateinit var app: Context

    fun init(context: Context) {
        app = context.applicationContext
        val p = app.getSharedPreferences(PREFS, Context.MODE_PRIVATE)
        val cams = runCatching {
            val o = JSONObject(p.getString("cameras", "{}") ?: "{}")
            o.keys().asSequence().associateWith { AiCamera.fromJson(o.getJSONObject(it)) }
        }.getOrDefault(emptyMap())
        _state.value = AiSettings(
            enabled = p.getBoolean("enabled", false),
            model = runCatching { AiModel.valueOf(p.getString("model", "FAST")!!) }.getOrDefault(AiModel.FAST),
            voice = p.getBoolean("voice", true),
            notify = p.getBoolean("notify", true),
            voiceVolume = p.getInt("voiceVolume", 100),
            minScore = p.getInt("minScore", 50),
            cooldownSec = p.getInt("cooldownSec", 30),
            voiceName = p.getString("voiceName", "").orEmpty(),
            voiceRate = p.getInt("voiceRate", 100),
            detailed = p.getBoolean("detailed", true),
            cloud = runCatching { AiCloud.valueOf(p.getString("cloud", "NONE")!!) }.getOrDefault(AiCloud.NONE),
            cloudKey = p.getString("cloudKey", "").orEmpty(),
            cloudModel = p.getString("cloudModel", "").orEmpty(),
            cameras = cams
        )
    }

    fun update(change: (AiSettings) -> AiSettings) {
        val s = change(_state.value)
        _state.value = s
        app.getSharedPreferences(PREFS, Context.MODE_PRIVATE).edit()
            .putBoolean("enabled", s.enabled)
            .putString("model", s.model.name)
            .putBoolean("voice", s.voice)
            .putBoolean("notify", s.notify)
            .putInt("voiceVolume", s.voiceVolume)
            .putInt("minScore", s.minScore)
            .putInt("cooldownSec", s.cooldownSec)
            .putString("voiceName", s.voiceName)
            .putInt("voiceRate", s.voiceRate)
            .putBoolean("detailed", s.detailed)
            .putString("cloud", s.cloud.name)
            .putString("cloudKey", s.cloudKey)
            .putString("cloudModel", s.cloudModel)
            .putString("cameras", JSONObject().apply { s.cameras.forEach { (k, v) -> put(k, v.toJson()) } }.toString())
            .apply()
    }

    fun updateCamera(id: String, change: (AiCamera) -> AiCamera) =
        update { it.copy(cameras = it.cameras + (id to change(it.camera(id)))) }
}
