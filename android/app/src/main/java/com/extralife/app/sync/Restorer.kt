package com.extralife.app.sync

import android.content.ContentValues
import android.content.Context
import android.media.MediaScannerConnection
import android.net.Uri
import android.os.Environment
import android.provider.MediaStore
import com.extralife.app.data.db.ActivityDao
import com.extralife.app.data.db.ActivityEntry
import com.extralife.app.data.db.ItemState
import com.extralife.app.data.db.MediaDao
import com.extralife.app.data.db.MediaItem
import com.extralife.app.media.MediaIo
import com.extralife.app.net.ApiClient
import com.extralife.app.net.RemoteAsset
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.withContext
import java.io.File
import java.io.FileInputStream
import java.io.FileOutputStream
import java.io.IOException
import java.security.MessageDigest

/**
 * Descarga de originales desde el PC y restauración a la galería con carpeta, nombre y fecha de captura.
 * Limitaciones de Android (documentadas en docs/ARQUITECTURA.md §5):
 * DATE_ADDED siempre lo asigna el sistema; DATE_MODIFIED se intenta fijar y, si Android no lo permite,
 * queda la fecha de restauración (el valor original sigue en el manifiesto del PC).
 */
class Restorer(
    private val context: Context,
    private val api: ApiClient,
    private val dao: MediaDao,
    private val activity: ActivityDao,
    private val io: MediaIo,
) {
    class NoSpaceException(msg: String) : IOException(msg)

    private val safetyMargin = 500L * 1024 * 1024

    fun requireSpace(bytes: Long) {
        val free = io.freeBytes()
        if (free < bytes + safetyMargin) {
            throw NoSpaceException(
                "Espacio insuficiente en el móvil: se necesitan ${human(bytes + safetyMargin)} y hay ${human(free)} libres"
            )
        }
    }

    fun cachedOriginal(sha: String): File = File(File(context.cacheDir, "originals").apply { mkdirs() }, sha)

    /** Descarga reanudable y verificada. Devuelve el archivo en la caché privada de la app. */
    suspend fun download(assetId: Long, sha: String, size: Long, onProgress: (Long) -> Unit = {}): File =
        withContext(Dispatchers.IO) {
            val target = cachedOriginal(sha)
            if (target.exists() && target.length() == size && sha256(target) == sha) return@withContext target
            val part = File(target.path + ".part")
            if (part.length() > size) part.delete()
            requireSpace(size - part.length())
            api.download(assetId, part.length()).use { res ->
                val append = res.code == 206
                FileOutputStream(part, append).use { out ->
                    var written = if (append) part.length() else 0L
                    res.body!!.byteStream().use { input ->
                        val buf = ByteArray(256 * 1024)
                        while (true) {
                            val n = input.read(buf)
                            if (n <= 0) break
                            out.write(buf, 0, n)
                            written += n
                            onProgress(written)
                        }
                    }
                }
            }
            val actual = sha256(part)
            if (actual != sha) {
                part.delete()
                throw IOException("El archivo descargado no coincide con el hash del PC; se ha descartado")
            }
            if (target.exists()) target.delete()
            part.renameTo(target)
            target
        }

    data class RestoreResult(val uri: Uri, val relativePath: String, val folderChanged: Boolean)

    /** Restaura a la galería el elemento local (FREED o REMOTE_ONLY). */
    suspend fun restore(item: MediaItem, onProgress: (Long) -> Unit = {}): RestoreResult = withContext(Dispatchers.IO) {
        val assetId = item.remoteAssetId ?: error("Sin referencia en el PC")
        val sha = item.sha256 ?: error("Sin hash")
        requireSpace(item.size * 2) // descarga temporal + copia en la galería
        val file = download(assetId, sha, item.size, onProgress)
        val result = insertIntoGallery(file, item)
        file.delete()
        val newId = result.uri.lastPathSegment?.toLongOrNull()
        dao.update(
            item.copy(
                mediaStoreId = newId, uri = result.uri.toString(), state = ItemState.VERIFIED,
                relativePath = result.relativePath, lastError = null,
            )
        )
        activity.insert(ActivityEntry(type = "RESTORED", message = "${item.relativePath}${item.displayName}"
                + if (result.folderChanged) " → ${result.relativePath} (Android no permite la carpeta original)" else ""))
        result
    }

    data class QueueOutcome(val restored: Int, val failed: Int, val stoppedReason: String?)

    /**
     * Procesa la cola de restauración (estado RESTORING) en segundo plano. Cada archivo se verifica con su hash.
     * Si falta espacio en el móvil se detiene y deja el resto en cola.
     */
    suspend fun runQueue(
        shouldContinue: suspend () -> String? = { null },
        onProgress: suspend (done: Int, total: Int, name: String?) -> Unit = { _, _, _ -> },
    ): QueueOutcome {
        val queue = dao.byState(ItemState.RESTORING)
        var ok = 0
        var fail = 0
        for ((i, item) in queue.withIndex()) {
            kotlinx.coroutines.currentCoroutineContext().ensureActive()
            shouldContinue()?.let { return QueueOutcome(ok, fail, it) }
            if (dao.get(item.id) == null) continue // eliminado por el usuario mientras esperaba
            onProgress(i, queue.size, item.displayName)
            try {
                restore(item)
                ok++
            } catch (e: NoSpaceException) {
                return QueueOutcome(ok, fail, e.message)
            } catch (e: IOException) {
                // Sin conexión: sigue en cola y se reanuda (la descarga parcial se conserva).
                return QueueOutcome(ok, fail, e.message ?: "Sin conexión con el PC")
            } catch (e: kotlinx.coroutines.CancellationException) {
                throw e
            } catch (e: Exception) {
                fail++
                dao.update(item.copy(state = if (item.archivedAt == null) ItemState.REMOTE_ONLY else ItemState.FREED, lastError = e.message))
                activity.insert(ActivityEntry(type = "ERROR", message = "Restaurar ${item.displayName}: ${e.message}"))
            }
        }
        if (queue.isNotEmpty()) onProgress(queue.size, queue.size, null)
        return QueueOutcome(ok, fail, null)
    }

    /** Busca en MediaStore si ya existe un archivo con ese nombre, carpeta y tamaño (para evitar duplicados). */
    fun existsInGallery(relativePath: String, name: String, size: Long): Boolean {
        val col = MediaStore.Files.getContentUri(MediaStore.VOLUME_EXTERNAL)
        context.contentResolver.query(
            col, arrayOf(MediaStore.MediaColumns._ID),
            "${MediaStore.MediaColumns.RELATIVE_PATH} = ? AND ${MediaStore.MediaColumns.DISPLAY_NAME} = ? AND ${MediaStore.MediaColumns.SIZE} = ?",
            arrayOf(relativePath, name, size.toString()), null
        )?.use { return it.count > 0 }
        return false
    }

    /** «Acceso a todos los archivos»: permite devolver cada foto exactamente a su carpeta (WhatsApp, Download…). */
    fun hasAllFilesAccess(): Boolean = Environment.isExternalStorageManager()

    /** ¿Esta carpeta necesita «Acceso a todos los archivos» para restaurarse tal cual? */
    fun needsAllFilesAccess(item: MediaItem): Boolean =
        !hasAllFilesAccess() && writableRelativePath(item.relativePath, item.mediaType == "video", item.bucket).second

    private suspend fun insertIntoGallery(file: File, item: MediaItem): RestoreResult {
        if (hasAllFilesAccess()) {
            runCatching { return writeToOriginalFolder(file, item) }
                .onFailure { android.util.Log.w("ExtraLife", "Escritura directa fallida, se usa MediaStore", it) }
        }
        val isVideo = item.mediaType == "video"
        val (relPath, changed) = writableRelativePath(item.relativePath, isVideo, item.bucket)
        val collection = if (isVideo) MediaStore.Video.Media.getContentUri(MediaStore.VOLUME_EXTERNAL_PRIMARY)
        else MediaStore.Images.Media.getContentUri(MediaStore.VOLUME_EXTERNAL_PRIMARY)
        val values = ContentValues().apply {
            put(MediaStore.MediaColumns.DISPLAY_NAME, item.displayName)
            put(MediaStore.MediaColumns.RELATIVE_PATH, relPath)
            item.mimeType?.let { put(MediaStore.MediaColumns.MIME_TYPE, it) }
            put(MediaStore.MediaColumns.DATE_TAKEN, item.dateTaken)
            put(MediaStore.MediaColumns.IS_PENDING, 1)
        }
        val resolver = context.contentResolver
        val uri = resolver.insert(collection, values) ?: throw IOException("Android no permitió crear el archivo en $relPath")
        try {
            resolver.openOutputStream(uri, "w")!!.use { out -> FileInputStream(file).use { it.copyTo(out, 1 shl 20) } }
            resolver.update(uri, ContentValues().apply { put(MediaStore.MediaColumns.IS_PENDING, 0) }, null, null)
        } catch (e: Exception) {
            resolver.delete(uri, null, null)
            throw e
        }
        tryRestoreModifiedTime(uri, item.dateModified)
        return RestoreResult(uri, relPath, changed)
    }

    /**
     * Con «Acceso a todos los archivos»: copia el original a su ruta exacta (p. ej.
     * Android/media/com.whatsapp/WhatsApp/Media/WhatsApp Images/), con su fecha de modificación, y lo indexa en
     * MediaStore para que lo vean todas las galerías. Si ya existe un archivo distinto con ese nombre, no lo pisa.
     */
    private suspend fun writeToOriginalFolder(file: File, item: MediaItem): RestoreResult {
        val rel = item.relativePath.trimStart('/').let { if (it.isEmpty() || it.endsWith("/")) it else "$it/" }
        require(!rel.startsWith("Android/data/") && !rel.startsWith("Android/obb/")) { "Carpeta privada de otra app" }
        val dir = File(Environment.getExternalStorageDirectory(), rel)
        if (!dir.exists() && !dir.mkdirs()) throw IOException("No se pudo crear la carpeta $rel")
        var target = File(dir, item.displayName)
        if (target.exists() && !(target.length() == item.size && sha256(target) == item.sha256)) {
            val base = item.displayName.substringBeforeLast('.')
            val ext = item.displayName.substringAfterLast('.', "").let { if (it.isEmpty()) "" else ".$it" }
            var n = 1
            while (target.exists()) target = File(dir, "$base ($n)$ext").also { n++ }
        }
        if (!target.exists()) {
            val tmp = File(dir, ".${target.name}.extralife")
            try {
                FileInputStream(file).use { input -> FileOutputStream(tmp).use { input.copyTo(it, 1 shl 20) } }
                if (!tmp.renameTo(target)) throw IOException("No se pudo escribir ${target.name}")
            } finally {
                tmp.delete()
            }
        }
        if (item.dateModified > 0) target.setLastModified(item.dateModified * 1000)
        val uri = kotlinx.coroutines.suspendCancellableCoroutine<Uri?> { cont ->
            MediaScannerConnection.scanFile(context, arrayOf(target.absolutePath), item.mimeType?.let { arrayOf(it) }) { _, u ->
                if (cont.isActive) cont.resumeWith(Result.success(u))
            }
        } ?: throw IOException("Android no indexó ${target.name}")
        return RestoreResult(uri, rel, folderChanged = false)
    }

    /** Intenta fijar la fecha de modificación original. Android puede ignorarlo (limitación documentada). */
    private fun tryRestoreModifiedTime(uri: Uri, dateModifiedSeconds: Long) {
        if (dateModifiedSeconds <= 0) return
        runCatching {
            @Suppress("DEPRECATION")
            context.contentResolver.query(uri, arrayOf(MediaStore.MediaColumns.DATA), null, null, null)?.use { c ->
                if (c.moveToFirst()) {
                    val path = c.getString(0) ?: return
                    if (File(path).setLastModified(dateModifiedSeconds * 1000)) {
                        MediaScannerConnection.scanFile(context, arrayOf(path), null, null)
                    }
                }
            }
        }
    }

    /**
     * Android 11+ solo deja escribir en carpetas estándar (DCIM, Pictures, Movies…).
     * Para rutas como Android/media/com.whatsapp/… se usa Pictures/&lt;álbum&gt; como alternativa más cercana.
     */
    fun writableRelativePath(original: String, isVideo: Boolean, bucket: String?): Pair<String, Boolean> {
        val allowed = if (isVideo) listOf(Environment.DIRECTORY_DCIM, Environment.DIRECTORY_MOVIES, Environment.DIRECTORY_PICTURES)
        else listOf(Environment.DIRECTORY_DCIM, Environment.DIRECTORY_PICTURES)
        val top = original.trimStart('/').substringBefore('/')
        if (top in allowed) return (if (original.endsWith("/")) original else "$original/") to false
        val album = bucket?.takeIf { it.isNotBlank() } ?: original.trimEnd('/').substringAfterLast('/').ifBlank { "ExtraLife" }
        val base = if (isVideo) Environment.DIRECTORY_MOVIES else Environment.DIRECTORY_PICTURES
        return "$base/$album/" to true
    }

    /** Inserta en el índice local los elementos del PC que no están en el móvil (recuperación tras desastre). */
    suspend fun syncRemoteIndex(assets: List<RemoteAsset>): Int {
        var added = 0
        for (a in assets) {
            if (dao.bySha(a.sha256) != null || dao.byRemoteAsset(a.id) != null) continue
            dao.insert(
                MediaItem(
                    mediaStoreId = null, uri = null, displayName = a.originalName, relativePath = a.originalRelativePath,
                    bucket = a.originalRelativePath.trimEnd('/').substringAfterLast('/'), volume = null, size = a.size,
                    mimeType = a.mimeType, mediaType = a.mediaType ?: "image", dateTaken = a.dateTaken ?: 0,
                    dateModified = a.dateModified ?: 0, dateAdded = a.dateAdded ?: 0, width = a.width, height = a.height,
                    orientation = a.orientation, favorite = a.favorite, sha256 = a.sha256, shaForModified = a.dateModified,
                    state = ItemState.REMOTE_ONLY, remoteAssetId = a.id,
                )
            )
            added++
        }
        return added
    }

    private fun sha256(f: File): String {
        val md = MessageDigest.getInstance("SHA-256")
        FileInputStream(f).use { input ->
            val buf = ByteArray(1 shl 20)
            while (true) {
                val n = input.read(buf); if (n <= 0) break; md.update(buf, 0, n)
            }
        }
        return md.digest().joinToString("") { "%02x".format(it) }
    }

    companion object {
        fun human(b: Long): String {
            if (b < 1024) return "$b B"
            val u = arrayOf("KB", "MB", "GB", "TB")
            var v = b.toDouble(); var i = -1
            while (v >= 1024 && i < u.size - 1) { v /= 1024; i++ }
            return "%.1f %s".format(v, u[i])
        }
    }
}
