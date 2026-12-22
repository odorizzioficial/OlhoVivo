package com.odorizzi.olhovivo.ui.screens

import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.PickVisualMediaRequest
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.aspectRatio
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
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.ArrowBack
import androidx.compose.material.icons.rounded.ArrowDropDown
import androidx.compose.material.icons.rounded.CheckCircle
import androidx.compose.material.icons.rounded.CloudUpload
import androidx.compose.material.icons.rounded.ErrorOutline
import androidx.compose.material.icons.rounded.ExpandLess
import androidx.compose.material.icons.rounded.ExpandMore
import androidx.compose.material.icons.rounded.NetworkCheck
import androidx.compose.material.icons.rounded.PhotoLibrary
import androidx.compose.material.icons.rounded.QrCodeScanner
import androidx.compose.material.icons.rounded.Radar
import androidx.compose.material.icons.rounded.Save
import androidx.compose.material.icons.rounded.Visibility
import androidx.compose.material.icons.rounded.VisibilityOff
import androidx.compose.material3.Button
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.FilledTonalButton
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.text.input.VisualTransformation
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.google.mlkit.vision.barcode.BarcodeScanning
import com.google.mlkit.vision.barcode.common.Barcode
import com.google.mlkit.vision.codescanner.GmsBarcodeScannerOptions
import com.google.mlkit.vision.codescanner.GmsBarcodeScanning
import com.google.mlkit.vision.common.InputImage
import com.odorizzi.olhovivo.App
import com.odorizzi.olhovivo.data.Brand
import com.odorizzi.olhovivo.data.Camera
import com.odorizzi.olhovivo.discovery.CameraInput
import com.odorizzi.olhovivo.discovery.CameraResolver
import com.odorizzi.olhovivo.discovery.FoundCamera
import com.odorizzi.olhovivo.discovery.NetworkDiscovery
import com.odorizzi.olhovivo.discovery.QrContent
import com.odorizzi.olhovivo.discovery.QrParser
import com.odorizzi.olhovivo.discovery.ResolveResult
import com.odorizzi.olhovivo.player.LiveStatus
import com.odorizzi.olhovivo.player.LiveVideoSurface
import com.odorizzi.olhovivo.player.rememberLiveStream
import com.odorizzi.olhovivo.ui.components.CircleIcon
import com.odorizzi.olhovivo.ui.components.FieldShape
import com.odorizzi.olhovivo.ui.components.OutlinedCard
import com.odorizzi.olhovivo.ui.components.PillTabs
import com.odorizzi.olhovivo.ui.components.TonalCard
import com.odorizzi.olhovivo.ui.theme.MonoSmall
import com.odorizzi.olhovivo.ui.theme.SuccessGreen
import kotlinx.coroutines.launch
import kotlinx.coroutines.tasks.await

/**
 * Adicionar (ou editar) câmera por três caminhos: busca na rede Wi-Fi,
 * QR Code da etiqueta ou IP manual. Todos terminam no formulário, que testa
 * a conexão, mostra a imagem ao vivo e salva.
 */
@Composable
fun AddCameraScreen(editId: String?, onClose: () -> Unit) {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    val editing = remember(editId) { editId?.let { App.cameras.get(it) } }

    var tab by rememberSaveable { mutableIntStateOf(if (editing != null) 2 else 0) }

    // Formulário
    var name by rememberSaveable { mutableStateOf(editing?.name.orEmpty()) }
    var brand by rememberSaveable { mutableStateOf(editing?.brand ?: Brand.ONVIF) }
    var host by rememberSaveable { mutableStateOf(editing?.host.orEmpty()) }
    var rtspPort by rememberSaveable { mutableStateOf((editing?.rtspPort ?: 554).toString()) }
    var onvifPort by rememberSaveable { mutableStateOf(editing?.onvifPort?.takeIf { it > 0 }?.toString().orEmpty()) }
    var channel by rememberSaveable { mutableStateOf((editing?.channel ?: 1).toString()) }
    var user by rememberSaveable { mutableStateOf(editing?.username ?: "admin") }
    var pass by rememberSaveable { mutableStateOf(editing?.password.orEmpty()) }
    var customUrl by rememberSaveable {
        mutableStateOf(editing?.takeIf { it.brand == Brand.RTSP }?.mainUrl.orEmpty())
    }
    var serial by rememberSaveable { mutableStateOf(editing?.serial.orEmpty()) }
    var lenses by rememberSaveable { mutableIntStateOf(editing?.lenses ?: 0) }
    var showAdvanced by rememberSaveable { mutableStateOf(false) }

    var resolved by remember { mutableStateOf<Camera?>(editing) }
    var note by remember { mutableStateOf("") }
    var testError by remember { mutableStateOf("") }
    var testing by remember { mutableStateOf(false) }

    // Busca na rede
    var scanning by remember { mutableStateOf(false) }
    var progress by remember { mutableFloatStateOf(0f) }
    var found by remember { mutableStateOf<List<FoundCamera>>(emptyList()) }
    var scanned by remember { mutableStateOf(false) }
    var qrMessage by remember { mutableStateOf("") }
    val localIp = remember { NetworkDiscovery.localIpv4(context) }
    val existingHosts = App.cameras.cameras.value.map { it.host }.toSet()

    fun invalidate() {
        resolved = null
        testError = ""
        note = ""
    }

    fun useFound(f: FoundCamera) {
        if (name.isBlank() || name.startsWith("Câmera")) name = f.name
        brand = f.brand
        host = f.ip
        onvifPort = f.onvifPort.takeIf { it > 0 }?.toString().orEmpty()
        if (f.serial.isNotBlank()) serial = f.serial
        if (user.isBlank()) user = f.brand.defaultUser
        invalidate()
        tab = 2
    }

    suspend fun runScan() {
        scanning = true
        progress = 0f
        found = NetworkDiscovery.scan(context) { progress = it }
        scanning = false
        scanned = true
    }

    fun scan() {
        if (scanning) return
        scope.launch { runScan() }
    }

    LaunchedEffect(Unit) { if (editing == null) runScan() }

    fun handleQr(raw: String) {
        qrMessage = ""
        when (val c = QrParser.parse(raw)) {
            is QrContent.RtspUrl -> {
                brand = Brand.RTSP
                customUrl = c.url
                invalidate()
                tab = 2
            }
            is QrContent.Address -> {
                host = c.ip
                invalidate()
                tab = 2
            }
            is QrContent.Serial -> scope.launch {
                qrMessage = "Código ${c.serial} lido. Procurando essa câmera na rede…"
                if (found.isEmpty() && !scanning) runScan()
                val match = found.firstOrNull {
                    it.serial.isNotBlank() && (
                        it.serial.equals(c.serial, ignoreCase = true) ||
                            c.serial.contains(it.serial, ignoreCase = true) ||
                            it.serial.contains(c.serial, ignoreCase = true)
                        )
                }
                if (match != null) {
                    useFound(match)
                    serial = c.serial
                    qrMessage = ""
                } else {
                    if (c.brand != Brand.ONVIF) brand = c.brand
                    serial = c.serial
                    invalidate()
                    qrMessage = "A câmera ${c.serial} não se identificou na rede. Informe o IP dela abaixo (aparece no app antigo ou na lista de aparelhos do roteador)."
                    tab = 2
                }
            }
            is QrContent.CloudShare -> scope.launch {
                val marca = c.brand.protocolLabel
                brand = c.brand
                qrMessage = "Esse QR Code é de compartilhamento da nuvem $marca e não traz o IP da câmera. Procurando câmeras $marca na sua rede…"
                if (!scanning) runScan()
                val sameBrand = found.filter {
                    it.brand == c.brand || (c.brand == Brand.ICSEE && (it.brand == Brand.XMEYE || it.via == "Xmeye"))
                }
                when (sameBrand.size) {
                    1 -> {
                        useFound(sameBrand[0])
                        qrMessage = "Achei a câmera $marca em ${sameBrand[0].ip}. Confira a senha e toque em Testar conexão."
                    }
                    0 -> {
                        invalidate()
                        qrMessage = "Nenhuma câmera $marca respondeu na rede. Digite o IP dela (aparece no app $marca nas informações do dispositivo, ou na lista de aparelhos do roteador)."
                        tab = 2
                    }
                    else -> {
                        qrMessage = "Achei ${sameBrand.size} câmeras $marca na rede. Escolha a sua abaixo."
                        tab = 0
                    }
                }
            }
            is QrContent.Unknown -> qrMessage = "QR Code não reconhecido: ${c.raw.take(60)}"
        }
    }

    val galleryLauncher = rememberLauncherForActivityResult(ActivityResultContracts.PickVisualMedia()) { uri ->
        if (uri != null) scope.launch {
            val raw = runCatching {
                BarcodeScanning.getClient().process(InputImage.fromFilePath(context, uri)).await()
                    .firstOrNull { !it.rawValue.isNullOrBlank() }?.rawValue
            }.getOrNull()
            if (raw == null) qrMessage = "Nenhum QR Code encontrado nessa foto." else handleQr(raw)
        }
    }

    fun openScanner() {
        scope.launch {
            val options = GmsBarcodeScannerOptions.Builder()
                .setBarcodeFormats(Barcode.FORMAT_QR_CODE, Barcode.FORMAT_DATA_MATRIX)
                .enableAutoZoom()
                .build()
            val result = runCatching { GmsBarcodeScanning.getClient(context, options).startScan().await() }
            val raw = result.getOrNull()?.rawValue
            if (raw != null) {
                handleQr(raw)
            } else if (result.exceptionOrNull() !is kotlinx.coroutines.CancellationException && result.isFailure) {
                qrMessage = "Não foi possível abrir o leitor agora. Tente pela galeria ou digite o IP."
            }
        }
    }

    fun test() {
        testing = true
        testError = ""
        note = ""
        scope.launch {
            val r = CameraResolver.resolve(
                CameraInput(
                    id = editing?.id,
                    name = name,
                    brand = brand,
                    host = host,
                    rtspPort = rtspPort.toIntOrNull() ?: 554,
                    onvifPort = onvifPort.toIntOrNull() ?: 0,
                    channel = channel.toIntOrNull()?.coerceAtLeast(1) ?: 1,
                    username = user.trim(),
                    password = pass,
                    customUrl = customUrl,
                    serial = serial
                )
            )
            testing = false
            when (r) {
                is ResolveResult.Ok -> {
                    resolved = r.camera
                    note = r.note
                    if (name.isBlank()) name = r.camera.name
                }
                is ResolveResult.Fail -> testError = r.message
            }
        }
    }

    fun save() {
        val cam = resolved ?: return
        App.cameras.upsert(cam.copy(name = name.trim().ifBlank { cam.name }, lenses = lenses))
        onClose()
    }

    Column(Modifier.fillMaxSize().statusBarsPadding().navigationBarsPadding().imePadding()) {
        // Cabeçalho
        Row(
            modifier = Modifier.padding(horizontal = 8.dp, vertical = 8.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            IconButton(onClick = onClose) {
                Icon(Icons.AutoMirrored.Rounded.ArrowBack, contentDescription = "Voltar para câmeras")
            }
            Column(Modifier.padding(start = 4.dp)) {
                Text(
                    if (editing != null) com.odorizzi.olhovivo.util.t("Editar câmera") else com.odorizzi.olhovivo.util.t("Adicionar dispositivos"),
                    style = MaterialTheme.typography.titleLarge
                )
                Text(
                    "ICSee, Yoosee, Xmeye, Intelbras e ONVIF",
                    style = MaterialTheme.typography.labelSmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
            }
        }

        Column(
            modifier = Modifier
                .fillMaxSize()
                .verticalScroll(rememberScrollState())
                .padding(horizontal = 16.dp, vertical = 8.dp),
            verticalArrangement = Arrangement.spacedBy(16.dp)
        ) {
            PillTabs(
                listOf("Rede Wi-Fi", "QR Code", "IP Manual", "Bluetooth").map { com.odorizzi.olhovivo.util.t(it) },
                tab, { tab = it }
            )

            when (tab) {
                // ---------- Bluetooth (câmera nova, sem Wi-Fi) ----------
                3 -> BluetoothSetup(onConnected = { tab = 0; scan() })
                // ---------- Busca na rede ----------
                0 -> {
                    if (qrMessage.isNotBlank()) Message(qrMessage, error = false)
                    TonalCard {
                        Row(verticalAlignment = Alignment.CenterVertically) {
                            CircleIcon(Icons.Rounded.Radar)
                            Column(Modifier.weight(1f).padding(horizontal = 8.dp)) {
                                Text(
                                    when {
                                        scanning -> "Procurando câmeras…"
                                        found.size == 1 -> "1 câmera na rede"
                                        else -> "${found.size} câmeras na rede"
                                    },
                                    style = MaterialTheme.typography.titleMedium
                                )
                                Text(
                                    localIp?.let { "Wi-Fi local • ${it.first}/${it.second}" } ?: "Sem rede Wi-Fi",
                                    style = MaterialTheme.typography.bodyMedium,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant
                                )
                            }
                            OutlinedButton(onClick = { scan() }, enabled = !scanning) { Text("Buscar") }
                        }
                        if (scanning) {
                            Spacer(Modifier.height(12.dp))
                            LinearProgressIndicator(progress = { progress }, modifier = Modifier.fillMaxWidth())
                        }
                    }
                    found.forEach { f ->
                        val added = f.ip in existingHosts
                        OutlinedCard {
                            Row(verticalAlignment = Alignment.CenterVertically) {
                                Column(Modifier.weight(1f)) {
                                    Text(f.name, style = MaterialTheme.typography.titleMedium, maxLines = 1, overflow = TextOverflow.Ellipsis)
                                    Text(
                                        "${f.ip} • ${f.via}" + if (f.serial.isNotBlank()) " • ${f.serial}" else "",
                                        style = MonoSmall,
                                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                                        maxLines = 1,
                                        overflow = TextOverflow.Ellipsis
                                    )
                                }
                                Spacer(Modifier.width(8.dp))
                                if (added) {
                                    Text("Adicionada", style = MaterialTheme.typography.labelLarge, color = SuccessGreen)
                                } else {
                                    Button(onClick = { useFound(f) }) { Text("Conectar") }
                                }
                            }
                        }
                    }
                    if (scanned && !scanning && found.isEmpty()) {
                        Text(
                            "Nenhuma câmera respondeu. Confira se o celular está no mesmo Wi-Fi das câmeras (não na rede de visitantes) ou use o IP manual.",
                            style = MaterialTheme.typography.bodyMedium,
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                    }
                }

                // ---------- QR Code ----------
                1 -> {
                    Surface(
                        shape = RoundedCornerShape(24.dp),
                        color = MaterialTheme.colorScheme.inverseSurface,
                        modifier = Modifier.fillMaxWidth().clickable { openScanner() }
                    ) {
                        Column(
                            Modifier.padding(24.dp).heightIn(min = 220.dp),
                            horizontalAlignment = Alignment.CenterHorizontally,
                            verticalArrangement = Arrangement.spacedBy(16.dp, Alignment.CenterVertically)
                        ) {
                            Column(
                                Modifier
                                    .size(176.dp)
                                    .border(2.dp, MaterialTheme.colorScheme.inversePrimary, RoundedCornerShape(24.dp)),
                                horizontalAlignment = Alignment.CenterHorizontally,
                                verticalArrangement = Arrangement.Center
                            ) {
                                Icon(
                                    Icons.Rounded.QrCodeScanner,
                                    contentDescription = null,
                                    tint = MaterialTheme.colorScheme.inversePrimary,
                                    modifier = Modifier.size(48.dp)
                                )
                                Spacer(Modifier.height(4.dp))
                                Text(
                                    "Toque para ler o QR Code",
                                    style = MaterialTheme.typography.labelSmall,
                                    color = MaterialTheme.colorScheme.inverseOnSurface
                                )
                            }
                            Text(
                                "Leia a etiqueta na base da câmera Intelbras, ICSee, Yoosee ou Xmeye.",
                                style = MaterialTheme.typography.bodyMedium,
                                color = MaterialTheme.colorScheme.inverseOnSurface.copy(alpha = 0.8f),
                                textAlign = TextAlign.Center
                            )
                        }
                    }
                    FilledTonalButton(
                        onClick = {
                            galleryLauncher.launch(PickVisualMediaRequest(ActivityResultContracts.PickVisualMedia.ImageOnly))
                        },
                        modifier = Modifier.fillMaxWidth().heightIn(min = 48.dp)
                    ) {
                        Icon(Icons.Rounded.PhotoLibrary, contentDescription = null, modifier = Modifier.size(20.dp))
                        Spacer(Modifier.width(8.dp))
                        Text("Escolher QR Code da galeria")
                    }
                    if (scanning) LinearProgressIndicator(progress = { progress }, modifier = Modifier.fillMaxWidth())
                    if (qrMessage.isNotBlank()) Message(qrMessage, error = false)
                }

                // ---------- Formulário ----------
                else -> {
                    if (qrMessage.isNotBlank()) Message(qrMessage, error = false)

                    Field("Nome da câmera", name, { name = it }, placeholder = "Ex: Corredor Lateral")
                    BrandSelector(brand) {
                        brand = it
                        if (user.isBlank() || user == "admin") user = it.defaultUser
                        invalidate()
                    }

                    if (brand == Brand.RTSP) {
                        Field(
                            "URL RTSP", customUrl, { customUrl = it; invalidate() },
                            placeholder = "rtsp://192.168.1.108:554/stream1",
                            keyboard = KeyboardType.Uri,
                            mono = true
                        )
                    } else {
                        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                            Field(
                                "Endereço IP ou Host", host, { host = it; invalidate() },
                                placeholder = "192.168.1.108", keyboard = KeyboardType.Uri, mono = true,
                                modifier = Modifier.weight(2f)
                            )
                            Field(
                                "Porta", rtspPort, { rtspPort = it.filter(Char::isDigit).take(5); invalidate() },
                                placeholder = "554", keyboard = KeyboardType.Number, mono = true,
                                modifier = Modifier.weight(1f)
                            )
                        }
                    }

                    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        Field("Usuário", user, { user = it; invalidate() }, placeholder = "admin", modifier = Modifier.weight(1f))
                        PasswordField(pass, { pass = it; invalidate() }, Modifier.weight(1f))
                    }
                    Text(
                        brandHint(brand),
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )

                    if (brand != Brand.RTSP) {
                        TextButton(onClick = { showAdvanced = !showAdvanced }) {
                            Icon(if (showAdvanced) Icons.Rounded.ExpandLess else Icons.Rounded.ExpandMore, contentDescription = null)
                            Spacer(Modifier.width(4.dp))
                            Text("Opções avançadas")
                        }
                        if (showAdvanced) {
                            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                                Field(
                                    "Porta ONVIF", onvifPort, { onvifPort = it.filter(Char::isDigit).take(5); invalidate() },
                                    placeholder = "auto", keyboard = KeyboardType.Number, mono = true,
                                    modifier = Modifier.weight(1f)
                                )
                                Field(
                                    "Canal (DVR/NVR)", channel, { channel = it.filter(Char::isDigit).take(3); invalidate() },
                                    placeholder = "1", keyboard = KeyboardType.Number, mono = true,
                                    modifier = Modifier.weight(1f)
                                )
                            }
                        }
                    }

                    Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                        Text(
                            "Lentes da câmera",
                            style = MaterialTheme.typography.labelSmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                            modifier = Modifier.padding(start = 4.dp)
                        )
                        PillTabs(listOf("Automático", "1 lente", "2 lentes"), lenses, { lenses = it })
                        if (lenses == 0) {
                            Text(
                                "O app percebe sozinho as câmeras de duas lentes (imagens uma sobre a outra).",
                                style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant
                            )
                        }
                    }

                    // Prévia ao vivo depois do teste
                    resolved?.let { cam -> Preview(cam, note) }
                    if (testError.isNotBlank()) Message(testError, error = true)

                    if (resolved == null) {
                        Button(
                            onClick = { test() },
                            enabled = !testing && (if (brand == Brand.RTSP) customUrl.isNotBlank() else host.isNotBlank()),
                            modifier = Modifier.fillMaxWidth().heightIn(min = 48.dp)
                        ) {
                            if (testing) {
                                CircularProgressIndicator(Modifier.size(20.dp), strokeWidth = 2.dp, color = MaterialTheme.colorScheme.onPrimary)
                                Spacer(Modifier.width(8.dp))
                                Text("Testando conexão…")
                            } else {
                                Icon(Icons.Rounded.NetworkCheck, contentDescription = null, modifier = Modifier.size(20.dp))
                                Spacer(Modifier.width(8.dp))
                                Text("Testar conexão")
                            }
                        }
                    } else {
                        Button(onClick = { save() }, modifier = Modifier.fillMaxWidth().heightIn(min = 48.dp)) {
                            Icon(
                                Icons.Rounded.Save,
                                contentDescription = null,
                                modifier = Modifier.size(20.dp)
                            )
                            Spacer(Modifier.width(8.dp))
                            Text("Salvar câmera")
                        }
                        TextButton(onClick = { test() }, enabled = !testing, modifier = Modifier.align(Alignment.CenterHorizontally)) {
                            Text(if (testing) "Testando…" else "Testar de novo")
                        }
                    }
                    Spacer(Modifier.height(24.dp))
                }
            }
        }
    }
}

private fun brandHint(brand: Brand): String = when (brand) {
    Brand.ONVIF -> "O app pergunta à câmera por ONVIF e acha o endereço de vídeo sozinho. Use o mesmo usuário e senha do app da câmera."
    Brand.INTELBRAS -> "Mibo/iM: use a senha do dispositivo (ou o código da etiqueta). Linha VIP: usuário admin e a senha definida na instalação."
    Brand.ICSEE, Brand.XMEYE -> "Usuário admin e a senha do aparelho (em branco de fábrica). O ONVIF dessas câmeras fica na porta 8899."
    Brand.YOOSEE -> "Usuário admin e a senha de visitante/RTSP definida no app Yoosee (Configurações > Segurança)."
    Brand.HIKVISION -> "Usuário admin e a senha do aparelho (no EZVIZ, o código de verificação da etiqueta)."
    Brand.TAPO -> "Crie uma \"Conta da câmera\" no app Tapo (Configurações avançadas) e use esse usuário e senha aqui."
    Brand.RTSP -> "Cole o endereço RTSP completo. Usuário e senha podem ir na URL ou nos campos ao lado."
}

@Composable
private fun Field(
    label: String,
    value: String,
    onChange: (String) -> Unit,
    modifier: Modifier = Modifier.fillMaxWidth(),
    placeholder: String = "",
    keyboard: KeyboardType = KeyboardType.Text,
    mono: Boolean = false
) {
    OutlinedTextField(
        value = value,
        onValueChange = onChange,
        label = { Text(label) },
        placeholder = { Text(placeholder) },
        singleLine = true,
        shape = FieldShape,
        textStyle = if (mono) MaterialTheme.typography.bodyLarge.merge(MonoSmall.copy(fontSize = MaterialTheme.typography.bodyLarge.fontSize))
        else MaterialTheme.typography.bodyLarge,
        keyboardOptions = KeyboardOptions(keyboardType = keyboard),
        modifier = modifier
    )
}

@Composable
private fun PasswordField(value: String, onChange: (String) -> Unit, modifier: Modifier = Modifier) {
    var visible by remember { mutableStateOf(false) }
    OutlinedTextField(
        value = value,
        onValueChange = onChange,
        label = { Text("Senha") },
        singleLine = true,
        shape = FieldShape,
        visualTransformation = if (visible) VisualTransformation.None else PasswordVisualTransformation(),
        keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Password),
        trailingIcon = {
            IconButton(onClick = { visible = !visible }) {
                Icon(
                    if (visible) Icons.Rounded.VisibilityOff else Icons.Rounded.Visibility,
                    contentDescription = if (visible) "Esconder senha" else "Mostrar senha"
                )
            }
        },
        modifier = modifier
    )
}

/** Campo de escolha da marca com aparência de campo de texto. */
@Composable
private fun BrandSelector(selected: Brand, onSelect: (Brand) -> Unit) {
    var open by remember { mutableStateOf(false) }
    Column {
        Text(
            "Protocolo / Fabricante",
            style = MaterialTheme.typography.labelSmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
            modifier = Modifier.padding(start = 4.dp, bottom = 4.dp)
        )
        Box {
            Surface(
                shape = FieldShape,
                color = MaterialTheme.colorScheme.surfaceContainerLowest,
                border = BorderStroke(1.dp, MaterialTheme.colorScheme.outline),
                modifier = Modifier.fillMaxWidth().clickable { open = true }
            ) {
                Row(
                    Modifier.padding(horizontal = 16.dp, vertical = 16.dp),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Text(selected.label, style = MaterialTheme.typography.bodyLarge, modifier = Modifier.weight(1f))
                    Icon(Icons.Rounded.ArrowDropDown, contentDescription = null)
                }
            }
            DropdownMenu(expanded = open, onDismissRequest = { open = false }) {
                Brand.entries.forEach { b ->
                    DropdownMenuItem(
                        text = { Text(b.label) },
                        onClick = {
                            open = false
                            onSelect(b)
                        }
                    )
                }
            }
        }
    }
}

@Composable
private fun Message(text: String, error: Boolean) {
    Surface(
        shape = RoundedCornerShape(16.dp),
        color = if (error) MaterialTheme.colorScheme.errorContainer else MaterialTheme.colorScheme.secondaryContainer
    ) {
        Row(Modifier.padding(12.dp), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            Icon(
                if (error) Icons.Rounded.ErrorOutline else Icons.Rounded.QrCodeScanner,
                contentDescription = null,
                tint = if (error) MaterialTheme.colorScheme.onErrorContainer else MaterialTheme.colorScheme.onSecondaryContainer
            )
            Text(
                text,
                style = MaterialTheme.typography.bodyMedium,
                color = if (error) MaterialTheme.colorScheme.onErrorContainer else MaterialTheme.colorScheme.onSecondaryContainer
            )
        }
    }
}

/** Imagem ao vivo da câmera testada, antes de salvar. */
@Composable
private fun Preview(camera: Camera, note: String) {
    val settings = App.settings.value
    val stream = rememberLiveStream(camera.playUrl(sub = false), settings.rtspTcp, muted = true)
    OutlinedCard(padding = androidx.compose.foundation.layout.PaddingValues(0.dp)) {
        Box(
            Modifier
                .fillMaxWidth()
                .aspectRatio(16f / 9f)
                .background(Color.Black)
        ) {
            LiveVideoSurface(stream, Modifier.fillMaxSize())
            VideoOverlay(stream)
        }
        Row(Modifier.padding(12.dp), verticalAlignment = Alignment.CenterVertically) {
            val ok = stream.status == LiveStatus.LIVE
            Box(
                Modifier
                    .size(10.dp)
                    .background(
                        when (stream.status) {
                            LiveStatus.LIVE -> SuccessGreen
                            LiveStatus.ERROR -> MaterialTheme.colorScheme.error
                            else -> MaterialTheme.colorScheme.outline
                        },
                        CircleShape
                    )
            )
            Spacer(Modifier.width(8.dp))
            Column {
                Text(
                    when (stream.status) {
                        LiveStatus.LIVE -> "Conectado! Imagem chegando."
                        LiveStatus.ERROR -> stream.errorMessage.ifBlank { "Sem imagem" }
                        else -> "Abrindo o vídeo…"
                    },
                    style = MaterialTheme.typography.titleMedium
                )
                if (note.isNotBlank()) {
                    Text(note, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                }
                if (!ok && stream.status == LiveStatus.ERROR) {
                    Text(
                        "Você ainda pode salvar e ajustar depois.",
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                }
            }
            if (ok) {
                Spacer(Modifier.weight(1f))
                Icon(Icons.Rounded.CheckCircle, contentDescription = null, tint = SuccessGreen)
            }
        }
    }
}
