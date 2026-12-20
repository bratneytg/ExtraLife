package com.extralife.app.media

import android.content.ContentUris
import android.content.Context
import android.net.Uri
import android.os.Bundle
import android.provider.MediaStore
import com.extralife.app.data.db.ItemState
import com.extralife.app.data.db.MediaDao
import com.extralife.app.data.db.MediaItem

/**
 * Sincroniza el índice local (Room) con MediaStore: altas, cambios y bajas.
 * Con acceso parcial (Android 14) solo ve las fotos que el usuario eligió.
 */
class MediaScanner(private val context: Context, private val dao: MediaDao) {

    data class Result(val total: Int, val added: Int, val changed: Int, val removed: Int)

    suspend fun scan(includeVideos: Boolean): Result {
        val found = HashMap<Long, MediaItem>()
        query(MediaStore.Images.Media.getContentUri(MediaStore.VOLUME_EXTERNAL), "image", found)
        if (includeVideos) {
            query(MediaStore.Video.Media.getContentUri(MediaStore.VOLUME_EXTERNAL), "video", found)
        }
        val existing = dao.allWithMediaStore().associateBy { it.mediaStoreId!! }
        var added = 0
        var changed = 0
        var removed = 0
        for ((msId, item) in found) {
            val old = existing[msId]
            if (old == null) {
                if (dao.insert(item) > 0) added++
            } else if (old.dateModified != item.dateModified || old.size != item.size
                || old.favorite != item.favorite || old.relativePath != item.relativePath
                || old.displayName != item.displayName
            ) {
                val contentChanged = old.dateModified != item.dateModified || old.size != item.size
                val state = if (contentChanged && old.state in setOf(ItemState.VERIFIED, ItemState.FAILED)) ItemState.LOCAL else old.state
                dao.update(
                    item.copy(
                        id = old.id, state = state,
                        sha256 = if (contentChanged) null else old.sha256,
                        shaForModified = if (contentChanged) null else old.shaForModified,
                        remoteAssetId = if (contentChanged) null else old.remoteAssetId,
                        thumbPath = old.thumbPath, archivedAt = old.archivedAt, galleryCopyId = old.galleryCopyId,
                    )
                )
                changed++
            }
        }
        // Bajas: lo que ya no está en MediaStore.
        for ((msId, old) in existing) {
            if (found.containsKey(msId)) continue
            if (old.mediaType == "video" && !includeVideos) continue
            when (old.state) {
                // Archivado y borrado del móvil: se conserva como FREED (copia ligera y descarga desde el PC).
                ItemState.VERIFIED, ItemState.FREED ->
                    dao.update(old.copy(state = ItemState.FREED, mediaStoreId = null, uri = null))
                else -> {
                    if (old.remoteAssetId != null) {
                        dao.update(old.copy(state = ItemState.FREED, mediaStoreId = null, uri = null))
                    } else {
                        dao.delete(listOf(old.id)); removed++
                    }
                }
            }
        }
        return Result(found.size, added, changed, removed)
    }

    private fun query(collection: Uri, mediaType: String, out: MutableMap<Long, MediaItem>) {
        val projection = arrayOf(
            MediaStore.MediaColumns._ID,
            MediaStore.MediaColumns.DISPLAY_NAME,
            MediaStore.MediaColumns.RELATIVE_PATH,
            MediaStore.MediaColumns.BUCKET_DISPLAY_NAME,
            MediaStore.MediaColumns.VOLUME_NAME,
            MediaStore.MediaColumns.SIZE,
            MediaStore.MediaColumns.MIME_TYPE,
            MediaStore.MediaColumns.DATE_TAKEN,
            MediaStore.MediaColumns.DATE_MODIFIED,
            MediaStore.MediaColumns.DATE_ADDED,
            MediaStore.MediaColumns.WIDTH,
            MediaStore.MediaColumns.HEIGHT,
            MediaStore.MediaColumns.ORIENTATION,
            MediaStore.MediaColumns.IS_FAVORITE,
            MediaStore.MediaColumns.IS_PENDING,
            MediaStore.MediaColumns.IS_TRASHED,
        )
        val args = Bundle().apply {
            // Excluir pendientes y en papelera.
            putInt(MediaStore.QUERY_ARG_MATCH_PENDING, MediaStore.MATCH_EXCLUDE)
            putInt(MediaStore.QUERY_ARG_MATCH_TRASHED, MediaStore.MATCH_EXCLUDE)
        }
        context.contentResolver.query(collection, projection, args, null)?.use { c ->
            val iId = c.getColumnIndexOrThrow(MediaStore.MediaColumns._ID)
            val iName = c.getColumnIndexOrThrow(MediaStore.MediaColumns.DISPLAY_NAME)
            val iPath = c.getColumnIndexOrThrow(MediaStore.MediaColumns.RELATIVE_PATH)
            val iBucket = c.getColumnIndexOrThrow(MediaStore.MediaColumns.BUCKET_DISPLAY_NAME)
            val iVol = c.getColumnIndexOrThrow(MediaStore.MediaColumns.VOLUME_NAME)
            val iSize = c.getColumnIndexOrThrow(MediaStore.MediaColumns.SIZE)
            val iMime = c.getColumnIndexOrThrow(MediaStore.MediaColumns.MIME_TYPE)
            val iTaken = c.getColumnIndexOrThrow(MediaStore.MediaColumns.DATE_TAKEN)
            val iMod = c.getColumnIndexOrThrow(MediaStore.MediaColumns.DATE_MODIFIED)
            val iAdded = c.getColumnIndexOrThrow(MediaStore.MediaColumns.DATE_ADDED)
            val iW = c.getColumnIndexOrThrow(MediaStore.MediaColumns.WIDTH)
            val iH = c.getColumnIndexOrThrow(MediaStore.MediaColumns.HEIGHT)
            val iOr = c.getColumnIndexOrThrow(MediaStore.MediaColumns.ORIENTATION)
            val iFav = c.getColumnIndexOrThrow(MediaStore.MediaColumns.IS_FAVORITE)
            while (c.moveToNext()) {
                // Las copias ligeras que ExtraLife publica para la galería del sistema no son fotos del usuario.
                if (GalleryMirror.isMirrorPath(c.getString(iPath))) continue
                val id = c.getLong(iId)
                val modified = c.getLong(iMod)
                val added = c.getLong(iAdded)
                val taken = if (c.isNull(iTaken)) 0L else c.getLong(iTaken)
                out[id] = MediaItem(
                    mediaStoreId = id,
                    uri = ContentUris.withAppendedId(collection, id).toString(),
                    displayName = c.getString(iName) ?: "sin_nombre",
                    relativePath = c.getString(iPath) ?: "",
                    bucket = c.getString(iBucket),
                    volume = c.getString(iVol),
                    size = c.getLong(iSize),
                    mimeType = c.getString(iMime),
                    mediaType = mediaType,
                    // Si no hay fecha de captura, se usa la de modificación (o la de alta).
                    dateTaken = if (taken > 0) taken else (if (modified > 0) modified else added) * 1000,
                    dateModified = modified,
                    dateAdded = added,
                    width = if (c.isNull(iW)) null else c.getInt(iW),
                    height = if (c.isNull(iH)) null else c.getInt(iH),
                    orientation = if (c.isNull(iOr)) null else c.getInt(iOr),
                    favorite = c.getInt(iFav) == 1,
                )
            }
        }
    }
}
