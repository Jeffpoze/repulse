package app.repulse.mobile

import android.content.Context
import android.os.Build
import android.util.Log
import app.repulse.core.database.WorkoutBackup
import app.repulse.core.sync.CloudKeys
import app.repulse.core.sync.CloudPayload
import app.repulse.core.sync.CloudSync
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import java.net.HttpURLConnection
import java.net.URL

/**
 * Encrypted sync with your other phones (Android or iPhone) through the repulse-sync relay.
 * See [CloudSync] for the format; the secret stays in the Android Keystore-sealed file.
 */
internal class PhoneSync(private val context: Context, private val container: AppContainer) {
    data class State(
        val paired: Boolean = false,
        /** The pairing code (also shown as a QR code) while paired. */
        val code: String? = null,
        val syncing: Boolean = false,
        val lastSyncMs: Long? = null,
        val otherPhones: Int = 0,
        val message: String? = null,
    )

    private val secretFile = JournalPairing(context, "phone-sync.bin", "repulse-phone-sync-v1")
    private val prefs = context.getSharedPreferences("phone-sync", Context.MODE_PRIVATE)
    private val lock = Mutex()
    private var pending: Job? = null

    private val _state = MutableStateFlow(read())
    val state = _state.asStateFlow()

    private fun secret(): ByteArray? = runCatching { secretFile.load() }.getOrNull()

    private fun read(message: String? = null) = secret().let { s ->
        State(
            paired = s != null,
            code = s?.let { CloudSync.code(it) },
            lastSyncMs = prefs.getLong("lastSync", 0).takeIf { it > 0 },
            otherPhones = prefs.getInt("others", 0),
            message = message,
        )
    }

    private val deviceId: String
        get() = prefs.getString("device", null) ?: CloudKeys.newDeviceId().also { prefs.edit().putString("device", it).apply() }

    /** First phone: makes the secret and shows its code. */
    fun start() {
        if (secret() == null) secretFile.save(CloudKeys.newSecret())
        _state.value = read("Scan this code with REPULSE on your other phone.")
        syncSoon(0)
    }

    /** Other phones: joins with the scanned or pasted code. Returns an error message or null. */
    fun join(code: String): String? {
        val s = CloudSync.parseCode(code) ?: return "That isn't a REPULSE sync code."
        secretFile.save(s)
        prefs.edit().remove("seen").apply()
        _state.value = read()
        syncSoon(0)
        return null
    }

    /** Stops syncing on this phone and removes its copy from the relay. */
    suspend fun unpair() {
        secret()?.let { s ->
            val keys = CloudKeys(s)
            http("DELETE", CloudSync.deviceUrl(keys.group, deviceId), keys.token, null)
        }
        secretFile.disconnect()
        prefs.edit().remove("seen").remove("lastSync").remove("others").apply()
        _state.value = read()
    }

    /** Syncs after [delayMs] (later calls replace earlier ones). */
    fun syncSoon(delayMs: Long = 3_000) {
        if (secret() == null) return
        pending?.cancel()
        pending = container.scope.launch {
            delay(delayMs)
            syncNow()
        }
    }

    suspend fun syncNow(): Unit = lock.withLock {
        val s = secret() ?: return
        val keys = CloudKeys(s)
        _state.value = _state.value.copy(syncing = true, message = null)
        val message = runCatching { exchange(keys) }.getOrElse {
            Log.w(TAG, "phone sync failed: ${it.javaClass.simpleName}")
            "Couldn't sync. Check your connection."
        }
        _state.value = read(message)
    }

    /** Uploads this phone's data, then merges every other phone's newer upload. */
    private suspend fun exchange(keys: CloudKeys): String? {
        val me = deviceId
        val store = container.syncStore
        val payload = CloudPayload(
            deviceName = Build.MODEL ?: "Android phone",
            platform = "Android",
            sentAtMs = System.currentTimeMillis(),
            workouts = store.exportSessions(),
            exercises = store.exportTemplates().exercises.filter { !it.builtIn },
            savedRoutes = container.routeLibrary.exportJson(),
            deletedRouteIds = container.routeLibrary.deletedIds().toList(),
        )
        val blob = keys.seal(CloudSync.encode(payload).encodeToByteArray(), me)
        val (put, _) = http("PUT", CloudSync.deviceUrl(keys.group, me), keys.token, blob) ?: return "Couldn't reach the sync server."
        if (put == 403) return "This code was replaced on another phone. Pair again."
        if (put !in 200..299) return "The sync server answered $put."

        val (listed, body) = http("GET", CloudSync.groupUrl(keys.group), keys.token, null) ?: return "Couldn't reach the sync server."
        if (listed !in 200..299) return "The sync server answered $listed."
        val others = CloudSync.parseDevices(body.decodeToString()).filter { it.device != me }
        val seen = prefs.getStringSet("seen", emptySet()).orEmpty().associate { it.substringBefore('=') to (it.substringAfter('=').toLongOrNull() ?: 0) }.toMutableMap()
        var problems = 0
        for (d in others) {
            if (d.updatedAt <= (seen[d.device] ?: 0)) continue
            val (status, data) = http("GET", CloudSync.deviceUrl(keys.group, d.device), keys.token, null) ?: continue
            val plain = if (status in 200..299) keys.open(data, d.device) else null
            val remote = plain?.let { CloudSync.decode(it.decodeToString()) }
            if (remote == null) { problems++; continue }
            store.restoreWorkouts(WorkoutBackup("repulse-workout-backup", 1, remote.workouts, remote.exercises))
            container.routeLibrary.mergeRemote(remote.savedRoutes, remote.deletedRouteIds)
            seen[d.device] = d.updatedAt
        }
        prefs.edit()
            .putStringSet("seen", seen.map { (k, v) -> "$k=$v" }.toSet())
            .putLong("lastSync", System.currentTimeMillis())
            .putInt("others", others.size)
            .apply()
        return if (problems > 0) "Couldn't read $problems phone's data. Pair it again with this phone's code." else null
    }

    private suspend fun http(method: String, url: String, token: String, body: ByteArray?): Pair<Int, ByteArray>? = withContext(Dispatchers.IO) {
        try {
            val conn = (URL(url).openConnection() as HttpURLConnection).apply {
                requestMethod = method
                connectTimeout = 15_000
                readTimeout = 60_000
                setRequestProperty("Authorization", "Bearer $token")
                if (body != null) {
                    doOutput = true
                    setRequestProperty("Content-Type", "application/octet-stream")
                    setFixedLengthStreamingMode(body.size)
                }
            }
            try {
                body?.let { b -> conn.outputStream.use { it.write(b) } }
                val code = conn.responseCode
                val bytes = (if (code in 200..299) conn.inputStream else conn.errorStream)?.use { it.readBytes() } ?: ByteArray(0)
                if (bytes.size > CloudSync.MAX_BYTES) null else code to bytes
            } finally {
                conn.disconnect()
            }
        } catch (e: java.io.IOException) {
            Log.w(TAG, "phone sync request failed: ${e.javaClass.simpleName}")
            null
        }
    }

    private companion object { const val TAG = "RepulseSync" }
}
