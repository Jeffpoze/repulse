package app.repulse.mobile.ui

import androidx.compose.foundation.Canvas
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
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material3.FilterChip
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.PathEffect
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import app.repulse.core.activity.Award
import app.repulse.core.activity.Journal
import app.repulse.core.activity.JournalWorkout
import app.repulse.core.model.formatDuration
import app.repulse.core.workout.Insights
import java.time.ZoneId
import java.time.format.DateTimeFormatter

private enum class ProgressTab(val title: String) { OVERVIEW("Overview"), PAST("Past workouts"), AWARDS("Awards") }

/** The Progress tab: an overview journal, the list of past workouts and awards. */
@Composable
internal fun ProgressScreen(nav: Navigator) {
    val c = LocalContainer.current
    val insights by c.insights.collectAsStateWithLifecycle()
    val journal by c.trainingJournal.collectAsStateWithLifecycle()
    val exercises by c.exercises.collectAsStateWithLifecycle()
    val rows by c.history.collectAsStateWithLifecycle()
    var tab by rememberSaveable { mutableStateOf(ProgressTab.OVERVIEW) }
    RepulseScaffold(title = "Progress", onBack = null) {
        Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            for (t in ProgressTab.entries) FilterChip(selected = tab == t, onClick = { tab = t }, label = { Text(t.title) })
        }
        when (tab) {
            ProgressTab.OVERVIEW -> {
                val j = journal
                if (j?.latest == null) Hint("Finish a workout to see your journal here.")
                j?.latest?.let { LatestWorkoutCard(it) { nav.go(Routes.session(it.id)) } }
                j?.let { CaloriesChart(it) }
                GoalRings(insights)
                ProgressPanel(insights, exercises)
            }
            ProgressTab.PAST -> HistoryList(rows, nav)
            ProgressTab.AWARDS -> AwardsList(journal?.awards.orEmpty())
        }
    }
}

/** The last finished workout: time, calories, burn rate, its key numbers and heart rate. */
@Composable
private fun LatestWorkoutCard(w: JournalWorkout, onOpen: () -> Unit) {
    val c = LocalContainer.current
    val samples by remember(w.id) { c.heartRates.observeSamples(w.id) }.collectAsStateWithLifecycle(initialValue = emptyList())
    val zone = ZoneId.systemDefault()
    Panel(onClick = onOpen) {
        Eyebrow("Latest workout", accent = true)
        Text(w.title, style = MaterialTheme.typography.titleLarge)
        Text(w.startedAt.atZone(zone).format(DateTimeFormatter.ofPattern("EEE d MMM · HH:mm")), style = MaterialTheme.typography.labelMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
        val tiles = buildList {
            add(Triple(formatDuration(w.activeSeconds), null, "Time"))
            add(Triple(w.kcal?.active?.toString() ?: "—", "cal", calorieLabel("Calories", w.kcal)))
            add(Triple(w.burnRate?.let { "%.1f".format(it) } ?: "—", "cal/min", "Avg burn rate"))
            when {
                w.outdoor != null -> add(Triple(if (w.meters > 0) "%.2f".format(w.meters / 1000) else "—", "km", "Distance"))
                w.bowflex && w.heaviestRodLb > 0 -> {
                    add(Triple(if (w.heaviestRodLb > 0) w.heaviestRodLb.toString() else "—", "lb", "Top rods · ${w.heaviestRodExercise ?: "nominal"}"))
                    add(Triple(if (w.rodVolumeLb > 0) "%,d".format(w.rodVolumeLb) else "—", "lb", "Volume · ${w.reps} reps"))
                }
                else -> add(Triple(w.reps.toString(), null, "Reps · ${w.sets} sets"))
            }
        }
        tiles.chunked(2).forEach { row ->
            Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                row.forEach { (v, u, l) -> StatTile(v, u, l, Modifier.weight(1f)) }
                if (row.size == 1) Spacer(Modifier.weight(1f))
            }
        }
        if (samples.isNotEmpty()) {
            Text("Heart rate · avg ${samples.sumOf { it.bpm } / samples.size} · max ${samples.maxOf { it.bpm }} bpm", style = MaterialTheme.typography.labelMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
            HeartRateChart(samples)
        }
    }
}

/** Active calories burned per week for four weeks, with the average of the completed weeks. */
@Composable
private fun CaloriesChart(j: Journal) {
    val scheme = MaterialTheme.colorScheme
    val avg = j.weeklyAverage
    Panel {
        Eyebrow("Calories burned · 4 weeks")
        Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            StatTile(j.lastWeek?.activeKcal?.toString() ?: "—", "cal", "Last week", Modifier.weight(1f))
            StatTile(j.thisWeek?.activeKcal?.toString() ?: "—", "cal", "This week", Modifier.weight(1f))
            StatTile(avg?.toString() ?: "—", "cal", "Average", Modifier.weight(1f))
        }
        val max = maxOf(j.weeks.maxOfOrNull { it.activeKcal } ?: 0, avg ?: 0, 1)
        Canvas(
            Modifier.fillMaxWidth().height(150.dp).padding(top = 8.dp).clearAndSetSemantics {
                contentDescription = "Calories by week: " + j.weeks.joinToString { "${it.activeKcal}" } + (avg?.let { ", average $it" } ?: "")
            },
        ) {
            val n = j.weeks.size
            val slot = size.width / n
            val barW = slot * .56f
            j.weeks.forEachIndexed { i, week ->
                val h = size.height * week.activeKcal / max
                val current = i == n - 1
                drawRoundRect(
                    if (current) scheme.primary else scheme.primary.copy(alpha = .45f),
                    Offset(i * slot + (slot - barW) / 2, size.height - h), Size(barW, h.coerceAtLeast(2f)), CornerRadius(8.dp.toPx()),
                )
            }
            avg?.takeIf { it > 0 }?.let {
                val y = size.height * (1f - it.toFloat() / max)
                drawLine(scheme.onSurface, Offset(0f, y), Offset(size.width, y), 2.dp.toPx(), pathEffect = PathEffect.dashPathEffect(floatArrayOf(12f, 10f)))
            }
        }
        Row(Modifier.fillMaxWidth()) {
            j.weeks.forEachIndexed { i, week ->
                Text(
                    if (i == j.weeks.size - 1) "This week" else week.weekStart.format(DateTimeFormatter.ofPattern("d MMM")),
                    style = MaterialTheme.typography.labelSmall, color = scheme.onSurfaceVariant, textAlign = TextAlign.Center, modifier = Modifier.weight(1f),
                )
            }
        }
        Hint("Dashed line: average of the last three weeks. Active calories, the figure NutriJournal counts as Burned.")
    }
}

/** This week's time goal and consistency goal, as two rings. */
@Composable
private fun GoalRings(insights: Insights?) {
    val minutes = (insights?.weekActiveMinutes ?: 0L).toInt()
    val workouts = insights?.weekWorkouts ?: 0
    Panel {
        Eyebrow("Goals this week")
        Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceEvenly) {
            GoalRing(minutes / WEEKLY_MINUTE_GOAL.toFloat(), "$minutes", "of $WEEKLY_MINUTE_GOAL min", "Time")
            GoalRing(workouts / WEEKLY_WORKOUT_GOAL.toFloat(), "$workouts", "of $WEEKLY_WORKOUT_GOAL workouts", "Consistency")
        }
    }
}

@Composable
private fun GoalRing(fraction: Float, value: String, of: String, label: String) {
    Column(horizontalAlignment = Alignment.CenterHorizontally, modifier = Modifier.clearAndSetSemantics { contentDescription = "$label: $value $of" }) {
        ProgressRing(fraction, 120.dp, stroke = 12.dp) {
            Column(horizontalAlignment = Alignment.CenterHorizontally) {
                Text(value, style = NumberStyle.copy(fontSize = 30.sp))
                Text(of, style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
            }
        }
        Text(label, style = MaterialTheme.typography.titleSmall, modifier = Modifier.padding(top = 6.dp))
    }
}

/** Streaks, records, strength milestones and firsts. */
@Composable
private fun AwardsList(awards: List<Award>) {
    if (awards.isEmpty()) {
        Hint("Awards appear as you finish workouts: streaks, records, heaviest rods and firsts.")
        return
    }
    val scheme = MaterialTheme.colorScheme
    val zone = ZoneId.systemDefault()
    for ((kind, list) in awards.groupBy { it.kind }) {
        Eyebrow(
            when (kind) {
                Award.Kind.STREAK -> "Streaks"
                Award.Kind.RECORD -> "Records"
                Award.Kind.STRENGTH -> "Strength"
                Award.Kind.FIRST -> "Milestones"
            },
        )
        for (a in list) {
            Panel {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Box(Modifier.size(44.dp).clip(CircleShape).background(scheme.primaryContainer), contentAlignment = Alignment.Center) {
                        GlyphIcon(
                            when (kind) {
                                Award.Kind.STREAK -> Glyph.PROGRESS
                                Award.Kind.RECORD -> Glyph.HEART
                                Award.Kind.STRENGTH -> Glyph.MACHINE
                                Award.Kind.FIRST -> Glyph.SUMMARY
                            },
                            scheme.primary, 24.dp,
                        )
                    }
                    Column(Modifier.weight(1f).padding(start = 14.dp)) {
                        Text(a.title, style = MaterialTheme.typography.titleMedium)
                        Text(
                            listOfNotNull(a.detail, a.at?.atZone(zone)?.format(DateTimeFormatter.ofPattern("d MMM yyyy"))).joinToString(" · "),
                            style = MaterialTheme.typography.labelMedium, color = scheme.onSurfaceVariant,
                        )
                    }
                }
            }
        }
    }
}
