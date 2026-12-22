package com.odorizzi.olhovivo.ui.screens

import android.app.Activity
import android.widget.Toast
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.IntentSenderRequest
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawingPadding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.AccountCircle
import androidx.compose.material.icons.rounded.CloudDone
import androidx.compose.material.icons.rounded.PhoneAndroid
import androidx.compose.material.icons.rounded.Videocam
import androidx.compose.material3.Button
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Text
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
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import com.odorizzi.olhovivo.App
import com.odorizzi.olhovivo.auth.GoogleAccount
import com.odorizzi.olhovivo.data.AppBackup
import com.odorizzi.olhovivo.ui.components.CircleIcon
import com.odorizzi.olhovivo.ui.components.TonalCard
import com.odorizzi.olhovivo.util.t
import kotlinx.coroutines.launch

/**
 * Entrar com o Google. Devolve a função que inicia o login e se está
 * carregando. Se trouxe um backup do Drive para o app vazio, o app reabre.
 */
@Composable
fun rememberGoogleSignIn(onSignedIn: () -> Unit = {}): Pair<() -> Unit, Boolean> {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    var busy by remember { mutableStateOf(false) }

    fun finish(start: GoogleAccount.Start) {
        when (start) {
            is GoogleAccount.Start.Token -> scope.launch {
                val restored = GoogleAccount.finishSignIn(start.token, App.cameras)
                busy = false
                GoogleAccount.state.value.error?.let { Toast.makeText(context, t(it), Toast.LENGTH_LONG).show() }
                if (restored) {
                    Toast.makeText(context, t("Backup do Google restaurado"), Toast.LENGTH_SHORT).show()
                    AppBackup.restartApp(context)
                } else {
                    onSignedIn()
                }
            }
            is GoogleAccount.Start.Failed -> {
                busy = false
                Toast.makeText(context, t(start.message), Toast.LENGTH_LONG).show()
            }
            is GoogleAccount.Start.NeedsUi -> Unit
        }
    }

    val launcher = rememberLauncherForActivityResult(ActivityResultContracts.StartIntentSenderForResult()) { result ->
        if (result.resultCode == Activity.RESULT_OK) {
            finish(GoogleAccount.tokenFromIntent(context, result.data))
        } else {
            busy = false
        }
    }

    val start: () -> Unit = {
        if (!busy) {
            busy = true
            scope.launch {
                when (val s = GoogleAccount.begin(context)) {
                    is GoogleAccount.Start.NeedsUi -> runCatching {
                        launcher.launch(IntentSenderRequest.Builder(s.intent.intentSender).build())
                    }.onFailure {
                        busy = false
                        Toast.makeText(context, t("Não deu para abrir o login do Google"), Toast.LENGTH_LONG).show()
                    }
                    else -> finish(s)
                }
            }
        }
    }
    return start to busy
}

/** Primeira tela: entrar com o Google (backup no Drive) ou usar sem conta. */
@Composable
fun WelcomeScreen() {
    val (signIn, busy) = rememberGoogleSignIn()
    val account by GoogleAccount.state.collectAsState()
    Column(
        Modifier
            .fillMaxSize()
            .safeDrawingPadding()
            .verticalScroll(rememberScrollState())
            .padding(28.dp),
        horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.Center
    ) {
        Spacer(Modifier.height(24.dp))
        CircleIcon(Icons.Rounded.Videocam, size = 88.dp)
        Spacer(Modifier.height(20.dp))
        Text("OlhoVivo", style = MaterialTheme.typography.headlineMedium)
        Spacer(Modifier.height(8.dp))
        Text(
            t("Suas câmeras, sem anúncios."),
            style = MaterialTheme.typography.bodyLarge,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
            textAlign = TextAlign.Center
        )
        Spacer(Modifier.height(32.dp))

        TonalCard(Modifier.fillMaxWidth()) {
            Icon(Icons.Rounded.CloudDone, contentDescription = null, tint = MaterialTheme.colorScheme.primary)
            Spacer(Modifier.height(8.dp))
            Text(t("Com a conta Google"), style = MaterialTheme.typography.titleMedium)
            Spacer(Modifier.height(4.dp))
            Text(
                t("As câmeras e os ajustes ficam guardados no seu Google Drive, numa pasta oculta só do app. Trocou de celular ou reinstalou? Entra e volta tudo."),
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant
            )
            Spacer(Modifier.height(12.dp))
            Button(onClick = signIn, enabled = !busy, modifier = Modifier.fillMaxWidth()) {
                if (busy) {
                    CircularProgressIndicator(Modifier.size(18.dp), strokeWidth = 2.dp)
                    Spacer(Modifier.size(10.dp))
                    Text(if (account.syncing) t("Buscando seu backup...") else t("Entrando..."))
                } else {
                    Icon(Icons.Rounded.AccountCircle, contentDescription = null)
                    Spacer(Modifier.size(8.dp))
                    Text(t("Entrar com o Google"))
                }
            }
        }
        Spacer(Modifier.height(12.dp))
        TonalCard(Modifier.fillMaxWidth()) {
            Icon(Icons.Rounded.PhoneAndroid, contentDescription = null, tint = MaterialTheme.colorScheme.primary)
            Spacer(Modifier.height(8.dp))
            Text(t("Sem conta"), style = MaterialTheme.typography.titleMedium)
            Spacer(Modifier.height(4.dp))
            Text(
                t("Tudo fica só neste celular, com backup na pasta Download. Dá para entrar com o Google depois em Ajustes > Backup."),
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant
            )
            Spacer(Modifier.height(12.dp))
            OutlinedButton(onClick = { GoogleAccount.useOffline() }, enabled = !busy, modifier = Modifier.fillMaxWidth()) {
                Text(t("Usar sem conta"))
            }
        }
        Spacer(Modifier.height(24.dp))
    }
}
