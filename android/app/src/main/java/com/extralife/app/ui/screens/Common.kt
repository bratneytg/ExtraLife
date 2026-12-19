package com.extralife.app.ui.screens

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.CloudDone
import androidx.compose.material.icons.filled.CloudDownload
import androidx.compose.material.icons.filled.CloudQueue
import androidx.compose.material.icons.filled.CloudUpload
import androidx.compose.material.icons.filled.ErrorOutline
import androidx.compose.material.icons.filled.PlayCircle
import androidx.compose.material.icons.outlined.Image
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import coil.compose.AsyncImage
import coil.request.ImageRequest
import com.extralife.app.data.db.ItemState
import com.extralife.app.data.db.MediaItem
import java.io.File
import java.text.DateFormat
import java.util.Date

fun bytes(b: Long): String = com.extralife.app.sync.Restorer.human(b)

fun dateText(ms: Long): String = if (ms <= 0) "—" else DateFormat.getDateTimeInstance(DateFormat.MEDIUM, DateFormat.SHORT).format(Date(ms))

/** Miniatura: copia ligera local si existe, si no la imagen de MediaStore. */
@Composable
fun Thumb(item: MediaItem, modifier: Modifier = Modifier, sizePx: Int = 384) {
    val ctx = LocalContext.current
    val model: Any? = item.thumbPath?.let { File(it) }.takeIf { it?.exists() == true } ?: item.uri
    Box(modifier.background(MaterialTheme.colorScheme.surfaceVariant)) {
        if (model != null) {
            AsyncImage(
                model = ImageRequest.Builder(ctx).data(model).size(sizePx).crossfade(true).build(),
                contentDescription = item.displayName,
                contentScale = ContentScale.Crop,
                modifier = Modifier.fillMaxSize(),
            )
        } else {
            Icon(Icons.Outlined.Image, null, Modifier.align(Alignment.Center), tint = MaterialTheme.colorScheme.onSurfaceVariant)
        }
        if (item.mediaType == "video") {
            Icon(Icons.Filled.PlayCircle, null, Modifier.align(Alignment.Center).size(28.dp), tint = Color.White)
        }
        StateBadge(item.state, Modifier.align(Alignment.TopEnd).padding(4.dp))
    }
}

@Composable
fun StateBadge(state: ItemState, modifier: Modifier = Modifier) {
    val icon = when (state) {
        ItemState.VERIFIED, ItemState.FREED -> Icons.Filled.CloudDone
        ItemState.QUEUED, ItemState.UPLOADING -> Icons.Filled.CloudUpload
        ItemState.RESTORING -> Icons.Filled.CloudDownload
        ItemState.REMOTE_ONLY -> Icons.Filled.CloudQueue
        ItemState.FAILED -> Icons.Filled.ErrorOutline
        ItemState.LOCAL -> null
    } ?: return
    Box(modifier.background(Color.Black.copy(alpha = .45f), CircleShape).padding(3.dp)) {
        Icon(icon, null, Modifier.size(14.dp), tint = if (state == ItemState.FAILED) Color(0xFFFFB4AB) else Color.White)
    }
}

@Composable
fun SectionTitle(text: String) {
    // Estilo iOS: cabecera de grupo en mayúsculas pequeñas y gris
    val look = com.extralife.app.ui.theme.LocalLook.current
    val ios = look.id == com.extralife.app.ui.theme.AppLook.NITIDO || look.uppercaseTitles
    Text(if (ios) text.uppercase() else text,
        style = if (ios) MaterialTheme.typography.labelMedium else MaterialTheme.typography.titleSmall,
        color = if (look.id == com.extralife.app.ui.theme.AppLook.NITIDO) MaterialTheme.colorScheme.onSurfaceVariant else MaterialTheme.colorScheme.primary,
        modifier = Modifier.padding(start = 16.dp, end = 16.dp, top = 24.dp, bottom = 6.dp))
}

@Composable
fun SwitchRow(title: String, subtitle: String? = null, checked: Boolean, enabled: Boolean = true, onChange: (Boolean) -> Unit) {
    Row(Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 10.dp), verticalAlignment = Alignment.CenterVertically) {
        Column(Modifier.weight(1f)) {
            Text(title, style = MaterialTheme.typography.bodyLarge)
            subtitle?.let { Text(it, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant) }
        }
        Spacer(Modifier.width(12.dp))
        Switch(checked = checked, onCheckedChange = onChange, enabled = enabled)
    }
}

@Composable
fun Stat(label: String, value: String, modifier: Modifier = Modifier) {
    Column(modifier) {
        Text(value, style = MaterialTheme.typography.titleLarge, fontWeight = FontWeight.SemiBold)
        Text(label, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
    }
}
