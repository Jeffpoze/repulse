package app.repulse.core.activity

import app.repulse.core.model.RoutePoint
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import kotlin.math.PI
import kotlin.math.cos

class SavedRoutesTest {
    private val lat0 = 45.0
    private val lon0 = -73.0
    private val mPerDegLat = 111_195.0
    private val mPerDegLon = 111_195.0 * cos(lat0 * PI / 180)

    /** A point [east] / [north] metres from the origin. */
    private fun at(east: Double, north: Double) = LatLon(lat0 + north / mPerDegLat, lon0 + east / mPerDegLon)
    private fun fix(east: Double, north: Double, t: Long, acc: Float = 5f) =
        at(east, north).let { RoutePoint(t * 1000, it.latitude, it.longitude, acc) }

    /** A 400 m square loop, sampled every 10 m, walked at 1 m/s from second [t0]. */
    private fun squareTrack(t0: Long, size: Double = 100.0, wobble: Double = 0.0): List<RoutePoint> {
        val out = mutableListOf<RoutePoint>()
        var t = t0
        fun leg(x0: Double, y0: Double, x1: Double, y1: Double) {
            for (k in 0 until 10) {
                val f = k / 10.0
                out += fix(x0 + (x1 - x0) * f + wobble * (k % 2), y0 + (y1 - y0) * f, t)
                t += 10
            }
        }
        leg(0.0, 0.0, size, 0.0); leg(size, 0.0, size, size); leg(size, size, 0.0, size); leg(0.0, size, 0.0, 0.0)
        out += fix(0.0, 0.0, t)
        return out
    }

    @Test fun geometryAndSimplify() {
        assertEquals(100.0, RouteGeo.distance(at(0.0, 0.0), at(100.0, 0.0)), 0.5)
        val line = listOf(at(0.0, 0.0), at(100.0, 0.0))
        val p = RouteGeo.project(at(40.0, 12.0), line)!!
        assertEquals(12.0, p.distanceM, 0.5)
        assertEquals(40.0, p.alongM, 0.5)
        val straight = (0..20).map { at(it * 10.0, if (it % 2 == 0) 0.0 else 1.0) }
        assertEquals(2, RouteGeo.simplify(straight).size)
    }

    @Test fun saveFromWorkoutAndRoundTrip() {
        val route = SavedRoutes.fromWorkout("r1", "Block", "WALK", "s1", squareTrack(0), 5)!!
        assertTrue("simplified to the corners", route.points.size in 5..8)
        assertEquals(400.0, route.meters, 3.0)
        assertTrue(route.isLoop)
        val back = SavedRoutes.fromJson(SavedRoutes.toJson(listOf(route))).single()
        assertEquals(route.points.size, back.points.size)
        assertEquals("Block", back.name)
        assertNull("too short", SavedRoutes.fromWorkout("x", "x", "WALK", "s", squareTrack(0, size = 20.0), 0))
    }

    @Test fun followerTracksProgressAndOffRoute() {
        val route = SavedRoutes.fromWorkout("r1", "Block", "WALK", "s1", squareTrack(0), 5)!!
        val f = RouteFollower(route)
        val first = f.update(at(50.0, 2.0))!!
        assertFalse(first.offRoute)
        assertEquals(50.0, first.doneM, 3.0)
        // Wander 80 m away: off route only after three fixes, buzz once.
        assertFalse(f.update(at(50.0, -80.0))!!.offRoute)
        assertFalse(f.update(at(50.0, -80.0))!!.offRoute)
        val off = f.update(at(50.0, -80.0))!!
        assertTrue(off.offRoute && off.justWentOff)
        assertFalse(f.update(at(50.0, -80.0))!!.justWentOff)
        val back = f.update(at(60.0, 3.0))!!
        assertTrue(!back.offRoute && back.justCameBack)
        // Walk the rest and finish at the start of the loop.
        listOf(at(100.0, 50.0), at(50.0, 100.0), at(0.0, 50.0), at(0.0, 20.0)).forEach { f.update(it) }
        assertTrue(f.update(at(0.0, 2.0))!!.finished)
    }

    @Test fun matchesRepeatsAndRanksBests() {
        val route = SavedRoutes.fromWorkout("r1", "Block", "WALK", "s1", squareTrack(0), 5)!!
        // A warm-up away from the route, then the loop at 1 m/s (400 s).
        val warm = listOf(fix(-200.0, 0.0, 1000), fix(-100.0, 0.0, 1100))
        val e1 = SavedRoutes.matchEffort(route, "s2", warm + squareTrack(1200, wobble = 6.0))
        assertNotNull(e1)
        assertEquals(400.0, e1!!.seconds.toDouble(), 15.0)
        // Only half the loop: no effort.
        assertNull(SavedRoutes.matchEffort(route, "s3", squareTrack(0).take(20)))
        // A different place entirely: no effort.
        val far = squareTrack(0).map { it.copy(latitude = it.latitude + 0.05) }
        assertNull(SavedRoutes.matchEffort(route, "s4", far))

        val bests = RouteBests(listOf(e1, RouteEffort("r1", "s5", 9_000_000, 380, 400.0), RouteEffort("r1", "s6", 9_500_000, 420, 400.0)))
        assertEquals("s5", bests.best!!.sessionId)
        assertEquals("s6", bests.latest!!.sessionId)
        assertEquals(3, bests.rankOf(bests.latest!!))
        assertEquals(40L, bests.behindBest(bests.latest!!))
    }
}
