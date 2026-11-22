package app.repulse.mobile.ui

import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.animateContentSize
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Button
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.SnackbarDuration
import androidx.compose.material3.SnackbarHost
import androidx.compose.material3.SnackbarHostState
import androidx.compose.material3.Text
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
import androidx.compose.ui.draw.clip
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import app.repulse.core.activity.OutdoorActivity
import app.repulse.core.model.ExerciseKind
import app.repulse.core.model.SessionStatus
import app.repulse.core.model.SetEntry
import app.repulse.core.model.SetId
import app.repulse.core.model.formatNumber
import app.repulse.core.model.progress
import app.repulse.core.model.restSecFor
import app.repulse.core.workout.ActiveTime
import app.repulse.core.workout.WorkoutCommand
import kotlinx.coroutines.launch

/**
 * The live workout: big glanceable numbers on black, the set logger, and a floating timer pill
 * whose sheet holds End workout. Outdoor workouts show the cardio metrics instead of the logger.
 */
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
    val scheme = MaterialTheme.colorScheme

    var picking by remember { mutableStateOf(false) }
    var confirmFinish by remember { mutableStateOf(false) }
    var sheetOpen by rememberSaveable { mutableStateOf(false) }
    var editing by remember { mutableStateOf<SetEntry?>(null) }
    var deleting by remember { mutableStateOf<SetEntry?>(null) }

    val s = active
    if (s == null) {
        Column(Modifier.fillMaxSize().background(scheme.background).statusBarsPadding().padding(24.dp), verticalArrangement = Arrangement.spacedBy(16.dp)) {
            Text("No workout running", style = MaterialTheme.typography.headlineSmall)
            Button(onClick = { nav.tab(Routes.WORKOUT_CHOICES) }) { Text("Choose a workout") }
        }
        return
    }
    fun send(cmd: WorkoutCommand) = scope.launch { c.controller.dispatch(s.id, cmd).errorText()?.let(::say) }
    val paused = s.status == SessionStatus.PAUSED
    val glyph = when (outdoor) {
        OutdoorActivity.WALK -> Glyph.WALK
        OutdoorActivity.RUN -> Glyph.RUN
        OutdoorActivity.CYCLE -> Glyph.CYCLE
        // Same icon as the Workout tab card it was started from (push-ups, wall push-ups, PR3000…).
        null -> if (s.routineId != null && glyphForTitle(s.title) == Glyph.CUSTOM) Glyph.MACHINE else glyphForTitle(s.title)
    }
    val heart = liveHeartRate?.takeIf { it.first == s.id.value }?.second
    rememberTicker(1000)
    val bpm = app.repulse.core.model.HeartRate.current(heart, java.time.Instant.now())

    Box(Modifier.fillMaxSize().background(scheme.background)) {
        Column(
            Modifier.fillMaxSize().verticalScroll(rememberScrollState()).statusBarsPadding().imePadding(),
            horizontalAlignment = Alignment.CenterHorizontally,
        ) {
            Column(
                Modifier.widthIn(max = 720.dp).fillMaxWidth().padding(horizontal = 20.dp, vertical = 12.dp),
                verticalArrangement = Arrangement.spacedBy(22.dp),
            ) {
                // Top bar: activity glyph (back) and live heart rate.
                Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
                    Box(
                        Modifier.size(52.dp).clip(CircleShape).background(scheme.primaryContainer)
                            .pressable { nav.back() }.semantics { contentDescription = "Back" },
                        contentAlignment = Alignment.Center,
                    ) { GlyphIcon(glyph, scheme.primary, 28.dp) }
                    Column(Modifier.weight(1f).padding(start = 12.dp)) {
                        Text(s.title, style = MaterialTheme.typography.titleMedium)
                        Text(if (paused) "Paused" else "In progress", style = MaterialTheme.typography.labelMedium, color = if (paused) scheme.onSurfaceVariant else scheme.primary)
                    }
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        GlyphIcon(Glyph.HEART, if (bpm != null) scheme.error else scheme.onSurfaceVariant, 20.dp)
                        Text(" ${bpm ?: "—"}", style = NumberStyle.copy(fontSize = MaterialTheme.typography.titleLarge.fontSize))
                    }
                }

                LiveDashboard(s, byId)

                if (outdoor != null) {
                    CardioDashboard(outdoor, s, ActiveTime.elapsedMs(s.clock, c.clock) / 1_000, paused, { send(if (paused) WorkoutCommand.Resume else WorkoutCommand.Pause) }, { confirmFinish = true })
                } else {
                    StrengthLive(
                        s, byId, settings, paused, nav,
                        send = ::send, say = ::say,
                        onEdit = { editing = it }, onDelete = { deleting = it }, onAdd = { picking = true },
                    )
                }
                Spacer(Modifier.height(if (sheetOpen) 320.dp else 140.dp))
            }
        }

        SnackbarHost(snackbar, Modifier.align(Alignment.TopCenter).statusBarsPadding())

        TimerPill(
            elapsedMsAt = { ActiveTime.elapsedMs(s.clock, c.clock) },
            paused = paused,
            onPauseResume = { send(if (paused) WorkoutCommand.Resume else WorkoutCommand.Pause) },
            sheetOpen = sheetOpen,
            onToggleSheet = { sheetOpen = !sheetOpen },
            modifier = Modifier.align(Alignment.BottomCenter),
            sheet = {
                SheetAction("End workout", Glyph.CLOSE, { confirmFinish = true }, destructive = true)
                SheetAction(if (paused) "Resume" else "Pause", if (paused) Glyph.PLAY else Glyph.PAUSE, { send(if (paused) WorkoutCommand.Resume else WorkoutCommand.Pause) })
                if (outdoor == null) SheetAction("Add exercise", Glyph.PLUS, { picking = true; sheetOpen = false })
            },
        )
    }

    if (picking) {
        ExercisePickerDialog(exercises, onPick = { ex -> picking = false; send(WorkoutCommand.AddExercise(ex.id)) }, onDismiss = { picking = false })
    }
    if (confirmFinish) {
        ConfirmDialog(
            "End workout?",
            if (outdoor != null) "Save this outdoor workout to History?" else "${s.liveSets.size} sets recorded. You can still correct sets in History.",
            "End workout",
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

/** Strength view: current exercise with set dots and a huge rep count, then the logger. */
@Composable
private fun StrengthLive(
    s: app.repulse.core.model.WorkoutSession,
    byId: Map<app.repulse.core.model.ExerciseId, app.repulse.core.model.Exercise>,
    settings: app.repulse.core.workout.UserSettings,
    paused: Boolean,
    nav: Navigator,
    send: (WorkoutCommand) -> Unit,
    say: (String) -> Unit,
    onEdit: (SetEntry) -> Unit,
    onDelete: (SetEntry) -> Unit,
    onAdd: () -> Unit,
) {
    val c = LocalContainer.current
    val scope = rememberCoroutineScope()
    val scheme = MaterialTheme.colorScheme
    val e = s.currentExerciseId?.let { byId[it] }
    val index = s.currentIndex
    val se = s.exercises.getOrNull(index)

    // Sets, reps, calories and heart rate are on the live dashboard above.
    val weight by c.cardio.weight.collectAsStateWithLifecycle()
    val units by c.userSettings.collectAsStateWithLifecycle()
    var editWeight by remember { mutableStateOf(false) }
    weight?.let { kg ->
        val unit = units.weightUnit
        Hint(
            "Body weight ${app.repulse.core.model.formatNumber(kg / unit.toKg)} ${unit.symbol}" +
                if (c.cardio.hasManualWeight()) " · set by hand" else " · from NutriJournal",
        )
    }
    if (weight == null) {
        androidx.compose.material3.TextButton(onClick = { editWeight = true }) { Text("Set your weight to estimate calories") }
    }
    if (editWeight) {
        var draft by remember { mutableStateOf("") }
        val kg = draft.replace(',', '.').toDoubleOrNull()
        androidx.compose.material3.AlertDialog(
            onDismissRequest = { editWeight = false },
            title = { Text("Your weight") },
            text = {
                androidx.compose.material3.OutlinedTextField(
                    value = draft, onValueChange = { draft = it }, label = { Text("Weight in kg") }, singleLine = true,
                    keyboardOptions = androidx.compose.foundation.text.KeyboardOptions(keyboardType = androidx.compose.ui.text.input.KeyboardType.Decimal),
                )
            },
            confirmButton = {
                androidx.compose.material3.TextButton(enabled = kg != null && kg in 25.0..350.0, onClick = { c.cardio.setWeight(kg); editWeight = false }) { Text("Save") }
            },
            dismissButton = { androidx.compose.material3.TextButton(onClick = { editWeight = false }) { Text("Cancel") } },
        )
    }

    if (e == null || se == null) {
        Text("Add an exercise to start logging.", style = MaterialTheme.typography.bodyLarge, color = scheme.onSurfaceVariant)
        Button(onClick = onAdd) { Text("Add exercise") }
    } else {
        Column(
            Modifier.fillMaxWidth().clip(RoundedCornerShape(30.dp)).background(scheme.surfaceContainer).padding(20.dp).animateContentSize(),
            verticalArrangement = Arrangement.spacedBy(14.dp),
        ) {
            Text(e.name, style = MaterialTheme.typography.headlineSmall.copy(fontWeight = FontWeight.Bold), color = scheme.primary)
            SetProgressRow(s.progress(index)!!, se.targetReps)
            if (e.kind == ExerciseKind.ROD_MACHINE) {
                Text("Power Rod sets are logged on the machine screen, where you pick rods.", color = scheme.onSurfaceVariant)
                Button(onClick = { nav.go(Routes.PR3000) }, modifier = Modifier.fillMaxWidth().heightIn(min = 56.dp)) { Text("Open PR3000") }
            } else {
                val form = remember(e.id) { SetFormState(reps = se.targetReps?.toString().orEmpty(), weightUnit = settings.weightUnit) }
                var feedback by remember(e.id) { mutableStateOf<LoggedSet?>(null) }
                SetFields(e.kind, form)
                Button(
                    enabled = !paused,
                    modifier = Modifier.fillMaxWidth().heightIn(min = 60.dp),
                    onClick = {
                        val m = form.toMeasurement(e.kind, null)
                        val earlier = s.setsFor(e.id).map { it.measurement }
                        val previousBest = c.insights.value?.bests?.firstOrNull { it.exerciseId == e.id }
                        scope.launch {
                            val err = c.controller.dispatch(s.id, WorkoutCommand.AddSet(SetId(c.controller.newSetId()), e.id, m)).errorText()
                            if (err != null) say(err) else {
                                recordMessage(e, m, previousBest, earlier)?.let(say)
                                if (settings.autoStartRest && e.kind != ExerciseKind.CARDIO) {
                                    c.controller.dispatch(s.id, WorkoutCommand.StartRest(s.restSecFor(e.id, settings.defaultRestSec)))
                                }
                                if (e.kind != ExerciseKind.CARDIO) feedback = LoggedSet(e, m)
                            }
                        }
                    },
                ) {
                    // Logs the reps above as done, e.g. 10 of a planned 12; the next set starts from them.
                    Text("End set" + (form.reps.toIntOrNull()?.takeIf { e.kind.usesReps }?.let { " · $it reps" } ?: ""), style = MaterialTheme.typography.titleMedium)
                }
                feedback?.let { logged ->
                    SetFeedbackDialog(logged, null, onApply = { next ->
                        next.reps?.let { form.reps = it.toString() }
                        next.weight?.let { form.weight = app.repulse.core.model.formatNumber(it.value); form.weightUnit = it.unit }
                        next.durationSec?.let { form.minutes = (it / 60).toString(); form.seconds = (it % 60).toString() }
                    }, onDismiss = { feedback = null })
                }
            }
            TargetsEditor(se, settings.defaultRestSec) { sets, r, rest -> send(WorkoutCommand.SetTargets(index, sets, r, rest)) }
            SetList(s.setsFor(e.id), onEdit = onEdit, onDelete = onDelete)
        }
    }

    RestCard(s, say)

    if (s.exercises.size > 1) {
        Eyebrow("Up next")
        s.exercises.forEachIndexed { i, x ->
            val ex = byId[x.exerciseId]
            val current = i == s.currentIndex
            val bg by animateColorAsState(if (current) scheme.primaryContainer else scheme.surfaceContainer, label = "row")
            Row(
                Modifier.fillMaxWidth().clip(RoundedCornerShape(22.dp)).background(bg)
                    .pressable(role = Role.Tab) { send(WorkoutCommand.SelectExercise(i)) }
                    .padding(horizontal = 16.dp, vertical = 14.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Text("%02d".format(i + 1), style = NumberStyle.copy(fontSize = MaterialTheme.typography.titleMedium.fontSize), color = scheme.primary)
                Column(Modifier.weight(1f).padding(start = 14.dp)) {
                    Text(ex?.name ?: x.exerciseId.value, style = MaterialTheme.typography.titleMedium)
                    val p = s.progress(i)!!
                    Text(
                        listOfNotNull(p.target?.let { "${p.done}/$it sets" } ?: "${p.done} sets", if (x.skipped) "skipped" else null).joinToString(" · "),
                        style = MaterialTheme.typography.labelMedium, color = scheme.onSurfaceVariant,
                    )
                }
                androidx.compose.material3.TextButton(onClick = { send(WorkoutCommand.SetSkipped(i, !x.skipped)) }) { Text(if (x.skipped) "Unskip" else "Skip") }
            }
        }
    }
    val volume = s.liveSets.sumOf { (it.measurement.reps ?: 0) * (it.measurement.weight?.value ?: 0.0) }
    if (volume > 0) Text("Free-weight volume ${formatNumber(volume)}", color = scheme.onSurfaceVariant)
}
