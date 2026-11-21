package app.repulse.core.database

import android.content.Context
import androidx.test.core.app.ApplicationProvider
import androidx.test.ext.junit.runners.AndroidJUnit4
import app.repulse.core.model.Measurement
import app.repulse.core.model.RodId
import app.repulse.core.model.RodMath
import app.repulse.core.model.RodSelection
import app.repulse.core.model.Seed
import app.repulse.core.model.SessionId
import app.repulse.core.model.SetId
import app.repulse.core.model.Side
import app.repulse.core.workout.Outcome
import app.repulse.core.workout.WorkoutCommand
import app.repulse.core.workout.WorkoutController
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.test.runTest
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Assert.fail
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith

@RunWith(AndroidJUnit4::class)
class DatabaseTest {
    private val context: Context = ApplicationProvider.getApplicationContext()
    private val name = "repulse-test.db"
    private lateinit var db: RepulseDatabase

    private fun open(): RepulseDatabase =
        androidx.room.Room.databaseBuilder(context, RepulseDatabase::class.java, name).build()

    @Before fun setUp() {
        context.deleteDatabase(name)
        db = open()
    }

    @After fun tearDown() {
        db.close()
        context.deleteDatabase(name)
    }

    private fun controller(d: RepulseDatabase) =
        WorkoutController(RoomSessionRepository(d), RoomCatalogRepository(d), AndroidWorkoutClock(context))

    @Test fun seedIsIdempotentAndOrdered() = runTest {
        Seeder.ensureSeeded(db)
        Seeder.ensureSeeded(db)
        val routine = RoomCatalogRepository(db).routine(Seed.Ids.PR3000_ROUTINE)!!
        assertEquals(Seed.pr3000Routine.entries.map { it.exerciseId }, routine.entries.map { it.exerciseId })
        assertEquals(10, RoomEquipmentRepository(db).inventory().rods.size)
    }

    @Test fun rodSnapshotsSurviveRestartAndInventoryEdits() = runTest {
        Seeder.ensureSeeded(db)
        val inv = RoomEquipmentRepository(db).inventory()
        val c = controller(db)
        val session = c.startRoutine(Seed.Ids.PR3000_ROUTINE)!!
        c.dispatch(session.id, WorkoutCommand.SelectExercise(2))
        val first = RodMath.snapshot(RodSelection(setOf("rod.L.50", "rod.L.30", "rod.R.50", "rod.R.30").map { RodId(it) }.toSet()), inv)
        assertTrue(c.dispatch(session.id, WorkoutCommand.AddSet(SetId("s1"), Seed.Ids.LAT_PULLDOWN, Measurement(reps = 10, rods = first))) is Outcome.Ok)
        val second = RodMath.snapshot(RodSelection(setOf("rod.L.50", "rod.L.30", "rod.R.30").map { RodId(it) }.toSet()), inv)
        assertTrue(c.dispatch(session.id, WorkoutCommand.AddSet(SetId("s2"), Seed.Ids.LAT_PULLDOWN, Measurement(reps = 8, rods = second))) is Outcome.Ok)

        // Equipment edit after the fact must not rewrite history.
        RoomEquipmentRepository(db).setRetired(RodId("rod.L.50"), true)

        db.close()
        db = open()
        val reloaded = RoomSessionRepository(db).session(session.id)!!
        val sets = reloaded.setsFor(Seed.Ids.LAT_PULLDOWN)
        assertEquals(2, sets.size)
        assertEquals(first, sets[0].measurement.rods)
        assertEquals(80, sets[0].measurement.rods!!.nominalLb(Side.RIGHT))
        assertEquals(30, sets[1].measurement.rods!!.nominalLb(Side.RIGHT))
        assertEquals(second, RoomSessionRepository(db).lastRodLoad(Seed.Ids.LAT_PULLDOWN))
    }

    @Test fun amendKeepsEveryRevision() = runTest {
        Seeder.ensureSeeded(db)
        val c = controller(db)
        val s = c.start("t", null, listOf(Seed.Ids.WALL_PUSH_UP))
        c.dispatch(s.id, WorkoutCommand.AddSet(SetId("a"), Seed.Ids.WALL_PUSH_UP, Measurement(reps = 10)))
        c.dispatch(s.id, WorkoutCommand.Finish)
        c.dispatch(s.id, WorkoutCommand.AmendSet(SetId("a"), Measurement(reps = 12)))
        val repo = RoomSessionRepository(db)
        assertEquals(listOf(10, 12), repo.revisions(SetId("a")).map { it.measurement.reps })
        assertEquals(12, repo.session(s.id)!!.liveSets.single().measurement.reps)
        assertEquals(1, repo.observeHistory().first().single().setCount)
    }

    @Test fun activeSessionRecoversAfterRestart() = runTest {
        Seeder.ensureSeeded(db)
        val c = controller(db)
        val s = c.start("t", null, listOf(Seed.Ids.WALL_PUSH_UP))
        c.dispatch(s.id, WorkoutCommand.StartRest(90))
        db.close()
        db = open()
        val active = RoomSessionRepository(db).active()!!
        assertEquals(s.id, active.id)
        assertEquals(90, active.rest!!.durationSec)
        // Starting again returns the open session instead of creating a second one.
        assertEquals(s.id, controller(db).start("other", null, emptyList()).id)
    }

    @Test fun failedAggregateWriteRollsBack() = runTest {
        val dao = db.sessionDao()
        val session = SessionEntity(
            "rollback", "t", null, "ACTIVE", 0, 0, null, null, 0, 0, null, null, null,
            null, null, null, null, null, false, 1,
        )
        val dupes = listOf(
            SessionExerciseEntity("rollback", 0, "a", false),
            SessionExerciseEntity("rollback", 0, "b", false),
        )
        try {
            dao.saveAggregate(session, dupes, emptyList())
            fail("expected constraint failure")
        } catch (expected: Exception) {
        }
        assertNull(dao.session("rollback"))
        assertNull(RoomSessionRepository(db).session(SessionId("rollback")))
    }
}
