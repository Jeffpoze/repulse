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

    Column(
        Modifier.fillMaxWidth().background(
            Brush.verticalGradient(listOf(colors.primaryContainer, colors.surfaceContainer)),
            RoundedCornerShape(24.dp),
        ).padding(18.dp),
        verticalArrangement = Arrangement.spacedBy(9.dp),
    ) {
        Eyebrow(if (paused) "Paused" else if (gps?.hasFix == true && precise) "GPS connected" else if (precise) "Acquiring GPS" else "Location off", accent = true)
        Text(if (meters >= 1_000) "${formatNumber(meters / 1_000)} km" else if (meters > 0) "${meters.toInt()} m" else "—", style = MaterialTheme.typography.displayLarge)
        Hint("Distance")
        Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            StatTile(formatDuration(elapsed), null, "Active time", Modifier.weight(1f))
            StatTile(pace, "/km", "Average pace", Modifier.weight(1f))
        }
        if (type == OutdoorActivity.WALK) {
            Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                StatTile((gps?.steps ?: tracker.steps(session.id))?.toString() ?: "—", null, "Steps", Modifier.weight(1f))
                if (!stepPermission) TextButton(onClick = { requestSteps.launch(Manifest.permission.ACTIVITY_RECOGNITION) }) {
                    Text("Enable steps")
                }
            }
            Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                StatTile(estimate?.active?.toString() ?: "—", "kcal", "Active estimate", Modifier.weight(1f))
                StatTile(estimate?.total?.toString() ?: "—", "kcal", "Total estimate", Modifier.weight(1f))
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
        Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            OutlinedButton(onClick = onPause, modifier = Modifier.weight(1f).heightIn(min = 48.dp)) {
                Text(if (paused) "Resume" else "Pause")
            }
            Button(onClick = onFinish, modifier = Modifier.weight(1f).heightIn(min = 48.dp)) { Text("Finish") }
        }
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
