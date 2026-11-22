package app.repulse.core.database

import androidx.room.Dao
import androidx.room.Insert
import androidx.room.OnConflictStrategy
import androidx.room.Query
import androidx.room.Transaction
import androidx.room.Upsert
import kotlinx.coroutines.flow.Flow

@Dao
abstract class CatalogDao {
    @Query("SELECT * FROM exercise WHERE archived = 0 ORDER BY name COLLATE NOCASE")
    abstract fun observeExercises(): Flow<List<ExerciseEntity>>

    @Query("SELECT * FROM exercise")
    abstract suspend fun allExercises(): List<ExerciseEntity>

    @Upsert
    abstract suspend fun upsertExercise(exercise: ExerciseEntity)

    @Insert(onConflict = OnConflictStrategy.IGNORE)
    abstract suspend fun insertExercisesIfAbsent(exercises: List<ExerciseEntity>)

    @Query("SELECT * FROM routine WHERE archived = 0 ORDER BY name COLLATE NOCASE")
    abstract fun observeRoutines(): Flow<List<RoutineEntity>>

    @Query("SELECT * FROM routine_entry ORDER BY routineId, position")
    abstract fun observeRoutineEntries(): Flow<List<RoutineEntryEntity>>

    @Query("SELECT * FROM routine WHERE id = :id")
    abstract suspend fun routine(id: String): RoutineEntity?

    @Query("SELECT * FROM routine_entry WHERE routineId = :id ORDER BY position")
    abstract suspend fun routineEntries(id: String): List<RoutineEntryEntity>

    @Upsert
    abstract suspend fun upsertRoutine(routine: RoutineEntity)

    @Insert(onConflict = OnConflictStrategy.IGNORE)
    abstract suspend fun insertRoutineIfAbsent(routine: RoutineEntity): Long

    @Query("DELETE FROM routine_entry WHERE routineId = :id")
    abstract suspend fun clearRoutineEntries(id: String)

    @Insert
    abstract suspend fun insertRoutineEntries(entries: List<RoutineEntryEntity>)

    @Transaction
    open suspend fun replaceRoutine(routine: RoutineEntity, entries: List<RoutineEntryEntity>) {
        upsertRoutine(routine)
        clearRoutineEntries(routine.id)
        insertRoutineEntries(entries)
    }

    @Query("UPDATE routine SET archived = 1, updatedAtMs = :now WHERE id = :id")
    abstract suspend fun archiveRoutine(id: String, now: Long)

    @Query("UPDATE routine_entry SET restSec = :restSec WHERE routineId = :routineId AND restSec IS NULL")
    abstract suspend fun setMissingRest(routineId: String, restSec: Int)
}

@Dao
abstract class EquipmentDao {
    @Query("SELECT * FROM rod ORDER BY side, position, id")
    abstract fun observeRods(): Flow<List<RodEntity>>

    @Query("SELECT * FROM rod ORDER BY side, position, id")
    abstract suspend fun rods(): List<RodEntity>

    @Insert(onConflict = OnConflictStrategy.IGNORE)
    abstract suspend fun insertRodsIfAbsent(rods: List<RodEntity>)

    @Insert
    abstract suspend fun insertRod(rod: RodEntity)

    @Query("UPDATE rod SET retired = :retired WHERE id = :id")
    abstract suspend fun setRetired(id: String, retired: Boolean)

    @Query("SELECT COALESCE(MAX(position), -1) FROM rod WHERE side = :side")
    abstract suspend fun maxPosition(side: String): Int

    @Query("SELECT * FROM rod_preset ORDER BY name")
    abstract fun observePresets(): Flow<List<RodPresetEntity>>

    @Insert(onConflict = OnConflictStrategy.IGNORE)
    abstract suspend fun insertPresetsIfAbsent(presets: List<RodPresetEntity>)
}

@Dao
abstract class SessionDao {
    @Query("SELECT id, revision FROM session WHERE status IN ('ACTIVE', 'PAUSED') ORDER BY startedAtMs DESC LIMIT 1")
    abstract fun observeActiveRef(): Flow<ActiveRef?>

    @Query("SELECT id, revision FROM session WHERE id = :id")
    abstract fun observeRef(id: String): Flow<ActiveRef?>

    @Query("SELECT * FROM session WHERE status IN ('ACTIVE', 'PAUSED') ORDER BY startedAtMs DESC LIMIT 1")
    abstract suspend fun active(): SessionEntity?

    @Query("SELECT * FROM session WHERE id = :id")
    abstract suspend fun session(id: String): SessionEntity?

    @Query("SELECT * FROM session_exercise WHERE sessionId = :id ORDER BY position")
    abstract suspend fun exercises(id: String): List<SessionExerciseEntity>

    @Query(
        """
        SELECT s.* FROM set_revision s
        WHERE s.sessionId = :id
          AND s.revision = (SELECT MAX(r.revision) FROM set_revision r WHERE r.setId = s.setId)
        ORDER BY s.completedAtMs, s.setId
        """,
    )
    abstract suspend fun latestSets(id: String): List<SetRevisionEntity>

    @Query("SELECT id FROM session WHERE status = 'FINISHED' AND startedAtMs >= :sinceMs ORDER BY startedAtMs DESC")
    abstract suspend fun finishedIdsSince(sinceMs: Long): List<String>

    @Query("SELECT * FROM set_revision WHERE setId = :setId ORDER BY revision")
    abstract suspend fun revisions(setId: String): List<SetRevisionEntity>

    @Query(
        """
        SELECT s.* FROM set_revision s
        JOIN session ses ON ses.id = s.sessionId
        WHERE s.exerciseId = :exerciseId AND s.rodsJson IS NOT NULL AND s.deleted = 0
          AND ses.status != 'DELETED'
          AND s.revision = (SELECT MAX(r.revision) FROM set_revision r WHERE r.setId = s.setId)
        ORDER BY s.completedAtMs DESC
        LIMIT 1
        """,
    )
    abstract suspend fun lastRodSet(exerciseId: String): SetRevisionEntity?

    @Query(
        """
        SELECT ses.id, ses.title, ses.startedAtMs, ses.endedAtMs, ses.status,
          (SELECT COUNT(*) FROM set_revision s
             WHERE s.sessionId = ses.id AND s.deleted = 0
               AND s.revision = (SELECT MAX(r.revision) FROM set_revision r WHERE r.setId = s.setId)) AS setCount
        FROM session ses
        WHERE ses.status = 'FINISHED'
        ORDER BY ses.startedAtMs DESC
        """,
    )
    abstract fun observeHistory(): Flow<List<HistoryRowEntity>>

    @Upsert
    abstract suspend fun upsertSession(session: SessionEntity)

    @Query("DELETE FROM session_exercise WHERE sessionId = :id")
    abstract suspend fun clearExercises(id: String)

    @Insert
    abstract suspend fun insertExercises(exercises: List<SessionExerciseEntity>)

    /** IGNORE makes a replayed revision a no-op; existing revisions are never overwritten. */
    @Insert(onConflict = OnConflictStrategy.IGNORE)
    abstract suspend fun insertRevisions(revisions: List<SetRevisionEntity>)

    @Transaction
    open suspend fun saveAggregate(session: SessionEntity, exercises: List<SessionExerciseEntity>, revisions: List<SetRevisionEntity>) {
        upsertSession(session)
        clearExercises(session.id)
        insertExercises(exercises)
        insertRevisions(revisions)
    }
}

@Dao
abstract class KvDao {
    @Query("SELECT value FROM kv WHERE `key` = :key")
    abstract suspend fun get(key: String): String?

    @Query("SELECT * FROM kv")
    abstract fun observeAll(): Flow<List<KvEntity>>

    @Query("SELECT value FROM kv WHERE `key` = :key")
    abstract fun observe(key: String): Flow<String?>

    @Upsert
    abstract suspend fun put(entity: KvEntity)
}

@Dao
abstract class HeartRateDao {
    @Query("SELECT * FROM heart_rate_sample WHERE sessionId = :sessionId ORDER BY epochMs")
    abstract fun observeSamples(sessionId: String): kotlinx.coroutines.flow.Flow<List<HeartRateSampleEntity>>

    @Insert(onConflict = OnConflictStrategy.IGNORE)
    abstract suspend fun insert(samples: List<HeartRateSampleEntity>)

    @Query("SELECT AVG(bpm) AS avgBpm, MAX(bpm) AS maxBpm, MIN(bpm) AS minBpm, COUNT(*) AS count FROM heart_rate_sample WHERE sessionId = :sessionId")
    abstract suspend fun stats(sessionId: String): HeartRateStats

    @Query("DELETE FROM heart_rate_sample WHERE sessionId = :sessionId")
    abstract suspend fun deleteFor(sessionId: String)
}

@Dao
abstract class RouteDao {
    @Query("SELECT * FROM route_point WHERE sessionId = :sessionId ORDER BY epochMs")
    abstract fun observe(sessionId: String): kotlinx.coroutines.flow.Flow<List<RoutePointEntity>>

    @Query("SELECT * FROM route_point WHERE sessionId = :sessionId ORDER BY epochMs")
    abstract suspend fun points(sessionId: String): List<RoutePointEntity>

    @Insert(onConflict = OnConflictStrategy.IGNORE)
    abstract suspend fun insert(items: List<RoutePointEntity>)
}

/** Read and write access used only by sync. Shareable sessions are finished or deleted ones. */
@Dao
abstract class SyncDao {
    @Query("SELECT * FROM session WHERE status IN ('FINISHED', 'DELETED')")
    abstract suspend fun shareableSessions(): List<SessionEntity>

    @Query("SELECT se.* FROM session_exercise se JOIN session s ON s.id = se.sessionId WHERE s.status IN ('FINISHED', 'DELETED')")
    abstract suspend fun shareableSessionExercises(): List<SessionExerciseEntity>

    @Query("SELECT r.* FROM set_revision r JOIN session s ON s.id = r.sessionId WHERE s.status IN ('FINISHED', 'DELETED')")
    abstract suspend fun shareableSetRevisions(): List<SetRevisionEntity>

    @Query("SELECT h.* FROM heart_rate_sample h JOIN session s ON s.id = h.sessionId WHERE s.status IN ('FINISHED', 'DELETED')")
    abstract suspend fun shareableHeartRate(): List<HeartRateSampleEntity>

    /** Routes of finished workouts only: a deleted workout's route stays on the device that has it. */
    @Query("SELECT r.* FROM route_point r JOIN session s ON s.id = r.sessionId WHERE s.status = 'FINISHED'")
    abstract suspend fun shareableRoute(): List<RoutePointEntity>

    @Insert(onConflict = OnConflictStrategy.IGNORE)
    abstract suspend fun insertRoute(items: List<RoutePointEntity>)

    @Query("SELECT * FROM routine")
    abstract suspend fun allRoutines(): List<RoutineEntity>

    @Query("SELECT * FROM routine_entry")
    abstract suspend fun allRoutineEntries(): List<RoutineEntryEntity>

    @Query("SELECT * FROM rod_preset")
    abstract suspend fun allPresets(): List<RodPresetEntity>

    @Upsert
    abstract suspend fun upsertExercises(items: List<ExerciseEntity>)

    @Upsert
    abstract suspend fun upsertRods(items: List<RodEntity>)

    @Upsert
    abstract suspend fun upsertPresets(items: List<RodPresetEntity>)

    @Insert(onConflict = OnConflictStrategy.IGNORE)
    abstract suspend fun insertHeartRate(items: List<HeartRateSampleEntity>)
}
