package app.repulse.core.database

import android.content.Context
import androidx.test.core.app.ApplicationProvider
import androidx.test.ext.junit.runners.AndroidJUnit4
import app.repulse.core.model.HeartRateSample
import app.repulse.core.model.Measurement
import app.repulse.core.model.Seed
import app.repulse.core.model.SessionStatus
import app.repulse.core.model.SetId
import app.repulse.core.sync.Snapshot
import app.repulse.core.workout.WorkoutCommand
import app.repulse.core.workout.WorkoutController
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.test.runTest
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import java.time.Instant

/** Two databases standing in for the watch and the phone. */
@RunWith(AndroidJUnit4::class)
class SyncStoreTest {
    private val context: Context = ApplicationProvider.getApplicationContext()
    private lateinit var watch: RepulseDatabase
    private lateinit var phone: RepulseDatabase

    @Before fun setUp() = runTest {
        watch = RepulseDatabase.inMemory(context); phone = RepulseDatabase.inMemory(context)
        Seeder.ensureSeeded(watch); Seeder.ensureSeeded(phone)
    }

    @After fun tearDown() { watch.close(); phone.close() }

    private fun controller(db: RepulseDatabase) = WorkoutController(RoomSessionRepository(db), RoomCatalogRepository(db), AndroidWorkoutClock(context))

    @Test fun finishedWatchWorkoutReachesPhoneExactlyOnce() = runTest {
        val c = controller(watch)
        val s = c.start("Watch workout", null, listOf(Seed.Ids.WALL_PUSH_UP))
        c.dispatch(s.id, WorkoutCommand.AddSet(SetId("a"), Seed.Ids.WALL_PUSH_UP, Measurement(reps = 15)))
        RoomHeartRateRepository(watch).add(s.id, listOf(HeartRateSample(Instant.ofEpochMilli(1), 110), HeartRateSample(Instant.ofEpochMilli(2), 130)))

        // Not shared while open.
        assertTrue(SyncStore(watch).exportSessions().sessions.isEmpty())
        c.dispatch(s.id, WorkoutCommand.Finish)
        val snap = SyncStore(watch).exportSessions()
        assertEquals(1, snap.sessions.size)

        val first = SyncStore(phone).apply(snap, acceptTemplates = false)
        val again = SyncStore(phone).apply(snap, acceptTemplates = false)
        assertEquals(1, first.sessions)
        assertEquals(1, first.setRevisions)
        assertEquals(0, again.sessions)
        assertEquals(0, again.setRevisions)
        val onPhone = RoomSessionRepository(phone).session(s.id)!!
        assertEquals(15, onPhone.liveSets.single().measurement.reps)
        assertEquals(120, RoomHeartRateRepository(phone).summary(s.id)!!.avgBpm)
    }

    @Test fun watchCaloriesReachThePhoneAndOnlyGrow() = runTest {
        val c = controller(watch)
        val s = c.start("Watch workout", null, listOf(Seed.Ids.WALL_PUSH_UP))
        c.dispatch(s.id, WorkoutCommand.AddSet(SetId("a"), Seed.Ids.WALL_PUSH_UP, Measurement(reps = 15)))
        MeasuredCaloriesStore(watch).record(s.id.value, 180.0)
        c.dispatch(s.id, WorkoutCommand.Finish)

        val snap = SyncStore(watch).exportSessions()
        assertEquals(180.0, snap.calories.single().totalKcal, 0.001)
        SyncStore(phone).apply(snap, acceptTemplates = false)
        assertEquals(180.0, MeasuredCaloriesStore(phone).get(s.id.value)!!, 0.001)

        // An older, smaller total never replaces a larger one.
        SyncStore(phone).apply(snap.copy(calories = listOf(snap.calories.single().copy(totalKcal = 90.0))), acceptTemplates = false)
        assertEquals(180.0, MeasuredCaloriesStore(phone).get(s.id.value)!!, 0.001)
    }

    @Test fun phoneSharesBodyWeightWithTheWatch() = runTest {
        SyncStore(phone).shareBodyWeight(82.5)
        val templates = SyncStore(phone).exportTemplates()
        SyncStore(watch).apply(Snapshot(emptyList(), templates = templates), acceptTemplates = true)
        assertEquals(82.5, SyncStore(watch).observeBodyWeight().first()!!, 0.001)

        SyncStore(phone).shareBodyWeight(null)
        SyncStore(watch).apply(Snapshot(emptyList(), templates = SyncStore(phone).exportTemplates()), acceptTemplates = true)
        assertNull(SyncStore(watch).observeBodyWeight().first())
    }

    @Test fun phoneCorrectionAndDeletionFlowBackAndAreNotResurrected() = runTest {
        val c = controller(watch)
        val s = c.start("t", null, listOf(Seed.Ids.WALL_PUSH_UP))
        c.dispatch(s.id, WorkoutCommand.AddSet(SetId("a"), Seed.Ids.WALL_PUSH_UP, Measurement(reps = 10)))
        c.dispatch(s.id, WorkoutCommand.Finish)
        SyncStore(phone).apply(SyncStore(watch).exportSessions(), false)

        // Phone corrects the set, then deletes the workout.
        val p = controller(phone)
        p.dispatch(s.id, WorkoutCommand.AmendSet(SetId("a"), Measurement(reps = 12)))
        SyncStore(watch).apply(SyncStore(phone).exportSessions(), false)
        assertEquals(12, RoomSessionRepository(watch).session(s.id)!!.liveSets.single().measurement.reps)

        p.dispatch(s.id, WorkoutCommand.DeleteSession)
        val stale = Snapshot(SyncStore(watch).exportSessions().sessions) // watch's older, undeleted copy
        SyncStore(watch).apply(SyncStore(phone).exportSessions(), false)
        assertEquals(SessionStatus.DELETED, RoomSessionRepository(watch).session(s.id)!!.status)
        // An older copy arriving later can't bring it back.
        SyncStore(phone).apply(stale, false)
        assertEquals(SessionStatus.DELETED, RoomSessionRepository(phone).session(s.id)!!.status)
    }

    @Test fun workoutBackupRoundTripsAndRestoresOnce() = runTest {
        val c = controller(watch)
        val s = c.start("Backed up workout", null, listOf(Seed.Ids.WALL_PUSH_UP))
        c.dispatch(s.id, WorkoutCommand.AddSet(SetId("backup-set"), Seed.Ids.WALL_PUSH_UP, Measurement(reps = 12)))
        c.dispatch(s.id, WorkoutCommand.Finish)
        val source = SyncStore(watch)
        val decoded = WorkoutBackupCodec.decode(
            WorkoutBackupCodec.encode(source.exportSessions(), source.exportTemplates().exercises),
        )
        val destination = SyncStore(phone)
        assertEquals(1, destination.restoreWorkouts(decoded).sessions)
        assertEquals(0, destination.restoreWorkouts(decoded).sessions)
        assertEquals(12, RoomSessionRepository(phone).session(s.id)!!.liveSets.single().measurement.reps)
    }

    @Test fun openWorkoutIsNeverOverwritten() = runTest {
        val c = controller(watch)
        val open = c.start("open", null, listOf(Seed.Ids.WALL_PUSH_UP))
        val fake = SyncStore(watch).exportSessions().copy(
            sessions = listOf(app.repulse.core.sync.SessionDto(open.id.value, "x", null, "FINISHED", 0, 0, revision = 99)),
        )
        SyncStore(watch).apply(fake, false)
        assertEquals(SessionStatus.ACTIVE, RoomSessionRepository(watch).session(open.id)!!.status)
    }

    @Test fun watchTakesPhoneTemplatesButPhoneIgnoresWatchTemplates() = runTest {
        RoomEquipmentRepository(phone).addRod(app.repulse.core.model.Side.LEFT, 15)
        RoomSettingsRepository(phone).update { it.copy(defaultRestSec = 45) }
        val t = SyncStore(phone).exportTemplates()
        SyncStore(watch).apply(Snapshot(emptyList(), templates = t), acceptTemplates = true)
        assertEquals(11, RoomEquipmentRepository(watch).inventory().rods.size)
        assertEquals(45, RoomSettingsRepository(watch).get().defaultRestSec)
        SyncStore(phone).apply(Snapshot(emptyList(), templates = SyncStore(watch).exportTemplates().copy(rods = emptyList(), settings = mapOf("settings.rest_sec" to "90"))), acceptTemplates = false)
        assertEquals(45, RoomSettingsRepository(phone).get().defaultRestSec)
    }

    @Test fun pairingIsStoredAndCleared() = runTest {
        val store = SyncStore(phone)
        assertNull(store.pairing())
        val id = store.installationId()
        assertEquals(id, store.installationId())
        store.savePairing(app.repulse.core.sync.PeerInfo("w", "Watch"), ByteArray(32) { 7 })
        assertEquals("w", store.pairing()!!.peer.installationId)
        store.clearPairing()
        assertNull(store.pairing())
    }
}
