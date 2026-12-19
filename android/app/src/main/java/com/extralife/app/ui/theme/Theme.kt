package com.extralife.app.ui.theme

import androidx.compose.animation.core.CubicBezierEasing
import androidx.compose.animation.core.Spring
import androidx.compose.animation.core.spring
import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.ColorScheme
import androidx.compose.material3.LocalContentColor
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Shapes
import androidx.compose.material3.Typography
import androidx.compose.material3.darkColorScheme
import androidx.compose.material3.lightColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.Immutable
import androidx.compose.runtime.staticCompositionLocalOf
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp

/** Colores del icono (baúl). Solo los usa el diseño «Aurora». */
object Brand {
    val Midnight = Color(0xFF1A1048)
    val Violet = Color(0xFF6C3BFF)
    val VioletSoft = Color(0xFFB9A3FF)
    val Magenta = Color(0xFFE0337E)
    val Gold = Color(0xFFFFC940)
    val Amber = Color(0xFFFF8A3D)
    val Sky = Color(0xFF7FE3FF)
    val gradient = Brush.linearGradient(listOf(Violet, Magenta, Amber))
    val goldGradient = Brush.linearGradient(listOf(Color(0xFFFFF1B0), Gold, Color(0xFFE09A12)))
}

/** Curvas y muelles de movimiento comunes. */
object Motion {
    val Emphasized = CubicBezierEasing(0.2f, 0f, 0f, 1f)
    val EmphasizedDecelerate = CubicBezierEasing(0.05f, 0.7f, 0.1f, 1f)
    val EmphasizedAccelerate = CubicBezierEasing(0.3f, 0f, 0.8f, 0.15f)
    const val DURATION = 380
    fun <T> bouncy() = spring<T>(dampingRatio = Spring.DampingRatioMediumBouncy, stiffness = Spring.StiffnessMediumLow)
    fun <T> snappy() = spring<T>(dampingRatio = Spring.DampingRatioNoBouncy, stiffness = Spring.StiffnessMedium)
}

/** Diseños disponibles. Cada uno cambia colores, letra, formas, cuadrícula, barra de navegación y efectos. */
enum class AppLook { NITIDO, PAPEL, GRAFITO, TERMINAL, AURORA }

/** Claro / oscuro: seguir al sistema o fijarlo (los diseños de un solo modo lo ignoran). */
enum class DarkMode { SYSTEM, LIGHT, DARK }

enum class NavStyle { TAB_BAR, FLOATING }

/** Todo lo que distingue a un diseño, más allá del esquema de color de Material. */
@Immutable
data class LookSpec(
    val id: AppLook,
    val dark: Boolean,
    /** Botón principal: degradado (Aurora) o color sólido de acento. */
    val buttonBrush: Brush?,
    val buttonShape: RoundedCornerShape,
    /** Texto destacado (títulos héroe, contadores): degradado o color plano. */
    val highlightBrush: Brush?,
    val aurora: Boolean,
    val glowCards: Boolean,
    val navStyle: NavStyle,
    val gridSpacing: Dp,
    val cellCorner: Dp,
    /** Marco tipo foto impresa alrededor de cada miniatura (Papel). */
    val cellFrame: Dp,
    val cellFrameColor: Color,
    val uppercaseTitles: Boolean,
    val accent: Color,
    val onAccent: Color,
)

val LocalLook = staticCompositionLocalOf {
    LookSpec(AppLook.NITIDO, false, null, RoundedCornerShape(12.dp), null, false, false, NavStyle.TAB_BAR,
        2.dp, 0.dp, 0.dp, Color.Transparent, false, Color(0xFF007AFF), Color.White)
}

// ---------------------------------------------------------------- Nítido (estilo Fotos de iPhone)
private val NitidoLight = lightColorScheme(
    primary = Color(0xFF007AFF), onPrimary = Color.White,
    primaryContainer = Color(0xFFE5F0FF), onPrimaryContainer = Color(0xFF00316B),
    secondary = Color(0xFF8E8E93), onSecondary = Color.White,
    secondaryContainer = Color(0xFFE5E5EA), onSecondaryContainer = Color(0xFF1C1C1E),
    tertiary = Color(0xFF34C759), onTertiary = Color.White,
    background = Color.White, onBackground = Color.Black,
    surface = Color.White, onSurface = Color.Black,
    surfaceVariant = Color(0xFFF2F2F7), onSurfaceVariant = Color(0xFF8E8E93),
    surfaceContainerLowest = Color.White, surfaceContainerLow = Color(0xFFF2F2F7),
    surfaceContainer = Color(0xFFF2F2F7), surfaceContainerHigh = Color(0xFFE5E5EA), surfaceContainerHighest = Color(0xFFD1D1D6),
    outline = Color(0xFFC6C6C8), outlineVariant = Color(0xFFE5E5EA), error = Color(0xFFFF3B30),
)
private val NitidoDark = darkColorScheme(
    primary = Color(0xFF0A84FF), onPrimary = Color.White,
    primaryContainer = Color(0xFF0B2A4D), onPrimaryContainer = Color(0xFFD6E8FF),
    secondary = Color(0xFF8E8E93), onSecondary = Color.Black,
    secondaryContainer = Color(0xFF3A3A3C), onSecondaryContainer = Color.White,
    tertiary = Color(0xFF30D158), onTertiary = Color.Black,
    background = Color.Black, onBackground = Color.White,
    surface = Color.Black, onSurface = Color.White,
    surfaceVariant = Color(0xFF1C1C1E), onSurfaceVariant = Color(0xFF8E8E93),
    surfaceContainerLowest = Color.Black, surfaceContainerLow = Color(0xFF1C1C1E),
    surfaceContainer = Color(0xFF1C1C1E), surfaceContainerHigh = Color(0xFF2C2C2E), surfaceContainerHighest = Color(0xFF3A3A3C),
    outline = Color(0xFF38383A), outlineVariant = Color(0xFF2C2C2E), error = Color(0xFFFF453A),
)

// ---------------------------------------------------------------- Papel (álbum impreso)
private val PapelScheme = lightColorScheme(
    primary = Color(0xFF1F3A5F), onPrimary = Color(0xFFFBF7EF),
    primaryContainer = Color(0xFFDCE3EC), onPrimaryContainer = Color(0xFF0E1E33),
    secondary = Color(0xFF6B6157), onSecondary = Color.White,
    secondaryContainer = Color(0xFFE9E1D2), onSecondaryContainer = Color(0xFF2B2623),
    tertiary = Color(0xFF3F6B4E), onTertiary = Color.White,
    background = Color(0xFFF6F1E7), onBackground = Color(0xFF2B2623),
    surface = Color(0xFFF6F1E7), onSurface = Color(0xFF2B2623),
    surfaceVariant = Color(0xFFEDE5D6), onSurfaceVariant = Color(0xFF6B6157),
    surfaceContainerLowest = Color(0xFFFBF7EF), surfaceContainerLow = Color(0xFFF1EADC),
    surfaceContainer = Color(0xFFEDE5D6), surfaceContainerHigh = Color(0xFFE6DCCA), surfaceContainerHighest = Color(0xFFDDD1BC),
    outline = Color(0xFFB5A994), outlineVariant = Color(0xFFDDD1BC),
)

// ---------------------------------------------------------------- Grafito (OLED, monocromo)
private val GrafitoScheme = darkColorScheme(
    primary = Color.White, onPrimary = Color.Black,
    primaryContainer = Color(0xFF2A2A2A), onPrimaryContainer = Color.White,
    secondary = Color(0xFFA0A0A0), onSecondary = Color.Black,
    secondaryContainer = Color(0xFF262626), onSecondaryContainer = Color.White,
    tertiary = Color(0xFFD0D0D0), onTertiary = Color.Black,
    background = Color.Black, onBackground = Color(0xFFF2F2F2),
    surface = Color.Black, onSurface = Color(0xFFF2F2F2),
    surfaceVariant = Color(0xFF141414), onSurfaceVariant = Color(0xFF8A8A8A),
    surfaceContainerLowest = Color.Black, surfaceContainerLow = Color(0xFF0E0E0E),
    surfaceContainer = Color(0xFF141414), surfaceContainerHigh = Color(0xFF1C1C1C), surfaceContainerHighest = Color(0xFF262626),
    outline = Color(0xFF3A3A3A), outlineVariant = Color(0xFF222222),
)

// ---------------------------------------------------------------- Terminal (fósforo)
private val Phosphor = Color(0xFF39FF6A)
private val TerminalScheme = darkColorScheme(
    primary = Phosphor, onPrimary = Color(0xFF001A08),
    primaryContainer = Color(0xFF0B2A14), onPrimaryContainer = Phosphor,
    secondary = Color(0xFF1FAE4A), onSecondary = Color.Black,
    secondaryContainer = Color(0xFF0B2A14), onSecondaryContainer = Phosphor,
    tertiary = Color(0xFFFFD43B), onTertiary = Color.Black,
    background = Color(0xFF050805), onBackground = Color(0xFFB8FFC9),
    surface = Color(0xFF050805), onSurface = Color(0xFFB8FFC9),
    surfaceVariant = Color(0xFF0B140D), onSurfaceVariant = Color(0xFF4FA866),
    surfaceContainerLowest = Color(0xFF020302), surfaceContainerLow = Color(0xFF0A110B),
    surfaceContainer = Color(0xFF0B140D), surfaceContainerHigh = Color(0xFF102015), surfaceContainerHighest = Color(0xFF16301E),
    outline = Color(0xFF1F6B35), outlineVariant = Color(0xFF123D1F), error = Color(0xFFFF5555),
)

// ---------------------------------------------------------------- Aurora (diseño expresivo anterior)
private val AuroraLight = lightColorScheme(
    primary = Brand.Violet, onPrimary = Color.White,
    primaryContainer = Color(0xFFE9E0FF), onPrimaryContainer = Color(0xFF22005D),
    secondary = Color(0xFF8A2B5E), onSecondary = Color.White,
    secondaryContainer = Color(0xFFFFD9EC), onSecondaryContainer = Color(0xFF3B0724),
    tertiary = Brand.Magenta, onTertiary = Color.White,
    background = Color(0xFFFBF8FF), onBackground = Color(0xFF1B1630),
    surface = Color(0xFFFBF8FF), onSurface = Color(0xFF1B1630),
    surfaceVariant = Color(0xFFE8E2F5), onSurfaceVariant = Color(0xFF4A4459),
    surfaceContainerLowest = Color.White, surfaceContainerLow = Color(0xFFF6F1FF),
    surfaceContainer = Color(0xFFF0EAFB), surfaceContainerHigh = Color(0xFFEAE4F6), surfaceContainerHighest = Color(0xFFE4DEF0),
    outline = Color(0xFF7B7490), outlineVariant = Color(0xFFCCC4DC),
)
private val AuroraDark = darkColorScheme(
    primary = Brand.VioletSoft, onPrimary = Color(0xFF2B0A73),
    primaryContainer = Color(0xFF4720B8), onPrimaryContainer = Color(0xFFE9E0FF),
    secondary = Color(0xFFFFB0CF), onSecondary = Color(0xFF5E1133),
    secondaryContainer = Color(0xFF4A2463), onSecondaryContainer = Color(0xFFFFD9EC),
    tertiary = Color(0xFFFF9EC4), onTertiary = Color(0xFF5E1133),
    background = Color(0xFF0D0A1A), onBackground = Color(0xFFE8E1F5),
    surface = Color(0xFF0D0A1A), onSurface = Color(0xFFE8E1F5),
    surfaceVariant = Color(0xFF2A2440), onSurfaceVariant = Color(0xFFCAC3DB),
    surfaceContainerLowest = Color(0xFF08060F), surfaceContainerLow = Color(0xFF15112A),
    surfaceContainer = Color(0xFF1A1532), surfaceContainerHigh = Color(0xFF231D3D), surfaceContainerHighest = Color(0xFF2D2648),
    outline = Color(0xFF948DA8), outlineVariant = Color(0xFF443D5A),
)

private fun typography(family: FontFamily, titleWeight: FontWeight, tight: Boolean): Typography {
    val b = Typography()
    val t = if (tight) -0.6f else 0f
    fun TextStyle.f(w: FontWeight? = null, ls: Float? = null) =
        copy(fontFamily = family, fontWeight = w ?: fontWeight, letterSpacing = if (ls != null) ls.sp else letterSpacing)
    return Typography(
        displayLarge = b.displayLarge.f(titleWeight, t), displayMedium = b.displayMedium.f(titleWeight, t),
        displaySmall = b.displaySmall.f(titleWeight, t),
        headlineLarge = b.headlineLarge.f(titleWeight, t), headlineMedium = b.headlineMedium.f(titleWeight, t),
        headlineSmall = b.headlineSmall.f(FontWeight.SemiBold),
        titleLarge = b.titleLarge.f(FontWeight.SemiBold), titleMedium = b.titleMedium.f(FontWeight.SemiBold),
        titleSmall = b.titleSmall.f(FontWeight.Medium),
        bodyLarge = b.bodyLarge.f(), bodyMedium = b.bodyMedium.f(), bodySmall = b.bodySmall.f(),
        labelLarge = b.labelLarge.f(FontWeight.SemiBold), labelMedium = b.labelMedium.f(), labelSmall = b.labelSmall.f(FontWeight.Medium),
    )
}

private fun shapes(small: Int, medium: Int, large: Int) = Shapes(
    extraSmall = RoundedCornerShape((small / 2).dp), small = RoundedCornerShape(small.dp),
    medium = RoundedCornerShape(medium.dp), large = RoundedCornerShape(large.dp), extraLarge = RoundedCornerShape((large + 6).dp),
)

private class Built(val scheme: ColorScheme, val typography: Typography, val shapes: Shapes, val spec: LookSpec)

private fun build(look: AppLook, systemDark: Boolean, mode: DarkMode): Built {
    val wantDark = when (mode) { DarkMode.SYSTEM -> systemDark; DarkMode.LIGHT -> false; DarkMode.DARK -> true }
    return when (look) {
        AppLook.NITIDO -> {
            val s = if (wantDark) NitidoDark else NitidoLight
            Built(s, typography(FontFamily.Default, FontWeight.Bold, tight = true), shapes(10, 12, 14),
                LookSpec(look, wantDark, null, RoundedCornerShape(12.dp), null, aurora = false, glowCards = false,
                    navStyle = NavStyle.TAB_BAR, gridSpacing = 2.dp, cellCorner = 0.dp, cellFrame = 0.dp,
                    cellFrameColor = Color.Transparent, uppercaseTitles = false, accent = s.primary, onAccent = s.onPrimary))
        }
        AppLook.PAPEL -> Built(PapelScheme, typography(FontFamily.Serif, FontWeight.Bold, tight = false), shapes(4, 6, 8),
            LookSpec(look, false, null, RoundedCornerShape(4.dp), null, aurora = false, glowCards = false,
                navStyle = NavStyle.TAB_BAR, gridSpacing = 8.dp, cellCorner = 2.dp, cellFrame = 5.dp,
                cellFrameColor = Color(0xFFFBF7EF), uppercaseTitles = false, accent = PapelScheme.primary, onAccent = PapelScheme.onPrimary))
        AppLook.GRAFITO -> Built(GrafitoScheme, typography(FontFamily.SansSerif, FontWeight.Light, tight = true), shapes(14, 18, 24),
            LookSpec(look, true, null, RoundedCornerShape(50), null, aurora = false, glowCards = false,
                navStyle = NavStyle.FLOATING, gridSpacing = 3.dp, cellCorner = 10.dp, cellFrame = 0.dp,
                cellFrameColor = Color.Transparent, uppercaseTitles = false, accent = Color.White, onAccent = Color.Black))
        AppLook.TERMINAL -> Built(TerminalScheme, typography(FontFamily.Monospace, FontWeight.Bold, tight = false), shapes(0, 0, 0),
            LookSpec(look, true, null, RoundedCornerShape(0.dp), null, aurora = false, glowCards = false,
                navStyle = NavStyle.TAB_BAR, gridSpacing = 1.dp, cellCorner = 0.dp, cellFrame = 0.dp,
                cellFrameColor = Color.Transparent, uppercaseTitles = true, accent = Phosphor, onAccent = Color(0xFF001A08)))
        AppLook.AURORA -> {
            val s = if (wantDark) AuroraDark else AuroraLight
            Built(s, typography(FontFamily.Default, FontWeight.Bold, tight = true), shapes(12, 18, 26),
                LookSpec(look, wantDark, Brand.gradient, RoundedCornerShape(50), Brand.gradient, aurora = true, glowCards = true,
                    navStyle = NavStyle.FLOATING, gridSpacing = 4.dp, cellCorner = 8.dp, cellFrame = 0.dp,
                    cellFrameColor = Color.Transparent, uppercaseTitles = false, accent = s.primary, onAccent = s.onPrimary))
        }
    }
}

/** Datos para dibujar la vista previa de un diseño en Ajustes. */
data class LookPreview(val background: Color, val surface: Color, val text: Color, val accent: Color, val family: FontFamily, val corner: Dp)

fun lookPreview(look: AppLook, dark: Boolean): LookPreview {
    val b = build(look, dark, DarkMode.SYSTEM)
    return LookPreview(b.scheme.background, b.scheme.surfaceContainerHigh, b.scheme.onBackground, b.spec.accent,
        b.typography.bodyLarge.fontFamily ?: FontFamily.Default, b.spec.cellCorner)
}

@Composable
fun ExtraLifeTheme(look: AppLook = AppLook.NITIDO, mode: DarkMode = DarkMode.SYSTEM, content: @Composable () -> Unit) {
    val b = build(look, isSystemInDarkTheme(), mode)
    MaterialTheme(colorScheme = b.scheme, typography = b.typography, shapes = b.shapes) {
        // Color de texto por defecto fuera de Surface (cabeceras de la galería, etc.)
        CompositionLocalProvider(LocalLook provides b.spec, LocalContentColor provides b.scheme.onBackground, content = content)
    }
}
