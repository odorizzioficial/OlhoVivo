package com.odorizzi.olhovivo.data

import android.app.DownloadManager
import android.content.ActivityNotFoundException
import android.content.ContentValues
import android.content.Context
import android.content.Intent
import android.net.Uri
import android.os.Build
import android.os.Environment
import android.provider.DocumentsContract
import android.provider.MediaStore
import android.util.Base64
import android.util.Log
import com.odorizzi.olhovivo.BuildConfig
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import org.json.JSONArray
import org.json.JSONObject
import java.io.File
import java.security.MessageDigest
import java.security.SecureRandom
import javax.crypto.Cipher
import javax.crypto.spec.GCMParameterSpec
import javax.crypto.spec.SecretKeySpec

/**
 * Backup automático do app (no mesmo estilo da TV Otimizada): câmeras com
 * todos os ajustes delas, e as configurações do app.
 *
 * A cada mudança, guarda sozinho:
 *  - uma cópia em "Download/OlhoVivo Backup/OlhoVivo-backup.ovb", que continua
 *    no celular mesmo se o app for desinstalado;
 *  - uma cópia interna que o backup do Google (Android) leva junto. Ao
 *    reinstalar, se o Android devolver essa cópia, o app restaura sozinho.
 *
 * O arquivo é embaralhado (AES) para que as senhas das câmeras não fiquem
 * legíveis para quem abrir o arquivo num gerenciador de arquivos.
 */
object AppBackup {

    private const val TAG = "OlhoVivoBackup"
    private const val ROOT = "OlhoVivo Backup"
    const val FILE_NAME = "OlhoVivo-backup.ovb"
    private const val MAGIC = "OLHOVIVO-BACKUP-1"
    private const val STATE_PREFS = "backup"

    /** Preferências do app que entram no backup. */
    private val PREFS = listOf("settings", "ptz_overlay", "floating", "cloud_p2p", "ai")

    data class Status(
        val enabled: Boolean = true,
        val lastAt: Long = 0L,
        val savedTo: String? = null,
        val cameras: Int = 0,
        val error: String? = null
    )

    private val _status = MutableStateFlow(Status())
    val status: StateFlow<Status> = _status.asStateFlow()

    fun init(context: Context) {
        val p = context.getSharedPreferences(STATE_PREFS, Context.MODE_PRIVATE)
        _status.value = Status(
            enabled = p.getBoolean("enabled", true),
            lastAt = p.getLong("lastAt", 0L),
            savedTo = p.getString("savedTo", null),
            cameras = p.getInt("cameras", 0)
        )
    }

    fun setEnabled(context: Context, on: Boolean) {
        context.getSharedPreferences(STATE_PREFS, Context.MODE_PRIVATE).edit().putBoolean("enabled", on).apply()
        _status.value = _status.value.copy(enabled = on)
    }

    // ---------------- Montar e ler ----------------

    fun build(context: Context, store: CameraStore): JSONObject = JSONObject().apply {
        put("app", "OlhoVivo")
        put("format", 1)
        put("appVersion", BuildConfig.VERSION_NAME)
        put("savedAt", System.currentTimeMillis())
        put("device", "${Build.MANUFACTURER} ${Build.MODEL}".trim())
        put("cameras", store.toJson())
        put("prefs", JSONObject().apply {
            PREFS.forEach { name -> put(name, prefsToJson(context, name)) }
        })
    }

    private fun prefsToJson(context: Context, name: String): JSONObject {
        val out = JSONObject()
        context.getSharedPreferences(name, Context.MODE_PRIVATE).all.forEach { (k, v) ->
            val entry = when (v) {
                is Boolean -> JSONObject().put("t", "b").put("v", v)
                is Int -> JSONObject().put("t", "i").put("v", v)
                is Long -> JSONObject().put("t", "l").put("v", v)
                is Float -> JSONObject().put("t", "f").put("v", v.toDouble())
                is String -> JSONObject().put("t", "s").put("v", v)
                is Set<*> -> JSONObject().put("t", "ss").put("v", JSONArray(v.map { it.toString() }))
                else -> null
            }
            if (entry != null) out.put(k, entry)
        }
        return out
    }

    private fun jsonToPrefs(context: Context, name: String, json: JSONObject) {
        val ed = context.getSharedPreferences(name, Context.MODE_PRIVATE).edit().clear()
        json.keys().forEach { k ->
            val e = json.optJSONObject(k) ?: return@forEach
            when (e.optString("t")) {
                "b" -> ed.putBoolean(k, e.optBoolean("v"))
                "i" -> ed.putInt(k, e.optInt("v"))
                "l" -> ed.putLong(k, e.optLong("v"))
                "f" -> ed.putFloat(k, e.optDouble("v").toFloat())
                "s" -> ed.putString(k, e.optString("v"))
                "ss" -> e.optJSONArray("v")?.let { arr -> ed.putStringSet(k, (0 until arr.length()).map { arr.optString(it) }.toSet()) }
            }
        }
        ed.commit()
    }

    fun encode(json: JSONObject): ByteArray {
        val iv = ByteArray(12).also { SecureRandom().nextBytes(it) }
        val c = Cipher.getInstance("AES/GCM/NoPadding")
        c.init(Cipher.ENCRYPT_MODE, fileKey(), GCMParameterSpec(128, iv))
        val body = Base64.encodeToString(iv + c.doFinal(json.toString().toByteArray()), Base64.NO_WRAP)
        return "$MAGIC\n$body\n".toByteArray()
    }

    /** Lê um arquivo de backup. Lança exceção se não for um backup do OlhoVivo. */
    fun decode(bytes: ByteArray): JSONObject {
        val text = String(bytes).trim()
        if (text.startsWith("{")) return JSONObject(text).also { check(it.optString("app") == "OlhoVivo") }
        val lines = text.lines()
        require(lines.firstOrNull()?.trim() == MAGIC) { "Esse arquivo não é um backup do OlhoVivo" }
        val raw = Base64.decode(lines.drop(1).joinToString("").trim(), Base64.NO_WRAP)
        val c = Cipher.getInstance("AES/GCM/NoPadding")
        c.init(Cipher.DECRYPT_MODE, fileKey(), GCMParameterSpec(128, raw, 0, 12))
        return JSONObject(String(c.doFinal(raw, 12, raw.size - 12)))
    }

    private fun fileKey() = SecretKeySpec(
        MessageDigest.getInstance("SHA-256").digest("olhovivo/backup/v1/com.odorizzi.olhovivo".toByteArray()), "AES"
    )

    fun cameraCount(json: JSONObject): Int =
        json.optJSONObject("cameras")?.optJSONArray("cameras")?.length() ?: 0

    /**
     * Restaura tudo. Depois disso o app precisa reabrir para ler as
     * configurações de novo (quem chama faz isso).
     */
    fun restore(context: Context, store: CameraStore, json: JSONObject) {
        json.optJSONObject("prefs")?.let { prefs ->
            PREFS.forEach { name -> prefs.optJSONObject(name)?.let { jsonToPrefs(context, name, it) } }
        }
        json.optJSONObject("cameras")?.let { cams ->
            val (list, tomb) = CameraStore.parse(cams)
            store.replaceAllNow(list, tomb)
        }
    }

    // ---------------- Salvar ----------------

    private fun internalFile(context: Context) = File(File(context.filesDir, "backup").apply { mkdirs() }, FILE_NAME)

    /** O último backup salvo dentro do app (o que vai para o Google Drive). */
    fun internalBytes(context: Context): ByteArray? = internalFile(context).takeIf { it.exists() }?.readBytes()

    /** Faz o backup agora (cópia interna + pasta Download). Chame fora da thread da tela. */
    fun saveNow(context: Context, store: CameraStore): Boolean {
        val json = build(context, store)
        val bytes = encode(json)
        val internalOk = runCatching { internalFile(context).writeBytes(bytes) }.isSuccess
        val savedTo = saveToDownloads(context, bytes)
        val now = System.currentTimeMillis()
        val count = cameraCount(json)
        context.getSharedPreferences(STATE_PREFS, Context.MODE_PRIVATE).edit()
            .putLong("lastAt", now).putString("savedTo", savedTo).putInt("cameras", count).apply()
        _status.value = _status.value.copy(
            lastAt = now, savedTo = savedTo ?: _status.value.savedTo, cameras = count,
            error = if (savedTo == null && !internalOk) "Não deu para salvar o backup" else null
        )
        runCatching { android.app.backup.BackupManager(context).dataChanged() }
        return savedTo != null || internalOk
    }

    private fun saveToDownloads(context: Context, bytes: ByteArray): String? = runCatching {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
            val resolver = context.contentResolver
            val rel = "${Environment.DIRECTORY_DOWNLOADS}/$ROOT/"
            // Sobrescreve o arquivo que este app já criou (depois de reinstalar, cria outro).
            val existing = resolver.query(
                MediaStore.Downloads.EXTERNAL_CONTENT_URI,
                arrayOf(MediaStore.MediaColumns._ID),
                "${MediaStore.MediaColumns.DISPLAY_NAME}=? AND ${MediaStore.MediaColumns.RELATIVE_PATH}=?",
                arrayOf(FILE_NAME, rel), null
            )?.use { c -> if (c.moveToFirst()) c.getLong(0) else null }
            val uri = if (existing != null) {
                android.content.ContentUris.withAppendedId(MediaStore.Downloads.EXTERNAL_CONTENT_URI, existing)
            } else {
                val values = ContentValues().apply {
                    put(MediaStore.MediaColumns.DISPLAY_NAME, FILE_NAME)
                    put(MediaStore.MediaColumns.MIME_TYPE, "application/octet-stream")
                    put(MediaStore.MediaColumns.RELATIVE_PATH, rel)
                }
                resolver.insert(MediaStore.Downloads.EXTERNAL_CONTENT_URI, values) ?: return null
            }
            val ok = resolver.openOutputStream(uri, "wt")?.use { it.write(bytes); true } ?: false
            if (!ok) return null
            val real = runCatching {
                resolver.query(uri, arrayOf(MediaStore.MediaColumns.RELATIVE_PATH), null, null, null)?.use { c ->
                    if (c.moveToFirst()) c.getString(0) else null
                }
            }.getOrNull()?.trim('/')
            (real ?: "${Environment.DIRECTORY_DOWNLOADS}/$ROOT").replaceFirst(Environment.DIRECTORY_DOWNLOADS, "Download")
        } else {
            @Suppress("DEPRECATION")
            val dir = File(Environment.getExternalStoragePublicDirectory(Environment.DIRECTORY_DOWNLOADS), ROOT)
            dir.mkdirs()
            File(dir, FILE_NAME).writeBytes(bytes)
            "Download/$ROOT"
        }
    }.onFailure { Log.w(TAG, "download copy", it) }.getOrNull()

    // ---------------- Restaurar sozinho ----------------

    /**
     * Na primeira abertura depois de reinstalar: se não há câmeras e o
     * Android devolveu a cópia interna (backup do Google), restaura sozinho.
     * Devolve true se restaurou.
     */
    fun autoRestoreIfFresh(context: Context, store: CameraStore): Boolean {
        if (store.cameras.value.isNotEmpty()) return false
        val f = internalFile(context)
        if (!f.exists()) return false
        return runCatching {
            val json = decode(f.readBytes())
            if (cameraCount(json) == 0) return false
            restore(context, store, json)
            true
        }.getOrDefault(false)
    }

    /** Lê um backup escolhido pela pessoa (no seletor de arquivos). */
    fun read(context: Context, uri: Uri): JSONObject =
        decode(context.contentResolver.openInputStream(uri)?.use { it.readBytes() } ?: error("Não abriu o arquivo"))

    /** Endereço inicial do seletor de arquivos: a pasta do backup. */
    fun folderUri(): Uri = DocumentsContract.buildDocumentUri(
        "com.android.externalstorage.documents", "primary:Download/$ROOT"
    )

    fun folderPath(): String = _status.value.savedTo ?: "Download/$ROOT"

    /** Abre a pasta do backup no app de arquivos. False = não deu. */
    fun openFolder(context: Context): Boolean {
        val docId = "primary:" + folderPath().trim('/')
        val folderUri = DocumentsContract.buildDocumentUri("com.android.externalstorage.documents", docId)
        val attempts = listOf(
            Intent(Intent.ACTION_VIEW).setDataAndType(folderUri, DocumentsContract.Document.MIME_TYPE_DIR)
                .addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION),
            Intent(Intent.ACTION_VIEW).setDataAndType(folderUri, "resource/folder"),
            Intent(DownloadManager.ACTION_VIEW_DOWNLOADS)
        )
        for (intent in attempts) {
            try {
                context.startActivity(intent.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK))
                return true
            } catch (_: ActivityNotFoundException) {
            } catch (_: SecurityException) {
            }
        }
        return false
    }

    /** Reabre o app do zero para ler tudo que foi restaurado. */
    fun restartApp(context: Context) {
        val intent = context.packageManager.getLaunchIntentForPackage(context.packageName)
            ?.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_CLEAR_TASK)
        if (intent != null) context.startActivity(intent)
        android.os.Handler(android.os.Looper.getMainLooper()).postDelayed({
            android.os.Process.killProcess(android.os.Process.myPid())
        }, 400)
    }
}
