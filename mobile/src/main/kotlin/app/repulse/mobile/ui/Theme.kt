package app.repulse.mobile.ui

import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.darkColorScheme
import androidx.compose.material3.lightColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.ui.graphics.Color

private val Lime = Color(0xFFB8F43A)
private val DeepGreen = Color(0xFF07160E)

private val Dark = darkColorScheme(
    primary = Lime,
    onPrimary = Color(0xFF0B2000),
    primaryContainer = Color(0xFF2E5200),
    onPrimaryContainer = Color(0xFFD6FF9C),
    secondary = Color(0xFF9FD86A),
    onSecondary = Color(0xFF0B2000),
    background = DeepGreen,
    onBackground = Color(0xFFE4EDDC),
    surface = Color(0xFF0C1F15),
    onSurface = Color(0xFFE4EDDC),
    surfaceVariant = Color(0xFF1C3326),
    onSurfaceVariant = Color(0xFFC2D1BF),
    surfaceContainer = Color(0xFF10261A),
    surfaceContainerHigh = Color(0xFF163022),
    outline = Color(0xFF8B9C88),
)

private val Light = lightColorScheme(
    primary = Color(0xFF3A6A00),
    onPrimary = Color.White,
    primaryContainer = Color(0xFFC8F58A),
    onPrimaryContainer = Color(0xFF0E2000),
    secondary = Color(0xFF4A6631),
    background = Color(0xFFF7FBEF),
    surface = Color(0xFFF7FBEF),
)

@Composable
fun RepulseTheme(content: @Composable () -> Unit) {
    MaterialTheme(colorScheme = if (isSystemInDarkTheme()) Dark else Light, content = content)
}
