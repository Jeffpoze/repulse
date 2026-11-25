package app.repulse.core.sync

import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Test

class CloudSyncTest {
    private val secret = ByteArray(32) { it.toByte() }
    private val device = "0011223344556677"

    @Test fun codeRoundTrips() {
        val code = CloudSync.code(secret)
        assertEquals("repulse-sync:1:AAECAwQFBgcICQoLDA0ODxAREhMUFRYXGBkaGxwdHh8", code)
        assertArrayEquals(secret, CloudSync.parseCode("  $code\n"))
        assertNull(CloudSync.parseCode("repulse-sync:1:short"))
        assertNull(CloudSync.parseCode("https://example.com"))
    }

    /** Fixed values the iPhone's CryptoKit code is checked against (CloudSyncVectors in Swift). */
    @Test fun keysAndBlobMatchTheVector() {
        val keys = CloudKeys(secret)
        assertEquals(32, keys.group.length)
        assertEquals(64, keys.token.length)
        val blob = keys.seal("hello".encodeToByteArray(), device, ByteArray(12) { 7 })
        println("VECTOR group=${keys.group} token=${keys.token} blob=${CloudSync.hex(blob)}")
        assertEquals("hello", keys.open(blob, device)!!.decodeToString())
        assertNull("other device", keys.open(blob, "ffffffffffffffff"))
        assertNull("tampered", keys.open(blob.copyOf().also { it[20] = (it[20] + 1).toByte() }, device))
        assertNull("other secret", CloudKeys(ByteArray(32) { 9 }).open(blob, device))
    }

    @Test fun payloadKeepsOnlyValidItems() {
        val good = SessionDto(id = "s1", title = "Outdoor walk", status = "FINISHED", startedAtMs = 1, startOffsetSec = 0, endedAtMs = 2, revision = 3)
        val open = good.copy(id = "s2", status = "ACTIVE")
        val p = CloudPayload(
            deviceName = "Pixel", platform = "Android", sentAtMs = 5,
            workouts = Snapshot(
                sessions = listOf(good, open),
                heartRate = listOf(HeartRateDto("s1", 1, 120), HeartRateDto("s2", 1, 120), HeartRateDto("s1", 2, 999)),
                route = listOf(RoutePointDto("s1", 1, 40.0, -73.0, 5f), RoutePointDto("s1", 2, 400.0, -73.0, 5f)),
                liveTitle = "not sent",
            ),
            savedRoutes = "[]",
            deletedRouteIds = listOf("r1"),
        )
        val text = CloudSync.encode(p)
        assert(!text.contains("not sent"))
        val back = assertNotNull(CloudSync.decode(text)).let { CloudSync.decode(text)!! }
        assertEquals(listOf("s1"), back.workouts.sessions.map { it.id })
        assertEquals(1, back.workouts.heartRate.size)
        assertEquals(1, back.workouts.route.size)
        assertEquals(listOf("r1"), back.deletedRouteIds)
        assertNull(CloudSync.decode("""{"format":"other","version":1}"""))
    }

    @Test fun devicesFromTheRelay() {
        val list = CloudSync.parseDevices("""{"devices":[{"device":"0011223344556677","updatedAt":5,"size":9},{"device":"../x"}]}""")
        assertEquals(listOf("0011223344556677"), list.map { it.device })
    }
}

class FollowRouteProtocolTest {
    @Test fun followRouteTravelsAndOldPhonesSendNothing() {
        val json = """[{"id":"r1","name":"Walk route"}]"""
        val sent = SyncJson.encodeToString(SyncMessage.serializer(), Snapshot(emptyList(), liveOnly = true, followRoute = json))
        val back = SyncJson.decodeFromString(SyncMessage.serializer(), sent) as Snapshot
        assertEquals(json, back.followRoute)
        val none = SyncJson.decodeFromString(SyncMessage.serializer(), SyncJson.encodeToString(SyncMessage.serializer(), Snapshot(emptyList(), followRoute = "")))
        assertEquals("", (none as Snapshot).followRoute)
        // A phone on an older version doesn't send the field: the watch keeps what it has.
        val old = SyncJson.decodeFromString(SyncMessage.serializer(), """{"t":"snapshot","sessions":[],"liveOnly":true}""")
        assertNull((old as Snapshot).followRoute)
    }
}
