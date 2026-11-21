package app.repulse.mobile.ui

import androidx.compose.foundation.layout.Arrangement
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
import app.repulse.core.model.Seed
import kotlinx.coroutines.launch

@Composable
internal fun WorkoutChoices(nav: Navigator) {
    val c = LocalContainer.current
    val scope = rememberCoroutineScope()
    val active by c.active.collectAsStateWithLifecycle()

    fun start(title: String, id: ExerciseId) {
        scope.launch {
            c.controller.start(title, null, listOf(id))
            nav.go(Routes.WORKOUT)
        }
    }

    RepulseScaffold(title = "Choose a workout", onBack = { nav.back() }) {
        active?.let { workout ->
            Panel(highlight = true) {
                Text(workout.title, style = MaterialTheme.typography.titleLarge)
                Button(onClick = { nav.go(Routes.WORKOUT) }, modifier = Modifier.fillMaxWidth()) {
                    Text("Open active workout")
                }
            }
        }
        WorkoutChoice("Outdoor walk", "Log time and distance", active == null) {
            start("Outdoor walk", ExerciseId("ex.cardio.walk"))
        }
        WorkoutChoice("Push-ups", "Log regular floor push-up sets", active == null) {
            start("Push-ups", Seed.Ids.PUSH_UP)
        }
        WorkoutChoice("Wall push-ups", "Log wall push-up sets", active == null) {
            start("Wall push-ups", Seed.Ids.WALL_PUSH_UP)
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
}

@Composable
private fun WorkoutChoice(title: String, description: String, enabled: Boolean, onClick: () -> Unit) {
    Panel {
        Text(title, style = MaterialTheme.typography.titleLarge)
        Hint(description)
        Button(
            enabled = enabled,
            onClick = onClick,
            modifier = Modifier.fillMaxWidth().heightIn(min = 48.dp),
        ) { Text("Start $title") }
    }
}
