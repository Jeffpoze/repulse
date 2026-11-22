package app.repulse.wear

import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.LinearEasing
import androidx.compose.animation.core.Spring
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.spring
import androidx.compose.animation.core.tween
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.scaleIn
import androidx.compose.animation.scaleOut
import androidx.compose.animation.togetherWith
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.interaction.collectIsPressedAsState
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.composed
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.drawscope.rotate
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.compose.ui.platform.LocalHapticFeedback
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.wear.compose.material.Text
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch

internal object WearPalette {
    val Black = Color(0xFF000000)
    val Card = Color(0xFF121C16)
    val CardHigh = Color(0xFF1B2820)
    val Mint = Color(0xFF55E6B1)
    val MintDeep = Color(0xFF0D3325)
    val Lime = Color(0xFFB8F43A)
    val Muted = Color(0xFFA3ABB2)
    val Coral = Color(0xFFFF777A)
}

internal val WatchNumber = TextStyle(fontWeight = FontWeight.Black, fontFeatureSettings = "tnum", letterSpacing = (-0.5).sp, color = Color.White)

/** Spring "sink" on press, like the phone. */
internal fun Modifier.watchPressable(enabled: Boolean = true, onClick: () -> Unit): Modifier = this.composed {
    val source = remember { MutableInteractionSource() }
    val pressed by source.collectIsPressedAsState()
    val scale by animateFloatAsState(if (pressed && enabled) 0.94f else 1f, spring(Spring.DampingRatioMediumBouncy, Spring.StiffnessMedium), label = "press")
    graphicsLayer { scaleX = scale; scaleY = scale }
        .clickable(interactionSource = source, indication = null, enabled = enabled, role = Role.Button, onClick = onClick)
}

/** Round button with a glyph; [primary] makes it lime. */
@Composable
internal fun RoundGlyphButton(glyph: Glyph, description: String, onClick: () -> Unit, size: Dp = 52.dp, primary: Boolean = false, tint: Color? = null, enabled: Boolean = true) {
    Box(
        Modifier.size(size).clip(CircleShape)
            .background(if (primary) WearPalette.Lime else WearPalette.CardHigh)
            .watchPressable(enabled, onClick)
            .semantics { contentDescription = description },
        contentAlignment = Alignment.Center,
    ) {
        GlyphIcon(glyph, tint ?: if (primary) Color.Black else Color.White, size * 0.46f)
    }
}

/** Round action with a caption, for the controls page. */
@Composable
internal fun RoundAction(glyph: Glyph, label: String, onClick: () -> Unit, tint: Color, background: Color) {
    Column(horizontalAlignment = Alignment.CenterHorizontally) {
        Box(
            Modifier.size(54.dp).clip(CircleShape).background(background).watchPressable(onClick = onClick)
                .semantics { contentDescription = label },
            contentAlignment = Alignment.Center,
        ) { GlyphIcon(glyph, tint, 26.dp) }
        Text(label, fontSize = 12.sp, color = Color.White, modifier = Modifier.padding(top = 3.dp))
    }
}

/** An activity card on the watch home: glyph, title, subtitle and a small play circle. */
@Composable
internal fun WatchActivityCard(glyph: Glyph, title: String, subtitle: String?, onClick: () -> Unit, highlight: Boolean = false) {
    Row(
        Modifier.fillMaxWidth().heightIn(min = 60.dp).clip(RoundedCornerShape(26.dp))
            .background(if (highlight) WearPalette.MintDeep else WearPalette.Card)
            .watchPressable(onClick = onClick)
            .padding(horizontal = 14.dp, vertical = 10.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        GlyphIcon(glyph, WearPalette.Mint, 28.dp)
        Column(Modifier.weight(1f).padding(horizontal = 10.dp)) {
            Text(title, fontSize = 15.sp, fontWeight = FontWeight.Bold, color = Color.White, maxLines = 1)
            subtitle?.let { Text(it, fontSize = 11.sp, color = WearPalette.Muted, maxLines = 1) }
        }
        Box(Modifier.size(28.dp).clip(CircleShape).background(WearPalette.Lime), contentAlignment = Alignment.Center) {
            GlyphIcon(Glyph.PLAY, Color.Black, 14.dp)
        }
    }
}

/** Numbered set dots: done ones filled lime, the current one outlined. */
@Composable
internal fun SetDots(done: Int, target: Int) {
    Row(horizontalArrangement = Arrangement.spacedBy(4.dp)) {
        for (i in 1..target.coerceAtMost(8)) {
            val isDone = i <= done
            val isCurrent = i == done + 1
            Box(
                Modifier.size(18.dp).clip(CircleShape)
                    .background(if (isDone) WearPalette.Lime else if (isCurrent) WearPalette.CardHigh else WearPalette.Card),
                contentAlignment = Alignment.Center,
            ) {
                Text("$i", fontSize = 10.sp, fontWeight = FontWeight.Bold, color = if (isDone) Color.Black else if (isCurrent) WearPalette.Lime else WearPalette.Muted)
            }
        }
    }
}

/** Soft green glow behind the start screen. */
internal fun Modifier.radialGlow(): Modifier = this.background(
    Brush.radialGradient(listOf(WearPalette.Mint.copy(alpha = .22f), WearPalette.MintDeep.copy(alpha = .35f), Color.Black), radius = 520f),
)

/** A ring around the watch face, e.g. rest time remaining. */
@Composable
internal fun EdgeRing(fraction: Float, color: Color, modifier: Modifier = Modifier) {
    val f by animateFloatAsState(fraction.coerceIn(0f, 1f), tween(400), label = "edge")
    Canvas(modifier.fillMaxSize()) {
        val w = 7.dp.toPx()
        val arc = Size(size.width - w, size.height - w)
        val tl = Offset(w / 2, w / 2)
        drawArc(color.copy(alpha = .16f), 0f, 360f, false, tl, arc, style = Stroke(w))
        drawArc(color, -90f, 360f * f, false, tl, arc, style = Stroke(w, cap = StrokeCap.Round))
    }
}

/** Full-screen Ready → 3 → 2 → 1 on the watch, with a sweeping ring. Tap to skip. */
@Composable
internal fun WatchCountdown(title: String, glyph: Glyph, onDone: () -> Unit) {
    val haptics = LocalHapticFeedback.current
    val done by rememberUpdatedState(onDone)
    val ring = remember { Animatable(0f) }
    var label by remember { mutableStateOf("Ready") }
    var finished by remember { mutableStateOf(false) }
    fun finish() { if (!finished) { finished = true; done() } }
    LaunchedEffect(Unit) {
        launch { ring.animateTo(1f, tween(3_000, easing = LinearEasing)) }
        delay(750)
        for (n in 3 downTo 1) {
            label = "$n"
            haptics.performHapticFeedback(HapticFeedbackType.TextHandleMove)
            delay(750)
        }
        haptics.performHapticFeedback(HapticFeedbackType.LongPress)
        finish()
    }
    Box(
        Modifier.fillMaxSize().background(Color.Black)
            .clickable(interactionSource = remember { MutableInteractionSource() }, indication = null) { finish() },
        contentAlignment = Alignment.Center,
    ) {
        Canvas(Modifier.fillMaxSize().padding(10.dp)) {
            val w = 12.dp.toPx()
            val arc = Size(size.width - w, size.height - w)
            val tl = Offset(w / 2, w / 2)
            drawArc(WearPalette.Mint.copy(alpha = .18f), 0f, 360f, false, tl, arc, style = Stroke(w))
            rotate(-90f) {
                drawArc(Brush.sweepGradient(listOf(WearPalette.Mint, WearPalette.Lime, WearPalette.Mint)), 0f, 360f * ring.value, false, tl, arc, style = Stroke(w, cap = StrokeCap.Round))
            }
        }
        Column(horizontalAlignment = Alignment.CenterHorizontally) {
            AnimatedContent(
                targetState = label,
                transitionSpec = { (scaleIn(initialScale = .6f) + fadeIn()) togetherWith (scaleOut(targetScale = 1.4f) + fadeOut()) },
                label = "count",
            ) { t ->
                Text(t, style = if (t == "Ready") WatchNumber.copy(fontSize = 30.sp, color = WearPalette.Muted) else WatchNumber.copy(fontSize = 64.sp))
            }
            Row(verticalAlignment = Alignment.CenterVertically, modifier = Modifier.padding(top = 6.dp)) {
                GlyphIcon(glyph, WearPalette.Mint, 16.dp)
                Text(" $title", fontSize = 13.sp, color = Color.White, textAlign = TextAlign.Center)
            }
        }
    }
}

/** Quiet secondary row (History, settings) that matches the activity cards. */
@Composable
internal fun WatchRow(title: String, subtitle: String? = null, onClick: () -> Unit, accent: Boolean = false) {
    Column(
        Modifier.fillMaxWidth().heightIn(min = 48.dp).clip(RoundedCornerShape(24.dp))
            .background(WearPalette.Card)
            .watchPressable(onClick = onClick)
            .padding(horizontal = 16.dp, vertical = 8.dp),
        verticalArrangement = Arrangement.Center,
    ) {
        Text(title, fontSize = 14.sp, fontWeight = FontWeight.SemiBold, color = if (accent) WearPalette.Mint else Color.White, maxLines = 1)
        subtitle?.let { Text(it, fontSize = 11.sp, color = WearPalette.Muted, maxLines = 2) }
    }
}
