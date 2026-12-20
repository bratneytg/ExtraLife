package com.extralife.app.media

import android.content.Context
import android.media.MediaMetadataRetriever
import android.net.Uri
import androidx.annotation.OptIn
import androidx.media3.common.MediaItem
import androidx.media3.common.MimeTypes
import androidx.media3.common.util.UnstableApi
import androidx.media3.effect.Presentation
import androidx.media3.effect.ScaleAndRotateTransformation
import androidx.media3.transformer.Composition
import androidx.media3.transformer.DefaultEncoderFactory
import androidx.media3.transformer.EditedMediaItem
import androidx.media3.transformer.Effects
import androidx.media3.transformer.ExportException
import androidx.media3.transformer.ExportResult
import androidx.media3.transformer.ProgressHolder
import androidx.media3.transformer.Transformer
import androidx.media3.transformer.VideoEncoderSettings
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlinx.coroutines.suspendCancellableCoroutine
import kotlinx.coroutines.withContext
import java.io.File
import kotlin.coroutines.resume
import kotlin.coroutines.resumeWithException

/**
 * Recodificación de vídeo con Media3 Transformer (códec por hardware del móvil):
 * - copia ligera en vídeo: MP4 H.264/AAC con el lado corto reducido (480p/720p) y bitrate bajo;
 * - editor de vídeo: recortar, girar, quitar el sonido y cambiar la resolución.
 */
@OptIn(UnstableApi::class)
object VideoTools {

    data class Options(
        /** Lado corto de salida en píxeles; 0 = mantener la resolución. */
        val shortSide: Int = 0,
        /** Bitrate de vídeo en bits/s; 0 = el que elija el códec. */
        val bitrate: Int = 0,
        val startMs: Long = 0,
        /** Fin del recorte; null = hasta el final. */
        val endMs: Long? = null,
        /** Giro en grados (múltiplo de 90). */
        val rotation: Int = 0,
        val removeAudio: Boolean = false,
    )

    /** Copia ligera: bitrate adecuado a la resolución (≈ 9 MB/min en 480p, ≈ 19 MB/min en 720p). */
    fun previewOptions(shortSide: Int) = Options(
        shortSide = shortSide,
        bitrate = when {
            shortSide <= 360 -> 700_000
            shortSide <= 480 -> 1_200_000
            shortSide <= 720 -> 2_500_000
            else -> 4_500_000
        },
    )

    /** Exporta [input] a [output] (MP4). Debe esperar a que termine: puede tardar varios segundos por minuto de vídeo. */
    suspend fun export(context: Context, input: Uri, output: File, o: Options, onProgress: (Int) -> Unit = {}) =
        withContext(Dispatchers.Main) {
            output.parentFile?.mkdirs()
            output.delete()
            val item = MediaItem.Builder().setUri(input).apply {
                if (o.startMs > 0 || o.endMs != null) {
                    setClippingConfiguration(
                        MediaItem.ClippingConfiguration.Builder()
                            .setStartPositionMs(o.startMs)
                            .apply { o.endMs?.let { setEndPositionMs(it) } }
                            .build()
                    )
                }
            }.build()
            val effects = buildList {
                if (o.rotation % 360 != 0) {
                    add(ScaleAndRotateTransformation.Builder().setRotationDegrees(((360 - o.rotation % 360) % 360).toFloat()).build())
                }
                if (o.shortSide > 0) {
                    // Lado corto = shortSide, manteniendo la proporción (sin ampliar vídeos más pequeños)
                    val src = withContext(Dispatchers.IO) { info(context, input) }
                    if (src != null && src.width > 0 && src.height > 0) {
                        val turned = o.rotation % 180 != 0
                        val w = if (turned) src.height else src.width
                        val h = if (turned) src.width else src.height
                        val short = minOf(w, h)
                        if (short > o.shortSide) {
                            val k = o.shortSide.toFloat() / short
                            val even = { v: Float -> (v.toInt() / 2 * 2).coerceAtLeast(2) }
                            add(Presentation.createForWidthAndHeight(even(w * k), even(h * k), Presentation.LAYOUT_SCALE_TO_FIT))
                        }
                    } else {
                        add(Presentation.createForHeight(o.shortSide))
                    }
                }
            }
            val edited = EditedMediaItem.Builder(item)
                .setRemoveAudio(o.removeAudio)
                .setEffects(Effects(emptyList(), effects))
                .build()
            val encoder = DefaultEncoderFactory.Builder(context.applicationContext)
                .setEnableFallback(true)
                .apply { if (o.bitrate > 0) setRequestedVideoEncoderSettings(VideoEncoderSettings.Builder().setBitrate(o.bitrate).build()) }
                .build()
            suspendCancellableCoroutine { cont ->
                val transformer = Transformer.Builder(context.applicationContext)
                    .setVideoMimeType(MimeTypes.VIDEO_H264)
                    .setAudioMimeType(MimeTypes.AUDIO_AAC)
                    .setEncoderFactory(encoder)
                    .addListener(object : Transformer.Listener {
                        override fun onCompleted(composition: Composition, exportResult: ExportResult) {
                            if (cont.isActive) cont.resume(Unit)
                        }

                        override fun onError(composition: Composition, exportResult: ExportResult, exportException: ExportException) {
                            output.delete()
                            if (cont.isActive) cont.resumeWithException(exportException)
                        }
                    })
                    .build()
                transformer.start(edited, output.absolutePath)
                // Progreso cada medio segundo mientras dure la exportación
                val holder = ProgressHolder()
                val poll = kotlinx.coroutines.CoroutineScope(Dispatchers.Main).launch {
                    while (true) {
                        if (transformer.getProgress(holder) == Transformer.PROGRESS_STATE_AVAILABLE) onProgress(holder.progress)
                        delay(500)
                    }
                }
                cont.invokeOnCancellation {
                    poll.cancel()
                    kotlinx.coroutines.CoroutineScope(Dispatchers.Main).launch { transformer.cancel(); output.delete() }
                }
                cont.context.job.invokeOnCompletion { poll.cancel() }
            }
        }

    data class Info(val width: Int, val height: Int, val durationMs: Long, val rotation: Int)

    /** Resolución (ya girada) y duración de un vídeo. */
    fun info(context: Context, source: Any): Info? = runCatching {
        MediaMetadataRetriever().use { r ->
            when (source) {
                is File -> r.setDataSource(source.absolutePath)
                is Uri -> r.setDataSource(context, source)
                else -> return null
            }
            val w = r.extractMetadata(MediaMetadataRetriever.METADATA_KEY_VIDEO_WIDTH)?.toIntOrNull() ?: 0
            val h = r.extractMetadata(MediaMetadataRetriever.METADATA_KEY_VIDEO_HEIGHT)?.toIntOrNull() ?: 0
            val rot = r.extractMetadata(MediaMetadataRetriever.METADATA_KEY_VIDEO_ROTATION)?.toIntOrNull() ?: 0
            val d = r.extractMetadata(MediaMetadataRetriever.METADATA_KEY_DURATION)?.toLongOrNull() ?: 0
            if (rot == 90 || rot == 270) Info(h, w, d, rot) else Info(w, h, d, rot)
        }
    }.getOrNull()

    fun previewDir(context: Context) = File(context.filesDir, "previews").apply { mkdirs() }
}

private val kotlin.coroutines.CoroutineContext.job get() = this[kotlinx.coroutines.Job]!!
