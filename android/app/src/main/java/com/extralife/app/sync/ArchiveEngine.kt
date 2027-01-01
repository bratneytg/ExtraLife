package com.extralife.app.sync

import com.extralife.app.data.db.ActivityDao
import com.extralife.app.data.db.ActivityEntry
import com.extralife.app.data.db.ItemState
import com.extralife.app.data.db.MediaDao
import com.extralife.app.data.db.MediaItem
import com.extralife.app.data.settings.SettingsRepository
import com.extralife.app.media.MediaIo
import com.extralife.app.net.ApiClient
import com.extralife.app.net.ApiException
import com.extralife.app.net.AssetMetadata
import com.extralife.app.net.InitRequest
import com.extralife.app.net.PreflightItem
import com.extralife.app.net.PreflightResponse
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.delay
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.withLock
import okhttp3.RequestBody.Companion.toRequestBody

/**
 * Motor de archivado: hash → subida por trozos reanudable → verificación en el PC → copia ligera.
 * Nunca borra nada: solo deja los elementos en VERIFIED para que el usuario libere espacio.
 */
class ArchiveEngine(
    private val dao: MediaDao,
    private val activity: ActivityDao,
    private val api: ApiClient,
    private val io: MediaIo,
    private val settings: SettingsRepository,
    /** Se llama al terminar una tanda con vídeos verificados (lanza la creación de sus vídeos reducidos). */
    private val onVideosVerified: () -> Unit = {},
) {

    data class Progress(val done: Int, val total: Int, val currentName: String?, val bytesSent: Long, val bytesTotal: Long)
    data class Outcome(val verified: Int, val failed: Int, val verifiedBytes: Long, val stoppedReason: String?)

    /** Hash (con caché mientras el archivo no cambie). */
    suspend fun ensureHash(item: MediaItem): MediaItem {
        if (item.sha256 != null && item.shaForModified == item.dateModified) return item
        val sha = io.sha256(item)
        val updated = item.copy(sha256 = sha, shaForModified = item.dateModified)
        dao.update(updated)
        return updated
    }

    /** Comprobación de espacio en el PC para la selección (obligatoria antes de archivar). */
    suspend fun preflight(items: List<MediaItem>): PreflightResponse =
        api.preflight(items.map { PreflightItem(sha256 = it.sha256?.takeIf { _ -> it.shaForModified == it.dateModified }, size = it.size) })

    companion object {
        /** Elementos que el usuario pidió subir ya («Copia en el PC»): pasan delante del resto de la cola. */
        private val priority = java.util.concurrent.ConcurrentLinkedDeque<Long>()
        fun prioritize(id: Long) { priority.remove(id); priority.addFirst(id) }
        /** Subidas simultáneas en una migración (por cable o red). */
        const val PARALLEL_UPLOADS = 3
    }

    /**
     * Sube la cola. Con [onlyIds] sube solo esos elementos (subida suelta: funciona aunque la migración esté en
     * pausa). Antes de cada archivo atiende primero los elementos prioritarios.
     */
    suspend fun runQueue(
        shouldContinue: suspend () -> String? = { null },
        onlyIds: Collection<Long>? = null,
        onProgress: suspend (Progress) -> Unit = {},
    ): Outcome {
        val queue = if (onlyIds != null) dao.getAll(onlyIds.toList())
            .filter { it.state == ItemState.QUEUED || it.state == ItemState.UPLOADING }
        else dao.pendingUploads()
        if (queue.isEmpty()) return Outcome(0, 0, 0, null)
        val totalBytes = queue.sumOf { it.size }
        // Comprobación de espacio antes de empezar: si no cabe, no se sube nada.
        val pre = preflight(queue)
        if (!pre.allowed) {
            log("SPACE", pre.reason ?: "Espacio insuficiente en el PC")
            return Outcome(0, 0, 0, pre.reason ?: "Espacio insuficiente en el PC")
        }
        // Varias subidas a la vez: con fotos pequeñas el tiempo se va en idas y vueltas por archivo (hash,
        // inicio, trozos, verificación, copia ligera), no en el ancho de banda.
        val workers = if (onlyIds != null) 1 else PARALLEL_UPLOADS
        val verified = java.util.concurrent.atomic.AtomicInteger()
        val videosVerified = java.util.concurrent.atomic.AtomicInteger()
        val failed = java.util.concurrent.atomic.AtomicInteger()
        val verifiedBytes = java.util.concurrent.atomic.AtomicLong()
        val finishedBytes = java.util.concurrent.atomic.AtomicLong()
        val done = java.util.concurrent.atomic.AtomicInteger()
        val inFlight = java.util.concurrent.ConcurrentHashMap<Long, Long>() // id → bytes enviados del archivo en curso
        val stop = java.util.concurrent.atomic.AtomicReference<String?>(null)
        val progressLock = kotlinx.coroutines.sync.Mutex()
        suspend fun report(name: String?) = progressLock.withLock {
            onProgress(Progress(done.get(), queue.size, name, finishedBytes.get() + inFlight.values.sum(), totalBytes))
        }
        val byId = queue.associateBy { it.id }
        val iterator = queue.iterator()
        val feed = kotlinx.coroutines.channels.Channel<MediaItem>()
        kotlinx.coroutines.coroutineScope {
            // Productor: decide el orden. Los prioritarios («Copia en el PC») pasan delante en cuanto llegan.
            launch {
                try {
                    while (stop.get() == null) {
                        val prio = if (onlyIds == null) priority.pollFirst() else null
                        val original = when {
                            prio != null -> byId[prio] ?: dao.get(prio) ?: continue
                            iterator.hasNext() -> iterator.next()
                            else -> break
                        }
                        shouldContinue()?.let { reason ->
                            if (prio != null) priority.addFirst(prio)
                            stop.compareAndSet(null, reason)
                        } ?: feed.send(original)
                    }
                } finally {
                    feed.close()
                }
            }
            repeat(workers) {
                launch {
                    for (original in feed) {
                        if (stop.get() != null) continue
                        currentCoroutineContext().ensureActive()
                        val fresh = dao.get(original.id) ?: continue
                        if (fresh.state != ItemState.QUEUED && fresh.state != ItemState.UPLOADING) continue
                        try {
                            dao.setState(fresh.id, ItemState.UPLOADING)
                            uploadOne(fresh) { sent -> inFlight[fresh.id] = sent; report(fresh.displayName) }
                            verified.incrementAndGet()
                            verifiedBytes.addAndGet(fresh.size)
                            if (fresh.mediaType == "video") { videosVerified.incrementAndGet(); onVideosVerified() }
                        } catch (e: ApiException) {
                            if (e.code == 507 || e.error.error == "INSUFFICIENT_SPACE" || e.error.error == "PAUSED") {
                                dao.setState(fresh.id, ItemState.QUEUED, e.error.message)
                                if (stop.compareAndSet(null, e.error.message)) log("STOP", e.error.message)
                            } else {
                                failed.incrementAndGet()
                                dao.setState(fresh.id, ItemState.FAILED, e.message)
                                log("ERROR", "${fresh.displayName}: ${e.error.message}")
                            }
                        } catch (e: java.io.FileNotFoundException) {
                            // Eliminado del móvil mientras esperaba o se subía: no es un corte de red, la cola sigue.
                            dao.setState(fresh.id, ItemState.FAILED, e.message)
                        } catch (e: java.io.IOException) {
                            // Red o cable caído: se reanudará desde los bytes ya confirmados.
                            dao.setState(fresh.id, ItemState.QUEUED, e.message)
                            stop.compareAndSet(null, e.message ?: "Sin conexión con el PC")
                        } catch (e: kotlinx.coroutines.CancellationException) {
                            throw e
                        } catch (e: Exception) {
                            if (dao.get(fresh.id) == null) continue // eliminado por el usuario durante la subida
                            failed.incrementAndGet()
                            dao.setState(fresh.id, ItemState.FAILED, e.message)
                            log("ERROR", "${fresh.displayName}: ${e.message}")
                        } finally {
                            inFlight.remove(fresh.id)
                        }
                        finishedBytes.addAndGet(fresh.size)
                        done.incrementAndGet()
                        report(null)
                    }
                }
            }
        }
        if (verified.get() > 0) log("ARCHIVED", "${verified.get()} archivos verificados en el PC")
        return Outcome(verified.get(), failed.get(), verifiedBytes.get(), stop.get())
    }

    private suspend fun uploadOne(start: MediaItem, onSent: suspend (Long) -> Unit) {
        val item = ensureHash(start)
        val sha = item.sha256!!
        val meta = AssetMetadata(
            originalName = item.displayName, relativePath = item.relativePath, volume = item.volume,
            mimeType = item.mimeType, mediaType = item.mediaType, dateTaken = item.dateTaken,
            dateModified = item.dateModified, dateAdded = item.dateAdded, width = item.width, height = item.height,
            orientation = item.orientation, favorite = item.favorite, mediaStoreId = item.mediaStoreId,
            bucketName = item.bucket,
        )
        var state = api.initUpload(InitRequest(sha, item.size, meta))
        if (state.status == "ALREADY_STORED") {
            markVerified(item, state.assetId!!)
            return
        }
        val uploadId = state.uploadId!!
        var offset = state.receivedBytes
        val chunk = state.chunkSize.coerceIn(256 * 1024, 16 * 1024 * 1024)
        val limit = settings.current().bandwidthKBps
        while (offset < item.size) {
            currentCoroutineContext().ensureActive()
            val len = minOf(chunk.toLong(), item.size - offset).toInt()
            val bytes = io.readChunk(item, offset, len)
            val started = System.currentTimeMillis()
            try {
                state = api.putChunk(uploadId, offset, bytes.toRequestBody(api.octetType), ApiClient.sha256Hex(bytes))
            } catch (e: ApiException) {
                // Offset desincronizado o trozo dañado: el PC indica desde dónde seguir.
                val rb = e.error.receivedBytes
                if ((e.code == 409 || e.code == 422) && rb != null) {
                    offset = rb; continue
                }
                throw e
            }
            offset = state.receivedBytes
            dao.update(dao.get(item.id)!!.copy(uploadId = uploadId, bytesSent = offset))
            onSent(offset)
            if (limit > 0) {
                val minMs = len * 1000L / (limit * 1024L)
                val elapsed = System.currentTimeMillis() - started
                if (elapsed < minMs) delay(minMs - elapsed)
            }
        }
        try {
            val done = api.complete(uploadId)
            markVerified(item, done.assetId)
        } catch (e: ApiException) {
            if (e.error.error == "HASH_MISMATCH") {
                // El PC descartó el archivo: se recalcula el hash por si el original cambió y se reintenta luego.
                dao.update(dao.get(item.id)!!.copy(sha256 = null, shaForModified = null, uploadId = null, bytesSent = 0))
            }
            throw e
        }
    }

    private suspend fun markVerified(item: MediaItem, assetId: Long) {
        val s = settings.current()
        val thumb = io.makeThumbnail(item, s.thumbSize, s.thumbQuality)
        // El vídeo reducido NO se crea aquí: la subida no espera a la recodificación (que puede tardar o atascarse
        // con algunos vídeos). Se hace después, aparte, en PreviewWorker.
        dao.update(
            dao.get(item.id)!!.copy(
                state = ItemState.VERIFIED, remoteAssetId = assetId, thumbPath = thumb, uploadId = null,
                bytesSent = item.size, archivedAt = System.currentTimeMillis(), lastError = null,
            )
        )
    }

    suspend fun log(type: String, message: String) = activity.insert(ActivityEntry(type = type, message = message))
}
