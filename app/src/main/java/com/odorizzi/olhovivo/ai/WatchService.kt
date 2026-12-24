package com.odorizzi.olhovivo.ai

import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.app.Service
import android.content.Context
import android.content.Intent
import android.content.pm.ServiceInfo
import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.ImageFormat
import android.graphics.Paint
import android.graphics.RectF
import android.media.AudioAttributes
import android.media.Image
import android.os.Build
import android.os.Bundle
import android.os.IBinder
import android.util.Log
import androidx.core.app.NotificationCompat
import androidx.core.content.ContextCompat
import com.odorizzi.olhovivo.App
import com.odorizzi.olhovivo.MainActivity
import com.odorizzi.olhovivo.R
import com.odorizzi.olhovivo.data.Camera
import com.odorizzi.olhovivo.netip.NetipPool
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.asCoroutineDispatcher
import kotlinx.coroutines.delay
import kotlinx.coroutines.isActive
import kotlinx.coroutines.withContext
import kotlinx.coroutines.launch
import java.util.concurrent.Executors

/**
 * Vigia com IA. Roda num processo separado (":ai"): se a IA travar, o app e
 * as câmeras na tela não são afetados. Pede uma foto de cada câmera marcada
 * a cada ~1 s (sem abrir vídeo), roda a IA offline e fala o aviso no
 * alto-falante do CELULAR, além da notificação com a foto.
 */
class WatchService : Service() {

    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Main.immediate)
    private val analysis = Executors.newSingleThreadExecutor { Thread(it, "ai-detect") }.asCoroutineDispatcher()
    private val cloudPool = Executors.newSingleThreadExecutor { Thread(it, "ai-cloud") }
    private var detector: Detector? = null
    private var detectorFailed = false
    private val watchers = mutableMapOf<String, Watcher>()
    private lateinit var voice: PhoneVoice
    /** Por que a IA não abriu (falado no teste). */
    private var detectorError: String? = null
    private var watching = false
    private var lastStatus = 0L

    override fun onBind(intent: Intent?): IBinder? = null

    override fun onCreate() {
        super.onCreate()
        channels(this)
        val n = statusNotification("Iniciando a IA...")
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.UPSIDE_DOWN_CAKE) {
            startForeground(NOTIF_STATUS, n, ServiceInfo.FOREGROUND_SERVICE_TYPE_SPECIAL_USE)
        } else {
            startForeground(NOTIF_STATUS, n)
        }
        voice = PhoneVoice(this)
    }

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        when (intent?.action) {
            ACTION_TEST -> intent.getStringExtra(EXTRA_CAMERA)?.let { id ->
                val cfg = intent.getStringExtra(EXTRA_CFG)?.let { runCatching { AiCamera.fromJson(org.json.JSONObject(it)) }.getOrNull() }
                test(id, cfg, intent.getIntExtra(EXTRA_SCORE, AiStore.value.minScore))
            }
            ACTION_SPEAK -> intent.getStringExtra(EXTRA_TEXT)?.let { speak(it); stopLaterIfIdle() }
        }
        if (AiStore.value.enabled) startWatching()
        else if (intent?.action == null) stopSelf()
        return START_STICKY
    }

    private fun startWatching() {
        if (watching) return
        val ai = AiStore.value
        watching = true
        val cams = App.cameras.cameras.value.filter { ai.camera(it.id).enabled && NetipPool.likely(it) }
        cams.forEach { cam -> watchers[cam.id] = Watcher(cam).also { it.start() } }
        updateStatus()
    }

    override fun onDestroy() {
        watchers.values.forEach { it.stop() }
        watchers.clear()
        voice.shutdown()
        scope.cancel()
        cloudPool.shutdownNow()
        super.onDestroy()
        // Processo só do vigia: some junto, para a próxima vez ler os ajustes novos.
        android.os.Process.killProcess(android.os.Process.myPid())
    }

    /** Cria a IA. Se ela já derrubou o processo 2 vezes seguidas, não tenta mais até um novo teste. */
    private fun detectorOrNull(): Detector? {
        detector?.let { return it }
        if (detectorFailed) return null
        val model = AiStore.value.model
        if (!ModelStore.isReady(this, model)) {
            detectorFailed = true
            detectorError = "a IA ${model.label} não está baixada"
            status("Baixe a IA ${model.label} em Ajustes > Vigia com IA")
            return null
        }
        val prefs = getSharedPreferences("ai_runtime", MODE_PRIVATE)
        val tries = prefs.getInt("crash_${model.name}", 0)
        if (tries >= 2) {
            detectorFailed = true
            detectorError = "a IA ${model.label} fechou sozinha neste celular. Tente o outro modelo"
            status("A IA ${model.label} não funcionou neste celular. Troque o modelo em Ajustes > Vigia com IA.")
            return null
        }
        prefs.edit().putInt("crash_${model.name}", tries + 1).commit()
        val (d, err) = Detector.create(this, model)
        prefs.edit().putInt("crash_${model.name}", 0).commit()
        detector = d
        if (d == null) {
            detectorFailed = true
            detectorError = "a IA não abriu: ${err ?: "erro desconhecido"}"
            status("A IA não abriu: ${err ?: "erro"}. Apague e baixe de novo.")
        }
        return d
    }

    /** Teste pedido pela tela: uma foto agora, diz o que viu (sem precisar ligar o vigia). */
    private fun stopLaterIfIdle() {
        scope.launch {
            delay(12_000)
            if (!watching) stopSelf()
        }
    }

    private fun test(cameraId: String, given: AiCamera?, minScore: Int) {
        val cam = App.cameras.get(cameraId) ?: return
        if (detector == null) {
            detectorFailed = false
            getSharedPreferences("ai_runtime", MODE_PRIVATE).edit().putInt("crash_${AiStore.value.model.name}", 0).commit()
        }
        scope.launch {
            val ai = AiStore.value.copy(minScore = minScore)
            val cfg = given ?: ai.camera(cameraId)
            val result = withContext(analysis) {
                val src = FrameSource(cam)
                try {
                    if (!src.reachable()) return@withContext "fora"
                    var bmp: Bitmap? = null
                    repeat(4) { if (bmp == null) bmp = src.grab() ?: run { Thread.sleep(800); null } }
                    val img = bmp ?: return@withContext "semfoto"
                    val det = detectorOrNull() ?: return@withContext "semia"
                    val all = det.detect(img, ai.minScore / 100f)
                    Triple(img, all, all.filter { inZone(it.box, cfg.zone) })
                } catch (t: Throwable) {
                    Log.w(TAG, "test", t); "erro"
                } finally { src.close() }
            }
            when (result) {
                "fora" -> speak("Teste: o celular não está na mesma rede da câmera ${cam.name}.")
                "semfoto" -> speak("Teste: não consegui pegar a imagem da câmera ${cam.name}.")
                "semia" -> speak("Teste: ${detectorError ?: "a IA não abriu"}.")
                is Triple<*, *, *> -> {
                    @Suppress("UNCHECKED_CAST")
                    val all = result.second as List<Found>
                    @Suppress("UNCHECKED_CAST")
                    val inside = result.third as List<Found>
                    val img = drawBoxes(markZone(result.first as Bitmap, cfg.zone), all)
                    val text = when {
                        all.isEmpty() -> "Teste da câmera ${cam.name}: não vi ninguém."
                        else -> "Teste da câmera ${cam.name}: vi ${describe(all)}" +
                            (if (inside.size < all.size) ", ${inside.size} dentro da área." else ".")
                    }
                    speak(text)
                    notifyAlert(cam, "Teste da IA • ${cam.name}", text, img, 99)
                }
                else -> speak("Teste: deu erro ao analisar a imagem.")
            }
            stopLaterIfIdle()
        }
    }

    private fun speak(text: String) = voice.speak(text, AiStore.value.voiceVolume / 100f)

    private fun status(text: String) {
        getSystemService(NotificationManager::class.java).notify(NOTIF_STATUS, statusNotification(text))
    }

    private fun updateStatus() {
        val now = System.currentTimeMillis()
        if (now - lastStatus < 10_000) return
        lastStatus = now
        if (detectorFailed) return
        val parts = watchers.values.map { it.summary() }
        status(if (parts.isEmpty()) "Nenhuma câmera marcada para vigiar" else parts.joinToString(" • "))
    }

    private fun statusNotification(text: String): Notification {
        val open = PendingIntent.getActivity(
            this, 0, Intent(this, MainActivity::class.java).addFlags(Intent.FLAG_ACTIVITY_SINGLE_TOP),
            PendingIntent.FLAG_IMMUTABLE
        )
        return NotificationCompat.Builder(this, CH_STATUS)
            .setSmallIcon(R.drawable.ic_notification)
            .setContentTitle("Vigia com IA ligado")
            .setContentText(text)
            .setStyle(NotificationCompat.BigTextStyle().bigText(text))
            .setOngoing(true)
            .setSilent(true)
            .setContentIntent(open)
            .build()
    }

    private fun notifyAlert(camera: Camera, title: String, text: String, image: Bitmap, slot: Int) {
        if (!AiStore.value.notify && slot != 99) return
        val open = PendingIntent.getActivity(
            this, camera.id.hashCode(),
            Intent(this, MainActivity::class.java).addFlags(Intent.FLAG_ACTIVITY_SINGLE_TOP),
            PendingIntent.FLAG_IMMUTABLE
        )
        val n = NotificationCompat.Builder(this, CH_ALERT)
            .setSmallIcon(R.drawable.ic_notification)
            .setContentTitle(title)
            .setContentText(text)
            .setLargeIcon(image)
            .setStyle(NotificationCompat.BigPictureStyle().bigPicture(image))
            .setAutoCancel(true)
            .setSilent(true) // o som é a voz
            .setContentIntent(open)
            .setPriority(NotificationCompat.PRIORITY_HIGH)
            .build()
        runCatching { getSystemService(NotificationManager::class.java).notify(camera.id.hashCode() * 31 + slot, n) }
    }

    // ---------------- Uma câmera ----------------

    private inner class Watcher(val camera: Camera) {
        private var job: Job? = null
        private val source = FrameSource(camera)
        private val lastAlert = mutableMapOf<AiTarget, Long>()
        private var personSince = 0L
        private var personMissing = 0
        private var loiterWarned = false
        private val present = mutableSetOf<AiTarget>()
        @Volatile private var state = "conectando"

        fun summary() = "${camera.name}: $state"

        fun start() {
            job = scope.launch {
                while (isActive) {
                    val began = System.currentTimeMillis()
                    val ok = withContext(analysis) {
                        try { step() } catch (t: Throwable) { Log.w(TAG, "step ${camera.name}", t); false }
                    }
                    updateStatus()
                    val wait = if (ok) 1_000L - (System.currentTimeMillis() - began) else 5_000L
                    delay(wait.coerceAtLeast(150L))
                }
            }
        }

        fun stop() {
            job?.cancel()
            Thread { source.close() }.start()
        }

        // Acompanhamento da pessoa (para os avisos detalhados).
        private val track = ArrayDeque<Pair<Long, RectF>>()
        private var moving = false
        private var lastDetail = 0L
        private var lastMoveSaid = 0L
        private var crouchSaid = false
        private val heldSaid = mutableSetOf<String>()
        private val heldSeen = mutableMapOf<String, Int>()
        private var personWasIn = false

        /** Uma rodada: foto → IA → avisos. Roda na thread da IA. */
        private fun step(): Boolean {
            if (!source.reachable()) { state = "fora da rede de casa"; return false }
            val bmp = source.grab() ?: run { state = "sem imagem"; return false }
            val det = detectorOrNull() ?: run { state = "IA indisponível"; return false }
            val ai = AiStore.value
            val cfg = ai.camera(camera.id)
            val all = det.detectAll(bmp, minOf(ai.minScore / 100f, 0.35f))
            val found = all.mapNotNull { o -> AiTarget.of(o.label)?.let { Found(it, o.score, o.box) } }
                .filter { it.score >= ai.minScore / 100f && it.target in cfg.targets && inZone(it.box, cfg.zone) }
            val now = System.currentTimeMillis()
            val kinds = found.map { it.target }.toSet()
            state = if (kinds.isEmpty()) "nada na área" else describe(found)
            val place = if (cfg.zoneName.isNotBlank()) "no ${cfg.zoneName}" else "na câmera ${camera.name}"

            for (k in kinds) {
                val last = lastAlert[k] ?: 0L
                if (k !in present && now - last > ai.cooldownSec * 1000L) {
                    lastAlert[k] = now
                    val extra = if (k == AiTarget.PERSON && ai.detailed) personNowText(found) else ""
                    alert(ai, cfg, bmp, found, k, "${k.spoken.replaceFirstChar { it.uppercase() }} ${where(cfg)}$extra", loiter = false)
                    lastDetail = now
                }
            }
            present.clear(); present.addAll(kinds)

            val person = found.filter { it.target == AiTarget.PERSON }.maxByOrNull { it.box.width() * it.box.height() }
            if (person != null) {
                personMissing = 0
                personWasIn = true
                if (personSince == 0L) { personSince = now; loiterWarned = false }
                track.addLast(now to RectF(person.box))
                while (track.isNotEmpty() && now - track.first().first > 6_000) track.removeFirst()
                val secs = ((now - personSince) / 1000).toInt()

                // Andando ou parada (quanto o centro da caixa andou nos últimos ~2 s).
                val ref = track.firstOrNull { now - it.first <= 2_500 }?.second
                val moved = ref?.let { r -> kotlin.math.hypot((person.box.centerX() - r.centerX()).toDouble(), (person.box.bottom - r.bottom).toDouble()) } ?: 0.0
                val nowMoving = moved > 0.05
                if (nowMoving) loiterWarned = false
                if (nowMoving) personSince = now // parada conta a partir de quando parou

                if (ai.detailed && now - lastDetail > 8_000) {
                    // Agachou / se escondendo: a caixa ficou bem mais baixa sem sair do lugar.
                    val tallest = track.maxOf { it.second.height() }
                    val crouch = person.box.height() < tallest * 0.6f && kotlin.math.abs(person.box.centerX() - (track.first().second.centerX())) < 0.12f
                    // Segurando algo: objeto encostado na caixa da pessoa em 2 fotos seguidas.
                    val grown = RectF(person.box).apply { inset(-width() * 0.15f, -height() * 0.1f) }
                    val held = all.filter { it.label in HELD_OBJECTS && it.score >= 0.35f && grown.contains(it.box.centerX(), it.box.centerY()) }
                        .map { it.label }.toSet()
                    heldSeen.keys.retainAll(held)
                    held.forEach { heldSeen[it] = (heldSeen[it] ?: 0) + 1 }
                    val newHeld = heldSeen.filter { it.value >= 2 && it.key !in heldSaid }.keys.firstOrNull()
                    when {
                        crouch && !crouchSaid -> {
                            crouchSaid = true
                            say(ai, cfg, bmp, found, "A pessoa $place se abaixou, pode estar se escondendo")
                        }
                        newHeld != null -> {
                            heldSaid += newHeld
                            say(ai, cfg, bmp, found, "A pessoa $place está com ${HELD_OBJECTS[newHeld]}")
                        }
                        nowMoving && !moving && now - lastMoveSaid > 20_000 && now - (lastAlert[AiTarget.PERSON] ?: 0) > 5_000 -> {
                            lastMoveSaid = now
                            say(ai, cfg, bmp, found, "A pessoa $place está se movimentando")
                        }
                    }
                    if (!crouch && person.box.height() >= tallest * 0.8f) crouchSaid = false
                }
                moving = nowMoving

                if (cfg.loiterSec > 0 && !loiterWarned && !nowMoving && secs >= cfg.loiterSec) {
                    loiterWarned = true
                    alert(ai, cfg, bmp, found, AiTarget.PERSON, "A pessoa está parada ${where(cfg)} há $secs segundos", loiter = true)
                    lastDetail = now
                }
            } else if (personSince != 0L && ++personMissing >= 4) {
                personSince = 0L
                track.clear(); heldSaid.clear(); heldSeen.clear(); crouchSaid = false; moving = false
                if (personWasIn && ai.detailed && ai.voice) speakLater("A pessoa saiu ${if (cfg.zoneName.isNotBlank()) "do ${cfg.zoneName}" else "da câmera ${camera.name}"}")
                personWasIn = false
            }
            return true
        }

        private fun personNowText(found: List<Found>): String {
            val n = found.count { it.target == AiTarget.PERSON }
            return if (n > 1) ". São $n pessoas" else ""
        }

        /** Aviso detalhado: só voz e notificação, sem a IA da nuvem. */
        private fun say(ai: AiSettings, cfg: AiCamera, bmp: Bitmap, found: List<Found>, text: String) {
            lastDetail = System.currentTimeMillis()
            val marked = drawBoxes(markZone(bmp, cfg.zone), found)
            scope.launch {
                if (ai.voice) speak(text)
                notifyAlert(camera, "${AiTarget.PERSON.label} • ${camera.name}", text, marked, 50)
            }
        }

        private fun speakLater(text: String) { scope.launch { speak(text) } }

        private fun where(cfg: AiCamera): String =
            if (cfg.zoneName.isNotBlank()) "no ${cfg.zoneName}, câmera ${camera.name}" else "na câmera ${camera.name}"

        private fun alert(ai: AiSettings, cfg: AiCamera, bmp: Bitmap, found: List<Found>, kind: AiTarget, text: String, loiter: Boolean) {
            val marked = drawBoxes(markZone(bmp, cfg.zone), found)
            val deliver = { msg: String ->
                scope.launch {
                    if (ai.voice) speak(msg)
                    notifyAlert(camera, "${kind.label} • ${camera.name}", msg, marked, kind.ordinal)
                }
            }
            if (ai.cloud != AiCloud.NONE && ai.cloudKey.isNotBlank()) {
                cloudPool.execute {
                    val desc = CloudVision.describe(ai, marked, if (loiter) "uma pessoa parada" else kind.spoken, cfg.zoneName)
                    when {
                        desc == null -> deliver(text)
                        desc.trim().trimEnd('.').equals("nada", ignoreCase = true) -> {}
                        else -> deliver("${camera.name}: $desc")
                    }
                }
            } else deliver(text)
        }
    }

    companion object {
        private const val TAG = "OlhoVivoAI"
        private const val CH_STATUS = "ai_status"
        private const val CH_ALERT = "ai_alerts"
        private const val NOTIF_STATUS = 7101
        const val ACTION_TEST = "com.odorizzi.olhovivo.ai.TEST"
        const val ACTION_SPEAK = "com.odorizzi.olhovivo.ai.SPEAK"
        const val EXTRA_CAMERA = "camera"
        const val EXTRA_TEXT = "text"
        const val EXTRA_CFG = "cfg"
        const val EXTRA_SCORE = "score"

        /** Pede ao vigia um teste agora com a câmera (fala o que viu). */
        fun test(context: Context, cameraId: String) {
            runCatching {
                ContextCompat.startForegroundService(context,
                    Intent(context, WatchService::class.java).setAction(ACTION_TEST).putExtra(EXTRA_CAMERA, cameraId)
                        .putExtra(EXTRA_CFG, AiStore.value.camera(cameraId).toJson().toString())
                        .putExtra(EXTRA_SCORE, AiStore.value.minScore))
            }.onFailure { Log.w(TAG, "test", it) }
        }

        /** Fala uma frase pelo vigia (botão "Testar voz"). */
        fun speakTest(context: Context, text: String) {
            runCatching {
                ContextCompat.startForegroundService(context,
                    Intent(context, WatchService::class.java).setAction(ACTION_SPEAK).putExtra(EXTRA_TEXT, text))
            }.onFailure { Log.w(TAG, "speak", it) }
        }

        /** Reinicia o vigia para ler os ajustes novos (só com o app aberto). */
        suspend fun restart(context: Context) {
            context.stopService(Intent(context, WatchService::class.java))
            kotlinx.coroutines.delay(1_200)
            sync(context)
        }

        fun describe(found: List<Found>): String =
            found.groupBy { it.target }.entries.joinToString(", ") { (t, l) ->
                if (l.size == 1) t.spoken else "${l.size} ${t.plural}"
            }

        /** Caixas verdes em volta do que a IA viu. */
        fun drawBoxes(src: Bitmap, found: List<Found>): Bitmap {
            if (found.isEmpty()) return src
            val out = if (src.isMutable) src else src.copy(Bitmap.Config.ARGB_8888, true)
            val c = Canvas(out)
            val p = Paint().apply { color = Color.GREEN; style = Paint.Style.STROKE; strokeWidth = out.width / 200f + 2f }
            found.forEach { f -> c.drawRect(f.box.left * out.width, f.box.top * out.height, f.box.right * out.width, f.box.bottom * out.height, p) }
            return out
        }

        /** Liga ou desliga o serviço conforme os ajustes. */
        fun sync(context: Context) {
            val ai = AiStore.value
            val intent = Intent(context, WatchService::class.java)
            if (ai.enabled && ai.cameras.values.any { it.enabled }) {
                runCatching { ContextCompat.startForegroundService(context, intent) }
                    .onFailure { Log.w(TAG, "start", it) }
            } else {
                context.stopService(intent)
            }
        }

        fun channels(context: Context) {
            val nm = context.getSystemService(NotificationManager::class.java)
            nm.createNotificationChannel(NotificationChannel(CH_STATUS, "Vigia com IA (ligado)", NotificationManager.IMPORTANCE_LOW))
            nm.createNotificationChannel(NotificationChannel(CH_ALERT, "Avisos da IA", NotificationManager.IMPORTANCE_HIGH))
        }

        /** O "pé" da caixa (centro de baixo) precisa estar dentro da área, ou a caixa cobrir boa parte dela. */
        fun inZone(box: RectF, zone: RectF): Boolean {
            val fx = box.centerX()
            val fy = box.bottom
            if (zone.contains(fx, fy)) return true
            val ix = (minOf(box.right, zone.right) - maxOf(box.left, zone.left)).coerceAtLeast(0f)
            val iy = (minOf(box.bottom, zone.bottom) - maxOf(box.top, zone.top)).coerceAtLeast(0f)
            val inter = ix * iy
            val area = box.width() * box.height()
            return area > 0f && inter / area > 0.5f
        }

        /** Desenha a área (amarelo) por cima da foto do aviso. */
        fun markZone(src: Bitmap, zone: RectF): Bitmap {
            val out = src.copy(Bitmap.Config.ARGB_8888, true)
            if (zone.width() >= 0.99f && zone.height() >= 0.99f) return out
            val c = Canvas(out)
            val p = Paint().apply { color = Color.YELLOW; style = Paint.Style.STROKE; strokeWidth = out.width / 160f + 2f }
            c.drawRect(zone.left * out.width, zone.top * out.height, zone.right * out.width, zone.bottom * out.height, p)
            return out
        }

        /** YUV_420_888 → Bitmap reduzido (no máximo [maxW] de largura). */
        fun yuvToBitmap(image: Image, maxW: Int): Bitmap? {
            if (image.format != ImageFormat.YUV_420_888) return null
            val w = image.width
            val h = image.height
            val step = maxOf(1, (w + maxW - 1) / maxW)
            val ow = w / step
            val oh = h / step
            val y = image.planes[0]
            val u = image.planes[1]
            val v = image.planes[2]
            val yb = y.buffer; val ub = u.buffer; val vb = v.buffer
            val yRow = y.rowStride; val yPix = y.pixelStride
            val uvRow = u.rowStride; val uvPix = u.pixelStride
            val px = IntArray(ow * oh)
            var i = 0
            for (oy in 0 until oh) {
                val sy = oy * step
                for (ox in 0 until ow) {
                    val sx = ox * step
                    val yy = (yb.get(sy * yRow + sx * yPix).toInt() and 0xFF) - 16
                    val uvIndex = (sy / 2) * uvRow + (sx / 2) * uvPix
                    val uu = (ub.get(uvIndex).toInt() and 0xFF) - 128
                    val vv = (vb.get(uvIndex).toInt() and 0xFF) - 128
                    val yc = 1.164f * yy.coerceAtLeast(0)
                    val r = (yc + 1.596f * vv).toInt().coerceIn(0, 255)
                    val g = (yc - 0.813f * vv - 0.391f * uu).toInt().coerceIn(0, 255)
                    val b = (yc + 2.018f * uu).toInt().coerceIn(0, 255)
                    px[i++] = (0xFF shl 24) or (r shl 16) or (g shl 8) or b
                }
            }
            return Bitmap.createBitmap(px, ow, oh, Bitmap.Config.ARGB_8888)
        }
    }
}
