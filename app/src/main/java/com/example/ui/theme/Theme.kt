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
    primary = SignalTeal,
    onPrimary = Color(0xFF00291F),
    primaryContainer = SignalTealContainerDark,
    onPrimaryContainer = Color(0xFF7BFAD8),
    secondary = SignalAmber,
    onSecondary = Color(0xFF2B1D00),
    secondaryContainer = SignalAmberContainerDark,
    onSecondaryContainer = Color(0xFFFFDFA0),
    tertiary = SignalCyan,
    onTertiary = Color(0xFF002436),
    background = ObsidianBg,
    onBackground = TextPrimaryDark,
    surface = SlateSurface,
    onSurface = TextPrimaryDark,
    surfaceVariant = SlateSurfaceVariant,
    onSurfaceVariant = TextSecondaryDark,
    surfaceContainerLow = Color(0xFF0F171E),
    surfaceContainer = SlateSurface,
    surfaceContainerHigh = SlateSurfaceVariant,
    outline = SlateOutline,
    outlineVariant = Color(0xFF21303C),
    error = StatusError,
    onError = Color.White,
    errorContainer = StatusErrorContainerDark,
    onErrorContainer = Color(0xFFFCA5A5)
)

private val LightColorScheme = lightColorScheme(
    primary = SignalTealDark,
    onPrimary = Color.White,
    primaryContainer = SignalTealContainerLight,
    onPrimaryContainer = Color(0xFF00382B),
    secondary = SignalAmberDark,
    onSecondary = Color.White,
    secondaryContainer = SignalAmberContainerLight,
    onSecondaryContainer = Color(0xFF3A2500),
    tertiary = Color(0xFF0284C7),
    onTertiary = Color.White,
    background = MistBg,
    onBackground = TextPrimaryLight,
    surface = PureSurface,
    onSurface = TextPrimaryLight,
    surfaceVariant = MistSurfaceVariant,
    onSurfaceVariant = TextSecondaryLight,
    surfaceContainerLow = Color(0xFFF8FAFB),
    surfaceContainer = PureSurface,
    surfaceContainerHigh = MistSurfaceVariant,
    outline = MistOutline,
    outlineVariant = Color(0xFFDCE7EC),
    error = StatusError,
    onError = Color.White,
    errorContainer = StatusErrorContainerLight,
    onErrorContainer = Color(0xFF991B1B)
)

val YakinAgShapes = Shapes(
    small = RoundedCornerShape(10.dp),
    medium = RoundedCornerShape(16.dp),
    large = RoundedCornerShape(22.dp),
    extraLarge = RoundedCornerShape(28.dp)
)

@Composable
fun YakinAgTheme(
    darkTheme: Boolean = isSystemInDarkTheme(),
    content: @Composable () -> Unit
) {
    val colorScheme = if (darkTheme) DarkColorScheme else LightColorScheme

    MaterialTheme(
        colorScheme = colorScheme,
        typography = YakinAgTypography,
        shapes = YakinAgShapes,
        content = content
    )
}
