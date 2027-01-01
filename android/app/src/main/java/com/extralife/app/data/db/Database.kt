package com.extralife.app.data.db

import android.content.Context
import androidx.room.Dao
import androidx.room.Database
import androidx.room.Entity
import androidx.room.Index
import androidx.room.Insert
import androidx.room.OnConflictStrategy
import androidx.room.PrimaryKey
import androidx.room.Query
import androidx.room.Transaction
import androidx.room.Room
import androidx.room.RoomDatabase
import androidx.room.TypeConverter
import androidx.room.TypeConverters
import androidx.room.Update
import androidx.room.migration.Migration
import androidx.sqlite.db.SupportSQLiteDatabase
import kotlinx.coroutines.flow.Flow

/**
 * Estado de cada elemento:
 * LOCAL → solo en el móvil · QUEUED → pendiente de subir · UPLOADING
 * VERIFIED → el PC confirmó el SHA-256 (se puede liberar) · FREED → original borrado del móvil
 * REMOTE_ONLY → existe en el PC pero no en el móvil (recuperación) · FAILED
 * RESTORING → en cola para restaurar a la galería (se procesa en segundo plano)
 */
enum class ItemState { LOCAL, QUEUED, UPLOADING, VERIFIED, FREED, REMOTE_ONLY, FAILED, RESTORING }

@Entity(
    tableName = "media_item",
    indices = [Index(value = ["mediaStoreId"], unique = true), Index("sha256"), Index("dateTaken"),
        Index("relativePath"), Index("state")]
)
data class MediaItem(
    @PrimaryKey(autoGenerate = true) val id: Long = 0,
    val mediaStoreId: Long?,
    val uri: String?,
    val displayName: String,
    val relativePath: String,
    val bucket: String?,
    val volume: String?,
    val size: Long,
    val mimeType: String?,
    val mediaType: String,
    val dateTaken: Long,
    val dateModified: Long,
    val dateAdded: Long,
    val width: Int?,
    val height: Int?,
    val orientation: Int?,
    val favorite: Boolean,
    val sha256: String? = null,
    val shaForModified: Long? = null,
    val state: ItemState = ItemState.LOCAL,
    val uploadId: String? = null,
    val bytesSent: Long = 0,
    val remoteAssetId: Long? = null,
    val thumbPath: String? = null,
    val archivedAt: Long? = null,
    val lastError: String? = null,
    /** _ID en MediaStore de la copia ligera publicada en Pictures/ExtraLife para la galería del sistema. */
    val galleryCopyId: Long? = null,
    /** Vídeos: copia ligera en vídeo (MP4 de calidad reducida) en almacenamiento privado. */
    val previewPath: String? = null,
)

@Entity(tableName = "activity_entry")
data class ActivityEntry(
    @PrimaryKey(autoGenerate = true) val id: Long = 0,
    val ts: Long = System.currentTimeMillis(),
    val type: String,
    val message: String,
)

/** Lo que decide si un elemento necesita copia en la galería del sistema (sin galleryCopyId, para no reaccionar a sí misma). */
data class MirrorKey(val id: Long, val state: ItemState, val uri: String?, val thumbPath: String?, val previewPath: String?)

data class FolderCount(val relativePath: String, val count: Int, val bytes: Long)
data class StateSummary(val state: ItemState, val count: Int, val bytes: Long)

@Dao
interface MediaDao {
    @Query("SELECT * FROM media_item WHERE (:folder IS NULL OR relativePath = :folder) ORDER BY dateTaken DESC")
    fun observe(folder: String?): Flow<List<MediaItem>>

    /** Lista de la galería (lectura puntual; la UI la pide con un ritmo máximo, ver MainViewModel). */
    // Lectura consistente: con miles de filas el cursor ocupa varias «ventanas» y, si la migración escribe
    // entre una y otra, Android falla con «Couldn't read row … from CursorWindow».
    @Transaction
    @Query("SELECT * FROM media_item WHERE (:folder IS NULL OR relativePath = :folder) ORDER BY dateTaken DESC")
    suspend fun list(folder: String?): List<MediaItem>

    @Query("SELECT relativePath, COUNT(*) AS count, SUM(size) AS bytes FROM media_item GROUP BY relativePath ORDER BY relativePath")
    suspend fun folderCounts(): List<FolderCount>

    @Query("SELECT state, COUNT(*) AS count, SUM(size) AS bytes FROM media_item GROUP BY state")
    suspend fun stateCounts(): List<StateSummary>

    @Query("SELECT * FROM media_item WHERE id = :id")
    fun observeOne(id: Long): Flow<MediaItem?>

    @Query("SELECT * FROM media_item WHERE id = :id")
    suspend fun get(id: Long): MediaItem?

    // Lectura consistente: con miles de filas el cursor ocupa varias «ventanas» y, si la migración escribe
    // entre una y otra, Android falla con «Couldn't read row … from CursorWindow».
    @Transaction
    @Query("SELECT * FROM media_item WHERE id IN (:ids)")
    suspend fun getAll(ids: List<Long>): List<MediaItem>

    // Lectura consistente: con miles de filas el cursor ocupa varias «ventanas» y, si la migración escribe
    // entre una y otra, Android falla con «Couldn't read row … from CursorWindow».
    @Transaction
    @Query("SELECT * FROM media_item WHERE mediaStoreId IS NOT NULL")
    suspend fun allWithMediaStore(): List<MediaItem>

    // Lectura consistente: con miles de filas el cursor ocupa varias «ventanas» y, si la migración escribe
    // entre una y otra, Android falla con «Couldn't read row … from CursorWindow».
    @Transaction
    @Query("SELECT * FROM media_item")
    suspend fun all(): List<MediaItem>

    // Lectura consistente: con miles de filas el cursor ocupa varias «ventanas» y, si la migración escribe
    // entre una y otra, Android falla con «Couldn't read row … from CursorWindow».
    @Transaction
    @Query("SELECT * FROM media_item WHERE state = :state ORDER BY dateTaken")
    suspend fun byState(state: ItemState): List<MediaItem>

    // Lectura consistente: con miles de filas el cursor ocupa varias «ventanas» y, si la migración escribe
    // entre una y otra, Android falla con «Couldn't read row … from CursorWindow».
    @Transaction
    @Query("SELECT * FROM media_item WHERE state IN ('QUEUED','UPLOADING') ORDER BY dateTaken")
    suspend fun pendingUploads(): List<MediaItem>

    @Query("SELECT * FROM media_item WHERE sha256 = :sha LIMIT 1")
    suspend fun bySha(sha: String): MediaItem?

    @Query("SELECT * FROM media_item WHERE remoteAssetId = :assetId LIMIT 1")
    suspend fun byRemoteAsset(assetId: Long): MediaItem?

    @Query("SELECT * FROM media_item WHERE remoteAssetId IN (:ids)")
    suspend fun byRemoteAssets(ids: List<Long>): List<MediaItem>

    @Query("SELECT relativePath, COUNT(*) AS count, SUM(size) AS bytes FROM media_item GROUP BY relativePath ORDER BY relativePath")
    fun folders(): Flow<List<FolderCount>>

    @Query("SELECT state, COUNT(*) AS count, SUM(size) AS bytes FROM media_item GROUP BY state")
    fun summary(): Flow<List<StateSummary>>

    @Insert(onConflict = OnConflictStrategy.IGNORE)
    suspend fun insert(item: MediaItem): Long

    @Update
    suspend fun update(item: MediaItem)

    @Query("UPDATE media_item SET state = :state, lastError = :error WHERE id = :id")
    suspend fun setState(id: Long, state: ItemState, error: String? = null)

    @Query("UPDATE media_item SET state = 'QUEUED', lastError = NULL WHERE id IN (:ids) AND state IN ('LOCAL','FAILED')")
    suspend fun queue(ids: List<Long>)

    @Query("UPDATE media_item SET state = 'LOCAL' WHERE state IN ('QUEUED','UPLOADING','FAILED')")
    suspend fun cancelPending()

    /** Cancela restauraciones pendientes devolviéndolas a su estado anterior. */
    @Query("UPDATE media_item SET state = CASE WHEN archivedAt IS NULL THEN 'REMOTE_ONLY' ELSE 'FREED' END WHERE state = 'RESTORING'")
    suspend fun cancelRestores()

    @Query("SELECT COUNT(*) FROM media_item WHERE state IN ('QUEUED','UPLOADING','RESTORING')")
    suspend fun pendingTransfers(): Int

    @Query("SELECT COALESCE(SUM(size),0) FROM media_item WHERE state IN ('QUEUED','UPLOADING','RESTORING')")
    suspend fun pendingTransferBytes(): Long

    @Query("UPDATE media_item SET state = 'RESTORING', lastError = NULL WHERE id IN (:ids) AND state IN ('FREED','REMOTE_ONLY')")
    suspend fun queueRestore(ids: List<Long>)

    // Solo lo que puede necesitar copia en la galería del sistema (cientos de filas, no toda la galería),
    // para que no cueste nada re-ejecutarla con cada archivo que se sube.
    @Query("SELECT id, state, uri, thumbPath, previewPath FROM media_item WHERE state IN ('FREED','REMOTE_ONLY','RESTORING') OR galleryCopyId IS NOT NULL")
    fun observeMirrorKeys(): Flow<List<MirrorKey>>

    /** Olvida las copias publicadas (no las que borró el usuario, marcadas con -1) para regenerarlas. */
    @Query("UPDATE media_item SET galleryCopyId = NULL WHERE galleryCopyId > 0")
    suspend fun clearGalleryCopies()

    @Query("UPDATE media_item SET previewPath = :path WHERE id = :id")
    suspend fun setPreview(id: Long, path: String?)

    /**
     * Vídeos verificados en el PC sin vídeo reducido: en el móvil (se usa el original local) o ya liberados
     * (se descarga del PC). previewPath = "" significa que no se pudo crear y no se reintenta solo.
     */
    @Query("SELECT * FROM media_item WHERE mediaType = 'video' AND previewPath IS NULL AND remoteAssetId IS NOT NULL AND state IN ('VERIFIED','FREED','REMOTE_ONLY') ORDER BY size")
    suspend fun videosWithoutPreview(): List<MediaItem>

    /** Permite reintentar los vídeos reducidos que fallaron. */
    @Query("UPDATE media_item SET previewPath = NULL WHERE previewPath = ''")
    suspend fun retryFailedPreviews()

    @Query("UPDATE media_item SET galleryCopyId = :copyId WHERE id = :id")
    suspend fun setGalleryCopy(id: Long, copyId: Long?)

    /** Cuántos elementos usan esta copia ligera (los archivos idénticos la comparten). */
    @Query("SELECT COUNT(*) FROM media_item WHERE thumbPath = :path OR previewPath = :path")
    suspend fun countUsing(path: String): Int

    @Query("DELETE FROM media_item WHERE id IN (:ids)")
    suspend fun delete(ids: List<Long>)
}

@Dao
interface ActivityDao {
    @Insert
    suspend fun insert(e: ActivityEntry)

    @Query("SELECT * FROM activity_entry ORDER BY id DESC LIMIT 300")
    fun observe(): Flow<List<ActivityEntry>>

    @Query("DELETE FROM activity_entry WHERE ts < :before")
    suspend fun prune(before: Long)
}

class Converters {
    @TypeConverter
    fun fromState(s: ItemState): String = s.name

    @TypeConverter
    fun toState(s: String): ItemState = ItemState.valueOf(s)
}

@Database(entities = [MediaItem::class, ActivityEntry::class], version = 3, exportSchema = true)
@TypeConverters(Converters::class)
abstract class AppDatabase : RoomDatabase() {
    abstract fun media(): MediaDao
    abstract fun activity(): ActivityDao

    companion object {
        /** 0.6.0: copia ligera visible en la galería del sistema. */
        val MIGRATION_1_2 = object : Migration(1, 2) {
            override fun migrate(db: SupportSQLiteDatabase) {
                db.execSQL("ALTER TABLE media_item ADD COLUMN galleryCopyId INTEGER")
            }
        }

        /** 0.8.0: copia ligera en vídeo para los vídeos. */
        val MIGRATION_2_3 = object : Migration(2, 3) {
            override fun migrate(db: SupportSQLiteDatabase) {
                db.execSQL("ALTER TABLE media_item ADD COLUMN previewPath TEXT")
            }
        }

        fun build(context: Context): AppDatabase =
            Room.databaseBuilder(context, AppDatabase::class.java, "extralife.db").addMigrations(MIGRATION_1_2, MIGRATION_2_3).build()
    }
}
