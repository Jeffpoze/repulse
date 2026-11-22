package app.repulse.mobile.ui

import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Shapes
import androidx.compose.material3.Typography
import androidx.compose.material3.darkColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp

/** True black with green-tinted cards and electric mint. Mint marks actions and selected states; lime only accents rings. */
object Palette {
    val Graphite = Color(0xFF000000)
    val Charcoal = Color(0xFF111A15)
    val CharcoalHigh = Color(0xFF18241D)
    val CharcoalHighest = Color(0xFF213027)
    val Mint = Color(0xFF55E6B1)
    val MintDeep = Color(0xFF0D3325)
    /** From the REPULSE logo; used only in ring gradients. */
    val Lime = Color(0xFFB8F43A)
    val SoftWhite = Color(0xFFF2F4F5)
    val Muted = Color(0xFFA3ABB2)
    val Line = Color(0xFF2B3A31)
    val Coral = Color(0xFFFF777A)
    /** The machine's tower colour, kept so the drawing looks like the real PR3000. */
    val BowflexRed = Color(0xFFD23B3F)
}

private val Scheme = darkColorScheme(
    primary = Palette.Mint,
    onPrimary = Color(0xFF032A1C),
    primaryContainer = Palette.MintDeep,
    onPrimaryContainer = Color(0xFFB4F7DD),
    secondary = Color(0xFF9DB0BF),
    onSecondary = Palette.Graphite,
    secondaryContainer = Palette.CharcoalHighest,
    onSecondaryContainer = Palette.SoftWhite,
    tertiary = Palette.BowflexRed,
    onTertiary = Color.White,
    background = Palette.Graphite,
    onBackground = Palette.SoftWhite,
    surface = Palette.Graphite,
    onSurface = Palette.SoftWhite,
    surfaceVariant = Palette.Charcoal,
    onSurfaceVariant = Palette.Muted,
    surfaceContainerLowest = Color(0xFF050806),
    surfaceContainerLow = Color(0xFF0B120E),
    surfaceContainer = Palette.Charcoal,
    surfaceContainerHigh = Palette.CharcoalHigh,
    surfaceContainerHighest = Palette.CharcoalHighest,
    outline = Palette.Line,
    outlineVariant = Color(0xFF1C2821),
    error = Palette.Coral,
    onError = Color(0xFF3B0809),
    scrim = Color.Black,
)

private val base = Typography()

private val Type = Typography(
    displayLarge = base.displayLarge.copy(fontWeight = FontWeight.Black, letterSpacing = (-1).sp),
    displayMedium = base.displayMedium.copy(fontWeight = FontWeight.Black, letterSpacing = (-0.5).sp),
    displaySmall = base.displaySmall.copy(fontWeight = FontWeight.Bold, letterSpacing = (-0.5).sp),
    headlineLarge = base.headlineLarge.copy(fontWeight = FontWeight.Bold),
    headlineMedium = base.headlineMedium.copy(fontWeight = FontWeight.Bold),
    headlineSmall = base.headlineSmall.copy(fontWeight = FontWeight.Bold),
    titleLarge = base.titleLarge.copy(fontWeight = FontWeight.Bold),
    titleMedium = base.titleMedium.copy(fontWeight = FontWeight.SemiBold),
    titleSmall = base.titleSmall.copy(fontWeight = FontWeight.SemiBold),
    labelSmall = base.labelSmall.copy(fontWeight = FontWeight.SemiBold, letterSpacing = 1.4.sp),
)

/** Tabular figures so live timers and counters don't jitter. */
val NumberStyle = TextStyle(fontWeight = FontWeight.Black, fontFeatureSettings = "tnum", letterSpacing = (-0.5).sp)

@Composable
fun RepulseTheme(content: @Composable () -> Unit) {
    // Always dark: the app is used in a home gym and the palette is designed for it.
    MaterialTheme(
        colorScheme = Scheme,
        typography = Type,
        shapes = Shapes(
            extraSmall = RoundedCornerShape(8.dp),
            small = RoundedCornerShape(12.dp),
            medium = RoundedCornerShape(18.dp),
            large = RoundedCornerShape(24.dp),
            extraLarge = RoundedCornerShape(32.dp),
        ),
        content = content,
    )
}
