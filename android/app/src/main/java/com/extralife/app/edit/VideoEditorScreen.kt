package com.extralife.app.edit

import android.net.Uri
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.horizontalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.VolumeOff
import androidx.compose.material.icons.automirrored.filled.VolumeUp
import androidx.compose.material.icons.filled.RotateRight
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FilterChip
import androidx.compose.material3.FilterChipDefaults
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.RangeSlider
import androidx.compose.material3.SliderDefaults
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import androidx.compose.ui.viewinterop.AndroidView
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.media3.common.Player
import androidx.media3.exoplayer.ExoPlayer
import androidx.media3.ui.PlayerView
import com.extralife.app.ExtraLifeApp
import com.extralife.app.R
import com.extralife.app.media.VideoTools
import com.extralife.app.ui.MainViewModel
import com.extralife.app.ui.theme.LocalLook
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch

/**
 * Editor de vídeo: recortar el inicio y el final, girar, quitar el sonido y bajar la resolución.
 * Guarda una copia nueva «_editado.mp4» junto al original; el original nunca se toca.
 */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun VideoEditorScreen(vm: MainViewModel, itemId: Long, onClose: () -> Unit) {
    val items by vm.items.collectAsStateWithLifecycle()
    val item = remember(itemId) { items.firstOrNull { it.id == itemId } } ?: run { onClose(); return }
    val ctx = LocalContext.current
    val editIo = (ctx.applicationContext as ExtraLifeApp).graph.editIo
    val scope = rememberCoroutineScope()
    val accent = LocalLook.current.accent

    var source by remember { mutableStateOf<Uri?>(null) }
    var error by remember { mutableStateOf<String?>(null) }
    var durationMs by remember { mutableStateOf(0L) }
    var range by remember { mutableStateOf(0f..1f) }
    var rotation by remember { mutableStateOf(0) }
    var muted by remember { mutableStateOf(false) }
    var shortSide by remember { mutableStateOf(0) }
    var saving by remember { mutableStateOf<Float?>(null) }
    var position by remember { mutableFloatStateOf(0f) }

    // Original local o descargado del PC (verificado)
    LaunchedEffect(itemId) {
        runCatching { editIo.uriOf(editIo.source(item)) }
            .onSuccess { u -> source = u; durationMs = VideoTools.info(ctx, u)?.durationMs ?: 0 }
            .onFailure { error = it.message ?: it.toString() }
    }
    val player = remember { ExoPlayer.Builder(ctx).build().apply { repeatMode = Player.REPEAT_MODE_OFF } }
    DisposableEffect(Unit) { onDispose { player.release() } }
    LaunchedEffect(source) {
        source?.let {
            player.setMediaItem(androidx.media3.common.MediaItem.fromUri(it))
            player.prepare()
            player.playWhenReady = true
        }
    }
    LaunchedEffect(muted) { player.volume = if (muted) 0f else 1f }
    // La vista previa se mantiene dentro del tramo recortado
    LaunchedEffect(source, range, durationMs) {
        while (true) {
            if (durationMs > 0) {
                val start = (range.start * durationMs).toLong()
                val end = (range.endInclusive * durationMs).toLong()
                val p = player.currentPosition
                if (p < start - 300 || p > end) player.seekTo(start)
                position = p.toFloat() / durationMs
            }
            delay(100)
        }
    }

    Column(Modifier.fillMaxSize().background(Color.Black).statusBarsPadding().navigationBarsPadding()) {
        Row(Modifier.fillMaxWidth().padding(horizontal = 8.dp), verticalAlignment = Alignment.CenterVertically) {
            TextButton(onClick = onClose, enabled = saving == null) { Text(stringResource(R.string.cancel), color = Color.White) }
            Spacer(Modifier.weight(1f))
            if (saving != null) CircularProgressIndicator(Modifier.padding(end = 12.dp), color = accent, strokeWidth = 2.dp)
            TextButton(enabled = source != null && saving == null, onClick = {
                val start = (range.start * durationMs).toLong()
                val end = (range.endInclusive * durationMs).toLong()
                val opts = VideoTools.Options(
                    shortSide = shortSide,
                    startMs = start,
                    endMs = if (range.endInclusive < 0.999f) end else null,
                    rotation = rotation,
                    removeAudio = muted,
                )
                saving = 0f
                player.pause()
                scope.launch {
                    runCatching { editIo.saveVideo(item, opts) { saving = it } }
                        .onSuccess { vm.toast(ctx.getString(R.string.ved_saved)); vm.scanNowInApp(); onClose() }
                        .onFailure { saving = null; vm.toast(it.message ?: it.toString()) }
                }
            }) { Text(stringResource(R.string.save), color = accent) }
        }
        saving?.let { LinearProgressIndicator(progress = { it }, Modifier.fillMaxWidth(), color = accent) }

        Box(Modifier.weight(1f).fillMaxWidth(), contentAlignment = Alignment.Center) {
            when {
                error != null -> Text(error!!, color = Color.White, modifier = Modifier.padding(24.dp))
                source == null -> CircularProgressIndicator(color = accent)
                else -> AndroidView(
                    factory = { c -> PlayerView(c).apply { this.player = player; useController = false } },
                    modifier = Modifier.fillMaxSize().graphicsLayer { rotationZ = rotation.toFloat() },
                )
            }
        }

        // Recorte
        Text(
            if (durationMs > 0) "${clock((range.start * durationMs).toLong())} – ${clock((range.endInclusive * durationMs).toLong())}" +
                    "  ·  ${clock(((range.endInclusive - range.start) * durationMs).toLong())}" else "",
            color = Color.White, style = MaterialTheme.typography.labelLarge, modifier = Modifier.padding(start = 20.dp, top = 8.dp),
        )
        RangeSlider(
            value = range, onValueChange = { range = it; player.seekTo((it.start * durationMs).toLong()) },
            enabled = durationMs > 0 && saving == null,
            colors = SliderDefaults.colors(thumbColor = accent, activeTrackColor = accent),
            modifier = Modifier.padding(horizontal = 16.dp),
        )

        // Giro, sonido y resolución
        Row(Modifier.fillMaxWidth().horizontalScroll(rememberScrollState()).padding(horizontal = 12.dp, vertical = 8.dp),
            horizontalArrangement = Arrangement.spacedBy(8.dp), verticalAlignment = Alignment.CenterVertically) {
            IconButton(onClick = { rotation = (rotation + 90) % 360 }, enabled = saving == null) {
                Icon(Icons.Filled.RotateRight, stringResource(R.string.ved_rotate), tint = Color.White)
            }
            IconButton(onClick = { muted = !muted }, enabled = saving == null) {
                Icon(if (muted) Icons.AutoMirrored.Filled.VolumeOff else Icons.AutoMirrored.Filled.VolumeUp,
                    stringResource(R.string.ved_mute), tint = if (muted) accent else Color.White)
            }
            Spacer(Modifier.width(4.dp))
            listOf(0 to R.string.ved_res_original, 1080 to null, 720 to null, 480 to null).forEach { (side, label) ->
                FilterChip(
                    selected = shortSide == side, onClick = { shortSide = side }, enabled = saving == null,
                    label = { Text(label?.let { stringResource(it) } ?: "${side}p") },
                    colors = FilterChipDefaults.filterChipColors(labelColor = Color.White, selectedContainerColor = accent.copy(alpha = .3f),
                        selectedLabelColor = Color.White),
                )
            }
        }
        Text(stringResource(R.string.ved_hint), color = Color.White.copy(alpha = .6f), style = MaterialTheme.typography.bodySmall,
            modifier = Modifier.padding(horizontal = 20.dp, vertical = 8.dp))
    }
}

private fun clock(ms: Long): String {
    val t = ms / 1000
    return "%d:%02d".format(t / 60, t % 60)
}
