package app.repulse.mobile.ui

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.FilledTonalButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import app.repulse.core.model.Exercise
import app.repulse.core.model.ExerciseKind
import app.repulse.core.model.Measurement
import app.repulse.core.model.RodInventory
import app.repulse.core.model.RodSelection
import app.repulse.core.workout.PersonalBest
import app.repulse.core.workout.SetCoach
import app.repulse.core.workout.SetFeel
import app.repulse.core.workout.SetSuggestion
import app.repulse.core.workout.bestOf
import app.repulse.core.workout.newRecord

/** A set that was just logged, waiting for "How was it?". */
internal data class LoggedSet(val exercise: Exercise, val measurement: Measurement, val selection: RodSelection? = null)

/**
 * "How was that set?" Easy / Normal / Hard, then a suggestion for the next set that you can use
 * (it fills in the next set) or ignore.
 */
@Composable
internal fun SetFeedbackDialog(
    logged: LoggedSet,
    inventory: RodInventory?,
    onApply: (SetSuggestion) -> Unit,
    onDismiss: () -> Unit,
) {
    var suggestion by remember(logged) { mutableStateOf<SetSuggestion?>(null) }
    val s = suggestion
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text(if (s == null) "How was that set?" else "Next set") },
        text = {
            if (s == null) {
                Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                    Text("${logged.exercise.name} · ${describe(logged.measurement)}", color = MaterialTheme.colorScheme.onSurfaceVariant)
                    // One full-width button each, so the labels never wrap.
                    for (feel in SetFeel.entries) {
                        val pick = { suggestion = SetCoach.suggest(logged.exercise.kind, feel, logged.measurement, inventory, logged.selection) }
                        if (feel == SetFeel.NORMAL) FilledTonalButton(onClick = pick, modifier = Modifier.fillMaxWidth().heightIn(min = 52.dp)) { Text(feel.label) }
                        else OutlinedButton(onClick = pick, modifier = Modifier.fillMaxWidth().heightIn(min = 52.dp)) { Text(feel.label) }
                    }
                }
            } else {
                Text(s.message, style = MaterialTheme.typography.titleMedium)
            }
        },
        confirmButton = {
            when {
                s == null -> TextButton(onClick = onDismiss) { Text("Skip") }
                s.changes -> Button(onClick = { onApply(s); onDismiss() }) { Text("Use it") }
                else -> Button(onClick = onDismiss) { Text("OK") }
            }
        },
        dismissButton = { if (s?.changes == true) TextButton(onClick = onDismiss) { Text("Keep as is") } },
    )
}

/**
 * "New best! Chest press 180 lb (was 160)" when [m] beats your best from finished workouts and
 * every earlier set of the exercise today; null otherwise.
 */
internal fun recordMessage(
    exercise: Exercise,
    m: Measurement,
    previous: PersonalBest?,
    earlierToday: List<Measurement>,
): String? {
    val now = java.time.Instant.now()
    val record = newRecord(bestOf(exercise, m, now), previous, earlierToday.mapNotNull { bestOf(exercise, it, now) }) ?: return null
    fun fmt(v: Double) = if (v % 1.0 == 0.0) v.toInt().toString() else "%.2f".format(v)
    val unit = if (exercise.kind == ExerciseKind.BODYWEIGHT) "reps" else record.unit
    return "New best! ${exercise.name}: ${fmt(record.value)} $unit (was ${fmt(previous!!.value)})"
}
