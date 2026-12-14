package com.example.ui.theme

import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Shapes
import androidx.compose.material3.darkColorScheme
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.runtime.Composable
import androidx.compose.ui.unit.dp

private val ColorOutlineSubtle = androidx.compose.ui.graphics.Color(0xFF1D293D)

private val AeroGridDarkColorScheme = darkColorScheme(
    primary = AviationCyan,
    onPrimary = CockpitObsidian,
    primaryContainer = AviationCyanContainer,
    onPrimaryContainer = AviationCyan,
    secondary = TelemetryEmerald,
    onSecondary = CockpitObsidian,
    secondaryContainer = TelemetryEmeraldContainer,
    onSecondaryContainer = TelemetryEmerald,
    tertiary = CautionAmber,
    onTertiary = CockpitObsidian,
    tertiaryContainer = CautionAmberContainer,
    onTertiaryContainer = CautionAmber,
    error = AlertRed,
    onError = TextPrimaryLight,
    errorContainer = AlertRedContainer,
    onErrorContainer = AlertRed,
    background = CockpitObsidian,
    onBackground = TextPrimaryLight,
    surface = HudSurfaceDark,
    onSurface = TextPrimaryLight,
    surfaceVariant = HudSurfaceElevated,
    onSurfaceVariant = TextSecondaryMuted,
    outline = HudBorderSubtle,
    outlineVariant = ColorOutlineSubtle
)

private val AeroGridShapes = Shapes(
    small = RoundedCornerShape(8.dp),
    medium = RoundedCornerShape(14.dp),
    large = RoundedCornerShape(20.dp),
    extraLarge = RoundedCornerShape(28.dp)
)

@Composable
fun AeroGridTheme(
    content: @Composable () -> Unit
) {
    MaterialTheme(
        colorScheme = AeroGridDarkColorScheme,
        typography = AeroGridTypography,
        shapes = AeroGridShapes,
        content = content
    )
}
