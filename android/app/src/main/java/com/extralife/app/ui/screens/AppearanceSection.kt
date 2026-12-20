package com.extralife.app.ui.screens

import androidx.compose.animation.animateColorAsState
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.SegmentedButton
import androidx.compose.material3.SegmentedButtonDefaults
import androidx.compose.material3.SingleChoiceSegmentedButtonRow
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.extralife.app.R
import com.extralife.app.data.settings.AppSettings
import com.extralife.app.ui.MainViewModel
import com.extralife.app.ui.theme.AppLook
import com.extralife.app.ui.theme.DarkMode
import com.extralife.app.ui.theme.LocalLook
import com.extralife.app.ui.theme.lookPreview

private fun lookName(l: AppLook) = when (l) {
    AppLook.NITIDO -> R.string.look_nitido
    AppLook.PAPEL -> R.string.look_papel
    AppLook.GRAFITO -> R.string.look_grafito
    AppLook.TERMINAL -> R.string.look_terminal
    AppLook.AURORA -> R.string.look_aurora
}

private fun lookDesc(l: AppLook) = when (l) {
    AppLook.NITIDO -> R.string.look_nitido_desc
    AppLook.PAPEL -> R.string.look_papel_desc
    AppLook.GRAFITO -> R.string.look_grafito_desc
    AppLook.TERMINAL -> R.string.look_terminal_desc
    AppLook.AURORA -> R.string.look_aurora_desc
}

/** Diseños con modo claro y oscuro (los otros tienen uno fijo). */
private fun hasBothModes(l: AppLook) = l == AppLook.NITIDO || l == AppLook.AURORA

/** Ajustes → Apariencia: tarjetas con una miniatura real de cada diseño y el modo claro/oscuro. */
@Composable
fun AppearanceSection(vm: MainViewModel, s: AppSettings, showTitle: Boolean = true) {
    val current = runCatching { AppLook.valueOf(s.look) }.getOrDefault(AppLook.NITIDO)
    val mode = runCatching { DarkMode.valueOf(s.darkMode) }.getOrDefault(DarkMode.SYSTEM)
    val dark = LocalLook.current.dark
    if (showTitle) SectionTitle(stringResource(R.string.set_appearance))
    LazyRow(contentPadding = PaddingValues(horizontal = 16.dp), horizontalArrangement = Arrangement.spacedBy(12.dp)) {
        items(AppLook.entries, key = { it.name }) { l ->
            LookTile(l, selected = l == current, dark = dark) { vm.updateSettings { it.copy(look = l.name) } }
        }
    }
    Text(stringResource(lookDesc(current)), Modifier.padding(horizontal = 16.dp, vertical = 8.dp),
        style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
    if (hasBothModes(current)) {
        val options = listOf(DarkMode.SYSTEM to R.string.mode_system, DarkMode.LIGHT to R.string.mode_light, DarkMode.DARK to R.string.mode_dark)
        SingleChoiceSegmentedButtonRow(Modifier.fillMaxWidth().padding(horizontal = 16.dp)) {
            options.forEachIndexed { i, (m, label) ->
                SegmentedButton(selected = mode == m, onClick = { vm.updateSettings { it.copy(darkMode = m.name) } },
                    shape = SegmentedButtonDefaults.itemShape(i, options.size)) { Text(stringResource(label)) }
            }
        }
    }
}

/** Miniatura de un diseño dibujada con sus propios colores, letra y forma de cuadrícula. */
@Composable
private fun LookTile(l: AppLook, selected: Boolean, dark: Boolean, onClick: () -> Unit) {
    val p = lookPreview(l, dark)
    val border by animateColorAsState(if (selected) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.outlineVariant, label = "b")
    Column(Modifier.width(112.dp).clickable(onClick = onClick)) {
        Box(
            Modifier.height(150.dp).fillMaxWidth().clip(RoundedCornerShape(14.dp))
                .border(if (selected) 3.dp else 1.dp, border, RoundedCornerShape(14.dp))
                .background(p.background).padding(10.dp)
        ) {
            Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                Text("Aa", style = TextStyle(fontFamily = p.family, fontWeight = FontWeight.Bold, fontSize = 22.sp, color = p.text))
                // Mini cuadrícula de fotos
                repeat(2) {
                    Row(horizontalArrangement = Arrangement.spacedBy(3.dp)) {
                        repeat(3) { Box(Modifier.size(26.dp).clip(RoundedCornerShape(p.corner / 3)).background(p.surface)) }
                    }
                }
                Box(Modifier.width(60.dp).height(14.dp).clip(CircleShape).background(p.accent))
            }
        }
        Text(stringResource(lookName(l)), Modifier.padding(top = 6.dp),
            style = MaterialTheme.typography.labelLarge,
            color = if (selected) MaterialTheme.colorScheme.primary else Color.Unspecified)
    }
}
