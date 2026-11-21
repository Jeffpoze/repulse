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
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.Card
import androidx.compose.material3.FilterChip
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.SnackbarHostState
import androidx.compose.material3.Switch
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
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import app.repulse.core.model.Exercise
import app.repulse.core.model.ExerciseId
import app.repulse.core.model.ExerciseKind
import app.repulse.core.model.Limits
import app.repulse.core.model.Pr3000Station
import app.repulse.core.model.RodInventory
import app.repulse.core.model.Routine
import app.repulse.core.model.RoutineEntry
import app.repulse.core.model.RoutineId
import app.repulse.core.model.Side
import app.repulse.core.model.WeightUnit
import app.repulse.core.workout.UserSettings
import kotlinx.coroutines.launch
import java.util.UUID

@Composable
fun EquipmentScreen(nav: Navigator) {
    val c = LocalContainer.current
    val scope = rememberCoroutineScope()
    val snackbar = remember { SnackbarHostState() }
    val inventory by c.equipment.observeInventory().collectAsStateWithLifecycle(initialValue = RodInventory(emptyList()))
    val presets by c.equipment.observePresets().collectAsStateWithLifecycle(initialValue = emptyList())
    val settings by c.settings.observe().collectAsStateWithLifecycle(initialValue = UserSettings())
    var newSide by rememberSaveable { mutableStateOf(Side.LEFT) }
    var newLb by rememberSaveable { mutableStateOf("") }
    var restText by rememberSaveable { mutableStateOf("") }
    LaunchedEffect(settings.defaultRestSec) { restText = settings.defaultRestSec.toString() }

    RepulseScaffold(title = "Power Rods & settings", onBack = { nav.back() }, snackbar = snackbar) {
        SectionTitle("Your Power Rods")
        Hint("Stock PR3000 per side: 5, 10, 10, 30 and 50 lb (owner's manual, p. 8). Edit this to match the rods you actually have. Recorded sets keep their original rods.")
        Hint(ORIENTATION_NOTE)
        for (side in Side.entries) {
            Card(Modifier.fillMaxWidth()) {
                Column(Modifier.padding(12.dp)) {
                    Text("${side.label} side", style = MaterialTheme.typography.titleSmall)
                    val rods = inventory.rods.filter { it.side == side }.sortedBy { it.position }
                    for (rod in rods) {
                        Row(Modifier.fillMaxWidth().heightIn(min = 48.dp), verticalAlignment = Alignment.CenterVertically) {
                            Text(inventory.label(rod) + if (rod.retired) " (retired)" else "", Modifier.weight(1f))
                            TextButton(onClick = { scope.launch { c.equipment.setRetired(rod.id, !rod.retired) } }) {
                                Text(if (rod.retired) "Restore" else "Retire")
                            }
                        }
                    }
                }
            }
        }
        SectionTitle("Add a rod")
        FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            for (side in Side.entries) FilterChip(selected = newSide == side, onClick = { newSide = side }, label = { Text(side.label) })
        }
        Row(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalAlignment = Alignment.CenterVertically) {
            OutlinedTextField(
                value = newLb, onValueChange = { v -> newLb = v.filter { it.isDigit() }.take(4) },
                label = { Text("Rating (lb)") }, singleLine = true,
                keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number), modifier = Modifier.weight(1f),
            )
            Button(onClick = {
                val lb = newLb.toIntOrNull()
                if (lb == null || lb !in 1..1000) {
                    scope.launch { snackbar.showSnackbar("Enter a rating from 1 to 1000 lb.") }
                } else {
                    scope.launch {
                        c.equipment.addRod(newSide, lb)
                        newLb = ""
                        snackbar.showSnackbar("Added a $lb lb rod on the ${newSide.label.lowercase()} side.")
                    }
                }
            }) { Text("Add") }
        }

        SectionTitle("Presets")
        for (p in presets) Text("${p.name}: ${p.describe()}")
        Hint("Presets check your active rods before applying.")

        HorizontalDivider()
        SectionTitle("Settings")
        Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            OutlinedTextField(
                value = restText, onValueChange = { v -> restText = v.filter { it.isDigit() }.take(4) },
                label = { Text("Default rest (seconds)") }, singleLine = true,
                keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number), modifier = Modifier.weight(1f),
            )
            Button(onClick = {
                val sec = restText.toIntOrNull()
                if (sec == null || sec !in Limits.MIN_REST_SEC..Limits.MAX_REST_SEC) {
                    scope.launch { snackbar.showSnackbar("Rest must be ${Limits.MIN_REST_SEC}–${Limits.MAX_REST_SEC} seconds.") }
                } else scope.launch { c.settings.update { it.copy(defaultRestSec = sec) }; snackbar.showSnackbar("Saved.") }
            }) { Text("Save") }
        }
        Row(Modifier.fillMaxWidth().heightIn(min = 48.dp), verticalAlignment = Alignment.CenterVertically) {
            Text("Start rest automatically after each set", Modifier.weight(1f))
            Switch(checked = settings.autoStartRest, onCheckedChange = { on -> scope.launch { c.settings.update { it.copy(autoStartRest = on) } } })
        }
        Text("Default weight unit")
        FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            for (u in WeightUnit.entries) FilterChip(
                selected = settings.weightUnit == u,
                onClick = { scope.launch { c.settings.update { it.copy(weightUnit = u) } } },
                label = { Text(u.symbol) },
            )
        }
        Hint("REPULSE stores data only on this device. It has no account, analytics or cloud backup, and is excluded from Android backup. Uninstalling deletes your history.")
    }
}

@Composable
fun RoutinesScreen(nav: Navigator) {
    val c = LocalContainer.current
    val scope = rememberCoroutineScope()
    val routines by c.catalog.observeRoutines().collectAsStateWithLifecycle(initialValue = emptyList())
    val active by c.controller.active.collectAsStateWithLifecycle(initialValue = null)
    RepulseScaffold(title = "Routines", onBack = { nav.back() }) {
        for (r in routines) {
            Card(Modifier.fillMaxWidth()) {
                Column(Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(4.dp)) {
                    Text(r.name, style = MaterialTheme.typography.titleMedium)
                    Hint("${r.entries.size} exercises")
                    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        Button(enabled = active == null, onClick = {
                            scope.launch {
                                c.controller.startRoutine(r.id)
                                nav.go(if (r.id == app.repulse.core.model.Seed.Ids.PR3000_ROUTINE) Routes.PR3000 else Routes.WORKOUT)
                            }
                        }) { Text("Start") }
                        OutlinedButton(onClick = { nav.go(Routes.routine(r.id)) }) { Text("Edit") }
                    }
                }
            }
        }
        if (active != null) Hint("Finish the current workout to start a routine.")
        OutlinedButton(onClick = { nav.go(Routes.NEW_ROUTINE) }, modifier = Modifier.fillMaxWidth()) { Text("New routine") }
    }
}

@Composable
fun RoutineEditScreen(nav: Navigator, id: RoutineId?) {
    val c = LocalContainer.current
    val scope = rememberCoroutineScope()
    val snackbar = remember { SnackbarHostState() }
    val exercises by c.catalog.observeExercises().collectAsStateWithLifecycle(initialValue = emptyList())
    val byId = remember(exercises) { exercises.associateBy { it.id } }
    var name by rememberSaveable { mutableStateOf("") }
    var entries by remember { mutableStateOf(listOf<RoutineEntry>()) }
    var loaded by remember { mutableStateOf(id == null) }
    var builtIn by remember { mutableStateOf(false) }
    var picking by remember { mutableStateOf(false) }
    var confirmArchive by remember { mutableStateOf(false) }

    LaunchedEffect(id) {
        if (id != null) {
            c.catalog.routine(id)?.let {
                name = it.name
                entries = it.entries
                builtIn = it.builtIn
            }
            loaded = true
        }
    }

    RepulseScaffold(title = if (id == null) "New routine" else "Edit routine", onBack = { nav.back() }, snackbar = snackbar) {
        if (!loaded) return@RepulseScaffold
        OutlinedTextField(value = name, onValueChange = { name = it.take(80) }, label = { Text("Name") }, singleLine = true, modifier = Modifier.fillMaxWidth())
        Hint("Targets are optional. Leave them blank until you decide on them.")
        entries.forEachIndexed { i, entry ->
            Card(Modifier.fillMaxWidth()) {
                Column(Modifier.padding(12.dp), verticalArrangement = Arrangement.spacedBy(4.dp)) {
                    Text("${i + 1}. ${byId[entry.exerciseId]?.name ?: entry.exerciseId.value}", style = MaterialTheme.typography.titleSmall)
                    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        OptionalIntField("Sets", entry.targetSets, Modifier.weight(1f)) { v -> entries = entries.toMutableList().also { it[i] = entry.copy(targetSets = v) } }
                        OptionalIntField("Reps", entry.targetReps, Modifier.weight(1f)) { v -> entries = entries.toMutableList().also { it[i] = entry.copy(targetReps = v) } }
                        OptionalIntField("Rest s", entry.restSec, Modifier.weight(1f)) { v -> entries = entries.toMutableList().also { it[i] = entry.copy(restSec = v) } }
                    }
                    FlowRow(horizontalArrangement = Arrangement.spacedBy(4.dp)) {
                        TextButton(enabled = i > 0, onClick = { entries = entries.toMutableList().apply { add(i - 1, removeAt(i)) } }) { Text("Up") }
                        TextButton(enabled = i < entries.lastIndex, onClick = { entries = entries.toMutableList().apply { add(i + 1, removeAt(i)) } }) { Text("Down") }
                        TextButton(onClick = { entries = entries.toMutableList().apply { removeAt(i) } }) { Text("Remove") }
                    }
                }
            }
        }
        OutlinedButton(onClick = { picking = true }) { Text("Add exercise") }
        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            Button(onClick = {
                if (name.isBlank()) {
                    scope.launch { snackbar.showSnackbar("Give the routine a name.") }
                } else {
                    scope.launch {
                        c.catalog.saveRoutine(Routine(id ?: RoutineId("routine.${UUID.randomUUID()}"), name.trim(), entries, builtIn))
                        nav.back()
                    }
                }
            }) { Text("Save") }
            if (id != null) OutlinedButton(onClick = { confirmArchive = true }) { Text("Delete routine") }
        }
    }
    if (picking) {
        ExercisePickerDialog(exercises, onPick = { e -> entries = entries + RoutineEntry(e.id); picking = false }, onDismiss = { picking = false })
    }
    if (confirmArchive && id != null) {
        ConfirmDialog("Delete routine?", "Past workouts are kept.", "Delete", onConfirm = {
            scope.launch { c.catalog.archiveRoutine(id); nav.back() }
        }, onDismiss = { confirmArchive = false })
    }
}

@Composable
private fun OptionalIntField(label: String, value: Int?, modifier: Modifier, onChange: (Int?) -> Unit) {
    OutlinedTextField(
        value = value?.toString().orEmpty(),
        onValueChange = { v -> onChange(v.filter { it.isDigit() }.take(4).toIntOrNull()?.takeIf { it > 0 }) },
        label = { Text(label) },
        singleLine = true,
        keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number),
        modifier = modifier,
    )
}

@Composable
fun CatalogScreen(nav: Navigator) {
    val c = LocalContainer.current
    val scope = rememberCoroutineScope()
    val exercises by c.catalog.observeExercises().collectAsStateWithLifecycle(initialValue = emptyList())
    var creating by remember { mutableStateOf(false) }
    var archiving by remember { mutableStateOf<Exercise?>(null) }
    RepulseScaffold(title = "Exercises", onBack = { nav.back() }) {
        OutlinedButton(onClick = { creating = true }, modifier = Modifier.fillMaxWidth()) { Text("New custom exercise") }
        for (kind in ExerciseKind.entries) {
            val list = exercises.filter { it.kind == kind }
            if (list.isEmpty()) continue
            SectionTitle(kind.title)
            for (e in list) {
                Row(Modifier.fillMaxWidth().heightIn(min = 48.dp), verticalAlignment = Alignment.CenterVertically) {
                    Column(Modifier.weight(1f)) {
                        Text(e.name)
                        Hint(listOfNotNull(e.station?.title, if (e.builtIn) "Built-in" else "Custom").joinToString(" · "))
                    }
                    if (!e.builtIn) TextButton(onClick = { archiving = e }) { Text("Archive") }
                }
            }
        }
    }
    if (creating) {
        NewExerciseDialog(onDismiss = { creating = false }) { e -> scope.launch { c.catalog.upsertExercise(e) }; creating = false }
    }
    archiving?.let { e ->
        ConfirmDialog("Archive ${e.name}?", "It disappears from pickers. Past sets keep it.", "Archive", onConfirm = {
            scope.launch { c.catalog.upsertExercise(e.copy(archived = true)) }
        }, onDismiss = { archiving = null })
    }
}

@Composable
private fun NewExerciseDialog(onDismiss: () -> Unit, onCreate: (Exercise) -> Unit) {
    var name by rememberSaveable { mutableStateOf("") }
    var kind by rememberSaveable { mutableStateOf(ExerciseKind.BODYWEIGHT) }
    var station by rememberSaveable { mutableStateOf<Pr3000Station?>(null) }
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text("New exercise") },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                OutlinedTextField(value = name, onValueChange = { name = it.take(60) }, label = { Text("Name") }, singleLine = true)
                Text("Measured as")
                FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    for (k in ExerciseKind.entries) FilterChip(selected = kind == k, onClick = { kind = k }, label = { Text(k.title) })
                }
                if (kind == ExerciseKind.ROD_MACHINE) {
                    Text("PR3000 station (optional)")
                    FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        for (s in Pr3000Station.entries) FilterChip(selected = station == s, onClick = { station = if (station == s) null else s }, label = { Text(s.title) })
                    }
                }
            }
        },
        confirmButton = {
            TextButton(enabled = name.isNotBlank(), onClick = {
                onCreate(
                    Exercise(
                        ExerciseId("ex.custom.${UUID.randomUUID()}"), name.trim(), kind,
                        station = if (kind == ExerciseKind.ROD_MACHINE) station else null,
                        stationNote = if (kind == ExerciseKind.ROD_MACHINE && station != null) "Custom exercise; station chosen by you." else null,
                    ),
                )
            }) { Text("Create") }
        },
        dismissButton = { TextButton(onClick = onDismiss) { Text("Cancel") } },
    )
}
