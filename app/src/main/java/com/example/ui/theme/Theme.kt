package com.example.ui.theme

import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Shapes
import androidx.compose.material3.darkColorScheme
import androidx.compose.material3.lightColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.staticCompositionLocalOf
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.unit.dp

enum class AppThemeMode(val label: String) {
    SYSTEM("Ikuti Sistem"),
    DARK("Gelap Netral"),
    LIGHT("Terang Netral")
}

data class StudioExtendedColors(
    val border: Color = DarkBorder,
    val toolbar: Color = DarkToolbar,
    val paneInactive: Color = DarkBg,
    val paneActive: Color = DarkSurface,
    val dialogSurface: Color = DarkDialog,
    val verified: Color = DarkVerified,
    val verifiedContainer: Color = DarkVerifiedContainer,
    val verifiedOnContainer: Color = DarkOnVerifiedContainer,
    val warning: Color = DarkWarning,
    val warningContainer: Color = DarkWarningContainer,
    val warningOnContainer: Color = DarkOnWarningContainer,
    val directive: Color = DarkDirective,
    val textMuted: Color = DarkTextMuted,
    val codeSurface: Color = DarkCodeSurface,
    val isDark: Boolean = true
)

val LocalStudioColors = staticCompositionLocalOf { StudioExtendedColors() }

private val KeyForgeDarkScheme = darkColorScheme(
    primary = DarkPrimary,
    onPrimary = DarkOnPrimary,
    primaryContainer = DarkPrimaryContainer,
    onPrimaryContainer = DarkOnPrimaryContainer,
    secondary = DarkVerified,
    onSecondary = DarkOnVerified,
    secondaryContainer = DarkVerifiedContainer,
    onSecondaryContainer = DarkOnVerifiedContainer,
    tertiary = DarkWarning,
    onTertiary = DarkOnWarning,
    tertiaryContainer = DarkWarningContainer,
    onTertiaryContainer = DarkOnWarningContainer,
    error = DarkError,
    onError = DarkOnError,
    errorContainer = DarkErrorContainer,
    onErrorContainer = DarkOnErrorContainer,
    background = DarkBg,
    onBackground = DarkTextPrimary,
    surface = DarkToolbar,
    onSurface = DarkTextPrimary,
    surfaceVariant = DarkSurface,
    onSurfaceVariant = DarkTextSecondary,
    surfaceContainerLowest = DarkCodeSurface,
    surfaceContainerLow = DarkBg,
    surfaceContainer = DarkSurface,
    surfaceContainerHigh = DarkDialog,
    surfaceContainerHighest = Color(0xFF3A3A3A),
    outline = DarkBorder,
    outlineVariant = DarkBorder
)

private val KeyForgeLightScheme = lightColorScheme(
    primary = LightPrimary,
    onPrimary = LightOnPrimary,
    primaryContainer = LightPrimaryContainer,
    onPrimaryContainer = LightOnPrimaryContainer,
    secondary = LightVerified,
    onSecondary = LightOnVerified,
    secondaryContainer = LightVerifiedContainer,
    onSecondaryContainer = LightOnVerifiedContainer,
    tertiary = LightWarning,
    onTertiary = LightOnWarning,
    tertiaryContainer = LightWarningContainer,
    onTertiaryContainer = LightOnWarningContainer,
    error = LightError,
    onError = LightOnError,
    errorContainer = LightErrorContainer,
    onErrorContainer = LightOnErrorContainer,
    background = LightBg,
    onBackground = LightTextPrimary,
    surface = LightToolbar,
    onSurface = LightTextPrimary,
    surfaceVariant = LightSurface,
    onSurfaceVariant = LightTextSecondary,
    surfaceContainerLowest = LightCodeSurface,
    surfaceContainerLow = LightBg,
    surfaceContainer = LightSurface,
    surfaceContainerHigh = LightDialog,
    surfaceContainerHighest = Color(0xFFE4E4E4),
    outline = LightBorder,
    outlineVariant = LightBorder
)

private val DarkExtended = StudioExtendedColors(
    border = DarkBorder,
    toolbar = DarkToolbar,
    paneInactive = DarkBg,
    paneActive = DarkSurface,
    dialogSurface = DarkDialog,
    verified = DarkVerified,
    verifiedContainer = DarkVerifiedContainer,
    verifiedOnContainer = DarkOnVerifiedContainer,
    warning = DarkWarning,
    warningContainer = DarkWarningContainer,
    warningOnContainer = DarkOnWarningContainer,
    directive = DarkDirective,
    textMuted = DarkTextMuted,
    codeSurface = DarkCodeSurface,
    isDark = true
)

private val LightExtended = StudioExtendedColors(
    border = LightBorder,
    toolbar = LightToolbar,
    paneInactive = LightBg,
    paneActive = LightSurface,
    dialogSurface = LightDialog,
    verified = LightVerified,
    verifiedContainer = LightVerifiedContainer,
    verifiedOnContainer = LightOnVerifiedContainer,
    warning = LightWarning,
    warningContainer = LightWarningContainer,
    warningOnContainer = LightOnWarningContainer,
    directive = LightDirective,
    textMuted = LightTextMuted,
    codeSurface = LightCodeSurface,
    isDark = false
)

val KeyForgeShapes = Shapes(
    small = RoundedCornerShape(4.dp),
    medium = RoundedCornerShape(6.dp),
    large = RoundedCornerShape(8.dp),
    extraLarge = RoundedCornerShape(10.dp)
)

@Composable
fun KeyForgeTheme(
    themeMode: AppThemeMode = AppThemeMode.SYSTEM,
    content: @Composable () -> Unit
) {
    val useDark = when (themeMode) {
        AppThemeMode.SYSTEM -> isSystemInDarkTheme()
        AppThemeMode.DARK -> true
        AppThemeMode.LIGHT -> false
    }
    val extended = if (useDark) DarkExtended else LightExtended
    val scheme = if (useDark) KeyForgeDarkScheme else KeyForgeLightScheme
    CompositionLocalProvider(LocalStudioColors provides extended) {
        MaterialTheme(
            colorScheme = scheme,
            typography = KeyForgeTypography,
            shapes = KeyForgeShapes,
            content = content
        )
    }
}
