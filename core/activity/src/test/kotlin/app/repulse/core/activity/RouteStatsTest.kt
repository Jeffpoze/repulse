package app.repulse.core.activity

import app.repulse.core.model.RoutePoint
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class RouteStatsTest {
    // Due north from Toronto: 0.0009° of latitude is about 100 m.
    private fun north(i: Int, ms: Long, alt: Double? = null) = RoutePoint(ms, 43.65 + i * 0.0009, -79.38, 5f, alt)

    @Test fun distanceAlongAStraightLine() {
        val s = routeStats((0..20).map { north(it, it * 60_000L / 6) }) // 100 m every 10 s
        assertEquals(2001.0, s.meters, 15.0)
        assertEquals(200L, s.movingSeconds)
    }

    @Test fun splitsEveryKilometreWithAPartialLast() {
        // 25 × 100 m at 10 s each: two full km at 100 s, then a 500 m partial.
        val s = routeStats((0..25).map { north(it, it * 10_000L) })
        assertEquals(3, s.splits.size)
        assertEquals(100L, s.splits[0].seconds, 1L)
        assertEquals(100L, s.splits[1].seconds, 1L)
        assertTrue(s.splits[2].partial)
        assertEquals(500.0, s.splits[2].meters, 10.0)
        // 500 m in 50 s is the same 1:40/km pace.
        assertEquals(100L, s.splits[2].secondsPerKm, 2L)
    }

    @Test fun gapsSplitSegmentsAndAddNoDistanceOrTime() {
        val first = (0..5).map { north(it, it * 10_000L) }
        // Two minutes later and 1 km away: a new segment, no distance or time across the gap.
        val second = (15..20).map { north(it, 170_000L + (it - 15) * 10_000L) }
        val s = routeStats(first + second)
        assertEquals(2, s.segments.size)
        assertEquals(1000.0, s.meters, 15.0)
        assertEquals(100L, s.movingSeconds)
    }

    @Test fun jumpsFasterThanTheActivityStartANewSegment() {
        // A brisk walk (100 m every 29 s, 3.4 m/s), then a 2 km GPS jump in 10 s: at a 3.5 m/s cap the jump adds nothing.
        val walk = (0..5).map { north(it, it * 29_000L) } + (25..27).map { north(it, 155_000L + (it - 25) * 29_000L) }
        val s = routeStats(walk, maxMetersPerSecond = 3.5)
        assertEquals(2, s.segments.size)
        assertEquals(700.0, s.meters, 15.0)
    }

    @Test fun elevationGainIgnoresNoise() {
        val noisy = listOf(100.0, 101.0, 99.5, 100.5, 104.0, 103.0, 108.0, 105.0, 110.0).mapIndexed { i, h -> north(i, i * 10_000L, h) }
        // Real climbs: 100 → 108 (+8), down to 105, then 105 → 110 (+5); the ±1 m wobble at the start doesn't count.
        assertEquals(13.0, elevationGain(noisy)!!, 0.01)
        assertNull(elevationGain(listOf(north(0, 0))))
    }

    @Test fun gpxHasOneSegmentPerGapAndEscapesTheName() {
        val gpx = routeGpx("Walk <with> \"friends\" & co", (0..2).map { north(it, it * 10_000L, 90.0) } + (3..4).map { north(it, 200_000L + it * 10_000L) })
        assertEquals(2, Regex("<trkseg>").findAll(gpx).count())
        assertEquals(5, Regex("<trkpt ").findAll(gpx).count())
        assertTrue(gpx.contains("Walk &lt;with&gt; &quot;friends&quot; &amp; co"))
        assertTrue(gpx.contains("<ele>90.0</ele>"))
        assertTrue(gpx.contains("lat=\"43.6500000\" lon=\"-79.3800000\""))
    }
}

private fun assertEquals(expected: Long, actual: Long, delta: Long) =
    org.junit.Assert.assertTrue("expected $expected ± $delta but was $actual", kotlin.math.abs(expected - actual) <= delta)
