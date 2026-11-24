package app.repulse.shared

import app.repulse.core.model.Exercise
import app.repulse.core.model.ExerciseId
import app.repulse.core.model.Instant
import app.repulse.core.model.RodLoad
import app.repulse.core.model.Routine
import app.repulse.core.model.RoutineId
import app.repulse.core.model.Seed
import app.repulse.core.model.SessionId
import app.repulse.core.model.SessionStatus
import app.repulse.core.model.SetEntry
import app.repulse.core.model.SetId
import app.repulse.core.model.WorkoutSession
import app.repulse.core.model.randomId
import app.repulse.core.workout.CatalogRepository
import app.repulse.core.workout.HistoryRow
import app.repulse.core.workout.SessionRepository
import app.repulse.core.workout.WorkoutClock
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.flowOf
import kotlinx.coroutines.flow.map
import platform.Foundation.NSDate
import platform.Foundation.NSTimeZone
import platform.Foundation.dateWithTimeIntervalSince1970
import platform.Foundation.localTimeZone
import app.repulse.core.model.epochMs
import app.repulse.core.model.instantNow
import kotlin.time.TimeSource

/** Workouts in memory, written to the JSON file after every change. */
internal class StoredSessions(db: StoredDb, private val persist: (String) -> Unit) : SessionRepository {
    private val all = MutableStateFlow(db.sessions.map { it.session() }.associateBy { it.id })
    private val revs = db.revisions.map { it.entry() }.toMutableList()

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
    override suspend fun revisions(setId: SetId): List<SetEntry> = revs.filter { it.id == setId }.sortedBy { it.revision }
    override suspend fun lastRodLoad(exerciseId: ExerciseId): RodLoad? =
        all.value.values.flatMap { it.liveSets }.filter { it.exerciseId == exerciseId && it.measurement.rods != null }
            .maxByOrNull { it.completedAt.epochMs() }?.measurement?.rods
    override suspend fun finishedSince(since: Instant): List<WorkoutSession> =
        all.value.values.filter { it.status == SessionStatus.FINISHED && it.startedAt >= since }.sortedByDescending { it.startedAt.epochMs() }

    fun rows(sessions: Collection<WorkoutSession>): List<HistoryRow> =
        sessions.filter { it.status == SessionStatus.FINISHED }.sortedByDescending { it.startedAt.epochMs() }
            .map { HistoryRow(it.id, it.title, it.startedAt, it.endedAt, it.status, it.liveSets.size) }

    fun json(): String = storageJson.encodeToString(StoredDb.serializer(), StoredDb(all.value.values.map { it.stored() }, revs.map { it.stored() }))

    private fun write() = persist(json())
}

/** The built-in exercises and routines (the same as on Android). */
internal class SeedCatalog : CatalogRepository {
    private val routines = listOf(Seed.pr3000Routine, Seed.pr3000EightyRoutine)
    override fun observeExercises(): Flow<List<Exercise>> = flowOf(Seed.exercises)
    override suspend fun exercises(): List<Exercise> = Seed.exercises
    override suspend fun upsertExercise(exercise: Exercise) = Unit
    override fun observeRoutines(): Flow<List<Routine>> = flowOf(routines)
    override suspend fun routine(id: RoutineId): Routine? = routines.firstOrNull { it.id == id }
    override suspend fun saveRoutine(routine: Routine) = Unit
    override suspend fun archiveRoutine(id: RoutineId) = Unit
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
