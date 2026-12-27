package com.example.ui.theme

import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Shapes
import androidx.compose.material3.darkColorScheme
import androidx.compose.material3.lightColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.unit.dp

private val ShuvoDarkColorScheme = darkColorScheme(
    primary = ElectricTeal,
    onPrimary = Color(0xFF042220),
    primaryContainer = Color(0xFF103835),
    onPrimaryContainer = Color(0xFF99F6E4),
    secondary = LuminousCyan,
    onSecondary = Color(0xFF062133),
    secondaryContainer = Color(0xFF102E47),
    onSecondaryContainer = Color(0xFFBAE6FD),
    tertiary = ManualAmber,
    onTertiary = Color(0xFF2B1800),
    tertiaryContainer = Color(0xFF3E2906),
    onTertiaryContainer = Color(0xFFFDE68A),
    background = MidnightBg,
    onBackground = DarkTextPrimary,
    surface = ObsidianSurface,
    onSurface = DarkTextPrimary,
    surfaceVariant = SlateCard,
    onSurfaceVariant = DarkMutedText,
    surfaceContainerLowest = MidnightBg,
    surfaceContainerLow = ObsidianSurface,
    surfaceContainer = SlateCard,
    surfaceContainerHigh = SlateElevated,
    outline = SlateBorder,
    outlineVariant = Color(0xFF202C42),
    error = DangerRose,
    onError = Color.White,
    errorContainer = Color(0xFF471221),
    onErrorContainer = Color(0xFFFECDD3),
)

private val ShuvoLightColorScheme = lightColorScheme(
    primary = DeepTeal,
    onPrimary = Color.White,
    primaryContainer = Color(0xFFCCFBF1),
    onPrimaryContainer = Color(0xFF0A3C38),
    secondary = DeepBlue,
    onSecondary = Color.White,
    secondaryContainer = Color(0xFFDBEAFE),
    onSecondaryContainer = Color(0xFF172554),
    tertiary = Color(0xFFB45309),
    onTertiary = Color.White,
    tertiaryContainer = Color(0xFFFEF3C7),
    onTertiaryContainer = Color(0xFF451A03),
    background = LightBg,
    onBackground = DeepInk,
    surface = LightSurface,
    onSurface = DeepInk,
    surfaceVariant = LightCard,
    onSurfaceVariant = MutedInk,
    surfaceContainerLowest = Color.White,
    surfaceContainerLow = LightBg,
    surfaceContainer = LightCard,
    surfaceContainerHigh = Color(0xFFE2E9F2),
    outline = LightBorder,
    outlineVariant = Color(0xFFE2E8F0),
    error = Color(0xFFBE123C),
    onError = Color.White,
    errorContainer = Color(0xFFFFE4E6),
    onErrorContainer = Color(0xFF4C0519),
)

private val ShuvoShapes = Shapes(
    small = RoundedCornerShape(10.dp),
    medium = RoundedCornerShape(16.dp),
    large = RoundedCornerShape(22.dp),
    extraLarge = RoundedCornerShape(28.dp),
)

@Composable
fun ShuvoTheme(
    darkTheme: Boolean = true,
    content: @Composable () -> Unit
) {
    val colorScheme = if (darkTheme) ShuvoDarkColorScheme else ShuvoLightColorScheme
    MaterialTheme(
        colorScheme = colorScheme,
        typography = AppTypography,
        shapes = ShuvoShapes,
        content = content
    )
}
