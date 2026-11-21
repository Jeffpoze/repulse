package app.repulse.mobile.ui

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.material3.MaterialTheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.drawText
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.rememberTextMeasurer
import androidx.compose.ui.unit.sp
import app.repulse.core.model.Pr3000Station

/** Hit regions in normalized (0..1) coordinates, matched to the drawing below. */
private val hitRegions = mapOf(
    Pr3000Station.UPPER_PULLEYS to Rect(0.17f, 0.02f, 0.72f, 0.22f),
    Pr3000Station.CHEST to Rect(0.26f, 0.28f, 0.60f, 0.48f),
    Pr3000Station.SEAT to Rect(0.36f, 0.50f, 0.68f, 0.72f),
    Pr3000Station.LEG_ATTACHMENT to Rect(0.68f, 0.56f, 0.90f, 0.90f),
)

private val badgeAt = mapOf(
    Pr3000Station.UPPER_PULLEYS to Offset(0.46f, 0.05f),
    Pr3000Station.CHEST to Offset(0.30f, 0.30f),
    Pr3000Station.SEAT to Offset(0.46f, 0.53f),
    Pr3000Station.LEG_ATTACHMENT to Offset(0.82f, 0.60f),
)

fun stationNumber(s: Pr3000Station): Int = s.ordinal + 1

/**
 * Original, simplified side-view schematic of a Power Rod home gym. It is decorative for
 * accessibility: the station buttons next to it are the real, focusable controls.
 */
@Composable
fun Pr3000Schematic(selected: Pr3000Station?, onSelect: (Pr3000Station) -> Unit, modifier: Modifier = Modifier) {
    val scheme = MaterialTheme.colorScheme
    val measurer = rememberTextMeasurer()
    val currentOnSelect by rememberUpdatedState(onSelect)
    val base = scheme.onSurfaceVariant
    val accent = scheme.primary
    val rodColor = scheme.outline
    val description = "Schematic of the Bowflex PR3000. " +
        (selected?.let { "Highlighted: ${it.title}." } ?: "No station selected.") +
        " Use the station buttons to choose a station."

    Canvas(
        modifier
            .fillMaxWidth()
            .aspectRatio(1.45f)
            .clearAndSetSemantics { contentDescription = description }
            .pointerInput(Unit) {
                detectTapGestures { p ->
                    val nx = p.x / size.width
                    val ny = p.y / size.height
                    hitRegions.entries.firstOrNull { it.value.contains(Offset(nx, ny)) }?.let { currentOnSelect(it.key) }
                }
            },
    ) {
        val w = size.width
        val h = size.height
        fun o(x: Float, y: Float) = Offset(x * w, y * h)
        fun color(s: Pr3000Station) = if (s == selected) accent else base
        fun stroke(s: Pr3000Station) = if (s == selected) 7f else 4f

        // Highlight backdrop for the selected station.
        selected?.let { s ->
            val r = hitRegions.getValue(s)
            drawRoundRect(
                color = accent.copy(alpha = 0.16f),
                topLeft = o(r.left, r.top),
                size = Size(r.width * w, r.height * h),
                cornerRadius = CornerRadius(18f, 18f),
            )
        }

        // Base rail and standing platform.
        drawLine(base, o(0.04f, 0.90f), o(0.94f, 0.90f), strokeWidth = 8f)
        // Rod box and Power Rods (behind the user).
        drawRect(rodColor, topLeft = o(0.05f, 0.70f), size = Size(0.11f * w, 0.20f * h), style = Stroke(4f))
        for (i in 0 until 5) {
            val x = 0.065f + i * 0.02f
            drawLine(rodColor, o(x, 0.70f), o(x + 0.01f, 0.10f), strokeWidth = 5f)
        }
        // Tower.
        drawLine(base, o(0.20f, 0.90f), o(0.20f, 0.08f), strokeWidth = 10f)

        // 1. Upper pulleys: lat cross bar with pulleys.
        val up = Pr3000Station.UPPER_PULLEYS
        drawLine(color(up), o(0.20f, 0.09f), o(0.66f, 0.09f), strokeWidth = stroke(up) + 2f)
        drawCircle(color(up), radius = 0.028f * h * 1.4f, center = o(0.66f, 0.12f), style = Stroke(stroke(up)))
        drawCircle(color(up), radius = 0.028f * h * 1.4f, center = o(0.28f, 0.12f), style = Stroke(stroke(up)))
        drawLine(color(up), o(0.66f, 0.15f), o(0.66f, 0.20f), strokeWidth = 3f)

        // 2. Chest station: chest bar at shoulder height in front of the seat back.
        val ch = Pr3000Station.CHEST
        drawLine(color(ch), o(0.30f, 0.40f), o(0.56f, 0.40f), strokeWidth = stroke(ch) + 2f)
        drawCircle(color(ch), radius = 10f, center = o(0.56f, 0.40f))

        // 3. Seat: seat back and seat pad on its post.
        val se = Pr3000Station.SEAT
        drawRoundRect(color(se), topLeft = o(0.39f, 0.36f), size = Size(0.04f * w, 0.28f * h), cornerRadius = CornerRadius(8f, 8f), style = if (se == selected) androidx.compose.ui.graphics.drawscope.Fill else Stroke(4f))
        drawRoundRect(color(se), topLeft = o(0.40f, 0.62f), size = Size(0.26f * w, 0.05f * h), cornerRadius = CornerRadius(8f, 8f), style = if (se == selected) androidx.compose.ui.graphics.drawscope.Fill else Stroke(4f))
        drawLine(base, o(0.53f, 0.67f), o(0.53f, 0.90f), strokeWidth = 6f)

        // 4. Leg attachment: arm with two roller pads at the front of the seat.
        val lg = Pr3000Station.LEG_ATTACHMENT
        drawLine(color(lg), o(0.66f, 0.65f), o(0.76f, 0.84f), strokeWidth = stroke(lg))
        drawCircle(color(lg), radius = 0.035f * h * 1.4f, center = o(0.72f, 0.74f), style = Stroke(stroke(lg)))
        drawCircle(color(lg), radius = 0.035f * h * 1.4f, center = o(0.78f, 0.86f), style = Stroke(stroke(lg)))

        // Numbered badges matching the station buttons.
        for (s in Pr3000Station.entries) {
            badge(measurer, stationNumber(s).toString(), o(badgeAt.getValue(s).x, badgeAt.getValue(s).y), if (s == selected) accent else base, scheme.surface)
        }
    }
}

private fun DrawScope.badge(measurer: androidx.compose.ui.text.TextMeasurer, text: String, center: Offset, fill: Color, textColor: Color) {
    val r = 22f
    drawCircle(fill, radius = r, center = center)
    val layout = measurer.measure(text, TextStyle(color = textColor, fontSize = 13.sp, fontWeight = FontWeight.Bold))
    drawText(layout, topLeft = Offset(center.x - layout.size.width / 2f, center.y - layout.size.height / 2f))
}
