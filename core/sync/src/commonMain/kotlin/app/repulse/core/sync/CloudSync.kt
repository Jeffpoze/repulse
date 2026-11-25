package app.repulse.core.sync

import kotlinx.serialization.Serializable
import kotlinx.serialization.encodeToString
import kotlin.io.encoding.Base64
import kotlin.io.encoding.ExperimentalEncodingApi

/**
 * Phone-to-phone sync (Android ↔ iPhone) through the repulse-sync relay.
 *
 * Each phone uploads one blob: everything below, as JSON, encrypted on the phone. The relay only
 * stores blobs, so it can't read them. The 32-byte secret is made on the first phone and shared
 * with the others by QR code ([code]); from it each phone derives (HMAC-SHA256):
 *  - the group id: first 16 bytes of HMAC(secret, [GROUP_LABEL]), as hex, used in the URL;
 *  - the access token: HMAC(secret, [AUTH_LABEL]) as hex, sent as "Authorization: Bearer";
 *  - the encryption key: HMAC(secret, [ENC_LABEL]), for AES-256-GCM.
 * A blob is [BLOB_VERSION] (1 byte), a 12-byte nonce, then the AES-GCM ciphertext and 16-byte tag,
 * with "group:device" as additional data so a blob can't be replayed under another device.
 */
@Serializable
data class CloudPayload(
    val format: String = CloudSync.FORMAT,
    val version: Int = 1,
    val deviceName: String,
    val platform: String,
    val sentAtMs: Long,
    /** Finished and deleted workouts with sets, heart rate, measured calories and GPS. */
    val workouts: Snapshot,
    /** Exercises made on this phone (built-in ones are the same everywhere). */
    val exercises: List<ExerciseDto> = emptyList(),
    /** This phone's saved routes, as SavedRoutes.toJson. */
    val savedRoutes: String = "[]",
    /** Saved routes deleted on this phone, so the others delete them too. */
    val deletedRouteIds: List<String> = emptyList(),
)

@Serializable
data class RelayDevice(val device: String, val updatedAt: Long = 0, val size: Long = 0)

@Serializable
data class RelayDevices(val devices: List<RelayDevice> = emptyList())

@OptIn(ExperimentalEncodingApi::class)
object CloudSync {
    const val FORMAT = "repulse-cloud"
    const val RELAY = "https://repulse-sync.jeffpoze.workers.dev"
    const val CODE_PREFIX = "repulse-sync:1:"
    const val GROUP_LABEL = "repulse-sync/group"
    const val AUTH_LABEL = "repulse-sync/auth"
    const val ENC_LABEL = "repulse-sync/enc"
    const val BLOB_VERSION: Byte = 1
    const val SECRET_BYTES = 32
    const val MAX_BYTES = 20 * 1024 * 1024

    private val base64 = Base64.UrlSafe.withPadding(Base64.PaddingOption.ABSENT_OPTIONAL)

    /** The text in the pairing QR code. */
    fun code(secret: ByteArray): String {
        require(secret.size == SECRET_BYTES)
        return CODE_PREFIX + base64.encode(secret)
    }

    /** The secret from a scanned or pasted code, or null when it isn't a REPULSE sync code. */
    fun parseCode(text: String): ByteArray? {
        val t = text.trim()
        if (!t.startsWith(CODE_PREFIX)) return null
        return runCatching { base64.decode(t.removePrefix(CODE_PREFIX)) }.getOrNull()?.takeIf { it.size == SECRET_BYTES }
    }

    fun hex(bytes: ByteArray): String = bytes.joinToString("") { (it.toInt() and 0xff).toString(16).padStart(2, '0') }

    fun groupId(groupHmac: ByteArray): String = hex(groupHmac.copyOf(16))

    fun deviceUrl(group: String, device: String) = "$RELAY/v1/g/$group/d/$device"
    fun groupUrl(group: String) = "$RELAY/v1/g/$group"
    fun aad(group: String, device: String): ByteArray = "$group:$device".encodeToByteArray()

    fun encode(p: CloudPayload): String = SyncJson.encodeToString(
        p.copy(workouts = Snapshot(p.workouts.sessions, p.workouts.heartRate, calories = p.workouts.calories, route = p.workouts.route)),
    )

    /**
     * Reads another phone's payload, keeping only valid items (like the watch sync does).
     * Null when it isn't a REPULSE payload this version understands.
     */
    fun decode(text: String): CloudPayload? {
        val p = runCatching { SyncJson.decodeFromString(CloudPayload.serializer(), text) }.getOrNull() ?: return null
        if (p.format != FORMAT || p.version != 1) return null
        val sessions = p.workouts.sessions.filter(SyncRules::validSession).distinctBy { it.id }
        val ids = sessions.map { it.id }.toSet()
        return p.copy(
            workouts = Snapshot(
                sessions = sessions,
                heartRate = p.workouts.heartRate.filter { SyncRules.validHeartRate(it) && it.sessionId in ids },
                calories = p.workouts.calories.filter { SyncRules.validCalories(it) && it.sessionId in ids },
                route = p.workouts.route.filter { SyncRules.validRoutePoint(it) && it.sessionId in ids },
            ),
            exercises = p.exercises.filter { it.id.isNotBlank() && it.id.length <= 128 && it.name.isNotBlank() && it.name.length <= 200 && !it.builtIn },
            deletedRouteIds = p.deletedRouteIds.filter { it.length <= 128 }.take(10_000),
        )
    }

    fun parseDevices(text: String): List<RelayDevice> =
        runCatching { SyncJson.decodeFromString(RelayDevices.serializer(), text).devices }.getOrDefault(emptyList())
            .filter { it.device.length in 16..64 && it.device.all { c -> c in '0'..'9' || c in 'a'..'f' } }
}
