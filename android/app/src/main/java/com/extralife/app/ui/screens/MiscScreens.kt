package com.extralife.app.ui.screens

import android.Manifest
import android.os.Build
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.outlined.PhotoLibrary
import androidx.compose.material3.Button
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.ListItem
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.TopAppBar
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
import com.extralife.app.ui.MediaAccess
import com.extralife.app.ui.Permissions

/** Bienvenida y permisos: galería (total o parcial), ubicación de fotos y notificaciones. */
@Composable
fun OnboardingScreen(access: MediaAccess, location: Boolean, onRequest: (Array<String>) -> Unit, onContinue: () -> Unit) {
    Column(
        Modifier.fillMaxSize().verticalScroll(rememberScrollState()).padding(28.dp),
        horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.spacedBy(16.dp, Alignment.CenterVertically),
    ) {
        Icon(Icons.Outlined.PhotoLibrary, null, Modifier.size(72.dp), tint = MaterialTheme.colorScheme.primary)
        Text(stringResource(R.string.welcome_title), style = MaterialTheme.typography.headlineSmall, textAlign = TextAlign.Center)
        Text(stringResource(R.string.welcome_text), textAlign = TextAlign.Center)
        if (access == MediaAccess.NONE) {
            Button(onClick = {
                val extra = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) arrayOf(Manifest.permission.POST_NOTIFICATIONS) else emptyArray()
                onRequest(Permissions.mediaRequest() + extra)
            }) { Text(stringResource(R.string.grant_gallery)) }
        } else if (access == MediaAccess.PARTIAL) {
            Text(stringResource(R.string.partial_access), textAlign = TextAlign.Center, style = MaterialTheme.typography.bodySmall)
            OutlinedButton(onClick = { onRequest(Permissions.mediaRequest()) }) { Text(stringResource(R.string.manage)) }
        }
        if (access != MediaAccess.NONE && !location) {
            Text(stringResource(R.string.location_why), textAlign = TextAlign.Center, style = MaterialTheme.typography.bodyMedium)
            Button(onClick = { onRequest(arrayOf(Manifest.permission.ACCESS_MEDIA_LOCATION)) }) { Text(stringResource(R.string.grant_location)) }
        }
        if (access != MediaAccess.NONE) {
            TextButton(onClick = onContinue) { Text(stringResource(R.string.continue_anyway)) }
        }
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun ActivityScreen(vm: MainViewModel, onBack: () -> Unit) {
    val list by vm.activity.collectAsStateWithLifecycle()
    Column(Modifier.fillMaxSize()) {
        TopAppBar(
            title = { Text(stringResource(R.string.activity)) },
            navigationIcon = { IconButton(onClick = onBack) { Icon(Icons.AutoMirrored.Filled.ArrowBack, null) } },
        )
        if (list.isEmpty()) Text(stringResource(R.string.activity_empty), Modifier.padding(16.dp))
        LazyColumn {
            items(list, key = { it.id }) { e ->
                ListItem(
                    headlineContent = { Text(e.message) },
                    overlineContent = { Text(e.type) },
                    supportingContent = { Text(dateText(e.ts)) },
                )
            }
        }
    }
}
