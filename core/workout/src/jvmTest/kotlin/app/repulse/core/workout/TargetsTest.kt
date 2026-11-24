package app.repulse.core.workout

import app.repulse.core.model.Measurement
import app.repulse.core.model.Seed
import app.repulse.core.model.SessionExercise
import app.repulse.core.model.SessionId
import app.repulse.core.model.SetId
import app.repulse.core.model.WorkoutSession
import app.repulse.core.model.progress
import app.repulse.core.model.restSecFor
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class TargetsTest {
    private val clock = FakeClock()
    private val engine = WorkoutEngine(clock)
    private val catalog = Seed.exercises.associateBy { it.id }

    private fun ok(s: WorkoutSession, c: WorkoutCommand) = (engine.apply(s, c) { catalog[it] } as Outcome.Ok)

    private fun start() = engine.startWith(
        SessionId("s"), "t", null,
        listOf(
            SessionExercise(Seed.Ids.WALL_PUSH_UP, targetSets = 2, targetReps = 12, restSec = 30),
            SessionExercise(Seed.Ids.PUSH_UP, targetSets = 1),
            SessionExercise(Seed.Ids.LAT_PULLDOWN),
        ),
    )

    @Test fun advancesAfterTargetSets() {
        var s = start()
        s = ok(s, WorkoutCommand.AddSet(SetId("1"), Seed.Ids.WALL_PUSH_UP, Measurement(reps = 12))).session
        assertEquals(0, s.currentIndex)
        assertEquals(2, s.progress(0)!!.next)
        s = ok(s, WorkoutCommand.AddSet(SetId("2"), Seed.Ids.WALL_PUSH_UP, Measurement(reps = 12))).session
        assertTrue(s.progress(0)!!.complete)
        assertEquals(1, s.currentIndex)
        s = ok(s, WorkoutCommand.AddSet(SetId("3"), Seed.Ids.PUSH_UP, Measurement(reps = 10))).session
        // No target on lat pulldown: it's next because it has no sets yet.
        assertEquals(2, s.currentIndex)
    }

    @Test fun extraSetsBeyondTargetStayOnLastPendingExercise() {
        var s = engine.startWith(SessionId("s"), "t", null, listOf(SessionExercise(Seed.Ids.PUSH_UP, targetSets = 1)))
        s = ok(s, WorkoutCommand.AddSet(SetId("1"), Seed.Ids.PUSH_UP, Measurement(reps = 10))).session
        s = ok(s, WorkoutCommand.AddSet(SetId("2"), Seed.Ids.PUSH_UP, Measurement(reps = 8))).session
        assertEquals(0, s.currentIndex)
        assertEquals(2, s.progress(0)!!.done)
    }

    @Test fun setTargetsValidatesAndUpdates() {
        val s = start()
        val r = ok(s, WorkoutCommand.SetTargets(2, 3, 10, 45)).session
        assertEquals(SessionExercise(Seed.Ids.LAT_PULLDOWN, false, 3, 10, 45), r.exercises[2])
        assertEquals(45, r.restSecFor(Seed.Ids.LAT_PULLDOWN, 30))
        assertEquals(30, s.restSecFor(Seed.Ids.LAT_PULLDOWN, 30))
        assertTrue(engine.apply(s, WorkoutCommand.SetTargets(2, 0, null, null)) { catalog[it] } is Outcome.Rejected)
        assertTrue(engine.apply(s, WorkoutCommand.SetTargets(2, null, null, 2)) { catalog[it] } is Outcome.Rejected)
        assertFalse(ok(s, WorkoutCommand.SetTargets(0, 2, 12, 30)).changed)
    }

    @Test fun routineRestDefaultsToThirtySeconds() {
        assertTrue(Seed.pr3000Routine.entries.all { it.restSec == 30 })
        assertEquals(30, UserSettings().defaultRestSec)
    }
}
