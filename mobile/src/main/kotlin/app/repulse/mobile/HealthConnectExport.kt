package app.repulse.mobile

import android.content.Context
import android.util.Log
import androidx.health.connect.client.HealthConnectClient
import androidx.health.connect.client.permission.HealthPermission
import androidx.health.connect.client.records.ActiveCaloriesBurnedRecord
import androidx.health.connect.client.records.DistanceRecord
import androidx.health.connect.client.records.ExerciseRoute
import androidx.health.connect.client.records.ExerciseSessionRecord
import androidx.health.connect.client.records.HeartRateRecord
import androidx.health.connect.client.records.Record
import androidx.health.connect.client.records.metadata.Device
import androidx.health.connect.client.records.metadata.Metadata
import androidx.health.connect.client.units.Energy
import androidx.health.connect.client.units.Length
import app.repulse.core.activity.OutdoorActivity
import app.repulse.core.model.WorkoutSession
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.asStateFlow
import java.time.Instant
import java.time.ZoneOffset

/**
 * Writes finished workouts to Health Connect, where Samsung Health, Google Fit and other health
 * apps can show them: the exercise session (with the GPS route when allowed), active calories,
 * heart rate and distance. Records carry the workout's ID, so sending one again updates it
 * instead of adding a copy. Write only; REPULSE reads nothing from Health Connect.
 */
internal class HealthConnectExport(private val context: Context) {
    private val settings = context.getSharedPreferences("health_connect", Context.MODE_PRIVATE)
    private val _enabled = MutableStateFlow(settings.getBoolean(ENABLED, false))
    val enabled = _enabled.asStateFlow()
    private val _status = MutableStateFlow(settings.getString(STATUS, null))
    val status = _status.asStateFlow()

    /** Installed and usable on this phone (built into Android 14+, an app before that). */
    fun available(): Boolean = HealthConnectClient.getSdkStatus(context) == HealthConnectClient.SDK_AVAILABLE

    fun needsUpdate(): Boolean = HealthConnectClient.getSdkStatus(context) == HealthConnectClient.SDK_UNAVAILABLE_PROVIDER_UPDATE_REQUIRED

    private fun client() = HealthConnectClient.getOrCreate(context)

    suspend fun granted(): Set<String> = runCatching { client().permissionController.getGrantedPermissions() }.getOrDefault(emptySet())

    suspend fun hasCore(): Boolean = available() && granted().containsAll(CORE)

    fun setEnabled(on: Boolean) {
        settings.edit().putBoolean(ENABLED, on).apply()
        _enabled.value = on
    }

    /** Sends [sessions] (finished ones only). Returns how many workouts were written. */
    suspend fun export(sessions: List<WorkoutSession>, details: suspend (WorkoutSession) -> Details): Int {
        if (!enabled.value || !available()) return 0
        val granted = granted()
        if (!granted.containsAll(CORE)) {
            setStatus("Health Connect access was removed. Connect again to keep sending workouts.")
            return 0
        }
        var written = 0
        for (s in sessions.filter { it.status == app.repulse.core.model.SessionStatus.FINISHED && it.endedAt != null }) {
            try {
                client().insertRecords(records(s, details(s), granted))
                written++
            } catch (e: Exception) {
                Log.w(TAG, "Health Connect write failed: ${e.javaClass.simpleName}")
                setStatus("Couldn't send a workout to Health Connect. It will try again after your next workout.")
                return written
            }
        }
        if (written > 0) {
            val label = java.time.format.DateTimeFormatter.ofPattern("MMM d, HH:mm").withZone(java.time.ZoneId.systemDefault()).format(Instant.now())
            setStatus(if (written == 1) "Last workout sent $label" else "$written workouts sent $label")
        }
        return written
    }

    /** What a workout needs beyond the session itself. */
    data class Details(
        val activeKcal: Int?,
        val meters: Double,
        val heartRate: List<Pair<Instant, Int>>,
        val route: List<app.repulse.core.model.RoutePoint>,
        /** True when the watch tracked it (heart rate or measured calories). */
        val fromWatch: Boolean,
    )

    private fun records(s: WorkoutSession, d: Details, granted: Set<String>): List<Record> {
        val start = s.startedAt
        val end = s.endedAt!!.coerceAtLeast(start.plusSeconds(1))
        val startOffset = ZoneOffset.ofTotalSeconds(s.startOffsetSeconds)
        val endOffset = ZoneOffset.ofTotalSeconds(s.endOffsetSeconds ?: s.startOffsetSeconds)
        val device = Device(type = if (d.fromWatch) Device.TYPE_WATCH else Device.TYPE_PHONE)
        fun meta(kind: String) = Metadata.activelyRecorded(device, clientRecordId = "repulse-${s.id.value}-$kind", clientRecordVersion = s.revision)
        val outdoor = OutdoorActivity.of(s)
        val type = when (outdoor) {
            OutdoorActivity.WALK -> ExerciseSessionRecord.EXERCISE_TYPE_WALKING
            OutdoorActivity.RUN -> ExerciseSessionRecord.EXERCISE_TYPE_RUNNING
            OutdoorActivity.CYCLE -> ExerciseSessionRecord.EXERCISE_TYPE_BIKING
            null -> if (s.title.contains("push", true)) ExerciseSessionRecord.EXERCISE_TYPE_CALISTHENICS else ExerciseSessionRecord.EXERCISE_TYPE_STRENGTH_TRAINING
        }
        val route = d.route.filter { !it.epochMs.let(Instant::ofEpochMilli).isBefore(start) && !Instant.ofEpochMilli(it.epochMs).isAfter(end) }
            .takeIf { it.size >= 2 && HealthPermission.PERMISSION_WRITE_EXERCISE_ROUTE in granted }
            ?.let { points ->
                ExerciseRoute(
                    points.map {
                        ExerciseRoute.Location(
                            time = Instant.ofEpochMilli(it.epochMs), latitude = it.latitude, longitude = it.longitude,
                            horizontalAccuracy = Length.meters(it.accuracyM.toDouble()), altitude = it.altitudeM?.let(Length::meters),
                        )
                    },
                )
            }
        return buildList {
            add(
                ExerciseSessionRecord(
                    startTime = start, startZoneOffset = startOffset, endTime = end, endZoneOffset = endOffset,
                    metadata = meta("session"), exerciseType = type, title = s.title, notes = "Recorded with REPULSE",
                    exerciseRoute = route,
                ),
            )
            d.activeKcal?.takeIf { it > 0 }?.let {
                add(ActiveCaloriesBurnedRecord(start, startOffset, end, endOffset, Energy.kilocalories(it.toDouble()), meta("calories")))
            }
            if (d.meters >= 1 && HealthPermission.getWritePermission(DistanceRecord::class) in granted) {
                add(DistanceRecord(start, startOffset, end, endOffset, Length.meters(d.meters), meta("distance")))
            }
            val samples = d.heartRate.filter { (t, _) -> !t.isBefore(start) && !t.isAfter(end) }
            if (samples.isNotEmpty() && HealthPermission.getWritePermission(HeartRateRecord::class) in granted) {
                add(
                    HeartRateRecord(
                        start, startOffset, end, endOffset,
                        samples.map { (t, bpm) -> HeartRateRecord.Sample(t, bpm.toLong()) },
                        meta("heart"),
                    ),
                )
            }
        }
    }

    private fun setStatus(text: String) {
        settings.edit().putString(STATUS, text).apply()
        _status.value = text
    }

    companion object {
        private const val TAG = "RepulseHealthConnect"
        private const val ENABLED = "enabled"
        private const val STATUS = "status"

        /** Needed for anything to be sent. */
        val CORE = setOf(
            HealthPermission.getWritePermission(ExerciseSessionRecord::class),
            HealthPermission.getWritePermission(ActiveCaloriesBurnedRecord::class),
        )

        /** Everything REPULSE asks for; heart rate, distance and route are optional. */
        val ALL = CORE + setOf(
            HealthPermission.getWritePermission(HeartRateRecord::class),
            HealthPermission.getWritePermission(DistanceRecord::class),
            HealthPermission.PERMISSION_WRITE_EXERCISE_ROUTE,
        )
    }
}
