package com.odorizzi.olhovivo.net

import android.content.Context
import android.net.ConnectivityManager
import android.net.Network
import android.net.NetworkCapabilities
import android.os.SystemClock
import com.odorizzi.olhovivo.App
import com.odorizzi.olhovivo.data.Camera
import com.odorizzi.olhovivo.p2p.Cloud
import com.odorizzi.olhovivo.netip.NetipPool
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.withContext
import kotlinx.coroutines.launch
import java.net.InetSocketAddress
import java.net.Socket
import java.util.concurrent.ConcurrentHashMap

/** Por onde o app está falando com a câmera. */
enum class Route { LOCAL, REMOTE, CLOUD }

/**
 * Decide se a câmera é alcançada pela rede de casa ou pelo endereço de fora
 * (dados móveis / outro Wi-Fi). Tenta o IP local rapidinho; se não responder e
 * houver endereço externo, usa o externo. O resultado fica guardado até a
 * rede do celular mudar.
 */
object Reach {
    private class Entry(val route: Route, val at: Long)

    private val cache = ConcurrentHashMap<String, Entry>()
    private val _routes = MutableStateFlow<Map<String, Route>>(emptyMap())
    /** Rota atual de cada câmera (para o selo "Local" / "Remoto"). */
    val routes: StateFlow<Map<String, Route>> = _routes.asStateFlow()

    private val _onWifi = MutableStateFlow(true)
    /** O celular está num Wi-Fi (e não em dados móveis). */
    val onWifi: StateFlow<Boolean> = _onWifi.asStateFlow()

    fun init(context: Context) {
        val cm = context.getSystemService(ConnectivityManager::class.java) ?: return
        runCatching {
            cm.registerDefaultNetworkCallback(object : ConnectivityManager.NetworkCallback() {
                override fun onCapabilitiesChanged(network: Network, caps: NetworkCapabilities) {
                    val wifi = caps.hasTransport(NetworkCapabilities.TRANSPORT_WIFI) ||
                        caps.hasTransport(NetworkCapabilities.TRANSPORT_ETHERNET)
                    if (wifi != _onWifi.value) {
                        _onWifi.value = wifi
                        invalidate()
                    }
                }

                override fun onAvailable(network: Network) = invalidate()
                override fun onLost(network: Network) = invalidate()
            })
        }
    }

    fun invalidate() {
        cache.clear()
        runCatching { Cloud.resetLogins() }
        prewarm()
    }

    private var prewarmJob: kotlinx.coroutines.Job? = null

    /**
     * Rede mudou (outro Wi-Fi, dados móveis, volta para casa): já descobre o
     * caminho de todas as câmeras ao mesmo tempo e entra pela nuvem nas que
     * precisam. Assim, ao abrir o app, as câmeras já estão prontas.
     */
    private fun prewarm() {
        if (!Cloud.ready) return
        prewarmJob?.cancel()
        prewarmJob = App.scope.launch {
            kotlinx.coroutines.delay(2_000) // a rede nova assenta
            val cams = runCatching { App.cameras.cameras.value }.getOrDefault(emptyList())
            cams.map { cam ->
                launch(Dispatchers.IO) {
                    val target = runCatching { resolveNow(cam) }.getOrNull() ?: return@launch
                    if (target.isCloudView) runCatching { Cloud.login(cam) }
                }
            }
        }
    }

    /** Porta usada para testar se a câmera responde. */
    private fun probePort(camera: Camera): Int =
        if (NetipPool.likely(camera)) camera.netipPort else camera.rtspPort

    /** Dá para ver de fora de casa: endereço externo ou nuvem P2P. */
    fun canLeave(camera: Camera): Boolean = camera.hasRemote || (Cloud.ready && Cloud.supports(camera))

    private fun view(camera: Camera, route: Route): Camera = when (route) {
        Route.LOCAL -> camera
        Route.REMOTE -> camera.remoteView()
        Route.CLOUD -> camera.cloudView()
    }

    /**
     * Bloqueia (até ~2 s): chame fora da thread principal.
     * Ordem: rede de casa → endereço externo (portas abertas) → nuvem P2P.
     */
    fun resolveNow(camera: Camera): Camera {
        if (!canLeave(camera) || camera.isRemoteView || camera.isCloudView) return camera
        val cached = cache[camera.id]
        if (cached != null && SystemClock.elapsedRealtime() - cached.at < CACHE_MS) {
            return view(camera, cached.route)
        }
        val cloud = Cloud.ready && Cloud.supports(camera)
        val route = when {
            isOpen(camera.host, probePort(camera), if (_onWifi.value) 500 else 300) -> Route.LOCAL
            camera.hasRemote && (!cloud || isOpen(camera.remoteHost, if (NetipPool.likely(camera)) camera.remoteNetipPort else camera.remoteRtspPort, 1500)) -> Route.REMOTE
            cloud -> Route.CLOUD
            else -> Route.REMOTE
        }
        cache[camera.id] = Entry(route, SystemClock.elapsedRealtime())
        _routes.value = _routes.value + (camera.id to route)
        return view(camera, route)
    }

    suspend fun resolve(camera: Camera): Camera =
        if (!canLeave(camera) || camera.isRemoteView || camera.isCloudView) camera
        else withContext(Dispatchers.IO) { resolveNow(camera) }

    /**
     * Guarda o número de série das câmeras ICSee/Xmeye (lido na rede de casa),
     * que é o que a nuvem P2P usa para achar a câmera depois, de qualquer lugar.
     */
    suspend fun fillSerials() = withContext(Dispatchers.IO) {
        for (camera in App.cameras.cameras.value) {
            if (camera.serial.isNotBlank() || !NetipPool.likely(camera)) continue
            if (!isOpen(camera.host, camera.netipPort, 800)) continue
            val sn = runCatching { NetipPool.use(camera) { it.systemInfo()?.optString("SerialNo") } }.getOrNull()
            if (!sn.isNullOrBlank()) {
                val fresh = App.cameras.get(camera.id) ?: continue
                App.cameras.upsert(fresh.copy(serial = sn.trim()))
            }
        }
        // Com o número de série, prepara o acesso pela nuvem (senha de acesso das câmeras novas).
        if (!Cloud.ready) return@withContext
        for (camera in App.cameras.cameras.value) {
            if (!Cloud.supports(camera) || camera.cloudToken.isNotBlank() || camera.id in prepared) continue
            if (!isOpen(camera.host, camera.netipPort, 800)) continue
            prepared += camera.id
            val updated = runCatching { Cloud.prepareAtHome(camera) }.getOrNull() ?: continue
            App.cameras.get(camera.id)?.let { App.cameras.upsert(it.copy(cloudToken = updated.cloudToken)) }
        }
    }

    private val prepared = java.util.Collections.synchronizedSet(mutableSetOf<String>())

    fun isOpen(host: String, port: Int, timeoutMs: Int): Boolean = runCatching {
        Socket().use { it.connect(InetSocketAddress(host, port), timeoutMs) }
        true
    }.getOrDefault(false)

    // A rota vale até a rede do celular mudar (aí é refeita na hora).
    private const val CACHE_MS = 30 * 60_000L
}
