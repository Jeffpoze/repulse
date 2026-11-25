package app.repulse.core.sync

import kotlinx.serialization.SerialName
import kotlinx.serialization.Serializable
import kotlinx.serialization.json.Json

/** Bumped on incompatible changes. A peer with a different version is told to update. */
const val PROTOCOL_VERSION = 1

/** mDNS service type the phone advertises on the local network. */
const val SERVICE_TYPE = "_repulse._tcp"

/** Largest frame either side will accept (a full history snapshot is far smaller). */
const val MAX_FRAME_BYTES = 16 * 1024 * 1024

val SyncJson = Json {
    classDiscriminator = "t"
    ignoreUnknownKeys = true
    encodeDefaults = true
}

object Modes {
    const val PAIR = "pair"
    const val SYNC = "sync"
}

/** First frame from the watch, in the clear. Contains only public values. */
@Serializable
data class ClientHello(
    val mode: String,
    val installationId: String,
    val deviceName: String,
    val protocol: Int,
    val nonce: String,
    val publicKey: String? = null,
)

/** Phone's reply, in the clear. */
@Serializable
data class ServerHello(
    val accepted: Boolean,
    val reason: String? = null,
    val installationId: String,
    val deviceName: String,
    val protocol: Int,
    val nonce: String,
    val publicKey: String? = null,
)

/** Everything after the hellos is one of these, encrypted. */
@Serializable
sealed interface SyncMessage

/** Sent once the user has confirmed the matching pairing code on that device. */
@Serializable
@SerialName("pair_confirm")
data object PairConfirm : SyncMessage

/**
 * The sender's shareable state. Sessions are finished or deleted ones only: open workouts stay
 * on the device that started them. Templates are sent by the phone only.
 */
@Serializable
@SerialName("snapshot")
data class Snapshot(
    val sessions: List<SessionDto>,
    val heartRate: List<HeartRateDto> = emptyList(),
    val templates: TemplatesDto? = null,
    val liveOnly: Boolean = false,
    val liveWorkout: String? = null,
    val liveHeartRate: HeartRateDto? = null,
    /** Title and paused state of the phone's live workout, so the watch can show and control it. */
    val liveTitle: String? = null,
    val livePaused: Boolean = false,
    /** Calories the watch measured for finished workouts in [sessions]. */
    val calories: List<CaloriesDto> = emptyList(),
    /** Running calorie total the watch measures for the phone's live workout. */
    val liveCalories: CaloriesDto? = null,
    /** GPS route points of finished outdoor workouts in [sessions]. Older peers ignore this field. */
    val route: List<RoutePointDto> = emptyList(),
    /** Watch → phone: reps the watch is counting for the phone's live workout. */
    val liveReps: LiveRepsDto? = null,
    /** Phone → watch: the live workout's running time (ms) when this was sent. */
    val liveElapsedMs: Long? = null,
    /** Phone → watch: when the current rest ends (wall clock, epoch ms) and its length. */
    val liveRestEndMs: Long? = null,
    val liveRestSec: Int? = null,
    /** Phone → watch: "Set 2 of 3 · Push-ups". */
    val liveSet: String? = null,
    /**
     * Phone → watch: the saved route picked to follow, as SavedRoutes JSON ("" = none, null from
     * phones that don't send it). The watch follows it with its own GPS.
     */
    val followRoute: String? = null,
) : SyncMessage

/** Reps the watch counted so far in the current set of the phone's workout. */
@Serializable
data class LiveRepsDto(val sessionId: String, val reps: Int)

/** Sent after a snapshot has been applied and committed. */
@Serializable
@SerialName("ack")
data class Ack(val sessionsApplied: Int, val setRevisionsApplied: Int) : SyncMessage

/** Phone asks the watch to start a routine. The watch owns the resulting workout. */
@Serializable
@SerialName("start_routine")
data class StartRoutine(val requestId: String, val routineId: String) : SyncMessage

@Serializable
@SerialName("start_result")
data class StartResult(val requestId: String, val started: Boolean, val reason: String? = null) : SyncMessage

@Serializable
@SerialName("ping")
data object Ping : SyncMessage

@Serializable
data class SessionDto(
    val id: String,
    val title: String,
    val routineId: String? = null,
    val status: String,
    val startedAtMs: Long,
    val startOffsetSec: Int,
    val endedAtMs: Long? = null,
    val endOffsetSec: Int? = null,
    val currentIndex: Int = 0,
    val activeAccumulatedMs: Long = 0,
    val revision: Long,
    val exercises: List<SessionExerciseDto> = emptyList(),
    /** Every revision of every set, so corrections and deletions merge by revision. */
    val sets: List<SetRevisionDto> = emptyList(),
)

@Serializable
data class SessionExerciseDto(
    val position: Int,
    val exerciseId: String,
    val skipped: Boolean = false,
    val targetSets: Int? = null,
    val targetReps: Int? = null,
    val restSec: Int? = null,
)

@Serializable
data class SetRevisionDto(
    val setId: String,
    val revision: Int,
    val exerciseId: String,
    val reps: Int? = null,
    val weightValue: Double? = null,
    val weightUnit: String? = null,
    val rodsJson: String? = null,
    val durationSec: Int? = null,
    val distanceValue: Double? = null,
    val distanceUnit: String? = null,
    val completedAtMs: Long,
    val offsetSec: Int,
    val deleted: Boolean = false,
    val note: String? = null,
)

@Serializable
data class HeartRateDto(val sessionId: String, val epochMs: Long, val bpm: Int)

/** One GPS fix of a finished outdoor workout's route. */
@Serializable
data class RoutePointDto(
    val sessionId: String,
    val epochMs: Long,
    val lat: Double,
    val lon: Double,
    val acc: Float,
    val alt: Double? = null,
)

/** Total calories (including resting) that the watch measured during a workout. */
@Serializable
data class CaloriesDto(val sessionId: String, val totalKcal: Double)

@Serializable
data class TemplatesDto(
    val exercises: List<ExerciseDto>,
    val routines: List<RoutineDto>,
    val rods: List<RodDto>,
    val presets: List<PresetDto>,
    val settings: Map<String, String> = emptyMap(),
)

@Serializable
data class ExerciseDto(
    val id: String,
    val name: String,
    val kind: String,
    val station: String? = null,
    val stationVerified: Boolean = false,
    val manualName: String? = null,
    val stationNote: String? = null,
    val builtIn: Boolean = false,
    val archived: Boolean = false,
)

@Serializable
data class RoutineDto(
    val id: String,
    val name: String,
    val builtIn: Boolean,
    val archived: Boolean,
    val updatedAtMs: Long,
    val entries: List<RoutineEntryDto>,
)

@Serializable
data class RoutineEntryDto(
    val position: Int,
    val exerciseId: String,
    val targetSets: Int? = null,
    val targetReps: Int? = null,
    val restSec: Int? = null,
)

@Serializable
data class RodDto(val id: String, val side: String, val nominalLb: Int, val position: Int, val retired: Boolean)

@Serializable
data class PresetDto(val id: String, val name: String, val leftLb: String, val rightLb: String)

/** Watch asks the phone to pause, resume or finish the phone's live workout. The phone decides. */
@Serializable
@SerialName("control")
data class ControlWorkout(val requestId: String, val sessionId: String, val action: String) : SyncMessage {
    companion object {
        const val PAUSE = "pause"
        const val RESUME = "resume"
        const val FINISH = "finish"
    }
}

@Serializable
@SerialName("control_result")
data class ControlResult(val requestId: String, val ok: Boolean, val reason: String? = null) : SyncMessage
