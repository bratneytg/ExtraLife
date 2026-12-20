package com.extralife.app.media

import android.content.ContentUris
import android.content.ContentValues
import android.content.Context
import android.provider.MediaStore
import android.util.Log
import androidx.exifinterface.media.ExifInterface
import com.extralife.app.data.db.ItemState
import com.extralife.app.data.db.MediaDao
import com.extralife.app.data.db.MediaItem
import com.extralife.app.data.settings.SettingsRepository
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import java.io.File
import java.io.FileInputStream
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale
import java.util.TimeZone

/**
 * Publica la copia ligera de las fotos cuyo original ya no está en el móvil (liberadas o solo en el PC)
 * en Pictures/ExtraLife/<álbum>/, para que la galería del sistema y Google Fotos también las muestren,
 * con su fecha de captura original. Cuando el original vuelve al móvil, o si se desactiva el ajuste,
 * la copia se quita. ExtraLife solo borra copias que ha creado él (sin pedir confirmación a Android).
 */
class GalleryMirror(
    private val context: Context,
    private val dao: MediaDao,
    private val settings: SettingsRepository,
) {
    companion object {
        const val ROOT = "Pictures/ExtraLife/"
        private const val TAG = "ExtraLife"
        /** galleryCopyId especial: el usuario borró la copia en otra galería y no hay que volver a crearla. */
        const val REMOVED_BY_USER = -1L
        private val MIRRORED_STATES = setOf(ItemState.FREED, ItemState.REMOTE_ONLY, ItemState.RESTORING)
        /**
         * Versión del formato de las copias. 2: JPEG recodificado con EXIF estándar (orientación 1, sin las etiquetas
         * LONG que añade Android al comprimir: con ellas Google Fotos mostraba la miniatura de la cuadrícula en negro).
         * Al subirla, las copias anteriores se regeneran una vez.
         */
        private const val FORMAT = 2

        fun isMirrorPath(relativePath: String?): Boolean =
            relativePath != null && relativePath.trimStart('/').startsWith(ROOT, ignoreCase = true)

        private fun album(item: MediaItem): String {
            val raw = item.bucket?.takeIf { it.isNotBlank() }
                ?: item.relativePath.trimEnd('/').substringAfterLast('/').takeIf { it.isNotBlank() }
                ?: "Otros"
            return raw.replace(Regex("[\\\\/:*?\"<>|]"), "_").trim().trimEnd('.').ifBlank { "Otros" }
        }
    }

    data class Result(val added: Int, val removed: Int)

    private data class Existing(val id: Long, val relativePath: String, val name: String, val ours: Boolean)

    private val mutex = Mutex()
    private val images = MediaStore.Images.Media.getContentUri(MediaStore.VOLUME_EXTERNAL_PRIMARY)
    private val videos = MediaStore.Video.Media.getContentUri(MediaStore.VOLUME_EXTERNAL_PRIMARY)
    // Fotos y vídeos a la vez (las copias de vídeo son MP4 en la colección de vídeo)
    private val files = MediaStore.Files.getContentUri(MediaStore.VOLUME_EXTERNAL_PRIMARY)

    private fun hasPreview(item: MediaItem) = item.mediaType == "video" && item.previewPath?.let { File(it).isFile } == true

    /** Nombre de la copia: el vídeo reducido conserva la extensión .mp4; sin él, un fotograma «_video.jpg». */
    private fun copyName(item: MediaItem): String {
        val base = item.displayName.substringBeforeLast('.')
        return when {
            hasPreview(item) -> "$base.mp4"
            item.mediaType == "video" -> "${base}_video.jpg"
            else -> "$base.jpg"
        }
    }

    suspend fun sync(): Result = mutex.withLock {
        withContext(Dispatchers.IO) {
            val enabled = settings.current().showInSystemGallery
            val prefs = context.getSharedPreferences("gallery_mirror", Context.MODE_PRIVATE)
            if (prefs.getInt("format", 1) < FORMAT) {
                var redone = 0
                for (e in queryExisting()) if (e.ours && delete(e.id)) redone++
                dao.clearGalleryCopies()
                prefs.edit().putInt("format", FORMAT).apply()
                Log.i(TAG, "Copias de la galería en formato antiguo: $redone quitadas para regenerarlas")
            }
            val items = dao.all()
            val existing = queryExisting().associateBy { it.id }
            var added = 0
            var removed = 0

            fun wants(item: MediaItem) = enabled && item.uri == null && item.state in MIRRORED_STATES &&
                (item.thumbPath?.let { File(it).isFile } == true || hasPreview(item))

            // 1) Quitar copias que ya no hacen falta (el original volvió, se desactivó el ajuste…)
            //    y olvidar las que el usuario borró desde otra galería.
            val current = HashMap<Long, Long>() // id del elemento → _ID de su copia
            val blocked = HashSet<Long>() // elementos cuya copia borró el usuario
            for (item in items) {
                val copyId = item.galleryCopyId ?: continue
                if (copyId == REMOVED_BY_USER) {
                    // El usuario la borró desde otra galería: no se vuelve a crear mientras siga sin el original.
                    if (!enabled || item.uri != null) dao.setGalleryCopy(item.id, null) else blocked += item.id
                    continue
                }
                val copy = existing[copyId]
                when {
                    copy == null -> if (wants(item)) {
                        dao.setGalleryCopy(item.id, REMOVED_BY_USER); blocked += item.id
                    } else {
                        dao.setGalleryCopy(item.id, null)
                    }
                    // Ya no hace falta, o cambió de tipo (p. ej. un vídeo que ahora tiene vídeo reducido y antes solo
                    // tenía fotograma): se quita y, si procede, se vuelve a crear en el paso 3.
                    !wants(item) || !copy.name.equals(copyName(item), ignoreCase = true) -> {
                        if (delete(copyId)) removed++
                        dao.setGalleryCopy(item.id, null)
                    }
                    else -> current[item.id] = copyId
                }
            }

            // 2) Copias huérfanas creadas por ExtraLife (p. ej. tras borrar los datos de la app).
            val referenced = current.values.toSet()
            for (e in existing.values) {
                if (e.ours && e.id !in referenced && delete(e.id)) removed++
            }

            // 3) Crear las que faltan. Si ya hay un archivo ajeno con ese nombre (de una instalación anterior),
            //    no se duplica.
            if (enabled) {
                val foreignNames = existing.values.filter { !it.ours }
                    .map { (it.relativePath + it.name).lowercase() }.toHashSet()
                for (item in items) {
                    if (!wants(item) || current.containsKey(item.id) || item.id in blocked) continue
                    val rel = ROOT + album(item) + "/"
                    val name = copyName(item)
                    if ((rel + name).lowercase() in foreignNames) continue
                    val id = runCatching { insert(item, rel, name) }
                        .onFailure { Log.w(TAG, "No se pudo publicar la copia de ${item.displayName}", it) }
                        .getOrNull() ?: continue
                    dao.setGalleryCopy(item.id, id)
                    added++
                }
            }
            if (added > 0 || removed > 0) Log.i(TAG, "Galería del sistema: $added copias añadidas, $removed quitadas")
            Result(added, removed)
        }
    }

    private fun queryExisting(): List<Existing> {
        val out = ArrayList<Existing>()
        val projection = arrayOf(
            MediaStore.MediaColumns._ID, MediaStore.MediaColumns.RELATIVE_PATH,
            MediaStore.MediaColumns.DISPLAY_NAME, MediaStore.MediaColumns.OWNER_PACKAGE_NAME,
        )
        context.contentResolver.query(
            files, projection, "${MediaStore.MediaColumns.RELATIVE_PATH} LIKE ?", arrayOf("$ROOT%"), null
        )?.use { c ->
            val iId = c.getColumnIndexOrThrow(MediaStore.MediaColumns._ID)
            val iPath = c.getColumnIndexOrThrow(MediaStore.MediaColumns.RELATIVE_PATH)
            val iName = c.getColumnIndexOrThrow(MediaStore.MediaColumns.DISPLAY_NAME)
            val iOwner = c.getColumnIndexOrThrow(MediaStore.MediaColumns.OWNER_PACKAGE_NAME)
            while (c.moveToNext()) {
                out += Existing(
                    c.getLong(iId), c.getString(iPath) ?: "", c.getString(iName) ?: "",
                    c.getString(iOwner) == context.packageName,
                )
            }
        }
        return out
    }

    /** Escribe la copia con la fecha de captura en el EXIF, para que la galería la ordene donde le corresponde. */
    private fun insert(item: MediaItem, relativePath: String, name: String): Long =
        if (hasPreview(item)) insertVideo(item, relativePath, name) else insertImage(item, relativePath, name)

    /** Vídeo reducido: se publica tal cual (MP4) con la fecha de captura del original. */
    private fun insertVideo(item: MediaItem, relativePath: String, name: String): Long {
        val values = ContentValues().apply {
            put(MediaStore.MediaColumns.DISPLAY_NAME, name)
            put(MediaStore.MediaColumns.MIME_TYPE, "video/mp4")
            put(MediaStore.MediaColumns.RELATIVE_PATH, relativePath)
            put(MediaStore.MediaColumns.DATE_TAKEN, item.dateTaken)
            put(MediaStore.Video.VideoColumns.DESCRIPTION, "Copia ligera de ExtraLife. El original está en el PC.")
            put(MediaStore.MediaColumns.IS_PENDING, 1)
        }
        val resolver = context.contentResolver
        val uri = resolver.insert(videos, values) ?: error("Android no permitió crear la copia de vídeo")
        try {
            resolver.openOutputStream(uri, "w")!!.use { out -> FileInputStream(File(item.previewPath!!)).use { it.copyTo(out, 1 shl 20) } }
            resolver.update(uri, ContentValues().apply { put(MediaStore.MediaColumns.IS_PENDING, 0) }, null, null)
        } catch (e: Exception) {
            resolver.delete(uri, null, null)
            throw e
        }
        return ContentUris.parseId(uri)
    }

    private fun insertImage(item: MediaItem, relativePath: String, name: String): Long {
        val src = File(item.thumbPath!!)
        val tmp = File(context.cacheDir, "mirror_${item.id}.jpg")
        try {
            // Se recodifica (en vez de copiar el archivo tal cual) para partir de un JPEG limpio
            val bmp = android.graphics.BitmapFactory.decodeFile(src.path) ?: error("Copia ligera ilegible")
            try {
                java.io.FileOutputStream(tmp).use { bmp.compress(android.graphics.Bitmap.CompressFormat.JPEG, 90, it) }
            } finally {
                bmp.recycle()
            }
            runCatching { writeDate(tmp, item.dateTaken) }
                .onFailure { Log.w(TAG, "Sin fecha EXIF en la copia de ${item.displayName}", it) }
            val values = ContentValues().apply {
                put(MediaStore.MediaColumns.DISPLAY_NAME, name)
                put(MediaStore.MediaColumns.MIME_TYPE, "image/jpeg")
                put(MediaStore.MediaColumns.RELATIVE_PATH, relativePath)
                put(MediaStore.MediaColumns.DATE_TAKEN, item.dateTaken)
                put(MediaStore.Images.ImageColumns.DESCRIPTION, "Copia ligera de ExtraLife. El original está en el PC.")
                put(MediaStore.MediaColumns.IS_PENDING, 1)
            }
            val resolver = context.contentResolver
            val uri = resolver.insert(images, values) ?: error("Android no permitió crear la copia")
            try {
                resolver.openOutputStream(uri, "w")!!.use { out -> FileInputStream(tmp).use { it.copyTo(out) } }
                resolver.update(uri, ContentValues().apply { put(MediaStore.MediaColumns.IS_PENDING, 0) }, null, null)
            } catch (e: Exception) {
                resolver.delete(uri, null, null)
                throw e
            }
            return ContentUris.parseId(uri)
        } finally {
            tmp.delete()
        }
    }

    private fun writeDate(file: File, dateTakenMs: Long) {
        val exif = ExifInterface(file)
        // EXIF estándar: orientación 1 (SHORT) y sin ImageWidth/ImageLength/LightSource en LONG,
        // que Android añade al comprimir y que algunos lectores (Google Fotos) no aceptan.
        exif.setAttribute(ExifInterface.TAG_IMAGE_WIDTH, null)
        exif.setAttribute(ExifInterface.TAG_IMAGE_LENGTH, null)
        exif.setAttribute(ExifInterface.TAG_LIGHT_SOURCE, null)
        exif.setAttribute(ExifInterface.TAG_ORIENTATION, ExifInterface.ORIENTATION_NORMAL.toString())
        exif.setAttribute(ExifInterface.TAG_IMAGE_DESCRIPTION, "ExtraLife light copy")
        if (dateTakenMs <= 0) { exif.saveAttributes(); return }
        val tz = TimeZone.getDefault()
        val date = Date(dateTakenMs)
        val text = SimpleDateFormat("yyyy:MM:dd HH:mm:ss", Locale.US).apply { timeZone = tz }.format(date)
        val offset = SimpleDateFormat("XXX", Locale.US).apply { timeZone = tz }.format(date)
        exif.apply {
            setAttribute(ExifInterface.TAG_DATETIME_ORIGINAL, text)
            setAttribute(ExifInterface.TAG_DATETIME_DIGITIZED, text)
            setAttribute(ExifInterface.TAG_DATETIME, text)
            setAttribute(ExifInterface.TAG_OFFSET_TIME_ORIGINAL, offset)
            setAttribute(ExifInterface.TAG_OFFSET_TIME, offset)
            saveAttributes()
        }
    }

    /** Solo funciona con copias propias; las ajenas necesitarían la confirmación del usuario y se dejan. */
    private fun delete(id: Long): Boolean = runCatching {
        context.contentResolver.delete(ContentUris.withAppendedId(files, id), null, null) > 0
    }.getOrElse {
        Log.w(TAG, "No se pudo quitar la copia $id de la galería", it)
        false
    }
}
