package com.odorizzi.olhovivo.ui.screens

import android.content.Context
import android.content.Intent
import android.net.Uri
import android.os.Build
import android.widget.Toast
import androidx.activity.compose.BackHandler
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.ArrowBack
import androidx.compose.material.icons.automirrored.rounded.KeyboardArrowRight
import androidx.compose.material.icons.rounded.Code
import androidx.compose.material.icons.rounded.Fingerprint
import androidx.compose.material.icons.rounded.Info
import androidx.compose.material.icons.rounded.VolumeUp
import androidx.compose.material.icons.rounded.Shield
import androidx.compose.material.icons.rounded.Backup
import androidx.compose.material.icons.rounded.Language
import androidx.compose.material.icons.rounded.Lock
import androidx.compose.material.icons.rounded.Palette
import androidx.compose.material.icons.rounded.Password
import androidx.compose.material.icons.rounded.PictureInPicture
import androidx.compose.material.icons.rounded.PlayCircle
import androidx.compose.material.icons.rounded.Public
import androidx.compose.material.icons.rounded.SystemUpdate
import androidx.compose.material.icons.rounded.Timer
import androidx.compose.material.icons.rounded.VideoSettings
import androidx.compose.material.icons.rounded.Videocam
import androidx.compose.material.icons.rounded.Wifi
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FilledTonalButton
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.RadioButton
import androidx.compose.material3.SegmentedButton
import androidx.compose.material3.SegmentedButtonDefaults
import androidx.compose.material3.SingleChoiceSegmentedButtonRow
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleEventObserver
import androidx.lifecycle.compose.LocalLifecycleOwner
import com.odorizzi.olhovivo.App
import com.odorizzi.olhovivo.BuildConfig
import com.odorizzi.olhovivo.auth.Biometric
import com.odorizzi.olhovivo.auth.findActivity
import com.odorizzi.olhovivo.data.AppLanguage
import com.odorizzi.olhovivo.data.PreviewMode
import com.odorizzi.olhovivo.data.ThemeMode
import com.odorizzi.olhovivo.floating.Floating
import com.odorizzi.olhovivo.ui.components.ActionRow
import com.odorizzi.olhovivo.ui.components.CircleIcon
import com.odorizzi.olhovivo.ui.components.OutlinedCard
import com.odorizzi.olhovivo.ui.components.SectionTitle
import com.odorizzi.olhovivo.ui.components.SwitchRow
import com.odorizzi.olhovivo.ui.components.TonalCard
import com.odorizzi.olhovivo.update.UpdateChecker
import com.odorizzi.olhovivo.util.t

/**
 * Ajustes do app, em menus: cada assunto abre a sua página.
 * [page]: "lock", "floating", "video", "appearance", "language", "network",
 * "remote", "update", "about". [onCameraPage] abre uma página da câmera
 * (rede ou acesso remoto) nas configurações dela.
 */
@Composable
fun SettingsScreen(
    modifier: Modifier = Modifier,
    page: String?,
    onPage: (String?) -> Unit,
    onCameraPage: (cameraId: String, page: String) -> Unit = { _, _ -> }
) {
    val back = { onPage(null) }
    when (page) {
        "update" -> { SubPage(t("Atualizações"), modifier, back) { UpdateScreen(Modifier.fillMaxSize()) }; return }
        "lock" -> { SubPage(t("Bloqueio do app"), modifier, back) { LockPage() }; return }
        "floating" -> { SubPage(t("Câmera flutuante"), modifier, back) { FloatingSetup() }; return }
        "video" -> { SubPage(t("Vídeo"), modifier, back) { VideoPage() }; return }
        "sound" -> { SubPage(t("Som"), modifier, back) { SoundPage() }; return }
        "appearance" -> { SubPage(t("Aparência"), modifier, back) { AppearancePage() }; return }
        "language" -> { SubPage(t("Idioma"), modifier, back) { LanguagePage() }; return }
        "network" -> {
            SubPage(t("Rede das câmeras"), modifier, back) {
                CameraPickerPage(t("Escolha a câmera para ver e mudar a rede dela (IP, DHCP, Wi-Fi).")) { onCameraPage(it, "rede") }
            }
            return
        }
        "remote" -> {
            SubPage(t("Acesso fora de casa"), modifier, back) {
                RemoteIntroPage { onCameraPage(it, "remoto") }
            }
            return
        }
        "ai" -> { SubPage(t("Vigia com IA"), modifier, back) { com.odorizzi.olhovivo.ui.screens.AiPage() }; return }
        "backup" -> { SubPage(t("Backup"), modifier, back) { BackupPage() }; return }
        "about" -> { SubPage(t("Sobre"), modifier, back) { AboutAppPage() }; return }
    }

    val context = LocalContext.current
    val settings by App.settings.state.collectAsState()
    val floatingOn = rememberFloatingEnabled()

    Column(
        modifier = modifier
            .verticalScroll(rememberScrollState())
            .padding(16.dp),
        verticalArrangement = Arrangement.spacedBy(12.dp)
    ) {
        Text(t("Ajustes"), style = MaterialTheme.typography.headlineSmall)

        OutlinedCard(padding = PaddingValues(0.dp)) {
            MenuLine(Icons.Rounded.Lock, t("Bloqueio do app"),
                if (settings.hasLock) lockSummary(settings.lockDelaySec) else t("Desligado")) { onPage("lock") }
            MenuLine(Icons.Rounded.PictureInPicture, t("Câmera flutuante"),
                if (floatingOn) t("Atalho do volume ligado") else t("Atalhos e janela por cima de outros apps")) { onPage("floating") }
        }
        OutlinedCard(padding = PaddingValues(0.dp)) {
            MenuLine(Icons.Rounded.VideoSettings, t("Vídeo"), t("Qualidade, som, prévia ao vivo")) { onPage("video") }
            MenuLine(Icons.Rounded.VolumeUp, t("Som"), t("Som da câmera %d%% • voz da câmera %d%%", settings.cameraVolume, settings.speakerVolume)) { onPage("sound") }
            MenuLine(Icons.Rounded.Shield, t("Vigia com IA"), aiSummary()) { onPage("ai") }
            MenuLine(Icons.Rounded.Palette, t("Aparência"), t("Tema e cores")) { onPage("appearance") }
            MenuLine(Icons.Rounded.Language, t("Idioma"), settings.language.label) { onPage("language") }
        }
        OutlinedCard(padding = PaddingValues(0.dp)) {
            MenuLine(Icons.Rounded.Wifi, t("Rede das câmeras"), t("IP, DHCP e Wi-Fi de cada câmera")) { onPage("network") }
            MenuLine(Icons.Rounded.Public, t("Acesso fora de casa"), t("Ver as câmeras pelos dados móveis")) { onPage("remote") }
        }
        OutlinedCard(padding = PaddingValues(0.dp)) {
            MenuLine(Icons.Rounded.Backup, t("Backup"), backupSummary()) { onPage("backup") }
            MenuLine(Icons.Rounded.SystemUpdate, t("Atualizações"), t("Versão %s • busca automática no GitHub", BuildConfig.VERSION_NAME)) { onPage("update") }
            MenuLine(Icons.Rounded.Info, t("Sobre"), "OlhoVivo ${BuildConfig.VERSION_NAME}") { onPage("about") }
        }

        Spacer(Modifier.height(16.dp))
        // Canal do YouTube: fora dos menus, embaixo no meio.
        Column(Modifier.fillMaxWidth(), horizontalAlignment = Alignment.CenterHorizontally) {
            TextButton(onClick = { openAnyLink(context, "https://www.youtube.com/@odorizzioficial") }) {
                Icon(Icons.Rounded.PlayCircle, contentDescription = null, modifier = Modifier.size(20.dp))
                Spacer(Modifier.size(8.dp))
                Text(t("Meu canal no YouTube"))
            }
            Text("@odorizzioficial", style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
        }
        Spacer(Modifier.height(16.dp))
    }
}

@Composable
private fun backupSummary(): String {
    val st by com.odorizzi.olhovivo.data.AppBackup.status.collectAsState()
    return when {
        !st.enabled -> t("Automático desligado")
        st.lastAt > 0 -> t("Automático • último %s", java.text.DateFormat.getDateTimeInstance(
            java.text.DateFormat.SHORT, java.text.DateFormat.SHORT).format(java.util.Date(st.lastAt)))
        else -> t("Salvar e restaurar câmeras e ajustes")
    }
}

private fun lockSummary(sec: Int): String =
    if (sec <= 0) t("Ligado • bloqueia na hora") else t("Ligado • bloqueia depois de %d segundos", sec)

@Composable
private fun MenuLine(icon: ImageVector, title: String, subtitle: String, onClick: () -> Unit) {
    Row(
        Modifier
            .fillMaxWidth()
            .clickable(onClick = onClick)
            .padding(horizontal = 16.dp, vertical = 14.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(16.dp)
    ) {
        CircleIcon(icon, size = 40.dp)
        Column(Modifier.weight(1f)) {
            Text(title, style = MaterialTheme.typography.titleMedium)
            if (subtitle.isNotBlank()) {
                Text(subtitle, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
            }
        }
        Icon(Icons.AutoMirrored.Rounded.KeyboardArrowRight, contentDescription = null, tint = MaterialTheme.colorScheme.onSurfaceVariant)
    }
}

@Composable
private fun SubPage(title: String, modifier: Modifier, onBack: () -> Unit, content: @Composable () -> Unit) {
    BackHandler { onBack() }
    Column(modifier) {
        Row(Modifier.padding(horizontal = 4.dp, vertical = 4.dp), verticalAlignment = Alignment.CenterVertically) {
            IconButton(onClick = onBack) { Icon(Icons.AutoMirrored.Rounded.ArrowBack, contentDescription = t("Voltar")) }
            Text(title, style = MaterialTheme.typography.titleLarge)
        }
        HorizontalDivider(color = MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.3f))
        content()
    }
}

@Composable
private fun PageColumn(content: @Composable () -> Unit) {
    Column(
        Modifier
            .fillMaxSize()
            .verticalScroll(rememberScrollState())
            .padding(16.dp),
        verticalArrangement = Arrangement.spacedBy(12.dp)
    ) { content() }
}

// ---------------- Bloqueio ----------------

@Composable
private fun LockPage() {
    val context = LocalContext.current
    val activity = context.findActivity()
    val settings by App.settings.state.collectAsState()
    val biometricAvailable = remember { Biometric.isAvailable(context) }
    var pinDialog by remember { mutableStateOf(false) }
    PageColumn {
        SwitchRow(
            title = t("Digital, rosto ou senha do celular"),
            description = if (biometricAvailable) t("Usa o desbloqueio do próprio Android para abrir o app.")
            else t("Configure um bloqueio de tela no Android para usar."),
            checked = settings.biometricEnabled,
            enabled = biometricAvailable,
            icon = Icons.Rounded.Fingerprint,
            onChange = { on ->
                val act = activity ?: return@SwitchRow
                Biometric.prompt(
                    act,
                    title = if (on) t("Ativar desbloqueio") else t("Desativar desbloqueio"),
                    subtitle = t("Confirme com digital, rosto ou a senha do celular"),
                    onSuccess = { App.settings.update { it.copy(biometricEnabled = on) } }
                )
            }
        )
        OutlinedCard(padding = PaddingValues(0.dp)) {
            ActionRow(
                icon = Icons.Rounded.Password,
                title = if (settings.hasPin) t("Trocar PIN do OlhoVivo") else t("Criar PIN do OlhoVivo"),
                subtitle = if (settings.hasPin) t("PIN de %d números ativo", settings.pinLength) else t("Uma senha só de números, só para este app"),
                onClick = { pinDialog = true }
            )
            if (settings.hasPin) {
                ActionRow(
                    icon = Icons.Rounded.Password,
                    title = t("Remover PIN"),
                    tint = MaterialTheme.colorScheme.error,
                    onClick = {
                        App.settings.clearPin()
                        Toast.makeText(context, t("PIN removido"), Toast.LENGTH_SHORT).show()
                    }
                )
            }
        }
        SwitchRow(
            title = t("Bloquear ao sair do app"),
            description = t("Pede o desbloqueio de novo quando você volta para o app."),
            checked = settings.lockOnLeave,
            enabled = settings.hasLock,
            onChange = { on -> App.settings.update { it.copy(lockOnLeave = on) } }
        )
        TonalCard {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Icon(Icons.Rounded.Timer, contentDescription = null, tint = MaterialTheme.colorScheme.primary)
                Spacer(Modifier.size(8.dp))
                Text(t("Bloquear depois de"), style = MaterialTheme.typography.titleMedium)
            }
            Spacer(Modifier.height(8.dp))
            val options = listOf(0, 10, 15, 30)
            Segmented(
                options.map { if (it == 0) t("Imediato") else "$it s" },
                options.indexOf(settings.lockDelaySec).coerceAtLeast(0),
                enabled = settings.hasLock && settings.lockOnLeave
            ) { i -> App.settings.update { it.copy(lockDelaySec = options[i]) } }
            Spacer(Modifier.height(6.dp))
            Text(
                t("Tempo fora do app até pedir o desbloqueio. O cadeado no topo da tela de câmeras bloqueia na hora."),
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant
            )
        }
    }
    if (pinDialog) PinDialog(onDismiss = { pinDialog = false })
}

/** Criar ou trocar o PIN (4 a 8 números, digitado duas vezes). */
@Composable
private fun PinDialog(onDismiss: () -> Unit) {
    val context = LocalContext.current
    var first by remember { mutableStateOf("") }
    var second by remember { mutableStateOf("") }
    val valid = first.length in 4..8 && first == second
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text(t("PIN do OlhoVivo")) },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                Text(t("De 4 a 8 números. Ele será pedido ao abrir o app."), style = MaterialTheme.typography.bodyMedium)
                OutlinedTextField(
                    value = first,
                    onValueChange = { first = it.filter(Char::isDigit).take(8) },
                    label = { Text(t("Novo PIN")) },
                    singleLine = true,
                    visualTransformation = PasswordVisualTransformation(),
                    keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.NumberPassword),
                    modifier = Modifier.fillMaxWidth()
                )
                OutlinedTextField(
                    value = second,
                    onValueChange = { second = it.filter(Char::isDigit).take(8) },
                    label = { Text(t("Repita o PIN")) },
                    singleLine = true,
                    isError = second.isNotEmpty() && second != first.take(second.length),
                    visualTransformation = PasswordVisualTransformation(),
                    keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.NumberPassword),
                    modifier = Modifier.fillMaxWidth()
                )
            }
        },
        confirmButton = {
            TextButton(enabled = valid, onClick = {
                App.settings.setPin(first)
                Toast.makeText(context, t("PIN salvo"), Toast.LENGTH_SHORT).show()
                onDismiss()
            }) { Text(t("Salvar")) }
        },
        dismissButton = { TextButton(onClick = onDismiss) { Text(t("Cancelar")) } }
    )
}

// ---------------- Câmera flutuante ----------------

/** Todos os jeitos de abrir a câmera flutuante. */
@Composable
private fun FloatingSetup() {
    val context = LocalContext.current
    val enabled = rememberFloatingEnabled()
    val overlay = rememberOverlayAllowed()
    val settings by App.settings.state.collectAsState()
    PageColumn {
        TonalCard {
            Text(t("Como funciona"), style = MaterialTheme.typography.titleMedium)
            Spacer(Modifier.height(6.dp))
            Text(
                t("A câmera fica numa janela por cima de qualquer app: arraste para mover, faça pinça para aumentar ou diminuir (tamanho e posição ficam salvos), dois toques trocam entre SD e HD, e o ✕ fecha."),
                style = MaterialTheme.typography.bodyMedium
            )
        }

        SectionTitle(t("Atalhos"))
        SwitchRow(
            title = t("Volume + e volume − juntos"),
            description = if (enabled) t("Funciona em qualquer tela, até com o app fechado.")
            else t("Precisa ativar o OlhoVivo em Acessibilidade (botão abaixo)."),
            checked = settings.volumeShortcut && enabled,
            onChange = { on ->
                if (on && !enabled) openAccessibility(context)
                App.settings.update { it.copy(volumeShortcut = on) }
            }
        )
        SwitchRow(
            title = t("Continuar flutuando ao sair"),
            description = t("Vendo uma câmera, aperte o botão início do celular: ela continua numa janela flutuante."),
            checked = settings.floatOnLeave,
            onChange = { on ->
                if (on && !Floating.canShow(context)) Floating.requestOverlay(context)
                App.settings.update { it.copy(floatOnLeave = on) }
            }
        )
        OutlinedCard {
            Text(t("Também dá para abrir por:"), style = MaterialTheme.typography.titleSmall)
            Spacer(Modifier.height(6.dp))
            Text(
                "• " + t("Configurações rápidas: puxe a barra de cima, toque no lápis (editar) e arraste o bloco \"Câmera flutuante\" para a lista.") + "\n" +
                    "• " + t("Ícone do app: segure o ícone do OlhoVivo e escolha a câmera.") + "\n" +
                    "• " + t("Tela da câmera: botão de janela no topo.") + "\n" +
                    "• " + t("Lista de câmeras: menu ⋮ → Câmera flutuante."),
                style = MaterialTheme.typography.bodyMedium
            )
            if (Build.VERSION.SDK_INT >= 33) {
                Spacer(Modifier.height(8.dp))
                FilledTonalButton(onClick = { requestTile(context) }) { Text(t("Adicionar bloco nas Configurações rápidas")) }
            }
        }

        SectionTitle(t("Permissões"))
        OutlinedCard {
            Text(
                (if (enabled) "✓ " else "✗ ") + t("Acessibilidade (atalho do volume)"),
                style = MaterialTheme.typography.titleSmall,
                color = if (enabled) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.error
            )
            Text(
                t("O app usa isso só para perceber o atalho e mostrar a janela; não lê nada da sua tela."),
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant
            )
            Spacer(Modifier.height(6.dp))
            Button(onClick = { openAccessibility(context) }, modifier = Modifier.fillMaxWidth().heightIn(min = 44.dp)) {
                Text(if (enabled) t("Abrir Acessibilidade (desligar)") else t("Ativar em Acessibilidade"))
            }
            Text(
                t("Se aparecer \"Configuração restrita\" (Android 13+ com app instalado pelo APK): Configurações → Apps → OlhoVivo → menu ⋮ → \"Permitir configurações restritas\" e tente de novo."),
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant
            )
            Spacer(Modifier.height(12.dp))
            Text(
                (if (overlay) "✓ " else "✗ ") + t("Sobrepor a outros apps (demais atalhos)"),
                style = MaterialTheme.typography.titleSmall,
                color = if (overlay || enabled) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.error
            )
            Text(
                t("Não precisa se a Acessibilidade estiver ligada."),
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant
            )
            if (!overlay) {
                Spacer(Modifier.height(6.dp))
                FilledTonalButton(onClick = { Floating.requestOverlay(context) }, modifier = Modifier.fillMaxWidth()) {
                    Text(t("Permitir sobreposição"))
                }
            }
        }
        Button(
            onClick = { Floating.showPicker(context) },
            enabled = enabled || overlay,
            modifier = Modifier.fillMaxWidth().heightIn(min = 48.dp)
        ) { Text(t("Testar agora")) }
    }
}

private fun openAccessibility(context: Context) {
    runCatching {
        context.startActivity(
            Intent(android.provider.Settings.ACTION_ACCESSIBILITY_SETTINGS).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
        )
    }
}

/** Android 13+: pede para pôr o bloco nas Configurações rápidas. */
private fun requestTile(context: Context) {
    if (Build.VERSION.SDK_INT < 33) return
    runCatching {
        val sbm = context.getSystemService(android.app.StatusBarManager::class.java)
        sbm.requestAddTileService(
            android.content.ComponentName(context, com.odorizzi.olhovivo.floating.FloatingTileService::class.java),
            t("Câmera flutuante"),
            android.graphics.drawable.Icon.createWithResource(context, com.odorizzi.olhovivo.R.drawable.ic_notification),
            context.mainExecutor
        ) { }
    }
}

/** true se o serviço do atalho está ligado (relê ao voltar para o app). */
@Composable
fun rememberFloatingEnabled(): Boolean = rememberOnResume { isFloatingEnabled(it) }

@Composable
private fun rememberOverlayAllowed(): Boolean = rememberOnResume { android.provider.Settings.canDrawOverlays(it) }

@Composable
private fun rememberOnResume(read: (Context) -> Boolean): Boolean {
    val context = LocalContext.current
    var value by remember { mutableStateOf(read(context)) }
    val owner = LocalLifecycleOwner.current
    DisposableEffect(owner) {
        val observer = LifecycleEventObserver { _, e ->
            if (e == Lifecycle.Event.ON_RESUME) value = read(context)
        }
        owner.lifecycle.addObserver(observer)
        onDispose { owner.lifecycle.removeObserver(observer) }
    }
    return value
}

fun isFloatingEnabled(context: Context): Boolean {
    val list = android.provider.Settings.Secure.getString(
        context.contentResolver, android.provider.Settings.Secure.ENABLED_ACCESSIBILITY_SERVICES
    ).orEmpty()
    return list.contains(context.packageName + "/")
}

// ---------------- Vídeo ----------------

@Composable
private fun VideoPage() {
    val settings by App.settings.state.collectAsState()
    PageColumn {
        TonalCard {
            Text(t("Lista de câmeras"), style = MaterialTheme.typography.titleMedium)
            Spacer(Modifier.height(8.dp))
            Segmented(
                listOf(t("Ao vivo"), t("Imagem"), t("Lista")),
                settings.previewMode.ordinal
            ) { i -> App.settings.update { it.copy(previewMode = PreviewMode.entries[i]) } }
            Spacer(Modifier.height(6.dp))
            Text(
                t("Ao vivo: vídeo em todas. Imagem: uma foto atualizada de cada câmera (gasta menos internet). Lista: compacta, com miniaturas."),
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant
            )
        }
        TonalCard {
            Text(t("Câmeras por linha"), style = MaterialTheme.typography.titleMedium)
            Spacer(Modifier.height(8.dp))
            Segmented(listOf(t("1 (grande)"), t("2 (grade)")), settings.gridColumns.coerceIn(1, 2) - 1) { i ->
                App.settings.update { it.copy(gridColumns = i + 1) }
            }
        }
        SwitchRow(
            title = t("Vídeo nativo nas câmeras ICSee/Xmeye"),
            description = t("Usa o mesmo protocolo do app ICSee: abre mais rápido, sem atraso e sem travar ao mover o PTZ."),
            checked = settings.nativeVideo,
            onChange = { on -> App.settings.update { it.copy(nativeVideo = on) } }
        )
        SwitchRow(
            title = t("Lista leve"),
            description = t("Usa o fluxo menor na lista de câmeras. A tela da câmera abre na qualidade máxima."),
            checked = settings.useSubstream,
            onChange = { on -> App.settings.update { it.copy(useSubstream = on) } }
        )
        SwitchRow(
            title = t("RTSP por TCP"),
            description = t("Mais estável no Wi-Fi e evita imagem cinza. Desligue só se a câmera não abrir."),
            checked = settings.rtspTcp,
            onChange = { on -> App.settings.update { it.copy(rtspTcp = on) } }
        )
    }
}

// ---------------- Som ----------------

@Composable
private fun VolumeCard(title: String, description: String, value: Int, onDone: (Int) -> Unit) {
    TonalCard {
        var vol by remember(value) { mutableStateOf(value.toFloat()) }
        Row(verticalAlignment = Alignment.CenterVertically) {
            Text(title, style = MaterialTheme.typography.titleMedium, modifier = Modifier.weight(1f))
            Text("${vol.toInt()}%", style = MaterialTheme.typography.titleMedium, color = MaterialTheme.colorScheme.primary)
        }
        Spacer(Modifier.height(4.dp))
        Text(description, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
        androidx.compose.material3.Slider(
            value = vol,
            onValueChange = { vol = it },
            onValueChangeFinished = { onDone(vol.toInt()) },
            valueRange = 0f..100f,
            steps = 19
        )
    }
}

@Composable
private fun SoundPage() {
    val settings by App.settings.state.collectAsState()
    PageColumn {
        VolumeCard(
            t("Som da câmera no app"),
            t("O que o microfone da câmera capta, tocando no seu celular. 50% é o volume original; acima disso fica mais alto."),
            settings.cameraVolume
        ) { v -> App.settings.update { it.copy(cameraVolume = v) } }
        VolumeCard(
            t("Voz da câmera"),
            t("O alto-falante da própria câmera: a voz que fala \"conectando\", \"Wi-Fi conectado\" e também a sua voz no Falar. Vale para todas as câmeras ICSee/Xmeye."),
            settings.speakerVolume
        ) { v -> App.settings.update { it.copy(speakerVolume = v) } }
        SwitchRow(
            title = t("Começar sem som"),
            description = t("As câmeras abrem mudas; toque no alto-falante para ouvir."),
            checked = settings.startMuted,
            onChange = { on -> App.settings.update { it.copy(startMuted = on) } }
        )
    }
}

// ---------------- Aparência e idioma ----------------

@Composable
private fun AppearancePage() {
    val settings by App.settings.state.collectAsState()
    PageColumn {
        TonalCard {
            Text(t("Tema"), style = MaterialTheme.typography.titleMedium)
            Spacer(Modifier.height(8.dp))
            Segmented(listOf(t("Sistema"), t("Claro"), t("Escuro")), settings.themeMode.ordinal) { i ->
                App.settings.update { it.copy(themeMode = ThemeMode.entries[i]) }
            }
        }
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
            SwitchRow(
                title = t("Cores do papel de parede"),
                description = t("Usa as cores do Material You do seu celular."),
                checked = settings.dynamicColor,
                onChange = { on -> App.settings.update { it.copy(dynamicColor = on) } }
            )
        }
    }
}

@Composable
private fun LanguagePage() {
    val settings by App.settings.state.collectAsState()
    PageColumn {
        OutlinedCard(padding = PaddingValues(vertical = 4.dp)) {
            AppLanguage.entries.forEach { lang ->
                Row(
                    Modifier
                        .fillMaxWidth()
                        .clickable { App.settings.update { it.copy(language = lang) } }
                        .padding(horizontal = 12.dp, vertical = 6.dp),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    RadioButton(selected = settings.language == lang, onClick = { App.settings.update { it.copy(language = lang) } })
                    Text(lang.label, style = MaterialTheme.typography.titleMedium)
                }
            }
        }
        Text(
            t("O português do Brasil é o padrão. Nomes que vêm da própria câmera aparecem como a câmera manda."),
            style = MaterialTheme.typography.bodySmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant
        )
    }
}

// ---------------- Rede e acesso remoto ----------------

@Composable
private fun CameraPickerPage(hint: String, onPick: (String) -> Unit) {
    val cameras by App.cameras.cameras.collectAsState()
    PageColumn {
        Text(hint, style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
        if (cameras.isEmpty()) {
            Text(t("Nenhuma câmera ainda."), style = MaterialTheme.typography.bodyMedium)
        } else {
            OutlinedCard(padding = PaddingValues(0.dp)) {
                cameras.forEach { cam ->
                    MenuLine(Icons.Rounded.Videocam, cam.name, cam.detail) { onPick(cam.id) }
                }
            }
        }
    }
}

@Composable
private fun RemoteIntroPage(onPick: (String) -> Unit) {
    val cameras by App.cameras.cameras.collectAsState()
    val cloudState by com.odorizzi.olhovivo.p2p.Cloud.state.collectAsState()
    val cloudOn = cloudState == com.odorizzi.olhovivo.p2p.Cloud.State.READY
    PageColumn {
        TonalCard {
            Text(t("Ver as câmeras longe de casa"), style = MaterialTheme.typography.titleMedium)
            Spacer(Modifier.height(6.dp))
            Text(
                t("As câmeras ficam na rede de casa. Para ver pelos dados móveis, o celular precisa de um caminho até ela. Escolha uma das duas formas:"),
                style = MaterialTheme.typography.bodyMedium
            )
        }
        CloudP2pCard()
        OutlinedCard {
            Text(t("1. Automático pelo roteador (mais fácil)"), style = MaterialTheme.typography.titleSmall)
            Spacer(Modifier.height(4.dp))
            Text(
                t("Em casa, no Wi-Fi, escolha a câmera abaixo e toque em \"Configurar automático\". O app abre as portas no roteador (UPnP) e guarda o endereço da sua casa. Depois, nos dados móveis, o app troca sozinho para esse endereço."),
                style = MaterialTheme.typography.bodySmall
            )
            Spacer(Modifier.height(4.dp))
            Text(
                t("Não funciona se a operadora usar CGNAT (o app avisa). Abrir portas deixa a câmera visível na internet: use uma senha forte na câmera."),
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant
            )
        }
        OutlinedCard {
            Text(t("2. Tailscale (mais seguro, funciona com CGNAT)"), style = MaterialTheme.typography.titleSmall)
            Spacer(Modifier.height(4.dp))
            Text(
                t("Instale o Tailscale num aparelho que fica sempre em casa (PC, TV box ou celular velho na tomada) e ative \"Subnet router\" com a rede das câmeras (ex.: 192.168.0.0/24). No seu celular, instale o Tailscale e entre na mesma conta. Pronto: o OlhoVivo abre as câmeras pelo IP de casa, sem configurar nada aqui."),
                style = MaterialTheme.typography.bodySmall
            )
        }
        SectionTitle(t("Configurar por câmera"))
        if (cameras.isEmpty()) {
            Text(t("Nenhuma câmera ainda."), style = MaterialTheme.typography.bodyMedium)
        } else {
            OutlinedCard(padding = PaddingValues(0.dp)) {
                cameras.forEach { cam ->
                    MenuLine(
                        Icons.Rounded.Public, cam.name,
                        when {
                            cam.hasRemote -> t("Fora de casa: %s", cam.remoteHost)
                            cloudOn && com.odorizzi.olhovivo.p2p.Cloud.supports(cam) -> t("Fora de casa pela nuvem (nº %s)", cam.serial)
                            com.odorizzi.olhovivo.data.Brand.ICSEE == cam.brand || com.odorizzi.olhovivo.data.Brand.XMEYE == cam.brand ->
                                if (cam.serial.isBlank()) t("Abra a câmera uma vez no Wi-Fi de casa") else t("Só na rede de casa")
                            else -> t("Só na rede de casa")
                        }
                    ) { onPick(cam.id) }
                }
            }
        }
    }
}

/**
 * Nuvem P2P (ICSee/Xmeye): o jeito automático, sem abrir portas. Precisa das
 * chaves grátis de desenvolvedor da JFTech, digitadas uma vez aqui.
 */
@Composable
private fun CloudP2pCard() {
    val context = LocalContext.current
    val state by com.odorizzi.olhovivo.p2p.Cloud.state.collectAsState()
    val saved = remember { com.odorizzi.olhovivo.p2p.Cloud.keys(context) }
    var editing by remember { mutableStateOf(!saved.complete) }
    var uuid by remember { mutableStateOf(saved.uuid) }
    var key by remember { mutableStateOf(saved.key) }
    var secret by remember { mutableStateOf(saved.secret) }
    var moved by remember { mutableStateOf(if (saved.movedCard > 0) saved.movedCard.toString() else "") }
    OutlinedCard {
        Text(t("Automático pela nuvem (ICSee / Xmeye)"), style = MaterialTheme.typography.titleSmall)
        Spacer(Modifier.height(4.dp))
        Text(
            t("Igual ao app ICSee: o app acha a câmera pelo número de série, em qualquer lugar, sem abrir portas e mesmo com CGNAT. O número de série é lido sozinho quando você abre a câmera no Wi-Fi de casa."),
            style = MaterialTheme.typography.bodySmall
        )
        Spacer(Modifier.height(6.dp))
        Text(
            when (state) {
                com.odorizzi.olhovivo.p2p.Cloud.State.READY -> t("Status: ligado, nada para configurar")
                com.odorizzi.olhovivo.p2p.Cloud.State.NO_KEYS -> t("Status: falta colocar as chaves da JFTech")
                com.odorizzi.olhovivo.p2p.Cloud.State.UNSUPPORTED -> t("Status: este celular não é compatível com o SDK da nuvem")
                com.odorizzi.olhovivo.p2p.Cloud.State.ERROR -> t("Status: erro ao iniciar a nuvem, confira as chaves")
            },
            style = MaterialTheme.typography.labelLarge,
            color = if (state == com.odorizzi.olhovivo.p2p.Cloud.State.READY) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.error
        )
        if (editing) {
            Spacer(Modifier.height(6.dp))
            Text(
                t("Crie uma conta grátis em aops.jftech.com, crie um app Android com o pacote com.odorizzi.olhovivo e copie os dados abaixo."),
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant
            )
            androidx.compose.material3.OutlinedTextField(uuid, { uuid = it }, label = { Text("AppUuid") }, singleLine = true, modifier = Modifier.fillMaxWidth())
            androidx.compose.material3.OutlinedTextField(key, { key = it }, label = { Text("AppKey") }, singleLine = true, modifier = Modifier.fillMaxWidth())
            androidx.compose.material3.OutlinedTextField(secret, { secret = it }, label = { Text("AppSecret") }, singleLine = true, modifier = Modifier.fillMaxWidth())
            androidx.compose.material3.OutlinedTextField(
                moved, { moved = it.filter(Char::isDigit) }, label = { Text("MovedCard") }, singleLine = true,
                keyboardOptions = androidx.compose.foundation.text.KeyboardOptions(keyboardType = androidx.compose.ui.text.input.KeyboardType.Number),
                modifier = Modifier.fillMaxWidth()
            )
            Spacer(Modifier.height(6.dp))
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                Button(onClick = {
                    com.odorizzi.olhovivo.p2p.Cloud.saveKeys(
                        com.odorizzi.olhovivo.p2p.Cloud.Keys(uuid, key, secret, moved.toIntOrNull() ?: 0)
                    )
                    com.odorizzi.olhovivo.net.Reach.invalidate()
                    editing = false
                }) { Text(t("Salvar")) }
                TextButton(onClick = {
                    context.startActivity(android.content.Intent(android.content.Intent.ACTION_VIEW, android.net.Uri.parse("https://aops.jftech.com/")))
                }) { Text(t("Abrir site")) }
            }
        } else if (com.odorizzi.olhovivo.BuildConfig.JF_APP_KEY.isBlank()) {
            TextButton(onClick = { editing = true }) { Text(t("Trocar chaves")) }
        }
    }
}

// ---------------- Sobre ----------------

@Composable
private fun AboutAppPage() {
    val context = LocalContext.current
    PageColumn {
        Column(Modifier.fillMaxWidth(), horizontalAlignment = Alignment.CenterHorizontally) {
            CircleIcon(Icons.Rounded.Videocam, size = 72.dp)
            Spacer(Modifier.height(8.dp))
            Text("OlhoVivo", style = MaterialTheme.typography.headlineSmall)
            Text(t("Versão %s", BuildConfig.VERSION_NAME), color = MaterialTheme.colorScheme.onSurfaceVariant)
            Spacer(Modifier.height(6.dp))
            Text(
                t("Grátis, sem anúncios e de código aberto (MIT). Suas câmeras, sem nuvem de terceiros."),
                textAlign = TextAlign.Center,
                style = MaterialTheme.typography.bodyMedium
            )
        }
        OutlinedCard(padding = PaddingValues(0.dp)) {
            ActionRow(
                icon = Icons.Rounded.Code,
                title = t("Código no GitHub"),
                subtitle = "github.com/odorizzioficial/OlhoVivo",
                onClick = { openLink(context, UpdateChecker.REPO_URL) }
            )
            ActionRow(
                icon = Icons.Rounded.Info,
                title = t("Licença"),
                subtitle = "MIT",
                onClick = { openLink(context, UpdateChecker.REPO_URL + "/blob/main/LICENSE") }
            )
            ActionRow(
                icon = Icons.Rounded.Info,
                title = t("Informações do app no Android"),
                subtitle = t("Permissões, armazenamento"),
                onClick = {
                    runCatching {
                        context.startActivity(
                            Intent(android.provider.Settings.ACTION_APPLICATION_DETAILS_SETTINGS, Uri.parse("package:${context.packageName}"))
                                .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
                        )
                    }
                }
            )
        }
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun Segmented(options: List<String>, selected: Int, enabled: Boolean = true, onSelect: (Int) -> Unit) {
    SingleChoiceSegmentedButtonRow(Modifier.fillMaxWidth()) {
        options.forEachIndexed { i, label ->
            SegmentedButton(
                selected = i == selected,
                onClick = { onSelect(i) },
                enabled = enabled,
                shape = SegmentedButtonDefaults.itemShape(index = i, count = options.size)
            ) { Text(label, maxLines = 1) }
        }
    }
}
