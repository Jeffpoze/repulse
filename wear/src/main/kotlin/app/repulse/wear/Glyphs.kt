package app.repulse.wear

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
import androidx.compose.ui.graphics.drawscope.scale
import androidx.compose.ui.graphics.drawscope.translate
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp

/** Copy of the phone glyphs (no shared UI module yet). REPULSE own activity glyphs, drawn as thick rounded strokes on a 24-unit grid. */
internal enum class Glyph { WALK, RUN, CYCLE, PUSH_UP, WALL_PUSH_UP, MACHINE, CUSTOM, SUMMARY, WORKOUT, PROGRESS, PLAY, PAUSE, CLOSE, CHEVRON_UP, HEART, PLUS, BACK, CHECK, NEXT }

@Composable
internal fun GlyphIcon(glyph: Glyph, color: Color, size: Dp = 24.dp, modifier: Modifier = Modifier, phase: Float = 0f) {
    Canvas(modifier.size(size)) {
        if (phase != 0f) drawMoving(glyph, color, phase) else draw(glyph, color)
    }
}

/**
 * The workout figures in motion (same as the Apple Watch): [phase] goes 0…1 through one cycle.
 * The walker and runner face left so the motion streak trails behind them on the right.
 */
private fun DrawScope.drawMoving(glyph: Glyph, color: Color, phase: Float) {
    val u = size.minDimension / 24f
    val stroke = Stroke(width = 2.4f * u, cap = StrokeCap.Round, join = StrokeJoin.Round)
    val bold = Stroke(width = 3f * u, cap = StrokeCap.Round, join = StrokeJoin.Round)
    fun seg(x1: Float, y1: Float, x2: Float, y2: Float, st: Stroke = stroke) {
        drawLine(color, Offset(x1 * u, y1 * u), Offset(x2 * u, y2 * u), st.width, StrokeCap.Round)
    }
    fun head(x: Float, y: Float, r: Float = 2.2f) = drawCircle(color, r * u, Offset(x * u, y * u))
    fun streak(hipY: Float, offset: Float = 0f) {
        val p = (phase * 2 + offset) % 1f
        val x = 8.5f - 5f * p
        val len = 3.5f * (1 - p)
        drawLine(color.copy(alpha = color.alpha * (1 - p)), Offset((x - len) * u, hipY * u), Offset(x * u, hipY * u), 1.8f * u, StrokeCap.Round)
    }
    val swing = kotlin.math.sin(phase * 2 * Math.PI).toFloat()
    val dip = ((1 - kotlin.math.cos(phase * 2 * Math.PI)) / 2).toFloat()
    when (glyph) {
        Glyph.WALK, Glyph.RUN, Glyph.WORKOUT -> scale(-1f, 1f) {
            if (glyph == Glyph.WALK) {
                val bob = 0.6f * kotlin.math.abs(swing)
                head(13.5f, 4.3f - bob, 2.4f)
                seg(13f, 8.5f - bob, 12f, 13.8f - bob, bold)
                seg(12.8f, 10f - bob, 12.8f + 3.2f * swing, 13f - bob, bold); seg(12.8f, 10f - bob, 12.8f - 3.2f * swing, 13f - bob, bold)
                seg(12f, 13.8f - bob, 12f + 3.6f * swing, 20f, bold); seg(12f, 13.8f - bob, 12f - 3.6f * swing, 20f, bold)
                streak(13f - bob)
            } else {
                val bob = 0.8f * kotlin.math.abs(swing)
                head(15f, 4.5f - bob)
                seg(13.5f, 8.5f - bob, 10.5f, 13.5f - bob)
                seg(13f, 10f - bob, 13f + 4f * swing, 11.5f - bob); seg(13f, 10f - bob, 13f - 4f * swing, 9.5f - bob)
                val ka = 10.5f + 4.5f * swing; val kb = 10.5f - 4.5f * swing
                seg(10.5f, 13.5f - bob, ka, 16.5f); seg(ka, 16.5f, ka - 2f, 20.5f)
                seg(10.5f, 13.5f - bob, kb, 16.5f); seg(kb, 16.5f, kb - 2f, 20.5f)
                streak(12.5f - bob); streak(9.5f - bob, 0.5f)
            }
        }
        Glyph.CYCLE -> {
            draw(Glyph.CYCLE, color)
            val a = phase * 2 * Math.PI
            val dx = (kotlin.math.cos(a) * 2.6).toFloat(); val dy = (kotlin.math.sin(a) * 2.6).toFloat()
            seg(12f - dx, 16.4f - dy, 12f + dx, 16.4f + dy)
        }
        Glyph.PUSH_UP -> {
            val d = 3f * dip
            head(19.4f, 9.6f + d, 2f)
            seg(17.2f, 11.2f + d, 3.4f, 15.6f); seg(15.6f, 11.8f + d, 15.4f, 18f); seg(2.4f, 20f, 21.6f, 20f)
        }
        Glyph.WALL_PUSH_UP -> {
            val d = 2.5f * dip
            seg(20.5f, 2.5f, 20.5f, 21.5f); head(14.6f + d, 5.4f, 2f)
            seg(13.6f + d, 8f, 8.4f, 20.8f); seg(13.2f + d, 9.4f, 20.2f, 9.6f); seg(2.6f, 21.5f, 20.5f, 21.5f)
        }
        Glyph.MACHINE -> {
            seg(5f, 21f, 5f, 3f); seg(5f, 3f, 18f, 3f); seg(18f, 3f, 18f, 7f)
            val rod = Path().apply { moveTo(3f * u, 20f * u); quadraticTo((1f + 4f * dip) * u, 11f * u, (6.6f + 2.5f * dip) * u, (4.6f + 2f * dip) * u) }
            drawPath(rod, color, style = stroke)
            seg(9f, 15f, 17f, 15f); seg(13f, 15f, 13f, 21f); seg(2f, 21f, 22f, 21f)
        }
        Glyph.CUSTOM -> translate(0f, -3f * dip * u) { draw(Glyph.CUSTOM, color) }
        else -> draw(glyph, color)
    }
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
        Glyph.CHECK -> line(5f to 12.5f, 10f to 17.5f, 19f to 6.5f)
        Glyph.NEXT -> { line(5f to 5f, 12f to 12f, 5f to 19f); line(13f to 5f, 20f to 12f, 13f to 19f) }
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
