package com.example.ui.theme

import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Shapes
import androidx.compose.material3.darkColorScheme
import androidx.compose.material3.lightColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.unit.dp

private val TogetherDarkColorScheme = darkColorScheme(
    primary = ElectricIndigo,
    onPrimary = Color.White,
    primaryContainer = ObsidianCard,
    onPrimaryContainer = ElectricIndigoBright,
    secondary = AquaTeal,
    onSecondary = Color(0xFF032320),
    secondaryContainer = Color(0xFF103335),
    onSecondaryContainer = AquaTealBright,
    tertiary = VioletPulse,
    onTertiary = Color.White,
    tertiaryContainer = Color(0xFF2B1B46),
    onTertiaryContainer = Color(0xFFE9D5FF),
    background = ObsidianDeep,
    onBackground = TextPrimaryDark,
    surface = ObsidianSurface,
    onSurface = TextPrimaryDark,
    surfaceVariant = ObsidianElevated,
    onSurfaceVariant = TextSecondaryDark,
    surfaceContainerLow = ObsidianSurface,
    surfaceContainer = ObsidianElevated,
    surfaceContainerHigh = ObsidianCard,
    outline = ObsidianBorder,
    outlineVariant = Color(0xFF20273F),
    error = CoralRose,
    onError = Color.White
)

private val TogetherLightColorScheme = lightColorScheme(
    primary = ElectricIndigoDark,
    onPrimary = Color.White,
    primaryContainer = Color(0xFFE0E7FF),
    onPrimaryContainer = Color(0xFF1E1B4B),
    secondary = AquaTealDeep,
    onSecondary = Color.White,
    secondaryContainer = Color(0xFFCCFBF1),
    onSecondaryContainer = Color(0xFF134E4A),
    tertiary = Color(0xFF7E22CE),
    onTertiary = Color.White,
    tertiaryContainer = Color(0xFFF3E8FF),
    onTertiaryContainer = Color(0xFF3B0764),
    background = PorcelainBg,
    onBackground = TextPrimaryLight,
    surface = PorcelainSurface,
    onSurface = TextPrimaryLight,
    surfaceVariant = PorcelainElevated,
    onSurfaceVariant = TextSecondaryLight,
    surfaceContainerLow = PorcelainSurface,
    surfaceContainer = PorcelainElevated,
    surfaceContainerHigh = Color(0xFFE4EAF7),
    outline = PorcelainBorder,
    outlineVariant = Color(0xFFE8EDF6),
    error = Color(0xFFE11D48),
    onError = Color.White
)

val TogetherShapes = Shapes(
    extraSmall = RoundedCornerShape(8.dp),
    small = RoundedCornerShape(12.dp),
    medium = RoundedCornerShape(18.dp),
    large = RoundedCornerShape(24.dp),
    extraLarge = RoundedCornerShape(30.dp)
)

@Composable
fun TogetherTheme(
    darkTheme: Boolean = true,
    content: @Composable () -> Unit
) {
    val colorScheme = if (darkTheme) TogetherDarkColorScheme else TogetherLightColorScheme
    MaterialTheme(
        colorScheme = colorScheme,
        typography = TogetherTypography,
        shapes = TogetherShapes,
        content = content
    )
}
