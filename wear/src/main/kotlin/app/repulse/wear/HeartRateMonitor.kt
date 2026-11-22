package app.repulse.wear

import android.Manifest
import android.annotation.SuppressLint
import android.content.Context
import android.content.pm.PackageManager
import android.os.Build
import android.os.SystemClock
import android.util.Log
import androidx.core.content.ContextCompat
import androidx.health.services.client.ExerciseUpdateCallback
import androidx.health.services.client.HealthServices
import androidx.health.services.client.data.Availability
import androidx.health.services.client.data.DataType
import androidx.health.services.client.data.DataTypeAvailability
import androidx.health.services.client.data.ExerciseConfig
import androidx.health.services.client.data.ExerciseEndReason
import androidx.health.services.client.data.ExerciseLapSummary
import androidx.health.services.client.data.ExerciseTrackedStatus
import androidx.health.services.client.data.ExerciseType
import androidx.health.services.client.data.ExerciseUpdate
import app.repulse.core.model.HeartRate
import app.repulse.core.model.HeartRateSample
import app.repulse.core.model.SessionId
import app.repulse.core.workout.HeartRateRepository
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.guava.await
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import java.time.Instant
import kotlin.math.roundToInt

sealed interface HrStatus {
    /** No workout is being tracked. */
    data object Off : HrStatus
    data object NeedsPermission : HrStatus
    data object Unsupported : HrStatus
    /** Another app (e.g. Samsung Health) owns the active exercise; we never take it over. */
    data object OtherAppTracking : HrStatus
    /** Tracking, waiting for a reading. */
    data object Acquiring : HrStatus
    data object Tracking : HrStatus
    data class Failed(val reason: String) : HrStatus
}

/** The permission that grants heart rate: granular on Wear OS 6 (API 36), BODY_SENSORS before. */
fun heartRatePermission(): String =
    if (Build.VERSION.SDK_INT >= 36) "android.permission.health.READ_HEART_RATE" else Manifest.permission.BODY_SENSORS

fun hasHeartRatePermission(context: Context): Boolean =
    ContextCompat.checkSelfPermission(context, heartRatePermission()) == PackageManager.PERMISSION_GRANTED

/** Activity recognition lets Health Services measure calories alongside heart rate. */
fun hasActivityPermission(context: Context): Boolean =
    ContextCompat.checkSelfPermission(context, Manifest.permission.ACTIVITY_RECOGNITION) == PackageManager.PERMISSION_GRANTED

/** Whether a workout start should still ask for heart rate or activity recognition (measured calories). */
fun needsWorkoutPermissions(context: Context): Boolean = !hasHeartRatePermission(context) || !hasActivityPermission(context)

/**
 * Health Services adapter. Starts an exercise only for a visible user-started workout, never
 * takes over another app's exercise, records only genuine plausible readings, and releases the
 * sensor when the workout ends.
 */
class HeartRateMonitor(
    private val context: Context,
    private val scope: CoroutineScope,
    private val repository: HeartRateRepository,
    /** Stores the running calorie total for a workout this watch owns. */
    private val onCalories: suspend (SessionId, Double) -> Unit = { _, _ -> },
) {
    private val client = HealthServices.getClient(context).exerciseClient
    private val mutex = Mutex()
    private var sessionId: SessionId? = null
    private var registered = false
    @Volatile private var exportOnly = false

    private val _status = MutableStateFlow<HrStatus>(HrStatus.Off)
    val status: StateFlow<HrStatus> = _status
    private val _last = MutableStateFlow<HeartRateSample?>(null)
    /** Last genuine reading; check [HeartRate.current] before showing it. */
    val last: StateFlow<HeartRateSample?> = _last
    private val _calories = MutableStateFlow<Pair<SessionId, Double>?>(null)
    /** Total calories (including resting) Health Services has measured for the tracked workout. */
    val calories: StateFlow<Pair<SessionId, Double>?> = _calories

    private val callback = object : ExerciseUpdateCallback {
        override fun onRegistered() = Unit

        override fun onRegistrationFailed(throwable: Throwable) {
            Log.w(TAG, "Health Services callback registration failed")
            _status.value = HrStatus.Failed("Heart rate unavailable")
        }

        // Lint misreports Health Services' public ExerciseEndReason constants as restricted.
        @SuppressLint("RestrictedApi", "WrongConstant")
        override fun onExerciseUpdateReceived(update: ExerciseUpdate) {
            val sid = sessionId ?: return
            val boot = Instant.ofEpochMilli(System.currentTimeMillis() - SystemClock.elapsedRealtime())
            val samples = update.latestMetrics.getData(DataType.HEART_RATE_BPM)
                .filter { HeartRate.isPlausible(it.value) }
                .map { HeartRateSample(it.getTimeInstant(boot), it.value.roundToInt()) }
            if (samples.isNotEmpty()) {
                _last.value = samples.maxBy { it.at }
                _status.value = HrStatus.Tracking
                if (!exportOnly) scope.launch { repository.add(sid, samples) }
            }
            update.latestMetrics.getData(DataType.CALORIES_TOTAL)?.total
                ?.takeIf { it.isFinite() && it in 0.0..20_000.0 }
                ?.let { kcal ->
                    _calories.value = sid to kcal
                    if (!exportOnly) scope.launch { onCalories(sid, kcal) }
                }
            val state = update.exerciseStateInfo
            if (state.state.isEnded && sessionId != null) {
                _status.value = when (state.endReason) {
                    ExerciseEndReason.AUTO_END_PERMISSION_LOST -> HrStatus.NeedsPermission
                    ExerciseEndReason.AUTO_END_SUPERSEDED -> HrStatus.OtherAppTracking
                    else -> HrStatus.Failed("Heart rate stopped")
                }
                sessionId = null
            }
        }

        override fun onLapSummaryReceived(lapSummary: ExerciseLapSummary) = Unit

        override fun onAvailabilityChanged(dataType: DataType<*, *>, availability: Availability) {
            if (dataType == DataType.HEART_RATE_BPM && availability is DataTypeAvailability &&
                availability != DataTypeAvailability.AVAILABLE && _status.value == HrStatus.Tracking
            ) {
                _status.value = HrStatus.Acquiring
            }
        }
    }

    /** Starts, or reattaches to, heart-rate tracking for [id]. Safe to call repeatedly. */
    // Lint misreports Health Services' public ExerciseTrackedStatus constants as restricted.
    @SuppressLint("RestrictedApi", "WrongConstant")
    suspend fun start(id: SessionId, phoneWorkout: Boolean = false) = mutex.withLock {
        if (sessionId == id && (_status.value == HrStatus.Tracking || _status.value == HrStatus.Acquiring)) return@withLock
        if (sessionId != id) { _last.value = null; _calories.value = null }
        exportOnly = phoneWorkout
        if (!hasHeartRatePermission(context)) {
            _status.value = HrStatus.NeedsPermission
            return@withLock
        }
        try {
            val caps = client.getCapabilitiesAsync().await()
            val type = ExerciseType.STRENGTH_TRAINING
            if (type !in caps.supportedExerciseTypes ||
                DataType.HEART_RATE_BPM !in caps.getExerciseTypeCapabilities(type).supportedDataTypes
            ) {
                _status.value = HrStatus.Unsupported
                return@withLock
            }
            val info = client.getCurrentExerciseInfoAsync().await()
            when (info.exerciseTrackedStatus) {
                ExerciseTrackedStatus.OTHER_APP_IN_PROGRESS -> {
                    _status.value = HrStatus.OtherAppTracking
                    return@withLock
                }
                ExerciseTrackedStatus.OWNED_EXERCISE_IN_PROGRESS -> {
                    // Process was recreated mid-workout: reattach instead of starting again.
                    sessionId = id
                    register()
                }
                else -> {
                    sessionId = id
                    register()
                    // Calories need activity recognition; ask for them only when the watch supports and allows it.
                    val withCalories = DataType.CALORIES_TOTAL in caps.getExerciseTypeCapabilities(type).supportedDataTypes &&
                        hasActivityPermission(context)
                    fun config(calories: Boolean) = ExerciseConfig.builder(type)
                        .setDataTypes(if (calories) setOf(DataType.HEART_RATE_BPM, DataType.CALORIES_TOTAL) else setOf(DataType.HEART_RATE_BPM))
                        .setIsAutoPauseAndResumeEnabled(false)
                        .setIsGpsEnabled(false)
                        .build()
                    try {
                        client.startExerciseAsync(config(withCalories)).await()
                    } catch (e: Exception) {
                        // Heart rate matters more than calories: retry without them.
                        if (!withCalories) throw e
                        Log.w(TAG, "Calories unavailable: ${e.javaClass.simpleName}")
                        client.startExerciseAsync(config(false)).await()
                    }
                }
            }
            _status.value = HrStatus.Acquiring
        } catch (e: Exception) {
            Log.w(TAG, "Could not start heart rate: ${e.javaClass.simpleName}")
            sessionId = null
            _status.value = HrStatus.Failed("Heart rate unavailable")
        }
    }

    suspend fun pause() = mutex.withLock { if (sessionId != null) runCatching { client.pauseExerciseAsync().await() } }

    suspend fun resume() = mutex.withLock { if (sessionId != null) runCatching { client.resumeExerciseAsync().await() } }

    /** Ends our exercise and releases the sensor and callback. */
    suspend fun stop() = mutex.withLock {
        if (sessionId != null) runCatching { client.endExerciseAsync().await() }
        sessionId = null
        if (registered) {
            runCatching { client.clearUpdateCallbackAsync(callback).await() }
            registered = false
        }
        _last.value = null
        _calories.value = null
        _status.value = HrStatus.Off
    }

    private fun register() {
        if (!registered) {
            client.setUpdateCallback(callback)
            registered = true
        }
    }

    private companion object {
        const val TAG = "RepulseHeartRate"
    }
}
