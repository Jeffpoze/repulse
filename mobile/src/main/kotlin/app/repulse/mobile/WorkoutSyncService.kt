package app.repulse.mobile

import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.app.Service
import android.content.Context
import android.content.Intent
import android.content.pm.ServiceInfo
import android.os.IBinder
import android.util.Log
import androidx.core.app.NotificationCompat
import androidx.core.app.ServiceCompat
import androidx.core.content.ContextCompat

/**
 * Keeps REPULSE in the foreground while a workout is open on the phone. Without it Android cuts
 * the app's network a few seconds after the screen turns off, and the watch can't reach the
 * phone for live heart rate, calories or controls until the phone is woken. Runs only during a
 * workout and shows an ongoing notification for that time.
 */
class WorkoutSyncService : Service() {
    override fun onBind(intent: Intent?): IBinder? = null

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        val manager = getSystemService(NotificationManager::class.java)
        manager.createNotificationChannel(NotificationChannel(CHANNEL, "Workout in progress", NotificationManager.IMPORTANCE_LOW))
        val open = packageManager.getLaunchIntentForPackage(packageName)?.let {
            PendingIntent.getActivity(this, 0, it, PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT)
        }
        val notification = NotificationCompat.Builder(this, CHANNEL)
            .setSmallIcon(R.drawable.ic_launcher_foreground)
            .setContentTitle(intent?.getStringExtra(EXTRA_TITLE) ?: "Workout in progress")
            .setContentText("Staying in sync with your watch while the screen is off")
            .setCategory(NotificationCompat.CATEGORY_WORKOUT)
            .setOngoing(true)
            .setSilent(true)
            .setContentIntent(open)
            .build()
        try {
            ServiceCompat.startForeground(this, ID, notification, ServiceInfo.FOREGROUND_SERVICE_TYPE_CONNECTED_DEVICE)
        } catch (e: Exception) {
            Log.w(TAG, "Could not stay in the foreground: ${e.javaClass.simpleName}")
            stopSelf()
        }
        return START_NOT_STICKY
    }

    companion object {
        private const val TAG = "WorkoutSyncService"
        private const val CHANNEL = "repulse_workout"
        private const val ID = 92
        private const val EXTRA_TITLE = "title"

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
