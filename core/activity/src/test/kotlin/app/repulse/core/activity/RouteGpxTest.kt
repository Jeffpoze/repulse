package app.repulse.core.activity

import app.repulse.core.model.RoutePoint
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class RouteGpxTest {
    private fun north(i: Int, ms: Long, alt: Double? = null) = RoutePoint(ms, 43.65 + i * 0.0009, -79.38, 5f, alt)

    @Test fun gpxHasOneSegmentPerGapAndEscapesTheName() {
        val gpx = routeGpx("Walk <with> \"friends\" & co", (0..2).map { north(it, it * 10_000L, 90.0) } + (3..4).map { north(it, 200_000L + it * 10_000L) })
        assertEquals(2, Regex("<trkseg>").findAll(gpx).count())
        assertEquals(5, Regex("<trkpt ").findAll(gpx).count())
        assertTrue(gpx.contains("Walk &lt;with&gt; &quot;friends&quot; &amp; co"))
        assertTrue(gpx.contains("<ele>90.0</ele>"))
        assertTrue(gpx.contains("lat=\"43.6500000\" lon=\"-79.3800000\""))
    }
}
