package app.repulse.mobile.ui

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import app.repulse.core.activity.Achievement
import app.repulse.core.activity.BadgeColor
import app.repulse.core.activity.BadgeIcon
import java.time.ZoneId
import java.time.format.DateTimeFormatter
import kotlin.math.cos
import kotlin.math.sin

private fun BadgeColor.light(): Color = when (this) {
    BadgeColor.GOLD -> Color(0xFFFFD36B)
    BadgeColor.ORANGE -> Color(0xFFFF9A4D)
    BadgeColor.PINK -> Color(0xFFFF6F91)
    BadgeColor.GREEN -> Color(0xFF8BE36B)
    BadgeColor.BLUE -> Color(0xFF6BB6FF)
    BadgeColor.PURPLE -> Color(0xFFB88CFF)
    BadgeColor.MINT -> Color(0xFF7FF0C8)
}

private fun BadgeColor.dark(): Color = when (this) {
    BadgeColor.GOLD -> Color(0xFFC98A12)
    BadgeColor.ORANGE -> Color(0xFFE2571B)
    BadgeColor.PINK -> Color(0xFFD62A5B)
    BadgeColor.GREEN -> Color(0xFF3FA33A)
    BadgeColor.BLUE -> Color(0xFF2F6FE0)
    BadgeColor.PURPLE -> Color(0xFF7446D6)
    BadgeColor.MINT -> Color(0xFF1FAE82)
}

private fun BadgeIcon.glyph(): Glyph = when (this) {
    BadgeIcon.STAR -> Glyph.STAR
    BadgeIcon.FLAME -> Glyph.FLAME
    BadgeIcon.BOLT -> Glyph.BOLT
    BadgeIcon.CALENDAR -> Glyph.CALENDAR
    BadgeIcon.TROPHY -> Glyph.TROPHY
    BadgeIcon.HEART -> Glyph.HEART
    BadgeIcon.MACHINE -> Glyph.MACHINE
    BadgeIcon.WALK -> Glyph.WALK
    BadgeIcon.CHECK -> Glyph.CHECK
}

/** A hexagonal badge: coloured with its icon when unlocked, grey with "?" when locked. */
@Composable
internal fun HexBadge(a: Achievement, size: Dp) {
    val unlocked = a.unlocked
    val light = if (unlocked) a.badge.color.light() else Color(0xFF6E7378)
    val dark = if (unlocked) a.badge.color.dark() else Color(0xFF3A3E42)
    Box(Modifier.size(size), contentAlignment = Alignment.Center) {
        Canvas(Modifier.size(size)) {
            fun hex(r: Float) = Path().apply {
                for (i in 0 until 6) {
                    val angle = Math.toRadians(-90.0 + i * 60.0)
                    val p = Offset(center.x + r * cos(angle).toFloat(), center.y + r * sin(angle).toFloat())
                    if (i == 0) moveTo(p.x, p.y) else lineTo(p.x, p.y)
                }
                close()
            }
            val r = this.size.minDimension / 2f
            drawPath(hex(r), Brush.verticalGradient(listOf(light, dark)))
            drawPath(hex(r * 0.84f), Color.White.copy(alpha = if (unlocked) .35f else .15f), style = Stroke(r * 0.05f))
        }
        if (unlocked) GlyphIcon(a.badge.icon.glyph(), Color.White, size * 0.42f)
        else Text("?", color = Color.White.copy(alpha = .8f), fontSize = (size.value * 0.36f).sp, fontWeight = FontWeight.Black)
    }
}

private fun date(i: java.time.Instant) = i.atZone(ZoneId.systemDefault()).format(DateTimeFormatter.ofPattern("d MMM yyyy"))

/** "Unlocked", "Earned 3×", or "Locked". */
private fun status(a: Achievement): String = when {
    a.earned == null -> "Locked"
    a.badge.repeatable && a.earned!!.times > 1 -> "Earned ${a.earned!!.times}×"
    else -> "Unlocked"
}

/** The Achievements tab: how many you have, then every badge in a three-column grid. */
@Composable
internal fun AchievementsGrid(list: List<Achievement>) {
    var open by remember { mutableStateOf<Achievement?>(null) }
    val unlocked = list.count { it.unlocked }
    Text("My Achievements", style = MaterialTheme.typography.headlineSmall, fontWeight = FontWeight.Bold)
    Text("You have $unlocked of ${list.size} badges so far", color = MaterialTheme.colorScheme.onSurfaceVariant)
    // Earned first (most recent first), then locked ones in catalog order.
    val ordered = list.filter { it.unlocked }.sortedByDescending { it.earned!!.latest } + list.filter { !it.unlocked }
    ordered.chunked(3).forEach { row ->
        Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(10.dp)) {
            row.forEach { a -> BadgeCard(a, Modifier.weight(1f)) { open = a } }
            repeat(3 - row.size) { Spacer(Modifier.weight(1f)) }
        }
    }
    open?.let { AchievementDetail(it) { open = null } }
}

@Composable
private fun BadgeCard(a: Achievement, modifier: Modifier = Modifier, onClick: () -> Unit) {
    val scheme = MaterialTheme.colorScheme
    Column(
        modifier.clip(RoundedCornerShape(22.dp)).background(scheme.surfaceContainer)
            .pressable(onClick = onClick)
            .clearAndSetSemantics { contentDescription = "${a.badge.title}, ${status(a)}" }
            .padding(vertical = 14.dp, horizontal = 6.dp),
        horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.spacedBy(6.dp),
    ) {
        HexBadge(a, 62.dp)
        Text(a.badge.title, style = MaterialTheme.typography.labelLarge, fontWeight = FontWeight.Bold, textAlign = TextAlign.Center, maxLines = 2, overflow = TextOverflow.Ellipsis)
        Text(status(a), style = MaterialTheme.typography.labelSmall, color = if (a.unlocked) scheme.primary else scheme.onSurfaceVariant)
    }
}

/** A badge up close: when you earned it (and how often), what it's for, or how close you are. */
@Composable
internal fun AchievementDetail(a: Achievement, onDismiss: () -> Unit) {
    val scheme = MaterialTheme.colorScheme
    AlertDialog(
        onDismissRequest = onDismiss,
        confirmButton = { TextButton(onClick = onDismiss) { Text("Close") } },
        text = {
            Column(Modifier.fillMaxWidth(), horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.spacedBy(10.dp)) {
                HexBadge(a, 140.dp)
                a.earned?.let { e ->
                    Text(
                        if (e.times > 1) "Earned ${e.times} times · most recent ${date(e.latest)}" else "Earned ${date(e.first)}",
                        style = MaterialTheme.typography.labelLarge, color = scheme.primary,
                    )
                }
                Text(a.badge.title, style = MaterialTheme.typography.headlineSmall, fontWeight = FontWeight.Bold, textAlign = TextAlign.Center)
                Text(a.badge.description, textAlign = TextAlign.Center, color = scheme.onSurfaceVariant)
                a.progress?.let { Text(it, style = MaterialTheme.typography.titleSmall, textAlign = TextAlign.Center) }
            }
        },
    )
}

/** A horizontal row of badges with names, e.g. "Earned in this workout" or Summary's Awards. */
@Composable
internal fun BadgeRow(list: List<Achievement>) {
    var open by remember { mutableStateOf<Achievement?>(null) }
    Row(Modifier.fillMaxWidth().horizontalScroll(rememberScrollState()), horizontalArrangement = Arrangement.spacedBy(14.dp)) {
        list.forEach { a ->
            Column(
                Modifier.width(96.dp).pressable { open = a }.clearAndSetSemantics { contentDescription = "${a.badge.title}, ${status(a)}" },
                horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.spacedBy(6.dp),
            ) {
                HexBadge(a, 72.dp)
                Text(a.badge.title, style = MaterialTheme.typography.labelMedium, textAlign = TextAlign.Center, maxLines = 2, overflow = TextOverflow.Ellipsis)
                a.earned?.let { Text(date(it.latest), style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.onSurfaceVariant) }
            }
        }
    }
    open?.let { AchievementDetail(it) { open = null } }
}

/** Shown when a finished workout earned badges: the badges with a short congratulation. */
@Composable
internal fun CelebrationDialog(earned: List<Achievement>, onDismiss: () -> Unit) {
    AlertDialog(
        onDismissRequest = onDismiss,
        confirmButton = { Button(onClick = onDismiss) { Text("Nice!") } },
        title = { Text(if (earned.size == 1) "New achievement!" else "${earned.size} new achievements!", textAlign = TextAlign.Center, modifier = Modifier.fillMaxWidth()) },
        text = {
            Column(Modifier.fillMaxWidth(), horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.spacedBy(12.dp)) {
                if (earned.size == 1) {
                    val a = earned.first()
                    HexBadge(a, 130.dp)
                    Text(a.badge.title, style = MaterialTheme.typography.headlineSmall, fontWeight = FontWeight.Bold, textAlign = TextAlign.Center)
                    Text(a.badge.description, textAlign = TextAlign.Center, color = MaterialTheme.colorScheme.onSurfaceVariant)
                } else {
                    BadgeRow(earned)
                }
            }
        },
    )
}
