package app.repulse.core.database

import android.content.Context
import android.database.sqlite.SQLiteDatabase
import androidx.room.Room
import androidx.test.core.app.ApplicationProvider
import androidx.test.ext.junit.runners.AndroidJUnit4
import app.repulse.core.model.HeartRateSample
import app.repulse.core.model.Measurement
import app.repulse.core.model.Seed
import app.repulse.core.model.SetId
import app.repulse.core.workout.WorkoutCommand
import app.repulse.core.workout.WorkoutController
import kotlinx.coroutines.test.runTest
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Test
import org.junit.runner.RunWith
import java.time.Instant

@RunWith(AndroidJUnit4::class)
class MigrationTest {
    private val context: Context = ApplicationProvider.getApplicationContext()
    private val name = "repulse-migration-test.db"

    @After fun tearDown() { context.deleteDatabase(name) }

    private fun open() = Room.databaseBuilder(context, RepulseDatabase::class.java, name).addMigrations(*ALL_MIGRATIONS).build()

    @Test fun v3MigrationQueuesAndSuppressesWithoutDeletingHistory() = runTest {
        var db = open()
        Seeder.ensureSeeded(db)
        val controller = WorkoutController(RoomSessionRepository(db), RoomCatalogRepository(db), AndroidWorkoutClock(context))
        val session = controller.start("Migration fixture", null, listOf(Seed.Ids.WALL_PUSH_UP))
        db.close()
        SQLiteDatabase.openDatabase(context.getDatabasePath(name).path, null, SQLiteDatabase.OPEN_READWRITE).use { raw ->
            raw.execSQL("DROP TRIGGER IF EXISTS nj_session_insert")
            raw.execSQL("DROP TRIGGER IF EXISTS nj_session_update")
            raw.execSQL("DROP TABLE nj_outbox")
            raw.version = 3
        }
        db = open()
        val resumed = WorkoutController(RoomSessionRepository(db), RoomCatalogRepository(db), AndroidWorkoutClock(context))
        resumed.dispatch(session.id, WorkoutCommand.Finish)
        val queue = db.journalOutboxDao()
        val row = queue.pending().single()
        assertEquals(session.id.value, row.sessionId)
        queue.acknowledge(row.sessionId, row.updated - 1)
        assertEquals(1, queue.pending().size)
        queue.suppress(row.sessionId, row.updated + 1)
        assertEquals(0, queue.pending().size)
        assertEquals("FINISHED", RoomSessionRepository(db).session(session.id)?.status?.name)
        db.close()
    }

    @Test fun v4DatabaseKeepsWorkoutsAndGainsRoutes() = runTest {
        var db = open()
        Seeder.ensureSeeded(db)
        val controller = WorkoutController(RoomSessionRepository(db), RoomCatalogRepository(db), AndroidWorkoutClock(context))
        val session = controller.start("Route fixture", null, listOf(Seed.Ids.WALL_PUSH_UP))
        db.close()
        SQLiteDatabase.openDatabase(context.getDatabasePath(name).path, null, SQLiteDatabase.OPEN_READWRITE).use { raw ->
            raw.execSQL("DROP TABLE route_point")
            raw.version = 4
        }
        db = open()
        assertEquals("Route fixture", RoomSessionRepository(db).session(session.id)?.title)
        val routes = RoomRouteRepository(db)
        routes.add(session.id, listOf(app.repulse.core.model.RoutePoint(1_000, 43.65, -79.38, 5f, 90.0), app.repulse.core.model.RoutePoint(3_000, 43.651, -79.381, 6f, null)))
        assertEquals(2, routes.points(session.id).size)
        db.close()
    }

    @Test fun v1DatabaseKeepsDataAndGainsHeartRate() = runTest {
        context.deleteDatabase(name)
        // Build a database with real data, then turn it back into the v1 shape.
        var db = open()
        Seeder.ensureSeeded(db)
        val c = WorkoutController(RoomSessionRepository(db), RoomCatalogRepository(db), AndroidWorkoutClock(context))
        val s = c.start("t", null, listOf(Seed.Ids.WALL_PUSH_UP))
        c.dispatch(s.id, WorkoutCommand.AddSet(SetId("a"), Seed.Ids.WALL_PUSH_UP, Measurement(reps = 12)))
        db.close()
        SQLiteDatabase.openDatabase(context.getDatabasePath(name).path, null, SQLiteDatabase.OPEN_READWRITE).use { raw ->
            raw.execSQL("DROP TRIGGER IF EXISTS nj_session_insert")
            raw.execSQL("DROP TRIGGER IF EXISTS nj_session_update")
            raw.execSQL("DROP TABLE nj_outbox")
            raw.execSQL("DROP TABLE heart_rate_sample")
            // session_exercise exactly as Room created it before v3 (from schemas/2.json).
            raw.execSQL(
                "CREATE TABLE `se_v1` (`sessionId` TEXT NOT NULL, `position` INTEGER NOT NULL, `exerciseId` TEXT NOT NULL, " +
                    "`skipped` INTEGER NOT NULL, PRIMARY KEY(`sessionId`, `position`), FOREIGN KEY(`sessionId`) " +
                    "REFERENCES `session`(`id`) ON UPDATE NO ACTION ON DELETE CASCADE )",
            )
            raw.execSQL("INSERT INTO se_v1 SELECT sessionId, position, exerciseId, skipped FROM session_exercise")
            raw.execSQL("DROP TABLE session_exercise")
            raw.execSQL("ALTER TABLE se_v1 RENAME TO session_exercise")
            raw.version = 1
        }

        // Reopening runs MIGRATION_1_2 and MIGRATION_2_3; Room then validates the schema.
        db = open()
        val reloaded = RoomSessionRepository(db).session(s.id)!!
        assertEquals(12, reloaded.liveSets.single().measurement.reps)
        assertEquals(null, reloaded.exercises.single().targetSets)
        val hr = RoomHeartRateRepository(db)
        hr.add(s.id, listOf(HeartRateSample(Instant.ofEpochMilli(1000), 120), HeartRateSample(Instant.ofEpochMilli(2000), 0)))
        assertEquals(1, hr.summary(s.id)!!.count)
        db.close()
    }
}
