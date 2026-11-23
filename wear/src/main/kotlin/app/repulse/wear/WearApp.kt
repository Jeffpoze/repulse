package app.repulse.wear

import kotlin.math.roundToInt
import app.repulse.core.activity.preferMeasured
import android.Manifest
import app.repulse.core.activity.CardioTracking
import app.repulse.core.activity.OutdoorActivity
import app.repulse.core.activity.WalkPrompts
import app.repulse.core.activity.walkingCalories
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.sp
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.runtime.produceState
import androidx.compose.ui.platform.LocalContext
import app.repulse.core.model.progress
import app.repulse.core.model.restSecFor
import app.repulse.core.model.HeartRate
import app.repulse.core.model.HeartRateSummary
import app.repulse.core.model.SessionId
import java.time.Instant
import androidx.compose.foundation.focusable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.size
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.MutableState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.runtime.staticCompositionLocalOf
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.input.rotary.onRotaryScrollEvent
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.wear.compose.foundation.lazy.ScalingLazyColumn
import androidx.wear.compose.foundation.lazy.ScalingLazyListScope
import androidx.wear.compose.foundation.lazy.rememberScalingLazyListState
import androidx.wear.compose.material.Button
import androidx.wear.compose.material.ButtonDefaults
import androidx.wear.compose.material.Checkbox
import androidx.wear.compose.material.Chip
import androidx.wear.compose.material.ChipDefaults
import androidx.wear.compose.material.ListHeader
import androidx.wear.compose.material.MaterialTheme
import androidx.wear.compose.material.PositionIndicator
import androidx.wear.compose.material.Scaffold
import androidx.wear.compose.material.Text
import androidx.wear.compose.material.TimeText
import androidx.wear.compose.material.ToggleChip
import androidx.wear.compose.navigation.SwipeDismissableNavHost
import androidx.wear.compose.navigation.composable
import androidx.wear.compose.navigation.rememberSwipeDismissableNavController
import app.repulse.core.model.ExerciseKind
import app.repulse.core.model.Measurement
import app.repulse.core.model.MirrorPreview
import app.repulse.core.model.PresetResult
import app.repulse.core.model.RodId
import app.repulse.core.model.RodInventory
import app.repulse.core.model.RodLoad
import app.repulse.core.model.RodMath
import app.repulse.core.model.RodSelection
import app.repulse.core.model.Seed
import app.repulse.core.model.SessionStatus
import app.repulse.core.model.SetId
import app.repulse.core.model.Side
import app.repulse.core.model.formatDuration
import app.repulse.core.workout.ActiveTime
import app.repulse.core.workout.Outcome
import app.repulse.core.workout.RestPolicy
import app.repulse.core.workout.UserSettings
import app.repulse.core.workout.WorkoutCommand
import app.repulse.core.workout.message
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch

val LocalWear = staticCompositionLocalOf<WearContainer> { error("No WearContainer") }

private object Dest {
    const val HOME = "home"
    const val WORKOUT = "workout"
    const val RODS = "rods"
    const val EXERCISES = "exercises"
    const val CATALOG = "catalog"
    const val FINISH = "finish"
    const val HISTORY = "history"
    const val SYNC = "sync"
    const val START = "start/{kind}"
    const val PHONE = "phone"
    fun start(kind: WatchStart) = "start/${kind.route}"
}

@Composable
fun WearApp() {
    val nav = rememberSwipeDismissableNavController()
    // Editing state shared by the workout and rod screens; saved across process recreation.
    val rods = rememberSaveable { mutableStateOf(listOf<String>()) }
    val reps = rememberSaveable { mutableStateOf(10) }
    val context = LocalContext.current
    val c = LocalWear.current
    val active by c.active.collectAsStateWithLifecycle()
    val phoneWorkout by c.sync.phoneWorkout.collectAsStateWithLifecycle()
    var heartPermissionGranted by remember { mutableStateOf(hasHeartRatePermission(context)) }
    val permissions = rememberLauncherForActivityResult(ActivityResultContracts.RequestMultiplePermissions()) { granted ->
        heartPermissionGranted = granted[heartRatePermission()] == true
        if (heartPermissionGranted && active != null) WorkoutService.ensureRunning(context)
    }
    // Activity recognition lets Health Services measure calories alongside heart rate.
    val askForHeartRate = { permissions.launch(arrayOf(heartRatePermission(), Manifest.permission.ACTIVITY_RECOGNITION, Manifest.permission.POST_NOTIFICATIONS)) }
    // Whenever a workout is open (including after the process was recreated), keep the service up.
    LaunchedEffect(active?.id) {
        if (active != null) {
            WorkoutService.ensureRunning(context)
            c.cardio.ensureRunning()
        }
    }
    var observingPhone by remember { mutableStateOf(false) }
    LaunchedEffect(phoneWorkout, active?.id, heartPermissionGranted) {
        if (active != null) {
            if (observingPhone) { c.heartRate.stop(); WorkoutService.ensureRunning(context) }
            observingPhone = false
        } else if (phoneWorkout != null && heartPermissionGranted) {
            val id = phoneWorkout ?: return@LaunchedEffect
            observingPhone = true
            c.heartRate.start(SessionId(id), phoneWorkout = true)
        } else if (observingPhone) {
            c.heartRate.stop()
            observingPhone = false
        }
    }
    // Watch-started workouts own their own Health Services session.
    LaunchedEffect(Unit) {
        c.sync.remoteStarts.collect {
            if (nav.currentDestination?.route != Dest.WORKOUT) nav.navigate(Dest.WORKOUT)
        }
    }

    SwipeDismissableNavHost(navController = nav, startDestination = Dest.HOME) {
        composable(Dest.HOME) {
            HomeScreen(
                onWorkout = {
                    if (!hasHeartRatePermission(context)) askForHeartRate()
                    nav.navigate(Dest.WORKOUT)
                },
                onHistory = { nav.navigate(Dest.HISTORY) },
                onEnablePhoneHeartRate = askForHeartRate,
                onSync = { nav.navigate(Dest.SYNC) },
                onStart = { kind -> nav.navigate(Dest.start(kind)) },
                onPhone = { nav.navigate(Dest.PHONE) },
            )
        }
        composable(Dest.START) { entry ->
            val kind = WatchStart.of(entry.arguments?.getString("kind")) ?: WatchStart.CUSTOM
            // Ask before Play, so Health Services starts the exercise with calories included. Asking
            // only when heart rate was missing skipped activity recognition after an upgrade.
            LaunchedEffect(Unit) { if (needsWorkoutPermissions(context)) askForHeartRate() }
            StartScreen(kind) {
                nav.navigate(Dest.WORKOUT) { popUpTo(Dest.HOME) }
            }
        }
        composable(Dest.WORKOUT) {
            WorkoutScreen(
                rods = rods, reps = reps,
                onEnableHeartRate = askForHeartRate,
                onRods = { nav.navigate(Dest.RODS) },
                onExercises = { nav.navigate(Dest.EXERCISES) },
                onFinish = { nav.navigate(Dest.FINISH) },
                onNoSession = { nav.popBackStack(Dest.HOME, inclusive = false) },
            )
        }
        composable(Dest.RODS) { RodScreen(rods, onDone = { nav.popBackStack() }) }
        composable(Dest.EXERCISES) { ExercisesScreen(onPicked = { nav.popBackStack() }, onCatalog = { nav.navigate(Dest.CATALOG) }) }
        composable(Dest.CATALOG) { CatalogScreen(onPicked = { nav.popBackStack(Dest.WORKOUT, inclusive = false) }) }
        composable(Dest.FINISH) { FinishScreen(onDone = { nav.popBackStack(Dest.HOME, inclusive = false) }, onCancel = { nav.popBackStack() }) }
        composable(Dest.HISTORY) { HistoryScreen() }
        composable(Dest.SYNC) { SyncScreen() }
        composable(Dest.PHONE) { PhoneWorkoutScreen(onClose = { nav.popBackStack() }) }
    }
}

@Composable
internal fun Screen(content: ScalingLazyListScope.() -> Unit) {
    val state = rememberScalingLazyListState()
    Scaffold(timeText = { TimeText() }, positionIndicator = { PositionIndicator(scalingLazyListState = state) }) {
        ScalingLazyColumn(state = state, modifier = Modifier.fillMaxWidth(), content = content)
    }
}

@Composable
internal fun ticker(periodMs: Long): Long {
    var t by remember { mutableLongStateOf(0L) }
    LaunchedEffect(periodMs) { while (true) { delay(periodMs); t++ } }
    return t
}

@Composable
private fun HomeScreen(onWorkout: () -> Unit, onHistory: () -> Unit, onSync: () -> Unit, onEnablePhoneHeartRate: () -> Unit, onStart: (WatchStart) -> Unit, onPhone: () -> Unit) {
    val phoneLive by LocalWear.current.sync.phoneLive.collectAsStateWithLifecycle()
    val syncStatus by LocalWear.current.sync.status.collectAsStateWithLifecycle()
    val c = LocalWear.current
    val scope = rememberCoroutineScope()
    val active by c.active.collectAsStateWithLifecycle()
    val bodyWeight by c.cardio.weight.collectAsStateWithLifecycle()
    val units by c.userSettings.collectAsStateWithLifecycle()
    val phoneSession by c.sync.phoneWorkout.collectAsStateWithLifecycle()
    val watchContext = LocalContext.current
    val prompts = c.cardio.walkPrompts
    val enabled by prompts.enabled.collectAsStateWithLifecycle()
    val promptStatus by prompts.status.collectAsStateWithLifecycle()
    val detectPermission = rememberLauncherForActivityResult(ActivityResultContracts.RequestMultiplePermissions()) { prompts.enable() }
    Screen {
        item { Text("Workout", fontSize = 18.sp, fontWeight = FontWeight.Bold, color = WearPalette.Mint) }
        val s = active
        if (s == null && phoneSession != null && !hasHeartRatePermission(watchContext)) {
            item { Chip(onClick = onEnablePhoneHeartRate, modifier = Modifier.fillMaxWidth(), label = { Text("Enable phone heart rate") }) }
        }
        if (s != null) {
            item { WatchActivityCard(glyphForTitle(s.title), s.title, "Resume workout", onWorkout, highlight = true) }
        } else {
            phoneLive?.let { p ->
                item { WatchActivityCard(glyphForTitle(p.title), p.title, if (p.paused) "On phone · paused" else "On phone · tap to control", onPhone, highlight = true) }
            }
            for (kind in WatchStart.entries) {
                item { WatchActivityCard(kind.glyph, kind.title, kind.subtitle, { onStart(kind) }) }
            }
        }
        item { WatchRow("History", "Past workouts", onHistory) }
        item {
            WatchRow(
                "Walk reminders", if (enabled) "On · tap to turn off" else "Off · tap to turn on",
                { if (enabled) prompts.disable() else detectPermission.launch(WalkPrompts.permissions()) },
                accent = enabled,
            )
        }
        promptStatus?.let { item { Text(it, textAlign = TextAlign.Center) } }
        syncChip(syncStatus, onSync)
        bodyWeight?.let { kg ->
            item {
                Text(
                    "Body weight ${formatWeight(kg, units.weightUnit)} · " + if (c.cardio.hasManualWeight()) "set on watch" else "from NutriJournal",
                    style = MaterialTheme.typography.caption2, textAlign = TextAlign.Center,
                )
            }
        }
        item { Text("Works offline. Syncs with your phone on home Wi-Fi.", style = MaterialTheme.typography.caption3, textAlign = TextAlign.Center) }
    }
}

@Composable
private fun WorkoutScreen(
    rods: MutableState<List<String>>,
    reps: MutableState<Int>,
    onEnableHeartRate: () -> Unit,
    onRods: () -> Unit,
    onExercises: () -> Unit,
    onFinish: () -> Unit,
    onNoSession: () -> Unit,
) {
    val c = LocalWear.current
    val scope = rememberCoroutineScope()
    val active by c.active.collectAsStateWithLifecycle()
    val exercises by c.exercises.collectAsStateWithLifecycle()
    val inventory by c.inventory.collectAsStateWithLifecycle()
    val settings by c.userSettings.collectAsStateWithLifecycle()
    var status by remember { mutableStateOf<String?>(null) }
    val focus = remember { FocusRequester() }
    var rotary by remember { mutableFloatStateOf(0f) }
    LaunchedEffect(active == null) {
        if (active != null) {
            delay(100)
            runCatching { focus.requestFocus() }
        }
    }
    // Pre-fill reps from the current exercise's target when the exercise changes.
    LaunchedEffect(active?.currentExerciseId) {
        active?.let { s -> s.exercises.getOrNull(s.currentIndex)?.targetReps?.let { reps.value = it } }
    }

    val s = active
    if (s == null) {
        // Never pop the back stack from here: the session can still be loading, and popping an
        // entry mid-transition crashes SwipeDismissableNavHost when the activity is destroyed.
        Screen {
            item { Text("No workout running", textAlign = TextAlign.Center) }
            item { Chip(onClick = onNoSession, modifier = Modifier.fillMaxWidth(), label = { Text("Home") }) }
        }
        return
    }
    LiveWorkoutPages(s, rods, reps, onEnableHeartRate, onRods, onExercises, onFinish)
}

@Composable
private fun RodScreen(rods: MutableState<List<String>>, onDone: () -> Unit) {
    val c = LocalWear.current
    val inventory by c.inventory.collectAsStateWithLifecycle()
    val presets by c.presets.collectAsStateWithLifecycle()
    val active by c.active.collectAsStateWithLifecycle()
    var side by rememberSaveable { mutableStateOf(Side.LEFT) }
    var message by remember { mutableStateOf<String?>(null) }
    var pendingMirror by remember { mutableStateOf<MirrorPreview?>(null) }
    var lastUsed by remember { mutableStateOf<RodLoad?>(null) }
    val exerciseId = active?.currentExerciseId
    LaunchedEffect(exerciseId) { lastUsed = exerciseId?.let { c.sessions.lastRodLoad(it) } }
    val selection = RodSelection(rods.value.map { RodId(it) }.toSet())
    fun set(sel: RodSelection) { rods.value = sel.rodIds.map { it.value } }

    Screen {
        item { ListHeader { Text("Rods: ${RodMath.snapshot(selection, inventory).summary()}", textAlign = TextAlign.Center) } }
        item {
            Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                for (sd in Side.entries) {
                    Chip(
                        onClick = { side = sd },
                        colors = if (side == sd) ChipDefaults.primaryChipColors() else ChipDefaults.secondaryChipColors(),
                        label = { Text((if (side == sd) "✓ " else "") + "${sd.short} ${RodMath.nominalLb(selection, inventory, sd)}") },
                    )
                }
            }
        }
        for (rod in inventory.active(side)) {
            item {
                val on = rod.id in selection
                ToggleChip(
                    checked = on,
                    onCheckedChange = { set(selection.toggle(rod.id)) },
                    label = { Text("${side.label} ${inventory.label(rod)}") },
                    toggleControl = { Checkbox(checked = on) },
                    modifier = Modifier.fillMaxWidth(),
                )
            }
        }
        pendingMirror?.let { p ->
            item { Text("${p.from.other.label} lacks ${p.missingLb.joinToString { "$it lb" }}", textAlign = TextAlign.Center) }
            item { Chip(onClick = { set(p.result); pendingMirror = null }, modifier = Modifier.fillMaxWidth(), label = { Text("Apply partial mirror") }) }
        }
        item {
            Chip(
                onClick = {
                    val p = RodMath.mirrorPreview(selection, inventory, side)
                    if (p.complete) set(p.result) else pendingMirror = p
                },
                modifier = Modifier.fillMaxWidth(), colors = ChipDefaults.secondaryChipColors(),
                label = { Text("Mirror ${side.short} → ${side.other.short}") },
            )
        }
        for (preset in presets) {
            item {
                Chip(
                    onClick = {
                        when (val r = RodMath.applyPreset(preset, inventory)) {
                            is PresetResult.Applied -> { set(r.selection); message = "Applied ${preset.name}" }
                            is PresetResult.Unavailable -> message = "Preset needs rods you don't have active"
                        }
                    },
                    modifier = Modifier.fillMaxWidth(), colors = ChipDefaults.secondaryChipColors(),
                    label = { Text(preset.name) }, secondaryLabel = { Text(preset.describe()) },
                )
            }
        }
        lastUsed?.let { load ->
            item {
                Chip(
                    onClick = { RodMath.fromLoad(load, inventory)?.let { set(it) } ?: run { message = "Last-used rods aren't all active" } },
                    modifier = Modifier.fillMaxWidth(), colors = ChipDefaults.secondaryChipColors(),
                    label = { Text("Use last") }, secondaryLabel = { Text(load.summary(), maxLines = 2) },
                )
            }
        }
        item { Chip(onClick = { set(RodMath.clear(selection, inventory, side)) }, modifier = Modifier.fillMaxWidth(), colors = ChipDefaults.secondaryChipColors(), label = { Text("Clear ${side.label.lowercase()}") }) }
        message?.let { m -> item { Text(m, style = MaterialTheme.typography.caption2, textAlign = TextAlign.Center) } }
        item { Chip(onClick = onDone, modifier = Modifier.fillMaxWidth(), label = { Text("Done") }) }
        item { Text("Sides as seated, facing away from the rods. Nominal ratings only.", style = MaterialTheme.typography.caption3, textAlign = TextAlign.Center) }
    }
}

@Composable
private fun ExercisesScreen(onPicked: () -> Unit, onCatalog: () -> Unit) {
    val c = LocalWear.current
    val scope = rememberCoroutineScope()
    val active by c.active.collectAsStateWithLifecycle()
    val exercises by c.exercises.collectAsStateWithLifecycle()
    val byId = exercises.associateBy { it.id }
    val s = active ?: return
    Screen {
        item { ListHeader { Text("Exercises") } }
        s.exercises.forEachIndexed { i, se ->
            item {
                Chip(
                    onClick = { scope.launch { c.controller.dispatch(s.id, WorkoutCommand.SelectExercise(i)); onPicked() } },
                    colors = if (i == s.currentIndex) ChipDefaults.primaryChipColors() else ChipDefaults.secondaryChipColors(),
                    modifier = Modifier.fillMaxWidth(),
                    label = { Text("${i + 1}. ${byId[se.exerciseId]?.name ?: "?"}", maxLines = 2) },
                    secondaryLabel = { Text("${s.setsFor(se.exerciseId).size} sets" + if (se.skipped) " · skipped" else "") },
                )
            }
        }
        if (s.currentIndex in s.exercises.indices) {
            item {
                val skipped = s.exercises[s.currentIndex].skipped
                Chip(
                    onClick = { scope.launch { c.controller.dispatch(s.id, WorkoutCommand.SetSkipped(s.currentIndex, !skipped)) } },
                    modifier = Modifier.fillMaxWidth(), colors = ChipDefaults.secondaryChipColors(),
                    label = { Text(if (skipped) "Unskip current" else "Skip current") },
                )
            }
        }
        item { Chip(onClick = onCatalog, modifier = Modifier.fillMaxWidth(), label = { Text("Add exercise") }) }
    }
}

@Composable
private fun CatalogScreen(onPicked: () -> Unit) {
    val c = LocalWear.current
    val scope = rememberCoroutineScope()
    val active by c.active.collectAsStateWithLifecycle()
    val exercises by c.exercises.collectAsStateWithLifecycle()
    val s = active ?: return
    Screen {
        item { ListHeader { Text("Add exercise") } }
        for (e in exercises.filter { it.kind.usesReps }) {
            item {
                Chip(
                    onClick = { scope.launch { c.controller.dispatch(s.id, WorkoutCommand.AddExercise(e.id)); onPicked() } },
                    modifier = Modifier.fillMaxWidth(), colors = ChipDefaults.secondaryChipColors(),
                    label = { Text(e.name, maxLines = 2) }, secondaryLabel = { Text(e.station?.title ?: e.kind.title) },
                )
            }
        }
    }
}

@Composable
private fun FinishScreen(onDone: () -> Unit, onCancel: () -> Unit) {
    val c = LocalWear.current
    val scope = rememberCoroutineScope()
    val active by c.active.collectAsStateWithLifecycle()
    val hr = heartRateSummary(active?.id, ticker(5000))
    Screen {
        item { ListHeader { Text("Finish workout?") } }
        item { Text("${active?.liveSets?.size ?: 0} sets recorded", textAlign = TextAlign.Center) }
        hr?.let { h -> item { Text("♥ avg ${h.avgBpm} · max ${h.maxBpm} bpm", textAlign = TextAlign.Center, style = MaterialTheme.typography.caption2) } }
        item {
            Chip(
                onClick = {
                    val s = active
                    scope.launch {
                        // Repeated finishes are no-ops in the engine, so a double tap is harmless.
                        if (s != null) c.cardio.finish(s)
                        c.sync.syncSoon()
                        onDone()
                    }
                },
                modifier = Modifier.fillMaxWidth(), label = { Text("Finish") },
            )
        }
        item { Chip(onClick = onCancel, modifier = Modifier.fillMaxWidth(), colors = ChipDefaults.secondaryChipColors(), label = { Text("Keep going") }) }
    }
}

@Composable
private fun HistoryScreen() {
    val c = LocalWear.current
    val rows by c.history.collectAsStateWithLifecycle()
    Screen {
        item { ListHeader { Text("History") } }
        if (rows.isEmpty()) item { Text("No finished workouts yet", textAlign = TextAlign.Center) }
        for (r in rows.take(30)) {
            item {
                val hr = heartRateSummary(r.id)
                Chip(
                    onClick = {}, enabled = false, modifier = Modifier.fillMaxWidth(), colors = ChipDefaults.secondaryChipColors(),
                    label = { Text(r.title, maxLines = 1) },
                    secondaryLabel = {
                        Text(
                            "${r.setCount} sets · ${r.startedAt.atZone(java.time.ZoneId.systemDefault()).toLocalDate()}" +
                                (hr?.let { " · ♥ ${it.avgBpm} avg" } ?: ""),
                            maxLines = 2,
                        )
                    },
                )
            }
        }
        item { Text("Edit history on the phone; changes sync back.", style = MaterialTheme.typography.caption3, textAlign = TextAlign.Center) }
    }
}

private val HeartCoral = androidx.compose.ui.graphics.Color(0xFFFF777A)

/** Live heart rate. A missing or stale reading shows "—", never 0. */
@Composable
private fun HeartRateItem(onEnable: () -> Unit) {
    val c = LocalWear.current
    val status by c.heartRate.status.collectAsStateWithLifecycle()
    val last by c.heartRate.last.collectAsStateWithLifecycle()
    ticker(1000)
    val bpm = HeartRate.current(last, Instant.now())
    when (val s = status) {
        HrStatus.NeedsPermission -> Chip(
            onClick = onEnable,
            modifier = Modifier.fillMaxWidth(),
            colors = ChipDefaults.secondaryChipColors(),
            label = { Text("♥ Enable heart rate") },
            secondaryLabel = { Text("Logging works without it") },
        )
        HrStatus.OtherAppTracking -> Text("♥ Another app is tracking a workout", style = MaterialTheme.typography.caption2, textAlign = TextAlign.Center)
        HrStatus.Unsupported -> Text("♥ Heart rate isn't available on this watch", style = MaterialTheme.typography.caption2, textAlign = TextAlign.Center)
        is HrStatus.Failed -> Text("♥ ${s.reason}", style = MaterialTheme.typography.caption2, textAlign = TextAlign.Center)
        else -> Row(
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(6.dp),
            modifier = Modifier.semantics { contentDescription = if (bpm != null) "Heart rate $bpm beats per minute" else "Heart rate measuring" },
        ) {
            Text("♥", color = HeartCoral, style = MaterialTheme.typography.title2)
            Text(bpm?.toString() ?: "—", style = MaterialTheme.typography.display3)
            Text(if (bpm != null) "bpm" else "measuring", style = MaterialTheme.typography.caption2)
        }
    }
}

@Composable
private fun heartRateSummary(id: SessionId?, refresh: Any? = null): HeartRateSummary? {
    val c = LocalWear.current
    val summary by produceState<HeartRateSummary?>(null, id, refresh) { value = id?.let { c.heartRates.summary(it) } }
    return summary
}

/** "Set 2 of 3 · 10 reps" for the current exercise, or a plain count without a target. */
private fun watchProgressLabel(s: app.repulse.core.model.WorkoutSession): String {
    val p = s.progress(s.currentIndex) ?: return "Choose an exercise"
    val se = s.exercises[s.currentIndex]
    val sets = when {
        p.target == null -> "${p.done} sets"
        p.complete -> "All ${p.target} sets done"
        else -> "Set ${p.next} of ${p.target}"
    }
    return listOfNotNull(sets, se.targetReps?.let { "$it reps" }, "tap to change").joinToString(" · ")
}

@Composable
internal fun WatchCardioMetrics(session: app.repulse.core.model.WorkoutSession) {
    val c = LocalWear.current
    val context = LocalContext.current
    val reading by c.cardio.reading.collectAsStateWithLifecycle()
    val weight by c.cardio.weight.collectAsStateWithLifecycle()
    var weightDraft by rememberSaveable { mutableStateOf<Int?>(null) }
    var precise by remember { mutableStateOf(CardioTracking.hasPreciseLocation(context)) }
    val permission = rememberLauncherForActivityResult(ActivityResultContracts.RequestMultiplePermissions()) {
        precise = CardioTracking.hasPreciseLocation(context)
        if (precise) c.cardio.ensureRunning()
    }
    ticker(1_000)
    var stepPermission by remember { mutableStateOf(CardioTracking.canCountSteps(context)) }
    val requestSteps = rememberLauncherForActivityResult(ActivityResultContracts.RequestPermission()) { granted ->
        stepPermission = granted
        if (granted) c.cardio.ensureRunning()
    }
    val meters = reading?.takeIf { it.sessionId == session.id }?.meters ?: c.cardio.meters(session.id)
    val elapsed = ActiveTime.elapsedMs(session.clock, c.clock) / 1_000
    // The watch's measurement when Health Services tracked this walk, otherwise the estimate.
    val measured by c.heartRate.calories.collectAsStateWithLifecycle()
    val calories = steadyCalories(
        session.id,
        preferMeasured(measured?.takeIf { it.first == session.id }?.second, weight, elapsed, walkingCalories(weight, elapsed, meters)),
    )
    val settings by c.userSettings.collectAsStateWithLifecycle()
    androidx.compose.foundation.layout.Column(
        horizontalAlignment = androidx.compose.ui.Alignment.CenterHorizontally,
        modifier = Modifier.fillMaxWidth(),
    ) {
        Text(if (meters > 0) "${(meters / 10).toInt() / 100.0} km" else "— km", style = MaterialTheme.typography.title1)
        Text(if (meters >= 10 && elapsed > 0) "${formatDuration((elapsed * 1000 / meters).toLong())} /km" else "— /km")
        Text((reading?.takeIf { it.sessionId == session.id }?.steps ?: c.cardio.steps(session.id))?.let { "$it steps" } ?: "Steps —")
        if (!stepPermission) Chip(onClick = { requestSteps.launch(Manifest.permission.ACTIVITY_RECOGNITION) },
            modifier = Modifier.fillMaxWidth(), label = { Text("Enable steps") })
        Text(calories?.let { (if (it.measured) "" else "~") + "${it.active} active · ${it.total} total kcal" } ?: "Calories —", style = MaterialTheme.typography.caption2)
        if (!precise) {
            Chip(onClick = { permission.launch(arrayOf(Manifest.permission.ACCESS_COARSE_LOCATION, Manifest.permission.ACCESS_FINE_LOCATION)) },
                modifier = Modifier.fillMaxWidth(), label = { Text("Enable GPS") })
        }
        val draft = weightDraft
        if (draft == null) {
            Chip(onClick = { weightDraft = weight?.toInt() ?: 70 }, modifier = Modifier.fillMaxWidth(),
                label = { Text(weight?.let { "Weight ${formatWeight(it, settings.weightUnit)}" } ?: "Set weight (kg)") },
                secondaryLabel = weight?.let { { Text(if (c.cardio.hasManualWeight()) "Set on watch · edit (kg)" else "From NutriJournal · edit (kg)") } })
        } else {
            Text("$draft kg")
            Chip(onClick = { weightDraft = (draft - 1).coerceAtLeast(25) }, modifier = Modifier.fillMaxWidth(), label = { Text("−1 kg") })
            Chip(onClick = { weightDraft = (draft + 1).coerceAtMost(350) }, modifier = Modifier.fillMaxWidth(), label = { Text("+1 kg") })
            Chip(onClick = { c.cardio.setWeight(draft.toDouble()); weightDraft = null }, modifier = Modifier.fillMaxWidth(), label = { Text("Save weight") })
            Chip(onClick = { weightDraft = null }, modifier = Modifier.fillMaxWidth(), label = { Text("Cancel") })
        }
    }
}

/** Body weight in the user's unit, e.g. "221 lb". */
private fun formatWeight(kg: Double, unit: app.repulse.core.model.WeightUnit): String = "${(kg / unit.toKg).roundToInt()} ${unit.symbol}"
