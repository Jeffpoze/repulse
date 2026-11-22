package app.repulse.mobile.ui

import android.Manifest
import android.content.Intent
import android.os.SystemClock
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardOptions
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
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import app.repulse.core.activity.CardioTracking
import app.repulse.core.activity.OutdoorActivity
import app.repulse.core.activity.WalkPrompts
import app.repulse.core.activity.walkingCalories
import app.repulse.core.model.WorkoutSession
import app.repulse.core.model.formatDuration
import app.repulse.core.model.formatNumber

@Composable
internal fun WalkDetectionSettings() {
    val prompts = LocalContainer.current.cardio.walkPrompts
    val enabled by prompts.enabled.collectAsStateWithLifecycle()
    val status by prompts.status.collectAsStateWithLifecycle()
    val permissions = rememberLauncherForActivityResult(ActivityResultContracts.RequestMultiplePermissions()) { prompts.enable() }
    TextButton(onClick = { if (enabled) prompts.disable() else permissions.launch(WalkPrompts.permissions()) }) {
        Text(if (enabled) "Turn off walk reminders" else "Enable automatic walk reminders")
    }
    status?.let { Hint(it) }
}

@Composable
internal fun CardioDashboard(
    type: OutdoorActivity, session: WorkoutSession, elapsed: Long, paused: Boolean,
    onPause: () -> Unit, onFinish: () -> Unit,
) {
    val context = LocalContext.current
    val tracker = LocalContainer.current.cardio
    val reading by tracker.reading.collectAsStateWithLifecycle()
    val location by tracker.shareLocation.collectAsStateWithLifecycle()
    val weight by tracker.weight.collectAsStateWithLifecycle()
    var weightDraft by remember { mutableStateOf<String?>(null) }
    var precise by remember { mutableStateOf(CardioTracking.hasPreciseLocation(context)) }
    val permission = rememberLauncherForActivityResult(ActivityResultContracts.RequestMultiplePermissions()) {
        precise = CardioTracking.hasPreciseLocation(context)
        if (precise) tracker.ensureRunning()
    }
    var stepPermission by remember { mutableStateOf(CardioTracking.canCountSteps(context)) }
    val requestSteps = rememberLauncherForActivityResult(ActivityResultContracts.RequestPermission()) { granted ->
        stepPermission = granted
        if (granted) tracker.ensureRunning()
    }
    val gps = reading?.takeIf { it.sessionId == session.id }
    val meters = gps?.meters ?: tracker.meters(session.id)
    val seconds = elapsed
    val pace = if (meters >= 10 && seconds > 0) formatDuration((seconds * 1000 / meters).toLong()) else "—"
    val estimate = if (type == OutdoorActivity.WALK) walkingCalories(weight, seconds, meters) else null
    val colors = MaterialTheme.colorScheme

    Column(Modifier.fillMaxWidth(), verticalArrangement = Arrangement.spacedBy(26.dp)) {
        Eyebrow(if (paused) "Paused" else if (gps?.hasFix == true && precise) "GPS connected" else if (precise) "Acquiring GPS" else "Location off", accent = true)
        if (meters >= 1_000) BigMetric(formatNumber(meters / 1_000), "km", "Distance", size = 96)
        else BigMetric(if (meters > 0) meters.toInt().toString() else "0", "m", "Distance", size = 96)
        BigMetric(pace, "/km", "Average pace", size = 64)
        // Heart rate from the watch (when it's connected and REPULSE is open on it).
        val liveHr by LocalContainer.current.lastPhoneHeartRate.collectAsStateWithLifecycle()
        rememberTicker(1000)
        val bpm = app.repulse.core.model.HeartRate.current(liveHr?.takeIf { it.first == session.id.value }?.second, java.time.Instant.now())
        BigMetric(bpm?.toString() ?: "—", "bpm", if (bpm != null) "Heart rate" else "Heart rate · open REPULSE on the watch", valueColor = if (bpm != null) MaterialTheme.colorScheme.error else MaterialTheme.colorScheme.onSurface, size = 52)
        if (type != OutdoorActivity.WALK) {
            // Running ~9.8 MET (6 mph), cycling ~7.5 MET (moderate): estimates from body weight and time.
            val est = app.repulse.core.activity.strengthCalories(weight, seconds, if (type == OutdoorActivity.RUN) 9.8 else 7.5)
            Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(16.dp)) {
                BigMetric(est?.active?.toString() ?: "—", "cal", "Active calories", Modifier.weight(1f), size = 52)
                BigMetric(est?.total?.toString() ?: "—", "cal", "Total calories", Modifier.weight(1f), size = 52)
            }
            if (weight == null) TextButton(onClick = { weightDraft = "" }) { Text("Set weight for calorie estimates") }
        }
        if (type == OutdoorActivity.WALK) {
            Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(16.dp)) {
                BigMetric(estimate?.active?.toString() ?: "—", "cal", "Active calories", Modifier.weight(1f), size = 52)
                BigMetric(estimate?.total?.toString() ?: "—", "cal", "Total calories", Modifier.weight(1f), size = 52)
            }
            BigMetric((gps?.steps ?: tracker.steps(session.id))?.toString() ?: "—", null, "Steps", size = 52)
            if (!stepPermission) TextButton(onClick = { requestSteps.launch(Manifest.permission.ACTIVITY_RECOGNITION) }) {
                Text("Enable steps")
            }
            TextButton(onClick = { weightDraft = weight?.let(::formatNumber).orEmpty() }) {
                Text(if (weight == null) "Set weight for calorie estimates" else "Edit estimate weight")
            }
        }
        if (!precise) {
            OutlinedButton(onClick = { permission.launch(arrayOf(Manifest.permission.ACCESS_COARSE_LOCATION, Manifest.permission.ACCESS_FINE_LOCATION)) }) {
                Text("Enable precise location")
            }
        }
        val fix = location?.takeIf {
            it.sessionId == session.id && precise &&
                SystemClock.elapsedRealtimeNanos() - it.elapsedNanos in 0L..30_000_000_000L
        }
        if (fix != null) {
            TextButton(onClick = {
                val age = SystemClock.elapsedRealtimeNanos() - fix.elapsedNanos
                if (age in 0L..30_000_000_000L) {
                    val send = Intent(Intent.ACTION_SEND).setType("text/plain")
                        .putExtra(Intent.EXTRA_TEXT, "https://www.google.com/maps/search/?api=1&query=${fix.latitude}%2C${fix.longitude}")
                    context.startActivity(Intent.createChooser(send, "Share current location"))
                }
            }) { Text("Share current location") }
        }
        // Pause and End live in the floating timer pill.
    }

    weightDraft?.let { draft ->
        val kg = draft.replace(',', '.').toDoubleOrNull()
        AlertDialog(
            onDismissRequest = { weightDraft = null },
            title = { Text("Weight for walking estimates") },
            text = {
                OutlinedTextField(
                    value = draft, onValueChange = { weightDraft = it }, label = { Text("Weight in kg") },
                    singleLine = true, keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Decimal),
                )
            },
            confirmButton = {
                TextButton(enabled = kg != null && kg in 25.0..350.0, onClick = {
                    tracker.setWeight(kg)
                    weightDraft = null
                }) { Text("Save") }
            },
            dismissButton = {
                TextButton(onClick = { tracker.setWeight(null); weightDraft = null }) { Text("Clear") }
            },
        )
    }
}
