package app.repulse.core.workout

import app.repulse.core.model.Exercise
import app.repulse.core.model.ExerciseId
import app.repulse.core.model.Limits
import app.repulse.core.model.Measurement
import app.repulse.core.model.RoutineId
import app.repulse.core.model.SessionExercise
import app.repulse.core.model.SessionId
import app.repulse.core.model.SessionStatus
import app.repulse.core.model.SetEntry
import app.repulse.core.model.SetId
import app.repulse.core.model.SetValidator
import app.repulse.core.model.Targets
import app.repulse.core.model.WorkoutSession

sealed interface WorkoutCommand {
    data class AddSet(val setId: SetId, val exerciseId: ExerciseId, val measurement: Measurement, val note: String? = null) : WorkoutCommand
    /** History correction: writes a new revision. Allowed on open and finished sessions. */
    data class AmendSet(val setId: SetId, val measurement: Measurement) : WorkoutCommand
    data class DeleteSet(val setId: SetId) : WorkoutCommand
    data class AddExercise(val exerciseId: ExerciseId, val select: Boolean = true) : WorkoutCommand
    data class SelectExercise(val index: Int) : WorkoutCommand
    data class SetSkipped(val index: Int, val skipped: Boolean) : WorkoutCommand
    data class MoveExercise(val from: Int, val to: Int) : WorkoutCommand
    /** Sets or clears targets for one exercise in this workout. Null means "no target". */
    data class SetTargets(val index: Int, val targetSets: Int?, val targetReps: Int?, val restSec: Int?) : WorkoutCommand
    data class StartRest(val durationSec: Int) : WorkoutCommand
    data class ExtendRest(val deltaSec: Int) : WorkoutCommand
    data object CancelRest : WorkoutCommand
    data object MarkRestAlerted : WorkoutCommand
    data object Pause : WorkoutCommand
    data object Resume : WorkoutCommand
    data object Finish : WorkoutCommand
    data object DeleteSession : WorkoutCommand
}

sealed interface WorkoutError {
    data object NotActive : WorkoutError
    data object NotFinished : WorkoutError
    data object UnknownSet : WorkoutError
    data object UnknownExercise : WorkoutError
    data object NoRest : WorkoutError
    data class OutOfRange(val what: String) : WorkoutError
    data class Invalid(val problems: List<String>) : WorkoutError
}

sealed interface Outcome {
    /** [appended] are new immutable set revisions to persist with [session] in one transaction. */
    data class Ok(val session: WorkoutSession, val appended: List<SetEntry> = emptyList(), val changed: Boolean = true) : Outcome
    data class Rejected(val error: WorkoutError) : Outcome
}

/** Pure state machine. No I/O; the clock and catalog are supplied by the caller. */
class WorkoutEngine(private val clock: WorkoutClock) {

    fun start(id: SessionId, title: String, routineId: RoutineId?, exerciseIds: List<ExerciseId>): WorkoutSession =
        startWith(id, title, routineId, exerciseIds.map { SessionExercise(it) })

    /** Starts with per-exercise targets (sets, reps, rest), e.g. copied from a routine. */
    fun startWith(id: SessionId, title: String, routineId: RoutineId?, exercises: List<SessionExercise>): WorkoutSession {
        val now = clock.now()
        return WorkoutSession(
            id = id,
            title = title,
            routineId = routineId,
            status = SessionStatus.ACTIVE,
            startedAt = now,
            startOffsetSeconds = clock.offsetSecondsAt(now),
            exercises = exercises,
            currentIndex = 0,
            clock = ActiveTime.running(clock),
            revision = 1,
        )
    }

    fun apply(session: WorkoutSession, command: WorkoutCommand, catalog: (ExerciseId) -> Exercise?): Outcome {
        val result = reduce(session, command, catalog)
        return if (result is Outcome.Ok && result.changed) result.copy(session = result.session.copy(revision = session.revision + 1)) else result
    }

    private fun reduce(s: WorkoutSession, c: WorkoutCommand, catalog: (ExerciseId) -> Exercise?): Outcome {
        val active = s.status == SessionStatus.ACTIVE
        return when (c) {
            is WorkoutCommand.AddSet -> {
                if (!active) return reject(WorkoutError.NotActive)
                // Duplicate requests with the same set ID are acknowledged without a second write.
                if (s.sets.any { it.id == c.setId }) return Outcome.Ok(s, changed = false)
                val exercise = catalog(c.exerciseId) ?: return reject(WorkoutError.UnknownExercise)
                val problems = SetValidator.validate(exercise.kind, c.measurement)
                if (problems.isNotEmpty()) return reject(WorkoutError.Invalid(problems))
                val now = clock.now()
                val entry = SetEntry(c.setId, s.id, c.exerciseId, 1, c.measurement, now, clock.offsetSecondsAt(now), note = c.note)
                var exercises = s.exercises
                var index = exercises.indexOfFirst { it.exerciseId == c.exerciseId }
                if (index < 0) {
                    exercises = exercises + SessionExercise(c.exerciseId)
                    index = exercises.lastIndex
                }
                exercises = exercises.mapIndexed { i, e -> if (i == index) e.copy(skipped = false) else e }
                val next = s.copy(exercises = exercises, currentIndex = index, sets = s.sets + entry)
                // Once the target number of sets is done, move on to the next exercise still to do.
                val target = exercises[index].targetSets
                val current = if (target != null && next.setsFor(c.exerciseId).size >= target) nextPendingIndex(next, index) ?: index else index
                Outcome.Ok(next.copy(currentIndex = current), listOf(entry))
            }
            is WorkoutCommand.SetTargets -> {
                if (!s.isOpen) return reject(WorkoutError.NotActive)
                if (c.index !in s.exercises.indices) return reject(WorkoutError.OutOfRange("exercise"))
                if (!Targets.validSets(c.targetSets)) return reject(WorkoutError.OutOfRange("number of sets"))
                if (!Targets.validReps(c.targetReps)) return reject(WorkoutError.OutOfRange("number of reps"))
                if (!Targets.validRest(c.restSec)) return reject(WorkoutError.OutOfRange("rest"))
                val old = s.exercises[c.index]
                val updated = old.copy(targetSets = c.targetSets, targetReps = c.targetReps, restSec = c.restSec)
                if (updated == old) Outcome.Ok(s, changed = false)
                else Outcome.Ok(s.copy(exercises = s.exercises.mapIndexed { i, e -> if (i == c.index) updated else e }))
            }
            is WorkoutCommand.AmendSet -> {
                if (s.status == SessionStatus.DELETED) return reject(WorkoutError.NotActive)
                val old = s.sets.firstOrNull { it.id == c.setId && !it.deleted } ?: return reject(WorkoutError.UnknownSet)
                val exercise = catalog(old.exerciseId) ?: return reject(WorkoutError.UnknownExercise)
                val problems = SetValidator.validate(exercise.kind, c.measurement)
                if (problems.isNotEmpty()) return reject(WorkoutError.Invalid(problems))
                if (old.measurement == c.measurement) return Outcome.Ok(s, changed = false)
                val next = old.copy(revision = old.revision + 1, measurement = c.measurement)
                Outcome.Ok(s.copy(sets = s.sets.map { if (it.id == c.setId) next else it }), listOf(next))
            }
            is WorkoutCommand.DeleteSet -> {
                if (s.status == SessionStatus.DELETED) return reject(WorkoutError.NotActive)
                val old = s.sets.firstOrNull { it.id == c.setId } ?: return reject(WorkoutError.UnknownSet)
                if (old.deleted) return Outcome.Ok(s, changed = false)
                val tomb = old.copy(revision = old.revision + 1, deleted = true)
                Outcome.Ok(s.copy(sets = s.sets.map { if (it.id == c.setId) tomb else it }), listOf(tomb))
            }
            is WorkoutCommand.AddExercise -> {
                if (!s.isOpen) return reject(WorkoutError.NotActive)
                catalog(c.exerciseId) ?: return reject(WorkoutError.UnknownExercise)
                val existing = s.exercises.indexOfFirst { it.exerciseId == c.exerciseId }
                if (existing >= 0) {
                    return if (c.select && existing != s.currentIndex) Outcome.Ok(s.copy(currentIndex = existing)) else Outcome.Ok(s, changed = false)
                }
                val list = s.exercises + SessionExercise(c.exerciseId)
                Outcome.Ok(s.copy(exercises = list, currentIndex = if (c.select) list.lastIndex else s.currentIndex))
            }
            is WorkoutCommand.SelectExercise -> {
                if (!s.isOpen) return reject(WorkoutError.NotActive)
                if (c.index !in s.exercises.indices) return reject(WorkoutError.OutOfRange("exercise"))
                if (c.index == s.currentIndex) Outcome.Ok(s, changed = false) else Outcome.Ok(s.copy(currentIndex = c.index))
            }
            is WorkoutCommand.SetSkipped -> {
                if (!s.isOpen) return reject(WorkoutError.NotActive)
                if (c.index !in s.exercises.indices) return reject(WorkoutError.OutOfRange("exercise"))
                val list = s.exercises.mapIndexed { i, e -> if (i == c.index) e.copy(skipped = c.skipped) else e }
                // Skipping the current exercise advances to the next one that is not skipped.
                val next = if (c.skipped && c.index == s.currentIndex) {
                    (c.index + 1 until list.size).firstOrNull { !list[it].skipped } ?: s.currentIndex
                } else s.currentIndex
                Outcome.Ok(s.copy(exercises = list, currentIndex = next))
            }
            is WorkoutCommand.MoveExercise -> {
                if (!s.isOpen) return reject(WorkoutError.NotActive)
                if (c.from !in s.exercises.indices || c.to !in s.exercises.indices) return reject(WorkoutError.OutOfRange("exercise"))
                if (c.from == c.to) return Outcome.Ok(s, changed = false)
                val current = s.exercises[s.currentIndex.coerceIn(s.exercises.indices)]
                val list = s.exercises.toMutableList().apply { add(c.to, removeAt(c.from)) }
                Outcome.Ok(s.copy(exercises = list, currentIndex = list.indexOf(current)))
            }
            is WorkoutCommand.StartRest -> {
                if (!active) return reject(WorkoutError.NotActive)
                if (c.durationSec !in Limits.MIN_REST_SEC..Limits.MAX_REST_SEC) return reject(WorkoutError.OutOfRange("rest"))
                Outcome.Ok(s.copy(rest = RestPolicy.start(clock, c.durationSec)))
            }
            is WorkoutCommand.ExtendRest -> {
                if (!active) return reject(WorkoutError.NotActive)
                val rest = s.rest ?: return reject(WorkoutError.NoRest)
                Outcome.Ok(s.copy(rest = RestPolicy.extend(rest, c.deltaSec)))
            }
            WorkoutCommand.CancelRest -> {
                if (!s.isOpen) return reject(WorkoutError.NotActive)
                if (s.rest == null) Outcome.Ok(s, changed = false) else Outcome.Ok(s.copy(rest = null))
            }
            WorkoutCommand.MarkRestAlerted -> {
                val rest = s.rest ?: return Outcome.Ok(s, changed = false)
                if (rest.alerted) Outcome.Ok(s, changed = false) else Outcome.Ok(s.copy(rest = rest.copy(alerted = true)))
            }
            WorkoutCommand.Pause -> when (s.status) {
                SessionStatus.ACTIVE -> Outcome.Ok(s.copy(status = SessionStatus.PAUSED, clock = ActiveTime.pause(s.clock, clock), rest = null))
                SessionStatus.PAUSED -> Outcome.Ok(s, changed = false)
                else -> reject(WorkoutError.NotActive)
            }
            WorkoutCommand.Resume -> when (s.status) {
                SessionStatus.PAUSED -> Outcome.Ok(s.copy(status = SessionStatus.ACTIVE, clock = ActiveTime.resume(s.clock, clock)))
                SessionStatus.ACTIVE -> Outcome.Ok(s, changed = false)
                else -> reject(WorkoutError.NotActive)
            }
            WorkoutCommand.Finish -> when (s.status) {
                SessionStatus.ACTIVE, SessionStatus.PAUSED -> {
                    val now = clock.now()
                    Outcome.Ok(
                        s.copy(
                            status = SessionStatus.FINISHED,
                            endedAt = now,
                            endOffsetSeconds = clock.offsetSecondsAt(now),
                            clock = ActiveTime.pause(s.clock, clock),
                            rest = null,
                        ),
                    )
                }
                // A repeated finish (double tap, retried request) is a no-op, not an error.
                SessionStatus.FINISHED -> Outcome.Ok(s, changed = false)
                SessionStatus.DELETED -> reject(WorkoutError.NotActive)
            }
            WorkoutCommand.DeleteSession -> when (s.status) {
                SessionStatus.FINISHED -> Outcome.Ok(s.copy(status = SessionStatus.DELETED))
                SessionStatus.DELETED -> Outcome.Ok(s, changed = false)
                else -> reject(WorkoutError.NotFinished)
            }
        }
    }

    private fun reject(error: WorkoutError) = Outcome.Rejected(error)

    /** The next exercise after [from] that is not skipped and has not reached its target (wrapping round). */
    private fun nextPendingIndex(s: WorkoutSession, from: Int): Int? {
        val n = s.exercises.size
        return (1 until n).map { (from + it) % n }.firstOrNull { i ->
            val e = s.exercises[i]
            val done = s.setsFor(e.exerciseId).size
            !e.skipped && (e.targetSets?.let { done < it } ?: (done == 0))
        }
    }
}

fun WorkoutError.message(): String = when (this) {
    WorkoutError.NotActive -> "This workout isn't active."
    WorkoutError.NotFinished -> "Finish the workout first."
    WorkoutError.UnknownSet -> "That set no longer exists."
    WorkoutError.UnknownExercise -> "That exercise is not in the catalog."
    WorkoutError.NoRest -> "No rest timer is running."
    is WorkoutError.OutOfRange -> "That $what is out of range."
    is WorkoutError.Invalid -> problems.joinToString(". ")
}
