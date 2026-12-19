package com.extralife.app.ui.screens

import android.Manifest
import android.os.Build
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.QrCodeScanner
import androidx.compose.material3.Button
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.extralife.app.R
import com.extralife.app.ui.MainViewModel
import com.journeyapps.barcodescanner.ScanContract
import com.journeyapps.barcodescanner.ScanOptions

/**
 * Conectar «tu nube» (el PC). Aquí, y no al abrir la app, se piden los permisos que solo hacen falta para archivar:
 * ubicación de fotos (para no perder el GPS) y notificaciones (progreso en segundo plano).
 */
@Composable
fun PairScreen(vm: MainViewModel, onDone: () -> Unit, onSkip: () -> Unit) {
    val ui by vm.ui.collectAsStateWithLifecycle()
    val pairing by vm.pairing.collectAsStateWithLifecycle()
    val scan = rememberLauncherForActivityResult(ScanContract()) { r -> r.contents?.let { vm.pairWithQr(it) } }
    val launchScan = {
        scan.launch(ScanOptions().setDesiredBarcodeFormats(ScanOptions.QR_CODE).setBeepEnabled(false)
            .setOrientationLocked(false).setPrompt(""))
    }
    val perms = rememberLauncherForActivityResult(ActivityResultContracts.RequestMultiplePermissions()) { launchScan() }

    Column(
        Modifier.fillMaxSize().verticalScroll(rememberScrollState()).padding(32.dp),
        horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.spacedBy(16.dp, Alignment.CenterVertically),
    ) {
        Icon(Icons.Outlined.QrCodeScanner, null, Modifier.size(72.dp), tint = MaterialTheme.colorScheme.primary)
        Text(stringResource(R.string.pair_title), style = MaterialTheme.typography.headlineSmall)
        Text(stringResource(R.string.pair_steps), textAlign = TextAlign.Center, style = MaterialTheme.typography.bodyMedium)
        Button(enabled = ui.busy == null, onClick = {
            val wanted = buildList {
                add(Manifest.permission.ACCESS_MEDIA_LOCATION)
                if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) add(Manifest.permission.POST_NOTIFICATIONS)
            }.toTypedArray()
            perms.launch(wanted)
        }) { Text(stringResource(R.string.pair_scan)) }
        if (pairing != null) {
            Text(stringResource(R.string.paired_with, pairing!!.serverName), color = MaterialTheme.colorScheme.primary)
            TextButton(onClick = onDone) { Text(stringResource(R.string.go_gallery)) }
        } else {
            TextButton(onClick = onSkip) { Text(stringResource(R.string.connect_later)) }
        }
        Text(stringResource(R.string.pair_privacy), textAlign = TextAlign.Center, style = MaterialTheme.typography.bodySmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant)
    }
}
