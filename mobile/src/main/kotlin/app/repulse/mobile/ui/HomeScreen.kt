package app.repulse.mobile.ui

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.Button
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.FilledTonalButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import app.repulse.core.model.Seed
import app.repulse.core.model.SessionStatus
import app.repulse.core.model.formatDuration
import app.repulse.core.workout.ActiveTime
import app.repulse.mobile.BuildConfig
import kotlinx.coroutines.launch

@Composable
fun HomeScreen(nav: Navigator) {
    val c = LocalContainer.current
    val scope = rememberCoroutineScope()
    val active by c.controller.active.collectAsStateWithLifecycle(initialValue = null)

    RepulseScaffold(title = "REPULSE", onBack = null) {
        active?.let { s ->
            Card(colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.primaryContainer)) {
                Column(Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    rememberTicker(1000)
                    val elapsed = formatDuration(ActiveTime.elapsedMs(s.clock, c.clock) / 1000)
                    Text("Workout in progress", style = MaterialTheme.typography.labelLarge)
                    Text(s.title, style = MaterialTheme.typography.titleLarge)
                    Text(if (s.status == SessionStatus.PAUSED) "Paused · $elapsed" else "Active · $elapsed · ${s.liveSets.size} sets")
                    Button(onClick = { nav.go(Routes.WORKOUT) }, modifier = Modifier.fillMaxWidth()) { Text("Resume workout") }
                }
            }
        }

        SectionTitle("Start workout")
        Card {
            Column(Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                Text("Bowflex PR3000", style = MaterialTheme.typography.headlineSmall)
                Hint("Pick a station on the machine, set your Power Rods and log sets.")
                Button(
                    onClick = {
                        scope.launch {
                            c.controller.startRoutine(Seed.Ids.PR3000_ROUTINE)
                            nav.go(Routes.PR3000)
                        }
                    },
                    enabled = active == null,
                    modifier = Modifier.fillMaxWidth(),
                ) { Text("Start saved routine: ${Seed.PR3000_ROUTINE_NAME}") }
                FilledTonalButton(onClick = { nav.go(Routes.PR3000) }, modifier = Modifier.fillMaxWidth()) {
                    Text(if (active == null) "Choose an exercise on the machine" else "Open PR3000 controls")
                }
                if (active != null) Hint("Finish the current workout to start the saved routine.")
            }
        }
        OutlinedButton(
            onClick = {
                scope.launch {
                    c.controller.start("Workout", null, emptyList())
                    nav.go(Routes.WORKOUT)
                }
            },
            enabled = active == null,
            modifier = Modifier.fillMaxWidth(),
        ) { Text("Empty workout") }
        OutlinedButton(onClick = { nav.go(Routes.ROUTINES) }, modifier = Modifier.fillMaxWidth()) { Text("Routines") }

        SectionTitle("Manage")
        OutlinedButton(onClick = { nav.go(Routes.HISTORY) }, modifier = Modifier.fillMaxWidth()) { Text("History") }
        OutlinedButton(onClick = { nav.go(Routes.CATALOG) }, modifier = Modifier.fillMaxWidth()) { Text("Exercises") }
        OutlinedButton(onClick = { nav.go(Routes.EQUIPMENT) }, modifier = Modifier.fillMaxWidth()) { Text("Power Rods & settings") }

        Hint("Offline build ${BuildConfig.VERSION_NAME}. Not in this build yet: watch sync, Health Connect, export/import, trends.")
    }
}
