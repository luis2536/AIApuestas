package com.example.ui.theme

import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Shapes
import androidx.compose.material3.darkColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.ui.unit.dp

private val TeleportDarkColorScheme = darkColorScheme(
    primary = PrimaryLime,
    onPrimary = PrimaryLimeInk,
    primaryContainer = SecondaryPurpleFill,
    onPrimaryContainer = TextPrimary,
    secondary = SecondaryPurpleBorder,
    onSecondary = TextPrimary,
    secondaryContainer = SurfaceElevated,
    onSecondaryContainer = TextPrimary,
    tertiary = SafeCyan,
    onTertiary = BgObsidian,
    background = BgObsidian,
    onBackground = TextPrimary,
    surface = SurfaceSlate,
    onSurface = TextPrimary,
    surfaceVariant = SurfaceElevated,
    onSurfaceVariant = TextMuted,
    outline = SurfaceBorder,
    outlineVariant = SurfaceBorder,
    error = DangerMagenta,
    onError = TextPrimary,
)

private val TeleportShapes = Shapes(
    small = RoundedCornerShape(8.dp),
    medium = RoundedCornerShape(12.dp),
    large = RoundedCornerShape(16.dp),
    extraLarge = RoundedCornerShape(22.dp),
)

@Composable
fun TeleportTelemetryTheme(
    content: @Composable () -> Unit,
) {
    MaterialTheme(
        colorScheme = TeleportDarkColorScheme,
        typography = AppTypography,
        shapes = TeleportShapes,
        content = content,
    )
}
