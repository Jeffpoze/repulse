@file:OptIn(ExperimentalLayoutApi::class)

package app.repulse.mobile.ui

import androidx.compose.animation.core.RepeatMode
import androidx.compose.animation.core.animateFloat
import androidx.compose.animation.core.infiniteRepeatable
import androidx.compose.animation.core.rememberInfiniteTransition
import androidx.compose.animation.core.tween
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.role
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.SpanStyle
import androidx.compose.ui.text.buildAnnotatedString
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.text.withStyle
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.TextUnit
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import app.repulse.core.model.MuscleGroup
import java.time.DayOfWeek
import java.time.format.TextStyle as JTextStyle
import java.util.Locale

/** "RE" in white, "PULSE" in mint, after the logo's wordmark. */
@Composable
fun Wordmark(size: TextUnit = 26.sp) {
    Text(
        buildAnnotatedString {
            append("RE")
            withStyle(SpanStyle(color = MaterialTheme.colorScheme.primary)) { append("PULSE") }
        },
        style = MaterialTheme.typography.headlineSmall.copy(fontSize = size, letterSpacing = 2.sp),
        modifier = Modifier.semantics { contentDescription = "REPULSE" },
    )
}

/** Small uppercase label above a section or value. */
@Composable
fun Eyebrow(text: String, modifier: Modifier = Modifier, accent: Boolean = false) {
    Text(
        text.uppercase(Locale.getDefault()),
        style = MaterialTheme.typography.labelSmall,
        color = if (accent) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.onSurfaceVariant,
        modifier = modifier.semantics { heading() },
    )
}

/** A charcoal panel. [highlight] adds a mint edge for the one card that matters most. */
@Composable
fun Panel(modifier: Modifier = Modifier, highlight: Boolean = false, onClick: (() -> Unit)? = null, content: @Composable () -> Unit) {
    val scheme = MaterialTheme.colorScheme
    val shape = MaterialTheme.shapes.large
    var m = modifier
        .fillMaxWidth()
        .clip(shape)
        .background(
            if (highlight) Brush.linearGradient(listOf(scheme.primaryContainer, scheme.surfaceContainer), start = Offset.Zero, end = Offset(900f, 900f))
            else Brush.linearGradient(listOf(scheme.surfaceContainer, scheme.surfaceContainer)),
        )
        .border(1.dp, if (highlight) scheme.primary.copy(alpha = .55f) else scheme.outlineVariant, shape)
    if (onClick != null) m = m.clickable(onClick = onClick).semantics { role = Role.Button }
    Column(m.padding(18.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) { content() }
}

/** Big number with unit and caption, e.g. "12 sets". */
@Composable
fun StatTile(value: String, unit: String?, label: String, modifier: Modifier = Modifier) {
    Column(
        modifier
            .clip(MaterialTheme.shapes.medium)
            .background(MaterialTheme.colorScheme.surfaceContainerHigh)
            .padding(horizontal = 14.dp, vertical = 12.dp)
            .clearAndSetSemantics { contentDescription = "$label: $value ${unit.orEmpty()}" },
    ) {
        Row(verticalAlignment = Alignment.Bottom) {
            Text(value, style = NumberStyle.copy(fontSize = 28.sp), color = MaterialTheme.colorScheme.onSurface)
            unit?.let {
                Text(" $it", style = MaterialTheme.typography.labelMedium, color = MaterialTheme.colorScheme.onSurfaceVariant, modifier = Modifier.padding(bottom = 5.dp))
            }
        }
        Text(label, style = MaterialTheme.typography.labelMedium, color = MaterialTheme.colorScheme.onSurfaceVariant, maxLines = 1, overflow = TextOverflow.Ellipsis)
    }
}

/** Monday-to-Sunday dots, mint for days with a finished workout. */
@Composable
fun WeekStrip(trained: Set<DayOfWeek>, today: DayOfWeek) {
    val scheme = MaterialTheme.colorScheme
    val names = DayOfWeek.entries.filter { it in trained }.joinToString { it.getDisplayName(JTextStyle.FULL, Locale.getDefault()) }
    Row(
        Modifier.fillMaxWidth().clearAndSetSemantics { contentDescription = if (trained.isEmpty()) "No workouts this week yet" else "Trained this week: $names" },
        horizontalArrangement = Arrangement.SpaceBetween,
    ) {
        for (d in DayOfWeek.entries) {
            val on = d in trained
            Column(horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.spacedBy(6.dp)) {
                Box(
                    Modifier
                        .size(30.dp)
                        .clip(CircleShape)
                        .background(if (on) scheme.primary else scheme.surfaceContainerHighest)
                        .border(if (d == today) 2.dp else 0.dp, if (d == today) scheme.primary else scheme.surfaceContainerHighest, CircleShape),
                    contentAlignment = Alignment.Center,
                ) {
                    if (on) Text("✓", color = scheme.onPrimary, style = MaterialTheme.typography.labelLarge)
                }
                Text(
                    d.getDisplayName(JTextStyle.NARROW, Locale.getDefault()),
                    style = MaterialTheme.typography.labelSmall,
                    color = if (d == today) scheme.primary else scheme.onSurfaceVariant,
                )
            }
        }
    }
}

/** Per-muscle bars for sets in the last 7 days; brighter means more work. */
@Composable
fun MuscleCoverage(sets: Map<MuscleGroup, Int>, modifier: Modifier = Modifier) {
    val scheme = MaterialTheme.colorScheme
    val groups = MuscleGroup.entries.filter { it != MuscleGroup.CARDIO }
    val max = (groups.maxOfOrNull { sets[it] ?: 0 } ?: 0).coerceAtLeast(1)
    FlowRow(modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp), verticalArrangement = Arrangement.spacedBy(8.dp), maxItemsInEachRow = 2) {
        for (g in groups) {
            val n = sets[g] ?: 0
            val f = n / max.toFloat()
            Column(
                Modifier
                    .weight(1f)
                    .clip(MaterialTheme.shapes.small)
                    .background(scheme.surfaceContainerHigh)
                    .padding(horizontal = 12.dp, vertical = 10.dp)
                    .clearAndSetSemantics { contentDescription = "${g.title}: $n sets in the last 7 days" },
                verticalArrangement = Arrangement.spacedBy(6.dp),
            ) {
                Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
                    Text(g.title, style = MaterialTheme.typography.labelLarge, color = if (n > 0) scheme.onSurface else scheme.onSurfaceVariant)
                    Text(if (n == 0) "—" else "$n", style = MaterialTheme.typography.labelLarge, color = if (n > 0) scheme.primary else scheme.onSurfaceVariant)
                }
                Box(Modifier.fillMaxWidth().height(4.dp).clip(RoundedCornerShape(2.dp)).background(scheme.surfaceContainerHighest)) {
                    if (n > 0) Box(Modifier.fillMaxWidth(f.coerceIn(.08f, 1f)).height(4.dp).clip(RoundedCornerShape(2.dp)).background(scheme.primary.copy(alpha = .35f + .65f * f)))
                }
            }
        }
    }
}

/** Small rounded tag, e.g. a muscle group. */
@Composable
fun Tag(text: String, accent: Boolean = false) {
    val scheme = MaterialTheme.colorScheme
    Text(
        text,
        style = MaterialTheme.typography.labelMedium,
        color = if (accent) scheme.onPrimaryContainer else scheme.onSurfaceVariant,
        modifier = Modifier
            .clip(CircleShape)
            .background(if (accent) scheme.primaryContainer else scheme.surfaceContainerHighest)
            .padding(horizontal = 10.dp, vertical = 4.dp),
    )
}

@Composable
fun TagRow(tags: List<String>, accent: Boolean = false) {
    if (tags.isEmpty()) return
    FlowRow(horizontalArrangement = Arrangement.spacedBy(6.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
        for (t in tags) Tag(t, accent)
    }
}

/** Circular progress used by the rest timer. [fraction] is the part remaining. */
@Composable
fun ProgressRing(fraction: Float, size: Dp, stroke: Dp = 10.dp, content: @Composable () -> Unit) {
    val scheme = MaterialTheme.colorScheme
    Box(Modifier.size(size), contentAlignment = Alignment.Center) {
        Canvas(Modifier.size(size)) {
            val w = stroke.toPx()
            val arc = Size(this.size.width - w, this.size.height - w)
            val tl = Offset(w / 2, w / 2)
            drawArc(scheme.surfaceContainerHighest, 0f, 360f, false, tl, arc, style = Stroke(w))
            drawArc(scheme.primary, -90f, 360f * fraction.coerceIn(0f, 1f), false, tl, arc, style = Stroke(w, cap = StrokeCap.Round))
        }
        content()
    }
}

/** Pulsing mint dot for "live" states. */
@Composable
fun LiveDot() {
    val t = rememberInfiniteTransition(label = "live")
    val a by t.animateFloat(.35f, 1f, infiniteRepeatable(tween(900), RepeatMode.Reverse), label = "alpha")
    Box(Modifier.size(10.dp).clip(CircleShape).background(MaterialTheme.colorScheme.primary.copy(alpha = a)))
}

/** Compact square-ish action tile for the home grid. */
@Composable
fun ActionTile(title: String, subtitle: String, onClick: () -> Unit, modifier: Modifier = Modifier) {
    Column(
        modifier
            .heightIn(min = 76.dp)
            .clip(MaterialTheme.shapes.medium)
            .background(MaterialTheme.colorScheme.surfaceContainer)
            .border(1.dp, MaterialTheme.colorScheme.outlineVariant, MaterialTheme.shapes.medium)
            .clickable(onClick = onClick)
            .semantics { role = Role.Button }
            .padding(14.dp),
        verticalArrangement = Arrangement.spacedBy(2.dp),
    ) {
        Text(title, style = MaterialTheme.typography.titleSmall)
        Text(subtitle, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant, maxLines = 2)
    }
}

/** Weekly goals behind the Summary rings: a sensible default, not medical advice. */
const val WEEKLY_WORKOUT_GOAL = 4
/** 150 active minutes a week is the common general-fitness guideline. */
const val WEEKLY_MINUTE_GOAL = 150

/** Concentric progress rings, outermost first. Values past 1 keep going round with a darker overlap. */
@Composable
fun ActivityRings(fractions: List<Float>, colors: List<Color>, size: Dp = 132.dp, stroke: Dp = 16.dp) {
    val animated = fractions.map { f ->
        androidx.compose.animation.core.animateFloatAsState(f.coerceAtLeast(0f), androidx.compose.animation.core.tween(900), label = "ring").value
    }
    Canvas(Modifier.size(size).clearAndSetSemantics {
        contentDescription = fractions.joinToString { "${(it * 100).toInt()} percent" }
    }) {
        val w = stroke.toPx()
        animated.forEachIndexed { i, f ->
            val inset = w / 2 + i * (w + 4.dp.toPx())
            val arcSize = Size(this.size.width - inset * 2, this.size.height - inset * 2)
            val tl = Offset(inset, inset)
            val c = colors[i % colors.size]
            drawArc(c.copy(alpha = .18f), 0f, 360f, false, tl, arcSize, style = Stroke(w))
            drawArc(c, -90f, 360f * f.coerceAtMost(1f), false, tl, arcSize, style = Stroke(w, cap = StrokeCap.Round))
            if (f > 1f) drawArc(c.copy(alpha = .75f), -90f, 360f * (f - 1f).coerceAtMost(1f), false, tl, arcSize, style = Stroke(w, cap = StrokeCap.Round))
        }
    }
}

/** Label over a big coloured value, as in the Summary activity card. */
@Composable
fun RingStat(label: String, value: String, unit: String?, color: Color) {
    Column {
        Text(label, style = MaterialTheme.typography.titleSmall)
        Row(verticalAlignment = Alignment.Bottom) {
            Text(value, style = NumberStyle.copy(fontSize = 26.sp), color = color)
            unit?.let { Text(" ${it.uppercase()}", style = NumberStyle.copy(fontSize = 14.sp), color = color, modifier = Modifier.padding(bottom = 3.dp)) }
        }
    }
}

/** History row: activity glyph in a tinted circle, title, sets in big mint, date. */
@Composable
fun RecentWorkoutRow(row: app.repulse.core.workout.HistoryRow, onClick: () -> Unit) {
    val scheme = MaterialTheme.colorScheme
    val glyph = glyphForTitle(row.title)
    Row(
        Modifier.fillMaxWidth().clip(MaterialTheme.shapes.large).background(scheme.surfaceContainer)
            .pressable(onClick = onClick).padding(16.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(14.dp),
    ) {
        Box(Modifier.size(52.dp).clip(CircleShape).background(scheme.primaryContainer), contentAlignment = Alignment.Center) {
            GlyphIcon(glyph, scheme.primary, 28.dp)
        }
        Column(Modifier.weight(1f)) {
            Text(row.title, style = MaterialTheme.typography.titleMedium, maxLines = 1, overflow = androidx.compose.ui.text.style.TextOverflow.Ellipsis)
            Row(verticalAlignment = Alignment.Bottom) {
                val minutes = row.endedAt?.let { java.time.Duration.between(row.startedAt, it).toMinutes() }
                val showTime = row.setCount == 0 && minutes != null
                Text(if (showTime) "$minutes" else "${row.setCount}", style = NumberStyle.copy(fontSize = 28.sp), color = scheme.primary)
                Text(if (showTime) " MIN" else " SETS", style = NumberStyle.copy(fontSize = 14.sp), color = scheme.primary, modifier = Modifier.padding(bottom = 4.dp))
                Spacer(Modifier.weight(1f))
                Text(
                    row.startedAt.atZone(java.time.ZoneId.systemDefault()).toLocalDate().format(java.time.format.DateTimeFormatter.ofPattern("EEE d MMM")),
                    style = MaterialTheme.typography.labelMedium, color = scheme.onSurfaceVariant, modifier = Modifier.padding(bottom = 4.dp),
                )
            }
        }
    }
}

fun glyphForTitle(title: String): Glyph = when {
    title.contains("walk", true) -> Glyph.WALK
    title.contains("run", true) -> Glyph.RUN
    title.contains("cycl", true) -> Glyph.CYCLE
    title.contains("wall", true) -> Glyph.WALL_PUSH_UP
    title.contains("push", true) -> Glyph.PUSH_UP
    title.contains("bowflex", true) || title.contains("pr3000", true) -> Glyph.MACHINE
    else -> Glyph.CUSTOM
}
