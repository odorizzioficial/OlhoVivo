package com.odorizzi.olhovivo.util

import android.content.ContentUris
import android.content.Context
import android.content.Intent
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.media.MediaCodec
import android.media.MediaFormat
import android.media.MediaMuxer
import android.media.ThumbnailUtils
import android.net.Uri
import android.os.Build
import android.os.Environment
import android.provider.MediaStore
import android.util.Size
import androidx.core.content.FileProvider
import com.odorizzi.olhovivo.netip.Nal
import com.odorizzi.olhovivo.netip.XmFrameParser
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import java.io.File
import java.nio.ByteBuffer

/** Foto ou vídeo salvo pelo app (DCIM/OlhoVivo/<câmera>/Fotos e /Videos). */
data class MediaItem(
    val uri: Uri,
    val name: String,
    val isVideo: Boolean,
    val date: Long,
    val size: Long,
    /** Pasta da câmera ("Câmera 1"). */
    val camera: String = "",
    /** Só no Android 8/9 (arquivos na pasta do app). */
    val file: File? = null
)

object MediaRepo {

    /** Nome da câmera a partir da pasta (novo) ou do nome do arquivo (versões antigas). */
    private fun cameraOf(relativePath: String?, name: String): String {
        val path = relativePath.orEmpty().trimEnd('/')
        val parts = path.split('/')
        val idx = parts.indexOf("OlhoVivo")
        if (idx >= 0 && idx + 1 < parts.size) {
            val c = parts[idx + 1]
            if (c != "Fotos" && c != "Videos") return c
        }
        // Antigo: OlhoVivo_<Camera>_20241218_101010.jpg
        val m = Regex("^OlhoVivo_(.+?)(?:_cartao_.*)?_\\d{8}_\\d{6}").find(name)
        return m?.groupValues?.get(1)?.replace('_', ' ') ?: "OlhoVivo"
    }

    suspend fun list(context: Context): List<MediaItem> = withContext(Dispatchers.IO) {
        val items = mutableListOf<MediaItem>()
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
            listOf(
                MediaStore.Images.Media.EXTERNAL_CONTENT_URI to false,
                MediaStore.Video.Media.EXTERNAL_CONTENT_URI to true
            ).forEach { (base, video) ->
                val projection = arrayOf(
                    MediaStore.MediaColumns._ID,
                    MediaStore.MediaColumns.DISPLAY_NAME,
                    MediaStore.MediaColumns.DATE_ADDED,
                    MediaStore.MediaColumns.SIZE,
                    MediaStore.MediaColumns.RELATIVE_PATH
                )
                runCatching {
                    context.contentResolver.query(
                        base, projection,
                        "${MediaStore.MediaColumns.RELATIVE_PATH} LIKE ?", arrayOf("%OlhoVivo%"),
                        "${MediaStore.MediaColumns.DATE_ADDED} DESC"
                    )?.use { c ->
                        while (c.moveToNext()) {
                            val id = c.getLong(0)
                            val name = c.getString(1).orEmpty()
                            items += MediaItem(
                                uri = ContentUris.withAppendedId(base, id),
                                name = name,
                                isVideo = video,
                                date = c.getLong(2) * 1000,
                                size = c.getLong(3),
                                camera = cameraOf(c.getString(4), name)
                            )
                        }
                    }
                }
            }
        } else {
            val root = File(context.getExternalFilesDir(null), "OlhoVivo")
            root.listFiles()?.filter { it.isDirectory }?.forEach { camDir ->
                listOf("Fotos" to false, "Videos" to true).forEach { (sub, video) ->
                    File(camDir, sub).listFiles()?.forEach { f ->
                        items += MediaItem(fileUri(context, f), f.name, video, f.lastModified(), f.length(), camDir.name, f)
                    }
                }
            }
            // Versões antigas
            listOf(Environment.DIRECTORY_PICTURES to false, Environment.DIRECTORY_MOVIES to true).forEach { (dir, video) ->
                File(context.getExternalFilesDir(dir), "OlhoVivo").listFiles()?.forEach { f ->
                    items += MediaItem(fileUri(context, f), f.name, video, f.lastModified(), f.length(), cameraOf(null, f.name), f)
                }
            }
        }
        items.sortedByDescending { it.date }
    }

    /**
     * Apaga vários. Devolve os que o Android não deixou apagar direto (arquivos
     * de uma instalação anterior do app): esses precisam da confirmação do sistema.
     */
    suspend fun deleteMany(context: Context, list: List<MediaItem>): List<MediaItem> = withContext(Dispatchers.IO) {
        list.filterNot { item ->
            runCatching {
                item.file?.delete() ?: (context.contentResolver.delete(item.uri, null, null) > 0)
            }.getOrDefault(false)
        }
    }

    /** Pedido do sistema para apagar (Android 11+), para os que [deleteMany] não conseguiu. */
    fun deleteRequest(context: Context, list: List<MediaItem>): android.app.PendingIntent? =
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.R && list.isNotEmpty()) {
            MediaStore.createDeleteRequest(context.contentResolver, list.map { it.uri })
        } else null

    /** Compartilha vários arquivos de uma vez. */
    fun shareMany(context: Context, list: List<MediaItem>) {
        if (list.size == 1) return share(context, list[0])
        val intent = Intent(Intent.ACTION_SEND_MULTIPLE)
            .setType(if (list.all { it.isVideo }) "video/mp4" else if (list.none { it.isVideo }) "image/jpeg" else "*/*")
            .putParcelableArrayListExtra(Intent.EXTRA_STREAM, ArrayList(list.map { it.uri }))
            .addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
        context.startActivity(Intent.createChooser(intent, com.odorizzi.olhovivo.util.t("Compartilhar")).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK))
    }

    fun fileUri(context: Context, file: File): Uri =
        FileProvider.getUriForFile(context, "${context.packageName}.files", file)

    suspend fun thumbnail(context: Context, item: MediaItem, size: Int = 320): Bitmap? = withContext(Dispatchers.IO) {
        runCatching {
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
                context.contentResolver.loadThumbnail(item.uri, Size(size, size), null)
            } else if (item.isVideo) {
                @Suppress("DEPRECATION")
                ThumbnailUtils.createVideoThumbnail(item.file!!.path, MediaStore.Images.Thumbnails.MINI_KIND)
            } else {
                decodeSampled(context, item.uri, size)
            }
        }.getOrNull()
    }

    suspend fun fullImage(context: Context, item: MediaItem): Bitmap? = withContext(Dispatchers.IO) {
        runCatching { decodeSampled(context, item.uri, 2048) }.getOrNull()
    }

    private fun decodeSampled(context: Context, uri: Uri, max: Int): Bitmap? {
        val bounds = BitmapFactory.Options().apply { inJustDecodeBounds = true }
        context.contentResolver.openInputStream(uri)?.use { BitmapFactory.decodeStream(it, null, bounds) }
        var sample = 1
        while (bounds.outWidth / (sample * 2) >= max || bounds.outHeight / (sample * 2) >= max) sample *= 2
        val opts = BitmapFactory.Options().apply { inSampleSize = sample }
        return context.contentResolver.openInputStream(uri)?.use { BitmapFactory.decodeStream(it, null, opts) }
    }

    /** Compartilha o arquivo original (qualidade máxima) no WhatsApp, Instagram etc. */
    fun share(context: Context, item: MediaItem) {
        val intent = Intent(Intent.ACTION_SEND)
            .setType(if (item.isVideo) "video/mp4" else "image/jpeg")
            .putExtra(Intent.EXTRA_STREAM, item.uri)
            .addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
        context.startActivity(Intent.createChooser(intent, com.odorizzi.olhovivo.util.t("Compartilhar")).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK))
    }

    suspend fun delete(context: Context, item: MediaItem): Boolean = withContext(Dispatchers.IO) {
        runCatching {
            item.file?.delete() ?: (context.contentResolver.delete(item.uri, null, null) > 0)
        }.getOrDefault(false)
    }

    /**
     * Converte um vídeo baixado do cartão (formato de quadros da câmera) para
     * MP4, sem recompressão: a qualidade é exatamente a gravada. Sem som (o
     * áudio G.711 dessas câmeras não entra em MP4).
     */
    suspend fun xmToMp4(input: File, output: File): Boolean = withContext(Dispatchers.IO) {
        var muxer: MediaMuxer? = null
        var track = -1
        var pts = 0L
        var frames = 0
        val info = MediaCodec.BufferInfo()
        val parser = XmFrameParser()
        try {
            input.inputStream().buffered().use { stream ->
                val chunk = ByteArray(256 * 1024)
                while (true) {
                    val n = stream.read(chunk)
                    if (n < 0) break
                    parser.feed(chunk, n) { f ->
                        if (!f.isVideo) return@feed
                        if (muxer == null) {
                            if (!f.isKey) return@feed
                            val hevc = f.codec == 3
                            val csd = Nal.csd(f.data, hevc) ?: return@feed
                            val format = MediaFormat.createVideoFormat(
                                if (hevc) MediaFormat.MIMETYPE_VIDEO_HEVC else MediaFormat.MIMETYPE_VIDEO_AVC,
                                if (f.width > 0) f.width else 1920,
                                if (f.height > 0) f.height else 1080
                            )
                            csd.forEachIndexed { i, b -> format.setByteBuffer("csd-$i", ByteBuffer.wrap(b)) }
                            val m = MediaMuxer(output.absolutePath, MediaMuxer.OutputFormat.MUXER_OUTPUT_MPEG_4)
                            track = m.addTrack(format)
                            m.start()
                            muxer = m
                        }
                        info.set(0, f.data.size, pts, if (f.isKey) MediaCodec.BUFFER_FLAG_KEY_FRAME else 0)
                        muxer?.writeSampleData(track, ByteBuffer.wrap(f.data), info)
                        pts += 1_000_000L / f.fps.coerceIn(1, 60)
                        frames++
                    }
                }
            }
            muxer?.stop()
            frames > 0
        } catch (_: Exception) {
            false
        } finally {
            runCatching { muxer?.release() }
        }
    }
}
