package io.github.reveny.injector.ui.theme

import android.os.Build
import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.material3.ColorScheme
import androidx.compose.material3.ExperimentalMaterial3ExpressiveApi
import androidx.compose.material3.MaterialExpressiveTheme
import androidx.compose.material3.MotionScheme
import androidx.compose.material3.darkColorScheme
import androidx.compose.material3.dynamicDarkColorScheme
import androidx.compose.material3.dynamicLightColorScheme
import androidx.compose.material3.lightColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.lerp
import androidx.compose.ui.platform.LocalContext

private fun buildTonalLightScheme(seed: Color): ColorScheme {
    val primary = lerp(seed, Color.Black, 0.12f)
    val primaryContainer = lerp(seed, Color.White, 0.80f)
    val onPrimaryContainer = lerp(seed, Color.Black, 0.70f)
    val secondary = lerp(seed, Color(0xFF535F70), 0.55f)
    val secondaryContainer = lerp(secondary, Color.White, 0.82f)
    val onSecondaryContainer = lerp(secondary, Color.Black, 0.72f)
    val tertiary = lerp(seed, Color(0xFF6B5778), 0.60f)
    val tertiaryContainer = lerp(tertiary, Color.White, 0.82f)
    val onTertiaryContainer = lerp(tertiary, Color.Black, 0.72f)
    val surfaceTint = lerp(seed, Color.White, 0.96f)

    return lightColorScheme(
        primary = primary,
        onPrimary = Color.White,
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
        background = surfaceTint,
        onBackground = Color(0xFF191C20),
        surface = surfaceTint,
        onSurface = Color(0xFF191C20),
        surfaceVariant = lerp(seed, Color(0xFFE0E2EC), 0.88f),
        onSurfaceVariant = Color(0xFF43474E),
        surfaceContainerLowest = Color.White,
        surfaceContainerLow = lerp(seed, Color(0xFFF3F4F9), 0.94f),
        surfaceContainer = lerp(seed, Color(0xFFEDEEF4), 0.92f),
        surfaceContainerHigh = lerp(seed, Color(0xFFE7E8EE), 0.90f),
        surfaceContainerHighest = lerp(seed, Color(0xFFE1E2E8), 0.88f),
        outline = Color(0xFF74777F),
        outlineVariant = Color(0xFFC4C6D0)
    )
}

private fun buildTonalDarkScheme(seed: Color): ColorScheme {
    val primary = lerp(seed, Color.White, 0.52f)
    val onPrimary = lerp(seed, Color.Black, 0.74f)
    val primaryContainer = lerp(seed, Color.Black, 0.42f)
    val onPrimaryContainer = lerp(seed, Color.White, 0.84f)
    val secondary = lerp(seed, Color(0xFFBBC7DB), 0.65f)
    val onSecondary = lerp(secondary, Color.Black, 0.72f)
    val secondaryContainer = lerp(seed, Color(0xFF3B4858), 0.72f)
    val onSecondaryContainer = lerp(secondary, Color.White, 0.84f)
    val tertiary = lerp(seed, Color(0xFFD6BEE4), 0.65f)
    val onTertiary = lerp(tertiary, Color.Black, 0.72f)
    val tertiaryContainer = lerp(seed, Color(0xFF523F5F), 0.72f)
    val onTertiaryContainer = lerp(tertiary, Color.White, 0.84f)

    return darkColorScheme(
        primary = primary,
        onPrimary = onPrimary,
        primaryContainer = primaryContainer,
        onPrimaryContainer = onPrimaryContainer,
        secondary = secondary,
        onSecondary = onSecondary,
        secondaryContainer = secondaryContainer,
        onSecondaryContainer = onSecondaryContainer,
        tertiary = tertiary,
        onTertiary = onTertiary,
        tertiaryContainer = tertiaryContainer,
        onTertiaryContainer = onTertiaryContainer,
        background = Color(0xFF111318),
        onBackground = Color(0xFFE2E2E9),
        surface = Color(0xFF111318),
        onSurface = Color(0xFFE2E2E9),
        surfaceVariant = Color(0xFF43474E),
        onSurfaceVariant = Color(0xFFC4C6D0),
        surfaceContainerLowest = Color(0xFF0C0E13),
        surfaceContainerLow = Color(0xFF191C20),
        surfaceContainer = Color(0xFF1D2024),
        surfaceContainerHigh = Color(0xFF282A2F),
        surfaceContainerHighest = Color(0xFF33353A),
        outline = Color(0xFF8E9099),
        outlineVariant = Color(0xFF43474E)
    )
}

private fun ColorScheme.asPureBlack(): ColorScheme = copy(
    background = Color.Black,
    surface = Color.Black,
    surfaceContainerLowest = Color.Black,
    surfaceContainerLow = Color(0xFF0B0C0F),
    surfaceContainer = Color(0xFF121418),
    surfaceContainerHigh = Color(0xFF1A1C21),
    surfaceContainerHighest = Color(0xFF24262C)
)

@OptIn(ExperimentalMaterial3ExpressiveApi::class)
@Composable
fun GuiInjectorTheme(
    settings: AppSettings,
    content: @Composable () -> Unit
) {
    val systemDark = isSystemInDarkTheme()
    val useDarkTheme = when (settings.themeMode) {
        ThemeMode.SYSTEM -> systemDark
        ThemeMode.LIGHT -> false
        ThemeMode.DARK -> true
    }

    val context = LocalContext.current
    val baseScheme = when {
        settings.useDynamicColor && Build.VERSION.SDK_INT >= Build.VERSION_CODES.S -> {
            if (useDarkTheme) dynamicDarkColorScheme(context) else dynamicLightColorScheme(context)
        }
        useDarkTheme -> buildTonalDarkScheme(settings.accentPalette.seedColor)
        else -> buildTonalLightScheme(settings.accentPalette.seedColor)
    }

    val colorScheme = if (useDarkTheme && settings.pureBlackDark) {
        baseScheme.asPureBlack()
    } else {
        baseScheme
    }

    MaterialExpressiveTheme(
        colorScheme = colorScheme,
        motionScheme = MotionScheme.expressive(),
        typography = ExpressiveTypography,
        content = content
    )
}
