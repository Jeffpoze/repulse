package app.repulse.mobile.ui

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.layout.size
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.StrokeJoin
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp

/** REPULSE's own activity and tab glyphs, drawn as thick rounded strokes on a 24-unit grid. */
enum class Glyph { WALK, RUN, CYCLE, PUSH_UP, WALL_PUSH_UP, MACHINE, CUSTOM, SUMMARY, WORKOUT, PROGRESS, PLAY, PAUSE, CLOSE, CHEVRON_UP, HEART, PLUS, BACK, MINUS, STAR, FLAME, BOLT, CALENDAR, TROPHY, CHECK, SPARKLE }

@Composable
fun GlyphIcon(glyph: Glyph, color: Color, size: Dp = 24.dp, modifier: Modifier = Modifier) {
    Canvas(modifier.size(size)) { draw(glyph, color) }
}

private fun DrawScope.draw(glyph: Glyph, color: Color) {
    val u = size.minDimension / 24f
    fun p(x: Float, y: Float) = Offset(x * u, y * u)
    val stroke = Stroke(width = 2.4f * u, cap = StrokeCap.Round, join = StrokeJoin.Round)
    fun line(vararg pts: Pair<Float, Float>) {
        val path = Path().apply {
            moveTo(pts[0].first * u, pts[0].second * u)
            for (i in 1 until pts.size) lineTo(pts[i].first * u, pts[i].second * u)
        }
        drawPath(path, color, style = stroke)
    }
    fun head(x: Float, y: Float, r: Float = 2.2f) = drawCircle(color, r * u, p(x, y))

    when (glyph) {
        Glyph.WALK -> {
            head(13f, 3.6f)
            line(12.6f to 7.5f, 11.2f to 14f)
            line(12.4f to 9f, 15.5f to 12f, 17.5f to 12.4f)
            line(12.2f to 8.6f, 8.8f to 11.6f)
            line(11.2f to 14f, 14.4f to 17.6f, 14.2f to 21.5f)
            line(11.2f to 14f, 9.6f to 18f, 6.8f to 21.4f)
        }
        Glyph.RUN -> {
            head(15f, 3.6f)
            line(14f to 7.6f, 11.4f to 13.4f)
            line(13.6f to 8.6f, 17.6f to 11f, 20f to 9.4f)
            line(13.4f to 8.4f, 9.2f to 9.2f, 7f to 12f)
            line(11.4f to 13.4f, 15.4f to 16.2f, 13.8f to 21.4f)
            line(11.4f to 13.4f, 8.6f to 17.4f, 4.4f to 17.8f)
        }
        Glyph.CYCLE -> {
            drawCircle(color, 4.4f * u, p(6f, 16.4f), style = stroke)
            drawCircle(color, 4.4f * u, p(18f, 16.4f), style = stroke)
            head(15.6f, 4f)
            line(6f to 16.4f, 10.4f to 10.2f, 14.6f to 10.4f, 18f to 16.4f)
            line(10.4f to 10.2f, 13f to 7.4f, 16.6f to 9.4f)
        }
        Glyph.PUSH_UP -> {
            head(19.4f, 9.6f, 2f)
            line(17.2f to 11.2f, 3.4f to 15.6f)
            line(15.6f to 11.8f, 15.4f to 18f)
            line(2.4f to 20f, 21.6f to 20f)
        }
        Glyph.WALL_PUSH_UP -> {
            line(20.5f to 2.5f, 20.5f to 21.5f)
            head(14.6f, 5.4f, 2f)
            line(13.6f to 8f, 8.4f to 20.8f)
            line(13.2f to 9.4f, 17.6f to 11f, 20.2f to 9.6f)
            line(2.6f to 21.5f, 20.5f to 21.5f)
        }
        Glyph.MACHINE -> {
            // Rod tower with a bent rod and a seat: our PR3000 shorthand.
            line(5f to 21f, 5f to 3f, 18f to 3f)
            line(18f to 3f, 18f to 7f)
            val rod = Path().apply { moveTo(3f * u, 20f * u); quadraticTo(1f * u, 11f * u, 6.6f * u, 4.6f * u) }
            drawPath(rod, color, style = stroke)
            line(9f to 15f, 17f to 15f)
            line(13f to 15f, 13f to 21f)
            line(2f to 21f, 22f to 21f)
        }
        Glyph.CUSTOM -> {
            line(4f to 9f, 4f to 15f); line(7f to 7f, 7f to 17f)
            line(7f to 12f, 17f to 12f)
            line(17f to 7f, 17f to 17f); line(20f to 9f, 20f to 15f)
        }
        Glyph.SUMMARY -> {
            drawCircle(color, 9.6f * u, p(12f, 12f), style = stroke)
            drawCircle(color, 5.8f * u, p(12f, 12f), style = stroke)
            drawCircle(color, 2f * u, p(12f, 12f))
        }
        Glyph.WORKOUT -> draw(Glyph.RUN, color)
        Glyph.PROGRESS -> {
            line(5f to 20f, 5f to 13f); line(12f to 20f, 12f to 6f); line(19f to 20f, 19f to 10f)
        }
        Glyph.PLAY -> {
            val tri = Path().apply { moveTo(8f * u, 5f * u); lineTo(19.5f * u, 12f * u); lineTo(8f * u, 19f * u); close() }
            drawPath(tri, color)
            drawPath(tri, color, style = Stroke(2f * u, join = StrokeJoin.Round))
        }
        Glyph.PAUSE -> {
            drawRoundRect(color, p(6.5f, 5f), androidx.compose.ui.geometry.Size(3.8f * u, 14f * u), androidx.compose.ui.geometry.CornerRadius(1.2f * u))
            drawRoundRect(color, p(13.7f, 5f), androidx.compose.ui.geometry.Size(3.8f * u, 14f * u), androidx.compose.ui.geometry.CornerRadius(1.2f * u))
        }
        Glyph.CLOSE -> { line(6f to 6f, 18f to 18f); line(18f to 6f, 6f to 18f) }
        Glyph.CHEVRON_UP -> line(6f to 15f, 12f to 9f, 18f to 15f)
        Glyph.BACK -> line(15f to 5f, 8f to 12f, 15f to 19f)
        Glyph.PLUS -> { line(12f to 5f, 12f to 19f); line(5f to 12f, 19f to 12f) }
        Glyph.MINUS -> line(5f to 12f, 19f to 12f)
        Glyph.CHECK -> line(5f to 12.5f, 10f to 17.5f, 19f to 7f)
        Glyph.SPARKLE -> {
            // A big four-point star with a small one: the usual "AI" mark.
            fun star(cx: Float, cy: Float, r: Float) = Path().apply {
                moveTo(cx * u, (cy - r) * u)
                quadraticTo(cx * u, cy * u, (cx + r) * u, cy * u)
                quadraticTo(cx * u, cy * u, cx * u, (cy + r) * u)
                quadraticTo(cx * u, cy * u, (cx - r) * u, cy * u)
                quadraticTo(cx * u, cy * u, cx * u, (cy - r) * u)
                close()
            }
            drawPath(star(10.5f, 13f, 8f), color)
            drawPath(star(18.5f, 5.5f, 3.5f), color)
        }
        Glyph.STAR -> line(12f to 4f, 14.4f to 9.5f, 20f to 9.8f, 15.6f to 13.6f, 17f to 19.5f, 12f to 16.3f, 7f to 19.5f, 8.4f to 13.6f, 4f to 9.8f, 9.6f to 9.5f, 12f to 4f)
        Glyph.FLAME -> line(12f to 20f, 7.5f to 16f, 8f to 11f, 11f to 7.5f, 12f to 4f, 14f to 9f, 16.5f to 11f, 16.5f to 16f, 12f to 20f)
        Glyph.BOLT -> line(13.5f to 4f, 7f to 13f, 12f to 13f, 10.5f to 20f, 17f to 11f, 12f to 11f, 13.5f to 4f)
        Glyph.CALENDAR -> { line(5f to 7f, 19f to 7f, 19f to 19f, 5f to 19f, 5f to 7f); line(5f to 11f, 19f to 11f); line(9f to 4.5f, 9f to 8.5f); line(15f to 4.5f, 15f to 8.5f) }
        Glyph.TROPHY -> { line(8f to 5f, 16f to 5f, 16f to 10f, 12f to 14f, 8f to 10f, 8f to 5f); line(12f to 14f, 12f to 18f); line(8.5f to 19f, 15.5f to 19f); line(8f to 7f, 5f to 7f, 5f to 9f, 8f to 11f); line(16f to 7f, 19f to 7f, 19f to 9f, 16f to 11f) }
        Glyph.HEART -> {
            val heart = Path().apply {
                moveTo(12f * u, 20f * u)
                cubicTo(3f * u, 14f * u, 2f * u, 8f * u, 6.5f * u, 5.6f * u)
                cubicTo(9f * u, 4.4f * u, 11f * u, 5.6f * u, 12f * u, 7.6f * u)
                cubicTo(13f * u, 5.6f * u, 15f * u, 4.4f * u, 17.5f * u, 5.6f * u)
                cubicTo(22f * u, 8f * u, 21f * u, 14f * u, 12f * u, 20f * u)
                close()
            }
            drawPath(heart, color)
        }
    }
}
