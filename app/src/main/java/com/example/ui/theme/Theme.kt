package com.example.ui.theme

import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Shapes
import androidx.compose.material3.darkColorScheme
import androidx.compose.material3.lightColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.unit.dp

private val DarkColorScheme = darkColorScheme(
    primary = CyanPulse,
    onPrimary = ObsidianBg,
    primaryContainer = CyanMuted,
    onPrimaryContainer = CyanPulse,
    secondary = IndigoElectric,
    onSecondary = Color.White,
    secondaryContainer = IndigoContainer,
    onSecondaryContainer = Color(0xFFD9D4FF),
    tertiary = AmberThink,
    onTertiary = Color(0xFF1D1304),
    tertiaryContainer = AmberThinkContainer,
    onTertiaryContainer = AmberThink,
    background = ObsidianBg,
    onBackground = InkLight,
    surface = ObsidianSurface,
    onSurface = InkLight,
    surfaceVariant = ObsidianSurfaceHigh,
    onSurfaceVariant = InkLightSecondary,
    surfaceContainerLow = ObsidianSurface,
    surfaceContainer = ObsidianSurfaceHigh,
    surfaceContainerHigh = ObsidianSurfaceHighest,
    outline = ObsidianOutline,
    outlineVariant = ObsidianOutlineSubtle,
    error = CoralError,
    onError = Color(0xFF2B060B),
    errorContainer = CoralErrorContainer,
    onErrorContainer = CoralError
)

private val LightColorScheme = lightColorScheme(
    primary = IndigoDeep,
    onPrimary = Color.White,
    primaryContainer = IndigoSoft,
    onPrimaryContainer = IndigoDeep,
    secondary = TealVibrant,
    onSecondary = Color.White,
    secondaryContainer = TealSoft,
    onSecondaryContainer = TealVibrant,
    tertiary = AmberThinkDark,
    onTertiary = Color.White,
    tertiaryContainer = AmberThinkSoft,
    onTertiaryContainer = Color(0xFF78350F),
    background = AlabasterBg,
    onBackground = InkDark,
    surface = AlabasterSurface,
    onSurface = InkDark,
    surfaceVariant = AlabasterSurfaceHigh,
    onSurfaceVariant = InkDarkSecondary,
    surfaceContainerLow = AlabasterSurface,
    surfaceContainer = AlabasterSurfaceHigh,
    surfaceContainerHigh = Color(0xFFE2E8F0),
    outline = AlabasterOutline,
    outlineVariant = Color(0xFFE8EEF5),
    error = Color(0xFFDC2626),
    onError = Color.White,
    errorContainer = Color(0xFFFEE2E2),
    onErrorContainer = Color(0xFF991B1B)
)

val AppShapes = Shapes(
    extraSmall = RoundedCornerShape(8.dp),
    small = RoundedCornerShape(12.dp),
    medium = RoundedCornerShape(18.dp),
    large = RoundedCornerShape(24.dp),
    extraLarge = RoundedCornerShape(30.dp)
)

enum class ThemeMode {
    SYSTEM, DARK, LIGHT
}

enum class AppLanguage {
    SYSTEM, ENGLISH, PERSIAN
}

@Composable
fun AetherChatTheme(
    themeMode: ThemeMode = ThemeMode.DARK,
    isPersian: Boolean = false,
    content: @Composable () -> Unit
) {
    val useDark = when (themeMode) {
        ThemeMode.SYSTEM -> isSystemInDarkTheme()
        ThemeMode.DARK -> true
        ThemeMode.LIGHT -> false
    }

    MaterialTheme(
        colorScheme = if (useDark) DarkColorScheme else LightColorScheme,
        typography = buildAppTypography(isPersian = isPersian),
        shapes = AppShapes,
        content = content
    )
}
