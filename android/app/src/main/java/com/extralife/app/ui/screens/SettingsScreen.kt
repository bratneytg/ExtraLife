package com.extralife.app.ui.screens

import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FilterChip
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.InputChip
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Slider
import androidx.compose.material3.Tab
import androidx.compose.material3.TabRow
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
import com.extralife.app.data.settings.AgeUnit
import com.extralife.app.data.settings.AutoScope
import com.extralife.app.data.settings.ConnectionMode
import com.extralife.app.data.settings.DeleteMode
import com.extralife.app.data.settings.ScanFrequency
import com.extralife.app.ui.MainViewModel

/** Ajustes: básicos (lo habitual) y avanzados separados. */
@OptIn(ExperimentalMaterial3Api::class, ExperimentalLayoutApi::class)
@Composable
fun SettingsScreen(vm: MainViewModel, onPair: () -> Unit, onActivity: () -> Unit, onPermissions: () -> Unit) {
    val s by vm.settings.collectAsStateWithLifecycle()
    val ui by vm.ui.collectAsStateWithLifecycle()
    val pairing by vm.pairing.collectAsStateWithLifecycle()
    val folders by vm.folders.collectAsStateWithLifecycle()
    var tab by remember { mutableStateOf(0) }
    var addFolder by remember { mutableStateOf(false) }
    var confirmUnpair by remember { mutableStateOf(false) }

    Column(Modifier.fillMaxSize()) {
        TopAppBar(title = { Text(stringResource(R.string.tab_settings)) })
        TabRow(tab) {
            Tab(tab == 0, { tab = 0 }, text = { Text(stringResource(R.string.settings_basic)) })
            Tab(tab == 1, { tab = 1 }, text = { Text(stringResource(R.string.settings_advanced)) })
        }
        Column(Modifier.fillMaxSize().verticalScroll(rememberScrollState())) {
            if (tab == 0) {
                // ---- PC vinculado ----
                SectionTitle(stringResource(R.string.set_pc))
                Column(Modifier.padding(horizontal = 16.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                    if (pairing == null) {
                        Text(stringResource(R.string.not_paired))
                        Button(onClick = onPair) { Text(stringResource(R.string.pair_scan)) }
                    } else {
                        Text(pairing!!.serverName, style = MaterialTheme.typography.titleMedium)
                        Text(
                            ui.server?.let { stringResource(R.string.pc_connected_detail, vm.route() ?: "", bytes(it.freeBytes)) }
                                ?: (ui.serverError ?: "…"),
                            style = MaterialTheme.typography.bodySmall,
                        )
                        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                            OutlinedButton(onClick = { vm.testConnection() }) { Text(stringResource(R.string.test_connection)) }
                            TextButton(onClick = { confirmUnpair = true }) { Text(stringResource(R.string.unpair)) }
                        }
                    }
                }
                // ---- Apariencia ----
                AppearanceSection(vm, s)
                // ---- Datos móviles ----
                SectionTitle(stringResource(R.string.set_mobile))
                SwitchRow(stringResource(R.string.set_mobile_manual), stringResource(R.string.set_mobile_manual_desc), s.allowMobileData) { v ->
                    vm.updateSettings { it.copy(allowMobileData = v) }
                }
                SwitchRow(stringResource(R.string.set_mobile_auto), stringResource(R.string.set_mobile_auto_desc), !s.wifiOnly) { v ->
                    vm.updateSettings { it.copy(wifiOnly = !v) }
                }
                // ---- Reglas ----
                SectionTitle(stringResource(R.string.set_rules))
                Text(stringResource(R.string.set_age, s.ageValue), Modifier.padding(horizontal = 16.dp))
                Slider(value = s.ageValue.toFloat(), onValueChange = { v -> vm.updateSettings { it.copy(ageValue = v.toInt()) } },
                    valueRange = 0f..24f, steps = 23, modifier = Modifier.padding(horizontal = 16.dp))
                FlowRow(Modifier.padding(horizontal = 16.dp), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    listOf(AgeUnit.DAYS to R.string.unit_days, AgeUnit.WEEKS to R.string.unit_weeks, AgeUnit.MONTHS to R.string.unit_months)
                        .forEach { (u, l) ->
                            FilterChip(s.ageUnit == u, { vm.updateSettings { it.copy(ageUnit = u) } }, label = { Text(stringResource(l)) })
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
                // ---- Automatización ----
                SectionTitle(stringResource(R.string.set_auto))
                SwitchRow(stringResource(R.string.set_auto_enable), stringResource(R.string.set_auto_desc), s.autoEnabled) { v ->
                    vm.updateSettings { it.copy(autoEnabled = v) }
                }
                FlowRow(Modifier.padding(horizontal = 16.dp), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    listOf(ScanFrequency.HOURS_6 to R.string.freq_6h, ScanFrequency.HOURS_12 to R.string.freq_12h,
                        ScanFrequency.DAILY to R.string.freq_daily, ScanFrequency.WEEKLY to R.string.freq_weekly).forEach { (f, l) ->
                        FilterChip(s.scanFrequency == f, { vm.updateSettings { it.copy(scanFrequency = f) } }, label = { Text(stringResource(l)) },
                            enabled = s.autoEnabled)
                    }
                }
                SwitchRow(stringResource(R.string.set_charging), checked = s.chargingOnly, enabled = s.autoEnabled) { v -> vm.updateSettings { it.copy(chargingOnly = v) } }
                SwitchRow(stringResource(R.string.set_window), stringResource(R.string.set_window_desc, s.windowStartHour, s.windowEndHour),
                    s.windowEnabled, s.autoEnabled) { v -> vm.updateSettings { it.copy(windowEnabled = v) } }
                if (s.windowEnabled) {
                    HourSlider(stringResource(R.string.set_window_start), s.windowStartHour) { h -> vm.updateSettings { it.copy(windowStartHour = h) } }
                    HourSlider(stringResource(R.string.set_window_end), s.windowEndHour) { h -> vm.updateSettings { it.copy(windowEndHour = h) } }
                }
                Row(Modifier.padding(16.dp)) {
                    Button(onClick = { vm.scanNowInApp(userRequested = true) }) { Text(stringResource(R.string.scan_now)) }
                }
                // ---- Borrado ----
                SectionTitle(stringResource(R.string.set_delete))
                FlowRow(Modifier.padding(horizontal = 16.dp), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    FilterChip(s.deleteMode == DeleteMode.TRASH, { vm.updateSettings { it.copy(deleteMode = DeleteMode.TRASH) } },
                        label = { Text(stringResource(R.string.delete_trash)) })
                    FilterChip(s.deleteMode == DeleteMode.DELETE, { vm.updateSettings { it.copy(deleteMode = DeleteMode.DELETE) } },
                        label = { Text(stringResource(R.string.delete_permanent)) })
                }
                // ---- Segundo plano ----
                SectionTitle(stringResource(R.string.set_background))
                val ctx = androidx.compose.ui.platform.LocalContext.current
                var unrestricted by remember { mutableStateOf(vm.backgroundUnrestricted()) }
                androidx.lifecycle.compose.LifecycleResumeEffect(Unit) {
                    unrestricted = vm.backgroundUnrestricted(); onPauseOrDispose { }
                }
                Text(stringResource(if (unrestricted) R.string.background_ok else R.string.background_why),
                    Modifier.padding(horizontal = 16.dp), style = MaterialTheme.typography.bodySmall)
                if (!unrestricted) {
                    OutlinedButton(onClick = { runCatching { ctx.startActivity(com.extralife.app.sync.Transfers.batteryExemptionIntent(ctx)) } },
                        modifier = Modifier.padding(horizontal = 16.dp, vertical = 6.dp)) { Text(stringResource(R.string.background_allow)) }
                }
                Row(Modifier.padding(16.dp), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    OutlinedButton(onClick = onActivity) { Text(stringResource(R.string.activity)) }
                    OutlinedButton(onClick = onPermissions) { Text(stringResource(R.string.permissions)) }
                }
            } else {
                // ---- Conexión ----
                SectionTitle(stringResource(R.string.set_connection))
                FlowRow(Modifier.padding(horizontal = 16.dp), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    listOf(ConnectionMode.AUTO to R.string.conn_auto, ConnectionMode.LAN to R.string.conn_lan,
                        ConnectionMode.TAILSCALE to R.string.conn_tailscale, ConnectionMode.FUNNEL to R.string.conn_funnel).forEach { (m, l) ->
                        FilterChip(s.connectionMode == m, { vm.updateSettings { it.copy(connectionMode = m) } }, label = { Text(stringResource(l)) })
                    }
                }
                Text(stringResource(R.string.conn_desc), Modifier.padding(16.dp), style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant)
                var url by remember(s.customUrl) { mutableStateOf(s.customUrl) }
                OutlinedTextField(url, { url = it }, label = { Text(stringResource(R.string.conn_custom)) },
                    placeholder = { Text("https://mi-pc.mi-tailnet.ts.net") }, singleLine = true,
                    modifier = Modifier.fillMaxWidth().padding(horizontal = 16.dp))
                Row(Modifier.padding(16.dp), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    Button(onClick = { vm.updateSettings { it.copy(customUrl = url.trim()) } }) { Text(stringResource(R.string.save)) }
                    OutlinedButton(onClick = { vm.testConnection() }) { Text(stringResource(R.string.test_connection)) }
                }
                pairing?.let { p ->
                    Text(p.endpoints.joinToString("\n") { "${it.type}: ${it.url}" }, Modifier.padding(horizontal = 16.dp),
                        style = MaterialTheme.typography.bodySmall)
                }
                // ---- Automático: alcance ----
                SectionTitle(stringResource(R.string.set_auto_scope))
                FlowRow(Modifier.padding(horizontal = 16.dp), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    FilterChip(s.autoScope == AutoScope.GALLERY, { vm.updateSettings { it.copy(autoScope = AutoScope.GALLERY) } },
                        label = { Text(stringResource(R.string.mode_gallery)) })
                    FilterChip(s.autoScope == AutoScope.DATE_RANGE, { vm.updateSettings { it.copy(autoScope = AutoScope.DATE_RANGE) } },
                        label = { Text(stringResource(R.string.mode_range)) })
                }
                SwitchRow(stringResource(R.string.set_auto_upload), stringResource(R.string.set_auto_upload_desc), s.autoUpload) { v ->
                    vm.updateSettings { it.copy(autoUpload = v) }
                }
                // ---- Copia ligera ----
                SectionTitle(stringResource(R.string.set_thumb))
                Text(stringResource(R.string.set_thumb_size, s.thumbSize), Modifier.padding(horizontal = 16.dp))
                FlowRow(Modifier.padding(horizontal = 16.dp), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    listOf(512, 1024, 1600, 2048).forEach { px ->
                        FilterChip(s.thumbSize == px, { vm.updateSettings { it.copy(thumbSize = px) } }, label = { Text("$px px") })
                    }
                }
                Text(stringResource(R.string.set_thumb_quality, s.thumbQuality), Modifier.padding(start = 16.dp, top = 8.dp))
                Slider(s.thumbQuality.toFloat(), { v -> vm.updateSettings { it.copy(thumbQuality = v.toInt()) } }, valueRange = 40f..95f,
                    modifier = Modifier.padding(horizontal = 16.dp))
                // ---- Ancho de banda ----
                SectionTitle(stringResource(R.string.set_bandwidth))
                Text(if (s.bandwidthKBps == 0) stringResource(R.string.unlimited) else "${s.bandwidthKBps} KB/s", Modifier.padding(horizontal = 16.dp))
                Slider(s.bandwidthKBps.toFloat(), { v -> vm.updateSettings { it.copy(bandwidthKBps = (v.toInt() / 256) * 256) } },
                    valueRange = 0f..20480f, modifier = Modifier.padding(horizontal = 16.dp))
                HorizontalDivider(Modifier.padding(vertical = 12.dp))
                Text(stringResource(R.string.about), Modifier.padding(16.dp), style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant)
            }
            androidx.compose.foundation.layout.Spacer(Modifier.height(com.extralife.app.ui.components.LocalBottomInset.current))
        }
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

@Composable
private fun HourSlider(label: String, value: Int, onChange: (Int) -> Unit) {
    Row(Modifier.fillMaxWidth().padding(horizontal = 16.dp).clickable { }, verticalAlignment = Alignment.CenterVertically) {
        Text("$label: %02d:00".format(value), Modifier.width(140.dp))
        Slider(value.toFloat(), { onChange(it.toInt()) }, valueRange = 0f..23f, steps = 22, modifier = Modifier.weight(1f))
    }
}
