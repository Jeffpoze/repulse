package app.repulse.core.njsync

import com.google.crypto.tink.aead.internal.InsecureNonceXChaCha20Poly1305
import kotlinx.serialization.json.*
import java.net.HttpURLConnection
import java.net.URI
import java.security.MessageDigest
import java.security.SecureRandom
import java.util.Base64
import javax.crypto.Mac
import javax.crypto.spec.SecretKeySpec

data class JournalKeys(val vault: String, val token: String, val enc: ByteArray, val ids: ByteArray) {
    override fun toString() = "JournalKeys(restricted)"
}

data class JournalChange(val kind: String, val id: String, val body: JsonElement, val updated: Long, val deleted: Boolean)
data class JournalPage(val items: List<JsonObject>, val next: Long, val more: Boolean)
class JournalAuthException : Exception()

object JournalWire {
    private val decoder = Base64.getUrlDecoder()
    private val encoder = Base64.getUrlEncoder().withoutPadding()
    private val random = SecureRandom()
    private val empty = byteArrayOf()

    fun parsePairing(input: String): ByteArray {
        val code = input.trim()
        require(Regex("NJ1-[A-Za-z0-9_-]{43}").matches(code)) { "Enter a valid NutriJournal code." }
        val tail = code.removePrefix("NJ1-")
        return decoder.decode(tail).also { require(it.size == 32 && encoder.encodeToString(it) == tail) }
    }

    private fun hmac(key: ByteArray, data: ByteArray): ByteArray =
        Mac.getInstance("HmacSHA256").run { init(SecretKeySpec(key, "HmacSHA256")); doFinal(data) }

    internal fun hex(bytes: ByteArray): String = bytes.joinToString("") { "%02x".format(it.toInt() and 255) }

    fun derive(secret: ByteArray): JournalKeys {
        require(secret.size == 32)
        val prk = hmac("nutrition-journal-sync".encodeToByteArray(), secret)
        fun derive(label: String, size: Int) = hmac(prk, label.encodeToByteArray() + 1.toByte()).copyOf(size)
        return JournalKeys(hex(derive("vault", 16)), hex(derive("auth", 32)), derive("encrypt", 32), derive("ids", 32))
    }

    fun itemId(keys: JournalKeys, kind: String, id: String) =
        hex(hmac(keys.ids, "$kind\u0000$id".encodeToByteArray())).take(40)

    fun seal(keys: JournalKeys, change: JournalChange): JsonObject =
        sealWithNonce(keys, change, ByteArray(24).also(random::nextBytes))

    internal fun sealWithNonce(keys: JournalKeys, change: JournalChange, nonce: ByteArray): JsonObject {
        require(nonce.size == 24 && change.updated > 0)
        val plain = buildJsonObject {
            put("kind", change.kind); put("id", change.id); put("body", change.body)
        }.toString().encodeToByteArray()
        val cipher = InsecureNonceXChaCha20Poly1305(keys.enc).encrypt(nonce, plain, empty)
        return buildJsonObject {
            put("id", itemId(keys, change.kind, change.id))
            put("updated", change.updated)
            put("deleted", if (change.deleted) 1 else 0)
            put("data", encoder.encodeToString(nonce + cipher))
        }
    }

    fun open(keys: JournalKeys, item: JsonObject): JournalChange {
        val data = item.getValue("data").jsonPrimitive.content
        require(data.length in 54..1_000_000)
        val bytes = decoder.decode(data)
        require(bytes.size >= 40)
        val plain = InsecureNonceXChaCha20Poly1305(keys.enc)
            .decrypt(bytes.copyOfRange(0, 24), bytes.copyOfRange(24, bytes.size), empty)
        val body = Json.parseToJsonElement(plain.decodeToString(throwOnInvalidSequence = true)).jsonObject
        val kind = body.getValue("kind").jsonPrimitive.content
        val id = body.getValue("id").jsonPrimitive.content
        require(MessageDigest.isEqual(itemId(keys, kind, id).encodeToByteArray(), item.getValue("id").jsonPrimitive.content.encodeToByteArray()))
        val updated = item.getValue("updated").jsonPrimitive.long
        val deleted = item.getValue("deleted").jsonPrimitive.int
        require(updated > 0 && deleted in 0..1)
        return JournalChange(kind, id, body["body"] ?: JsonNull, updated, deleted == 1)
    }
}

class JournalClient(private val keys: JournalKeys) {
    fun push(items: List<JsonObject>) {
        require(items.size in 1..100)
        val result = request("/v1/push", buildJsonObject { put("items", JsonArray(items)) })
        check(result["ok"]?.jsonPrimitive?.booleanOrNull == true)
    }

    fun pull(since: Long): JournalPage {
        val result = request("/v1/pull?since=$since&limit=100")
        return JournalPage(result.getValue("items").jsonArray.map { it.jsonObject },
            result.getValue("next").jsonPrimitive.long, result.getValue("more").jsonPrimitive.boolean)
    }

    private fun request(path: String, payload: JsonObject? = null): JsonObject {
        val connection = URI("https://nutrition-journal-sync.jeffpoze.workers.dev$path").toURL().openConnection() as HttpURLConnection
        try {
            connection.instanceFollowRedirects = false
            connection.connectTimeout = 15_000
            connection.readTimeout = 20_000
            connection.setRequestProperty("content-type", "application/json")
            connection.setRequestProperty("x-vault", keys.vault)
            connection.setRequestProperty("authorization", "Bearer ${keys.token}")
            if (payload != null) {
                connection.requestMethod = "POST"
                connection.doOutput = true
                connection.outputStream.use { it.write(payload.toString().encodeToByteArray()) }
            }
            val status = connection.responseCode
            if (status == 401) throw JournalAuthException()
            check(status in 200..299) { "Sync service unavailable." }
            val body = connection.inputStream.bufferedReader(Charsets.UTF_8).use { reader ->
                val text = StringBuilder()
                val buffer = CharArray(8192)
                while (true) {
                    val size = reader.read(buffer)
                    if (size < 0) break
                    check(text.length + size <= 102_000_000)
                    text.append(buffer, 0, size)
                }
                text.toString()
            }
            return Json.parseToJsonElement(body).jsonObject
        } finally {
            connection.disconnect()
        }
    }
}
