package app.repulse.mobile.ui

import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.expandVertically
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.shrinkVertically
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.unit.sp
import androidx.compose.ui.semantics.semantics
import androidx.compose.foundation.layout.heightIn
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import app.repulse.core.workout.WorkoutCommand
import app.repulse.core.activity.OutdoorActivity
import app.repulse.core.activity.REMOTE_OUTDOOR_WALK
import app.repulse.core.lansync.SyncStatus
import app.repulse.core.model.ExerciseId
import app.repulse.core.model.SessionExercise
import app.repulse.core.model.SessionStatus
import app.repulse.core.model.Seed
import app.repulse.core.model.formatDuration
import app.repulse.core.workout.ActiveTime
import kotlinx.coroutines.launch

/** What the countdown will start once it finishes. */
private data class PendingStart(val title: String, val glyph: Glyph, val run: suspend () -> Unit)

@Composable
internal fun WorkoutChoices(nav: Navigator) {
    val c = LocalContainer.current
    val scope = rememberCoroutineScope()
    val active by c.active.collectAsStateWithLifecycle()
    val sync by c.sync.status.collectAsStateWithLifecycle()
    val watch = (sync as? SyncStatus.Paired)?.takeIf { it.connected }
    var pending by remember { mutableStateOf<PendingStart?>(null) }
    var message by remember { mutableStateOf<String?>(null) }
    val idle = active == null
    val scheme = MaterialTheme.colorScheme

    fun startAfterCountdown(title: String, glyph: Glyph, run: suspend () -> Unit) {
        message = null
        pending = PendingStart(title, glyph, run)
    }

    Column(
        Modifier.fillMaxSize().background(scheme.background).verticalScroll(rememberScrollState()).statusBarsPadding(),
        horizontalAlignment = Alignment.CenterHorizontally,
    ) {
        Column(
            Modifier.widthIn(max = 720.dp).fillMaxWidth().padding(horizontal = 16.dp, vertical = 12.dp),
            verticalArrangement = Arrangement.spacedBy(14.dp),
        ) {
            Text("Workout", style = MaterialTheme.typography.displaySmall.copy(fontWeight = FontWeight.Black), modifier = Modifier.padding(top = 12.dp, bottom = 4.dp))

            // The running workout shows on its own card with Pause and End instead of Play.
            var confirmEnd by remember { mutableStateOf(false) }
            val running = active
            if (running != null) rememberTicker(1000)
            fun live(kind: String): LiveCard? {
                val s = running ?: return null
                if (cardKind(s) != kind) return null
                val paused = s.status == SessionStatus.PAUSED
                return LiveCard(
                    elapsed = formatDuration(ActiveTime.elapsedMs(s.clock, c.clock) / 1000),
                    paused = paused,
                    detail = if (OutdoorActivity.of(s) != null) null else "${s.liveSets.size} sets" + (s.currentExerciseId?.let { id -> c.exercises.value.firstOrNull { it.id == id }?.name?.let { " · $it" } } ?: ""),
                    onPauseResume = { scope.launch { c.controller.dispatch(s.id, if (paused) WorkoutCommand.Resume else WorkoutCommand.Pause) } },
                    onEnd = { confirmEnd = true },
                    onOpen = { nav.go(if (s.routineId != null) Routes.PR3000 else Routes.WORKOUT) },
                )
            }
            if (confirmEnd && running != null) {
                ConfirmDialog(
                    "End workout?", "${running.title} · ${running.liveSets.size} sets", "End workout",
                    onConfirm = { scope.launch { c.cardio.finish(running); nav.go(Routes.session(running.id)) } },
                    onDismiss = { confirmEnd = false },
                )
            }

            // Bowflex: a saved routine, pick on the machine, or start the routine on the watch.
            val routines by c.routines.collectAsStateWithLifecycle()
            val has80 = routines.any { it.id == Seed.Ids.PR3000_80_ROUTINE }
            var bowflexMode by rememberSaveable { mutableStateOf(0) } // 0 Full Body, 1 Machine, 2 80 lb, 3 watch
            ActivityCard(
                Glyph.MACHINE, "Bowflex PR3000",
                when (bowflexMode) {
                    1 -> "Choose a station and exercise"
                    2 -> "80 lb nominal per side routine"
                    3 -> "Full Body on ${watch?.peerName ?: "your watch"}"
                    else -> "Full Body · 5 exercises · 30 s rest"
                },
                onPlay = {
                    when (bowflexMode) {
                        1 -> nav.go(Routes.PR3000)
                        2 -> startAfterCountdown("Bowflex 80 lb", Glyph.MACHINE) { c.controller.startRoutine(Seed.Ids.PR3000_80_ROUTINE); nav.replace(Routes.PR3000) }
                        3 -> scope.launch { message = c.sync.startOnWatch(Seed.Ids.PR3000_ROUTINE.value) ?: "Started on ${watch?.peerName ?: "your watch"}." }
                        else -> startAfterCountdown("Bowflex PR3000", Glyph.MACHINE) { c.controller.startRoutine(Seed.Ids.PR3000_ROUTINE); nav.replace(Routes.PR3000) }
                    }
                },
                playEnabled = bowflexMode == 1 || (idle && (bowflexMode != 3 || watch != null)),
                live = live("bowflex"),
            ) {
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    OptionTile("Full Body", bowflexMode == 0, { bowflexMode = 0 }, Modifier.weight(1f), "routine")
                    OptionTile("Machine", bowflexMode == 1, { bowflexMode = 1 }, Modifier.weight(1f), "pick exercise")
                }
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    if (has80) OptionTile("80 lb", bowflexMode == 2, { bowflexMode = 2 }, Modifier.weight(1f), "per side")
                    OptionTile("On watch", bowflexMode == 3, { bowflexMode = 3 }, Modifier.weight(1f), watch?.peerName ?: "not connected")
                }
            }

            StrengthCard(Glyph.PUSH_UP, "Push-ups", Seed.Ids.PUSH_UP, idle, ::startAfterCountdown, nav, live("Push-ups"))
            StrengthCard(Glyph.WALL_PUSH_UP, "Wall push-ups", Seed.Ids.WALL_PUSH_UP, idle, ::startAfterCountdown, nav, live("Wall push-ups"))

            // Outdoor walk on this phone or on the watch.
            var walkOnWatch by rememberSaveable { mutableStateOf(false) }
            ActivityCard(
                Glyph.WALK, "Outdoor walk", "Distance, pace, steps and calories",
                onPlay = {
                    if (walkOnWatch) {
                        scope.launch { message = c.sync.startOnWatch(REMOTE_OUTDOOR_WALK) ?: "Outdoor walk started on ${watch?.peerName ?: "your watch"}." }
                    } else {
                        startAfterCountdown("Outdoor walk", Glyph.WALK) { c.controller.start("Outdoor walk", null, listOf(ExerciseId("ex.cardio.walk"))); nav.replace(Routes.WORKOUT) }
                    }
                },
                playEnabled = idle && (!walkOnWatch || watch != null),
                live = live("walk"),
            ) {
                if (!walkOnWatch) FollowRoutePicker(OutdoorActivity.WALK, nav)
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    OptionTile("This phone", !walkOnWatch, { walkOnWatch = false }, Modifier.weight(1f), "GPS")
                    OptionTile("On watch", walkOnWatch, { walkOnWatch = true }, Modifier.weight(1f), if (watch != null) watch.peerName else "not connected")
                }
                AnimatedVisibility(message != null, enter = expandVertically() + fadeIn(), exit = shrinkVertically() + fadeOut()) {
                    Text(message.orEmpty(), style = MaterialTheme.typography.bodyMedium, color = scheme.primary)
                }
            }

            ActivityCard(Glyph.RUN, "Outdoor run", "GPS distance and pace", onPlay = {
                startAfterCountdown("Outdoor run", Glyph.RUN) { c.controller.start("Outdoor run", null, listOf(ExerciseId("ex.cardio.run"))); nav.replace(Routes.WORKOUT) }
            }, playEnabled = idle, live = live("run")) { FollowRoutePicker(OutdoorActivity.RUN, nav) }

            ActivityCard(Glyph.CYCLE, "Outdoor cycle", "GPS distance and speed", onPlay = {
                startAfterCountdown("Outdoor cycle", Glyph.CYCLE) { c.controller.start("Outdoor cycle", null, listOf(ExerciseId("ex.cardio.cycle"))); nav.replace(Routes.WORKOUT) }
            }, playEnabled = idle, live = live("cycle")) { FollowRoutePicker(OutdoorActivity.CYCLE, nav) }

            ActivityCard(Glyph.CUSTOM, "Custom workout", "Any exercises, your routines", onPlay = {
                scope.launch { c.controller.start("Workout", null, emptyList()); nav.go(Routes.WORKOUT) }
            }, playEnabled = idle, live = live("custom")) {
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    OptionTile("Routines", false, { nav.go(Routes.ROUTINES) }, Modifier.weight(1f), "start or edit")
                    OptionTile("Exercises", false, { nav.go(Routes.CATALOG) }, Modifier.weight(1f), "catalog")
                }
            }

            WalkDetectionSettings()
            Spacer(Modifier.height(BOTTOM_BAR_SPACE))
        }
    }

    pending?.let { p ->
        ReadyCountdown(
            p.title, p.glyph,
            onDone = {
                pending = null
                scope.launch { if (c.active.value == null) p.run() }
            },
            onCancel = { pending = null },
        )
    }
}

/** Push-up style card: tap tiles to cycle sets, reps and rest, then play. */
@Composable
private fun StrengthCard(
    glyph: Glyph,
    title: String,
    exercise: ExerciseId,
    idle: Boolean,
    start: (String, Glyph, suspend () -> Unit) -> Unit,
    nav: Navigator,
    live: LiveCard? = null,
) {
    val c = LocalContainer.current
    var sets by rememberSaveable(title) { mutableStateOf(3) }
    var reps by rememberSaveable(title) { mutableStateOf(10) }
    var rest by rememberSaveable(title) { mutableStateOf(30) }
    ActivityCard(glyph, title, "$sets × $reps reps · ${formatRest(rest)} rest", onPlay = {
        start(title, glyph) {
            c.controller.startWith(title, null, listOf(SessionExercise(exercise, targetSets = sets, targetReps = reps, restSec = rest)))
            nav.replace(Routes.WORKOUT)
        }
    }, playEnabled = idle, live = live) {
        // Reps, sets and rest each adjust with − and + before pressing play.
        CardStepper("$reps", "reps per set", "reps", { reps = (reps - 1).coerceAtLeast(1) }, { reps = (reps + 1).coerceAtMost(app.repulse.core.model.Limits.MAX_REPS) })
        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            CardStepper("$sets", "sets", "sets", { sets = (sets - 1).coerceAtLeast(1) }, { sets = (sets + 1).coerceAtMost(app.repulse.core.model.Targets.MAX_SETS) }, Modifier.weight(1f), compact = true)
            CardStepper(formatRest(rest), "rest", "rest", { rest = (rest - 15).coerceAtLeast(15) }, { rest = (rest + 15).coerceAtMost(300) }, Modifier.weight(1f), compact = true)
        }
    }
}

/** "−  10 reps per set  +" on a strength card: big targets for a quick change before pressing play. */
@Composable
private fun CardStepper(
    value: String,
    label: String,
    what: String,
    onMinus: () -> Unit,
    onPlus: () -> Unit,
    modifier: Modifier = Modifier,
    compact: Boolean = false,
) {
    val scheme = MaterialTheme.colorScheme
    val button = if (compact) 40.dp else 52.dp
    Row(
        modifier.fillMaxWidth().heightIn(min = 64.dp).clip(RoundedCornerShape(20.dp)).background(scheme.primaryContainer).padding(horizontal = 4.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        CircleButton(Glyph.MINUS, "Less $what", onMinus, size = button, tint = scheme.primary)
        Column(Modifier.weight(1f).semantics(mergeDescendants = true) {}, horizontalAlignment = Alignment.CenterHorizontally) {
            Text(value, style = NumberStyle.copy(fontSize = if (compact) 22.sp else 28.sp), color = scheme.primary, maxLines = 1)
            Text(label, style = MaterialTheme.typography.bodySmall, color = scheme.onSurfaceVariant, maxLines = 1)
        }
        CircleButton(Glyph.PLUS, "More $what", onPlus, size = button, tint = scheme.primary)
    }
}

/** 30 → "30s", 90 → "1:30". */
private fun formatRest(sec: Int): String = if (sec < 60) "${sec}s" else "${sec / 60}:${"%02d".format(sec % 60)}"

/** Which Workout-tab card a running session belongs to. */
private fun cardKind(s: app.repulse.core.model.WorkoutSession): String = when (OutdoorActivity.of(s)) {
    OutdoorActivity.WALK -> "walk"
    OutdoorActivity.RUN -> "run"
    OutdoorActivity.CYCLE -> "cycle"
    null -> when {
        s.routineId == Seed.Ids.PR3000_ROUTINE || s.routineId == Seed.Ids.PR3000_80_ROUTINE || s.title.contains("Bowflex", true) -> "bowflex"
        s.title == "Push-ups" -> "Push-ups"
        s.title == "Wall push-ups" -> "Wall push-ups"
        else -> "custom"
    }
}
