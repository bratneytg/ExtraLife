package com.extralife.app.ui.screens

import android.content.Intent
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.outlined.Download
import androidx.compose.material.icons.outlined.Restore
import androidx.compose.material3.Button
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Text
import androidx.compose.material3.TopAppBar
import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import androidx.core.content.FileProvider
import coil.compose.AsyncImage
import com.extralife.app.R
import com.extralife.app.data.db.ItemState
import com.extralife.app.ui.MainViewModel
import java.io.File

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun ItemScreen(vm: MainViewModel, id: Long, onBack: () -> Unit) {
    val item by vm.item(id).collectAsState(initial = null)
    val ctx = LocalContext.current
    var original by remember { mutableStateOf<File?>(null) }
    val it = item
    Column(Modifier.fillMaxSize().verticalScroll(rememberScrollState())) {
        TopAppBar(
            title = { Text(it?.displayName ?: "", maxLines = 1) },
            navigationIcon = { IconButton(onClick = onBack) { Icon(Icons.AutoMirrored.Filled.ArrowBack, null) } },
        )
        if (it == null) return
        val model: Any? = original ?: it.uri ?: it.thumbPath?.let(::File)
        if (model != null) {
            AsyncImage(model, it.displayName, Modifier.fillMaxWidth().aspectRatio(
                if ((it.width ?: 0) > 0 && (it.height ?: 0) > 0) it.width!!.toFloat() / it.height!! else 1f
            ), contentScale = ContentScale.Fit)
        } else {
            Thumb(it, Modifier.fillMaxWidth().aspectRatio(1f))
        }
        Column(Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
            Text(stateLabel(it.state), style = MaterialTheme.typography.titleMedium)
            Info(stringResource(R.string.info_folder), it.relativePath)
            Info(stringResource(R.string.info_taken), dateText(it.dateTaken))
            Info(stringResource(R.string.info_size), bytes(it.size))
            if ((it.width ?: 0) > 0) Info(stringResource(R.string.info_resolution), "${it.width} × ${it.height}")
            it.archivedAt?.let { a -> Info(stringResource(R.string.info_archived), dateText(a)) }
            it.sha256?.let { h -> Info("SHA-256", h.take(16) + "…") }
            it.lastError?.let { e -> Text(e, color = MaterialTheme.colorScheme.error) }
            if (it.state == ItemState.FREED || it.state == ItemState.REMOTE_ONLY || (it.state == ItemState.VERIFIED && it.uri == null)) {
                Text(stringResource(R.string.light_copy_note), style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant)
            }
            if (it.remoteAssetId != null) {
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp), modifier = Modifier.padding(top = 8.dp)) {
                    OutlinedButton(onClick = { vm.downloadOriginal(it) { f -> original = f } }) {
                        Icon(Icons.Outlined.Download, null); Text(" " + stringResource(R.string.download_original))
                    }
                    if (it.uri == null) {
                        Button(onClick = { vm.restoreOne(it) }) {
                            Icon(Icons.Outlined.Restore, null); Text(" " + stringResource(R.string.restore_to_gallery))
                        }
                    }
                }
            }
            original?.let { f ->
                OutlinedButton(onClick = {
                    val uri = FileProvider.getUriForFile(ctx, ctx.packageName + ".files", f)
                    ctx.startActivity(Intent.createChooser(Intent(Intent.ACTION_SEND).apply {
                        type = it.mimeType ?: "image/*"
                        putExtra(Intent.EXTRA_STREAM, uri)
                        addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
                    }, null))
                }) { Text(stringResource(R.string.share_original)) }
            }
        }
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
    }
)
