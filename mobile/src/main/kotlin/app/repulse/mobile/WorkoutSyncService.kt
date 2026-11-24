package app.repulse.mobile

import android.Manifest
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.app.Service
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.content.pm.ServiceInfo
import android.os.Build
import android.os.IBinder
import android.os.VibrationEffect
import android.os.Vibrator
import android.os.VibratorManager
import android.util.Log
import androidx.core.app.NotificationCompat
import androidx.core.app.NotificationManagerCompat
import androidx.core.app.ServiceCompat
import androidx.core.content.ContextCompat
import app.repulse.core.model.SessionStatus
import app.repulse.core.workout.ActiveTime
import app.repulse.core.workout.LiveWorkout
import app.repulse.core.workout.RestPolicy
import app.repulse.core.workout.WorkoutCommand
import app.repulse.core.workout.Outcome
import app.repulse.mobile.ui.vibrateRestDone
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.delay
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch

/**
 * Keeps REPULSE in the foreground while a workout is open on the phone. Without it Android cuts
 * the app's network a few seconds after the screen turns off, and the watch can't reach the
 * phone for live heart rate, calories or controls until the phone is woken.
 *
 * Its notification is the live timer: the workout time (a timer chip in the status bar on
 * Android 16), the rest countdown while resting, heart rate and the current set. It also ticks
 * 5-4-3-2-1 before a rest ends and buzzes when it's over, even with the app closed.
 */
class WorkoutSyncService : Service() {
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Main.immediate)
    private var loop: Job? = null
    private var title: String = "Workout in progress"
    private var shown: String? = null

    override fun onBind(intent: Intent?): IBinder? = null

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        val manager = getSystemService(NotificationManager::class.java)
        manager.createNotificationChannel(NotificationChannel(CHANNEL, "Workout in progress", NotificationManager.IMPORTANCE_LOW))
        title = intent?.getStringExtra(EXTRA_TITLE) ?: title
        intent?.action?.let { control(it) }
        shown = null
        try {
            ServiceCompat.startForeground(this, ID, build(null), ServiceInfo.FOREGROUND_SERVICE_TYPE_CONNECTED_DEVICE)
        } catch (e: Exception) {
            Log.w(TAG, "Could not stay in the foreground: ${e.javaClass.simpleName}")
            stopSelf()
            return START_NOT_STICKY
        }
        if (loop?.isActive != true) loop = scope.launch { run() }
        return START_NOT_STICKY
    }

    /** Pause, resume, skip the rest or end the workout from the notification's buttons. */
    private fun control(action: String) {
        val c = (application as RepulseApplication).container
        val s = c.active.value?.takeIf { it.isOpen } ?: return
        c.scope.launch {
            when (action) {
                ACTION_PAUSE -> c.controller.dispatch(s.id, WorkoutCommand.Pause)
                ACTION_RESUME -> c.controller.dispatch(s.id, WorkoutCommand.Resume)
                ACTION_SKIP_REST -> c.controller.dispatch(s.id, WorkoutCommand.CancelRest)
                // Same as ending it in the app or from the watch (stops GPS for outdoor workouts too).
                ACTION_END -> c.cardio.finish(s)
            }
        }
    }

    private fun actionIntent(action: String, code: Int): PendingIntent {
        val i = Intent(this, WorkoutSyncService::class.java).setAction(action)
        return PendingIntent.getForegroundService(this, code, i, PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT)
    }

    override fun onDestroy() {
        scope.cancel()
        super.onDestroy()
    }

    private data class State(val key: String, val elapsedMs: Long, val restLeftMs: Long?, val text: String, val paused: Boolean)

    private fun state(): State? {
        val c = (application as RepulseApplication).container
        val s = c.active.value?.takeIf { it.isOpen } ?: return null
        val paused = s.status == SessionStatus.PAUSED
        val left = s.rest?.let { RestPolicy.remainingMs(it, c.clock) }?.takeIf { it > 0 && !paused }
        val names = c.exercises.value.associate { it.id to it.name }
        val bpm = c.lastPhoneHeartRate.value?.takeIf { it.first == s.id.value && System.currentTimeMillis() - it.second.at.toEpochMilli() < 30_000 }?.second?.bpm
        val reps = c.lastPhoneReps.value?.takeIf { it.first == s.id.value }?.second
        val text = listOfNotNull(
            if (paused) "Paused" else null,
            bpm?.let { "♥ $it" },
            LiveWorkout.setLabel(s) { names[it] },
            reps?.let { "$it reps" },
        ).joinToString(" · ").ifEmpty { "Staying in sync with your watch" }
        // Rebuild the notification only when what it shows changes; the chronometer runs itself.
        val restBucket = left?.let { (System.currentTimeMillis() + it) / 1000 }
        return State("$paused|$restBucket|$text", ActiveTime.elapsedMs(s.clock, c.clock), left, text, paused)
    }

    private suspend fun run() {
        val c = (application as RepulseApplication).container
        var lastTick: Int? = null
        while (scope.isActive) {
            val st = state()
            if (st != null && st.key != shown && canNotify()) {
                try {
                    NotificationManagerCompat.from(this).notify(ID, build(st))
                    shown = st.key
                } catch (e: SecurityException) {
                    Log.d(TAG, "Timer not updated: ${e.javaClass.simpleName}")
                }
            }
            // 5-4-3-2-1 before the rest ends, then the rest-done buzz (once, shared with the app).
            val count = LiveWorkout.countdown(st?.restLeftMs)
            if (count != null && count != lastTick) tick(count)
            lastTick = count
            val s = c.active.value
            val rest = s?.rest
            if (s != null && s.status == SessionStatus.ACTIVE && rest != null && RestPolicy.shouldAlert(rest, c.clock)) {
                val o = c.controller.dispatch(s.id, WorkoutCommand.MarkRestAlerted)
                if (o is Outcome.Ok && o.changed) vibrateRestDone(this)
            }
            delay(if (st?.restLeftMs != null && st.restLeftMs < 7_000) 100 else 500)
        }
    }

    private fun canNotify() = Build.VERSION.SDK_INT < 33 ||
        ContextCompat.checkSelfPermission(this, Manifest.permission.POST_NOTIFICATIONS) == PackageManager.PERMISSION_GRANTED

    private fun build(st: State?): android.app.Notification {
        val open = packageManager.getLaunchIntentForPackage(packageName)?.let {
            PendingIntent.getActivity(this, 0, it, PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT)
        }
        val b = NotificationCompat.Builder(this, CHANNEL)
            .setSmallIcon(R.drawable.ic_launcher_foreground)
            .setContentTitle(title)
            .setContentText(st?.text ?: "Staying in sync with your watch while the screen is off")
            .setCategory(NotificationCompat.CATEGORY_WORKOUT)
            .setOngoing(true)
            .setSilent(true)
            .setOnlyAlertOnce(true)
            .setContentIntent(open)
            .setRequestPromotedOngoing(true)
            // Timer and buttons on the lock screen too; ending still asks you to unlock.
            .setVisibility(NotificationCompat.VISIBILITY_PUBLIC)
        val paused = st?.paused == true
        b.addAction(
            if (paused) NotificationCompat.Action.Builder(R.drawable.ic_launcher_foreground, "Resume", actionIntent(ACTION_RESUME, 1)).build()
            else NotificationCompat.Action.Builder(R.drawable.ic_launcher_foreground, "Pause", actionIntent(ACTION_PAUSE, 2)).build(),
        )
        if (st?.restLeftMs != null) {
            b.addAction(NotificationCompat.Action.Builder(R.drawable.ic_launcher_foreground, "Skip rest", actionIntent(ACTION_SKIP_REST, 3)).build())
        }
        b.addAction(
            NotificationCompat.Action.Builder(R.drawable.ic_launcher_foreground, "End workout", actionIntent(ACTION_END, 4))
                .setAuthenticationRequired(true).build(),
        )
        val now = System.currentTimeMillis()
        when {
            st == null -> {}
            st.paused -> b.setShortCriticalText("Paused").setShowWhen(false)
            st.restLeftMs != null -> b.setWhen(now + st.restLeftMs).setShowWhen(true).setUsesChronometer(true).setChronometerCountDown(true)
                .setSubText("Rest")
            else -> b.setWhen(now - st.elapsedMs).setShowWhen(true).setUsesChronometer(true)
        }
        return b.build()
    }

    private fun tick(n: Int) {
        val vibrator: Vibrator? = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
            getSystemService(VibratorManager::class.java)?.defaultVibrator
        } else {
            @Suppress("DEPRECATION")
            getSystemService(Vibrator::class.java)
        }
        vibrator?.vibrate(VibrationEffect.createOneShot(if (n == 1) 120L else 60L, VibrationEffect.DEFAULT_AMPLITUDE))
    }

    companion object {
        private const val TAG = "WorkoutSyncService"
        private const val CHANNEL = "repulse_workout"
        private const val ID = 92
        private const val EXTRA_TITLE = "title"
        private const val ACTION_PAUSE = "app.repulse.PAUSE"
        private const val ACTION_RESUME = "app.repulse.RESUME"
        private const val ACTION_SKIP_REST = "app.repulse.SKIP_REST"
        private const val ACTION_END = "app.repulse.END"

        /** Runs the service while [title] (an open workout) is set, and stops it otherwise. */
        fun update(context: Context, title: String?) {
            val intent = Intent(context, WorkoutSyncService::class.java)
            if (title == null) {
                context.stopService(intent)
                return
            }
            // Android refuses a start from the background; the next time the app is opened it retries.
            runCatching { ContextCompat.startForegroundService(context, intent.putExtra(EXTRA_TITLE, title)) }
                .onFailure { Log.w(TAG, "Not started: ${it.javaClass.simpleName}") }
        }
    }
}
