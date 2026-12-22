package com.odorizzi.olhovivo.util

import android.content.ContentValues
import android.content.Context
import android.graphics.Bitmap
import android.os.Build
import android.os.Environment
import android.provider.MediaStore
import android.os.Handler
import android.os.Looper
import android.view.PixelCopy
import android.view.SurfaceView
import android.view.TextureView
import kotlinx.coroutines.suspendCancellableCoroutine
import kotlin.coroutines.resume
import androidx.media3.ui.PlayerView
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import java.io.File
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

/** Tira uma foto do que a câmera está mostrando e salva em Imagens/OlhoVivo. */
object Snapshot {

    fun capture(view: PlayerView?): Bitmap? = (view?.videoSurfaceView as? TextureView)?.bitmap

    /** Foto do que a tela cheia (OpenGL) está mostrando, já com o recorte das lentes. */
    suspend fun capture(view: SurfaceView?): Bitmap? {
        if (view == null || view.width == 0 || view.height == 0) return null
        val bitmap = Bitmap.createBitmap(view.width, view.height, Bitmap.Config.ARGB_8888)
        return suspendCancellableCoroutine { cont ->
            runCatching {
                PixelCopy.request(view, bitmap, { result ->
                    cont.resume(if (result == PixelCopy.SUCCESS) bitmap else null)
                }, Handler(Looper.getMainLooper()))
            }.onFailure { cont.resume(null) }
        }
    }

    /** Nome de pasta seguro para a câmera ("Câmera 1" continua "Câmera 1"). */
    fun folderName(cameraName: String): String =
        cameraName.replace(Regex("[\\\\/:*?\"<>|]+"), " ").trim().ifBlank { "Camera" }

    /** Pasta da câmera na galeria: DCIM/OlhoVivo/<câmera>/Fotos ou Videos. */
    fun relativeDir(cameraName: String, video: Boolean): String =
        Environment.DIRECTORY_DCIM + "/OlhoVivo/" + folderName(cameraName) + if (video) "/Videos" else "/Fotos"

    /** Android 8/9: mesma estrutura dentro da pasta do app. */
    fun legacyDir(context: Context, cameraName: String, video: Boolean): File =
        File(context.getExternalFilesDir(null), "OlhoVivo/" + folderName(cameraName) + if (video) "/Videos" else "/Fotos").apply { mkdirs() }

    suspend fun save(context: Context, bitmap: Bitmap, cameraName: String): Boolean = withContext(Dispatchers.IO) {
        val stamp = SimpleDateFormat("yyyyMMdd_HHmmss", Locale.US).format(Date())
        val safe = cameraName.replace(Regex("[^A-Za-z0-9]+"), "_").trim('_').ifBlank { "camera" }
        val name = "OlhoVivo_${safe}_$stamp.jpg"
        runCatching {
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
                val values = ContentValues().apply {
                    put(MediaStore.Images.Media.DISPLAY_NAME, name)
                    put(MediaStore.Images.Media.MIME_TYPE, "image/jpeg")
                    put(MediaStore.Images.Media.RELATIVE_PATH, relativeDir(cameraName, video = false))
                }
                val uri = context.contentResolver.insert(MediaStore.Images.Media.EXTERNAL_CONTENT_URI, values)
                    ?: return@runCatching false
                context.contentResolver.openOutputStream(uri)?.use {
                    bitmap.compress(Bitmap.CompressFormat.JPEG, 92, it)
                } ?: false
            } else {
                val dir = legacyDir(context, cameraName, video = false)
                File(dir, name).outputStream().use { bitmap.compress(Bitmap.CompressFormat.JPEG, 92, it) }
            }
        }.getOrDefault(false)
    }

    /** Move a gravação (MP4) para Filmes/OlhoVivo na galeria. */
    suspend fun saveVideo(context: Context, file: File, cameraName: String, fileLabel: String = cameraName): Boolean = withContext(Dispatchers.IO) {
        val stamp = SimpleDateFormat("yyyyMMdd_HHmmss", Locale.US).format(Date())
        val safe = cameraName.replace(Regex("[^A-Za-z0-9]+"), "_").trim('_').ifBlank { "camera" }
        val name = "OlhoVivo_${fileLabel.replace(Regex("[^A-Za-z0-9]+"), "_").trim('_').ifBlank { safe }}_$stamp.mp4"
        val ok = runCatching {
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
                val values = ContentValues().apply {
                    put(MediaStore.Video.Media.DISPLAY_NAME, name)
                    put(MediaStore.Video.Media.MIME_TYPE, "video/mp4")
                    put(MediaStore.Video.Media.RELATIVE_PATH, relativeDir(cameraName, video = true))
                }
                val uri = context.contentResolver.insert(MediaStore.Video.Media.EXTERNAL_CONTENT_URI, values)
                    ?: return@runCatching false
                context.contentResolver.openOutputStream(uri)?.use { out -> file.inputStream().use { it.copyTo(out) } }
                true
            } else {
                val dir = legacyDir(context, cameraName, video = true)
                file.copyTo(File(dir, name), overwrite = true)
                true
            }
        }.getOrDefault(false)
        runCatching { file.delete() }
        ok
    }
}
