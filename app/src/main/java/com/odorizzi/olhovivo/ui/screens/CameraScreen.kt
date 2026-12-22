package com.odorizzi.olhovivo.ui.screens

import android.Manifest
import android.content.pm.ActivityInfo
import android.content.pm.PackageManager
import android.view.Surface as VideoSurface
import android.widget.Toast
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawingPadding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.ArrowBack
import androidx.compose.material.icons.rounded.Autorenew
import androidx.compose.material.icons.rounded.Call
import androidx.compose.material.icons.rounded.Campaign
import androidx.compose.material.icons.rounded.DarkMode
import androidx.compose.material.icons.rounded.FiberManualRecord
import androidx.compose.material.icons.rounded.Fullscreen
import androidx.compose.material.icons.rounded.FullscreenExit
import androidx.compose.material.icons.rounded.KeyboardArrowDown
import androidx.compose.material.icons.rounded.KeyboardArrowLeft
import androidx.compose.material.icons.rounded.KeyboardArrowRight
import androidx.compose.material.icons.rounded.KeyboardArrowUp
import androidx.compose.material.icons.rounded.Lightbulb
import androidx.compose.material.icons.rounded.MyLocation
import androidx.compose.material.icons.rounded.OpenWith
import androidx.compose.material.icons.rounded.PhoneInTalk
import androidx.compose.material.icons.rounded.PhotoCamera
import androidx.compose.material.icons.rounded.Settings
import androidx.compose.material.icons.rounded.Videocam
import androidx.compose.material.icons.rounded.ViewAgenda
import androidx.compose.material.icons.rounded.VolumeOff
import androidx.compose.material.icons.rounded.VolumeUp
import androidx.compose.material.icons.rounded.ZoomIn
import androidx.compose.material.icons.rounded.ZoomOut
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FilledTonalButton
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.Slider
import androidx.compose.material3.Switch
import androidx.compose.material3.TextButton
import androidx.compose.material3.rememberModalBottomSheetState
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.gestures.detectDragGesturesAfterLongPress
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableStateListOf
import androidx.compose.material.icons.rounded.Add
import androidx.compose.material.icons.rounded.Delete
import androidx.compose.material.icons.rounded.DragIndicator
import androidx.compose.material.icons.rounded.PictureInPicture
import androidx.compose.material.icons.rounded.PushPin
import androidx.compose.material.icons.rounded.Speed
import com.odorizzi.olhovivo.floating.Floating
import com.odorizzi.olhovivo.net.rememberReachable
import com.odorizzi.olhovivo.util.t
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.foundation.gestures.detectTransformGestures
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.compose.ui.platform.LocalHapticFeedback
import com.odorizzi.olhovivo.player.CameraStream
import com.odorizzi.olhovivo.player.NetipStream
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.runtime.snapshotFlow
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalView
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.viewinterop.AndroidView
import androidx.core.content.ContextCompat
import androidx.core.view.WindowCompat
import androidx.core.view.WindowInsetsCompat
import androidx.core.view.WindowInsetsControllerCompat
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleEventObserver
import androidx.lifecycle.compose.LocalLifecycleOwner
import com.odorizzi.olhovivo.App
import com.odorizzi.olhovivo.auth.findActivity
import com.odorizzi.olhovivo.data.Camera
import com.odorizzi.olhovivo.discovery.CameraResolver
import com.odorizzi.olhovivo.netip.CameraControls
import com.odorizzi.olhovivo.netip.CameraFeatures
import com.odorizzi.olhovivo.netip.NetipPool
import com.odorizzi.olhovivo.netip.PtzController
import com.odorizzi.olhovivo.netip.TalkSession
import com.odorizzi.olhovivo.player.LensGlView
import com.odorizzi.olhovivo.player.LensView
import com.odorizzi.olhovivo.player.LiveStatus
import com.odorizzi.olhovivo.player.LiveStream
import com.odorizzi.olhovivo.player.ThumbCache
import com.odorizzi.olhovivo.ui.components.VideoPill
import com.odorizzi.olhovivo.ui.theme.LiveRed
import com.odorizzi.olhovivo.util.Snapshot
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import kotlinx.coroutines.withTimeoutOrNull
import java.io.File

private val BarColor = Color(0xFF16171D)

/**
 * Tela de uma câmera, no estilo do app ICSee:
 *  - em pé: vídeo em cima (duas lentes uma sobre a outra), barra de
 *    controles embaixo (falar, som, gravar, foto, qualidade, tela cheia) e os
 *    blocos de função (PTZ, tela, visão noturna, luz, alarme, rastreamento);
 *  - deitado (botão de tela cheia): vídeo na tela toda, lentes lado a lado.
 */
@Composable
fun CameraScreen(
    cameraId: String,
    initialLens: LensView,
    onClose: () -> Unit,
    onSettings: () -> Unit,
    startFullscreen: Boolean = false,
    startPtz: Boolean = false
) {
    val cameras by App.cameras.cameras.collectAsState()
    val camera = cameras.firstOrNull { it.id == cameraId }
    if (camera == null) {
        LaunchedEffect(Unit) { onClose() }
        return
    }
    // Em casa: IP local. Fora (dados móveis): endereço externo configurado.
    val target = rememberReachable(camera)
    if (target == null) {
        Box(Modifier.fillMaxSize().background(Color.Black), contentAlignment = Alignment.Center) {
            CircularProgressIndicator(color = Color.White)
        }
        return
    }
    key(target.host) {
        // Mesma tela em casa, com portas abertas ou pela nuvem P2P.
        CameraContent(camera, target, initialLens, onClose, onSettings, startFullscreen, startPtz)
    }
}

private data class FeatureTile(
    val key: String,
    val label: String,
    val icon: ImageVector,
    val value: String,
    val active: Boolean,
    val onClick: () -> Unit
)

@Composable
private fun CameraContent(
    camera: Camera,
    target: Camera,
    initialLens: LensView,
    onClose: () -> Unit,
    onSettings: () -> Unit,
    startFullscreen: Boolean,
    startPtz: Boolean
) {
    val settings = remember { App.settings.value }
    val context = LocalContext.current
    val activity = context.findActivity()
    val view = LocalView.current
    val scope = rememberCoroutineScope()

    fun toast(text: String) = Toast.makeText(context, text, Toast.LENGTH_SHORT).show()

    // ---------- Qualidades (UHD / FHD / SD) e origem do vídeo ----------
    val qualities = remember(camera.streams, camera.mainUrl, camera.subUrl) { camera.qualities() }
    val remote = target.isRemoteView
    /** Fora de casa pela nuvem P2P (mesma tela; o vídeo vem do SDK da JFTech). */
    val cloud = target.isCloudView
    // ICSee/Xmeye: vídeo pelo protocolo nativo (como o app ICSee), sem buffer.
    val useNetip = remember { (settings.nativeVideo || cloud) && NetipPool.likely(camera) }
    var netipFailed by remember { mutableStateOf(false) }
    val options = remember(qualities) {
        val list = qualities.map { (label, opt) -> QualityOption(label, target.playUrlOf(if (remote) opt.copy(url = camera.toRemoteUrl(opt.url)) else opt), null) }.toMutableList()
        if (list.isEmpty()) list += QualityOption("HD", target.playUrl(sub = false), null)
        if (useNetip) {
            list[0] = list[0].copy(netip = "Main")
            if (list.size == 1) list += QualityOption("SD", target.playUrl(sub = true), "Extra1")
            else list[list.lastIndex] = list.last().copy(netip = "Extra1")
        }
        // Pela nuvem só passam os dois fluxos nativos da câmera (máximo e leve).
        if (cloud) list.filter { it.netip != null } else list.toList()
    }
    // Fora de casa começa no SD (mais leve nos dados móveis); dá para trocar no botão.
    val startIndex = remember { if (remote || cloud) options.lastIndex else if (!useNetip && options.size >= 3) 1 else 0 }

    var muted by remember { mutableStateOf(settings.startMuted) }
    var landscape by remember { mutableStateOf(startFullscreen) }
    var lens by remember { mutableStateOf(initialLens) }
    var glView by remember { mutableStateOf<LensGlView?>(null) }
    var controlsVisible by remember { mutableStateOf(true) }
    var lastTouch by remember { mutableLongStateOf(0L) }
    /** Menu do PTZ (em pé) / controle na tela (tela cheia). */
    var ptzOpen by remember { mutableStateOf(startPtz) }
    var presetsOpen by remember { mutableStateOf(false) }
    // Zoom digital por lente: 0 = de cima (ou única), 1 = de baixo.
    val zooms = remember { mutableStateListOf(1f, 1f) }
    val pansX = remember { mutableStateListOf(0f, 0f) }
    val pansY = remember { mutableStateListOf(0f, 0f) }
    /** Lente que os botões + e − do zoom digital usam (a última tocada). */
    var activeLens by remember { mutableIntStateOf(0) }
    var recording by remember { mutableStateOf(false) }
    var recordStart by remember { mutableLongStateOf(0L) }
    var now by remember { mutableLongStateOf(0L) }
    var talking by remember { mutableStateOf(false) }
    var talkBusy by remember { mutableStateOf(false) }
    var tourOn by remember { mutableStateOf(false) }
    var features by remember { mutableStateOf(CameraFeatures()) }
    var busyFeature by remember { mutableStateOf<String?>(null) }
    val thumb = remember { ThumbCache.peek(camera.id) }

    fun openStream(index: Int, mute: Boolean): CameraStream {
        val o = options[index.coerceIn(options.indices)]
        val netip = o.netip
        if (cloud && netipFailed) {
            // Plano B: o próprio SDK decodifica e desenha (sem lente/zoom separados).
            return com.odorizzi.olhovivo.p2p.CloudStream(
                com.odorizzi.olhovivo.p2p.CloudPlayer(context.applicationContext, target, scope, index == 0, mute)
            )
        }
        return if (netip != null && !netipFailed) {
            NetipStream(camera, netip, mute, scope)
        } else {
            LiveStream(context, o.rtsp, settings.rtspTcp, mute, scope,
                fallbackUrl = options[0].rtsp.takeIf { it != o.rtsp })
        }
    }

    var current by remember { mutableStateOf(openStream(startIndex, settings.startMuted)) }
    var currentSlot by remember { mutableIntStateOf(0) }
    var pending by remember { mutableStateOf<CameraStream?>(null) }
    var pendingIndex by remember { mutableIntStateOf(startIndex) }
    var currentIndex by remember { mutableIntStateOf(startIndex) }

    // O nome vem da resolução que está chegando de verdade (UHD, FHD, HD, SD).
    val currentLabel = com.odorizzi.olhovivo.data.StreamOption.qualityLabel(current.videoWidth, current.videoHeight)
        .takeIf { it.isNotBlank() && current.status == LiveStatus.LIVE }
        ?: options.getOrNull(currentIndex)?.label ?: "HD"

    // Se o vídeo nativo não abrir, cai para RTSP sozinho.
    LaunchedEffect(current) {
        val c = current
        if (c is NetipStream) {
            delay(if (cloud) 22_000 else 9_000)
            if (current === c && !c.everLive) {
                netipFailed = true
                val r = openStream(currentIndex, muted || talking)
                glView?.surface(currentSlot)?.let { r.setSurface(it) }
                current = r
                c.release()
            }
        }
    }

    fun touch() {
        lastTouch = System.currentTimeMillis()
    }

    /** A nova qualidade conecta por trás e só entra quando já tem imagem. */
    fun switchQuality(index: Int) {
        if (index == currentIndex && pending == null) return
        (current as? com.odorizzi.olhovivo.p2p.CloudStream)?.let {
            it.player.setQuality(index == 0)
            currentIndex = index
            return
        }
        pending?.release()
        val slot = 1 - currentSlot
        val p = openStream(index, muted || talking)
        glView?.surface(slot)?.let { p.setSurface(it) }
        pendingIndex = index
        pending = p
    }

    LaunchedEffect(pending) {
        val p = pending ?: return@LaunchedEffect
        val ok = withTimeoutOrNull(12_000) {
            snapshotFlow { p.status }.first { it == LiveStatus.LIVE }
        } != null
        if (pending !== p) return@LaunchedEffect
        if (ok) {
            val old = current
            current = p
            currentSlot = 1 - currentSlot
            currentIndex = pendingIndex
            pending = null
            glView?.show(currentSlot, p.videoWidth, p.videoHeight)
            old.release()
        } else {
            p.release()
            pending = null
            toast("Essa qualidade não abriu agora")
        }
    }

    // ---------- Lentes ----------
    val dual = when (camera.lenses) {
        2 -> true
        1 -> false
        else -> current.looksDual() || (current.videoWidth == 0 && thumb != null && thumb.width.toFloat() / thumb.height < 1.2f)
    }
    val isDual by rememberUpdatedState(dual)
    val isLandscape by rememberUpdatedState(landscape)
    val frameAspect = when {
        current.videoWidth > 0 && current.videoHeight > 0 -> current.videoWidth.toFloat() / current.videoHeight
        thumb != null -> thumb.width.toFloat() / thumb.height
        camera.lenses == 2 -> 16f / 18f
        else -> 16f / 9f
    }
    val portraitAspect = (if (dual && lens != LensView.BOTH) frameAspect * 2f else frameAspect).coerceIn(0.7f, 2.4f)

    LaunchedEffect(current, current.videoWidth, current.videoHeight, glView) {
        glView?.show(currentSlot, current.videoWidth, current.videoHeight)
    }
    LaunchedEffect(dual, lens, glView) {
        glView?.setLayout(dual, if (dual) lens else LensView.BOTH)
    }
    LaunchedEffect(lens) {
        for (i in 0..1) { zooms[i] = 1f; pansX[i] = 0f; pansY[i] = 0f }
        activeLens = if (lens == LensView.BOTTOM) 1 else 0
    }
    LaunchedEffect(zooms[0], pansX[0], pansY[0], glView) { glView?.setZoom(0, zooms[0], pansX[0], pansY[0]) }
    LaunchedEffect(zooms[1], pansX[1], pansY[1], glView) { glView?.setZoom(1, zooms[1], pansX[1], pansY[1]) }
    LaunchedEffect(muted, talking, current) { current.setMuted(muted || talking) }

    // ---------- Funções da câmera ----------
    // A câmera tem pouca força: primeiro a imagem, depois o resto (funções,
    // qualidades, número de série), um de cada vez.
    LaunchedEffect(camera.id) {
        withTimeoutOrNull(8_000) { snapshotFlow { current.status }.first { it == LiveStatus.LIVE } }
        features = CameraControls.load(camera)
        // Posições do PTZ ficam gravadas na própria câmera: se a lista do app
        // estiver vazia (reinstalou, restaurou um backup antigo), busca nela.
        if (NetipPool.likely(camera) && App.cameras.get(camera.id)?.presets.isNullOrEmpty()) {
            val found = runCatching {
                NetipPool.use(if (cloud) target else camera) { c ->
                    val ids = sortedSetOf<Int>()
                    fun walk(v: Any?) {
                        when (v) {
                            is org.json.JSONArray -> for (i in 0 until v.length()) walk(v.opt(i))
                            is org.json.JSONObject -> {
                                val id = v.optInt("Id", -1)
                                if (id > 0) ids.add(id)
                                v.keys().forEach { k -> walk(v.opt(k)) }
                            }
                        }
                    }
                    walk(c.getConfig("Uart.PTZPreset"))
                    ids.toList()
                }
            }.getOrNull().orEmpty()
            if (found.isNotEmpty()) {
                App.cameras.get(camera.id)?.let { App.cameras.upsert(it.copy(presets = found)) }
            }
        }
        // Volume do alto-falante da câmera (Ajustes > Som).
        runCatching { com.odorizzi.olhovivo.netip.CameraSpeaker.syncIfNeeded(camera, if (cloud) target else camera) }
        if (remote || cloud) return@LaunchedEffect
        delay(1_500)
        // Câmeras salvas antes desta versão: busca a lista de qualidades por ONVIF.
        // ICSee/Xmeye também: assim aparecem UHD / FHD / SD, não só HD / SD.
        if (camera.streams.isEmpty() && (camera.source == "ONVIF" || NetipPool.likely(camera))) {
            runCatching { CameraResolver.refreshStreams(camera) }.getOrNull()?.let { fresh ->
                App.cameras.get(camera.id)?.let { App.cameras.upsert(it.copy(streams = fresh.streams)) }
            }
        }
        // Número de série e acesso pela nuvem (para ver fora de casa).
        if (camera.serial.isBlank() || camera.cloudToken.isBlank()) {
            delay(1_500)
            runCatching { com.odorizzi.olhovivo.net.Reach.fillSerials() }
        }
    }
    val ptz = remember(camera.id, cloud) { PtzController(if (cloud) target else camera, scope) }
    var ptzSpeed by remember { mutableIntStateOf(camera.ptzSpeed.coerceIn(1, 8)) }
    LaunchedEffect(ptzSpeed) {
        ptz.speed = ptzSpeed
        // Guarda só quando a pessoa para de arrastar (não regrava a cada passo).
        delay(800)
        App.cameras.get(camera.id)?.takeIf { it.ptzSpeed != ptzSpeed }?.let { App.cameras.upsert(it.copy(ptzSpeed = ptzSpeed)) }
    }
    val presets = camera.presets
    fun savePreset() {
        val n = (presets.maxOrNull() ?: 0) + 1
        ptz.savePreset(n)
        App.cameras.upsert(App.cameras.get(camera.id)?.let { it.copy(presets = it.presets + n) } ?: return)
        toast(t("Posição %d salva", n))
    }
    fun deletePreset(n: Int) {
        ptz.clearPreset(n)
        App.cameras.get(camera.id)?.let { App.cameras.upsert(it.copy(presets = it.presets - n)) }
    }
    fun goPreset(n: Int) {
        ptz.gotoPreset(n)
        toast(t("Indo para a posição %d", n))
    }
    // Avisa a tela principal qual câmera está aberta (para "continuar flutuando ao sair").
    DisposableEffect(camera.id, lens) {
        com.odorizzi.olhovivo.AppNav.liveCamera.value = camera.id to lens
        onDispose { com.odorizzi.olhovivo.AppNav.liveCamera.value = null }
    }
    val talk = remember(camera.id) { TalkSession(camera) }

    fun change(key: String, optimistic: CameraFeatures, action: suspend () -> Unit) {
        val before = features
        features = optimistic
        busyFeature = key
        scope.launch {
            val result = runCatching { action() }
            busyFeature = null
            if (result.isFailure) {
                features = before
                toast(result.exceptionOrNull()?.message ?: "A câmera não aceitou a mudança")
            }
        }
    }

    // ---------- Fala ----------
    fun startTalk() {
        talkBusy = true
        scope.launch {
            val result = withContext(Dispatchers.IO) { runCatching { talk.start() } }
            talkBusy = false
            if (result.isSuccess) {
                talking = true
            } else {
                toast("Não foi possível falar: ${result.exceptionOrNull()?.message ?: "erro"}")
            }
        }
    }

    fun stopTalk() {
        talking = false
        scope.launch(Dispatchers.IO) { talk.stop() }
    }

    val micPermission = rememberLauncherForActivityResult(ActivityResultContracts.RequestPermission()) { granted ->
        if (granted) startTalk() else toast("Permita o microfone para falar pela câmera")
    }

    fun toggleTalk() {
        when {
            talking -> stopTalk()
            talkBusy -> Unit
            !features.netip -> toast(
                if (features.loading) "Conectando à câmera, tente em instantes"
                else "Falar pela câmera funciona com câmeras ICSee/Xmeye"
            )
            ContextCompat.checkSelfPermission(context, Manifest.permission.RECORD_AUDIO) ==
                PackageManager.PERMISSION_GRANTED -> startTalk()
            else -> micPermission.launch(Manifest.permission.RECORD_AUDIO)
        }
    }

    // ---------- Gravação e foto ----------
    fun stopRecording() {
        (current as? com.odorizzi.olhovivo.p2p.CloudStream)?.let { cs ->
            recording = false
            scope.launch {
                val file = withContext(Dispatchers.IO) { cs.player.stopRecord() }
                val ok = file != null && Snapshot.saveVideo(context, file, camera.name)
                file?.delete()
                toast(if (ok) t("Vídeo salvo em Mídia") else t("Nada foi gravado"))
            }
            return
        }
        val v = glView ?: return
        recording = false
        v.stopRecording { file ->
            if (file == null) {
                toast("Nada foi gravado")
            } else {
                scope.launch {
                    val ok = Snapshot.saveVideo(context, file, camera.name)
                    toast(if (ok) "Vídeo salvo em Filmes/OlhoVivo" else "Não foi possível salvar o vídeo")
                }
            }
        }
    }

    fun toggleRecord() {
        (current as? com.odorizzi.olhovivo.p2p.CloudStream)?.let { cs ->
            if (recording) stopRecording()
            else if (current.status != LiveStatus.LIVE) toast(t("Espere a imagem aparecer"))
            else if (cs.player.startRecord()) {
                recording = true
                recordStart = System.currentTimeMillis()
            } else toast(t("Não deu para gravar"))
            return
        }
        val v = glView ?: return
        if (recording) {
            stopRecording()
        } else {
            if (current.status != LiveStatus.LIVE) {
                toast("Espere a imagem aparecer")
                return
            }
            val file = File(context.cacheDir, "rec_${System.currentTimeMillis()}.mp4")
            v.startRecording(file) { ok ->
                recording = ok
                recordStart = System.currentTimeMillis()
                if (!ok) toast("Este celular não conseguiu gravar")
            }
        }
    }

    LaunchedEffect(recording) {
        while (recording) {
            now = System.currentTimeMillis()
            delay(500)
        }
    }

    fun takePhoto() {
        scope.launch {
            val cs = current as? com.odorizzi.olhovivo.p2p.CloudStream
            val bmp = if (cs != null) {
                val f = withContext(Dispatchers.IO) { cs.player.capture() }
                f?.let { withContext(Dispatchers.IO) { android.graphics.BitmapFactory.decodeFile(it.absolutePath) } }.also { f?.delete() }
            } else Snapshot.capture(glView)
            if (bmp == null) {
                toast("Espere a imagem aparecer")
            } else {
                val ok = Snapshot.save(context, bmp, camera.name)
                toast(if (ok) "Foto salva em Imagens/OlhoVivo" else "Não foi possível salvar a foto")
            }
        }
    }

    // ---------- Ciclo de vida ----------
    val owner = LocalLifecycleOwner.current
    DisposableEffect(owner) {
        val observer = LifecycleEventObserver { _, event ->
            when (event) {
                Lifecycle.Event.ON_STOP -> {
                    if (recording) stopRecording()
                    if (talking) stopTalk()
                    current.pause()
                    pending?.release()
                    pending = null
                }
                Lifecycle.Event.ON_START -> current.resume()
                else -> Unit
            }
        }
        owner.lifecycle.addObserver(observer)
        onDispose { owner.lifecycle.removeObserver(observer) }
    }
    DisposableEffect(Unit) {
        onDispose {
            if (recording) glView?.stopRecording { file ->
                if (file != null) App.scope.launch { Snapshot.saveVideo(context.applicationContext, file, camera.name) }
            }
            if (talking) App.scope.launch(Dispatchers.IO) { talk.stop() }
            ptz.close()
            current.release()
            pending?.release()
            glView?.releaseSurfaces()
        }
    }

    // Em pé por padrão; o botão de tela cheia deita.
    DisposableEffect(landscape) {
        activity?.requestedOrientation =
            if (landscape) ActivityInfo.SCREEN_ORIENTATION_SENSOR_LANDSCAPE
            else ActivityInfo.SCREEN_ORIENTATION_PORTRAIT
        val window = activity?.window
        val controller = window?.let { WindowCompat.getInsetsController(it, view) }
        if (landscape) {
            controller?.systemBarsBehavior = WindowInsetsControllerCompat.BEHAVIOR_SHOW_TRANSIENT_BARS_BY_SWIPE
            controller?.hide(WindowInsetsCompat.Type.systemBars())
        } else {
            controller?.show(WindowInsetsCompat.Type.systemBars())
        }
        onDispose { }
    }
    DisposableEffect(Unit) {
        view.keepScreenOn = true
        onDispose {
            view.keepScreenOn = false
            activity?.window?.let { WindowCompat.getInsetsController(it, view).show(WindowInsetsCompat.Type.systemBars()) }
            activity?.requestedOrientation = ActivityInfo.SCREEN_ORIENTATION_UNSPECIFIED
        }
    }
    LaunchedEffect(controlsVisible, lastTouch, landscape) {
        if (landscape && controlsVisible) {
            delay(5_000)
            controlsVisible = false
        }
    }

    // ---------- Blocos de função ----------
    val tiles = buildList<FeatureTile> {
        if (camera.hasPtz || features.netip) {
            add(FeatureTile("ptz", t("Controle PTZ"), Icons.Rounded.OpenWith, t("Velocidade %d", ptzSpeed), ptzOpen) { ptzOpen = true })
            add(FeatureTile("posicoes", t("Posições"), Icons.Rounded.PushPin,
                if (presets.isEmpty()) t("Nenhuma") else presets.size.toString(), presetsOpen) { presetsOpen = true })
        }
        if (dual) {
            val value = when (lens) {
                LensView.BOTH -> "Ambas"
                LensView.TOP -> "Tela 1"
                LensView.BOTTOM -> "Tela 2"
            }
            add(FeatureTile("tela", "Tela", Icons.Rounded.ViewAgenda, value, lens != LensView.BOTH) {
                lens = when (lens) {
                    LensView.BOTH -> LensView.TOP
                    LensView.TOP -> LensView.BOTTOM
                    LensView.BOTTOM -> LensView.BOTH
                }
            })
        }
        features.dayNight?.let { mode ->
            val label = when (mode) {
                1 -> "Colorida"
                2 -> "Infravermelho"
                else -> "Automática"
            }
            add(FeatureTile("noite", "Visão noturna", Icons.Rounded.DarkMode, label, mode != 0) {
                val next = (mode + 1) % 3
                change("noite", features.copy(dayNight = next)) { CameraControls.setDayNight(camera, next) }
            })
        } ?: features.onvifIrCut?.let { mode ->
            val label = when (mode.uppercase()) {
                "ON" -> "Colorida"
                "OFF" -> "Infravermelho"
                else -> "Automática"
            }
            add(FeatureTile("noite", "Visão noturna", Icons.Rounded.DarkMode, label, mode.uppercase() != "AUTO") {
                val next = when (mode.uppercase()) {
                    "AUTO" -> "ON"
                    "ON" -> "OFF"
                    else -> "AUTO"
                }
                change("noite", features.copy(onvifIrCut = next)) { CameraControls.setOnvifIrCut(camera, next) }
            })
        }
        features.whiteLight?.let { mode ->
            val label = when (mode) {
                "Auto" -> "Automática"
                "KeepOpen" -> "Sempre acesa"
                "Close" -> "Desligada"
                "Intelligent" -> "Inteligente"
                "Timing" -> "Horário"
                else -> mode
            }
            add(FeatureTile("luz", "Luz branca", Icons.Rounded.Lightbulb, label, mode != "Close") {
                val next = when (mode) {
                    "Auto" -> "KeepOpen"
                    "KeepOpen" -> "Close"
                    else -> "Auto"
                }
                change("luz", features.copy(whiteLight = next)) { CameraControls.setWhiteLight(camera, next) }
            })
        }
        features.alarmSound?.let { on ->
            add(FeatureTile("alarme", "Alarme sonoro", Icons.Rounded.Campaign, if (on) "Ligado" else "Desligado", on) {
                change("alarme", features.copy(alarmSound = !on)) { CameraControls.setAlarmSound(camera, !on) }
            })
        }
        val trackKey = features.trackKey
        if (trackKey != null) {
            val on = features.tracking == true
            add(FeatureTile("rastreio", "Rastreamento", Icons.Rounded.MyLocation, if (on) "Ligado" else "Desligado", on) {
                change("rastreio", features.copy(tracking = !on)) { CameraControls.setTracking(camera, trackKey, !on) }
            })
        }
        if (features.tour) {
            add(FeatureTile("ronda", "Ronda", Icons.Rounded.Autorenew, if (tourOn) "Ligada" else "Desligada", tourOn) {
                tourOn = !tourOn
                ptz.tour(tourOn)
            })
        }
    }

    /** Qual lente está sob o dedo (0 = de cima/única, 1 = de baixo). */
    fun lensAt(pos: androidx.compose.ui.geometry.Offset, w: Float, h: Float): Int = when {
        !isDual || lens == LensView.TOP -> 0
        lens == LensView.BOTTOM -> 1
        w > h -> if (pos.x < w / 2f) 0 else 1
        else -> if (pos.y < h / 2f) 0 else 1
    }

    // Zoom digital pelos botões + e − (segurar continua aproximando).
    var digitalZoomDir by remember { mutableIntStateOf(0) }
    LaunchedEffect(digitalZoomDir) {
        while (digitalZoomDir != 0) {
            val li = activeLens
            zooms[li] = (zooms[li] * if (digitalZoomDir > 0) 1.06f else 1f / 1.06f).coerceIn(1f, 8f)
            if (zooms[li] <= 1.01f) { pansX[li] = 0f; pansY[li] = 0f }
            delay(40)
        }
    }
    fun zoomPress(dir: Int) {
        if (camera.opticalZoom) {
            if (dir > 0) ptz.zoomIn() else ptz.zoomOut()
        } else {
            digitalZoomDir = dir
        }
    }
    fun zoomRelease() {
        if (camera.opticalZoom) ptz.stop() else digitalZoomDir = 0
    }

    // Rede que a câmera usa (Wi-Fi/cabo) e se o app está falando com ela de fora de casa.
    val netLabel = listOfNotNull(
        features.network?.let { n -> if (n == "Cabo") t("Cabo") else n },
        if (remote) t("Remoto") else null
    ).joinToString(" • ")

    // ---------- Layout ----------
    Column(
        Modifier
            .fillMaxSize()
            .background(if (landscape) Color.Black else MaterialTheme.colorScheme.background)
    ) {
        if (!landscape) {
            Row(
                Modifier
                    .fillMaxWidth()
                    .background(Color.Black)
                    .statusBarsPadding()
                    .padding(horizontal = 4.dp, vertical = 4.dp),
                verticalAlignment = Alignment.CenterVertically
            ) {
                IconButton(onClick = onClose) {
                    Icon(Icons.AutoMirrored.Rounded.ArrowBack, contentDescription = "Voltar", tint = Color.White)
                }
                Text(
                    camera.name,
                    color = Color.White,
                    style = MaterialTheme.typography.titleLarge,
                    textAlign = TextAlign.Center,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                    modifier = Modifier.weight(1f)
                )
                IconButton(onClick = {
                    if (Floating.open(context, camera.id, lens)) activity?.moveTaskToBack(true)
                }) {
                    Icon(Icons.Rounded.PictureInPicture, contentDescription = t("Câmera flutuante"), tint = Color.White)
                }
                IconButton(onClick = onSettings) {
                    Icon(Icons.Rounded.Settings, contentDescription = t("Configurações da câmera"), tint = Color.White)
                }
            }
        }

        // Vídeo
        Box(
            modifier = (if (landscape) Modifier.fillMaxSize() else Modifier.fillMaxWidth().aspectRatio(portraitAspect))
                .background(Color.Black)
        ) {
            val cloudView = (current as? com.odorizzi.olhovivo.p2p.CloudStream)?.player?.view
            if (cloudView != null) AndroidView(
                modifier = Modifier.fillMaxSize(),
                factory = { cloudView }
            ) else AndroidView(
                modifier = Modifier.fillMaxSize(),
                factory = { ctx ->
                    LensGlView(ctx).also { v ->
                        v.onSurfaceReady = { slot: Int, surface: VideoSurface ->
                            if (slot == currentSlot) current.setSurface(surface)
                            else pending?.setSurface(surface)
                        }
                        glView = v
                    }
                }
            )

            if (current.status != LiveStatus.LIVE) {
                if (thumb != null) {
                    Image(
                        bitmap = thumb.asImageBitmap(),
                        contentDescription = null,
                        contentScale = ContentScale.Fit,
                        modifier = Modifier.fillMaxSize()
                    )
                    CircularProgressIndicator(
                        color = Color.White,
                        strokeWidth = 3.dp,
                        modifier = Modifier.align(Alignment.Center).size(36.dp)
                    )
                } else {
                    VideoOverlay(current)
                }
            }

            // Toques: um mostra/esconde os botões (deitado); dois escolhem a lente.
            Box(
                Modifier
                    .fillMaxSize()
                    .pointerInput(Unit) {
                        detectTapGestures(
                            onTap = {
                                if (isLandscape) controlsVisible = !controlsVisible
                                touch()
                            },
                            onDoubleTap = { pos ->
                                val li = lensAt(pos, size.width.toFloat(), size.height.toFloat())
                                activeLens = li
                                if (zooms[li] > 1.01f) {
                                    zooms[li] = 1f
                                    pansX[li] = 0f
                                    pansY[li] = 0f
                                } else if (isDual) {
                                    lens = if (lens != LensView.BOTH) LensView.BOTH else {
                                        val first = if (size.width > size.height) pos.x < size.width / 2f
                                        else pos.y < size.height / 2f
                                        if (first) LensView.TOP else LensView.BOTTOM
                                    }
                                }
                                touch()
                            }
                        )
                    }
                    .pointerInput(Unit) {
                        // Pinça para aproximar; arrastar para andar pela imagem ampliada.
                        // Cada lente tem o seu zoom: só a lente onde os dedos estão aproxima.
                        detectTransformGestures { centroid, move, scale, _ ->
                            val li = lensAt(centroid, size.width.toFloat(), size.height.toFloat())
                            activeLens = li
                            val z = (zooms[li] * scale).coerceIn(1f, 8f)
                            zooms[li] = z
                            if (z > 1.01f) {
                                pansX[li] = (pansX[li] - 2f * move.x / (size.width * (z - 1f))).coerceIn(-1f, 1f)
                                pansY[li] = (pansY[li] - 2f * move.y / (size.height * (z - 1f))).coerceIn(-1f, 1f)
                            } else {
                                pansX[li] = 0f
                                pansY[li] = 0f
                            }
                            touch()
                        }
                    }
            )
            val shownZoom = maxOf(zooms[0], zooms[1])
            if (shownZoom > 1.01f) {
                VideoPill(
                    String.format("%.1fx", shownZoom),
                    Modifier.align(Alignment.BottomEnd).padding(8.dp)
                )
            }

            // Selos sobre o vídeo
            Row(
                Modifier
                    .align(Alignment.TopStart)
                    .then(if (landscape) Modifier.safeDrawingPadding().padding(top = 56.dp) else Modifier)
                    .padding(8.dp),
                horizontalArrangement = Arrangement.spacedBy(6.dp)
            ) {
                if (current.status == LiveStatus.LIVE) VideoPill("AO VIVO", dot = LiveRed)
                if (recording) {
                    val secs = ((now - recordStart) / 1000).coerceAtLeast(0)
                    VideoPill(String.format("REC %02d:%02d", secs / 60, secs % 60), dot = LiveRed)
                }
                if (talking) VideoPill("Falando…", dot = Color(0xFF22C55E))
            }
            if (!landscape && (current.resolution.isNotBlank() || netLabel.isNotBlank())) {
                Row(
                    Modifier.align(Alignment.TopEnd).padding(8.dp),
                    horizontalArrangement = Arrangement.spacedBy(6.dp)
                ) {
                    if (netLabel.isNotBlank()) VideoPill(netLabel)
                    if (current.resolution.isNotBlank()) VideoPill(current.resolution)
                }
            }
            if (!landscape && dual && lens == LensView.BOTH && current.status == LiveStatus.LIVE) {
                Box(
                    Modifier
                        .align(Alignment.Center)
                        .fillMaxWidth()
                        .height(1.dp)
                        .background(Color.White.copy(alpha = 0.2f))
                )
            }

            if (landscape && controlsVisible) {
                LandscapeOverlay(
                    camera = camera,
                    qualityLabel = currentLabel,
                    switching = pending != null,
                    muted = muted,
                    recording = recording,
                    talking = talking,
                    onBack = { landscape = false },
                    onMute = { muted = !muted; touch() },
                    onPhoto = { takePhoto(); touch() },
                    onRecord = { toggleRecord(); touch() },
                    onTalk = { toggleTalk(); touch() },
                    onQuality = {
                        if (options.size > 1 && pending == null) switchQuality((currentIndex + 1) % options.size)
                        touch()
                    },
                    hasPtz = camera.hasPtz || features.netip,
                    ptzOpen = ptzOpen,
                    onPtz = { ptzOpen = !ptzOpen; touch() },
                    onExit = { landscape = false }
                )
            }
            if (landscape && ptzOpen) {
                DraggablePtz(
                    ptz = ptz,
                    presets = presets,
                    onGoPreset = { goPreset(it); touch() },
                    onZoomPress = { zoomPress(it); touch() },
                    onZoomRelease = { zoomRelease() },
                    onTouch = { touch() },
                    onClose = { ptzOpen = false }
                )
            }
        }

        if (!landscape) {
            // Barra de controles
            Row(
                Modifier
                    .fillMaxWidth()
                    .background(BarColor)
                    .padding(vertical = 6.dp),
                horizontalArrangement = Arrangement.SpaceEvenly,
                verticalAlignment = Alignment.CenterVertically
            ) {
                IconButton(onClick = { toggleTalk() }) {
                    if (talkBusy) {
                        CircularProgressIndicator(color = Color.White, strokeWidth = 2.dp, modifier = Modifier.size(22.dp))
                    } else {
                        Icon(
                            if (talking) Icons.Rounded.PhoneInTalk else Icons.Rounded.Call,
                            contentDescription = if (talking) "Parar de falar" else "Falar pela câmera",
                            tint = if (talking) Color(0xFF22C55E) else Color.White
                        )
                    }
                }
                IconButton(onClick = { muted = !muted }) {
                    Icon(
                        if (muted) Icons.Rounded.VolumeOff else Icons.Rounded.VolumeUp,
                        contentDescription = if (muted) "Ligar som" else "Desligar som",
                        tint = Color.White
                    )
                }
                IconButton(onClick = { toggleRecord() }) {
                    Icon(
                        if (recording) Icons.Rounded.FiberManualRecord else Icons.Rounded.Videocam,
                        contentDescription = if (recording) "Parar gravação" else "Gravar vídeo",
                        tint = if (recording) LiveRed else Color.White
                    )
                }
                IconButton(onClick = { takePhoto() }) {
                    Icon(Icons.Rounded.PhotoCamera, contentDescription = "Tirar foto", tint = Color.White)
                }
                // Cada toque passa para a próxima qualidade (UHD → FHD → SD → UHD…)
                QualityButton(currentLabel, pending != null) {
                    if (options.size > 1 && pending == null) switchQuality((currentIndex + 1) % options.size)
                }
                IconButton(onClick = { landscape = true; controlsVisible = true; touch() }) {
                    Icon(Icons.Rounded.Fullscreen, contentDescription = "Tela cheia", tint = Color.White)
                }
            }

            // Painel de funções
            Column(
                Modifier
                    .fillMaxWidth()
                    .weight(1f)
                    .verticalScroll(rememberScrollState())
                    .navigationBarsPadding()
                    .padding(16.dp),
                verticalArrangement = Arrangement.spacedBy(16.dp)
            ) {
                if (features.loading) {
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        CircularProgressIndicator(strokeWidth = 2.dp, modifier = Modifier.size(16.dp))
                        Spacer(Modifier.width(8.dp))
                        Text(
                            "Lendo as funções da câmera…",
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                    }
                }
                if (ptzOpen) PtzPanel(
                    ptz = ptz,
                    speed = ptzSpeed,
                    onSpeed = { v -> ptzSpeed = v },
                    optical = camera.opticalZoom,
                    onOptical = { on -> App.cameras.get(camera.id)?.let { App.cameras.upsert(it.copy(opticalZoom = on)) } },
                    presets = presets,
                    onGoPreset = { goPreset(it) },
                    onManagePresets = { ptzOpen = false; presetsOpen = true },
                    onZoomPress = { zoomPress(it) },
                    onZoomRelease = { zoomRelease() },
                    onDismiss = { ptzOpen = false; zoomRelease() }
                )
                else tiles.chunked(4).forEach { row ->
                    Row(Modifier.fillMaxWidth()) {
                        row.forEach { t ->
                            TileView(t, busy = busyFeature == t.key, modifier = Modifier.weight(1f))
                        }
                        repeat(4 - row.size) { Spacer(Modifier.weight(1f)) }
                    }
                }
                if (features.error.isNotBlank()) {
                    Text(
                        features.error,
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.error
                    )
                }
            }
        }
    
    if (presetsOpen) {
        PresetsSheet(
            presets = presets,
            onSave = { savePreset() },
            onGo = { goPreset(it) },
            onDelete = { deletePreset(it) },
            onDeleteAll = { presets.forEach { deletePreset(it) } },
            onOpenPtz = { presetsOpen = false; if (landscape) ptzOpen = true else ptzOpen = true },
            onDismiss = { presetsOpen = false }
        )
    }
}
}

@Composable
private fun QualityButton(label: String, switching: Boolean, onClick: () -> Unit) {
    Box(
        Modifier
            .size(width = 56.dp, height = 40.dp)
            .clickable(onClick = onClick),
        contentAlignment = Alignment.Center
    ) {
        if (switching) {
            CircularProgressIndicator(color = Color.White, strokeWidth = 2.dp, modifier = Modifier.size(20.dp))
        } else {
            Text(
                label,
                color = Color.White,
                style = MaterialTheme.typography.labelLarge,
                modifier = Modifier
                    .border(BorderStroke(1.5.dp, Color.White), RoundedCornerShape(6.dp))
                    .padding(horizontal = 6.dp, vertical = 2.dp)
            )
        }
    }
}

@Composable
private fun TileView(tile: FeatureTile, busy: Boolean, modifier: Modifier = Modifier) {
    Column(
        modifier = modifier
            .clip(RoundedCornerShape(16.dp))
            .clickable(enabled = !busy, onClick = tile.onClick)
            .padding(vertical = 6.dp),
        horizontalAlignment = Alignment.CenterHorizontally
    ) {
        Surface(
            shape = RoundedCornerShape(20.dp),
            color = if (tile.active) MaterialTheme.colorScheme.primaryContainer else MaterialTheme.colorScheme.surfaceContainerHigh,
            modifier = Modifier.size(64.dp)
        ) {
            Box(contentAlignment = Alignment.Center) {
                if (busy) {
                    CircularProgressIndicator(strokeWidth = 2.dp, modifier = Modifier.size(24.dp))
                } else {
                    Icon(
                        tile.icon,
                        contentDescription = null,
                        tint = if (tile.active) MaterialTheme.colorScheme.onPrimaryContainer else MaterialTheme.colorScheme.primary,
                        modifier = Modifier.size(30.dp)
                    )
                }
            }
        }
        Spacer(Modifier.height(6.dp))
        Text(tile.label, style = MaterialTheme.typography.labelLarge, textAlign = TextAlign.Center, maxLines = 1, overflow = TextOverflow.Ellipsis)
        if (tile.value.isNotBlank()) {
            Text(
                tile.value,
                style = MaterialTheme.typography.labelSmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                textAlign = TextAlign.Center,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis
            )
        }
    }
}

@Composable
private fun LandscapeOverlay(
    camera: Camera,
    qualityLabel: String,
    switching: Boolean,
    muted: Boolean,
    recording: Boolean,
    talking: Boolean,
    onBack: () -> Unit,
    onMute: () -> Unit,
    onPhoto: () -> Unit,
    onRecord: () -> Unit,
    onTalk: () -> Unit,
    onQuality: () -> Unit,
    hasPtz: Boolean,
    ptzOpen: Boolean,
    onPtz: () -> Unit,
    onExit: () -> Unit
) {
    Box(Modifier.fillMaxSize().safeDrawingPadding()) {
        Row(
            Modifier
                .align(Alignment.TopStart)
                .fillMaxWidth()
                .background(Color.Black.copy(alpha = 0.35f))
                .padding(horizontal = 8.dp, vertical = 2.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            IconButton(onClick = onBack) {
                Icon(Icons.AutoMirrored.Rounded.ArrowBack, contentDescription = "Voltar", tint = Color.White)
            }
            Text(
                camera.name,
                color = Color.White,
                style = MaterialTheme.typography.titleMedium,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
                modifier = Modifier.weight(1f)
            )
        }
        Row(
            Modifier
                .align(Alignment.BottomCenter)
                .padding(12.dp)
                .background(Color.Black.copy(alpha = 0.45f), CircleShape)
                .padding(horizontal = 8.dp),
            horizontalArrangement = Arrangement.spacedBy(4.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            IconButton(onClick = onTalk) {
                Icon(
                    if (talking) Icons.Rounded.PhoneInTalk else Icons.Rounded.Call,
                    contentDescription = "Falar",
                    tint = if (talking) Color(0xFF22C55E) else Color.White
                )
            }
            IconButton(onClick = onMute) {
                Icon(if (muted) Icons.Rounded.VolumeOff else Icons.Rounded.VolumeUp, contentDescription = "Som", tint = Color.White)
            }
            IconButton(onClick = onRecord) {
                Icon(
                    if (recording) Icons.Rounded.FiberManualRecord else Icons.Rounded.Videocam,
                    contentDescription = "Gravar",
                    tint = if (recording) LiveRed else Color.White
                )
            }
            IconButton(onClick = onPhoto) {
                Icon(Icons.Rounded.PhotoCamera, contentDescription = "Foto", tint = Color.White)
            }
            QualityButton(qualityLabel, switching, onQuality)
            if (hasPtz) {
                IconButton(onClick = onPtz) {
                    Icon(Icons.Rounded.OpenWith, contentDescription = t("Controle PTZ"),
                        tint = if (ptzOpen) Color(0xFF8AB4FF) else Color.White)
                }
            }
            IconButton(onClick = onExit) {
                Icon(Icons.Rounded.FullscreenExit, contentDescription = "Sair da tela cheia", tint = Color.White)
            }
        }
    }
}

/**
 * Direcional de PTZ: segure para mover, solte para parar. [center] é o miolo
 * (na tela cheia, segurar nele e arrastar muda o controle de lugar).
 */
@Composable
internal fun PtzPad(
    ptz: PtzController,
    small: Boolean,
    onTouch: () -> Unit,
    onZoomPress: (Int) -> Unit,
    onZoomRelease: () -> Unit,
    center: Modifier = Modifier
) {
    val pad = if (small) 150.dp else 190.dp
    val bg = if (small) Color.Black.copy(alpha = 0.45f) else MaterialTheme.colorScheme.surfaceContainerHigh
    val fg = if (small) Color.White else MaterialTheme.colorScheme.onSurface
    Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(16.dp)) {
        Box(
            Modifier
                .size(pad)
                .clip(CircleShape)
                .background(bg)
        ) {
            HoldButton(Icons.Rounded.KeyboardArrowUp, t("Cima"), fg, Modifier.align(Alignment.TopCenter), { onTouch(); ptz.up() }, { ptz.stop() })
            HoldButton(Icons.Rounded.KeyboardArrowDown, t("Baixo"), fg, Modifier.align(Alignment.BottomCenter), { onTouch(); ptz.down() }, { ptz.stop() })
            HoldButton(Icons.Rounded.KeyboardArrowLeft, t("Esquerda"), fg, Modifier.align(Alignment.CenterStart), { onTouch(); ptz.left() }, { ptz.stop() })
            HoldButton(Icons.Rounded.KeyboardArrowRight, t("Direita"), fg, Modifier.align(Alignment.CenterEnd), { onTouch(); ptz.right() }, { ptz.stop() })
            Box(
                Modifier
                    .align(Alignment.Center)
                    .size(pad / 3)
                    .clip(CircleShape)
                    .background(if (small) Color.White.copy(alpha = 0.15f) else MaterialTheme.colorScheme.surfaceContainerHighest)
                    .then(center),
                contentAlignment = Alignment.Center
            ) {
                if (small) Icon(Icons.Rounded.DragIndicator, contentDescription = t("Arrastar"), tint = Color.White.copy(alpha = 0.7f))
            }
        }
        Column(
            Modifier
                .clip(RoundedCornerShape(28.dp))
                .background(bg),
            horizontalAlignment = Alignment.CenterHorizontally
        ) {
            HoldButton(Icons.Rounded.ZoomIn, t("Aproximar"), fg, Modifier, { onTouch(); onZoomPress(1) }, { onZoomRelease() })
            HoldButton(Icons.Rounded.ZoomOut, t("Afastar"), fg, Modifier, { onTouch(); onZoomPress(-1) }, { onZoomRelease() })
        }
    }
}

/** Controle PTZ na tela cheia: segure no meio e arraste para mudar de lugar (fica salvo). */
@Composable
private fun DraggablePtz(
    ptz: PtzController,
    presets: List<Int>,
    onGoPreset: (Int) -> Unit,
    onZoomPress: (Int) -> Unit,
    onZoomRelease: () -> Unit,
    onTouch: () -> Unit,
    onClose: () -> Unit
) {
    val context = LocalContext.current
    val prefs = remember { context.getSharedPreferences("ptz_overlay", android.content.Context.MODE_PRIVATE) }
    var offsetX by remember { mutableFloatStateOf(prefs.getFloat("x", Float.NaN)) }
    var offsetY by remember { mutableFloatStateOf(prefs.getFloat("y", Float.NaN)) }
    androidx.compose.foundation.layout.BoxWithConstraints(Modifier.fillMaxSize().safeDrawingPadding()) {
        val density = androidx.compose.ui.platform.LocalDensity.current
        val maxW = with(density) { maxWidth.toPx() }
        val maxH = with(density) { maxHeight.toPx() }
        val boxW = with(density) { 240.dp.toPx() }
        val boxH = with(density) { 210.dp.toPx() }
        if (offsetX.isNaN()) offsetX = maxW - boxW - with(density) { 16.dp.toPx() }
        if (offsetY.isNaN()) offsetY = (maxH - boxH) / 2f
        val x = offsetX.coerceIn(0f, (maxW - boxW).coerceAtLeast(0f))
        val y = offsetY.coerceIn(0f, (maxH - boxH).coerceAtLeast(0f))
        Column(
            Modifier.offset { androidx.compose.ui.unit.IntOffset(x.toInt(), y.toInt()) },
            horizontalAlignment = Alignment.CenterHorizontally
        ) {
            PtzPad(
                ptz, small = true, onTouch = onTouch,
                onZoomPress = onZoomPress, onZoomRelease = onZoomRelease,
                center = Modifier.pointerInput(Unit) {
                    detectDragGesturesAfterLongPress(
                        onDragEnd = { prefs.edit().putFloat("x", offsetX).putFloat("y", offsetY).apply() }
                    ) { change, drag ->
                        change.consume()
                        offsetX = (offsetX + drag.x).coerceIn(0f, (maxW - boxW).coerceAtLeast(0f))
                        offsetY = (offsetY + drag.y).coerceIn(0f, (maxH - boxH).coerceAtLeast(0f))
                        onTouch()
                    }
                }
            )
            if (presets.isNotEmpty()) {
                Spacer(Modifier.height(6.dp))
                Row(
                    Modifier
                        .clip(CircleShape)
                        .background(Color.Black.copy(alpha = 0.45f))
                        .horizontalScroll(rememberScrollState())
                        .padding(horizontal = 6.dp, vertical = 4.dp),
                    horizontalArrangement = Arrangement.spacedBy(4.dp)
                ) {
                    presets.forEach { n ->
                        Box(
                            Modifier
                                .size(34.dp)
                                .clip(CircleShape)
                                .background(Color.White.copy(alpha = 0.18f))
                                .clickable { onGoPreset(n) },
                            contentAlignment = Alignment.Center
                        ) { Text("$n", color = Color.White, style = MaterialTheme.typography.labelLarge) }
                    }
                }
            }
        }
    }
}

/** Menu do PTZ: direcional, zoom, velocidade e as posições salvas. */
@OptIn(ExperimentalMaterial3Api::class, ExperimentalLayoutApi::class)
@Composable
private fun PtzPanel(
    ptz: PtzController,
    speed: Int,
    onSpeed: (Int) -> Unit,
    optical: Boolean,
    onOptical: (Boolean) -> Unit,
    presets: List<Int>,
    onGoPreset: (Int) -> Unit,
    onManagePresets: () -> Unit,
    onZoomPress: (Int) -> Unit,
    onZoomRelease: () -> Unit,
    onDismiss: () -> Unit
) {
    // Fica embaixo do vídeo (no lugar dos blocos de função): a câmera continua visível.
    run {
        Column(
            Modifier.fillMaxWidth(),
            horizontalAlignment = Alignment.CenterHorizontally,
            verticalArrangement = Arrangement.spacedBy(12.dp)
        ) {
            Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
                Text(t("Controle PTZ"), style = MaterialTheme.typography.titleMedium, modifier = Modifier.weight(1f))
                TextButton(onClick = onDismiss) { Text(t("Fechar")) }
            }
            PtzPad(ptz, small = false, onTouch = { }, onZoomPress = onZoomPress, onZoomRelease = onZoomRelease)
            Column(Modifier.fillMaxWidth()) {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Icon(Icons.Rounded.Speed, contentDescription = null, tint = MaterialTheme.colorScheme.primary)
                    Spacer(Modifier.width(8.dp))
                    Text(t("Velocidade"), style = MaterialTheme.typography.titleSmall, modifier = Modifier.weight(1f))
                    Text("$speed / 8", style = MaterialTheme.typography.labelLarge, color = MaterialTheme.colorScheme.onSurfaceVariant)
                }
                Slider(
                    value = speed.toFloat(),
                    onValueChange = { onSpeed(it.toInt().coerceIn(1, 8)) },
                    valueRange = 1f..8f,
                    steps = 6
                )
                Row {
                    Text(t("Devagar"), style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.onSurfaceVariant, modifier = Modifier.weight(1f))
                    Text(t("Rápido"), style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                }
            }
            Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
                Column(Modifier.weight(1f)) {
                    Text(t("Zoom óptico da câmera"), style = MaterialTheme.typography.titleSmall)
                    Text(
                        if (optical) t("Os botões + e − movem a lente da câmera")
                        else t("Os botões + e − aproximam a imagem (zoom digital)"),
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                }
                Switch(checked = optical, onCheckedChange = onOptical)
            }
            HorizontalDivider()
            Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
                Text(t("Posições salvas"), style = MaterialTheme.typography.titleSmall, modifier = Modifier.weight(1f))
                TextButton(onClick = onManagePresets) { Text(t("Gerenciar")) }
            }
            if (presets.isEmpty()) {
                Text(
                    t("Nenhuma posição ainda. Toque em Gerenciar para salvar a posição atual."),
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
            } else {
                FlowRow(
                    Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                    verticalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    presets.forEach { n ->
                        FilledTonalButton(onClick = { onGoPreset(n) }, modifier = Modifier.size(56.dp), contentPadding = PaddingValues(0.dp)) {
                            Text("$n", style = MaterialTheme.typography.titleMedium)
                        }
                    }
                }
            }
        }
    }
}

/** Menu de posições: salvar a posição atual (ilimitadas), ir até uma e excluir. */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
internal fun PresetsSheet(
    presets: List<Int>,
    onSave: () -> Unit,
    onGo: (Int) -> Unit,
    onDelete: (Int) -> Unit,
    onDeleteAll: () -> Unit,
    onOpenPtz: () -> Unit,
    onDismiss: () -> Unit
) {
    var confirmAll by remember { mutableStateOf(false) }
    ModalBottomSheet(onDismissRequest = onDismiss, scrimColor = Color.Black.copy(alpha = 0.1f)) {
        Column(
            Modifier
                .fillMaxWidth()
                .navigationBarsPadding()
                .padding(horizontal = 20.dp)
                .padding(bottom = 16.dp),
            verticalArrangement = Arrangement.spacedBy(10.dp)
        ) {
            Text(t("Posições do PTZ"), style = MaterialTheme.typography.titleLarge)
            Text(
                t("Mova a câmera até onde quiser e toque em Salvar posição. Cada posição ganha um número; toque no número para a câmera voltar lá."),
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant
            )
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                Button(onClick = onSave, modifier = Modifier.weight(1f)) {
                    Icon(Icons.Rounded.Add, contentDescription = null)
                    Spacer(Modifier.width(6.dp))
                    Text(t("Salvar posição"))
                }
                FilledTonalButton(onClick = onOpenPtz) {
                    Icon(Icons.Rounded.OpenWith, contentDescription = null)
                    Spacer(Modifier.width(6.dp))
                    Text(t("Mover"))
                }
            }
            androidx.compose.foundation.lazy.LazyColumn(
                Modifier.fillMaxWidth().heightIn(max = 320.dp),
                verticalArrangement = Arrangement.spacedBy(6.dp)
            ) {
                items(presets.size) { i ->
                    val n = presets[i]
                    Row(
                        Modifier
                            .fillMaxWidth()
                            .clip(RoundedCornerShape(16.dp))
                            .background(MaterialTheme.colorScheme.surfaceContainerHigh)
                            .clickable { onGo(n) }
                            .padding(start = 12.dp),
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Box(
                            Modifier.size(36.dp).clip(CircleShape).background(MaterialTheme.colorScheme.primaryContainer),
                            contentAlignment = Alignment.Center
                        ) { Text("$n", color = MaterialTheme.colorScheme.onPrimaryContainer, style = MaterialTheme.typography.titleMedium) }
                        Text(t("Posição %d", n), modifier = Modifier.weight(1f).padding(start = 12.dp))
                        IconButton(onClick = { onDelete(n) }) {
                            Icon(Icons.Rounded.Delete, contentDescription = t("Excluir"), tint = MaterialTheme.colorScheme.error)
                        }
                    }
                }
            }
            if (presets.isNotEmpty()) {
                TextButton(onClick = { confirmAll = true }) {
                    Text(t("Excluir todas"), color = MaterialTheme.colorScheme.error)
                }
            }
        }
    }
    if (confirmAll) {
        AlertDialog(
            onDismissRequest = { confirmAll = false },
            title = { Text(t("Excluir todas as posições?")) },
            confirmButton = {
                TextButton(onClick = { confirmAll = false; onDeleteAll() }) { Text(t("Excluir"), color = MaterialTheme.colorScheme.error) }
            },
            dismissButton = { TextButton(onClick = { confirmAll = false }) { Text(t("Cancelar")) } }
        )
    }
}

@Composable
private fun HoldButton(
    icon: ImageVector,
    label: String,
    tint: Color,
    modifier: Modifier,
    onPress: () -> Unit,
    onRelease: () -> Unit
) {
    val press by rememberUpdatedState(onPress)
    val release by rememberUpdatedState(onRelease)
    val haptic = LocalHapticFeedback.current
    var pressed by remember { mutableStateOf(false) }
    // Afunda e acende ao apertar, com vibração curta: dá para sentir o toque.
    val scale by animateFloatAsState(if (pressed) 0.8f else 1f, label = "ptz-scale")
    val glow by animateFloatAsState(if (pressed) 0.3f else 0f, label = "ptz-glow")
    Box(
        modifier = modifier
            .size(56.dp)
            .graphicsLayer {
                scaleX = scale
                scaleY = scale
            }
            .clip(CircleShape)
            .background(tint.copy(alpha = glow))
            .pointerInput(Unit) {
                detectTapGestures(onPress = {
                    pressed = true
                    haptic.performHapticFeedback(HapticFeedbackType.LongPress)
                    press()
                    tryAwaitRelease()
                    pressed = false
                    release()
                })
            },
        contentAlignment = Alignment.Center
    ) {
        Icon(icon, contentDescription = label, tint = tint, modifier = Modifier.size(36.dp))
    }
}

private data class QualityOption(val label: String, val rtsp: String, val netip: String?)

/** Fecha as conexões nativas quando o app sai da tela da câmera. */
fun releaseCameraConnections(cameraId: String) {
    App.scope.launch { NetipPool.release(cameraId) }
}
