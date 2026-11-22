package app.repulse.core.njsync

import kotlinx.serialization.json.*
import org.junit.Assert.*
import org.junit.Test

class JournalWireTest {
    @Test fun matchesNutriJournal() {
        val fixture = Json.parseToJsonElement(checkNotNull(javaClass.getResource("/repulse-wire.json")).readText()).jsonObject
        val keys = JournalWire.derive(JournalWire.parsePairing(fixture.getValue("code").jsonPrimitive.content))
        val expected = fixture.getValue("keys").jsonObject
        assertEquals(expected.getValue("vault").jsonPrimitive.content, keys.vault)
        assertEquals(expected.getValue("token").jsonPrimitive.content, keys.token)
        assertEquals(expected.getValue("enc").jsonPrimitive.content, JournalWire.hex(keys.enc))
        assertEquals(expected.getValue("ids").jsonPrimitive.content, JournalWire.hex(keys.ids))
        for (vector in fixture.getValue("records").jsonArray.map { it.jsonObject }) {
            val source = vector.getValue("change").jsonObject
            val change = JournalChange(source.getValue("kind").jsonPrimitive.content,
                source.getValue("id").jsonPrimitive.content, source.getValue("body"),
                source.getValue("updated").jsonPrimitive.long, source.getValue("deleted").jsonPrimitive.boolean)
            val nonce = vector.getValue("nonce").jsonArray.map { it.jsonPrimitive.int.toByte() }.toByteArray()
            val item = vector.getValue("item").jsonObject
            assertEquals(item.getValue("id").jsonPrimitive.content, JournalWire.itemId(keys, change.kind, change.id))
            assertEquals(item, JournalWire.sealWithNonce(keys, change, nonce))
            assertEquals(change, JournalWire.open(keys, item))
        }
    }
}
