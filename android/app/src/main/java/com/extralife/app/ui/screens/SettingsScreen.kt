package com.extralife.app.ui.screens

import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.expandVertically
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.shrinkVertically
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.AutoMode
import androidx.compose.material.icons.outlined.Cable
import androidx.compose.material.icons.outlined.CellTower
import androidx.compose.material.icons.outlined.Computer
import androidx.compose.material.icons.outlined.DeleteOutline
import androidx.compose.material.icons.outlined.ExpandMore
import androidx.compose.material.icons.outlined.FilterAlt
import androidx.compose.material.icons.outlined.Info
import androidx.compose.material.icons.outlined.Palette
import androidx.compose.material.icons.outlined.PhotoSizeSelectLarge
import androidx.compose.material.icons.outlined.Speed
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.DatePickerDialog
import androidx.compose.material3.DateRangePicker
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FilterChip
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.InputChip
import androidx.compose.material3.LargeTopAppBar
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Slider
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.rememberDateRangePickerState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.rotate
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.extralife.app.R
import com.extralife.app.data.settings.AgeUnit
import com.extralife.app.data.settings.AutoScope
import com.extralife.app.data.settings.ConnectionMode
import com.extralife.app.data.settings.DeleteMode
import com.extralife.app.data.settings.ScanFrequency
import com.extralife.app.ui.MainViewModel
import com.extralife.app.ui.theme.LocalLook
import java.text.DateFormat
import java.util.Date

/**
 * Ajustes agrupados en apartados desplegables (uno abierto a la vez): cada cabecera resume su estado
 * actual, así se ve todo de un vistazo sin desplazarse por una lista larga.
 */
@OptIn(ExperimentalMaterial3Api::class, ExperimentalLayoutApi::class)
@Composable
fun SettingsScreen(vm: MainViewModel, onPair: () -> Unit, onActivity: () -> Unit, onPermissions: () -> Unit) {
    val s by vm.settings.collectAsStateWithLifecycle()
    val ui by vm.ui.collectAsStateWithLifecycle()
    val pairing by vm.pairing.collectAsStateWithLifecycle()
    val folders by vm.folders.collectAsStateWithLifecycle()
    val ctx = LocalContext.current
    var open by rememberSaveable { mutableStateOf<String?>(null) }
    var addFolder by remember { mutableStateOf(false) }
    var confirmUnpair by remember { mutableStateOf(false) }
    var showRange by remember { mutableStateOf(false) }
    fun toggle(key: String) { open = if (open == key) null else key }

    Column(Modifier.fillMaxSize()) {
        LargeTopAppBar(title = { Text(stringResource(R.string.tab_settings)) })
        Column(Modifier.fillMaxSize().verticalScroll(rememberScrollState())) {

            // ---- PC vinculado (siempre visible) ----
            Column(Modifier.padding(horizontal = 16.dp).fillMaxWidth().clip(RoundedCornerShape(14.dp))
                .background(MaterialTheme.colorScheme.surfaceContainerLow).padding(16.dp),
                verticalArrangement = Arrangement.spacedBy(6.dp)) {
                if (pairing == null) {
                    Text(stringResource(R.string.not_paired), style = MaterialTheme.typography.titleMedium)
                    Button(onClick = onPair) { Text(stringResource(R.string.pair_scan)) }
                } else {
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        GroupIcon(Icons.Outlined.Computer)
                        Spacer(Modifier.width(12.dp))
                        Column(Modifier.weight(1f)) {
                            Text(pairing!!.serverName, style = MaterialTheme.typography.titleMedium)
                            Text(
                                ui.server?.let { stringResource(R.string.pc_connected_detail, routeName(vm.route()), bytes(it.freeBytes)) }
                                    ?: (ui.serverError ?: "…"),
                                style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant,
                            )
                        }
                    }
                    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        OutlinedButton(onClick = { vm.testConnection() }) { Text(stringResource(R.string.test_connection)) }
                        TextButton(onClick = { confirmUnpair = true }) { Text(stringResource(R.string.unpair)) }
                    }
                }
            }

            // ---- Conexión ----
            SettingsGroup("conn", open, ::toggle, Icons.Outlined.Cable, stringResource(R.string.set_connection),
                stringResource(connName(s.connectionMode))) {
                FlowRow(Modifier.padding(horizontal = 16.dp), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    ConnectionMode.entries.forEach { m ->
                        FilterChip(s.connectionMode == m, { vm.updateSettings { it.copy(connectionMode = m) }; vm.testConnection() },
                            label = { Text(stringResource(connName(m))) })
                    }
                }
                Hint(stringResource(connDesc(s.connectionMode)))
                if (s.connectionMode == ConnectionMode.AUTO || s.connectionMode == ConnectionMode.FUNNEL) {
                    var url by remember(s.customUrl) { mutableStateOf(s.customUrl) }
                    OutlinedTextField(url, { url = it }, label = { Text(stringResource(R.string.conn_custom)) },
                        placeholder = { Text("https://mi-pc.mi-tailnet.ts.net") }, singleLine = true,
                        modifier = Modifier.fillMaxWidth().padding(horizontal = 16.dp))
                    Row(Modifier.padding(16.dp), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        Button(onClick = { vm.updateSettings { it.copy(customUrl = url.trim()) } }) { Text(stringResource(R.string.save)) }
                    }
                }
                pairing?.let { p ->
                    Hint(stringResource(R.string.conn_routes) + "\n" +
                        (p.endpoints.map { "${routeName(it.type)}: ${it.url}" } + "${routeName("usb")}: https://127.0.0.1").joinToString("\n"))
                }
            }

            // ---- Datos móviles ----
            SettingsGroup("data", open, ::toggle, Icons.Outlined.CellTower, stringResource(R.string.set_mobile),
                stringResource(when {
                    s.connectionMode == ConnectionMode.USB -> R.string.set_mobile_sum_usb
                    s.allowMobileData && !s.wifiOnly -> R.string.set_mobile_sum_all
                    s.allowMobileData -> R.string.set_mobile_sum_manual
                    else -> R.string.set_mobile_sum_none
                })) {
                SwitchRow(stringResource(R.string.set_mobile_manual), stringResource(R.string.set_mobile_manual_desc), s.allowMobileData) { v ->
                    vm.updateSettings { it.copy(allowMobileData = v) }
                }
                SwitchRow(stringResource(R.string.set_mobile_auto), stringResource(R.string.set_mobile_auto_desc), !s.wifiOnly) { v ->
                    vm.updateSettings { it.copy(wifiOnly = !v) }
                }
                if (s.connectionMode == ConnectionMode.USB) Hint(stringResource(R.string.set_mobile_usb_note))
            }

            // ---- Apariencia ----
            SettingsGroup("look", open, ::toggle, Icons.Outlined.Palette, stringResource(R.string.set_appearance),
                stringResource(lookNameRes(s.look))) {
                AppearanceSection(vm, s, showTitle = false)
                SwitchRow(stringResource(R.string.set_ultra_hdr), stringResource(R.string.set_ultra_hdr_desc), s.ultraHdr) { v ->
                    vm.updateSettings { it.copy(ultraHdr = v) }
                }
            }

            // ---- Reglas ----
            SettingsGroup("rules", open, ::toggle, Icons.Outlined.FilterAlt, stringResource(R.string.set_rules),
                stringResource(R.string.set_rules_sum, s.ageValue, stringResource(unitName(s.ageUnit)))) {
                Text(stringResource(R.string.set_age, s.ageValue), Modifier.padding(horizontal = 16.dp))
                Slider(value = s.ageValue.toFloat(), onValueChange = { v -> vm.updateSettings { it.copy(ageValue = v.toInt()) } },
                    valueRange = 0f..24f, steps = 23, modifier = Modifier.padding(horizontal = 16.dp))
                FlowRow(Modifier.padding(horizontal = 16.dp), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    AgeUnit.entries.forEach { u ->
                        FilterChip(s.ageUnit == u, { vm.updateSettings { it.copy(ageUnit = u) } }, label = { Text(stringResource(unitName(u))) })
                    }
                }
                SwitchRow(stringResource(R.string.set_exclude_fav), checked = s.excludeFavorites) { v -> vm.updateSettings { it.copy(excludeFavorites = v) } }
                SwitchRow(stringResource(R.string.set_videos), stringResource(R.string.set_videos_desc), s.includeVideos) { v ->
                    vm.updateSettings { it.copy(includeVideos = v) }
                }
                Text(stringResource(R.string.set_excluded_folders), Modifier.padding(start = 16.dp, top = 8.dp))
                FlowRow(Modifier.padding(horizontal = 16.dp), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    s.excludedFolders.forEach { f ->
                        InputChip(true, { vm.updateSettings { it.copy(excludedFolders = it.excludedFolders - f) } }, label = { Text("$f  ✕") })
                    }
                    FilterChip(false, { addFolder = true }, label = { Text(stringResource(R.string.add)) })
                }
            }

            // ---- Archivado automático ----
            SettingsGroup("auto", open, ::toggle, Icons.Outlined.AutoMode, stringResource(R.string.set_auto),
                if (!s.autoEnabled) stringResource(R.string.off) else stringResource(freqName(s.scanFrequency))) {
                SwitchRow(stringResource(R.string.set_auto_enable), stringResource(R.string.set_auto_desc), s.autoEnabled) { v ->
                    vm.updateSettings { it.copy(autoEnabled = v) }
                }
                FlowRow(Modifier.padding(horizontal = 16.dp), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    ScanFrequency.entries.forEach { f ->
                        FilterChip(s.scanFrequency == f, { vm.updateSettings { it.copy(scanFrequency = f) } }, label = { Text(stringResource(freqName(f))) },
                            enabled = s.autoEnabled)
                    }
                }
                SwitchRow(stringResource(R.string.set_auto_upload), stringResource(R.string.set_auto_upload_desc), s.autoUpload, s.autoEnabled) { v ->
                    vm.updateSettings { it.copy(autoUpload = v) }
                }
                Text(stringResource(R.string.set_auto_scope), Modifier.padding(start = 16.dp, top = 8.dp))
                FlowRow(Modifier.padding(horizontal = 16.dp), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    FilterChip(s.autoScope == AutoScope.GALLERY, { vm.updateSettings { it.copy(autoScope = AutoScope.GALLERY) } },
                        label = { Text(stringResource(R.string.mode_gallery)) }, enabled = s.autoEnabled)
                    FilterChip(s.autoScope == AutoScope.DATE_RANGE, {
                        vm.updateSettings { it.copy(autoScope = AutoScope.DATE_RANGE) }
                        if (s.rangeTo <= 0) showRange = true
                    }, label = { Text(stringResource(R.string.mode_range)) }, enabled = s.autoEnabled)
                }
                if (s.autoScope == AutoScope.DATE_RANGE) {
                    OutlinedButton(onClick = { showRange = true }, enabled = s.autoEnabled,
                        modifier = Modifier.padding(horizontal = 16.dp, vertical = 4.dp)) {
                        Text(if (s.rangeTo > 0) "${fmtDate(s.rangeFrom)} – ${fmtDate(s.rangeTo)}" else stringResource(R.string.pick_dates))
                    }
                }
                SwitchRow(stringResource(R.string.set_charging), checked = s.chargingOnly, enabled = s.autoEnabled) { v -> vm.updateSettings { it.copy(chargingOnly = v) } }
                SwitchRow(stringResource(R.string.set_window), stringResource(R.string.set_window_desc, s.windowStartHour, s.windowEndHour),
                    s.windowEnabled, s.autoEnabled) { v -> vm.updateSettings { it.copy(windowEnabled = v) } }
                if (s.windowEnabled && s.autoEnabled) {
                    HourSlider(stringResource(R.string.set_window_start), s.windowStartHour) { h -> vm.updateSettings { it.copy(windowStartHour = h) } }
                    HourSlider(stringResource(R.string.set_window_end), s.windowEndHour) { h -> vm.updateSettings { it.copy(windowEndHour = h) } }
                }
                Row(Modifier.padding(16.dp)) {
                    Button(onClick = { vm.scanNowInApp(userRequested = true) }) { Text(stringResource(R.string.scan_now)) }
                }
            }

            // ---- Copia ligera ----
            SettingsGroup("thumb", open, ::toggle, Icons.Outlined.PhotoSizeSelectLarge, stringResource(R.string.set_thumb),
                "${s.thumbSize} px · ${s.thumbQuality} % · " +
                    (if (s.videoPreviewShortSide > 0) stringResource(R.string.set_video_preview_sum, s.videoPreviewShortSide) else stringResource(R.string.set_video_frame))) {
                Hint(stringResource(R.string.set_thumb_desc))
                Text(stringResource(R.string.set_thumb_size, s.thumbSize), Modifier.padding(horizontal = 16.dp))
                FlowRow(Modifier.padding(horizontal = 16.dp), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    listOf(512, 1024, 1600, 2048).forEach { px ->
                        FilterChip(s.thumbSize == px, { vm.updateSettings { it.copy(thumbSize = px) } }, label = { Text("$px px") })
                    }
                }
                Text(stringResource(R.string.set_thumb_quality, s.thumbQuality), Modifier.padding(start = 16.dp, top = 8.dp))
                Slider(s.thumbQuality.toFloat(), { v -> vm.updateSettings { it.copy(thumbQuality = v.toInt()) } }, valueRange = 40f..95f,
                    modifier = Modifier.padding(horizontal = 16.dp))
                // Vídeos: copia ligera en vídeo reducido (o solo un fotograma)
                Text(stringResource(R.string.set_video_preview), Modifier.padding(start = 16.dp, top = 12.dp))
                FlowRow(Modifier.padding(horizontal = 16.dp), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    listOf(0, 360, 480, 720).forEach { side ->
                        FilterChip(s.videoPreviewShortSide == side, { vm.updateSettings { it.copy(videoPreviewShortSide = side) } },
                            label = { Text(if (side == 0) stringResource(R.string.set_video_frame) else "${side}p") })
                    }
                }
                Hint(stringResource(R.string.set_video_preview_desc))
                var missing by remember { mutableStateOf(0) }
                androidx.compose.runtime.LaunchedEffect(s.videoPreviewShortSide) { missing = vm.videosWithoutPreview() }
                if (missing > 0 && s.videoPreviewShortSide > 0) {
                    OutlinedButton(onClick = { vm.makeMissingPreviews() }, modifier = Modifier.padding(horizontal = 16.dp, vertical = 4.dp)) {
                        Text(stringResource(R.string.set_video_preview_make, missing))
                    }
                }
                SwitchRow(stringResource(R.string.set_system_gallery), stringResource(R.string.set_system_gallery_desc),
                    s.showInSystemGallery) { v -> vm.updateSettings { it.copy(showInSystemGallery = v) } }
            }

            // ---- Liberar espacio ----
            var allFiles by remember { mutableStateOf(vm.hasAllFilesAccess()) }
            androidx.lifecycle.compose.LifecycleResumeEffect(Unit) { allFiles = vm.hasAllFilesAccess(); onPauseOrDispose { } }
            SettingsGroup("delete", open, ::toggle, Icons.Outlined.DeleteOutline, stringResource(R.string.set_free_restore),
                stringResource(if (s.deleteMode == DeleteMode.TRASH) R.string.delete_trash else R.string.delete_permanent)) {
                FlowRow(Modifier.padding(horizontal = 16.dp), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    FilterChip(s.deleteMode == DeleteMode.TRASH, { vm.updateSettings { it.copy(deleteMode = DeleteMode.TRASH) } },
                        label = { Text(stringResource(R.string.delete_trash)) })
                    FilterChip(s.deleteMode == DeleteMode.DELETE, { vm.updateSettings { it.copy(deleteMode = DeleteMode.DELETE) } },
                        label = { Text(stringResource(R.string.delete_permanent)) })
                }
                Hint(stringResource(if (s.deleteMode == DeleteMode.TRASH) R.string.free_trash_desc else R.string.free_delete_desc))
                Text(stringResource(R.string.set_restore_folder), Modifier.padding(start = 16.dp, top = 12.dp))
                Hint(stringResource(if (allFiles) R.string.set_restore_folder_on else R.string.set_restore_folder_off))
                if (!allFiles) {
                    OutlinedButton(onClick = {
                        runCatching {
                            ctx.startActivity(android.content.Intent(android.provider.Settings.ACTION_MANAGE_APP_ALL_FILES_ACCESS_PERMISSION,
                                android.net.Uri.parse("package:" + ctx.packageName)))
                        }
                    }, modifier = Modifier.padding(horizontal = 16.dp, vertical = 4.dp)) { Text(stringResource(R.string.set_restore_folder_grant)) }
                }
            }

            // ---- Transferencias ----
            var unrestricted by remember { mutableStateOf(vm.backgroundUnrestricted()) }
            androidx.lifecycle.compose.LifecycleResumeEffect(Unit) {
                unrestricted = vm.backgroundUnrestricted(); onPauseOrDispose { }
            }
            SettingsGroup("transfer", open, ::toggle, Icons.Outlined.Speed, stringResource(R.string.set_transfers),
                (if (s.transfersPaused) stringResource(R.string.paused_reason) + " · " else "") +
                (if (s.bandwidthKBps == 0) stringResource(R.string.unlimited) else "${s.bandwidthKBps} KB/s") +
                    if (!unrestricted) " · " + stringResource(R.string.background_limited) else "") {
                SwitchRow(stringResource(R.string.set_pause), stringResource(R.string.set_pause_desc), s.transfersPaused) { v ->
                    if (v) vm.pauseTransfers() else vm.resumeTransfers()
                }
                Text(stringResource(R.string.set_bandwidth) + ": " +
                    (if (s.bandwidthKBps == 0) stringResource(R.string.unlimited) else "${s.bandwidthKBps} KB/s"), Modifier.padding(horizontal = 16.dp))
                Slider(s.bandwidthKBps.toFloat(), { v -> vm.updateSettings { it.copy(bandwidthKBps = (v.toInt() / 256) * 256) } },
                    valueRange = 0f..20480f, modifier = Modifier.padding(horizontal = 16.dp))
                Hint(stringResource(R.string.set_bandwidth_desc))
                Text(stringResource(R.string.set_background), Modifier.padding(start = 16.dp, top = 8.dp))
                Hint(stringResource(if (unrestricted) R.string.background_ok else R.string.background_why))
                if (!unrestricted) {
                    OutlinedButton(onClick = { runCatching { ctx.startActivity(com.extralife.app.sync.Transfers.batteryExemptionIntent(ctx)) } },
                        modifier = Modifier.padding(horizontal = 16.dp, vertical = 6.dp)) { Text(stringResource(R.string.background_allow)) }
                }
            }

            // ---- Sistema ----
            val version = remember { runCatching { ctx.packageManager.getPackageInfo(ctx.packageName, 0).versionName }.getOrNull() ?: "" }
            SettingsGroup("system", open, ::toggle, Icons.Outlined.Info, stringResource(R.string.set_system), "ExtraLife $version") {
                Row(Modifier.padding(horizontal = 16.dp, vertical = 8.dp), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    OutlinedButton(onClick = onActivity) { Text(stringResource(R.string.activity)) }
                    OutlinedButton(onClick = onPermissions) { Text(stringResource(R.string.permissions)) }
                }
                Hint(stringResource(R.string.about, version))
            }

            Spacer(Modifier.height(com.extralife.app.ui.components.LocalBottomInset.current))
        }
    }

    if (showRange) {
        val state = rememberDateRangePickerState(
            initialSelectedStartDateMillis = s.rangeFrom.takeIf { it > 0 },
            initialSelectedEndDateMillis = s.rangeTo.takeIf { it > 0 }?.let { it - 86_399_999 },
        )
        DatePickerDialog(
            onDismissRequest = { showRange = false },
            confirmButton = {
                TextButton(onClick = {
                    val from = state.selectedStartDateMillis
                    val to = state.selectedEndDateMillis ?: from
                    if (from != null && to != null) vm.updateSettings { it.copy(rangeFrom = from, rangeTo = to + 86_399_999) }
                    showRange = false
                }) { Text(stringResource(R.string.ok)) }
            },
            dismissButton = { TextButton(onClick = { showRange = false }) { Text(stringResource(R.string.cancel)) } },
        ) { DateRangePicker(state, Modifier.weight(1f)) }
    }
    if (addFolder) {
        var text by remember { mutableStateOf("") }
        AlertDialog(
            onDismissRequest = { addFolder = false },
            title = { Text(stringResource(R.string.set_excluded_folders)) },
            text = {
                Column {
                    OutlinedTextField(text, { text = it }, singleLine = true, placeholder = { Text("WhatsApp") })
                    FlowRow(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                        (listOf("WhatsApp", "Screenshots", "Telegram") + folders.map { it.relativePath.trimEnd('/').substringAfterLast('/') })
                            .distinct().filter { it.isNotBlank() }.take(14).forEach { f ->
                                FilterChip(false, { text = f }, label = { Text(f) })
                            }
                    }
                }
            },
            confirmButton = {
                TextButton(onClick = {
                    if (text.isNotBlank()) vm.updateSettings { it.copy(excludedFolders = it.excludedFolders + text.trim()) }
                    addFolder = false
                }) { Text(stringResource(R.string.add)) }
            },
            dismissButton = { TextButton(onClick = { addFolder = false }) { Text(stringResource(R.string.cancel)) } },
        )
    }
    if (confirmUnpair) {
        AlertDialog(
            onDismissRequest = { confirmUnpair = false },
            title = { Text(stringResource(R.string.unpair)) },
            text = { Text(stringResource(R.string.unpair_desc)) },
            confirmButton = { TextButton(onClick = { vm.unpair(); confirmUnpair = false }) { Text(stringResource(R.string.unpair)) } },
            dismissButton = { TextButton(onClick = { confirmUnpair = false }) { Text(stringResource(R.string.cancel)) } },
        )
    }
}

/** Apartado desplegable: icono, título, resumen del estado y contenido animado. */
@Composable
private fun SettingsGroup(
    key: String, open: String?, onToggle: (String) -> Unit, icon: ImageVector, title: String, summary: String,
    content: @Composable ColumnScope.() -> Unit,
) {
    val expanded = open == key
    val angle by animateFloatAsState(if (expanded) 180f else 0f, label = "chevron")
    val look = LocalLook.current
    Column(Modifier.padding(start = 16.dp, end = 16.dp, top = 10.dp).fillMaxWidth()
        .clip(RoundedCornerShape(if (look.cellCorner > 0.dp || look.id == com.extralife.app.ui.theme.AppLook.NITIDO) 14.dp else 0.dp))
        .background(MaterialTheme.colorScheme.surfaceContainerLow)) {
        Row(Modifier.fillMaxWidth().clickable { onToggle(key) }.padding(horizontal = 14.dp, vertical = 12.dp),
            verticalAlignment = Alignment.CenterVertically) {
            GroupIcon(icon)
            Spacer(Modifier.width(12.dp))
            Column(Modifier.weight(1f)) {
                Text(title, style = MaterialTheme.typography.bodyLarge)
                Text(summary, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant,
                    maxLines = 1, overflow = TextOverflow.Ellipsis)
            }
            Icon(Icons.Outlined.ExpandMore, null, Modifier.rotate(angle), tint = MaterialTheme.colorScheme.onSurfaceVariant)
        }
        AnimatedVisibility(expanded, enter = expandVertically() + fadeIn(), exit = shrinkVertically() + fadeOut()) {
            Column(Modifier.fillMaxWidth().padding(bottom = 8.dp)) {
                HorizontalDivider(Modifier.padding(bottom = 8.dp), color = MaterialTheme.colorScheme.outlineVariant.copy(alpha = .5f))
                content()
            }
        }
    }
}

@Composable
private fun GroupIcon(icon: ImageVector) {
    val accent = LocalLook.current.accent
    Box(Modifier.size(32.dp).clip(CircleShape).background(accent.copy(alpha = .14f)), contentAlignment = Alignment.Center) {
        Icon(icon, null, Modifier.size(18.dp), tint = accent)
    }
}

@Composable
private fun Hint(text: String) {
    Text(text, Modifier.padding(horizontal = 16.dp, vertical = 6.dp), style = MaterialTheme.typography.bodySmall,
        color = MaterialTheme.colorScheme.onSurfaceVariant)
}

@Composable
private fun HourSlider(label: String, value: Int, onChange: (Int) -> Unit) {
    Row(Modifier.fillMaxWidth().padding(horizontal = 16.dp), verticalAlignment = Alignment.CenterVertically) {
        Text("$label: %02d:00".format(value), Modifier.width(140.dp))
        Slider(value.toFloat(), { onChange(it.toInt()) }, valueRange = 0f..23f, steps = 22, modifier = Modifier.weight(1f))
    }
}

private fun fmtDate(ms: Long) = DateFormat.getDateInstance(DateFormat.MEDIUM).format(Date(ms))

fun connName(m: ConnectionMode) = when (m) {
    ConnectionMode.AUTO -> R.string.conn_auto
    ConnectionMode.USB -> R.string.conn_usb
    ConnectionMode.LAN -> R.string.conn_lan
    ConnectionMode.TAILSCALE -> R.string.conn_tailscale
    ConnectionMode.FUNNEL -> R.string.conn_funnel
}

private fun connDesc(m: ConnectionMode) = when (m) {
    ConnectionMode.AUTO -> R.string.conn_desc
    ConnectionMode.USB -> R.string.conn_usb_desc
    ConnectionMode.LAN -> R.string.conn_lan_desc
    ConnectionMode.TAILSCALE -> R.string.conn_tailscale_desc
    ConnectionMode.FUNNEL -> R.string.conn_funnel_desc
}

/** Nombre legible de la ruta usada (usb, lan, tailscale…). */
@Composable
fun routeName(type: String?): String = when (type) {
    "usb" -> stringResource(R.string.conn_usb)
    "lan" -> stringResource(R.string.conn_lan)
    "tailscale", "magicdns" -> stringResource(R.string.conn_tailscale)
    "funnel", "custom" -> stringResource(R.string.conn_funnel)
    null -> ""
    else -> type
}

private fun unitName(u: AgeUnit) = when (u) {
    AgeUnit.DAYS -> R.string.unit_days
    AgeUnit.WEEKS -> R.string.unit_weeks
    AgeUnit.MONTHS -> R.string.unit_months
}

private fun freqName(f: ScanFrequency) = when (f) {
    ScanFrequency.HOURS_6 -> R.string.freq_6h
    ScanFrequency.HOURS_12 -> R.string.freq_12h
    ScanFrequency.DAILY -> R.string.freq_daily
    ScanFrequency.WEEKLY -> R.string.freq_weekly
}

private fun lookNameRes(name: String) = when (name) {
    "PAPEL" -> R.string.look_papel
    "GRAFITO" -> R.string.look_grafito
    "TERMINAL" -> R.string.look_terminal
    "AURORA" -> R.string.look_aurora
    else -> R.string.look_nitido
}
