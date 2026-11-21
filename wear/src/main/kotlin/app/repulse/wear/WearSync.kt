package app.repulse.wear

import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.ui.Modifier
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.style.TextAlign
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.wear.compose.foundation.lazy.ScalingLazyListScope
import androidx.wear.compose.material.Chip
import androidx.wear.compose.material.ChipDefaults
import androidx.wear.compose.material.ListHeader
import androidx.wear.compose.material.MaterialTheme
import androidx.wear.compose.material.Text
import app.repulse.core.lansync.SyncStatus
import kotlinx.coroutines.launch

internal fun syncAgo(ms: Long?): String {
    if (ms == null) return "not synced yet"
    val mins = (System.currentTimeMillis() - ms) / 60_000
    return when {
        mins < 1 -> "synced just now"
        mins < 60 -> "synced $mins min ago"
        mins < 48 * 60 -> "synced ${mins / 60} h ago"
        else -> "synced ${mins / (60 * 24)} d ago"
    }
}

/** Home-screen chip showing sync state; opens the sync screen. */
internal fun ScalingLazyListScope.syncChip(status: SyncStatus, onClick: () -> Unit) {
    item {
        val (label, secondary) = when (status) {
            SyncStatus.NotPaired -> "Phone sync" to "Pair with your phone"
            SyncStatus.PairingWaiting, is SyncStatus.PairingCode -> "Phone sync" to "Pairing…"
            is SyncStatus.Paired -> status.peerName to ((if (status.connected) "Connected · " else "") + syncAgo(status.lastSyncMs))
            is SyncStatus.Failed -> "Phone sync" to "Tap to retry"
        }
        Chip(
            onClick = onClick, modifier = Modifier.fillMaxWidth(), colors = ChipDefaults.secondaryChipColors(),
            label = { Text(label, maxLines = 1) }, secondaryLabel = { Text(secondary, maxLines = 2) },
        )
    }
}

@Composable
internal fun SyncScreen() {
    val c = LocalWear.current
    val scope = rememberCoroutineScope()
    val status by c.sync.status.collectAsStateWithLifecycle()
    Screen {
        item { ListHeader { Text("Phone sync") } }
        when (val s = status) {
            SyncStatus.NotPaired -> {
                item { Text("On the phone: Home → Watch sync → Pair a watch. Same Wi-Fi.", textAlign = TextAlign.Center, style = MaterialTheme.typography.caption2) }
                item { Chip(onClick = { c.sync.beginPairing() }, modifier = Modifier.fillMaxWidth(), label = { Text("Pair with phone") }) }
            }
            SyncStatus.PairingWaiting -> {
                item { Text("Looking for the phone…", textAlign = TextAlign.Center) }
                item { Chip(onClick = { c.sync.cancelPairing() }, modifier = Modifier.fillMaxWidth(), colors = ChipDefaults.secondaryChipColors(), label = { Text("Cancel") }) }
            }
            is SyncStatus.PairingCode -> {
                item { Text("Same number on ${s.peerName}?", textAlign = TextAlign.Center, style = MaterialTheme.typography.caption2) }
                item {
                    Text(
                        s.code.chunked(3).joinToString(" "),
                        style = MaterialTheme.typography.display2,
                        color = MaterialTheme.colors.primary,
                        modifier = Modifier.semantics { contentDescription = "Pairing code ${s.code.toList().joinToString(" ")}" },
                    )
                }
                if (s.confirmedHere) {
                    item { Text("Now confirm on the phone", textAlign = TextAlign.Center) }
                } else {
                    item { Chip(onClick = { c.sync.confirmPairing() }, modifier = Modifier.fillMaxWidth(), label = { Text("Numbers match") }) }
                    item { Chip(onClick = { c.sync.cancelPairing() }, modifier = Modifier.fillMaxWidth(), colors = ChipDefaults.secondaryChipColors(), label = { Text("Cancel") }) }
                }
            }
            is SyncStatus.Paired -> {
                item { Text(s.peerName, style = MaterialTheme.typography.title3, textAlign = TextAlign.Center) }
                item { Text((if (s.connected) "Connected · " else "Not connected · ") + syncAgo(s.lastSyncMs), textAlign = TextAlign.Center, style = MaterialTheme.typography.caption2) }
                s.message?.let { m -> item { Text(m, textAlign = TextAlign.Center, style = MaterialTheme.typography.caption3) } }
                item { Chip(onClick = { c.sync.setActive(true); c.sync.syncSoon() }, modifier = Modifier.fillMaxWidth(), label = { Text("Sync now") }) }
                item { Chip(onClick = { scope.launch { c.sync.unpair() } }, modifier = Modifier.fillMaxWidth(), colors = ChipDefaults.secondaryChipColors(), label = { Text("Unpair") }) }
            }
            is SyncStatus.Failed -> {
                item { Text(s.message, textAlign = TextAlign.Center, style = MaterialTheme.typography.caption2) }
                item { Chip(onClick = { c.sync.beginPairing() }, modifier = Modifier.fillMaxWidth(), label = { Text("Try again") }) }
            }
        }
        item { Text("Syncs over your Wi-Fi only, encrypted.", textAlign = TextAlign.Center, style = MaterialTheme.typography.caption3) }
    }
}
