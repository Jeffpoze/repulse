package app.repulse.mobile.ui

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.material3.Button
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.semantics.LiveRegionMode
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.liveRegion
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import app.repulse.core.lansync.SyncStatus
import kotlinx.coroutines.launch

fun syncAgo(ms: Long?): String {
    if (ms == null) return "not synced yet"
    val mins = (System.currentTimeMillis() - ms) / 60_000
    return when {
        mins < 1 -> "synced just now"
        mins < 60 -> "synced $mins min ago"
        mins < 48 * 60 -> "synced ${mins / 60} h ago"
        else -> "synced ${mins / (60 * 24)} days ago"
    }
}

/** Pairing and status for home Wi-Fi sync with the watch. */
@Composable
fun WatchSyncPanel() {
    val c = LocalContainer.current
    val scope = rememberCoroutineScope()
    val status by c.sync.status.collectAsStateWithLifecycle()
    var confirmUnpair by remember { mutableStateOf(false) }
    rememberTicker(30_000)

    Panel {
        Eyebrow("Watch sync · home Wi-Fi", accent = status is SyncStatus.Paired)
        when (val s = status) {
            SyncStatus.NotPaired -> {
                Text("Not paired", style = MaterialTheme.typography.titleMedium)
                Hint("Pair once with your watch while both are on the same Wi-Fi. Finished watch workouts (with heart rate) come to this phone; your routines, exercises and rods go to the watch. Nothing leaves your network.")
                Button(onClick = { c.sync.beginPairing() }, modifier = Modifier.fillMaxWidth().heightIn(min = 52.dp)) { Text("Pair a watch") }
            }
            SyncStatus.PairingWaiting -> {
                Text("Waiting for the watch…", style = MaterialTheme.typography.titleMedium)
                Hint("On the watch: open REPULSE → Phone sync → Pair with phone. Both need the same Wi-Fi.")
                OutlinedButton(onClick = { c.sync.cancelPairing() }) { Text("Cancel") }
            }
            is SyncStatus.PairingCode -> {
                Text("Pair with ${s.peerName}?", style = MaterialTheme.typography.titleMedium)
                Hint("Check the watch shows the same number, then confirm on both.")
                Text(
                    s.code.chunked(3).joinToString(" "),
                    style = NumberStyle.copy(fontSize = 44.sp, letterSpacing = 6.sp),
                    color = MaterialTheme.colorScheme.primary,
                    modifier = Modifier.semantics {
                        contentDescription = "Pairing code ${s.code.toList().joinToString(" ")}"
                        liveRegion = LiveRegionMode.Polite
                    },
                )
                if (s.confirmedHere) {
                    Hint("Confirmed here. Now confirm on the watch.")
                } else {
                    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        Button(onClick = { c.sync.confirmPairing() }, modifier = Modifier.weight(1f).heightIn(min = 52.dp)) { Text("Numbers match") }
                        OutlinedButton(onClick = { c.sync.cancelPairing() }, modifier = Modifier.heightIn(min = 52.dp)) { Text("Cancel") }
                    }
                }
            }
            is SyncStatus.Paired -> {
                Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    if (s.connected) LiveDot()
                    Text(s.peerName, style = MaterialTheme.typography.titleMedium)
                }
                Text(
                    (if (s.connected) "Connected · " else "Not connected · ") + syncAgo(s.lastSyncMs),
                    style = MaterialTheme.typography.bodyMedium,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
                s.message?.let { Hint(it) }
                if (!s.connected) Hint("The watch syncs while REPULSE is open on it and both are on this Wi-Fi.")
                if (confirmUnpair) {
                    Text("Unpair? Data already synced stays on both devices.")
                    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        Button(onClick = { scope.launch { c.sync.unpair() }; confirmUnpair = false }) { Text("Unpair") }
                        TextButton(onClick = { confirmUnpair = false }) { Text("Keep") }
                    }
                } else {
                    TextButton(onClick = { confirmUnpair = true }) { Text("Unpair watch") }
                }
            }
            is SyncStatus.Failed -> {
                Text(s.message, style = MaterialTheme.typography.bodyMedium)
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    Button(onClick = { c.sync.beginPairing() }) { Text("Try again") }
                    TextButton(onClick = { c.sync.cancelPairing() }) { Text("Close") }
                }
            }
        }
    }
}
