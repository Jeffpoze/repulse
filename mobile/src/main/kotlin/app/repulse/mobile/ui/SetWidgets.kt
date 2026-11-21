@file:OptIn(ExperimentalLayoutApi::class)

package app.repulse.mobile.ui

import app.repulse.core.model.Limits
import app.repulse.core.model.Targets
import app.repulse.core.model.SetProgress
import app.repulse.core.model.SessionExercise
import androidx.compose.ui.draw.clip
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Card
import androidx.compose.material3.Checkbox
import androidx.compose.material3.FilterChip
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.semantics.LiveRegionMode
import androidx.compose.ui.semantics.liveRegion
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import app.repulse.core.model.restSecFor
import app.repulse.core.model.Distance
import app.repulse.core.model.DistanceUnit
import app.repulse.core.model.Exercise
import app.repulse.core.model.ExerciseKind
import app.repulse.core.model.Measurement
import app.repulse.core.model.RodLoad
import app.repulse.core.model.SessionStatus
import app.repulse.core.model.SetEntry
import app.repulse.core.model.Weight
import app.repulse.core.model.WeightUnit
import app.repulse.core.model.WorkoutSession
import app.repulse.core.model.formatDuration
import app.repulse.core.model.formatNumber
import app.repulse.core.workout.Outcome
import app.repulse.core.workout.RestPolicy
import app.repulse.core.workout.UserSettings
import app.repulse.core.workout.WorkoutCommand
import kotlinx.coroutines.launch

/** Text-backed form state for a set of any non-rod kind. Rods are edited separately. */
class SetFormState(
    reps: String = "",
    weight: String = "",
    weightUnit: WeightUnit = WeightUnit.LB,
    minutes: String = "",
    seconds: String = "",
    distance: String = "",
    distanceUnit: DistanceUnit = DistanceUnit.KILOMETERS,
) {
    var reps by mutableStateOf(reps)
    var weight by mutableStateOf(weight)
    var weightUnit by mutableStateOf(weightUnit)
    var minutes by mutableStateOf(minutes)
    var seconds by mutableStateOf(seconds)
    var distance by mutableStateOf(distance)
    var distanceUnit by mutableStateOf(distanceUnit)

    fun toMeasurement(kind: ExerciseKind, rods: RodLoad?): Measurement {
        val duration = if (minutes.isBlank() && seconds.isBlank()) null else (minutes.toIntOrNull() ?: 0) * 60 + (seconds.toIntOrNull() ?: 0)
        return when (kind) {
            ExerciseKind.ROD_MACHINE -> Measurement(reps = reps.toIntOrNull(), rods = rods)
            ExerciseKind.EXTERNAL_WEIGHT -> Measurement(reps = reps.toIntOrNull(), weight = weight.toDoubleOrNull()?.takeIf { it.isFinite() && it >= 0 }?.let { Weight(it, weightUnit) })
            ExerciseKind.BODYWEIGHT -> Measurement(reps = reps.toIntOrNull())
            ExerciseKind.TIMED_HOLD -> Measurement(durationSec = duration)
            ExerciseKind.CARDIO -> Measurement(durationSec = duration, distance = distance.toDoubleOrNull()?.takeIf { it.isFinite() && it >= 0 }?.let { Distance(it, distanceUnit) })
        }
    }

    companion object {
        fun from(m: Measurement, settings: UserSettings) = SetFormState(
            reps = m.reps?.toString().orEmpty(),
            weight = m.weight?.value?.let { formatNumber(it) }.orEmpty(),
            weightUnit = m.weight?.unit ?: settings.weightUnit,
            minutes = m.durationSec?.let { (it / 60).toString() }.orEmpty(),
            seconds = m.durationSec?.let { (it % 60).toString() }.orEmpty(),
            distance = m.distance?.value?.let { formatNumber(it) }.orEmpty(),
            distanceUnit = m.distance?.unit ?: DistanceUnit.KILOMETERS,
        )
    }
}

@Composable
fun SetFields(kind: ExerciseKind, state: SetFormState) {
    Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
        if (kind.usesReps) NumberStepper("Reps", state.reps, { state.reps = it }, min = 0)
        if (kind == ExerciseKind.EXTERNAL_WEIGHT) {
            OutlinedTextField(
                value = state.weight,
                onValueChange = { v -> state.weight = v.filter { it.isDigit() || it == '.' }.take(7) },
                label = { Text("Weight (${state.weightUnit.symbol})") },
                singleLine = true,
                keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Decimal),
                modifier = Modifier.fillMaxWidth(),
            )
            FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                for (u in WeightUnit.entries) FilterChip(selected = state.weightUnit == u, onClick = { state.weightUnit = u }, label = { Text(u.symbol) })
            }
        }
        if (kind == ExerciseKind.TIMED_HOLD || kind == ExerciseKind.CARDIO) {
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                OutlinedTextField(
                    value = state.minutes, onValueChange = { v -> state.minutes = v.filter { it.isDigit() }.take(4) },
                    label = { Text("Minutes") }, singleLine = true,
                    keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number), modifier = Modifier.weight(1f),
                )
                OutlinedTextField(
                    value = state.seconds, onValueChange = { v -> state.seconds = v.filter { it.isDigit() }.take(2) },
                    label = { Text("Seconds") }, singleLine = true,
                    keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number), modifier = Modifier.weight(1f),
                )
            }
        }
        if (kind == ExerciseKind.CARDIO) {
            OutlinedTextField(
                value = state.distance,
                onValueChange = { v -> state.distance = v.filter { it.isDigit() || it == '.' }.take(8) },
                label = { Text("Distance (${state.distanceUnit.symbol}, optional)") },
                singleLine = true,
                keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Decimal),
                modifier = Modifier.fillMaxWidth(),
            )
            FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                for (u in DistanceUnit.entries) FilterChip(selected = state.distanceUnit == u, onClick = { state.distanceUnit = u }, label = { Text(u.symbol) })
            }
        }
    }
}

@Composable
fun SetList(sets: List<SetEntry>, onEdit: (SetEntry) -> Unit, onDelete: (SetEntry) -> Unit) {
    if (sets.isEmpty()) {
        Hint("No sets recorded yet.")
        return
    }
    Column {
        sets.forEachIndexed { i, set ->
            Row(Modifier.fillMaxWidth().heightIn(min = 48.dp), verticalAlignment = Alignment.CenterVertically) {
                Column(Modifier.weight(1f)) {
                    Text("Set ${i + 1}: ${describe(set.measurement)}")
                    if (set.revision > 1) Hint("Corrected (revision ${set.revision})")
                }
                TextButton(onClick = { onEdit(set) }) { Text("Edit") }
                TextButton(onClick = { onDelete(set) }) { Text("Delete") }
            }
            if (i < sets.lastIndex) HorizontalDivider()
        }
    }
}

/** Amends a set as a new revision. For rod sets, rods change only if the user opts in. */
@Composable
fun EditSetDialog(entry: SetEntry, exercise: Exercise, settings: UserSettings, currentRods: RodLoad?, onDismiss: () -> Unit, onSave: (Measurement) -> Unit) {
    val state = remember(entry) { SetFormState.from(entry.measurement, settings) }
    var useCurrentRods by remember { mutableStateOf(false) }
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text("Correct set") },
        text = {
            Column(Modifier.verticalScroll(rememberScrollState()), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                Text(exercise.name, style = MaterialTheme.typography.titleSmall)
                SetFields(exercise.kind, state)
                if (exercise.kind == ExerciseKind.ROD_MACHINE) {
                    Text("Recorded rods: ${entry.measurement.rods?.summary() ?: "none"}")
                    if (currentRods != null && !currentRods.isEmpty) {
                        Row(
                            Modifier.fillMaxWidth().heightIn(min = 48.dp).clickable { useCurrentRods = !useCurrentRods },
                            verticalAlignment = Alignment.CenterVertically,
                        ) {
                            Checkbox(checked = useCurrentRods, onCheckedChange = { useCurrentRods = it })
                            Text("Replace with the rods selected now: ${currentRods.summary()}")
                        }
                    }
                }
                Hint("The original stays in history; this saves a corrected revision.")
            }
        },
        confirmButton = {
            TextButton(onClick = {
                val rods = if (useCurrentRods) currentRods else entry.measurement.rods
                onSave(state.toMeasurement(exercise.kind, rods))
            }) { Text("Save correction") }
        },
        dismissButton = { TextButton(onClick = onDismiss) { Text("Cancel") } },
    )
}

@Composable
fun ConfirmDialog(title: String, text: String, confirm: String, onConfirm: () -> Unit, onDismiss: () -> Unit) {
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text(title) },
        text = { Text(text) },
        confirmButton = { TextButton(onClick = { onConfirm(); onDismiss() }) { Text(confirm) } },
        dismissButton = { TextButton(onClick = onDismiss) { Text("Cancel") } },
    )
}

/** Rest countdown computed from the persisted deadline. The alert fires once per rest. */
@Composable
fun RestCard(session: WorkoutSession, onMessage: (String) -> Unit) {
    val c = LocalContainer.current
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    val settings by c.userSettings.collectAsStateWithLifecycle()
    val rest = session.rest
    val active = session.status == SessionStatus.ACTIVE
    Card(Modifier.fillMaxWidth()) {
        Column(Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
            if (rest == null) {
                Text("Rest timer", style = MaterialTheme.typography.titleSmall)
                OutlinedButton(
                    enabled = active,
                    onClick = { scope.launch { c.controller.dispatch(session.id, WorkoutCommand.StartRest(restFor(session, settings.defaultRestSec))).errorText()?.let(onMessage) } },
                ) { Text("Start ${formatDuration(restFor(session, settings.defaultRestSec).toLong())} rest") }
            } else {
                val tick = rememberTicker(250)
                val remaining = remember(tick, rest) { RestPolicy.remainingMs(rest, c.clock) }
                LaunchedEffect(rest, remaining == 0L) {
                    if (RestPolicy.shouldAlert(rest, c.clock)) {
                        val o = c.controller.dispatch(session.id, WorkoutCommand.MarkRestAlerted)
                        if (o is Outcome.Ok && o.changed) vibrateRestDone(context)
                    }
                }
                val done = remaining == 0L
                Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(16.dp)) {
                    ProgressRing(
                        fraction = if (rest.durationSec == 0) 0f else remaining / (rest.durationSec * 1000f),
                        size = 112.dp,
                    ) {
                        Text(
                            if (done) "GO" else formatDuration((remaining + 999) / 1000),
                            style = NumberStyle.copy(fontSize = 26.sp),
                            color = if (done) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.onSurface,
                            modifier = Modifier.semantics { liveRegion = LiveRegionMode.Polite },
                        )
                    }
                    Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
                        Eyebrow(if (done) "Rest done" else "Resting", accent = done)
                        Text(if (done) "Next set when ready" else "of ${formatDuration(rest.durationSec.toLong())}", style = MaterialTheme.typography.bodyMedium)
                    }
                }
                FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    if (!done) OutlinedButton(enabled = active, onClick = { scope.launch { c.controller.dispatch(session.id, WorkoutCommand.ExtendRest(30)) } }) { Text("+30 s") }
                    OutlinedButton(onClick = { scope.launch { c.controller.dispatch(session.id, WorkoutCommand.CancelRest) } }) { Text(if (done) "Dismiss" else "Skip rest") }
                }
            }
        }
    }
}

@Composable
fun ExercisePickerDialog(exercises: List<Exercise>, onPick: (Exercise) -> Unit, onDismiss: () -> Unit) {
    var query by rememberSaveable { mutableStateOf("") }
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text("Add exercise") },
        text = {
            Column {
                OutlinedTextField(value = query, onValueChange = { query = it }, label = { Text("Search") }, singleLine = true, modifier = Modifier.fillMaxWidth())
                Column(Modifier.heightIn(max = 420.dp).verticalScroll(rememberScrollState())) {
                    exercises.filter { it.name.contains(query.trim(), ignoreCase = true) }.forEach { e ->
                        Column(
                            Modifier.fillMaxWidth().heightIn(min = 48.dp).clickable { onPick(e) }.padding(vertical = 8.dp),
                        ) {
                            Text(e.name)
                            Hint(kindLabel(e))
                        }
                    }
                }
            }
        },
        confirmButton = { TextButton(onClick = onDismiss) { Text("Close") } },
    )
}

/** Rest for the current exercise: its own rest if set, else the default. */
fun restFor(session: WorkoutSession, defaultSec: Int): Int =
    session.currentExerciseId?.let { session.restSecFor(it, defaultSec) } ?: defaultSec

/** "Set 2 of 3" with one dot per target set (mint when done). Without a target, a plain count. */
@Composable
fun SetProgressRow(progress: SetProgress, targetReps: Int?) {
    val scheme = MaterialTheme.colorScheme
    val label = when {
        progress.target == null -> if (progress.done == 0) "No sets yet" else "${progress.done} sets done"
        progress.complete -> "All ${progress.target} sets done"
        else -> "Set ${progress.next} of ${progress.target}"
    } + (targetReps?.let { " · target $it reps" } ?: "")
    Row(
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(6.dp),
        modifier = Modifier.semantics(mergeDescendants = true) { },
    ) {
        progress.target?.let { t ->
            repeat(t) { i ->
                Box(
                    Modifier
                        .size(12.dp)
                        .clip(CircleShape)
                        .background(if (i < progress.done) scheme.primary else scheme.surfaceContainerHighest),
                )
            }
        }
        Text(label, style = MaterialTheme.typography.labelLarge, color = if (progress.complete) scheme.primary else scheme.onSurfaceVariant)
    }
}

/** Compact editor for this workout's targets on one exercise. Changes apply immediately. */
@Composable
fun TargetsEditor(exercise: SessionExercise, defaultRestSec: Int, onChange: (sets: Int?, reps: Int?, rest: Int?) -> Unit) {
    var open by rememberSaveable(exercise.exerciseId.value) { mutableStateOf(false) }
    val rest = exercise.restSec ?: defaultRestSec
    val summary = listOfNotNull(
        exercise.targetSets?.let { s -> "$s sets" },
        exercise.targetReps?.let { r -> "$r reps" },
        "rest ${formatDuration(rest.toLong())}",
    ).joinToString(" · ")
    Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
        Row(Modifier.fillMaxWidth().heightIn(min = 48.dp), verticalAlignment = Alignment.CenterVertically) {
            Text("Targets: $summary", style = MaterialTheme.typography.bodyMedium, modifier = Modifier.weight(1f))
            TextButton(onClick = { open = !open }) { Text(if (open) "Done" else "Edit") }
        }
        if (open) {
            NumberStepper("Sets", exercise.targetSets?.toString().orEmpty(), { v -> onChange(v.toIntOrNull()?.takeIf { it in 1..Targets.MAX_SETS }, exercise.targetReps, exercise.restSec) }, min = 0)
            NumberStepper("Reps", exercise.targetReps?.toString().orEmpty(), { v -> onChange(exercise.targetSets, v.toIntOrNull()?.takeIf { it in 1..Limits.MAX_REPS }, exercise.restSec) }, min = 0)
            NumberStepper("Rest (seconds)", rest.toString(), { v -> onChange(exercise.targetSets, exercise.targetReps, v.toIntOrNull()?.coerceIn(Limits.MIN_REST_SEC, Limits.MAX_REST_SEC)) }, step = 15, min = Limits.MIN_REST_SEC)
            Hint("Applies to this workout. Set routine defaults under Routines → Edit.")
        }
    }
}
