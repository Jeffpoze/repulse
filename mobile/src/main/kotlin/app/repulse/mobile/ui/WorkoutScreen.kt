@file:OptIn(ExperimentalLayoutApi::class)

package app.repulse.mobile.ui

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.selection.selectable
import androidx.compose.material3.Button
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.SnackbarDuration
import androidx.compose.material3.SnackbarHostState
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import app.repulse.core.activity.OutdoorActivity
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import app.repulse.core.model.progress
import app.repulse.core.model.restSecFor
import app.repulse.core.model.ExerciseKind
import app.repulse.core.model.SessionStatus
import app.repulse.core.model.SetEntry
import app.repulse.core.model.SetId
import app.repulse.core.model.formatDuration
import app.repulse.core.model.formatNumber
import app.repulse.core.workout.ActiveTime
import app.repulse.core.workout.UserSettings
import app.repulse.core.workout.WorkoutCommand
import kotlinx.coroutines.launch

@Composable
fun WorkoutScreen(nav: Navigator) {
    val c = LocalContainer.current
    val scope = rememberCoroutineScope()
    val snackbar = remember { SnackbarHostState() }
    fun say(msg: String) { scope.launch { snackbar.currentSnackbarData?.dismiss(); snackbar.showSnackbar(msg, withDismissAction = true, duration = SnackbarDuration.Short) } }

    val active by c.active.collectAsStateWithLifecycle()
    val exercises by c.exercises.collectAsStateWithLifecycle()
    val settings by c.userSettings.collectAsStateWithLifecycle()
    val liveHeartRate by c.lastPhoneHeartRate.collectAsStateWithLifecycle()
    val outdoor = OutdoorActivity.of(active)
    LaunchedEffect(active?.id, outdoor) { if (outdoor != null) c.cardio.ensureRunning() }
    val byId = remember(exercises) { exercises.associateBy { it.id } }

    var picking by remember { mutableStateOf(false) }
    var confirmFinish by remember { mutableStateOf(false) }
    var editing by remember { mutableStateOf<SetEntry?>(null) }
    var deleting by remember { mutableStateOf<SetEntry?>(null) }

    RepulseScaffold(title = active?.title ?: "Workout", onBack = { nav.back() }, snackbar = snackbar) {
        val s = active
        if (s == null) {
            Text("No workout running.", style = MaterialTheme.typography.titleMedium)
            Button(onClick = { nav.home() }) { Text("Back to start") }
            return@RepulseScaffold
        }
        fun send(cmd: WorkoutCommand) = scope.launch { c.controller.dispatch(s.id, cmd).errorText()?.let(::say) }

        rememberTicker(1000)
        val paused = s.status == SessionStatus.PAUSED
        val currentKind = s.currentExerciseId?.let { byId[it]?.kind }
        val elapsed = ActiveTime.elapsedMs(s.clock, c.clock) / 1_000
        if (outdoor != null) {
            CardioDashboard(outdoor, s, elapsed, paused, { send(if (paused) WorkoutCommand.Resume else WorkoutCommand.Pause) }, { confirmFinish = true })
        } else Panel(highlight = !paused) {
            Eyebrow(if (paused) "Paused" else "Active time", accent = !paused)
            Text(formatDuration(elapsed), style = MaterialTheme.typography.displayMedium)
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp), modifier = Modifier.fillMaxWidth()) {
                if (currentKind == ExerciseKind.CARDIO) {
                    val logged = s.liveSets.filter { it.exerciseId == s.currentExerciseId }
                    val km = logged.sumOf { it.measurement.distance?.inMeters() ?: 0.0 } / 1_000
                    val timed = logged.filter { it.measurement.distance != null }.sumOf { it.measurement.durationSec ?: 0 }
                    val pace = if (km > 0 && timed > 0) formatDuration((timed / km).toLong()) else "—"
                    StatTile(if (km > 0) formatNumber(km) else "—", "km", "Logged distance", Modifier.weight(1f))
                    StatTile(pace, "/km", "Average pace", Modifier.weight(1f))
                } else {
                    StatTile(s.liveSets.size.toString(), null, "Sets", Modifier.weight(1f))
                    StatTile(s.liveSets.sumOf { it.measurement.reps ?: 0 }.toString(), null, "Logged reps", Modifier.weight(1f))
                }
            }
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp), modifier = Modifier.fillMaxWidth()) {
                OutlinedButton(
                    onClick = { send(if (paused) WorkoutCommand.Resume else WorkoutCommand.Pause) },
                    modifier = Modifier.weight(1f).heightIn(min = 48.dp),
                ) { Text(if (paused) "Resume" else "Pause") }
                Button(onClick = { confirmFinish = true }, modifier = Modifier.weight(1f).heightIn(min = 48.dp)) {
                    Text("Finish")
                }
            }
        }

        val heart = liveHeartRate?.takeIf { it.first == s.id.value }?.second
        val bpm = app.repulse.core.model.HeartRate.current(heart, java.time.Instant.now())
        if (bpm != null) StatTile(bpm.toString(), "bpm", "Watch heart rate", Modifier.fillMaxWidth())
        if (outdoor == null) {
        SectionTitle("Exercises")
        if (s.exercises.isEmpty()) Hint("No exercises yet. Add one below.")
        s.exercises.forEachIndexed { i, se ->
            val e = byId[se.exerciseId]
            val current = i == s.currentIndex
            Card(
                colors = if (current) CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.primaryContainer) else CardDefaults.cardColors(),
                modifier = Modifier.fillMaxWidth(),
            ) {
                Column(Modifier.padding(horizontal = 12.dp, vertical = 8.dp)) {
                    Row(
                        Modifier
                            .fillMaxWidth()
                            .heightIn(min = 48.dp)
                            .selectable(selected = current, role = Role.Tab, onClick = { send(WorkoutCommand.SelectExercise(i)) }),
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        Column(Modifier.weight(1f)) {
                            Text((if (current) "▶ " else "") + "${i + 1}. ${e?.name ?: se.exerciseId.value}", style = MaterialTheme.typography.titleSmall)
                            val count = s.setsFor(se.exerciseId).size
                            Hint(listOfNotNull(e?.let { kindLabel(it) }, "$count sets", if (se.skipped) "skipped" else null).joinToString(" · "))
                        }
                    }
                    FlowRow(horizontalArrangement = Arrangement.spacedBy(4.dp)) {
                        TextButton(enabled = i > 0, onClick = { send(WorkoutCommand.MoveExercise(i, i - 1)) }, modifier = Modifier.semantics { contentDescription = "Move ${e?.name} up" }) { Text("Up") }
                        TextButton(enabled = i < s.exercises.lastIndex, onClick = { send(WorkoutCommand.MoveExercise(i, i + 1)) }, modifier = Modifier.semantics { contentDescription = "Move ${e?.name} down" }) { Text("Down") }
                        TextButton(onClick = { send(WorkoutCommand.SetSkipped(i, !se.skipped)) }) { Text(if (se.skipped) "Unskip" else "Skip") }
                    }
                }
            }
        }
        OutlinedButton(onClick = { picking = true }, enabled = s.status != SessionStatus.FINISHED) { Text("Add exercise") }

        val e = s.currentExerciseId?.let { byId[it] }
        if (e != null) {
            SectionTitle("Log: ${e.name}")
            val index = s.currentIndex
            s.exercises.getOrNull(index)?.let { se ->
                SetProgressRow(s.progress(index)!!, se.targetReps)
                TargetsEditor(se, settings.defaultRestSec) { sets, r, rest -> send(WorkoutCommand.SetTargets(index, sets, r, rest)) }
            }
            if (e.kind == ExerciseKind.ROD_MACHINE) {
                Hint("Power Rod sets are logged on the PR3000 screen, where you pick rods.")
                Button(onClick = { nav.go(Routes.PR3000) }, modifier = Modifier.fillMaxWidth()) { Text("Open PR3000 controls") }
            } else {
                val form = remember(e.id) { SetFormState(reps = s.exercises.getOrNull(s.currentIndex)?.targetReps?.toString().orEmpty(), weightUnit = settings.weightUnit) }
                SetFields(e.kind, form)
                Button(
                    enabled = !paused,
                    modifier = Modifier.fillMaxWidth().heightIn(min = 56.dp),
                    onClick = {
                        scope.launch {
                            val m = form.toMeasurement(e.kind, null)
                            val err = c.controller.dispatch(s.id, WorkoutCommand.AddSet(SetId(c.controller.newSetId()), e.id, m)).errorText()
                            if (err != null) say(err) else {
                                if (settings.autoStartRest && e.kind != ExerciseKind.CARDIO) c.controller.dispatch(s.id, WorkoutCommand.StartRest(s.restSecFor(e.id, 30)))
                            }
                        }
                    },
                ) { Text("Record set") }
            }
            SetList(s.setsFor(e.id), onEdit = { editing = it }, onDelete = { deleting = it })
        }
        RestCard(s, ::say)
        }

        if (picking) {
            ExercisePickerDialog(exercises, onPick = { ex -> picking = false; send(WorkoutCommand.AddExercise(ex.id)) }, onDismiss = { picking = false })
        }
        if (confirmFinish) {
            ConfirmDialog(
                "Finish workout?",
                if (outdoor != null) "Save this outdoor workout to History?" else "${s.liveSets.size} sets recorded. You can still correct sets in History.",
                "Finish",
                onConfirm = {
                    scope.launch {
                        c.cardio.finish(s)
                        nav.home()
                        nav.go(Routes.session(s.id))
                    }
                },
                onDismiss = { confirmFinish = false },
            )
        }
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
            ConfirmDialog("Delete set?", describe(set.measurement), "Delete", onConfirm = { send(WorkoutCommand.DeleteSet(set.id)) }, onDismiss = { deleting = null })
        }
    }
}
