package app.repulse.wear

import app.repulse.core.model.SessionId
import app.repulse.core.activity.CalorieEstimate
import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.togetherWith
import androidx.compose.foundation.background
import androidx.compose.foundation.focusable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.pager.HorizontalPager
import androidx.compose.foundation.pager.rememberPagerState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.MutableState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.input.rotary.onRotaryScrollEvent
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.wear.compose.material.Text
import app.repulse.core.activity.OutdoorActivity
import app.repulse.core.model.ExerciseKind
import app.repulse.core.model.HeartRate
import app.repulse.core.model.Measurement
import app.repulse.core.model.RodMath
import app.repulse.core.model.RodSelection
import app.repulse.core.model.Seed
import app.repulse.core.model.SessionExercise
import app.repulse.core.model.SessionStatus
import app.repulse.core.model.SetId
import app.repulse.core.model.WorkoutSession
import app.repulse.core.model.formatDuration
import app.repulse.core.model.progress
import app.repulse.core.model.restSecFor
import app.repulse.core.workout.ActiveTime
import app.repulse.core.workout.Outcome
import app.repulse.core.workout.RestPolicy
import app.repulse.core.workout.WorkoutCommand
import app.repulse.core.workout.message
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import java.time.Instant

/** Things the watch can start from its home screen. */
internal enum class WatchStart(val route: String, val title: String, val subtitle: String, val glyph: Glyph) {
    BOWFLEX("bowflex", "Bowflex PR3000", "Full Body · 30 s rest", Glyph.MACHINE),
    PUSH_UP("pushup", "Push-ups", "3 × 10 · 30 s rest", Glyph.PUSH_UP),
    WALL_PUSH_UP("wallpushup", "Wall push-ups", "3 × 12 · 30 s rest", Glyph.WALL_PUSH_UP),
    WALK("walk", "Outdoor walk", "Distance, steps, heart rate", Glyph.WALK),
    CUSTOM("custom", "Empty workout", "Add exercises as you go", Glyph.CUSTOM),
    ;

    companion object {
        fun of(route: String?) = entries.firstOrNull { it.route == route }
    }
}

/** Big start screen: glyph, title and a lime play button on a soft glow, then a countdown. */
@Composable
internal fun StartScreen(kind: WatchStart, onStarted: () -> Unit) {
    val c = LocalWear.current
    val scope = rememberCoroutineScope()
    val context = androidx.compose.ui.platform.LocalContext.current
    // Play on the workout card starts right away; only stop here when permissions are still needed.
    var counting by remember { mutableStateOf(!needsWorkoutPermissions(context)) }
    val active by c.active.collectAsStateWithLifecycle()
    if (counting) {
        WatchCountdown(kind.title, kind.glyph) {
            scope.launch {
                if (c.active.value == null) when (kind) {
                    WatchStart.BOWFLEX -> c.controller.startRoutine(Seed.Ids.PR3000_ROUTINE)
                    WatchStart.PUSH_UP -> c.controller.startWith(kind.title, null, listOf(SessionExercise(Seed.Ids.PUSH_UP, targetSets = 3, targetReps = 10, restSec = 30)))
                    WatchStart.WALL_PUSH_UP -> c.controller.startWith(kind.title, null, listOf(SessionExercise(Seed.Ids.WALL_PUSH_UP, targetSets = 3, targetReps = 12, restSec = 30)))
                    WatchStart.WALK -> c.controller.start(OutdoorActivity.WALK.title, null, listOf(OutdoorActivity.WALK.exerciseId))
                    WatchStart.CUSTOM -> c.controller.start("Workout", null, emptyList())
                }
                onStarted()
            }
        }
        return
    }
    Box(Modifier.fillMaxSize().radialGlow(), contentAlignment = Alignment.Center) {
        Column(horizontalAlignment = Alignment.CenterHorizontally) {
            Spacer(Modifier.height(18.dp))
            GlyphIcon(kind.glyph, WearPalette.Lime, 54.dp)
            Text(kind.title, fontSize = 20.sp, fontWeight = FontWeight.Bold, color = Color.White, textAlign = TextAlign.Center, modifier = Modifier.padding(top = 6.dp))
            Text(kind.subtitle, fontSize = 12.sp, color = WearPalette.Muted, textAlign = TextAlign.Center)
            Spacer(Modifier.height(12.dp))
            RoundGlyphButton(Glyph.PLAY, "Start ${kind.title}", { counting = true }, size = 64.dp, primary = true, enabled = active == null)
        }
    }
}

/**
 * The live workout as pages: controls on the left, then the main view (shown first), energy
 * and heart rate. Heart rate and the rest timer show on every tile. Swipe right from controls
 * to leave.
 */
@Composable
internal fun LiveWorkoutPages(
    s: WorkoutSession,
    rods: MutableState<List<String>>,
    reps: MutableState<Int>,
    onEnableHeartRate: () -> Unit,
    onRods: () -> Unit,
    onExercises: () -> Unit,
    onFinish: () -> Unit,
) {
    // Like Apple's Workout app: controls on the left, the workout in the middle. The bezel scrolls
    // the workout's views (main, heart rate, energy or route, and details for outdoor workouts).
    val pager = rememberPagerState(initialPage = 1) { 2 }
    val outdoor = OutdoorActivity.of(s) != null
    val views = if (outdoor) 4 else 3
    val vertical = rememberPagerState { views }
    val scope = rememberCoroutineScope()
    val viewsFocus = remember { FocusRequester() }
    var editingReps by remember { mutableStateOf(false) }
    var rotary by remember { mutableFloatStateOf(0f) }
    LaunchedEffect(pager.currentPage, editingReps) {
        if (pager.currentPage == 1 && !editingReps) { delay(60); runCatching { viewsFocus.requestFocus() } }
    }
    Box(Modifier.fillMaxSize().background(Color.Black)) {
        HorizontalPager(pager, Modifier.fillMaxSize()) { page ->
            when (page) {
                0 -> ControlsPage(s, onExercises, onFinish, onEnableHeartRate, onRods)
                else -> androidx.compose.foundation.pager.VerticalPager(
                    vertical,
                    Modifier.fillMaxSize()
                        .onRotaryScrollEvent { ev ->
                            rotary += ev.verticalScrollPixels
                            if (kotlin.math.abs(rotary) > 60f) {
                                val target = (vertical.currentPage + if (rotary > 0) 1 else -1).coerceIn(0, views - 1)
                                rotary = 0f
                                scope.launch { vertical.animateScrollToPage(target) }
                            }
                            true
                        }
                        .focusRequester(viewsFocus).focusable(),
                ) { v ->
                    when (v) {
                        0 -> MainPage(s, rods, reps, onRods, onExercises, editingReps = editingReps, onEditingReps = { editingReps = it })
                        1 -> HeartTile(s)
                        2 -> if (outdoor) RouteTile(s) else EnergyTile(s)
                        else -> Screen { item { WatchCardioMetrics(s) } }
                    }
                }
            }
        }
        PageDots(2, pager.currentPage, Modifier.align(Alignment.BottomCenter))
        if (pager.currentPage == 1) ViewDots(views, vertical.currentPage, Modifier.align(Alignment.CenterEnd).padding(end = 6.dp))
        val c = LocalWear.current
        val tick = ticker(100)
        val left = s.rest?.takeIf { s.status == SessionStatus.ACTIVE }?.let { RestPolicy.remainingMs(it, c.clock).also { tick } }
        WatchCountdown(left)
    }
}

@Composable
private fun MainPage(
    s: WorkoutSession,
    rods: MutableState<List<String>>,
    reps: MutableState<Int>,
    onRods: () -> Unit,
    onExercises: () -> Unit,
    editingReps: Boolean,
    onEditingReps: (Boolean) -> Unit,
) {
    val c = LocalWear.current
    val scope = rememberCoroutineScope()
    val exercises by c.exercises.collectAsStateWithLifecycle()
    val inventory by c.inventory.collectAsStateWithLifecycle()
    val settings by c.userSettings.collectAsStateWithLifecycle()
    val last by c.heartRate.last.collectAsStateWithLifecycle()
    val focus = remember { FocusRequester() }
    var rotary by remember { mutableFloatStateOf(0f) }
    var now by remember { mutableStateOf(Instant.now()) }
    var flash by remember { mutableStateOf<String?>(null) }
    var rating by remember { mutableStateOf<Triple<app.repulse.core.model.Exercise, Measurement, RodSelection?>?>(null) }
    LaunchedEffect(Unit) { while (true) { delay(250); now = Instant.now() } }
    // The bezel scrolls the views; tapping the rep count hands it to reps until you tap again or log.
    LaunchedEffect(editingReps) { if (editingReps) { delay(60); runCatching { focus.requestFocus() } } }

    val e = s.currentExerciseId?.let { id -> exercises.firstOrNull { it.id == id } }
    val outdoor = OutdoorActivity.of(s)
    val paused = s.status == SessionStatus.PAUSED
    val bpm = HeartRate.current(last, now)
    val elapsed = app.repulse.core.workout.clockText(ActiveTime.elapsedMs(s.clock, c.clock))
    val rest = s.rest
    val remaining = rest?.let { RestPolicy.remainingMs(it, c.clock) }
    LaunchedEffect(rest, remaining == 0L) {
        if (rest != null && RestPolicy.shouldAlert(rest, c.clock)) {
            val o = c.controller.dispatch(s.id, WorkoutCommand.MarkRestAlerted)
            if (o is Outcome.Ok && o.changed) c.vibrateRestDone()
        }
    }

    Box(
        Modifier.fillMaxSize()
            .onRotaryScrollEvent { ev ->
                if (!editingReps || e?.kind?.usesReps != true) return@onRotaryScrollEvent false
                rotary += ev.verticalScrollPixels
                if (kotlin.math.abs(rotary) > 40f) {
                    reps.value = (reps.value + if (rotary > 0) 1 else -1).coerceIn(1, 999)
                    rotary = 0f
                }
                true
            }
            .focusRequester(focus)
            .focusable(),
        contentAlignment = Alignment.Center,
    ) {
        if (rest != null && remaining != null && remaining > 0) {
            EdgeRing(remaining / (rest.durationSec * 1000f), WearPalette.Lime, Modifier.padding(3.dp))
        }
        if (outdoor != null) {
            val n = cardioNumbers(s)
            Column(Modifier.fillMaxSize().padding(start = 30.dp, end = 18.dp, top = 22.dp), horizontalAlignment = Alignment.Start) {
                // Inset a little more: the round screen cuts the top-left corner.
                Box(Modifier.padding(start = 24.dp)) { WorkoutBadge(glyphForTitle(s.title), moving = !paused, size = 30.dp) }
                WorkoutTimer({ ActiveTime.elapsedMs(s.clock, c.clock) }, paused, 28.sp)
                MetricRow(n.calories?.let { (if (it.measured) "" else "~") + it.active } ?: "0", "ACTIVE\nCAL", fontSize = 24.sp)
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Text("${bpm ?: "--"}", style = WatchNumber.copy(fontSize = 24.sp))
                    Spacer(Modifier.size(4.dp)); BeatingHeart(bpm, 15.dp)
                }
                MetricRow(if (n.meters >= 10 && n.elapsedSec > 0) paceText(n.elapsedSec * 1000 / n.meters) else "--'--\"", "AVERAGE\nPACE", fontSize = 24.sp)
                MetricRow(if (n.meters >= 1000) "%.2fKM".format(n.meters / 1000) else "${n.meters.toInt()}M", fontSize = 24.sp)
            }
            return@Box
        }
        val resting = remaining != null && remaining > 0
        Column(horizontalAlignment = Alignment.CenterHorizontally, modifier = Modifier.fillMaxWidth().padding(horizontal = 18.dp), verticalArrangement = Arrangement.spacedBy(1.dp)) {
            // The live timer's top line: heart rate and the workout's running time (it keeps
            // running through rests; while resting it moves to the middle, over the rest countdown).
            Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                WorkoutBadge(glyphForTitle(s.title), moving = !paused && !resting, size = 26.dp)
                if (!resting) WorkoutTimer({ ActiveTime.elapsedMs(s.clock, c.clock) }, paused, 22.sp)
            }
            Text(
                e?.name ?: "Choose exercise",
                fontSize = 15.sp, fontWeight = FontWeight.Bold, color = WearPalette.Mint, maxLines = 1, overflow = TextOverflow.Ellipsis,
                modifier = Modifier.clip(CircleShape).watchPressable(onClick = onExercises).padding(horizontal = 6.dp),
            )
            val p = s.progress(s.currentIndex)
            if (p?.target != null) {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    SetDots(p.done, p.target!!)
                    Text(if (p.complete) "  done" else "  ${p.next}/${p.target}", fontSize = 10.sp, color = WearPalette.Muted)
                }
            } else if (p != null) Text("${p.done} sets", fontSize = 11.sp, color = WearPalette.Muted)

            AnimatedContent(targetState = resting, transitionSpec = { fadeIn() togetherWith fadeOut() }, label = "big") { r ->
                Column(horizontalAlignment = Alignment.CenterHorizontally) {
                    if (r && remaining != null) {
                        // Time keeps going; the rest counts down under it.
                        Text(elapsed, style = WatchNumber.copy(fontSize = 38.sp, lineHeight = 40.sp, color = if (paused) WearPalette.Muted else Color.White))
                        Text("REST ${formatDuration((remaining + 999) / 1000)}", style = WatchNumber.copy(fontSize = 20.sp, color = WearPalette.Lime),
                            modifier = Modifier.clip(CircleShape).background(WearPalette.Lime.copy(alpha = .16f)).padding(horizontal = 8.dp)
                                .semantics { contentDescription = "Rest ${(remaining + 999) / 1000} seconds left, tap to skip" }
                                .watchPressable { scope.launch { c.controller.dispatch(s.id, WorkoutCommand.CancelRest) } })
                    } else if (e?.kind?.usesReps == true) {
                        Text(
                            "${reps.value}",
                            style = WatchNumber.copy(fontSize = 46.sp, lineHeight = 48.sp, color = if (editingReps) Color.Black else Color.White),
                            modifier = Modifier.clip(androidx.compose.foundation.shape.RoundedCornerShape(12.dp))
                                .background(if (editingReps) WearPalette.Lime else Color.Transparent)
                                .watchPressable { onEditingReps(!editingReps) }
                                .padding(horizontal = if (editingReps) 8.dp else 0.dp)
                                .semantics { contentDescription = "${reps.value} reps, " + if (editingReps) "turn the bezel to change" else "tap to change" },
                        )
                        Text(flash ?: if (editingReps) "REPS · TURN BEZEL" else "REPS · TAP TO SET", fontSize = 10.sp, color = if (flash != null || editingReps) WearPalette.Lime else WearPalette.Muted)
                    } else if (e != null) {
                        Text("Log on phone", fontSize = 14.sp, color = WearPalette.Muted)
                    }
                }
            }
            // Experimental wrist rep counting (suggests a count; you still confirm with ✓).
            val supportedRep = e?.id == Seed.Ids.PUSH_UP || e?.id == Seed.Ids.WALL_PUSH_UP ||
                e?.id == Seed.Ids.CHEST_PRESS || e?.id == Seed.Ids.FLOOR_SEATED_ROW ||
                e?.id == Seed.Ids.SEATED_ROW || e?.id == Seed.Ids.LAT_PULLDOWN
            val repKey = "${s.id.value}:${e?.id?.value}"
            val countingKey by c.reps.key.collectAsStateWithLifecycle()
            val detected by c.reps.count.collectAsStateWithLifecycle()
            val unavailable by c.reps.unavailable.collectAsStateWithLifecycle()
            val counting = countingKey == repKey
            // A count for another exercise of this workout stops when you switch; pausing stops it too.
            LaunchedEffect(repKey, s.status) {
                val k = c.reps.key.value
                if (k != null && (k != repKey || s.status != SessionStatus.ACTIVE)) c.reps.stop()
            }
            // Offered whenever you're not resting (also after a rest ends), and kept while counting.
            if (supportedRep && (!resting || counting)) {
                Text(
                    when {
                        unavailable -> "Motion sensors unavailable"
                        counting -> "Counting… $detected · tap to use"
                        else -> "Count reps (beta)"
                    },
                    fontSize = 11.sp, color = WearPalette.Lime,
                    modifier = Modifier.watchPressable {
                        if (counting) { val n = c.reps.stop(); if (n > 0) reps.value = n.coerceIn(1, 999) }
                        else if (s.status == SessionStatus.ACTIVE) c.reps.start(repKey)
                    }.padding(2.dp),
                )
            }
            if (e?.kind == ExerciseKind.ROD_MACHINE) {
                val load = RodMath.snapshot(RodSelection(rods.value.map { app.repulse.core.model.RodId(it) }.toSet()), inventory)
                Text(
                    if (load.isEmpty) "Set rods ›" else load.summary(),
                    fontSize = 11.sp, color = WearPalette.Mint, maxLines = 1, overflow = TextOverflow.Ellipsis,
                    modifier = Modifier.watchPressable(onClick = onRods).padding(2.dp),
                )
            }
            Row(Modifier.fillMaxWidth().padding(start = 30.dp, end = 30.dp, top = 2.dp), verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.SpaceBetween) {
                Column {
                    // Health Services' measurement when it has one, otherwise the shared estimate.
                    val shown = watchCalories(s)
                    MetricRow(shown?.let { (if (it.measured) "" else "~") + "${it.active}" } ?: "0", "ACTIVE\nCAL", fontSize = 18.sp)
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Text("${bpm ?: "--"}", style = WatchNumber.copy(fontSize = 18.sp))
                        Spacer(Modifier.size(3.dp)); BeatingHeart(bpm, 12.dp)
                    }
                }
                if (e?.kind?.usesReps == true) {
                    // Ends the set with the reps shown (turn the bezel first if you did fewer), then asks how it was.
                    RoundGlyphButton(Glyph.CHECK, "End set, ${reps.value} reps", {
                        val selection = RodSelection(rods.value.map { app.repulse.core.model.RodId(it) }.toSet())
                        val load = if (e.kind == ExerciseKind.ROD_MACHINE) RodMath.snapshot(selection, inventory) else null
                        val m = Measurement(reps = reps.value, rods = load)
                        onEditingReps(false)
                        scope.launch {
                            val o = c.controller.dispatch(s.id, WorkoutCommand.AddSet(SetId(c.controller.newSetId()), e.id, m))
                            flash = (o as? Outcome.Rejected)?.error?.message() ?: "LOGGED"
                            if (o is Outcome.Ok) {
                                if (settings.autoStartRest) c.controller.dispatch(s.id, WorkoutCommand.StartRest(s.restSecFor(e.id, settings.defaultRestSec)))
                                rating = Triple(e, m, selection.takeIf { e.kind == ExerciseKind.ROD_MACHINE })
                            }
                            delay(1_500)
                            if (flash == "LOGGED") flash = null
                        }
                    }, size = 44.dp, primary = true, enabled = !paused)
                }
            }
        }
        rating?.let { (ex, m, selection) ->
            WatchSetFeedback(ex, m, selection, inventory, onDone = { next ->
                rating = null
                if (next != null) {
                    next.reps?.let { reps.value = it.coerceIn(1, 999) }
                    next.rods?.let { sel -> rods.value = sel.rodIds.map { it.value } }
                    flash = next.message.removePrefix("Next set: ")
                    scope.launch { delay(3_000); flash = null }
                }
            })
        }
    }
}

/** "How was it?" after a set on the watch: three big choices, then the suggestion is applied. */
@Composable
private fun WatchSetFeedback(
    exercise: app.repulse.core.model.Exercise,
    done: Measurement,
    selection: RodSelection?,
    inventory: app.repulse.core.model.RodInventory,
    onDone: (app.repulse.core.workout.SetSuggestion?) -> Unit,
) {
    Box(Modifier.fillMaxSize().background(Color.Black.copy(alpha = .94f)), contentAlignment = Alignment.Center) {
        Column(horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.spacedBy(6.dp)) {
            Text("How was it?", fontSize = 16.sp, fontWeight = FontWeight.Bold, color = WearPalette.Mint)
            for (feel in app.repulse.core.workout.SetFeel.entries) {
                Text(
                    feel.label,
                    fontSize = 15.sp,
                    color = if (feel == app.repulse.core.workout.SetFeel.NORMAL) Color.Black else Color.White,
                    modifier = Modifier.clip(CircleShape)
                        .background(if (feel == app.repulse.core.workout.SetFeel.NORMAL) WearPalette.Lime else WearPalette.CardHigh)
                        .watchPressable {
                            onDone(app.repulse.core.workout.SetCoach.suggest(exercise.kind, feel, done, inventory, selection).takeIf { it.changes })
                        }
                        .padding(horizontal = 28.dp, vertical = 8.dp),
                )
            }
            Text("Skip", fontSize = 11.sp, color = WearPalette.Muted, modifier = Modifier.watchPressable { onDone(null) }.padding(4.dp))
        }
    }
}

@Composable
private fun ControlsPage(s: WorkoutSession, onExercises: () -> Unit, onFinish: () -> Unit, onEnableHeartRate: () -> Unit, onRods: () -> Unit) {
    val c = LocalWear.current
    val scope = rememberCoroutineScope()
    val hr by c.heartRate.status.collectAsStateWithLifecycle()
    val paused = s.status == SessionStatus.PAUSED
    val outdoor = OutdoorActivity.of(s) != null
    val exercises by c.exercises.collectAsStateWithLifecycle()
    val usesRods = s.currentExerciseId?.let { id -> exercises.firstOrNull { it.id == id } }?.kind == ExerciseKind.ROD_MACHINE
    Box(Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
        // Like Workout: the title in green, then small tinted pills with a label under each.
        Column(horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.spacedBy(4.dp)) {
            Text(s.title.substringBefore(" — "), fontSize = 14.sp, fontWeight = FontWeight.SemiBold, color = WearPalette.Lime, maxLines = 1)
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                PillAction(Glyph.CLOSE, "End", WorkoutColors.Red, onFinish)
                PillAction(
                    if (paused) Glyph.PLAY else Glyph.PAUSE, if (paused) "Resume" else "Pause", WorkoutColors.Timer,
                    { scope.launch { c.controller.dispatch(s.id, if (paused) WorkoutCommand.Resume else WorkoutCommand.Pause) } },
                )
            }
            if (!outdoor) Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                PillAction(Glyph.NEXT, "Next", WearPalette.Lime, {
                    val next = (1 until s.exercises.size).map { (s.currentIndex + it) % s.exercises.size }.firstOrNull { !s.exercises[it].skipped }
                    if (next != null) scope.launch { c.controller.dispatch(s.id, WorkoutCommand.SelectExercise(next)) }
                })
                if (usesRods) PillAction(Glyph.MACHINE, "Rods", WearPalette.Mint, onRods)
                else PillAction(Glyph.PLUS, "Exercises", Color.White, onExercises)
            }
            if (hr == HrStatus.NeedsPermission) {
                Text("♥ Enable heart rate", fontSize = 12.sp, color = WearPalette.Mint, modifier = Modifier.watchPressable(onClick = onEnableHeartRate).padding(4.dp))
            }
        }
    }
}

/** Small dots on the right edge: which of the workout's views is showing. */
@Composable
internal fun ViewDots(count: Int, current: Int, modifier: Modifier = Modifier) {
    Column(modifier, verticalArrangement = Arrangement.spacedBy(3.dp)) {
        repeat(count) { i ->
            Box(Modifier.size(if (i == current) 5.dp else 4.dp).clip(CircleShape).background(if (i == current) Color.White else WearPalette.Muted.copy(alpha = .5f)))
        }
    }
}

private fun paceText(secPerKm: Double): String {
    val sec = secPerKm.toLong()
    return "%d'%02d\"".format(sec / 60, sec % 60)
}

internal fun glyphForTitle(title: String): Glyph = when {
    title.contains("walk", true) -> Glyph.WALK
    title.contains("run", true) -> Glyph.RUN
    title.contains("cycl", true) -> Glyph.CYCLE
    title.contains("wall", true) -> Glyph.WALL_PUSH_UP
    title.contains("push", true) -> Glyph.PUSH_UP
    title.contains("bowflex", true) || title.contains("pr3000", true) -> Glyph.MACHINE
    // Empty workouts and routines: the barbell athlete, like the Apple Watch app.
    else -> Glyph.CUSTOM
}

/**
 * Controls for a workout running on the phone. The phone stays in charge; the watch shows its
 * heart rate and sends Pause, Resume or End, then shows what the phone answered.
 */
@Composable
internal fun PhoneWorkoutScreen(onClose: () -> Unit) {
    val c = LocalWear.current
    val scope = rememberCoroutineScope()
    val live by c.sync.phoneLive.collectAsStateWithLifecycle()
    val last by c.heartRate.last.collectAsStateWithLifecycle()
    var now by remember { mutableStateOf(Instant.now()) }
    var message by remember { mutableStateOf<String?>(null) }
    var busy by remember { mutableStateOf(false) }
    var confirmEnd by remember { mutableStateOf(false) }
    LaunchedEffect(Unit) { while (true) { delay(if (live?.restRemainingMs()?.let { it < 6_000 } == true) 100 else 500); now = Instant.now() } }
    val p = live
    LaunchedEffect(p == null) { if (p == null && message == "Ended on phone") { delay(1_200); onClose() } }

    fun send(action: String, done: String) {
        if (busy) return
        busy = true
        scope.launch {
            val error = c.sync.controlPhone(action)
            message = error ?: done
            busy = false
        }
    }

    Box(Modifier.fillMaxSize().radialGlow(), contentAlignment = Alignment.Center) {
        Column(horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.spacedBy(6.dp)) {
            if (p == null) {
                Text(message ?: "No workout on the phone", fontSize = 14.sp, color = Color.White, textAlign = TextAlign.Center)
                RoundGlyphButton(Glyph.BACK, "Back", onClose)
                return@Column
            }
            Row(verticalAlignment = Alignment.CenterVertically) {
                GlyphIcon(glyphForTitle(p.title), WearPalette.Mint, 18.dp)
                Text(" ON PHONE", fontSize = 11.sp, color = WearPalette.Muted)
            }
            Text(p.title, fontSize = 16.sp, fontWeight = FontWeight.Bold, color = Color.White, maxLines = 1)
            val bpm = HeartRate.current(last, now)
            Row(verticalAlignment = Alignment.Bottom) {
                Text("${bpm ?: "—"}", style = WatchNumber.copy(fontSize = 40.sp))
                GlyphIcon(Glyph.HEART, if (bpm != null) WearPalette.Coral else WearPalette.Muted, 16.dp, Modifier.padding(start = 4.dp, bottom = 8.dp))
            }
            val phoneRest = p.restRemainingMs()
            Row(verticalAlignment = Alignment.CenterVertically) {
                Text(p.elapsedNow()?.let { app.repulse.core.workout.clockText(it) } ?: if (p.paused) "Paused" else "In progress",
                    style = WatchNumber.copy(fontSize = 15.sp, color = if (p.paused) WearPalette.Muted else Color.White))
                if (phoneRest != null) Text("  REST ${formatDuration((phoneRest + 999) / 1000)}", style = WatchNumber.copy(fontSize = 15.sp, color = WearPalette.Lime))
            }
            p.set?.let { Text(it, fontSize = 11.sp, color = WearPalette.Mint, maxLines = 1, overflow = TextOverflow.Ellipsis) }
            // Count the phone workout's reps on the wrist; the phone shows the count live.
            val repKey = "${p.sessionId}:phone"
            val countingKey by c.reps.key.collectAsStateWithLifecycle()
            val detected by c.reps.count.collectAsStateWithLifecycle()
            if (p.title.contains("push", true) || p.set?.contains("push", true) == true || countingKey == repKey) {
                Text(
                    if (countingKey == repKey) "Counting… $detected · tap to stop" else "Count reps (beta)",
                    fontSize = 11.sp, color = WearPalette.Lime,
                    modifier = Modifier.watchPressable { if (countingKey == repKey) c.reps.stop() else c.reps.start(repKey) }.padding(2.dp),
                )
            }
            if (confirmEnd) {
                Text("End on phone?", fontSize = 12.sp, color = Color.White)
                Row(horizontalArrangement = Arrangement.spacedBy(14.dp)) {
                    RoundAction(Glyph.CHECK, "End", { confirmEnd = false; send(app.repulse.core.sync.ControlWorkout.FINISH, "Ended on phone") }, WearPalette.Coral, WearPalette.Coral.copy(alpha = .18f))
                    RoundAction(Glyph.CLOSE, "Keep", { confirmEnd = false }, Color.White, WearPalette.CardHigh)
                }
            } else {
                Row(horizontalArrangement = Arrangement.spacedBy(14.dp)) {
                    RoundAction(Glyph.CLOSE, "End", { confirmEnd = true }, WearPalette.Coral, WearPalette.Coral.copy(alpha = .18f))
                    RoundAction(
                        if (p.paused) Glyph.PLAY else Glyph.PAUSE, if (p.paused) "Resume" else "Pause",
                        {
                            if (p.paused) send(app.repulse.core.sync.ControlWorkout.RESUME, "Resumed")
                            else send(app.repulse.core.sync.ControlWorkout.PAUSE, "Paused")
                        },
                        WearPalette.Lime, WearPalette.Lime.copy(alpha = .18f),
                    )
                }
            }
            message?.let { Text(it, fontSize = 11.sp, color = WearPalette.Mint, textAlign = TextAlign.Center) }
        }
        WatchCountdown(p?.restRemainingMs())
    }
}

/** 5, 4, 3, 2, 1 filling the watch face at the end of a rest (the service buzzes each second). */
@Composable
internal fun WatchCountdown(restLeftMs: Long?) {
    val n = app.repulse.core.workout.LiveWorkout.countdown(restLeftMs) ?: return
    Box(
        Modifier.fillMaxSize().background(Color.Black)
            .clearAndSetSemantics { contentDescription = "Next set in $n" },
        contentAlignment = Alignment.Center,
    ) {
        EdgeRing(((restLeftMs ?: 0) / 5_000f).coerceIn(0f, 1f), WearPalette.Lime, Modifier.padding(3.dp))
        Column(horizontalAlignment = Alignment.CenterHorizontally) {
            Text("NEXT SET", fontSize = 12.sp, color = WearPalette.Lime)
            // Each number pops in and the old one leaves at once, so two never blend.
            AnimatedContent(
                targetState = n,
                transitionSpec = { androidx.compose.animation.scaleIn(androidx.compose.animation.core.tween(180), initialScale = 1.4f) togetherWith androidx.compose.animation.ExitTransition.None },
                label = "count",
            ) { v ->
                Text("$v", style = WatchNumber.copy(fontSize = 96.sp, lineHeight = 100.sp, color = Color.White))
            }
        }
    }
}

private val caloriePeaks = HashMap<String, Int>()

/**
 * Measured active calories are the watch's total minus resting time. When the watch loses
 * contact the total stalls while resting keeps accruing, so the live number would count down.
 * Show the highest measured value so far for the workout instead.
 */
internal fun steadyCalories(id: SessionId, kcal: CalorieEstimate?): CalorieEstimate? {
    if (kcal == null || !kcal.measured) return kcal
    val peak = synchronized(caloriePeaks) { maxOf(caloriePeaks[id.value] ?: 0, kcal.active).also { caloriePeaks[id.value] = it } }
    return kcal.copy(active = peak)
}
