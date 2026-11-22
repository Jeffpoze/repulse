package app.repulse.core.activity

import app.repulse.core.model.RoutePoint
import kotlin.math.asin
import kotlin.math.cos
import kotlin.math.sin
import kotlin.math.sqrt

/** Pace for one kilometre of the route; the last one may be partial. */
data class Split(val index: Int, val meters: Double, val seconds: Long) {
    val partial: Boolean get() = meters < 999.0
    /** Seconds per kilometre at this split's pace. */
    val secondsPerKm: Long get() = if (meters > 0) (seconds * 1000 / meters).toLong() else 0
}

data class RouteStats(
    val meters: Double,
    /** Time spent moving: gaps of more than [ROUTE_GAP_MS] (pauses, lost signal) don't count. */
    val movingSeconds: Long,
    val elevationGainM: Double?,
    val splits: List<Split>,
    /** The route as segments, split at gaps, for drawing. */
    val segments: List<List<RoutePoint>>,
)

/** Fixes further apart than this start a new segment, matching the tracker (no distance across it). */
const val ROUTE_GAP_MS = 30_000L

/** Ignore altitude changes smaller than this, so GPS noise doesn't add up to fake climbing. */
private const val CLIMB_THRESHOLD_M = 3.0

/**
 * Distance, moving time, climb and splits. Like the live tracker, a gap of more than
 * [ROUTE_GAP_MS] or a jump faster than [maxMetersPerSecond] starts a new segment and adds no
 * distance, so the route and the workout's recorded distance agree.
 */
fun routeStats(points: List<RoutePoint>, maxMetersPerSecond: Double = Double.MAX_VALUE): RouteStats {
    val sorted = points.sortedBy { it.epochMs }
    val segments = mutableListOf<MutableList<RoutePoint>>()
    for (p in sorted) {
        val last = segments.lastOrNull()?.lastOrNull()
        val ms = last?.let { p.epochMs - it.epochMs }
        val tooFast = last != null && ms!! > 0 && distanceMeters(last, p) / (ms / 1000.0) > maxMetersPerSecond
        if (last == null || ms!! > ROUTE_GAP_MS || tooFast) segments += mutableListOf(p) else segments.last() += p
    }

    var meters = 0.0
    var moving = 0L
    val splits = mutableListOf<Split>()
    var splitMeters = 0.0
    var splitMs = 0L
    for (segment in segments) {
        for ((a, b) in segment.zipWithNext()) {
            var d = distanceMeters(a, b)
            var ms = b.epochMs - a.epochMs
            meters += d
            moving += ms
            // Close a split each time the running distance passes a whole kilometre.
            while (splitMeters + d >= 1000.0) {
                val need = 1000.0 - splitMeters
                val share = if (d > 0) need / d else 0.0
                val msPart = (ms * share).toLong()
                splits += Split(splits.size + 1, 1000.0, (splitMs + msPart) / 1000)
                d -= need
                ms -= msPart
                splitMeters = 0.0
                splitMs = 0L
            }
            splitMeters += d
            splitMs += ms
        }
    }
    if (splitMeters >= 50.0) splits += Split(splits.size + 1, splitMeters, splitMs / 1000)

    return RouteStats(meters, moving / 1000, elevationGain(sorted), splits, segments)
}

/** Total climb in metres, counting only rises past a small threshold; null without altitude. */
fun elevationGain(points: List<RoutePoint>): Double? {
    val heights = points.mapNotNull { it.altitudeM }
    if (heights.size < 2) return null
    var gain = 0.0
    var base = heights.first()
    for (h in heights.drop(1)) {
        when {
            h - base >= CLIMB_THRESHOLD_M -> { gain += h - base; base = h }
            base - h >= CLIMB_THRESHOLD_M -> base = h
        }
    }
    return gain
}

/** Great-circle distance between two fixes in metres. */
fun distanceMeters(a: RoutePoint, b: RoutePoint): Double {
    val r = 6_371_008.8
    val p1 = Math.toRadians(a.latitude)
    val p2 = Math.toRadians(b.latitude)
    val dp = p2 - p1
    val dl = Math.toRadians(b.longitude - a.longitude)
    val h = sin(dp / 2) * sin(dp / 2) + cos(p1) * cos(p2) * sin(dl / 2) * sin(dl / 2)
    return 2 * r * asin(sqrt(h.coerceIn(0.0, 1.0)))
}

/** The route as GPX 1.1, for other apps (Strava, maps). One track segment per [RouteStats.segments]. */
fun routeGpx(name: String, points: List<RoutePoint>): String = buildString {
    fun esc(s: String) = s.replace("&", "&amp;").replace("<", "&lt;").replace(">", "&gt;").replace("\"", "&quot;")
    append("""<?xml version="1.0" encoding="UTF-8"?>""").append('\n')
    append("""<gpx version="1.1" creator="REPULSE" xmlns="http://www.topografix.com/GPX/1/1">""").append('\n')
    append("  <trk><name>").append(esc(name)).append("</name>\n")
    for (segment in routeStats(points).segments) {
        append("    <trkseg>\n")
        for (p in segment) {
            append("      <trkpt lat=\"%.7f\" lon=\"%.7f\">".format(java.util.Locale.ROOT, p.latitude, p.longitude))
            p.altitudeM?.let { append("<ele>%.1f</ele>".format(java.util.Locale.ROOT, it)) }
            append("<time>").append(java.time.Instant.ofEpochMilli(p.epochMs)).append("</time></trkpt>\n")
        }
        append("    </trkseg>\n")
    }
    append("  </trk>\n</gpx>\n")
}
