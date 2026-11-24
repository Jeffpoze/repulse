package app.repulse.shared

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
import app.repulse.core.model.epochMs
import app.repulse.core.model.instantOfEpochMs
import app.repulse.core.sync.CaloriesDto
import app.repulse.core.sync.ExerciseDto
import app.repulse.core.sync.HeartRateDto
import app.repulse.core.sync.SessionDto
import app.repulse.core.sync.SessionExerciseDto
import app.repulse.core.sync.SetRevisionDto
import app.repulse.core.sync.Snapshot
import app.repulse.core.sync.SyncJson
import app.repulse.core.sync.SyncRules
import kotlinx.serialization.Serializable
import kotlinx.serialization.decodeFromString
import kotlinx.serialization.encodeToString
import kotlinx.serialization.json.Json

/**
 * How the Apple apps keep workouts, custom routines/exercises, Power Rods, HR samples and
 * watch calories on the device: one JSON document written atomically after each change.
 */
@Serializable
internal data class StoredDb(
    val sessions: List<StoredSession> = emptyList(),
    val revisions: List<StoredSet> = emptyList(),
    val settings: StoredSettings = StoredSettings(),
    val customExercises: List<StoredCustomExercise> = emptyList(),
    val archivedExerciseIds: List<String> = emptyList(),
    val customRoutines: List<StoredRoutine> = emptyList(),
    val archivedRoutineIds: List<String> = emptyList(),
    val customRods: List<StoredPowerRod> = emptyList(),
    val retiredRodIds: List<String> = emptyList(),
    val heartRate: List<StoredHeartRate> = emptyList(),
    val measuredCalories: Map<String, Double> = emptyMap(),
)

/** Your settings: body weight (for calories), default rest, auto rest and weight unit. */
@Serializable
internal data class StoredSettings(
    val bodyWeightKg: Double? = null,
    val defaultRestSec: Int = 30,
    val autoStartRest: Boolean = true,
    val weightUnit: String = "LB",
)

@Serializable
internal data class StoredCustomExercise(
    val id: String,
    val name: String,
    val kind: String,
    val station: String? = null,
    val manualName: String? = null,
    val stationNote: String? = null,
    val archived: Boolean = false,
)

@Serializable
internal data class StoredRoutine(
    val id: String,
    val name: String,
    val entries: List<StoredRoutineEntry> = emptyList(),
    val builtIn: Boolean = false,
)

@Serializable
internal data class StoredRoutineEntry(
    val exerciseId: String,
    val targetSets: Int? = null,
    val targetReps: Int? = null,
    val restSec: Int? = null,
)

@Serializable
internal data class StoredPowerRod(
    val id: String,
    val side: String,
    val nominalLb: Int,
    val position: Int,
    val retired: Boolean = false,
)

@Serializable
internal data class StoredHeartRate(
    val sessionId: String,
    val epochMs: Long,
    val bpm: Int,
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
internal data class StoredExercise(
    val exerciseId: String,
    val skipped: Boolean = false,
    val targetSets: Int? = null,
    val targetReps: Int? = null,
    val restSec: Int? = null,
)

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
internal data class StoredRest(
    val startedAtMs: Long,
    val durationSec: Int,
    val deadlineElapsedMs: Long,
    val bootId: String,
    val deadlineWallMs: Long,
    val alerted: Boolean = false,
)

@Serializable
internal data class StoredClock(
    val accumulatedMs: Long = 0,
    val runningSinceElapsedMs: Long? = null,
    val runningSinceBootId: String? = null,
    val runningSinceWallMs: Long? = null,
)

/** Matches Android's WorkoutBackup JSON format so backups transfer seamlessly between Pixel & iPhone. */
@Serializable
internal data class AndroidBackupDto(
    val format: String,
    val version: Int,
    val workouts: Snapshot,
    val exercises: List<ExerciseDto> = emptyList(),
)

/** Wire format for a single finished workout sent from standalone Apple Watch Ultra 2 to iPhone. */
@Serializable
internal data class RemoteWatchPayload(
    val session: StoredSession,
    val revisions: List<StoredSet> = emptyList(),
    val heartRate: List<StoredHeartRate> = emptyList(),
    val measuredTotalKcal: Double? = null,
)

internal val storageJson = Json { ignoreUnknownKeys = true; encodeDefaults = false }
internal const val BACKUP_FORMAT = "repulse-workout-backup"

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
        weight = weightValue?.let { Weight(it, runCatching { WeightUnit.valueOf(weightUnit ?: "LB") }.getOrDefault(WeightUnit.LB)) },
        rods = rods?.let { list -> RodLoad(list.map { RodPick(RodId(it.rodId), Side.valueOf(it.side), it.label, it.nominalLb) }) },
        durationSec = durationSec,
        distance = distanceValue?.let { Distance(it, runCatching { DistanceUnit.valueOf(distanceUnit ?: "METERS") }.getOrDefault(DistanceUnit.METERS)) },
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

internal fun Exercise.stored() = StoredCustomExercise(
    id = id.value, name = name, kind = kind.name, station = station?.name,
    manualName = manualName, stationNote = stationNote, archived = archived,
)

internal fun StoredCustomExercise.exercise() = Exercise(
    id = ExerciseId(id),
    name = name,
    kind = runCatching { ExerciseKind.valueOf(kind) }.getOrDefault(ExerciseKind.BODYWEIGHT),
    station = station?.let { runCatching { Pr3000Station.valueOf(it) }.getOrNull() },
    stationVerified = false,
    manualName = manualName,
    stationNote = stationNote,
    builtIn = false,
    archived = archived,
)

internal fun Routine.stored() = StoredRoutine(
    id = id.value,
    name = name,
    entries = entries.map { StoredRoutineEntry(it.exerciseId.value, it.targetSets, it.targetReps, it.restSec) },
    builtIn = builtIn,
)

internal fun StoredRoutine.routine() = Routine(
    id = RoutineId(id),
    name = name,
    entries = entries.map { RoutineEntry(ExerciseId(it.exerciseId), it.targetSets, it.targetReps, it.restSec) },
    builtIn = builtIn,
)

internal fun Rod.stored() = StoredPowerRod(id.value, side.name, nominalLb, position, retired)

internal fun StoredPowerRod.rod() = Rod(
    id = RodId(id),
    side = Side.valueOf(side),
    nominalLb = nominalLb.coerceIn(1, 1000),
    position = position,
    retired = retired,
)

// Android WorkoutBackup conversion helpers ----------------------------------------------------

internal fun StoredRod.rodJsonList(rods: List<StoredRod>?): String? =
    rods?.let { storageJson.encodeToString(it) }

internal fun WorkoutSession.toSyncDto(allRevisions: List<SetEntry>): SessionDto {
    val sessionRevs = allRevisions.filter { it.sessionId == id }.ifEmpty { sets }
    return SessionDto(
        id = id.value,
        title = title,
        routineId = routineId?.value,
        status = status.name,
        startedAtMs = startedAt.epochMs(),
        startOffsetSec = startOffsetSeconds,
        endedAtMs = endedAt?.epochMs(),
        endOffsetSec = endOffsetSeconds,
        currentIndex = currentIndex,
        activeAccumulatedMs = clock.accumulatedMs,
        revision = revision,
        exercises = exercises.mapIndexed { idx, ex ->
            SessionExerciseDto(idx, ex.exerciseId.value, ex.skipped, ex.targetSets, ex.targetReps, ex.restSec)
        },
        sets = sessionRevs.map { set ->
            SetRevisionDto(
                setId = set.id.value,
                revision = set.revision,
                exerciseId = set.exerciseId.value,
                reps = set.measurement.reps,
                weightValue = set.measurement.weight?.value,
                weightUnit = set.measurement.weight?.unit?.name,
                rodsJson = set.measurement.rods?.picks?.let { picks ->
                    storageJson.encodeToString(picks.map { StoredRod(it.rodId.value, it.side.name, it.label, it.nominalLb) })
                },
                durationSec = set.measurement.durationSec,
                distanceValue = set.measurement.distance?.value,
                distanceUnit = set.measurement.distance?.unit?.name,
                completedAtMs = set.completedAt.epochMs(),
                offsetSec = set.offsetSeconds,
                deleted = set.deleted,
                note = set.note,
            )
        },
    )
}

internal fun SessionDto.toWorkoutSession(): Pair<WorkoutSession, List<SetEntry>> {
    val revisions = sets.map { r ->
        val parsedRods = r.rodsJson?.let { raw ->
            runCatching { storageJson.decodeFromString<List<StoredRod>>(raw) }.getOrNull()
        }
        SetEntry(
            id = SetId(r.setId),
            sessionId = SessionId(id),
            exerciseId = ExerciseId(r.exerciseId),
            revision = r.revision,
            measurement = Measurement(
                reps = r.reps,
                weight = r.weightValue?.let { Weight(it, runCatching { WeightUnit.valueOf(r.weightUnit ?: "LB") }.getOrDefault(WeightUnit.LB)) },
                rods = parsedRods?.let { list -> RodLoad(list.map { RodPick(RodId(it.rodId), Side.valueOf(it.side), it.label, it.nominalLb) }) },
                durationSec = r.durationSec,
                distance = r.distanceValue?.let { Distance(it, runCatching { DistanceUnit.valueOf(r.distanceUnit ?: "METERS") }.getOrDefault(DistanceUnit.METERS)) },
            ),
            completedAt = instantOfEpochMs(r.completedAtMs),
            offsetSeconds = r.offsetSec,
            deleted = r.deleted,
            note = r.note,
        )
    }
    val latestSets = revisions.groupBy { it.id }.values.mapNotNull { list -> list.maxByOrNull { it.revision } }
        .sortedBy { it.completedAt.epochMs() }
    val session = WorkoutSession(
        id = SessionId(id),
        title = title,
        routineId = routineId?.let(::RoutineId),
        status = runCatching { SessionStatus.valueOf(status) }.getOrDefault(SessionStatus.FINISHED),
        startedAt = instantOfEpochMs(startedAtMs),
        startOffsetSeconds = startOffsetSec,
        endedAt = endedAtMs?.let(::instantOfEpochMs),
        endOffsetSeconds = endOffsetSec,
        exercises = exercises.sortedBy { it.position }.map {
            SessionExercise(ExerciseId(it.exerciseId), it.skipped, it.targetSets, it.targetReps, it.restSec)
        },
        currentIndex = currentIndex,
        sets = latestSets,
        rest = null,
        clock = ActiveClock(accumulatedMs = activeAccumulatedMs),
        revision = revision,
    )
    return session to revisions
}

internal fun Exercise.toSyncDto() = ExerciseDto(
    id = id.value, name = name, kind = kind.name, station = station?.name,
    stationVerified = stationVerified, manualName = manualName, stationNote = stationNote,
    builtIn = builtIn, archived = archived,
)

internal fun encodeAndroidBackup(
    sessions: Collection<WorkoutSession>,
    revisions: List<SetEntry>,
    heartRate: List<StoredHeartRate>,
    measuredCalories: Map<String, Double>,
    customExercises: List<Exercise>,
): String {
    val finished = sessions.filter { it.status == SessionStatus.FINISHED || it.status == SessionStatus.DELETED }
    val finishedIds = finished.map { it.id.value }.toSet()
    val snapshot = Snapshot(
        sessions = finished.map { it.toSyncDto(revisions) },
        heartRate = heartRate.filter { it.sessionId in finishedIds }.map { HeartRateDto(it.sessionId, it.epochMs, it.bpm) },
        calories = measuredCalories.filterKeys { it in finishedIds }.map { (sid, kcal) -> CaloriesDto(sid, kcal) },
    )
    val dto = AndroidBackupDto(
        format = BACKUP_FORMAT,
        version = 1,
        workouts = snapshot,
        exercises = customExercises.map { it.toSyncDto() },
    )
    return SyncJson.encodeToString(dto)
}

internal data class DecodedBackup(
    val sessions: List<Pair<WorkoutSession, List<SetEntry>>>,
    val heartRate: List<StoredHeartRate>,
    val measuredCalories: Map<String, Double>,
    val customExercises: List<Exercise>,
)

internal fun decodeAnyBackup(raw: String): DecodedBackup {
    // 1. Try Android's WorkoutBackup format ("repulse-workout-backup", v1)
    runCatching {
        val dto = SyncJson.decodeFromString<AndroidBackupDto>(raw)
        require(dto.format == BACKUP_FORMAT && dto.version == 1)
        require(dto.workouts.sessions.all(SyncRules::validSession))
        require(dto.workouts.heartRate.all(SyncRules::validHeartRate))
        return DecodedBackup(
            sessions = dto.workouts.sessions.map { it.toWorkoutSession() },
            heartRate = dto.workouts.heartRate.map { StoredHeartRate(it.sessionId, it.epochMs, it.bpm) },
            measuredCalories = dto.workouts.calories.associate { it.sessionId to it.totalKcal },
            customExercises = dto.exercises.filter { !it.builtIn }.map {
                Exercise(
                    id = ExerciseId(it.id),
                    name = it.name,
                    kind = ExerciseKind.valueOf(it.kind),
                    station = it.station?.let(Pr3000Station::valueOf),
                    stationVerified = it.stationVerified,
                    manualName = it.manualName,
                    stationNote = it.stationNote,
                    builtIn = false,
                    archived = it.archived,
                )
            },
        )
    }
    // 2. Fallback: iOS native StoredDb JSON (or wrapped {"db": "...", ...})
    val db = storageJson.decodeFromString(StoredDb.serializer(), raw)
    val revsBySession = db.revisions.map { it.entry() }.groupBy { it.sessionId }
    val sessions = db.sessions.map { s ->
        val ws = s.session()
        ws to (revsBySession[ws.id] ?: ws.sets)
    }
    return DecodedBackup(
        sessions = sessions,
        heartRate = db.heartRate,
        measuredCalories = db.measuredCalories,
        customExercises = db.customExercises.map { it.exercise() },
    )
}
