@file:OptIn(ExperimentalLayoutApi::class)

package app.repulse.mobile.ui

import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.relocation.BringIntoViewRequester
import androidx.compose.foundation.relocation.bringIntoViewRequester
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.selection.selectable
import androidx.compose.foundation.selection.selectableGroup
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Check
import androidx.compose.material3.Button
import androidx.compose.material3.Card
import androidx.compose.material3.FilledTonalButton
import androidx.compose.material3.FilterChip
import androidx.compose.material3.FilterChipDefaults
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.RadioButton
import androidx.compose.material3.SnackbarDuration
import androidx.compose.material3.SnackbarHostState
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import app.repulse.core.model.progress
import app.repulse.core.model.restSecFor
import app.repulse.core.model.BodyArea
import app.repulse.core.model.Exercise
import app.repulse.core.model.ExerciseId
import app.repulse.core.model.ExerciseKind
import app.repulse.core.model.Measurement
import app.repulse.core.model.Muscles
import app.repulse.core.model.Pr3000Station
import app.repulse.core.model.PresetResult
import app.repulse.core.model.RodId
import app.repulse.core.model.RodInventory
import app.repulse.core.model.RodMath
import app.repulse.core.model.RodSelection
import app.repulse.core.model.Seed
import app.repulse.core.model.SessionStatus
import app.repulse.core.model.SetEntry
import app.repulse.core.model.SetId
import app.repulse.core.model.Side
import app.repulse.core.model.formatDuration
import app.repulse.core.workout.ActiveTime
import app.repulse.core.workout.RestPolicy
import app.repulse.core.workout.Outcome
import app.repulse.core.workout.UserSettings
import app.repulse.core.workout.WorkoutCommand
import kotlinx.coroutines.launch

@OptIn(ExperimentalFoundationApi::class)
@Composable
fun Pr3000Screen(nav: Navigator) {
    val c = LocalContainer.current
    val scope = rememberCoroutineScope()
    val snackbar = remember { SnackbarHostState() }
    fun say(msg: String) { scope.launch { snackbar.currentSnackbarData?.dismiss(); snackbar.showSnackbar(msg, withDismissAction = true, duration = SnackbarDuration.Short) } }

    val active by c.active.collectAsStateWithLifecycle()
    val watchPulse by c.lastPhoneHeartRate.collectAsStateWithLifecycle()
    val exercises by c.exercises.collectAsStateWithLifecycle()
    val inventory by c.inventory.collectAsStateWithLifecycle()
    val presets by c.presets.collectAsStateWithLifecycle()
    val settings by c.userSettings.collectAsStateWithLifecycle()

    val rodRequester = remember { BringIntoViewRequester() }
    var exerciseKey by rememberSaveable { mutableStateOf<String?>(null) }
    var stationKey by rememberSaveable { mutableStateOf<String?>(null) }
    var exerciseSearch by rememberSaveable { mutableStateOf("") }
    var view by rememberSaveable { mutableStateOf(VIEW_MACHINE) }
    var areaKey by rememberSaveable { mutableStateOf<String?>(null) }
    var rodKeys by rememberSaveable { mutableStateOf(listOf<String>()) }
    var reps by rememberSaveable { mutableStateOf("") }
    var editing by remember { mutableStateOf<SetEntry?>(null) }
    var deleting by remember { mutableStateOf<SetEntry?>(null) }
    var feedback by remember { mutableStateOf<LoggedSet?>(null) }

    val byId = remember(exercises) { exercises.associateBy { it.id } }
    val machine = exercises.filter { it.station != null }
    val offMachine = buildList {
        addAll(listOfNotNull(byId[Seed.Ids.WALL_PUSH_UP], byId[Seed.Ids.PUSH_UP]))
        addAll(active?.exercises.orEmpty().mapNotNull { byId[it.exerciseId] }.filter { it.station == null })
    }.distinctBy { it.id }
    val exercise = exerciseKey?.let { byId[ExerciseId(it)] }
    val station = stationKey?.let { runCatching { Pr3000Station.valueOf(it) }.getOrNull() }
    val selection = RodSelection(rodKeys.map { RodId(it) }.toSet())
    fun setSelection(s: RodSelection) { rodKeys = s.rodIds.map { it.value } }

    var presetSession by rememberSaveable { mutableStateOf<String?>(null) }
    LaunchedEffect(active?.id, presets, inventory) {
        val session = active ?: return@LaunchedEffect
        if (session.routineId != Seed.Ids.PR3000_80_ROUTINE || session.liveSets.isNotEmpty() ||
            presetSession == session.id.value || inventory.active(Side.LEFT).isEmpty() ||
            inventory.active(Side.RIGHT).isEmpty()
        ) return@LaunchedEffect
        val preset = presets.firstOrNull { it.id == Seed.Ids.PRESET_50_30 } ?: return@LaunchedEffect
        presetSession = session.id.value
        if (selection.rodIds.isEmpty()) {
            val result = RodMath.applyPreset(preset, inventory)
            if (result is PresetResult.Applied) setSelection(result.selection)
        }
    }

    // Follow the session's current exercise when it changes (routine order, other screens).
    LaunchedEffect(active?.currentExerciseId) {
        active?.currentExerciseId?.let { id ->
            exerciseKey = id.value
            stationKey = byId[id]?.station?.name
            // Pre-fill reps from this exercise's target, if it has one.
            active?.exercises?.firstOrNull { it.exerciseId == id }?.targetReps?.let { reps = it.toString() }
        }
    }

    val lastUsed by produceState<app.repulse.core.model.RodLoad?>(null, exercise?.id, active?.revision) {
        value = exercise?.takeIf { it.kind == ExerciseKind.ROD_MACHINE }?.let { c.sessions.lastRodLoad(it.id) }
    }

    fun choose(e: Exercise) {
        exerciseKey = e.id.value
        stationKey = e.station?.name
        active?.let { s -> scope.launch { c.controller.dispatch(s.id, WorkoutCommand.AddExercise(e.id)).errorText()?.let(::say) } }
    }

    fun selectStation(next: Pr3000Station) {
        stationKey = next.name
        if (exercise?.station != next) exerciseKey = null
    }

    fun record() {
        val e = exercise ?: return say("Choose an exercise first.")
        val rods = if (e.kind == ExerciseKind.ROD_MACHINE) {
            val invalid = RodMath.invalid(selection, inventory)
            if (invalid.isNotEmpty()) {
                setSelection(RodSelection(selection.rodIds - invalid))
                return say("Some selected rods were retired. Check your selection.")
            }
            RodMath.snapshot(selection, inventory)
        } else null
        val m = Measurement(reps = reps.toIntOrNull(), rods = rods)
        val earlier = active?.setsFor(e.id).orEmpty().map { it.measurement }
        val previousBest = c.insights.value?.bests?.firstOrNull { it.exerciseId == e.id }
        val used = selection
        scope.launch {
            val session = active ?: c.controller.start("Bowflex PR3000", null, listOf(e.id))
            val outcome = c.controller.dispatch(session.id, WorkoutCommand.AddSet(SetId(c.controller.newSetId()), e.id, m))
            val error = outcome.errorText()
            if (error != null) {
                say(error)
            } else {
                // Only a new record gets a banner; otherwise the new set just appears in the list.
                recordMessage(e, m, previousBest, earlier)?.let(::say)
                if (settings.autoStartRest) c.controller.dispatch(session.id, WorkoutCommand.StartRest(session.restSecFor(e.id, 30)))
                feedback = LoggedSet(e, m, if (e.kind == ExerciseKind.ROD_MACHINE) used else null)
            }
        }
    }

    RepulseScaffold(title = "Bowflex PR3000", onBack = { nav.back() }, snackbar = snackbar) {
        val sample = watchPulse?.takeIf { it.first == active?.id?.value }?.second
        val bpm = app.repulse.core.model.HeartRate.current(sample, java.time.Instant.now())
        if (bpm != null) StatTile(bpm.toString(), "bpm", "Watch heart rate", Modifier.fillMaxWidth())
        // Session status.
        Card(Modifier.fillMaxWidth()) {
            Column(Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                val s = active
                if (s == null) {
                    Text("No workout running", style = MaterialTheme.typography.titleMedium)
                    Button(
                        onClick = { scope.launch { c.controller.startRoutine(Seed.Ids.PR3000_ROUTINE) } },
                        modifier = Modifier.fillMaxWidth(),
                    ) { Text("Start saved routine") }
                    Hint("Or choose a station and exercise below. The workout starts when you record the first set.")
                } else {
                    rememberTicker(1000)
                    Text(s.title, style = MaterialTheme.typography.titleMedium)
                    Text(
                        (if (s.status == SessionStatus.PAUSED) "Paused" else "Active") +
                            " · ${formatDuration(ActiveTime.elapsedMs(s.clock, c.clock) / 1000)} · ${s.liveSets.size} sets",
                    )
                    if (s.exercises.isNotEmpty()) {
                        FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                            s.exercises.forEachIndexed { i, se ->
                                val e = byId[se.exerciseId] ?: return@forEachIndexed
                                val count = s.setsFor(se.exerciseId).size
                                val current = i == s.currentIndex
                                FilterChip(
                                    selected = current,
                                    onClick = { choose(e) },
                                    label = { Text("${i + 1}. ${e.name}" + if (count > 0) " ($count)" else if (se.skipped) " (skipped)" else "") },
                                    leadingIcon = if (current) {
                                        { Icon(Icons.Filled.Check, null, Modifier.size(FilterChipDefaults.IconSize)) }
                                    } else null,
                                )
                            }
                        }
                    }
                    FilledTonalButton(onClick = { nav.go(Routes.WORKOUT) }) { Text("Workout overview & finish") }
                }
            }
        }

        // Choose by machine, body area or list: same actions, three presentations.
        FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            FilterChip(selected = view == VIEW_MACHINE, onClick = { view = VIEW_MACHINE }, label = { Text("Machine view") })
            FilterChip(
                selected = view == VIEW_AREA,
                onClick = {
                    view = VIEW_AREA
                    // Open on an area so the wheel shows right away: the current exercise's, else Chest.
                    if (areaKey == null) areaKey = (exercise?.let { Muscles.areasOf(it.id).firstOrNull() } ?: BodyArea.CHEST).name
                },
                label = { Text("By body area") },
            )
            FilterChip(selected = view == VIEW_LIST, onClick = { view = VIEW_LIST }, label = { Text("Exercise list") })
        }

        if (view == VIEW_AREA) {
            val area = areaKey?.let { runCatching { BodyArea.valueOf(it) }.getOrNull() } ?: BodyArea.CHEST
            FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                for (a in BodyArea.entries) {
                    FilterChip(
                        selected = a == area,
                        onClick = { areaKey = a.name },
                        label = { Text(a.title) },
                        leadingIcon = if (a == area) {
                            { Icon(Icons.Filled.Check, null, Modifier.size(FilterChipDefaults.IconSize)) }
                        } else null,
                    )
                }
            }
            val here = (machine + offMachine).distinctBy { it.id }.filter { area in Muscles.areasOf(it.id) }
            if (here.isEmpty()) {
                Hint("No ${area.title.lowercase()} exercises yet.")
            } else {
                // Scroll wheel of this area's exercises; the one in the middle is chosen.
                Panel {
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Text("${area.title} exercise", style = MaterialTheme.typography.titleSmall, modifier = Modifier.weight(1f))
                        Tag(exercise?.takeIf { area in Muscles.areasOf(it.id) }?.name ?: "Scroll to choose", accent = true)
                    }
                    androidx.compose.runtime.key(area) {
                        ExerciseWheel(here, exercise?.id, onSelect = ::choose)
                    }
                    exercise?.takeIf { e -> here.any { it.id == e.id } }?.let { e ->
                        val where = e.station?.let { "${stationNumber(it)}. ${it.title}" } ?: kindLabel(e)
                        val also = (Muscles.areasOf(e.id) - area).joinToString { it.title }
                        Hint(if (also.isEmpty()) where else "$where · also works $also")
                    }
                }
            }
        } else if (view == VIEW_MACHINE) {
            val rest = active?.rest
            val resting = if (rest == null) false else {
                val tick = rememberTicker()
                remember(rest, tick) { !RestPolicy.isDue(rest, c.clock) }
            }
            val moving = active?.status == SessionStatus.ACTIVE && !resting && exercise?.station != null
            Pr3000Schematic(
                selected = station,
                floorSeated = exercise?.id == Seed.Ids.FLOOR_SEATED_ROW,
                moving = moving,
                rodsBySide = Side.entries.associateWith { side -> inventory.active(side).sortedByDescending { it.nominalLb } },
                selectedRods = if (exercise?.kind == ExerciseKind.ROD_MACHINE) selection.rodIds else emptySet(),
                onToggleRod = { setSelection(selection.toggle(it)) },
                onSelect = ::selectStation,
                onRods = if (exercise?.kind == ExerciseKind.ROD_MACHINE) {
                    { scope.launch { rodRequester.bringIntoView() } }
                } else null,
            )
            if (exercise?.kind == ExerciseKind.ROD_MACHINE) Hint("Tap a rod cap to toggle it. Rod banks shows each rating and both totals.")
            if (moving) Hint("Tempo preview · follow your own pace")
            if (station != null) {
                SectionTitle("${station.title} exercises")
                val here = machine.filter { it.station == station }
                if (here.isEmpty()) Hint("No exercises at this station yet. Add one under Exercises.")
                Column(Modifier.selectableGroup()) {
                    for (e in here) SelectRow(e.id == exercise?.id, e.name, e.manualName?.let { "Manual: $it" }, onClick = { choose(e) })
                }
            }
            SectionTitle("Off the machine")
            Column(Modifier.selectableGroup()) {
                for (e in offMachine) SelectRow(e.id == exercise?.id, e.name, kindLabel(e), onClick = { choose(e) })
            }
        } else {
            OutlinedTextField(
                value = exerciseSearch,
                onValueChange = { exerciseSearch = it },
                label = { Text("Search exercises") },
                singleLine = true,
                modifier = Modifier.fillMaxWidth(),
            )
            val query = exerciseSearch.trim()
            fun matches(e: Exercise): Boolean =
                e.name.contains(query, ignoreCase = true) ||
                    e.manualName?.contains(query, ignoreCase = true) == true ||
                    (e.id == Seed.Ids.FLOOR_SEATED_ROW && "floor row".contains(query, ignoreCase = true))
            val matchingMachine = machine.filter(::matches)
            val matchingOffMachine = offMachine.filter(::matches)
            if (matchingMachine.isEmpty() && matchingOffMachine.isEmpty()) Hint("No matching exercises.")
            for (s in Pr3000Station.entries) {
                val here = matchingMachine.filter { it.station == s }
                if (here.isEmpty()) continue
                SectionTitle("${stationNumber(s)}. ${s.title}")
                Column(Modifier.selectableGroup()) {
                    for (e in here) SelectRow(e.id == exercise?.id, e.name, e.manualName?.let { "Manual: $it" }, onClick = { choose(e) })
                }
            }
            if (matchingOffMachine.isNotEmpty()) SectionTitle("Off the machine")
            Column(Modifier.selectableGroup()) {
                for (e in matchingOffMachine) SelectRow(e.id == exercise?.id, e.name, kindLabel(e), onClick = { choose(e) })
            }
        }

        // Current exercise and set entry.
        if (exercise != null) {
            Panel(highlight = true) {
                Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                    Eyebrow(kindLabel(exercise), accent = true)
                    Text(exercise.name, style = MaterialTheme.typography.headlineSmall, modifier = Modifier.semantics { heading() })
                    TagRow(app.repulse.core.model.Muscles.of(exercise.id).map { it.title }, accent = true)
                    active?.let { s ->
                        val index = s.exercises.indexOfFirst { it.exerciseId == exercise.id }
                        if (index >= 0) {
                            val se = s.exercises[index]
                            SetProgressRow(s.progress(index)!!, se.targetReps)
                            TargetsEditor(se, settings.defaultRestSec) { sets, r, rest ->
                                scope.launch { c.controller.dispatch(s.id, WorkoutCommand.SetTargets(index, sets, r, rest)).errorText()?.let(::say) }
                                if (r != null && r != se.targetReps) reps = r.toString()
                            }
                        }
                    }
                    if (exercise.id == Seed.Ids.FLOOR_SEATED_ROW) {
                        Text("Position: seated on the floor", style = MaterialTheme.typography.labelLarge)
                    }
                    exercise.stationNote?.let { Hint(it) }
                    if (exercise.station != null && !exercise.stationVerified) Hint("Station not confirmed in the manual text.")
                }
            }
            if (exercise.kind == ExerciseKind.ROD_MACHINE) {
                val left = RodMath.nominalLb(selection, inventory, Side.LEFT)
                val right = RodMath.nominalLb(selection, inventory, Side.RIGHT)
                Text("Left $left · Right $right lb nominal", style = MaterialTheme.typography.titleSmall)
                OutlinedButton(onClick = { scope.launch { rodRequester.bringIntoView() } }) { Text("Adjust rods") }
            } else if (exercise.kind != ExerciseKind.BODYWEIGHT) {
                Hint("${exercise.kind.title} sets are logged on the workout screen.")
            }
            if (exercise.kind == ExerciseKind.ROD_MACHINE || exercise.kind == ExerciseKind.BODYWEIGHT) {
                NumberStepper("Reps", reps, { reps = it })
                Button(
                    onClick = ::record,
                    enabled = active?.status != SessionStatus.PAUSED,
                    modifier = Modifier.fillMaxWidth().heightIn(min = 56.dp),
                ) { Text("End set" + (reps.toIntOrNull()?.let { " · $it reps" } ?: "")) }
                if (active?.status == SessionStatus.PAUSED) Hint("Resume the workout to record sets.")
            } else {
                OutlinedButton(onClick = { nav.go(Routes.WORKOUT) }) { Text("Open workout screen") }
            }

            active?.let { RestCard(it, ::say) }
            if (exercise.kind == ExerciseKind.ROD_MACHINE) {
                Column(Modifier.bringIntoViewRequester(rodRequester)) {
                    RodBanks(inventory, selection, ::setSelection, presets, lastUsed, exercise.name, ::say)
                }
            }
            active?.let { s ->
                SectionTitle("This workout: ${exercise.name}")
                SetList(s.setsFor(exercise.id), onEdit = { editing = it }, onDelete = { deleting = it })
            }
        } else {
            Hint(
                when {
                    view == VIEW_MACHINE && station == null -> "Choose a station, then an exercise."
                    else -> "Choose an exercise to record a set."
                },
            )
        }
    }

    // After each set: how was it, and what to do next (fills in the next set's rods and reps).
    feedback?.let { logged ->
        SetFeedbackDialog(logged, inventory, onApply = { next ->
            next.rods?.let(::setSelection)
            next.reps?.let { reps = it.toString() }
        }, onDismiss = { feedback = null })
    }
        editing?.let { set ->
        val e = byId[set.exerciseId]
        val s = active
        if (e != null && s != null) {
            EditSetDialog(set, e, settings, RodMath.snapshot(selection, inventory), onDismiss = { editing = null }) { m ->
                scope.launch {
                    val o = c.controller.dispatch(s.id, WorkoutCommand.AmendSet(set.id, m))
                    o.errorText()?.let(::say) ?: run { editing = null }
                }
            }
        }
    }
    deleting?.let { set ->
        val s = active
        if (s != null) {
            ConfirmDialog("Delete set?", describe(set.measurement), "Delete", onConfirm = {
                scope.launch { c.controller.dispatch(s.id, WorkoutCommand.DeleteSet(set.id)).errorText()?.let(::say) }
            }, onDismiss = { deleting = null })
        }
    }
}

private const val VIEW_MACHINE = "machine"
private const val VIEW_AREA = "area"
private const val VIEW_LIST = "list"

@Composable
fun SelectRow(selected: Boolean, title: String, subtitle: String?, onClick: () -> Unit) {
    Row(
        Modifier
            .fillMaxWidth()
            .heightIn(min = 48.dp)
            .selectable(selected = selected, onClick = onClick, role = Role.RadioButton)
            .padding(vertical = 4.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        RadioButton(selected = selected, onClick = null)
        Column(Modifier.padding(start = 8.dp)) {
            Text(title, style = if (selected) MaterialTheme.typography.titleSmall else MaterialTheme.typography.bodyLarge)
            subtitle?.let { Hint(it) }
        }
    }
}
