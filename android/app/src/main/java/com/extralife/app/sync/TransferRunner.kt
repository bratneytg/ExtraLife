package com.extralife.app.sync

import android.annotation.SuppressLint
import android.content.Context
import android.net.wifi.WifiManager
import android.os.PowerManager
import com.extralife.app.ExtraLifeApp
import com.extralife.app.R
import com.extralife.app.data.db.ItemState

/**
 * Ejecuta las transferencias pendientes (subidas y restauraciones) de forma reanudable.
 * Lo usan tanto el trabajo de transferencia iniciado por el usuario (Android 14+) como WorkManager.
 * Mantiene la Wi-Fi y la CPU despiertas mientras dura, para que la migración no se corte con la pantalla apagada.
 */
class TransferRunner(private val context: Context) {

    data class Result(val uploaded: Int, val restored: Int, val failed: Int, val stoppedReason: String?)

    fun interface Progress {
        suspend fun update(text: String, done: Long, total: Long)
    }

    @SuppressLint("WakelockTimeout")
    suspend fun run(shouldContinue: suspend () -> String? = { null }, onlyIds: Collection<Long>? = null, progress: Progress): Result {
        val g = (context.applicationContext as ExtraLifeApp).graph
        val wifi = (context.applicationContext.getSystemService(Context.WIFI_SERVICE) as WifiManager)
            .createWifiLock(wifiLockMode(), "ExtraLife:transfer").apply { setReferenceCounted(false) }
        val cpu = (context.getSystemService(Context.POWER_SERVICE) as PowerManager)
            .newWakeLock(PowerManager.PARTIAL_WAKE_LOCK, "ExtraLife:transfer").apply { setReferenceCounted(false) }
        wifi.acquire()
        cpu.acquire()
        // La pausa se comprueba entre archivos (y el trabajo se cancela al pausar, para cortar el archivo en curso).
        val guard: suspend () -> String? = {
            // Una subida suelta («Copia en el PC» de una foto) no se para por la pausa de la migración.
            if (onlyIds == null && g.settings.current().transfersPaused) context.getString(R.string.paused_reason) else shouldContinue()
        }
        try {
            // 1) Subidas
            val up = g.engine.runQueue(guard, onlyIds) { p ->
                progress.update(
                    context.getString(R.string.uploading_progress, p.done, p.total, Restorer.human(p.bytesSent), Restorer.human(p.bytesTotal)),
                    p.bytesSent, p.bytesTotal
                )
            }
            if (up.verified > 0) {
                val ready = g.db.media().byState(ItemState.VERIFIED).filter { it.uri != null }
                if (ready.isNotEmpty()) {
                    Notifications.post(
                        context, Notifications.ID_READY, context.getString(R.string.notif_ready_title),
                        context.resources.getQuantityString(R.plurals.notif_ready_text, ready.size, ready.size, Restorer.human(ready.sumOf { it.size })),
                        route = "free"
                    )
                }
            }
            if (up.stoppedReason != null || onlyIds != null) return Result(up.verified, 0, up.failed, up.stoppedReason)
            // 2) Restauraciones
            val res = g.restorer.runQueue(guard) { done, total, name ->
                progress.update(context.getString(R.string.restoring_progress, done, total, name ?: ""), done.toLong(), total.toLong())
            }
            if (res.restored > 0) {
                Notifications.post(context, Notifications.ID_READY, context.getString(R.string.notif_restored_title),
                    context.resources.getQuantityString(R.plurals.notif_restored_text, res.restored, res.restored))
            }
            return Result(up.verified, res.restored, up.failed + res.failed, res.stoppedReason)
        } finally {
            if (cpu.isHeld) cpu.release()
            if (wifi.isHeld) wifi.release()
        }
    }

    // El acceso a la red en segundo plano lo garantiza el propio trabajo de transferencia / servicio en primer plano;
    // el bloqueo de Wi-Fi solo evita que la radio entre en ahorro mientras la pantalla está apagada.
    @Suppress("DEPRECATION")
    private fun wifiLockMode() = WifiManager.WIFI_MODE_FULL_HIGH_PERF
}
