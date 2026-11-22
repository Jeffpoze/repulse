package app.repulse.mobile.ui

import app.repulse.core.activity.estimatedCalories
import androidx.compose.ui.Alignment
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.layout.height
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import app.repulse.core.database.HeartRateSampleEntity
import app.repulse.core.model.HeartRate
import app.repulse.core.model.HeartRateSample
import java.time.Instant
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.Card
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.SnackbarDuration
import androidx.compose.material3.SnackbarHostState
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import app.repulse.core.model.SessionId
import app.repulse.core.model.SessionMath
import app.repulse.core.model.SessionStatus
import app.repulse.core.model.SetEntry
import app.repulse.core.model.formatDuration
import app.repulse.core.model.formatNumber
import app.repulse.core.workout.UserSettings
import app.repulse.core.workout.WorkoutCommand
import kotlinx.coroutines.launch
import java.time.Duration
import java.time.ZoneId

@Composable
fun HistoryScreen(nav: Navigator) {
    val c = LocalContainer.current
    val rows by c.history.collectAsStateWithLifecycle()
    RepulseScaffold(title = "History", onBack = { nav.back() }) {
        HistoryList(rows, nav)
    }
}

/** Finished workouts, newest first; tap one for its details. */
@Composable
internal fun HistoryList(rows: List<app.repulse.core.workout.HistoryRow>, nav: Navigator) {
    run {
        if (rows.isEmpty()) Hint("Finished workouts appear here.")
        for (row in rows) {
            Card(Modifier.fillMaxWidth().clickable { nav.go(Routes.session(row.id)) }) {
                Column(Modifier.padding(16.dp).heightIn(min = 48.dp)) {
                    Text(row.title, style = MaterialTheme.typography.titleMedium)
                    val offset = ZoneId.systemDefault().rules.getOffset(row.startedAt).totalSeconds
                    Hint(
                        formatLocal(row.startedAt, offset) + " · ${row.setCount} sets" +
                            (row.endedAt?.let { " · ${formatDuration(Duration.between(row.startedAt, it).seconds)}" } ?: ""),
                    )
                }
            }
        }
    }
}

@Composable
fun SessionDetailScreen(nav: Navigator, id: SessionId) {
    val c = LocalContainer.current
    val scope = rememberCoroutineScope()
    val snackbar = remember { SnackbarHostState() }
    fun say(msg: String) { scope.launch { snackbar.currentSnackbarData?.dismiss(); snackbar.showSnackbar(msg, withDismissAction = true, duration = SnackbarDuration.Short) } }
    val session by remember(id) { c.sessions.observeSession(id) }.collectAsStateWithLifecycle(initialValue = null)
    val exercises by c.exercises.collectAsStateWithLifecycle()
    val active by c.active.collectAsStateWithLifecycle()
    val settings by c.userSettings.collectAsStateWithLifecycle()
    val byId = remember(exercises) { exercises.associateBy { it.id } }
    var editing by remember { mutableStateOf<SetEntry?>(null) }
    var deleting by remember { mutableStateOf<SetEntry?>(null) }
    var deletingSession by remember { mutableStateOf(false) }

    RepulseScaffold(title = "Workout", onBack = { nav.back() }, snackbar = snackbar) {
        val s = session
        if (s == null || s.status == SessionStatus.DELETED) {
            Hint("This workout was deleted.")
            return@RepulseScaffold
        }
        Text(s.title, style = MaterialTheme.typography.headlineSmall)
        Hint(
            "Started ${formatLocal(s.startedAt, s.startOffsetSeconds)}" +
                (s.endedAt?.let { e -> " · ended ${formatLocal(e, s.endOffsetSeconds ?: s.startOffsetSeconds)}" } ?: "") +
                " · active ${formatDuration(s.clock.accumulatedMs / 1000)}",
        )
        val totals = SessionMath.totals(s) { byId[it]?.kind }
        Hint(
            "${totals.setCount} sets · free-weight volume ${formatNumber(totals.freeWeightVolumeLb)} lb · " +
                "bodyweight reps ${totals.bodyweightReps} · Power Rod sets ${totals.rodSets}",
        )
        // Badges this workout earned, right under its title.
        val achievements by c.achievements.collectAsStateWithLifecycle()
        achievements?.let { app.repulse.core.activity.Achievements.earnedBy(it, s.id) }?.takeIf { it.isNotEmpty() }?.let { earned ->
            Eyebrow("Earned in this workout", accent = true)
            BadgeRow(earned)
        }
        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            StatTile(formatDuration(s.clock.accumulatedMs / 1000), null, "Active time", Modifier.weight(1f))
            StatTile(s.endedAt?.let { formatDuration(Duration.between(s.startedAt, it).seconds) } ?: "–", null, "Elapsed time", Modifier.weight(1f))
        }
        // Calories the watch measured, or an estimate from body weight, active time and activity type.
        val weightKg by c.cardio.weight.collectAsStateWithLifecycle()
        val activeSec = s.clock.accumulatedMs / 1000
        val measuredKcal by remember(s.id) { c.measuredCalories.observe(s.id.value) }.collectAsStateWithLifecycle(initialValue = null)
        val kcal = app.repulse.core.activity.preferMeasured(measuredKcal, weightKg, activeSec, estimatedCalories(s, weightKg, activeSec, c.cardio.distanceFor(s)))
        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            StatTile(kcal?.active?.toString() ?: "—", "cal", calorieLabel("Active calories", kcal), Modifier.weight(1f))
            StatTile(kcal?.total?.toString() ?: "—", "cal", calorieLabel("Total calories", kcal), Modifier.weight(1f))
        }
        if (kcal == null) Hint("Set your weight during a workout, or connect NutriJournal, to see calories.")
        else if (kcal.measured) Hint("Measured by your watch during this workout.")
        val samples by remember(s.id) { c.heartRates.observeSamples(s.id) }
            .collectAsStateWithLifecycle(initialValue = emptyList())
        HeartRate.summarize(samples.map { HeartRateSample(Instant.ofEpochMilli(it.epochMs), it.bpm) })?.let { h ->
            Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                StatTile("${h.avgBpm}", "bpm", "Avg heart rate", Modifier.weight(1f))
                StatTile("${h.maxBpm}", "bpm", "Max heart rate", Modifier.weight(1f))
            }
            HeartRateChart(samples)
            Hint("From the watch (${h.count} readings).")
        }

        // The GPS route on a map, with splits and GPX export (outdoor workouts that recorded one).
        if (app.repulse.core.activity.OutdoorActivity.of(s) != null) RouteCard(s)

        app.repulse.core.activity.OutdoorActivity.of(s)?.let { type ->
            val segments = s.setsFor(type.exerciseId)
            val meters = segments.sumOf { it.measurement.distance?.inMeters() ?: 0.0 }
            val metrics = segments.mapNotNull { it.note }.flatMap { it.lines() }
                .filter { it.startsWith("Steps:") || it.startsWith("Estimated calories:") }
            if (meters > 0 || metrics.isNotEmpty()) {
                val duration = segments.filter { it.measurement.distance != null }.sumOf { it.measurement.durationSec ?: 0 }
                Panel {
                    Eyebrow("Outdoor summary", accent = true)
                    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        StatTile(if (meters > 0) formatNumber(meters / 1000) else "—", "km", "Distance", Modifier.weight(1f))
                        StatTile(if (duration > 0 && meters > 0) formatDuration((duration * 1000.0 / meters).toLong()) else "—", "/km", "Average pace", Modifier.weight(1f))
                    }
                    metrics.forEach { Hint(it) }
                }
            }
        }
        val grouped = s.liveSets.groupBy { it.exerciseId }
        for ((exerciseId, sets) in grouped) {
            SectionTitle(byId[exerciseId]?.name ?: exerciseId.value)
            SetList(sets, onEdit = { editing = it }, onDelete = { deleting = it })
        }
        if (grouped.isEmpty()) Hint("No sets were recorded.")

        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            OutlinedButton(
                enabled = active == null,
                onClick = {
                    scope.launch {
                        c.controller.start(s.title, s.routineId, s.exercises.map { it.exerciseId })
                        nav.home()
                        nav.go(Routes.WORKOUT)
                    }
                },
            ) { Text("Repeat workout") }
            OutlinedButton(onClick = { deletingSession = true }) { Text("Delete workout") }
        }
        if (active != null) Hint("Finish the current workout before repeating this one.")
    }

    val s = session ?: return
    editing?.let { set ->
        byId[set.exerciseId]?.let { ex ->
            EditSetDialog(set, ex, settings, null, onDismiss = { editing = null }) { m ->
                scope.launch {
                    val err = c.controller.dispatch(s.id, WorkoutCommand.AmendSet(set.id, m)).errorText()
                    if (err != null) say(err) else editing = null
                }
            }
        }
    }
    deleting?.let { set ->
        ConfirmDialog("Delete set?", describe(set.measurement), "Delete", onConfirm = {
            scope.launch { c.controller.dispatch(s.id, WorkoutCommand.DeleteSet(set.id)).errorText()?.let(::say) }
        }, onDismiss = { deleting = null })
    }
    if (deletingSession) {
        ConfirmDialog("Delete workout?", "It will be removed from history on this device.", "Delete", onConfirm = {
            scope.launch {
                c.controller.dispatch(s.id, WorkoutCommand.DeleteSession).errorText()?.let(::say) ?: nav.back()
            }
        }, onDismiss = { deletingSession = false })
    }
}

@Composable
internal fun HeartRateChart(samples: List<HeartRateSampleEntity>) {
    if (samples.isEmpty()) return
    val color = MaterialTheme.colorScheme.primary
    val first = samples.first().epochMs
    val span = (samples.last().epochMs - first).coerceAtLeast(1)
    val min = samples.minOf { it.bpm }
    val max = samples.maxOf { it.bpm }
    Canvas(
        Modifier.fillMaxWidth().height(100.dp).padding(6.dp).semantics {
            contentDescription = "Heart rate chart, $min to $max beats per minute"
        },
    ) {
        val spread = (max - min).coerceAtLeast(1)
        for (sample in samples) {
            val x = size.width * (sample.epochMs - first).toFloat() / span
            val y = if (max == min) size.height / 2 else size.height * (max - sample.bpm) / spread
            drawCircle(color, 2.dp.toPx(), Offset(x, y))
        }
    }
}
