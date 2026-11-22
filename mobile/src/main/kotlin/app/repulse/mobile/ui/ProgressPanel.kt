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
import androidx.compose.material3.FilterChip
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
import java.time.LocalDate
import java.time.ZoneId
import java.time.format.DateTimeFormatter

@Composable
internal fun ProgressPanel(insights: Insights?, exercises: List<Exercise>) {
    val progress = insights?.exerciseProgress.orEmpty()
    val available = exercises.filter { !progress[it.id].isNullOrEmpty() }
    var days by rememberSaveable { mutableStateOf(7) }
    val lastDay = insights?.through ?: LocalDate.now()
    val interval = when (days) { 30 -> 5; 90 -> 15; else -> 1 }
    val buckets = (days - 1 downTo 0).map { lastDay.minusDays(it.toLong()) }.chunked(interval)
    val range = buckets.flatten().mapNotNull { insights?.trainingDays?.get(it) }
    var exerciseKey by rememberSaveable { mutableStateOf<String?>(null) }
    var menu by rememberSaveable { mutableStateOf(false) }
    var showRods by rememberSaveable { mutableStateOf(false) }
    val exercise = available.firstOrNull { it.id.value == exerciseKey } ?: available.firstOrNull()
    val sets = progress[exercise?.id].orEmpty().takeLast(7)
    var selectedIndex by rememberSaveable(exercise?.id?.value) { mutableStateOf(-1) }

    Panel {
        Eyebrow("Progress", accent = true)
        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            for (option in listOf(7, 30, 90)) {
                FilterChip(selected = days == option, onClick = { days = option }, label = { Text("$option days") })
            }
        }
        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            StatTile(range.sumOf { it.workouts }.toString(), null, "Workouts", Modifier.weight(1f))
            StatTile(range.sumOf { it.sets }.toString(), null, "Sets", Modifier.weight(1f))
            StatTile((range.sumOf { it.activeMillis } / 60_000).toString(), null, "Active min", Modifier.weight(1f))
        }
        Text(if (days == 7) "Sets by day" else "Sets per $interval days", style = MaterialTheme.typography.titleMedium)
        val dateLabel = DateTimeFormatter.ofPattern(if (days == 7) "EEE" else "M/d")
        ProgressBars(
            buckets.map { bucket -> bucket.sumOf { insights?.trainingDays?.get(it)?.sets ?: 0 } },
            buckets.map { it.first().format(dateLabel) },
        )
        Text("Exercise trends", style = MaterialTheme.typography.titleMedium)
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
