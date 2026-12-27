package com.slowsole.app.ui.theme

import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.darkColorScheme
import androidx.compose.material3.lightColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.remember
import androidx.compose.runtime.staticCompositionLocalOf
import androidx.compose.ui.graphics.Color
import com.slowsole.app.data.settings.ThemeMode

// Default accent colours kept for legacy references and overlay defaults.
val SlowSoleOrange = Color(0xFFEA580C)
val SlowSoleAmber = Color(0xFFF59E0B)
val SlowSoleRed = Color(0xFFEF4444)
val SlowSoleGreen = Color(0xFF22C55E)
val SlowSoleCyan = Color(0xFF38BDF8)

val LocalSlowSoleColors = staticCompositionLocalOf {
    resolveSlowSoleColors(ThemePaletteConfig.defaultFor(dark = true))
}

val slowSoleColors: SlowSoleColors
    @Composable get() = LocalSlowSoleColors.current

@Composable
fun SlowSoleTheme(
    themeMode: ThemeMode,
    paletteConfig: ThemePaletteConfig? = null,
    content: @Composable () -> Unit
) {
    val useDark = when (themeMode) {
        ThemeMode.DARK -> true
        ThemeMode.LIGHT -> false
        ThemeMode.SYSTEM -> isSystemInDarkTheme()
    }
    val config = paletteConfig ?: ThemePaletteConfig.defaultFor(useDark)
    val colors = remember(config) { resolveSlowSoleColors(config) }

    val scheme = remember(colors, useDark) {
        val base = if (useDark) darkColorScheme() else lightColorScheme()
        base.copy(
            primary = colors.primary,
            onPrimary = colors.onPrimary,
            primaryContainer = colors.neutral,
            onPrimaryContainer = colors.onNeutral,
            secondary = colors.secondary,
            onSecondary = colors.onSecondary,
            secondaryContainer = colors.neutral,
            onSecondaryContainer = colors.onNeutral,
            tertiary = colors.ok,
            onTertiary = colors.background,
            error = colors.alert,
            onError = colors.alertText,
            errorContainer = colors.neutral,
            onErrorContainer = colors.onNeutral,
            background = colors.background,
            onBackground = colors.onBackground,
            surface = colors.surface,
            onSurface = colors.onSurface,
            surfaceVariant = colors.neutral,
            onSurfaceVariant = colors.onNeutral,
            outline = colors.surfaceBorder,
            outlineVariant = colors.surfaceBorder.copy(alpha = 0.55f),
            surfaceContainerLowest = colors.background,
            surfaceContainerLow = colors.surface,
            surfaceContainer = colors.surface,
            surfaceContainerHigh = colors.surface,
            surfaceContainerHighest = colors.surface
        )
    }

    CompositionLocalProvider(LocalSlowSoleColors provides colors) {
        MaterialTheme(
            colorScheme = scheme,
            content = content
        )
    }
}
