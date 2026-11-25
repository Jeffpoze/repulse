package app.repulse.mobile.ui

import android.graphics.Bitmap
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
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
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.platform.LocalClipboardManager
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.google.mlkit.vision.barcode.common.Barcode
import com.google.mlkit.vision.codescanner.GmsBarcodeScannerOptions
import com.google.mlkit.vision.codescanner.GmsBarcodeScanning
import com.google.zxing.BarcodeFormat
import com.google.zxing.EncodeHintType
import com.google.zxing.qrcode.QRCodeWriter
import kotlinx.coroutines.launch

/** Pair phones (Android or iPhone) by QR code and keep their workouts and routes in sync. */
@Composable
internal fun PhoneSyncScreen(nav: Navigator) {
    val c = LocalContainer.current
    val sync = c.phoneSync
    val state by sync.state.collectAsStateWithLifecycle()
    val scope = rememberCoroutineScope()
    val context = LocalContext.current
    val clipboard = LocalClipboardManager.current
    var pasted by remember { mutableStateOf("") }
    var error by remember { mutableStateOf<String?>(null) }
    var unpairing by remember { mutableStateOf(false) }

    fun join(code: String) { error = sync.join(code) }

    RepulseScaffold(title = "Phone sync", onBack = { nav.back() }) {
        Hint("Keep REPULSE the same on your Android phone and iPhone: workouts with sets, heart rate and GPS, your exercises and saved routes. Everything is encrypted on the phone with a key only your phones have; the sync server can't read it.")
        if (!state.paired) {
            Panel {
                Eyebrow("First phone", accent = true)
                Text("Start here, then scan the code with your other phone.")
                Button(onClick = { sync.start() }, modifier = Modifier.fillMaxWidth()) { Text("Start sync on this phone") }
            }
            Panel {
                Eyebrow("Joining phone", accent = true)
                Text("Already started on your other phone? Scan the code it shows.")
                Button(onClick = {
                    val options = GmsBarcodeScannerOptions.Builder().setBarcodeFormats(Barcode.FORMAT_QR_CODE).build()
                    GmsBarcodeScanning.getClient(context, options).startScan()
                        .addOnSuccessListener { b -> b.rawValue?.let { join(it) } }
                        .addOnFailureListener { error = "Couldn't open the scanner. Paste the code instead." }
                }, modifier = Modifier.fillMaxWidth()) { Text("Scan code") }
                OutlinedTextField(value = pasted, onValueChange = { pasted = it }, label = { Text("Or paste the code") }, singleLine = true, modifier = Modifier.fillMaxWidth())
                OutlinedButton(onClick = { join(pasted) }, enabled = pasted.isNotBlank()) { Text("Join") }
            }
        } else {
            Panel {
                Eyebrow("Pair another phone", accent = true)
                Text("On your other phone, open REPULSE → Phone sync → Scan code.")
                state.code?.let { code ->
                    val qr = remember(code) { qrBitmap(code, 720) }
                    Box(Modifier.fillMaxWidth(), contentAlignment = Alignment.Center) {
                        Image(qr.asImageBitmap(), contentDescription = "Pairing QR code", modifier = Modifier.size(240.dp).clip(RoundedCornerShape(12.dp)).background(Color.White).padding(10.dp))
                    }
                    OutlinedButton(onClick = { clipboard.setText(AnnotatedString(code)) }) { Text("Copy code") }
                    Hint("Anyone with this code can read your REPULSE data. Only show it to your own phones.")
                }
            }
            Panel {
                Eyebrow("Status", accent = true)
                Text(
                    when {
                        state.syncing -> "Syncing…"
                        state.lastSyncMs == null -> "Not synced yet"
                        else -> syncedAgo(state.lastSyncMs!!) + if (state.otherPhones == 0) " · waiting for your other phone" else " · ${state.otherPhones} other phone" + if (state.otherPhones > 1) "s" else ""
                    },
                )
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    Button(onClick = { scope.launch { sync.syncNow() } }, enabled = !state.syncing) { Text("Sync now") }
                    OutlinedButton(onClick = { unpairing = true }) { Text("Stop syncing") }
                }
            }
        }
        (error ?: state.message)?.let { Text(it, color = MaterialTheme.colorScheme.error.takeIf { error != null } ?: MaterialTheme.colorScheme.onSurfaceVariant) }
        Spacer(Modifier.height(BOTTOM_BAR_SPACE))
    }
    if (unpairing) AlertDialog(
        onDismissRequest = { unpairing = false },
        title = { Text("Stop syncing this phone?") },
        text = { Text("Your workouts stay on this phone. Its copy is removed from the sync server, and your other phones keep theirs.") },
        confirmButton = { TextButton(onClick = { unpairing = false; scope.launch { sync.unpair() } }) { Text("Stop syncing") } },
        dismissButton = { TextButton(onClick = { unpairing = false }) { Text("Cancel") } },
    )
}

private fun syncedAgo(ms: Long): String {
    val mins = (System.currentTimeMillis() - ms) / 60_000
    return when {
        mins < 1 -> "Synced just now"
        mins < 60 -> "Synced $mins min ago"
        mins < 48 * 60 -> "Synced ${mins / 60} h ago"
        else -> "Synced ${mins / (60 * 24)} days ago"
    }
}

private fun qrBitmap(text: String, size: Int): Bitmap {
    val matrix = QRCodeWriter().encode(text, BarcodeFormat.QR_CODE, size, size, mapOf(EncodeHintType.MARGIN to 1))
    val pixels = IntArray(size * size) { i -> if (matrix[i % size, i / size]) android.graphics.Color.BLACK else android.graphics.Color.WHITE }
    return Bitmap.createBitmap(pixels, size, size, Bitmap.Config.ARGB_8888)
}
