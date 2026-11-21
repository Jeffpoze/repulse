package app.repulse.core.activity

import android.Manifest
import android.annotation.SuppressLint
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.os.Build
import androidx.core.app.NotificationCompat
import androidx.core.content.ContextCompat
import app.repulse.core.model.WorkoutSession
import com.google.android.gms.location.ActivityRecognition
import com.google.android.gms.location.ActivityTransition
import com.google.android.gms.location.ActivityTransitionRequest
import com.google.android.gms.location.ActivityTransitionResult
import com.google.android.gms.location.DetectedActivity
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow

class WalkPrompts(private val context: Context, private val active: StateFlow<WorkoutSession?>) {
    private val prefs = context.getSharedPreferences("walk_prompts", Context.MODE_PRIVATE)
    private val _enabled = MutableStateFlow(prefs.getBoolean("enabled", false))
    val enabled = _enabled.asStateFlow()
    private val _status = MutableStateFlow<String?>(null)
    val status = _status.asStateFlow()

    @SuppressLint("MissingPermission")
    fun enable() {
        if (!permissions().all { ContextCompat.checkSelfPermission(context, it) == PackageManager.PERMISSION_GRANTED }) {
            _status.value = "Allow physical activity and notifications to get walk reminders."
            return
        }
        val transition = ActivityTransition.Builder().setActivityType(DetectedActivity.WALKING)
            .setActivityTransition(ActivityTransition.ACTIVITY_TRANSITION_ENTER).build()
        ActivityRecognition.getClient(context).requestActivityTransitionUpdates(
            ActivityTransitionRequest(listOf(transition)), target(),
        ).addOnSuccessListener {
            prefs.edit().putBoolean("enabled", true).apply()
            _enabled.value = true
            _status.value = null
        }.addOnFailureListener {
            _status.value = "Walk detection isn’t available on this device right now."
        }
    }

    @SuppressLint("MissingPermission")
    fun disable() {
        prefs.edit().putBoolean("enabled", false).apply()
        _enabled.value = false
        _status.value = null
        if (ContextCompat.checkSelfPermission(context, Manifest.permission.ACTIVITY_RECOGNITION) == PackageManager.PERMISSION_GRANTED) {
            ActivityRecognition.getClient(context).removeActivityTransitionUpdates(target())
        }
    }

    private fun target() = PendingIntent.getBroadcast(
        context, 92, Intent(context, WalkReceiver::class.java), PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_MUTABLE,
    )

    internal fun suggest() {
        if (!_enabled.value || active.value != null) return
        val now = System.currentTimeMillis()
        if (now - prefs.getLong("last_prompt", 0) in 0..900_000L) return
        val manager = context.getSystemService(NotificationManager::class.java)
        if (!manager.areNotificationsEnabled()) return
        manager.createNotificationChannel(NotificationChannel("repulse_walk", "Walk reminders", NotificationManager.IMPORTANCE_DEFAULT))
        manager.notify(92, NotificationCompat.Builder(context, "repulse_walk")
            .setSmallIcon(android.R.drawable.ic_menu_directions)
            .setContentTitle("Out for a walk?")
            .setContentText("Open REPULSE to start an outdoor walk.")
            .setContentIntent(launchRepulse(context, 92))
            .setAutoCancel(true).build())
        prefs.edit().putLong("last_prompt", now).apply()
    }

    companion object {
        fun permissions(): Array<String> = if (Build.VERSION.SDK_INT >= 33) {
            arrayOf(Manifest.permission.ACTIVITY_RECOGNITION, Manifest.permission.POST_NOTIFICATIONS)
        } else arrayOf(Manifest.permission.ACTIVITY_RECOGNITION)
    }
}

class WalkReceiver : BroadcastReceiver() {
    override fun onReceive(context: Context, intent: Intent) {
        val events = ActivityTransitionResult.extractResult(intent)?.transitionEvents.orEmpty()
        if (events.any { it.activityType == DetectedActivity.WALKING &&
                it.transitionType == ActivityTransition.ACTIVITY_TRANSITION_ENTER }) {
            (context.applicationContext as? CardioHost)?.cardioTracking?.walkPrompts?.suggest()
        }
    }
}
