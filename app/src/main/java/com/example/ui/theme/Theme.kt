package com.example.ui.theme

import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Shapes
import androidx.compose.material3.darkColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.staticCompositionLocalOf
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.unit.dp

data class StudioExtendedColors(
    val border: Color = SlateBorder,
    val verified: Color = EmeraldSecondary,
    val verifiedContainer: Color = EmeraldContainer,
    val verifiedOnContainer: Color = EmeraldOnContainer,
    val warning: Color = AmberTertiary,
    val warningContainer: Color = AmberContainer,
    val warningOnContainer: Color = AmberOnContainer,
    val directive: Color = VioletDirective,
    val textMuted: Color = TextMuted,
    val codeSurface: Color = Color(0xFF0A0E13)
)

val LocalStudioColors = staticCompositionLocalOf { StudioExtendedColors() }

private val KeyForgeDarkScheme = darkColorScheme(
    primary = CyanPrimary,
    onPrimary = CyanOnPrimary,
    primaryContainer = CyanContainer,
    onPrimaryContainer = CyanOnContainer,
    secondary = EmeraldSecondary,
    onSecondary = EmeraldOnSecondary,
    secondaryContainer = EmeraldContainer,
    onSecondaryContainer = EmeraldOnContainer,
    tertiary = AmberTertiary,
    onTertiary = AmberOnTertiary,
    tertiaryContainer = AmberContainer,
    onTertiaryContainer = AmberOnContainer,
    error = RoseError,
    onError = RoseOnError,
    errorContainer = RoseContainer,
    onErrorContainer = RoseOnContainer,
    background = ObsidianBg,
    onBackground = TextPrimary,
    surface = SlateSurface,
    onSurface = TextPrimary,
    surfaceVariant = SlateCard,
    onSurfaceVariant = TextSecondary,
    surfaceContainerLowest = ObsidianBg,
    surfaceContainerLow = SlateSurface,
    surfaceContainer = SlateCard,
    surfaceContainerHigh = SlateContainerHigh,
    outline = SlateBorder,
    outlineVariant = SlateBorder
)

val KeyForgeShapes = Shapes(
    small = RoundedCornerShape(10.dp),
    medium = RoundedCornerShape(14.dp),
    large = RoundedCornerShape(18.dp),
    extraLarge = RoundedCornerShape(24.dp)
)

@Composable
fun KeyForgeTheme(content: @Composable () -> Unit) {
    CompositionLocalProvider(LocalStudioColors provides StudioExtendedColors()) {
        MaterialTheme(
            colorScheme = KeyForgeDarkScheme,
            typography = KeyForgeTypography,
            shapes = KeyForgeShapes,
            content = content
        )
    }
}
