package app.repulse.core.activity

import app.repulse.core.model.RoutePoint
import app.repulse.core.model.instantOfEpochMs
import kotlin.math.abs
import kotlin.math.roundToLong

/** The route as GPX 1.1, for other apps (Strava, maps). One track segment per [RouteStats.segments]. */
fun routeGpx(name: String, points: List<RoutePoint>): String = buildString {
    fun esc(s: String) = s.replace("&", "&amp;").replace("<", "&lt;").replace(">", "&gt;").replace("\"", "&quot;")
    append("""<?xml version="1.0" encoding="UTF-8"?>""").append('\n')
    append("""<gpx version="1.1" creator="REPULSE" xmlns="http://www.topografix.com/GPX/1/1">""").append('\n')
    append("  <trk><name>").append(esc(name)).append("</name>\n")
    for (segment in routeStats(points).segments) {
        append("    <trkseg>\n")
        for (p in segment) {
            append("      <trkpt lat=\"").append(formatFixed(p.latitude, 7))
                .append("\" lon=\"").append(formatFixed(p.longitude, 7)).append("\">")
            p.altitudeM?.let { append("<ele>").append(formatFixed(it, 1)).append("</ele>") }
            append("<time>").append(instantOfEpochMs(p.epochMs).toString()).append("</time></trkpt>\n")
        }
        append("    </trkseg>\n")
    }
    append("  </trk>\n</gpx>\n")
}

private fun formatFixed(value: Double, decimals: Int): String {
    var scale = 1L
    repeat(decimals) { scale *= 10L }
    val scaled = (value * scale).roundToLong()
    val sign = if (scaled < 0) "-" else ""
    val absVal = abs(scaled)
    val whole = absVal / scale
    val frac = (absVal % scale).toString().padStart(decimals, '0')
    return "$sign$whole.$frac"
}
