package com.extralife.app.sync

import android.content.Context
import android.content.pm.ServiceInfo
import androidx.work.BackoffPolicy
import androidx.work.Constraints
import androidx.work.CoroutineWorker
import androidx.work.ExistingPeriodicWorkPolicy
import androidx.work.ExistingWorkPolicy
import androidx.work.ForegroundInfo
import androidx.work.NetworkType
import androidx.work.OneTimeWorkRequestBuilder
import androidx.work.OutOfQuotaPolicy
import androidx.work.PeriodicWorkRequestBuilder
import androidx.work.WorkManager
import androidx.work.WorkerParameters
import androidx.work.workDataOf
import com.extralife.app.ExtraLifeApp
import com.extralife.app.R
import com.extralife.app.data.db.ItemState
import com.extralife.app.data.settings.AppSettings
import com.extralife.app.data.settings.AutoScope
import com.extralife.app.data.settings.ConnectionMode
import com.extralife.app.domain.ArchiveRules
import com.extralife.app.domain.Selection
import java.time.LocalTime
import java.util.concurrent.TimeUnit

/** Programación de WorkManager según los ajustes. */
object WorkScheduler {
    const val PERIODIC = "extralife-periodic-scan"
    const val UPLOAD = "extralife-upload"
    const val SCAN_NOW = "extralife-scan-now"

    /** Por cable no hace falta red: el tráfico va por USB (adb reverse). */
    private fun network(s: AppSettings, allowMetered: Boolean) = when {
        s.connectionMode == ConnectionMode.USB -> NetworkType.NOT_REQUIRED
        allowMetered -> NetworkType.CONNECTED
        else -> NetworkType.UNMETERED
    }

    fun constraints(s: AppSettings) = Constraints.Builder()
        .setRequiredNetworkType(network(s, allowMetered = !s.wifiOnly))
        .setRequiresCharging(s.chargingOnly)
        .setRequiresBatteryNotLow(true)
        .build()

    fun apply(context: Context, s: AppSettings) {
        val wm = WorkManager.getInstance(context)
        if (!s.autoEnabled) {
            wm.cancelUniqueWork(PERIODIC)
            return
        }
        val req = PeriodicWorkRequestBuilder<ScanWorker>(s.scanFrequency.hours, TimeUnit.HOURS)
            .setConstraints(constraints(s))
            .setInputData(workDataOf(ScanWorker.KEY_AUTO to true))
            .setBackoffCriteria(BackoffPolicy.EXPONENTIAL, 15, TimeUnit.MINUTES)
            .build()
        wm.enqueueUniquePeriodicWork(PERIODIC, ExistingPeriodicWorkPolicy.UPDATE, req)
    }

    /** «Escanear ahora»: escanea y, si el modo automático está activo, archiva según las reglas. */
    fun scanNow(context: Context) {
        WorkManager.getInstance(context).enqueueUniqueWork(
            SCAN_NOW, ExistingWorkPolicy.REPLACE,
            OneTimeWorkRequestBuilder<ScanWorker>().setInputData(workDataOf(ScanWorker.KEY_AUTO to false)).build()
        )
    }

    /** Sube solo estos elementos, ya, aunque la migración esté en pausa (y sin esperar a la cola). */
    fun uploadOnly(context: Context, s: AppSettings, ids: List<Long>) {
        val req = OneTimeWorkRequestBuilder<UploadWorker>()
            .setBackoffCriteria(BackoffPolicy.EXPONENTIAL, 1, TimeUnit.MINUTES)
            .setInputData(workDataOf(UploadWorker.KEY_USER to true, UploadWorker.KEY_ONLY to ids.toLongArray()))
            .setConstraints(Constraints.Builder().setRequiredNetworkType(network(s, allowMetered = s.allowMobileData)).build())
            .setExpedited(OutOfQuotaPolicy.RUN_AS_NON_EXPEDITED_WORK_REQUEST)
            .build()
        WorkManager.getInstance(context).enqueueUniqueWork("$UPLOAD-only-${ids.joinToString("-")}", ExistingWorkPolicy.KEEP, req)
    }

    const val PREVIEWS = "extralife-previews"

    /** Crea el vídeo reducido de los vídeos que ya no están en el móvil (descargando el original del PC). */
    fun makePreviews(context: Context, s: AppSettings) {
        val req = OneTimeWorkRequestBuilder<PreviewWorker>()
            .setBackoffCriteria(BackoffPolicy.EXPONENTIAL, 1, TimeUnit.MINUTES)
            .setConstraints(Constraints.Builder().setRequiredNetworkType(network(s, allowMetered = s.allowMobileData)).build())
            .build()
        WorkManager.getInstance(context).enqueueUniqueWork(PREVIEWS, ExistingWorkPolicy.KEEP, req)
    }

    /** Subida de la cola: inmediata (acción del usuario) o con las condiciones configuradas. */
    fun upload(context: Context, s: AppSettings, userInitiated: Boolean) {
        val b = OneTimeWorkRequestBuilder<UploadWorker>()
            .setBackoffCriteria(BackoffPolicy.EXPONENTIAL, 1, TimeUnit.MINUTES)
            .setInputData(workDataOf(UploadWorker.KEY_USER to userInitiated))
        if (userInitiated) {
            b.setConstraints(Constraints.Builder().setRequiredNetworkType(network(s, allowMetered = s.allowMobileData)).build())
            b.setExpedited(OutOfQuotaPolicy.RUN_AS_NON_EXPEDITED_WORK_REQUEST)
        } else {
            b.setConstraints(constraints(s))
        }
        WorkManager.getInstance(context).enqueueUniqueWork(UPLOAD, ExistingWorkPolicy.KEEP, b.build())
    }
}

/** Escaneo periódico de la galería: detecta fotos nuevas y encola las que cumplen las reglas. */
class ScanWorker(context: Context, params: WorkerParameters) : CoroutineWorker(context, params) {

    override suspend fun doWork(): Result {
        val g = (applicationContext as ExtraLifeApp).graph
        val s = g.settings.current()
        val auto = inputData.getBoolean(KEY_AUTO, false)
        val scan = runCatching { g.scanner.scan(includeVideos = true) }.getOrElse {
            g.engine.log("SCAN", "Error al escanear: ${it.message}")
            return Result.retry()
        }
        g.engine.log("SCAN", "Galería escaneada: ${scan.total} elementos (${scan.added} nuevos)")
        if (!s.autoEnabled || !s.autoUpload || g.pairing.load() == null) return Result.success()
        if (!g.io.hasMediaLocation()) {
            g.engine.log("SCAN", "Falta el permiso de ubicación de fotos: no se archiva automáticamente")
            return Result.success()
        }
        val selection = if (s.autoScope == AutoScope.DATE_RANGE && s.rangeTo > 0) Selection.DateRange(s.rangeFrom, s.rangeTo)
        else Selection.WholeGallery
        val candidates = ArchiveRules.select(g.db.media().all(), selection, s)
        if (candidates.isEmpty()) return Result.success()
        g.db.media().queue(candidates.map { it.id })
        g.engine.log("SCAN", "${candidates.size} elementos cumplen las reglas y se han puesto en cola")
        WorkScheduler.upload(applicationContext, s, userInitiated = !auto)
        return Result.success()
    }

    companion object {
        const val KEY_AUTO = "auto"
    }
}

/** Sube la cola con el motor de archivado, en primer plano (notificación de progreso). */
class UploadWorker(context: Context, params: WorkerParameters) : CoroutineWorker(context, params) {

    override suspend fun getForegroundInfo(): ForegroundInfo = foreground(applicationContext.getString(R.string.uploading_prepare), 0, 0)

    private fun foreground(text: String, done: Long, total: Long) = ForegroundInfo(
        Notifications.ID_PROGRESS,
        Notifications.progress(applicationContext, applicationContext.getString(R.string.uploading_title), text, done, total),
        ServiceInfo.FOREGROUND_SERVICE_TYPE_DATA_SYNC
    )

    override suspend fun doWork(): Result {
        val g = (applicationContext as ExtraLifeApp).graph
        val s = g.settings.current()
        val user = inputData.getBoolean(KEY_USER, false)
        val only = inputData.getLongArray(KEY_ONLY)?.toList()
        if (s.transfersPaused && only == null) return Result.success() // en pausa: la cola se conserva
        if (!user && !ArchiveRules.inWindow(s, LocalTime.now().hour)) {
            g.engine.log("UPLOAD", "Fuera de la franja horaria permitida; se reintentará más tarde")
            return Result.retry()
        }
        runCatching { setForeground(foreground(applicationContext.getString(R.string.uploading_prepare), 0, 0)) }
        val outcome = try {
            TransferRunner(applicationContext).run(
                onlyIds = only,
                shouldContinue = {
                    val now = g.settings.current()
                    if (!user && !ArchiveRules.inWindow(now, LocalTime.now().hour)) "Fin de la franja horaria" else null
                },
                progress = { text, done, total -> runCatching { setForeground(foreground(text, done, total)) } },
            )
        } catch (e: kotlinx.coroutines.CancellationException) {
            throw e
        } catch (e: Exception) {
            g.engine.log("UPLOAD", "Error: ${e.message}")
            Notifications.post(applicationContext, Notifications.ID_ERROR, applicationContext.getString(R.string.notif_error_title), e.message ?: "")
            return Result.retry()
        }
        outcome.stoppedReason?.let { reason ->
            if (reason == applicationContext.getString(R.string.paused_reason)) return Result.success()
            Notifications.post(applicationContext, Notifications.ID_ERROR, applicationContext.getString(R.string.notif_stopped_title), reason)
            return if (reason.contains("espacio", ignoreCase = true) || reason.contains("pausa", ignoreCase = true)) Result.success() else Result.retry()
        }
        return Result.success()
    }

    companion object {
        const val KEY_USER = "user"
        const val KEY_ONLY = "only"
    }
}

/**
 * Vídeos reducidos de los vídeos ya liberados (o que solo están en el PC): descarga el original verificado,
 * lo recodifica en calidad reducida y borra la descarga. Uno a uno, con notificación de progreso.
 */
class PreviewWorker(context: Context, params: WorkerParameters) : CoroutineWorker(context, params) {

    private fun foreground(text: String, done: Long, total: Long) = ForegroundInfo(
        Notifications.ID_PROGRESS,
        Notifications.progress(applicationContext, applicationContext.getString(R.string.vpreview_title), text, done, total),
        ServiceInfo.FOREGROUND_SERVICE_TYPE_DATA_SYNC
    )

    override suspend fun getForegroundInfo(): ForegroundInfo = foreground("", 0, 0)

    override suspend fun doWork(): Result {
        val g = (applicationContext as ExtraLifeApp).graph
        val s = g.settings.current()
        val shortSide = s.videoPreviewShortSide.takeIf { it > 0 } ?: return Result.success()
        val todo = g.db.media().videosWithoutPreview()
        if (todo.isEmpty()) return Result.success()
        var made = 0
        for ((i, item) in todo.withIndex()) {
            val text = applicationContext.getString(R.string.preview_progress, i + 1, todo.size, item.displayName)
            runCatching { setForeground(foreground(text, i.toLong(), todo.size.toLong())) }
            try {
                val file = g.restorer.download(item.remoteAssetId!!, item.sha256!!, item.size)
                try {
                    val path = g.io.makeVideoPreview(item, android.net.Uri.fromFile(file), shortSide)
                    g.db.media().setPreview(item.id, path)
                    made++
                } finally {
                    file.delete()
                }
            } catch (e: kotlinx.coroutines.CancellationException) {
                throw e
            } catch (e: com.extralife.app.sync.Restorer.NoSpaceException) {
                g.engine.log("PREVIEW", e.message ?: "Sin espacio")
                return Result.success()
            } catch (e: java.io.IOException) {
                g.engine.log("PREVIEW", "Sin conexión con el PC: ${e.message}")
                return Result.retry()
            } catch (e: Exception) {
                g.engine.log("PREVIEW", "${item.displayName}: ${e.message}")
            }
        }
        g.engine.log("PREVIEW", "$made vídeos reducidos creados")
        return Result.success()
    }
}
