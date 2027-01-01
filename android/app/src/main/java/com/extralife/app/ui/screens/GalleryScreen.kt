package com.extralife.app.ui.screens

import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.core.animateDpAsState
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.expandVertically
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.scaleIn
import androidx.compose.animation.scaleOut
import androidx.compose.animation.shrinkVertically
import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.background
import androidx.compose.foundation.combinedClickable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.grid.GridCells
import androidx.compose.foundation.lazy.grid.GridItemSpan
import androidx.compose.foundation.lazy.grid.LazyVerticalGrid
import androidx.compose.foundation.lazy.grid.items
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.outlined.ListAlt
import androidx.compose.material.icons.filled.CheckCircle
import androidx.compose.material.icons.outlined.AutoAwesome
import androidx.compose.material.icons.outlined.CleaningServices
import androidx.compose.material.icons.outlined.Close
import androidx.compose.material.icons.outlined.Delete
import androidx.compose.material.icons.outlined.Inventory2
import androidx.compose.material.icons.outlined.People
import androidx.compose.material.icons.outlined.Refresh
import androidx.compose.material.icons.outlined.Search
import androidx.compose.material.icons.outlined.Share
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FilterChip
import androidx.compose.material3.FilterChipDefaults
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.LargeTopAppBar
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.TopAppBarDefaults
import androidx.compose.material3.rememberTopAppBarState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.input.nestedscroll.nestedScroll
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.extralife.app.R
import com.extralife.app.data.db.ItemState
import com.extralife.app.data.db.MediaItem
import com.extralife.app.domain.Selection
import com.extralife.app.ui.MainViewModel
import com.extralife.app.ui.MediaAccess
import com.extralife.app.ui.components.AuroraBackground
import com.extralife.app.ui.components.GlowCard
import com.extralife.app.ui.components.GradientButton
import com.extralife.app.ui.components.LocalBottomInset
import com.extralife.app.ui.components.pressScale
import com.extralife.app.ui.components.sharedPhoto
import com.extralife.app.ui.theme.Brand
import com.extralife.app.ui.theme.Motion
import kotlinx.coroutines.launch
import java.time.Instant
import java.time.LocalDate
import java.time.ZoneId
import java.time.format.DateTimeFormatter

@OptIn(ExperimentalMaterial3Api::class, ExperimentalFoundationApi::class)
@Composable
fun GalleryScreen(
    vm: MainViewModel,
    access: MediaAccess,
    onOpen: (Long) -> Unit,
    onSearch: () -> Unit,
    onPeople: () -> Unit,
    onActivity: () -> Unit,
    onFree: () -> Unit,
    onConnect: () -> Unit,
    onRequestMore: () -> Unit,
) {
    val pairing by vm.pairing.collectAsStateWithLifecycle()
    val items by vm.items.collectAsStateWithLifecycle()
    val folders by vm.folders.collectAsStateWithLifecycle()
    val summary by vm.summary.collectAsStateWithLifecycle()
    val settings by vm.settings.collectAsStateWithLifecycle()
    val folder by vm.folderFilter.collectAsStateWithLifecycle()
    val ui by vm.ui.collectAsStateWithLifecycle()
    var selected by remember { mutableStateOf(setOf<Long>()) }
    val selecting = selected.isNotEmpty()
    androidx.activity.compose.BackHandler(enabled = selecting) { selected = emptySet() }
    val ctx = LocalContext.current
    val scope = androidx.compose.runtime.rememberCoroutineScope()
    val askDelete = rememberDeleteAction(vm, onRemoved = { selected = emptySet() })
    val verified = summary.firstOrNull { it.state == ItemState.VERIFIED }
    val bottom = LocalBottomInset.current
    val scroll = TopAppBarDefaults.exitUntilCollapsedScrollBehavior(rememberTopAppBarState())
    // Con la barra plegada el título comparte línea con los botones: solo cabe el número
    val compactTitle by remember { androidx.compose.runtime.derivedStateOf { scroll.state.collapsedFraction > .5f } }
    val monthFmt = remember { DateTimeFormatter.ofPattern("LLLL yyyy") }
    val look = com.extralife.app.ui.theme.LocalLook.current
    val camera = folders.firstOrNull { MainViewModel.isCamera(it.relativePath) }
    val otherFolders = remember(folders) { folders.filterNot { MainViewModel.isCamera(it.relativePath) } }
    // Si el móvil no tiene carpeta de cámara, empezar en «Todas»
    androidx.compose.runtime.LaunchedEffect(folders.isNotEmpty(), camera) {
        if (folders.isNotEmpty() && camera == null && folder == MainViewModel.CAMERA) vm.folderFilter.value = null
    }
    val grouped = remember(items) {
        items.groupBy { Instant.ofEpochMilli(it.dateTaken).atZone(ZoneId.systemDefault()).toLocalDate().withDayOfMonth(1) }
    }
    // Índice de cada cabecera de mes en la cuadrícula (0 = carpetas, 1 = tarjetas) para el deslizador por fechas
    val sections = remember(grouped) {
        var i = 2
        grouped.map { (month, list) -> com.extralife.app.ui.components.TimelineSection(i, month).also { i += 1 + list.size } }
    }
    val totalGridItems = 2 + (if (items.isEmpty()) 1 else 0) + grouped.values.sumOf { 1 + it.size }
    val gridState = androidx.compose.foundation.lazy.grid.rememberLazyGridState()

    Box(Modifier.fillMaxSize().background(MaterialTheme.colorScheme.background)) {
        AuroraBackground(Modifier.fillMaxWidth().height(320.dp), intensity = .55f)
        Column(Modifier.fillMaxSize().nestedScroll(scroll.nestedScrollConnection)) {
            LargeTopAppBar(
                title = {
                    Text(
                        if (selecting && compactTitle) "${selected.size}"
                        else if (selecting) stringResource(R.string.selected_n, selected.size) else stringResource(R.string.photos_title),
                        style = MaterialTheme.typography.headlineLarge,
                    )
                },
                navigationIcon = {
                    AnimatedVisibility(selecting, enter = scaleIn(Motion.bouncy()) + fadeIn(), exit = scaleOut() + fadeOut()) {
                        IconButton(onClick = { selected = emptySet() }) { Icon(Icons.Outlined.Close, null) }
                    }
                },
                actions = {
                    if (selecting) {
                        IconButton(onClick = { val ids = selected; scope.launch { shareSelection(ctx, vm, ids) } }) {
                            Icon(Icons.Outlined.Share, stringResource(R.string.share))
                        }
                        IconButton(onClick = { askDelete(selected) }) { Icon(Icons.Outlined.Delete, stringResource(R.string.delete)) }
                        TextButton(onClick = {
                            if (pairing == null) onConnect() else vm.buildPreview(Selection.Manual(selected))
                            selected = emptySet()
                        }) {
                            Icon(Icons.Outlined.Inventory2, null, Modifier.size(18.dp)); Spacer(Modifier.width(6.dp))
                            Text(stringResource(R.string.archive_selected))
                        }
                    } else {
                        IconButton(onClick = onPeople) { Icon(Icons.Outlined.People, stringResource(R.string.people)) }
                        IconButton(onClick = onSearch) { Icon(Icons.Outlined.Search, stringResource(R.string.search)) }
                        IconButton(onClick = { vm.scanNowInApp(userRequested = true) }) { Icon(Icons.Outlined.Refresh, stringResource(R.string.scan_now)) }
                        IconButton(onClick = onActivity) { Icon(Icons.AutoMirrored.Outlined.ListAlt, stringResource(R.string.activity)) }
                    }
                },
                colors = TopAppBarDefaults.largeTopAppBarColors(
                    containerColor = Color.Transparent,
                    scrolledContainerColor = MaterialTheme.colorScheme.surfaceContainer.copy(alpha = .97f),
                ),
                scrollBehavior = scroll,
            )

            Box(Modifier.fillMaxSize()) {
            LazyVerticalGrid(
                GridCells.Adaptive(108.dp),
                Modifier.fillMaxSize(),
                state = gridState,
                contentPadding = PaddingValues(start = if (look.gridSpacing > 2.dp) 6.dp else 0.dp,
                    end = if (look.gridSpacing > 2.dp) 6.dp else 0.dp, bottom = bottom),
                horizontalArrangement = Arrangement.spacedBy(look.gridSpacing),
                verticalArrangement = Arrangement.spacedBy(look.gridSpacing),
            ) {
                // Cabecera: filtros por carpeta y tarjetas contextuales
                item(span = { GridItemSpan(maxLineSpan) }, key = "chips", contentType = "chips") {
                    LazyRow(horizontalArrangement = Arrangement.spacedBy(8.dp), contentPadding = PaddingValues(horizontal = 8.dp)) {
                        // Orden: Cámara → Todas → resto de álbumes
                        camera?.let { c ->
                            item(key = "camera") {
                                FolderChip("${stringResource(R.string.folder_camera)} · ${c.count}", folder == c.relativePath) { vm.folderFilter.value = c.relativePath }
                            }
                        }
                        item(key = "all") { FolderChip(stringResource(R.string.all), folder == null) { vm.folderFilter.value = null } }
                        items(otherFolders, key = { it.relativePath }) { f ->
                            FolderChip("${f.relativePath.trimEnd('/').substringAfterLast('/').ifBlank { f.relativePath }} · ${f.count}",
                                folder == f.relativePath) { vm.folderFilter.value = f.relativePath }
                        }
                    }
                }
                item(span = { GridItemSpan(maxLineSpan) }, key = "cards", contentType = "cards") {
                    Column(Modifier.padding(horizontal = 4.dp, vertical = 6.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
                        AnimatedVisibility(access == MediaAccess.PARTIAL, enter = expandVertically() + fadeIn(), exit = shrinkVertically() + fadeOut()) {
                            GlowCard(Modifier.fillMaxWidth()) {
                                Row(verticalAlignment = Alignment.CenterVertically) {
                                    Text(stringResource(R.string.partial_access), Modifier.weight(1f), style = MaterialTheme.typography.bodySmall)
                                    TextButton(onClick = onRequestMore) { Text(stringResource(R.string.manage)) }
                                }
                            }
                        }
                        AnimatedVisibility((verified?.count ?: 0) > 0, enter = expandVertically(Motion.bouncy()) + fadeIn(), exit = shrinkVertically() + fadeOut()) {
                            GlowCard(Modifier.fillMaxWidth()) {
                                Row(verticalAlignment = Alignment.CenterVertically) {
                                    Box(Modifier.size(42.dp).clip(CircleShape).background(look.accent), contentAlignment = Alignment.Center) {
                                        Icon(Icons.Outlined.CleaningServices, null, tint = look.onAccent)
                                    }
                                    Column(Modifier.weight(1f).padding(horizontal = 12.dp)) {
                                        Text(stringResource(R.string.free_space), style = MaterialTheme.typography.titleMedium)
                                        Text(androidx.compose.ui.res.pluralStringResource(R.plurals.ready_to_free, verified?.count ?: 0, verified?.count ?: 0, bytes(verified?.bytes ?: 0)),
                                            style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                                    }
                                    GradientButton(stringResource(R.string.free_short), onFree)
                                }
                            }
                        }
                        if (pairing == null && (settings.pcPromptNever || settings.pcPromptLaterUntil > System.currentTimeMillis())) {
                            TextButton(onClick = onConnect) {
                                Icon(Icons.Outlined.AutoAwesome, null, Modifier.size(18.dp)); Spacer(Modifier.width(8.dp))
                                Text(stringResource(R.string.connect_chip))
                            }
                        } else if (pairing != null) {
                            // Una línea discreta, como el pie de la fototeca de iOS
                            val pcText = when {
                                ui.server != null -> stringResource(R.string.pc_online, vm.route() ?: "")
                                ui.serverError != null -> stringResource(R.string.pc_offline)
                                else -> "…"
                            }
                            Text("${stringResource(R.string.stat_pc)}: $pcText · ${bytes(settings.freedBytesTotal)} ${stringResource(R.string.stat_freed)}",
                                Modifier.padding(horizontal = 12.dp), style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant)
                        }
                    }
                }
                if (items.isEmpty()) {
                    item(span = { GridItemSpan(maxLineSpan) }, key = "empty") {
                        Text(stringResource(R.string.gallery_empty), Modifier.padding(32.dp), style = MaterialTheme.typography.bodyLarge,
                            color = MaterialTheme.colorScheme.onSurfaceVariant)
                    }
                }
                // Línea temporal agrupada por mes
                grouped.forEach { (month, list) ->
                    item(span = { GridItemSpan(maxLineSpan) }, key = "h$month", contentType = "header") {
                        MonthHeader(month, list.size, monthFmt, Modifier.animateItem())
                    }
                    items(list, key = { it.id }, contentType = { "photo" }) { item ->
                        PhotoCell(
                            item = item,
                            selected = item.id in selected,
                            selecting = selecting,
                            modifier = Modifier.animateItem(),
                            onClick = {
                                if (selecting) selected = if (item.id in selected) selected - item.id else selected + item.id
                                else onOpen(item.id)
                            },
                            onLongClick = { selected = selected + item.id },
                        )
                    }
                }
            }
            com.extralife.app.ui.components.DateScrubber(gridState, sections, totalGridItems,
                Modifier.align(Alignment.TopEnd).padding(bottom = bottom))
            }
        }
    }
    ui.preview?.let { PreviewDialog(vm, it, onFree) }
}

@Composable
private fun FolderChip(label: String, selected: Boolean, onClick: () -> Unit) {
    FilterChip(
        selected = selected, onClick = onClick, label = { Text(label) },
        shape = CircleShape,
        colors = FilterChipDefaults.filterChipColors(
            containerColor = MaterialTheme.colorScheme.surfaceContainerHigh.copy(alpha = .85f),
            selectedContainerColor = MaterialTheme.colorScheme.primaryContainer,
        ),
        border = null,
    )
}

@Composable
private fun MonthHeader(month: LocalDate, count: Int, fmt: DateTimeFormatter, modifier: Modifier = Modifier) {
    Row(modifier.fillMaxWidth().padding(start = 8.dp, end = 8.dp, top = 22.dp, bottom = 8.dp), verticalAlignment = Alignment.Bottom) {
        Text(month.format(fmt).replaceFirstChar { it.titlecase() }, style = MaterialTheme.typography.titleLarge, modifier = Modifier.weight(1f))
        Text("$count", style = MaterialTheme.typography.labelLarge, color = MaterialTheme.colorScheme.onSurfaceVariant)
    }
}

/** Celda de foto: escala al pulsar, se contrae con un muelle al seleccionar y vuela al visor (elemento compartido). */
@OptIn(ExperimentalFoundationApi::class)
@Composable
private fun PhotoCell(
    item: MediaItem,
    selected: Boolean,
    selecting: Boolean,
    modifier: Modifier,
    onClick: () -> Unit,
    onLongClick: () -> Unit,
) {
    val interaction = remember { MutableInteractionSource() }
    val scale by animateFloatAsState(if (selected) .86f else 1f, Motion.bouncy(), label = "sel")
    val look = com.extralife.app.ui.theme.LocalLook.current
    val corner by animateDpAsState(if (selected) 18.dp else look.cellCorner, Motion.bouncy(), label = "corner")
    Box(
        modifier
            .aspectRatio(1f)
            .pressScale(interaction, .95f)
            .then(if (look.cellFrame > 0.dp) Modifier.background(look.cellFrameColor).padding(look.cellFrame) else Modifier)
            .combinedClickable(interaction, indication = null, onClick = onClick, onLongClick = onLongClick)
    ) {
        Thumb(
            item,
            Modifier
                .fillMaxSize()
                .graphicsLayer { scaleX = scale; scaleY = scale }
                .sharedPhoto(item.id)
                .clip(RoundedCornerShape(corner.coerceAtLeast(0.dp))),
        )
        AnimatedVisibility(selecting, Modifier.align(Alignment.TopStart).padding(8.dp),
            enter = scaleIn(Motion.bouncy()) + fadeIn(), exit = scaleOut() + fadeOut()) {
            Box(
                Modifier.size(24.dp).clip(CircleShape)
                    .background(if (selected) Color.White else Color.Black.copy(alpha = .25f)),
                contentAlignment = Alignment.Center,
            ) {
                if (selected) Icon(Icons.Filled.CheckCircle, null, tint = MaterialTheme.colorScheme.primary, modifier = Modifier.size(24.dp))
            }
        }
    }
}
