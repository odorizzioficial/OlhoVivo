package com.odorizzi.olhovivo.p2p

import android.app.Application
import android.content.Context
import android.os.Message
import android.util.Log
import com.basic.G
import com.lib.FunSDK
import com.lib.IFunSDKResult
import com.lib.MsgContent
import com.lib.sdk.struct.SDBDeviceInfo
import com.manager.XMFunSDKManager
import com.manager.account.LocalAccountManager
import com.manager.db.DevDataCenter
import com.manager.db.XMDevInfo
import com.manager.device.DeviceManager
import com.odorizzi.olhovivo.BuildConfig
import com.odorizzi.olhovivo.data.Brand
import com.odorizzi.olhovivo.data.Camera
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.suspendCancellableCoroutine
import kotlinx.coroutines.withContext
import kotlinx.coroutines.withTimeoutOrNull
import kotlinx.coroutines.sync.withLock
import org.json.JSONObject
import java.util.concurrent.ConcurrentHashMap
import kotlin.coroutines.resume

/**
 * Nuvem P2P da Xiongmai/JFTech, a mesma que o ICSee e o Xmeye usam.
 *
 * A câmera fica sempre conectada aos servidores deles; o app chega nela só pelo
 * número de série (sem abrir portas no roteador, funciona em dados móveis e
 * atrás de CGNAT). Usa o SDK oficial (FunSDK) no modo "sem conta": só serial,
 * usuário e senha da câmera, nada de cadastro na nuvem.
 *
 * O SDK exige as chaves de desenvolvedor do app (AppUuid, AppKey, AppSecret,
 * MovedCard), gratuitas em https://aops.jftech.com. Elas podem vir do
 * local.properties (jf.appUuid...) ou ser digitadas em Configurações.
 */
object Cloud {
    private const val TAG = "OlhoVivoCloud"
    private const val PREFS = "cloud_p2p"

    data class Keys(val uuid: String, val key: String, val secret: String, val movedCard: Int) {
        val complete: Boolean get() = uuid.isNotBlank() && key.isNotBlank() && secret.isNotBlank() && movedCard > 0
    }

    enum class State { NO_KEYS, UNSUPPORTED, READY, ERROR }

    private val _state = MutableStateFlow(State.NO_KEYS)
    val state: StateFlow<State> = _state.asStateFlow()
    val ready: Boolean get() = _state.value == State.READY

    private lateinit var app: Application
    val appContext: Context get() = app
    private var userId = 0
    private val registered = ConcurrentHashMap<String, String>() // serial -> senha registrada
    private val loggedIn = ConcurrentHashMap.newKeySet<String>()

    fun keys(context: Context = app): Keys {
        val p = context.getSharedPreferences(PREFS, Context.MODE_PRIVATE)
        return Keys(
            uuid = p.getString("uuid", null)?.ifBlank { null } ?: BuildConfig.JF_APP_UUID,
            key = p.getString("key", null)?.ifBlank { null } ?: BuildConfig.JF_APP_KEY,
            secret = p.getString("secret", null)?.ifBlank { null } ?: BuildConfig.JF_APP_SECRET,
            movedCard = p.getInt("moved", 0).takeIf { it > 0 } ?: BuildConfig.JF_MOVED_CARD
        )
    }

    fun saveKeys(keys: Keys) {
        app.getSharedPreferences(PREFS, Context.MODE_PRIVATE).edit()
            .putString("uuid", keys.uuid.trim())
            .putString("key", keys.key.trim())
            .putString("secret", keys.secret.trim())
            .putInt("moved", keys.movedCard)
            .apply()
        start()
    }

    fun init(application: Application) {
        app = application
        // Carrega a biblioteca (pesada, ~35 MB) em segundo plano; depois inicia na thread principal.
        Thread({
            runCatching { XMFunSDKManager.getInstance() }
            android.os.Handler(android.os.Looper.getMainLooper()).post { start() }
        }, "funsdk-load").apply { priority = Thread.MIN_PRIORITY; start() }
    }

    @Synchronized
    private fun start() {
        if (_state.value == State.READY) return
        val k = keys()
        if (!k.complete) {
            _state.value = State.NO_KEYS
            return
        }
        _state.value = try {
            val sdk = XMFunSDKManager.getInstance()
            if (!sdk.isLoadLibrarySuccess) {
                State.UNSUPPORTED // celular sem ARM (ex.: emulador x86)
            } else {
                sdk.initXMCloudPlatform(app, k.uuid, k.key, k.secret, k.movedCard, true)
                LocalAccountManager.getInstance().init()
                userId = FunSDK.GetId(userId, Callback)
                State.READY
            }
        } catch (t: Throwable) {
            Log.w(TAG, "FunSDK init failed", t)
            State.ERROR
        }
    }

    /** Pode ir pela nuvem: Xiongmai com número de série conhecido. */
    fun supports(camera: Camera): Boolean =
        camera.serial.length >= 8 && (camera.brand == Brand.ICSEE || camera.brand == Brand.XMEYE || camera.onvifPort == 8899)

    /** Põe a câmera no cadastro local do SDK (serial + usuário + senha). */
    private fun register(camera: Camera) {
        val sn = camera.serial
        val key = camera.password + "|" + camera.cloudToken
        if (registered[sn] == key) return
        val user = camera.username.ifBlank { "admin" }
        val sdb = SDBDeviceInfo()
        G.SetValue(sdb.st_0_Devmac, sn)
        G.SetValue(sdb.st_1_Devname, camera.name)
        G.SetValue(sdb.st_4_loginName, user)
        G.SetValue(sdb.st_5_loginPsw, camera.password)
        val info = XMDevInfo()
        info.sdbDevInfoToXMDevInfo(sdb)
        info.setDevUserName(user)
        info.setDevPassword(camera.password)
        if (camera.cloudToken.isNotBlank()) {
            sdb.setDevToken(camera.cloudToken)
            info.setDevToken(camera.cloudToken)
        }
        DevDataCenter.getInstance().addDev(info)
        FunSDK.AddDevInfoToDataCenterAsync(userId, G.ObjToBytes(info.sdbDevInfo), 0, 0, "", 5000, 0)
        DeviceManager.getInstance().setLocalDevLoginInfo(sn, user, camera.password, camera.cloudToken)
        if (camera.cloudToken.isNotBlank()) runCatching { FunSDK.DevSetLocalEncToken(sn, camera.cloudToken) }
        registered[sn] = key
    }

    /** A rede mudou: as conexões antigas pela nuvem não valem mais. */
    fun resetLogins() {
        loggedIn.clear()
    }

    /** Conecta na câmera pela nuvem (tenta 2 vezes: direto e, se falhar, de novo pelo servidor). */
    suspend fun login(camera: Camera): Boolean {
        if (loginOnce(camera)) return true
        if (!ready || !supports(camera)) return false
        kotlinx.coroutines.delay(800)
        return loginOnce(camera)
    }

    private val loginLocks = java.util.concurrent.ConcurrentHashMap<String, kotlinx.coroutines.sync.Mutex>()

    private suspend fun loginOnce(camera: Camera): Boolean =
        loginLocks.getOrPut(camera.serial) { kotlinx.coroutines.sync.Mutex() }.withLock { loginInner(camera) }

    private suspend fun loginInner(camera: Camera): Boolean {
        if (!ready || !supports(camera)) return false
        if (camera.serial in loggedIn) return true
        return withContext(Dispatchers.Main) {
            runCatching { register(camera) }.onFailure { Log.w(TAG, "register", it) }
            // Pergunta ao servidor se a câmera está online (e por qual caminho) antes de entrar.
            withTimeoutOrNull(5_000) {
                suspendCancellableCoroutine { cont ->
                    val started = runCatching {
                        LocalAccountManager.getInstance().updateDevStateFromServer(object : com.manager.account.BaseAccountManager.OnDevStateListener {
                            override fun onUpdateDevState(devId: String?) = Unit
                            override fun onUpdateCompleted() {
                                if (cont.isActive) cont.resume(Unit)
                            }
                        }, camera.serial)
                    }.isSuccess
                    if (!started && cont.isActive) cont.resume(Unit)
                }
            }
            online = runCatching { LocalAccountManager.getInstance().getDevState(camera.serial) }.getOrDefault(-1)
            val ok = withTimeoutOrNull(20_000) {
                suspendCancellableCoroutine { cont ->
                    val started = runCatching {
                        DeviceManager.getInstance().loginDev(camera.serial, object : DeviceManager.OnDevManagerListener<Any?> {
                            override fun onSuccess(devId: String?, operationType: Int, result: Any?) {
                                if (cont.isActive) cont.resume(true)
                            }

                            override fun onFailed(devId: String?, msgId: Int, jsonName: String?, errorId: Int) {
                                Log.w(TAG, "login failed $errorId")
                                lastError = errorId
                                if (cont.isActive) cont.resume(false)
                            }
                        })
                    }.getOrDefault(false)
                    if (!started && cont.isActive) cont.resume(false)
                }
            } ?: false
            if (ok) loggedIn += camera.serial
            ok
        }
    }

    /** Estado da câmera no servidor (0 = offline) na última tentativa. */
    @Volatile
    var online: Int = -1
        private set

    /**
     * Em casa: entra na câmera pelo SDK (acha pela rede local) e guarda a
     * senha de acesso pela nuvem que as câmeras novas exigem. Sem isso, na
     * rua a câmera recusa a conexão.
     */
    suspend fun prepareAtHome(camera: Camera): Camera? {
        if (!ready || !supports(camera)) return null
        forget(camera.serial)
        if (!login(camera)) return null
        val token = withContext(Dispatchers.Main) { runCatching { FunSDK.DevGetLocalEncToken(camera.serial) }.getOrNull() }
        return if (!token.isNullOrBlank() && token != camera.cloudToken) camera.copy(cloudToken = token) else null
    }

    /** Último código de erro do SDK (para mostrar ao usuário). */
    @Volatile
    var lastError: Int = 0
        private set

    fun forget(serial: String) {
        loggedIn -= serial
        runCatching { DeviceManager.getInstance().logoutDev(serial) }
    }

    /**
     * Envia um comando no mesmo formato JSON do protocolo local (NETIP), só
     * que pela nuvem. Usado pelo PTZ (OPPTZControl) e pelas posições salvas.
     */
    fun command(serial: String, code: Int, name: String, value: Any) {
        if (!ready) return
        val body = JSONObject().put("Name", name).put("SessionID", "0x0000000001").put(name, value)
        val bytes = body.toString().toByteArray()
        runCatching { FunSDK.DevCmdGeneral(userId, serial, code, name, -1, 5000, bytes, 0, 0) }
            .onFailure { Log.w(TAG, "cmd $name", it) }
    }

    // ---------- Comandos com resposta (mesmo JSON do protocolo local) ----------

    private class Reply(val result: Int, val data: ByteArray?)

    private val seq = java.util.concurrent.atomic.AtomicInteger(1000)
    private val pending = ConcurrentHashMap<Int, java.util.concurrent.CompletableFuture<Reply>>()

    /** Entra na câmera pela nuvem (bloqueia; chame fora da thread principal). */
    fun loginBlocking(camera: Camera): Boolean = kotlinx.coroutines.runBlocking { login(camera) }

    /**
     * Manda um comando NETIP ([code] + corpo JSON) pela nuvem e espera a
     * resposta da câmera, que vem no mesmo formato do Wi-Fi. Bloqueia.
     */
    fun request(serial: String, code: Int, name: String, body: JSONObject, waitReply: Boolean = true, timeoutMs: Long = 12_000): JSONObject? {
        if (!ready) return null
        val n = seq.incrementAndGet()
        val future = java.util.concurrent.CompletableFuture<Reply>()
        if (waitReply) pending[n] = future
        val bytes = body.toString().toByteArray()
        val sent = runCatching { FunSDK.DevCmdGeneral(userId, serial, code, name, -1, timeoutMs.toInt(), bytes, 0, n) }
        if (sent.isFailure || !waitReply) {
            pending.remove(n)
            return null
        }
        val reply = runCatching { future.get(timeoutMs + 2_000, java.util.concurrent.TimeUnit.MILLISECONDS) }.getOrNull()
        pending.remove(n)
        reply ?: return null
        if (reply.result < 0) {
            lastError = reply.result
            return JSONObject().put("Name", name).put("Ret", 101)
        }
        val text = reply.data?.let { String(it, Charsets.UTF_8).trim { c -> c <= ' ' || c == '\u0000' } }
        val json = text?.let { t ->
            runCatching { JSONObject(t) }.getOrNull()
                ?: runCatching { JSONObject(t.substring(t.indexOf('{'), t.lastIndexOf('}') + 1)) }.getOrNull()
        }
        return json ?: JSONObject().put("Name", name).put("Ret", 100)
    }

    private object Callback : IFunSDKResult {
        override fun OnFunSDKResult(msg: Message, ex: MsgContent?): Int {
            if (msg.what == com.lib.EUIMSG.DEV_CMD_EN && ex != null) {
                pending.remove(ex.seq)?.complete(Reply(msg.arg1, ex.pData?.copyOf()))
            }
            return 0
        }
    }

    // ---------- Fala pela nuvem ----------

    private var talkMonitor: com.manager.device.media.monitor.MonitorManager? = null

    /** Começa a falar pela câmera (o SDK grava o microfone e manda). */
    fun talkStart(camera: Camera): Boolean {
        if (!loginBlocking(camera)) return false
        val latch = java.util.concurrent.CountDownLatch(1)
        var ok = false
        android.os.Handler(android.os.Looper.getMainLooper()).post {
            ok = runCatching {
                val m = talkMonitor ?: DeviceManager.getInstance()
                    .createMonitorPlayer(android.widget.FrameLayout(app), camera.serial).also { talkMonitor = it }
                m.initTalk(app)
                m.startTalkByDoubleDirection(app, true)
                true
            }.getOrDefault(false)
            latch.countDown()
        }
        latch.await(5, java.util.concurrent.TimeUnit.SECONDS)
        return ok
    }

    fun talkStop() {
        android.os.Handler(android.os.Looper.getMainLooper()).post {
            runCatching { talkMonitor?.stopTalkByDoubleDirection() }
            runCatching { talkMonitor?.destroyTalk() }
            runCatching { talkMonitor?.destroyPlay() }
            talkMonitor = null
        }
    }
}
