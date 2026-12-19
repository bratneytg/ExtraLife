package com.extralife.app.ui.screens

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.Card
import androidx.compose.material3.Checkbox
import androidx.compose.material3.DatePickerDialog
import androidx.compose.material3.DateRangePicker
import androidx.compose.material3.ExperimentalMaterial3Api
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
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.extralife.app.R
import com.extralife.app.ui.MainViewModel

/** Restauración y recuperación tras desastre (reinstalación o móvil nuevo). */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun RecoveryScreen(vm: MainViewModel, onPair: () -> Unit) {
    val ui by vm.ui.collectAsStateWithLifecycle()
    val pairing by vm.pairing.collectAsStateWithLifecycle()
    var mode by remember { mutableStateOf(0) }
    var chosen by remember { mutableStateOf(setOf<String>()) }
    var showRange by remember { mutableStateOf(false) }
    var from by remember { mutableStateOf<Long?>(null) }
    var to by remember { mutableStateOf<Long?>(null) }

    LaunchedEffect(pairing?.deviceId) { if (pairing != null) vm.loadRecovery() }

    Column(Modifier.fillMaxSize().verticalScroll(rememberScrollState())) {
        TopAppBar(title = { Text(stringResource(R.string.tab_restore)) })
        if (pairing == null) {
            Column(Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(12.dp)) {
                Text(stringResource(R.string.recovery_need_pair))
                Button(onClick = onPair) { Text(stringResource(R.string.pair_scan)) }
            }
            return
        }
        Text(stringResource(R.string.recovery_intro), Modifier.padding(horizontal = 16.dp), style = MaterialTheme.typography.bodyMedium,
            color = MaterialTheme.colorScheme.onSurfaceVariant)

        val me = ui.recoveryDevices.firstOrNull { it.current }
        val others = ui.recoveryDevices.filter { !it.current && it.assets > 0 }
        if ((me?.assets ?: 0L) == 0L && others.isNotEmpty()) {
            SectionTitle(stringResource(R.string.recovery_adopt_title))
            others.forEach { d ->
                Card(Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 4.dp)) {
                    Row(Modifier.padding(12.dp), verticalAlignment = Alignment.CenterVertically) {
                        Column(Modifier.weight(1f)) {
                            Text(d.name, fontWeight = FontWeight.SemiBold)
                            Text(stringResource(R.string.recovery_device_stats, d.assets.toInt(), bytes(d.bytes), d.folderName),
                                style = MaterialTheme.typography.bodySmall)
                        }
                        Button(onClick = { vm.adopt(d.deviceId) }) { Text(stringResource(R.string.recovery_adopt)) }
                    }
                }
            }
            Text(stringResource(R.string.recovery_adopt_desc), Modifier.padding(horizontal = 16.dp, vertical = 4.dp),
                style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
        }

        SectionTitle(stringResource(R.string.restore_what))
        SingleChoiceSegmentedButtonRow(Modifier.fillMaxWidth().padding(horizontal = 16.dp)) {
            listOf(R.string.restore_all, R.string.restore_folders, R.string.mode_range).forEachIndexed { i, label ->
                SegmentedButton(selected = mode == i, onClick = { mode = i }, shape = SegmentedButtonDefaults.itemShape(i, 3)) {
                    Text(stringResource(label))
                }
            }
        }
        when (mode) {
            1 -> ui.remoteFolders.forEach { f ->
                Row(Modifier.fillMaxWidth().padding(horizontal = 8.dp), verticalAlignment = Alignment.CenterVertically) {
                    Checkbox(f.folder in chosen, onCheckedChange = { c -> chosen = if (c) chosen + f.folder else chosen - f.folder })
                    Text("${f.folder}  ·  ${f.count}  ·  ${bytes(f.bytes)}", style = MaterialTheme.typography.bodyMedium)
                }
            }
            2 -> OutlinedButton(onClick = { showRange = true }, modifier = Modifier.padding(16.dp)) {
                Text(if (from != null && to != null) "${dateText(from!!)} – ${dateText(to!!)}" else stringResource(R.string.choose_dates))
            }
        }
        Row(Modifier.padding(16.dp), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            Button(
                enabled = ui.busy == null && ui.restoreProgress == null && (mode != 1 || chosen.isNotEmpty()) && (mode != 2 || from != null),
                onClick = {
                    when (mode) {
                        0 -> vm.planRestore(null, null, null)
                        1 -> vm.planRestore(chosen, null, null)
                        else -> vm.planRestore(null, from, (to ?: from!!) + 86_399_999)
                    }
                },
            ) { Text(stringResource(R.string.restore_prepare)) }
            OutlinedButton(onClick = { vm.fetchRemoteThumbs() }) { Text(stringResource(R.string.restore_thumbs)) }
        }
        ui.restoreProgress?.let { Text(it, Modifier.padding(horizontal = 16.dp)) }
        Text(stringResource(R.string.restore_limits), Modifier.padding(16.dp), style = MaterialTheme.typography.bodySmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant)
        androidx.compose.foundation.layout.Spacer(Modifier.height(com.extralife.app.ui.components.LocalBottomInset.current))
    }

    ui.restorePlan?.let { plan ->
        AlertDialog(
            onDismissRequest = { vm.dismissRestorePlan() },
            title = { Text(stringResource(R.string.restore_plan_title)) },
            text = {
                Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                    Text(stringResource(R.string.restore_plan_summary, plan.items.size, bytes(plan.bytes)), fontWeight = FontWeight.SemiBold)
                    if (plan.skippedDuplicates > 0) Text(stringResource(R.string.restore_plan_dups, plan.skippedDuplicates))
                    Text(stringResource(R.string.restore_plan_space, bytes(plan.phoneFree)), style = MaterialTheme.typography.bodySmall)
                    if (!plan.allowed) Text(stringResource(R.string.restore_plan_nospace), color = MaterialTheme.colorScheme.error)
                }
            },
            confirmButton = {
                Button(onClick = { vm.runRestore() }, enabled = plan.allowed && plan.items.isNotEmpty()) { Text(stringResource(R.string.restore_start)) }
            },
            dismissButton = { TextButton(onClick = { vm.dismissRestorePlan() }) { Text(stringResource(R.string.cancel)) } },
        )
    }
    if (showRange) {
        val state = rememberDateRangePickerState()
        DatePickerDialog(
            onDismissRequest = { showRange = false },
            confirmButton = {
                TextButton(onClick = {
                    from = state.selectedStartDateMillis; to = state.selectedEndDateMillis ?: state.selectedStartDateMillis; showRange = false
                }) { Text(stringResource(R.string.ok)) }
            },
        ) { DateRangePicker(state, Modifier.weight(1f)) }
    }
}
