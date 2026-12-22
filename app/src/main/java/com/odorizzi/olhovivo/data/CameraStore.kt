package com.odorizzi.olhovivo.data

import android.content.Context
import android.security.keystore.KeyGenParameterSpec
import android.security.keystore.KeyProperties
import android.util.Log
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import org.json.JSONArray
import org.json.JSONObject
import java.io.File
import java.security.KeyStore
import javax.crypto.Cipher
import javax.crypto.KeyGenerator
import javax.crypto.SecretKey
import javax.crypto.spec.GCMParameterSpec

/**
 * Criptografa arquivos com uma chave AES guardada no Android Keystore: a
 * chave nunca sai do aparelho, então copiar o arquivo não revela as senhas.
 */
object LocalCrypto {
    private const val ALIAS = "olhovivo_store_key"
    private const val TRANSFORMATION = "AES/GCM/NoPadding"

    private fun key(): SecretKey {
        val ks = KeyStore.getInstance("AndroidKeyStore").apply { load(null) }
        (ks.getEntry(ALIAS, null) as? KeyStore.SecretKeyEntry)?.let { return it.secretKey }
        val gen = KeyGenerator.getInstance(KeyProperties.KEY_ALGORITHM_AES, "AndroidKeyStore")
        gen.init(
            KeyGenParameterSpec.Builder(ALIAS, KeyProperties.PURPOSE_ENCRYPT or KeyProperties.PURPOSE_DECRYPT)
                .setBlockModes(KeyProperties.BLOCK_MODE_GCM)
                .setEncryptionPaddings(KeyProperties.ENCRYPTION_PADDING_NONE)
                .setKeySize(256)
                .build()
        )
        return gen.generateKey()
    }

    fun encrypt(plain: ByteArray): ByteArray {
        val cipher = Cipher.getInstance(TRANSFORMATION)
        cipher.init(Cipher.ENCRYPT_MODE, key())
        val iv = cipher.iv
        return byteArrayOf(iv.size.toByte()) + iv + cipher.doFinal(plain)
    }

    fun decrypt(data: ByteArray): ByteArray {
        val ivLen = data[0].toInt()
        val iv = data.copyOfRange(1, 1 + ivLen)
        val cipher = Cipher.getInstance(TRANSFORMATION)
        cipher.init(Cipher.DECRYPT_MODE, key(), GCMParameterSpec(128, iv))
        return cipher.doFinal(data, 1 + ivLen, data.size - 1 - ivLen)
    }
}

/**
 * Lista de câmeras do aparelho. Fica num arquivo criptografado e é a fonte
 * que a tela observa. Câmeras apagadas viram "lápides" para que a
 * sincronização com o Google não as traga de volta de outro celular.
 */
class CameraStore(context: Context) {

    private val file = File(context.filesDir, "cameras.bin")
    private val _cameras = MutableStateFlow<List<Camera>>(emptyList())
    val cameras: StateFlow<List<Camera>> = _cameras.asStateFlow()

    /** id → quando foi apagada. */
    var deleted: Map<String, Long> = emptyMap()
        private set

    /** Chamado a cada mudança feita pela pessoa (para enviar ao Google). */
    var onChanged: (() -> Unit)? = null

    init {
        load()
    }

    fun get(id: String): Camera? = _cameras.value.firstOrNull { it.id == id }

    fun upsert(camera: Camera) {
        val updated = camera.copy(updatedAt = System.currentTimeMillis())
        val list = _cameras.value.toMutableList()
        val idx = list.indexOfFirst { it.id == camera.id }
        if (idx >= 0) list[idx] = updated else list.add(updated)
        deleted = deleted - camera.id
        commit(list)
        onChanged?.invoke()
    }

    fun remove(id: String) {
        deleted = deleted + (id to System.currentTimeMillis())
        commit(_cameras.value.filterNot { it.id == id })
        onChanged?.invoke()
    }

    fun move(id: String, delta: Int) {
        val list = _cameras.value.toMutableList()
        val from = list.indexOfFirst { it.id == id }
        val to = from + delta
        if (from < 0 || to !in list.indices) return
        list.add(to, list.removeAt(from))
        commit(list)
        onChanged?.invoke()
    }

    /** Usado pela sincronização: substitui tudo sem avisar de volta. */
    fun replaceAll(list: List<Camera>, tombstones: Map<String, Long>) {
        deleted = tombstones
        commit(list)
    }

    /** Restaurar backup: substitui tudo e grava no disco antes de voltar. */
    fun replaceAllNow(list: List<Camera>, tombstones: Map<String, Long>) {
        deleted = tombstones
        _cameras.value = list
        val json = toJson().toString()
        writer.submit { runCatching { file.writeBytes(LocalCrypto.encrypt(json.toByteArray())) } }.get()
        onChanged?.invoke()
    }

    fun clear() {
        deleted = emptyMap()
        commit(emptyList())
    }

    fun toJson(): JSONObject = JSONObject().apply {
        put("version", 1)
        put("savedAt", System.currentTimeMillis())
        put("cameras", JSONArray().apply { _cameras.value.forEach { put(it.toJson()) } })
        put("deleted", JSONObject().apply { deleted.forEach { (k, v) -> put(k, v) } })
    }

    private val writer = java.util.concurrent.Executors.newSingleThreadExecutor()

    /** Atualiza na hora e grava no disco em segundo plano (sem travar a tela). */
    private fun commit(list: List<Camera>) {
        _cameras.value = list
        val json = toJson().toString()
        writer.execute {
            try {
                file.writeBytes(LocalCrypto.encrypt(json.toByteArray()))
            } catch (t: Throwable) {
                Log.e(TAG, "Falha ao salvar câmeras", t)
            }
        }
    }

    private fun load() {
        if (!file.exists()) return
        try {
            val json = JSONObject(String(LocalCrypto.decrypt(file.readBytes())))
            val (list, tomb) = parse(json)
            deleted = tomb
            _cameras.value = list
        } catch (t: Throwable) {
            Log.e(TAG, "Falha ao ler câmeras", t)
        }
    }

    companion object {
        private const val TAG = "CameraStore"

        fun parse(json: JSONObject): Pair<List<Camera>, Map<String, Long>> {
            val arr = json.optJSONArray("cameras") ?: JSONArray()
            val list = (0 until arr.length()).mapNotNull { i ->
                arr.optJSONObject(i)?.let { runCatching { Camera.fromJson(it) }.getOrNull() }
            }
            val tombJson = json.optJSONObject("deleted")
            val tomb = mutableMapOf<String, Long>()
            tombJson?.keys()?.forEach { k -> tomb[k] = tombJson.optLong(k) }
            return list to tomb
        }

        /**
         * Junta o que está no aparelho com o que veio do Google: em cada
         * câmera vence a versão mais recente; apagadas depois da última
         * edição continuam apagadas. A ordem do aparelho é mantida.
         */
        fun merge(
            local: List<Camera>, localDeleted: Map<String, Long>,
            remote: List<Camera>, remoteDeleted: Map<String, Long>
        ): Pair<List<Camera>, Map<String, Long>> {
            val tomb = (localDeleted.keys + remoteDeleted.keys).associateWith {
                maxOf(localDeleted[it] ?: 0L, remoteDeleted[it] ?: 0L)
            }
            val byId = LinkedHashMap<String, Camera>()
            local.forEach { byId[it.id] = it }
            remote.forEach { r ->
                val l = byId[r.id]
                if (l == null || r.updatedAt > l.updatedAt) byId[r.id] = r
            }
            val result = byId.values.filter { cam -> (tomb[cam.id] ?: 0L) < cam.updatedAt }
            val liveIds = result.map { it.id }.toSet()
            return result to tomb.filterKeys { it !in liveIds }
        }
    }
}
