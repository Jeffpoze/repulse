package app.repulse.mobile.ui

import androidx.compose.foundation.background
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.FilterChip
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import app.repulse.core.activity.OutdoorActivity
import app.repulse.core.activity.RouteBests
import app.repulse.core.activity.SavedRoute
import app.repulse.core.model.SessionId
import app.repulse.core.model.WorkoutSession
import app.repulse.core.model.formatDuration
import kotlinx.coroutines.launch
import java.time.Instant
import java.time.ZoneId
import java.time.format.DateTimeFormatter

private fun km(m: Double) = "%.2f km".format(m / 1000)
private fun day(ms: Long) = Instant.ofEpochMilli(ms).atZone(ZoneId.systemDefault()).format(DateTimeFormatter.ofPattern("d MMM yyyy"))

/** "Save as route" on a finished outdoor workout, with a name. */
@Composable
internal fun SaveRouteButton(s: WorkoutSession) {
    val c = LocalContainer.current
    val routes by c.routeLibrary.routes.collectAsStateWithLifecycle()
    val saved = routes.firstOrNull { it.sourceSessionId == s.id.value }
    var asking by remember { mutableStateOf(false) }
    var name by rememberSaveable { mutableStateOf("") }
    var error by remember { mutableStateOf<String?>(null) }
    val scope = rememberCoroutineScope()
    if (saved != null) {
        OutlinedButton(onClick = {}, enabled = false) { Text("Saved as “${saved.name}”") }
        return
    }
    Button(onClick = { name = s.title.replace("Outdoor ", "").replaceFirstChar { it.uppercase() } + " route"; asking = true }) { Text("Save as route") }
    if (asking) AlertDialog(
        onDismissRequest = { asking = false },
        title = { Text("Save as route") },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                Text("Follow it on another walk, and REPULSE times you every time you complete it.")
                OutlinedTextField(value = name, onValueChange = { name = it }, label = { Text("Name") }, singleLine = true)
                error?.let { Text(it, color = MaterialTheme.colorScheme.error) }
            }
        },
        confirmButton = {
            TextButton(onClick = {
                scope.launch {
                    if (c.routeLibrary.save(s, name) == null) error = "This route is too short to save (it needs at least 200 m of GPS)."
                    else asking = false
                }
            }) { Text("Save") }
        },
        dismissButton = { TextButton(onClick = { asking = false }) { Text("Cancel") } },
    )
}

/** On a finished workout: each saved route it completed, with the time, rank and best. */
@Composable
internal fun RouteBestsForWorkout(s: WorkoutSession) {
    val c = LocalContainer.current
    val routes by c.routeLibrary.routes.collectAsStateWithLifecycle()
    val results by produceState<List<Pair<SavedRoute, RouteBests>>>(emptyList(), routes, s.id) { value = c.routeLibrary.completedBy(s) }
    for ((route, bests) in results) {
        val mine = bests.efforts.first { it.sessionId == s.id.value }
        val rank = bests.rankOf(mine)
        val behind = bests.behindBest(mine)
        val scheme = MaterialTheme.colorScheme
        Column(
            Modifier.fillMaxWidth().clip(RoundedCornerShape(14.dp)).background(scheme.secondaryContainer).padding(12.dp),
            verticalArrangement = Arrangement.spacedBy(2.dp),
        ) {
            Text(route.name, style = MaterialTheme.typography.titleSmall, color = scheme.onSecondaryContainer)
            Text(
                formatDuration(mine.seconds) + when {
                    bests.efforts.size == 1 -> " · first time"
                    rank == 1 -> " · 🏆 best time on this route"
                    else -> " · #$rank of ${bests.efforts.size} · ${formatDuration(behind)} behind your best"
                },
                color = scheme.onSecondaryContainer, fontWeight = FontWeight.Bold,
            )
        }
    }
}

/** On the outdoor workout cards: pick a saved route to follow (or none), and open the list. */
@Composable
internal fun FollowRoutePicker(activity: OutdoorActivity, nav: Navigator) {
    val c = LocalContainer.current
    val routes by c.routeLibrary.routes.collectAsStateWithLifecycle()
    val following by c.routeLibrary.following.collectAsStateWithLifecycle()
    val mine = routes.filter { it.activity == activity.name }
    Row(Modifier.fillMaxWidth().horizontalScroll(rememberScrollState()), horizontalArrangement = Arrangement.spacedBy(6.dp), verticalAlignment = Alignment.CenterVertically) {
        FilterChip(selected = following == null || following?.activity != activity.name, onClick = { c.routeLibrary.choose(null) }, label = { Text("No route") })
        mine.forEach { r ->
            FilterChip(selected = following?.id == r.id, onClick = { c.routeLibrary.choose(r) }, label = { Text("${r.name} · ${km(r.meters)}") })
        }
        TextButton(onClick = { nav.go(Routes.SAVED_ROUTES) }) { Text(if (routes.isEmpty()) "Routes" else "All routes") }
    }
}

/** Every saved route with its best time; tap one for its map and times. */
@Composable
internal fun SavedRoutesScreen(nav: Navigator) {
    val c = LocalContainer.current
    val routes by c.routeLibrary.routes.collectAsStateWithLifecycle()
    RepulseScaffold(title = "Routes", onBack = { nav.back() }) {
        if (routes.isEmpty()) {
            Hint("No saved routes yet. After an outdoor walk, run or ride, open it in Progress and tap “Save as route”. Then pick it before your next one to follow it on the map.")
        }
        for (r in routes.sortedByDescending { it.createdAtMs }) {
            val bests by produceState<RouteBests?>(null, r.id) { value = c.routeLibrary.bests(r) }
            Panel(Modifier.fillMaxWidth(), onClick = { nav.go(Routes.savedRoute(r.id)) }) {
                Text(r.name, style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.Bold)
                Text(
                    "${OutdoorActivity.valueOf(r.activity).title} · ${km(r.meters)}" + (if (r.isLoop) " · loop" else "") +
                        (bests?.best?.let { " · best ${formatDuration(it.seconds)} (${bests?.efforts?.size}×)" } ?: ""),
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }
        }
        Spacer(Modifier.height(BOTTOM_BAR_SPACE))
    }
}

/** One route: its map, your times on it, and a button to go do it now. */
@Composable
internal fun SavedRouteScreen(nav: Navigator, id: String) {
    val c = LocalContainer.current
    val routes by c.routeLibrary.routes.collectAsStateWithLifecycle()
    val trails by c.routeLibrary.trails.collectAsStateWithLifecycle()
    val route = routes.firstOrNull { it.id == id }
    val scope = rememberCoroutineScope()
    var renaming by remember { mutableStateOf(false) }
    var deleting by remember { mutableStateOf(false) }
    var name by rememberSaveable { mutableStateOf(route?.name.orEmpty()) }
    LaunchedEffect(route == null) { if (route == null) nav.back() }
    if (route == null) return
    val bests by produceState<RouteBests?>(null, route.id) { value = c.routeLibrary.bests(route) }
    val activity = OutdoorActivity.valueOf(route.activity)
    RepulseScaffold(title = route.name, onBack = { nav.back() }) {
        Panel {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Text("${activity.title} · ${km(route.meters)}" + if (route.isLoop) " · loop" else "", modifier = Modifier.weight(1f))
                TrailsToggle(trails) { c.routeLibrary.setTrails(it) }
            }
            RouteMap(emptyList(), planned = route, live = false, trails = trails, modifier = Modifier.fillMaxWidth().height(300.dp).clip(RoundedCornerShape(18.dp)))
            MapCredit(trails)
            Button(onClick = {
                c.routeLibrary.choose(route)
                scope.launch {
                    c.controller.start(activity.title, null, listOf(activity.exerciseId))
                    nav.replace(Routes.WORKOUT)
                }
            }, modifier = Modifier.fillMaxWidth()) { Text("${activity.title.replace("Outdoor ", "Start ").replaceFirstChar { it.uppercase() }} on this route") }
        }
        Panel {
            Eyebrow("Your times", accent = true)
            val list = bests?.ranked.orEmpty()
            if (bests == null) Hint("Finding your times…")
            else if (list.isEmpty()) Hint("No completed efforts yet. Walk the whole route, start to finish, and your time shows up here.")
            list.forEachIndexed { i, e ->
                Row(Modifier.fillMaxWidth().pressable { nav.go(Routes.session(SessionId(e.sessionId))) }.padding(vertical = 6.dp)) {
                    Text(if (i == 0) "🏆" else "#${i + 1}", modifier = Modifier.weight(0.15f))
                    Text(day(e.startedAtMs), modifier = Modifier.weight(0.5f))
                    Text(formatDuration(e.seconds), fontWeight = FontWeight.Bold)
                }
            }
        }
        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            OutlinedButton(onClick = { name = route.name; renaming = true }) { Text("Rename") }
            OutlinedButton(onClick = { deleting = true }) { Text("Delete route") }
        }
        Spacer(Modifier.height(BOTTOM_BAR_SPACE))
    }
    if (renaming) AlertDialog(
        onDismissRequest = { renaming = false },
        title = { Text("Rename route") },
        text = { OutlinedTextField(value = name, onValueChange = { name = it }, singleLine = true) },
        confirmButton = { TextButton(onClick = { scope.launch { c.routeLibrary.rename(route.id, name); renaming = false } }) { Text("Save") } },
        dismissButton = { TextButton(onClick = { renaming = false }) { Text("Cancel") } },
    )
    if (deleting) AlertDialog(
        onDismissRequest = { deleting = false },
        title = { Text("Delete “${route.name}”?") },
        text = { Text("The route is removed. Your workouts and their GPS trails stay.") },
        confirmButton = { TextButton(onClick = { scope.launch { c.routeLibrary.delete(route.id) } }) { Text("Delete") } },
        dismissButton = { TextButton(onClick = { deleting = false }) { Text("Cancel") } },
    )
}
