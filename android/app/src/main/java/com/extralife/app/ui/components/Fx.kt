package com.extralife.app.ui.components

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
import com.extralife.app.ui.theme.LocalExtraColors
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

/** Botón principal con el degradado de marca. */
@Composable
fun GradientButton(text: String, onClick: () -> Unit, modifier: Modifier = Modifier, enabled: Boolean = true, icon: ImageVector? = null) {
    val interaction = remember { MutableInteractionSource() }
    val alpha by animateFloatAsState(if (enabled) 1f else .45f, label = "alpha")
    Row(
        modifier
            .pressScale(interaction)
            .graphicsLayer { this.alpha = alpha }
            .shadow(if (enabled) 14.dp else 0.dp, CircleShape, ambientColor = Brand.Magenta, spotColor = Brand.Violet)
            .clip(CircleShape)
            .background(Brand.gradient)
            .clickable(interaction, indication = androidx.compose.material3.ripple(color = Color.White), enabled = enabled, onClick = onClick)
            .padding(horizontal = 26.dp, vertical = 15.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.Center,
    ) {
        icon?.let { Icon(it, null, tint = Color.White, modifier = Modifier.size(20.dp)); Spacer(Modifier.width(10.dp)) }
        Text(text, color = Color.White, style = MaterialTheme.typography.labelLarge)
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
    Box(modifier.size(size * 1.35f), contentAlignment = Alignment.Center) {
        // Halo cálido
        Canvas(Modifier.fillMaxSize()) {
            drawCircle(
                Brush.radialGradient(listOf(Brand.Gold.copy(alpha = .55f * glow), Brand.Magenta.copy(alpha = .18f * glow), Color.Transparent)),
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
                sparkle(p, (4f + 4f * a) * density, Color.White.copy(alpha = a))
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
    val extra = LocalExtraColors.current
    Row(
        modifier
            .navigationBarsPadding()
            .padding(horizontal = 20.dp, vertical = 10.dp)
            .shadow(20.dp, CircleShape, spotColor = Color.Black.copy(alpha = .35f))
            .clip(CircleShape)
            .background(MaterialTheme.colorScheme.surfaceContainerHigh.copy(alpha = .96f))
            .border(1.dp, extra.glassBorder, CircleShape)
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

/** Píldora de transferencia en curso, con anillo de degradado que gira. */
@Composable
fun TransferPill(text: String, onClick: () -> Unit, modifier: Modifier = Modifier) {
    val t = rememberInfiniteTransition(label = "pill")
    val rot by t.animateFloat(0f, 360f, infiniteRepeatable(tween(1400, easing = LinearEasing)), label = "rot")
    Row(
        modifier
            .shadow(16.dp, CircleShape, spotColor = Brand.Violet)
            .clip(CircleShape)
            .background(MaterialTheme.colorScheme.surfaceContainerHighest)
            .clickable(onClick = onClick)
            .padding(start = 10.dp, end = 18.dp, top = 8.dp, bottom = 8.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Canvas(Modifier.size(24.dp)) {
            rotate(rot) {
                drawArc(Brush.sweepGradient(listOf(Color.Transparent, Brand.Violet, Brand.Magenta, Brand.Gold)), 0f, 300f, false,
                    style = Stroke(3.dp.toPx(), cap = androidx.compose.ui.graphics.StrokeCap.Round))
            }
        }
        Spacer(Modifier.width(10.dp))
        AnimatedContent(text, transitionSpec = { fadeIn(tween(220)) togetherWith fadeOut(tween(120)) }, label = "pillText") {
            Text(it, style = MaterialTheme.typography.labelLarge, color = MaterialTheme.colorScheme.onSurface, maxLines = 1)
        }
    }
}

/** Tarjeta con borde/fondo de degradado sutil. */
@Composable
fun GlowCard(modifier: Modifier = Modifier, content: @Composable BoxScope.() -> Unit) {
    val shape = MaterialTheme.shapes.large
    Box(
        modifier
            .clip(shape)
            .background(MaterialTheme.colorScheme.surfaceContainerLow)
            .drawBehind {
                drawRect(Brush.linearGradient(listOf(Brand.Violet.copy(alpha = .16f), Brand.Magenta.copy(alpha = .10f), Brand.Amber.copy(alpha = .12f))))
            }
            .border(1.dp, Brush.linearGradient(listOf(Brand.Violet.copy(alpha = .5f), Brand.Magenta.copy(alpha = .3f), Brand.Gold.copy(alpha = .5f))), shape)
            .padding(18.dp),
        content = content,
    )
}

@Suppress("unused")
@Composable
fun VerticalSpace(h: Dp) = Spacer(Modifier.height(h))
