package com.extralife.app.ui.components

import androidx.compose.material.icons.filled.Pause
import androidx.compose.material.icons.filled.PlayArrow
import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.core.FastOutSlowInEasing
import androidx.compose.animation.core.LinearEasing
import androidx.compose.animation.core.RepeatMode
import androidx.compose.animation.core.animateFloat
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.infiniteRepeatable
import androidx.compose.animation.core.rememberInfiniteTransition
import androidx.compose.animation.core.tween
import androidx.compose.animation.expandHorizontally
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.shrinkHorizontally
import androidx.compose.animation.togetherWith
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.interaction.collectIsPressedAsState
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxScope
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.composed
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.draw.shadow
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.drawscope.rotate
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import com.extralife.app.R
import com.extralife.app.ui.theme.Brand
import com.extralife.app.ui.theme.LocalLook
import com.extralife.app.ui.theme.NavStyle
import androidx.compose.foundation.layout.fillMaxWidth
import com.extralife.app.ui.theme.Motion
import kotlin.math.PI
import kotlin.math.cos
import kotlin.math.sin

/** Escala suave al pulsar (muelle), aplicada en la capa gráfica: no recompone el contenido. */
fun Modifier.pressScale(interaction: MutableInteractionSource, pressed: Float = 0.94f): Modifier = composed {
    val isPressed by interaction.collectIsPressedAsState()
    val scale by animateFloatAsState(if (isPressed) pressed else 1f, Motion.bouncy(), label = "press")
    graphicsLayer { scaleX = scale; scaleY = scale }
}

/** Botón principal: degradado en «Aurora»; color sólido de acento en los demás diseños. */
@Composable
fun GradientButton(text: String, onClick: () -> Unit, modifier: Modifier = Modifier, enabled: Boolean = true, icon: ImageVector? = null) {
    val look = LocalLook.current
    val interaction = remember { MutableInteractionSource() }
    val alpha by animateFloatAsState(if (enabled) 1f else .45f, label = "alpha")
    val shape = look.buttonShape
    val label = if (look.uppercaseTitles) text.uppercase() else text
    Row(
        modifier
            .pressScale(interaction, .96f)
            .graphicsLayer { this.alpha = alpha }
            .then(if (look.buttonBrush != null && enabled) Modifier.shadow(14.dp, shape, ambientColor = Brand.Magenta, spotColor = Brand.Violet) else Modifier)
            .clip(shape)
            .then(if (look.buttonBrush != null) Modifier.background(look.buttonBrush) else Modifier.background(look.accent))
            .clickable(interaction, indication = androidx.compose.material3.ripple(color = look.onAccent), enabled = enabled, onClick = onClick)
            .padding(horizontal = 24.dp, vertical = 14.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.Center,
    ) {
        icon?.let { Icon(it, null, tint = look.onAccent, modifier = Modifier.size(20.dp)); Spacer(Modifier.width(10.dp)) }
        Text(label, color = look.onAccent, style = MaterialTheme.typography.labelLarge)
    }
}

/**
 * Baúl del icono, vivo: flota suavemente, el halo late y los destellos parpadean.
 * Todo se anima en la capa gráfica / dibujo, sin recomponer (60 fps).
 */
@Composable
fun ChestHero(size: Dp, modifier: Modifier = Modifier, framed: Boolean = true) {
    val t = rememberInfiniteTransition(label = "chest")
    val float by t.animateFloat(0f, 1f, infiniteRepeatable(tween(3200, easing = FastOutSlowInEasing), RepeatMode.Reverse), label = "float")
    val glow by t.animateFloat(.55f, 1f, infiniteRepeatable(tween(2200, easing = FastOutSlowInEasing), RepeatMode.Reverse), label = "glow")
    val twinkle by t.animateFloat(0f, 1f, infiniteRepeatable(tween(2600, easing = LinearEasing)), label = "twinkle")
    val look = LocalLook.current
    val haloA = if (look.aurora) Brand.Gold else look.accent
    val haloB = if (look.aurora) Brand.Magenta else look.accent
    val sparkleColor = if (look.dark) Color.White else look.accent
    Box(modifier.size(size * 1.35f), contentAlignment = Alignment.Center) {
        // Halo cálido
        Canvas(Modifier.fillMaxSize()) {
            drawCircle(
                Brush.radialGradient(listOf(haloA.copy(alpha = (if (look.aurora) .55f else .18f) * glow), haloB.copy(alpha = .08f * glow), Color.Transparent)),
                radius = this.size.minDimension / 2f,
            )
        }
        Box(
            Modifier
                .size(size)
                .graphicsLayer {
                    translationY = (float - .5f) * 14.dp.toPx()
                    rotationZ = (float - .5f) * 3f
                }
                .then(if (framed) Modifier.shadow(24.dp, RoundedCornerShape(size * .28f), spotColor = Brand.Violet).clip(RoundedCornerShape(size * .28f)) else Modifier)
        ) {
            if (framed) Image(painterResource(R.drawable.ic_launcher_background), null, Modifier.fillMaxSize())
            Image(painterResource(R.drawable.ic_launcher_foreground), null, Modifier.fillMaxSize().graphicsLayer { scaleX = 1.3f; scaleY = 1.3f })
        }
        // Destellos que orbitan y parpadean
        Canvas(Modifier.fillMaxSize()) {
            val c = center
            val r = this.size.minDimension * .46f
            repeat(5) { i ->
                val phase = (twinkle + i / 5f) % 1f
                val angle = (phase * 2 * PI + i).toFloat()
                val a = sin(phase * PI).toFloat()
                val p = Offset(c.x + cos(angle) * r, c.y + sin(angle) * r * .8f)
                sparkle(p, (4f + 4f * a) * density, sparkleColor.copy(alpha = a))
            }
        }
    }
}

private fun androidx.compose.ui.graphics.drawscope.DrawScope.sparkle(p: Offset, s: Float, color: Color) {
    val path = Path().apply {
        moveTo(p.x, p.y - s); lineTo(p.x + s * .28f, p.y - s * .28f); lineTo(p.x + s, p.y)
        lineTo(p.x + s * .28f, p.y + s * .28f); lineTo(p.x, p.y + s); lineTo(p.x - s * .28f, p.y + s * .28f)
        lineTo(p.x - s, p.y); lineTo(p.x - s * .28f, p.y - s * .28f); close()
    }
    drawPath(path, color)
}

/** Fondo «aurora»: tres manchas de luz de la marca que derivan lentamente. Un solo Canvas. */
@Composable
fun AuroraBackground(modifier: Modifier = Modifier, intensity: Float = 1f, content: @Composable BoxScope.() -> Unit = {}) {
    if (!LocalLook.current.aurora) { Box(modifier, content = content); return }
    val t = rememberInfiniteTransition(label = "aurora")
    val a by t.animateFloat(0f, 1f, infiniteRepeatable(tween(14000, easing = LinearEasing)), label = "a")
    Box(modifier.drawBehind {
        val w = size.width; val h = size.height
        val blobs = listOf(
            Triple(Brand.Violet, .25f, 0f), Triple(Brand.Magenta, .8f, 2.1f), Triple(Brand.Amber, .5f, 4.2f),
        )
        blobs.forEach { (color, x, ph) ->
            val ang = (a * 2 * PI + ph).toFloat()
            val center = Offset(w * (x + .12f * cos(ang)), h * (.32f + .14f * sin(ang * 1.3f)))
            drawCircle(Brush.radialGradient(listOf(color.copy(alpha = .38f * intensity), Color.Transparent), center, w * .7f), w * .7f, center)
        }
    }, content = content)
}

data class NavItem(val route: String, val label: String, val icon: ImageVector)

/** Barra de navegación flotante tipo «píldora»: la etiqueta del elegido se despliega con un muelle. */
@Composable
fun FloatingNavBar(items: List<NavItem>, current: String?, onSelect: (String) -> Unit, modifier: Modifier = Modifier) {
    val look = LocalLook.current
    if (look.navStyle == NavStyle.TAB_BAR) { TabBar(items, current, onSelect, modifier); return }
    val border = MaterialTheme.colorScheme.outlineVariant
    Row(
        modifier
            .navigationBarsPadding()
            .padding(horizontal = 20.dp, vertical = 10.dp)
            .shadow(20.dp, CircleShape, spotColor = Color.Black.copy(alpha = .35f))
            .clip(CircleShape)
            .background(MaterialTheme.colorScheme.surfaceContainerHigh.copy(alpha = .96f))
            .border(1.dp, border, CircleShape)
            .padding(6.dp),
        horizontalArrangement = Arrangement.spacedBy(4.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        items.forEach { item ->
            val selected = item.route == current
            val bg by animateColorAsState(if (selected) MaterialTheme.colorScheme.primaryContainer else Color.Transparent, label = "bg")
            val fg by animateColorAsState(if (selected) MaterialTheme.colorScheme.onPrimaryContainer else MaterialTheme.colorScheme.onSurfaceVariant, label = "fg")
            val interaction = remember { MutableInteractionSource() }
            Row(
                Modifier
                    .pressScale(interaction, .9f)
                    .clip(CircleShape)
                    .background(bg)
                    .clickable(interaction, indication = null) { onSelect(item.route) }
                    .padding(horizontal = 16.dp, vertical = 11.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Icon(item.icon, item.label, tint = fg, modifier = Modifier.size(22.dp))
                AnimatedVisibility(selected, enter = fadeIn() + expandHorizontally(Motion.bouncy()), exit = fadeOut() + shrinkHorizontally(Motion.snappy())) {
                    Text(item.label, color = fg, style = MaterialTheme.typography.labelLarge, modifier = Modifier.padding(start = 8.dp), maxLines = 1)
                }
            }
        }
    }
}

/** Barra de pestañas clásica (estilo iOS): ancho completo, línea fina arriba, icono y etiqueta debajo. */
@Composable
private fun TabBar(items: List<NavItem>, current: String?, onSelect: (String) -> Unit, modifier: Modifier) {
    val look = LocalLook.current
    val cs = MaterialTheme.colorScheme
    androidx.compose.foundation.layout.Column(
        modifier.fillMaxWidth().background(cs.background.copy(alpha = .94f))
    ) {
        androidx.compose.foundation.layout.Box(Modifier.fillMaxWidth().height(0.5.dp).background(cs.outline))
        Row(Modifier.fillMaxWidth().navigationBarsPadding().padding(top = 6.dp, bottom = 4.dp)) {
            items.forEach { item ->
                val selected = item.route == current
                val color by animateColorAsState(if (selected) look.accent else cs.onSurfaceVariant, label = "tab")
                val interaction = remember { MutableInteractionSource() }
                androidx.compose.foundation.layout.Column(
                    Modifier.weight(1f).pressScale(interaction, .9f).clickable(interaction, indication = null) { onSelect(item.route) },
                    horizontalAlignment = Alignment.CenterHorizontally,
                ) {
                    Icon(item.icon, item.label, tint = color, modifier = Modifier.size(25.dp))
                    Text(if (look.uppercaseTitles) item.label.uppercase() else item.label, color = color,
                        style = MaterialTheme.typography.labelSmall, maxLines = 1)
                }
            }
        }
    }
}

/** Píldora de transferencia en curso, con anillo de degradado que gira. */
@Composable
fun TransferPill(text: String, onClick: () -> Unit, modifier: Modifier = Modifier, paused: Boolean = false, onTogglePause: (() -> Unit)? = null) {
    val t = rememberInfiniteTransition(label = "pill")
    val rot by t.animateFloat(0f, 360f, infiniteRepeatable(tween(1400, easing = LinearEasing)), label = "rot")
    val accent = LocalLook.current.accent
    Row(
        modifier
            .shadow(12.dp, CircleShape)
            .clip(CircleShape)
            .background(MaterialTheme.colorScheme.surfaceContainerHighest)
            .clickable(onClick = onClick)
            .padding(start = 10.dp, end = if (onTogglePause != null) 6.dp else 18.dp, top = 8.dp, bottom = 8.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Canvas(Modifier.size(24.dp)) {
            if (paused) {
                // En pausa: dos barras quietas en lugar del arco que gira
                val w = 3.dp.toPx(); val h = size.height * .55f; val top = (size.height - h) / 2
                drawRoundRect(accent, androidx.compose.ui.geometry.Offset(size.width * .3f, top), androidx.compose.ui.geometry.Size(w, h),
                    androidx.compose.ui.geometry.CornerRadius(w / 2))
                drawRoundRect(accent, androidx.compose.ui.geometry.Offset(size.width * .6f, top), androidx.compose.ui.geometry.Size(w, h),
                    androidx.compose.ui.geometry.CornerRadius(w / 2))
                return@Canvas
            }
            rotate(rot) {
                drawArc(Brush.sweepGradient(listOf(Color.Transparent, accent, accent)), 0f, 300f, false,
                    style = Stroke(3.dp.toPx(), cap = androidx.compose.ui.graphics.StrokeCap.Round))
            }
        }
        Spacer(Modifier.width(10.dp))
        AnimatedContent(text, transitionSpec = { fadeIn(tween(220)) togetherWith fadeOut(tween(120)) }, label = "pillText") {
            Text(it, style = MaterialTheme.typography.labelLarge, color = MaterialTheme.colorScheme.onSurface, maxLines = 1)
        }
        if (onTogglePause != null) {
            Spacer(Modifier.width(6.dp))
            Box(Modifier.size(36.dp).clip(CircleShape).background(accent.copy(alpha = .15f)).clickable(onClick = onTogglePause),
                contentAlignment = Alignment.Center) {
                androidx.compose.material3.Icon(
                    if (paused) androidx.compose.material.icons.Icons.Filled.PlayArrow else androidx.compose.material.icons.Icons.Filled.Pause,
                    contentDescription = androidx.compose.ui.res.stringResource(if (paused) com.extralife.app.R.string.resume else com.extralife.app.R.string.pause),
                    tint = accent, modifier = Modifier.size(20.dp))
            }
        }
    }
}

/** Tarjeta: con brillo de degradado en «Aurora»; plana y agrupada (estilo iOS) en los demás. */
@Composable
fun GlowCard(modifier: Modifier = Modifier, content: @Composable BoxScope.() -> Unit) {
    val look = LocalLook.current
    val shape = MaterialTheme.shapes.large
    val cs = MaterialTheme.colorScheme
    Box(
        modifier
            .clip(shape)
            .background(cs.surfaceContainerLow)
            .then(if (look.glowCards) Modifier
                .drawBehind { drawRect(Brush.linearGradient(listOf(Brand.Violet.copy(alpha = .16f), Brand.Magenta.copy(alpha = .10f), Brand.Amber.copy(alpha = .12f)))) }
                .border(1.dp, Brush.linearGradient(listOf(Brand.Violet.copy(alpha = .5f), Brand.Magenta.copy(alpha = .3f), Brand.Gold.copy(alpha = .5f))), shape)
            else if (look.id == com.extralife.app.ui.theme.AppLook.TERMINAL || look.id == com.extralife.app.ui.theme.AppLook.PAPEL) Modifier.border(1.dp, cs.outline, shape)
            else Modifier)
            .padding(16.dp),
        content = content,
    )
}

@Suppress("unused")
@Composable
fun VerticalSpace(h: Dp) = Spacer(Modifier.height(h))
