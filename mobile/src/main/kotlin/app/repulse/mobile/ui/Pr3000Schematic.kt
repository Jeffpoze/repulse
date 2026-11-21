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
import app.repulse.core.model.Pr3000Station

private val stationAreas = mapOf(
    Pr3000Station.UPPER_PULLEYS to Rect(.28f, .025f, .73f, .26f),
    Pr3000Station.CHEST to Rect(.27f, .39f, .73f, .49f),
    Pr3000Station.SEAT to Rect(.43f, .49f, .65f, .73f),
    Pr3000Station.LEG_ATTACHMENT to Rect(.65f, .60f, .89f, .85f),
    Pr3000Station.LOW_PULLEYS to Rect(.23f, .78f, .64f, .92f),
)

private val rodArea = Rect(.18f, .29f, .39f, .78f)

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
) {
    val scheme = MaterialTheme.colorScheme
    val phase = if (moving) rememberInfiniteTransition(label = "Workout tempo").animateFloat(
        initialValue = 0f, targetValue = 1f,
        animationSpec = infiniteRepeatable(tween(1800), RepeatMode.Reverse), label = "Machine phase",
    ) else null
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
            Modifier.fillMaxWidth().aspectRatio(1.12f).pointerInput(Unit) {
                detectTapGestures { point ->
                    val normalized = Offset(point.x / size.width, point.y / size.height)
                    val station = stationAreas.entries.firstOrNull { it.value.contains(normalized) }?.key
                    if (currentOnRods != null && rodArea.contains(normalized)) currentOnRods?.invoke()
                    else if (station != null) currentOnSelect(station)
                }
            },
        ) {
            val travel = phase?.value ?: 0f
            val rodFlex = travel * .045f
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

            // Red tower, black hardware, and forward roller arm follow the reference photo.
            val tower = Color(0xFFC7353A)
            val dark = if (scheme.surface.red < .5f) Color(0xFFA8ADB5) else Color(0xFF373C43)
            val floor = scheme.outlineVariant
            drawLine(floor, p(.10f, .94f), p(.93f, .94f), 1.dp.toPx())
            pad(p(.22f, .82f), p(.62f, .90f), p(.85f, .82f), p(.43f, .76f), trim.copy(alpha = .42f))
            pad(p(.59f, .87f), p(.79f, .92f), p(.89f, .87f), p(.70f, .83f), dark)
            beam(p(.22f, .82f), p(.62f, .89f), dark, 8f)
            beam(p(.40f, .79f), p(.83f, .85f), dark, 8f)
            beam(p(.38f, .80f), p(.43f, .54f), tower, 13f)
            beam(p(.43f, .54f), p(.41f, .17f), tower, 14f)
            beam(p(.41f, .17f), p(.53f, .065f), tower, 13f)

            val rods = if (onRods == null) trim else scheme.tertiary
            repeat(9) { index ->
                val cap = p(.23f + index * .021f, .34f - (4 - kotlin.math.abs(4 - index)) * .009f)
                val foot = p(.32f + index * .008f, .77f)
                val bend = p(.28f + index * .012f + rodFlex, .57f)
                val rod = Path().apply {
                    moveTo(foot.x, foot.y)
                    quadraticBezierTo(bend.x, bend.y, cap.x, cap.y)
                }
                drawPath(rod, rods, style = androidx.compose.ui.graphics.drawscope.Stroke(2.dp.toPx()))
                drawCircle(rods, 2.5.dp.toPx(), cap)
            }
            pad(p(.29f, .74f), p(.40f, .76f), p(.40f, .81f), p(.30f, .80f), tower)

            beam(p(.37f, .058f), p(.66f, .070f), upper, 8f)
            beam(p(.66f, .070f), p(.71f, .094f), upper, 8f)
            beam(p(.32f, .125f), p(.48f, .129f), dark, 5f)
            for ((wheel, restingGrip) in listOf(p(.39f, .11f) to p(.37f, .22f), p(.67f, .13f) to p(.72f, .23f))) {
                val grip = restingGrip + p(0f, if (selected == Pr3000Station.UPPER_PULLEYS) travel * .15f else 0f)
                drawCircle(upper, 7.dp.toPx(), wheel)
                drawCircle(scheme.surfaceContainer, 2.dp.toPx(), wheel)
                drawLine(trim, wheel, grip, 1.dp.toPx())
                beam(grip + p(-.018f, 0f), grip + p(.018f, 0f), upper, 3f)
            }

            beam(p(.27f, .43f), p(.69f, .40f), chest, 7f)
            drawCircle(chest, 6.dp.toPx(), p(.65f, .45f))
            val chestGrip = p(.68f + if (selected == Pr3000Station.CHEST) travel * .12f else 0f, .57f)
            drawLine(trim, p(.65f, .45f), chestGrip, 1.dp.toPx())
            beam(chestGrip, chestGrip + p(.032f, 0f), chest, 3f)
            beam(p(.36f, .43f), p(.31f, .81f), dark, 7f)
            beam(p(.45f, .57f), p(.63f, .85f), dark, 10f)
            pad(p(.44f, .38f), p(.52f, .38f), p(.62f, .59f), p(.50f, .61f), seat)
            pad(p(.53f, .64f), p(.68f, .62f), p(.72f, .66f), p(.57f, .69f), seat)

            listOf(p(.29f, .80f), p(.49f, .79f)).forEach { pulley ->
                drawCircle(low, 7.dp.toPx(), pulley)
                drawCircle(scheme.surfaceContainer, 2.dp.toPx(), pulley)
            }
            beam(p(.66f, .67f), p(.78f, .62f), leg, 6f)
            val legTravel = if (selected == Pr3000Station.LEG_ATTACHMENT) travel else 0f
            val lowerRoller = p(.79f + legTravel * .13f, .80f - legTravel * .09f)
            beam(p(.78f, .62f), lowerRoller, leg, 6f)
            beam(p(.69f, .65f), p(.82f, .61f), leg, 10f)
            beam(lowerRoller + p(-.06f, .01f), lowerRoller + p(.06f, -.02f), leg, 10f)

            if (floorSeated) {
                val grip = p(.20f - travel * .10f, .85f)
                drawLine(low, p(.29f, .80f), grip, 2.dp.toPx())
                beam(grip, grip + p(.032f, 0f), low, 4f)
                drawLine(scheme.primary, p(.10f, .94f), p(.27f, .94f), 4.dp.toPx(), StrokeCap.Round)
            }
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
