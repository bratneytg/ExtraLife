package com.extralife.app.ui.components

import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.foundation.background
import androidx.compose.foundation.gestures.detectVerticalDragGestures
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.grid.LazyGridState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.derivedStateOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.draw.shadow
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalHapticFeedback
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.dp
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import java.time.LocalDate
import java.time.format.DateTimeFormatter
import kotlin.math.roundToInt

/** Una sección de la línea temporal: índice de su cabecera en la cuadrícula y el mes que representa. */
data class TimelineSection(val index: Int, val month: LocalDate)

/**
 * Deslizador lateral para recorrer la galería por fechas, como el de Google Fotos.
 * Aparece al desplazarse, se arrastra por el borde derecho, muestra el mes y año bajo el dedo,
 * marca los años a lo largo de la pista y vibra al cambiar de mes.
 */
@Composable
fun DateScrubber(
    state: LazyGridState,
    sections: List<TimelineSection>,
    totalItems: Int,
    modifier: Modifier = Modifier,
) {
    if (sections.size < 2 || totalItems <= 0) return
    val scope = rememberCoroutineScope()
    val haptic = LocalHapticFeedback.current
    val density = LocalDensity.current
    val labelFmt = remember { DateTimeFormatter.ofPattern("LLL yyyy") }
    var dragging by remember { mutableStateOf(false) }
    var dragFraction by remember { mutableFloatStateOf(0f) }
    var visible by remember { mutableStateOf(false) }

    // Posición del pulgar según el primer elemento visible
    val scrollFraction by remember(totalItems) {
        derivedStateOf {
            val first = sections.first().index
            val span = (totalItems - 1 - first).coerceAtLeast(1)
            ((state.firstVisibleItemIndex - first).toFloat() / span).coerceIn(0f, 1f)
        }
    }
    val fraction = if (dragging) dragFraction else scrollFraction

    // Sección actual (la última cabecera antes del índice)
    fun sectionAt(f: Float): TimelineSection {
        val first = sections.first().index
        val target = first + (f * (totalItems - 1 - first)).roundToInt()
        var lo = 0; var hi = sections.lastIndex
        while (lo < hi) { val mid = (lo + hi + 1) / 2; if (sections[mid].index <= target) lo = mid else hi = mid - 1 }
        return sections[lo]
    }

    // Se muestra al desplazarse y se oculta 1,5 s después de parar
    LaunchedEffect(state.isScrollInProgress, dragging) {
        if (state.isScrollInProgress || dragging) visible = true
        else { delay(1500); visible = false }
    }
    val alpha by animateFloatAsState(if (visible) 1f else 0f, label = "scrubAlpha")

    BoxWithConstraints(modifier.fillMaxHeight().width(if (dragging) 220.dp else 40.dp)) {
        val thumbH = 44.dp
        val trackPx = with(density) { (maxHeight - thumbH).toPx() }.coerceAtLeast(1f)
        val thumbY = (fraction * trackPx).roundToInt()
        var lastMonth by remember { mutableStateOf<LocalDate?>(null) }

        fun jump(y: Float) {
            dragFraction = ((y - with(density) { thumbH.toPx() } / 2) / trackPx).coerceIn(0f, 1f)
            val sec = sectionAt(dragFraction)
            if (sec.month != lastMonth) {
                lastMonth = sec.month
                haptic.performHapticFeedback(HapticFeedbackType.TextHandleMove)
            }
            val first = sections.first().index
            val target = first + (dragFraction * (totalItems - 1 - first)).roundToInt()
            scope.launch { state.scrollToItem(target.coerceIn(0, totalItems - 1)) }
        }

        // Marcas de año en la pista (solo mientras se arrastra)
        if (dragging) {
            val years = remember(sections) {
                sections.groupBy { it.month.year }.map { (y, s) -> y to s.first() }
            }
            val first = sections.first().index
            val span = (totalItems - 1 - first).coerceAtLeast(1)
            years.forEach { (year, sec) ->
                val f = (sec.index - first).toFloat() / span
                val y = (f * trackPx).roundToInt() + with(density) { (thumbH / 2).roundToPx() } - with(density) { 9.dp.roundToPx() }
                Text(
                    "$year",
                    Modifier.align(Alignment.TopEnd).offset { IntOffset(-with(density) { 46.dp.roundToPx() }, y) }
                        .background(MaterialTheme.colorScheme.surfaceContainerHigh.copy(alpha = .85f), RoundedCornerShape(6.dp))
                        .padding(horizontal = 6.dp, vertical = 1.dp),
                    style = MaterialTheme.typography.labelSmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }
        }

        // Etiqueta del mes bajo el dedo
        AnimatedVisibility(
            dragging, Modifier.align(Alignment.TopEnd).offset { IntOffset(-with(density) { 56.dp.roundToPx() }, thumbY + with(density) { 6.dp.roundToPx() }) },
            enter = fadeIn(), exit = fadeOut(),
        ) {
            Text(
                sectionAt(fraction).month.format(labelFmt).replaceFirstChar { it.titlecase() },
                Modifier.shadow(6.dp, RoundedCornerShape(16.dp))
                    .background(MaterialTheme.colorScheme.primaryContainer, RoundedCornerShape(16.dp))
                    .padding(horizontal = 14.dp, vertical = 6.dp),
                style = MaterialTheme.typography.titleSmall,
                color = MaterialTheme.colorScheme.onPrimaryContainer,
            )
        }

        // Pulgar: zona de toque de 40 dp en el borde derecho
        Box(
            Modifier.align(Alignment.TopEnd).width(40.dp).fillMaxHeight().alpha(alpha)
                .then(if (!visible && !dragging) Modifier else Modifier.pointerInput(sections, totalItems) {
                    detectVerticalDragGestures(
                        onDragStart = { o -> dragging = true; lastMonth = null; jump(o.y) },
                        onDragEnd = { dragging = false },
                        onDragCancel = { dragging = false },
                        onVerticalDrag = { change, _ -> if (dragging) { change.consume(); jump(change.position.y) } },
                    )
                }),
        ) {
            Box(
                Modifier.align(Alignment.TopEnd).offset { IntOffset(0, thumbY) }.padding(end = 4.dp).size(width = 26.dp, height = thumbH)
                    .shadow(4.dp, RoundedCornerShape(topStart = 22.dp, bottomStart = 22.dp, topEnd = 8.dp, bottomEnd = 8.dp))
                    .background(MaterialTheme.colorScheme.surfaceContainerHighest,
                        RoundedCornerShape(topStart = 22.dp, bottomStart = 22.dp, topEnd = 8.dp, bottomEnd = 8.dp)),
                contentAlignment = Alignment.Center,
            ) {
                Text("⇅", style = MaterialTheme.typography.labelLarge, color = MaterialTheme.colorScheme.onSurfaceVariant)
            }
        }
    }
}
