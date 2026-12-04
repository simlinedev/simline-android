package dev.simline.app.ui.theme

import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Shapes
import androidx.compose.material3.darkColorScheme
import androidx.compose.material3.lightColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.Immutable
import androidx.compose.runtime.staticCompositionLocalOf
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.unit.dp

/** Simline "alpine" palette — mirrors the web tokens (evergreen accent, snow ground). */
object SimlineColors {
    val Evergreen = Color(0xFF12513F)
    val EvergreenDark = Color(0xFF0B3A2D)
    val Lichen = Color(0xFFDCEBE4)
    val Snow = Color(0xFFEEF2F0)
    val Ink = Color(0xFF0F1613)
    val Secondary = Color(0xFF474747)
    /** Only for AI touches and "needs attention" states. */
    val Amber = Color(0xFFF2B441)
    val Success = Color(0xFF198100)
    val Error = Color(0xFFC9303A)

    // Dark mode companions.
    val Pine = Color(0xFF8FD1B6)
    val NightGround = Color(0xFF0B110E)
    val NightCard = Color(0xFF16201C)
    val NightSelected = Color(0xFF1E3D32)
    val NightSecondary = Color(0xFFA9B5AF)
}

/** Colours the Material scheme has no slot for. */
@Immutable
data class SimlineExtraColors(
    val card: Color,
    val success: Color,
    val attention: Color,
    val onAttention: Color,
    val viewfinder: Color,
    val outline: Color,
)

private val LightExtras = SimlineExtraColors(
    card = Color.White,
    success = SimlineColors.Success,
    attention = SimlineColors.Amber,
    onAttention = SimlineColors.Ink,
    viewfinder = SimlineColors.Ink,
    outline = Color(0xFFD3DCD8),
)

private val DarkExtras = SimlineExtraColors(
    card = SimlineColors.NightCard,
    success = Color(0xFF5BC27A),
    attention = SimlineColors.Amber,
    onAttention = SimlineColors.Ink,
    viewfinder = Color(0xFF050807),
    outline = Color(0xFF2C3A34),
)

val LocalSimlineColors = staticCompositionLocalOf { LightExtras }

private val LightScheme = lightColorScheme(
    primary = SimlineColors.Evergreen,
    onPrimary = Color.White,
    primaryContainer = SimlineColors.Lichen,
    onPrimaryContainer = SimlineColors.EvergreenDark,
    secondary = SimlineColors.Amber,
    onSecondary = SimlineColors.Ink,
    secondaryContainer = SimlineColors.Lichen,
    onSecondaryContainer = SimlineColors.EvergreenDark,
    background = SimlineColors.Snow,
    onBackground = SimlineColors.Ink,
    surface = SimlineColors.Snow,
    onSurface = SimlineColors.Ink,
    surfaceVariant = Color.White,
    onSurfaceVariant = SimlineColors.Secondary,
    surfaceContainerHigh = Color.White,
    surfaceContainer = Color.White,
    outline = Color(0xFFD3DCD8),
    error = SimlineColors.Error,
)

private val DarkScheme = darkColorScheme(
    primary = SimlineColors.Pine,
    onPrimary = SimlineColors.EvergreenDark,
    primaryContainer = SimlineColors.NightSelected,
    onPrimaryContainer = SimlineColors.Lichen,
    secondary = SimlineColors.Amber,
    onSecondary = SimlineColors.Ink,
    secondaryContainer = SimlineColors.NightSelected,
    onSecondaryContainer = SimlineColors.Lichen,
    background = SimlineColors.NightGround,
    onBackground = SimlineColors.Snow,
    surface = SimlineColors.NightGround,
    onSurface = SimlineColors.Snow,
    surfaceVariant = SimlineColors.NightCard,
    onSurfaceVariant = SimlineColors.NightSecondary,
    surfaceContainerHigh = SimlineColors.NightCard,
    surfaceContainer = SimlineColors.NightCard,
    outline = Color(0xFF2C3A34),
    error = Color(0xFFFF8A8F),
)

/** 28px cards, 10px buttons (Paper design tokens). */
object SimlineShapes {
    val Card = RoundedCornerShape(28.dp)
    val Button = RoundedCornerShape(10.dp)
    val Sheet = RoundedCornerShape(topStart = 28.dp, topEnd = 28.dp)
}

private val MaterialShapes = Shapes(
    small = SimlineShapes.Button,
    medium = RoundedCornerShape(16.dp),
    large = SimlineShapes.Card,
)

@Composable
fun SimlineTheme(darkTheme: Boolean = isSystemInDarkTheme(), content: @Composable () -> Unit) {
    androidx.compose.runtime.CompositionLocalProvider(
        LocalSimlineColors provides if (darkTheme) DarkExtras else LightExtras,
    ) {
        val colors = if (darkTheme) DarkScheme else LightScheme
        MaterialTheme(colorScheme = colors, typography = SimlineTypography, shapes = MaterialShapes) {
            // Text without an explicit colour follows the theme even outside a Surface.
            androidx.compose.runtime.CompositionLocalProvider(
                androidx.compose.material3.LocalContentColor provides colors.onBackground,
                content = content,
            )
        }
    }
}

/** Shorthand: `Simline.colors.card`. */
object Simline {
    val colors: SimlineExtraColors
        @Composable get() = LocalSimlineColors.current
}
