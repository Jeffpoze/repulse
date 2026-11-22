package app.repulse.mobile.ui

import android.Manifest
import android.text.format.DateFormat
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material3.Button
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import app.repulse.core.model.formatNumber
import java.time.Instant
import java.util.Date
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.launch

@Composable
internal fun JournalScreen(nav: Navigator) {
    val c = LocalContainer.current
    val journal = c.journal
    val status by journal.status.collectAsStateWithLifecycle()
    val effectiveWeight by c.cardio.weight.collectAsStateWithLifecycle()
    val settings by c.userSettings.collectAsStateWithLifecycle()
    val weightUnit = settings.weightUnit
    val context = LocalContext.current

    fun displayWeight(kg: Double): String = "${formatNumber(kg / weightUnit.toKg)} ${weightUnit.symbol}"

    val scope = rememberCoroutineScope()
    var code by remember { mutableStateOf("") }
    var message by remember { mutableStateOf<String?>(null) }
    var busy by remember { mutableStateOf(false) }
    var confirmDisconnect by remember { mutableStateOf(false) }

    var scanning by remember { mutableStateOf(false) }
    val cameraPermission = rememberLauncherForActivityResult(ActivityResultContracts.RequestPermission()) { granted ->
        scanning = granted
        if (!granted) message = "Camera permission was denied. Paste the code instead."
    }

    fun pair(input: String) {
        if (busy) return
        busy = true
        code = ""
        message = null
        scope.launch {
            try {
                journal.connect(input)
            } catch (error: CancellationException) {
                throw error
            } catch (_: Exception) {
                message = "Could not connect. Check the pairing code and try again."
            } finally { busy = false }
        }
    }

    RepulseScaffold(title = "Connect NutriJournal", onBack = { nav.back() }) {
        if (status.connected) {
            Panel {
                Eyebrow("Connected", accent = true)
                val lastSync = status.last?.let { timestamp ->
                    runCatching { Date.from(Instant.parse(timestamp)) }.getOrNull()
                }
                if (lastSync == null) {
                    Hint("Waiting for first sync")
                } else {
                    val date = DateFormat.getDateFormat(context).format(lastSync)
                    val time = DateFormat.getTimeFormat(context).format(lastSync)
                    Hint("Last synced $date, $time")
                }
                status.error?.let { Hint(it) }
                val imported = status.weightKg
                if (imported != null) {
                    Hint("NutriJournal weight: ${displayWeight(imported)} · ${status.measuredAt?.take(10).orEmpty()}")
                }
                effectiveWeight?.let { Hint("Weight used for estimates: ${displayWeight(it)}") }
                if (c.cardio.hasManualWeight()) {
                    Hint("Manual override is on.")
                    OutlinedButton(onClick = { c.cardio.setWeight(null) }) { Text("Use NutriJournal weight when available") }
                }
                Button(onClick = { journal.enqueue(); message = "Sync queued." }) { Text("Sync now") }
                OutlinedButton(onClick = { confirmDisconnect = true }) { Text("Disconnect") }
            }
        } else {
            Panel {
                Hint("In NutriJournal, open Settings → Sync → Pairing code. This code grants access to your shared vault. REPULSE keeps only the body weight it needs and sends your finished workout summaries.")
                if (scanning) {
                    JournalQrCamera(onCode = {
                        scanning = false
                        pair(it)
                    }, onUnavailable = {
                        scanning = false
                        message = "Scanner unavailable. Paste the code instead."
                    })
                    OutlinedButton(onClick = { scanning = false }) { Text("Close scanner") }
                } else {
                    Button(enabled = !busy, onClick = {
                        message = null
                        cameraPermission.launch(Manifest.permission.CAMERA)
                    }) { Text("Scan pairing QR") }
                }
                OutlinedTextField(
                    value = code, onValueChange = { code = it }, label = { Text("Pairing code") },
                    visualTransformation = PasswordVisualTransformation(), singleLine = true,
                    keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Password),
                    modifier = Modifier.fillMaxWidth(),
                )
                OutlinedButton(enabled = code.isNotBlank() && !busy, onClick = { pair(code) }) { Text("Connect") }
            }
        }
        message?.let { Hint(it) }
    }
    if (confirmDisconnect) {
        ConfirmDialog("Disconnect NutriJournal?", "Sync stops on this phone. Your workouts and the journal's encrypted vault stay available.",
            "Disconnect", onConfirm = {
                confirmDisconnect = false
                scope.launch {
                    try { journal.disconnect(); message = null }
                    catch (error: CancellationException) { throw error }
                    catch (_: Exception) { message = "Could not disconnect. Try again." }
                }
            }, onDismiss = { confirmDisconnect = false })
    }
}
