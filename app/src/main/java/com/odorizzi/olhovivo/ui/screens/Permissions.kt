package com.odorizzi.olhovivo.ui.screens

import android.Manifest
import android.annotation.SuppressLint
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.net.Uri
import android.os.Build
import android.os.PowerManager
import android.provider.Settings
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.ui.platform.LocalContext
import androidx.core.content.ContextCompat

/**
 * Ao entrar no app, pede de uma vez as permissões que ele usa (notificações,
 * microfone para falar pela câmera, Bluetooth para adicionar câmeras) e
 * depois libera o uso de bateria em segundo plano. Pede uma vez por versão.
 */
@Composable
fun AskPermissionsOnce() {
    val context = LocalContext.current
    val prefs = context.getSharedPreferences("permissions", Context.MODE_PRIVATE)
    val key = "asked_v2"
    val battery = rememberLauncherForActivityResult(ActivityResultContracts.StartActivityForResult()) { }
    val perms = rememberLauncherForActivityResult(ActivityResultContracts.RequestMultiplePermissions()) {
        askBattery(context)?.let { runCatching { battery.launch(it) } }
    }
    LaunchedEffect(Unit) {
        if (prefs.getBoolean(key, false)) return@LaunchedEffect
        prefs.edit().putBoolean(key, true).apply()
        val wanted = buildList {
            if (Build.VERSION.SDK_INT >= 33) add(Manifest.permission.POST_NOTIFICATIONS)
            add(Manifest.permission.RECORD_AUDIO)
            if (Build.VERSION.SDK_INT >= 31) { add(Manifest.permission.BLUETOOTH_SCAN); add(Manifest.permission.BLUETOOTH_CONNECT) }
            else add(Manifest.permission.ACCESS_FINE_LOCATION)
        }.filter { ContextCompat.checkSelfPermission(context, it) != PackageManager.PERMISSION_GRANTED }
        if (wanted.isNotEmpty()) perms.launch(wanted.toTypedArray())
        else askBattery(context)?.let { runCatching { battery.launch(it) } }
    }
}

/** Pedido para o Android não parar o app em segundo plano (null se já liberado). */
@SuppressLint("BatteryLife")
fun askBattery(context: Context): Intent? {
    val pm = context.getSystemService(PowerManager::class.java) ?: return null
    if (pm.isIgnoringBatteryOptimizations(context.packageName)) return null
    return Intent(Settings.ACTION_REQUEST_IGNORE_BATTERY_OPTIMIZATIONS, Uri.parse("package:${context.packageName}"))
}
