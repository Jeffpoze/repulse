package app.repulse.mobile

import android.content.Context
import androidx.work.*
import app.repulse.core.activity.CardioTracking
import app.repulse.core.activity.OutdoorActivity
import app.repulse.core.activity.preferMeasured
import app.repulse.core.activity.strengthCalories
import app.repulse.core.activity.walkingCalories
import app.repulse.core.database.JournalStore
import app.repulse.core.database.MeasuredCaloriesStore
import app.repulse.core.database.RoomHeartRateRepository
import app.repulse.core.model.SessionId
import app.repulse.core.model.SessionStatus
import app.repulse.core.model.WorkoutSession
import app.repulse.core.njsync.*
import app.repulse.core.workout.SessionRepository
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import kotlinx.serialization.json.*
import java.time.Instant
import java.time.ZoneOffset
import java.util.concurrent.TimeUnit
import kotlin.math.roundToInt
import kotlin.math.roundToLong

internal data class JournalStatus(
    val connected: Boolean, val last: String? = null, val weightKg: Double? = null,
    val measuredAt: String? = null, val error: String? = null,
)

internal class NutriJournalSync(
    private val context: Context,
    private val store: JournalStore,
    private val sessions: SessionRepository,
    private val heart: RoomHeartRateRepository,
    private val cardio: CardioTracking,
    private val measured: MeasuredCaloriesStore,
) {
    private val pairing = JournalPairing(context)
    private val mutex = Mutex()
    private val _status = MutableStateFlow(JournalStatus(pairing.exists()))
    val status = _status.asStateFlow()

    suspend fun initialize() = withContext(Dispatchers.IO) {
        mutex.withLock {
            if (pairing.exists()) {
                refresh()
                schedulePeriodic()
                enqueue()
            }
        }
    }

    suspend fun connect(code: String) = withContext(Dispatchers.IO) {
        val secret = JournalWire.parsePairing(code)
        try {
            mutex.withLock {
                val vault = JournalWire.derive(secret).vault
                pairing.save(secret)
                store.selectVault(vault, System.currentTimeMillis())
                refresh()
                schedulePeriodic()
                enqueue()
            }
        } finally { secret.fill(0) }
    }

    suspend fun disconnect() = withContext(Dispatchers.IO) {
        mutex.withLock {
            pairing.disconnect()
            cardio.setJournalWeight(null)
            _status.value = JournalStatus(false)
            WorkManager.getInstance(context).cancelUniqueWork(SOON)
            WorkManager.getInstance(context).cancelUniqueWork(PERIODIC)
        }
    }

    private fun schedulePeriodic() {
        val request = PeriodicWorkRequestBuilder<JournalWorker>(15, TimeUnit.MINUTES)
            .setConstraints(network).setBackoffCriteria(BackoffPolicy.EXPONENTIAL, 30, TimeUnit.SECONDS).build()
        WorkManager.getInstance(context).enqueueUniquePeriodicWork(PERIODIC, ExistingPeriodicWorkPolicy.KEEP, request)
    }

    fun enqueue() {
        if (!_status.value.connected) return
        val request = OneTimeWorkRequestBuilder<JournalWorker>()
            .setConstraints(network).setBackoffCriteria(BackoffPolicy.EXPONENTIAL, 30, TimeUnit.SECONDS).build()
        WorkManager.getInstance(context).enqueueUniqueWork(SOON, ExistingWorkPolicy.APPEND_OR_REPLACE, request)
    }

    suspend fun run(): Boolean = withContext(Dispatchers.IO) {
        mutex.withLock {
            try {
                val secret = pairing.load() ?: return@withLock true
                val keys = try { JournalWire.derive(secret) } finally { secret.fill(0) }
                if (store.read("vault") != keys.vault) {
                    store.selectVault(keys.vault, System.currentTimeMillis())
                }
                val client = JournalClient(keys)
                // Pull first so a known removal suppresses a queued edit before uploading.
                var cursor = store.read("cursor")?.toLongOrNull() ?: 0L
                val weights = loadWeights()
                do {
                    val page = client.pull(cursor)
                    check(page.next >= cursor && (!page.more || page.next > cursor))
                    val deleted = mutableListOf<Pair<String, Long>>()
                    for (item in page.items) {
                        val change = runCatching { JournalWire.open(keys, item) }.getOrNull() ?: continue
                        when {
                            change.kind == "health" && WEIGHT_ID.matches(change.id) ->
                                applyWeight(weights, change)
                            change.kind == "workout" && change.deleted && change.id.startsWith("repulse-") -> {
                                val owned = change.id.removePrefix("repulse-")
                                if (store.outbox.owns(owned) != 0) deleted += owned to change.updated
                            }
                        }
                    }
                    cursor = page.next
                    store.applyPage(cursor, JsonObject(weights).toString(), deleted)
                } while (page.more)
                refresh()
                while (true) {
                    val batch = store.outbox.pending()
                    if (batch.isEmpty()) break
                    val sent = batch.mapNotNull { row ->
                        if (row.wire != null) return@mapNotNull row to Json.parseToJsonElement(row.wire!!).jsonObject
                        val session = sessions.session(SessionId(row.sessionId))
                        val id = "repulse-${row.sessionId}"
                        val deleted = session?.status == SessionStatus.DELETED
                        val body = when {
                            deleted -> JsonNull
                            session?.status == SessionStatus.FINISHED && session.endedAt != null -> workoutBody(session)
                            else -> null
                        }
                        if (body == null) {
                            store.outbox.acknowledge(row.sessionId, row.updated)
                            null
                        } else {
                            val item = JournalWire.seal(keys, JournalChange("workout", id, body, row.updated, deleted))
                            if (store.outbox.retain(row.sessionId, row.updated, item.toString()) == 1) row to item else null
                        }
                    }
                    if (sent.isNotEmpty()) client.push(sent.map { it.second })
                    for ((row) in sent) store.outbox.acknowledge(row.sessionId, row.updated)
                }
                store.write("last", Instant.now().toString())
                refresh()
                true
            } catch (failure: CancellationException) {
                throw failure
            } catch (_: JournalAuthException) {
                _status.value = _status.value.copy(error = "Connection rejected. Reconnect with your current pairing code.")
                true
            } catch (_: Exception) {
                _status.value = _status.value.copy(error = "Sync could not finish. Changes will be retried.")
                false
            }
        }
    }

    private suspend fun workoutBody(s: WorkoutSession): JsonObject {
        val end = checkNotNull(s.endedAt)
        val type = OutdoorActivity.of(s)
        val segments = type?.let { s.setsFor(it.exerciseId) }.orEmpty()
        val meters = segments.mapNotNull { it.measurement.distance?.inMeters() }.sum()
        val activeSeconds = (s.clock.accumulatedMs / 1000).coerceAtLeast(0)
        val steps = segments.flatMap { it.note.orEmpty().lines() }
            .firstNotNullOfOrNull { STEPS.find(it)?.groupValues?.get(1)?.toLongOrNull() }
        val weight = cardio.weight.value
        val estimate = when (type) {
            OutdoorActivity.WALK -> walkingCalories(weight, activeSeconds, meters)
            OutdoorActivity.RUN -> strengthCalories(weight, activeSeconds, 9.8)
            OutdoorActivity.CYCLE -> strengthCalories(weight, activeSeconds, 7.5)
            null -> strengthCalories(weight, activeSeconds)
        }
        // The watch's measurement, when it tracked this workout, beats the estimate.
        val calories = preferMeasured(measured.get(s.id.value), weight, activeSeconds, estimate)
        val rate = heart.summary(s.id)
        val kind = when (type) {
            OutdoorActivity.WALK -> "walk"
            OutdoorActivity.RUN -> "run"
            OutdoorActivity.CYCLE -> "cycle"
            null -> if (s.liveSets.any { it.measurement.reps != null || it.measurement.rods != null }) "strength" else "other"
        }
        return buildJsonObject {
            put("id", "repulse-${s.id.value}")
            put("day", s.startedAt.atOffset(ZoneOffset.ofTotalSeconds(s.startOffsetSeconds)).toLocalDate().toString())
            put("kind", kind); put("name", s.title); put("source", "REPULSE")
            put("startedAt", s.startedAt.toString()); put("startOffsetSeconds", s.startOffsetSeconds)
            put("endedAt", end.toString()); put("finishedAt", end.toString())
            put("minutes", (activeSeconds / 60.0).roundToInt()); put("activeSeconds", activeSeconds)
            calories?.let { put("activeCalories", it.active); put("totalCalories", it.total) }
            rate?.let { put("avgHeartRate", it.avgBpm); put("maxHeartRate", it.maxBpm) }
            if (meters > 0) { put("distance", (meters / 10).roundToLong() / 100.0); put("unit", "km") }
            steps?.let { put("steps", it) }
            put("exercises", JsonArray(emptyList())); put("notes", ""); put("v", 1)
        }
    }

    private fun applyWeight(weights: MutableMap<String, JsonElement>, change: JournalChange) {
        val old = weights[change.id] as? JsonObject
        if ((old?.get("updated") as? JsonPrimitive)?.longOrNull?.let { it >= change.updated } == true) return
        val latest = if (change.deleted) null else (change.body as? JsonArray).orEmpty().mapNotNull { value ->
            val sample = value as? JsonObject ?: return@mapNotNull null
            if ((sample["type"] as? JsonPrimitive)?.content != "weight") return@mapNotNull null
            val amount = (sample["value"] as? JsonPrimitive)?.doubleOrNull ?: return@mapNotNull null
            val kg = when ((sample["unit"] as? JsonPrimitive)?.content) {
                "lb" -> amount * .45359237
                "kg" -> amount
                else -> return@mapNotNull null
            }
            if (!kg.isFinite() || kg !in 25.0..350.0) return@mapNotNull null
            val timestamp = (sample["start"] as? JsonPrimitive)?.content ?: return@mapNotNull null
            val date = runCatching { Instant.parse(timestamp) }.getOrNull() ?: return@mapNotNull null
            if (date.isAfter(Instant.now().plusSeconds(300))) return@mapNotNull null
            date to kg
        }.maxByOrNull { it.first }
        weights[change.id] = buildJsonObject {
            put("updated", change.updated)
            latest?.let { put("at", it.first.toString()); put("kg", it.second) }
        }
    }

    private suspend fun loadWeights(): MutableMap<String, JsonElement> =
        (store.read("weights")?.let { Json.parseToJsonElement(it).jsonObject } ?: JsonObject(emptyMap())).toMutableMap()

    private suspend fun refresh() {
        val weight = loadWeights().values.mapNotNull { value ->
            val item = value.jsonObject
            val time = item["at"]?.jsonPrimitive?.content?.let(Instant::parse) ?: return@mapNotNull null
            val kg = item["kg"]?.jsonPrimitive?.doubleOrNull ?: return@mapNotNull null
            time to kg
        }.maxByOrNull { it.first }
        cardio.setJournalWeight(weight?.second)
        _status.value = JournalStatus(pairing.exists(), store.read("last")?.takeIf(String::isNotBlank), weight?.second, weight?.first?.toString())
    }

    private companion object {
        const val SOON = "nutrijournal-sync-soon"
        const val PERIODIC = "nutrijournal-sync-periodic"
        val network = Constraints.Builder().setRequiredNetworkType(NetworkType.CONNECTED).build()
        val WEIGHT_ID = Regex("weight\\|[0-9]{4}-[0-9]{2}-[0-9]{2}")
        val STEPS = Regex("^Steps: ([0-9]+)")
    }
}

class JournalWorker(context: Context, parameters: WorkerParameters) : CoroutineWorker(context, parameters) {
    override suspend fun doWork(): Result =
        if ((applicationContext as RepulseApplication).container.journal.run()) Result.success() else Result.retry()
}
