package app.repulse.mobile.ui

import android.content.Intent
import android.net.Uri
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.compose.material3.Button
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.platform.LocalContext
import androidx.health.connect.client.PermissionController
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import app.repulse.mobile.HealthConnectExport
import kotlinx.coroutines.launch
import java.time.Instant

/** Turn Health Connect on or off, grant access, and send past workouts. */
@Composable
internal fun HealthConnectScreen(nav: Navigator) {
    val c = LocalContainer.current
    val hc = c.healthConnect
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    val enabled by hc.enabled.collectAsStateWithLifecycle()
    val status by hc.status.collectAsStateWithLifecycle()
    var connected by remember { mutableStateOf(false) }
    var message by remember { mutableStateOf<String?>(null) }
    var busy by remember { mutableStateOf(false) }
    val available = remember { hc.available() }
    LaunchedEffect(Unit) { connected = hc.hasCore() }

    val ask = rememberLauncherForActivityResult(PermissionController.createRequestPermissionResultContract()) { granted ->
        scope.launch {
            connected = granted.containsAll(HealthConnectExport.CORE)
            if (connected) {
                hc.setEnabled(true)
                message = "Connected. Finished workouts will appear in Samsung Health and other apps that read Health Connect."
            } else {
                message = "Health Connect needs at least exercise and active calories access."
            }
        }
    }

    RepulseScaffold(title = "Health Connect", onBack = { nav.back() }) {
        Hint(
            "Send finished workouts to Health Connect: the session, active calories, heart rate from your watch, " +
                "distance and GPS route. Samsung Health reads Health Connect, so your REPULSE workouts show up there too " +
                "(in Samsung Health, turn on Health Connect sync in Settings).",
        )
        when {
            !available && hc.needsUpdate() -> {
                Hint("Health Connect needs an update.")
                Button(onClick = { context.startActivity(Intent(Intent.ACTION_VIEW, Uri.parse("market://details?id=com.google.android.apps.healthdata"))) }) { Text("Update Health Connect") }
            }
            !available -> Hint("Health Connect isn't available on this phone.")
            !connected || !enabled -> Button(onClick = { message = null; ask.launch(HealthConnectExport.ALL) }) { Text(if (connected) "Turn on" else "Connect Health Connect") }
            else -> {
                Hint("On. New workouts are sent when they finish, including ones synced from your watch.")
                status?.let { Hint(it) }
                OutlinedButton(enabled = !busy, onClick = {
                    busy = true
                    scope.launch {
                        val all = c.sessions.finishedSince(Instant.EPOCH)
                        val n = c.sendToHealthConnect(all)
                        message = "Sent $n of ${all.size} workouts."
                        busy = false
                    }
                }) { Text(if (busy) "Sending…" else "Send past workouts") }
                TextButton(onClick = { hc.setEnabled(false); message = "Turned off. Workouts already sent stay in Health Connect." }) { Text("Turn off") }
            }
        }
        message?.let { Hint(it) }
    }
}
