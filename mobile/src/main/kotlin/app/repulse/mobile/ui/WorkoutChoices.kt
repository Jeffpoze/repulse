package app.repulse.mobile.ui

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.TextButton
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import kotlinx.coroutines.delay
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.material3.Button
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import app.repulse.core.model.ExerciseId
import app.repulse.core.activity.REMOTE_OUTDOOR_WALK
import app.repulse.core.lansync.SyncStatus
import app.repulse.core.model.Seed
import kotlinx.coroutines.launch

@Composable
internal fun WorkoutChoices(nav: Navigator) {
    val c = LocalContainer.current
    val scope = rememberCoroutineScope()
    val active by c.active.collectAsStateWithLifecycle()
    val sync by c.sync.status.collectAsStateWithLifecycle()
    var watchStarting by remember { mutableStateOf(false) }
    var watchMessage by remember { mutableStateOf<String?>(null) }

    var pending by remember { mutableStateOf<Pair<String, ExerciseId>?>(null) }
    var seconds by remember { mutableStateOf(3) }
    LaunchedEffect(pending) {
        val (title, id) = pending ?: return@LaunchedEffect
        for (remaining in 3 downTo 1) {
            seconds = remaining
            delay(1_000)
        }
        if (c.active.value == null) c.controller.start(title, null, listOf(id))
        pending = null
        nav.replace(Routes.WORKOUT)
    }

    RepulseScaffold(title = "Choose a workout", onBack = { nav.back() }) {
        WalkDetectionSettings()
        active?.let { workout ->
            Panel(highlight = true) {
                Text(workout.title, style = MaterialTheme.typography.titleLarge)
                Button(onClick = { nav.go(Routes.WORKOUT) }, modifier = Modifier.fillMaxWidth()) {
                    Text("Open active workout")
                }
            }
        }
        WorkoutChoice("Outdoor walk", "GPS distance and pace", active == null) {
            pending = "Outdoor walk" to ExerciseId("ex.cardio.walk")
        }
        if (active == null && (sync as? SyncStatus.Paired)?.connected == true) {
            OutlinedButton(
                enabled = !watchStarting,
                onClick = {
                    watchStarting = true
                    scope.launch {
                        watchMessage = c.sync.startOnWatch(REMOTE_OUTDOOR_WALK) ?: "Outdoor walk started on your watch."
                        watchStarting = false
                    }
                },
                modifier = Modifier.fillMaxWidth().heightIn(min = 48.dp),
            ) { Text(if (watchStarting) "Starting on watch…" else "Start walk on watch") }
        }
        watchMessage?.let { Hint(it) }
        WorkoutChoice("Outdoor run", "GPS distance and pace", active == null) {
            pending = "Outdoor run" to ExerciseId("ex.cardio.run")
        }
        WorkoutChoice("Outdoor cycle", "GPS distance and pace", active == null) {
            pending = "Outdoor cycle" to ExerciseId("ex.cardio.cycle")
        }
        WorkoutChoice("Push-ups", "Log regular floor push-up sets", active == null) {
            pending = "Push-ups" to Seed.Ids.PUSH_UP
        }
        WorkoutChoice("Wall push-ups", "Log wall push-up sets", active == null) {
            pending = "Wall push-ups" to Seed.Ids.WALL_PUSH_UP
        }
        WorkoutChoice("Bowflex PR3000", "Choose an exercise on the interactive machine", true) {
            nav.go(Routes.PR3000)
        }
        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            OutlinedButton(onClick = { nav.go(Routes.ROUTINES) }, modifier = Modifier.weight(1f)) { Text("Routines") }
            OutlinedButton(
                enabled = active == null,
                onClick = {
                    scope.launch {
                        c.controller.start("Workout", null, emptyList())
                        nav.go(Routes.WORKOUT)
                    }
                },
                modifier = Modifier.weight(1f),
            ) { Text("Custom workout") }
        }
    }
    pending?.let { (title, _) ->
        AlertDialog(
            onDismissRequest = { pending = null },
            title = { Text(title) },
            text = {
                Column(verticalArrangement = Arrangement.spacedBy(12.dp)) {
                    Box(Modifier.fillMaxWidth(), contentAlignment = Alignment.Center) {
                        CircularProgressIndicator(progress = { seconds / 3f }, modifier = Modifier.size(104.dp), strokeWidth = 6.dp)
                        Text(seconds.toString(), style = MaterialTheme.typography.displayMedium)
                    }
                }
            },
            confirmButton = { TextButton(onClick = { pending = null }) { Text("Cancel") } },
        )
    }
}

@Composable
private fun WorkoutChoice(title: String, description: String, enabled: Boolean, onClick: () -> Unit) {
    Panel {
        Row(
            modifier = Modifier.fillMaxWidth().padding(vertical = 6.dp),
            horizontalArrangement = Arrangement.spacedBy(12.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(4.dp)) {
                Text(title, style = MaterialTheme.typography.titleLarge)
                Hint(description)
            }
            Button(enabled = enabled, onClick = onClick, modifier = Modifier.heightIn(min = 48.dp)) {
                Text(if (title == "Bowflex PR3000") "Open" else "Start")
            }
        }
    }
}
