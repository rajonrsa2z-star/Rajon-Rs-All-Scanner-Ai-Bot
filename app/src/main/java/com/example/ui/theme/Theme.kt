package com.example.ui.theme

import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Shapes
import androidx.compose.material3.darkColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.ui.unit.dp

private val ColorOutlineVariant = HairlineDivider.copy(alpha = 0.6f)

private val TerminalDarkColorScheme = darkColorScheme(
    primary = GoldAccent,
    onPrimary = ObsidianBg,
    primaryContainer = GoldAccentDim,
    onPrimaryContainer = GoldAccent,
    secondary = BuyMid,
    onSecondary = ObsidianBg,
    secondaryContainer = BuyBgTint,
    onSecondaryContainer = BuyLight,
    tertiary = InfoCyan,
    onTertiary = ObsidianBg,
    error = SellMid,
    onError = TextPrimary,
    errorContainer = SellBgTint,
    onErrorContainer = SellLight,
    background = ObsidianBg,
    onBackground = TextPrimary,
    surface = GraphiteBar,
    onSurface = TextPrimary,
    surfaceVariant = GraphiteRow,
    onSurfaceVariant = TextSecondary,
    outline = HairlineDivider,
    outlineVariant = ColorOutlineVariant,
)

private val TerminalShapes = Shapes(
    small = RoundedCornerShape(4.dp),
    medium = RoundedCornerShape(6.dp),
    large = RoundedCornerShape(8.dp),
)

@Composable
fun RajonFxTheme(
    content: @Composable () -> Unit,
) {
    // Forced dark terminal theme per user request
    MaterialTheme(
        colorScheme = TerminalDarkColorScheme,
        typography = AppTypography,
        shapes = TerminalShapes,
        content = content,
    )
}
