package app.repulse.core.activity

import app.repulse.core.model.RoutePoint
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.add
import kotlinx.serialization.json.buildJsonArray
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.contentOrNull
import kotlinx.serialization.json.doubleOrNull
import kotlinx.serialization.json.jsonArray
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.longOrNull
import kotlinx.serialization.json.put
import kotlinx.serialization.json.putJsonArray
import kotlin.math.PI
import kotlin.math.cos
import kotlin.math.max
import kotlin.math.sqrt

/** A point on a saved route (no time: a route is a path, not a workout). */
data class LatLon(val latitude: Double, val longitude: Double, val altitudeM: Double? = null)

/**
 * A walk, run or ride saved as a route you can follow again, like a Strava route. Points are
 * simplified (a few metres of tolerance) so routes stay small enough to send to a watch.
 */
data class SavedRoute(
    val id: String,
    val name: String,
    val activity: String,
    val createdAtMs: Long,
    val sourceSessionId: String?,
    val points: List<LatLon>,
) {
    val meters: Double by lazy { RouteGeo.length(points) }
    /** Start and finish within 60 m: a loop you can start anywhere near the start. */
    val isLoop: Boolean get() = points.size > 2 && RouteGeo.distance(points.first(), points.last()) < 60.0
}

/** One time you completed a saved route. */
data class RouteEffort(val routeId: String, val sessionId: String, val startedAtMs: Long, val seconds: Long, val meters: Double)

/** Your efforts on a route, best first, with where the latest one ranks. */
data class RouteBests(val efforts: List<RouteEffort>) {
    val best: RouteEffort? get() = efforts.minByOrNull { it.seconds }
    val latest: RouteEffort? get() = efforts.maxByOrNull { it.startedAtMs }
    val ranked: List<RouteEffort> get() = efforts.sortedBy { it.seconds }
    /** 1 = fastest. */
    fun rankOf(e: RouteEffort): Int = ranked.indexOfFirst { it.sessionId == e.sessionId } + 1
    /** Seconds slower than the best (0 when it is the best). */
    fun behindBest(e: RouteEffort): Long = best?.let { e.seconds - it.seconds } ?: 0
}

/** Flat-earth maths around a point, accurate to well under a metre over a walk's few kilometres. */
object RouteGeo {
    private const val R = 6_371_000.0

    fun distance(a: LatLon, b: LatLon): Double {
        val (x, y) = project(b, a.latitude)
        val (x0, y0) = project(a, a.latitude)
        return sqrt((x - x0) * (x - x0) + (y - y0) * (y - y0))
    }

    fun length(points: List<LatLon>): Double = points.zipWithNext { a, b -> distance(a, b) }.sum()

    /** Metres east/north from (0,0) with longitude scaled at [refLat]. */
    private fun project(p: LatLon, refLat: Double): Pair<Double, Double> {
        val k = cos(refLat * PI / 180.0)
        return Pair(p.longitude * PI / 180.0 * R * k, p.latitude * PI / 180.0 * R)
    }

    /** Where [p] lands on [line]: distance from it and metres along it. */
    data class Projection(val distanceM: Double, val alongM: Double, val segment: Int)

    /**
     * Projects [p] onto [line], considering only segments whose start lies between [fromM] and
     * [toM] metres along (so a loop or out-and-back resolves to the part you're on).
     */
    fun project(p: LatLon, line: List<LatLon>, fromM: Double = 0.0, toM: Double = Double.MAX_VALUE): Projection? {
        if (line.size < 2) return null
        val ref = p.latitude
        val (px, py) = project(p, ref)
        var along = 0.0
        var best: Projection? = null
        for (i in 0 until line.size - 1) {
            val (ax, ay) = project(line[i], ref)
            val (bx, by) = project(line[i + 1], ref)
            val dx = bx - ax
            val dy = by - ay
            val len2 = dx * dx + dy * dy
            val segLen = sqrt(len2)
            if (along + segLen >= fromM && along <= toM) {
                val t = if (len2 == 0.0) 0.0 else (((px - ax) * dx + (py - ay) * dy) / len2).coerceIn(0.0, 1.0)
                val qx = ax + t * dx
                val qy = ay + t * dy
                val d = sqrt((px - qx) * (px - qx) + (py - qy) * (py - qy))
                if (best == null || d < best.distanceM) best = Projection(d, along + t * segLen, i)
            }
            along += segLen
        }
        return best
    }

    /** Douglas–Peucker simplification: keeps the shape within [toleranceM] metres. */
    fun simplify(points: List<LatLon>, toleranceM: Double = 6.0): List<LatLon> {
        if (points.size < 3) return points
        val keep = BooleanArray(points.size)
        keep[0] = true
        keep[points.size - 1] = true
        val stack = ArrayDeque<Pair<Int, Int>>()
        stack.addLast(0 to points.size - 1)
        while (stack.isNotEmpty()) {
            val (s, e) = stack.removeLast()
            var maxD = 0.0
            var idx = -1
            for (i in s + 1 until e) {
                val d = project(points[i], listOf(points[s], points[e]))?.distanceM ?: 0.0
                if (d > maxD) { maxD = d; idx = i }
            }
            if (idx >= 0 && maxD > toleranceM) {
                keep[idx] = true
                stack.addLast(s to idx)
                stack.addLast(idx to e)
            }
        }
        return points.filterIndexed { i, _ -> keep[i] }
    }
}

/** What following a route looks like right now. */
data class FollowState(
    val distanceFromRouteM: Double,
    val offRoute: Boolean,
    val doneM: Double,
    val remainingM: Double,
    val finished: Boolean,
    /** True only on the fix where you went off route (for a single buzz). */
    val justWentOff: Boolean,
    /** True only on the fix where you got back on route. */
    val justCameBack: Boolean,
) {
    val percent: Int get() = if (doneM + remainingM <= 0) 0 else (doneM * 100 / (doneM + remainingM)).toInt().coerceIn(0, 100)
}

/**
 * Follows a saved route fix by fix: how far along you are, how far from the line, and when you
 * go off route (more than [OFF_M] for [OFF_FIXES] fixes) or come back (within [BACK_M]).
 */
class RouteFollower(val route: SavedRoute) {
    private var alongM = 0.0
    private var maxAlongM = 0.0
    private var offCount = 0
    private var off = false
    private var done = false

    fun update(p: LatLon, accuracyM: Double = 10.0): FollowState? {
        val line = route.points
        if (line.size < 2) return null
        // Look near where you were first (handles loops and out-and-backs), else anywhere.
        val near = RouteGeo.project(p, line, alongM - 150.0, alongM + 500.0)
        val proj = if (near != null && near.distanceM < OFF_M) near else RouteGeo.project(p, line) ?: return null
        val slack = max(0.0, accuracyM - 10.0)
        val wasOff = off
        if (proj.distanceM > OFF_M + slack) {
            offCount++
            if (offCount >= OFF_FIXES) off = true
        } else {
            offCount = 0
            if (proj.distanceM < BACK_M + slack) off = false
            alongM = proj.alongM
            maxAlongM = max(maxAlongM, alongM)
        }
        val length = route.meters
        if (!done && maxAlongM >= length * 0.9 && RouteGeo.distance(p, line.last()) < FINISH_M + slack) done = true
        return FollowState(
            distanceFromRouteM = proj.distanceM,
            offRoute = off,
            doneM = alongM.coerceAtMost(length),
            remainingM = (length - alongM).coerceAtLeast(0.0),
            finished = done,
            justWentOff = off && !wasOff,
            justCameBack = !off && wasOff,
        )
    }

    companion object {
        const val OFF_M = 45.0
        const val BACK_M = 30.0
        const val OFF_FIXES = 3
        const val FINISH_M = 40.0
    }
}

/** Saving, matching and storing routes; the same on every device so routes can be shared. */
object SavedRoutes {
    private val json = Json { ignoreUnknownKeys = true }

    /** Makes a route from a finished workout's GPS points. Null when it's too short to follow. */
    fun fromWorkout(id: String, name: String, activity: String, sessionId: String, track: List<RoutePoint>, nowMs: Long): SavedRoute? {
        val pts = track.sortedBy { it.epochMs }.filter { it.accuracyM <= 50f }.map { LatLon(it.latitude, it.longitude, it.altitudeM) }
        val simple = RouteGeo.simplify(pts)
        if (simple.size < 2 || RouteGeo.length(simple) < 200.0) return null
        return SavedRoute(id, name.trim().ifEmpty { "Route" }, activity, nowMs, sessionId, simple)
    }

    /**
     * When a workout's [track] completes [route] (starts near its start, follows it for at least
     * 90% of its length, and reaches its end), returns that effort's time.
     */
    fun matchEffort(route: SavedRoute, sessionId: String, track: List<RoutePoint>): RouteEffort? {
        val pts = track.sortedBy { it.epochMs }.filter { it.accuracyM <= 50f }
        if (pts.size < 2 || route.points.size < 2) return null
        val start = route.points.first()
        var best: RouteEffort? = null
        var i = 0
        // Try each time you passed the start (you may warm up first, or do the loop twice).
        while (i < pts.size) {
            val p = pts[i]
            if (RouteGeo.distance(LatLon(p.latitude, p.longitude), start) > START_M) { i++; continue }
            val follower = RouteFollower(route)
            var offFixes = 0
            var used = 0
            var end = -1
            for (j in i until pts.size) {
                val q = pts[j]
                val st = follower.update(LatLon(q.latitude, q.longitude), q.accuracyM.toDouble()) ?: break
                used++
                if (st.distanceFromRouteM > RouteFollower.OFF_M) offFixes++
                if (st.finished) { end = j; break }
            }
            // "Finished" fires within 40 m of the end; stop the clock at the closest fix instead.
            if (end > i) {
                val finish = route.points.last()
                var k = end
                while (k + 1 < pts.size &&
                    RouteGeo.distance(LatLon(pts[k + 1].latitude, pts[k + 1].longitude), finish) <
                    RouteGeo.distance(LatLon(pts[k].latitude, pts[k].longitude), finish)
                ) k++
                end = k
            }
            if (end > i && offFixes <= used / 5) {
                val seconds = (pts[end].epochMs - pts[i].epochMs) / 1000
                val meters = (i until end).sumOf { k -> RouteGeo.distance(LatLon(pts[k].latitude, pts[k].longitude), LatLon(pts[k + 1].latitude, pts[k + 1].longitude)) }
                val e = RouteEffort(route.id, sessionId, pts[i].epochMs, seconds, meters)
                if (best == null || e.seconds < best.seconds) best = e
                i = end + 1
            } else {
                // Skip the rest of this pass by the start before trying again.
                while (i < pts.size && RouteGeo.distance(LatLon(pts[i].latitude, pts[i].longitude), start) <= START_M) i++
            }
        }
        return best?.takeIf { it.seconds > 0 }
    }

    private const val START_M = 40.0

    fun toJson(routes: List<SavedRoute>): String = buildJsonArray {
        routes.forEach { r ->
            add(buildJsonObject {
                put("id", r.id); put("name", r.name); put("activity", r.activity); put("createdAtMs", r.createdAtMs)
                r.sourceSessionId?.let { put("sourceSessionId", it) }
                putJsonArray("points") {
                    r.points.forEach { p ->
                        add(buildJsonArray { add(p.latitude); add(p.longitude); p.altitudeM?.let { add(it) } })
                    }
                }
            })
        }
    }.toString()

    fun fromJson(text: String?): List<SavedRoute> = runCatching {
        json.parseToJsonElement(text ?: return emptyList()).jsonArray.mapNotNull { e ->
            val o = e as? JsonObject ?: return@mapNotNull null
            fun s(k: String) = (o[k] as? JsonPrimitive)?.contentOrNull
            val pts = (o["points"] as? JsonArray).orEmpty().mapNotNull { pe ->
                val a = (pe as? JsonArray) ?: return@mapNotNull null
                val lat = (a.getOrNull(0) as? JsonPrimitive)?.doubleOrNull ?: return@mapNotNull null
                val lon = (a.getOrNull(1) as? JsonPrimitive)?.doubleOrNull ?: return@mapNotNull null
                LatLon(lat, lon, (a.getOrNull(2) as? JsonPrimitive)?.doubleOrNull)
            }
            SavedRoute(
                id = s("id") ?: return@mapNotNull null,
                name = s("name") ?: "Route",
                activity = s("activity") ?: "WALK",
                createdAtMs = (o["createdAtMs"] as? JsonPrimitive)?.longOrNull ?: 0L,
                sourceSessionId = s("sourceSessionId"),
                points = pts,
            ).takeIf { it.points.size >= 2 }
        }
    }.getOrDefault(emptyList())

    private fun JsonArray?.orEmpty(): List<kotlinx.serialization.json.JsonElement> = this ?: emptyList()

    /** Trail overlay tiles: marked hiking and walking routes from OpenStreetMap (Waymarked Trails). */
    const val TRAIL_TILES = "https://tile.waymarkedtrails.org/hiking/{z}/{x}/{y}.png"
    const val TRAIL_ATTRIBUTION = "Trails © waymarkedtrails.org, map data © OpenStreetMap contributors"
}
