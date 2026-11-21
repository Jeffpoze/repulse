package app.repulse.mobile.ui

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.dp
import app.repulse.core.model.Exercise
import app.repulse.core.model.Side
import app.repulse.core.workout.Insights
import java.time.ZoneId
import java.time.format.DateTimeFormatter

@Composable
internal fun ProgressPanel(insights: Insights?, exercises: List<Exercise>) {
    val progress = insights?.exerciseProgress.orEmpty()
    val available = exercises.filter { !progress[it.id].isNullOrEmpty() }
    var exerciseKey by rememberSaveable { mutableStateOf<String?>(null) }
    var menu by rememberSaveable { mutableStateOf(false) }
    var showRods by rememberSaveable { mutableStateOf(false) }
    val exercise = available.firstOrNull { it.id.value == exerciseKey } ?: available.firstOrNull()
    val sets = progress[exercise?.id].orEmpty().takeLast(7)
    var selectedIndex by rememberSaveable(exercise?.id?.value) { mutableStateOf(-1) }

    Panel {
        Eyebrow("Progress", accent = true)
        Text("Sets this week", style = MaterialTheme.typography.titleMedium)
        ProgressBars(insights?.dailySets?.takeIf { it.size == 7 } ?: List(7) { 0 }, listOf("Mon", "Tue", "Wed", "Thu", "Fri", "Sat", "Sun"))
        if (exercise == null) {
            Hint("Finish a workout with logged reps to see an exercise trend.")
        } else {
            Box {
                OutlinedButton(onClick = { menu = true }) { Text(exercise.name) }
                DropdownMenu(expanded = menu, onDismissRequest = { menu = false }) {
                    available.forEach { item ->
                        DropdownMenuItem(text = { Text(item.name) }, onClick = { exerciseKey = item.id.value; menu = false })
                    }
                }
            }
            val hasRods = sets.any { it.rods != null }
            val rods = showRods && hasRods
            Text(if (rods) "Nominal rod resistance · lb across both sides" else "Reps per set", style = MaterialTheme.typography.titleSmall)
            if (hasRods) TextButton(onClick = { showRods = !rods }) { Text(if (rods) "Show reps" else "Show nominal rods") }
            val date = DateTimeFormatter.ofPattern("MMM d").withZone(ZoneId.systemDefault())
            val selected = selectedIndex.takeIf { it in sets.indices } ?: sets.lastIndex
            ProgressBars(
                sets.map { if (rods) it.rods?.picks?.sumOf { pick -> pick.nominalLb } ?: 0 else it.reps },
                sets.indices.map { "${it + 1}" },
            )
            Row(horizontalArrangement = Arrangement.spacedBy(2.dp), modifier = Modifier.fillMaxWidth()) {
                sets.forEachIndexed { index, set ->
                    TextButton(
                        onClick = { selectedIndex = index },
                        modifier = Modifier.weight(1f).semantics { contentDescription = "Set ${index + 1}, ${date.format(set.at)}" },
                        contentPadding = androidx.compose.foundation.layout.PaddingValues(0.dp),
                    ) { Text(if (index == selected) "●" else "○") }
                }
            }
            sets.getOrNull(selected)?.let { set ->
                Hint("${date.format(set.at)} · ${set.reps} reps")
                set.rods?.let { load ->
                    Hint(Side.entries.joinToString(" · ") { side ->
                        val picks = load.picks.filter { it.side == side }
                        "${side.label}: " + if (picks.isEmpty()) "none" else picks.joinToString(" + ") { it.label }
                    })
                }
            }
        }
    }
}

@Composable
private fun ProgressBars(values: List<Int>, labels: List<String>) {
    val max = (values.maxOrNull() ?: 0).coerceAtLeast(1)
    val scheme = MaterialTheme.colorScheme
    Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(5.dp)) {
        values.zip(labels).forEach { (value, label) ->
            Column(Modifier.weight(1f), horizontalAlignment = Alignment.CenterHorizontally) {
                Text(value.toString(), style = MaterialTheme.typography.labelSmall)
                Box(Modifier.height(72.dp).fillMaxWidth().padding(horizontal = 3.dp), contentAlignment = Alignment.BottomCenter) {
                    Box(
                        Modifier.fillMaxWidth().height((68f * value / max).coerceAtLeast(3f).dp)
                            .background(if (value == 0) scheme.outlineVariant else scheme.primary, RoundedCornerShape(5.dp)),
                    )
                }
                Text(label, style = MaterialTheme.typography.labelSmall)
            }
        }
    }
}
