@file:OptIn(ExperimentalMaterial3Api::class)

package app.repulse.mobile.ui

import android.content.Context
import android.os.Build
import android.os.SystemClock
import android.os.VibrationEffect
import android.os.Vibrator
import android.os.VibratorManager
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Scaffold
import androidx.compose.material3.SnackbarHost
import androidx.compose.material3.SnackbarHostState
import androidx.compose.material3.Text
import androidx.compose.material3.TopAppBar
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.runtime.staticCompositionLocalOf
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.unit.dp
import app.repulse.core.model.Exercise
import app.repulse.core.model.ExerciseKind
import app.repulse.core.model.Measurement
import app.repulse.core.model.formatDuration
import app.repulse.core.workout.Outcome
import app.repulse.core.workout.message
import app.repulse.mobile.AppContainer
import kotlinx.coroutines.delay
import java.time.Instant
import java.time.ZoneOffset
import java.time.format.DateTimeFormatter

val LocalContainer = staticCompositionLocalOf<AppContainer> { error("No AppContainer") }

@Composable
fun RepulseScaffold(
    title: String,
    onBack: (() -> Unit)?,
    snackbar: SnackbarHostState? = null,
    content: @Composable () -> Unit,
) {
    Scaffold(
        topBar = {
            TopAppBar(
                title = { Text(title) },
                navigationIcon = {
                    if (onBack != null) {
                        IconButton(onClick = onBack) { Icon(Icons.AutoMirrored.Filled.ArrowBack, contentDescription = "Back") }
                    }
                },
            )
        },
        snackbarHost = { snackbar?.let { SnackbarHost(it) } },
    ) { padding ->
        Column(
            Modifier
                .fillMaxSize()
                .padding(padding)
                .imePadding()
                .verticalScroll(rememberScrollState()),
            horizontalAlignment = Alignment.CenterHorizontally,
        ) {
            Column(
                Modifier
                    .widthIn(max = 840.dp)
                    .fillMaxWidth()
                    .padding(PaddingValues(horizontal = 16.dp, vertical = 12.dp)),
                verticalArrangement = Arrangement.spacedBy(12.dp),
            ) {
                content()
                // Room for the floating tab bar.
                androidx.compose.foundation.layout.Spacer(Modifier.height(BOTTOM_BAR_SPACE))
            }
        }
    }
}

@Composable
fun SectionTitle(text: String, modifier: Modifier = Modifier) {
    Text(text, style = MaterialTheme.typography.titleMedium, modifier = modifier.semantics { heading() })
}

@Composable
fun Hint(text: String) {
    Text(text, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
}

/** Recomposes periodically so time displays stay current. Returns a changing token. */
@Composable
fun rememberTicker(periodMs: Long = 250): Long {
    var tick by remember { mutableLongStateOf(SystemClock.elapsedRealtime()) }
    LaunchedEffect(periodMs) {
        while (true) {
            delay(periodMs)
            tick = SystemClock.elapsedRealtime()
        }
    }
    return tick
}

/** Integer field with − / + buttons; each button is at least 48 dp. */
@Composable
fun NumberStepper(label: String, value: String, onValueChange: (String) -> Unit, step: Int = 1, min: Int = 0, modifier: Modifier = Modifier) {
    Row(modifier, verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
        OutlinedButton(
            onClick = { onValueChange(((value.toIntOrNull() ?: 0) - step).coerceAtLeast(min).toString()) },
            modifier = Modifier.semantics { contentDescription = "Decrease $label" },
        ) { Text("−") }
        OutlinedTextField(
            value = value,
            onValueChange = { v -> onValueChange(v.filter { it.isDigit() }.take(5)) },
            label = { Text(label) },
            singleLine = true,
            keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number),
            modifier = Modifier.weight(1f),
        )
        OutlinedButton(
            onClick = { onValueChange(((value.toIntOrNull() ?: 0) + step).toString()) },
            modifier = Modifier.semantics { contentDescription = "Increase $label" },
        ) { Text("+") }
    }
}

fun describe(m: Measurement): String = listOfNotNull(
    m.reps?.let { "$it reps" },
    m.weight?.format(),
    m.rods?.summary(),
    m.durationSec?.let { formatDuration(it.toLong()) },
    m.distance?.format(),
).joinToString(" · ")

fun kindLabel(e: Exercise): String = when {
    e.kind == ExerciseKind.ROD_MACHINE && e.station != null -> "PR3000 · ${e.station!!.title}"
    else -> e.kind.title
}

private val dateFormat = DateTimeFormatter.ofPattern("EEE d MMM yyyy, HH:mm")

/** Formats in the offset that was recorded with the instant, not the current zone. */
fun formatLocal(instant: Instant, offsetSeconds: Int): String =
    dateFormat.format(instant.atOffset(ZoneOffset.ofTotalSeconds(offsetSeconds)))

fun Outcome.errorText(): String? = (this as? Outcome.Rejected)?.error?.message()

fun vibrateRestDone(context: Context) {
    val vibrator: Vibrator? = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
        context.getSystemService(VibratorManager::class.java)?.defaultVibrator
    } else {
        @Suppress("DEPRECATION")
        context.getSystemService(Vibrator::class.java)
    }
    vibrator?.vibrate(VibrationEffect.createWaveform(longArrayOf(0, 250, 120, 250, 120, 400), -1))
}
