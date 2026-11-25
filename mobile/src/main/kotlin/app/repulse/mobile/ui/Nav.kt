package app.repulse.mobile.ui

import androidx.activity.compose.BackHandler
import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.core.tween
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.slideInHorizontally
import androidx.compose.animation.slideInVertically
import androidx.compose.animation.slideOutHorizontally
import androidx.compose.animation.slideOutVertically
import androidx.compose.animation.togetherWith
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.layout.windowInsetsTopHeight
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.statusBars
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.shadow
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.selected
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import app.repulse.core.model.RoutineId
import app.repulse.core.model.SessionId

/** Space to leave at the bottom of scrolling screens so the floating tab bar never hides content. */
// The bar is ~106dp tall (24 fade + 72 pill + 10 margin) above the system nav bar, plus breathing room.
val BOTTOM_BAR_SPACE = 124.dp

/** Minimal back-stack navigation. Routes are strings so the stack survives process death. */
class Navigator(private val get: () -> List<String>, private val set: (List<String>) -> Unit) {
    fun go(route: String) = set(get() + route)
    fun back() = set(get().dropLast(1).ifEmpty { listOf(Routes.HOME) })
    fun replace(route: String) = set(get().dropLast(1) + route)
    fun home() = set(listOf(Routes.HOME))
    /** Switch tabs: the tab becomes the only screen above Home. */
    fun tab(route: String) = set(if (route == Routes.HOME) listOf(Routes.HOME) else listOf(Routes.HOME, route))
}

object Routes {
    const val HOME = "home"
    const val WORKOUT_CHOICES = "workout-choices"
    const val NUTRIJOURNAL = "nutrijournal"
    const val BACKUP = "backup"
    const val HEALTH = "health"
    const val PROGRESS = "progress"
    const val PR3000 = "pr3000"
    const val WORKOUT = "workout"
    const val HISTORY = "history"
    const val EQUIPMENT = "equipment"
    const val ROUTINES = "routines"
    const val CATALOG = "catalog"
    const val SAVED_ROUTES = "saved-routes"
    const val PHONE_SYNC = "phone-sync"
    fun savedRoute(id: String) = "saved-route/$id"
    fun session(id: SessionId) = "session/${id.value}"
    fun routine(id: RoutineId) = "routine/${id.value}"
    const val NEW_ROUTINE = "routine/"
}

/** Screens that take over the whole display while you train. */
private fun immersive(route: String) = route == Routes.WORKOUT

@Composable
fun RepulseNav() {
    var stack by rememberSaveable { mutableStateOfList() }
    val nav = Navigator({ stack }, { stack = it })
    BackHandler(enabled = stack.size > 1) { nav.back() }
    val route = stack.last()
    // Celebrate badges a just-finished workout earned, wherever you are in the app.
    val container = LocalContainer.current
    val celebrate by container.celebration.collectAsStateWithLifecycle()
    if (celebrate.isNotEmpty()) CelebrationDialog(celebrate) { container.celebration.value = emptyList() }

    // Surface sets the default text colour for every screen (otherwise plain Text falls back to black).
    androidx.compose.material3.Surface(Modifier.fillMaxSize(), color = MaterialTheme.colorScheme.background, contentColor = MaterialTheme.colorScheme.onBackground) {
    Box(Modifier.fillMaxSize()) {
        AnimatedContent(
            targetState = stack,
            contentKey = { it.last() },
            transitionSpec = {
                val forward = targetState.size >= initialState.size
                val enter = slideInHorizontally(tween(320)) { w -> if (forward) w / 5 else -w / 5 } + fadeIn(tween(320))
                val exit = slideOutHorizontally(tween(260)) { w -> if (forward) -w / 8 else w / 8 } + fadeOut(tween(200))
                enter togetherWith exit
            },
            label = "screens",
        ) { s ->
            val r = s.last()
            when {
                r == Routes.HOME -> HomeScreen(nav)
                r == Routes.NUTRIJOURNAL -> JournalScreen(nav)
                r == Routes.BACKUP -> BackupScreen(nav)
                r == Routes.HEALTH -> HealthConnectScreen(nav)
                r == Routes.PROGRESS -> ProgressScreen(nav)
                r == Routes.PR3000 -> Pr3000Screen(nav)
                r == Routes.WORKOUT_CHOICES -> WorkoutChoices(nav)
                r == Routes.WORKOUT -> WorkoutScreen(nav)
                r == Routes.HISTORY -> HistoryScreen(nav)
                r.startsWith("session/") -> SessionDetailScreen(nav, SessionId(r.removePrefix("session/")))
                r == Routes.EQUIPMENT -> EquipmentScreen(nav)
                r == Routes.ROUTINES -> RoutinesScreen(nav)
                r.startsWith("routine/") -> RoutineEditScreen(nav, r.removePrefix("routine/").takeIf { it.isNotEmpty() }?.let { RoutineId(it) })
                r == Routes.CATALOG -> CatalogScreen(nav)
                r == Routes.SAVED_ROUTES -> SavedRoutesScreen(nav)
                r == Routes.PHONE_SYNC -> PhoneSyncScreen(nav)
                r.startsWith("saved-route/") -> SavedRouteScreen(nav, r.removePrefix("saved-route/"))
                else -> HomeScreen(nav)
            }
        }

        AnimatedVisibility(
            visible = !immersive(route),
            enter = slideInVertically { it } + fadeIn(),
            exit = slideOutVertically { it } + fadeOut(),
            modifier = Modifier.align(Alignment.BottomCenter),
        ) {
            FloatingTabBar(route, nav)
        }

        // Black strip behind the status bar so scrolled content never runs under the clock.
        Box(
            Modifier.align(Alignment.TopCenter).fillMaxWidth()
                .windowInsetsTopHeight(WindowInsets.statusBars)
                .background(MaterialTheme.colorScheme.background),
        )

        // The AI coach: a floating button over every screen.
        AiBubble(route)

        // The last five seconds of a rest, big over whatever screen is open.
        RestCountdownOverlay()
    }
    }
}

private enum class Tab(val route: String, val label: String, val glyph: Glyph) {
    SUMMARY(Routes.HOME, "Summary", Glyph.SUMMARY),
    WORKOUT(Routes.WORKOUT_CHOICES, "Workout", Glyph.WORKOUT),
    PROGRESS(Routes.PROGRESS, "Progress", Glyph.PROGRESS),
}

private fun tabFor(route: String): Tab? = when {
    route == Routes.HOME -> Tab.SUMMARY
    route == Routes.WORKOUT_CHOICES || route == Routes.PR3000 || route == Routes.WORKOUT -> Tab.WORKOUT
    route == Routes.PROGRESS || route == Routes.HISTORY || route.startsWith("session/") -> Tab.PROGRESS
    else -> null
}

@Composable
private fun FloatingTabBar(route: String, nav: Navigator) {
    val scheme = MaterialTheme.colorScheme
    val current = tabFor(route)
    // A fade from transparent to black under the bar, so content slides away cleanly behind it.
    Box(
        Modifier.fillMaxWidth()
            .background(androidx.compose.ui.graphics.Brush.verticalGradient(listOf(scheme.background.copy(alpha = 0f), scheme.background, scheme.background)))
            .navigationBarsPadding().padding(start = 20.dp, end = 20.dp, top = 24.dp, bottom = 10.dp),
        contentAlignment = Alignment.Center,
    ) {
        Row(
            Modifier
                .widthIn(max = 520.dp)
                .fillMaxWidth()
                .shadow(20.dp, RoundedCornerShape(36.dp))
                .clip(RoundedCornerShape(36.dp))
                .background(scheme.surfaceContainerHigh)
                .padding(6.dp),
            horizontalArrangement = Arrangement.spacedBy(4.dp),
        ) {
            for (tab in Tab.entries) {
                val selected = tab == current
                val bg by animateColorAsState(if (selected) scheme.primaryContainer else scheme.surfaceContainerHigh.copy(alpha = 0f), tween(240), label = "tabBg")
                val fg by animateColorAsState(if (selected) scheme.primary else scheme.onSurface, tween(240), label = "tabFg")
                Column(
                    Modifier
                        .weight(1f)
                        .heightIn(min = 60.dp)
                        .clip(RoundedCornerShape(30.dp))
                        .background(bg)
                        .pressable(role = Role.Tab) { if (!selected || route != tab.route) nav.tab(tab.route) }
                        .semantics(mergeDescendants = true) { this.selected = selected },
                    horizontalAlignment = Alignment.CenterHorizontally,
                    verticalArrangement = Arrangement.Center,
                ) {
                    GlyphIcon(tab.glyph, fg, 24.dp)
                    Text(tab.label, style = MaterialTheme.typography.labelMedium, color = fg)
                }
            }
        }
    }
}

private fun mutableStateOfList() = androidx.compose.runtime.mutableStateOf(listOf(Routes.HOME))
