package app.repulse.wear

import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.app.Service
import android.content.Context
import android.content.Intent
import android.content.pm.ServiceInfo
import android.os.Build
import android.os.IBinder
import android.util.Log
import androidx.core.app.NotificationCompat
import androidx.core.content.ContextCompat
import androidx.wear.ongoing.OngoingActivity
import androidx.wear.ongoing.Status
import app.repulse.core.model.SessionStatus
import app.repulse.core.workout.Outcome
import app.repulse.core.workout.RestPolicy
import app.repulse.core.workout.WorkoutCommand
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.collectLatest
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.launch

/**
 * Keeps an open watch workout alive with the screen off: heart rate through Health Services, the
 * rest alert, and an Ongoing Activity that reopens the app. Runs only while a workout is open and
 * heart-rate permission is granted (a health foreground service requires it).
 */
class WorkoutService : Service() {
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Main.immediate)
    private val container get() = (application as WearApplication).container

    override fun onBind(intent: Intent?): IBinder? = null

    override fun onCreate() {
        super.onCreate()
        if (!hasHeartRatePermission(this)) {
            stopSelf()
            return
        }
        try {
            goForeground()
        } catch (e: Exception) {
            Log.w(TAG, "Could not start foreground workout: ${e.javaClass.simpleName}")
            stopSelf()
            return
        }

        // Keep the link to the phone up in the background while this service runs.
        container.sync.hold(app.repulse.core.lansync.WatchSyncClient.REASON_WORKOUT, true)
        scope.launch {
            kotlinx.coroutines.flow.combine(
                container.active.map { it?.id to it?.status }.distinctUntilChanged(),
                container.sync.phoneLive.map { it?.sessionId }.distinctUntilChanged(),
            ) { own, phone -> own to phone }.collectLatest { (own, phone) ->
                val (id, status) = own
                val ownOpen = id != null && status != SessionStatus.FINISHED && status != SessionStatus.DELETED
                when {
                    ownOpen && status == SessionStatus.PAUSED -> container.heartRate.pause()
                    ownOpen -> {
                        container.heartRate.start(id!!)
                        container.heartRate.resume()
                    }
                    // Following a phone workout: heart rate and calories go to the phone.
                    phone != null -> container.heartRate.start(app.repulse.core.model.SessionId(phone), phoneWorkout = true)
                    else -> {
                        container.heartRate.stop()
                        container.sync.syncSoon()
                        // Wait a little before stopping: a phone that just woke us may not be connected yet.
                        delay(45_000)
                        container.sync.hold(app.repulse.core.lansync.WatchSyncClient.REASON_PHONE, false)
                        stopSelf()
                    }
                }
            }
        }
        // Rest alert with the screen off. The engine marks it alerted once, so the UI and this
        // service can't both vibrate for the same rest.
        scope.launch {
            container.active.map { s -> s?.let { it.id to it.rest } }.distinctUntilChanged().collectLatest { pair ->
                val (id, rest) = pair ?: return@collectLatest
                if (rest == null || rest.alerted) return@collectLatest
                delay(RestPolicy.remainingMs(rest, container.clock))
                if (RestPolicy.shouldAlert(rest, container.clock)) {
                    val o = container.controller.dispatch(id, WorkoutCommand.MarkRestAlerted)
                    if (o is Outcome.Ok && o.changed) container.vibrateRestDone()
                }
            }
        }
    }

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int = START_STICKY

    override fun onDestroy() {
        scope.cancel()
        container.sync.hold(app.repulse.core.lansync.WatchSyncClient.REASON_WORKOUT, false)
        container.scope.launch { container.heartRate.stop() }
        super.onDestroy()
    }

    private fun goForeground() {
        val nm = getSystemService(NotificationManager::class.java)
        nm.createNotificationChannel(NotificationChannel(CHANNEL, "Workout in progress", NotificationManager.IMPORTANCE_DEFAULT))
        val open = PendingIntent.getActivity(
            this, 0,
            Intent(this, WearActivity::class.java).addFlags(Intent.FLAG_ACTIVITY_SINGLE_TOP),
            PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT,
        )
        val builder = NotificationCompat.Builder(this, CHANNEL)
            .setSmallIcon(R.drawable.ic_stat_workout)
            .setContentTitle("REPULSE workout")
            .setContentText("Workout in progress")
            .setCategory(NotificationCompat.CATEGORY_WORKOUT)
            .setOngoing(true)
            .setSilent(true)
            .setContentIntent(open)
        OngoingActivity.Builder(applicationContext, NOTIFICATION_ID, builder)
            .setStaticIcon(R.drawable.ic_stat_workout)
            .setTouchIntent(open)
            .setStatus(Status.Builder().addTemplate("Workout in progress").build())
            .build()
            .apply(applicationContext)
        val notification = builder.build()
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.UPSIDE_DOWN_CAKE) {
            startForeground(NOTIFICATION_ID, notification, ServiceInfo.FOREGROUND_SERVICE_TYPE_HEALTH)
        } else {
            startForeground(NOTIFICATION_ID, notification)
        }
    }

    companion object {
        private const val TAG = "RepulseWorkout"
        private const val CHANNEL = "workout"
        private const val NOTIFICATION_ID = 41

        /** Starts the service for an open workout when heart-rate permission is granted. */
        fun ensureRunning(context: Context) {
            if (!hasHeartRatePermission(context)) return
            runCatching { ContextCompat.startForegroundService(context, Intent(context, WorkoutService::class.java)) }
                .onFailure { Log.w(TAG, "Could not start workout service: ${it.javaClass.simpleName}") }
        }
    }
}
