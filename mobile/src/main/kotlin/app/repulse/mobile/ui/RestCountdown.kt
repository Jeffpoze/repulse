package app.repulse.mobile.ui

import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.core.tween
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.scaleIn
import androidx.compose.animation.togetherWith
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.semantics.LiveRegionMode
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.liveRegion
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import app.repulse.core.model.SessionStatus
import app.repulse.core.workout.LiveWorkout
import app.repulse.core.workout.RestPolicy

/**
 * 5, 4, 3, 2, 1 filling the screen at the end of a rest. The phone ticks each second from the
 * workout service (so it also ticks with the app closed); this is the picture. Touches pass
 * through, so you can still end the rest or start the set.
 */
@Composable
internal fun RestCountdownOverlay() {
    val c = LocalContainer.current
    val active by c.active.collectAsStateWithLifecycle()
    val s = active?.takeIf { it.status == SessionStatus.ACTIVE }
    val rest = s?.rest ?: return
    val tick = rememberTicker(100)
    val left = RestPolicy.remainingMs(rest, c.clock).also { tick }
    val n = LiveWorkout.countdown(left) ?: return
    Box(
        Modifier.fillMaxSize().background(MaterialTheme.colorScheme.background.copy(alpha = .82f))
            .clearAndSetSemantics { contentDescription = "Rest ends in $n"; liveRegion = LiveRegionMode.Assertive },
        contentAlignment = Alignment.Center,
    ) {
        Column(horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.spacedBy(4.dp)) {
            Text("NEXT SET IN", style = MaterialTheme.typography.titleMedium, color = Palette.Lime)
            AnimatedContent(
                targetState = n,
                transitionSpec = { (scaleIn(tween(220), initialScale = 1.6f) + fadeIn(tween(160))) togetherWith fadeOut(tween(120)) },
                label = "countdown",
            ) { v ->
                Text("$v", style = NumberStyle.copy(fontSize = 200.sp), color = MaterialTheme.colorScheme.onBackground)
            }
        }
    }
}
