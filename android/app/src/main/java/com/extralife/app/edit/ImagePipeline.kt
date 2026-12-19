package com.extralife.app.edit

import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Matrix
import android.graphics.Paint
import android.graphics.RectF
import kotlin.math.PI
import kotlin.math.abs
import kotlin.math.cos
import kotlin.math.max
import kotlin.math.min
import kotlin.math.pow
import kotlin.math.roundToInt
import kotlin.math.sin
import kotlin.math.sqrt

/** Ajustes de color y tono. Todos en −1..1 (fade 0..1); 0 = sin cambio. */
data class Adjust(
    val exposure: Float = 0f,
    val brightness: Float = 0f,
    val contrast: Float = 0f,
    val highlights: Float = 0f,
    val shadows: Float = 0f,
    val saturation: Float = 0f,
    val vibrance: Float = 0f,
    val warmth: Float = 0f,
    val tint: Float = 0f,
    val sharpness: Float = 0f,
    val vignette: Float = 0f,
    val fade: Float = 0f,
) {
    val isIdentity get() = this == Adjust()
}

/** Geometría: giros de 90°, volteo, enderezado fino (grados) y recorte normalizado (0..1) sobre la imagen ya girada. */
data class Geometry(
    val quarterTurns: Int = 0,
    val flipH: Boolean = false,
    val straighten: Float = 0f,
    val crop: RectF = RectF(0f, 0f, 1f, 1f),
) {
    val isIdentity get() = quarterTurns % 4 == 0 && !flipH && straighten == 0f && crop == RectF(0f, 0f, 1f, 1f)
}

data class Edit(val adjust: Adjust = Adjust(), val geometry: Geometry = Geometry())

/**
 * Motor de edición. El mismo código procesa la vista previa (≈1600 px) y la exportación a resolución completa,
 * así que lo que se ve es exactamente lo que se guarda. Sin dependencias externas.
 */
object ImagePipeline {

    /** Tamaño de la imagen girada (antes del recorte). */
    fun rotatedSize(w: Int, h: Int, g: Geometry): Pair<Int, Int> = if (g.quarterTurns % 2 == 1) h to w else w to h

    /** Aplica giro, volteo, enderezado y recorte en un único dibujado (una sola reserva de memoria). */
    fun applyGeometry(src: Bitmap, g: Geometry, cropToo: Boolean = true): Bitmap {
        if (g.isIdentity) return src
        val (rw, rh) = rotatedSize(src.width, src.height, g)
        val c = if (cropToo) g.crop else RectF(0f, 0f, 1f, 1f)
        val outW = max(1, (c.width() * rw).roundToInt())
        val outH = max(1, (c.height() * rh).roundToInt())
        val theta = g.straighten * PI.toFloat() / 180f
        // Escala para que la imagen enderezada siga cubriendo todo el marco (sin esquinas vacías)
        val k = max(
            (rw * abs(cos(theta)) + rh * abs(sin(theta))) / rw,
            (rw * abs(sin(theta)) + rh * abs(cos(theta))) / rh,
        )
        val m = Matrix().apply {
            postTranslate(-src.width / 2f, -src.height / 2f)
            if (g.flipH) postScale(-1f, 1f)
            postRotate(g.quarterTurns * 90f + g.straighten)
            postScale(k, k)
            postTranslate(rw / 2f, rh / 2f)
            postTranslate(-c.left * rw, -c.top * rh)
        }
        val out = Bitmap.createBitmap(outW, outH, Bitmap.Config.ARGB_8888)
        Canvas(out).drawBitmap(src, m, Paint(Paint.FILTER_BITMAP_FLAG or Paint.ANTI_ALIAS_FLAG))
        return out
    }

    private fun smooth(e0: Float, e1: Float, x: Float): Float {
        val t = ((x - e0) / (e1 - e0)).coerceIn(0f, 1f)
        return t * t * (3 - 2 * t)
    }

    /** Curva tonal común a R, G y B: exposición, sombras, luces, contraste, brillo y efecto mate. */
    private fun toneLut(a: Adjust): IntArray = IntArray(256) { v ->
        var x = v / 255f
        x *= 2f.pow(a.exposure * 2f)
        x += a.shadows * 0.30f * (1f - smooth(0f, 0.55f, x))
        x += a.highlights * 0.30f * smooth(0.45f, 1f, x)
        x = (x - 0.5f) * (1f + a.contrast * 0.9f) + 0.5f
        x = x.coerceIn(0f, 1f).pow(2f.pow(-a.brightness))
        if (a.fade > 0f) x = a.fade * 0.14f + x * (1f - a.fade * 0.20f)
        (x.coerceIn(0f, 1f) * 255f).roundToInt()
    }

    /** Procesa una imagen completa (vista previa). */
    fun process(src: Bitmap, e: Edit): Bitmap {
        val g = applyGeometry(src, e.geometry)
        if (e.adjust.isIdentity) return g
        val out = if (g === src || !g.isMutable) g.copy(Bitmap.Config.ARGB_8888, true) else g
        colorInPlace(out, e.adjust)
        return out
    }

    /**
     * Aplica el color por bandas de filas (para no duplicar en memoria fotos de 50 MP).
     * La nitidez usa los vecinos, así que cada banda lleva una fila extra por arriba y por abajo.
     */
    fun colorInPlace(bmp: Bitmap, a: Adjust, onProgress: (Float) -> Unit = {}) {
        val w = bmp.width
        val h = bmp.height
        val lut = toneLut(a)
        val band = 256
        val cx = w / 2f
        val cy = h / 2f
        val maxD = sqrt(cx * cx + cy * cy)
        var y0 = 0
        while (y0 < h) {
            val y1 = min(h, y0 + band)
            val top = max(0, y0 - 1)
            val bottom = min(h, y1 + 1)
            val rows = bottom - top
            val px = IntArray(w * rows)
            bmp.getPixels(px, 0, w, 0, top, w, rows)
            for (i in px.indices) px[i] = colorPixel(px[i], lut, a, i % w, top + i / w, cx, cy, maxD)
            val out = if (a.sharpness > 0.01f) sharpen(px, w, rows, a.sharpness) else px
            bmp.setPixels(out, (y0 - top) * w, w, 0, y0, w, y1 - y0)
            y0 = y1
            onProgress(y0 / h.toFloat())
        }
    }

    private fun colorPixel(c: Int, lut: IntArray, a: Adjust, x: Int, y: Int, cx: Float, cy: Float, maxD: Float): Int {
        val alpha = c ushr 24
        var r = lut[(c shr 16) and 0xFF].toFloat()
        var g = lut[(c shr 8) and 0xFF].toFloat()
        var b = lut[c and 0xFF].toFloat()
        // Temperatura y tinte
        if (a.warmth != 0f) { r += a.warmth * 28f; b -= a.warmth * 28f; g += a.warmth * 4f }
        if (a.tint != 0f) { g -= a.tint * 22f; r += a.tint * 9f; b += a.tint * 9f }
        // Saturación e intensidad (la intensidad satura más los colores apagados y protege la piel)
        if (a.saturation != 0f || a.vibrance != 0f) {
            val lum = 0.299f * r + 0.587f * g + 0.114f * b
            val mx = max(r, max(g, b)); val mn = min(r, min(g, b))
            val sat = if (mx <= 0f) 0f else (mx - mn) / mx
            val f = (1f + a.saturation) * (1f + a.vibrance * (1f - sat) * 0.9f)
            r = lum + (r - lum) * f; g = lum + (g - lum) * f; b = lum + (b - lum) * f
        }
        // Viñeta (positiva oscurece bordes; negativa los aclara)
        if (a.vignette != 0f) {
            val dx = x - cx; val dy = y - cy
            val d = sqrt(dx * dx + dy * dy) / maxD
            val v = 1f - a.vignette * 0.65f * smooth(0.35f, 1.05f, d)
            r *= v; g *= v; b *= v
        }
        return (alpha shl 24) or (clamp(r) shl 16) or (clamp(g) shl 8) or clamp(b)
    }

    private fun clamp(v: Float) = when { v < 0f -> 0; v > 255f -> 255; else -> v.toInt() }

    /** Máscara de enfoque 3×3 (resta un desenfoque de caja). */
    private fun sharpen(px: IntArray, w: Int, h: Int, amount: Float): IntArray {
        val out = px.copyOf()
        val k = amount * 1.2f
        for (y in 1 until h - 1) {
            val row = y * w
            for (x in 1 until w - 1) {
                val i = row + x
                var sr = 0; var sg = 0; var sb = 0
                for (dy in -1..1) for (dx in -1..1) {
                    val p = px[i + dy * w + dx]
                    sr += (p shr 16) and 0xFF; sg += (p shr 8) and 0xFF; sb += p and 0xFF
                }
                val p = px[i]
                val r = (p shr 16) and 0xFF; val g = (p shr 8) and 0xFF; val b = p and 0xFF
                out[i] = (p and -0x1000000) or
                        (clamp(r + k * (r - sr / 9f)) shl 16) or
                        (clamp(g + k * (g - sg / 9f)) shl 8) or
                        clamp(b + k * (b - sb / 9f))
            }
        }
        return out
    }

    /** «Auto»: corrige exposición y contraste a partir del histograma de luminancia. */
    fun auto(bmp: Bitmap): Adjust {
        val step = max(1, (bmp.width * bmp.height) / 40_000)
        val hist = IntArray(256)
        var n = 0
        val px = IntArray(bmp.width * bmp.height)
        bmp.getPixels(px, 0, bmp.width, 0, 0, bmp.width, bmp.height)
        var i = 0
        while (i < px.size) {
            val c = px[i]
            val l = (0.299f * ((c shr 16) and 0xFF) + 0.587f * ((c shr 8) and 0xFF) + 0.114f * (c and 0xFF)).toInt()
            hist[l]++; n++
            i += step
        }
        fun pct(p: Float): Int { var acc = 0; for (v in 0..255) { acc += hist[v]; if (acc >= n * p) return v }; return 255 }
        val lo = pct(0.01f); val hi = pct(0.99f); val mid = pct(0.5f)
        val range = max(1, hi - lo) / 255f
        return Adjust(
            exposure = ((0.47f - mid / 255f) * 1.1f).coerceIn(-0.5f, 0.5f),
            contrast = ((0.85f - range) * 0.9f).coerceIn(-0.2f, 0.4f),
            shadows = if (lo > 25) -0.1f else 0.15f,
            highlights = if (hi > 245) -0.2f else 0f,
            vibrance = 0.15f,
        )
    }

    /** Filtros: puntos de partida que luego se pueden retocar. */
    val presets: List<Pair<String, Adjust>> = listOf(
        "Original" to Adjust(),
        "Vivo" to Adjust(contrast = 0.15f, saturation = 0.2f, vibrance = 0.35f),
        "Cálido" to Adjust(warmth = 0.4f, saturation = 0.05f, shadows = 0.05f),
        "Frío" to Adjust(warmth = -0.35f, tint = -0.05f, contrast = 0.05f),
        "Drama" to Adjust(contrast = 0.45f, shadows = -0.2f, highlights = -0.25f, vignette = 0.35f, saturation = -0.1f),
        "Mate" to Adjust(fade = 0.6f, contrast = -0.15f, saturation = -0.1f),
        "Retro" to Adjust(warmth = 0.25f, fade = 0.45f, saturation = -0.2f, tint = 0.1f, vignette = 0.2f),
        "Sepia" to Adjust(saturation = -0.85f, warmth = 0.55f, fade = 0.2f),
        "B/N" to Adjust(saturation = -1f, contrast = 0.2f),
        "Noir" to Adjust(saturation = -1f, contrast = 0.55f, vignette = 0.45f, shadows = -0.15f),
    )
}
