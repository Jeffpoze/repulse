package app.repulse.shared

import app.repulse.core.model.ExerciseId
import app.repulse.core.model.ExerciseKind
import app.repulse.core.model.Measurement
import app.repulse.core.model.RoutineId
import app.repulse.core.model.Seed
import app.repulse.core.model.SessionExercise
import app.repulse.core.model.SessionStatus
import app.repulse.core.model.SetId
import app.repulse.core.model.WorkoutSession
import app.repulse.core.model.epochMs
import app.repulse.core.model.formatDuration
import app.repulse.core.model.progress
import app.repulse.core.model.restSecFor
import app.repulse.core.workout.ActiveTime
import app.repulse.core.workout.LiveWorkout
import app.repulse.core.workout.Outcome
import app.repulse.core.workout.RestPolicy
import app.repulse.core.workout.SetCoach
import app.repulse.core.workout.SetFeel
import app.repulse.core.workout.WorkoutCommand
import app.repulse.core.workout.WorkoutController
import app.repulse.core.workout.clockText
import app.repulse.core.workout.message
import kotlinx.coroutines.runBlocking

/** An exercise you can start from the Workout screen. */
data class ChoiceItem(val id: String, val name: String, val kind: String, val sets: Int, val reps: Int, val restSec: Int)

/** Everything the live workout screen, the Live Activity and the watch show, worked out once. */
data class LiveState(
    val sessionId: String,
    val title: String,
    val exerciseName: String,
    val usesReps: Boolean,
    val paused: Boolean,
    val elapsedMs: Long,
    /** -1 when not resting. */
    val restLeftMs: Long,
    val restTotalSec: Int,
    /** 5…1 in the last five seconds of a rest, else 0. */
    val countdown: Int,
    val setLabel: String,
    val setsDone: Int,
    /** 0 without a target. */
    val setsTarget: Int,
    val plannedReps: Int,
    val totalReps: Int,
    val clockText: String,
    val restText: String,
    /** Wall-clock times for the system timers (epoch ms): when the running time was 0, and when the rest ends (0 if none). */
    val timerStartEpochMs: Long,
    val restEndEpochMs: Long,
)

/** A finished workout in History. */
data class HistoryItem(val id: String, val title: String, val startedAtEpochMs: Long, val sets: Int, val reps: Int, val durationText: String)

/**
 * The REPULSE workout engine for the iPhone and Apple Watch apps, with simple calls for Swift.
 * Workouts are kept in a JSON file; [persist] is called with the new contents after each change.
 * Everything runs on the caller's thread (the main thread in the apps).
 */
class RepulseApp(storedJson: String?, private val persist: (String) -> Unit) {
    private val clock = AppleClock()
    private val sessions = StoredSessions(
        storedJson?.let { runCatching { storageJson.decodeFromString(StoredDb.serializer(), it) }.getOrNull() } ?: StoredDb(),
        persist,
    )
    private val catalog = SeedCatalog()
    private val controller = WorkoutController(sessions, catalog, clock)
    private val names = Seed.exercises.associate { it.id to it.name }
    private val kinds = Seed.exercises.associate { it.id to it.kind }

    /** Reps for the next set (changed with − / +, or by a set rating). Reset when the exercise changes. */
    private var planned: Pair<String, Int>? = null

    private fun active(): WorkoutSession? = sessions.current.values.firstOrNull { it.isOpen }

    fun choices(): List<ChoiceItem> = listOf(
        ChoiceItem(Seed.Ids.PUSH_UP.value, "Push-ups", ExerciseKind.BODYWEIGHT.name, 3, 10, 30),
        ChoiceItem(Seed.Ids.WALL_PUSH_UP.value, "Wall push-ups", ExerciseKind.BODYWEIGHT.name, 3, 10, 30),
    )

    fun hasActive(): Boolean = active() != null

    /** Starts one exercise with targets; returns false if a workout is already open. */
    fun startExercise(exerciseId: String, sets: Int, reps: Int, restSec: Int): Boolean = runBlocking {
        if (active() != null) return@runBlocking false
        val id = ExerciseId(exerciseId)
        controller.startWith(names[id] ?: "Workout", null, listOf(SessionExercise(id, targetSets = sets, targetReps = reps, restSec = restSec)))
        planned = null
        true
    }

    fun startRoutine(routineId: String): Boolean = runBlocking {
        if (active() != null) return@runBlocking false
        controller.startRoutine(RoutineId(routineId)) != null
    }

    fun live(): LiveState? {
        val s = active() ?: return null
        val e = s.exercises.getOrNull(s.currentIndex)
        val p = s.progress(s.currentIndex)
        val paused = s.status == SessionStatus.PAUSED
        val elapsed = ActiveTime.elapsedMs(s.clock, clock)
        val left = s.rest?.let { RestPolicy.remainingMs(it, clock) }?.takeIf { it > 0 && !paused }
        val now = clock.now().epochMs()
        val key = "${s.id.value}:${s.currentIndex}"
        val reps = planned?.takeIf { it.first == key }?.second ?: e?.targetReps ?: 10
        return LiveState(
            sessionId = s.id.value,
            title = s.title,
            exerciseName = e?.let { names[it.exerciseId] } ?: "Choose exercise",
            usesReps = e?.let { kinds[it.exerciseId]?.usesReps } ?: false,
            paused = paused,
            elapsedMs = elapsed,
            restLeftMs = left ?: -1,
            restTotalSec = s.rest?.durationSec ?: 0,
            countdown = LiveWorkout.countdown(left) ?: 0,
            setLabel = LiveWorkout.setLabel(s) { names[it] } ?: "",
            setsDone = p?.done ?: 0,
            setsTarget = p?.target ?: 0,
            plannedReps = reps,
            totalReps = s.liveSets.sumOf { it.measurement.reps ?: 0 },
            clockText = clockText(elapsed),
            restText = left?.let { formatDuration((it + 999) / 1000) } ?: "",
            timerStartEpochMs = now - elapsed,
            restEndEpochMs = left?.let { now + it } ?: 0,
        )
    }

    fun setPlannedReps(reps: Int) {
        val s = active() ?: return
        planned = "${s.id.value}:${s.currentIndex}" to reps.coerceIn(1, 999)
    }

    /** Ends the set with [reps] and starts the rest. Returns an error message, or null when logged. */
    fun endSet(reps: Int): String? = runBlocking {
        val s = active() ?: return@runBlocking "No workout is open"
        val e = s.currentExerciseId ?: return@runBlocking "Choose an exercise first"
        val o = controller.dispatch(s.id, WorkoutCommand.AddSet(SetId(controller.newSetId()), e, Measurement(reps = reps)))
        if (o is Outcome.Rejected) return@runBlocking o.error.message()
        val after = (o as Outcome.Ok).session
        val target = after.progress(after.currentIndex)
        // Rest after every set except the last one of the workout.
        val last = target?.complete == true && after.exercises.drop(after.currentIndex + 1).none { !it.skipped }
        if (!last) controller.dispatch(s.id, WorkoutCommand.StartRest(after.restSecFor(e, 30)))
        null
    }

    /** How the last set felt: EASY, NORMAL or HARD. Applies the suggested reps and returns the message. */
    fun rateLastSet(feel: String): String {
        val s = active() ?: return ""
        val last = s.liveSets.maxByOrNull { it.completedAt.epochMs() } ?: return ""
        val kind = kinds[last.exerciseId] ?: return ""
        val suggestion = SetCoach.suggest(kind, SetFeel.valueOf(feel), last.measurement)
        suggestion.reps?.let { setPlannedReps(it) }
        return suggestion.message
    }

    fun pause() = command(WorkoutCommand.Pause)
    fun resume() = command(WorkoutCommand.Resume)
    fun skipRest() = command(WorkoutCommand.CancelRest)
    fun extendRest(seconds: Int) = command(WorkoutCommand.ExtendRest(seconds))
    fun finish() = command(WorkoutCommand.Finish)

    /** True once per rest, when it has just ended (for the rest-done buzz). */
    fun takeRestAlert(): Boolean = runBlocking {
        val s = active() ?: return@runBlocking false
        val rest = s.rest ?: return@runBlocking false
        if (s.status != SessionStatus.ACTIVE || !RestPolicy.shouldAlert(rest, clock)) return@runBlocking false
        val o = controller.dispatch(s.id, WorkoutCommand.MarkRestAlerted)
        o is Outcome.Ok && o.changed
    }

    fun history(): List<HistoryItem> = sessions.rows(sessions.current.values).mapNotNull { row ->
        val s = sessions.current[row.id] ?: return@mapNotNull null
        HistoryItem(
            id = s.id.value, title = s.title, startedAtEpochMs = s.startedAt.epochMs(), sets = s.liveSets.size,
            reps = s.liveSets.sumOf { it.measurement.reps ?: 0 },
            durationText = formatDuration(s.clock.accumulatedMs / 1000),
        )
    }

    /** Every workout as JSON (the same file the app keeps), for backups. */
    fun exportJson(): String = sessions.json()

    private fun command(c: WorkoutCommand): String? = runBlocking {
        val s = active() ?: return@runBlocking "No workout is open"
        (controller.dispatch(s.id, c) as? Outcome.Rejected)?.error?.message()
    }
}
