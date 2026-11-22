package app.repulse.mobile

import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.material3.Button
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import app.repulse.mobile.ui.RepulseTheme

/** What REPULSE does with Health Connect, shown from the Health Connect permission screens. */
class HealthPrivacyActivity : ComponentActivity() {
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        setContent {
            RepulseTheme {
                Surface(Modifier.fillMaxSize(), color = MaterialTheme.colorScheme.background) {
                    Column(Modifier.statusBarsPadding().padding(24.dp), verticalArrangement = Arrangement.spacedBy(14.dp)) {
                        Text("REPULSE and Health Connect", style = MaterialTheme.typography.headlineSmall)
                        Text(
                            "When you turn it on, REPULSE writes each finished workout to Health Connect: the exercise session, " +
                                "active calories, heart rate from your watch, distance and, for outdoor workouts, the GPS route. " +
                                "Samsung Health, Google Fit and other apps you allow can then show it.",
                        )
                        Text("REPULSE only writes. It doesn't read anything from Health Connect, and the data stays on your devices and in the apps you choose.")
                        Text("You can turn it off in REPULSE, or remove REPULSE's access in Health Connect's settings at any time.")
                        Button(onClick = { finish() }) { Text("Close") }
                    }
                }
            }
        }
    }
}
