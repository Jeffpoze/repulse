package app.repulse.mobile.ui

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
                            modifier = Modifier.fillMaxWidth().widthIn(max = 360.dp).aspectRatio(3f),
                        )
                    }
                    insights?.let { i ->
                        if (i.weekStreak > 0) Tag("${i.weekStreak}-week streak", accent = true)
                    }
                }

                Button(onClick = { nav.go(Routes.WORKOUT_CHOICES) }, modifier = Modifier.fillMaxWidth().heightIn(min = 52.dp)) {
                    Text("Choose a workout")
                }

                // Live workout.
                active?.let { s ->
                    Panel(highlight = true, onClick = { nav.go(Routes.WORKOUT) }) {
                        rememberTicker(1000)
                        Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                            if (s.status == SessionStatus.ACTIVE) LiveDot()
                            Eyebrow(if (s.status == SessionStatus.PAUSED) "Paused" else "Live workout", accent = true)
                        }
                        Text(s.title, style = MaterialTheme.typography.titleLarge)
                        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                            StatTile(formatDuration(ActiveTime.elapsedMs(s.clock, c.clock) / 1000), null, "Active time", Modifier.weight(1f))
                            StatTile("${s.liveSets.size}", "sets", "Logged", Modifier.weight(1f))
                        }
                        Button(onClick = { nav.go(Routes.WORKOUT) }, modifier = Modifier.fillMaxWidth().heightIn(min = 52.dp)) { Text("Resume workout") }
                    }
                }

                // Program card (the saved PR3000 routine).
                val routine = routines.firstOrNull { it.id == Seed.Ids.PR3000_ROUTINE }
                Panel(highlight = active == null) {
                    Eyebrow("Your program", accent = true)
                    Text("Bowflex PR3000", style = MaterialTheme.typography.headlineMedium)
                    Text(
                        routine?.name ?: Seed.PR3000_ROUTINE_NAME,
                        style = MaterialTheme.typography.bodyMedium,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                    Button(
                        onClick = { scope.launch { c.controller.startRoutine(Seed.Ids.PR3000_ROUTINE); nav.go(Routes.PR3000) } },
                        enabled = active == null,
                        modifier = Modifier.fillMaxWidth().heightIn(min = 52.dp),
                    ) { Text("Start Bowflex workout") }
                    OutlinedButton(onClick = { nav.go(Routes.PR3000) }, modifier = Modifier.fillMaxWidth().heightIn(min = 48.dp)) {
                        Text(if (active == null) "Choose an exercise on the machine" else "Open PR3000 controls")
                    }
                    routine?.let { r ->
                        Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                            r.entries.forEachIndexed { idx, entry ->
                                val e = byId[entry.exerciseId]
                                Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                                    Text("%02d".format(idx + 1), style = NumberStyle.copy(fontSize = 14.sp), color = MaterialTheme.colorScheme.primary)
                                    Text(e?.name ?: entry.exerciseId.value, style = MaterialTheme.typography.bodyLarge, modifier = Modifier.weight(1f))
                                    Muscles.of(entry.exerciseId).firstOrNull()?.let { Tag(it.title) }
                                }
                            }
                        }
                    }
                    if (active == null && routines.any { it.id == Seed.Ids.PR3000_80_ROUTINE }) {
                        OutlinedButton(
                            onClick = {
                                scope.launch {
                                    c.controller.startRoutine(Seed.Ids.PR3000_80_ROUTINE)
                                    nav.go(Routes.PR3000)
                                }
                            },
                            modifier = Modifier.fillMaxWidth().heightIn(min = 48.dp),
                        ) { Text("Start 80 lb-per-side routine") }
                    }
                    val sync by c.sync.status.collectAsStateWithLifecycle()
                    val watch = sync as? app.repulse.core.lansync.SyncStatus.Paired
                    if (watch?.connected == true) {
                        var starting by remember { mutableStateOf(false) }
                        var startMessage by remember { mutableStateOf<String?>(null) }
                        OutlinedButton(
                            enabled = !starting,
                            onClick = {
                                starting = true
                                scope.launch {
                                    startMessage = c.sync.startOnWatch(Seed.Ids.PR3000_ROUTINE.value) ?: "Started on ${watch.peerName}"
                                    starting = false
                                }
                            },
                            modifier = Modifier.fillMaxWidth().heightIn(min = 48.dp),
                        ) { Text(if (starting) "Starting on watch…" else "Start on watch") }
                        startMessage?.let { Hint(it) }
                    }
                }

                WatchSyncPanel()

                // This week.
                val i = insights
                Panel {
                    Eyebrow("This week")
                    WeekStrip(i?.daysTrained.orEmpty(), today.dayOfWeek)
                    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        StatTile("${i?.weekWorkouts ?: 0}", null, "Workouts", Modifier.weight(1f))
                        StatTile("${i?.weekSets ?: 0}", null, "Sets", Modifier.weight(1f))
                        StatTile("${i?.weekActiveMinutes ?: 0}", "min", "Active", Modifier.weight(1f))
                    }
                }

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
                ActionTile("Workout backups", "Automatic local copies and restore", onClick = { nav.go(Routes.BACKUP) }, modifier = Modifier.fillMaxWidth())
                if (active != null) Hint("Finish the current workout to start another.")

                Hint("Build ${BuildConfig.VERSION_NAME}. Coming later: Health Connect.")
            }
        }
    }
}
