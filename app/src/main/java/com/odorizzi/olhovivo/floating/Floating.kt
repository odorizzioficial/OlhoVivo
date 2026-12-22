package com.odorizzi.olhovivo.floating

import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.Service
import android.content.Context
import android.content.Intent
import android.content.pm.ServiceInfo
import android.net.Uri
import android.os.Build
import android.os.IBinder
import android.provider.Settings
import android.service.quicksettings.TileService
import android.view.WindowManager
import android.widget.Toast
import androidx.core.app.NotificationCompat
import androidx.core.content.pm.ShortcutInfoCompat
import androidx.core.content.pm.ShortcutManagerCompat
import androidx.core.graphics.drawable.IconCompat
import com.odorizzi.olhovivo.App
import com.odorizzi.olhovivo.MainActivity
import com.odorizzi.olhovivo.R
import com.odorizzi.olhovivo.data.Camera
import com.odorizzi.olhovivo.player.LensView
import com.odorizzi.olhovivo.util.t

/**
 * Porta de entrada da câmera flutuante, para todos os atalhos:
 *  - volume + e − juntos (serviço de acessibilidade);
 *  - bloco nas Configurações rápidas (puxando a barra de notificações);
 *  - segurar o ícone do app (um atalho por câmera);
 *  - botão "Flutuar" na tela da câmera e no menu ⋮ da lista;
 *  - sair do app pela tela da câmera (se ligado em Ajustes).
 *
 * Se o serviço de acessibilidade estiver ligado, a janela abre por ele (não
 * precisa de outra permissão). Senão, usa a permissão "Sobrepor a outros apps".
 */
object Floating {

    fun canShow(context: Context): Boolean =
        FloatingCameraService.instance != null || Settings.canDrawOverlays(context)

    /** Pede a permissão de sobreposição (abre a tela do Android). */
    fun requestOverlay(context: Context) {
        Toast.makeText(context, t("Permita \"Sobrepor a outros apps\" para a câmera flutuante"), Toast.LENGTH_LONG).show()
        runCatching {
            context.startActivity(
                Intent(Settings.ACTION_MANAGE_OVERLAY_PERMISSION, Uri.parse("package:${context.packageName}"))
                    .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
            )
        }
    }

    /** Abre o menu para escolher câmera e lente ([only] = só uma câmera, para escolher a lente). */
    fun showPicker(context: Context, only: String? = null): Boolean {
        FloatingCameraService.instance?.let { it.showPicker(only); return true }
        if (!Settings.canDrawOverlays(context)) {
            requestOverlay(context)
            return false
        }
        start(context, Intent(context, FloatingOverlayService::class.java).setAction(FloatingOverlayService.ACTION_PICKER)
            .apply { if (only != null) putExtra(EXTRA_CAMERA, only) })
        return true
    }

    /** Abre direto uma câmera flutuando. */
    fun open(context: Context, cameraId: String, lens: LensView): Boolean {
        FloatingCameraService.instance?.let { it.open(cameraId, lens); return true }
        if (!Settings.canDrawOverlays(context)) {
            requestOverlay(context)
            return false
        }
        start(
            context,
            Intent(context, FloatingOverlayService::class.java)
                .setAction(FloatingOverlayService.ACTION_OPEN)
                .putExtra(EXTRA_CAMERA, cameraId)
                .putExtra(EXTRA_LENS, lens.name)
        )
        return true
    }

    private fun start(context: Context, intent: Intent) {
        runCatching {
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) context.startForegroundService(intent)
            else context.startService(intent)
        }
    }

    // ---------- Atalhos do ícone do app ----------

    const val ACTION_FLOAT = "com.odorizzi.olhovivo.FLOAT"
    const val EXTRA_CAMERA = "camera"
    const val EXTRA_LENS = "lens"

    /** Um atalho por câmera ao segurar o ícone do OlhoVivo (até 4) + o menu de câmeras. */
    fun syncShortcuts(context: Context, cameras: List<Camera>) {
        runCatching {
            val icon = IconCompat.createWithResource(context, R.drawable.ic_notification)
            val list = mutableListOf(
                ShortcutInfoCompat.Builder(context, "float_picker")
                    .setShortLabel(t("Câmera flutuante"))
                    .setIcon(icon)
                    .setIntent(Intent(context, FloatActivity::class.java).setAction(ACTION_FLOAT))
                    .build()
            )
            cameras.take(3).forEachIndexed { i, cam ->
                list += ShortcutInfoCompat.Builder(context, "float_${cam.id}")
                    .setShortLabel(cam.name.take(20))
                    .setLongLabel(t("Flutuar %s", cam.name))
                    .setIcon(icon)
                    .setRank(i + 1)
                    .setIntent(
                        Intent(context, FloatActivity::class.java).setAction(ACTION_FLOAT)
                            .putExtra(EXTRA_CAMERA, cam.id)
                    )
                    .build()
            }
            ShortcutManagerCompat.setDynamicShortcuts(context, list)
        }
    }
}

/**
 * Mostra a câmera flutuante quando o atalho de acessibilidade está desligado,
 * com a permissão "Sobrepor a outros apps". Fica em primeiro plano (com
 * notificação) só enquanto alguma janela está aberta.
 */
class FloatingOverlayService : Service() {

    private var ui: FloatingUi? = null

    override fun onBind(intent: Intent?): IBinder? = null

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        goForeground()
        if (!Settings.canDrawOverlays(this)) {
            stopSelf()
            return START_NOT_STICKY
        }
        val u = ui ?: FloatingUi(this, getSystemService(WindowManager::class.java),
            WindowManager.LayoutParams.TYPE_APPLICATION_OVERLAY) { stopSelf() }.also { ui = it }
        when (intent?.action) {
            ACTION_OPEN -> {
                val id = intent.getStringExtra(Floating.EXTRA_CAMERA)
                val lens = runCatching { LensView.valueOf(intent.getStringExtra(Floating.EXTRA_LENS)!!) }.getOrDefault(LensView.BOTH)
                if (id != null) u.open(id, lens) else u.showPicker()
            }
            else -> u.showPicker(intent?.getStringExtra(Floating.EXTRA_CAMERA))
        }
        if (u.isEmpty) stopSelf()
        return START_NOT_STICKY
    }

    private fun goForeground() {
        val nm = getSystemService(NotificationManager::class.java)
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
            nm.createNotificationChannel(
                NotificationChannel(CHANNEL, t("Câmera flutuante"), NotificationManager.IMPORTANCE_MIN)
            )
        }
        val n: Notification = NotificationCompat.Builder(this, CHANNEL)
            .setSmallIcon(R.drawable.ic_notification)
            .setContentTitle(t("Câmera flutuante aberta"))
            .setContentText(t("Toque no ✕ da janela para fechar"))
            .setPriority(NotificationCompat.PRIORITY_MIN)
            .setOngoing(true)
            .build()
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
            startForeground(NOTIF_ID, n, ServiceInfo.FOREGROUND_SERVICE_TYPE_MEDIA_PLAYBACK)
        } else {
            startForeground(NOTIF_ID, n)
        }
    }

    override fun onDestroy() {
        ui?.closeAll()
        ui = null
        super.onDestroy()
    }

    companion object {
        const val ACTION_PICKER = "picker"
        const val ACTION_OPEN = "open"
        private const val CHANNEL = "floating"
        private const val NOTIF_ID = 4471
    }
}

/** Bloco "Câmera flutuante" nas Configurações rápidas (puxando a barra de cima). */
class FloatingTileService : TileService() {
    override fun onClick() {
        super.onClick()
        // Uma tela transparente fecha a barra e abre o menu de câmeras por cima de tudo.
        val i = Intent(this, FloatActivity::class.java)
            .setAction(Floating.ACTION_FLOAT)
            .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
        val run = {
            if (Build.VERSION.SDK_INT >= 34) {
                startActivityAndCollapse(
                    android.app.PendingIntent.getActivity(this, 0, i, android.app.PendingIntent.FLAG_IMMUTABLE)
                )
            } else {
                @Suppress("DEPRECATION", "StartActivityAndCollapseDeprecated")
                startActivityAndCollapse(i)
            }
        }
        if (isLocked) unlockAndRun { run() } else run()
    }
}

/**
 * Tela invisível que recebe os atalhos (ícone do app, bloco rápido), abre a
 * câmera flutuante e some na hora. Sem permissão, leva aos ajustes do app.
 */
class FloatActivity : android.app.Activity() {
    override fun onCreate(savedInstanceState: android.os.Bundle?) {
        super.onCreate(savedInstanceState)
        val id = intent?.getStringExtra(Floating.EXTRA_CAMERA)
        val lens = runCatching { LensView.valueOf(intent?.getStringExtra(Floating.EXTRA_LENS)!!) }.getOrNull()
        if (Floating.canShow(this)) {
            when {
                id != null && lens != null -> Floating.open(this, id, lens)
                // Atalho de uma câmera: pergunta a lente (Lente 1, Lente 2 ou Ambas).
                id != null -> Floating.showPicker(this, id)
                else -> Floating.showPicker(this)
            }
        } else {
            startActivity(
                Intent(this, MainActivity::class.java)
                    .setAction(MainActivity.ACTION_FLOAT_SETTINGS)
                    .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
            )
        }
        finish()
        overridePendingTransition(0, 0)
    }
}
