package com.odorizzi.olhovivo.auth

import android.app.PendingIntent
import android.content.Context
import android.content.Intent
import android.util.Log
import com.google.android.gms.auth.api.identity.AuthorizationRequest
import com.google.android.gms.auth.api.identity.AuthorizationResult
import com.google.android.gms.auth.api.identity.Identity
import com.google.android.gms.common.api.ApiException
import com.google.android.gms.common.api.Scope
import com.odorizzi.olhovivo.data.AppBackup
import com.odorizzi.olhovivo.data.CameraStore
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.tasks.await
import kotlinx.coroutines.withContext
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.RequestBody.Companion.toRequestBody
import org.json.JSONObject
import java.util.concurrent.TimeUnit

/**
 * Conta Google opcional. Quem entra com o Google tem o backup (câmeras e
 * ajustes) guardado numa pasta oculta do app no Google Drive dela mesma
 * ("appDataFolder": só o OlhoVivo vê, não aparece no Drive e não ocupa
 * nada visível). Quem prefere, usa o app sem conta.
 *
 * Usa a autorização do Google Play Services: não precisa de Client ID no
 * código, só do cadastro do app (pacote + SHA-1) no Google Cloud do dono.
 */
object GoogleAccount {

    private const val TAG = "OlhoVivoGoogle"
    private const val PREFS = "account"
    private const val DRIVE_APPDATA = "https://www.googleapis.com/auth/drive.appdata"

    enum class Mode { UNSET, GOOGLE, OFFLINE }

    data class State(
        val mode: Mode = Mode.UNSET,
        val email: String = "",
        val name: String = "",
        val lastSync: Long = 0L,
        val syncing: Boolean = false,
        val error: String? = null
    ) {
        val signedIn: Boolean get() = mode == Mode.GOOGLE
    }

    private val _state = MutableStateFlow(State())
    val state: StateFlow<State> = _state.asStateFlow()
    private lateinit var app: Context
    private val mutex = Mutex()
    private val http by lazy {
        OkHttpClient.Builder().connectTimeout(15, TimeUnit.SECONDS).readTimeout(30, TimeUnit.SECONDS).build()
    }

    fun init(context: Context) {
        app = context.applicationContext
        val p = app.getSharedPreferences(PREFS, Context.MODE_PRIVATE)
        _state.value = State(
            mode = runCatching { Mode.valueOf(p.getString("mode", "UNSET")!!) }.getOrDefault(Mode.UNSET),
            email = p.getString("email", "").orEmpty(),
            name = p.getString("name", "").orEmpty(),
            lastSync = p.getLong("lastSync", 0L)
        )
    }

    private fun save(s: State) {
        _state.value = s
        app.getSharedPreferences(PREFS, Context.MODE_PRIVATE).edit()
            .putString("mode", s.mode.name).putString("email", s.email)
            .putString("name", s.name).putLong("lastSync", s.lastSync).apply()
    }

    fun useOffline() = save(State(mode = Mode.OFFLINE))

    fun signOut() = save(State(mode = Mode.OFFLINE))

    // ---------------- Autorização ----------------

    private fun request() = AuthorizationRequest.builder()
        .setRequestedScopes(listOf(Scope(DRIVE_APPDATA), Scope("email"), Scope("profile")))
        .build()

    /** Resultado da primeira etapa do login: já tem o token, ou precisa abrir a tela do Google. */
    sealed class Start {
        data class Token(val token: String) : Start()
        data class NeedsUi(val intent: PendingIntent) : Start()
        data class Failed(val message: String) : Start()
    }

    suspend fun begin(context: Context): Start = try {
        val r = Identity.getAuthorizationClient(context).authorize(request()).await()
        val pi = r.pendingIntent
        when {
            r.hasResolution() && pi != null -> Start.NeedsUi(pi)
            r.accessToken != null -> Start.Token(r.accessToken!!)
            else -> Start.Failed(friendly(null))
        }
    } catch (e: Exception) {
        Log.w(TAG, "authorize", e)
        Start.Failed(friendly(e))
    }

    /** Lê o resultado da tela do Google. */
    fun tokenFromIntent(context: Context, data: Intent?): Start = try {
        val r: AuthorizationResult = Identity.getAuthorizationClient(context).getAuthorizationResultFromIntent(data)
        r.accessToken?.let { Start.Token(it) } ?: Start.Failed(friendly(null))
    } catch (e: Exception) {
        Log.w(TAG, "result", e)
        Start.Failed(friendly(e))
    }

    /** Token sem mostrar nada (para o backup automático). Null = precisa entrar de novo. */
    private suspend fun silentToken(): String? = runCatching {
        val r = Identity.getAuthorizationClient(app).authorize(request()).await()
        if (r.hasResolution()) null else r.accessToken
    }.onFailure { Log.w(TAG, "silent", it) }.getOrNull()

    private fun friendly(e: Exception?): String {
        val code = (e as? ApiException)?.statusCode
        return when (code) {
            10 -> "O login Google ainda não foi cadastrado no Google Cloud para esta versão do app (erro 10)."
            12501, 16 -> "Login cancelado."
            7 -> "Sem internet para entrar com o Google."
            null -> e?.message?.takeIf { it.isNotBlank() } ?: "Não deu para entrar com o Google."
            else -> "Não deu para entrar com o Google (erro $code)."
        }
    }

    /**
     * Depois de ter o token: guarda a conta e junta os dados com o Drive.
     * Devolve true se trouxe um backup do Drive para um app vazio (o app
     * precisa reabrir para ler os ajustes restaurados).
     */
    suspend fun finishSignIn(token: String, store: CameraStore): Boolean = withContext(Dispatchers.IO) {
        mutex.withLock {
            _state.value = _state.value.copy(syncing = true, error = null)
            try {
                val info = get("https://www.googleapis.com/oauth2/v3/userinfo", token)?.let { JSONObject(it) }
                val signed = State(
                    mode = Mode.GOOGLE,
                    email = info?.optString("email").orEmpty(),
                    name = info?.optString("name").orEmpty()
                )
                save(signed)
                val remote = downloadBackup(token)
                var restored = false
                if (remote != null && AppBackup.cameraCount(remote) > 0) {
                    if (store.cameras.value.isEmpty()) {
                        AppBackup.restore(app, store, remote)
                        restored = true
                    } else {
                        // Os dois têm câmeras: junta (vale a versão mais nova de cada câmera).
                        val (rList, rTomb) = CameraStore.parse(remote.optJSONObject("cameras") ?: JSONObject())
                        val (list, tomb) = CameraStore.merge(store.cameras.value, store.deleted, rList, rTomb)
                        store.replaceAllNow(list, tomb)
                    }
                }
                if (!restored) {
                    AppBackup.saveNow(app, store)
                    uploadInternal(token)
                }
                save(_state.value.copy(lastSync = System.currentTimeMillis(), syncing = false))
                restored
            } catch (e: Exception) {
                Log.w(TAG, "finish", e)
                _state.value = _state.value.copy(syncing = false, error = "Entrou, mas não deu para falar com o Google Drive: ${e.message}")
                false
            }
        }
    }

    // ---------------- Backup no Drive ----------------

    /** Envia o backup atual para o Drive (chamado depois de cada backup automático). */
    suspend fun syncUp(): Boolean = withContext(Dispatchers.IO) {
        if (!_state.value.signedIn) return@withContext false
        mutex.withLock {
            _state.value = _state.value.copy(syncing = true)
            val token = silentToken()
            if (token == null) {
                _state.value = _state.value.copy(syncing = false, error = "Entre com o Google de novo para continuar o backup no Drive.")
                return@withContext false
            }
            val ok = runCatching { uploadInternal(token) }.onFailure { Log.w(TAG, "up", it) }.getOrDefault(false)
            if (ok) save(_state.value.copy(lastSync = System.currentTimeMillis(), syncing = false, error = null))
            else _state.value = _state.value.copy(syncing = false, error = "Não deu para enviar o backup ao Google Drive agora.")
            ok
        }
    }

    /** Baixa o backup do Drive (para a pessoa restaurar). */
    suspend fun fetchRemote(): JSONObject? = withContext(Dispatchers.IO) {
        val token = silentToken() ?: return@withContext null
        runCatching { downloadBackup(token) }.getOrNull()
    }

    private fun uploadInternal(token: String): Boolean {
        val bytes = AppBackup.internalBytes(app) ?: return false
        val id = findFileId(token)
        val media = "application/octet-stream".toMediaType()
        val req = if (id != null) {
            Request.Builder()
                .url("https://www.googleapis.com/upload/drive/v3/files/$id?uploadType=media")
                .header("Authorization", "Bearer $token")
                .patch(bytes.toRequestBody(media))
                .build()
        } else {
            val boundary = "olhovivo" + System.nanoTime()
            val meta = JSONObject().put("name", AppBackup.FILE_NAME)
                .put("parents", org.json.JSONArray().put("appDataFolder")).toString()
            val body = java.io.ByteArrayOutputStream().apply {
                write("--$boundary\r\nContent-Type: application/json; charset=UTF-8\r\n\r\n$meta\r\n".toByteArray())
                write("--$boundary\r\nContent-Type: application/octet-stream\r\n\r\n".toByteArray())
                write(bytes)
                write("\r\n--$boundary--\r\n".toByteArray())
            }.toByteArray()
            Request.Builder()
                .url("https://www.googleapis.com/upload/drive/v3/files?uploadType=multipart")
                .header("Authorization", "Bearer $token")
                .post(body.toRequestBody("multipart/related; boundary=$boundary".toMediaType()))
                .build()
        }
        http.newCall(req).execute().use { r ->
            if (!r.isSuccessful) Log.w(TAG, "upload ${r.code} ${r.body?.string()}")
            return r.isSuccessful
        }
    }

    private fun findFileId(token: String): String? {
        val q = java.net.URLEncoder.encode("name='${AppBackup.FILE_NAME}' and trashed=false", "UTF-8")
        val body = get("https://www.googleapis.com/drive/v3/files?spaces=appDataFolder&fields=files(id,modifiedTime)&orderBy=modifiedTime%20desc&q=$q", token)
            ?: return null
        val files = JSONObject(body).optJSONArray("files") ?: return null
        return if (files.length() > 0) files.getJSONObject(0).optString("id").ifBlank { null } else null
    }

    private fun downloadBackup(token: String): JSONObject? {
        val id = findFileId(token) ?: return null
        val req = Request.Builder().url("https://www.googleapis.com/drive/v3/files/$id?alt=media")
            .header("Authorization", "Bearer $token").build()
        http.newCall(req).execute().use { r ->
            if (!r.isSuccessful) return null
            val bytes = r.body?.bytes() ?: return null
            return runCatching { AppBackup.decode(bytes) }.getOrNull()
        }
    }

    private fun get(url: String, token: String): String? {
        val req = Request.Builder().url(url).header("Authorization", "Bearer $token").build()
        http.newCall(req).execute().use { r ->
            if (!r.isSuccessful) {
                Log.w(TAG, "GET ${r.code} $url")
                if (r.code == 403 || r.code == 401) error("Google Drive recusou (${r.code}). Confira se a Google Drive API está ativada.")
                return null
            }
            return r.body?.string()
        }
    }
}
