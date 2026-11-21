@file:OptIn(ExperimentalLayoutApi::class)

package app.repulse.mobile.ui

import androidx.compose.animation.animateColorAsState
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Check
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.FilterChip
import androidx.compose.material3.FilterChipDefaults
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedCard
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.dp
import app.repulse.core.model.MirrorPreview
import app.repulse.core.model.PresetResult
import app.repulse.core.model.RodInventory
import app.repulse.core.model.RodLoad
import app.repulse.core.model.RodMath
import app.repulse.core.model.RodPreset
import app.repulse.core.model.RodSelection
import app.repulse.core.model.Side

const val ORIENTATION_NOTE = "Left and right are as you sit on the seat, facing away from the rod box. This is REPULSE's convention; the manual doesn't name sides."
const val NOMINAL_NOTE = "Sums are nominal rod ratings. Actual resistance varies (the manual notes temperature and humidity). REPULSE has no connection to your PR3000: this is a record of what you clip on."

@Composable
fun RodBanks(
    inventory: RodInventory,
    selection: RodSelection,
    onChange: (RodSelection) -> Unit,
    presets: List<RodPreset>,
    lastUsed: RodLoad?,
    exerciseName: String,
    onMessage: (String) -> Unit,
) {
    var mirror by remember { mutableStateOf<MirrorPreview?>(null) }

    Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
        SectionTitle("Power Rods")
        Hint(ORIENTATION_NOTE)
        BoxWithConstraints(Modifier.fillMaxWidth()) {
            if (maxWidth < 520.dp) {
                Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    SideCard(Side.LEFT, inventory, selection, onChange, Modifier.fillMaxWidth())
                    SideCard(Side.RIGHT, inventory, selection, onChange, Modifier.fillMaxWidth())
                }
            } else {
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    SideCard(Side.LEFT, inventory, selection, onChange, Modifier.weight(1f))
                    SideCard(Side.RIGHT, inventory, selection, onChange, Modifier.weight(1f))
                }
            }
        }

        FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalArrangement = Arrangement.spacedBy(4.dp)) {
            for (from in Side.entries) {
                OutlinedButton(onClick = {
                    val preview = RodMath.mirrorPreview(selection, inventory, from)
                    if (preview.complete) onChange(preview.result) else mirror = preview
                }) { Text("Mirror ${from.label.lowercase()} → ${from.other.label.lowercase()}") }
            }
            TextButton(onClick = { onChange(RodSelection()) }) { Text("Clear both sides") }
        }

        for (preset in presets) {
            OutlinedButton(
                onClick = {
                    when (val r = RodMath.applyPreset(preset, inventory)) {
                        is PresetResult.Applied -> onChange(r.selection)
                        is PresetResult.Unavailable -> onMessage(
                            "Can't apply “${preset.name}”: missing " +
                                listOfNotNull(
                                    r.missingLeftLb.takeIf { it.isNotEmpty() }?.let { "left ${it.joinToString(" + ")} lb" },
                                    r.missingRightLb.takeIf { it.isNotEmpty() }?.let { "right ${it.joinToString(" + ")} lb" },
                                ).joinToString(" and ") + " in your active rods.",
                        )
                    }
                },
                modifier = Modifier.fillMaxWidth(),
            ) { Text("Apply preset: ${preset.name} (${preset.describe()})") }
        }

        if (lastUsed != null && !lastUsed.isEmpty) {
            OutlinedCard(Modifier.fillMaxWidth()) {
                Column(Modifier.padding(12.dp), verticalArrangement = Arrangement.spacedBy(4.dp)) {
                    Text("Last used for $exerciseName", style = MaterialTheme.typography.labelLarge)
                    Text(lastUsed.summary())
                    TextButton(onClick = {
                        val sel = RodMath.fromLoad(lastUsed, inventory)
                        if (sel != null) onChange(sel) else onMessage("Some of those rods are no longer in your active inventory.")
                    }) { Text("Use last-used rods") }
                }
            }
        }
        Hint(NOMINAL_NOTE)
    }

    mirror?.let { p ->
        val dest = p.from.other
        AlertDialog(
            onDismissRequest = { mirror = null },
            title = { Text("Partial mirror") },
            text = {
                Text(
                    "Your ${dest.label.lowercase()} side has no free rod for: ${p.missingLb.joinToString(", ") { "$it lb" }}.\n\n" +
                        "Result: ${p.from.label} ${RodMath.nominalLb(p.result, inventory, p.from)} lb, " +
                        "${dest.label} ${RodMath.nominalLb(p.result, inventory, dest)} lb nominal.",
                )
            },
            confirmButton = { TextButton(onClick = { onChange(p.result); mirror = null }) { Text("Apply partial mirror") } },
            dismissButton = { TextButton(onClick = { mirror = null }) { Text("Cancel") } },
        )
    }
}

@Composable
private fun SideCard(side: Side, inventory: RodInventory, selection: RodSelection, onChange: (RodSelection) -> Unit, modifier: Modifier) {
    val rods = inventory.active(side)
    val chosen = RodMath.selected(selection, inventory, side)
    val total = chosen.sumOf { it.nominalLb }
    OutlinedCard(modifier) {
        Column(Modifier.padding(12.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
            Text(
                "${side.label} side: $total lb nominal",
                style = MaterialTheme.typography.titleSmall,
                modifier = Modifier.semantics { heading() },
            )
            Text(
                if (chosen.isEmpty()) "No rods selected" else chosen.sortedByDescending { it.nominalLb }.joinToString(" + ") { inventory.label(it) },
                style = MaterialTheme.typography.bodySmall,
            )
            FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                for (rod in rods) {
                    val isOn = rod.id in selection
                    val label = inventory.label(rod)
                    val rodColor by animateColorAsState(
                        if (isOn) MaterialTheme.colorScheme.onSecondaryContainer else MaterialTheme.colorScheme.outline,
                        label = "Rod selection",
                    )
                    FilterChip(
                        selected = isOn,
                        onClick = { onChange(selection.toggle(rod.id)) },
                        label = { Text(label) },
                        leadingIcon = if (isOn) {
                            { Icon(Icons.Filled.Check, contentDescription = null, modifier = Modifier.size(FilterChipDefaults.IconSize)) }
                        } else {
                            {
                                Canvas(Modifier.size(FilterChipDefaults.IconSize)) {
                                    val rodPath = Path().apply {
                                        moveTo(size.width * .25f, size.height * .88f)
                                        quadraticBezierTo(size.width * .35f, size.height * .32f, size.width * .75f, size.height * .12f)
                                    }
                                    drawPath(rodPath, rodColor, style = Stroke(2.dp.toPx()))
                                    drawCircle(rodColor, 2.dp.toPx(), Offset(size.width * .75f, size.height * .12f))
                                }
                            }
                        },
                        modifier = Modifier.semantics { contentDescription = "${side.label} $label rod" },
                    )
                }
            }
            if (rods.isEmpty()) Hint("No active rods on this side. Add them under Power Rods & settings.")
            TextButton(onClick = { onChange(RodMath.clear(selection, inventory, side)) }, enabled = chosen.isNotEmpty()) {
                Text("Clear ${side.label.lowercase()}")
            }
        }
    }
}
