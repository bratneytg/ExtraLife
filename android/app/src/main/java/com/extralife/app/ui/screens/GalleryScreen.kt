package com.extralife.app.ui.screens

import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.border
import androidx.compose.foundation.combinedClickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.grid.GridCells
import androidx.compose.foundation.lazy.grid.GridItemSpan
import androidx.compose.foundation.lazy.grid.LazyVerticalGrid
import androidx.compose.foundation.lazy.grid.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.outlined.ListAlt
import androidx.compose.material.icons.outlined.CleaningServices
import androidx.compose.material.icons.outlined.Close
import androidx.compose.material.icons.outlined.Refresh
import androidx.compose.material3.AssistChip
import androidx.compose.material3.Button
import androidx.compose.material3.Card
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FilterChip
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.TopAppBar
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.extralife.app.R
import com.extralife.app.data.db.ItemState
import com.extralife.app.domain.Selection
import com.extralife.app.ui.MainViewModel
import com.extralife.app.ui.MediaAccess
import java.time.Instant
import java.time.ZoneId
import java.time.format.DateTimeFormatter
import java.time.format.FormatStyle

@OptIn(ExperimentalMaterial3Api::class, ExperimentalFoundationApi::class)
@Composable
fun GalleryScreen(
    vm: MainViewModel,
    access: MediaAccess,
    onOpen: (Long) -> Unit,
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

    val verified = summary.firstOrNull { it.state == ItemState.VERIFIED }
    val monthFmt = remember { DateTimeFormatter.ofPattern("LLLL yyyy") }

    Column(Modifier.fillMaxSize()) {
        TopAppBar(
            title = { Text(if (selecting) stringResource(R.string.selected_n, selected.size) else stringResource(R.string.photos_title)) },
            navigationIcon = {
                if (selecting) IconButton(onClick = { selected = emptySet() }) { Icon(Icons.Outlined.Close, null) }
            },
            actions = {
                if (selecting) {
                    TextButton(onClick = {
                        if (pairing == null) onConnect() else vm.buildPreview(Selection.Manual(selected))
                        selected = emptySet()
                    }) {
                        Text(stringResource(R.string.archive_selected))
                    }
                } else {
                    IconButton(onClick = { vm.scanNowInApp() }) { Icon(Icons.Outlined.Refresh, stringResource(R.string.scan_now)) }
                    IconButton(onClick = onActivity) { Icon(Icons.AutoMirrored.Outlined.ListAlt, stringResource(R.string.activity)) }
                }
            },
        )
        if (access == MediaAccess.PARTIAL) {
            Card(Modifier.fillMaxWidth().padding(horizontal = 12.dp, vertical = 4.dp)) {
                Row(Modifier.padding(12.dp), verticalAlignment = Alignment.CenterVertically) {
                    Text(stringResource(R.string.partial_access), Modifier.weight(1f), style = MaterialTheme.typography.bodySmall)
                    TextButton(onClick = onRequestMore) { Text(stringResource(R.string.manage)) }
                }
            }
        }
        // Resumen discreto: solo cuando hay un PC conectado; si no, la galería es una galería normal.
        if (pairing != null) {
            Row(Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 8.dp), horizontalArrangement = Arrangement.spacedBy(20.dp)) {
                Stat(stringResource(R.string.stat_items), items.size.toString())
                Stat(stringResource(R.string.stat_freed), bytes(settings.freedBytesTotal))
                Stat(
                    stringResource(R.string.stat_pc), when {
                        ui.server != null -> stringResource(R.string.pc_online, vm.route() ?: "")
                        ui.serverError != null -> stringResource(R.string.pc_offline)
                        else -> "…"
                    }
                )
            }
        } else if (settings.pcPromptNever || settings.pcPromptLaterUntil > System.currentTimeMillis()) {
            // Acceso discreto para conectar más tarde
            TextButton(onClick = onConnect, modifier = Modifier.padding(horizontal = 8.dp)) {
                Text(stringResource(R.string.connect_chip))
            }
        }
        if (verified != null && verified.count > 0) {
            Card(Modifier.fillMaxWidth().padding(horizontal = 12.dp, vertical = 4.dp)) {
                Row(Modifier.padding(12.dp), verticalAlignment = Alignment.CenterVertically) {
                    Icon(Icons.Outlined.CleaningServices, null)
                    Text(stringResource(R.string.ready_to_free, verified.count, bytes(verified.bytes)),
                        Modifier.weight(1f).padding(horizontal = 12.dp), style = MaterialTheme.typography.bodyMedium)
                    Button(onClick = onFree) { Text(stringResource(R.string.free_space)) }
                }
            }
        }
        Row(Modifier.horizontalScroll(rememberScrollState()).padding(horizontal = 12.dp), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            FilterChip(selected = folder == null, onClick = { vm.folderFilter.value = null }, label = { Text(stringResource(R.string.all)) })
            folders.forEach { f ->
                FilterChip(selected = folder == f.relativePath, onClick = { vm.folderFilter.value = f.relativePath },
                    label = { Text("${f.relativePath.trimEnd('/').substringAfterLast('/').ifBlank { f.relativePath }} · ${f.count}") })
            }
        }
        if (items.isEmpty()) {
            Column(Modifier.fillMaxSize().padding(32.dp), horizontalAlignment = Alignment.CenterHorizontally) {
                Text(stringResource(R.string.gallery_empty), style = MaterialTheme.typography.bodyLarge)
                AssistChip(onClick = { vm.scanNowInApp() }, label = { Text(stringResource(R.string.scan_now)) }, modifier = Modifier.padding(top = 12.dp))
            }
            return
        }
        // Línea temporal agrupada por mes
        val grouped = remember(items) {
            items.groupBy { Instant.ofEpochMilli(it.dateTaken).atZone(ZoneId.systemDefault()).withDayOfMonth(1).toLocalDate() }
        }
        LazyVerticalGrid(GridCells.Adaptive(104.dp), Modifier.fillMaxSize(), horizontalArrangement = Arrangement.spacedBy(2.dp),
            verticalArrangement = Arrangement.spacedBy(2.dp)) {
            grouped.forEach { (month, list) ->
                item(span = { GridItemSpan(maxLineSpan) }, key = "h$month") {
                    Text(month.format(monthFmt).replaceFirstChar { it.titlecase() }, style = MaterialTheme.typography.titleMedium,
                        modifier = Modifier.padding(start = 12.dp, top = 16.dp, bottom = 6.dp))
                }
                items(list, key = { it.id }) { item ->
                    val isSel = item.id in selected
                    Thumb(
                        item,
                        Modifier.aspectRatio(1f)
                            .then(if (isSel) Modifier.border(3.dp, MaterialTheme.colorScheme.primary) else Modifier)
                            .combinedClickable(
                                onClick = {
                                    if (selecting) selected = if (isSel) selected - item.id else selected + item.id
                                    else onOpen(item.id)
                                },
                                onLongClick = { selected = selected + item.id },
                            )
                    )
                }
            }
        }
    }
    ui.preview?.let { PreviewDialog(vm, it, onFree) }
}

@Suppress("unused")
private val dateFmt = DateTimeFormatter.ofLocalizedDate(FormatStyle.MEDIUM)
