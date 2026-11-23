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
                        container.reps.stop()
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
        scope.launch { liveLoop() }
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

    private var ongoing: OngoingActivity? = null
    private var shownStatus: String? = null

    /**
     * The live timer off-screen: buzzes 5-4-3-2-1 before a rest ends (the watch's own workout or
     * the phone's), buzzes when a phone rest ends, and keeps the Ongoing Activity on the watch
     * face showing the running time, or the rest countdown while resting.
     */
    private suspend fun liveLoop() {
        var lastTick: Int? = null
        var phoneRestAlerted: Long? = null
        while (true) {
            val own = container.active.value?.takeIf { it.isOpen }
            val phone = if (own == null) container.sync.phoneLive.value else null
            val paused = own?.status == SessionStatus.PAUSED || phone?.paused == true
            val restLeft = when {
                paused -> null
                own != null -> own.rest?.let { RestPolicy.remainingMs(it, container.clock) }?.takeIf { it > 0 }
                else -> phone?.restRemainingMs()
            }
            val count = app.repulse.core.workout.LiveWorkout.countdown(restLeft)
            if (count != null && count != lastTick) container.vibrateTick(count)
            lastTick = count
            // The phone marks its own rests alerted; on the watch, buzz once when one ends.
            val phoneEnd = phone?.restEndMs
            if (phoneEnd != null && phoneEnd != phoneRestAlerted && System.currentTimeMillis() >= phoneEnd && System.currentTimeMillis() - phoneEnd < 5_000) {
                phoneRestAlerted = phoneEnd
                container.vibrateRestDone()
            }
            val elapsed = own?.let { app.repulse.core.workout.ActiveTime.elapsedMs(it.clock, container.clock) } ?: phone?.elapsedNow()
            updateStatus(elapsed, restLeft, paused)
            delay(if (restLeft != null && restLeft < 7_000) 100 else 500)
        }
    }

    private fun updateStatus(elapsedMs: Long?, restLeftMs: Long?, paused: Boolean) {
        val now = android.os.SystemClock.elapsedRealtime()
        // Rebuild only when the kind of status (or the rest's end) changes; the parts tick on their own.
        val key = when {
            elapsedMs == null -> "none"
            paused -> "paused|${elapsedMs / 1000}"
            restLeftMs != null -> "rest|${(now + restLeftMs) / 1000}"
            else -> "time|${(now - elapsedMs) / 1000}"
        }
        if (key == shownStatus) return
        // A drift of a second in the stopwatch base doesn't need a new status.
        if (key.startsWith("time|") && shownStatus?.startsWith("time|") == true &&
            kotlin.math.abs(key.removePrefix("time|").toLong() - shownStatus!!.removePrefix("time|").toLong()) <= 1
        ) return
        shownStatus = key
        val status = when {
            elapsedMs == null -> Status.Builder().addTemplate("Workout in progress").build()
            paused -> Status.Builder().addTemplate("Paused #t#").addPart("t", Status.StopwatchPart(now - elapsedMs, now)).build()
            restLeftMs != null -> Status.Builder().addTemplate("Rest #t#").addPart("t", Status.TimerPart(now + restLeftMs)).build()
            else -> Status.Builder().addTemplate("#t#").addPart("t", Status.StopwatchPart(now - elapsedMs)).build()
        }
        // Updating posts the notification again, which needs notification permission on Wear OS 4+.
        if (Build.VERSION.SDK_INT >= 33 && ContextCompat.checkSelfPermission(this, android.Manifest.permission.POST_NOTIFICATIONS) != android.content.pm.PackageManager.PERMISSION_GRANTED) return
        try {
            ongoing?.update(applicationContext, status)
        } catch (e: SecurityException) {
            Log.d(TAG, "Status not updated: ${e.javaClass.simpleName}")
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
        ongoing = OngoingActivity.Builder(applicationContext, NOTIFICATION_ID, builder)
            .setStaticIcon(R.drawable.ic_stat_workout)
            .setTouchIntent(open)
            .setStatus(Status.Builder().addTemplate("Workout in progress").build())
            .build()
            .also { it.apply(applicationContext) }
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
