package com.extralife.app.ui.screens

import android.app.Activity
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.IntentSenderRequest
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.grid.GridCells
import androidx.compose.foundation.lazy.grid.LazyVerticalGrid
import androidx.compose.foundation.lazy.grid.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.Card
import androidx.compose.material3.DatePickerDialog
import androidx.compose.material3.DateRangePicker
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.SegmentedButton
import androidx.compose.material3.SegmentedButtonDefaults
import androidx.compose.material3.SingleChoiceSegmentedButtonRow
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.TopAppBar
import androidx.compose.material3.rememberDateRangePickerState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.extralife.app.R
import com.extralife.app.data.db.ItemState
import com.extralife.app.data.db.MediaItem
import com.extralife.app.data.settings.AgeUnit
import com.extralife.app.domain.Selection
import com.extralife.app.ui.ArchivePreview
import com.extralife.app.ui.MainViewModel
import kotlinx.coroutines.launch
import java.text.DateFormat
import java.util.Date

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun ArchiveScreen(vm: MainViewModel, onFree: () -> Unit, onConnect: () -> Unit, onGrantLocation: () -> Unit) {
    val ctx = androidx.compose.ui.platform.LocalContext.current
    val pairing by vm.pairing.collectAsStateWithLifecycle()
    var hasLocation by remember { mutableStateOf(com.extralife.app.ui.Permissions.hasLocation(ctx)) }
    var unrestricted by remember { mutableStateOf(vm.backgroundUnrestricted()) }
    androidx.lifecycle.compose.LifecycleResumeEffect(Unit) {
        hasLocation = com.extralife.app.ui.Permissions.hasLocation(ctx)
        unrestricted = vm.backgroundUnrestricted()
        onPauseOrDispose { }
    }
    if (pairing == null) {
        Column(Modifier.fillMaxSize().padding(24.dp), verticalArrangement = Arrangement.spacedBy(16.dp, androidx.compose.ui.Alignment.CenterVertically),
            horizontalAlignment = androidx.compose.ui.Alignment.CenterHorizontally) {
            com.extralife.app.ui.components.ChestHero(120.dp)
            Text(stringResource(R.string.connect_title), style = MaterialTheme.typography.headlineSmall)
            Text(stringResource(R.string.archive_need_pc), color = MaterialTheme.colorScheme.onSurfaceVariant,
                textAlign = androidx.compose.ui.text.style.TextAlign.Center)
            com.extralife.app.ui.components.GradientButton(stringResource(R.string.connect_now), onConnect)
        }
        return
    }
    val s by vm.settings.collectAsStateWithLifecycle()
    val ui by vm.ui.collectAsStateWithLifecycle()
    val summary by vm.summary.collectAsStateWithLifecycle()
    var mode by remember { mutableStateOf(0) }
    var showRange by remember { mutableStateOf(false) }
    var from by remember { mutableStateOf<Long?>(null) }
    var to by remember { mutableStateOf<Long?>(null) }
    val unitLabel = when (s.ageUnit) {
        AgeUnit.DAYS -> stringResource(R.string.unit_days)
        AgeUnit.WEEKS -> stringResource(R.string.unit_weeks)
        AgeUnit.MONTHS -> stringResource(R.string.unit_months)
    }

    Column(Modifier.fillMaxSize().verticalScroll(rememberScrollState())) {
        TopAppBar(title = { Text(stringResource(R.string.tab_archive), style = MaterialTheme.typography.headlineMedium) },
            colors = androidx.compose.material3.TopAppBarDefaults.topAppBarColors(containerColor = androidx.compose.ui.graphics.Color.Transparent))
        // Héroe: espacio liberado con contador animado
        val freedAnim by androidx.compose.animation.core.animateFloatAsState(
            s.freedBytesTotal.toFloat(), androidx.compose.animation.core.tween(1200, easing = com.extralife.app.ui.theme.Motion.EmphasizedDecelerate),
            label = "freed")
        com.extralife.app.ui.components.GlowCard(Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 8.dp)) {
            Row(verticalAlignment = androidx.compose.ui.Alignment.CenterVertically) {
                Column(Modifier.weight(1f)) {
                    Text(stringResource(R.string.stat_freed), style = MaterialTheme.typography.labelLarge,
                        color = MaterialTheme.colorScheme.onSurfaceVariant)
                    Text(bytes(freedAnim.toLong()),
                        style = com.extralife.app.ui.theme.LocalLook.current.highlightBrush?.let { MaterialTheme.typography.displaySmall.copy(brush = it) } ?: MaterialTheme.typography.displaySmall)
                    Text(stringResource(R.string.archive_intro), style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant)
                }
                com.extralife.app.ui.components.ChestHero(64.dp, framed = false)
            }
        }
        if (!hasLocation) {
            Card(Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 6.dp)) {
                Column(Modifier.padding(14.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    Text(stringResource(R.string.location_why), style = MaterialTheme.typography.bodySmall)
                    Button(onClick = onGrantLocation) { Text(stringResource(R.string.grant_location)) }
                }
            }
        }
        if (!unrestricted) {
            Card(Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 6.dp)) {
                Column(Modifier.padding(14.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    Text(stringResource(R.string.background_why), style = MaterialTheme.typography.bodySmall)
                    OutlinedButton(onClick = {
                        runCatching { ctx.startActivity(com.extralife.app.sync.Transfers.batteryExemptionIntent(ctx)) }
                    }) { Text(stringResource(R.string.background_allow)) }
                }
            }
        }

        SectionTitle(stringResource(R.string.what_to_archive))
        SingleChoiceSegmentedButtonRow(Modifier.fillMaxWidth().padding(horizontal = 16.dp)) {
            listOf(R.string.mode_gallery, R.string.mode_range, R.string.mode_manual).forEachIndexed { i, label ->
                SegmentedButton(selected = mode == i, onClick = { mode = i },
                    shape = SegmentedButtonDefaults.itemShape(i, 3)) { Text(stringResource(label)) }
            }
        }
        Card(Modifier.fillMaxWidth().padding(16.dp)) {
            Column(Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                when (mode) {
                    0 -> Text(stringResource(R.string.mode_gallery_desc, s.ageValue, unitLabel))
                    1 -> {
                        Text(stringResource(R.string.mode_range_desc, s.ageValue, unitLabel))
                        OutlinedButton(onClick = { showRange = true }) {
                            Text(if (from != null && to != null) "${fmt(from!!)} – ${fmt(to!!)}" else stringResource(R.string.choose_dates))
                        }
                    }
                    else -> Text(stringResource(R.string.mode_manual_desc))
                }
                Text(stringResource(R.string.exclusions_summary,
                    if (s.excludeFavorites) stringResource(R.string.yes) else stringResource(R.string.no),
                    s.excludedFolders.joinToString().ifBlank { "—" },
                    if (s.includeVideos) stringResource(R.string.yes) else stringResource(R.string.no)),
                    style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                if (mode != 2) {
                    Button(
                        onClick = {
                            vm.buildPreview(if (mode == 0) Selection.WholeGallery else Selection.DateRange(from ?: 0, (to ?: 0) + 86_399_999))
                        },
                        enabled = ui.busy == null && (mode == 0 || (from != null && to != null)),
                    ) { Text(stringResource(R.string.preview)) }
                }
            }
        }

        SectionTitle(stringResource(R.string.status))
        val pending = summary.filter { it.state == ItemState.QUEUED || it.state == ItemState.UPLOADING || it.state == ItemState.RESTORING }
        val failed = summary.firstOrNull { it.state == ItemState.FAILED }
        val verified = summary.firstOrNull { it.state == ItemState.VERIFIED }
        val freed = summary.firstOrNull { it.state == ItemState.FREED }
        Column(Modifier.padding(horizontal = 16.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
            Text(stringResource(R.string.status_pending, pending.sumOf { it.count }, bytes(pending.sumOf { it.bytes })))
            Text(stringResource(R.string.status_verified, verified?.count ?: 0, bytes(verified?.bytes ?: 0)))
            Text(stringResource(R.string.status_freed, freed?.count ?: 0, bytes(s.freedBytesTotal)))
            if (failed != null) Text(stringResource(R.string.status_failed, failed.count), color = MaterialTheme.colorScheme.error)
            ui.server?.let {
                Text(stringResource(R.string.pc_space, bytes(it.freeBytes), bytes(it.totalBytes)),
                    style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
            }
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                if ((verified?.count ?: 0) > 0) Button(onClick = onFree) { Text(stringResource(R.string.free_space)) }
                if (pending.isNotEmpty()) OutlinedButton(onClick = { vm.cancelPending() }) { Text(stringResource(R.string.cancel_queue)) }
            }
        }
        androidx.compose.foundation.layout.Spacer(Modifier.height(com.extralife.app.ui.components.LocalBottomInset.current))
    }

    if (showRange) {
        val state = rememberDateRangePickerState(initialSelectedStartDateMillis = from, initialSelectedEndDateMillis = to)
        DatePickerDialog(
            onDismissRequest = { showRange = false },
            confirmButton = {
                TextButton(onClick = {
                    from = state.selectedStartDateMillis; to = state.selectedEndDateMillis ?: state.selectedStartDateMillis
                    showRange = false
                }) { Text(stringResource(R.string.ok)) }
            },
            dismissButton = { TextButton(onClick = { showRange = false }) { Text(stringResource(R.string.cancel)) } },
        ) { DateRangePicker(state, Modifier.weight(1f)) }
    }
    ui.preview?.let { PreviewDialog(vm, it, onFree) }
}

private fun fmt(ms: Long) = DateFormat.getDateInstance(DateFormat.MEDIUM).format(Date(ms))

/** «Se archivarán N fotos, se liberarán X MB» + comprobación de espacio en el PC. */
@Composable
fun PreviewDialog(vm: MainViewModel, p: ArchivePreview, @Suppress("UNUSED_PARAMETER") onFree: () -> Unit) {
    AlertDialog(
        onDismissRequest = { vm.dismissPreview() },
        title = { Text(stringResource(R.string.preview_title)) },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                if (p.items.isEmpty()) {
                    Text(stringResource(R.string.preview_none))
                } else {
                    Text(stringResource(R.string.preview_summary, p.items.size, bytes(p.bytes)), fontWeight = FontWeight.SemiBold)
                    p.server?.let {
                        if (it.alreadyStored.isNotEmpty()) Text(stringResource(R.string.preview_already, it.alreadyStored.size))
                        Text(stringResource(R.string.preview_space, bytes(it.bytesToUpload), bytes(it.freeBytes), bytes(it.marginBytes)),
                            style = MaterialTheme.typography.bodySmall)
                    }
                    Text(stringResource(R.string.preview_safe), style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant)
                }
                p.error?.let { Text(it, color = MaterialTheme.colorScheme.error) }
            }
        },
        confirmButton = {
            Button(onClick = { vm.confirmArchive() }, enabled = p.allowed) { Text(stringResource(R.string.archive_now)) }
        },
        dismissButton = { TextButton(onClick = { vm.dismissPreview() }) { Text(stringResource(R.string.cancel)) } },
    )
}

/** Liberar espacio: solo elementos verificados por el PC, con la confirmación del sistema. */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun FreeSpaceScreen(vm: MainViewModel, onBack: () -> Unit) {
    val scope = rememberCoroutineScope()
    val s by vm.settings.collectAsStateWithLifecycle()
    var items by remember { mutableStateOf<List<MediaItem>?>(null) }
    var pending by remember { mutableStateOf<List<MediaItem>>(emptyList()) }
    LaunchedEffect(Unit) { items = vm.freeableItems() }
    val launcher = rememberLauncherForActivityResult(ActivityResultContracts.StartIntentSenderForResult()) { r ->
        if (r.resultCode == Activity.RESULT_OK) {
            vm.onDeleteConfirmed(pending)
            onBack()
        }
    }
    Column(Modifier.fillMaxSize()) {
        TopAppBar(
            title = { Text(stringResource(R.string.free_space)) },
            navigationIcon = { IconButton(onClick = onBack) { Icon(Icons.AutoMirrored.Filled.ArrowBack, null) } },
        )
        val list = items
        if (list == null) return
        if (list.isEmpty()) {
            Text(stringResource(R.string.free_none), Modifier.padding(16.dp)); return
        }
        Column(Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
            Text(stringResource(R.string.free_summary, list.size, bytes(list.sumOf { it.size })), style = MaterialTheme.typography.titleMedium)
            Text(stringResource(if (s.deleteMode.name == "TRASH") R.string.free_trash_desc else R.string.free_delete_desc),
                style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
            Button(onClick = {
                scope.launch {
                    pending = list
                    launcher.launch(IntentSenderRequest.Builder(vm.buildDeleteRequest(list).intentSender).build())
                }
            }) { Text(stringResource(R.string.free_confirm)) }
        }
        LazyVerticalGrid(GridCells.Adaptive(88.dp), Modifier.fillMaxSize()) {
            items(list, key = { it.id }) { Thumb(it, Modifier.aspectRatio(1f).padding(1.dp)) }
        }
    }
}
