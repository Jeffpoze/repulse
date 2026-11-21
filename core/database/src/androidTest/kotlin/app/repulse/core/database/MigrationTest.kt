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
            raw.execSQL("DROP TABLE heart_rate_sample")
            raw.version = 1
        }

        // Reopening runs MIGRATION_1_2; Room then validates the schema against the entities.
        db = open()
        val reloaded = RoomSessionRepository(db).session(s.id)!!
        assertEquals(12, reloaded.liveSets.single().measurement.reps)
        val hr = RoomHeartRateRepository(db)
        hr.add(s.id, listOf(HeartRateSample(Instant.ofEpochMilli(1000), 120), HeartRateSample(Instant.ofEpochMilli(2000), 0)))
        assertEquals(1, hr.summary(s.id)!!.count)
        db.close()
    }
}
