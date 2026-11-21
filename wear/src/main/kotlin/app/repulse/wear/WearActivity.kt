package app.repulse.wear

import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.ui.graphics.Color
import androidx.wear.compose.material.Colors
import androidx.wear.compose.material.MaterialTheme

class WearActivity : ComponentActivity() {
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        val container = (application as WearApplication).container
        setContent {
            CompositionLocalProvider(LocalWear provides container) {
                MaterialTheme(
                    colors = Colors(
                        primary = Color(0xFFB8F43A),
                        primaryVariant = Color(0xFF8EE33A),
                        onPrimary = Color(0xFF0B2000),
                        secondary = Color(0xFF9FD86A),
                        onSecondary = Color(0xFF0B2000),
                        surface = Color(0xFF16301F),
                        onSurface = Color(0xFFE4EDDC),
                    ),
                ) { WearApp() }
            }
        }
    }
}
