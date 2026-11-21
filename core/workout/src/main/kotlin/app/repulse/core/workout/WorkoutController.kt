package app.repulse.core.workout

import app.repulse.core.model.ExerciseId
import app.repulse.core.model.RoutineId
import app.repulse.core.model.SessionExercise
import app.repulse.core.model.SessionId
import app.repulse.core.model.WorkoutSession
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock

/**
 * Applies commands to the persisted session. Every command re-reads the stored session under a
 * mutex, so stale UI state can't overwrite newer data. Each command is validated against the
 * stored status, so actions after a pause or finish are rejected.
 */
class WorkoutController(
    private val sessions: SessionRepository,
    private val catalog: CatalogRepository,
    private val clock: WorkoutClock,
    private val ids: IdGenerator = IdGenerator.Random,
) {
    private val engine = WorkoutEngine(clock)
    private val mutex = Mutex()

    val active: Flow<WorkoutSession?> = sessions.observeActive()

    fun newSetId(): String = ids.newId()

    /** Starts a session, or returns the open one: only one open session per device. */
    suspend fun start(title: String, routineId: RoutineId?, exerciseIds: List<ExerciseId>): WorkoutSession =
        startWith(title, routineId, exerciseIds.map { SessionExercise(it) })

    /** Starts with per-exercise targets; returns the open session instead if there is one. */
    suspend fun startWith(title: String, routineId: RoutineId?, exercises: List<SessionExercise>): WorkoutSession = mutex.withLock {
        sessions.active()?.let { return@withLock it }
        val session = engine.startWith(SessionId(ids.newId()), title, routineId, exercises)
        sessions.save(session, emptyList())
        session
    }

    suspend fun startRoutine(routineId: RoutineId): WorkoutSession? {
        val routine = catalog.routine(routineId) ?: return null
        return startWith(routine.name, routine.id, routine.entries.map { SessionExercise(it.exerciseId, targetSets = it.targetSets, targetReps = it.targetReps, restSec = it.restSec) })
    }

    suspend fun dispatch(sessionId: SessionId, command: WorkoutCommand): Outcome = mutex.withLock {
        val current = sessions.session(sessionId) ?: return@withLock Outcome.Rejected(WorkoutError.NotActive)
        val byId = catalog.exercises().associateBy { it.id }
        val outcome = engine.apply(current, command) { byId[it] }
        if (outcome is Outcome.Ok && outcome.changed) sessions.save(outcome.session, outcome.appended)
        outcome
    }
}
