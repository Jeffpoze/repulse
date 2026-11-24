package app.repulse.shared

import app.repulse.core.model.ActiveClock
import app.repulse.core.model.Distance
import app.repulse.core.model.DistanceUnit
import app.repulse.core.model.ExerciseId
import app.repulse.core.model.Measurement
import app.repulse.core.model.RestTimer
import app.repulse.core.model.RodId
import app.repulse.core.model.RodLoad
import app.repulse.core.model.RodPick
import app.repulse.core.model.RoutineId
import app.repulse.core.model.SessionExercise
import app.repulse.core.model.SessionId
import app.repulse.core.model.SessionStatus
import app.repulse.core.model.SetEntry
import app.repulse.core.model.SetId
import app.repulse.core.model.Side
import app.repulse.core.model.Weight
import app.repulse.core.model.WeightUnit
import app.repulse.core.model.WorkoutSession
import app.repulse.core.model.epochMs
import app.repulse.core.model.instantOfEpochMs
import kotlinx.serialization.Serializable
import kotlinx.serialization.json.Json

/**
 * How the Apple apps keep workouts on the device: one JSON file with every workout (open ones
 * too, with their timers) and every set revision.
 */
@Serializable
internal data class StoredDb(
    val sessions: List<StoredSession> = emptyList(),
    val revisions: List<StoredSet> = emptyList(),
)

@Serializable
internal data class StoredSession(
    val id: String,
    val title: String,
    val routineId: String? = null,
    val status: String,
    val startedAtMs: Long,
    val startOffsetSec: Int,
    val endedAtMs: Long? = null,
    val endOffsetSec: Int? = null,
    val exercises: List<StoredExercise> = emptyList(),
    val currentIndex: Int = 0,
    val sets: List<StoredSet> = emptyList(),
    val rest: StoredRest? = null,
    val clock: StoredClock = StoredClock(),
    val revision: Long = 0,
)

@Serializable
internal data class StoredExercise(val exerciseId: String, val skipped: Boolean = false, val targetSets: Int? = null, val targetReps: Int? = null, val restSec: Int? = null)

@Serializable
internal data class StoredSet(
    val id: String,
    val sessionId: String,
    val exerciseId: String,
    val revision: Int,
    val reps: Int? = null,
    val weightValue: Double? = null,
    val weightUnit: String? = null,
    val rods: List<StoredRod>? = null,
    val durationSec: Int? = null,
    val distanceValue: Double? = null,
    val distanceUnit: String? = null,
    val completedAtMs: Long,
    val offsetSec: Int,
    val deleted: Boolean = false,
    val note: String? = null,
)

@Serializable
internal data class StoredRod(val rodId: String, val side: String, val label: String, val nominalLb: Int)

@Serializable
internal data class StoredRest(val startedAtMs: Long, val durationSec: Int, val deadlineElapsedMs: Long, val bootId: String, val deadlineWallMs: Long, val alerted: Boolean = false)

@Serializable
internal data class StoredClock(val accumulatedMs: Long = 0, val runningSinceElapsedMs: Long? = null, val runningSinceBootId: String? = null, val runningSinceWallMs: Long? = null)

internal val storageJson = Json { ignoreUnknownKeys = true; encodeDefaults = false }

internal fun SetEntry.stored() = StoredSet(
    id = id.value, sessionId = sessionId.value, exerciseId = exerciseId.value, revision = revision,
    reps = measurement.reps, weightValue = measurement.weight?.value, weightUnit = measurement.weight?.unit?.name,
    rods = measurement.rods?.picks?.map { StoredRod(it.rodId.value, it.side.name, it.label, it.nominalLb) },
    durationSec = measurement.durationSec, distanceValue = measurement.distance?.value, distanceUnit = measurement.distance?.unit?.name,
    completedAtMs = completedAt.epochMs(), offsetSec = offsetSeconds, deleted = deleted, note = note,
)

internal fun StoredSet.entry() = SetEntry(
    id = SetId(id), sessionId = SessionId(sessionId), exerciseId = ExerciseId(exerciseId), revision = revision,
    measurement = Measurement(
        reps = reps,
        weight = weightValue?.let { Weight(it, WeightUnit.valueOf(weightUnit ?: "LB")) },
        rods = rods?.let { list -> RodLoad(list.map { RodPick(RodId(it.rodId), Side.valueOf(it.side), it.label, it.nominalLb) }) },
        durationSec = durationSec,
        distance = distanceValue?.let { Distance(it, DistanceUnit.valueOf(distanceUnit ?: "METERS")) },
    ),
    completedAt = instantOfEpochMs(completedAtMs), offsetSeconds = offsetSec, deleted = deleted, note = note,
)

internal fun WorkoutSession.stored() = StoredSession(
    id = id.value, title = title, routineId = routineId?.value, status = status.name,
    startedAtMs = startedAt.epochMs(), startOffsetSec = startOffsetSeconds,
    endedAtMs = endedAt?.epochMs(), endOffsetSec = endOffsetSeconds,
    exercises = exercises.map { StoredExercise(it.exerciseId.value, it.skipped, it.targetSets, it.targetReps, it.restSec) },
    currentIndex = currentIndex, sets = sets.map { it.stored() },
    rest = rest?.let { StoredRest(it.startedAt.epochMs(), it.durationSec, it.deadlineElapsedMs, it.bootId, it.deadlineWall.epochMs(), it.alerted) },
    clock = StoredClock(clock.accumulatedMs, clock.runningSinceElapsedMs, clock.runningSinceBootId, clock.runningSinceWall?.epochMs()),
    revision = revision,
)

internal fun StoredSession.session() = WorkoutSession(
    id = SessionId(id), title = title, routineId = routineId?.let(::RoutineId), status = SessionStatus.valueOf(status),
    startedAt = instantOfEpochMs(startedAtMs), startOffsetSeconds = startOffsetSec,
    endedAt = endedAtMs?.let(::instantOfEpochMs), endOffsetSeconds = endOffsetSec,
    exercises = exercises.map { SessionExercise(ExerciseId(it.exerciseId), it.skipped, it.targetSets, it.targetReps, it.restSec) },
    currentIndex = currentIndex, sets = sets.map { it.entry() },
    rest = rest?.let { RestTimer(instantOfEpochMs(it.startedAtMs), it.durationSec, it.deadlineElapsedMs, it.bootId, instantOfEpochMs(it.deadlineWallMs), it.alerted) },
    clock = ActiveClock(clock.accumulatedMs, clock.runningSinceElapsedMs, clock.runningSinceBootId, clock.runningSinceWallMs?.let(::instantOfEpochMs)),
    revision = revision,
)
