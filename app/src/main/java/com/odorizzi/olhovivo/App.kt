package com.odorizzi.olhovivo

import android.app.Application
import com.odorizzi.olhovivo.data.CameraStore
import com.odorizzi.olhovivo.data.SettingsRepository
import com.odorizzi.olhovivo.update.AppForeground
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.launch
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.debounce

/** Objetos compartilhados pelo app inteiro (sem framework de injeção: é pequeno). */
object App {
    lateinit var settings: SettingsRepository
        private set
    lateinit var cameras: CameraStore
        private set
    val scope = CoroutineScope(SupervisorJob() + Dispatchers.Main.immediate)

    /** True quando esta abertura restaurou sozinha o backup (reinstalação). */
    var restoredOnStart = false
        private set

    /** Processo do vigia: só câmeras, ajustes e rede. */
    fun initAi(app: Application) {
        cameras = CameraStore(app)
        settings = SettingsRepository(app)
        com.odorizzi.olhovivo.net.Reach.init(app)
        com.odorizzi.olhovivo.ai.AiStore.init(app)
    }

    fun init(app: Application) {
        com.odorizzi.olhovivo.data.AppBackup.init(app)
        com.odorizzi.olhovivo.auth.GoogleAccount.init(app)
        cameras = CameraStore(app)
        // Reinstalou e o Android devolveu o backup: volta tudo antes de ler os ajustes.
        restoredOnStart = runCatching { com.odorizzi.olhovivo.data.AppBackup.autoRestoreIfFresh(app, cameras) }.getOrDefault(false)
        settings = SettingsRepository(app)
        com.odorizzi.olhovivo.ai.AiStore.init(app)
        com.odorizzi.olhovivo.net.Reach.init(app)
        com.odorizzi.olhovivo.p2p.Cloud.init(app)
    }
}

@OptIn(kotlinx.coroutines.FlowPreview::class)
class OlhoVivoApp : Application() {
    override fun onCreate() {
        super.onCreate()
        if (processName().endsWith(":ai")) {
            // Processo só do Vigia com IA: o mínimo, sem nuvem/backup/atalhos.
            App.initAi(this)
            return
        }
        App.init(this)
        registerActivityLifecycleCallbacks(AppForeground.callbacks)
        if (App.restoredOnStart) {
            android.widget.Toast.makeText(this, com.odorizzi.olhovivo.util.t("Backup restaurado: câmeras e ajustes de volta"), android.widget.Toast.LENGTH_LONG).show()
        }
        // Atalhos do ícone do app (um por câmera) acompanham a lista.
        // Só refaz quando muda a lista ou um nome (não a cada ajuste de PTZ etc.),
        // e fora da thread da tela.
        App.scope.launch {
            App.cameras.cameras
                .map { list -> list.map { it.id to it.name } }
                .distinctUntilChanged()
                .collect {
                    val list = App.cameras.cameras.value
                    kotlinx.coroutines.withContext(Dispatchers.IO) {
                        runCatching { com.odorizzi.olhovivo.floating.Floating.syncShortcuts(this@OlhoVivoApp, list) }
                    }
                }
        }
        // Vigia com IA (processo ":ai"): reinicia para ler os ajustes novos quando mudam.
        App.scope.launch {
            var first = true
            kotlinx.coroutines.flow.combine(com.odorizzi.olhovivo.ai.AiStore.state, App.cameras.cameras) { ai, cams ->
                ai.toString() + cams.joinToString { it.id + it.host + it.password + it.netipPort }
            }
                .distinctUntilChanged()
                .debounce(1_500)
                .collect {
                    if (first) { first = false; com.odorizzi.olhovivo.ai.WatchService.sync(this@OlhoVivoApp) }
                    else com.odorizzi.olhovivo.ai.WatchService.restart(this@OlhoVivoApp)
                }
        }
        // Backup automático: alguns segundos depois de cada mudança nas câmeras ou nos ajustes.
        App.scope.launch {
            kotlinx.coroutines.flow.combine(App.cameras.cameras, App.settings.state, com.odorizzi.olhovivo.ai.AiStore.state) { c, s, _ -> c to s }
                .debounce(4_000)
                .collect { (list, _) ->
                    val backup = com.odorizzi.olhovivo.data.AppBackup
                    if (!backup.status.value.enabled || list.isEmpty()) return@collect
                    kotlinx.coroutines.withContext(Dispatchers.IO) {
                        runCatching { backup.saveNow(this@OlhoVivoApp, App.cameras) }
                    }
                    // Com conta Google: manda também para a pasta oculta do app no Drive.
                    runCatching { com.odorizzi.olhovivo.auth.GoogleAccount.syncUp() }
                }
        }
        // Volume do alto-falante das câmeras: ao mudar em Ajustes > Som, grava em todas.
        App.scope.launch {
            App.settings.state.map { it.speakerVolume }.distinctUntilChanged().collect {
                kotlinx.coroutines.withContext(Dispatchers.IO) {
                    App.cameras.cameras.value.forEach { cam ->
                        kotlinx.coroutines.withTimeoutOrNull(15_000) {
                            com.odorizzi.olhovivo.netip.CameraSpeaker.syncIfNeeded(cam)
                        }
                    }
                }
            }
        }
        // Em casa, atualiza o IP público das câmeras com portas abertas pelo app.
        App.scope.launch { com.odorizzi.olhovivo.net.RemoteAccess.refreshPublicIp() }
        // Em casa, guarda o número de série das câmeras (usado pela nuvem P2P na rua).
        App.scope.launch {
            kotlinx.coroutines.flow.combine(
                com.odorizzi.olhovivo.net.Reach.onWifi,
                com.odorizzi.olhovivo.p2p.Cloud.state
            ) { wifi, cloud -> wifi to cloud }.collect { (wifi, _) ->
                if (wifi) {
                    kotlinx.coroutines.delay(5_000) // deixa as câmeras da tela abrirem primeiro
                    runCatching { com.odorizzi.olhovivo.net.Reach.fillSerials() }
                }
            }
        }
    }
}

private fun processName(): String =
    if (android.os.Build.VERSION.SDK_INT >= 28) Application.getProcessName()
    else runCatching { java.io.File("/proc/self/cmdline").readText().trim('\u0000', ' ') }.getOrDefault("")
