package app.repulse.mobile.ui

import androidx.activity.compose.BackHandler
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.material3.NavigationBar
import androidx.compose.material3.NavigationBarItem
import androidx.compose.material3.Text
import androidx.compose.ui.Modifier
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import app.repulse.core.model.RoutineId
import app.repulse.core.model.SessionId

/** Minimal back-stack navigation. Routes are strings so the stack survives process death. */
class Navigator(private val get: () -> List<String>, private val set: (List<String>) -> Unit) {
    fun go(route: String) = set(get() + route)
    fun back() = set(get().dropLast(1).ifEmpty { listOf(Routes.HOME) })
    fun replace(route: String) = set(get().dropLast(1) + route)
    fun home() = set(listOf(Routes.HOME))
}

object Routes {
    const val HOME = "home"
    const val WORKOUT_CHOICES = "workout-choices"
    const val BACKUP = "backup"
    const val PROGRESS = "progress"
    const val PR3000 = "pr3000"
    const val WORKOUT = "workout"
    const val HISTORY = "history"
    const val EQUIPMENT = "equipment"
    const val ROUTINES = "routines"
    const val CATALOG = "catalog"
    fun session(id: SessionId) = "session/${id.value}"
    fun routine(id: RoutineId) = "routine/${id.value}"
    const val NEW_ROUTINE = "routine/"
}

@Composable
fun RepulseNav() {
    var stack by rememberSaveable { mutableStateOfList() }
    val nav = Navigator({ stack }, { stack = it })
    BackHandler(enabled = stack.size > 1) { nav.back() }
    val route = stack.last()
    Column(Modifier.fillMaxSize()) {
        Box(Modifier.weight(1f)) {
    when {
        route == Routes.HOME -> HomeScreen(nav)
        route == Routes.BACKUP -> BackupScreen(nav)
        route == Routes.PROGRESS -> ProgressScreen(nav)
        route == Routes.PR3000 -> Pr3000Screen(nav)
        route == Routes.WORKOUT_CHOICES -> WorkoutChoices(nav)
        route == Routes.WORKOUT -> WorkoutScreen(nav)
        route == Routes.HISTORY -> HistoryScreen(nav)
        route.startsWith("session/") -> SessionDetailScreen(nav, SessionId(route.removePrefix("session/")))
        route == Routes.EQUIPMENT -> EquipmentScreen(nav)
        route == Routes.ROUTINES -> RoutinesScreen(nav)
        route.startsWith("routine/") -> RoutineEditScreen(nav, route.removePrefix("routine/").takeIf { it.isNotEmpty() }?.let { RoutineId(it) })
        route == Routes.CATALOG -> CatalogScreen(nav)
        else -> HomeScreen(nav)
    }
        }
        NavigationBar {
            NavigationBarItem(selected = route == Routes.HOME, onClick = { nav.home() }, icon = { Text("⌂") }, label = { Text("Home") })
            NavigationBarItem(selected = route == Routes.WORKOUT_CHOICES || route == Routes.WORKOUT || route == Routes.PR3000, onClick = {
                if (route != Routes.WORKOUT_CHOICES) nav.go(Routes.WORKOUT_CHOICES)
            }, icon = { Text("▶") }, label = { Text("Workout") })
            NavigationBarItem(selected = route == Routes.PROGRESS, onClick = {
                if (route != Routes.PROGRESS) nav.go(Routes.PROGRESS)
            }, icon = { Text("▥") }, label = { Text("Progress") })
        }
    }
}

@Composable
private fun ProgressScreen(nav: Navigator) {
    val c = LocalContainer.current
    val insights by c.insights.collectAsStateWithLifecycle()
    val exercises by c.exercises.collectAsStateWithLifecycle()
    RepulseScaffold(title = "Progress", onBack = { nav.back() }) {
        ProgressPanel(insights, exercises)
    }
}

private fun mutableStateOfList() = androidx.compose.runtime.mutableStateOf(listOf(Routes.HOME))
