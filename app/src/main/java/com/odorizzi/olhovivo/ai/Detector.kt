package com.odorizzi.olhovivo.ai

import android.content.Context
import android.graphics.Bitmap
import android.graphics.RectF
import android.util.Log
import org.tensorflow.lite.DataType
import org.tensorflow.lite.Interpreter
import java.nio.ByteBuffer
import java.nio.ByteOrder
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.withContext
import okhttp3.OkHttpClient
import okhttp3.Request
import java.io.File
import java.io.RandomAccessFile
import java.nio.channels.FileChannel
import java.util.concurrent.TimeUnit

/** Baixa o modelo de IA uma vez (direto do Google) e guarda no celular. */
object ModelStore {

    sealed class State {
        data object Missing : State()
        data class Downloading(val percent: Int) : State()
        data object Ready : State()
        data class Failed(val message: String) : State()
    }

    private val _states = MutableStateFlow<Map<AiModel, State>>(emptyMap())
    val states: StateFlow<Map<AiModel, State>> = _states.asStateFlow()

    fun file(context: Context, model: AiModel) = File(File(context.filesDir, "ai").apply { mkdirs() }, model.file)

    fun refresh(context: Context) {
        _states.value = AiModel.entries.associateWith { m ->
            val cur = _states.value[m]
            if (cur is State.Downloading) cur
            else if (file(context, m).let { it.exists() && it.length() > 100_000 }) State.Ready else State.Missing
        }
    }

    fun isReady(context: Context, model: AiModel) = file(context, model).let { it.exists() && it.length() > 100_000 }

    suspend fun download(context: Context, model: AiModel): Boolean = withContext(Dispatchers.IO) {
        set(model, State.Downloading(0))
        val target = file(context, model)
        val tmp = File(target.path + ".part")
        try {
            val http = OkHttpClient.Builder().connectTimeout(20, TimeUnit.SECONDS).readTimeout(60, TimeUnit.SECONDS).build()
            http.newCall(Request.Builder().url(model.url).build()).execute().use { r ->
                if (!r.isSuccessful) error("HTTP ${r.code}")
                val body = r.body ?: error("vazio")
                val total = body.contentLength().takeIf { it > 0 } ?: -1L
                body.byteStream().use { input ->
                    tmp.outputStream().use { out ->
                        val buf = ByteArray(64 * 1024)
                        var done = 0L
                        var last = -1
                        while (true) {
                            val n = input.read(buf)
                            if (n < 0) break
                            out.write(buf, 0, n)
                            done += n
                            if (total > 0) {
                                val p = (done * 100 / total).toInt()
                                if (p != last) { last = p; set(model, State.Downloading(p)) }
                            }
                        }
                    }
                }
            }
            val head = tmp.inputStream().use { i -> ByteArray(8).also { i.read(it) } }
            if (String(head, 4, 4, Charsets.US_ASCII) != "TFL3") error("arquivo baixado não é a IA")
            target.delete()
            if (!tmp.renameTo(target)) error("não salvou")
            set(model, State.Ready)
            true
        } catch (e: Exception) {
            Log.w("OlhoVivoAI", "download", e)
            tmp.delete()
            set(model, State.Failed(e.message ?: "erro"))
            false
        }
    }

    fun delete(context: Context, model: AiModel) {
        file(context, model).delete()
        set(model, State.Missing)
    }

    private fun set(model: AiModel, state: State) {
        _states.value = _states.value + (model to state)
    }
}

/** Uma coisa encontrada na imagem. A caixa vai de 0 a 1. */
data class Found(val target: AiTarget, val score: Float, val box: RectF)

/** Qualquer objeto que a IA conhece (rótulo em inglês do modelo COCO). */
data class Obj(val label: String, val score: Float, val box: RectF)

/** Objetos que uma pessoa pode estar segurando, e como falamos cada um. */
val HELD_OBJECTS = mapOf(
    "backpack" to "uma mochila", "handbag" to "uma bolsa", "suitcase" to "uma mala", "umbrella" to "um guarda-chuva",
    "bottle" to "uma garrafa", "cell phone" to "um celular", "knife" to "uma faca", "laptop" to "um notebook",
    "sports ball" to "uma bola", "baseball bat" to "um taco", "scissors" to "uma tesoura", "skateboard" to "um skate",
    "cup" to "um copo", "book" to "um livro", "tv" to "uma TV", "chair" to "uma cadeira", "potted plant" to "um vaso de planta",
    "teddy bear" to "um bicho de pelúcia", "tennis racket" to "uma raquete", "remote" to "um controle", "kite" to "uma pipa"
)

/**
 * Detector de objetos offline (TensorFlow Lite + EfficientDet com o pós-
 * processamento dentro do modelo). Use de uma thread só.
 */
class Detector private constructor(private val tflite: Interpreter) {

    private val inW: Int
    private val inH: Int
    private val floatInput: Boolean
    private val input: ByteBuffer
    private var boxesIdx = -1
    private var countIdx = -1
    private val pairIdx = mutableListOf<Int>()
    private val maxDet: Int
    private val classFirst: Boolean

    init {
        val t = tflite.getInputTensor(0)
        val shape = t.shape() // [1, H, W, 3]
        inH = shape[1]; inW = shape[2]
        floatInput = t.dataType() == DataType.FLOAT32
        input = ByteBuffer.allocateDirect(inW * inH * 3 * (if (floatInput) 4 else 1)).order(ByteOrder.nativeOrder())
        var n = 25
        for (i in 0 until tflite.outputTensorCount) {
            val s = tflite.getOutputTensor(i).shape()
            when {
                s.size == 3 -> { boxesIdx = i; n = s[1] }
                s.size == 1 || (s.size == 2 && s[1] == 1) -> countIdx = i
                else -> pairIdx += i
            }
        }
        maxDet = n
        // Pelo nome (":2" = classes, ":1" = notas, no modelo EfficientDet com metadados).
        classFirst = tflite.getOutputTensor(pairIdx[0]).name().endsWith(":2") ||
            !tflite.getOutputTensor(pairIdx[1]).name().endsWith(":2")
        require(boxesIdx >= 0 && pairIdx.size == 2) { "modelo inesperado" }
    }

    fun detect(bitmap: Bitmap, minScore: Float): List<Found> =
        detectAll(bitmap, minScore).mapNotNull { o -> AiTarget.of(o.label)?.let { Found(it, o.score, o.box) } }

    /** Tudo o que a IA viu (inclusive objetos), com nota a partir de [minScore]. */
    fun detectAll(bitmap: Bitmap, minScore: Float): List<Obj> {
        val scaled = Bitmap.createScaledBitmap(bitmap, inW, inH, true)
        val px = IntArray(inW * inH)
        scaled.getPixels(px, 0, inW, 0, 0, inW, inH)
        if (scaled !== bitmap) scaled.recycle()
        input.rewind()
        for (c in px) {
            val r = (c shr 16) and 0xFF; val g = (c shr 8) and 0xFF; val b = c and 0xFF
            if (floatInput) {
                input.putFloat((r - 127.5f) / 127.5f); input.putFloat((g - 127.5f) / 127.5f); input.putFloat((b - 127.5f) / 127.5f)
            } else {
                input.put(r.toByte()); input.put(g.toByte()); input.put(b.toByte())
            }
        }
        input.rewind()
        val boxes = Array(1) { Array(maxDet) { FloatArray(4) } }
        val a = Array(1) { FloatArray(maxDet) }
        val b = Array(1) { FloatArray(maxDet) }
        val count = FloatArray(1)
        val outputs = HashMap<Int, Any>()
        outputs[boxesIdx] = boxes
        outputs[pairIdx[0]] = a
        outputs[pairIdx[1]] = b
        if (countIdx >= 0) outputs[countIdx] = count
        tflite.runForMultipleInputsOutputs(arrayOf<Any>(input), outputs)
        // Qual das duas é a classe (números inteiros) e qual é a nota (0 a 1)?
        fun integers(v: FloatArray) = v.all { it == kotlin.math.floor(it) }
        val aIsClass = when {
            a[0].any { it > 1.001f } -> true
            b[0].any { it > 1.001f } -> false
            integers(a[0]) != integers(b[0]) -> integers(a[0])
            else -> classFirst
        }
        val classes = if (aIsClass) a[0] else b[0]
        val scores = if (aIsClass) b[0] else a[0]
        val n = if (countIdx >= 0) count[0].toInt().coerceIn(0, maxDet) else maxDet
        val out = ArrayList<Obj>()
        for (i in 0 until n) {
            val score = scores[i]
            if (score < minScore) continue
            val label = LABELS.getOrNull(classes[i].toInt())?.takeIf { it != "???" } ?: continue
            val bx = boxes[0][i] // ymin, xmin, ymax, xmax
            out += Obj(label, score, RectF(
                bx[1].coerceIn(0f, 1f), bx[0].coerceIn(0f, 1f), bx[3].coerceIn(0f, 1f), bx[2].coerceIn(0f, 1f)
            ))
        }
        return out
    }

    fun close() = runCatching { tflite.close() }

    companion object {
        /** Rótulos do modelo (COCO, com as lacunas "???"). */
        private val LABELS = listOf(
            "person", "bicycle", "car", "motorcycle", "airplane", "bus", "train", "truck", "boat",
            "traffic light", "fire hydrant", "???", "stop sign", "parking meter", "bench", "bird", "cat", "dog", "horse", "sheep", "cow", "elephant", "bear", "zebra", "giraffe", "???", "backpack", "umbrella", "???", "???", "handbag", "tie", "suitcase", "frisbee", "skis", "snowboard", "sports ball", "kite", "baseball bat", "baseball glove", "skateboard", "surfboard", "tennis racket", "bottle", "???", "wine glass", "cup", "fork", "knife", "spoon", "bowl", "banana", "apple", "sandwich", "orange", "broccoli", "carrot", "hot dog", "pizza", "donut", "cake", "chair", "couch", "potted plant", "bed", "???", "dining table", "???", "???", "toilet", "???", "tv", "laptop", "mouse", "remote", "keyboard", "cell phone", "microwave", "oven", "toaster", "sink", "refrigerator", "???", "book", "clock", "vase", "scissors", "teddy bear", "hair drier", "toothbrush"
        )

        /** Abre a IA. Devolve o detector, ou null e o motivo. */
        fun create(context: Context, model: AiModel): Pair<Detector?, String?> {
            val f = ModelStore.file(context, model)
            return runCatching {
                val buffer = RandomAccessFile(f, "r").use { it.channel.map(FileChannel.MapMode.READ_ONLY, 0, it.length()) }
                val opts = Interpreter.Options().setNumThreads(2)
                Detector(Interpreter(buffer, opts))
            }.fold(
                onSuccess = { it to null },
                onFailure = {
                    Log.w("OlhoVivoAI", "detector", it)
                    null to ((it.message ?: it.javaClass.simpleName).take(140))
                }
            )
        }
    }
}
