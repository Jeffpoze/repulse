package app.repulse.mobile.ui

import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.core.RepeatMode
import androidx.compose.animation.core.animateFloat
import androidx.compose.animation.core.infiniteRepeatable
import androidx.compose.animation.core.rememberInfiniteTransition
import androidx.compose.animation.core.tween
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.selection.selectableGroup
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.FilterChip
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.drawText
import androidx.compose.ui.text.rememberTextMeasurer
import app.repulse.core.model.Pr3000Station
import app.repulse.core.model.Rod
import app.repulse.core.model.RodId
import app.repulse.core.model.Side

private val stationAreas = mapOf(
    Pr3000Station.UPPER_PULLEYS to Rect(.17f, .04f, .83f, .25f),
    Pr3000Station.CHEST to Rect(.38f, .33f, .62f, .44f),
    Pr3000Station.SEAT to Rect(.38f, .44f, .62f, .65f),
    Pr3000Station.LEG_ATTACHMENT to Rect(.38f, .65f, .62f, .83f),
    Pr3000Station.LOW_PULLEYS to Rect(.13f, .81f, .87f, .94f),
)

private fun rodCap(side: Side, index: Int, count: Int): Float {
    val offset = .13f + .27f * index / (count - 1).coerceAtLeast(1)
    return if (side == Side.LEFT) offset else 1f - offset
}

fun stationNumber(s: Pr3000Station): Int = s.ordinal + 1

@OptIn(androidx.compose.foundation.layout.ExperimentalLayoutApi::class)
@Composable
fun Pr3000Schematic(
    selected: Pr3000Station?,
    onSelect: (Pr3000Station) -> Unit,
    onRods: (() -> Unit)?,
    modifier: Modifier = Modifier,
    floorSeated: Boolean = false,
    moving: Boolean = false,
    rodsBySide: Map<Side, List<Rod>> = emptyMap(),
    selectedRods: Set<RodId> = emptySet(),
    onToggleRod: (RodId) -> Unit = {},
    /** False for a display-only drawing (the live dashboard): no station chips or rod button. */
    controls: Boolean = true,
) {
    val scheme = MaterialTheme.colorScheme
    val labels = rememberTextMeasurer()
    val phase = if (moving) rememberInfiniteTransition(label = "Workout tempo").animateFloat(
        initialValue = 0f, targetValue = 1f,
        animationSpec = infiniteRepeatable(tween(1800), RepeatMode.Reverse), label = "Machine phase",
    ) else null
    val currentOnSelect by rememberUpdatedState(onSelect)
    val currentOnRods by rememberUpdatedState(onRods)
    val currentBanks by rememberUpdatedState(rodsBySide)
    val currentToggle by rememberUpdatedState(onToggleRod)
    val stationColors = Pr3000Station.entries.map { station ->
        animateColorAsState(
            if (station == selected) scheme.primary else scheme.onSurfaceVariant,
            label = station.name,
        ).value
    }

    Column(
        modifier.fillMaxWidth().background(scheme.surfaceContainer, RoundedCornerShape(20.dp)).padding(12.dp),
        verticalArrangement = Arrangement.spacedBy(6.dp),
    ) {
        Canvas(
            Modifier.fillMaxWidth().aspectRatio(1.12f).pointerInput(Unit) {
                detectTapGestures { point ->
                    val normalized = Offset(point.x / size.width, point.y / size.height)
                    val station = stationAreas.entries.firstOrNull { it.value.contains(normalized) }?.key
                    val side = if (normalized.x < .5f) Side.LEFT else Side.RIGHT
                    val bank = currentBanks[side].orEmpty()
                    val closest = bank.indices.minByOrNull { kotlin.math.abs(rodCap(side, it, bank.size) - normalized.x) }
                    if (currentOnRods != null && normalized.y in .25f.. .39f && closest != null &&
                        kotlin.math.abs(rodCap(side, closest, bank.size) - normalized.x) <= .043f
                    ) {
                        currentToggle(bank[closest].id)
                    } else if (station != null) currentOnSelect(station)
                }
            },
        ) {
            val travel = phase?.value ?: 0f
            fun p(x: Float, y: Float) = Offset(x * size.width, y * size.height)

            fun beam(from: Offset, to: Offset, color: Color, width: Float) {
                drawLine(scheme.scrim.copy(alpha = 0.32f), from + p(.009f, .013f), to + p(.009f, .013f), width.dp.toPx(), StrokeCap.Round)
                drawLine(color, from, to, width.dp.toPx(), StrokeCap.Round)
                drawLine(scheme.surface.copy(alpha = 0.35f), from, to, (width / 3).dp.toPx(), StrokeCap.Round)
            }

            fun pad(a: Offset, b: Offset, c: Offset, d: Offset, color: Color) {
                val shape = Path().apply {
                    moveTo(a.x, a.y)
                    lineTo(b.x, b.y)
                    lineTo(c.x, c.y)
                    lineTo(d.x, d.y)
                    close()
                }
                val depth = p(.014f, .023f)
                drawPath(Path().apply { addPath(shape, depth) }, scheme.scrim.copy(alpha = .32f))
                drawPath(shape, Brush.linearGradient(listOf(color, color.copy(alpha = .58f)), start = a, end = c))
            }

            val trim = scheme.outline
            val upper = stationColors[Pr3000Station.UPPER_PULLEYS.ordinal]
            val chest = stationColors[Pr3000Station.CHEST.ordinal]
            val seat = stationColors[Pr3000Station.SEAT.ordinal]
            val leg = stationColors[Pr3000Station.LEG_ATTACHMENT.ordinal]
            val low = stationColors[Pr3000Station.LOW_PULLEYS.ordinal]
            val tower = Color(0xFFC7353A)
            drawLine(scheme.outlineVariant, p(.08f, .94f), p(.92f, .94f), 1.dp.toPx())
            pad(p(.13f, .86f), p(.87f, .86f), p(.76f, .92f), p(.24f, .92f), trim)
            beam(p(.50f, .10f), p(.50f, .87f), tower, 15f)
            beam(p(.19f, .11f), p(.81f, .11f), upper, 9f)

            for (side in Side.entries) {
                val direction = if (side == Side.LEFT) -1f else 1f
                val bank = rodsBySide[side].orEmpty()
                val count = bank.size
                bank.forEachIndexed { index, rod ->
                    val selectedRod = rod.id in selectedRods
                    val base = p(.50f + direction * (.075f + .013f * (count - 1 - index)), .77f)
                    val capX = rodCap(side, index, count)
                    val flex = if (selectedRod) travel * .028f * direction else 0f
                    val cap = p(capX + flex, .30f + if (selectedRod) travel * .025f else 0f)
                    val bend = p((capX + .50f) / 2f + flex, .55f)
                    val path = Path().apply {
                        moveTo(base.x, base.y)
                        quadraticBezierTo(bend.x, bend.y, cap.x, cap.y)
                    }
                    val color = if (selectedRod) scheme.primary else trim
                    drawPath(path, color, style = androidx.compose.ui.graphics.drawscope.Stroke(2.5.dp.toPx()))
                    drawCircle(color, 4.dp.toPx(), cap)
                    val label = labels.measure(rod.nominalLb.toString(), TextStyle(color = color, fontSize = 10.sp))
                    drawText(label, topLeft = p(capX, .265f) - Offset(label.size.width / 2f, label.size.height / 2f))
                }
                val x = .50f + direction * .29f
                val wheel = p(x, .15f)
                val grip = p(x, .22f + if (selected == Pr3000Station.UPPER_PULLEYS) travel * .08f else 0f)
                drawCircle(upper, 6.dp.toPx(), wheel)
                drawLine(upper, wheel, grip, 2.dp.toPx())
                beam(grip + p(-.018f, 0f), grip + p(.018f, 0f), upper, 3f)
                val lower = p(.50f + direction * .22f, .85f)
                drawCircle(low, 6.dp.toPx(), lower)
                if (floorSeated) {
                    val handle = p(.50f + direction * .18f, .89f + travel * .035f)
                    drawLine(low, lower, handle, 2.dp.toPx())
                    drawCircle(low, 4.dp.toPx(), handle)
                }
            }

            beam(p(.40f, .39f), p(.60f, .39f), chest, 8f)
            val chestTravel = if (selected == Pr3000Station.CHEST) travel * .075f else 0f
            for (direction in listOf(-1f, 1f)) {
                val handle = p(.50f + direction * .10f, .42f + chestTravel)
                drawLine(chest, p(handle.x / size.width, .39f), handle, 2.dp.toPx())
                drawCircle(chest, 4.dp.toPx(), handle)
            }
            pad(p(.43f, .43f), p(.57f, .43f), p(.58f, .60f), p(.42f, .60f), seat)
            pad(p(.43f, .62f), p(.57f, .62f), p(.60f, .67f), p(.40f, .67f), seat)
            val roller = .81f - if (selected == Pr3000Station.LEG_ATTACHMENT) travel * .095f else 0f
            beam(p(.50f, .68f), p(.50f, roller), leg, 6f)
            beam(p(.42f, roller), p(.58f, roller), leg, 10f)
            if (floorSeated) drawLine(scheme.primary, p(.35f, .94f), p(.65f, .94f), 4.dp.toPx(), StrokeCap.Round)
        }
        if (controls) FlowRow(
            Modifier.selectableGroup(),
            horizontalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            for (station in Pr3000Station.entries) {
                FilterChip(
                    selected = station == selected,
                    onClick = { onSelect(station) },
                    label = { Text(station.title) },
                    modifier = Modifier.heightIn(min = 48.dp),
                )
            }
            if (onRods != null) {
                androidx.compose.material3.TextButton(onClick = onRods, modifier = Modifier.heightIn(min = 48.dp)) {
                    Text("Rod banks")
                }
            }
        }
    }
}
