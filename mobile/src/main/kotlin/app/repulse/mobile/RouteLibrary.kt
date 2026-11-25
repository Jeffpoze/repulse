package app.repulse.mobile

import android.content.Context
import android.os.Build
import android.os.VibrationEffect
import android.os.Vibrator
import android.os.VibratorManager
import android.util.AtomicFile
import app.repulse.core.activity.FollowState
import app.repulse.core.activity.LatLon
import app.repulse.core.activity.OutdoorActivity
import app.repulse.core.activity.RouteBests
import app.repulse.core.activity.RouteEffort
import app.repulse.core.activity.RouteFollower
import app.repulse.core.activity.SavedRoute
import app.repulse.core.activity.SavedRoutes
import app.repulse.core.model.RoutePoint
import app.repulse.core.model.SessionId
import app.repulse.core.model.WorkoutSession
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.withContext
import java.io.File
import java.time.Instant
import java.util.UUID

/**
 * Saved routes (Strava-style): save a walk as a route, follow it on the next walk with an
 * off-route buzz, and see your times every time you complete it. The maths is shared with the
 * Apple apps (core/fitness SavedRoutes); this keeps the list on the phone and runs the follower.
 */
internal class RouteLibrary(private val context: Context, private val container: AppContainer) {
    private val file = AtomicFile(File(context.filesDir, "saved-routes.json"))
    private val prefs = context.getSharedPreferences("routes", Context.MODE_PRIVATE)

    private val _routes = MutableStateFlow(load())
    val routes = _routes.asStateFlow()

    private val _following = MutableStateFlow(prefs.getString("following", null)?.let { id -> _routes.value.firstOrNull { it.id == id } })
    /** The route you chose to follow on your next (or current) outdoor workout. */
    val following = _following.asStateFlow()
    private val _follow = MutableStateFlow<FollowState?>(null)
    /** Progress on [following] during the workout. */
    val follow = _follow.asStateFlow()
    private var follower: RouteFollower? = null
    private var followSession: SessionId? = null

    /** Per route: each session's effort (or null when it didn't complete the route). */
    private val effortCache = mutableMapOf<String, MutableMap<String, RouteEffort?>>()

    /** Whether maps show OpenStreetMap hiking and walking trails. */
    private val _trails = MutableStateFlow(prefs.getBoolean("trails", true))
    val trails = _trails.asStateFlow()
    fun setTrails(on: Boolean) { prefs.edit().putBoolean("trails", on).apply(); _trails.value = on }

    private fun load(): List<SavedRoute> = runCatching {
        if (!file.baseFile.exists()) emptyList() else SavedRoutes.fromJson(String(file.readFully()))
    }.getOrDefault(emptyList())

    private suspend fun store(list: List<SavedRoute>) = withContext(Dispatchers.IO) {
        val out = file.startWrite()
        try {
            out.write(SavedRoutes.toJson(list).toByteArray())
            file.finishWrite(out)
        } catch (e: java.io.IOException) {
            file.failWrite(out)
            throw e
        }
        _routes.value = list
    }

    /** Saves a finished outdoor workout as a route. Returns it, or null when it's too short. */
    suspend fun save(s: WorkoutSession, name: String): SavedRoute? {
        val activity = OutdoorActivity.of(s)?.name ?: "WALK"
        val r = SavedRoutes.fromWorkout(UUID.randomUUID().toString(), name, activity, s.id.value, container.routes.points(s.id), Instant.now().toEpochMilli()) ?: return null
        store(_routes.value + r)
        return r
    }

    suspend fun rename(id: String, name: String) = store(_routes.value.map { if (it.id == id) it.copy(name = name.trim().ifEmpty { it.name }) else it })

    suspend fun delete(id: String) {
        prefs.edit().putStringSet("deleted", deletedIds() + id).apply()
        store(_routes.value.filterNot { it.id == id })
        effortCache.remove(id)
        if (_following.value?.id == id) choose(null)
    }

    /** Saved routes deleted on this phone (sent to your other phones so they delete them too). */
    fun deletedIds(): Set<String> = prefs.getStringSet("deleted", emptySet()).orEmpty()

    fun exportJson(): String = SavedRoutes.toJson(_routes.value)

    /**
     * Adds another phone's saved routes: new ones are added, ones deleted on either phone are
     * removed. A route both phones have keeps this phone's name.
     */
    suspend fun mergeRemote(json: String, deletedThere: List<String>) {
        val gone = deletedIds() + deletedThere
        if (deletedThere.any { it !in deletedIds() }) prefs.edit().putStringSet("deleted", gone).apply()
        val mine = _routes.value
        val known = mine.map { it.id }.toSet()
        val merged = mine.filterNot { it.id in gone } + SavedRoutes.fromJson(json).filter { it.id !in known && it.id !in gone }
        if (merged.map { it.id } != mine.map { it.id }) {
            store(merged)
            if (_following.value?.id in gone) choose(null)
        }
    }

    /** Picks the route to follow (null = none). Kept across app restarts until the walk ends. */
    fun choose(route: SavedRoute?) {
        prefs.edit().putString("following", route?.id).apply()
        _following.value = route
        follower = null
        followSession = null
        _follow.value = null
    }

    /** Called for every GPS fix of the active outdoor workout. */
    fun onFix(sessionId: SessionId, p: RoutePoint) {
        val route = _following.value ?: return
        if (followSession != sessionId || follower == null) {
            follower = RouteFollower(route)
            followSession = sessionId
        }
        val st = follower?.update(LatLon(p.latitude, p.longitude), p.accuracyM.toDouble()) ?: return
        val was = _follow.value
        _follow.value = st
        when {
            st.justWentOff -> buzz(longArrayOf(0, 400, 150, 400, 150, 400))
            st.justCameBack -> buzz(longArrayOf(0, 120, 80, 120))
            st.finished && was?.finished != true -> buzz(longArrayOf(0, 250, 120, 250, 120, 600))
        }
    }

    /** The workout ended: stop following (the route stays saved). */
    fun workoutEnded() {
        if (_following.value != null) choose(null)
    }

    /** Your efforts on [route] across every finished outdoor workout. */
    suspend fun bests(route: SavedRoute): RouteBests = withContext(Dispatchers.Default) {
        val cache = effortCache.getOrPut(route.id) { mutableMapOf() }
        val sessions = container.sessions.finishedSince(Instant.EPOCH).filter { OutdoorActivity.of(it) != null }
        for (s in sessions) {
            if (s.id.value !in cache) cache[s.id.value] = SavedRoutes.matchEffort(route, s.id.value, container.routes.points(s.id))
        }
        RouteBests(cache.values.filterNotNull())
    }

    /** The saved routes [s] completed, each with its bests (for the workout's summary). */
    suspend fun completedBy(s: WorkoutSession): List<Pair<SavedRoute, RouteBests>> =
        _routes.value.mapNotNull { r ->
            val b = bests(r)
            if (b.efforts.any { it.sessionId == s.id.value }) r to b else null
        }

    private fun buzz(pattern: LongArray) {
        val vibrator: Vibrator? = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
            context.getSystemService(VibratorManager::class.java)?.defaultVibrator
        } else {
            @Suppress("DEPRECATION")
            context.getSystemService(Vibrator::class.java)
        }
        vibrator?.vibrate(VibrationEffect.createWaveform(pattern, -1))
    }
}
