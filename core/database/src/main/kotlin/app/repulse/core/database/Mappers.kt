package app.repulse.core.database

import app.repulse.core.model.ActiveClock
import app.repulse.core.model.Distance
import app.repulse.core.model.DistanceUnit
import app.repulse.core.model.Exercise
import app.repulse.core.model.ExerciseId
import app.repulse.core.model.ExerciseKind
import app.repulse.core.model.Measurement
import app.repulse.core.model.Pr3000Station
import app.repulse.core.model.RestTimer
import app.repulse.core.model.Rod
import app.repulse.core.model.RodId
import app.repulse.core.model.RodLoad
import app.repulse.core.model.RodPick
import app.repulse.core.model.RodPreset
import app.repulse.core.model.PresetId
import app.repulse.core.model.Routine
import app.repulse.core.model.RoutineEntry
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
import kotlinx.serialization.Serializable
import kotlinx.serialization.builtins.ListSerializer
import kotlinx.serialization.json.Json
import java.time.Instant

@Serializable
internal data class RodPickDto(val id: String, val side: String, val label: String, val lb: Int)

internal val json = Json { ignoreUnknownKeys = true }

internal fun encodeRods(load: RodLoad): String =
    json.encodeToString(ListSerializer(RodPickDto.serializer()), load.picks.map { RodPickDto(it.rodId.value, it.side.name, it.label, it.nominalLb) })

internal fun decodeRods(text: String): RodLoad =
    RodLoad(json.decodeFromString(ListSerializer(RodPickDto.serializer()), text).map { RodPick(RodId(it.id), Side.valueOf(it.side), it.label, it.lb) })

internal fun ExerciseEntity.toModel() = Exercise(
    id = ExerciseId(id),
    name = name,
    kind = ExerciseKind.valueOf(kind),
    station = station?.let { Pr3000Station.valueOf(it) },
    stationVerified = stationVerified,
    manualName = manualName,
    stationNote = stationNote,
    builtIn = builtIn,
    archived = archived,
)

internal fun Exercise.toEntity() = ExerciseEntity(id.value, name, kind.name, station?.name, stationVerified, manualName, stationNote, builtIn, archived)

internal fun RodEntity.toModel() = Rod(RodId(id), Side.valueOf(side), nominalLb, position, retired)
internal fun Rod.toEntity() = RodEntity(id.value, side.name, nominalLb, position, retired)

private fun csv(list: List<Int>) = list.joinToString(",")
private fun parseCsv(text: String) = text.split(',').mapNotNull { it.trim().toIntOrNull() }

internal fun RodPresetEntity.toModel() = RodPreset(PresetId(id), name, parseCsv(leftLb), parseCsv(rightLb))
internal fun RodPreset.toEntity() = RodPresetEntity(id.value, name, csv(leftLb), csv(rightLb))

internal fun Routine.toEntity(now: Long) = RoutineEntity(id.value, name, builtIn, false, now)
internal fun Routine.entryEntities() = entries.mapIndexed { i, e -> RoutineEntryEntity(id.value, i, e.exerciseId.value, e.targetSets, e.targetReps, e.restSec) }
internal fun RoutineEntity.toModel(entries: List<RoutineEntryEntity>) = Routine(
    RoutineId(id), name,
    entries.sortedBy { it.position }.map { RoutineEntry(ExerciseId(it.exerciseId), it.targetSets, it.targetReps, it.restSec) },
    builtIn,
)

internal fun SetRevisionEntity.toModel() = SetEntry(
    id = SetId(setId),
    sessionId = SessionId(sessionId),
    exerciseId = ExerciseId(exerciseId),
    revision = revision,
    measurement = Measurement(
        reps = reps,
        weight = if (weightValue != null && weightUnit != null) Weight(weightValue, WeightUnit.valueOf(weightUnit)) else null,
        rods = rodsJson?.let { decodeRods(it) },
        durationSec = durationSec,
        distance = if (distanceValue != null && distanceUnit != null) Distance(distanceValue, DistanceUnit.valueOf(distanceUnit)) else null,
    ),
    completedAt = Instant.ofEpochMilli(completedAtMs),
    offsetSeconds = offsetSec,
    deleted = deleted,
    note = note,
)

internal fun SetEntry.toEntity() = SetRevisionEntity(
    setId = id.value,
    revision = revision,
    sessionId = sessionId.value,
    exerciseId = exerciseId.value,
    reps = measurement.reps,
    weightValue = measurement.weight?.value,
    weightUnit = measurement.weight?.unit?.name,
    rodsJson = measurement.rods?.let { encodeRods(it) },
    durationSec = measurement.durationSec,
    distanceValue = measurement.distance?.value,
    distanceUnit = measurement.distance?.unit?.name,
    completedAtMs = completedAt.toEpochMilli(),
    offsetSec = offsetSeconds,
    deleted = deleted,
    note = note,
)

internal fun WorkoutSession.toEntity() = SessionEntity(
    id = id.value,
    title = title,
    routineId = routineId?.value,
    status = status.name,
    startedAtMs = startedAt.toEpochMilli(),
    startOffsetSec = startOffsetSeconds,
    endedAtMs = endedAt?.toEpochMilli(),
    endOffsetSec = endOffsetSeconds,
    currentIndex = currentIndex,
    activeAccumulatedMs = clock.accumulatedMs,
    activeSinceElapsedMs = clock.runningSinceElapsedMs,
    activeSinceBootId = clock.runningSinceBootId,
    activeSinceWallMs = clock.runningSinceWall?.toEpochMilli(),
    restStartedAtMs = rest?.startedAt?.toEpochMilli(),
    restDurationSec = rest?.durationSec,
    restDeadlineElapsedMs = rest?.deadlineElapsedMs,
    restBootId = rest?.bootId,
    restDeadlineWallMs = rest?.deadlineWall?.toEpochMilli(),
    restAlerted = rest?.alerted ?: false,
    revision = revision,
)

internal fun SessionEntity.toModel(exercises: List<SessionExerciseEntity>, sets: List<SetRevisionEntity>): WorkoutSession {
    val rest = if (restStartedAtMs != null && restDurationSec != null && restDeadlineElapsedMs != null && restBootId != null && restDeadlineWallMs != null) {
        RestTimer(Instant.ofEpochMilli(restStartedAtMs), restDurationSec, restDeadlineElapsedMs, restBootId, Instant.ofEpochMilli(restDeadlineWallMs), restAlerted)
    } else null
    return WorkoutSession(
        id = SessionId(id),
        title = title,
        routineId = routineId?.let { RoutineId(it) },
        status = SessionStatus.valueOf(status),
        startedAt = Instant.ofEpochMilli(startedAtMs),
        startOffsetSeconds = startOffsetSec,
        endedAt = endedAtMs?.let { Instant.ofEpochMilli(it) },
        endOffsetSeconds = endOffsetSec,
        exercises = exercises.sortedBy { it.position }.map { SessionExercise(ExerciseId(it.exerciseId), it.skipped, it.targetSets, it.targetReps, it.restSec) },
        currentIndex = currentIndex,
        sets = sets.map { it.toModel() },
        rest = rest,
        clock = ActiveClock(activeAccumulatedMs, activeSinceElapsedMs, activeSinceBootId, activeSinceWallMs?.let { Instant.ofEpochMilli(it) }),
        revision = revision,
    )
}
