package app.repulse.core.database

import androidx.room.withTransaction
import app.repulse.core.sync.CaloriesDto
import app.repulse.core.sync.Crypto
import app.repulse.core.sync.ExerciseDto
import app.repulse.core.sync.HeartRateDto
import app.repulse.core.sync.RoutePointDto
import app.repulse.core.sync.PeerInfo
import app.repulse.core.sync.PresetDto
import app.repulse.core.sync.RodDto
import app.repulse.core.sync.RoutineDto
import app.repulse.core.sync.RoutineEntryDto
import app.repulse.core.sync.SessionDto
import app.repulse.core.sync.SessionExerciseDto
import app.repulse.core.sync.SetRevisionDto
import app.repulse.core.sync.Snapshot
import app.repulse.core.sync.SyncRules
import app.repulse.core.sync.TemplatesDto
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.map
import java.util.UUID

data class Pairing(val peer: PeerInfo, val key: ByteArray)

data class ApplyResult(val sessions: Int, val setRevisions: Int, val heartRate: Int)

/**
 * Sync state kept in this device's Room database: a random installation ID (never a node ID),
 * the pairing key, and snapshot export/merge. Data stays in the app's private storage.
 */
class SyncStore(private val db: RepulseDatabase) {
    private val kv = db.kvDao()
    private val dao = db.syncDao()
    private val sessions = db.sessionDao()
    private val measured = MeasuredCaloriesStore(db)

    suspend fun installationId(): String = db.withTransaction {
        kv.get(KEY_INSTALLATION) ?: UUID.randomUUID().toString().also { kv.put(KvEntity(KEY_INSTALLATION, it)) }
    }

    suspend fun pairing(): Pairing? {
        val id = kv.get(KEY_PEER_ID)?.takeIf { it.isNotBlank() } ?: return null
        val key = kv.get(KEY_PAIR_KEY)?.takeIf { it.isNotBlank() } ?: return null
        return Pairing(PeerInfo(id, kv.get(KEY_PEER_NAME) ?: "Paired device"), Crypto.unb64(key))
    }

    suspend fun savePairing(peer: PeerInfo, key: ByteArray) = db.withTransaction {
        kv.put(KvEntity(KEY_PEER_ID, peer.installationId))
        kv.put(KvEntity(KEY_PEER_NAME, peer.deviceName))
        kv.put(KvEntity(KEY_PAIR_KEY, Crypto.b64(key)))
        kv.put(KvEntity(KEY_LAST_SYNC, ""))
    }

    suspend fun clearPairing() = db.withTransaction {
        for (k in listOf(KEY_PEER_ID, KEY_PEER_NAME, KEY_PAIR_KEY, KEY_LAST_SYNC)) kv.put(KvEntity(k, ""))
    }

    suspend fun lastSyncMs(): Long? = kv.get(KEY_LAST_SYNC)?.toLongOrNull()

    suspend fun setLastSync(ms: Long) = kv.put(KvEntity(KEY_LAST_SYNC, ms.toString()))

    /** Finished and deleted workouts with every set revision and heart-rate sample. */
    suspend fun exportSessions(): Snapshot = db.withTransaction {
        val exercises = dao.shareableSessionExercises().groupBy { it.sessionId }
        val revisions = dao.shareableSetRevisions().groupBy { it.sessionId }
        val list = dao.shareableSessions().map { s ->
            SessionDto(
                id = s.id, title = s.title, routineId = s.routineId, status = s.status,
                startedAtMs = s.startedAtMs, startOffsetSec = s.startOffsetSec,
                endedAtMs = s.endedAtMs, endOffsetSec = s.endOffsetSec,
                currentIndex = s.currentIndex, activeAccumulatedMs = s.activeAccumulatedMs, revision = s.revision,
                exercises = exercises[s.id].orEmpty().map { SessionExerciseDto(it.position, it.exerciseId, it.skipped, it.targetSets, it.targetReps, it.restSec) },
                sets = revisions[s.id].orEmpty().map {
                    SetRevisionDto(
                        it.setId, it.revision, it.exerciseId, it.reps, it.weightValue, it.weightUnit, it.rodsJson,
                        it.durationSec, it.distanceValue, it.distanceUnit, it.completedAtMs, it.offsetSec, it.deleted, it.note,
                    )
                },
            )
        }
        Snapshot(
            list,
            dao.shareableHeartRate().map { HeartRateDto(it.sessionId, it.epochMs, it.bpm) },
            calories = list.mapNotNull { s -> measured.get(s.id)?.let { CaloriesDto(s.id, it) } },
            route = dao.shareableRoute().map { RoutePointDto(it.sessionId, it.epochMs, it.latitude, it.longitude, it.accuracyM, it.altitudeM) },
        )
    }

    /** The phone shares the body weight it uses for calories (NutriJournal's or the one set by hand). */
    suspend fun shareBodyWeight(kg: Double?) {
        val value = kg?.takeIf { it.isFinite() && it in 25.0..350.0 }?.toString() ?: ""
        if (kv.get(KEY_BODY_WEIGHT) != value) kv.put(KvEntity(KEY_BODY_WEIGHT, value))
    }

    /** The body weight the phone last shared, as received by the watch. */
    fun observeBodyWeight(): Flow<Double?> = kv.observe(KEY_BODY_WEIGHT)
        .map { v -> v?.toDoubleOrNull()?.takeIf { it.isFinite() && it in 25.0..350.0 } }
        .distinctUntilChanged()

    /** The phone's catalog, routines, rods, presets and settings for the watch. */
    suspend fun exportTemplates(): TemplatesDto = db.withTransaction {
        val entries = dao.allRoutineEntries().groupBy { it.routineId }
        TemplatesDto(
            exercises = db.catalogDao().allExercises().map { ExerciseDto(it.id, it.name, it.kind, it.station, it.stationVerified, it.manualName, it.stationNote, it.builtIn, it.archived) },
            routines = dao.allRoutines().map { r ->
                RoutineDto(r.id, r.name, r.builtIn, r.archived, r.updatedAtMs, entries[r.id].orEmpty().sortedBy { it.position }.map { RoutineEntryDto(it.position, it.exerciseId, it.targetSets, it.targetReps, it.restSec) })
            },
            rods = db.equipmentDao().rods().map { RodDto(it.id, it.side, it.nominalLb, it.position, it.retired) },
            presets = dao.allPresets().map { PresetDto(it.id, it.name, it.leftLb, it.rightLb) },
            settings = SETTINGS_KEYS.mapNotNull { k -> kv.get(k)?.let { k to it } }.toMap(),
        )
    }

    /**
     * Merges a peer's snapshot in one transaction: set revisions and heart rate are unioned,
     * session rows follow [SyncRules.incomingSessionWins], invalid items are skipped. Templates
     * replace local ones only when [acceptTemplates] (the watch accepts the phone's).
     */
    suspend fun restoreWorkouts(backup: WorkoutBackup): ApplyResult = db.withTransaction {
        db.catalogDao().insertExercisesIfAbsent(backup.exercises.map {
            ExerciseEntity(it.id, it.name, it.kind, it.station, it.stationVerified, it.manualName, it.stationNote, it.builtIn, it.archived)
        })
        apply(backup.workouts, acceptTemplates = false)
    }

    suspend fun apply(snapshot: Snapshot, acceptTemplates: Boolean): ApplyResult = db.withTransaction {
        var sessionsApplied = 0
        var revisionsApplied = 0
        val validIds = mutableSetOf<String>()
        for (s in snapshot.sessions) {
            if (!SyncRules.validSession(s)) continue
            val local = sessions.session(s.id)
            // An open workout on this device is never touched.
            if (local != null && (local.status == "ACTIVE" || local.status == "PAUSED")) continue
            validIds += s.id
            val revisions = s.sets.map {
                SetRevisionEntity(
                    it.setId, it.revision, s.id, it.exerciseId, it.reps, it.weightValue, it.weightUnit, it.rodsJson,
                    it.durationSec, it.distanceValue, it.distanceUnit, it.completedAtMs, it.offsetSec, it.deleted, it.note,
                )
            }
            val before = revisions.count { r -> sessions.revisions(r.setId).any { it.revision == r.revision } }
            if (SyncRules.incomingSessionWins(local?.revision, local?.status, s.revision, s.status)) {
                val entity = SessionEntity(
                    id = s.id, title = s.title, routineId = s.routineId, status = s.status,
                    startedAtMs = s.startedAtMs, startOffsetSec = s.startOffsetSec,
                    endedAtMs = s.endedAtMs, endOffsetSec = s.endOffsetSec, currentIndex = s.currentIndex,
                    activeAccumulatedMs = s.activeAccumulatedMs, activeSinceElapsedMs = null, activeSinceBootId = null,
                    activeSinceWallMs = null, restStartedAtMs = null, restDurationSec = null, restDeadlineElapsedMs = null,
                    restBootId = null, restDeadlineWallMs = null, restAlerted = false, revision = s.revision,
                )
                val exercises = s.exercises.sortedBy { it.position }.mapIndexed { i, e ->
                    SessionExerciseEntity(s.id, i, e.exerciseId, e.skipped, e.targetSets, e.targetReps, e.restSec)
                }
                sessions.saveAggregate(entity, exercises, revisions)
                sessionsApplied++
            } else {
                sessions.insertRevisions(revisions)
            }
            revisionsApplied += revisions.size - before
        }
        val hr = snapshot.heartRate.filter { SyncRules.validHeartRate(it) && it.sessionId in validIds }
        dao.insertHeartRate(hr.map { HeartRateSampleEntity(it.sessionId, it.epochMs, it.bpm) })
        val route = snapshot.route.filter { SyncRules.validRoutePoint(it) && it.sessionId in validIds }
        dao.insertRoute(route.map { RoutePointEntity(it.sessionId, it.epochMs, it.lat, it.lon, it.acc, it.alt) })
        for (c in snapshot.calories) {
            if (SyncRules.validCalories(c) && c.sessionId in validIds) measured.record(c.sessionId, c.totalKcal)
        }

        if (acceptTemplates) snapshot.templates?.let { applyTemplates(it) }
        ApplyResult(sessionsApplied, revisionsApplied, hr.size)
    }

    private suspend fun applyTemplates(t: TemplatesDto) {
        dao.upsertExercises(t.exercises.filter { it.id.isNotBlank() && it.name.isNotBlank() }.map {
            ExerciseEntity(it.id, it.name, it.kind, it.station, it.stationVerified, it.manualName, it.stationNote, it.builtIn, it.archived)
        })
        for (r in t.routines) {
            if (r.id.isBlank() || r.name.isBlank()) continue
            db.catalogDao().replaceRoutine(
                RoutineEntity(r.id, r.name, r.builtIn, r.archived, r.updatedAtMs),
                r.entries.sortedBy { it.position }.mapIndexed { i, e -> RoutineEntryEntity(r.id, i, e.exerciseId, e.targetSets, e.targetReps, e.restSec) },
            )
        }
        dao.upsertRods(t.rods.filter { it.nominalLb in 1..1000 && it.id.isNotBlank() }.map { RodEntity(it.id, it.side, it.nominalLb, it.position, it.retired) })
        dao.upsertPresets(t.presets.map { RodPresetEntity(it.id, it.name, it.leftLb, it.rightLb) })
        for ((k, v) in t.settings) if (k in SETTINGS_KEYS) kv.put(KvEntity(k, v))
    }

    companion object {
        private const val KEY_INSTALLATION = "sync.installation_id"
        private const val KEY_PEER_ID = "sync.peer_id"
        private const val KEY_PEER_NAME = "sync.peer_name"
        private const val KEY_PAIR_KEY = "sync.pair_key"
        private const val KEY_LAST_SYNC = "sync.last_ms"
        private const val KEY_BODY_WEIGHT = "settings.body_weight_kg"
        private val SETTINGS_KEYS = listOf("settings.rest_sec", "settings.auto_rest", "settings.weight_unit", KEY_BODY_WEIGHT)
    }
}
