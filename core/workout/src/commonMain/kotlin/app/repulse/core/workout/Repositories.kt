package app.repulse.core.workout

import app.repulse.core.model.Exercise
import app.repulse.core.model.ExerciseId
import app.repulse.core.model.HeartRateSample
import app.repulse.core.model.HeartRateSummary
import app.repulse.core.model.Rod
import app.repulse.core.model.RodId
import app.repulse.core.model.RodInventory
import app.repulse.core.model.RodLoad
import app.repulse.core.model.RodPreset
import app.repulse.core.model.Routine
import app.repulse.core.model.RoutineId
import app.repulse.core.model.SessionId
import app.repulse.core.model.SessionStatus
import app.repulse.core.model.SetEntry
import app.repulse.core.model.SetId
import app.repulse.core.model.Side
import app.repulse.core.model.WeightUnit
import app.repulse.core.model.WorkoutSession
import kotlinx.coroutines.flow.Flow
import app.repulse.core.model.Instant

interface CatalogRepository {
    fun observeExercises(): Flow<List<Exercise>>
    suspend fun exercises(): List<Exercise>
    suspend fun upsertExercise(exercise: Exercise)
    fun observeRoutines(): Flow<List<Routine>>
    suspend fun routine(id: RoutineId): Routine?
    suspend fun saveRoutine(routine: Routine)
    suspend fun archiveRoutine(id: RoutineId)
}

interface EquipmentRepository {
    fun observeInventory(): Flow<RodInventory>
    suspend fun inventory(): RodInventory
    suspend fun addRod(side: Side, nominalLb: Int): Rod
    /** Retiring keeps the row so old set snapshots and last-used lookups still resolve. */
    suspend fun setRetired(id: RodId, retired: Boolean)
    fun observePresets(): Flow<List<RodPreset>>
}

data class HistoryRow(
    val id: SessionId,
    val title: String,
    val startedAt: Instant,
    val endedAt: Instant?,
    val status: SessionStatus,
    val setCount: Int,
)

interface SessionRepository {
    fun observeActive(): Flow<WorkoutSession?>
    suspend fun active(): WorkoutSession?
    suspend fun session(id: SessionId): WorkoutSession?
    fun observeSession(id: SessionId): Flow<WorkoutSession?>
    fun observeHistory(): Flow<List<HistoryRow>>
    /** Writes the session aggregate and the appended immutable set revisions in one transaction. */
    suspend fun save(session: WorkoutSession, appended: List<SetEntry>)
    suspend fun revisions(setId: SetId): List<SetEntry>
    suspend fun lastRodLoad(exerciseId: ExerciseId): RodLoad?
    /** Finished sessions that started at or after [since], newest first. */
    suspend fun finishedSince(since: Instant): List<WorkoutSession>
}

data class UserSettings(
    val defaultRestSec: Int = 30,
    val autoStartRest: Boolean = true,
    val weightUnit: WeightUnit = WeightUnit.LB,
)

interface HeartRateRepository {
    /** Stores samples for a session; duplicates (same session and timestamp) are ignored. */
    suspend fun add(sessionId: SessionId, samples: List<HeartRateSample>)
    suspend fun summary(sessionId: SessionId): HeartRateSummary?
    /** Deletes all heart-rate data for a session (used when a workout is deleted). */
    suspend fun deleteFor(sessionId: SessionId)
}

interface SettingsRepository {
    fun observe(): Flow<UserSettings>
    suspend fun get(): UserSettings
    suspend fun update(transform: (UserSettings) -> UserSettings)
}
