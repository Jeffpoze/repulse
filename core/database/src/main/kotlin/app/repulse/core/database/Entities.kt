package app.repulse.core.database

import androidx.room.Entity
import androidx.room.ForeignKey
import androidx.room.Index
import androidx.room.PrimaryKey

@Entity(tableName = "exercise")
data class ExerciseEntity(
    @PrimaryKey val id: String,
    val name: String,
    val kind: String,
    val station: String?,
    val stationVerified: Boolean,
    val manualName: String?,
    val stationNote: String?,
    val builtIn: Boolean,
    val archived: Boolean,
)

@Entity(tableName = "routine")
data class RoutineEntity(
    @PrimaryKey val id: String,
    val name: String,
    val builtIn: Boolean,
    val archived: Boolean,
    val updatedAtMs: Long,
)

@Entity(
    tableName = "routine_entry",
    primaryKeys = ["routineId", "position"],
    foreignKeys = [ForeignKey(entity = RoutineEntity::class, parentColumns = ["id"], childColumns = ["routineId"], onDelete = ForeignKey.CASCADE)],
)
data class RoutineEntryEntity(
    val routineId: String,
    val position: Int,
    val exerciseId: String,
    val targetSets: Int?,
    val targetReps: Int?,
    val restSec: Int?,
)

@Entity(tableName = "rod")
data class RodEntity(
    @PrimaryKey val id: String,
    val side: String,
    val nominalLb: Int,
    val position: Int,
    val retired: Boolean,
)

@Entity(tableName = "rod_preset")
data class RodPresetEntity(
    @PrimaryKey val id: String,
    val name: String,
    /** Comma-separated nominal ratings, e.g. "50,30". */
    val leftLb: String,
    val rightLb: String,
)

/** All instants are UTC epoch millis; offsets are stored separately in seconds. */
@Entity(tableName = "session", indices = [Index("status")])
data class SessionEntity(
    @PrimaryKey val id: String,
    val title: String,
    val routineId: String?,
    val status: String,
    val startedAtMs: Long,
    val startOffsetSec: Int,
    val endedAtMs: Long?,
    val endOffsetSec: Int?,
    val currentIndex: Int,
    val activeAccumulatedMs: Long,
    val activeSinceElapsedMs: Long?,
    val activeSinceBootId: String?,
    val activeSinceWallMs: Long?,
    val restStartedAtMs: Long?,
    val restDurationSec: Int?,
    val restDeadlineElapsedMs: Long?,
    val restBootId: String?,
    val restDeadlineWallMs: Long?,
    val restAlerted: Boolean,
    val revision: Long,
)

@Entity(
    tableName = "session_exercise",
    primaryKeys = ["sessionId", "position"],
    foreignKeys = [ForeignKey(entity = SessionEntity::class, parentColumns = ["id"], childColumns = ["sessionId"], onDelete = ForeignKey.CASCADE)],
)
data class SessionExerciseEntity(
    val sessionId: String,
    val position: Int,
    val exerciseId: String,
    val skipped: Boolean,
    // Added in schema version 3.
    val targetSets: Int? = null,
    val targetReps: Int? = null,
    val restSec: Int? = null,
)

/** Append-only. A correction inserts revision + 1; rows are never updated in place. */
@Entity(
    tableName = "set_revision",
    primaryKeys = ["setId", "revision"],
    indices = [Index("sessionId"), Index("exerciseId")],
)
data class SetRevisionEntity(
    val setId: String,
    val revision: Int,
    val sessionId: String,
    val exerciseId: String,
    val reps: Int?,
    val weightValue: Double?,
    val weightUnit: String?,
    /** JSON snapshot of the rods (ID, side, label, nominal lb) as they were when recorded. */
    val rodsJson: String?,
    val durationSec: Int?,
    val distanceValue: Double?,
    val distanceUnit: String?,
    val completedAtMs: Long,
    val offsetSec: Int,
    val deleted: Boolean,
    val note: String?,
)

@Entity(tableName = "kv")
data class KvEntity(
    @PrimaryKey val key: String,
    val value: String,
)

data class ActiveRef(val id: String, val revision: Long)

data class HistoryRowEntity(
    val id: String,
    val title: String,
    val startedAtMs: Long,
    val endedAtMs: Long?,
    val status: String,
    val setCount: Int,
)

/** Heart-rate readings for a session (watch only). Added in schema version 2. */
@Entity(tableName = "heart_rate_sample", primaryKeys = ["sessionId", "epochMs"])
data class HeartRateSampleEntity(
    val sessionId: String,
    val epochMs: Long,
    val bpm: Int,
)

/** GPS route points for an outdoor workout. Added in schema version 5. */
@Entity(tableName = "route_point", primaryKeys = ["sessionId", "epochMs"])
data class RoutePointEntity(
    val sessionId: String,
    val epochMs: Long,
    val latitude: Double,
    val longitude: Double,
    val accuracyM: Float,
    val altitudeM: Double?,
)

data class HeartRateStats(val avgBpm: Double?, val maxBpm: Int?, val minBpm: Int?, val count: Int)
