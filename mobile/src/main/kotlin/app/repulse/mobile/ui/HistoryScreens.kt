package app.repulse.mobile.ui

import androidx.compose.ui.Alignment
import androidx.compose.runtime.produceState
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.Card
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.SnackbarDuration
import androidx.compose.material3.SnackbarHostState
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import app.repulse.core.model.SessionId
import app.repulse.core.model.SessionMath
import app.repulse.core.model.SessionStatus
import app.repulse.core.model.SetEntry
import app.repulse.core.model.formatDuration
import app.repulse.core.model.formatNumber
import app.repulse.core.workout.UserSettings
import app.repulse.core.workout.WorkoutCommand
import kotlinx.coroutines.launch
import java.time.Duration
import java.time.ZoneId

@Composable
fun HistoryScreen(nav: Navigator) {
    val c = LocalContainer.current
    val rows by c.history.collectAsStateWithLifecycle()
    RepulseScaffold(title = "History", onBack = { nav.back() }) {
        if (rows.isEmpty()) Hint("Finished workouts appear here.")
        for (row in rows) {
            Card(Modifier.fillMaxWidth().clickable { nav.go(Routes.session(row.id)) }) {
                Column(Modifier.padding(16.dp).heightIn(min = 48.dp)) {
                    Text(row.title, style = MaterialTheme.typography.titleMedium)
                    val offset = ZoneId.systemDefault().rules.getOffset(row.startedAt).totalSeconds
                    Hint(
                        formatLocal(row.startedAt, offset) + " · ${row.setCount} sets" +
                            (row.endedAt?.let { " · ${formatDuration(Duration.between(row.startedAt, it).seconds)}" } ?: ""),
                    )
                }
            }
        }
    }
}

@Composable
fun SessionDetailScreen(nav: Navigator, id: SessionId) {
    val c = LocalContainer.current
    val scope = rememberCoroutineScope()
    val snackbar = remember { SnackbarHostState() }
    fun say(msg: String) { scope.launch { snackbar.currentSnackbarData?.dismiss(); snackbar.showSnackbar(msg, withDismissAction = true, duration = SnackbarDuration.Short) } }
    val session by remember(id) { c.sessions.observeSession(id) }.collectAsStateWithLifecycle(initialValue = null)
    val exercises by c.exercises.collectAsStateWithLifecycle()
    val active by c.active.collectAsStateWithLifecycle()
    val settings by c.userSettings.collectAsStateWithLifecycle()
    val byId = remember(exercises) { exercises.associateBy { it.id } }
    var editing by remember { mutableStateOf<SetEntry?>(null) }
    var deleting by remember { mutableStateOf<SetEntry?>(null) }
    var deletingSession by remember { mutableStateOf(false) }

    RepulseScaffold(title = "Workout", onBack = { nav.back() }, snackbar = snackbar) {
        val s = session
        if (s == null || s.status == SessionStatus.DELETED) {
            Hint("This workout was deleted.")
            return@RepulseScaffold
        }
        Text(s.title, style = MaterialTheme.typography.headlineSmall)
        Hint(
            "Started ${formatLocal(s.startedAt, s.startOffsetSeconds)}" +
                (s.endedAt?.let { e -> " · ended ${formatLocal(e, s.endOffsetSeconds ?: s.startOffsetSeconds)}" } ?: "") +
                " · active ${formatDuration(s.clock.accumulatedMs / 1000)}",
        )
        val totals = SessionMath.totals(s) { byId[it]?.kind }
        Hint(
            "${totals.setCount} sets · free-weight volume ${formatNumber(totals.freeWeightVolumeLb)} lb · " +
                "bodyweight reps ${totals.bodyweightReps} · Power Rod sets ${totals.rodSets}",
        )
        val hr by produceState<app.repulse.core.model.HeartRateSummary?>(null, s.id, s.revision) { value = c.heartRates.summary(s.id) }
        hr?.let { h ->
            Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                StatTile("${h.avgBpm}", "bpm", "Avg heart rate", Modifier.weight(1f))
                StatTile("${h.maxBpm}", "bpm", "Max heart rate", Modifier.weight(1f))
            }
            Hint("From the watch (${h.count} readings).")
        }

        val grouped = s.liveSets.groupBy { it.exerciseId }
        for ((exerciseId, sets) in grouped) {
            SectionTitle(byId[exerciseId]?.name ?: exerciseId.value)
            SetList(sets, onEdit = { editing = it }, onDelete = { deleting = it })
        }
        if (grouped.isEmpty()) Hint("No sets were recorded.")

        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            OutlinedButton(
                enabled = active == null,
                onClick = {
                    scope.launch {
                        c.controller.start(s.title, s.routineId, s.exercises.map { it.exerciseId })
                        nav.home()
                        nav.go(Routes.WORKOUT)
                    }
                },
            ) { Text("Repeat workout") }
            OutlinedButton(onClick = { deletingSession = true }) { Text("Delete workout") }
        }
        if (active != null) Hint("Finish the current workout before repeating this one.")
    }

    val s = session ?: return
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
        ConfirmDialog("Delete set?", describe(set.measurement), "Delete", onConfirm = {
            scope.launch { c.controller.dispatch(s.id, WorkoutCommand.DeleteSet(set.id)).errorText()?.let(::say) }
        }, onDismiss = { deleting = null })
    }
    if (deletingSession) {
        ConfirmDialog("Delete workout?", "It will be removed from history on this device.", "Delete", onConfirm = {
            scope.launch {
                c.controller.dispatch(s.id, WorkoutCommand.DeleteSession).errorText()?.let(::say) ?: nav.back()
            }
        }, onDismiss = { deletingSession = false })
    }
}
