package app.repulse.mobile

import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.compose.runtime.CompositionLocalProvider
import app.repulse.mobile.ui.LocalContainer
import app.repulse.mobile.ui.RepulseNav
import app.repulse.mobile.ui.RepulseTheme

class MainActivity : ComponentActivity() {
    override fun onStart() {
        super.onStart()
        (application as RepulseApplication).container.journal.enqueue()
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        enableEdgeToEdge()
        val container = (application as RepulseApplication).container
        setContent {
            CompositionLocalProvider(LocalContainer provides container) {
                RepulseTheme { RepulseNav() }
            }
        }
    }
}
