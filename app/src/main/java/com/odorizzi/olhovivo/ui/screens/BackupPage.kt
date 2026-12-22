package com.odorizzi.olhovivo.ui.screens

import android.Manifest
import android.content.pm.PackageManager
import android.net.Uri
import android.os.Build
import android.provider.DocumentsContract
import android.widget.Toast
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Backup
import androidx.compose.material.icons.rounded.AccountCircle
import androidx.compose.material.icons.rounded.CheckCircle
import androidx.compose.material.icons.rounded.FolderOpen
import androidx.compose.material.icons.rounded.Restore
import androidx.compose.material.icons.rounded.Save
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.FilledTonalButton
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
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
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.dp
import androidx.core.content.ContextCompat
import com.odorizzi.olhovivo.App
import com.odorizzi.olhovivo.data.AppBackup
import com.odorizzi.olhovivo.ui.components.SwitchRow
import com.odorizzi.olhovivo.ui.components.TonalCard
import com.odorizzi.olhovivo.util.t
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import org.json.JSONObject
import java.text.DateFormat
import java.util.Date

/**
 * Botão "Restaurar backup": abre o seletor de arquivos já na pasta do
 * backup, confere o arquivo, pergunta e restaura (o app reabre sozinho).
 */
@Composable
fun rememberRestoreBackup(): () -> Unit {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    var pending by remember { mutableStateOf<JSONObject?>(null) }

    val picker = rememberLauncherForActivityResult(OpenBackupFile()) { uri: Uri? ->
        if (uri == null) return@rememberLauncherForActivityResult
        scope.launch {
            val json = withContext(Dispatchers.IO) { runCatching { AppBackup.read(context, uri) }.getOrNull() }
            if (json == null) {
                Toast.makeText(context, t("Esse arquivo não é um backup do OlhoVivo"), Toast.LENGTH_LONG).show()
            } else {
                pending = json
            }
        }
    }

    pending?.let { json ->
        val count = AppBackup.cameraCount(json)
        val date = json.optLong("savedAt").takeIf { it > 0 }?.let {
            DateFormat.getDateTimeInstance(DateFormat.SHORT, DateFormat.SHORT).format(Date(it))
        }.orEmpty()
        AlertDialog(
            onDismissRequest = { pending = null },
            icon = { Icon(Icons.Rounded.Restore, contentDescription = null) },
            title = { Text(t("Restaurar backup?")) },
            text = {
                Text(
                    t("Backup de %s com %d câmera(s) e todas as configurações. O que está no app agora será trocado por ele e o app vai reabrir.", date, count)
                )
            },
            confirmButton = {
                Button(onClick = {
                    pending = null
                    scope.launch {
                        val ok = withContext(Dispatchers.IO) {
                            runCatching { AppBackup.restore(context, App.cameras, json) }.isSuccess
                        }
                        if (ok) {
                            Toast.makeText(context, t("Backup restaurado"), Toast.LENGTH_SHORT).show()
                            AppBackup.restartApp(context)
                        } else {
                            Toast.makeText(context, t("Não deu para restaurar esse backup"), Toast.LENGTH_LONG).show()
                        }
                    }
                }) { Text(t("Restaurar")) }
            },
            dismissButton = { TextButton(onClick = { pending = null }) { Text(t("Cancelar")) } }
        )
    }

    return {
        runCatching { picker.launch(arrayOf("*/*")) }.onFailure {
            Toast.makeText(context, t("Nenhum app de arquivos encontrado"), Toast.LENGTH_LONG).show()
        }
    }
}

/** Ajustes > Backup. */
@Composable
fun BackupPage() {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    val status by AppBackup.status.collectAsState()
    val cameras by App.cameras.cameras.collectAsState()
    var saving by remember { mutableStateOf(false) }
    val restore = rememberRestoreBackup()

    val needsPermission = Build.VERSION.SDK_INT < Build.VERSION_CODES.Q &&
        ContextCompat.checkSelfPermission(context, Manifest.permission.WRITE_EXTERNAL_STORAGE) != PackageManager.PERMISSION_GRANTED
    val askPermission = rememberLauncherForActivityResult(ActivityResultContracts.RequestPermission()) { }

    fun saveNow() {
        if (saving) return
        saving = true
        scope.launch {
            val ok = withContext(Dispatchers.IO) { runCatching { AppBackup.saveNow(context, App.cameras) }.getOrDefault(false) }
            saving = false
            Toast.makeText(context, if (ok) t("Backup salvo") else t("Não deu para salvar o backup"), Toast.LENGTH_SHORT).show()
        }
    }

    Column(
        Modifier
            .fillMaxSize()
            .verticalScroll(rememberScrollState())
            .padding(16.dp),
        verticalArrangement = Arrangement.spacedBy(12.dp)
    ) {
        GoogleAccountCard()
        TonalCard {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Icon(
                    if (status.lastAt > 0) Icons.Rounded.CheckCircle else Icons.Rounded.Backup,
                    contentDescription = null,
                    tint = MaterialTheme.colorScheme.primary
                )
                Spacer(Modifier.size(10.dp))
                Text(
                    if (status.lastAt > 0) t("Último backup: %s",
                        DateFormat.getDateTimeInstance(DateFormat.SHORT, DateFormat.SHORT).format(Date(status.lastAt)))
                    else t("Nenhum backup feito ainda"),
                    style = MaterialTheme.typography.titleMedium
                )
            }
            Spacer(Modifier.height(8.dp))
            Text(
                t("Guarda as câmeras (com usuário, senha, nuvem, PTZ, qualidade e todos os ajustes de cada uma) e as configurações do app. Ao reinstalar, é só restaurar."),
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant
            )
            if (status.lastAt > 0) {
                Spacer(Modifier.height(8.dp))
                Text(
                    t("%d câmera(s) • pasta %s/%s", status.cameras, AppBackup.folderPath(), AppBackup.FILE_NAME),
                    style = MaterialTheme.typography.labelMedium
                )
            }
            status.error?.let {
                Spacer(Modifier.height(6.dp))
                Text(t(it), style = MaterialTheme.typography.labelMedium, color = MaterialTheme.colorScheme.error)
            }
        }

        SwitchRow(
            title = t("Backup automático"),
            description = t("Salva sozinho a cada mudança, na pasta Download do celular. A cópia continua lá mesmo se o app for desinstalado."),
            checked = status.enabled,
            icon = Icons.Rounded.Backup,
            onChange = { on ->
                AppBackup.setEnabled(context, on)
                if (on && cameras.isNotEmpty()) saveNow()
            }
        )

        if (needsPermission) {
            OutlinedButton(
                onClick = { askPermission.launch(Manifest.permission.WRITE_EXTERNAL_STORAGE) },
                modifier = Modifier.fillMaxWidth()
            ) { Text(t("Permitir salvar na pasta Download")) }
        }

        Button(onClick = { saveNow() }, enabled = !saving, modifier = Modifier.fillMaxWidth()) {
            Icon(Icons.Rounded.Save, contentDescription = null)
            Spacer(Modifier.size(8.dp))
            Text(if (saving) t("Salvando...") else t("Fazer backup agora"))
        }
        FilledTonalButton(onClick = restore, modifier = Modifier.fillMaxWidth()) {
            Icon(Icons.Rounded.Restore, contentDescription = null)
            Spacer(Modifier.size(8.dp))
            Text(t("Restaurar de um backup"))
        }
        OutlinedButton(onClick = {
            if (!AppBackup.openFolder(context)) Toast.makeText(context, t("Não deu para abrir a pasta"), Toast.LENGTH_SHORT).show()
        }, modifier = Modifier.fillMaxWidth()) {
            Icon(Icons.Rounded.FolderOpen, contentDescription = null)
            Spacer(Modifier.size(8.dp))
            Text(t("Abrir pasta do backup"))
        }

        TonalCard {
            Text(t("Ao reinstalar"), style = MaterialTheme.typography.titleMedium)
            Spacer(Modifier.height(6.dp))
            Text(
                t("Se o backup do Google do celular estiver ligado, o app volta tudo sozinho na primeira abertura. Se não, toque em \"Restaurar backup\" na tela inicial e escolha o arquivo %s na pasta Download/OlhoVivo Backup.", AppBackup.FILE_NAME),
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant
            )
            Spacer(Modifier.height(6.dp))
            Text(
                t("O arquivo tem as senhas das câmeras embaralhadas. Mesmo assim, não mande para outras pessoas."),
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant
            )
        }
    }
}

/** Conta Google: backup na pasta oculta do app no Google Drive. */
@Composable
private fun GoogleAccountCard() {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    val account by com.odorizzi.olhovivo.auth.GoogleAccount.state.collectAsState()
    val (signIn, busy) = rememberGoogleSignIn()
    var confirmOut by remember { mutableStateOf(false) }
    var remote by remember { mutableStateOf<JSONObject?>(null) }
    var loading by remember { mutableStateOf(false) }

    TonalCard {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Icon(Icons.Rounded.AccountCircle, contentDescription = null, tint = MaterialTheme.colorScheme.primary)
            Spacer(Modifier.size(10.dp))
            Column(Modifier.weight(1f)) {
                Text(
                    if (account.signedIn) t("Backup no Google Drive") else t("Conta Google"),
                    style = MaterialTheme.typography.titleMedium
                )
                Text(
                    when {
                        account.signedIn && account.email.isNotBlank() -> account.email
                        account.signedIn -> t("Conectado")
                        else -> t("Entre para guardar as câmeras e os ajustes no seu Google Drive")
                    },
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
            }
        }
        if (account.signedIn) {
            Spacer(Modifier.height(6.dp))
            Text(
                when {
                    account.syncing -> t("Enviando para o Drive...")
                    account.lastSync > 0 -> t("Último envio: %s",
                        DateFormat.getDateTimeInstance(DateFormat.SHORT, DateFormat.SHORT).format(Date(account.lastSync)))
                    else -> t("Ainda não enviado")
                },
                style = MaterialTheme.typography.labelMedium
            )
        }
        account.error?.let {
            Spacer(Modifier.height(6.dp))
            Text(t(it), style = MaterialTheme.typography.labelMedium, color = MaterialTheme.colorScheme.error)
        }
        Spacer(Modifier.height(12.dp))
        if (!account.signedIn || account.error != null) {
            Button(onClick = signIn, enabled = !busy, modifier = Modifier.fillMaxWidth()) {
                Text(if (busy) t("Entrando...") else if (account.signedIn) t("Entrar de novo com o Google") else t("Entrar com o Google"))
            }
        }
        if (account.signedIn) {
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                FilledTonalButton(onClick = {
                    scope.launch {
                        withContext(Dispatchers.IO) { runCatching { AppBackup.saveNow(context, App.cameras) } }
                        val ok = com.odorizzi.olhovivo.auth.GoogleAccount.syncUp()
                        Toast.makeText(context, if (ok) t("Enviado para o Google Drive") else t("Não deu para enviar agora"), Toast.LENGTH_SHORT).show()
                    }
                }, enabled = !account.syncing, modifier = Modifier.weight(1f)) { Text(t("Enviar agora")) }
                FilledTonalButton(onClick = {
                    loading = true
                    scope.launch {
                        val r = com.odorizzi.olhovivo.auth.GoogleAccount.fetchRemote()
                        loading = false
                        if (r == null) Toast.makeText(context, t("Nenhum backup encontrado no Google Drive"), Toast.LENGTH_LONG).show()
                        else remote = r
                    }
                }, enabled = !loading, modifier = Modifier.weight(1f)) { Text(if (loading) t("Buscando...") else t("Restaurar do Drive")) }
            }
            TextButton(onClick = { confirmOut = true }) { Text(t("Sair da conta Google")) }
        }
    }

    remote?.let { json ->
        val date = json.optLong("savedAt").takeIf { it > 0 }?.let {
            DateFormat.getDateTimeInstance(DateFormat.SHORT, DateFormat.SHORT).format(Date(it))
        }.orEmpty()
        AlertDialog(
            onDismissRequest = { remote = null },
            icon = { Icon(Icons.Rounded.Restore, contentDescription = null) },
            title = { Text(t("Restaurar do Google Drive?")) },
            text = { Text(t("Backup de %s com %d câmera(s) e todas as configurações. O que está no app agora será trocado por ele e o app vai reabrir.", date, AppBackup.cameraCount(json))) },
            confirmButton = {
                Button(onClick = {
                    remote = null
                    scope.launch {
                        val ok = withContext(Dispatchers.IO) { runCatching { AppBackup.restore(context, App.cameras, json) }.isSuccess }
                        if (ok) AppBackup.restartApp(context)
                        else Toast.makeText(context, t("Não deu para restaurar esse backup"), Toast.LENGTH_LONG).show()
                    }
                }) { Text(t("Restaurar")) }
            },
            dismissButton = { TextButton(onClick = { remote = null }) { Text(t("Cancelar")) } }
        )
    }
    if (confirmOut) {
        AlertDialog(
            onDismissRequest = { confirmOut = false },
            title = { Text(t("Sair da conta Google?")) },
            text = { Text(t("As câmeras continuam neste celular. O backup para de ir para o Drive (o que já está lá fica guardado).")) },
            confirmButton = { TextButton(onClick = { confirmOut = false; com.odorizzi.olhovivo.auth.GoogleAccount.signOut() }) { Text(t("Sair")) } },
            dismissButton = { TextButton(onClick = { confirmOut = false }) { Text(t("Cancelar")) } }
        )
    }
}

/** Seletor de arquivos que já abre na pasta Download/OlhoVivo Backup. */
private class OpenBackupFile : ActivityResultContracts.OpenDocument() {
    override fun createIntent(context: android.content.Context, input: Array<String>): android.content.Intent =
        super.createIntent(context, input).apply {
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
                putExtra(DocumentsContract.EXTRA_INITIAL_URI, AppBackup.folderUri())
            }
        }
}
