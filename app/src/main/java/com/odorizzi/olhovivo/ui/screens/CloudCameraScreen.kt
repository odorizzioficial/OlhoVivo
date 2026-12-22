package com.odorizzi.olhovivo.ui.screens

import android.content.pm.ActivityInfo
import android.graphics.BitmapFactory
import android.widget.Toast
import androidx.activity.compose.BackHandler
import androidx.compose.foundation.background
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
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.ArrowBack
import androidx.compose.material.icons.rounded.CameraAlt
import androidx.compose.material.icons.rounded.Fullscreen
import androidx.compose.material.icons.rounded.FullscreenExit
import androidx.compose.material.icons.rounded.Refresh
import androidx.compose.material.icons.rounded.Settings
import androidx.compose.material.icons.rounded.Videocam
import androidx.compose.material.icons.rounded.VolumeOff
import androidx.compose.material.icons.rounded.VolumeUp
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalView
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.compose.ui.viewinterop.AndroidView
import androidx.core.view.WindowCompat
import androidx.core.view.WindowInsetsCompat
import androidx.core.view.WindowInsetsControllerCompat
import com.odorizzi.olhovivo.App
import com.odorizzi.olhovivo.auth.findActivity
import com.odorizzi.olhovivo.data.Camera
import com.odorizzi.olhovivo.netip.PtzController
import com.odorizzi.olhovivo.p2p.CloudPlayer
import com.odorizzi.olhovivo.ui.components.VideoPill
import com.odorizzi.olhovivo.ui.theme.LiveRed
import com.odorizzi.olhovivo.util.Snapshot
import com.odorizzi.olhovivo.util.t
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

/** O vídeo da nuvem P2P numa view do Compose. */
@Composable
fun CloudVideo(player: CloudPlayer, modifier: Modifier = Modifier, compact: Boolean = false) {
    Box(modifier.background(Color.Black)) {
        AndroidView(factory = { player.view }, modifier = Modifier.fillMaxSize())
        when (player.status) {
            CloudPlayer.Status.LIVE -> VideoPill(t("Nuvem"), Modifier.align(Alignment.TopStart).padding(8.dp), dot = LiveRed)
            CloudPlayer.Status.CONNECTING -> Column(Modifier.align(Alignment.Center), horizontalAlignment = Alignment.CenterHorizontally) {
                CircularProgressIndicator(color = Color.White)
                if (!compact) {
                    Spacer(Modifier.height(8.dp))
                    Text(t("Conectando pela nuvem…"), color = Color.White, style = MaterialTheme.typography.bodySmall)
                }
            }
            CloudPlayer.Status.FAILED -> Column(
                Modifier.align(Alignment.Center).padding(16.dp),
                horizontalAlignment = Alignment.CenterHorizontally
            ) {
                Text(
                    if (compact) t("Sem sinal") else player.error,
                    color = Color.White,
                    textAlign = TextAlign.Center,
                    style = MaterialTheme.typography.bodySmall
                )
                if (!compact) TextButton(onClick = { player.retry() }) { Text(t("Tentar de novo"), color = Color.White) }
            }
        }
    }
}

/** Cria, inicia e libera um [CloudPlayer] junto com a tela. */
@Composable
fun rememberCloudPlayer(target: Camera, hq: Boolean, muted: Boolean): CloudPlayer {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    val player = remember(target.id) { CloudPlayer(context.applicationContext, target, scope, hq, muted) }
    DisposableEffect(player) {
        player.start()
        onDispose { player.release() }
    }
    return player
}

/**
 * Tela da câmera quando ela está sendo vista pela nuvem P2P (fora de casa,
 * sem endereço externo). Vídeo, som, foto, gravação, qualidade, tela cheia,
 * PTZ e posições salvas.
 */
@Composable
fun CloudCameraContent(
    camera: Camera,
    target: Camera,
    onClose: () -> Unit,
    onSettings: () -> Unit,
    startFullscreen: Boolean
) {
    val context = LocalContext.current
    val activity = context.findActivity()
    val view = LocalView.current
    val scope = rememberCoroutineScope()
    val settings = remember { App.settings.value }
    fun toast(text: String) = Toast.makeText(context, text, Toast.LENGTH_SHORT).show()

    // Fora de casa começa no SD (mais leve nos dados móveis).
    val player = rememberCloudPlayer(target, hq = false, muted = settings.startMuted)
    var landscape by remember { mutableStateOf(startFullscreen) }
    var recording by remember { mutableStateOf(false) }
    var recordStart by remember { mutableStateOf(0L) }
    var now by remember { mutableStateOf(0L) }
    var presetsOpen by remember { mutableStateOf(false) }

    val ptz = remember(target.id) { PtzController(target, scope) }
    var ptzSpeed by remember { mutableIntStateOf(camera.ptzSpeed.coerceIn(1, 8)) }
    LaunchedEffect(ptzSpeed) { ptz.speed = ptzSpeed }
    val presets = camera.presets

    LaunchedEffect(recording) {
        while (recording) {
            now = System.currentTimeMillis()
            delay(500)
        }
    }

    DisposableEffect(landscape) {
        activity?.requestedOrientation =
            if (landscape) ActivityInfo.SCREEN_ORIENTATION_SENSOR_LANDSCAPE else ActivityInfo.SCREEN_ORIENTATION_PORTRAIT
        val controller = activity?.window?.let { WindowCompat.getInsetsController(it, view) }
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
    BackHandler { if (landscape) landscape = false else onClose() }

    fun snapshot() {
        scope.launch {
            val file = withContext(Dispatchers.IO) { player.capture() }
            val bmp = file?.let { withContext(Dispatchers.IO) { BitmapFactory.decodeFile(it.absolutePath) } }
            val ok = bmp != null && Snapshot.save(context, bmp, camera.name)
            file?.delete()
            toast(if (ok) t("Foto salva em Mídia") else t("Não deu para tirar a foto"))
        }
    }

    fun toggleRecord() {
        if (!recording) {
            if (player.startRecord()) {
                recording = true
                recordStart = System.currentTimeMillis()
            } else toast(t("Não deu para gravar"))
        } else {
            recording = false
            scope.launch {
                val file = withContext(Dispatchers.IO) { player.stopRecord() }
                val ok = file != null && Snapshot.saveVideo(context, file, camera.name)
                file?.delete()
                toast(if (ok) t("Vídeo salvo em Mídia") else t("Nada foi gravado"))
            }
        }
    }
    DisposableEffect(Unit) { onDispose { if (recording) runCatching { player.stopRecord() } } }

    val buttons: @Composable () -> Unit = {
        Row(
            Modifier.fillMaxWidth().padding(vertical = 6.dp),
            horizontalArrangement = Arrangement.SpaceEvenly,
            verticalAlignment = Alignment.CenterVertically
        ) {
            IconButton(onClick = { player.setMuted(!player.muted) }) {
                Icon(if (player.muted) Icons.Rounded.VolumeOff else Icons.Rounded.VolumeUp, t("Som"), tint = Color.White)
            }
            IconButton(onClick = { toggleRecord() }) {
                Icon(Icons.Rounded.Videocam, t("Gravar"), tint = if (recording) LiveRed else Color.White)
            }
            IconButton(onClick = { snapshot() }) { Icon(Icons.Rounded.CameraAlt, t("Foto"), tint = Color.White) }
            TextButton(onClick = { player.setQuality(!player.hq) }) {
                Text(if (player.hq) "HD" else "SD", color = Color.White)
            }
            IconButton(onClick = { landscape = !landscape }) {
                Icon(if (landscape) Icons.Rounded.FullscreenExit else Icons.Rounded.Fullscreen, t("Tela cheia"), tint = Color.White)
            }
        }
    }

    if (landscape) {
        Box(Modifier.fillMaxSize().background(Color.Black)) {
            CloudVideo(player, Modifier.fillMaxSize())
            if (recording) VideoPill(formatElapsed(now - recordStart), Modifier.align(Alignment.TopCenter).padding(8.dp), dot = LiveRed)
            if (camera.hasPtz || camera.brand.name in setOf("ICSEE", "XMEYE")) {
                Box(Modifier.align(Alignment.BottomStart).padding(16.dp)) {
                    PtzPad(ptz, small = true, onTouch = {}, onZoomPress = { if (it > 0) ptz.zoomIn() else ptz.zoomOut() }, onZoomRelease = { ptz.stop() })
                }
            }
            Box(Modifier.align(Alignment.BottomEnd).padding(8.dp).background(Color.Black.copy(alpha = 0.4f))) {
                Row { buttons() }
            }
        }
        return
    }

    Column(Modifier.fillMaxSize().background(Color(0xFF16171D)).statusBarsPadding().navigationBarsPadding()) {
        Row(Modifier.fillMaxWidth().padding(horizontal = 4.dp), verticalAlignment = Alignment.CenterVertically) {
            IconButton(onClick = onClose) { Icon(Icons.AutoMirrored.Rounded.ArrowBack, t("Voltar"), tint = Color.White) }
            Column(Modifier.weight(1f)) {
                Text(camera.name, color = Color.White, style = MaterialTheme.typography.titleMedium)
                Text(t("Fora de casa • pela nuvem"), color = Color.White.copy(alpha = 0.6f), style = MaterialTheme.typography.bodySmall)
            }
            IconButton(onClick = { player.retry() }) { Icon(Icons.Rounded.Refresh, t("Reconectar"), tint = Color.White) }
            IconButton(onClick = onSettings) { Icon(Icons.Rounded.Settings, t("Configurações"), tint = Color.White) }
        }
        Box(Modifier.fillMaxWidth().aspectRatio(if (camera.lenses == 2) 8f / 9f else 16f / 9f)) {
            CloudVideo(player, Modifier.fillMaxSize())
            if (recording) VideoPill(formatElapsed(now - recordStart), Modifier.align(Alignment.TopCenter).padding(8.dp), dot = LiveRed)
        }
        buttons()
        Column(
            Modifier.weight(1f).fillMaxWidth().verticalScroll(rememberScrollState()).padding(16.dp),
            horizontalAlignment = Alignment.CenterHorizontally
        ) {
            PtzPad(ptz, small = false, onTouch = {}, onZoomPress = { if (it > 0) ptz.zoomIn() else ptz.zoomOut() }, onZoomRelease = { ptz.stop() })
            Spacer(Modifier.height(12.dp))
            OutlinedButton(onClick = { presetsOpen = true }) {
                Text(if (presets.isEmpty()) t("Posições") else t("Posições") + " (${presets.size})")
            }
            Spacer(Modifier.height(12.dp))
            Text(
                t("Fora de casa o vídeo vem pela nuvem P2P da câmera, sem abrir portas. As funções de configuração ficam disponíveis na rede de casa."),
                color = Color.White.copy(alpha = 0.6f),
                style = MaterialTheme.typography.bodySmall,
                textAlign = TextAlign.Center
            )
        }
    }

    if (presetsOpen) {
        PresetsSheet(
            presets = presets,
            onSave = {
                val n = (presets.maxOrNull() ?: 0) + 1
                ptz.savePreset(n)
                App.cameras.get(camera.id)?.let { App.cameras.upsert(it.copy(presets = it.presets + n)) }
                toast(t("Posição %d salva", n))
            },
            onGo = { n -> ptz.gotoPreset(n); toast(t("Indo para a posição %d", n)) },
            onDelete = { n ->
                ptz.clearPreset(n)
                App.cameras.get(camera.id)?.let { App.cameras.upsert(it.copy(presets = it.presets - n)) }
            },
            onDeleteAll = {
                presets.forEach { ptz.clearPreset(it) }
                App.cameras.get(camera.id)?.let { App.cameras.upsert(it.copy(presets = emptyList())) }
            },
            onOpenPtz = { presetsOpen = false },
            onDismiss = { presetsOpen = false }
        )
    }
}

private fun formatElapsed(ms: Long): String {
    val s = (ms / 1000).coerceAtLeast(0)
    return "%02d:%02d".format(s / 60, s % 60)
}
