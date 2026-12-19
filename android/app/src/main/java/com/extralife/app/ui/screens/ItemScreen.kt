package com.extralife.app.ui.screens

import android.content.Intent
import android.net.Uri
import androidx.compose.foundation.background
import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.gestures.awaitFirstDown
import androidx.compose.foundation.gestures.calculatePan
import androidx.compose.foundation.gestures.calculateZoom
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.ui.input.pointer.positionChanged
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.pager.HorizontalPager
import androidx.compose.foundation.pager.rememberPagerState
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.filled.PlayCircle
import androidx.compose.material.icons.outlined.Download
import androidx.compose.material.icons.outlined.Info
import androidx.compose.material.icons.outlined.Restore
import androidx.compose.material.icons.outlined.Share
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableStateMapOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import androidx.core.content.FileProvider
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import coil.compose.AsyncImage
import com.extralife.app.R
import com.extralife.app.data.db.ItemState
import com.extralife.app.data.db.MediaItem
import com.extralife.app.ui.MainViewModel
import java.io.File

/** Visor a pantalla completa: deslizar entre fotos, pellizcar o doble toque para ampliar, tocar para ocultar controles. */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun ViewerScreen(vm: MainViewModel, startId: Long, onBack: () -> Unit, onConnect: () -> Unit) {
    val items by vm.items.collectAsStateWithLifecycle()
    val pairing by vm.pairing.collectAsStateWithLifecycle()
    if (items.isEmpty()) return
    val startIndex = remember(items.size) { items.indexOfFirst { it.id == startId }.coerceAtLeast(0) }
    val pager = rememberPagerState(initialPage = startIndex) { items.size }
    var chrome by remember { mutableStateOf(true) }
    var showInfo by remember { mutableStateOf(false) }
    val originals = remember { mutableStateMapOf<Long, File>() }
    val ctx = LocalContext.current
    val current = items.getOrNull(pager.currentPage) ?: return

    Box(Modifier.fillMaxSize().background(Color.Black)) {
        HorizontalPager(pager, Modifier.fillMaxSize(), key = { items[it].id }) { page ->
            val item = items[page]
            ZoomableMedia(item, originals[item.id], onTap = { chrome = !chrome }, onPlay = {
                item.uri?.let { u ->
                    ctx.startActivity(Intent(Intent.ACTION_VIEW, Uri.parse(u)).setDataAndType(Uri.parse(u), item.mimeType ?: "video/*")
                        .addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION))
                }
            })
        }
        if (chrome) {
            Row(
                Modifier.fillMaxWidth().background(Color.Black.copy(alpha = .45f)).statusBarsPadding().padding(4.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                IconButton(onClick = onBack) { Icon(Icons.AutoMirrored.Filled.ArrowBack, null, tint = Color.White) }
                Column(Modifier.weight(1f)) {
                    Text(dateText(current.dateTaken), color = Color.White, style = MaterialTheme.typography.titleSmall)
                    Text(current.displayName, color = Color.White.copy(alpha = .8f), style = MaterialTheme.typography.bodySmall, maxLines = 1)
                }
                StateBadge(current.state, Modifier.padding(end = 12.dp))
            }
            Row(
                Modifier.align(Alignment.BottomCenter).fillMaxWidth().background(Color.Black.copy(alpha = .45f))
                    .navigationBarsPadding().padding(vertical = 6.dp),
                horizontalArrangement = Arrangement.SpaceEvenly,
            ) {
                ViewerAction(Icons.Outlined.Share, stringResource(R.string.share)) {
                    val uri = originals[current.id]?.let { FileProvider.getUriForFile(ctx, ctx.packageName + ".files", it) }
                        ?: current.uri?.let(Uri::parse)
                    if (uri != null) ctx.startActivity(Intent.createChooser(Intent(Intent.ACTION_SEND).apply {
                        type = current.mimeType ?: "image/*"
                        putExtra(Intent.EXTRA_STREAM, uri)
                        addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
                    }, null))
                }
                ViewerAction(Icons.Outlined.Info, stringResource(R.string.info)) { showInfo = true }
                if (current.remoteAssetId != null && current.uri == null) {
                    ViewerAction(Icons.Outlined.Download, stringResource(R.string.download_original)) {
                        vm.downloadOriginal(current) { f -> originals[current.id] = f }
                    }
                    ViewerAction(Icons.Outlined.Restore, stringResource(R.string.restore_to_gallery)) { vm.restoreOne(current) }
                }
            }
        }
    }

    if (showInfo) {
        ModalBottomSheet(onDismissRequest = { showInfo = false }) {
            Column(Modifier.padding(horizontal = 20.dp).padding(bottom = 32.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                Text(stateLabel(current.state), style = MaterialTheme.typography.titleMedium)
                Info(stringResource(R.string.info_folder), current.relativePath)
                Info(stringResource(R.string.info_taken), dateText(current.dateTaken))
                Info(stringResource(R.string.info_size), bytes(current.size))
                if ((current.width ?: 0) > 0) Info(stringResource(R.string.info_resolution), "${current.width} × ${current.height}")
                current.archivedAt?.let { Info(stringResource(R.string.info_archived), dateText(it)) }
                current.sha256?.let { Info("SHA-256", it.take(16) + "…") }
                current.lastError?.let { Text(it, color = MaterialTheme.colorScheme.error) }
                if (current.uri == null && current.remoteAssetId != null) {
                    Text(stringResource(R.string.light_copy_note), style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant)
                }
                if (pairing == null && current.state == ItemState.LOCAL) {
                    Text(stringResource(R.string.only_on_phone_hint), style = MaterialTheme.typography.bodySmall)
                    TextButton(onClick = { showInfo = false; onConnect() }) { Text(stringResource(R.string.connect_now)) }
                }
            }
        }
    }
}

@Composable
private fun ZoomableMedia(item: MediaItem, original: File?, onTap: () -> Unit, onPlay: () -> Unit) {
    var scale by remember(item.id) { mutableFloatStateOf(1f) }
    var offset by remember(item.id) { mutableStateOf(Offset.Zero) }
    val model: Any? = original ?: item.uri ?: item.thumbPath?.let(::File)
    Box(
        Modifier.fillMaxSize()
            .pointerInput(item.id) {
                detectTapGestures(
                    onTap = { onTap() },
                    onDoubleTap = { if (scale > 1f) { scale = 1f; offset = Offset.Zero } else scale = 2.5f },
                )
            }
            .pointerInput(item.id) {
                // Solo consume el gesto con dos dedos o con zoom activo: con escala 1 y un dedo,
                // el deslizamiento horizontal pasa a la foto siguiente.
                awaitEachGesture {
                    awaitFirstDown(requireUnconsumed = false)
                    do {
                        val event = awaitPointerEvent()
                        if (event.changes.size > 1 || scale > 1f) {
                            scale = (scale * event.calculateZoom()).coerceIn(1f, 6f)
                            offset = if (scale == 1f) Offset.Zero else offset + event.calculatePan()
                            event.changes.forEach { if (it.positionChanged()) it.consume() }
                        }
                    } while (event.changes.any { it.pressed })
                }
            },
        contentAlignment = Alignment.Center,
    ) {
        if (model != null) {
            AsyncImage(
                model, item.displayName, contentScale = ContentScale.Fit,
                modifier = Modifier.fillMaxSize().graphicsLayer {
                    scaleX = scale; scaleY = scale; translationX = offset.x; translationY = offset.y
                },
            )
        }
        if (item.mediaType == "video") {
            IconButton(onClick = onPlay, modifier = Modifier.size(80.dp)) {
                Icon(Icons.Filled.PlayCircle, null, Modifier.size(72.dp), tint = Color.White)
            }
        }
    }
}

@Composable
private fun ViewerAction(icon: androidx.compose.ui.graphics.vector.ImageVector, label: String, onClick: () -> Unit) {
    Column(horizontalAlignment = Alignment.CenterHorizontally) {
        IconButton(onClick = onClick) { Icon(icon, label, tint = Color.White) }
        Text(label, color = Color.White, style = MaterialTheme.typography.labelSmall)
    }
}

@Composable
private fun Info(label: String, value: String) {
    Row {
        Text("$label: ", style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
        Text(value, style = MaterialTheme.typography.bodyMedium)
    }
}

@Composable
fun stateLabel(s: ItemState): String = stringResource(
    when (s) {
        ItemState.LOCAL -> R.string.state_local
        ItemState.QUEUED -> R.string.state_queued
        ItemState.UPLOADING -> R.string.state_uploading
        ItemState.VERIFIED -> R.string.state_verified
        ItemState.FREED -> R.string.state_freed
        ItemState.REMOTE_ONLY -> R.string.state_remote
        ItemState.FAILED -> R.string.state_failed
        ItemState.RESTORING -> R.string.state_restoring
    }
)
