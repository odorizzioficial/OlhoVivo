package com.odorizzi.olhovivo.ai

import android.graphics.Bitmap
import android.util.Base64
import android.util.Log
import com.anthropic.client.okhttp.AnthropicOkHttpClient
import com.anthropic.models.beta.AnthropicBeta
import com.anthropic.models.beta.messages.BetaBase64ImageSource
import com.anthropic.models.beta.messages.BetaContentBlockParam
import com.anthropic.models.beta.messages.BetaOutputConfig
import com.anthropic.models.beta.messages.BetaStopReason
import com.anthropic.models.beta.messages.MessageCreateParams
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.RequestBody.Companion.toRequestBody
import org.json.JSONArray
import org.json.JSONObject
import java.io.ByteArrayOutputStream
import java.util.concurrent.TimeUnit

/**
 * IA da nuvem (opcional, com a chave da própria pessoa): recebe a foto do
 * momento do aviso e devolve uma frase curta sobre o que está acontecendo.
 * Se falhar ou demorar, o aviso sai com a frase da IA offline.
 */
object CloudVision {

    private val http by lazy {
        OkHttpClient.Builder().connectTimeout(8, TimeUnit.SECONDS).readTimeout(15, TimeUnit.SECONDS).build()
    }

    private fun prompt(what: String, zone: String) =
        "Você é o vigia de uma câmera de segurança. A detecção automática viu $what" +
            (if (zone.isNotBlank()) " na área \"$zone\"" else "") +
            " (a área está marcada com um retângulo amarelo). Em UMA frase curta em português do Brasil, " +
            "no máximo 15 palavras, diga o que está acontecendo (quem ou o quê, e o que está fazendo). " +
            "Sem introdução. Se não houver nada relevante, responda só: nada."

    /** Devolve a frase, ou null se não deu. Chame fora da thread da tela. */
    fun describe(settings: AiSettings, image: Bitmap, what: String, zone: String): String? =
        describeResult(settings, image, what, zone).getOrNull()

    /** Igual a [describe], mas com o erro (para o botão de teste). */
    fun describeResult(settings: AiSettings, image: Bitmap, what: String, zone: String): Result<String> {
        if (settings.cloud == AiCloud.NONE || settings.cloudKey.isBlank()) return Result.failure(IllegalStateException("sem chave"))
        val jpeg = ByteArrayOutputStream().also { image.compress(Bitmap.CompressFormat.JPEG, 75, it) }.toByteArray()
        val b64 = Base64.encodeToString(jpeg, Base64.NO_WRAP)
        val text = prompt(what, zone)
        return runCatching {
            when (settings.cloud) {
                AiCloud.GEMINI -> gemini(settings, b64, text)
                AiCloud.CLAUDE -> claude(settings, b64, text)
                AiCloud.OPENAI -> openai(settings, b64, text)
                AiCloud.NONE -> null
            }?.trim()?.trim('"')?.takeIf { it.isNotBlank() } ?: error("resposta vazia")
        }.onFailure { Log.w("OlhoVivoAI", "cloud ${settings.cloud}", it) }
    }

    /**
     * Confere a chave e devolve os modelos que aceitam imagem, do mais novo
     * para o mais antigo. Falha com a mensagem do serviço se a chave for inválida.
     */
    fun models(cloud: AiCloud, key: String): Result<List<String>> = runCatching {
        val k = key.trim()
        when (cloud) {
            AiCloud.NONE -> emptyList()
            AiCloud.GEMINI -> {
                val req = Request.Builder().url("https://generativelanguage.googleapis.com/v1beta/models?pageSize=1000")
                    .header("x-goog-api-key", k).build()
                http.newCall(req).execute().use { r ->
                    val json = JSONObject(r.body?.string() ?: "{}")
                    if (!r.isSuccessful) error(json.optJSONObject("error")?.optString("message") ?: "HTTP ${r.code}")
                    val arr = json.optJSONArray("models") ?: JSONArray()
                    (0 until arr.length()).map { arr.getJSONObject(it) }
                        .filter { m ->
                            val methods = m.optJSONArray("supportedGenerationMethods")
                            val gen = methods != null && (0 until methods.length()).any { methods.optString(it) == "generateContent" }
                            val name = m.optString("name")
                            gen && name.contains("gemini") && listOf("embedding", "tts", "image-generation", "native-audio", "live").none { name.contains(it) }
                        }
                        .map { it.optString("name").removePrefix("models/") }
                        .distinct().sortedDescending()
                }
            }
            AiCloud.OPENAI -> {
                val req = Request.Builder().url("https://api.openai.com/v1/models").header("Authorization", "Bearer $k").build()
                http.newCall(req).execute().use { r ->
                    val json = JSONObject(r.body?.string() ?: "{}")
                    if (!r.isSuccessful) error(json.optJSONObject("error")?.optString("message") ?: "HTTP ${r.code}")
                    val arr = json.optJSONArray("data") ?: JSONArray()
                    (0 until arr.length()).map { arr.getJSONObject(it) }
                        .sortedByDescending { it.optLong("created") }
                        .map { it.optString("id") }
                        .filter { id ->
                            (id.startsWith("gpt-4o") || id.startsWith("gpt-4.1") || id.startsWith("gpt-5") ||
                                id.startsWith("o3") || id.startsWith("o4") || id.startsWith("chatgpt-4o")) &&
                                listOf("audio", "realtime", "transcribe", "tts", "search", "image", "codex").none { id.contains(it) }
                        }
                }
            }
            AiCloud.CLAUDE -> {
                val client = AnthropicOkHttpClient.builder().apiKey(k).build()
                try {
                    client.models().list(com.anthropic.models.models.ModelListParams.builder().limit(100L).build())
                        .data().map { it.id() }
                } finally { runCatching { client.close() } }
            }
        }
    }

    private fun gemini(s: AiSettings, b64: String, text: String): String? {
        val body = JSONObject().put("contents", JSONArray().put(JSONObject().put("parts", JSONArray()
            .put(JSONObject().put("inline_data", JSONObject().put("mime_type", "image/jpeg").put("data", b64)))
            .put(JSONObject().put("text", text)))))
        val req = Request.Builder()
            .url("https://generativelanguage.googleapis.com/v1beta/models/${s.cloudModelOrDefault}:generateContent")
            .header("x-goog-api-key", s.cloudKey.trim())
            .post(body.toString().toRequestBody("application/json".toMediaType()))
            .build()
        http.newCall(req).execute().use { r ->
            val json = JSONObject(r.body?.string() ?: return null)
            if (!r.isSuccessful) error(json.optJSONObject("error")?.optString("message") ?: "HTTP ${r.code}")
            return json.optJSONArray("candidates")?.optJSONObject(0)?.optJSONObject("content")
                ?.optJSONArray("parts")?.optJSONObject(0)?.optString("text")
        }
    }

    private fun openai(s: AiSettings, b64: String, text: String): String? {
        val content = JSONArray()
            .put(JSONObject().put("type", "text").put("text", text))
            .put(JSONObject().put("type", "image_url").put("image_url", JSONObject().put("url", "data:image/jpeg;base64,$b64")))
        val body = JSONObject()
            .put("model", s.cloudModelOrDefault)
            .put("messages", JSONArray().put(JSONObject().put("role", "user").put("content", content)))
        val req = Request.Builder()
            .url("https://api.openai.com/v1/chat/completions")
            .header("Authorization", "Bearer ${s.cloudKey.trim()}")
            .post(body.toString().toRequestBody("application/json".toMediaType()))
            .build()
        http.newCall(req).execute().use { r ->
            val json = JSONObject(r.body?.string() ?: return null)
            if (!r.isSuccessful) error(json.optJSONObject("error")?.optString("message") ?: "HTTP ${r.code}")
            return json.optJSONArray("choices")?.optJSONObject(0)?.optJSONObject("message")?.optString("content")
        }
    }

    private fun claude(s: AiSettings, b64: String, text: String): String? {
        val client = AnthropicOkHttpClient.builder().apiKey(s.cloudKey.trim()).build()
        try {
            val params = MessageCreateParams.builder()
                .model(s.cloudModelOrDefault)
                .maxTokens(1024L)
                .outputConfig(BetaOutputConfig.builder().effort(BetaOutputConfig.Effort.LOW).build())
                // Se o modelo recusar, a própria API tenta outro modelo (fallback no servidor).
                .addBeta(AnthropicBeta.SERVER_SIDE_FALLBACK_2026_07_01)
                .fallbacksDefault()
                .addUserMessageOfContentBlockParams(listOf(
                    BetaContentBlockParam.ofImage(
                        BetaBase64ImageSource.builder()
                            .mediaType(BetaBase64ImageSource.MediaType.IMAGE_JPEG)
                            .data(b64)
                            .build()
                    ),
                    BetaContentBlockParam.ofText(text)
                ))
                .build()
            val response = client.beta().messages().create(params)
            if (response.stopReason().orElse(null) == BetaStopReason.REFUSAL) return null
            return response.content().mapNotNull { b -> b.text().orElse(null)?.text() }.joinToString(" ")
        } finally {
            runCatching { client.close() }
        }
    }
}
