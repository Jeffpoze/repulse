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
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp

/** Copy of the phone glyphs (no shared UI module yet). REPULSE own activity glyphs, drawn as thick rounded strokes on a 24-unit grid. */
internal enum class Glyph { WALK, RUN, CYCLE, PUSH_UP, WALL_PUSH_UP, MACHINE, CUSTOM, SUMMARY, WORKOUT, PROGRESS, PLAY, PAUSE, CLOSE, CHEVRON_UP, HEART, PLUS, BACK, CHECK, NEXT }

@Composable
internal fun GlyphIcon(glyph: Glyph, color: Color, size: Dp = 24.dp, modifier: Modifier = Modifier, phase: Float = 0f) {
    Canvas(modifier.size(size)) {
        when {
            glyph == Glyph.WALK || glyph == Glyph.RUN || glyph == Glyph.WORKOUT || glyph == Glyph.CYCLE || glyph == Glyph.CUSTOM -> drawFigure(glyph, color, phase)
            phase != 0f -> drawMoving(glyph, color, phase)
            else -> draw(glyph, color)
        }
    }
}

/**
 * Push-ups, wall push-ups and the Power Rod in motion: [phase] goes 0…1 through one cycle.
 */
private fun DrawScope.drawMoving(glyph: Glyph, color: Color, phase: Float) {
    val u = size.minDimension / 24f
    val stroke = Stroke(width = 2.4f * u, cap = StrokeCap.Round, join = StrokeJoin.Round)
    fun seg(x1: Float, y1: Float, x2: Float, y2: Float, st: Stroke = stroke) {
        drawLine(color, Offset(x1 * u, y1 * u), Offset(x2 * u, y2 * u), st.width, StrokeCap.Round)
    }
    fun head(x: Float, y: Float, r: Float = 2.2f) = drawCircle(color, r * u, Offset(x * u, y * u))
    val dip = ((1 - kotlin.math.cos(phase * 2 * Math.PI)) / 2).toFloat()
    when (glyph) {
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
        else -> draw(glyph, color)
    }
}

/**
 * The walker, runner, cyclist and barbell athlete, the same drawing as the Apple Watch app
 * (WatchDesign.swift): jointed arms and legs, speed dashes behind, pedalling with spinning
 * wheels, a press overhead. [phase] 0…1 through one cycle; 0 is the still pose.
 */
private fun DrawScope.drawFigure(glyph: Glyph, color: Color, phase: Float) {
    val u = size.minDimension / 24f
    val stroke = 2.3f * u
    val limb = 2.25f * u
    val arm = 1.95f * u
    val torso = 3.7f * u
    fun seg(a: Offset, b: Offset, width: Float = stroke, tint: Color = color) =
        drawLine(tint, Offset(a.x * u, a.y * u), Offset(b.x * u, b.y * u), width, StrokeCap.Round)
    fun head(x: Float, y: Float, r: Float = 2.15f) = drawCircle(color, r * u, Offset(x * u, y * u))
    fun dim(a: Float) = color.copy(alpha = color.alpha * a)
    /** A point along a bone: 0° points straight down (+y), +° swings right (+x). */
    fun bone(from: Offset, length: Float, deg: Float): Offset {
        val r = Math.toRadians(deg.toDouble())
        return Offset(from.x + length * kotlin.math.sin(r).toFloat(), from.y + length * kotlin.math.cos(r).toFloat())
    }
    /** Two-bone IK: the knee between hip and pedal, bent forward and up. */
    fun solveKnee(hip: Offset, pedal: Offset, thigh: Float, shin: Float): Offset {
        val dx = pedal.x - hip.x; val dy = pedal.y - hip.y
        val dist = kotlin.math.hypot(dx, dy).coerceIn(kotlin.math.abs(thigh - shin) + 0.05f, thigh + shin - 0.05f)
        val cosA = ((thigh * thigh + dist * dist - shin * shin) / (2 * thigh * dist)).coerceIn(-1f, 1f)
        val angle = kotlin.math.atan2(dy, dx) - kotlin.math.acos(cosA)
        return Offset(hip.x + thigh * kotlin.math.cos(angle), hip.y + thigh * kotlin.math.sin(angle))
    }
    /** Workout's speed dash behind the figure: slides back and shrinks to a dot. */
    fun motionDash(y: Float, startX: Float = 7.6f, travel: Float = 3.8f, maxLen: Float = 3f, offset: Float = 0f) {
        val p = (phase * 2 + offset) % 1f
        val rightX = startX - travel * p
        val len = kotlin.math.max(0.35f, maxLen * (1 - p * 0.88f))
        seg(Offset(rightX - len, y), Offset(rightX, y), 1.75f * u, dim(kotlin.math.max(0.15f, 1 - p * 0.85f)))
    }
    val twoPi = (2 * Math.PI).toFloat()
    when (glyph) {
        Glyph.WALK -> {
            val pose = if (phase == 0f) 0.23f else phase
            val theta = pose * twoPi
            val bob = 0.55f * kotlin.math.abs(kotlin.math.sin(theta))
            val shoulder = Offset(12.6f, 8.3f - bob); val hip = Offset(11.9f, 13.2f - bob)
            fun leg(angle: Float, tint: Color) {
                val s = kotlin.math.sin(angle); val c = kotlin.math.cos(angle)
                val thighDeg = 27 * s
                val kneeBend = 26 * kotlin.math.max(0f, c) + 10 * kotlin.math.max(0f, -s)
                val knee = bone(hip, 4.1f, thighDeg); val ankle = bone(knee, 4.1f, thighDeg - kneeBend)
                seg(hip, knee, limb, tint); seg(knee, ankle, limb, tint)
            }
            fun armOf(angle: Float, tint: Color) {
                val s = kotlin.math.sin(angle)
                val upperDeg = 28 * s; val elbowBend = 18 + 20 * kotlin.math.max(0f, s)
                val elbow = bone(shoulder, 2.75f, upperDeg); val hand = bone(elbow, 2.55f, upperDeg + elbowBend)
                seg(shoulder, elbow, arm, tint); seg(elbow, hand, arm, tint)
            }
            if (phase != 0f) motionDash(14.3f - bob * 0.4f)
            armOf(theta, dim(0.68f)); leg(theta + Math.PI.toFloat(), dim(0.68f))
            head(13.2f, 4.4f - bob, 2.15f); seg(shoulder, hip, torso)
            leg(theta, color); armOf(theta + Math.PI.toFloat(), color)
        }
        Glyph.RUN, Glyph.WORKOUT -> {
            val pose = if (phase == 0f) 0.24f else phase
            val theta = pose * twoPi
            val bob = 1.1f * Math.pow(kotlin.math.abs(kotlin.math.sin(theta)).toDouble(), 1.4).toFloat()
            val shoulder = Offset(13.5f, 8.2f - bob); val hip = Offset(11.1f, 13f - bob)
            fun leg(angle: Float, tint: Color) {
                val s = kotlin.math.sin(angle); val c = kotlin.math.cos(angle)
                val thighDeg = 46 * s + 8
                val kneeBend = 12 + 56 * kotlin.math.max(0f, c) + 28 * kotlin.math.max(0f, -s)
                val knee = bone(hip, 4.2f, thighDeg); val ankle = bone(knee, 4f, thighDeg - kneeBend)
                seg(hip, knee, limb, tint); seg(knee, ankle, limb, tint)
            }
            fun armOf(angle: Float, tint: Color) {
                val s = kotlin.math.sin(angle)
                val upperDeg = 44 * s - 6; val elbowBend = 74 + 20 * kotlin.math.max(0f, s)
                val elbow = bone(shoulder, 2.8f, upperDeg); val hand = bone(elbow, 2.6f, upperDeg + elbowBend)
                seg(shoulder, elbow, arm, tint); seg(elbow, hand, arm, tint)
            }
            if (phase != 0f) {
                motionDash(13.8f - bob * 0.4f, 7.4f, 4.2f, 3.4f, 0f)
                motionDash(9.4f - bob * 0.4f, 8.4f, 4f, 2.8f, 0.5f)
            }
            armOf(theta, dim(0.65f)); leg(theta + Math.PI.toFloat(), dim(0.65f))
            head(14.5f, 4.4f - bob, 2.1f); seg(shoulder, hip, torso)
            leg(theta, color); armOf(theta + Math.PI.toFloat(), color)
        }
        Glyph.CYCLE -> {
            val pose = if (phase == 0f) 0.12f else phase
            val crankAngle = pose * twoPi; val wheelAngle = pose * 2 * twoPi
            val rearHub = Offset(6.2f, 16.9f); val frontHub = Offset(17.8f, 16.9f); val crank = Offset(11.4f, 16.9f)
            val wheelR = 3.55f; val bike = 1.75f * u; val spoke = 1.05f * u
            fun wheel(c: Offset) {
                drawCircle(color, wheelR * u, Offset(c.x * u, c.y * u), style = Stroke(bike))
                val r = wheelR - 0.55f
                for (i in 0 until 2) {
                    val a = wheelAngle + i * (Math.PI / 2).toFloat()
                    val dx = kotlin.math.cos(a) * r; val dy = kotlin.math.sin(a) * r
                    seg(Offset(c.x - dx, c.y - dy), Offset(c.x + dx, c.y + dy), spoke, dim(0.45f))
                }
            }
            if (phase != 0f) motionDash(12.8f, 5f, 2.8f, 2.5f, 0f)
            wheel(rearHub); wheel(frontHub)
            val stem = Offset(15.6f, 11f); val bar = Offset(17.4f, 10.7f); val hip = Offset(9.6f, 11.1f); val shoulder = Offset(13.7f, 8.1f)
            seg(rearHub, crank, bike, dim(0.65f)); seg(frontHub, stem, bike, dim(0.8f)); seg(stem, bar, bike, dim(0.9f))
            val crankR = 2.25f
            val pFront = Offset(crank.x + kotlin.math.cos(crankAngle) * crankR, crank.y + kotlin.math.sin(crankAngle) * crankR)
            val pBack = Offset(crank.x - kotlin.math.cos(crankAngle) * crankR, crank.y - kotlin.math.sin(crankAngle) * crankR)
            val backKnee = solveKnee(hip, pBack, 4.35f, 4.35f)
            seg(hip, backKnee, arm, dim(0.55f)); seg(backKnee, pBack, arm, dim(0.55f))
            head(15.2f, 5.1f, 2f)
            seg(hip, shoulder, 3.3f * u)
            val elbow = Offset(15f, 10.1f)
            seg(shoulder, elbow, arm); seg(elbow, bar, arm)
            val frontKnee = solveKnee(hip, pFront, 4.35f, 4.35f)
            seg(hip, frontKnee, limb); seg(frontKnee, pFront, limb)
            seg(crank, pFront, spoke, dim(0.75f))
        }
        Glyph.CUSTOM -> {
            val pose = if (phase == 0f) 0.38f else phase
            val lift = (1 - kotlin.math.cos(pose * twoPi)) / 2
            val kneeDip = 0.85f * (1 - lift)
            val headY = 6.8f + kneeDip * 0.55f; val shoulderY = 10.1f + kneeDip * 0.65f; val hipY = 14.4f + kneeDip * 0.85f
            val handY = 9.4f + kneeDip * 0.5f - 5.9f * lift
            val handDX = 4.6f - 0.5f * lift; val elbowX = 5.4f - 1.5f * lift; val elbowY = 12.1f + kneeDip * 0.5f - 5.5f * lift
            val lHip = Offset(10.9f, hipY); val rHip = Offset(13.1f, hipY)
            val lKnee = Offset(9.7f - 0.3f * kneeDip, 17.5f + kneeDip * 0.35f); val rKnee = Offset(14.3f + 0.3f * kneeDip, 17.5f + kneeDip * 0.35f)
            seg(lHip, lKnee, limb); seg(lKnee, Offset(9.4f, 20.6f), limb)
            seg(rHip, rKnee, limb); seg(rKnee, Offset(14.6f, 20.6f), limb)
            head(12f, headY, 1.95f)
            seg(Offset(12f, shoulderY), Offset(12f, hipY), torso)
            val lShoulder = Offset(9.9f, shoulderY + 0.3f); val rShoulder = Offset(14.1f, shoulderY + 0.3f)
            val lElbow = Offset(12f - elbowX, elbowY); val rElbow = Offset(12f + elbowX, elbowY)
            val lHand = Offset(12f - handDX, handY); val rHand = Offset(12f + handDX, handY)
            seg(lShoulder, lElbow, arm); seg(lElbow, lHand, arm)
            seg(rShoulder, rElbow, arm); seg(rElbow, rHand, arm)
            seg(Offset(4.2f, handY), Offset(19.8f, handY), 1.65f * u)
            seg(Offset(5.5f, handY - 2.1f), Offset(5.5f, handY + 2.1f), 2.1f * u)
            seg(Offset(18.5f, handY - 2.1f), Offset(18.5f, handY + 2.1f), 2.1f * u)
            if (phase != 0f && lift > 0.78f) {
                val a = (lift - 0.78f) / 0.22f * 0.85f
                seg(Offset(5.5f, handY - 3.6f), Offset(5.5f, handY - 4.4f), 1.3f * u, dim(a))
                seg(Offset(18.5f, handY - 3.6f), Offset(18.5f, handY - 4.4f), 1.3f * u, dim(a))
            }
        }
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
