package com.extralife.app.sync

import android.app.job.JobInfo
import android.app.job.JobParameters
import android.app.job.JobScheduler
import android.app.job.JobService
import android.content.BroadcastReceiver
import android.content.ComponentName
import android.content.Context
import android.content.Intent
import android.net.NetworkRequest
import android.net.NetworkCapabilities
import android.os.Build
import android.os.PowerManager
import android.provider.Settings
import androidx.annotation.RequiresApi
import androidx.core.app.NotificationManagerCompat
import androidx.work.WorkManager
import com.extralife.app.ExtraLifeApp
import com.extralife.app.R
import com.extralife.app.data.settings.ConnectionMode
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.launch
import java.io.IOException

/**
 * Punto único para lanzar transferencias (subidas y restauraciones).
 *
 * - Android 14+ y acción del usuario: **trabajo de transferencia iniciado por el usuario** (user-initiated data
 *   transfer job). Es el mecanismo oficial para migraciones largas: sin límite de 6 h, con notificación visible,
 *   el sistema no lo detiene por ahorro de batería, se reanuda si se pierde la red y sobrevive a un reinicio.
 * - Resto de casos (automático, Android 11–13): WorkManager con servicio en primer plano de sincronización.
 */
object Transfers {
    const val JOB_ID = 4242

    fun start(context: Context, userInitiated: Boolean) {
        val g = (context.applicationContext as ExtraLifeApp).graph
        g.scope.launch {
            val s = g.settings.current()
            val usb = s.connectionMode == ConnectionMode.USB
            // Por cable el tráfico no usa ninguna red; aun así el trabajo del sistema necesita «alguna» red
            // disponible. Si no hay ninguna (modo avión), se usa WorkManager sin condición de red.
            if (userInitiated && Build.VERSION.SDK_INT >= Build.VERSION_CODES.UPSIDE_DOWN_CAKE && (!usb || hasAnyNetwork(context))) {
                val bytes = g.db.media().pendingTransferBytes()
                if (runCatching { scheduleUserInitiated(context, bytes, s.allowMobileData, usb) }.isSuccess) return@launch
            }
            WorkScheduler.upload(context, s, userInitiated)
        }
    }

    @RequiresApi(Build.VERSION_CODES.UPSIDE_DOWN_CAKE)
    private fun scheduleUserInitiated(context: Context, bytes: Long, mobileData: Boolean, usb: Boolean) {
        val js = context.getSystemService(JobScheduler::class.java)
        // Cualquier red con Internet, INCLUIDA una VPN: con Tailscale activo la red del móvil es una VPN, y el
        // NetworkRequest por defecto exige NOT_VPN, con lo que el trabajo nunca arrancaría.
        // Por cable: cualquier red (no se usa), sin exigir Internet ni red no medida.
        val network = if (usb) NetworkRequest.Builder().clearCapabilities().build() else NetworkRequest.Builder()
            .addCapability(NetworkCapabilities.NET_CAPABILITY_INTERNET)
            .removeCapability(NetworkCapabilities.NET_CAPABILITY_NOT_VPN)
            .apply {
                // Sin datos móviles: solo redes no medidas (Wi-Fi, Ethernet)
                if (!mobileData) addCapability(NetworkCapabilities.NET_CAPABILITY_NOT_METERED)
                if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.VANILLA_ICE_CREAM)
                    removeCapability(NetworkCapabilities.NET_CAPABILITY_NOT_BANDWIDTH_CONSTRAINED)
            }
            .build()
        // Ya hay una con la misma condición de red: procesará también lo nuevo (la cola vive en Room).
        if (js.getPendingJob(JOB_ID)?.requiredNetwork == network) return
        val info = JobInfo.Builder(JOB_ID, ComponentName(context, TransferJobService::class.java))
            .setUserInitiated(true)
            .setRequiredNetwork(network)
            .setEstimatedNetworkBytes(bytes, bytes)
            .setPersisted(true)
            .build()
        check(js.schedule(info) == JobScheduler.RESULT_SUCCESS) { "No se pudo programar la transferencia" }
    }

    private fun hasAnyNetwork(context: Context) =
        context.getSystemService(android.net.ConnectivityManager::class.java).activeNetwork != null

    /** Detiene la transferencia y vacía las colas (lo ya verificado se conserva). */
    fun cancel(context: Context) {
        context.getSystemService(JobScheduler::class.java).cancel(JOB_ID)
        WorkManager.getInstance(context).cancelUniqueWork(WorkScheduler.UPLOAD)
        val g = (context.applicationContext as ExtraLifeApp).graph
        g.scope.launch {
            g.db.media().cancelPending()
            g.db.media().cancelRestores()
            g.engine.log("CANCEL", "Transferencia cancelada por el usuario")
        }
        NotificationManagerCompat.from(context).cancel(Notifications.ID_PROGRESS)
    }

    fun isIgnoringBatteryOptimizations(context: Context): Boolean =
        context.getSystemService(PowerManager::class.java).isIgnoringBatteryOptimizations(context.packageName)

    /** Diálogo del sistema para que ExtraLife funcione «sin restricciones» de batería. */
    @android.annotation.SuppressLint("BatteryLife")
    fun batteryExemptionIntent(context: Context) =
        Intent(Settings.ACTION_REQUEST_IGNORE_BATTERY_OPTIMIZATIONS, android.net.Uri.parse("package:${context.packageName}"))
}

/** Trabajo de transferencia iniciado por el usuario (Android 14+). */
@RequiresApi(Build.VERSION_CODES.UPSIDE_DOWN_CAKE)
class TransferJobService : JobService() {

    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
    private var job: Job? = null

    override fun onStartJob(params: JobParameters): Boolean {
        setNotification(params, Notifications.ID_PROGRESS,
            Notifications.progress(this, getString(R.string.uploading_title), getString(R.string.uploading_prepare), 0, 0),
            JOB_END_NOTIFICATION_POLICY_REMOVE)
        job = scope.launch {
            var reschedule = false
            try {
                val r = TransferRunner(this@TransferJobService).run(progress = { text, done, total ->
                    setNotification(params, Notifications.ID_PROGRESS,
                        Notifications.progress(this@TransferJobService, getString(R.string.uploading_title), text, done, total),
                        JOB_END_NOTIFICATION_POLICY_REMOVE)
                    if (total > 0) runCatching { updateTransferredNetworkBytes(params, done, 0) }
                })
                r.stoppedReason?.let { reason ->
                    // Red caída: que el sistema lo reintente cuando vuelva. Espacio/pausa: avisar y parar.
                    val spaceOrPause = reason.contains("espacio", true) || reason.contains("pausa", true)
                    reschedule = !spaceOrPause
                    Notifications.post(this@TransferJobService, Notifications.ID_ERROR, getString(R.string.notif_stopped_title), reason)
                }
            } catch (e: IOException) {
                reschedule = true
            } catch (e: kotlinx.coroutines.CancellationException) {
                throw e
            } catch (e: Exception) {
                Notifications.post(this@TransferJobService, Notifications.ID_ERROR, getString(R.string.notif_error_title), e.message ?: "")
            } finally {
                jobFinished(params, reschedule)
            }
        }
        return true
    }

    /** El sistema lo detiene (p. ej. sin red): se reprograma y continúa desde los bytes confirmados. */
    override fun onStopJob(params: JobParameters): Boolean {
        job?.cancel()
        return params.stopReason != JobParameters.STOP_REASON_USER &&
                params.stopReason != JobParameters.STOP_REASON_CANCELLED_BY_APP
    }

    override fun onDestroy() {
        scope.cancel()
        super.onDestroy()
    }
}

/** Acción «Detener» de la notificación de progreso. */
class CancelTransferReceiver : BroadcastReceiver() {
    override fun onReceive(context: Context, intent: Intent) = Transfers.cancel(context)
}
