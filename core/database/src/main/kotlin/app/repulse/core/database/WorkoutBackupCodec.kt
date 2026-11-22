package app.repulse.core.database

import app.repulse.core.model.ExerciseKind
import app.repulse.core.model.Pr3000Station
import app.repulse.core.sync.ExerciseDto
import app.repulse.core.sync.Snapshot
import app.repulse.core.sync.SyncJson
import app.repulse.core.sync.SyncRules
import kotlinx.serialization.Serializable
import kotlinx.serialization.decodeFromString
import kotlinx.serialization.encodeToString

@Serializable
data class WorkoutBackup(
    val format: String,
    val version: Int,
    val workouts: Snapshot,
    val exercises: List<ExerciseDto>,
)

object WorkoutBackupCodec {
    const val MAX_BYTES = 32 * 1024 * 1024
    private const val FORMAT = "repulse-workout-backup"

    fun encode(workouts: Snapshot, exercises: List<ExerciseDto>): ByteArray =
        SyncJson.encodeToString(WorkoutBackup(FORMAT, 1, workouts.copy(templates = null), exercises))
            .encodeToByteArray().also { require(it.size <= MAX_BYTES) }

    fun decode(bytes: ByteArray): WorkoutBackup {
        require(bytes.size in 1..MAX_BYTES)
        val backup = SyncJson.decodeFromString<WorkoutBackup>(bytes.decodeToString(throwOnInvalidSequence = true))
        require(backup.format == FORMAT && backup.version == 1 && backup.workouts.templates == null)
        require(backup.workouts.sessions.all(SyncRules::validSession))
        require(backup.workouts.sessions.distinctBy { it.id }.size == backup.workouts.sessions.size)
        require(backup.workouts.heartRate.all(SyncRules::validHeartRate))
        require(backup.exercises.all {
            it.id.isNotBlank() && it.id.length <= 128 && it.name.isNotBlank() && it.name.length <= 200 &&
                ExerciseKind.entries.any { kind -> kind.name == it.kind } &&
                (it.station == null || Pr3000Station.entries.any { station -> station.name == it.station })
        })
        return backup
    }
}
