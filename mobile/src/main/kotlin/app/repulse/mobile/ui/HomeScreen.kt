package app.repulse.mobile.ui

import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.ui.draw.clip
import androidx.compose.foundation.background
import androidx.compose.foundation.Image
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.ui.res.painterResource
import app.repulse.mobile.R
import androidx.compose.runtime.setValue
import androidx.compose.runtime.remember
import androidx.compose.runtime.mutableStateOf
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Button
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import app.repulse.core.model.Muscles
import app.repulse.core.model.Seed
import app.repulse.core.model.SessionStatus
import app.repulse.core.model.formatDuration
import app.repulse.core.model.formatNumber
import app.repulse.core.workout.ActiveTime
import app.repulse.mobile.BuildConfig
import kotlinx.coroutines.launch
import java.time.LocalDate
import java.time.format.DateTimeFormatter
import java.time.temporal.ChronoUnit

@Composable
fun HomeScreen(nav: Navigator) {
    val c = LocalContainer.current
    val scope = rememberCoroutineScope()
    val active by c.active.collectAsStateWithLifecycle()
    val routines by c.routines.collectAsStateWithLifecycle()
    val exercises by c.exercises.collectAsStateWithLifecycle()
    val insights by c.insights.collectAsStateWithLifecycle()
    val byId = exercises.associateBy { it.id }
    val today = LocalDate.now()

    Surface(Modifier.fillMaxSize(), color = MaterialTheme.colorScheme.background) {
        Column(
            Modifier.fillMaxSize().verticalScroll(rememberScrollState()).statusBarsPadding().navigationBarsPadding(),
            horizontalAlignment = Alignment.CenterHorizontally,
        ) {
            Column(
                Modifier.widthIn(max = 840.dp).fillMaxWidth().padding(horizontal = 16.dp, vertical = 12.dp),
                verticalArrangement = Arrangement.spacedBy(14.dp),
            ) {
                // Header.
                Row(Modifier.fillMaxWidth().padding(top = 8.dp), verticalAlignment = Alignment.CenterVertically) {
                    Column(Modifier.weight(1f)) {
                        Eyebrow(today.format(DateTimeFormatter.ofPattern("EEE d MMM")))
                        Image(
                            painter = painterResource(R.drawable.repulse_wordmark),
                            contentDescription = "REPULSE",
                            modifier = Modifier.widthIn(max = 220.dp).fillMaxWidth().aspectRatio(3f),
                        )
                    }
                    insights?.let { i ->
                        if (i.weekStreak > 0) Tag("${i.weekStreak}-week streak", accent = true)
                    }
                }

                Text("Summary", style = MaterialTheme.typography.displaySmall.copy(fontWeight = androidx.compose.ui.text.font.FontWeight.Black))

                // Live workout: compact, tap to return.
                active?.let { s ->
                    rememberTicker(1000)
                    Row(
                        Modifier.fillMaxWidth().clip(RoundedCornerShape(24.dp)).background(MaterialTheme.colorScheme.primaryContainer)
                            .pressable { nav.go(if (s.routineId != null) Routes.PR3000 else Routes.WORKOUT) }
                            .padding(18.dp),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(12.dp),
                    ) {
                        if (s.status == SessionStatus.ACTIVE) LiveDot()
                        Column(Modifier.weight(1f)) {
                            Text(s.title, style = MaterialTheme.typography.titleMedium)
                            Text(
                                (if (s.status == SessionStatus.PAUSED) "Paused · " else "") + formatDuration(ActiveTime.elapsedMs(s.clock, c.clock) / 1000),
                                style = NumberStyle.copy(fontSize = 22.sp), color = MaterialTheme.colorScheme.primary,
                            )
                        }
                        Text("Resume", style = MaterialTheme.typography.titleSmall, color = MaterialTheme.colorScheme.primary)
                    }
                }

                // Activity: our two rings for the week.
                val i = insights
                val workouts = i?.weekWorkouts ?: 0
                val minutes = (i?.weekActiveMinutes ?: 0L).toInt()
                Eyebrow("Activity this week")
                Panel(onClick = { nav.tab(Routes.PROGRESS) }) {
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(10.dp)) {
                            RingStat("Workouts", "$workouts/$WEEKLY_WORKOUT_GOAL", null, MaterialTheme.colorScheme.primary)
                            RingStat("Active", "$minutes/$WEEKLY_MINUTE_GOAL", "min", Palette.Lime)
                            RingStat("Sets", "${i?.weekSets ?: 0}", null, MaterialTheme.colorScheme.onSurface)
                        }
                        ActivityRings(
                            listOf(workouts / WEEKLY_WORKOUT_GOAL.toFloat(), minutes / WEEKLY_MINUTE_GOAL.toFloat()),
                            listOf(MaterialTheme.colorScheme.primary, Palette.Lime),
                            size = 132.dp,
                        )
                    }
                    WeekStrip(i?.daysTrained.orEmpty(), today.dayOfWeek)
                }

                // Recent workouts.
                val history by c.history.collectAsStateWithLifecycle()
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Eyebrow("Workouts", Modifier.weight(1f))
                    if (history.isNotEmpty()) Text(
                        "Show more", style = MaterialTheme.typography.titleSmall, color = MaterialTheme.colorScheme.primary,
                        modifier = Modifier.pressable { nav.go(Routes.HISTORY) }.padding(8.dp),
                    )
                }
                if (history.isEmpty()) {
                    Panel {
                        Text("No workouts yet", style = MaterialTheme.typography.titleMedium)
                        Hint("Start one from the Workout tab. Your finished workouts show up here.")
                        Button(onClick = { nav.tab(Routes.WORKOUT_CHOICES) }, modifier = Modifier.fillMaxWidth().heightIn(min = 52.dp)) { Text("Choose a workout") }
                    }
                }
                for (row in history.take(3)) {
                    RecentWorkoutRow(row) { nav.go(Routes.session(row.id)) }
                }

                // Body weight and this week's calories, shared with NutriJournal.
                val weightKg by c.cardio.weight.collectAsStateWithLifecycle()
                val units by c.userSettings.collectAsStateWithLifecycle()
                val journal by c.journal.status.collectAsStateWithLifecycle()
                val weekStart = i?.weekStart
                val weekKcal by androidx.compose.runtime.produceState<Int?>(null, weekStart, weightKg, history) {
                    val start = weekStart ?: return@produceState
                    val since = start.atStartOfDay(java.time.ZoneId.systemDefault()).toInstant()
                    val list = c.sessions.finishedSince(since).mapNotNull { s -> c.caloriesFor(s, weightKg)?.active }
                    value = if (list.isEmpty() && weightKg == null) null else list.sum()
                }
                Eyebrow("Body & energy")
                Panel(onClick = { nav.go(Routes.NUTRIJOURNAL) }) {
                    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        val unit = units.weightUnit
                        StatTile(weightKg?.let { formatNumber(it / unit.toKg) } ?: "—", unit.symbol, "Body weight", Modifier.weight(1f))
                        StatTile(weekKcal?.toString() ?: "—", "cal", "Active this week", Modifier.weight(1f))
                    }
                    Hint(
                        when {
                            weightKg == null && !journal.connected -> "Connect NutriJournal or set your weight in a workout to see calories."
                            weightKg == null -> "Waiting for a weight from NutriJournal."
                            c.cardio.hasManualWeight() -> "Weight set by hand. Calories use your watch's measurement when it tracked the workout."
                            else -> "Weight from NutriJournal. Calories use your watch's measurement when it tracked the workout and go to NutriJournal's Burned."
                        },
                    )
                }

                // Awards: your latest badges, like the Fitness app's Summary.
                val achievements by c.achievements.collectAsStateWithLifecycle()
                achievements?.filter { it.unlocked }?.sortedByDescending { it.earned!!.latest }?.take(6)?.takeIf { it.isNotEmpty() }?.let { recent ->
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Eyebrow("Awards", Modifier.weight(1f))
                        androidx.compose.material3.TextButton(onClick = {
                            c.progressTabRequest.value = ProgressTab.AWARDS.name
                            nav.tab(Routes.PROGRESS)
                        }) { Text("Show all") }
                    }
                    Panel { BadgeRow(recent) }
                }

                WatchSyncPanel()

                // Muscle coverage.
                Panel {
                    Eyebrow("Muscle coverage · last 7 days")
                    MuscleCoverage(i?.muscleSets7d.orEmpty())
                    Hint("Sets per muscle group from finished workouts. Built-in exercises only.")
                }

                // Personal bests.
                Panel {
                    Eyebrow("Personal bests")
                    val bests = i?.bests.orEmpty().take(4)
                    if (bests.isEmpty()) {
                        Hint("Finish a workout to start tracking your best sets.")
                    } else {
                        for (b in bests) {
                            Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
                                Column(Modifier.weight(1f)) {
                                    Text(b.exerciseName, style = MaterialTheme.typography.titleSmall)
                                    val ago = ChronoUnit.DAYS.between(b.at.atZone(java.time.ZoneId.systemDefault()).toLocalDate(), today)
                                    Hint(listOfNotNull(b.metric, b.reps?.let { "× $it reps" }, if (ago == 0L) "today" else "${ago}d ago").joinToString(" · "))
                                }
                                Text(formatNumber(b.value), style = NumberStyle.copy(fontSize = 22.sp), color = MaterialTheme.colorScheme.primary)
                                Text(" ${b.unit}", style = MaterialTheme.typography.labelMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
                            }
                        }
                        Hint("Rod values are nominal ratings, summed across both sides.")
                    }
                }

                // Quick actions.
                Eyebrow("More")
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    ActionTile("Empty workout", "Log anything", onClick = {
                        scope.launch { c.controller.start("Workout", null, emptyList()); nav.go(Routes.WORKOUT) }
                    }, modifier = Modifier.weight(1f))
                    ActionTile("Routines", "${routines.size} saved", onClick = { nav.go(Routes.ROUTINES) }, modifier = Modifier.weight(1f))
                }
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    ActionTile("History", "${i?.totalWorkouts ?: 0} workouts", onClick = { nav.go(Routes.HISTORY) }, modifier = Modifier.weight(1f))
                    ActionTile("Exercises", "${exercises.size} in catalog", onClick = { nav.go(Routes.CATALOG) }, modifier = Modifier.weight(1f))
                }
                ActionTile("Power Rods & settings", "Inventory, presets, rest timer, units", onClick = { nav.go(Routes.EQUIPMENT) }, modifier = Modifier.fillMaxWidth())
                ActionTile("Phone sync", "Android and iPhone, encrypted", onClick = { nav.go(Routes.PHONE_SYNC) }, modifier = Modifier.fillMaxWidth())
                ActionTile("Connect NutriJournal", "Encrypted workout and weight sync", onClick = { nav.go(Routes.NUTRIJOURNAL) }, modifier = Modifier.fillMaxWidth())
                ActionTile("Workout backups", "Local copies, Google Drive and restore", onClick = { nav.go(Routes.BACKUP) }, modifier = Modifier.fillMaxWidth())
                ActionTile("Health Connect", "Send workouts to Samsung Health and Google Fit", onClick = { nav.go(Routes.HEALTH) }, modifier = Modifier.fillMaxWidth())
                if (active != null) Hint("Finish the current workout to start another.")

                Hint("Build ${BuildConfig.VERSION_NAME}. Coming later: Health Connect.")
                // Room for the floating tab bar.
                androidx.compose.foundation.layout.Spacer(Modifier.height(BOTTOM_BAR_SPACE))
            }
        }
    }
}
