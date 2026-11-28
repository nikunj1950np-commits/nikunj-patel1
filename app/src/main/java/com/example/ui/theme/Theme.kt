package com.example.ui.theme

import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.darkColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.ui.graphics.Color

private val TradingTerminalColorScheme = darkColorScheme(
    primary = TelemetryCyan,
    onPrimary = ObsidianCanvas,
    primaryContainer = TelemetryCyanBg,
    onPrimaryContainer = TelemetryCyan,
    secondary = SaffronAmber,
    onSecondary = ObsidianCanvas,
    secondaryContainer = SaffronAmberBg,
    onSecondaryContainer = SaffronAmber,
    tertiary = BullishEmerald,
    onTertiary = ObsidianCanvas,
    tertiaryContainer = BullishEmeraldBg,
    onTertiaryContainer = BullishEmerald,
    error = BearishCrimson,
    onError = Color.White,
    errorContainer = BearishCrimsonBg,
    onErrorContainer = BearishCrimson,
    background = ObsidianCanvas,
    onBackground = TextPrimary,
    surface = CarbonSurface,
    onSurface = TextPrimary,
    surfaceVariant = SlateCard,
    onSurfaceVariant = TextSecondary,
    surfaceContainerHigh = ElevatedSlate,
    outline = HairlineBorder,
    outlineVariant = Color(0xFF1E293B)
)

@Composable
fun IndiaUsWatchTheme(
    content: @Composable () -> Unit
) {
    MaterialTheme(
        colorScheme = TradingTerminalColorScheme,
        typography = TerminalTypography,
        content = content
    )
}
