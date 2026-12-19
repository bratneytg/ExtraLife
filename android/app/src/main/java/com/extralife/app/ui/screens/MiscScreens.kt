package com.extralife.app.ui.screens

import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.core.tween
import androidx.compose.animation.fadeIn
import androidx.compose.animation.scaleIn
import androidx.compose.animation.slideInVertically
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.systemBarsPadding
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import com.extralife.app.ui.components.AuroraBackground
import com.extralife.app.ui.components.ChestHero
import com.extralife.app.ui.components.GradientButton
import com.extralife.app.ui.theme.Brand
import com.extralife.app.ui.theme.Motion
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.outlined.Computer
import androidx.compose.material.icons.outlined.Lock
import androidx.compose.material.icons.outlined.PhotoLibrary
import androidx.compose.material.icons.outlined.Savings
import androidx.compose.material3.Button
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.ListItem
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.TopAppBar
import androidx.compose.material3.rememberModalBottomSheetState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.extralife.app.R
import com.extralife.app.ui.MainViewModel

/** Primera pantalla: solo pide acceso a las fotos, como cualquier galería. */
@Composable
fun OnboardingScreen(onRequest: () -> Unit) {
    var shown by remember { mutableStateOf(false) }
    LaunchedEffect(Unit) { shown = true }
    AuroraBackground(Modifier.fillMaxSize().background(MaterialTheme.colorScheme.background), intensity = .9f) {
        Column(
            Modifier.fillMaxSize().systemBarsPadding().padding(32.dp),
            horizontalAlignment = Alignment.CenterHorizontally,
            verticalArrangement = Arrangement.spacedBy(18.dp, Alignment.CenterVertically),
        ) {
            AnimatedVisibility(shown, enter = scaleIn(tween(700, easing = Motion.EmphasizedDecelerate), initialScale = .6f) + fadeIn(tween(700))) {
                ChestHero(168.dp)
            }
            AnimatedVisibility(shown, enter = fadeIn(tween(600, delayMillis = 250)) + slideInVertically(tween(600, 250, Motion.EmphasizedDecelerate)) { it / 2 }) {
                Column(horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.spacedBy(12.dp)) {
                    Text(stringResource(R.string.app_name), style = com.extralife.app.ui.theme.LocalLook.current.highlightBrush?.let { MaterialTheme.typography.displaySmall.copy(brush = it) } ?: MaterialTheme.typography.displaySmall)
                    Text(stringResource(R.string.welcome_tagline), style = MaterialTheme.typography.titleMedium, textAlign = TextAlign.Center)
                    Text(stringResource(R.string.welcome_text), textAlign = TextAlign.Center, color = MaterialTheme.colorScheme.onSurfaceVariant)
                }
            }
            Spacer(Modifier.height(8.dp))
            AnimatedVisibility(shown, enter = fadeIn(tween(500, delayMillis = 500)) + scaleIn(tween(500, 500, Motion.EmphasizedDecelerate), initialScale = .85f)) {
                GradientButton(stringResource(R.string.grant_gallery), onRequest, icon = Icons.Outlined.PhotoLibrary)
            }
        }
    }
}

/** Sugerencia de conectar «tu nube» (el PC): ahora, más tarde o no. */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun ConnectPcSheet(onConnect: () -> Unit, onLater: () -> Unit, onNever: () -> Unit) {
    val state = rememberModalBottomSheetState(skipPartiallyExpanded = true)
    ModalBottomSheet(onDismissRequest = onLater, sheetState = state, containerColor = MaterialTheme.colorScheme.surfaceContainerLow) {
        Column(Modifier.fillMaxWidth().padding(horizontal = 24.dp).padding(bottom = 32.dp),
            verticalArrangement = Arrangement.spacedBy(14.dp)) {
            ChestHero(104.dp, Modifier.align(Alignment.CenterHorizontally))
            Text(stringResource(R.string.connect_title), style = MaterialTheme.typography.headlineSmall,
                textAlign = TextAlign.Center, modifier = Modifier.fillMaxWidth())
            Benefit(Icons.Outlined.Savings, stringResource(R.string.connect_benefit_space))
            Benefit(Icons.Outlined.Lock, stringResource(R.string.connect_benefit_private))
            Benefit(Icons.Outlined.Computer, stringResource(R.string.connect_benefit_restore))
            GradientButton(stringResource(R.string.connect_now), onConnect, Modifier.fillMaxWidth())
            OutlinedButton(onClick = onLater, modifier = Modifier.fillMaxWidth()) { Text(stringResource(R.string.connect_later)) }
            TextButton(onClick = onNever, modifier = Modifier.fillMaxWidth()) { Text(stringResource(R.string.connect_never)) }
            Text(stringResource(R.string.connect_never_note), style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant, textAlign = TextAlign.Center, modifier = Modifier.fillMaxWidth())
        }
    }
}

@Composable
private fun Benefit(icon: ImageVector, text: String) {
    Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(14.dp)) {
        val look = com.extralife.app.ui.theme.LocalLook.current
        Box(Modifier.size(38.dp).clip(CircleShape).then(if (look.buttonBrush != null) Modifier.background(look.buttonBrush) else Modifier.background(look.accent)), contentAlignment = Alignment.Center) {
            Icon(icon, null, tint = look.onAccent, modifier = Modifier.size(20.dp))
        }
        Text(text, style = MaterialTheme.typography.bodyMedium)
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
