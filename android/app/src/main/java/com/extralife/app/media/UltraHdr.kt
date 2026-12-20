package com.extralife.app.media

import android.app.Activity
import android.content.Context
import android.content.ContextWrapper
import android.content.pm.ActivityInfo
import android.graphics.Bitmap
import android.graphics.Gainmap
import android.graphics.ImageDecoder
import android.net.Uri
import android.os.Build
import androidx.annotation.RequiresApi
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import java.io.File
import kotlin.math.max

/**
 * Ultra HDR (Android 14+): las fotos del Pixel guardan, además de la imagen normal, un «mapa de ganancia»
 * que dice cuánto más brillante puede verse cada zona en una pantalla HDR. Google Fotos lo usa para
 * que cielos, luces y reflejos «brillen». Aquí se decodifica conservando ese mapa, se activa el modo HDR
 * de la ventana mientras se ve una foto así, y el editor lo conserva al guardar.
 */
object UltraHdr {
    val supported: Boolean get() = Build.VERSION.SDK_INT >= Build.VERSION_CODES.UPSIDE_DOWN_CAKE

    /** Decodifica [model] (File, Uri o «content://») a un tamaño de pantalla; devuelve null si no es Ultra HDR. */
    suspend fun loadIfHdr(context: Context, model: Any?, maxSide: Int): Bitmap? {
        if (!supported) return null
        val source = when (model) {
            is File -> ImageDecoder.createSource(model)
            is Uri -> ImageDecoder.createSource(context.contentResolver, model)
            is String -> if (model.startsWith("content:") || model.startsWith("file:"))
                ImageDecoder.createSource(context.contentResolver, Uri.parse(model)) else return null
            else -> return null
        }
        return withContext(Dispatchers.IO) {
            runCatching {
                ImageDecoder.decodeBitmap(source) { d, info, _ ->
                    val side = max(info.size.width, info.size.height)
                    if (side > maxSide) {
                        val f = maxSide.toFloat() / side
                        d.setTargetSize((info.size.width * f).toInt().coerceAtLeast(1), (info.size.height * f).toInt().coerceAtLeast(1))
                    }
                }
            }.getOrNull()?.takeIf { hasGainmap(it) }
        }
    }

    fun hasGainmap(b: Bitmap): Boolean = supported && b.hasGainmap()

    /** Activa o desactiva el modo de color HDR de la ventana (la pantalla sube el brillo solo en las zonas HDR). */
    fun setWindowHdr(context: Context, on: Boolean) {
        if (!supported) return
        val activity = context.findActivity() ?: return
        activity.window.colorMode = if (on) ActivityInfo.COLOR_MODE_HDR else ActivityInfo.COLOR_MODE_DEFAULT
    }

    /**
     * Pasa el mapa de ganancia de [src] a [out] aplicándole la misma transformación (giro, recorte…)
     * para que la foto editada siga siendo Ultra HDR. Al comprimir a JPEG, Android escribe un Ultra HDR.
     */
    fun carryGainmap(src: Bitmap, out: Bitmap, transform: (Bitmap) -> Bitmap) {
        if (!supported || !src.hasGainmap()) return
        copyGainmap(src.gainmap!!, out, transform)
    }

    @RequiresApi(Build.VERSION_CODES.UPSIDE_DOWN_CAKE)
    private fun copyGainmap(g: Gainmap, out: Bitmap, transform: (Bitmap) -> Bitmap) {
        val src = g.gainmapContents
        val t = transform(src)
        // Mapa de un canal (ALPHA_8): al dibujarlo queda en el canal alfa; se vuelve a extraer
        val content = if (src.config == Bitmap.Config.ALPHA_8 && t.config != Bitmap.Config.ALPHA_8) t.extractAlpha() else t
        val n = Gainmap(content)
        g.ratioMin.let { n.setRatioMin(it[0], it[1], it[2]) }
        g.ratioMax.let { n.setRatioMax(it[0], it[1], it[2]) }
        g.gamma.let { n.setGamma(it[0], it[1], it[2]) }
        g.epsilonSdr.let { n.setEpsilonSdr(it[0], it[1], it[2]) }
        g.epsilonHdr.let { n.setEpsilonHdr(it[0], it[1], it[2]) }
        n.displayRatioForFullHdr = g.displayRatioForFullHdr
        n.minDisplayRatioForHdrTransition = g.minDisplayRatioForHdrTransition
        out.gainmap = n
    }

    private tailrec fun Context.findActivity(): Activity? = when (this) {
        is Activity -> this
        is ContextWrapper -> baseContext.findActivity()
        else -> null
    }
}
