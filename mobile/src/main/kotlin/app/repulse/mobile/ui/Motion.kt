package app.repulse.mobile.ui

import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.LinearEasing
import androidx.compose.animation.core.Spring
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.spring
import androidx.compose.animation.core.tween
import androidx.compose.animation.expandVertically
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.scaleIn
import androidx.compose.animation.scaleOut
import androidx.compose.animation.shrinkVertically
import androidx.compose.animation.togetherWith
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.interaction.collectIsPressedAsState
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.runtime.withFrameMillis
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.composed
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.shadow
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
import androidx.compose.ui.semantics.LiveRegionMode
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.liveRegion
import androidx.compose.ui.semantics.role
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch

/** Gentle spring press: things you tap sink slightly and settle back. */
fun Modifier.pressable(enabled: Boolean = true, role: Role = Role.Button, onClick: () -> Unit): Modifier = this.then(
    Modifier.pressScaleInternal(enabled, role, onClick),
)

@Composable
private fun pressScaleSpec() = spring<Float>(dampingRatio = Spring.DampingRatioMediumBouncy, stiffness = Spring.StiffnessMedium)

private fun Modifier.pressScaleInternal(enabled: Boolean, role: Role, onClick: () -> Unit): Modifier = this.composed {
    val source = remember { MutableInteractionSource() }
    val pressed by source.collectIsPressedAsState()
    val scale by animateFloatAsState(if (pressed && enabled) 0.965f else 1f, pressScaleSpec(), label = "press")
    graphicsLayer { scaleX = scale; scaleY = scale }
        .clickable(interactionSource = source, indication = null, enabled = enabled, role = role, onClick = onClick)
}

/** Round mint play button. */
@Composable
fun PlayButton(onClick: () -> Unit, enabled: Boolean = true, size: Dp = 60.dp, description: String = "Start") {
    val scheme = MaterialTheme.colorScheme
    Box(
        Modifier
            .size(size)
            .clip(CircleShape)
            .background(if (enabled) scheme.primary else scheme.surfaceContainerHighest)
            .pressable(enabled, onClick = onClick)
            .semantics { contentDescription = description },
        contentAlignment = Alignment.Center,
    ) { GlyphIcon(Glyph.PLAY, if (enabled) scheme.onPrimary else scheme.onSurfaceVariant, size * 0.46f) }
}

/** Round secondary button used beside the timer. */
@Composable
fun CircleButton(glyph: Glyph, description: String, onClick: () -> Unit, size: Dp = 60.dp, tint: Color = MaterialTheme.colorScheme.onSurface) {
    Box(
        Modifier
            .size(size)
            .clip(CircleShape)
            .background(MaterialTheme.colorScheme.surfaceContainerHighest)
            .pressable(onClick = onClick)
            .semantics { contentDescription = description },
        contentAlignment = Alignment.Center,
    ) { GlyphIcon(glyph, tint, size * 0.42f) }
}

/** A rounded option tile inside an activity card. Selected tiles glow mint. */
@Composable
fun OptionTile(label: String, selected: Boolean, onClick: () -> Unit, modifier: Modifier = Modifier, detail: String? = null) {
    val scheme = MaterialTheme.colorScheme
    val bg by animateColorAsState(if (selected) scheme.primaryContainer else scheme.surfaceContainerHigh, tween(220), label = "tile")
    val fg by animateColorAsState(if (selected) scheme.primary else scheme.onSurfaceVariant, tween(220), label = "tileText")
    Column(
        modifier
            .heightIn(min = 64.dp)
            .clip(RoundedCornerShape(20.dp))
            .background(bg)
            .pressable(onClick = onClick)
            .semantics { this.contentDescription = label + (detail?.let { ", $it" } ?: "") + if (selected) ", selected" else "" }
            .padding(horizontal = 12.dp, vertical = 10.dp),
        horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.Center,
    ) {
        Text(label, style = MaterialTheme.typography.titleSmall, color = fg, maxLines = 1)
        detail?.let { Text(it, style = MaterialTheme.typography.bodySmall, color = scheme.onSurfaceVariant, maxLines = 1) }
    }
}

/** A big activity card: glyph, title, play button and option tiles underneath. */
@Composable
fun ActivityCard(
    glyph: Glyph,
    title: String,
    subtitle: String?,
    onPlay: () -> Unit,
    playEnabled: Boolean = true,
    live: LiveCard? = null,
    content: @Composable () -> Unit = {},
) {
    val scheme = MaterialTheme.colorScheme
    val border by animateColorAsState(if (live != null) scheme.primary.copy(alpha = .6f) else Color.Transparent, label = "liveBorder")
    Column(
        Modifier
            .fillMaxWidth()
            .clip(RoundedCornerShape(30.dp))
            .background(
                if (live != null) Brush.verticalGradient(listOf(scheme.primaryContainer, scheme.surfaceContainer))
                else Brush.verticalGradient(listOf(scheme.surfaceContainerHigh, scheme.surfaceContainer)),
            )
            .border(1.5.dp, border, RoundedCornerShape(30.dp))
            .then(if (live != null) Modifier.pressable(onClick = live.onOpen) else Modifier)
            .padding(20.dp),
        verticalArrangement = Arrangement.spacedBy(14.dp),
    ) {
        Row(verticalAlignment = Alignment.Top) {
            Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(10.dp)) {
                GlyphIcon(glyph, scheme.primary, 44.dp)
                Text(title, style = MaterialTheme.typography.headlineSmall.copy(fontWeight = FontWeight.Bold))
                if (live != null) {
                    Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        if (!live.paused) LiveDot()
                        Text(if (live.paused) "PAUSED" else "LIVE", style = MaterialTheme.typography.labelSmall, color = scheme.primary)
                        Text(live.elapsed, style = NumberStyle.copy(fontSize = 22.sp), color = scheme.primary)
                    }
                    live.detail?.let { Text(it, style = MaterialTheme.typography.bodyMedium, color = scheme.onSurfaceVariant) }
                } else {
                    subtitle?.let { Text(it, style = MaterialTheme.typography.bodyMedium, color = scheme.onSurfaceVariant) }
                }
            }
            if (live != null) {
                Column(verticalArrangement = Arrangement.spacedBy(10.dp), horizontalAlignment = Alignment.CenterHorizontally) {
                    CircleButton(if (live.paused) Glyph.PLAY else Glyph.PAUSE, if (live.paused) "Resume $title" else "Pause $title", live.onPauseResume, size = 56.dp, tint = scheme.primary)
                    CircleButton(Glyph.CLOSE, "End $title", live.onEnd, size = 56.dp, tint = scheme.error)
                }
            } else {
                PlayButton(onPlay, playEnabled, description = "Start $title")
            }
        }
        if (live == null) content() else Text("Tap to open the live workout", style = MaterialTheme.typography.labelMedium, color = scheme.onSurfaceVariant)
    }
}

/** Live state shown on the card of the workout that's running. */
data class LiveCard(
    val elapsed: String,
    val paused: Boolean,
    val detail: String?,
    val onPauseResume: () -> Unit,
    val onEnd: () -> Unit,
    val onOpen: () -> Unit,
)

/**
 * Full-screen "Ready → 3 → 2 → 1" countdown with a gradient ring that sweeps closed. Tap to
 * skip, the corner button cancels. Ticks haptically on each number.
 */
@Composable
fun ReadyCountdown(title: String, glyph: Glyph, onDone: () -> Unit, onCancel: () -> Unit) {
    val scheme = MaterialTheme.colorScheme
    val haptics = LocalHapticFeedback.current
    val done by rememberUpdatedState(onDone)
    val ring = remember { Animatable(0f) }
    var label by remember { mutableStateOf("Ready") }
    var finished by remember { mutableStateOf(false) }
    fun finish() { if (!finished) { finished = true; done() } }

    LaunchedEffect(Unit) {
        launch { ring.animateTo(1f, tween(3_200, easing = LinearEasing)) }
        delay(800)
        for (n in 3 downTo 1) {
            label = n.toString()
            haptics.performHapticFeedback(HapticFeedbackType.TextHandleMove)
            delay(800)
        }
        haptics.performHapticFeedback(HapticFeedbackType.LongPress)
        finish()
    }

    Dialog(onDismissRequest = onCancel, properties = DialogProperties(usePlatformDefaultWidth = false, decorFitsSystemWindows = false)) {
        Box(
            Modifier
                .fillMaxSize()
                .background(Color.Black)
                .clickable(interactionSource = remember { MutableInteractionSource() }, indication = null) { finish() },
        ) {
            Box(
                Modifier.statusBarsPadding().padding(20.dp).size(52.dp).clip(CircleShape)
                    .background(scheme.primaryContainer)
                    .pressable(onClick = onCancel)
                    .semantics { contentDescription = "Cancel $title" },
                contentAlignment = Alignment.Center,
            ) { GlyphIcon(glyph, scheme.primary, 28.dp) }

            Column(Modifier.align(Alignment.Center), horizontalAlignment = Alignment.CenterHorizontally) {
                Box(contentAlignment = Alignment.Center) {
                    Canvas(Modifier.size(260.dp)) {
                        val w = 20.dp.toPx()
                        val arc = Size(size.width - w, size.height - w)
                        val tl = Offset(w / 2, w / 2)
                        drawArc(scheme.primary.copy(alpha = .18f), 0f, 360f, false, tl, arc, style = Stroke(w))
                        rotate(-90f) {
                            drawArc(
                                Brush.sweepGradient(listOf(scheme.primary, Color(0xFFB8F43A), scheme.primary)),
                                0f, 360f * ring.value, false, tl, arc, style = Stroke(w, cap = StrokeCap.Round),
                            )
                        }
                    }
                    AnimatedContent(
                        targetState = label,
                        transitionSpec = { (scaleIn(initialScale = .6f) + fadeIn()) togetherWith (scaleOut(targetScale = 1.4f) + fadeOut()) },
                        label = "count",
                    ) { text ->
                        Text(
                            text,
                            style = if (text == "Ready") MaterialTheme.typography.displaySmall else NumberStyle.copy(fontSize = 96.sp),
                            color = if (text == "Ready") scheme.onSurfaceVariant else scheme.onSurface,
                            modifier = Modifier.semantics { liveRegion = LiveRegionMode.Polite },
                        )
                    }
                }
                Spacer(Modifier.height(28.dp))
                Text(title, style = MaterialTheme.typography.headlineSmall)
                Spacer(Modifier.height(8.dp))
                Text("Tap to skip", style = MaterialTheme.typography.labelMedium, color = scheme.onSurfaceVariant)
            }
        }
    }
}

/** Live clock text with hundredths, updated every frame while running. */
@Composable
fun StopwatchText(elapsedMsAt: () -> Long, running: Boolean, color: Color) {
    var now by remember { mutableLongStateOf(elapsedMsAt()) }
    LaunchedEffect(running) {
        now = elapsedMsAt()
        while (running) withFrameMillis { now = elapsedMsAt() }
    }
    val total = now.coerceAtLeast(0)
    val h = total / 3_600_000
    val m = (total / 60_000) % 60
    val s = (total / 1_000) % 60
    val cs = (total / 10) % 100
    val text = if (h > 0) "%d:%02d:%02d".format(h, m, s) else "%02d:%02d.%02d".format(m, s, cs)
    Text(
        text,
        style = NumberStyle.copy(fontSize = 34.sp),
        color = color,
        modifier = Modifier.semantics { contentDescription = "Elapsed ${"%d minutes %d seconds".format(h * 60 + m, s)}" },
    )
}

/**
 * Floating control bar for a live workout: pause/resume, a running clock and a button that
 * opens the control sheet. The sheet slides up above it.
 */
@Composable
fun TimerPill(
    elapsedMsAt: () -> Long,
    paused: Boolean,
    onPauseResume: () -> Unit,
    sheetOpen: Boolean,
    onToggleSheet: () -> Unit,
    sheet: @Composable () -> Unit,
    modifier: Modifier = Modifier,
) {
    val scheme = MaterialTheme.colorScheme
    Column(
        modifier
            .fillMaxWidth()
            .navigationBarsPadding()
            .padding(horizontal = 12.dp, vertical = 8.dp)
            .shadow(24.dp, RoundedCornerShape(34.dp))
            .clip(RoundedCornerShape(34.dp))
            .background(scheme.surfaceContainerHigh)
            .padding(10.dp),
    ) {
        Box(Modifier.fillMaxWidth().padding(bottom = 6.dp), contentAlignment = Alignment.Center) {
            Box(Modifier.width(44.dp).height(5.dp).clip(CircleShape).background(scheme.onSurfaceVariant.copy(alpha = .5f)).clickable { onToggleSheet() })
        }
        Row(verticalAlignment = Alignment.CenterVertically) {
            CircleButton(if (paused) Glyph.PLAY else Glyph.PAUSE, if (paused) "Resume" else "Pause", onPauseResume)
            Box(Modifier.weight(1f), contentAlignment = Alignment.Center) {
                StopwatchText(elapsedMsAt, running = !paused, color = if (paused) scheme.onSurfaceVariant else scheme.primary)
            }
            CircleButton(if (sheetOpen) Glyph.CLOSE else Glyph.CHEVRON_UP, if (sheetOpen) "Close controls" else "More controls", onToggleSheet)
        }
        AnimatedVisibility(sheetOpen, enter = expandVertically() + fadeIn(), exit = shrinkVertically() + fadeOut()) {
            Column(Modifier.padding(top = 12.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) { sheet() }
        }
    }
}

/** A large pill-shaped action in the control sheet. */
@Composable
fun SheetAction(label: String, glyph: Glyph, onClick: () -> Unit, destructive: Boolean = false) {
    val scheme = MaterialTheme.colorScheme
    val tint = if (destructive) scheme.error else scheme.onSurface
    Row(
        Modifier
            .fillMaxWidth()
            .heightIn(min = 60.dp)
            .clip(RoundedCornerShape(30.dp))
            .background(if (destructive) scheme.error.copy(alpha = .16f) else scheme.surfaceContainerHighest)
            .pressable(onClick = onClick)
            .semantics(mergeDescendants = true) { role = Role.Button },
        horizontalArrangement = Arrangement.Center,
        verticalAlignment = Alignment.CenterVertically,
    ) {
        GlyphIcon(glyph, tint, 22.dp)
        Spacer(Modifier.width(10.dp))
        Text(label, style = MaterialTheme.typography.titleMedium, color = tint)
    }
}

/** One huge metric: number with a small unit, label underneath. */
@Composable
fun BigMetric(value: String, unit: String?, label: String, modifier: Modifier = Modifier, valueColor: Color = MaterialTheme.colorScheme.onSurface, size: Int = 64) {
    Column(modifier.semantics(mergeDescendants = true) { contentDescription = "$label: $value ${unit.orEmpty()}" }) {
        Row(verticalAlignment = Alignment.Bottom) {
            AnimatedContent(targetState = value, transitionSpec = { fadeIn(tween(160)) togetherWith fadeOut(tween(160)) }, label = "metric") { v ->
                Text(v, style = NumberStyle.copy(fontSize = size.sp, lineHeight = (size * 1.05).sp), color = valueColor)
            }
            unit?.let {
                Text(
                    it.uppercase(),
                    style = NumberStyle.copy(fontSize = (size * .42).sp),
                    color = valueColor,
                    modifier = Modifier.padding(start = 4.dp, bottom = (size * .12).dp),
                )
            }
        }
        Text(label, style = MaterialTheme.typography.titleSmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
    }
}
