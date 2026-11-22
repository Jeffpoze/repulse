package app.repulse.core.activity

import android.Manifest
import android.annotation.SuppressLint
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.app.Service
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.content.pm.ServiceInfo
import android.hardware.Sensor
import android.hardware.SensorEvent
import android.hardware.SensorEventListener
import android.hardware.SensorManager
import android.location.Location
import android.location.LocationListener
import android.location.LocationManager
import android.os.Build
import android.os.IBinder
import android.os.Looper
import android.os.SystemClock
import androidx.core.app.NotificationCompat
import androidx.core.content.ContextCompat
import app.repulse.core.model.Distance
import app.repulse.core.model.DistanceUnit
import app.repulse.core.model.ExerciseId
import app.repulse.core.model.Measurement
import app.repulse.core.model.SessionId
import app.repulse.core.model.SessionStatus
import app.repulse.core.model.WorkoutSession
import app.repulse.core.workout.ActiveTime
import app.repulse.core.workout.WorkoutClock
import app.repulse.core.workout.WorkoutCommand
import app.repulse.core.workout.WorkoutController
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.collect
import kotlinx.coroutines.launch
import kotlin.math.roundToInt

interface CardioHost {
    val cardioTracking: CardioTracking
}

enum class OutdoorActivity(val exerciseId: ExerciseId, val title: String, val maxMetersPerSecond: Double) {
    WALK(ExerciseId("ex.cardio.walk"), "Outdoor walk", 3.5),
    RUN(ExerciseId("ex.cardio.run"), "Outdoor run", 9.0),
    CYCLE(ExerciseId("ex.cardio.cycle"), "Outdoor cycle", 25.0);

    companion object {
        fun of(session: WorkoutSession?): OutdoorActivity? {
            if (session == null || session.routineId != null) return null
            return entries.firstOrNull { session.title == it.title && session.exercises.firstOrNull()?.exerciseId == it.exerciseId }
        }
    }
}

data class ShareLocation(val sessionId: SessionId, val latitude: Double, val longitude: Double, val elapsedNanos: Long)

const val REMOTE_OUTDOOR_WALK = "repulse.remote.outdoor_walk"

data class CardioReading(val sessionId: SessionId, val meters: Double, val hasFix: Boolean, val steps: Long?)
/** [measured] is true when the numbers come from the watch's sensors rather than an estimate. */
data class CalorieEstimate(val active: Int, val total: Int, val measured: Boolean = false)

fun walkingCalories(weightKg: Double?, activeSeconds: Long, meters: Double): CalorieEstimate? {
    if (weightKg == null || !weightKg.isFinite() || weightKg !in 25.0..350.0 || activeSeconds <= 0 || meters <= 0) return null
    val mph = meters / 1609.344 * 3600 / activeSeconds
    val met = when {
        mph < 2.0 -> 2.3
        mph < 2.8 -> 3.0
        mph < 3.5 -> 3.8
        else -> 4.8
    }
    val resting = 3.5 * weightKg / 200 * activeSeconds / 60
    return CalorieEstimate(((met - 1) * resting).roundToInt(), (met * resting).roundToInt())
}

class CardioTracking(
    private val context: Context,
    val active: StateFlow<WorkoutSession?>,
    private val controller: WorkoutController,
    private val clock: WorkoutClock,
    /** Stores an accepted GPS fix of the running outdoor workout's route. */
    private val onRoutePoint: (SessionId, app.repulse.core.model.RoutePoint) -> Unit = { _, _ -> },
) {
    private val preferences = context.getSharedPreferences("activity_tracking", Context.MODE_PRIVATE)
    private val _reading = MutableStateFlow<CardioReading?>(null)
    val reading = _reading.asStateFlow()
    private val _shareLocation = MutableStateFlow<ShareLocation?>(null)
    val shareLocation = _shareLocation.asStateFlow()
    private var manualWeight = preferences.getString("weight_kg", null)?.toDoubleOrNull()
    private var journalWeight: Double? = null
    private val _weight = MutableStateFlow(manualWeight)
    val weight = _weight.asStateFlow()
    val walkPrompts = WalkPrompts(context, active)

    @Synchronized
    fun hasManualWeight() = manualWeight != null

    @Synchronized
    fun setJournalWeight(kg: Double?) {
        journalWeight = kg
        _weight.value = manualWeight ?: journalWeight
    }

    @Synchronized
    fun setWeight(kg: Double?) {
        if (kg != null && (!kg.isFinite() || kg !in 25.0..350.0)) return
        preferences.edit().putString("weight_kg", kg?.toString()).apply()
        manualWeight = kg
        _weight.value = manualWeight ?: journalWeight
    }

    internal fun recordRoute(id: SessionId, fix: Location) {
        onRoutePoint(
            id,
            app.repulse.core.model.RoutePoint(
                fix.time, fix.latitude, fix.longitude, fix.accuracy,
                fix.altitude.takeIf { fix.hasAltitude() },
            ),
        )
    }

    /**
     * Distance of [s]: what a finished workout saved with its set, otherwise the running total.
     * [meters] only knows the latest outdoor workout, so older ones need the saved distance.
     */
    fun distanceFor(s: WorkoutSession): Double =
        s.liveSets.mapNotNull { it.measurement.distance?.inMeters() }.sum().takeIf { it > 0 } ?: meters(s.id)

    fun meters(id: SessionId): Double = if (preferences.getString("workout", null) == id.value) {
        preferences.getString("meters", null)?.toDoubleOrNull() ?: 0.0
    } else 0.0

    fun steps(id: SessionId): Long? = if (preferences.getString("steps_workout", null) == id.value) {
        preferences.getLong("steps", 0)
    } else null

    internal fun addSteps(id: SessionId, increment: Long) {
        val count = (steps(id) ?: 0) + increment
        preferences.edit().putString("steps_workout", id.value).putLong("steps", count).apply()
        _reading.value = CardioReading(id, meters(id), _reading.value?.takeIf { it.sessionId == id }?.hasFix == true, count)
    }

    internal fun publish(id: SessionId, meters: Double, fix: Boolean) {
        preferences.edit().putString("workout", id.value).putString("meters", meters.toString()).apply()
        _reading.value = CardioReading(id, meters, fix, steps(id))
    }

    internal fun updateShareLocation(id: SessionId, location: Location) {
        _shareLocation.value = ShareLocation(id, location.latitude, location.longitude, location.elapsedRealtimeNanos)
    }

    internal fun clearShareLocation() {
        _shareLocation.value = null
    }

    fun ensureRunning() {
        val kind = OutdoorActivity.of(active.value) ?: return
        if (!hasPreciseLocation(context) && !(kind == OutdoorActivity.WALK && canCountSteps(context))) return
        runCatching { ContextCompat.startForegroundService(context, Intent(context, CardioService::class.java)) }
    }

    suspend fun finish(session: WorkoutSession) {
        val activity = OutdoorActivity.of(session)
        if (activity == null || session.liveSets.any { it.exerciseId == activity.exerciseId }) {
            controller.dispatch(session.id, WorkoutCommand.Finish)
            return
        }
        val seconds = (ActiveTime.elapsedMs(session.clock, clock) / 1000).coerceIn(1, 86_400)
        val meters = meters(session.id)
        val estimate = if (activity == OutdoorActivity.WALK) walkingCalories(weight.value, seconds, meters) else null
        val note = listOfNotNull(
            if (activity == OutdoorActivity.WALK) steps(session.id)?.let { "Steps: $it (recording device)." } else null,
            estimate?.let { "Estimated calories: ${it.active} active · ${it.total} total (walking pace and body weight)." },
        ).joinToString("\n").ifBlank { null }
        controller.finishTracked(
            session.id, activity.exerciseId,
            Measurement(durationSec = seconds.toInt(), distance = meters.takeIf { it > 0 }?.let { Distance(it, DistanceUnit.METERS) }),
            note,
        )
    }

    companion object {
        fun canCountSteps(context: Context): Boolean =
            ContextCompat.checkSelfPermission(context, Manifest.permission.ACTIVITY_RECOGNITION) == PackageManager.PERMISSION_GRANTED

        fun hasPreciseLocation(context: Context): Boolean =
            ContextCompat.checkSelfPermission(context, Manifest.permission.ACCESS_FINE_LOCATION) == PackageManager.PERMISSION_GRANTED
    }
}

class CardioService : Service() {
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Main.immediate)
    private val tracking get() = (application as CardioHost).cardioTracking
    private val locations get() = getSystemService(LocationManager::class.java)
    private var previous: Location? = null
    private var observing = false
    private var foregroundHasGps = false
    private val sensors get() = getSystemService(SensorManager::class.java)
    private var countingSteps = false
    private var stepBaseline: Long? = null
    private val stepListener = object : SensorEventListener {
        override fun onAccuracyChanged(sensor: Sensor?, accuracy: Int) = Unit

        override fun onSensorChanged(event: SensorEvent) {
            val (id, type) = current ?: return
            val session = tracking.active.value ?: return
            if (session.id != id || session.status != SessionStatus.ACTIVE || type != OutdoorActivity.WALK) return
            if (event.sensor.type == Sensor.TYPE_STEP_DETECTOR) {
                tracking.addSteps(id, 1)
            } else {
                val value = event.values.firstOrNull()?.takeIf { it.isFinite() && it >= 0 }?.toLong() ?: return
                val baseline = stepBaseline
                stepBaseline = value
                val delta = if (baseline != null && value >= baseline) value - baseline else 0
                tracking.addSteps(id, delta)
            }
        }
    }
    private var current: Pair<SessionId, OutdoorActivity>? = null
    private var outliers = 0

    private val listener = LocationListener { fix ->
        val (id, type) = current ?: return@LocationListener
        val session = tracking.active.value
        if (session?.id != id || session.status != SessionStatus.ACTIVE || OutdoorActivity.of(session) != type) return@LocationListener
        val ageSeconds = (SystemClock.elapsedRealtimeNanos() - fix.elapsedRealtimeNanos) / 1e9
        if (!fix.hasAccuracy() || fix.accuracy > 25f || ageSeconds !in 0.0..15.0) return@LocationListener
        tracking.updateShareLocation(id, fix)
        val old = previous
        val meters = tracking.meters(id)
        if (old == null) {
            previous = fix
            tracking.recordRoute(id, fix)
            tracking.publish(id, meters, true)
            return@LocationListener
        }
        val seconds = (fix.elapsedRealtimeNanos - old.elapsedRealtimeNanos) / 1e9
        if (seconds <= 0) return@LocationListener
        val distance = old.distanceTo(fix).toDouble()
        if (seconds > 30) {
            // After a gap the route starts a new segment here; the gap adds no distance.
            previous = fix
            tracking.recordRoute(id, fix)
        } else if (distance / seconds > type.maxMetersPerSecond) {
            // Too fast for this activity: usually one bad fix. Ignore it and keep measuring from
            // the last good one; only after several in a row start over from here (no distance).
            if (++outliers >= 3) {
                outliers = 0
                previous = fix
                tracking.recordRoute(id, fix)
            }
        } else if (distance >= maxOf(4.0, minOf(old.accuracy, fix.accuracy) / 2.0)) {
            outliers = 0
            previous = fix
            tracking.recordRoute(id, fix)
            tracking.publish(id, (meters + distance).coerceAtMost(1_000_000.0), true)
        }
    }

    override fun onBind(intent: Intent?): IBinder? = null

    override fun onCreate() {
        super.onCreate()
        val gps = CardioTracking.hasPreciseLocation(this)
        foregroundHasGps = gps
        val steps = CardioTracking.canCountSteps(this)
        if (!gps && !steps) { stopSelf(); return }
        val manager = getSystemService(NotificationManager::class.java)
        manager.createNotificationChannel(NotificationChannel("repulse_gps", "Workout GPS", NotificationManager.IMPORTANCE_LOW))
        val notification = NotificationCompat.Builder(this, "repulse_gps")
            .setSmallIcon(android.R.drawable.ic_menu_mylocation)
            .setContentTitle("REPULSE outdoor workout")
            .setContentText("Outdoor workout in progress")
            .setOngoing(true)
            .setContentIntent(launchRepulse(this, 91))
            .build()
        try {
            when {
                gps -> startForeground(91, notification, ServiceInfo.FOREGROUND_SERVICE_TYPE_LOCATION)
                Build.VERSION.SDK_INT >= 34 -> startForeground(91, notification, ServiceInfo.FOREGROUND_SERVICE_TYPE_HEALTH)
                else -> startForeground(91, notification, 0)
            }
        } catch (_: IllegalStateException) {
            stopSelf()
            return
        } catch (_: SecurityException) {
            stopSelf()
            return
        }
        scope.launch {
            tracking.active.collect { session ->
                val type = OutdoorActivity.of(session)
                if (session == null || type == null) {
                    stopSelf()
                } else {
                    val next = session.id to type
                    if (current != next) {
                        current = next
                        previous = null; outliers = 0
                        tracking.publish(session.id, tracking.meters(session.id), false)
                    }
                    if (session.status == SessionStatus.ACTIVE) {
                        listen()
                        if (type == OutdoorActivity.WALK) listenForSteps()
                    } else stopListening()
                }
            }
        }
    }

    @SuppressLint("MissingPermission")
    private fun listen() {
        if (observing || !foregroundHasGps || !CardioTracking.hasPreciseLocation(this)) return
        observing = runCatching {
            locations.requestLocationUpdates(LocationManager.GPS_PROVIDER, 2_000, 0f, listener, Looper.getMainLooper())
        }.isSuccess
    }

    private fun listenForSteps() {
        if (countingSteps || !CardioTracking.canCountSteps(this)) return
        val sensor = sensors.getDefaultSensor(Sensor.TYPE_STEP_COUNTER)
            ?: sensors.getDefaultSensor(Sensor.TYPE_STEP_DETECTOR)
            ?: return
        countingSteps = runCatching {
            sensors.registerListener(stepListener, sensor, SensorManager.SENSOR_DELAY_NORMAL)
        }.getOrDefault(false)
    }

    private fun stopListening() {
        if (countingSteps) sensors.unregisterListener(stepListener)
        countingSteps = false
        stepBaseline = null
        if (observing) locations.removeUpdates(listener)
        observing = false
        previous = null; outliers = 0
    }

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        if (!foregroundHasGps && CardioTracking.hasPreciseLocation(this)) {
            val notification = NotificationCompat.Builder(this, "repulse_gps")
                .setSmallIcon(android.R.drawable.ic_menu_mylocation)
                .setContentTitle("REPULSE outdoor workout")
                .setOngoing(true).setContentIntent(launchRepulse(this, 91)).build()
            foregroundHasGps = runCatching {
                startForeground(91, notification, ServiceInfo.FOREGROUND_SERVICE_TYPE_LOCATION)
                true
            }.getOrDefault(false)
        }
        if (tracking.active.value?.status == SessionStatus.ACTIVE) {
            if (current != null) listen()
            if (current?.second == OutdoorActivity.WALK) listenForSteps()
        }
        return START_STICKY
    }
    override fun onDestroy() {
        tracking.clearShareLocation()
        stopListening()
        scope.cancel()
        super.onDestroy()
    }
}

internal fun launchRepulse(context: Context, requestCode: Int): PendingIntent? =
    context.packageManager.getLaunchIntentForPackage(context.packageName)?.let {
        PendingIntent.getActivity(context, requestCode, it, PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT)
    }
