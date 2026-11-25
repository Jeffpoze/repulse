package app.repulse.mobile

import android.Manifest
import android.content.pm.PackageManager
import android.os.Build
import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.runtime.CompositionLocalProvider
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.lifecycleScope
import androidx.lifecycle.repeatOnLifecycle
import app.repulse.mobile.ui.LocalContainer
import app.repulse.mobile.ui.RepulseNav
import app.repulse.mobile.ui.RepulseTheme
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.launch

class MainActivity : ComponentActivity() {
    private val askNotifications = registerForActivityResult(ActivityResultContracts.RequestPermission()) { granted ->
        // The service's notification was posted before this was allowed; post it again so it shows.
        if (granted) {
            val container = (application as RepulseApplication).container
            WorkoutSyncService.update(this, container.active.value?.takeIf { it.isOpen }?.title)
        }
    }

    override fun onStart() {
        super.onStart()
        (application as RepulseApplication).container.journal.enqueue()
        (application as RepulseApplication).container.phoneSync.syncSoon(1_500)
        // Retry the workout service here: Android doesn't allow starting it from the background.
        val container = (application as RepulseApplication).container
        WorkoutSyncService.update(this, container.active.value?.takeIf { it.isOpen }?.title)
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        enableEdgeToEdge()
        val container = (application as RepulseApplication).container
        // The first time a workout starts, ask to post notifications so its ongoing notification shows.
        lifecycleScope.launch {
            repeatOnLifecycle(Lifecycle.State.STARTED) {
                container.active.map { it?.isOpen == true }.distinctUntilChanged().collect { open -> if (open) askNotificationsOnce() }
            }
        }
        setContent {
            CompositionLocalProvider(LocalContainer provides container) {
                RepulseTheme { RepulseNav() }
            }
        }
    }

    private fun askNotificationsOnce() {
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.TIRAMISU) return
        if (checkSelfPermission(Manifest.permission.POST_NOTIFICATIONS) == PackageManager.PERMISSION_GRANTED) return
        val prefs = getSharedPreferences("repulse_ui", MODE_PRIVATE)
        if (prefs.getBoolean("asked_notifications", false)) return
        prefs.edit().putBoolean("asked_notifications", true).apply()
        askNotifications.launch(Manifest.permission.POST_NOTIFICATIONS)
    }
}
