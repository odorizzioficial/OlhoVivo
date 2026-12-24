package com.odorizzi.olhovivo.ui.screens

import android.Manifest
import android.content.Intent
import android.content.pm.PackageManager
import android.graphics.Bitmap
import android.graphics.RectF
import android.os.Build
import android.provider.Settings
import android.widget.Toast
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Download
import androidx.compose.material.icons.rounded.Close
import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.gestures.awaitFirstDown
import androidx.compose.foundation.layout.size
import androidx.compose.runtime.DisposableEffect
import androidx.compose.material.icons.rounded.KeyboardArrowDown
import androidx.compose.material.icons.rounded.KeyboardArrowUp
import androidx.compose.material3.Button
import androidx.compose.material3.FilterChip
import androidx.compose.material3.Icon
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.RadioButton
import androidx.compose.material3.Slider
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.unit.dp
import androidx.core.content.ContextCompat
import com.odorizzi.olhovivo.App
import com.odorizzi.olhovivo.ai.AiCamera
import com.odorizzi.olhovivo.ai.AiCloud
import com.odorizzi.olhovivo.ai.AiModel
import com.odorizzi.olhovivo.ai.AiStore
import com.odorizzi.olhovivo.ai.AiTarget
import com.odorizzi.olhovivo.ai.CloudVision
import com.odorizzi.olhovivo.ai.ModelStore
import com.odorizzi.olhovivo.ai.WatchService
import com.odorizzi.olhovivo.data.Camera
import com.odorizzi.olhovivo.netip.NetipPool
import com.odorizzi.olhovivo.player.ThumbCache
import com.odorizzi.olhovivo.ui.components.SwitchRow
import com.odorizzi.olhovivo.ui.components.TonalCard
import com.odorizzi.olhovivo.util.t
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

@Composable
fun aiSummary(): String {
    val ai by AiStore.state.collectAsState()
    val n = ai.cameras.values.count { it.enabled }
    return when {
        !ai.enabled -> t("Desligado")
        n == 0 -> t("Ligado, escolha as câmeras")
        n == 1 -> t("Vigiando 1 câmera")
        else -> t("Vigiando %d câmeras", n)
    }
}

@Composable
fun AiPage() {
    val context = LocalContext.current
    val ai by AiStore.state.collectAsState()
    val models by ModelStore.states.collectAsState()
    val cameras by App.cameras.cameras.collectAsState()
    val scope = rememberCoroutineScope()
    LaunchedEffect(Unit) { ModelStore.refresh(context) }

    val notifPermission = rememberLauncherForActivityResult(ActivityResultContracts.RequestPermission()) { }

    fun download(model: AiModel) {
        scope.launch {
            val ok = ModelStore.download(context, model)
            Toast.makeText(context, if (ok) t("IA instalada: %s", model.label) else t("Não deu para baixar. Veja a internet e tente de novo."), Toast.LENGTH_LONG).show()
        }
    }

    Column(
        Modifier.fillMaxSize().verticalScroll(rememberScrollState()).padding(16.dp),
        verticalArrangement = Arrangement.spacedBy(12.dp)
    ) {
        Text(
            t("A IA olha as câmeras que você marcar e avisa por voz quando aparece uma pessoa, gato, cachorro ou carro na área escolhida, ou quando alguém fica parado ali. Roda no próprio celular, sem internet e sem mandar imagens para ninguém."),
            style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant
        )

        // 1. Modelo
        TonalCard {
            Text(t("1. Instalar a IA"), style = MaterialTheme.typography.titleMedium)
            Spacer(Modifier.height(4.dp))
            Text(t("Baixa uma vez, direto do Google, e depois funciona offline."), style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
            AiModel.entries.forEach { m ->
                val st = models[m] ?: ModelStore.State.Missing
                Row(
                    Modifier.fillMaxWidth().clip(RoundedCornerShape(12.dp)).clickable { AiStore.update { it.copy(model = m) } }.padding(vertical = 6.dp),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    RadioButton(selected = ai.model == m, onClick = { AiStore.update { it.copy(model = m) } })
                    Column(Modifier.weight(1f)) {
                        Text(t(m.label), style = MaterialTheme.typography.titleSmall)
                        Text(t(m.detail), style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                        when (st) {
                            is ModelStore.State.Downloading -> {
                                Spacer(Modifier.height(4.dp))
                                LinearProgressIndicator(progress = { st.percent / 100f }, modifier = Modifier.fillMaxWidth())
                            }
                            is ModelStore.State.Failed -> Text(t("Falhou: %s", st.message), style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.error)
                            else -> {}
                        }
                    }
                    when (st) {
                        ModelStore.State.Ready -> TextButton(onClick = { ModelStore.delete(context, m) }) { Text(t("Apagar")) }
                        is ModelStore.State.Downloading -> Text("${st.percent}%", Modifier.padding(horizontal = 12.dp))
                        else -> OutlinedButton(onClick = { download(m) }) {
                            Icon(Icons.Rounded.Download, null); Spacer(Modifier.width(4.dp)); Text(t("Baixar"))
                        }
                    }
                }
            }
        }

        // 2. Ligar
        val ready = models[ai.model] == ModelStore.State.Ready
        SwitchRow(
            title = t("2. Ligar o vigia"),
            description = if (ready) t("Fica rodando em segundo plano, com um aviso fixo na barra de notificações.")
            else t("Baixe a IA escolhida acima primeiro."),
            checked = ai.enabled,
            enabled = ready || ai.enabled,
            onChange = { on ->
                if (on && Build.VERSION.SDK_INT >= 33 &&
                    ContextCompat.checkSelfPermission(context, Manifest.permission.POST_NOTIFICATIONS) != PackageManager.PERMISSION_GRANTED
                ) notifPermission.launch(Manifest.permission.POST_NOTIFICATIONS)
                AiStore.update { it.copy(enabled = on) }
                WatchService.sync(context)
            }
        )

        // 3. Câmeras
        Text(t("3. Câmeras e áreas"), style = MaterialTheme.typography.titleMedium, modifier = Modifier.padding(top = 4.dp))
        Text(t("O vigia funciona com o celular no mesmo Wi-Fi das câmeras. Ele pede uma foto por segundo, sem abrir vídeo, então não atrapalha as câmeras na tela."), style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
        val usable = cameras.filter { NetipPool.likely(it) }
        if (usable.isEmpty()) {
            Text(t("Por enquanto o vigia funciona com câmeras ICSee/Xmeye."), style = MaterialTheme.typography.bodyMedium)
        }
        usable.forEach { cam -> CameraAiCard(cam, ai.camera(cam.id)) }

        // 4. Avisos
        TonalCard {
            Text(t("4. Como avisar"), style = MaterialTheme.typography.titleMedium)
            ToggleLine(t("Falar o aviso em voz alta"), ai.voice) { v -> AiStore.update { it.copy(voice = v) } }
            if (ai.voice) {
                Text(t("Volume da voz: %d%%", ai.voiceVolume), style = MaterialTheme.typography.bodySmall)
                Slider(value = ai.voiceVolume.toFloat(), onValueChange = { v -> AiStore.update { it.copy(voiceVolume = v.toInt()) } }, valueRange = 10f..100f)
                Text(t("A voz sai no alto-falante do celular, no volume de alarme (não sai na câmera)."), style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                VoicePicker(ai.voiceName) { name -> AiStore.update { it.copy(voiceName = name) } }
                Text(t("Velocidade da fala: %d%%", ai.voiceRate), style = MaterialTheme.typography.bodySmall)
                Slider(value = ai.voiceRate.toFloat(), onValueChange = { v -> AiStore.update { it.copy(voiceRate = (v.toInt() / 5) * 5) } }, valueRange = 50f..150f)
                OutlinedButton(onClick = { com.odorizzi.olhovivo.ai.PhoneVoice.get(context).speak(t("Pessoa no portão, câmera Frente. A pessoa está parada há 20 segundos."), ai.voiceVolume / 100f) }) { Text(t("Testar a voz no celular")) }
            }
            ToggleLine(t("Contar o que a pessoa faz (andando, parada, se abaixando, segurando algo, saiu)"), ai.detailed) { v -> AiStore.update { it.copy(detailed = v) } }
            ToggleLine(t("Notificação com a foto"), ai.notify) { v -> AiStore.update { it.copy(notify = v) } }
            Spacer(Modifier.height(8.dp))
            Text(t("Certeza mínima da IA: %d%%", ai.minScore), style = MaterialTheme.typography.bodySmall)
            Slider(value = ai.minScore.toFloat(), onValueChange = { v -> AiStore.update { it.copy(minScore = v.toInt()) } }, valueRange = 30f..90f)
            Text(t("Mais baixo avisa mais (e erra mais); mais alto só avisa quando tem certeza."), style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
            Spacer(Modifier.height(8.dp))
            Text(t("Não repetir o mesmo aviso por: %d s", ai.cooldownSec), style = MaterialTheme.typography.bodySmall)
            Slider(value = ai.cooldownSec.toFloat().coerceIn(1f, 500f), onValueChange = { v -> AiStore.update { it.copy(cooldownSec = v.toInt().coerceIn(1, 500)) } }, valueRange = 1f..500f)
            Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                listOf(5, 30, 60, 120, 300, 500).forEach { v ->
                    FilterChip(selected = ai.cooldownSec == v, onClick = { AiStore.update { it.copy(cooldownSec = v) } }, label = { Text("${v}s") })
                }
            }
            Spacer(Modifier.height(4.dp))
            TextButton(onClick = {
                runCatching { context.startActivity(askBattery(context) ?: Intent(Settings.ACTION_IGNORE_BATTERY_OPTIMIZATION_SETTINGS)) }
            }) { Text(t("Não deixar o Android parar o vigia (bateria)")) }
        }

        // 5. Nuvem
        CloudCard()
        Spacer(Modifier.height(24.dp))
    }
}

@Composable
private fun ToggleLine(title: String, checked: Boolean, onChange: (Boolean) -> Unit) {
    Row(
        Modifier.fillMaxWidth().clip(RoundedCornerShape(12.dp)).clickable { onChange(!checked) }.padding(vertical = 6.dp),
        verticalAlignment = Alignment.CenterVertically
    ) {
        Text(title, Modifier.weight(1f), style = MaterialTheme.typography.bodyLarge)
        Switch(checked = checked, onCheckedChange = onChange)
    }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun CameraAiCard(camera: Camera, cfg: AiCamera) {
    var open by remember { mutableStateOf(false) }
    TonalCard {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Column(Modifier.weight(1f).clickable { open = !open }) {
                Text(camera.name, style = MaterialTheme.typography.titleMedium)
                Text(
                    if (cfg.enabled) cfg.targets.joinToString(", ") { t(it.label) } else t("Não vigiar"),
                    style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant
                )
            }
            Icon(if (open) Icons.Rounded.KeyboardArrowUp else Icons.Rounded.KeyboardArrowDown, null, Modifier.clickable { open = !open }.padding(8.dp))
            Switch(checked = cfg.enabled, onCheckedChange = { on ->
                AiStore.updateCamera(camera.id) { it.copy(enabled = on) }
                if (on) open = true
            })
        }
        if (!open) return@TonalCard
        val ctx = LocalContext.current
        Spacer(Modifier.height(4.dp))
        OutlinedButton(onClick = {
            WatchService.test(ctx, camera.id)
            Toast.makeText(ctx, t("Testando... o celular vai falar o que a IA viu"), Toast.LENGTH_LONG).show()
        }) { Text(t("Testar a IA agora nesta câmera")) }
        Spacer(Modifier.height(8.dp))
        Text(t("Arraste o dedo sobre a imagem ao vivo para marcar a área (ex.: o portão). O X apaga para refazer."), style = MaterialTheme.typography.bodySmall)
        Spacer(Modifier.height(6.dp))
        ZoneEditor(camera, cfg.zone) { z -> AiStore.updateCamera(camera.id) { it.copy(zone = z) } }
        Text(t("Sem área marcada, a IA olha a imagem toda."), style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)

        var name by remember(camera.id) { mutableStateOf(cfg.zoneName) }
        OutlinedTextField(
            value = name,
            onValueChange = { v -> name = v; AiStore.updateCamera(camera.id) { it.copy(zoneName = v.take(30)) } },
            label = { Text(t("Nome da área (falado no aviso)")) },
            placeholder = { Text(t("portão")) },
            singleLine = true,
            modifier = Modifier.fillMaxWidth()
        )
        Spacer(Modifier.height(8.dp))
        Text(t("Avisar quando aparecer:"), style = MaterialTheme.typography.bodyMedium)
        FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            AiTarget.entries.forEach { tg ->
                val on = tg in cfg.targets
                FilterChip(selected = on, onClick = {
                    AiStore.updateCamera(camera.id) { c -> c.copy(targets = if (on) c.targets - tg else c.targets + tg) }
                }, label = { Text(t(tg.label)) })
            }
        }
        Spacer(Modifier.height(8.dp))
        Text(
            if (cfg.loiterSec == 0) t("Pessoa parada na área: não avisar")
            else t("Pessoa parada na área: avisar depois de %d s", cfg.loiterSec),
            style = MaterialTheme.typography.bodyMedium
        )
        Slider(
            value = cfg.loiterSec.toFloat(),
            onValueChange = { v -> AiStore.updateCamera(camera.id) { it.copy(loiterSec = (v.toInt() / 5) * 5) } },
            valueRange = 0f..120f
        )
    }
}

/**
 * Mostra a câmera AO VIVO (só enquanto esta tela está aberta) e deixa marcar
 * a área arrastando o dedo. O X no canto apaga a marcação.
 */
@Composable
private fun ZoneEditor(camera: Camera, zone: RectF, onZone: (RectF) -> Unit) {
    val context = LocalContext.current
    var thumb by remember(camera.id) { mutableStateOf<Bitmap?>(ThumbCache.peek(camera.id)) }
    LaunchedEffect(camera.id) { if (thumb == null) thumb = ThumbCache.load(context, camera.id) }
    val scope = rememberCoroutineScope()
    // Vídeo ao vivo leve, solto ao sair desta tela.
    val stream = remember(camera.id) { com.odorizzi.olhovivo.player.NetipStream(camera, "Extra1", true, scope) }
    DisposableEffect(stream) { onDispose { stream.release() } }
    val live = stream.status == com.odorizzi.olhovivo.player.LiveStatus.LIVE
    val full = zone.width() >= 0.99f && zone.height() >= 0.99f
    var drawing by remember { mutableStateOf<RectF?>(null) }
    val shown = drawing ?: zone.takeIf { !full }
    val ratio = when {
        stream.videoWidth > 0 && stream.videoHeight > 0 -> stream.videoWidth.toFloat() / stream.videoHeight
        thumb != null -> thumb!!.width.toFloat() / thumb!!.height
        else -> 16f / 9f
    }.coerceIn(0.5f, 2.4f)
    val zoneNow by androidx.compose.runtime.rememberUpdatedState(zone)
    val onZoneNow by androidx.compose.runtime.rememberUpdatedState(onZone)

    Box(Modifier.fillMaxWidth().aspectRatio(ratio).clip(RoundedCornerShape(12.dp)).background(Color.Black)) {
        thumb?.let { if (!live) Image(it.asImageBitmap(), null, Modifier.fillMaxSize(), contentScale = ContentScale.FillBounds) }
        androidx.compose.ui.viewinterop.AndroidView(
            modifier = Modifier.fillMaxSize(),
            factory = { ctx ->
                android.view.TextureView(ctx).apply {
                    surfaceTextureListener = object : android.view.TextureView.SurfaceTextureListener {
                        var surface: android.view.Surface? = null
                        override fun onSurfaceTextureAvailable(st: android.graphics.SurfaceTexture, w: Int, h: Int) {
                            surface = android.view.Surface(st).also { stream.setSurface(it) }
                        }
                        override fun onSurfaceTextureSizeChanged(st: android.graphics.SurfaceTexture, w: Int, h: Int) {}
                        override fun onSurfaceTextureDestroyed(st: android.graphics.SurfaceTexture): Boolean {
                            stream.setSurface(null); surface?.release(); surface = null; return true
                        }
                        override fun onSurfaceTextureUpdated(st: android.graphics.SurfaceTexture) {}
                    }
                }
            }
        )
        Canvas(
            Modifier.fillMaxSize().pointerInput(camera.id) {
                // Pega o toque na hora (antes da rolagem da página roubar o gesto).
                awaitEachGesture {
                    val down = awaitFirstDown(requireUnconsumed = false)
                    down.consume()
                    val s = down.position
                    val w = size.width.toFloat(); val h = size.height.toFloat()
                    var rect: RectF? = null
                    while (true) {
                        val ev = awaitPointerEvent()
                        val ch = ev.changes.firstOrNull { it.id == down.id } ?: break
                        ch.consume()
                        if (!ch.pressed) break
                        val p = ch.position
                        rect = RectF(
                            (minOf(s.x, p.x) / w).coerceIn(0f, 1f), (minOf(s.y, p.y) / h).coerceIn(0f, 1f),
                            (maxOf(s.x, p.x) / w).coerceIn(0f, 1f), (maxOf(s.y, p.y) / h).coerceIn(0f, 1f)
                        )
                        drawing = rect
                    }
                    val r = rect
                    drawing = null
                    if (r != null && r.width() > 0.04f && r.height() > 0.04f) onZoneNow(RectF(r))
                    else if (r == null) Unit
                    else onZoneNow(RectF(zoneNow))
                }
            }
        ) {
            val r = shown ?: return@Canvas
            val l = r.left * size.width; val tp = r.top * size.height
            val rr = r.right * size.width; val b = r.bottom * size.height
            val dim = Color.Black.copy(alpha = 0.45f)
            drawRect(dim, Offset(0f, 0f), Size(size.width, tp))
            drawRect(dim, Offset(0f, b), Size(size.width, size.height - b))
            drawRect(dim, Offset(0f, tp), Size(l, b - tp))
            drawRect(dim, Offset(rr, tp), Size(size.width - rr, b - tp))
            drawRect(Color.Yellow, Offset(l, tp), Size(rr - l, b - tp), style = Stroke(width = 3.dp.toPx()))
        }
        if (!full && drawing == null) {
            androidx.compose.material3.FilledIconButton(
                onClick = { onZone(RectF(0f, 0f, 1f, 1f)) },
                modifier = Modifier.align(Alignment.TopEnd).padding(6.dp).size(36.dp)
            ) { Icon(Icons.Rounded.Close, contentDescription = t("Apagar a área")) }
        }
        if (full && drawing == null) {
            Text(
                t("Arraste o dedo para marcar a área"),
                color = Color.White, style = MaterialTheme.typography.labelLarge,
                modifier = Modifier.align(Alignment.BottomCenter).background(Color.Black.copy(alpha = 0.5f), RoundedCornerShape(8.dp)).padding(horizontal = 10.dp, vertical = 4.dp).padding(bottom = 0.dp)
            )
        }
        if (!live) {
            androidx.compose.material3.CircularProgressIndicator(
                color = Color.White, strokeWidth = 2.dp,
                modifier = Modifier.align(Alignment.TopStart).padding(10.dp).size(18.dp)
            )
        }
    }
}

@OptIn(androidx.compose.material3.ExperimentalMaterial3Api::class)
@Composable
private fun CloudCard() {
    val context = LocalContext.current
    val ai by AiStore.state.collectAsState()
    val scope = rememberCoroutineScope()
    var testing by remember { mutableStateOf(false) }
    TonalCard {
        Text(t("IA da nuvem (opcional)"), style = MaterialTheme.typography.titleMedium)
        Spacer(Modifier.height(4.dp))
        Text(
            t("Além da IA offline, pode mandar a foto do aviso para o Gemini, Claude ou ChatGPT, que descreve a cena (ex.: \"Entregador com um pacote no portão\"). Usa a sua chave de API e a foto sai do celular só nessa hora."),
            style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant
        )
        AiCloud.entries.forEach { c ->
            Row(
                Modifier.fillMaxWidth().clip(RoundedCornerShape(12.dp)).clickable { AiStore.update { it.copy(cloud = c, cloudModel = "") } },
                verticalAlignment = Alignment.CenterVertically
            ) {
                RadioButton(selected = ai.cloud == c, onClick = { AiStore.update { it.copy(cloud = c, cloudModel = "") } })
                Text(t(c.label))
            }
        }
        if (ai.cloud == AiCloud.NONE) return@TonalCard

        var key by remember(ai.cloud) { mutableStateOf(ai.cloudKey) }
        // Confere a chave sozinho, um pouco depois de parar de digitar, e lista os modelos.
        var checking by remember(ai.cloud) { mutableStateOf(false) }
        var keyError by remember(ai.cloud) { mutableStateOf<String?>(null) }
        var models by remember(ai.cloud) { mutableStateOf<List<String>>(emptyList()) }
        LaunchedEffect(ai.cloud, key) {
            models = emptyList(); keyError = null
            if (key.isBlank()) return@LaunchedEffect
            kotlinx.coroutines.delay(700)
            checking = true
            val res = withContext(Dispatchers.IO) { CloudVision.models(ai.cloud, key) }
            checking = false
            res.onSuccess { list ->
                models = list
                if (list.isEmpty()) keyError = t("Chave válida, mas sem modelos que vejam imagens")
                else if (AiStore.value.cloudModel !in list) {
                    val pick = list.firstOrNull { it == ai.cloud.defaultModel } ?: list.first()
                    AiStore.update { it.copy(cloudModel = pick) }
                }
            }.onFailure { keyError = it.message ?: t("Chave inválida") }
        }
        OutlinedTextField(
            value = key,
            onValueChange = { v -> key = v.trim(); AiStore.update { it.copy(cloudKey = v.trim()) } },
            label = { Text(t("Chave da API")) },
            supportingText = {
                when {
                    key.isBlank() -> Text(t(ai.cloud.keyHint))
                    checking -> Text(t("Conferindo a chave..."))
                    keyError != null -> Text("✗ " + keyError!!, color = MaterialTheme.colorScheme.error)
                    models.isNotEmpty() -> Text(t("✓ Chave válida • %d modelos", models.size), color = Color(0xFF2E7D32))
                }
            },
            isError = keyError != null && models.isEmpty(),
            visualTransformation = PasswordVisualTransformation(),
            keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Password),
            singleLine = true,
            modifier = Modifier.fillMaxWidth()
        )
        if (models.isNotEmpty()) {
            var expanded by remember { mutableStateOf(false) }
            androidx.compose.material3.ExposedDropdownMenuBox(expanded = expanded, onExpandedChange = { expanded = it }) {
                OutlinedTextField(
                    value = ai.cloudModelOrDefault,
                    onValueChange = {},
                    readOnly = true,
                    label = { Text(t("Modelo")) },
                    trailingIcon = { androidx.compose.material3.ExposedDropdownMenuDefaults.TrailingIcon(expanded) },
                    modifier = Modifier.fillMaxWidth().menuAnchor(androidx.compose.material3.MenuAnchorType.PrimaryNotEditable)
                )
                ExposedDropdownMenu(expanded = expanded, onDismissRequest = { expanded = false }) {
                    models.forEach { m ->
                        androidx.compose.material3.DropdownMenuItem(
                            text = { Text(m + if (m == ai.cloud.defaultModel) t(" (recomendado)") else "") },
                            onClick = { expanded = false; AiStore.update { it.copy(cloudModel = m) } }
                        )
                    }
                }
            }
            Spacer(Modifier.height(8.dp))
            Button(enabled = !testing, onClick = {
                testing = true
                scope.launch {
                    val cam = App.cameras.cameras.value.firstOrNull()
                    val img = cam?.let { ThumbCache.load(context, it.id) }
                    val res = if (img == null) null else withContext(Dispatchers.IO) {
                        CloudVision.describeResult(AiStore.value, img, "a cena", "")
                    }
                    testing = false
                    Toast.makeText(
                        context,
                        when {
                            img == null -> t("Abra uma câmera antes, para ter uma imagem de teste.")
                            res!!.isSuccess -> res.getOrNull()!!
                            else -> t("Não funcionou: %s", res.exceptionOrNull()?.message ?: "erro")
                        },
                        Toast.LENGTH_LONG
                    ).show()
                }
            }) { Text(if (testing) t("Testando...") else t("Testar com a imagem de uma câmera")) }
        }
    }
}

/** Lista as vozes em português do celular, para escolher a mais natural. */
@Composable
private fun VoicePicker(selected: String, onPick: (String) -> Unit) {
    val context = LocalContext.current
    val voice = remember { com.odorizzi.olhovivo.ai.PhoneVoice.get(context) }
    var list by remember { mutableStateOf(voice.voices()) }
    LaunchedEffect(Unit) {
        repeat(20) { if (list.isEmpty()) { kotlinx.coroutines.delay(300); list = voice.voices() } }
    }
    var open by remember { mutableStateOf(false) }
    Spacer(Modifier.height(4.dp))
    Text(t("Voz"), style = MaterialTheme.typography.bodyMedium)
    val current = list.indexOfFirst { it.name == selected }
    OutlinedButton(onClick = { open = !open }, modifier = Modifier.fillMaxWidth()) {
        Text(if (current >= 0) voiceLabel(list[current], current) else t("Padrão do celular"))
    }
    if (open) {
        Column {
            Row(Modifier.fillMaxWidth().clip(RoundedCornerShape(8.dp)).clickable { onPick(""); open = false }.padding(8.dp)) {
                RadioButton(selected = selected.isBlank(), onClick = { onPick(""); open = false })
                Text(t("Padrão do celular"), Modifier.align(Alignment.CenterVertically))
            }
            list.forEachIndexed { i, v ->
                Row(Modifier.fillMaxWidth().clip(RoundedCornerShape(8.dp)).clickable {
                    onPick(v.name); open = false
                    voice.speak(t("Olá, esta é a voz %d.", i + 1), 1f)
                }.padding(8.dp), verticalAlignment = Alignment.CenterVertically) {
                    RadioButton(selected = v.name == selected, onClick = null)
                    Text(voiceLabel(v, i))
                }
            }
            TextButton(onClick = {
                runCatching {
                    context.startActivity(Intent(android.speech.tts.TextToSpeech.Engine.ACTION_INSTALL_TTS_DATA).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK))
                }.onFailure {
                    runCatching { context.startActivity(Intent(Intent.ACTION_VIEW, android.net.Uri.parse("market://details?id=com.google.android.tts"))) }
                }
            }) { Text(t("Baixar vozes mais naturais (grátis, do Google)")) }
        }
    }
}

private fun voiceLabel(v: android.speech.tts.Voice, i: Int): String {
    val kind = if (v.locale.country == "BR") "Brasil" else "Portugal"
    val natural = v.quality >= android.speech.tts.Voice.QUALITY_HIGH
    val net = if (v.isNetworkConnectionRequired) t(" • precisa de internet") else t(" • offline")
    return t("Voz %d (%s)", i + 1, kind) + (if (natural) t(" • natural") else "") + net
}
