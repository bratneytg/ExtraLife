package com.extralife.app.ui.theme

import androidx.compose.animation.core.CubicBezierEasing
import androidx.compose.animation.core.Spring
import androidx.compose.animation.core.spring
import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Shapes
import androidx.compose.material3.Typography
import androidx.compose.material3.darkColorScheme
import androidx.compose.material3.lightColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.Immutable
import androidx.compose.runtime.staticCompositionLocalOf
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp

/** Paleta de marca: medianoche (violeta), magenta y oro, la misma del icono del baúl. */
object Brand {
    val Midnight = Color(0xFF1A1048)
    val Violet = Color(0xFF6C3BFF)
    val VioletSoft = Color(0xFFB9A3FF)
    val Magenta = Color(0xFFE0337E)
    val Gold = Color(0xFFFFC940)
    val Amber = Color(0xFFFF8A3D)
    val Sky = Color(0xFF7FE3FF)

    /** Degradado principal (botones, héroes, progreso). */
    val gradient = Brush.linearGradient(listOf(Violet, Magenta, Amber))
    val goldGradient = Brush.linearGradient(listOf(Color(0xFFFFF1B0), Gold, Color(0xFFE09A12)))
    val nightGradient = Brush.verticalGradient(listOf(Midnight, Color(0xFF2A1670), Color(0xFF4B1FB8)))
}

/** Curvas y muelles de movimiento coherentes en toda la app (Material 3 «emphasized»). */
object Motion {
    val Emphasized = CubicBezierEasing(0.2f, 0f, 0f, 1f)
    val EmphasizedDecelerate = CubicBezierEasing(0.05f, 0.7f, 0.1f, 1f)
    val EmphasizedAccelerate = CubicBezierEasing(0.3f, 0f, 0.8f, 0.15f)
    const val DURATION = 380
    fun <T> bouncy() = spring<T>(dampingRatio = Spring.DampingRatioMediumBouncy, stiffness = Spring.StiffnessMediumLow)
    fun <T> snappy() = spring<T>(dampingRatio = Spring.DampingRatioNoBouncy, stiffness = Spring.StiffnessMedium)
}

@Immutable
data class ExtraColors(val heroBrush: Brush, val glassBorder: Color, val glass: Color, val success: Color)

val LocalExtraColors = staticCompositionLocalOf {
    ExtraColors(Brand.gradient, Color.White.copy(alpha = .15f), Color.White.copy(alpha = .7f), Color(0xFF2EB67D))
}

private val Light = lightColorScheme(
    primary = Brand.Violet, onPrimary = Color.White,
    primaryContainer = Color(0xFFE9E0FF), onPrimaryContainer = Color(0xFF22005D),
    secondary = Color(0xFF8A2B5E), onSecondary = Color.White,
    secondaryContainer = Color(0xFFFFD9EC), onSecondaryContainer = Color(0xFF3B0724),
    tertiary = Brand.Magenta, onTertiary = Color.White,
    tertiaryContainer = Color(0xFFFFD9E4), onTertiaryContainer = Color(0xFF3E0021),
    background = Color(0xFFFBF8FF), onBackground = Color(0xFF1B1630),
    surface = Color(0xFFFBF8FF), onSurface = Color(0xFF1B1630),
    surfaceVariant = Color(0xFFE8E2F5), onSurfaceVariant = Color(0xFF4A4459),
    surfaceContainerLowest = Color.White, surfaceContainerLow = Color(0xFFF6F1FF),
    surfaceContainer = Color(0xFFF0EAFB), surfaceContainerHigh = Color(0xFFEAE4F6), surfaceContainerHighest = Color(0xFFE4DEF0),
    outline = Color(0xFF7B7490), outlineVariant = Color(0xFFCCC4DC),
)

private val Dark = darkColorScheme(
    primary = Brand.VioletSoft, onPrimary = Color(0xFF2B0A73),
    primaryContainer = Color(0xFF4720B8), onPrimaryContainer = Color(0xFFE9E0FF),
    secondary = Color(0xFFFFB0CF), onSecondary = Color(0xFF5E1133),
    secondaryContainer = Color(0xFF4A2463), onSecondaryContainer = Color(0xFFFFD9EC),
    tertiary = Color(0xFFFF9EC4), onTertiary = Color(0xFF5E1133),
    tertiaryContainer = Color(0xFF8A1F52), onTertiaryContainer = Color(0xFFFFD9E4),
    background = Color(0xFF0D0A1A), onBackground = Color(0xFFE8E1F5),
    surface = Color(0xFF0D0A1A), onSurface = Color(0xFFE8E1F5),
    surfaceVariant = Color(0xFF2A2440), onSurfaceVariant = Color(0xFFCAC3DB),
    surfaceContainerLowest = Color(0xFF08060F), surfaceContainerLow = Color(0xFF15112A),
    surfaceContainer = Color(0xFF1A1532), surfaceContainerHigh = Color(0xFF231D3D), surfaceContainerHighest = Color(0xFF2D2648),
    outline = Color(0xFF948DA8), outlineVariant = Color(0xFF443D5A),
)

private val BaseTypography = Typography()
private val AppTypography = Typography(
    displaySmall = BaseTypography.displaySmall.copy(fontWeight = FontWeight.Bold, letterSpacing = (-0.5).sp),
    headlineLarge = BaseTypography.headlineLarge.copy(fontWeight = FontWeight.Bold, letterSpacing = (-0.5).sp),
    headlineMedium = BaseTypography.headlineMedium.copy(fontWeight = FontWeight.Bold, letterSpacing = (-0.25).sp),
    headlineSmall = BaseTypography.headlineSmall.copy(fontWeight = FontWeight.SemiBold),
    titleLarge = BaseTypography.titleLarge.copy(fontWeight = FontWeight.SemiBold),
    titleMedium = BaseTypography.titleMedium.copy(fontWeight = FontWeight.SemiBold),
    labelLarge = BaseTypography.labelLarge.copy(fontWeight = FontWeight.SemiBold, letterSpacing = 0.2.sp),
    bodyLarge = BaseTypography.bodyLarge,
    bodyMedium = BaseTypography.bodyMedium,
    bodySmall = BaseTypography.bodySmall,
    labelSmall = BaseTypography.labelSmall.copy(fontWeight = FontWeight.Medium),
)

private val AppShapes = Shapes(
    extraSmall = RoundedCornerShape(8.dp),
    small = RoundedCornerShape(12.dp),
    medium = RoundedCornerShape(18.dp),
    large = RoundedCornerShape(26.dp),
    extraLarge = RoundedCornerShape(34.dp),
)

/** Tema de marca con modo oscuro automático (el oscuro es «medianoche», muy profundo, para lucir las fotos). */
@Composable
fun ExtraLifeTheme(dark: Boolean = isSystemInDarkTheme(), content: @Composable () -> Unit) {
    val extra = if (dark) ExtraColors(Brand.gradient, Color.White.copy(alpha = .10f), Color(0xFF15112A).copy(alpha = .78f), Color(0xFF5BD69A))
    else ExtraColors(Brand.gradient, Color.Black.copy(alpha = .06f), Color.White.copy(alpha = .82f), Color(0xFF1E9E63))
    androidx.compose.runtime.CompositionLocalProvider(LocalExtraColors provides extra) {
        val scheme = if (dark) Dark else Light
        MaterialTheme(colorScheme = scheme, typography = AppTypography, shapes = AppShapes) {
            // Color de texto por defecto fuera de Surface (cabeceras de la galería, etc.)
            androidx.compose.runtime.CompositionLocalProvider(androidx.compose.material3.LocalContentColor provides scheme.onBackground, content = content)
        }
    }
}

@Suppress("unused")
val GradientTextStyle = TextStyle(brush = Brand.gradient)
