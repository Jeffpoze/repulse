package app.repulse.core.workout

import app.repulse.core.model.ExerciseKind
import app.repulse.core.model.Measurement
import app.repulse.core.model.RodId
import app.repulse.core.model.RodInventory
import app.repulse.core.model.RodMath
import app.repulse.core.model.RodSelection
import app.repulse.core.model.Seed
import app.repulse.core.model.SessionId
import app.repulse.core.model.SessionMath
import app.repulse.core.model.SessionStatus
import app.repulse.core.model.SetId
import app.repulse.core.model.Side
import app.repulse.core.model.Weight
import app.repulse.core.model.WeightUnit
import app.repulse.core.model.WorkoutSession
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class WorkoutEngineTest {
    private val clock = FakeClock()
    private val engine = WorkoutEngine(clock)
    private val catalog = Seed.exercises.associateBy { it.id }
    private val inv = RodInventory(Seed.stockRods)

    private fun start(): WorkoutSession =
        engine.start(SessionId("s1"), Seed.PR3000_ROUTINE_NAME, Seed.Ids.PR3000_ROUTINE, Seed.pr3000Routine.entries.map { it.exerciseId })

    private fun ok(s: WorkoutSession, c: WorkoutCommand): Outcome.Ok {
        val o = engine.apply(s, c) { catalog[it] }
        assertTrue("expected Ok but was $o", o is Outcome.Ok)
        return o as Outcome.Ok
    }

    private fun rejected(s: WorkoutSession, c: WorkoutCommand): WorkoutError =
        (engine.apply(s, c) { catalog[it] } as Outcome.Rejected).error

    private fun rods(vararg ids: String) = RodMath.snapshot(RodSelection(ids.map { RodId(it) }.toSet()), inv)

    @Test fun latPulldownAcceptanceScenario() {
        var s = start()
        s = ok(s, WorkoutCommand.SelectExercise(2)).session
        assertEquals(Seed.Ids.LAT_PULLDOWN, s.currentExerciseId)

        val first = rods("rod.L.50", "rod.L.30", "rod.R.50", "rod.R.30")
        val r1 = ok(s, WorkoutCommand.AddSet(SetId("set1"), Seed.Ids.LAT_PULLDOWN, Measurement(reps = 10, rods = first)))
        s = r1.session
        assertEquals(1, r1.appended.size)

        // Change one side for the next set.
        val second = rods("rod.L.50", "rod.L.30", "rod.R.50", "rod.R.10a")
        s = ok(s, WorkoutCommand.AddSet(SetId("set2"), Seed.Ids.LAT_PULLDOWN, Measurement(reps = 8, rods = second))).session

        val sets = s.setsFor(Seed.Ids.LAT_PULLDOWN)
        assertEquals(80, sets[0].measurement.rods!!.nominalLb(Side.LEFT))
        assertEquals(80, sets[0].measurement.rods!!.nominalLb(Side.RIGHT))
        assertEquals(60, sets[1].measurement.rods!!.nominalLb(Side.RIGHT))
        assertEquals(first, sets[0].measurement.rods)
    }

    @Test fun duplicateAddSetIsIdempotent() {
        val s = start()
        val cmd = WorkoutCommand.AddSet(SetId("a"), Seed.Ids.WALL_PUSH_UP, Measurement(reps = 15))
        val once = ok(s, cmd).session
        val twice = ok(once, cmd)
        assertFalse(twice.changed)
        assertEquals(1, twice.session.liveSets.size)
    }

    @Test fun wallPushUpsAreBodyweightWithoutRods() {
        val s = start()
        assertEquals(ExerciseKind.BODYWEIGHT, catalog.getValue(Seed.Ids.WALL_PUSH_UP).kind)
        val err = rejected(s, WorkoutCommand.AddSet(SetId("a"), Seed.Ids.WALL_PUSH_UP, Measurement(reps = 15, rods = rods("rod.L.5"))))
        assertTrue(err is WorkoutError.Invalid)
    }

    @Test fun amendWritesNewRevisionAndKeepsOriginal() {
        var s = start()
        s = ok(s, WorkoutCommand.AddSet(SetId("a"), Seed.Ids.CHEST_PRESS, Measurement(reps = 10, rods = rods("rod.L.30", "rod.R.30")))).session
        val amended = ok(s, WorkoutCommand.AmendSet(SetId("a"), Measurement(reps = 12, rods = rods("rod.L.30", "rod.R.30"))))
        assertEquals(2, amended.appended.single().revision)
        assertEquals(12, amended.session.liveSets.single().measurement.reps)
    }

    @Test fun deleteWritesTombstone() {
        var s = start()
        s = ok(s, WorkoutCommand.AddSet(SetId("a"), Seed.Ids.WALL_PUSH_UP, Measurement(reps = 10))).session
        val del = ok(s, WorkoutCommand.DeleteSet(SetId("a")))
        assertTrue(del.appended.single().deleted)
        assertTrue(del.session.liveSets.isEmpty())
        assertFalse(ok(del.session, WorkoutCommand.DeleteSet(SetId("a"))).changed)
    }

    @Test fun repeatedFinishIsNoOpAndActionsAfterFinishAreRejected() {
        var s = start()
        clock.advance(60_000)
        s = ok(s, WorkoutCommand.Finish).session
        assertEquals(SessionStatus.FINISHED, s.status)
        assertEquals(60_000, s.clock.accumulatedMs)
        assertFalse(ok(s, WorkoutCommand.Finish).changed)
        assertEquals(WorkoutError.NotActive, rejected(s, WorkoutCommand.AddSet(SetId("x"), Seed.Ids.WALL_PUSH_UP, Measurement(reps = 1))))
        assertEquals(WorkoutError.NotActive, rejected(s, WorkoutCommand.StartRest(60)))
    }

    @Test fun historyCorrectionAllowedAfterFinish() {
        var s = start()
        s = ok(s, WorkoutCommand.AddSet(SetId("a"), Seed.Ids.WALL_PUSH_UP, Measurement(reps = 10))).session
        s = ok(s, WorkoutCommand.Finish).session
        s = ok(s, WorkoutCommand.AmendSet(SetId("a"), Measurement(reps = 11))).session
        assertEquals(11, s.liveSets.single().measurement.reps)
        s = ok(s, WorkoutCommand.DeleteSession).session
        assertEquals(SessionStatus.DELETED, s.status)
    }

    @Test fun pausedSessionRejectsSetsAndStopsActiveTime() {
        var s = start()
        clock.advance(10_000)
        s = ok(s, WorkoutCommand.Pause).session
        clock.advance(50_000)
        assertEquals(WorkoutError.NotActive, rejected(s, WorkoutCommand.AddSet(SetId("x"), Seed.Ids.WALL_PUSH_UP, Measurement(reps = 1))))
        s = ok(s, WorkoutCommand.Resume).session
        clock.advance(5_000)
        assertEquals(15_000, ActiveTime.elapsedMs(s.clock, clock))
    }

    @Test fun activeTimeSurvivesReboot() {
        val s = start()
        clock.advance(30_000)
        clock.reboot(downtimeMs = 20_000)
        assertEquals(50_000, ActiveTime.elapsedMs(s.clock, clock))
    }

    @Test fun skipAdvancesAndMoveKeepsCurrent() {
        var s = start()
        s = ok(s, WorkoutCommand.SetSkipped(0, true)).session
        assertEquals(1, s.currentIndex)
        s = ok(s, WorkoutCommand.MoveExercise(1, 4)).session
        assertEquals(Seed.Ids.CHEST_PRESS, s.currentExerciseId)
        assertEquals(4, s.currentIndex)
        assertEquals(WorkoutError.OutOfRange("exercise"), rejected(s, WorkoutCommand.SelectExercise(9)))
    }

    @Test fun addingSetForNewExerciseAppendsIt() {
        var s = start()
        s = ok(s, WorkoutCommand.AddSet(SetId("a"), app.repulse.core.model.ExerciseId("ex.fw.deadlift"), Measurement(reps = 5, weight = Weight(225.0, WeightUnit.LB)))).session
        assertEquals(7, s.exercises.size)
        assertEquals(6, s.currentIndex)
    }

    @Test fun volumeKeepsFreeWeightRodsAndBodyweightSeparate() {
        var s = start()
        s = ok(s, WorkoutCommand.AddSet(SetId("a"), app.repulse.core.model.ExerciseId("ex.fw.deadlift"), Measurement(reps = 5, weight = Weight(200.0, WeightUnit.LB)))).session
        s = ok(s, WorkoutCommand.AddSet(SetId("b"), Seed.Ids.WALL_PUSH_UP, Measurement(reps = 12))).session
        s = ok(s, WorkoutCommand.AddSet(SetId("c"), Seed.Ids.LAT_PULLDOWN, Measurement(reps = 10, rods = rods("rod.L.50", "rod.R.50")))).session
        val t = SessionMath.totals(s) { catalog[it]?.kind }
        assertEquals(1000.0, t.freeWeightVolumeLb, 1e-9)
        assertEquals(12, t.bodyweightReps)
        assertEquals(1, t.rodSets)
    }

    @Test fun revisionIncreasesOnlyOnChange() {
        val s = start()
        val r = ok(s, WorkoutCommand.SelectExercise(0))
        assertFalse(r.changed)
        assertEquals(s.revision, r.session.revision)
        assertEquals(s.revision + 1, ok(s, WorkoutCommand.SelectExercise(1)).session.revision)
    }
}
