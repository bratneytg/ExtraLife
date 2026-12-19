package com.extralife.app

import android.content.Context
import android.os.Build
import android.util.Log
import java.io.File
import java.io.PrintWriter
import java.io.StringWriter
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

/**
 * Registro de fallos. Cuando la app se cierra por un error, guarda la traza en un archivo para mostrarla
 * (y poder compartirla) la próxima vez que se abra. Los errores de tareas en segundo plano se guardan
 * también, pero sin cerrar la app.
 */
object CrashLog {
    private const val TAG = "ExtraLife"
    private const val MAX_FILES = 10

    private fun dir(ctx: Context) = File(ctx.filesDir, "crashes").apply { mkdirs() }

    fun install(ctx: Context) {
        val app = ctx.applicationContext
        val previous = Thread.getDefaultUncaughtExceptionHandler()
        Thread.setDefaultUncaughtExceptionHandler { thread, e ->
            runCatching { write(app, "Cierre de la app (hilo ${thread.name})", e) }
            previous?.uncaughtException(thread, e)
        }
    }

    /** Error no fatal (corrutinas en segundo plano): se registra y la app sigue abierta. */
    fun nonFatal(ctx: Context, where: String, e: Throwable) {
        Log.e(TAG, where, e)
        runCatching { write(ctx.applicationContext, "Error en segundo plano: $where", e) }
    }

    private fun write(ctx: Context, title: String, e: Throwable) {
        val sw = StringWriter()
        e.printStackTrace(PrintWriter(sw))
        val now = Date()
        val text = buildString {
            appendLine("ExtraLife ${BuildConfig.VERSION_NAME} (${BuildConfig.VERSION_CODE}) · ${BuildConfig.BUILD_TYPE}")
            appendLine("${Build.MANUFACTURER} ${Build.MODEL} · Android ${Build.VERSION.RELEASE} (API ${Build.VERSION.SDK_INT})")
            appendLine(SimpleDateFormat("yyyy-MM-dd HH:mm:ss", Locale.ROOT).format(now))
            appendLine(title)
            appendLine()
            append(sw.toString())
        }
        val d = dir(ctx)
        File(d, "crash_${now.time}.txt").writeText(text)
        d.listFiles()?.sortedByDescending { it.name }?.drop(MAX_FILES)?.forEach { it.delete() }
    }

    /** Fallos que el usuario aún no ha visto (los más recientes primero). */
    fun unseen(ctx: Context): List<File> =
        dir(ctx).listFiles { f -> f.name.startsWith("crash_") && f.name.endsWith(".txt") }
            ?.sortedByDescending { it.name }.orEmpty()

    fun markSeen(ctx: Context) {
        val d = dir(ctx)
        d.listFiles { f -> f.name.startsWith("crash_") }?.forEach { it.renameTo(File(d, "seen_" + it.name)) }
        d.listFiles { f -> f.name.startsWith("seen_") }?.sortedByDescending { it.name }?.drop(MAX_FILES)?.forEach { it.delete() }
    }
}
