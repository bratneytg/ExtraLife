package com.extralife.app.edit

import android.content.ContentValues
import android.content.Context
import android.graphics.Bitmap
import android.graphics.ImageDecoder
import android.net.Uri
import android.provider.MediaStore
import androidx.exifinterface.media.ExifInterface
import com.extralife.app.data.db.MediaItem
import com.extralife.app.media.MediaIo
import com.extralife.app.sync.Restorer
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import java.io.File
import kotlin.math.max

/** Carga la foto a editar y guarda el resultado como copia nueva en la galería (el original nunca se toca). */
class EditIo(private val context: Context, private val io: MediaIo, private val restorer: Restorer) {

    /** Fuente de la edición: el original local (con GPS si hay permiso) o el original descargado del PC. */
    sealed interface Source {
        data class Content(val uri: Uri) : Source
        data class Local(val file: File) : Source
    }

    suspend fun source(item: MediaItem): Source = withContext(Dispatchers.IO) {
        when {
            item.uri != null -> Source.Content(runCatching { io.originalUri(item) }.getOrElse { Uri.parse(item.uri) })
            item.remoteAssetId != null && item.sha256 != null ->
                Source.Local(restorer.download(item.remoteAssetId, item.sha256, item.size))
            else -> error("No hay original disponible para editar")
        }
    }

    private fun decoderSource(s: Source) = when (s) {
        is Source.Content -> ImageDecoder.createSource(context.contentResolver, s.uri)
        is Source.Local -> ImageDecoder.createSource(s.file)
    }

    /** Decodifica aplicando la orientación EXIF. maxSide = 0 → resolución completa. */
    suspend fun decode(s: Source, maxSide: Int): Bitmap = withContext(Dispatchers.IO) {
        ImageDecoder.decodeBitmap(decoderSource(s)) { d, info, _ ->
            d.allocator = ImageDecoder.ALLOCATOR_SOFTWARE
            d.isMutableRequired = true
            val side = max(info.size.width, info.size.height)
            if (maxSide in 1 until side) {
                val f = maxSide.toFloat() / side
                d.setTargetSize((info.size.width * f).toInt().coerceAtLeast(1), (info.size.height * f).toInt().coerceAtLeast(1))
            }
        }
    }

    private fun readExif(s: Source): ExifInterface? = runCatching {
        when (s) {
            is Source.Content -> context.contentResolver.openInputStream(s.uri)!!.use { ExifInterface(it) }
            is Source.Local -> ExifInterface(s.file)
        }
    }.getOrNull()

    /**
     * Exporta a resolución completa y guarda como «<nombre>_editada.jpg» junto al original
     * (o en Imágenes/<álbum> si Android no permite esa carpeta). Conserva fecha de captura, cámara y GPS.
     */
    suspend fun save(item: MediaItem, edit: Edit, onProgress: (Float) -> Unit): Uri = withContext(Dispatchers.Default) {
        val src = source(item)
        val full = decode(src, 0)
        onProgress(0.15f)
        val geo = ImagePipeline.applyGeometry(full, edit.geometry)
        // Ultra HDR: el mapa de ganancia sigue el mismo giro y recorte que la foto
        if (geo !== full) com.extralife.app.media.UltraHdr.carryGainmap(full, geo) { ImagePipeline.applyGeometry(it, edit.geometry) }
        if (geo !== full) full.recycle()
        val out = if (geo.isMutable) geo else geo.copy(Bitmap.Config.ARGB_8888, true).also {
            com.extralife.app.media.UltraHdr.carryGainmap(geo, it) { g -> g }
            geo.recycle()
        }
        if (!edit.adjust.isIdentity) ImagePipeline.colorInPlace(out, edit.adjust) { onProgress(0.15f + it * 0.7f) }

        restorer.requireSpace(out.width.toLong() * out.height / 2)
        val (relPath, _) = restorer.writableRelativePath(item.relativePath, isVideo = false, bucket = item.bucket)
        val base = item.displayName.substringBeforeLast('.')
        val values = ContentValues().apply {
            put(MediaStore.Images.Media.DISPLAY_NAME, "${base}_editada.jpg")
            put(MediaStore.Images.Media.MIME_TYPE, "image/jpeg")
            put(MediaStore.Images.Media.RELATIVE_PATH, relPath)
            put(MediaStore.Images.Media.DATE_TAKEN, item.dateTaken) // misma posición en la línea temporal
            put(MediaStore.Images.Media.IS_PENDING, 1)
        }
        val cr = context.contentResolver
        val uri = cr.insert(MediaStore.Images.Media.getContentUri(MediaStore.VOLUME_EXTERNAL_PRIMARY), values)
            ?: error("No se pudo crear la foto editada")
        try {
            cr.openOutputStream(uri)!!.use { out.compress(Bitmap.CompressFormat.JPEG, 95, it) }
            onProgress(0.92f)
            copyExif(readExif(src), uri, out.width, out.height)
            cr.update(uri, ContentValues().apply { put(MediaStore.Images.Media.IS_PENDING, 0) }, null, null)
        } catch (e: Exception) {
            cr.delete(uri, null, null)
            throw e
        } finally {
            out.recycle()
        }
        onProgress(1f)
        uri
    }

    private fun copyExif(from: ExifInterface?, to: Uri, w: Int, h: Int) {
        if (from == null) return
        runCatching {
            context.contentResolver.openFileDescriptor(to, "rw")!!.use { pfd ->
                val dst = ExifInterface(pfd.fileDescriptor)
                EXIF_TAGS.forEach { tag -> from.getAttribute(tag)?.let { dst.setAttribute(tag, it) } }
                // La rotación ya está aplicada a los píxeles
                dst.setAttribute(ExifInterface.TAG_ORIENTATION, ExifInterface.ORIENTATION_NORMAL.toString())
                dst.setAttribute(ExifInterface.TAG_PIXEL_X_DIMENSION, w.toString())
                dst.setAttribute(ExifInterface.TAG_PIXEL_Y_DIMENSION, h.toString())
                dst.setAttribute(ExifInterface.TAG_SOFTWARE, "ExtraLife")
                dst.saveAttributes()
            }
        }
    }

    private companion object {
        val EXIF_TAGS = listOf(
            ExifInterface.TAG_DATETIME, ExifInterface.TAG_DATETIME_ORIGINAL, ExifInterface.TAG_DATETIME_DIGITIZED,
            ExifInterface.TAG_OFFSET_TIME, ExifInterface.TAG_OFFSET_TIME_ORIGINAL, ExifInterface.TAG_SUBSEC_TIME_ORIGINAL,
            ExifInterface.TAG_MAKE, ExifInterface.TAG_MODEL, ExifInterface.TAG_LENS_MAKE, ExifInterface.TAG_LENS_MODEL,
            ExifInterface.TAG_F_NUMBER, ExifInterface.TAG_EXPOSURE_TIME, ExifInterface.TAG_PHOTOGRAPHIC_SENSITIVITY,
            ExifInterface.TAG_FOCAL_LENGTH, ExifInterface.TAG_FOCAL_LENGTH_IN_35MM_FILM, ExifInterface.TAG_FLASH,
            ExifInterface.TAG_WHITE_BALANCE, ExifInterface.TAG_EXPOSURE_BIAS_VALUE,
            ExifInterface.TAG_GPS_LATITUDE, ExifInterface.TAG_GPS_LATITUDE_REF, ExifInterface.TAG_GPS_LONGITUDE,
            ExifInterface.TAG_GPS_LONGITUDE_REF, ExifInterface.TAG_GPS_ALTITUDE, ExifInterface.TAG_GPS_ALTITUDE_REF,
            ExifInterface.TAG_GPS_TIMESTAMP, ExifInterface.TAG_GPS_DATESTAMP, ExifInterface.TAG_GPS_PROCESSING_METHOD,
            ExifInterface.TAG_IMAGE_DESCRIPTION, ExifInterface.TAG_ARTIST, ExifInterface.TAG_COPYRIGHT,
        )
    }

    /** Fuente de un vídeo como URI que entiende Media3 (contenido local o archivo descargado del PC). */
    fun uriOf(s: Source): Uri = when (s) {
        is Source.Content -> s.uri
        is Source.Local -> Uri.fromFile(s.file)
    }

    /**
     * Vídeo editado: se exporta con Media3 y se guarda como «<nombre>_editado.mp4» junto al original
     * (o en Películas/<álbum> si Android no permite esa carpeta), con la fecha de captura del original.
     */
    suspend fun saveVideo(item: MediaItem, opts: com.extralife.app.media.VideoTools.Options, onProgress: (Float) -> Unit): Uri {
        val src = source(item)
        val tmp = File(File(context.cacheDir, "edits").apply { mkdirs() }, "${item.id}_editado.mp4")
        try {
            restorer.requireSpace(item.size)
            com.extralife.app.media.VideoTools.export(context, uriOf(src), tmp, opts) { onProgress(it / 100f * 0.95f) }
            return withContext(Dispatchers.IO) {
                val (relPath, _) = restorer.writableRelativePath(item.relativePath, isVideo = true, bucket = item.bucket)
                val values = ContentValues().apply {
                    put(MediaStore.Video.Media.DISPLAY_NAME, "${item.displayName.substringBeforeLast('.')}_editado.mp4")
                    put(MediaStore.Video.Media.MIME_TYPE, "video/mp4")
                    put(MediaStore.Video.Media.RELATIVE_PATH, relPath)
                    put(MediaStore.Video.Media.DATE_TAKEN, item.dateTaken)
                    put(MediaStore.Video.Media.IS_PENDING, 1)
                }
                val resolver = context.contentResolver
                val uri = resolver.insert(MediaStore.Video.Media.getContentUri(MediaStore.VOLUME_EXTERNAL_PRIMARY), values)
                    ?: error("Android no permitió crear el vídeo editado")
                try {
                    resolver.openOutputStream(uri, "w")!!.use { out -> tmp.inputStream().use { it.copyTo(out, 1 shl 20) } }
                    resolver.update(uri, ContentValues().apply { put(MediaStore.Video.Media.IS_PENDING, 0) }, null, null)
                } catch (e: Exception) {
                    resolver.delete(uri, null, null)
                    throw e
                }
                onProgress(1f)
                uri
            }
        } finally {
            tmp.delete()
            if (src is Source.Local && item.uri == null) src.file.delete()
        }
    }
}
