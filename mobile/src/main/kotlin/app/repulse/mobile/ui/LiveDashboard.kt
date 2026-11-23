package app.repulse.mobile.ui

import app.repulse.core.activity.estimatedCalories
import androidx.compose.foundation.Canvas
import androidx.compose.ui.draw.clip
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.widthIn
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import app.repulse.core.activity.BURN_RATE_MAX
import app.repulse.core.activity.BurnRateWindow
import app.repulse.core.activity.OutdoorActivity
import app.repulse.core.activity.preferMeasured
import app.repulse.core.database.HeartRateSampleEntity
import app.repulse.core.model.Exercise
import app.repulse.core.model.ExerciseId
import app.repulse.core.model.HeartRate
import app.repulse.core.model.RodLoad
import app.repulse.core.model.SessionStatus
import app.repulse.core.model.Side
import app.repulse.core.model.WorkoutSession
import app.repulse.core.model.formatDuration
import app.repulse.core.model.formatNumber
import app.repulse.core.model.progress
import app.repulse.core.workout.ActiveTime
import app.repulse.core.workout.RestPolicy
import java.time.Instant

/**
 * The live workout dashboard: a hero (the PR3000 with the current station for Bowflex, otherwise
 * a timer dial with the burn rate as an arc), a burn-rate ruler, tiles for the workout type and a
 * scrolling heart-rate graph. Calories are the ones NutriJournal counts as Burned: the watch's
 * measurement when it tracked the workout, otherwise the estimate, marked "est.".
 */
@Composable
internal fun LiveDashboard(s: WorkoutSession, byId: Map<ExerciseId, Exercise>) {
    val c = LocalContainer.current
    rememberTicker(1000)
    val paused = s.status == SessionStatus.PAUSED
    val outdoor = OutdoorActivity.of(s)
    val elapsed = ActiveTime.elapsedMs(s.clock, c.clock) / 1000
    val weight by c.cardio.weight.collectAsStateWithLifecycle()
    val reading by c.cardio.reading.collectAsStateWithLifecycle()
    val meters = if (outdoor != null) reading?.takeIf { it.sessionId == s.id }?.meters ?: c.cardio.meters(s.id) else 0.0
    val measured by remember(s.id) { c.measuredCalories.observe(s.id.value) }.collectAsStateWithLifecycle(initialValue = null)
    val kcal = preferMeasured(measured, weight, elapsed, estimatedCalories(s, weight, elapsed, meters))
    val window = remember(s.id) { BurnRateWindow() }
    val rate = kcal?.let { window.add(elapsed, it.active) }
    val liveHr by c.lastPhoneHeartRate.collectAsStateWithLifecycle()
    val bpm = HeartRate.current(liveHr?.takeIf { it.first == s.id.value }?.second, Instant.now())
    val samples by remember(s.id) { c.heartRates.observeSamples(s.id) }.collectAsStateWithLifecycle(initialValue = emptyList())
    // The current exercise when it's on the PR3000 (it has a station).
    val bowflex = s.currentExerciseId?.let { byId[it] }?.takeIf { it.station != null }

    val restLeft = s.rest?.let { RestPolicy.remainingMs(it, c.clock) }?.takeIf { it > 0 }
    val watchReps by c.lastPhoneReps.collectAsStateWithLifecycle()
    val names = remember(byId) { byId.mapValues { it.value.name } }

    Column(Modifier.fillMaxWidth(), verticalArrangement = Arrangement.spacedBy(16.dp)) {
        // The live timer: heart rate, running time, rest inside the ring, the set and watch reps.
        LiveTimerRing(
            elapsedMs = ActiveTime.elapsedMs(s.clock, c.clock), bpm = bpm, paused = paused,
            restLeftMs = restLeft, restTotalSec = s.rest?.durationSec,
            rate = rate, measured = kcal?.measured == true,
            modifier = Modifier.align(Alignment.CenterHorizontally),
        )
        if (outdoor == null) {
            val setLine = app.repulse.core.workout.LiveWorkout.setLabel(s) { names[it] }
            val counted = watchReps?.takeIf { it.first == s.id.value }?.second
            Column(Modifier.fillMaxWidth(), horizontalAlignment = Alignment.CenterHorizontally) {
                setLine?.let { Text(it, style = MaterialTheme.typography.titleMedium, textAlign = androidx.compose.ui.text.style.TextAlign.Center) }
                counted?.let { Text("$it reps · counting on the watch", style = MaterialTheme.typography.labelLarge, color = MaterialTheme.colorScheme.primary) }
            }
        }
        if (bowflex != null) BowflexHero(s, bowflex, paused)
        BurnRuler(rate, kcal?.measured == true)

        val tiles = buildList {
            add(Triple(formatDuration(elapsed), null, "Time"))
            if (outdoor != null) {
                add(Triple(if (meters >= 1000) formatNumber(meters / 1000) else meters.toInt().toString(), if (meters >= 1000) "km" else "m", "Distance"))
                if (outdoor == OutdoorActivity.CYCLE) {
                    add(Triple(if (elapsed > 0 && meters > 0) formatNumber(meters / elapsed * 3.6) else "—", "km/h", "Speed"))
                } else {
                    add(Triple(if (meters >= 10 && elapsed > 0) formatDuration((elapsed * 1000 / meters).toLong()) else "—", "/km", "Pace"))
                }
                // Incline needs a treadmill feed; the tile appears once one reports it.
                if (outdoor == OutdoorActivity.WALK) {
                    add(Triple((reading?.takeIf { it.sessionId == s.id }?.steps ?: c.cardio.steps(s.id))?.toString() ?: "—", null, "Steps"))
                }
            } else {
                val p = s.progress(s.currentIndex)
                val se = s.exercises.getOrNull(s.currentIndex)
                add(
                    Triple(
                        p?.let { if (it.target != null) "${minOf(it.next, it.target!!)}/${it.target}" else "${it.done}" } ?: "—",
                        "sets",
                        se?.targetReps?.let { "Set · $it reps" } ?: "Sets",
                    ),
                )
                if (bowflex != null) {
                    val rods = lastRods(s, bowflex.id)
                    add(Triple(rods?.let { "${it.nominalLb(Side.LEFT)}/${it.nominalLb(Side.RIGHT)}" } ?: "—", "lb", "Rods L/R"))
                }
                val reps = s.liveSets.sumOf { it.measurement.reps ?: 0 }
                val rodVolume = s.liveSets.sumOf { set ->
                    val r = set.measurement.rods ?: return@sumOf 0
                    (set.measurement.reps ?: 0) * (r.nominalLb(Side.LEFT) + r.nominalLb(Side.RIGHT))
                }
                if (rodVolume > 0) add(Triple("%,d".format(rodVolume), "lb", "Volume · $reps reps"))
                else add(Triple(reps.toString(), null, "Total reps"))
            }
            add(Triple(kcal?.active?.toString() ?: "—", "cal", calorieLabel("Active calories", kcal)))
            add(Triple(bpm?.toString() ?: "—", "bpm", if (bpm != null) "Heart rate" else "Heart rate · watch"))
            if (outdoor == null) {
                val rest = s.rest
                val remaining = rest?.let { RestPolicy.remainingMs(it, c.clock) }?.takeIf { it > 0 }
                add(Triple(remaining?.let { formatDuration((it + 999) / 1000) } ?: "—", null, if (remaining != null) "Rest left" else "Rest"))
            }
        }
        tiles.chunked(2).forEach { row ->
            Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                row.forEach { (value, unit, label) -> StatTile(value, unit, label, Modifier.weight(1f)) }
                if (row.size == 1) Spacer(Modifier.weight(1f))
            }
        }
        if (outdoor != null) LiveTrail(s)
        LiveHeartGraph(samples)
    }
}

/** Bowflex hero: the machine with the current station highlighted, the exercise and its set. */
@Composable
private fun BowflexHero(s: WorkoutSession, e: Exercise, paused: Boolean) {
    val scheme = MaterialTheme.colorScheme
    val p = s.progress(s.currentIndex)
    val se = s.exercises.getOrNull(s.currentIndex)
    val resting = s.rest != null
    Column(Modifier.fillMaxWidth(), horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.spacedBy(6.dp)) {
        Pr3000Schematic(
            selected = e.station, onSelect = {}, onRods = null, controls = false,
            moving = !paused && !resting, floorSeated = e.id == app.repulse.core.model.Seed.Ids.FLOOR_SEATED_ROW,
            modifier = Modifier.widthIn(max = 280.dp),
        )
        Text(e.name, style = MaterialTheme.typography.headlineSmall.copy(fontWeight = FontWeight.Bold), color = scheme.primary)
        val setLine = when {
            p == null -> null
            p.target == null -> "${p.done} sets"
            p.complete -> "All ${p.target} sets done"
            else -> "Set ${p.next} of ${p.target}"
        }
        Text(listOfNotNull(setLine, se?.targetReps?.let { "$it reps" }).joinToString(" · "), style = MaterialTheme.typography.titleMedium)
        lastRods(s, e.id)?.let { Text("Left ${it.nominalLb(Side.LEFT)} lb · Right ${it.nominalLb(Side.RIGHT)} lb", color = scheme.onSurfaceVariant) }
    }
}

private fun lastRods(s: WorkoutSession, id: ExerciseId): RodLoad? =
    s.setsFor(id).lastOrNull { it.measurement.rods?.isEmpty == false }?.measurement?.rods

/**
 * The live timer: heart rate over the running time in a ring. While resting, the ring shows the
 * rest running down (lime) with the rest countdown inside, under the running time, which keeps
 * going. Otherwise the ring shows the burn rate (full ring = [BURN_RATE_MAX] cal/min).
 */
@Composable
private fun LiveTimerRing(
    elapsedMs: Long,
    bpm: Int?,
    paused: Boolean,
    restLeftMs: Long?,
    restTotalSec: Int?,
    rate: Double?,
    measured: Boolean,
    modifier: Modifier = Modifier,
) {
    val scheme = MaterialTheme.colorScheme
    val time = app.repulse.core.workout.clockText(elapsedMs)
    val resting = restLeftMs != null && restTotalSec != null && restTotalSec > 0
    val fraction = if (resting) (restLeftMs!! / (restTotalSec!! * 1000f)).coerceIn(0f, 1f)
    else ((rate ?: 0.0) / BURN_RATE_MAX).coerceIn(0.0, 1.0).toFloat()
    val rest = restLeftMs?.let { app.repulse.core.workout.clockText(it + 999) }
    Box(
        modifier.size(250.dp).clearAndSetSemantics {
            contentDescription = "Time $time" + (bpm?.let { ", heart rate $it" } ?: "") + (rest?.let { ", rest $it left" } ?: "")
        },
        contentAlignment = Alignment.Center,
    ) {
        Canvas(Modifier.size(250.dp)) {
            val stroke = 16.dp.toPx()
            val inset = stroke / 2
            val arcSize = Size(size.width - stroke, size.height - stroke)
            val color = if (resting) Palette.Lime else scheme.primary
            drawArc(scheme.surfaceContainerHighest, 135f, 270f, false, Offset(inset, inset), arcSize, style = Stroke(stroke, cap = StrokeCap.Round))
            if (fraction > 0f) drawArc(color, 135f, 270f * fraction, false, Offset(inset, inset), arcSize, style = Stroke(stroke, cap = StrokeCap.Round))
        }
        Column(horizontalAlignment = Alignment.CenterHorizontally) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                GlyphIcon(Glyph.HEART, if (bpm != null) scheme.error else scheme.onSurfaceVariant, 18.dp)
                Text(" ${bpm ?: "—"}", style = NumberStyle.copy(fontSize = 20.sp), color = if (bpm != null) scheme.error else scheme.onSurfaceVariant)
            }
            Text(time, style = NumberStyle.copy(fontSize = 52.sp), color = if (paused) scheme.onSurfaceVariant else scheme.onSurface)
            if (rest != null) {
                Box(Modifier.clip(androidx.compose.foundation.shape.RoundedCornerShape(50)).background(Palette.Lime.copy(alpha = .18f)).padding(horizontal = 12.dp, vertical = 3.dp)) {
                    Text("REST $rest", style = NumberStyle.copy(fontSize = 20.sp), color = Palette.Lime)
                }
            } else {
                Text(
                    if (paused) "Paused" else rate?.let { "${formatRate(it)} cal/min" + if (measured) "" else " est." } ?: "cal/min after a minute",
                    style = MaterialTheme.typography.labelLarge, color = scheme.primary,
                )
            }
        }
    }
}

/** Burn rate as a ruler: ticks every cal/min, a fill up to the current rate and its value. */
@Composable
private fun BurnRuler(rate: Double?, measured: Boolean) {
    val scheme = MaterialTheme.colorScheme
    Column(
        Modifier.fillMaxWidth().semantics {
            contentDescription = rate?.let { "Burn rate ${formatRate(it)} calories a minute" + if (measured) "" else ", estimated" } ?: "Burn rate not available yet"
        },
    ) {
        Row(verticalAlignment = Alignment.Bottom) {
            Text("Burn rate", style = MaterialTheme.typography.labelLarge, color = scheme.onSurfaceVariant, modifier = Modifier.weight(1f))
            Text(rate?.let(::formatRate) ?: "—", style = NumberStyle.copy(fontSize = 28.sp))
            Text(" cal/min" + if (rate != null && !measured) " · est." else "", style = MaterialTheme.typography.labelMedium, color = scheme.onSurfaceVariant, modifier = Modifier.padding(bottom = 4.dp))
        }
        Canvas(Modifier.fillMaxWidth().height(36.dp)) {
            val max = BURN_RATE_MAX.toInt()
            val track = size.height * .38f
            drawLine(scheme.surfaceContainerHighest, Offset(0f, track), Offset(size.width, track), 10.dp.toPx(), StrokeCap.Round)
            val x = (((rate ?: 0.0) / BURN_RATE_MAX).coerceIn(0.0, 1.0) * size.width).toFloat()
            if (rate != null) {
                drawLine(scheme.primary, Offset(0f, track), Offset(x.coerceAtLeast(1f), track), 10.dp.toPx(), StrokeCap.Round)
                drawCircle(scheme.onSurface, 7.dp.toPx(), Offset(x, track))
            }
            for (i in 0..max) {
                val tx = size.width * i / max
                val major = i % 5 == 0
                drawLine(
                    scheme.onSurfaceVariant.copy(alpha = if (major) .9f else .4f),
                    Offset(tx, track + 9.dp.toPx()), Offset(tx, track + (if (major) 18 else 13).dp.toPx()), 1.5.dp.toPx(),
                )
            }
        }
        Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
            for (label in listOf(0, 5, 10, 15, 20)) Text("$label", style = MaterialTheme.typography.labelSmall, color = scheme.onSurfaceVariant)
        }
    }
}

/** The last five minutes of heart rate from the watch, scrolling as new readings arrive. */
@Composable
private fun LiveHeartGraph(samples: List<HeartRateSampleEntity>) {
    val scheme = MaterialTheme.colorScheme
    val now = System.currentTimeMillis()
    val windowMs = 5 * 60_000L
    val recent = samples.filter { it.epochMs in (now - windowMs)..now }
    Panel {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Text("Heart rate · last 5 min", style = MaterialTheme.typography.titleSmall, modifier = Modifier.weight(1f))
            recent.lastOrNull()?.let { Text("${it.bpm} bpm", style = MaterialTheme.typography.labelLarge, color = scheme.error) }
        }
        if (recent.size < 2) {
            Hint("Open REPULSE on the watch to see heart rate here.")
            return@Panel
        }
        val lo = (recent.minOf { it.bpm } - 5).coerceAtLeast(30)
        val hi = recent.maxOf { it.bpm } + 5
        Canvas(
            Modifier.fillMaxWidth().height(110.dp).padding(top = 8.dp)
                .semantics { contentDescription = "Heart rate graph, ${recent.minOf { it.bpm }} to ${recent.maxOf { it.bpm }} beats per minute" },
        ) {
            val path = Path()
            recent.forEachIndexed { i, sample ->
                val x = size.width * (1f - (now - sample.epochMs).toFloat() / windowMs)
                val y = size.height * (hi - sample.bpm) / (hi - lo).toFloat()
                if (i == 0) path.moveTo(x, y) else path.lineTo(x, y)
            }
            drawPath(path, scheme.error, style = Stroke(2.5.dp.toPx(), cap = StrokeCap.Round))
        }
    }
}

/** Calories a minute to one decimal, e.g. "6.4". */
private fun formatRate(perMinute: Double): String = "%.1f".format(perMinute)
