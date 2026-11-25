package app.repulse.wear

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.wear.compose.material.Text
import app.repulse.core.activity.BURN_RATE_MAX
import app.repulse.core.activity.BurnRateWindow
import app.repulse.core.activity.CalorieEstimate
import app.repulse.core.activity.OutdoorActivity
import app.repulse.core.activity.estimatedCalories
import app.repulse.core.activity.preferMeasured
import app.repulse.core.model.HeartRate
import app.repulse.core.model.WorkoutSession
import app.repulse.core.model.formatDuration
import app.repulse.core.workout.ActiveTime
import app.repulse.core.workout.RestPolicy
import kotlinx.coroutines.delay
import java.time.Instant

/**
 * Live calories on the watch: Health Services' measurement when it has one, otherwise the same
 * estimate the phone and NutriJournal use, held steady so it never counts down.
 */
@Composable
internal fun watchCalories(s: WorkoutSession): CalorieEstimate? {
    val c = LocalWear.current
    val weight by c.cardio.weight.collectAsStateWithLifecycle()
    val measured by c.heartRate.calories.collectAsStateWithLifecycle()
    val reading by c.cardio.reading.collectAsStateWithLifecycle()
    val seconds = ActiveTime.elapsedMs(s.clock, c.clock) / 1000
    val meters = if (OutdoorActivity.of(s) != null) reading?.takeIf { it.sessionId == s.id }?.meters ?: c.cardio.meters(s.id) else 0.0
    return steadyCalories(
        s.id,
        preferMeasured(measured?.takeIf { it.first == s.id }?.second, weight, seconds, estimatedCalories(s, weight, seconds, meters)),
    )
}

/** Heart rate and the rest countdown, at the top of every dashboard tile. */
@Composable
internal fun WatchStatusStrip(s: WorkoutSession) {
    val c = LocalWear.current
    val last by c.heartRate.last.collectAsStateWithLifecycle()
    val bpm = HeartRate.current(last, Instant.now())
    val remaining = s.rest?.let { RestPolicy.remainingMs(it, c.clock) }?.takeIf { it > 0 }
    Row(
        Modifier.padding(top = 10.dp).clearAndSetSemantics {
            contentDescription = "Heart rate ${bpm ?: "unavailable"}" + (remaining?.let { ", rest ${(it + 999) / 1000} seconds left" } ?: "")
        },
        verticalAlignment = Alignment.CenterVertically,
    ) {
        GlyphIcon(Glyph.HEART, if (bpm != null) WearPalette.Coral else WearPalette.Muted, 12.dp)
        Text(" ${bpm ?: "—"}", style = WatchNumber.copy(fontSize = 13.sp))
        if (remaining != null) {
            Text("  ·  REST ", fontSize = 10.sp, color = WearPalette.Muted)
            Text(formatDuration((remaining + 999) / 1000), style = WatchNumber.copy(fontSize = 13.sp, color = WearPalette.Lime))
        }
    }
}

/** Energy tile: active time, calories and the burn rate as an arc along the bottom edge. */
@Composable
internal fun EnergyTile(s: WorkoutSession) {
    val c = LocalWear.current
    var seconds by remember(s.id) { mutableStateOf(ActiveTime.elapsedMs(s.clock, c.clock) / 1000) }
    LaunchedEffect(s) { while (true) { seconds = ActiveTime.elapsedMs(s.clock, c.clock) / 1000; delay(1_000) } }
    val kcal = watchCalories(s)
    val window = remember(s.id) { BurnRateWindow() }
    val rate = kcal?.let { window.add(seconds, it.active) }
    val estimated = kcal != null && !kcal.measured
    val fraction = ((rate ?: 0.0) / BURN_RATE_MAX).coerceIn(0.0, 1.0).toFloat()
    Box(Modifier.fillMaxSize(), contentAlignment = Alignment.TopCenter) {
        Canvas(Modifier.fillMaxSize().padding(4.dp)) {
            val w = 8.dp.toPx()
            val arc = Size(size.width - w, size.height - w)
            val tl = Offset(w / 2, w / 2)
            // A 120° gauge along the bottom of the round screen, filling left to right.
            drawArc(WearPalette.CardHigh, 150f, -120f, false, tl, arc, style = Stroke(w, cap = StrokeCap.Round))
            if (fraction > 0f) drawArc(WearPalette.Lime, 150f, -120f * fraction, false, tl, arc, style = Stroke(w, cap = StrokeCap.Round))
        }
        Column(horizontalAlignment = Alignment.CenterHorizontally, modifier = Modifier.fillMaxWidth()) {
            WatchStatusStrip(s)
            Text(formatDuration(seconds), style = WatchNumber.copy(fontSize = 40.sp), modifier = Modifier.padding(top = 14.dp))
            Text("ACTIVE TIME", fontSize = 10.sp, color = WearPalette.Muted)
            Row(verticalAlignment = Alignment.Bottom, modifier = Modifier.padding(top = 10.dp)) {
                Text((if (estimated) "~" else "") + (kcal?.active?.toString() ?: "—"), style = WatchNumber.copy(fontSize = 30.sp, color = WearPalette.Lime))
                Text(" cal", fontSize = 12.sp, color = WearPalette.Muted, modifier = Modifier.padding(bottom = 4.dp))
            }
            Text(
                rate?.let { "${formatRate(it)} cal/min" + if (estimated) " est." else "" } ?: "cal/min after a minute",
                fontSize = 12.sp, color = WearPalette.Mint,
            )
        }
    }
}

/** Heart tile: big heart rate and the last three minutes as a line. */
@Composable
internal fun HeartTile(s: WorkoutSession) {
    val c = LocalWear.current
    val last by c.heartRate.last.collectAsStateWithLifecycle()
    var now by remember { mutableStateOf(Instant.now()) }
    LaunchedEffect(Unit) { while (true) { delay(1_000); now = Instant.now() } }
    val bpm = HeartRate.current(last, now)
    val samples by remember(s.id) { c.heartRates.observeSamples(s.id) }.collectAsStateWithLifecycle(initialValue = emptyList())
    val windowMs = 3 * 60_000L
    val nowMs = now.toEpochMilli()
    val recent = samples.filter { it.epochMs in (nowMs - windowMs)..nowMs }
    Column(Modifier.fillMaxSize(), horizontalAlignment = Alignment.CenterHorizontally) {
        WatchStatusStrip(s)
        Row(verticalAlignment = Alignment.Bottom, modifier = Modifier.padding(top = 18.dp)) {
            Text(bpm?.toString() ?: "—", style = WatchNumber.copy(fontSize = 52.sp, color = if (bpm != null) WearPalette.Coral else Color.White))
            Text(" bpm", fontSize = 12.sp, color = WearPalette.Muted, modifier = Modifier.padding(bottom = 8.dp))
        }
        if (recent.size >= 2) {
            val lo = (recent.minOf { it.bpm } - 5).coerceAtLeast(30)
            val hi = recent.maxOf { it.bpm } + 5
            Canvas(Modifier.fillMaxWidth().height(70.dp).padding(horizontal = 40.dp)) {
                val path = Path()
                recent.forEachIndexed { i, p ->
                    val x = size.width * (1f - (nowMs - p.epochMs).toFloat() / windowMs)
                    val y = size.height * (hi - p.bpm) / (hi - lo).toFloat()
                    if (i == 0) path.moveTo(x, y) else path.lineTo(x, y)
                }
                drawPath(path, WearPalette.Coral, style = Stroke(2.dp.toPx(), cap = StrokeCap.Round))
            }
            Text("LAST 3 MIN · ${recent.minOf { it.bpm }}–${recent.maxOf { it.bpm }}", fontSize = 10.sp, color = WearPalette.Muted)
        } else {
            Text("Waiting for readings", fontSize = 11.sp, color = WearPalette.Muted, modifier = Modifier.padding(top = 10.dp))
        }
    }
}

/** Route tile for outdoor workouts: the trail so far, distance, climb and calories. */
@Composable
internal fun RouteTile(s: WorkoutSession) {
    val c = LocalWear.current
    val points by remember(s.id) { c.routes.observe(s.id) }.collectAsStateWithLifecycle(initialValue = emptyList())
    val stats = remember(points) { app.repulse.core.activity.routeStats(points, OutdoorActivity.of(s)?.maxMetersPerSecond ?: Double.MAX_VALUE) }
    var seconds by remember(s.id) { mutableStateOf(ActiveTime.elapsedMs(s.clock, c.clock) / 1000) }
    LaunchedEffect(s) { while (true) { seconds = ActiveTime.elapsedMs(s.clock, c.clock) / 1000; delay(1_000) } }
    val kcal = watchCalories(s)
    val window = remember(s.id) { BurnRateWindow() }
    val rate = kcal?.let { window.add(seconds, it.active) }
    val planned by c.routeFollow.following.collectAsStateWithLifecycle()
    val follow by c.routeFollow.follow.collectAsStateWithLifecycle()
    val line = followLine(planned, follow)
    Column(Modifier.fillMaxSize(), horizontalAlignment = Alignment.CenterHorizontally) {
        WatchStatusStrip(s)
        line?.let { (text, off) ->
            Text(
                text, fontSize = 11.sp, maxLines = 1,
                color = if (off) Color.Black else Color.White,
                modifier = Modifier.padding(top = 2.dp).clip(CircleShape).background(if (off) WearPalette.Lime else Color.White.copy(alpha = .14f)).padding(horizontal = 8.dp, vertical = 2.dp),
            )
        }
        val all = stats.segments.flatten()
        // The route you're following, as route points so it shares the trail's projection.
        val plan = remember(planned) { planned?.points?.map { app.repulse.core.model.RoutePoint(0, it.latitude, it.longitude, 0f) }.orEmpty() }
        val bounds = all + plan
        if (bounds.size >= 2) {
            Canvas(Modifier.size(if (line != null) 132.dp else 150.dp).padding(top = 6.dp)) {
                val lat0 = Math.toRadians(bounds.sumOf { it.latitude } / bounds.size)
                fun x(p: app.repulse.core.model.RoutePoint) = p.longitude * kotlin.math.cos(lat0)
                fun y(p: app.repulse.core.model.RoutePoint) = -p.latitude
                val minX = bounds.minOf(::x); val maxX = bounds.maxOf(::x); val minY = bounds.minOf(::y); val maxY = bounds.maxOf(::y)
                val scale = minOf(size.width / (maxX - minX).coerceAtLeast(1e-9), size.height / (maxY - minY).coerceAtLeast(1e-9))
                val offX = (size.width - (maxX - minX) * scale) / 2
                val offY = (size.height - (maxY - minY) * scale) / 2
                fun at(p: app.repulse.core.model.RoutePoint) = Offset(((x(p) - minX) * scale + offX).toFloat(), ((y(p) - minY) * scale + offY).toFloat())
                if (plan.size >= 2) {
                    val path = Path()
                    plan.forEachIndexed { i, p -> val o = at(p); if (i == 0) path.moveTo(o.x, o.y) else path.lineTo(o.x, o.y) }
                    drawPath(path, Color.White.copy(alpha = .75f), style = Stroke(4.dp.toPx(), cap = StrokeCap.Round))
                }
                for (segment in stats.segments.filter { it.size >= 2 }) {
                    val path = Path()
                    segment.forEachIndexed { i, p -> val o = at(p); if (i == 0) path.moveTo(o.x, o.y) else path.lineTo(o.x, o.y) }
                    drawPath(path, WearPalette.Mint, style = Stroke(3.dp.toPx(), cap = StrokeCap.Round))
                }
                if (all.isNotEmpty()) {
                    drawCircle(Color.White, 3.dp.toPx(), at(all.first()))
                    drawCircle(WearPalette.Lime, 4.dp.toPx(), at(all.last()))
                }
            }
        } else {
            Text("Waiting for GPS", fontSize = 12.sp, color = WearPalette.Muted, modifier = Modifier.padding(top = 50.dp, bottom = 50.dp))
        }
        Text(
            "%.2f km".format(stats.meters / 1000) + (stats.elevationGainM?.let { "  ·  ↑${it.toInt()} m" } ?: ""),
            style = WatchNumber.copy(fontSize = 18.sp),
        )
        Text(
            (if (kcal != null && !kcal.measured) "~" else "") + (kcal?.active?.toString() ?: "—") + " cal" +
                (rate?.let { " · %.1f/min".format(it) } ?: ""),
            fontSize = 12.sp, color = WearPalette.Lime,
        )
    }
}

/** Small dots at the bottom showing which of [count] pages is showing. */
@Composable
internal fun PageDots(count: Int, current: Int, modifier: Modifier = Modifier) {
    Row(modifier.padding(bottom = 6.dp), horizontalArrangement = Arrangement.spacedBy(4.dp)) {
        repeat(count) { i ->
            Box(Modifier.size(if (i == current) 6.dp else 4.dp).clip(CircleShape).background(if (i == current) Color.White else WearPalette.Muted.copy(alpha = .5f)))
        }
    }
}

/** Calories a minute to one decimal, e.g. "6.4". */
private fun formatRate(perMinute: Double): String = "%.1f".format(perMinute)
