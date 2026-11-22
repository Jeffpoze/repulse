package app.repulse.mobile.ui

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.horizontalScroll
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

internal enum class ProgressTab(val title: String) { OVERVIEW("Overview"), CALENDAR("Calendar"), PAST("Past workouts"), AWARDS("Achievements") }

/** The Progress tab: an overview journal, the list of past workouts and awards. */
@Composable
internal fun ProgressScreen(nav: Navigator) {
    val c = LocalContainer.current
    val insights by c.insights.collectAsStateWithLifecycle()
    val journal by c.trainingJournal.collectAsStateWithLifecycle()
    val exercises by c.exercises.collectAsStateWithLifecycle()
    val rows by c.history.collectAsStateWithLifecycle()
    val achievements by c.achievements.collectAsStateWithLifecycle()
    val workouts by c.journalWorkouts.collectAsStateWithLifecycle()
    var tab by rememberSaveable { mutableStateOf(ProgressTab.OVERVIEW) }
    // Another screen can ask for a tab (Summary's "Show all" opens Achievements).
    val request by c.progressTabRequest.collectAsStateWithLifecycle()
    androidx.compose.runtime.LaunchedEffect(request) {
        request?.let { name -> ProgressTab.entries.firstOrNull { it.name == name }?.let { tab = it }; c.progressTabRequest.value = null }
    }
    RepulseScaffold(title = "Progress", onBack = null) {
        Row(Modifier.fillMaxWidth().horizontalScroll(rememberScrollState()), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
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
            ProgressTab.CALENDAR -> WorkoutCalendar(rows, workouts.orEmpty(), achievements.orEmpty(), nav)
            ProgressTab.PAST -> HistoryList(rows, nav)
            ProgressTab.AWARDS -> {
                achievements?.let { AchievementsGrid(it) }
                // Your records (most calories, longest, heaviest rods…) under the badges.
                val records = journal?.awards.orEmpty().filter { it.kind == Award.Kind.RECORD || it.kind == Award.Kind.STRENGTH }
                if (records.isNotEmpty()) AwardsList(records)
            }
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

/**
 * A month of training: days with a workout get a mint dot, days that earned a badge a gold ring.
 * Tap a day for its workouts and badges.
 */
@Composable
private fun WorkoutCalendar(
    rows: List<app.repulse.core.workout.HistoryRow>,
    workouts: List<JournalWorkout>,
    achievements: List<app.repulse.core.activity.Achievement>,
    nav: Navigator,
) {
    val scheme = MaterialTheme.colorScheme
    val zone = ZoneId.systemDefault()
    var monthKey by rememberSaveable { mutableStateOf(java.time.YearMonth.now(zone).toString()) }
    val month = java.time.YearMonth.parse(monthKey)
    var picked by rememberSaveable { mutableStateOf<String?>(java.time.LocalDate.now(zone).toString()) }
    fun day(i: java.time.Instant) = i.atZone(zone).toLocalDate()
    val finished = rows.filter { it.status == app.repulse.core.model.SessionStatus.FINISHED }
    val workoutDays = finished.groupBy { day(it.startedAt) }
    val dateOf = workouts.associate { it.id to day(it.startedAt) }
    val badgeDays = achievements.flatMap { a -> a.earned?.workouts.orEmpty().mapNotNull { id -> dateOf[id]?.let { it to a } } }
        .groupBy({ it.first }, { it.second })

    Panel {
        Row(verticalAlignment = Alignment.CenterVertically) {
            androidx.compose.material3.TextButton(onClick = { monthKey = month.minusMonths(1).toString() }) { Text("‹") }
            Text(
                month.format(DateTimeFormatter.ofPattern("MMMM yyyy")), style = MaterialTheme.typography.titleMedium,
                textAlign = TextAlign.Center, modifier = Modifier.weight(1f),
            )
            androidx.compose.material3.TextButton(onClick = { monthKey = month.plusMonths(1).toString() }) { Text("›") }
        }
        Row(Modifier.fillMaxWidth()) {
            for (d in listOf("Mon", "Tue", "Wed", "Thu", "Fri", "Sat", "Sun")) {
                Text(d, style = MaterialTheme.typography.labelSmall, color = scheme.onSurfaceVariant, textAlign = TextAlign.Center, modifier = Modifier.weight(1f))
            }
        }
        val first = month.atDay(1)
        val lead = first.dayOfWeek.value - 1
        val cells = List(lead) { null } + (1..month.lengthOfMonth()).map { month.atDay(it) }
        cells.chunked(7).forEach { week ->
            Row(Modifier.fillMaxWidth()) {
                week.forEach { date ->
                    Box(Modifier.weight(1f).padding(2.dp), contentAlignment = Alignment.Center) {
                        if (date != null) {
                            val trained = workoutDays.containsKey(date)
                            val badges = badgeDays[date].orEmpty()
                            val selected = picked == date.toString()
                            Column(
                                Modifier.size(44.dp).clip(androidx.compose.foundation.shape.CircleShape)
                                    .background(if (selected) scheme.primaryContainer else androidx.compose.ui.graphics.Color.Transparent)
                                    .then(if (badges.isNotEmpty()) Modifier.border(2.dp, androidx.compose.ui.graphics.Color(0xFFFFC94D), androidx.compose.foundation.shape.CircleShape) else Modifier)
                                    .pressable { picked = date.toString() },
                                horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.Center,
                            ) {
                                Text("${date.dayOfMonth}", style = MaterialTheme.typography.bodyMedium, color = if (date == java.time.LocalDate.now(zone)) scheme.primary else scheme.onSurface)
                                Box(Modifier.size(5.dp).clip(androidx.compose.foundation.shape.CircleShape).background(if (trained) scheme.primary else androidx.compose.ui.graphics.Color.Transparent))
                            }
                        }
                    }
                }
                repeat(7 - week.size) { Spacer(Modifier.weight(1f)) }
            }
        }
        Hint("Dot: a workout that day. Gold ring: a badge earned that day.")
    }

    picked?.let { java.time.LocalDate.parse(it) }?.let { date ->
        Eyebrow(date.format(DateTimeFormatter.ofPattern("EEEE d MMMM")))
        val list = workoutDays[date].orEmpty()
        if (list.isEmpty()) Hint("No workouts this day.")
        for (row in list) RecentWorkoutRow(row) { nav.go(Routes.session(row.id)) }
        badgeDays[date]?.distinctBy { it.badge.id }?.let { earned ->
            Text("Earned this day", style = MaterialTheme.typography.titleSmall)
            BadgeRow(earned)
        }
    }
}
