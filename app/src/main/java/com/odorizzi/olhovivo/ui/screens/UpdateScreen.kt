package com.odorizzi.olhovivo.ui.screens

import android.content.Context
import android.content.Intent
import android.net.Uri
import android.provider.Settings
import android.text.format.DateUtils
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.OpenInNew
import androidx.compose.material.icons.rounded.Download
import androidx.compose.material.icons.rounded.ErrorOutline
import androidx.compose.material.icons.rounded.NewReleases
import androidx.compose.material.icons.rounded.Sync
import androidx.compose.material.icons.rounded.Verified
import androidx.compose.material3.Button
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.FilledTonalButton
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.dp
import com.odorizzi.olhovivo.App
import com.odorizzi.olhovivo.ui.components.CircleIcon
import com.odorizzi.olhovivo.ui.components.OutlinedCard
import com.odorizzi.olhovivo.ui.components.SectionTitle
import com.odorizzi.olhovivo.ui.components.SwitchRow
import com.odorizzi.olhovivo.ui.theme.MonoSmall
import com.odorizzi.olhovivo.ui.theme.SuccessGreen
import com.odorizzi.olhovivo.update.InstallFailure
import com.odorizzi.olhovivo.update.InstallState
import com.odorizzi.olhovivo.update.UpdateChecker
import com.odorizzi.olhovivo.update.UpdateError
import com.odorizzi.olhovivo.update.UpdateInfo
import com.odorizzi.olhovivo.update.UpdateInstaller
import com.odorizzi.olhovivo.update.UpdateManager
import com.odorizzi.olhovivo.update.UpdatePrefs
import kotlinx.coroutines.Job
import kotlinx.coroutines.launch

@Composable
fun UpdateScreen(modifier: Modifier = Modifier) {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    val state by UpdateManager.state.collectAsState()
    val install by UpdateInstaller.state.collectAsState()
    val prefs = remember { UpdatePrefs(context) }
    var autoCheck by remember { mutableStateOf(prefs.autoCheck) }
    var wifiOnly by remember { mutableStateOf(prefs.wifiOnly) }
    var notify by remember { mutableStateOf(prefs.notify) }
    var permissionHint by remember { mutableStateOf(false) }
    var job by remember { mutableStateOf<Job?>(null) }
    val installed = remember { UpdateChecker.installedVersion(context) }
    val lastCheck = prefs.lastCheck

    Column(
        modifier = modifier
            .verticalScroll(rememberScrollState())
            .padding(16.dp),
        verticalArrangement = Arrangement.spacedBy(16.dp)
    ) {
        // Situação atual
        OutlinedCard {
            val available = state.available
            Row(horizontalArrangement = Arrangement.spacedBy(16.dp)) {
                CircleIcon(if (available != null) Icons.Rounded.NewReleases else Icons.Rounded.Verified, size = 44.dp)
                Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
                    Text(
                        when {
                            state.checking -> "Procurando atualização…"
                            available != null -> "Versão ${available.version} disponível"
                            else -> "Sistema atualizado"
                        },
                        style = MaterialTheme.typography.titleMedium
                    )
                    Text(
                        "v$installed • " + if (lastCheck > 0) "verificado " +
                            DateUtils.getRelativeTimeSpanString(lastCheck, System.currentTimeMillis(), DateUtils.MINUTE_IN_MILLIS)
                        else "ainda não verificado",
                        style = MonoSmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                }
            }
            Spacer(Modifier.height(16.dp))
            FilledTonalButton(
                onClick = { scope.launch { UpdateManager.check(context, manual = true) } },
                enabled = !state.checking,
                modifier = Modifier.fillMaxWidth().heightIn(min = 44.dp)
            ) {
                if (state.checking) {
                    CircularProgressIndicator(Modifier.size(18.dp), strokeWidth = 2.dp)
                } else {
                    Icon(Icons.Rounded.Sync, contentDescription = null, modifier = Modifier.size(20.dp))
                }
                Spacer(Modifier.width(8.dp))
                Text("Verificar atualizações agora")
            }
            state.error?.let { err ->
                Spacer(Modifier.height(8.dp))
                Text(
                    when (err) {
                        UpdateError.NETWORK, UpdateError.INVALID -> "Não deu para falar com o GitHub. Confira a internet e tente de novo."
                        UpdateError.RATE_LIMIT -> "O GitHub está limitando consultas agora. Tente daqui a alguns minutos."
                        UpdateError.NO_RELEASE -> "Nenhuma versão publicada ainda."
                    },
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.error
                )
            }
            if (state.upToDate) {
                Spacer(Modifier.height(8.dp))
                Text("Você já está na versão mais nova.", style = MaterialTheme.typography.bodySmall, color = SuccessGreen)
            }

            if (available != null) {
                Spacer(Modifier.height(16.dp))
                HorizontalDivider(color = MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.4f))
                Spacer(Modifier.height(12.dp))
                if (available.notes.isNotBlank()) {
                    Text("Novidades", style = MaterialTheme.typography.titleMedium)
                    Spacer(Modifier.height(4.dp))
                    Text(
                        available.notes.take(1200),
                        style = MaterialTheme.typography.bodyMedium,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                    Spacer(Modifier.height(12.dp))
                }
                InstallArea(
                    info = available,
                    install = install,
                    permissionHint = permissionHint,
                    onInstall = {
                        when {
                            !available.canInstallInApp -> openLink(context, available.pageUrl)
                            !UpdateInstaller.canInstall(context) -> {
                                permissionHint = true
                                openInstallPermission(context)
                            }
                            else -> {
                                permissionHint = false
                                if (job?.isActive != true) {
                                    UpdateInstaller.reset()
                                    // No escopo do app: sair da aba não interrompe o download.
                                    job = App.scope.launch { UpdateInstaller.install(context, available) }
                                }
                            }
                        }
                    },
                    onCancel = { job?.cancel() },
                    onContinue = { UpdateInstaller.resumeConfirmation(context) }
                )
                TextButton(onClick = { openLink(context, available.pageUrl) }) {
                    Icon(Icons.AutoMirrored.Rounded.OpenInNew, contentDescription = null, modifier = Modifier.size(18.dp))
                    Spacer(Modifier.width(6.dp))
                    Text("Ver no GitHub")
                }
                Text(
                    "O Android pede sua confirmação antes de instalar. Suas câmeras e configurações continuam como estão.",
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
            }
        }

        SectionTitle("Atualização automática")
        SwitchRow(
            title = "Procurar sozinho",
            description = "Ao abrir o app, no máximo a cada 12 horas.",
            checked = autoCheck,
            onChange = { autoCheck = it; prefs.autoCheck = it }
        )
        SwitchRow(
            title = "Atualizar app no Wi-Fi",
            description = "Só procura e baixa em Wi-Fi, sem gastar dados móveis.",
            checked = wifiOnly,
            enabled = autoCheck,
            onChange = { wifiOnly = it; prefs.wifiOnly = it }
        )
        SwitchRow(
            title = "Avisar por notificação",
            description = "Uma notificação quando sair versão nova.",
            checked = notify,
            onChange = { notify = it; prefs.notify = it }
        )

        SectionTitle("Protocolos incluídos")
        OutlinedCard(padding = androidx.compose.foundation.layout.PaddingValues(0.dp)) {
            listOf(
                "ONVIF Profile S" to "Descoberta, vídeo e PTZ",
                "Intelbras & Xmeye" to "RTSP padrão e busca NETIP",
                "ICSee & Yoosee" to "RTSP local (sem nuvem)",
                "RTSP universal" to "H.264, H.265, AAC e G.711"
            ).forEachIndexed { i, (name, desc) ->
                if (i > 0) HorizontalDivider(color = MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.3f))
                Row(Modifier.padding(16.dp), verticalAlignment = Alignment.CenterVertically) {
                    Column(Modifier.weight(1f)) {
                        Text(name, style = MaterialTheme.typography.titleMedium)
                        Text(desc, style = MonoSmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                    }
                    Surface(shape = CircleShape, color = MaterialTheme.colorScheme.surfaceContainerLowest) {
                        Text(
                            "v$installed",
                            style = MaterialTheme.typography.labelSmall,
                            color = SuccessGreen,
                            modifier = Modifier.padding(horizontal = 8.dp, vertical = 4.dp)
                        )
                    }
                }
            }
        }
        Text(
            "Os protocolos vêm dentro do app: atualizar o OlhoVivo atualiza todos eles.",
            style = MaterialTheme.typography.bodySmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant
        )
        TextButton(onClick = { openLink(context, UpdateChecker.RELEASES_URL) }) {
            Icon(Icons.AutoMirrored.Rounded.OpenInNew, contentDescription = null, modifier = Modifier.size(18.dp))
            Spacer(Modifier.width(6.dp))
            Text("Ver todas as versões no GitHub")
        }
    }
}

@Composable
private fun InstallArea(
    info: UpdateInfo,
    install: InstallState,
    permissionHint: Boolean,
    onInstall: () -> Unit,
    onCancel: () -> Unit,
    onContinue: () -> Unit
) {
    when (install) {
        is InstallState.Downloading -> {
            val total = install.total.takeIf { it > 0 } ?: info.sizeBytes
            val pct = if (total > 0) ((install.downloaded * 100) / total).toInt().coerceIn(0, 100) else 0
            if (total > 0) {
                LinearProgressIndicator(progress = { pct / 100f }, modifier = Modifier.fillMaxWidth().height(6.dp).clip(CircleShape))
            } else {
                LinearProgressIndicator(modifier = Modifier.fillMaxWidth().height(6.dp).clip(CircleShape))
            }
            Row(Modifier.padding(top = 8.dp), verticalAlignment = Alignment.CenterVertically) {
                Text(
                    "Baixando… $pct%",
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    modifier = Modifier.weight(1f)
                )
                TextButton(onClick = onCancel) { Text("Cancelar") }
            }
        }
        is InstallState.AwaitingConfirmation -> if (install.shown) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                CircularProgressIndicator(strokeWidth = 2.dp, modifier = Modifier.size(18.dp))
                Text(
                    "Instalando… confirme na janela do Android.",
                    style = MaterialTheme.typography.bodySmall,
                    modifier = Modifier.weight(1f).padding(start = 10.dp)
                )
                TextButton(onClick = { UpdateInstaller.reset() }) { Text("Tentar de novo") }
            }
        } else {
            Text("Download concluído. Toque em Continuar para instalar.", style = MaterialTheme.typography.bodySmall)
            Spacer(Modifier.height(8.dp))
            Button(onClick = onContinue, modifier = Modifier.fillMaxWidth()) { Text("Continuar") }
        }
        else -> {
            Button(onClick = onInstall, modifier = Modifier.fillMaxWidth().heightIn(min = 44.dp)) {
                Icon(Icons.Rounded.Download, contentDescription = null, modifier = Modifier.size(20.dp))
                Spacer(Modifier.width(8.dp))
                Text(if (info.canInstallInApp) "Baixar e instalar" else "Abrir no GitHub")
            }
            if (install is InstallState.Failed) {
                Row(Modifier.padding(top = 8.dp), horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                    Icon(Icons.Rounded.ErrorOutline, contentDescription = null, tint = MaterialTheme.colorScheme.error, modifier = Modifier.size(18.dp))
                    Text(
                        when (install.kind) {
                            InstallFailure.NETWORK -> "O download falhou. Confira a internet e tente de novo."
                            InstallFailure.STORAGE -> "Sem espaço no aparelho para instalar."
                            InstallFailure.SIGNATURE -> "O Android recusou o APK: ele precisa ter a mesma assinatura do app instalado. Baixe pelo GitHub oficial."
                            InstallFailure.BLOCKED -> "A instalação foi bloqueada pelo aparelho."
                            InstallFailure.NO_APK -> "Esta versão não tem APK anexado."
                            InstallFailure.OTHER -> "A instalação falhou: ${install.detail.ifBlank { "-" }}"
                        },
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.error
                    )
                }
            }
            if (permissionHint) {
                Text(
                    "Permita \"Instalar apps desconhecidos\" para o OlhoVivo, volte e toque em Baixar e instalar de novo.",
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.primary,
                    modifier = Modifier.padding(top = 8.dp)
                )
            }
        }
    }
}

/** Só abre endereços do GitHub. */
fun openLink(context: Context, url: String) {
    if (!UpdateChecker.isTrusted(url)) return
    openAnyLink(context, url)
}

fun openAnyLink(context: Context, url: String) {
    runCatching {
        context.startActivity(Intent(Intent.ACTION_VIEW, Uri.parse(url)).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK))
    }
}

private fun openInstallPermission(context: Context) {
    runCatching {
        context.startActivity(
            Intent(Settings.ACTION_MANAGE_UNKNOWN_APP_SOURCES, Uri.parse("package:${context.packageName}"))
                .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
        )
    }
}
