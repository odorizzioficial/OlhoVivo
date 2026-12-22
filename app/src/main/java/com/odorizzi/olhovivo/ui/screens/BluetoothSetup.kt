package com.odorizzi.olhovivo.ui.screens

import android.Manifest
import android.annotation.SuppressLint
import android.bluetooth.BluetoothManager
import android.bluetooth.le.ScanCallback
import android.bluetooth.le.ScanResult
import android.bluetooth.le.ScanSettings
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.net.wifi.WifiManager
import android.os.Build
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Bluetooth
import androidx.compose.material.icons.rounded.BluetoothSearching
import androidx.compose.material.icons.rounded.Videocam
import androidx.compose.material3.Button
import androidx.compose.material3.Icon
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableStateListOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.core.content.ContextCompat
import com.odorizzi.olhovivo.discovery.XmQuickConfig
import com.odorizzi.olhovivo.ui.components.CircleIcon
import com.odorizzi.olhovivo.ui.components.OutlinedCard
import com.odorizzi.olhovivo.ui.components.TonalCard
import com.odorizzi.olhovivo.ui.theme.MonoSmall
import com.odorizzi.olhovivo.util.t
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch

private data class BleDevice(val address: String, val name: String, val rssi: Int, val likelyCamera: Boolean)

/** Nomes que as câmeras usam quando estão em modo de configuração pelo Bluetooth. */
private val CAMERA_NAMES = Regex("(?i)(ipc|icsee|xm|xmeye|yoosee|v380|cam|ipcam|camera|smart|jooan|wifi_|robot|ptz|tuya)")

/**
 * Adicionar por Bluetooth: acha as câmeras novas por perto (em modo de
 * configuração) e manda o Wi-Fi de casa para elas. O Bluetooth serve para
 * achar e confirmar a câmera; o Wi-Fi vai pela "configuração rápida" que as
 * câmeras ICSee/Xmeye escutam. Quando ela entra no Wi-Fi, [onConnected]
 * leva para a busca na rede para salvar.
 */
@SuppressLint("MissingPermission")
@Composable
fun BluetoothSetup(onConnected: () -> Unit) {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    val devices = remember { mutableStateListOf<BleDevice>() }
    var scanning by remember { mutableStateOf(false) }
    var chosen by remember { mutableStateOf<BleDevice?>(null) }
    var ssid by remember { mutableStateOf(currentSsid(context)) }
    var password by remember { mutableStateOf("") }
    var sending by remember { mutableStateOf(false) }
    var progress by remember { mutableFloatStateOf(0f) }
    var message by remember { mutableStateOf("") }
    var sendJob by remember { mutableStateOf<Job?>(null) }

    val adapter = remember { context.getSystemService(BluetoothManager::class.java)?.adapter }
    val callback = remember {
        object : ScanCallback() {
            override fun onScanResult(callbackType: Int, result: ScanResult) {
                val name = result.scanRecord?.deviceName ?: runCatching { result.device.name }.getOrNull() ?: return
                if (name.isBlank()) return
                val d = BleDevice(result.device.address, name, result.rssi, CAMERA_NAMES.containsMatchIn(name))
                val i = devices.indexOfFirst { it.address == d.address }
                if (i >= 0) devices[i] = d else devices.add(d)
            }
        }
    }

    fun stopScan() {
        if (scanning) runCatching { adapter?.bluetoothLeScanner?.stopScan(callback) }
        scanning = false
    }

    fun startScan() {
        val a = adapter
        if (a == null) { message = t("Este celular não tem Bluetooth."); return }
        if (!a.isEnabled) {
            message = t("Ligue o Bluetooth do celular e tente de novo.")
            runCatching { context.startActivity(Intent(android.provider.Settings.ACTION_BLUETOOTH_SETTINGS).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)) }
            return
        }
        message = ""
        devices.clear()
        val settings = ScanSettings.Builder().setScanMode(ScanSettings.SCAN_MODE_LOW_LATENCY).build()
        runCatching { a.bluetoothLeScanner?.startScan(null, settings, callback) }
            .onSuccess { scanning = true }
            .onFailure { message = t("Não foi possível procurar: %s", it.message.orEmpty()) }
        scope.launch {
            delay(15_000)
            stopScan()
        }
    }

    val perms = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S)
        arrayOf(Manifest.permission.BLUETOOTH_SCAN, Manifest.permission.BLUETOOTH_CONNECT)
    else arrayOf(Manifest.permission.ACCESS_FINE_LOCATION)
    val permLauncher = rememberLauncherForActivityResult(ActivityResultContracts.RequestMultiplePermissions()) { r ->
        if (r.values.all { it }) startScan() else message = t("Permita o Bluetooth para procurar câmeras por perto.")
    }
    fun requestScan() {
        val ok = perms.all { ContextCompat.checkSelfPermission(context, it) == PackageManager.PERMISSION_GRANTED }
        if (ok) startScan() else permLauncher.launch(perms)
    }

    DisposableEffect(Unit) { onDispose { stopScan(); sendJob?.cancel() } }

    Column(verticalArrangement = Arrangement.spacedBy(12.dp)) {
        TonalCard {
            Row(verticalAlignment = Alignment.CenterVertically) {
                CircleIcon(Icons.Rounded.Bluetooth)
                Column(Modifier.weight(1f).padding(horizontal = 8.dp)) {
                    Text(
                        when {
                            scanning -> t("Procurando por Bluetooth…")
                            devices.isEmpty() -> t("Câmera nova, ainda sem Wi-Fi")
                            else -> t("%d aparelhos por perto", devices.size)
                        },
                        style = MaterialTheme.typography.titleMedium
                    )
                    Text(
                        t("Ligue a câmera e deixe-a em modo de configuração (luz piscando ou aviso \"aguardando configuração\"). Se precisar, segure o botão reset por 5 segundos."),
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                }
            }
            Spacer(Modifier.height(8.dp))
            OutlinedButton(onClick = { if (scanning) stopScan() else requestScan() }, modifier = Modifier.fillMaxWidth()) {
                Icon(Icons.Rounded.BluetoothSearching, contentDescription = null)
                Spacer(Modifier.width(8.dp))
                Text(if (scanning) t("Parar") else t("Procurar por Bluetooth"))
            }
            if (scanning) {
                Spacer(Modifier.height(8.dp))
                LinearProgressIndicator(Modifier.fillMaxWidth())
            }
        }

        if (message.isNotBlank()) Text(message, color = MaterialTheme.colorScheme.primary, style = MaterialTheme.typography.bodyMedium)

        val sorted = devices.sortedWith(compareByDescending<BleDevice> { it.likelyCamera }.thenByDescending { it.rssi })
        if (chosen == null) {
            sorted.forEach { d ->
                OutlinedCard {
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        CircleIcon(if (d.likelyCamera) Icons.Rounded.Videocam else Icons.Rounded.Bluetooth, size = 40.dp)
                        Column(Modifier.weight(1f).padding(horizontal = 10.dp)) {
                            Text(d.name, style = MaterialTheme.typography.titleMedium, maxLines = 1, overflow = TextOverflow.Ellipsis)
                            Text(
                                (if (d.likelyCamera) t("Provável câmera") + " • " else "") + "${d.rssi} dBm",
                                style = MonoSmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant
                            )
                        }
                        Button(onClick = { stopScan(); chosen = d }) { Text(t("Configurar")) }
                    }
                }
            }
        } else {
            val d = chosen!!
            OutlinedCard {
                Text(t("Conectar \"%s\" ao Wi-Fi", d.name), style = MaterialTheme.typography.titleMedium)
                Spacer(Modifier.height(4.dp))
                Text(
                    t("Use uma rede de 2,4 GHz (a maioria das câmeras não usa 5 GHz). O celular precisa estar nessa mesma rede."),
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
                Spacer(Modifier.height(8.dp))
                OutlinedTextField(
                    value = ssid, onValueChange = { ssid = it },
                    label = { Text(t("Nome da rede Wi-Fi")) }, singleLine = true,
                    modifier = Modifier.fillMaxWidth()
                )
                Spacer(Modifier.height(8.dp))
                OutlinedTextField(
                    value = password, onValueChange = { password = it },
                    label = { Text(t("Senha do Wi-Fi")) }, singleLine = true,
                    visualTransformation = PasswordVisualTransformation(),
                    modifier = Modifier.fillMaxWidth()
                )
                Spacer(Modifier.height(12.dp))
                if (sending) {
                    Text(t("Enviando o Wi-Fi para a câmera… espere ela falar \"conectado\" ou a luz parar de piscar."), style = MaterialTheme.typography.bodySmall)
                    Spacer(Modifier.height(6.dp))
                    LinearProgressIndicator(progress = { progress }, modifier = Modifier.fillMaxWidth())
                    Spacer(Modifier.height(8.dp))
                    OutlinedButton(onClick = { sendJob?.cancel(); sending = false }, modifier = Modifier.fillMaxWidth()) { Text(t("Parar")) }
                } else {
                    Button(
                        onClick = {
                            sending = true
                            progress = 0f
                            sendJob = scope.launch {
                                runCatching { XmQuickConfig.send(ssid.trim(), password) { progress = it } }
                                sending = false
                                message = t("Enviado. Quando a câmera entrar no Wi-Fi, toque em \"Buscar na rede\" para adicioná-la.")
                            }
                        },
                        enabled = ssid.isNotBlank() && password.isNotEmpty(),
                        modifier = Modifier.fillMaxWidth().heightIn(min = 48.dp)
                    ) { Text(t("Enviar Wi-Fi para a câmera")) }
                }
                Spacer(Modifier.height(8.dp))
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    OutlinedButton(onClick = { chosen = null; sendJob?.cancel(); sending = false }) { Text(t("Voltar")) }
                    Button(onClick = onConnected) { Text(t("Buscar na rede")) }
                }
            }
        }
        Text(
            t("Funciona com câmeras ICSee/Xmeye. Câmeras de outras marcas que só configuram pelo app do fabricante: configure o Wi-Fi nele uma vez e depois adicione aqui pela busca na rede."),
            style = MaterialTheme.typography.bodySmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant
        )
    }
}

/** Nome do Wi-Fi atual (quando o Android deixa ler). */
@Suppress("DEPRECATION")
private fun currentSsid(context: Context): String = runCatching {
    val wm = context.applicationContext.getSystemService(WifiManager::class.java)
    wm.connectionInfo?.ssid?.trim('"')?.takeIf { it.isNotBlank() && it != "<unknown ssid>" }
}.getOrNull().orEmpty()
