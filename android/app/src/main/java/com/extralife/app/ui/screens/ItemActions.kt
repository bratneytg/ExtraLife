package com.extralife.app.ui.screens

import android.app.Activity
import android.content.Context
import android.content.Intent
import android.net.Uri
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.IntentSenderRequest
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.pluralStringResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import androidx.core.content.FileProvider
import com.extralife.app.R
import com.extralife.app.data.db.MediaItem
import com.extralife.app.domain.RemovalPlan
import com.extralife.app.domain.RemovalRules
import com.extralife.app.ui.MainViewModel
import kotlinx.coroutines.launch
import java.io.File

/** Máximo de archivos por envío: Android limita el tamaño de lo que se pasa de una app a otra. */
private const val SHARE_LIMIT = 500

/** Copia reducida en disco: JPEG para fotos; MP4 de calidad reducida para vídeos. */
internal fun reducedFile(item: MediaItem): File? =
    (if (item.mediaType == "video") item.previewPath else item.thumbPath)?.let(::File)?.takeIf { it.isFile }

/** Lo que se comparte de un elemento: el original o, si no está en el móvil (o se pide), su copia reducida. */
internal fun shareSource(ctx: Context, item: MediaItem, original: Uri? = item.uri?.let(Uri::parse),
                         preferReduced: Boolean = false): Pair<Uri, String>? {
    val reduced = reducedFile(item)
    val video = item.mediaType == "video"
    return when {
        reduced != null && (preferReduced || original == null) ->
            FileProvider.getUriForFile(ctx, ctx.packageName + ".files", reduced) to if (video) "video/mp4" else "image/jpeg"
        original != null -> original to (item.mimeType ?: if (video) "video/*" else "image/*")
        else -> null
    }
}

/** Abre el menú de compartir de Android con uno o varios archivos. */
internal fun share(ctx: Context, sources: List<Pair<Uri, String>>) {
    val intent = if (sources.size == 1) Intent(Intent.ACTION_SEND).putExtra(Intent.EXTRA_STREAM, sources[0].first)
    else Intent(Intent.ACTION_SEND_MULTIPLE).putParcelableArrayListExtra(Intent.EXTRA_STREAM, ArrayList(sources.map { it.first }))
    intent.type = RemovalRules.commonMimeType(sources.map { it.second })
    intent.addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
    ctx.startActivity(Intent.createChooser(intent, null))
}

/** Comparte la selección de la galería; avisa de lo que solo está en el PC y no tiene copia en el móvil. */
internal suspend fun shareSelection(ctx: Context, vm: MainViewModel, ids: Collection<Long>) {
    if (ids.size > SHARE_LIMIT) { vm.toast(ctx.getString(R.string.share_too_many, SHARE_LIMIT)); return }
    val items = vm.itemsById(ids)
    val sources = items.mapNotNull { shareSource(ctx, it) }
    val skipped = items.size - sources.size
    if (sources.isEmpty()) { vm.toast(ctx.getString(R.string.share_unavailable)); return }
    if (skipped > 0) vm.toast(ctx.resources.getQuantityString(R.plurals.share_skipped, skipped, skipped))
    runCatching { share(ctx, sources) }.onFailure { vm.toast(it.message ?: it.toString()) }
}

/**
 * Eliminar fotos y vídeos: pregunta si van a la papelera o se borran definitivamente, y después Android pide su
 * propia confirmación (obligatoria para archivos que no creó ExtraLife). Devuelve la acción que abre la pregunta.
 * [onRemoved] se llama cuando algo se ha eliminado de verdad.
 */
@Composable
internal fun rememberDeleteAction(vm: MainViewModel, onRemoved: () -> Unit): (Collection<Long>) -> Unit {
    val scope = rememberCoroutineScope()
    val removed by rememberUpdatedState(onRemoved)
    var asking by remember { mutableStateOf<RemovalPlan?>(null) }
    var step by remember { mutableIntStateOf(0) }
    // El progreso vive en el ViewModel: si la pantalla se recrea con el diálogo de Android abierto, no se pierde
    val launcher = rememberLauncherForActivityResult(ActivityResultContracts.StartIntentSenderForResult()) { r ->
        if (r.resultCode == Activity.RESULT_OK) {
            vm.removalAccepted()
            removed()
            if (vm.removalHasMore()) step++ else vm.finishRemoval { removed() }
        } else {
            vm.cancelRemoval()
        }
    }
    LaunchedEffect(step) {
        if (step == 0) return@LaunchedEffect
        runCatching { launcher.launch(IntentSenderRequest.Builder(vm.removalRequest().intentSender).build()) }
            .onFailure { vm.cancelRemoval(); vm.toast(it.message ?: it.toString()) }
    }
    asking?.let { plan ->
        DeleteDialog(plan, onDismiss = { asking = null }) { trash ->
            asking = null
            vm.startRemoval(plan, trash)
            if (vm.removalHasMore()) step++ else vm.finishRemoval { removed() }
        }
    }
    return { ids ->
        scope.launch { asking = RemovalRules.plan(vm.itemsById(ids)).takeIf { it.size > 0 } }
    }
}

@Composable
private fun DeleteDialog(plan: RemovalPlan, onDismiss: () -> Unit, onConfirm: (trash: Boolean) -> Unit) {
    val onPhone = plan.onPhone.isNotEmpty()
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text(pluralStringResource(R.plurals.delete_title, plan.size, plan.size)) },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                if (onPhone) Text(stringResource(R.string.delete_explain))
                if (plan.alsoOnPc > 0) Text(pluralStringResource(R.plurals.delete_pc_kept, plan.alsoOnPc, plan.alsoOnPc))
                if (plan.onlyOnPc.isNotEmpty())
                    Text(pluralStringResource(R.plurals.delete_only_pc, plan.onlyOnPc.size, plan.onlyOnPc.size))
            }
        },
        confirmButton = {
            Column(Modifier.fillMaxWidth()) {
                if (onPhone) {
                    Button(onClick = { onConfirm(true) }, Modifier.fillMaxWidth()) { Text(stringResource(R.string.delete_trash)) }
                    OutlinedButton(onClick = { onConfirm(false) }, Modifier.fillMaxWidth(),
                        colors = ButtonDefaults.outlinedButtonColors(contentColor = MaterialTheme.colorScheme.error)) {
                        Text(stringResource(R.string.delete_permanent))
                    }
                } else {
                    Button(onClick = { onConfirm(false) }, Modifier.fillMaxWidth()) { Text(stringResource(R.string.delete_from_phone)) }
                }
                TextButton(onClick = onDismiss, Modifier.fillMaxWidth()) { Text(stringResource(R.string.cancel)) }
            }
        },
    )
}
