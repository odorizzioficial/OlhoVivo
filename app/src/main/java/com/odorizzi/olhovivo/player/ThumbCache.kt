package com.odorizzi.olhovivo.player

import android.content.Context
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.util.LruCache
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import java.io.File

/**
 * Última imagem de cada câmera (pequena, em memória e em disco). Aparece na
 * hora em que você abre o app, enquanto o vídeo ao vivo conecta, então a
 * tela nunca fica preta esperando.
 */
object ThumbCache {

    private val memory = object : LruCache<String, Bitmap>(16 * 1024 * 1024) {
        override fun sizeOf(key: String, value: Bitmap): Int = value.byteCount
    }

    private fun file(context: Context, id: String) =
        File(File(context.cacheDir, "thumbs").apply { mkdirs() }, "$id.jpg")

    fun peek(id: String): Bitmap? = memory.get(id)

    suspend fun load(context: Context, id: String): Bitmap? {
        memory.get(id)?.let { return it }
        return withContext(Dispatchers.IO) {
            val f = file(context, id)
            if (!f.exists()) return@withContext null
            runCatching { BitmapFactory.decodeFile(f.absolutePath) }.getOrNull()?.also { memory.put(id, it) }
        }
    }

    suspend fun save(context: Context, id: String, bitmap: Bitmap) {
        memory.put(id, bitmap)
        withContext(Dispatchers.IO) {
            runCatching {
                file(context, id).outputStream().use { bitmap.compress(Bitmap.CompressFormat.JPEG, 80, it) }
            }
        }
    }

    fun remove(context: Context, id: String) {
        memory.remove(id)
        runCatching { file(context, id).delete() }
    }
}
