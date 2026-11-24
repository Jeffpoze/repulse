package app.repulse.core.workout

import app.repulse.core.model.Measurement
import app.repulse.core.model.Seed
import app.repulse.core.model.SessionId
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class RestPolicyTest {
    private val clock = FakeClock()

    @Test fun countdownUsesDeadline() {
        val rest = RestPolicy.start(clock, 90)
        clock.advance(30_000)
        assertEquals(60_000, RestPolicy.remainingMs(rest, clock))
        clock.advance(120_000)
        assertEquals(0, RestPolicy.remainingMs(rest, clock))
    }

    @Test fun wallClockChangeDoesNotAffectSameBootCountdown() {
        val rest = RestPolicy.start(clock, 60)
        clock.wall = clock.wall.plusSeconds(3600) // user changes time zone / clock
        clock.elapsed += 10_000
        assertEquals(50_000, RestPolicy.remainingMs(rest, clock))
    }

    @Test fun afterRebootFallsBackToWallDeadline() {
        val rest = RestPolicy.start(clock, 120)
        clock.reboot(downtimeMs = 30_000)
        assertEquals(90_000, RestPolicy.remainingMs(rest, clock))
    }

    @Test fun alertFiresOnce() {
        val engine = WorkoutEngine(clock)
        val catalog = Seed.exercises.associateBy { it.id }
        var s = engine.start(SessionId("s"), "t", null, listOf(Seed.Ids.WALL_PUSH_UP))
        s = (engine.apply(s, WorkoutCommand.StartRest(30)) { catalog[it] } as Outcome.Ok).session
        assertFalse(RestPolicy.shouldAlert(s.rest!!, clock))
        clock.advance(31_000)
        assertTrue(RestPolicy.shouldAlert(s.rest!!, clock))
        s = (engine.apply(s, WorkoutCommand.MarkRestAlerted) { catalog[it] } as Outcome.Ok).session
        assertFalse(RestPolicy.shouldAlert(s.rest!!, clock))
        assertFalse((engine.apply(s, WorkoutCommand.MarkRestAlerted) { catalog[it] } as Outcome.Ok).changed)
    }

    @Test fun extendResetsAlert() {
        val rest = RestPolicy.start(clock, 30).copy(alerted = true)
        val longer = RestPolicy.extend(rest, 30)
        assertEquals(60, longer.durationSec)
        assertFalse(longer.alerted)
        assertEquals(60_000, RestPolicy.remainingMs(longer, clock))
    }

    @Test fun invalidRestRejected() {
        val engine = WorkoutEngine(clock)
        val s = engine.start(SessionId("s"), "t", null, emptyList())
        assertTrue(engine.apply(s, WorkoutCommand.StartRest(0)) { null } is Outcome.Rejected)
        assertTrue(engine.apply(s, WorkoutCommand.AddSet(app.repulse.core.model.SetId("x"), Seed.Ids.WALL_PUSH_UP, Measurement(reps = 1))) { null } is Outcome.Rejected)
    }
}
