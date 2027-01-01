package com.extralife.app.ui.screens

import android.content.Intent
import android.net.Uri
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.tween
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.slideInVertically
import androidx.compose.animation.slideOutVertically
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.input.pointer.positionChange
import com.extralife.app.ui.components.sharedPhoto
import com.extralife.app.ui.theme.Motion
import kotlinx.coroutines.launch
import kotlin.math.abs
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.draw.clip
import androidx.compose.foundation.indication
import androidx.compose.foundation.interaction.MutableInteractionSource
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
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.pager.HorizontalPager
import androidx.compose.foundation.pager.rememberPagerState
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.filled.PlayCircle
import androidx.compose.material.icons.outlined.CloudUpload
import androidx.compose.material.icons.outlined.Delete
import androidx.compose.material.icons.outlined.Download
import androidx.compose.material.icons.outlined.Info
import androidx.compose.material.icons.outlined.Restore
import androidx.compose.material.icons.outlined.Share
import androidx.compose.material.icons.outlined.Tune
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.ripple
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
import androidx.compose.ui.layout.onSizeChanged
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import com.extralife.app.media.VideoTools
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
fun ViewerScreen(vm: MainViewModel, startId: Long, onBack: () -> Unit, onConnect: () -> Unit, onEdit: (Long) -> Unit = {},
                 fromSearch: Boolean = false, fromPerson: Boolean = false) {
    val galleryItems by vm.items.collectAsStateWithLifecycle()
    val searchState by vm.search.collectAsStateWithLifecycle()
    val personState by vm.person.collectAsStateWithLifecycle()
    // Desde el buscador o una persona, el visor pasa de un resultado a otro
    val items = if (fromSearch) searchState.results else if (fromPerson) personState.photos else galleryItems
    val pairing by vm.pairing.collectAsStateWithLifecycle()
    // Al eliminar la última foto de la lista no queda nada que ver: se vuelve a la pantalla anterior
    var deletedHere by remember { mutableStateOf(false) }
    val askDelete = rememberDeleteAction(vm, onRemoved = { deletedHere = true })
    androidx.compose.runtime.LaunchedEffect(items.isEmpty(), deletedHere) { if (items.isEmpty() && deletedHere) onBack() }
    if (items.isEmpty()) return
    val startIndex = remember(items.size) { items.indexOfFirst { it.id == startId }.coerceAtLeast(0) }
    val pager = rememberPagerState(initialPage = startIndex) { items.size }
    var chrome by remember { mutableStateOf(true) }
    var showInfo by remember { mutableStateOf(false) }
    // Originales ya devueltos a la galería en esta sesión del visor (URI de MediaStore)
    val originals = remember { mutableStateMapOf<Long, Uri>() }
    // Pendiente de decidir: permitir «Acceso a todos los archivos» o guardar en DCIM/Pictures
    var askAllFiles by remember { mutableStateOf<Pair<MediaItem, (Uri) -> Unit>?>(null) }
    fun fetchOriginal(item: MediaItem, then: (Uri) -> Unit) {
        if (vm.needsAllFilesAccess(item)) askAllFiles = item to then else vm.downloadOriginal(item, then)
    }
    // Versión mostrada por foto: true = copia reducida, false = original
    val reducedChoice = remember { mutableStateMapOf<Long, Boolean>() }
    val hdrIds = remember { mutableStateMapOf<Long, Boolean>() } // fotos con Ultra HDR detectado
    fun showsReduced(it: MediaItem) = reducedChoice[it.id] ?: (it.uri == null && originals[it.id] == null)
    fun hasReduced(it: MediaItem) = reducedFile(it) != null
    fun frame(it: MediaItem) = it.thumbPath?.let(::File)?.takeIf { f -> f.exists() }
    fun modelFor(it: MediaItem): Any? = when {
        it.mediaType == "video" -> frame(it) ?: originals[it.id] ?: it.uri // fotograma hasta pulsar ▶
        showsReduced(it) && hasReduced(it) -> reducedFile(it)
        else -> originals[it.id] ?: it.uri ?: frame(it)
    }
    var playing by remember { mutableStateOf<Long?>(null) }
    var playingUri by remember { mutableStateOf<Uri?>(null) }
    var playingStream by remember { mutableStateOf<com.extralife.app.net.ApiClient.Stream?>(null) }
    val scope = androidx.compose.runtime.rememberCoroutineScope()
    fun play(it: MediaItem) {
        val local = originals[it.id] ?: it.uri?.let(Uri::parse)
        val reduced = reducedFile(it)
        when {
            // Vídeo reducido elegido, o sin original en el móvil: se ve sin descargar nada
            reduced != null && (showsReduced(it) || local == null) -> { playingStream = null; playingUri = Uri.fromFile(reduced); playing = it.id }
            local != null -> { playingStream = null; playingUri = local; playing = it.id }
            // Solo en el PC y sin vídeo reducido todavía: se reproduce directamente desde el PC, sin guardarlo
            it.remoteAssetId != null -> scope.launch {
                runCatching { vm.stream(it) }
                    .onSuccess { st -> playingStream = st; playingUri = Uri.parse(st.url); playing = it.id }
                    .onFailure { e -> vm.toast(e.message) }
            }
        }
    }
    val ctx = LocalContext.current
    // Tras eliminar la última de la lista, el paginador aún apunta un instante a una página que ya no existe
    val current = items[pager.currentPage.coerceIn(items.indices)]
    val viewerSettings by vm.settings.collectAsStateWithLifecycle()
    val currentHdr = hdrIds[current.id] == true && viewerSettings.ultraHdr
    androidx.compose.runtime.DisposableEffect(currentHdr) {
        com.extralife.app.media.UltraHdr.setWindowHdr(ctx, currentHdr)
        onDispose { com.extralife.app.media.UltraHdr.setWindowHdr(ctx, false) }
    }
    var dismiss by remember { mutableFloatStateOf(0f) } // 0..1 mientras se arrastra hacia abajo para cerrar

    Box(Modifier.fillMaxSize().drawBehind { drawRect(Color.Black.copy(alpha = 1f - dismiss * .85f)) }) {
        androidx.compose.runtime.LaunchedEffect(pager.currentPage) { playing = null }
        HorizontalPager(pager, Modifier.fillMaxSize(), key = { items.getOrNull(it)?.id ?: -it.toLong() }, beyondViewportPageCount = 1) { page ->
            val item = items.getOrNull(page) ?: return@HorizontalPager
            if (item.mediaType == "video" && playing == item.id && page == pager.currentPage) {
                // Reproductor integrado: el vídeo se ve sin salir de la app
                playingUri?.let { VideoPlayer(it, playingStream, onControls = { v -> chrome = v }) }
            } else {
                ZoomableMedia(item, modelFor(item), onTap = { chrome = !chrome },
                    onDrag = { dismiss = it }, onDismiss = onBack, onPlay = { play(item) },
                    onHdr = { hdrIds[item.id] = it })
            }
        }
        AnimatedVisibility(chrome && dismiss == 0f, Modifier.align(Alignment.TopCenter),
            enter = fadeIn(tween(Motion.DURATION)) + slideInVertically(tween(Motion.DURATION, easing = Motion.EmphasizedDecelerate)) { -it },
            exit = fadeOut(tween(160)) + slideOutVertically(tween(Motion.DURATION)) { -it }) {
            Row(
                Modifier.fillMaxWidth().keepTaps()
                    .background(Brush.verticalGradient(listOf(Color.Black.copy(alpha = .65f), Color.Transparent)))
                    .statusBarsPadding().padding(start = 4.dp, end = 4.dp, top = 4.dp, bottom = 24.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                IconButton(onClick = onBack) { Icon(Icons.AutoMirrored.Filled.ArrowBack, null, tint = Color.White) }
                Column(Modifier.weight(1f)) {
                    Text(dateText(current.dateTaken), color = Color.White, style = MaterialTheme.typography.titleSmall)
                    Text(current.displayName, color = Color.White.copy(alpha = .8f), style = MaterialTheme.typography.bodySmall, maxLines = 1)
                }
                if (hasReduced(current) && (current.uri != null || current.remoteAssetId != null)) {
                    VersionToggle(reduced = showsReduced(current) ) { wantReduced ->
                        val wasPlaying = playing == current.id
                        if (!wantReduced && current.uri == null && originals[current.id] == null) {
                            fetchOriginal(current) { u ->
                                originals[current.id] = u; reducedChoice[current.id] = false
                                if (wasPlaying) { playingUri = u; playing = current.id }
                            }
                        } else {
                            reducedChoice[current.id] = wantReduced
                            if (wasPlaying) play(current) // sigue reproduciendo la versión elegida
                        }
                    }
                }
                if (hdrIds[current.id] == true) {
                    // Interruptor Ultra HDR, como el de Google Fotos
                    val on = viewerSettings.ultraHdr
                    val press = remember { MutableInteractionSource() }
                    // Responde en toda la altura de la barra, aunque la píldora se dibuje igual de pequeña
                    Box(Modifier.height(48.dp).clickable(press, indication = null) { vm.updateSettings { it.copy(ultraHdr = !on) } },
                        contentAlignment = Alignment.Center) {
                        Text(stringResource(R.string.hdr_on),
                            Modifier.padding(start = 6.dp).clip(androidx.compose.foundation.shape.CircleShape)
                                .background(if (on) Color.White else Color.White.copy(alpha = .18f))
                                .indication(press, ripple())
                                .padding(horizontal = 10.dp, vertical = 4.dp),
                            color = if (on) Color.Black else Color.White, style = MaterialTheme.typography.labelMedium)
                    }
                }
                StateBadge(current.state, Modifier.padding(start = 8.dp, end = 12.dp))
            }
        }
        AnimatedVisibility(chrome && dismiss == 0f, Modifier.align(Alignment.BottomCenter),
            enter = fadeIn(tween(Motion.DURATION)) + slideInVertically(tween(Motion.DURATION, easing = Motion.EmphasizedDecelerate)) { it },
            exit = fadeOut(tween(160)) + slideOutVertically(tween(Motion.DURATION)) { it }) {
            Row(
                Modifier.fillMaxWidth().keepTaps()
                    .background(Brush.verticalGradient(listOf(Color.Transparent, Color.Black.copy(alpha = .7f))))
                    .navigationBarsPadding().padding(top = 16.dp), // el resto del margen es zona táctil de cada botón
            ) {
                ViewerAction(Icons.Outlined.Share, stringResource(R.string.share)) {
                    // Se comparte la versión que se está viendo: original o copia reducida (foto o vídeo)
                    val source = shareSource(ctx, current, originals[current.id] ?: current.uri?.let(Uri::parse), showsReduced(current))
                    if (source != null) share(ctx, listOf(source)) else vm.toast(ctx.getString(R.string.share_unavailable))
                }
                ViewerAction(Icons.Outlined.Info, stringResource(R.string.info)) { showInfo = true }
                // Copia de seguridad de esta foto o vídeo en el almacenamiento del PC
                if (current.uri != null && (current.state == ItemState.LOCAL || current.state == ItemState.FAILED)) {
                    ViewerAction(Icons.Outlined.CloudUpload, stringResource(R.string.backup_to_pc)) {
                        if (pairing == null) onConnect() else vm.backupOne(current)
                    }
                }
                if (current.uri != null || current.remoteAssetId != null) {
                    // Fotos: editor de fotos · Vídeos: editor de vídeo (recortar, girar, sin sonido, resolución)
                    ViewerAction(Icons.Outlined.Tune, stringResource(R.string.edit)) { onEdit(current.id) }
                }
                if (current.remoteAssetId != null && current.uri == null) {
                    // Descarga el original a su carpeta de la galería (lo ven todas las galerías del móvil)
                    ViewerAction(Icons.Outlined.Download, stringResource(R.string.download_original)) {
                        fetchOriginal(current) { u -> originals[current.id] = u }
                    }
                }
                ViewerAction(Icons.Outlined.Delete, stringResource(R.string.delete)) { askDelete(listOf(current.id)) }
            }
        }
    }

    askAllFiles?.let { (item, then) ->
        val fallback = remember(item.id) { vm.fallbackFolder(item) }
        var waitingGrant by remember { mutableStateOf(false) }
        androidx.lifecycle.compose.LifecycleResumeEffect(waitingGrant) {
            if (waitingGrant && vm.hasAllFilesAccess()) { askAllFiles = null; vm.downloadOriginal(item, then) }
            onPauseOrDispose { }
        }
        androidx.compose.material3.AlertDialog(
            onDismissRequest = { askAllFiles = null },
            title = { Text(stringResource(R.string.allfiles_title)) },
            text = { Text(stringResource(R.string.allfiles_text, item.relativePath.trimEnd('/'), fallback.trimEnd('/'))) },
            confirmButton = {
                androidx.compose.material3.TextButton(onClick = {
                    waitingGrant = true
                    runCatching {
                        ctx.startActivity(Intent(android.provider.Settings.ACTION_MANAGE_APP_ALL_FILES_ACCESS_PERMISSION,
                            Uri.parse("package:" + ctx.packageName)))
                    }
                }) { Text(stringResource(R.string.allfiles_allow)) }
            },
            dismissButton = {
                androidx.compose.material3.TextButton(onClick = { askAllFiles = null; vm.downloadOriginal(item, then) }) {
                    Text(stringResource(R.string.allfiles_fallback, fallback.trimEnd('/')))
                }
            },
        )
    }

    if (showInfo) {
        ModalBottomSheet(onDismissRequest = { showInfo = false }) {
            Column(Modifier.padding(horizontal = 20.dp).padding(bottom = 32.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                Text(stateLabel(current.state), style = MaterialTheme.typography.titleMedium)
                Info(stringResource(R.string.info_folder), current.relativePath)
                Info(stringResource(R.string.info_taken), dateText(current.dateTaken))
                // Original y copia reducida: tamaño y resolución de cada una
                val origRes = if ((current.width ?: 0) > 0) " · ${current.width} × ${current.height}" else ""
                Info(stringResource(R.string.info_original), bytes(current.size) + origRes +
                        if (current.uri == null) " · " + stringResource(R.string.info_on_pc) else "")
                val thumb = current.thumbPath?.let(::File)?.takeIf { it.exists() }
                val vprev = current.previewPath?.let(::File)?.takeIf { it.exists() && current.mediaType == "video" }
                if (current.mediaType == "video") {
                    val oi = remember(current.id) { current.uri?.let { VideoTools.info(ctx, Uri.parse(it)) } }
                    oi?.let { Info(stringResource(R.string.info_duration), duration(it.durationMs)) }
                }
                if (vprev != null) {
                    val vi = remember(vprev.path) { VideoTools.info(ctx, vprev) }
                    val pct = if (current.size > 0) " · ${(vprev.length() * 100 / current.size).coerceAtLeast(1)} %" else ""
                    Info(stringResource(R.string.info_reduced_video), bytes(vprev.length()) +
                            (vi?.let { " · ${it.width} × ${it.height} · ${duration(it.durationMs)}" } ?: "") + pct)
                } else if (thumb != null) {
                    val o = android.graphics.BitmapFactory.Options().apply { inJustDecodeBounds = true }
                    android.graphics.BitmapFactory.decodeFile(thumb.path, o)
                    val pct = if (current.size > 0) " · ${(thumb.length() * 100 / current.size).coerceAtLeast(1)} %" else ""
                    Info(stringResource(R.string.info_reduced), bytes(thumb.length()) + " · ${o.outWidth} × ${o.outHeight}" + pct)
                } else {
                    Info(stringResource(R.string.info_reduced), stringResource(R.string.info_no_reduced))
                }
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

/**
 * Foto con zoom (pellizco y doble toque animado) y «deslizar hacia abajo para cerrar».
 * Con escala 1 y un dedo, el gesto horizontal pasa al paginador; el vertical cierra el visor.
 */
@Composable
private fun ZoomableMedia(
    item: MediaItem, model: Any?, onTap: () -> Unit, onDrag: (Float) -> Unit, onDismiss: () -> Unit, onPlay: () -> Unit,
    onHdr: (Boolean) -> Unit = {},
) {
    // Ultra HDR: si la foto trae mapa de ganancia se dibuja con él (la ventana activa el modo HDR)
    val ctx = LocalContext.current
    var hdrBitmap by remember(model) { mutableStateOf<android.graphics.Bitmap?>(null) }
    androidx.compose.runtime.LaunchedEffect(model) {
        hdrBitmap = if (item.mediaType == "image") com.extralife.app.media.UltraHdr.loadIfHdr(ctx, model, 2560) else null
        onHdr(hdrBitmap != null)
    }
    val scale = remember(item.id) { Animatable(1f) }
    var offset by remember(item.id) { mutableStateOf(Offset.Zero) }
    val dragY = remember(item.id) { Animatable(0f) }
    val scope = rememberCoroutineScope()
    Box(
        Modifier.fillMaxSize()
            .pointerInput(item.id) {
                detectTapGestures(
                    onTap = { onTap() },
                    onDoubleTap = {
                        scope.launch {
                            if (scale.value > 1f) { offset = Offset.Zero; scale.animateTo(1f, Motion.snappy()) }
                            else scale.animateTo(2.5f, Motion.bouncy())
                        }
                    },
                )
            }
            .pointerInput(item.id) {
                val dismissPx = 140.dp.toPx()
                val fullPx = size.height * .6f
                awaitEachGesture {
                    awaitFirstDown(requireUnconsumed = false)
                    var vertical = false
                    var totalX = 0f
                    var totalY = 0f
                    do {
                        val event = awaitPointerEvent()
                        if (event.changes.size > 1 || scale.value > 1f) {
                            val z = (scale.value * event.calculateZoom()).coerceIn(1f, 6f)
                            scope.launch { scale.snapTo(z) }
                            offset = if (z == 1f) Offset.Zero else offset + event.calculatePan()
                            event.changes.forEach { if (it.positionChanged()) it.consume() }
                        } else if (event.changes.size == 1 && !event.changes[0].isConsumed) {
                            val c = event.changes[0]
                            val d = c.positionChange()
                            totalX += d.x; totalY += d.y
                            if (!vertical && totalY > viewConfiguration.touchSlop && abs(totalY) > abs(totalX) * 1.4f) vertical = true
                            if (vertical) {
                                val v = (dragY.value + d.y).coerceAtLeast(0f)
                                scope.launch { dragY.snapTo(v) }
                                onDrag((v / fullPx).coerceIn(0f, 1f))
                                c.consume()
                            }
                        }
                    } while (event.changes.any { it.pressed })
                    if (vertical) {
                        if (dragY.value > dismissPx) onDismiss()
                        else scope.launch {
                            dragY.animateTo(0f, Motion.bouncy()) { onDrag((value / fullPx).coerceIn(0f, 1f)) }
                        }
                    }
                }
            },
        contentAlignment = Alignment.Center,
    ) {
        val hb = hdrBitmap
        if (hb != null) {
            androidx.compose.foundation.Image(
                remember(hb) { hb.asImageBitmap() }, item.displayName, contentScale = ContentScale.Fit,
                modifier = Modifier.fillMaxSize()
                    .sharedPhoto(item.id)
                    .graphicsLayer {
                        val drag = dragY.value
                        val shrink = 1f - (drag / (size.height * 2f)).coerceIn(0f, .35f)
                        scaleX = scale.value * shrink; scaleY = scale.value * shrink
                        translationX = offset.x; translationY = offset.y + drag
                    },
            )
        } else if (model != null) {
            AsyncImage(
                model, item.displayName, contentScale = ContentScale.Fit,
                modifier = Modifier.fillMaxSize()
                    .sharedPhoto(item.id)
                    .graphicsLayer {
                        val drag = dragY.value
                        val shrink = 1f - (drag / (size.height * 2f)).coerceIn(0f, .35f)
                        scaleX = scale.value * shrink; scaleY = scale.value * shrink
                        translationX = offset.x; translationY = offset.y + drag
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

/** Las barras no dejan pasar los toques a la foto: fallar un botón por poco ya no esconde los controles. */
private fun Modifier.keepTaps() = pointerInput(Unit) { detectTapGestures { } }

/** Botón de la barra inferior: responde en toda su columna (icono, texto y márgenes), no solo en el icono. */
@Composable
private fun androidx.compose.foundation.layout.RowScope.ViewerAction(
    icon: androidx.compose.ui.graphics.vector.ImageVector, label: String, onClick: () -> Unit,
) {
    val press = remember { MutableInteractionSource() }
    Column(
        Modifier.weight(1f).clickable(press, indication = null, role = androidx.compose.ui.semantics.Role.Button, onClick = onClick)
            .padding(top = 12.dp, bottom = 10.dp),
        horizontalAlignment = Alignment.CenterHorizontally,
    ) {
        Box(Modifier.size(48.dp).indication(press, ripple(bounded = false, radius = 24.dp)), contentAlignment = Alignment.Center) {
            Icon(icon, null, tint = Color.White)
        }
        Text(label, color = Color.White, style = MaterialTheme.typography.labelSmall, textAlign = TextAlign.Center, maxLines = 2)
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


/** Conmutador «Original / Reducida» del visor. */
@Composable
private fun VersionToggle(reduced: Boolean, onSelect: (Boolean) -> Unit) {
    var split by remember { mutableFloatStateOf(0f) } // dónde acaba «Original»
    val select by androidx.compose.runtime.rememberUpdatedState(onSelect)
    // La píldora se ve igual, pero también responde por encima y por debajo, en toda la altura de la barra
    Box(Modifier.height(48.dp).pointerInput(Unit) { detectTapGestures { select(it.x > split) } }, contentAlignment = Alignment.Center) {
        Row(
            Modifier.clip(androidx.compose.foundation.shape.CircleShape).background(Color.White.copy(alpha = .18f)).padding(2.dp),
        ) {
            listOf(false to R.string.version_original, true to R.string.version_reduced).forEach { (r, label) ->
                val sel = r == reduced
                Text(stringResource(label),
                    Modifier.then(if (r) Modifier else Modifier.onSizeChanged { split = it.width.toFloat() })
                        .clip(androidx.compose.foundation.shape.CircleShape)
                        .background(if (sel) Color.White else Color.Transparent)
                        .clickable { onSelect(r) }
                        .padding(horizontal = 10.dp, vertical = 5.dp),
                    color = if (sel) Color.Black else Color.White, style = MaterialTheme.typography.labelMedium)
            }
        }
    }
}

/** Reproductor de vídeo integrado (Media3/ExoPlayer, código abierto) con controles estándar. */
@androidx.annotation.OptIn(androidx.media3.common.util.UnstableApi::class)
@Composable
private fun VideoPlayer(uri: Uri, stream: com.extralife.app.net.ApiClient.Stream?, onControls: (Boolean) -> Unit) {
    val ctx = LocalContext.current
    val player = remember(uri) {
        androidx.media3.exoplayer.ExoPlayer.Builder(ctx).apply {
            if (stream != null) {
                // Original en el PC: HTTPS con huella fijada y el token del dispositivo
                val http = androidx.media3.datasource.okhttp.OkHttpDataSource.Factory(stream.client)
                    .setDefaultRequestProperties(mapOf("Authorization" to "Bearer ${stream.token}"))
                setMediaSourceFactory(androidx.media3.exoplayer.source.DefaultMediaSourceFactory(ctx).setDataSourceFactory(http))
            }
        }.build().apply {
            setMediaItem(androidx.media3.common.MediaItem.fromUri(uri))
            prepare()
            playWhenReady = true
        }
    }
    androidx.compose.runtime.DisposableEffect(player) { onDispose { player.release() } }
    androidx.compose.ui.viewinterop.AndroidView(
        factory = { c ->
            androidx.media3.ui.PlayerView(c).apply {
                this.player = player
                setShowNextButton(false); setShowPreviousButton(false)
                controllerShowTimeoutMs = 2500
                setControllerVisibilityListener(androidx.media3.ui.PlayerView.ControllerVisibilityListener { v -> onControls(v == android.view.View.VISIBLE) })
            }
        },
        // Deja sitio a la barra superior y a la de opciones: los controles del reproductor no se solapan con ellas
        modifier = Modifier.fillMaxSize().statusBarsPadding().padding(top = 56.dp).navigationBarsPadding().padding(bottom = 92.dp),
    )
}

private fun duration(ms: Long): String {
    val t = ms / 1000
    return if (t >= 3600) "%d:%02d:%02d".format(t / 3600, t / 60 % 60, t % 60) else "%d:%02d".format(t / 60, t % 60)
}
