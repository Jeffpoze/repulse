package app.repulse.core.sync

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertTrue
import org.junit.Assert.fail
import org.junit.Test
import java.io.PipedInputStream
import java.io.PipedOutputStream
import kotlin.concurrent.thread

class SyncTest {
    private val phone = PeerInfo("phone-install", "Pixel 9")
    private val watch = PeerInfo("watch-install", "Galaxy Watch Ultra")

    /** Two connected framed streams, like the two ends of a socket. */
    private fun pipe(): Pair<FramedStream, FramedStream> {
        val aOut = PipedOutputStream(); val bIn = PipedInputStream(aOut, 1 shl 20)
        val bOut = PipedOutputStream(); val aIn = PipedInputStream(bOut, 1 shl 20)
        return FramedStream(aIn, aOut) to FramedStream(bIn, bOut)
    }

    private fun <T> onThread(block: () -> T): () -> T {
        var result: Result<T>? = null
        val t = thread { result = runCatching(block) }
        return { t.join(10_000); result!!.getOrThrow() }
    }

    @Test fun pairingShowsTheSameCodeAndSharesAKey() {
        val (watchIo, phoneIo) = pipe()
        val phoneSide = onThread {
            val p = Handshake.serverPair(phoneIo, Handshake.readClientHello(phoneIo), phone, accepting = true)
            // The encrypted channel works both ways.
            val got = p.channel.receive()
            p.channel.send(PairConfirm)
            p to got
        }
        val w = Handshake.clientPair(watchIo, watch)
        w.channel.send(PairConfirm)
        assertEquals(PairConfirm, w.channel.receive())
        val (p, got) = phoneSide()
        assertEquals(PairConfirm, got)
        assertEquals(6, w.code.length)
        assertEquals(w.code, p.code)
        assertTrue(w.pairKey.contentEquals(p.pairKey))
        assertEquals(phone, w.peer)
        assertEquals(watch, p.peer)
    }

    @Test fun phoneRejectsPairingUnlessAskedTo() {
        val (watchIo, phoneIo) = pipe()
        val phoneSide = onThread { runCatching { Handshake.serverPair(phoneIo, Handshake.readClientHello(phoneIo), phone, accepting = false) } }
        try {
            Handshake.clientPair(watchIo, watch)
            fail("expected rejection")
        } catch (e: SyncProtocolException) {
            assertTrue(e.message!!.contains("Pair a watch"))
        }
        assertTrue(phoneSide().isFailure)
    }

    @Test fun pairedDevicesSyncAndExchangeSnapshots() {
        val key = Crypto.randomBytes(32)
        val (watchIo, phoneIo) = pipe()
        val phoneSide = onThread {
            val ch = Handshake.serverSync(phoneIo, Handshake.readClientHello(phoneIo), phone, key, watch.installationId)
            val got = ch.receive() as Snapshot
            ch.send(Ack(got.sessions.size, got.sessions.sumOf { it.sets.size }))
            got
        }
        val ch = Handshake.clientSync(watchIo, watch, key, phone.installationId)
        val snapshot = Snapshot(listOf(session("s1", 3, "FINISHED", sets = 2)), listOf(HeartRateDto("s1", 1000, 120)))
        ch.send(snapshot)
        assertEquals(Ack(1, 2), ch.receive())
        assertEquals(snapshot, phoneSide())
    }

    @Test fun wrongKeyIsRejected() {
        val (watchIo, phoneIo) = pipe()
        val phoneSide = onThread { runCatching { Handshake.serverSync(phoneIo, Handshake.readClientHello(phoneIo), phone, Crypto.randomBytes(32), watch.installationId) } }
        runCatching { Handshake.clientSync(watchIo, watch, Crypto.randomBytes(32), phone.installationId) }
        val result = phoneSide()
        assertTrue(result.isFailure)
        assertTrue(result.exceptionOrNull() is SyncProtocolException)
    }

    @Test fun unknownWatchIsRejected() {
        val key = Crypto.randomBytes(32)
        val (watchIo, phoneIo) = pipe()
        val phoneSide = onThread { runCatching { Handshake.serverSync(phoneIo, Handshake.readClientHello(phoneIo), phone, key, "another-watch") } }
        val result = runCatching { Handshake.clientSync(watchIo, watch, key, phone.installationId) }
        assertTrue(result.exceptionOrNull()?.message!!.contains("different watch"))
        assertTrue(phoneSide().isFailure)
    }

    @Test fun tamperedFrameFailsAuthentication() {
        val key = Crypto.randomBytes(32)
        val (a, b) = pipe()
        // Capture a frame, flip a bit, and deliver it.
        val (rawA, rawB) = pipe()
        val sender = SecureChannel(rawA, key, isClient = true)
        sender.send(Ping)
        val frame = rawB.read()
        frame[frame.size - 1] = (frame[frame.size - 1].toInt() xor 1).toByte()
        a.write(frame)
        try {
            SecureChannel(b, key, isClient = false).receive()
            fail("expected authentication failure")
        } catch (e: SyncProtocolException) {
            assertTrue(e.message!!.contains("authentication"))
        }
    }

    @Test fun replayedFrameIsRejected() {
        val key = Crypto.randomBytes(32)
        val (a, b) = pipe()
        val (rawA, rawB) = pipe()
        SecureChannel(rawA, key, isClient = true).send(Ping)
        val frame = rawB.read()
        a.write(frame)
        a.write(frame)
        val receiver = SecureChannel(b, key, isClient = false)
        assertEquals(Ping, receiver.receive())
        try {
            receiver.receive()
            fail("replay should fail")
        } catch (e: SyncProtocolException) {
        }
    }

    @Test fun codesDifferForDifferentKeys() {
        val a = Handshake.comparisonCode(byteArrayOf(1), byteArrayOf(2), byteArrayOf(3), byteArrayOf(4))
        val b = Handshake.comparisonCode(byteArrayOf(1), byteArrayOf(9), byteArrayOf(3), byteArrayOf(4))
        assertNotEquals(a, b)
    }

    @Test fun mergeRules() {
        assertTrue(SyncRules.incomingSessionWins(null, null, 1, "FINISHED"))
        assertTrue(SyncRules.incomingSessionWins(3, "FINISHED", 4, "FINISHED"))
        assertFalse(SyncRules.incomingSessionWins(4, "FINISHED", 3, "FINISHED"))
        assertFalse(SyncRules.incomingSessionWins(3, "FINISHED", 3, "FINISHED"))
        // Tombstones win ties and can't be revived by an older copy.
        assertTrue(SyncRules.incomingSessionWins(5, "FINISHED", 5, "DELETED"))
        assertFalse(SyncRules.incomingSessionWins(6, "DELETED", 5, "FINISHED"))
        assertFalse(SyncRules.incomingSessionWins(6, "DELETED", 6, "FINISHED"))
        // An open local workout is never overwritten.
        assertFalse(SyncRules.incomingSessionWins(1, "ACTIVE", 9, "FINISHED"))
    }

    @Test fun validation() {
        assertTrue(SyncRules.validSession(session("ok", 1, "FINISHED", sets = 1)))
        assertFalse(SyncRules.validSession(session("open", 1, "ACTIVE")))
        assertFalse(SyncRules.validSession(session("", 1, "FINISHED")))
        assertFalse(SyncRules.validSession(session("x", 0, "FINISHED")))
        assertFalse(SyncRules.validSet(SetRevisionDto("s", 1, "e", reps = 5000, completedAtMs = 0, offsetSec = 0)))
        assertFalse(SyncRules.validHeartRate(HeartRateDto("s", 0, 0)))
        assertTrue(SyncRules.validCalories(CaloriesDto("s", 312.5)))
        assertFalse(SyncRules.validCalories(CaloriesDto("s", -1.0)))
        assertFalse(SyncRules.validCalories(CaloriesDto("s", Double.NaN)))
        assertFalse(SyncRules.validCalories(CaloriesDto("", 10.0)))
    }

    @Test fun caloriesRoundTripAndOlderPeersStillDecode() {
        val msg: SyncMessage = Snapshot(emptyList(), calories = listOf(CaloriesDto("w1", 250.0)), liveCalories = CaloriesDto("p1", 40.0))
        assertEquals(msg, SyncJson.decodeFromString(SyncMessage.serializer(), SyncJson.encodeToString(SyncMessage.serializer(), msg)))
        // A snapshot from a build without calories decodes with none.
        val old = SyncJson.decodeFromString(SyncMessage.serializer(), """{"t":"snapshot","sessions":[]}""") as Snapshot
        assertEquals(emptyList<CaloriesDto>(), old.calories)
        assertEquals(null, old.liveCalories)
    }

    @Test fun routeRoundTripsAndOlderPeersStillDecode() {
        val msg: SyncMessage = Snapshot(emptyList(), route = listOf(RoutePointDto("w1", 1_000, 43.65, -79.38, 4.5f, 88.0), RoutePointDto("w1", 3_000, 43.651, -79.381, 6f)))
        assertEquals(msg, SyncJson.decodeFromString(SyncMessage.serializer(), SyncJson.encodeToString(SyncMessage.serializer(), msg)))
        val old = SyncJson.decodeFromString(SyncMessage.serializer(), """{"t":"snapshot","sessions":[]}""") as Snapshot
        assertEquals(emptyList<RoutePointDto>(), old.route)
    }

    @Test fun implausibleRoutePointsAreRejected() {
        assertTrue(SyncRules.validRoutePoint(RoutePointDto("s", 0, 43.65, -79.38, 5f, 90.0)))
        assertFalse(SyncRules.validRoutePoint(RoutePointDto("s", 0, 95.0, -79.38, 5f)))
        assertFalse(SyncRules.validRoutePoint(RoutePointDto("s", 0, 43.65, Double.NaN, 5f)))
        assertFalse(SyncRules.validRoutePoint(RoutePointDto("s", 0, 43.65, -79.38, 500f)))
        assertFalse(SyncRules.validRoutePoint(RoutePointDto("s", 0, 43.65, -79.38, 5f, 20_000.0)))
    }

    @Test fun messagesRoundTripAsJson() {
        val msg: SyncMessage = StartRoutine("r1", "routine.pr3000.full_body")
        assertEquals(msg, SyncJson.decodeFromString(SyncMessage.serializer(), SyncJson.encodeToString(SyncMessage.serializer(), msg)))
    }

    private fun session(id: String, revision: Long, status: String, sets: Int = 0) = SessionDto(
        id = id, title = "Workout", status = status, startedAtMs = 0, startOffsetSec = 0, revision = revision,
        exercises = listOf(SessionExerciseDto(0, "ex.bw.push_up")),
        sets = (1..sets).map { SetRevisionDto("$id-$it", 1, "ex.bw.push_up", reps = 10, completedAtMs = it.toLong(), offsetSec = 0) },
    )
}
