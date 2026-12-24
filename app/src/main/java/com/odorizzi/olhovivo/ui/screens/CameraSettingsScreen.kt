package com.odorizzi.olhovivo.ui.screens

import android.widget.Toast
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.rounded.Visibility
import androidx.compose.material.icons.rounded.VisibilityOff
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.asImageBitmap
import androidx.activity.compose.BackHandler
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.ArrowBack
import androidx.compose.material.icons.automirrored.rounded.KeyboardArrowRight
import androidx.compose.material.icons.rounded.AccessTime
import androidx.compose.material.icons.rounded.DataObject
import androidx.compose.material.icons.rounded.Delete
import androidx.compose.material.icons.rounded.ExpandLess
import androidx.compose.material.icons.rounded.ExpandMore
import androidx.compose.material.icons.rounded.Info
import androidx.compose.material.icons.rounded.Link
import androidx.compose.material.icons.rounded.NotificationsActive
import androidx.compose.material.icons.rounded.RestartAlt
import androidx.compose.material.icons.rounded.SdStorage
import androidx.compose.material.icons.rounded.Settings
import androidx.compose.material.icons.rounded.Tune
import androidx.compose.material.icons.rounded.VideoSettings
import androidx.compose.material.icons.rounded.Videocam
import androidx.compose.material.icons.rounded.Wifi
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Slider
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.odorizzi.olhovivo.App
import com.odorizzi.olhovivo.util.t
import androidx.compose.material.icons.rounded.OpenWith
import androidx.compose.material.icons.rounded.Public
import com.odorizzi.olhovivo.data.Camera
import com.odorizzi.olhovivo.netip.CameraControls
import com.odorizzi.olhovivo.netip.NetipClient
import com.odorizzi.olhovivo.netip.NetipPool
import com.odorizzi.olhovivo.onvif.OnvifClient
import com.odorizzi.olhovivo.onvif.OnvifImaging
import com.odorizzi.olhovivo.player.ThumbCache
import com.odorizzi.olhovivo.ui.components.CircleIcon
import com.odorizzi.olhovivo.ui.components.FieldShape
import com.odorizzi.olhovivo.ui.components.OutlinedCard
import com.odorizzi.olhovivo.ui.components.PillTabs
import com.odorizzi.olhovivo.ui.components.TonalCard
import com.odorizzi.olhovivo.ui.theme.MonoSmall
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import org.json.JSONArray
import org.json.JSONObject

private enum class Access { LOADING, NETIP, ONVIF, OFFLINE }

/**
 * Configurações da câmera por categoria (como no app do fabricante). Nas
 * câmeras ICSee/Xmeye tudo vem do protocolo nativo; nas demais, o que o ONVIF
 * oferece (imagem, visão noturna, hora, reinício e informações).
 */
@Composable
fun CameraSettingsScreen(
    cameraId: String,
    onBack: () -> Unit,
    onEditConnection: () -> Unit,
    onDeleted: () -> Unit,
    initialPage: String? = null
) {
    val cameras by App.cameras.cameras.collectAsState()
    val camera = cameras.firstOrNull { it.id == cameraId }
    if (camera == null) {
        LaunchedEffect(Unit) { onDeleted() }
        return
    }
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    var access by remember { mutableStateOf(Access.LOADING) }
    var accessError by remember { mutableStateOf("") }
    var page by remember { mutableStateOf(initialPage) }
    var confirm by remember { mutableStateOf<String?>(null) }
    var working by remember { mutableStateOf(false) }

    LaunchedEffect(camera.id) {
        access = withContext(Dispatchers.IO) {
            val netip = if (NetipPool.likely(camera) || NetipPool.supports(camera)) {
                try {
                    NetipPool.get(camera)
                    true
                } catch (e: CancellationException) {
                    throw e
                } catch (e: Exception) {
                    accessError = e.message.orEmpty()
                    false
                }
            } else false
            when {
                netip -> Access.NETIP
                runCatching {
                    OnvifClient(camera.host, camera.onvifPort.takeIf { it > 0 } ?: 80, camera.username, camera.password).connect()
                }.isSuccess -> Access.ONVIF
                else -> Access.OFFLINE
            }
        }
    }

    /** Volta da página: se ela foi aberta direto (pelos Ajustes do app), volta para lá. */
    val closePage: () -> Unit = { if (initialPage != null && page == initialPage) onBack() else page = null }
    BackHandler(enabled = page != null) {
        if (page?.startsWith("avancado:") == true) page = "avancado" else closePage()
    }

    fun toast(text: String) = Toast.makeText(context, text, Toast.LENGTH_SHORT).show()

    when (val p = page) {
        null -> Unit
        "imagem" -> { ImagePage(camera, access) { closePage() }; return }
        "alarme" -> { AlarmPage(camera) { closePage() }; return }
        "gravacao" -> { RecordPage(camera) { closePage() }; return }
        "armazenamento" -> { StoragePage(camera) { closePage() }; return }
        "video" -> { EncodePage(camera) { closePage() }; return }
        "rede" -> { NetworkPage(camera) { closePage() }; return }
        "hora" -> { TimePage(camera, access) { closePage() }; return }
        "sobre" -> { AboutPage(camera, access) { closePage() }; return }
        "avancado" -> { AdvancedListPage(camera, onOpen = { page = "avancado:$it" }) { closePage() }; return }
        "remoto" -> { RemotePage(camera) { closePage() }; return }
        "ptz" -> { PtzSettingsPage(camera) { closePage() }; return }
        else -> if (p.startsWith("avancado:")) {
            val name = p.removePrefix("avancado:")
            JsonConfigPage(camera, name) { page = "avancado" }
            return
        }
    }

    SettingsScaffold("Configurações", onBack) {
        Text(camera.name, style = MaterialTheme.typography.titleLarge)
        Text(
            when (access) {
                Access.LOADING -> "Conectando à câmera…"
                Access.NETIP -> "${camera.host} • protocolo nativo (todas as funções)"
                Access.ONVIF -> "${camera.host} • ONVIF (funções básicas)"
                Access.OFFLINE -> "${camera.host} • sem resposta" + if (accessError.isNotBlank()) " ($accessError)" else ""
            },
            style = MaterialTheme.typography.bodySmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant
        )
        if (access == Access.LOADING) LinearProgressIndicator(Modifier.fillMaxWidth())

        val netip = access == Access.NETIP
        val online = access == Access.NETIP || access == Access.ONVIF
        MenuCard {
            MenuRow(Icons.Rounded.Settings, "Configuração básica", "Imagem, visão noturna, luz", enabled = online) { page = "imagem" }
            MenuRow(Icons.Rounded.Link, "Vínculo da câmera", "IP, porta, usuário e senha") { onEditConnection() }
            MenuRow(Icons.Rounded.Public, t("Acesso fora de casa"),
                if (camera.hasRemote) t("Ligado: %s", camera.remoteHost) else t("Ver pelos dados móveis")) { page = "remoto" }
        }
        if (camera.hasPtz || netip) {
            MenuCard {
                MenuRow(Icons.Rounded.OpenWith, t("Controle PTZ"), t("Velocidade, inverter direções, zoom")) { page = "ptz" }
            }
        }
        if (netip) {
            MenuCard {
                MenuRow(Icons.Rounded.SdStorage, "Gerenciamento de armazenamento", "Cartão de memória") { page = "armazenamento" }
                MenuRow(Icons.Rounded.Videocam, "Configurações de gravação", "Gravação no cartão") { page = "gravacao" }
            }
            MenuCard {
                MenuRow(Icons.Rounded.NotificationsActive, "Alarme inteligente", "Movimento, pessoas, alarme sonoro, rastreamento") { page = "alarme" }
                MenuRow(Icons.Rounded.VideoSettings, "Vídeo e áudio", "Qualidade, quadros, microfone da câmera") { page = "video" }
                MenuRow(Icons.Rounded.Wifi, "Configurações de rede", "IP, máscara, MAC") { page = "rede" }
            }
        }
        MenuCard {
            MenuRow(Icons.Rounded.AccessTime, "Data e hora", "Acertar com o celular", enabled = online) { page = "hora" }
            if (netip) MenuRow(Icons.Rounded.DataObject, "Configurações avançadas", "Todas as opções da câmera") { page = "avancado" }
            MenuRow(Icons.Rounded.Info, "Sobre o disp.", "Modelo, série, firmware", enabled = online) { page = "sobre" }
        }
        MenuCard {
            MenuRow(Icons.Rounded.RestartAlt, "Reiniciar câmera", "Leva cerca de 1 minuto", enabled = online && !working) { confirm = "reboot" }
            MenuRow(Icons.Rounded.Delete, "Remover do app", "Tira a câmera deste app", danger = true) { confirm = "delete" }
        }
    }

    when (confirm) {
        "reboot" -> AlertDialog(
            onDismissRequest = { confirm = null },
            title = { Text("Reiniciar a câmera?") },
            text = { Text("A imagem some por cerca de 1 minuto enquanto ela liga de novo.") },
            confirmButton = {
                TextButton(onClick = {
                    confirm = null
                    working = true
                    toast("Reiniciando a câmera…")
                    scope.launch {
                        val r = withContext(Dispatchers.IO) {
                            runCatching {
                                if (access == Access.NETIP) {
                                    NetipPool.use(camera) { it.reboot() }
                                    NetipPool.release(camera.id)
                                } else {
                                    val o = OnvifClient(camera.host, camera.onvifPort.takeIf { it > 0 } ?: 80, camera.username, camera.password)
                                    o.connect()
                                    o.reboot()
                                }
                            }
                        }
                        working = false
                        toast(if (r.isSuccess) "A câmera está reiniciando" else "A câmera não aceitou: ${r.exceptionOrNull()?.message}")
                    }
                }) { Text("Reiniciar") }
            },
            dismissButton = { TextButton(onClick = { confirm = null }) { Text("Cancelar") } }
        )
        "delete" -> AlertDialog(
            onDismissRequest = { confirm = null },
            title = { Text("Remover \"${camera.name}\"?") },
            text = { Text("A câmera sai deste aparelho. A câmera em si não é alterada.") },
            confirmButton = {
                TextButton(onClick = {
                    confirm = null
                    App.cameras.remove(camera.id)
                    ThumbCache.remove(context, camera.id)
                    onDeleted()
                }) { Text("Remover", color = MaterialTheme.colorScheme.error) }
            },
            dismissButton = { TextButton(onClick = { confirm = null }) { Text("Cancelar") } }
        )
    }
}

// =============================== Páginas ===============================

/** Carrega um bloco de configurações NETIP; mostra carregando/erro. */
@Composable
private fun <T> rememberNetip(camera: Camera, reload: Int = 0, block: (NetipClient) -> T): Triple<Boolean, T?, String> {
    var loading by remember(reload) { mutableStateOf(true) }
    var data by remember(reload) { mutableStateOf<T?>(null) }
    var error by remember(reload) { mutableStateOf("") }
    LaunchedEffect(camera.id, reload) {
        val r = runCatching { NetipPool.use(camera, block) }
        data = r.getOrNull()
        error = r.exceptionOrNull()?.message.orEmpty()
        loading = false
    }
    return Triple(loading, data, error)
}

@Composable
private fun ImagePage(camera: Camera, access: Access, onBack: () -> Unit) {
    if (access == Access.ONVIF) {
        OnvifImagePage(camera, onBack)
        return
    }
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    var version by remember { mutableIntStateOf(0) }
    val (loading, data, error) = rememberNetip(camera, version) { it.getConfig("Camera") as? JSONObject }
    var saving by remember { mutableStateOf(false) }

    SettingsScaffold("Configuração básica", onBack) {
        if (loading) LinearProgressIndicator(Modifier.fillMaxWidth())
        if (error.isNotBlank()) ErrorText(error)
        val cam = data ?: return@SettingsScaffold
        val param = CameraControls.first(cam.opt("Param"))
        val paramEx = CameraControls.first(cam.opt("ParamEx"))
        val white = cam.optJSONObject("WhiteLight")
        key(version) {
            if (param != null) {
                SectionLabel("Visão noturna")
                if (param.has("DayNightColor")) {
                    ChoiceRow(
                        "Modo dia/noite",
                        listOf("0" to "Automático", "1" to "Colorido", "2" to "Infravermelho"),
                        (CameraControls.hexInt(param.optString("DayNightColor")) ?: 0).toString()
                    ) { param.put("DayNightColor", CameraControls.hex(it.toInt())) }
                }
                if (param.has("DncThr")) {
                    SliderRow("Sensibilidade dia/noite", "Quanto escurecer antes de ligar o infravermelho", param.optInt("DncThr"), 0..100) {
                        param.put("DncThr", it)
                    }
                }
                SectionLabel("Imagem")
                if (param.has("AeSensitivity")) {
                    SliderRow("Sensibilidade à luz", "Exposição automática", param.optInt("AeSensitivity"), 1..10) { param.put("AeSensitivity", it) }
                }
                HexSwitch(param, "PictureMirror", "Espelhar imagem")
                HexSwitch(param, "PictureFlip", "Virar de cabeça para baixo")
                HexSwitch(param, "BLCMode", "Compensação de contraluz")
            }
            if (paramEx != null) {
                IntSwitch(paramEx, "LowLuxMode", "Modo pouca luz")
                paramEx.optJSONObject("BroadTrends")?.let { IntSwitch(it, "AutoGain", "WDR (ampla faixa dinâmica)") }
                IntSwitch(paramEx, "CorridorMode", "Modo corredor (imagem em pé)")
            }
            if (white != null && white.has("WorkMode")) {
                SectionLabel("Luz branca / holofote")
                ChoiceRow(
                    "Funcionamento",
                    listOf("Auto" to "Automática", "Intelligent" to "Inteligente", "KeepOpen" to "Sempre acesa", "Close" to "Desligada"),
                    white.optString("WorkMode")
                ) { white.put("WorkMode", it) }
            }
        }
        SaveButton(saving) {
            saving = true
            scope.launch {
                val r = runCatching {
                    NetipPool.use(camera) { c ->
                        listOfNotNull(
                            cam.opt("Param")?.let { CameraControls.saveVerified(c, "Camera.Param", it) },
                            cam.opt("ParamEx")?.let { CameraControls.saveVerified(c, "Camera.ParamEx", it) },
                            cam.optJSONObject("WhiteLight")?.let { CameraControls.saveVerified(c, "Camera.WhiteLight", it) }
                        ).all { it }
                    }
                }
                saving = false
                version++
                toastResult(context, r)
            }
        }
    }
}

@Composable
private fun OnvifImagePage(camera: Camera, onBack: () -> Unit) {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    var loading by remember { mutableStateOf(true) }
    var error by remember { mutableStateOf("") }
    var token by remember { mutableStateOf<String?>(null) }
    var img by remember { mutableStateOf(OnvifImaging()) }
    var saving by remember { mutableStateOf(false) }
    fun client() = OnvifClient(camera.host, camera.onvifPort.takeIf { it > 0 } ?: 80, camera.username, camera.password)

    LaunchedEffect(camera.id) {
        val r = withContext(Dispatchers.IO) {
            runCatching {
                val c = client()
                c.connect()
                val t = c.videoSourceToken() ?: throw IllegalStateException("Sem fonte de vídeo")
                t to c.imaging(t)
            }
        }
        r.getOrNull()?.let { token = it.first; img = it.second }
        error = r.exceptionOrNull()?.message.orEmpty()
        loading = false
    }

    SettingsScaffold("Configuração básica", onBack) {
        if (loading) LinearProgressIndicator(Modifier.fillMaxWidth())
        if (error.isNotBlank()) ErrorText(error)
        if (token == null) return@SettingsScaffold
        img.irCut?.let { ir ->
            ChoiceRow("Modo dia/noite", listOf("AUTO" to "Automático", "ON" to "Colorido", "OFF" to "Infravermelho"), ir.uppercase()) {
                img = img.copy(irCut = it)
            }
        }
        img.brightness?.let { v -> SliderRow("Brilho", "", v.toInt(), 0..100) { img = img.copy(brightness = it.toFloat()) } }
        img.contrast?.let { v -> SliderRow("Contraste", "", v.toInt(), 0..100) { img = img.copy(contrast = it.toFloat()) } }
        img.saturation?.let { v -> SliderRow("Saturação", "", v.toInt(), 0..100) { img = img.copy(saturation = it.toFloat()) } }
        img.sharpness?.let { v -> SliderRow("Nitidez", "", v.toInt(), 0..100) { img = img.copy(sharpness = it.toFloat()) } }
        SaveButton(saving) {
            val t = token ?: return@SaveButton
            saving = true
            scope.launch {
                val r = withContext(Dispatchers.IO) { runCatching { client().also { it.connect() }.setImaging(t, img) } }
                saving = false
                Toast.makeText(context, if (r.isSuccess) "Salvo na câmera" else "Erro: ${r.exceptionOrNull()?.message}", Toast.LENGTH_SHORT).show()
            }
        }
    }
}

@Composable
private fun AlarmPage(camera: Camera, onBack: () -> Unit) {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    var reload by remember { mutableIntStateOf(0) }
    val (loading, data, error) = rememberNetip(camera, reload) { it.getConfig("Detect") as? JSONObject }
    var saving by remember { mutableStateOf(false) }

    SettingsScaffold("Alarme inteligente", onBack) {
        if (loading) LinearProgressIndicator(Modifier.fillMaxWidth())
        if (error.isNotBlank()) ErrorText(error)
        val detect = data ?: return@SettingsScaffold
        val motion = CameraControls.first(detect.opt("MotionDetect"))
        if (motion != null) {
            SectionLabel("Detecção de movimento")
            EnableSwitch(motion, "Detectar movimento")
            if (motion.has("Level")) {
                SliderRow("Sensibilidade", "1 = baixa, 6 = alta", motion.optInt("Level", 3), 1..6) { motion.put("Level", it) }
            }
            motion.optJSONObject("EventHandler")?.let { h ->
                BoolSwitch(h, "VoiceEnable", "Alarme sonoro", "A câmera toca/fala um aviso ao detectar")
                BoolSwitch(h, "BeepEnable", "Bipe")
                BoolSwitch(h, "RecordEnable", "Gravar no cartão ao detectar")
                BoolSwitch(h, "SnapEnable", "Tirar foto ao detectar")
                BoolSwitch(h, "MessageEnable", "Avisar o servidor do fabricante")
            }
        }
        val human = CameraControls.first(detect.opt("HumanDetection"))
        if (human != null) {
            SectionLabel("Pessoas")
            EnableSwitch(human, "Detectar só pessoas (humanoide)")
        }
        detect.keys().asSequence().filter { it.contains("Track", ignoreCase = true) }.toList().forEach { k ->
            CameraControls.first(detect.opt(k))?.let { track ->
                SectionLabel("Rastreamento")
                EnableSwitch(track, "Rastreamento de movimento", "A câmera segue quem se move (PTZ)")
                if (track.has("Sensitivity")) {
                    SliderRow("Sensibilidade do rastreio", "", track.optInt("Sensitivity", 1), 0..2) { track.put("Sensitivity", it) }
                }
                if (track.has("ReturnTime")) {
                    SliderRow("Voltar à posição após (s)", "", track.optInt("ReturnTime", 30), 5..300) { track.put("ReturnTime", it) }
                }
            }
        }
        SaveButton(saving) {
            saving = true
            scope.launch {
                val r = runCatching { NetipPool.use(camera) { CameraControls.saveVerified(it, "Detect", detect) } }
                saving = false
                reload++
                toastResult(context, r)
            }
        }
    }
}

@Composable
private fun RecordPage(camera: Camera, onBack: () -> Unit) {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    var reload by remember { mutableIntStateOf(0) }
    val (loading, data, error) = rememberNetip(camera, reload) { it.getConfig("Record") }
    var saving by remember { mutableStateOf(false) }
    SettingsScaffold("Configurações de gravação", onBack) {
        if (loading) LinearProgressIndicator(Modifier.fillMaxWidth())
        if (error.isNotBlank()) ErrorText(error)
        val value = data ?: return@SettingsScaffold
        val rec = CameraControls.first(value) ?: run {
            Text("Esta câmera não informa configurações de gravação.")
            return@SettingsScaffold
        }
        Text(
            "Gravação feita pela própria câmera no cartão de memória.",
            style = MaterialTheme.typography.bodySmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant
        )
        if (rec.has("RecordMode")) {
            ChoiceRow(
                "Modo",
                listOf("ConfigRecord" to "Agenda", "ManualRecord" to "Sempre", "ClosedRecord" to "Desligada"),
                rec.optString("RecordMode")
            ) { rec.put("RecordMode", it) }
        }
        if (rec.has("PreRecord")) {
            SliderRow("Pré-gravação (s)", "Segundos guardados antes do evento", rec.optInt("PreRecord"), 0..30) { rec.put("PreRecord", it) }
        }
        if (rec.has("PacketLength")) {
            SliderRow("Tamanho de cada arquivo (min)", "", rec.optInt("PacketLength", 10), 1..120) { rec.put("PacketLength", it) }
        }
        SaveButton(saving) {
            saving = true
            scope.launch {
                val r = runCatching { NetipPool.use(camera) { CameraControls.saveVerified(it, "Record", value) } }
                saving = false
                reload++
                toastResult(context, r)
            }
        }
    }
}

@Composable
private fun StoragePage(camera: Camera, onBack: () -> Unit) {
    val (loading, data, error) = rememberNetip(camera) { it.storageInfo() }
    SettingsScaffold("Armazenamento", onBack) {
        if (loading) LinearProgressIndicator(Modifier.fillMaxWidth())
        if (error.isNotBlank()) ErrorText(error)
        val disks = data ?: return@SettingsScaffold
        if (disks.length() == 0) {
            Text("Nenhum cartão de memória encontrado na câmera.")
            return@SettingsScaffold
        }
        for (d in 0 until disks.length()) {
            val disk = disks.optJSONObject(d) ?: continue
            val parts = disk.optJSONArray("Partition") ?: JSONArray()
            for (p in 0 until parts.length()) {
                val part = parts.optJSONObject(p) ?: continue
                val total = number(part.opt("TotalSpace"))
                val free = number(part.opt("RemainSpace"))
                OutlinedCard {
                    Text("Cartão ${d + 1}" + if (parts.length() > 1) " • partição ${p + 1}" else "", style = MaterialTheme.typography.titleMedium)
                    Spacer(Modifier.height(8.dp))
                    if (total > 0) {
                        LinearProgressIndicator(
                            progress = { ((total - free).toFloat() / total).coerceIn(0f, 1f) },
                            modifier = Modifier.fillMaxWidth()
                        )
                        Spacer(Modifier.height(6.dp))
                        Text("${gb(total - free)} usados de ${gb(total)} • ${gb(free)} livres", style = MaterialTheme.typography.bodyMedium)
                    }
                    val oldest = part.optString("OldStartTime")
                    val newest = part.optString("NewEndTime")
                    if (oldest.isNotBlank() && !oldest.startsWith("0000")) {
                        Text("Gravações de $oldest até $newest", style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                    }
                }
            }
        }
    }
}

@Composable
private fun EncodePage(camera: Camera, onBack: () -> Unit) {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    var reload by remember { mutableIntStateOf(0) }
    val (loading, both, error) = rememberNetip(camera, reload) {
        it.getConfig("Simplify.Encode") to runCatching { it.getConfig("EncodeCapability", NetipClient.ABILITY) }.getOrNull()
    }
    var saving by remember { mutableStateOf(false) }
    SettingsScaffold("Vídeo e áudio", onBack) {
        if (loading) LinearProgressIndicator(Modifier.fillMaxWidth())
        if (error.isNotBlank()) ErrorText(error)
        val value = both?.first ?: return@SettingsScaffold
        val allowed = resolutionsAllowed(both.second)
        val enc = CameraControls.first(value) ?: return@SettingsScaffold
        listOf("MainFormat" to "Fluxo principal (máxima qualidade)", "ExtraFormat" to "Fluxo leve (SD)").forEach { (k, title) ->
            val fmt = enc.optJSONObject(k) ?: return@forEach
            SectionLabel(title)
            BoolSwitch(fmt, "AudioEnable", "Áudio da câmera (microfone)", "Necessário para ouvir o som da câmera")
            val v = fmt.optJSONObject("Video") ?: return@forEach
            if (v.has("Resolution")) {
                if (k == "MainFormat" && allowed.isNotEmpty()) {
                    ChoiceRow("Resolução (escolha a maior para 4K)", allowed.map { it to resolutionName(it) }, v.optString("Resolution")) {
                        v.put("Resolution", it)
                    }
                } else InfoRow("Resolução", resolutionName(v.optString("Resolution")))
            }
            if (v.has("Compression")) {
                ChoiceRow("Compressão", listOf("H.264" to "H.264", "H.265" to "H.265"), v.optString("Compression")) {
                    v.put("Compression", it)
                }
            }
            if (v.has("FPS")) SliderRow("Quadros por segundo", "", v.optInt("FPS", 15), 1..30) { v.put("FPS", it) }
            if (v.has("Quality")) SliderRow("Qualidade", "1 = baixa, 6 = alta", v.optInt("Quality", 4), 1..6) { v.put("Quality", it) }
            if (v.has("BitRate")) NumberField("Taxa de bits (kbps)", v.optInt("BitRate")) { v.put("BitRate", it) }
        }
        SaveButton(saving) {
            saving = true
            scope.launch {
                val r = runCatching { NetipPool.use(camera) { CameraControls.saveVerified(it, "Simplify.Encode", value) } }
                saving = false
                reload++
                toastResult(context, r, okText = "Salvo na câmera. Reabra a câmera para ver a mudança.")
            }
        }
    }
}

@Composable
private fun NetworkPage(camera: Camera, onBack: () -> Unit) {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    var reload by remember { mutableIntStateOf(0) }
    val (loading, data, error) = rememberNetip(camera, reload) { c ->
        mapOf(
            "common" to c.getConfig("NetWork.NetCommon"),
            "dhcp" to c.getConfig("NetWork.NetDHCP"),
            "dns" to c.getConfig("NetWork.NetDNS"),
            "wifi" to c.getConfig("NetWork.Wifi")
        )
    }
    var saving by remember { mutableStateOf(false) }
    var confirm by remember { mutableStateOf(false) }

    SettingsScaffold("Configurações de rede", onBack) {
        if (loading) LinearProgressIndicator(Modifier.fillMaxWidth())
        if (error.isNotBlank()) ErrorText(error)
        val all = data ?: return@SettingsScaffold
        val common = all["common"] as? JSONObject
        val dhcp = all["dhcp"] as? JSONArray
        val dns = all["dns"] as? JSONObject
        val wifi = all["wifi"] as? JSONObject

        // Só a rede que a câmera está usando de verdade (Wi-Fi ou cabo).
        val wifiIp = wifi?.optString("HostIP")?.let { NetipClient.hexIp(it) }
        val usesWifi = wifi != null && (
            wifiIp == camera.host ||
                CameraControls.enabled(wifi) && common?.optString("HostIP")?.let { NetipClient.hexIp(it) } != camera.host
            )
        fun isWifiIface(name: String) = name.startsWith("wlan") || name.startsWith("ra") || name.contains("wifi", true)
        val myDhcp = dhcp?.let { arr ->
            val all = (0 until arr.length()).mapNotNull { arr.optJSONObject(it) }
            all.firstOrNull { e -> val n = e.optString("Interface"); if (usesWifi) isWifiIface(n) else n.startsWith("eth") }
                ?: all.firstOrNull()
        }

        key(reload) {
            SectionLabel(camera.name)
            InfoRow(t("Conexão"), if (usesWifi) "Wi-Fi" + (wifi?.optString("SSID")?.takeIf { it.isNotBlank() }?.let { " • $it" } ?: "") else t("Cabo"))
            if (myDhcp != null) {
                EnableSwitch(myDhcp, t("DHCP (IP automático)"), t("Desligue para usar IP fixo"))
            }
            val ipSource = if (usesWifi) wifi else common
            if (ipSource != null) {
                SectionLabel(t("IP fixo"))
                IpField(t("Endereço IP"), ipSource, "HostIP")
                IpField(t("Máscara"), ipSource, "Submask")
                IpField(t("Gateway"), ipSource, "GateWay")
            }
            if (common != null) {
                if (common.has("MAC")) InfoRow("MAC", common.optString("MAC"))
                if (common.has("TCPPort")) InfoRow(t("Porta NETIP"), common.opt("TCPPort").toString())
            }
            if (dns != null) {
                SectionLabel("DNS")
                IpField(t("DNS primário"), dns, "Address")
                IpField(t("DNS secundário"), dns, "SpareAddress")
            }
        }
        Text(
            "Ao mudar o IP ou ligar o DHCP a câmera reconecta e pode mudar de endereço. O app atualiza o IP salvo quando você muda o IP fixo.",
            style = MaterialTheme.typography.bodySmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant
        )
        SaveButton(saving) { confirm = true }

        if (confirm) {
            AlertDialog(
                onDismissRequest = { confirm = false },
                title = { Text("Aplicar configurações de rede?") },
                text = { Text("Se o IP ficar errado, a câmera some da rede até você reiniciá-la ou reconfigurar pelo app do fabricante.") },
                confirmButton = {
                    TextButton(onClick = {
                        confirm = false
                        saving = true
                        val oldIp = camera.host
                        val usesWifiNow = wifi != null && (NetipClient.hexIp(wifi.optString("HostIP")) == oldIp ||
                            CameraControls.enabled(wifi) && common?.optString("HostIP")?.let { NetipClient.hexIp(it) } != oldIp)
                        val newIp = listOfNotNull(if (usesWifiNow) wifi else common)
                            .map { NetipClient.hexIp(it.optString("HostIP")) }
                            .firstOrNull { it != oldIp && it.matches(IPV4) }
                        scope.launch {
                            val r = runCatching {
                                NetipPool.use(camera) { c ->
                                    // DNS e IP antes do DHCP: a câmera pode reconectar ao mudar o DHCP.
                                    dns?.let { c.setConfig("NetWork.NetDNS", it) }
                                    wifi?.let { runCatching { c.setConfig("NetWork.Wifi", it) } }
                                    common?.let { c.setConfig("NetWork.NetCommon", it) }
                                    dhcp?.let { c.setConfig("NetWork.NetDHCP", it) }
                                }
                            }
                            saving = false
                            if (r.isSuccess && newIp != null) {
                                App.cameras.upsert(camera.withHost(newIp))
                                NetipPool.release(camera.id)
                            }
                            Toast.makeText(
                                context,
                                when {
                                    r.isFailure -> "Erro: ${r.exceptionOrNull()?.message}"
                                    newIp != null -> "Salvo. A câmera agora usa o IP $newIp"
                                    else -> "Salvo na câmera"
                                },
                                Toast.LENGTH_LONG
                            ).show()
                            if (r.isSuccess && newIp == null) reload++
                        }
                    }) { Text("Aplicar") }
                },
                dismissButton = { TextButton(onClick = { confirm = false }) { Text("Cancelar") } }
            )
        }
    }
}

@Composable
private fun TimePage(camera: Camera, access: Access, onBack: () -> Unit) {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    var reload by remember { mutableIntStateOf(0) }
    var cameraTime by remember { mutableStateOf("") }
    var working by remember { mutableStateOf(false) }
    LaunchedEffect(camera.id, reload) {
        if (access == Access.NETIP) {
            cameraTime = runCatching { NetipPool.use(camera) { it.time() } }.getOrDefault("")
        }
    }
    SettingsScaffold("Data e hora", onBack) {
        if (access == Access.NETIP) {
            InfoRow("Hora da câmera", cameraTime.ifBlank { "Lendo…" })
        }
        InfoRow(
            "Hora do celular",
            java.text.SimpleDateFormat("yyyy-MM-dd HH:mm:ss", java.util.Locale.US).format(java.util.Date())
        )
        Text(
            "Copia a data, a hora e o fuso do celular para a câmera. Isso deixa certas as datas das gravações.",
            style = MaterialTheme.typography.bodySmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant
        )
        Button(
            onClick = {
                working = true
                scope.launch {
                    val r = withContext(Dispatchers.IO) {
                        runCatching {
                            if (access == Access.NETIP) {
                                NetipPool.use(camera) { it.setTime() }
                            } else {
                                val o = OnvifClient(camera.host, camera.onvifPort.takeIf { it > 0 } ?: 80, camera.username, camera.password)
                                o.connect()
                                o.setClock()
                            }
                        }
                    }
                    working = false
                    reload++
                    Toast.makeText(
                        context,
                        if (r.isSuccess) "Hora acertada" else "Erro: ${r.exceptionOrNull()?.message}",
                        Toast.LENGTH_SHORT
                    ).show()
                }
            },
            enabled = !working,
            modifier = Modifier.fillMaxWidth().heightIn(min = 48.dp)
        ) { Text(if (working) "Acertando…" else "Acertar com o celular") }
    }
}

private val IPV4 = Regex("^((25[0-5]|2[0-4]\\d|1?\\d?\\d)\\.){3}(25[0-5]|2[0-4]\\d|1?\\d?\\d)$")

/** Campo de IP: mostra "192.168.0.71" e grava no formato da câmera ("0x4700A8C0"). */
@Composable
private fun IpField(label: String, o: JSONObject, k: String) {
    if (!o.has(k)) return
    val raw = o.optString(k)
    val isHex = raw.startsWith("0x") || raw.startsWith("0X")
    var text by remember { mutableStateOf(if (isHex) NetipClient.hexIp(raw) else raw) }
    val valid = text.matches(IPV4)
    OutlinedTextField(
        value = text,
        onValueChange = { t ->
            text = t.filter { it.isDigit() || it == '.' }.take(15)
            if (text.matches(IPV4)) o.put(k, if (isHex) ipToHex(text) else text)
        },
        label = { Text(label) },
        singleLine = true,
        isError = !valid,
        shape = FieldShape,
        keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Decimal),
        textStyle = MaterialTheme.typography.bodyLarge.merge(MonoSmall.copy(fontSize = MaterialTheme.typography.bodyLarge.fontSize)),
        modifier = Modifier.fillMaxWidth()
    )
}

/** "192.168.0.71" → "0x4700A8C0" (little-endian, como a câmera guarda). */
private fun ipToHex(ip: String): String {
    val p = ip.split('.').map { it.toLong() }
    val v = p[0] or (p[1] shl 8) or (p[2] shl 16) or (p[3] shl 24)
    return String.format(java.util.Locale.US, "0x%08X", v)
}

@Composable
private fun AboutPage(camera: Camera, access: Access, onBack: () -> Unit) {
    val context = LocalContext.current
    var rows by remember { mutableStateOf<List<Pair<String, String>>?>(null) }
    var serial by remember { mutableStateOf(camera.serial) }
    var error by remember { mutableStateOf("") }
    var showPass by remember { mutableStateOf(false) }
    LaunchedEffect(camera.id) {
        val r = withContext(Dispatchers.IO) {
            runCatching {
                if (access == Access.NETIP) {
                    val info = NetipPool.use(camera) { it.systemInfo() } ?: JSONObject()
                    info.optString("SerialNo").takeIf { it.isNotBlank() }?.let { serial = it }
                    val names = mapOf(
                        "DeviceModel" to "Modelo", "HardWare" to "Hardware", "SerialNo" to "Número de série",
                        "SoftWareVersion" to "Firmware", "BuildTime" to "Data do firmware", "DeviceRunTime" to "Ligada há",
                        "VideoInChannel" to "Canais de vídeo", "AudioInChannel" to "Canais de áudio",
                        "TalkInChannel" to "Fala (entrada)", "TalkOutChannel" to "Fala (saída)"
                    )
                    info.keys().asSequence().map { k ->
                        val raw = info.opt(k).toString()
                        val value = if (k == "DeviceRunTime") {
                            val min = CameraControls.hexInt(raw) ?: 0
                            "${min / 1440} d ${(min % 1440) / 60} h ${min % 60} min"
                        } else raw
                        (names[k] ?: k) to value
                    }.toList()
                } else {
                    val o = OnvifClient(camera.host, camera.onvifPort.takeIf { it > 0 } ?: 80, camera.username, camera.password)
                    o.connect()
                    val i = o.deviceInfo()
                    if (i.serial.isNotBlank()) serial = i.serial
                    listOf("Fabricante" to i.manufacturer, "Modelo" to i.model, "Número de série" to i.serial)
                }
            }
        }
        rows = r.getOrNull()
        error = r.exceptionOrNull()?.message.orEmpty()
        if (serial.isNotBlank() && serial != camera.serial) App.cameras.upsert(camera.copy(serial = serial))
    }
    val qr = remember(serial) { if (serial.isBlank()) null else qrBitmap(serial) }

    SettingsScaffold("Sobre o dispositivo", onBack) {
        if (rows == null && error.isBlank()) LinearProgressIndicator(Modifier.fillMaxWidth())
        if (error.isNotBlank()) ErrorText(error)

        // QR Code do número de série (o mesmo da etiqueta) e acesso
        OutlinedCard {
            Text("QR Code da câmera", style = MaterialTheme.typography.titleMedium)
            Spacer(Modifier.height(8.dp))
            if (qr != null) {
                Image(
                    bitmap = qr.asImageBitmap(),
                    contentDescription = "QR Code do número de série $serial",
                    modifier = Modifier
                        .align(Alignment.CenterHorizontally)
                        .size(220.dp)
                        .clip(RoundedCornerShape(12.dp))
                        .background(Color.White)
                        .padding(8.dp)
                )
                Spacer(Modifier.height(6.dp))
                Text(
                    serial,
                    style = MaterialTheme.typography.bodyMedium.merge(MonoSmall),
                    modifier = Modifier.align(Alignment.CenterHorizontally)
                )
            } else {
                Text(
                    if (rows == null && error.isBlank()) "Lendo o número de série…" else "A câmera não informou o número de série.",
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
            }
        }
        OutlinedCard {
            Text("Acesso", style = MaterialTheme.typography.titleMedium)
            InfoRow("Login", camera.username.ifBlank { "(vazio)" })
            Row(verticalAlignment = Alignment.CenterVertically) {
                Text("Senha", style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant, modifier = Modifier.weight(1f))
                Text(
                    when {
                        camera.password.isEmpty() -> "(vazia)"
                        showPass -> camera.password
                        else -> "•".repeat(camera.password.length.coerceAtMost(12))
                    },
                    style = MaterialTheme.typography.bodyMedium.merge(MonoSmall),
                    modifier = Modifier.weight(1f)
                )
                IconButton(onClick = { showPass = !showPass }) {
                    Icon(if (showPass) Icons.Rounded.VisibilityOff else Icons.Rounded.Visibility, contentDescription = "Mostrar senha")
                }
            }
            TextButton(onClick = {
                val clip = context.getSystemService(android.content.ClipboardManager::class.java)
                clip?.setPrimaryClip(android.content.ClipData.newPlainText("Senha", camera.password))
                Toast.makeText(context, "Senha copiada", Toast.LENGTH_SHORT).show()
            }, enabled = camera.password.isNotEmpty()) { Text("Copiar senha") }
        }
        OutlinedCard {
            InfoRow("Nome no app", camera.name)
            InfoRow("Endereço", camera.host)
            rows?.forEach { (k, v) -> InfoRow(k, v) }
        }
    }
}

/** Gera o QR Code (preto no branco) de um texto. */
private fun qrBitmap(text: String): android.graphics.Bitmap? = runCatching {
    val size = 512
    val matrix = com.google.zxing.qrcode.QRCodeWriter().encode(text, com.google.zxing.BarcodeFormat.QR_CODE, size, size)
    val pixels = IntArray(size * size) { i -> if (matrix.get(i % size, i / size)) android.graphics.Color.BLACK else android.graphics.Color.WHITE }
    android.graphics.Bitmap.createBitmap(pixels, size, size, android.graphics.Bitmap.Config.ARGB_8888)
}.getOrNull()

private val ADVANCED_NAMES = listOf(
    "Camera" to "Câmera (imagem, luz, lente)",
    "Detect" to "Detecção e alarmes",
    "Record" to "Gravação",
    "Simplify.Encode" to "Codificação de vídeo",
    "AVEnc" to "Áudio e vídeo (cores, volume)",
    "Alarm" to "Entradas e saídas de alarme",
    "General" to "Geral (nome, idioma, fuso)",
    "NetWork" to "Rede (todas)",
    "fVideo" to "Vídeo (máscaras, OSD)",
    "Storage" to "Armazenamento (regras)",
    "Uart" to "Portas seriais / PTZ"
)

@Composable
private fun AdvancedListPage(camera: Camera, onOpen: (String) -> Unit, onBack: () -> Unit) {
    val (loading, available, _) = rememberNetip(camera) { c ->
        ADVANCED_NAMES.filter { (name, _) -> runCatching { c.getConfig(name) != null }.getOrDefault(false) }
    }
    SettingsScaffold("Configurações avançadas", onBack) {
        Text(
            "Todas as opções que a câmera expõe, do jeito que ela guarda. Mude só o que você conhece: valores errados podem desligar funções.",
            style = MaterialTheme.typography.bodySmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant
        )
        if (loading) LinearProgressIndicator(Modifier.fillMaxWidth())
        MenuCard {
            (available ?: emptyList()).forEach { (name, label) ->
                MenuRow(Icons.Rounded.Tune, label, name) { onOpen(name) }
            }
        }
    }
}

@Composable
private fun JsonConfigPage(camera: Camera, name: String, onBack: () -> Unit) {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    var reload by remember { mutableIntStateOf(0) }
    val (loading, data, error) = rememberNetip(camera, reload) { it.getConfig(name) }
    var saving by remember { mutableStateOf(false) }
    SettingsScaffold(name, onBack) {
        if (loading) LinearProgressIndicator(Modifier.fillMaxWidth())
        if (error.isNotBlank()) ErrorText(error)
        val value = data ?: return@SettingsScaffold
        key(reload) { JsonNode(name, value, { }, depth = 0) }
        SaveButton(saving) {
            saving = true
            scope.launch {
                val r = runCatching { NetipPool.use(camera) { CameraControls.saveVerified(it, name, value) } }
                saving = false
                reload++
                toastResult(context, r)
            }
        }
    }
}

/** Editor genérico de JSON: liga/desliga, números e textos editáveis, grupos recolhíveis. */
@Composable
private fun JsonNode(label: String, value: Any?, setter: (Any) -> Unit, depth: Int) {
    when (value) {
        is JSONObject -> Group(label, depth) {
            value.keys().asSequence().toList().forEach { k ->
                key(k) { JsonNode(k, value.opt(k), { v -> value.put(k, v) }, depth + 1) }
            }
        }
        is JSONArray -> Group(label, depth) {
            for (i in 0 until value.length()) {
                key(i) { JsonNode("[$i]", value.opt(i), { v -> value.put(i, v) }, depth + 1) }
            }
        }
        is Boolean -> {
            var checked by remember { mutableStateOf(value) }
            Row(Modifier.fillMaxWidth().clickable { checked = !checked; setter(checked) }.padding(vertical = 4.dp), verticalAlignment = Alignment.CenterVertically) {
                Text(label, style = MaterialTheme.typography.bodyMedium, modifier = Modifier.weight(1f))
                Switch(checked = checked, onCheckedChange = null)
            }
        }
        is Number -> {
            var text by remember { mutableStateOf(value.toString()) }
            val isInt = value is Int || value is Long
            OutlinedTextField(
                value = text,
                onValueChange = { t ->
                    text = t
                    if (isInt) t.toLongOrNull()?.let { n -> setter(if (n in Int.MIN_VALUE..Int.MAX_VALUE) n.toInt() else n) }
                    else t.toDoubleOrNull()?.let(setter)
                },
                label = { Text(label) },
                singleLine = true,
                shape = FieldShape,
                keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number),
                textStyle = MaterialTheme.typography.bodyMedium.merge(MonoSmall),
                modifier = Modifier.fillMaxWidth()
            )
        }
        is String -> {
            var text by remember { mutableStateOf(value) }
            OutlinedTextField(
                value = text,
                onValueChange = { t -> text = t; setter(t) },
                label = { Text(label) },
                singleLine = true,
                shape = FieldShape,
                textStyle = MaterialTheme.typography.bodyMedium.merge(MonoSmall),
                modifier = Modifier.fillMaxWidth()
            )
        }
        else -> InfoRow(label, value?.toString() ?: "—")
    }
}

@Composable
private fun Group(label: String, depth: Int, content: @Composable ColumnScope.() -> Unit) {
    var open by remember { mutableStateOf(depth == 0) }
    Column(Modifier.fillMaxWidth().padding(start = if (depth > 1) 8.dp else 0.dp)) {
        Row(
            Modifier.fillMaxWidth().clip(FieldShape).clickable { open = !open }.padding(vertical = 8.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            Icon(if (open) Icons.Rounded.ExpandLess else Icons.Rounded.ExpandMore, contentDescription = null)
            Spacer(Modifier.width(6.dp))
            Text(label, style = MaterialTheme.typography.titleMedium)
        }
        if (open) Column(Modifier.padding(start = 12.dp), verticalArrangement = Arrangement.spacedBy(6.dp), content = content)
    }
}

// =============================== Peças de interface ===============================

@Composable
private fun SettingsScaffold(title: String, onBack: () -> Unit, content: @Composable ColumnScope.() -> Unit) {
    BackHandler { onBack() }
    Column(Modifier.fillMaxSize().statusBarsPadding().navigationBarsPadding().imePadding()) {
        Row(Modifier.padding(horizontal = 4.dp, vertical = 4.dp), verticalAlignment = Alignment.CenterVertically) {
            IconButton(onClick = onBack) { Icon(Icons.AutoMirrored.Rounded.ArrowBack, contentDescription = "Voltar") }
            Text(title, style = MaterialTheme.typography.titleLarge, maxLines = 1, overflow = TextOverflow.Ellipsis)
        }
        Column(
            Modifier.fillMaxSize().verticalScroll(rememberScrollState()).padding(horizontal = 16.dp, vertical = 8.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp),
            content = content
        )
    }
}

@Composable
private fun MenuCard(content: @Composable ColumnScope.() -> Unit) {
    OutlinedCard(padding = PaddingValues(vertical = 4.dp), content = content)
}

@Composable
private fun MenuRow(
    icon: ImageVector,
    title: String,
    subtitle: String,
    enabled: Boolean = true,
    danger: Boolean = false,
    onClick: () -> Unit
) {
    Row(
        Modifier
            .fillMaxWidth()
            .clickable(enabled = enabled, onClick = onClick)
            .padding(horizontal = 12.dp, vertical = 10.dp),
        verticalAlignment = Alignment.CenterVertically
    ) {
        CircleIcon(
            icon,
            size = 44.dp,
            container = MaterialTheme.colorScheme.surfaceContainerHigh,
            content = if (danger) MaterialTheme.colorScheme.error else MaterialTheme.colorScheme.onSurface
        )
        Column(Modifier.weight(1f).padding(horizontal = 12.dp)) {
            Text(
                title,
                style = MaterialTheme.typography.titleMedium,
                color = when {
                    danger -> MaterialTheme.colorScheme.error
                    enabled -> MaterialTheme.colorScheme.onSurface
                    else -> MaterialTheme.colorScheme.outline
                }
            )
            if (subtitle.isNotBlank()) {
                Text(subtitle, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
            }
        }
        Icon(Icons.AutoMirrored.Rounded.KeyboardArrowRight, contentDescription = null, tint = MaterialTheme.colorScheme.outline)
    }
}

@Composable
private fun SectionLabel(text: String) {
    Text(text, style = MaterialTheme.typography.titleMedium, color = MaterialTheme.colorScheme.primary, modifier = Modifier.padding(top = 8.dp))
}

@Composable
private fun ErrorText(text: String) {
    Text(text, color = MaterialTheme.colorScheme.error, style = MaterialTheme.typography.bodyMedium)
}

@Composable
private fun InfoRow(label: String, value: String) {
    Row(Modifier.fillMaxWidth().padding(vertical = 6.dp)) {
        Text(label, style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant, modifier = Modifier.weight(1f))
        Text(value, style = MaterialTheme.typography.bodyMedium.merge(MonoSmall), modifier = Modifier.weight(1.3f))
    }
}

@Composable
private fun SwitchLine(title: String, description: String, initial: Boolean, onChange: (Boolean) -> Unit) {
    var checked by remember { mutableStateOf(initial) }
    TonalCard(padding = PaddingValues(horizontal = 16.dp, vertical = 12.dp)) {
        Row(
            Modifier.fillMaxWidth().clickable { checked = !checked; onChange(checked) },
            verticalAlignment = Alignment.CenterVertically
        ) {
            Column(Modifier.weight(1f)) {
                Text(title, style = MaterialTheme.typography.titleMedium)
                if (description.isNotBlank()) {
                    Text(description, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                }
            }
            Switch(checked = checked, onCheckedChange = null)
        }
    }
}

/** Campo booleano (true/false). */
@Composable
private fun BoolSwitch(o: JSONObject, k: String, title: String, description: String = "") {
    if (!o.has(k)) return
    SwitchLine(title, description, o.optBoolean(k)) { o.put(k, it) }
}

/** Campo 0/1 numérico. */
@Composable
private fun IntSwitch(o: JSONObject, k: String, title: String, description: String = "") {
    if (!o.has(k)) return
    SwitchLine(title, description, o.optInt(k) != 0) { o.put(k, if (it) 1 else 0) }
}

/** Campo "0x00000001" / "0x00000000". */
@Composable
private fun HexSwitch(o: JSONObject, k: String, title: String, description: String = "") {
    if (!o.has(k)) return
    SwitchLine(title, description, (CameraControls.hexInt(o.optString(k)) ?: 0) != 0) {
        o.put(k, CameraControls.hex(if (it) 1 else 0))
    }
}

/** "Enable" do jeito que a câmera usa (true/false ou 1/0). */
@Composable
private fun EnableSwitch(o: JSONObject, title: String, description: String = "") {
    if (!o.has("Enable")) return
    SwitchLine(title, description, CameraControls.enabled(o)) { CameraControls.setEnabled(o, it) }
}

@Composable
private fun SliderRow(title: String, description: String, initial: Int, range: IntRange, onChange: (Int) -> Unit) {
    var value by remember { mutableFloatStateOf(initial.coerceIn(range.first, range.last).toFloat()) }
    TonalCard(padding = PaddingValues(horizontal = 16.dp, vertical = 12.dp)) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Column(Modifier.weight(1f)) {
                Text(title, style = MaterialTheme.typography.titleMedium)
                if (description.isNotBlank()) {
                    Text(description, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                }
            }
            Text(value.toInt().toString(), style = MaterialTheme.typography.titleMedium, color = MaterialTheme.colorScheme.primary)
        }
        Slider(
            value = value,
            onValueChange = { value = it },
            onValueChangeFinished = { onChange(value.toInt()) },
            valueRange = range.first.toFloat()..range.last.toFloat(),
            steps = if (range.last - range.first in 2..20) range.last - range.first - 1 else 0
        )
    }
}

@Composable
private fun ChoiceRow(title: String, options: List<Pair<String, String>>, selected: String, onSelect: (String) -> Unit) {
    var current by remember { mutableStateOf(selected) }
    val known = options.any { it.first == current }
    val list = if (known) options else options + (current to current)
    TonalCard(padding = PaddingValues(horizontal = 16.dp, vertical = 12.dp)) {
        Text(title, style = MaterialTheme.typography.titleMedium)
        Spacer(Modifier.height(8.dp))
        PillTabs(list.map { it.second }, list.indexOfFirst { it.first == current }.coerceAtLeast(0), { i ->
            current = list[i].first
            onSelect(current)
        })
    }
}

@Composable
private fun NumberField(label: String, initial: Int, onChange: (Int) -> Unit) {
    var text by remember { mutableStateOf(initial.toString()) }
    OutlinedTextField(
        value = text,
        onValueChange = { t -> text = t.filter(Char::isDigit).take(6); text.toIntOrNull()?.let(onChange) },
        label = { Text(label) },
        singleLine = true,
        shape = FieldShape,
        keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number),
        modifier = Modifier.fillMaxWidth()
    )
}

@Composable
private fun SaveButton(saving: Boolean, onClick: () -> Unit) {
    Button(onClick = onClick, enabled = !saving, modifier = Modifier.fillMaxWidth().heightIn(min = 48.dp)) {
        if (saving) {
            CircularProgressIndicator(Modifier.size(18.dp), strokeWidth = 2.dp, color = MaterialTheme.colorScheme.onPrimary)
            Spacer(Modifier.width(8.dp))
        }
        Text(if (saving) "Salvando…" else "Salvar na câmera")
    }
    Spacer(Modifier.height(16.dp))
}

private fun number(v: Any?): Long = when (v) {
    is Number -> v.toLong()
    is String -> v.removePrefix("0x").removePrefix("0X").toLongOrNull(16) ?: v.toLongOrNull() ?: 0L
    else -> 0L
}

/** Espaço em MB → "12,3 GB". */
private fun gb(mb: Long): String = if (mb >= 1024) String.format(java.util.Locale("pt", "BR"), "%.1f GB", mb / 1024.0) else "$mb MB"

/** Resultado de um "Salvar" conferido: tudo aceito, parte recusada ou erro. */
private fun toastResult(context: android.content.Context, r: Result<Boolean>, okText: String = "Salvo na câmera") {
    val text = when {
        r.isFailure -> "Erro: ${r.exceptionOrNull()?.message}"
        r.getOrDefault(false) -> okText
        else -> "A câmera não aceitou parte das mudanças (valor fora do limite dela). Os valores atuais foram recarregados."
    }
    Toast.makeText(context, text, Toast.LENGTH_LONG).show()
}


// ======================= Controle PTZ =======================

@Composable
private fun PtzSettingsPage(camera: Camera, onBack: () -> Unit) {
    SettingsScaffold(t("Controle PTZ"), onBack) {
        SliderRow(
            t("Velocidade"),
            t("Quanto a câmera gira a cada toque. O padrão é a metade (4)."),
            camera.ptzSpeed, 1..8
        ) { v -> App.cameras.get(camera.id)?.let { App.cameras.upsert(it.copy(ptzSpeed = v)) } }
        SwitchLine(t("Zoom óptico da câmera"), t("Ligue só se a câmera tiver lente com zoom motorizado. Desligado, o + e o − aproximam a imagem."), camera.opticalZoom) { on ->
            App.cameras.get(camera.id)?.let { App.cameras.upsert(it.copy(opticalZoom = on)) }
        }
        SwitchLine(t("Inverter esquerda/direita"), t("Se a câmera girar para o lado contrário da seta"), camera.ptzInvertX) { on ->
            App.cameras.get(camera.id)?.let { App.cameras.upsert(it.copy(ptzInvertX = on)) }
        }
        SwitchLine(t("Inverter cima/baixo"), t("Para câmeras instaladas de cabeça para baixo"), camera.ptzInvertY) { on ->
            App.cameras.get(camera.id)?.let { App.cameras.upsert(it.copy(ptzInvertY = on)) }
        }
        InfoRow(t("Posições salvas"), if (camera.presets.isEmpty()) t("Nenhuma") else camera.presets.joinToString(", "))
        Text(
            t("As posições são criadas e excluídas na tela da câmera, no bloco Posições."),
            style = MaterialTheme.typography.bodySmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant
        )
    }
}

// ======================= Acesso fora de casa =======================

@Composable
private fun RemotePage(camera: Camera, onBack: () -> Unit) {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    var host by remember(camera.id) { mutableStateOf(camera.remoteHost) }
    var netipPort by remember(camera.id) { mutableStateOf(camera.remoteNetipPort.toString()) }
    var rtspPort by remember(camera.id) { mutableStateOf(camera.remoteRtspPort.toString()) }
    var working by remember { mutableStateOf(false) }
    var message by remember { mutableStateOf("") }
    val routes by com.odorizzi.olhovivo.net.Reach.routes.collectAsState()
    val native = NetipPool.likely(camera)

    SettingsScaffold(t("Acesso fora de casa"), onBack) {
        Text(
            if (camera.hasRemote) t("Ligado. Agora o app está usando: %s",
                if (routes[camera.id] == com.odorizzi.olhovivo.net.Route.REMOTE) t("endereço de fora de casa") else t("rede de casa"))
            else t("Desligado: a câmera só abre na rede de casa (ou por VPN como o Tailscale)."),
            style = MaterialTheme.typography.bodyMedium
        )
        SectionLabel(t("Automático (UPnP)"))
        Text(
            t("Esteja no Wi-Fi de casa. O app abre as portas no roteador e guarda o endereço público da sua casa; ele se atualiza sozinho quando você está em casa."),
            style = MaterialTheme.typography.bodySmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant
        )
        Button(
            onClick = {
                working = true
                message = ""
                scope.launch {
                    val r = runCatching { com.odorizzi.olhovivo.net.RemoteAccess.setupAutomatic(camera) }
                    working = false
                    r.onSuccess { res ->
                        host = res.camera.remoteHost
                        netipPort = res.camera.remoteNetipPort.toString()
                        rtspPort = res.camera.remoteRtspPort.toString()
                        message = res.warning.ifBlank { t("Pronto! Teste desligando o Wi-Fi do celular.") }
                    }.onFailure { message = it.message ?: t("Não foi possível configurar") }
                }
            },
            enabled = !working,
            modifier = Modifier.fillMaxWidth().heightIn(min = 48.dp)
        ) { Text(if (working) t("Configurando…") else t("Configurar automático")) }
        if (message.isNotBlank()) Text(message, style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.primary)

        SectionLabel(t("Manual"))
        Text(
            t("Se você já abriu as portas no roteador ou usa DDNS (ex.: minhacasa.ddns.net), preencha aqui."),
            style = MaterialTheme.typography.bodySmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant
        )
        OutlinedTextField(
            value = host, onValueChange = { host = it.trim() },
            label = { Text(t("Endereço externo (IP público ou DDNS)")) },
            singleLine = true, shape = FieldShape, modifier = Modifier.fillMaxWidth()
        )
        if (native) {
            OutlinedTextField(
                value = netipPort, onValueChange = { netipPort = it.filter(Char::isDigit).take(5) },
                label = { Text(t("Porta externa do protocolo nativo (câmera: %d)", camera.netipPort)) },
                singleLine = true, shape = FieldShape,
                keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number),
                modifier = Modifier.fillMaxWidth()
            )
        }
        OutlinedTextField(
            value = rtspPort, onValueChange = { rtspPort = it.filter(Char::isDigit).take(5) },
            label = { Text(t("Porta externa RTSP (câmera: %d)", camera.rtspPort)) },
            singleLine = true, shape = FieldShape,
            keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number),
            modifier = Modifier.fillMaxWidth()
        )
        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            Button(onClick = {
                App.cameras.get(camera.id)?.let {
                    App.cameras.upsert(it.copy(
                        remoteHost = host,
                        remoteNetipPort = netipPort.toIntOrNull() ?: 34567,
                        remoteRtspPort = rtspPort.toIntOrNull() ?: 554,
                        remoteAuto = false
                    ))
                }
                com.odorizzi.olhovivo.net.Reach.invalidate()
                Toast.makeText(context, t("Salvo"), Toast.LENGTH_SHORT).show()
            }, enabled = host.isNotBlank(), modifier = Modifier.weight(1f)) { Text(t("Salvar")) }
            if (camera.hasRemote) {
                TextButton(onClick = {
                    scope.launch {
                        com.odorizzi.olhovivo.net.RemoteAccess.disable(camera)
                        host = ""
                        message = t("Acesso fora de casa desligado")
                    }
                }) { Text(t("Desligar"), color = MaterialTheme.colorScheme.error) }
            }
        }
        Text(
            t("Dica: o Tailscale é a opção mais segura e funciona mesmo quando a operadora usa CGNAT. Veja em Ajustes → Acesso fora de casa."),
            style = MaterialTheme.typography.bodySmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant
        )
    }
}

/** Nomes das resoluções da Xiongmai, na ordem dos bits da máscara da câmera. */
private val XM_RESOLUTIONS = listOf(
    "D1", "HD1", "BCIF", "CIF", "QCIF", "VGA", "QVGA", "SVCD", "QQVGA", "ND1", "650TVL", "720P", "1_3M",
    "UXGA", "1080P", "WUXGA", "2_5M", "3M", "5M", "1080N", "4M", "6M", "8M", "12M", "4K", "720N", "WSVGA",
    "NHD", "3M_N", "4M_N", "5M_N", "4K_N"
)

private fun resolutionName(code: String): String = when (code) {
    "4K", "8M" -> "$code (4K)"
    "5M", "4M", "3M" -> "$code (2K)"
    "1080P", "1080N" -> "$code (Full HD)"
    "720P", "720N" -> "$code (HD)"
    else -> code
}

/** Resoluções que a câmera aceita no fluxo principal (da maior para a menor). */
private fun resolutionsAllowed(ability: Any?): List<String> {
    val enc = (ability as? JSONObject) ?: return emptyList()
    var mask = 0L
    fun scan(o: Any?) {
        when (o) {
            is JSONObject -> o.keys().forEach { k ->
                val v = o.opt(k)
                if (k == "ImageSizePerChannel" || k == "ExImageSizePerChannel" || k == "MaxEncodePowerPerChannel") Unit
                if (k == "ImageSizePerChannel") {
                    val first = (v as? JSONArray)?.opt(0) ?: v
                    val n = first.toString().removePrefix("0x").removePrefix("0X")
                    runCatching { mask = mask or n.toLong(16) }
                } else scan(v)
            }
            is JSONArray -> (0 until o.length()).forEach { scan(o.opt(it)) }
        }
    }
    scan(enc)
    if (mask == 0L) return emptyList()
    val order = listOf("4K", "8M", "6M", "5M", "4M", "3M", "2_5M", "1080P", "1080N", "720P", "D1")
    val bits = XM_RESOLUTIONS.filterIndexed { i, _ -> mask and (1L shl i) != 0L }
    return order.filter { it in bits }
}
