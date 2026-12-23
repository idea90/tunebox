package io.github.idea90.termuxmanager.ui

import android.os.Build
import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.material3.ColorScheme
import androidx.compose.material3.MaterialExpressiveTheme
import androidx.compose.material3.MotionScheme
import androidx.compose.material3.darkColorScheme
import androidx.compose.material3.dynamicDarkColorScheme
import androidx.compose.material3.dynamicLightColorScheme
import androidx.compose.material3.expressiveLightColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.lerp
import androidx.compose.ui.platform.LocalContext
import io.github.idea90.termuxmanager.ThemeChoice

/** The four palettes from Tunebox (tunebox/ui/theme.py), all dark. */
private class Palette(
    val primary: Color,
    val secondary: Color,
    val accent: Color,
    val background: Color,
    val surface: Color,
    val panel: Color,
    val error: Color = Color(0xFFF87171),
)

private val palettes = mapOf(
    ThemeChoice.MetroDark to Palette(
        Color(0xFFD946EF), Color(0xFF22D3EE), Color(0xFFFACC15),
        Color(0xFF121214), Color(0xFF1B1B1F), Color(0xFF26262C),
    ),
    ThemeChoice.NeonPurple to Palette(
        Color(0xFFA855F7), Color(0xFF60A5FA), Color(0xFFF0ABFC),
        Color(0xFF0E0A1A), Color(0xFF171127), Color(0xFF231B3A),
    ),
    ThemeChoice.Emerald to Palette(
        Color(0xFF34D399), Color(0xFF22D3EE), Color(0xFFA3E635),
        Color(0xFF0B1210), Color(0xFF121C18), Color(0xFF1C2A24),
    ),
    ThemeChoice.Cyberpunk to Palette(
        Color(0xFFFACC15), Color(0xFF22D3EE), Color(0xFFFF2E97),
        Color(0xFF0A0A12), Color(0xFF12121D), Color(0xFF1C1C2E),
        error = Color(0xFFFF5C7A),
    ),
)

private fun Palette.toColorScheme(): ColorScheme {
    val text = Color(0xFFF1F0F4)
    val quietText = Color(0xFFC4C2CC)
    fun container(color: Color) = lerp(background, color, 0.32f)
    fun onContainer(color: Color) = lerp(color, Color.White, 0.7f)
    return darkColorScheme(
        primary = primary,
        onPrimary = background,
        primaryContainer = container(primary),
        onPrimaryContainer = onContainer(primary),
        secondary = secondary,
        onSecondary = background,
        secondaryContainer = container(secondary),
        onSecondaryContainer = onContainer(secondary),
        tertiary = accent,
        onTertiary = background,
        tertiaryContainer = container(accent),
        onTertiaryContainer = onContainer(accent),
        error = error,
        onError = background,
        errorContainer = container(error),
        onErrorContainer = onContainer(error),
        background = background,
        onBackground = text,
        surface = background,
        onSurface = text,
        surfaceVariant = panel,
        onSurfaceVariant = quietText,
        surfaceDim = background,
        surfaceBright = lerp(panel, Color.White, 0.12f),
        surfaceContainerLowest = lerp(background, Color.Black, 0.3f),
        surfaceContainerLow = lerp(background, surface, 0.6f),
        surfaceContainer = surface,
        surfaceContainerHigh = panel,
        surfaceContainerHighest = lerp(panel, Color.White, 0.07f),
        outline = lerp(panel, Color.White, 0.4f),
        outlineVariant = lerp(panel, Color.White, 0.15f),
    )
}

/** Tunebox palettes are always dark; the wallpaper theme follows the phone. */
@Composable
fun isDark(choice: ThemeChoice) = choice != ThemeChoice.Wallpaper || isSystemInDarkTheme()

@Composable
fun AppTheme(choice: ThemeChoice, content: @Composable () -> Unit) {
    val dark = isDark(choice)
    val palette = palettes[choice]
    val colors = when {
        palette != null -> palette.toColorScheme()
        Build.VERSION.SDK_INT >= 31 && dark -> dynamicDarkColorScheme(LocalContext.current)
        Build.VERSION.SDK_INT >= 31 -> dynamicLightColorScheme(LocalContext.current)
        dark -> darkColorScheme()
        else -> expressiveLightColorScheme()
    }
    MaterialExpressiveTheme(colorScheme = colors, motionScheme = MotionScheme.expressive(), content = content)
}
