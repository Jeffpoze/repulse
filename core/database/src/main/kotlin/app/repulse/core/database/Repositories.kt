package app.repulse.core.database

import android.content.Context
import android.os.SystemClock
import android.provider.Settings
import androidx.room.withTransaction
import app.repulse.core.model.Exercise
import app.repulse.core.model.ExerciseId
import app.repulse.core.model.Rod
import app.repulse.core.model.RodId
import app.repulse.core.model.RodInventory
import app.repulse.core.model.RodLoad
import app.repulse.core.model.RodPreset
import app.repulse.core.model.Routine
import app.repulse.core.model.RoutineId
import app.repulse.core.model.Seed
import app.repulse.core.model.SessionId
import app.repulse.core.model.SessionStatus
import app.repulse.core.model.SetEntry
import app.repulse.core.model.SetId
import app.repulse.core.model.Side
import app.repulse.core.model.WeightUnit
import app.repulse.core.model.WorkoutSession
import app.repulse.core.workout.CatalogRepository
import app.repulse.core.workout.EquipmentRepository
import app.repulse.core.workout.HistoryRow
import app.repulse.core.workout.IdGenerator
import app.repulse.core.workout.SessionRepository
import app.repulse.core.workout.SettingsRepository
import app.repulse.core.workout.UserSettings
import app.repulse.core.workout.WorkoutClock
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.map
import java.time.Instant
import java.time.ZoneId

class RoomCatalogRepository(private val db: RepulseDatabase) : CatalogRepository {
    private val dao = db.catalogDao()

    override fun observeExercises(): Flow<List<Exercise>> = dao.observeExercises().map { list -> list.map { it.toModel() } }
    override suspend fun exercises(): List<Exercise> = dao.allExercises().map { it.toModel() }
    override suspend fun upsertExercise(exercise: Exercise) = dao.upsertExercise(exercise.toEntity())

    override fun observeRoutines(): Flow<List<Routine>> =
        combine(dao.observeRoutines(), dao.observeRoutineEntries()) { routines, entries ->
            val byRoutine = entries.groupBy { it.routineId }
            routines.map { it.toModel(byRoutine[it.id].orEmpty()) }
        }

    override suspend fun routine(id: RoutineId): Routine? = db.withTransaction {
        dao.routine(id.value)?.takeIf { !it.archived }?.toModel(dao.routineEntries(id.value))
    }

    override suspend fun saveRoutine(routine: Routine) {
        require(routine.name.isNotBlank()) { "Routine name is required" }
        dao.replaceRoutine(routine.toEntity(System.currentTimeMillis()), routine.entryEntities())
    }

    override suspend fun archiveRoutine(id: RoutineId) = dao.archiveRoutine(id.value, System.currentTimeMillis())
}

class RoomEquipmentRepository(private val db: RepulseDatabase, private val ids: IdGenerator = IdGenerator.Random) : EquipmentRepository {
    private val dao = db.equipmentDao()

    override fun observeInventory(): Flow<RodInventory> = dao.observeRods().map { list -> RodInventory(list.map { it.toModel() }) }
    override suspend fun inventory(): RodInventory = RodInventory(dao.rods().map { it.toModel() })

    override suspend fun addRod(side: Side, nominalLb: Int): Rod = db.withTransaction {
        val rod = Rod(RodId("rod.${side.short}.${ids.newId()}"), side, nominalLb, dao.maxPosition(side.name) + 1)
        dao.insertRod(rod.toEntity())
        rod
    }

    override suspend fun setRetired(id: RodId, retired: Boolean) = dao.setRetired(id.value, retired)

    override fun observePresets(): Flow<List<RodPreset>> = dao.observePresets().map { list -> list.map { it.toModel() } }
}

class RoomSessionRepository(private val db: RepulseDatabase) : SessionRepository {
    private val dao = db.sessionDao()

    private suspend fun load(id: String): WorkoutSession? = db.withTransaction {
        dao.session(id)?.toModel(dao.exercises(id), dao.latestSets(id))
    }

    // Every save upserts the session row with a new revision, so watching that row is enough.
    override fun observeActive(): Flow<WorkoutSession?> =
        dao.observeActiveRef().distinctUntilChanged().map { ref -> ref?.let { load(it.id) } }

    override suspend fun active(): WorkoutSession? = dao.active()?.let { load(it.id) }

    override suspend fun session(id: SessionId): WorkoutSession? = load(id.value)

    override fun observeSession(id: SessionId): Flow<WorkoutSession?> =
        dao.observeRef(id.value).distinctUntilChanged().map { ref -> ref?.let { load(it.id) } }

    override fun observeHistory(): Flow<List<HistoryRow>> = dao.observeHistory().map { rows ->
        rows.map {
            HistoryRow(SessionId(it.id), it.title, Instant.ofEpochMilli(it.startedAtMs), it.endedAtMs?.let { ms -> Instant.ofEpochMilli(ms) }, SessionStatus.valueOf(it.status), it.setCount)
        }
    }

    override suspend fun save(session: WorkoutSession, appended: List<SetEntry>) {
        val exercises = session.exercises.mapIndexed { i, e -> SessionExerciseEntity(session.id.value, i, e.exerciseId.value, e.skipped, e.targetSets, e.targetReps, e.restSec) }
        dao.saveAggregate(session.toEntity(), exercises, appended.map { it.toEntity() })
    }

    override suspend fun revisions(setId: SetId): List<SetEntry> = dao.revisions(setId.value).map { it.toModel() }

    override suspend fun finishedSince(since: Instant): List<WorkoutSession> =
        dao.finishedIdsSince(since.toEpochMilli()).mapNotNull { load(it) }

    override suspend fun lastRodLoad(exerciseId: ExerciseId): RodLoad? = dao.lastRodSet(exerciseId.value)?.rodsJson?.let { decodeRods(it) }
}

class RoomSettingsRepository(private val db: RepulseDatabase) : SettingsRepository {
    private val dao = db.kvDao()

    private fun parse(map: Map<String, String>) = UserSettings(
        defaultRestSec = map[KEY_REST]?.toIntOrNull() ?: 30,
        autoStartRest = map[KEY_AUTO_REST]?.toBooleanStrictOrNull() ?: true,
        weightUnit = map[KEY_UNIT]?.let { runCatching { WeightUnit.valueOf(it) }.getOrNull() } ?: WeightUnit.LB,
    )

    override fun observe(): Flow<UserSettings> = dao.observeAll().map { list -> parse(list.associate { it.key to it.value }) }.distinctUntilChanged()

    override suspend fun get(): UserSettings = parse(listOf(KEY_REST, KEY_AUTO_REST, KEY_UNIT).mapNotNull { k -> dao.get(k)?.let { k to it } }.toMap())

    override suspend fun update(transform: (UserSettings) -> UserSettings) = db.withTransaction {
        val next = transform(get())
        dao.put(KvEntity(KEY_REST, next.defaultRestSec.toString()))
        dao.put(KvEntity(KEY_AUTO_REST, next.autoStartRest.toString()))
        dao.put(KvEntity(KEY_UNIT, next.weightUnit.name))
    }

    private companion object {
        const val KEY_REST = "settings.rest_sec"
        const val KEY_AUTO_REST = "settings.auto_rest"
        const val KEY_UNIT = "settings.weight_unit"
    }
}

/** Inserts built-in data once. Never overwrites user edits. */
object Seeder {
    private const val KEY = "seed.version"

    suspend fun ensureSeeded(db: RepulseDatabase) = db.withTransaction {
        val kv = db.kvDao()
        val version = kv.get(KEY)?.toIntOrNull() ?: 0
        if (version >= Seed.VERSION) return@withTransaction
        if (version in 1..2) {
            // Existing installs: 30-second rest on the built-in routine, only where none was chosen.
            db.catalogDao().setMissingRest(Seed.Ids.PR3000_ROUTINE.value, Seed.PR3000_REST_SEC)
        }
        db.catalogDao().insertExercisesIfAbsent(Seed.exercises.map { it.toEntity() })
        if (version in 1..4) {
            // Existing installs: the default Bowflex routine became the back-friendly six-exercise
            // plan, and its three new exercises got new names and coaching notes.
            val renamed = setOf(Seed.Ids.ABDOMINAL_CRUNCH, Seed.Ids.INCLINE_PRESS, Seed.Ids.HIGH_REAR_DELT_ROW)
            Seed.exercises.filter { it.id in renamed }.forEach { db.catalogDao().upsertExercise(it.toEntity()) }
            db.catalogDao().replaceRoutine(
                Seed.pr3000Routine.toEntity(System.currentTimeMillis()), Seed.pr3000Routine.entryEntities(),
            )
        }
        db.equipmentDao().insertRodsIfAbsent(Seed.stockRods.map { it.toEntity() })
        db.equipmentDao().insertPresetsIfAbsent(Seed.presets.map { it.toEntity() })
        for (routine in listOf(Seed.pr3000Routine, Seed.pr3000EightyRoutine)) {
            if (db.catalogDao().insertRoutineIfAbsent(routine.toEntity(System.currentTimeMillis())) != -1L) {
                db.catalogDao().insertRoutineEntries(routine.entryEntities())
            }
        }
        kv.put(KvEntity(KEY, Seed.VERSION.toString()))
    }
}

/** Android clock: wall time, monotonic elapsed time and the boot count for reboot detection. */
class AndroidWorkoutClock(context: Context) : WorkoutClock {
    private val resolver = context.applicationContext.contentResolver

    override fun now(): Instant = Instant.now()
    override fun elapsedRealtimeMs(): Long = SystemClock.elapsedRealtime()
    override fun bootId(): String = Settings.Global.getInt(resolver, Settings.Global.BOOT_COUNT, -1).toString()
    override fun offsetSecondsAt(instant: Instant): Int = ZoneId.systemDefault().rules.getOffset(instant).totalSeconds
}

class RoomHeartRateRepository(db: RepulseDatabase) : app.repulse.core.workout.HeartRateRepository {
    private val dao = db.heartRateDao()

    fun observeSamples(sessionId: SessionId) = dao.observeSamples(sessionId.value)

    override suspend fun add(sessionId: SessionId, samples: List<app.repulse.core.model.HeartRateSample>) {
        val valid = samples.filter { it.bpm in app.repulse.core.model.HeartRate.PLAUSIBLE }
        if (valid.isNotEmpty()) dao.insert(valid.map { HeartRateSampleEntity(sessionId.value, it.at.toEpochMilli(), it.bpm) })
    }

    override suspend fun summary(sessionId: SessionId): app.repulse.core.model.HeartRateSummary? {
        val s = dao.stats(sessionId.value)
        if (s.count == 0 || s.avgBpm == null || s.maxBpm == null || s.minBpm == null) return null
        return app.repulse.core.model.HeartRateSummary(Math.round(s.avgBpm).toInt(), s.maxBpm, s.minBpm, s.count)
    }

    override suspend fun deleteFor(sessionId: SessionId) = dao.deleteFor(sessionId.value)
}

/** GPS routes of outdoor workouts. */
class RoomRouteRepository(db: RepulseDatabase) {
    private val dao = db.routeDao()

    fun observe(sessionId: SessionId): kotlinx.coroutines.flow.Flow<List<app.repulse.core.model.RoutePoint>> =
        dao.observe(sessionId.value).map { rows -> rows.map { it.toModel() } }

    suspend fun points(sessionId: SessionId): List<app.repulse.core.model.RoutePoint> = dao.points(sessionId.value).map { it.toModel() }

    suspend fun add(sessionId: SessionId, points: List<app.repulse.core.model.RoutePoint>) {
        val valid = points.filter { it.plausible }
        if (valid.isNotEmpty()) dao.insert(valid.map { RoutePointEntity(sessionId.value, it.epochMs, it.latitude, it.longitude, it.accuracyM, it.altitudeM) })
    }

    private fun RoutePointEntity.toModel() = app.repulse.core.model.RoutePoint(epochMs, latitude, longitude, accuracyM, altitudeM)
}
