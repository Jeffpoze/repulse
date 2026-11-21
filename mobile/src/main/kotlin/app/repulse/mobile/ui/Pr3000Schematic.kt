package app.repulse.mobile.ui

import androidx.compose.animation.animateColorAsState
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
import app.repulse.core.model.Pr3000Station

private val stationAreas = mapOf(
    Pr3000Station.UPPER_PULLEYS to Rect(0.24f, 0.06f, 0.83f, 0.29f),
    Pr3000Station.CHEST to Rect(0.31f, 0.30f, 0.75f, 0.48f),
    Pr3000Station.SEAT to Rect(0.36f, 0.48f, 0.65f, 0.72f),
    Pr3000Station.LEG_ATTACHMENT to Rect(0.65f, 0.53f, 0.89f, 0.87f),
    Pr3000Station.LOW_PULLEYS to Rect(0.31f, 0.74f, 0.65f, 0.94f),
    // The back of the tower is reserved for the rod-bank shortcut.
)

private val rodArea = Rect(0.12f, 0.23f, 0.30f, 0.83f)

fun stationNumber(s: Pr3000Station): Int = s.ordinal + 1

@OptIn(androidx.compose.foundation.layout.ExperimentalLayoutApi::class)
@Composable
fun Pr3000Schematic(
    selected: Pr3000Station?,
    onSelect: (Pr3000Station) -> Unit,
    onRods: (() -> Unit)?,
    modifier: Modifier = Modifier,
) {
    val scheme = MaterialTheme.colorScheme
    val currentOnSelect by rememberUpdatedState(onSelect)
    val currentOnRods by rememberUpdatedState(onRods)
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
            Modifier.fillMaxWidth().aspectRatio(1.35f).pointerInput(Unit) {
                detectTapGestures { point ->
                    val normalized = Offset(point.x / size.width, point.y / size.height)
                    val station = stationAreas.entries.firstOrNull { it.value.contains(normalized) }?.key
                    if (station != null) currentOnSelect(station)
                    else if (rodArea.contains(normalized)) currentOnRods?.invoke()
                }
            },
        ) {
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

            val rail = scheme.onSurfaceVariant
            val trim = scheme.outline
            val upper = stationColors[Pr3000Station.UPPER_PULLEYS.ordinal]
            val chest = stationColors[Pr3000Station.CHEST.ordinal]
            val seat = stationColors[Pr3000Station.SEAT.ordinal]
            val leg = stationColors[Pr3000Station.LEG_ATTACHMENT.ordinal]

            val low = stationColors[Pr3000Station.LOW_PULLEYS.ordinal]

            // Platform and the far edge of the frame establish the three-quarter view.
            pad(p(.11f, .86f), p(.59f, .95f), p(.91f, .79f), p(.46f, .73f), trim.copy(alpha = .38f))
            beam(p(.13f, .82f), p(.69f, .91f), rail, 9f)
            beam(p(.69f, .91f), p(.87f, .80f), rail, 9f)
            beam(p(.31f, .83f), p(.33f, .13f), rail, 12f)
            beam(p(.38f, .79f), p(.39f, .10f), trim, 6f)
            beam(p(.33f, .73f), p(.53f, .88f), trim, 6f)

            val rods = if (onRods == null) trim else scheme.tertiary
            repeat(5) { index ->
                val x = .15f + index * .022f
                val top = .25f + index * .04f
                val rod = Path().apply {
                    moveTo(p(x, .77f).x, p(x, .77f).y)
                    quadraticBezierTo(p(x - .02f, .50f).x, p(x - .02f, .50f).y, p(x + .006f, top).x, p(x + .006f, top).y)
                }
                drawPath(rod, rods, style = androidx.compose.ui.graphics.drawscope.Stroke(3.dp.toPx()))
            }
            pad(p(.13f, .74f), p(.27f, .76f), p(.28f, .83f), p(.15f, .81f), rods)

            beam(p(.33f, .13f), p(.58f, .08f), upper, 8f)
            beam(p(.58f, .08f), p(.80f, .16f), upper, 8f)
            listOf(p(.57f, .11f), p(.79f, .19f)).forEach { pulley ->
                drawCircle(upper, 8.dp.toPx(), pulley)
                drawCircle(scheme.surfaceContainer, 3.dp.toPx(), pulley)
                drawLine(upper, pulley + p(0f, .03f), pulley + p(0f, .11f), 2.dp.toPx())
            }

            beam(p(.39f, .40f), p(.71f, .44f), chest, 7f)
            beam(p(.68f, .43f), p(.72f, .50f), chest, 5f)
            beam(p(.51f, .68f), p(.51f, .84f), rail, 8f)
            pad(p(.39f, .36f), p(.49f, .39f), p(.49f, .62f), p(.40f, .59f), seat)
            pad(p(.40f, .62f), p(.57f, .59f), p(.67f, .66f), p(.50f, .70f), seat)

            listOf(p(.36f, .80f), p(.57f, .84f)).forEach { pulley ->
                drawCircle(low, 7.dp.toPx(), pulley)
                drawCircle(scheme.surfaceContainer, 3.dp.toPx(), pulley)
            }

            beam(p(.65f, .65f), p(.74f, .81f), leg, 7f)
            beam(p(.66f, .71f), p(.75f, .68f), leg, 10f)
            beam(p(.72f, .82f), p(.81f, .79f), leg, 10f)
        }
        FlowRow(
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
