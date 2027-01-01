package com.slowsole.app.ui.theme

import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Shapes
import androidx.compose.material3.Typography
import androidx.compose.material3.darkColorScheme
import androidx.compose.material3.lightColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.remember
import androidx.compose.runtime.staticCompositionLocalOf
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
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

private val SlowSoleShapes = Shapes(
    extraSmall = RoundedCornerShape(8.dp),
    small = RoundedCornerShape(12.dp),
    medium = RoundedCornerShape(18.dp),
    large = RoundedCornerShape(24.dp),
    extraLarge = RoundedCornerShape(30.dp)
)

private val SlowSoleTypography = Typography(
    displaySmall = TextStyle(fontFamily = FontFamily.SansSerif, fontWeight = FontWeight.Bold, fontSize = 30.sp, lineHeight = 36.sp),
    headlineMedium = TextStyle(fontFamily = FontFamily.SansSerif, fontWeight = FontWeight.Bold, fontSize = 26.sp, lineHeight = 32.sp),
    headlineSmall = TextStyle(fontFamily = FontFamily.SansSerif, fontWeight = FontWeight.Bold, fontSize = 22.sp, lineHeight = 28.sp),
    titleLarge = TextStyle(fontFamily = FontFamily.SansSerif, fontWeight = FontWeight.SemiBold, fontSize = 20.sp, lineHeight = 26.sp),
    titleMedium = TextStyle(fontFamily = FontFamily.SansSerif, fontWeight = FontWeight.SemiBold, fontSize = 17.sp, lineHeight = 23.sp),
    bodyLarge = TextStyle(fontFamily = FontFamily.SansSerif, fontSize = 16.sp, lineHeight = 23.sp),
    bodyMedium = TextStyle(fontFamily = FontFamily.SansSerif, fontSize = 14.sp, lineHeight = 20.sp),
    bodySmall = TextStyle(fontFamily = FontFamily.SansSerif, fontSize = 12.sp, lineHeight = 17.sp),
    labelLarge = TextStyle(fontFamily = FontFamily.SansSerif, fontWeight = FontWeight.SemiBold, fontSize = 14.sp, lineHeight = 18.sp)
)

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
            typography = SlowSoleTypography,
            shapes = SlowSoleShapes,
            content = content
        )
    }
}
