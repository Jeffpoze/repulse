package app.repulse.wear

import android.os.Bundle
import kotlinx.coroutines.launch
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.ui.graphics.Color
import androidx.wear.compose.material.Colors
import androidx.wear.compose.material.MaterialTheme

class WearActivity : ComponentActivity() {
    private val container get() = (application as WearApplication).container

    // Sync with the phone while the app is on screen; a final exchange runs when it leaves.
    override fun onStart() {
        super.onStart()
        container.sync.setActive(true)
    }

    override fun onStop() {
        container.sync.setActive(false)
        if (container.active.value == null) container.scope.launch { container.heartRate.stop() }
        super.onStop()
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        val container = (application as WearApplication).container
        setContent {
            CompositionLocalProvider(LocalWear provides container) {
                MaterialTheme(
                    colors = Colors(
                        primary = Color(0xFF55E6B1),
                        primaryVariant = Color(0xFF2FBF8C),
                        onPrimary = Color(0xFF032A1C),
                        secondary = Color(0xFF9DB0BF),
                        onSecondary = Color(0xFF121416),
                        background = Color(0xFF000000),
                        onBackground = Color(0xFFF2F4F5),
                        surface = Color(0xFF202428),
                        onSurface = Color(0xFFF2F4F5),
                        onSurfaceVariant = Color(0xFFA3ABB2),
                        error = Color(0xFFFF777A),
                    ),
                ) { WearApp() }
            }
        }
    }
}
