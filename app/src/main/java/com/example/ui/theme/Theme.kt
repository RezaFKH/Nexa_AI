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
    themeMode: ThemeMode = ThemeMode.SYSTEM,
    isPersian: Boolean = false,
    content: @Composable () -> Unit
) {
    val useDark = when (themeMode) {
        ThemeMode.SYSTEM -> isSystemInDarkTheme()
        ThemeMode.DARK -> true
        ThemeMode.LIGHT -> false
    }
    val targetScheme = if (useDark) DarkColorScheme else LightColorScheme
    val animSpec = androidx.compose.animation.core.tween<Color>(durationMillis = 260)
    val animatedScheme = targetScheme.copy(
        primary = androidx.compose.animation.animateColorAsState(targetScheme.primary, animSpec, label = "c_primary").value,
        onPrimary = androidx.compose.animation.animateColorAsState(targetScheme.onPrimary, animSpec, label = "c_onPrimary").value,
        primaryContainer = androidx.compose.animation.animateColorAsState(targetScheme.primaryContainer, animSpec, label = "c_primaryContainer").value,
        onPrimaryContainer = androidx.compose.animation.animateColorAsState(targetScheme.onPrimaryContainer, animSpec, label = "c_onPrimaryContainer").value,
        secondary = androidx.compose.animation.animateColorAsState(targetScheme.secondary, animSpec, label = "c_secondary").value,
        secondaryContainer = androidx.compose.animation.animateColorAsState(targetScheme.secondaryContainer, animSpec, label = "c_secondaryContainer").value,
        background = androidx.compose.animation.animateColorAsState(targetScheme.background, animSpec, label = "c_background").value,
        onBackground = androidx.compose.animation.animateColorAsState(targetScheme.onBackground, animSpec, label = "c_onBackground").value,
        surface = androidx.compose.animation.animateColorAsState(targetScheme.surface, animSpec, label = "c_surface").value,
        onSurface = androidx.compose.animation.animateColorAsState(targetScheme.onSurface, animSpec, label = "c_onSurface").value,
        surfaceVariant = androidx.compose.animation.animateColorAsState(targetScheme.surfaceVariant, animSpec, label = "c_surfaceVariant").value,
        onSurfaceVariant = androidx.compose.animation.animateColorAsState(targetScheme.onSurfaceVariant, animSpec, label = "c_onSurfaceVariant").value,
        surfaceContainerLow = androidx.compose.animation.animateColorAsState(targetScheme.surfaceContainerLow, animSpec, label = "c_surfaceContainerLow").value,
        surfaceContainer = androidx.compose.animation.animateColorAsState(targetScheme.surfaceContainer, animSpec, label = "c_surfaceContainer").value,
        surfaceContainerHigh = androidx.compose.animation.animateColorAsState(targetScheme.surfaceContainerHigh, animSpec, label = "c_surfaceContainerHigh").value,
        outline = androidx.compose.animation.animateColorAsState(targetScheme.outline, animSpec, label = "c_outline").value,
        outlineVariant = androidx.compose.animation.animateColorAsState(targetScheme.outlineVariant, animSpec, label = "c_outlineVariant").value
    )

    MaterialTheme(
        colorScheme = animatedScheme,
        typography = buildAppTypography(isPersian = isPersian),
        shapes = AppShapes,
        content = content
    )
}
