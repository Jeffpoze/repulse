package app.repulse.shared

import app.repulse.core.model.Exercise
import app.repulse.core.model.ExerciseId
import app.repulse.core.model.HeartRateSample
import app.repulse.core.model.Instant
import app.repulse.core.model.Rod
import app.repulse.core.model.RodId
import app.repulse.core.model.RodInventory
import app.repulse.core.model.RodLoad
import app.repulse.core.model.Routine
import app.repulse.core.model.RoutineId
import app.repulse.core.model.Seed
import app.repulse.core.model.SessionId
import app.repulse.core.model.SessionStatus
import app.repulse.core.model.SetEntry
import app.repulse.core.model.SetId
import app.repulse.core.model.Side
import app.repulse.core.model.WorkoutSession
import app.repulse.core.model.epochMs
import app.repulse.core.model.instantNow
import app.repulse.core.model.instantOfEpochMs
import app.repulse.core.model.randomId
import app.repulse.core.workout.CatalogRepository
import app.repulse.core.workout.HistoryRow
import app.repulse.core.workout.SessionRepository
import app.repulse.core.workout.WorkoutClock
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.map
import platform.Foundation.NSDate
import platform.Foundation.NSTimeZone
import platform.Foundation.dateWithTimeIntervalSince1970
import platform.Foundation.localTimeZone
import kotlin.time.TimeSource

/** Workouts, catalog additions, Power Rods, HR samples & settings in memory, persisted to JSON. */
internal class StoredSessions(
    db: StoredDb,
    private val persist: (String) -> Unit,
    var persistEnabled: Boolean = true,
) : SessionRepository {
    private val all = MutableStateFlow(db.sessions.map { it.session() }.associateBy { it.id })
    internal val revs = db.revisions.map { it.entry() }.toMutableList()
    internal val heartRates = db.heartRate.toMutableList()
    internal val measuredCalories = db.measuredCalories.toMutableMap()
    internal val customExercises = db.customExercises.map { it.exercise() }.associateBy { it.id }.toMutableMap()
    internal val archivedExerciseIds = db.archivedExerciseIds.toMutableSet()
    internal val customRoutines = db.customRoutines.map { it.routine() }.associateBy { it.id }.toMutableMap()
    internal val archivedRoutineIds = db.archivedRoutineIds.toMutableSet()
    internal val customRods = db.customRods.map { it.rod() }.toMutableList()
    internal val retiredRodIds = db.retiredRodIds.toMutableSet()

    var settings: StoredSettings = db.settings
        set(value) { field = value; write() }

    val current: Map<SessionId, WorkoutSession> get() = all.value

    override fun observeActive(): Flow<WorkoutSession?> = all.map { m -> m.values.firstOrNull { it.isOpen } }
    override suspend fun active(): WorkoutSession? = all.value.values.firstOrNull { it.isOpen }
    override suspend fun session(id: SessionId): WorkoutSession? = all.value[id]
    override fun observeSession(id: SessionId): Flow<WorkoutSession?> = all.map { it[id] }
    override fun observeHistory(): Flow<List<HistoryRow>> = all.map { m -> rows(m.values) }

    override suspend fun save(session: WorkoutSession, appended: List<SetEntry>) {
        all.value = all.value + (session.id to session)
        revs += appended
        write()
    }

    override suspend fun revisions(setId: SetId): List<SetEntry> =
        revs.filter { it.id == setId }.sortedBy { it.revision }

    override suspend fun lastRodLoad(exerciseId: ExerciseId): RodLoad? =
        all.value.values.flatMap { it.liveSets }
            .filter { it.exerciseId == exerciseId && it.measurement.rods != null }
            .maxByOrNull { it.completedAt.epochMs() }?.measurement?.rods

    override suspend fun finishedSince(since: Instant): List<WorkoutSession> =
        all.value.values
            .filter { it.status == SessionStatus.FINISHED && it.startedAt >= since }
            .sortedByDescending { it.startedAt.epochMs() }

    fun recordHeartRate(sessionId: String, bpm: Int, epochMs: Long) {
        if (bpm !in 30..250) return
        val existing = heartRates.lastOrNull { it.sessionId == sessionId }
        if (existing != null && existing.epochMs == epochMs) return
        heartRates += StoredHeartRate(sessionId, epochMs, bpm)
        write()
    }

    fun heartRateFor(sessionId: String): List<HeartRateSample> =
        heartRates.filter { it.sessionId == sessionId }
            .sortedBy { it.epochMs }
            .map { HeartRateSample(instantOfEpochMs(it.epochMs), it.bpm) }

    fun setMeasuredCalories(sessionId: String, totalKcal: Double) {
        if (!totalKcal.isFinite() || totalKcal <= 0.0 || totalKcal > 20_000.0) return
        val prev = measuredCalories[sessionId] ?: 0.0
        if (totalKcal >= prev) {
            measuredCalories[sessionId] = totalKcal
            write()
        }
    }

    fun deleteSessionArtifacts(sessionId: String) {
        heartRates.removeAll { it.sessionId == sessionId }
        measuredCalories.remove(sessionId)
        write()
    }

    /** Merges sessions, set revisions, HR samples, watch calories, and custom exercises cleanly. */
    fun mergeBackup(decoded: DecodedBackup): Triple<Int, Int, Int> {
        var sessionsRestored = 0
        var setsRestored = 0
        var exercisesRestored = 0

        for (ex in decoded.customExercises) {
            if (ex.id !in customExercises && Seed.exercises.none { it.id == ex.id }) {
                customExercises[ex.id] = ex
                exercisesRestored++
            }
        }

        val currentMap = all.value.toMutableMap()
        val existingRevKeys = revs.map { "${it.id.value}:${it.revision}" }.toMutableSet()

        for ((incoming, incomingRevs) in decoded.sessions) {
            val existing = currentMap[incoming.id]
            val incomingFinished = incoming.status == SessionStatus.FINISHED || incoming.status == SessionStatus.DELETED
            if (!incomingFinished) continue

            for (rev in incomingRevs) {
                val key = "${rev.id.value}:${rev.revision}"
                if (existingRevKeys.add(key)) {
                    revs += rev
                    setsRestored++
                }
            }

            if (existing == null || incoming.revision > existing.revision ||
                (existing.status != SessionStatus.DELETED && incoming.status == SessionStatus.DELETED)
            ) {
                val mergedSets = revs.filter { it.sessionId == incoming.id }
                    .groupBy { it.id }
                    .values
                    .mapNotNull { list -> list.maxByOrNull { it.revision } }
                    .sortedBy { it.completedAt.epochMs() }
                currentMap[incoming.id] = incoming.copy(sets = mergedSets)
                sessionsRestored++
            }
        }

        all.value = currentMap

        val existingHrKeys = heartRates.map { "${it.sessionId}:${it.epochMs}" }.toMutableSet()
        for (hr in decoded.heartRate) {
            if (existingHrKeys.add("${hr.sessionId}:${hr.epochMs}")) {
                heartRates += hr
            }
        }

        for ((sid, kcal) in decoded.measuredCalories) {
            val prev = measuredCalories[sid] ?: 0.0
            if (kcal > prev) measuredCalories[sid] = kcal
        }

        if (sessionsRestored > 0 || setsRestored > 0 || exercisesRestored > 0) {
            persistEnabled = true
            write()
        }
        return Triple(sessionsRestored, setsRestored, exercisesRestored)
    }

    fun rows(sessions: Collection<WorkoutSession>): List<HistoryRow> =
        sessions.filter { it.status == SessionStatus.FINISHED }
            .sortedByDescending { it.startedAt.epochMs() }
            .map { HistoryRow(it.id, it.title, it.startedAt, it.endedAt, it.status, it.liveSets.size) }

    fun json(): String = storageJson.encodeToString(
        StoredDb.serializer(),
        StoredDb(
            sessions = all.value.values.map { it.stored() },
            revisions = revs.map { it.stored() },
            settings = settings,
            customExercises = customExercises.values.map { it.stored() },
            archivedExerciseIds = archivedExerciseIds.toList(),
            customRoutines = customRoutines.values.map { it.stored() },
            archivedRoutineIds = archivedRoutineIds.toList(),
            customRods = customRods.map { it.stored() },
            retiredRodIds = retiredRodIds.toList(),
            heartRate = heartRates.toList(),
            measuredCalories = measuredCalories.toMap(),
        ),
    )

    internal fun write() {
        if (persistEnabled) persist(json())
    }
}

/** Full read/write exercises and routines catalog combining built-in Seed items with user edits. */
internal class AppleCatalog(private val store: StoredSessions) : CatalogRepository {
    private val builtInRoutines = listOf(Seed.pr3000Routine, Seed.pr3000EightyRoutine)
    private val exercisesFlow = MutableStateFlow(computeExercises())
    private val routinesFlow = MutableStateFlow(computeRoutines())

    private fun computeExercises(): List<Exercise> {
        val merged = LinkedHashMap<ExerciseId, Exercise>()
        for (e in Seed.exercises) {
            merged[e.id] = if (e.id.value in store.archivedExerciseIds) e.copy(archived = true) else e
        }
        for ((id, e) in store.customExercises) {
            merged[id] = if (id.value in store.archivedExerciseIds) e.copy(archived = true) else e
        }
        return merged.values.toList()
    }

    private fun computeRoutines(): List<Routine> {
        val merged = LinkedHashMap<RoutineId, Routine>()
        for (r in builtInRoutines) {
            if (r.id.value !in store.archivedRoutineIds) merged[r.id] = r
        }
        for ((id, r) in store.customRoutines) {
            if (id.value !in store.archivedRoutineIds) merged[id] = r
        }
        return merged.values.toList()
    }

    fun refresh() {
        exercisesFlow.value = computeExercises()
        routinesFlow.value = computeRoutines()
    }

    fun allExercisesNow(): List<Exercise> = exercisesFlow.value
    fun activeExercisesNow(): List<Exercise> = exercisesFlow.value.filter { !it.archived }
    fun exerciseById(id: ExerciseId): Exercise? = exercisesFlow.value.firstOrNull { it.id == id }
    fun allRoutinesNow(): List<Routine> = routinesFlow.value

    override fun observeExercises(): Flow<List<Exercise>> = exercisesFlow
    override suspend fun exercises(): List<Exercise> = exercisesFlow.value

    override suspend fun upsertExercise(exercise: Exercise) {
        store.customExercises[exercise.id] = exercise
        if (exercise.archived) store.archivedExerciseIds += exercise.id.value
        else store.archivedExerciseIds -= exercise.id.value
        refresh()
        store.write()
    }

    fun archiveExercise(id: ExerciseId) {
        store.archivedExerciseIds += id.value
        store.customExercises[id]?.let { store.customExercises[id] = it.copy(archived = true) }
        refresh()
        store.write()
    }

    override fun observeRoutines(): Flow<List<Routine>> = routinesFlow
    override suspend fun routine(id: RoutineId): Routine? = routinesFlow.value.firstOrNull { it.id == id }

    override suspend fun saveRoutine(routine: Routine) {
        store.archivedRoutineIds -= routine.id.value
        store.customRoutines[routine.id] = routine
        refresh()
        store.write()
    }

    override suspend fun archiveRoutine(id: RoutineId) {
        store.archivedRoutineIds += id.value
        store.customRoutines.remove(id)
        refresh()
        store.write()
    }
}

/** Full read/write Power Rod inventory combining stock PR3000 rods with custom/retired rods. */
internal class AppleEquipment(private val store: StoredSessions) {
    fun allRods(): List<Rod> {
        val stock = Seed.stockRods.map { rod ->
            rod.copy(retired = rod.id.value in store.retiredRodIds)
        }
        val custom = store.customRods.map { rod ->
            rod.copy(retired = rod.retired || rod.id.value in store.retiredRodIds)
        }
        return stock + custom
    }

    fun inventory(): RodInventory = RodInventory(allRods())

    fun addRod(side: Side, nominalLb: Int): Rod {
        val clamped = nominalLb.coerceIn(1, 1000)
        val nextPos = (allRods().filter { it.side == side }.maxOfOrNull { it.position } ?: 0) + 1
        val rod = Rod(RodId("rod.custom.${randomId().take(8)}"), side, clamped, nextPos, retired = false)
        store.customRods += rod
        store.write()
        return rod
    }

    fun setRetired(id: RodId, retired: Boolean) {
        if (retired) store.retiredRodIds += id.value else store.retiredRodIds -= id.value
        val idx = store.customRods.indexOfFirst { it.id == id }
        if (idx >= 0) {
            store.customRods[idx] = store.customRods[idx].copy(retired = retired)
        }
        store.write()
    }
}

/**
 * Time on iPhone and Apple Watch. The monotonic clock restarts with the app, so each launch gets a
 * new "boot" ID and rests started before a relaunch fall back to their wall-clock deadline.
 */
internal class AppleClock : WorkoutClock {
    private val start = TimeSource.Monotonic.markNow()
    private val launch = randomId()
    override fun now(): Instant = instantNow()
    override fun elapsedRealtimeMs(): Long = start.elapsedNow().inWholeMilliseconds
    override fun bootId(): String = launch
    override fun offsetSecondsAt(instant: Instant): Int =
        NSTimeZone.localTimeZone.secondsFromGMTForDate(NSDate.dateWithTimeIntervalSince1970(instant.epochMs() / 1000.0)).toInt()
}
