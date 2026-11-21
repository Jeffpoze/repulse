package app.repulse.core.model

import java.time.Instant

enum class SessionStatus { ACTIVE, PAUSED, FINISHED, DELETED }

/** An exercise in a workout with optional targets copied from the routine (or set during the workout). */
data class SessionExercise(
    val exerciseId: ExerciseId,
    val skipped: Boolean = false,
    val targetSets: Int? = null,
    val targetReps: Int? = null,
    val restSec: Int? = null,
)

/** What was done in one set. Only the fields that apply to the exercise kind are set. */
data class Measurement(
    val reps: Int? = null,
    val weight: Weight? = null,
    val rods: RodLoad? = null,
    val durationSec: Int? = null,
    val distance: Distance? = null,
)

/**
 * One revision of a set. Revisions are immutable: a correction writes revision + 1 and a delete
 * writes a tombstone revision with [deleted] = true.
 */
data class SetEntry(
    val id: SetId,
    val sessionId: SessionId,
    val exerciseId: ExerciseId,
    val revision: Int,
    val measurement: Measurement,
    val completedAt: Instant,
    val offsetSeconds: Int,
    val deleted: Boolean = false,
    val note: String? = null,
)

/**
 * Rest countdown. Live countdown uses the monotonic deadline when still on the same boot; after a
 * reboot it falls back to the wall-clock deadline.
 */
data class RestTimer(
    val startedAt: Instant,
    val durationSec: Int,
    val deadlineElapsedMs: Long,
    val bootId: String,
    val deadlineWall: Instant,
    val alerted: Boolean = false,
)

/** Accumulated active time; [runningSinceElapsedMs] is null while paused or finished. */
data class ActiveClock(
    val accumulatedMs: Long = 0,
    val runningSinceElapsedMs: Long? = null,
    val runningSinceBootId: String? = null,
    val runningSinceWall: Instant? = null,
)

data class WorkoutSession(
    val id: SessionId,
    val title: String,
    val routineId: RoutineId?,
    val status: SessionStatus,
    val startedAt: Instant,
    val startOffsetSeconds: Int,
    val endedAt: Instant? = null,
    val endOffsetSeconds: Int? = null,
    val exercises: List<SessionExercise> = emptyList(),
    val currentIndex: Int = 0,
    /** Latest revision of every set, including tombstones. */
    val sets: List<SetEntry> = emptyList(),
    val rest: RestTimer? = null,
    val clock: ActiveClock = ActiveClock(),
    val revision: Long = 0,
) {
    val liveSets: List<SetEntry> get() = sets.filter { !it.deleted }
    val isOpen: Boolean get() = status == SessionStatus.ACTIVE || status == SessionStatus.PAUSED
    val currentExerciseId: ExerciseId? get() = exercises.getOrNull(currentIndex)?.exerciseId

    fun setsFor(exerciseId: ExerciseId): List<SetEntry> = liveSets.filter { it.exerciseId == exerciseId }
}

data class SessionTotals(
    val setCount: Int,
    /** Sum of reps × external weight, in lb. Excludes rods and bodyweight. */
    val freeWeightVolumeLb: Double,
    val bodyweightReps: Int,
    val rodSets: Int,
)

object SessionMath {
    fun totals(session: WorkoutSession, kindOf: (ExerciseId) -> ExerciseKind?): SessionTotals {
        var volume = 0.0
        var bwReps = 0
        var rodSets = 0
        val live = session.liveSets
        for (s in live) {
            when (kindOf(s.exerciseId)) {
                ExerciseKind.EXTERNAL_WEIGHT -> volume += (s.measurement.reps ?: 0) * (s.measurement.weight?.to(WeightUnit.LB) ?: 0.0)
                ExerciseKind.BODYWEIGHT -> bwReps += s.measurement.reps ?: 0
                ExerciseKind.ROD_MACHINE -> rodSets++
                else -> Unit
            }
        }
        return SessionTotals(live.size, volume, bwReps, rodSets)
    }
}

/** Rest after a set of [exerciseId]: the exercise's own rest if set, else [defaultSec]. */
fun WorkoutSession.restSecFor(exerciseId: ExerciseId, defaultSec: Int): Int =
    exercises.firstOrNull { it.exerciseId == exerciseId }?.restSec ?: defaultSec

/** "Set 2 of 3" style progress for the exercise at [index]; total is null without a target. */
data class SetProgress(val done: Int, val target: Int?) {
    val complete: Boolean get() = target != null && done >= target
    /** The number of the next set to do (1-based). */
    val next: Int get() = done + 1
}

fun WorkoutSession.progress(index: Int): SetProgress? =
    exercises.getOrNull(index)?.let { SetProgress(setsFor(it.exerciseId).size, it.targetSets) }
