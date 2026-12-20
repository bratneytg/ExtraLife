package com.extralife.app.media

import android.Manifest
import android.content.Context
import android.content.pm.PackageManager
import android.graphics.Bitmap
import android.net.Uri
import android.os.Environment
import android.os.StatFs
import android.provider.MediaStore
import android.util.Size
import com.extralife.app.data.db.MediaItem
import java.io.File
import java.io.FileInputStream
import java.io.FileOutputStream
import java.security.MessageDigest

/** Acceso a los bytes ORIGINALES (con GPS) de MediaStore, hashes, miniaturas y espacio libre. */
class MediaIo(private val context: Context) {

    fun hasMediaLocation(): Boolean =
        context.checkSelfPermission(Manifest.permission.ACCESS_MEDIA_LOCATION) == PackageManager.PERMISSION_GRANTED

    /**
     * URI del original sin redactar. Sin ACCESS_MEDIA_LOCATION, Android eliminaría la ubicación del EXIF
     * y el archivo ya no sería idéntico: en ese caso se lanza una excepción en lugar de archivar algo alterado.
     */
    fun originalUri(item: MediaItem): Uri {
        val uri = Uri.parse(item.uri ?: error("Elemento sin URI local"))
        check(hasMediaLocation()) { "Falta el permiso de ubicación de fotos: el GPS se perdería" }
        return MediaStore.setRequireOriginal(uri)
    }

    fun sha256(item: MediaItem): String {
        val md = MessageDigest.getInstance("SHA-256")
        context.contentResolver.openFileDescriptor(originalUri(item), "r")!!.use { pfd ->
            FileInputStream(pfd.fileDescriptor).use { input ->
                val buf = ByteArray(1 shl 20)
                while (true) {
                    val n = input.read(buf)
                    if (n <= 0) break
                    md.update(buf, 0, n)
                }
            }
        }
        return md.digest().joinToString("") { "%02x".format(it) }
    }

    /** Lee [length] bytes desde [offset] del original. */
    fun readChunk(item: MediaItem, offset: Long, length: Int): ByteArray {
        context.contentResolver.openFileDescriptor(originalUri(item), "r")!!.use { pfd ->
            FileInputStream(pfd.fileDescriptor).use { input ->
                val ch = input.channel
                ch.position(offset)
                val buf = java.nio.ByteBuffer.allocate(length)
                while (buf.hasRemaining()) {
                    if (ch.read(buf) <= 0) break
                }
                return buf.array().copyOf(buf.position())
            }
        }
    }

    /**
     * Copia ligera para navegar rápido: JPEG del tamaño y calidad configurados, en almacenamiento privado.
     * Las fotos se decodifican desde el original al tamaño pedido (la miniatura del sistema es mucho más
     * pequeña, ~512 px); los vídeos usan un fotograma del propio vídeo.
     */
    fun makeThumbnail(item: MediaItem, maxSize: Int, quality: Int): String? = runCatching {
        val uri = Uri.parse(item.uri ?: return null)
        val bmp = if (item.mediaType == "image") runCatching {
            android.graphics.ImageDecoder.decodeBitmap(android.graphics.ImageDecoder.createSource(context.contentResolver, uri)) { d, info, _ ->
                val w = info.size.width; val h = info.size.height
                val scale = minOf(1f, maxSize.toFloat() / maxOf(w, h))
                d.setTargetSize((w * scale).toInt().coerceAtLeast(1), (h * scale).toInt().coerceAtLeast(1))
                d.allocator = android.graphics.ImageDecoder.ALLOCATOR_SOFTWARE
            }
        }.getOrNull() else null
        saveThumb(bmp ?: context.contentResolver.loadThumbnail(uri, Size(maxSize, maxSize), null), "${item.sha256 ?: item.id}.jpg", quality)
    }.getOrNull()

    /** Copia ligera de un vídeo: MP4 de calidad reducida (lado corto [shortSide]) a partir de [source]. */
    suspend fun makeVideoPreview(item: MediaItem, source: Uri, shortSide: Int, onProgress: (Int) -> Unit = {}): String {
        val out = File(VideoTools.previewDir(context), "${item.sha256 ?: item.id}.mp4")
        VideoTools.export(context, source, out, VideoTools.previewOptions(shortSide), onProgress)
        return out.absolutePath
    }

    fun saveThumbBytes(bytes: ByteArray, name: String): String {
        val f = File(thumbDir(), name)
        FileOutputStream(f).use { it.write(bytes) }
        return f.absolutePath
    }

    private fun saveThumb(bmp: Bitmap, name: String, quality: Int): String {
        val f = File(thumbDir(), name)
        FileOutputStream(f).use { bmp.compress(Bitmap.CompressFormat.JPEG, quality.coerceIn(30, 100), it) }
        bmp.recycle()
        return f.absolutePath
    }

    fun thumbDir(): File = File(context.filesDir, "thumbs").apply { mkdirs() }

    fun freeBytes(): Long = StatFs(Environment.getExternalStorageDirectory().path).availableBytes
}
