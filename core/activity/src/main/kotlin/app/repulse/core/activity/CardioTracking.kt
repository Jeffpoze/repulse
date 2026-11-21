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
import android.location.Location
import android.location.LocationListener
import android.location.LocationManager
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

data class CardioReading(val sessionId: SessionId, val meters: Double, val hasFix: Boolean)
data class CalorieEstimate(val active: Int, val total: Int)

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
) {
    private val preferences = context.getSharedPreferences("activity_tracking", Context.MODE_PRIVATE)
    private val _reading = MutableStateFlow<CardioReading?>(null)
    val reading = _reading.asStateFlow()
    private val _shareLocation = MutableStateFlow<ShareLocation?>(null)
    val shareLocation = _shareLocation.asStateFlow()
    private val _weight = MutableStateFlow(preferences.getString("weight_kg", null)?.toDoubleOrNull())
    val weight = _weight.asStateFlow()
    val walkPrompts = WalkPrompts(context, active)

    fun setWeight(kg: Double?) {
        if (kg != null && (!kg.isFinite() || kg !in 25.0..350.0)) return
        preferences.edit().putString("weight_kg", kg?.toString()).apply()
        _weight.value = kg
    }

    fun meters(id: SessionId): Double = if (preferences.getString("workout", null) == id.value) {
        preferences.getString("meters", null)?.toDoubleOrNull() ?: 0.0
    } else 0.0

    internal fun publish(id: SessionId, meters: Double, fix: Boolean) {
        preferences.edit().putString("workout", id.value).putString("meters", meters.toString()).apply()
        _reading.value = CardioReading(id, meters, fix)
    }

    internal fun updateShareLocation(id: SessionId, location: Location) {
        _shareLocation.value = ShareLocation(id, location.latitude, location.longitude, location.elapsedRealtimeNanos)
    }

    internal fun clearShareLocation() {
        _shareLocation.value = null
    }

    fun ensureRunning() {
        if (OutdoorActivity.of(active.value) == null || !hasPreciseLocation(context)) return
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
        val note = estimate?.let { "Estimated calories: ${it.active} active · ${it.total} total (walking pace and body weight)." }
        controller.finishTracked(
            session.id, activity.exerciseId,
            Measurement(durationSec = seconds.toInt(), distance = meters.takeIf { it > 0 }?.let { Distance(it, DistanceUnit.METERS) }),
            note,
        )
    }

    companion object {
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
    private var current: Pair<SessionId, OutdoorActivity>? = null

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
            tracking.publish(id, meters, true)
            return@LocationListener
        }
        val seconds = (fix.elapsedRealtimeNanos - old.elapsedRealtimeNanos) / 1e9
        if (seconds <= 0) return@LocationListener
        val distance = old.distanceTo(fix).toDouble()
        if (seconds > 30 || distance / seconds > type.maxMetersPerSecond) {
            previous = fix
        } else if (distance >= maxOf(4.0, minOf(old.accuracy, fix.accuracy) / 2.0)) {
            previous = fix
            tracking.publish(id, (meters + distance).coerceAtMost(1_000_000.0), true)
        }
    }

    override fun onBind(intent: Intent?): IBinder? = null

    override fun onCreate() {
        super.onCreate()
        if (!CardioTracking.hasPreciseLocation(this)) { stopSelf(); return }
        val manager = getSystemService(NotificationManager::class.java)
        manager.createNotificationChannel(NotificationChannel("repulse_gps", "Workout GPS", NotificationManager.IMPORTANCE_LOW))
        val notification = NotificationCompat.Builder(this, "repulse_gps")
            .setSmallIcon(android.R.drawable.ic_menu_mylocation)
            .setContentTitle("REPULSE GPS")
            .setContentText("Outdoor workout in progress")
            .setOngoing(true)
            .setContentIntent(launchRepulse(this, 91))
            .build()
        try {
            startForeground(91, notification, ServiceInfo.FOREGROUND_SERVICE_TYPE_LOCATION)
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
                        previous = null
                        tracking.publish(session.id, tracking.meters(session.id), false)
                    }
                    if (session.status == SessionStatus.ACTIVE) listen() else stopListening()
                }
            }
        }
    }

    @SuppressLint("MissingPermission")
    private fun listen() {
        if (observing || !CardioTracking.hasPreciseLocation(this)) return
        observing = runCatching {
            locations.requestLocationUpdates(LocationManager.GPS_PROVIDER, 2_000, 0f, listener, Looper.getMainLooper())
        }.isSuccess
    }

    private fun stopListening() {
        if (observing) locations.removeUpdates(listener)
        observing = false
        previous = null
    }

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int = START_STICKY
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
