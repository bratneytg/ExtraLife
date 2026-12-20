package com.extralife.app.sync

import android.Manifest
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import androidx.core.app.NotificationCompat
import androidx.core.app.NotificationManagerCompat
import com.extralife.app.MainActivity
import com.extralife.app.R

object Notifications {
    const val CH_PROGRESS = "progress"
    const val CH_STATUS = "status"
    const val ID_PROGRESS = 1001
    const val ID_READY = 1002
    const val ID_ERROR = 1003
    const val ID_PAUSED = 1004
    const val ID_PREVIEW = 1005

    fun createChannels(context: Context) {
        val nm = context.getSystemService(NotificationManager::class.java)
        nm.createNotificationChannel(
            NotificationChannel(CH_PROGRESS, context.getString(R.string.channel_progress), NotificationManager.IMPORTANCE_LOW)
        )
        nm.createNotificationChannel(
            NotificationChannel(CH_STATUS, context.getString(R.string.channel_status), NotificationManager.IMPORTANCE_DEFAULT)
        )
    }

    fun openApp(context: Context, route: String = "gallery"): PendingIntent = PendingIntent.getActivity(
        context, route.hashCode(),
        Intent(context, MainActivity::class.java).putExtra("route", route).addFlags(Intent.FLAG_ACTIVITY_SINGLE_TOP),
        PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT
    )

    fun progress(context: Context, title: String, text: String, done: Long, total: Long, actions: Boolean = true) =
        NotificationCompat.Builder(context, CH_PROGRESS)
            .setSmallIcon(R.drawable.ic_stat_upload)
            .setContentTitle(title)
            .setContentText(text)
            .setOnlyAlertOnce(true)
            .setOngoing(true)
            .setProgress(1000, if (total > 0) (done * 1000 / total).toInt() else 0, total <= 0)
            .setContentIntent(openApp(context))
            .setCategory(NotificationCompat.CATEGORY_PROGRESS)
            .setForegroundServiceBehavior(NotificationCompat.FOREGROUND_SERVICE_IMMEDIATE)
            .apply {
                // Pausar/Detener solo en las transferencias (no en la creación de vídeos reducidos)
                if (actions) {
                    addAction(0, context.getString(R.string.pause), PendingIntent.getBroadcast(
                        context, 8, Intent(context, PauseTransferReceiver::class.java), PendingIntent.FLAG_IMMUTABLE))
                    addAction(0, context.getString(R.string.stop), PendingIntent.getBroadcast(
                        context, 7, Intent(context, CancelTransferReceiver::class.java), PendingIntent.FLAG_IMMUTABLE))
                }
            }
            .build()

    /** Aviso fijo de «en pausa» con botón Reanudar, para no olvidar una migración a medias. */
    fun paused(context: Context, pending: Int) {
        if (androidx.core.content.ContextCompat.checkSelfPermission(context, android.Manifest.permission.POST_NOTIFICATIONS)
            != android.content.pm.PackageManager.PERMISSION_GRANTED) return
        val n = NotificationCompat.Builder(context, CH_STATUS)
            .setSmallIcon(R.drawable.ic_stat_upload)
            .setContentTitle(context.getString(R.string.paused_title))
            .setContentText(context.resources.getQuantityString(R.plurals.paused_text, pending, pending))
            .setOnlyAlertOnce(true)
            .setContentIntent(openApp(context, "archive"))
            .addAction(0, context.getString(R.string.resume), PendingIntent.getBroadcast(
                context, 9, Intent(context, PauseTransferReceiver::class.java).putExtra(PauseTransferReceiver.EXTRA_RESUME, true),
                PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT))
            .build()
        androidx.core.app.NotificationManagerCompat.from(context).notify(ID_PAUSED, n)
    }

    fun post(context: Context, id: Int, title: String, text: String, route: String = "gallery") {
        if (context.checkSelfPermission(Manifest.permission.POST_NOTIFICATIONS) != PackageManager.PERMISSION_GRANTED) return
        NotificationManagerCompat.from(context).notify(
            id, NotificationCompat.Builder(context, CH_STATUS)
                .setSmallIcon(R.drawable.ic_stat_upload)
                .setContentTitle(title)
                .setContentText(text)
                .setStyle(NotificationCompat.BigTextStyle().bigText(text))
                .setAutoCancel(true)
                .setContentIntent(openApp(context, route))
                .build()
        )
    }
}
