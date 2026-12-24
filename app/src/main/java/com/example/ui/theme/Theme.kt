package com.example.ui.theme

import android.app.Activity
import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Shapes
import androidx.compose.material3.darkColorScheme
import androidx.compose.material3.lightColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.Immutable
import androidx.compose.runtime.SideEffect
import androidx.compose.runtime.staticCompositionLocalOf
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalView
import androidx.compose.ui.unit.dp
import androidx.core.view.WindowCompat

@Immutable
data class MihrabSemanticColors(
    val onTime: Color,
    val onTimeBg: Color,
    val late: Color,
    val lateBg: Color,
    val missed: Color,
    val missedBg: Color,
    val goldDecorative: Color,
    val goldText: Color,
    val goldBg: Color,
    val cardBorder: Color,
    val heroStart: Color,
    val heroEnd: Color,
    val heroOnText: Color,
    val heroMuted: Color
)

private val LightSemanticColors = MihrabSemanticColors(
    onTime = StatusOnTime,
    onTimeBg = StatusOnTimeBg,
    late = StatusLate,
    lateBg = StatusLateBg,
    missed = StatusMissed,
    missedBg = StatusMissedBg,
    goldDecorative = AntiqueGold,
    goldText = BurnishedBronze,
    goldBg = GoldContainerLight,
    cardBorder = WarmBorder,
    heroStart = MosqueEmerald,
    heroEnd = RichPine,
    heroOnText = IvoryBackground,
    heroMuted = Color(0xFFCDE2DA)
)

private val DarkSemanticColors = MihrabSemanticColors(
    onTime = EmeraldHighlight,
    onTimeBg = Color(0xFF173D31),
    late = DarkLate,
    lateBg = Color(0xFF3E301B),
    missed = DarkMissed,
    missedBg = Color(0xFF432320),
    goldDecorative = LuminousGold,
    goldText = LuminousGold,
    goldBg = Color(0xFF3B311B),
    cardBorder = DarkBorder,
    heroStart = Color(0xFF145947),
    heroEnd = Color(0xFF0A3026),
    heroOnText = WarmIvoryText,
    heroMuted = Color(0xFFBBD4CA)
)

val LocalMihrabColors = staticCompositionLocalOf { LightSemanticColors }

private val MihrabLightColorScheme = lightColorScheme(
    primary = MosqueEmerald,
    onPrimary = AlabasterSurface,
    primaryContainer = MistySage,
    onPrimaryContainer = RichPine,
    secondary = BurnishedBronze,
    onSecondary = AlabasterSurface,
    secondaryContainer = GoldContainerLight,
    onSecondaryContainer = Color(0xFF4D370F),
    tertiary = StatusOnTime,
    onTertiary = AlabasterSurface,
    background = IvoryBackground,
    onBackground = DeepInk,
    surface = AlabasterSurface,
    onSurface = DeepInk,
    surfaceVariant = SoftParchment,
    onSurfaceVariant = SubtleInk,
    outline = WarmBorder,
    outlineVariant = Color(0xFFECE3D6),
    error = StatusMissed,
    onError = AlabasterSurface,
    errorContainer = StatusMissedBg,
    onErrorContainer = Color(0xFF6B1F1A)
)

private val MihrabDarkColorScheme = darkColorScheme(
    primary = EmeraldHighlight,
    onPrimary = DarkOnEmerald,
    primaryContainer = DarkJadeContainer,
    onPrimaryContainer = WarmIvoryText,
    secondary = LuminousGold,
    onSecondary = Color(0xFF2D2109),
    secondaryContainer = Color(0xFF3B311B),
    onSecondaryContainer = Color(0xFFF3DCA4),
    tertiary = EmeraldHighlight,
    onTertiary = DarkOnEmerald,
    background = ObsidianEmerald,
    onBackground = WarmIvoryText,
    surface = DarkJadeSurface,
    onSurface = WarmIvoryText,
    surfaceVariant = DarkJadeContainer,
    onSurfaceVariant = MutedSageText,
    outline = DarkBorder,
    outlineVariant = Color(0xFF1E3730),
    error = DarkMissed,
    onError = Color(0xFF3D110E),
    errorContainer = Color(0xFF432320),
    onErrorContainer = Color(0xFFFFDAD6)
)

val MihrabShapes = Shapes(
    small = RoundedCornerShape(10.dp),
    medium = RoundedCornerShape(16.dp),
    large = RoundedCornerShape(24.dp),
    extraLarge = RoundedCornerShape(32.dp)
)

object MihrabTheme {
    val colors: MihrabSemanticColors
        @Composable get() = LocalMihrabColors.current
}

@Composable
fun MihrabAppTheme(
    darkTheme: Boolean = isSystemInDarkTheme(),
    content: @Composable () -> Unit
) {
    val colorScheme = if (darkTheme) MihrabDarkColorScheme else MihrabLightColorScheme
    val semanticColors = if (darkTheme) DarkSemanticColors else LightSemanticColors

    val view = LocalView.current
    if (!view.isInEditMode) {
        SideEffect {
            val window = (view.context as? Activity)?.window
            if (window != null) {
                WindowCompat.getInsetsController(window, view).isAppearanceLightStatusBars = !darkTheme
                WindowCompat.getInsetsController(window, view).isAppearanceLightNavigationBars = !darkTheme
            }
        }
    }

    CompositionLocalProvider(LocalMihrabColors provides semanticColors) {
        MaterialTheme(
            colorScheme = colorScheme,
            typography = MihrabTypography,
            shapes = MihrabShapes,
            content = content
        )
    }
}
