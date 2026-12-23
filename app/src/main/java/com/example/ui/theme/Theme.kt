package com.example.ui.theme

import android.app.Activity
import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.ColorScheme
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Shapes
import androidx.compose.material3.darkColorScheme
import androidx.compose.material3.lightColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.SideEffect
import androidx.compose.runtime.remember
import androidx.compose.runtime.staticCompositionLocalOf
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.luminance
import androidx.compose.ui.platform.LocalView
import androidx.compose.ui.unit.dp
import androidx.core.view.WindowCompat

private fun buildDarkColorScheme(config: ThemeConfig): ColorScheme {
    val primary = hsvToColor(config.hue, config.saturation.coerceAtMost(0.92f), config.value.coerceAtLeast(0.68f))
    val onPrimary = if (primary.luminance() > 0.45f) Color(0xFF06131F) else Color.White
    val primaryContainer = hsvToColor(config.hue, (config.saturation * 0.65f).coerceIn(0.18f, 0.72f), 0.28f)
    val onPrimaryContainer = hsvToColor(config.hue, (config.saturation * 0.35f).coerceIn(0.08f, 0.42f), 0.96f)
    val secondary = hsvToColor(config.hue + 34f, (config.saturation * 0.75f).coerceIn(0.25f, 0.85f), 0.88f)
    val tertiary = hsvToColor(config.hue - 32f, (config.saturation * 0.80f).coerceIn(0.25f, 0.88f), 0.92f)
    val secondaryContainer = hsvToColor(config.hue + 34f, 0.50f, 0.24f)
    val onSecondaryContainer = hsvToColor(config.hue + 34f, 0.28f, 0.95f)
    val tertiaryContainer = hsvToColor(config.hue - 32f, 0.50f, 0.24f)
    val onTertiaryContainer = hsvToColor(config.hue - 32f, 0.28f, 0.95f)

    return darkColorScheme(
        primary = primary,
        onPrimary = onPrimary,
        primaryContainer = primaryContainer,
        onPrimaryContainer = onPrimaryContainer,
        secondary = secondary,
        onSecondary = if (secondary.luminance() > 0.45f) Color(0xFF042119) else Color.White,
        secondaryContainer = secondaryContainer,
        onSecondaryContainer = onSecondaryContainer,
        tertiary = tertiary,
        onTertiary = if (tertiary.luminance() > 0.45f) Color(0xFF081421) else Color.White,
        tertiaryContainer = tertiaryContainer,
        onTertiaryContainer = onTertiaryContainer,
        background = DarkBackground,
        onBackground = DarkOnBackground,
        surface = DarkSurface,
        onSurface = DarkOnSurface,
        surfaceVariant = DarkSurfaceVariant,
        onSurfaceVariant = DarkOnSurfaceVariant,
        surfaceContainerLowest = TerminalBackground,
        surfaceContainerLow = DarkBackground,
        surfaceContainer = DarkSurface,
        surfaceContainerHigh = DarkSurfaceVariant,
        surfaceContainerHighest = DarkSurfaceElevated,
        outline = DarkOutline,
        outlineVariant = DarkOutlineVariant,
        error = ErrorRedDark,
        onError = Color(0xFF2B070A),
        errorContainer = ErrorContainerDark,
        onErrorContainer = Color(0xFFFFC9C9)
    )
}

private fun buildLightColorScheme(config: ThemeConfig): ColorScheme {
    val primary = hsvToColor(config.hue, config.saturation, config.value.coerceAtMost(0.84f))
    val onPrimary = if (primary.luminance() > 0.55f) Color(0xFF0D1B2A) else Color.White
    val primaryContainer = hsvToColor(config.hue, (config.saturation * 0.24f).coerceIn(0.06f, 0.28f), 0.96f)
    val onPrimaryContainer = hsvToColor(config.hue, (config.saturation * 0.85f).coerceIn(0.30f, 0.95f), 0.32f)
    val secondary = hsvToColor(config.hue + 34f, (config.saturation * 0.82f).coerceIn(0.25f, 0.90f), 0.68f)
    val tertiary = hsvToColor(config.hue - 32f, (config.saturation * 0.80f).coerceIn(0.25f, 0.90f), 0.72f)
    val secondaryContainer = hsvToColor(config.hue + 34f, 0.20f, 0.95f)
    val onSecondaryContainer = hsvToColor(config.hue + 34f, 0.80f, 0.28f)
    val tertiaryContainer = hsvToColor(config.hue - 32f, 0.20f, 0.95f)
    val onTertiaryContainer = hsvToColor(config.hue - 32f, 0.80f, 0.28f)

    return lightColorScheme(
        primary = primary,
        onPrimary = onPrimary,
        primaryContainer = primaryContainer,
        onPrimaryContainer = onPrimaryContainer,
        secondary = secondary,
        onSecondary = Color.White,
        secondaryContainer = secondaryContainer,
        onSecondaryContainer = onSecondaryContainer,
        tertiary = tertiary,
        onTertiary = Color.White,
        tertiaryContainer = tertiaryContainer,
        onTertiaryContainer = onTertiaryContainer,
        background = LightBackground,
        onBackground = LightOnBackground,
        surface = LightSurface,
        onSurface = LightOnSurface,
        surfaceVariant = LightSurfaceVariant,
        onSurfaceVariant = LightOnSurfaceVariant,
        surfaceContainerLowest = Color.White,
        surfaceContainerLow = LightBackground,
        surfaceContainer = LightSurface,
        surfaceContainerHigh = LightSurfaceVariant,
        surfaceContainerHighest = Color(0xFFDDE3F0),
        outline = LightOutline,
        outlineVariant = LightOutlineVariant,
        error = ErrorRedLight,
        onError = Color.White,
        errorContainer = ErrorContainerLight,
        onErrorContainer = Color(0xFF7F1D1D)
    )
}

val MohasinShapes = Shapes(
    small = RoundedCornerShape(10.dp),
    medium = RoundedCornerShape(16.dp),
    large = RoundedCornerShape(22.dp),
    extraLarge = RoundedCornerShape(28.dp)
)

data class ExtendedColors(
    val success: Color,
    val successContainer: Color,
    val warning: Color,
    val terminalBg: Color,
    val terminalBorder: Color,
    val terminalText: Color,
    val isDark: Boolean
)

val LocalExtendedColors = staticCompositionLocalOf {
    ExtendedColors(
        success = SuccessGreen,
        successContainer = SuccessContainerDark,
        warning = WarningAmber,
        terminalBg = TerminalBackground,
        terminalBorder = TerminalBorder,
        terminalText = TerminalText,
        isDark = true
    )
}

object MohasinTheme {
    val extended: ExtendedColors
        @Composable get() = LocalExtendedColors.current
}

@Composable
fun MohasinBuilderTheme(
    themeConfig: ThemeConfig = ThemeConfig(),
    content: @Composable () -> Unit
) {
    val systemDark = isSystemInDarkTheme()
    val darkTheme = when (themeConfig.mode) {
        ThemeMode.SYSTEM -> systemDark
        ThemeMode.DARK -> true
        ThemeMode.LIGHT -> false
    }

    val colorScheme = remember(themeConfig.hue, themeConfig.saturation, themeConfig.value, darkTheme) {
        if (darkTheme) buildDarkColorScheme(themeConfig) else buildLightColorScheme(themeConfig)
    }

    val extendedColors = remember(darkTheme) {
        if (darkTheme) {
            ExtendedColors(
                success = SuccessGreen,
                successContainer = SuccessContainerDark,
                warning = WarningAmber,
                terminalBg = TerminalBackground,
                terminalBorder = TerminalBorder,
                terminalText = TerminalText,
                isDark = true
            )
        } else {
            ExtendedColors(
                success = SuccessGreenDark,
                successContainer = SuccessContainerLight,
                warning = WarningAmberLight,
                terminalBg = TerminalBackground,
                terminalBorder = TerminalBorder,
                terminalText = TerminalText,
                isDark = false
            )
        }
    }

    val view = LocalView.current
    if (!view.isInEditMode) {
        SideEffect {
            val window = (view.context as? Activity)?.window
            if (window != null) {
                WindowCompat.getInsetsController(window, view).apply {
                    isAppearanceLightStatusBars = !darkTheme
                    isAppearanceLightNavigationBars = !darkTheme
                }
            }
        }
    }

    CompositionLocalProvider(LocalExtendedColors provides extendedColors) {
        MaterialTheme(
            colorScheme = colorScheme,
            typography = Typography,
            shapes = MohasinShapes,
            content = content
        )
    }
}
