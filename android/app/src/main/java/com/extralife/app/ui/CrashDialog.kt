package com.extralife.app.ui

import android.content.Intent
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.text.selection.SelectionContainer
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import com.extralife.app.CrashLog
import com.extralife.app.R

/** Tras un cierre inesperado: muestra el error y permite compartirlo para poder arreglarlo. */
@Composable
fun CrashReportDialog() {
    val ctx = LocalContext.current
    var report by remember {
        mutableStateOf(runCatching {
            CrashLog.unseen(ctx).takeIf { it.isNotEmpty() }?.joinToString("\n\n──────────\n\n") { it.readText() }
        }.getOrNull())
    }
    val text = report ?: return
    fun close() { runCatching { CrashLog.markSeen(ctx) }; report = null }
    AlertDialog(
        onDismissRequest = ::close,
        title = { Text(stringResource(R.string.crash_title)) },
        text = {
            SelectionContainer {
                Text(stringResource(R.string.crash_body) + "\n\n" + text.take(6000),
                    Modifier.heightIn(max = 360.dp).verticalScroll(rememberScrollState()),
                    style = MaterialTheme.typography.bodySmall)
            }
        },
        confirmButton = {
            TextButton(onClick = {
                ctx.startActivity(Intent.createChooser(Intent(Intent.ACTION_SEND).apply {
                    type = "text/plain"
                    putExtra(Intent.EXTRA_SUBJECT, "ExtraLife: informe de error")
                    putExtra(Intent.EXTRA_TEXT, text)
                }, null))
                close()
            }) { Text(stringResource(R.string.share)) }
        },
        dismissButton = { TextButton(onClick = ::close) { Text(stringResource(R.string.crash_close)) } },
    )
}
