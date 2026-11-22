package app.repulse.core.database

import androidx.room.withTransaction
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.map

/**
 * Calories the watch measured (Health Services' total, which includes resting energy), one
 * running total per workout. Kept in the key-value table so no schema change is needed. A
 * total only ever grows during a workout, so the larger value wins when two copies meet.
 */
class MeasuredCaloriesStore(private val db: RepulseDatabase) {
    private val kv = db.kvDao()

    suspend fun get(sessionId: String): Double? = parse(kv.get(key(sessionId)))

    fun observe(sessionId: String): Flow<Double?> = kv.observe(key(sessionId)).map(::parse).distinctUntilChanged()

    /**
     * Stores [totalKcal] for [sessionId] if it is larger than what is stored. When it changes a
     * finished workout that NutriJournal already has, the workout is queued to send again.
     * Returns whether anything changed.
     */
    suspend fun record(sessionId: String, totalKcal: Double): Boolean = db.withTransaction {
        if (!valid(totalKcal) || sessionId.isBlank()) return@withTransaction false
        val old = get(sessionId)
        if (old != null && totalKcal <= old + 0.5) return@withTransaction false
        kv.put(KvEntity(key(sessionId), totalKcal.toString()))
        db.journalOutboxDao().requeue(sessionId)
        true
    }

    companion object {
        private const val PREFIX = "kcal.watch."
        internal fun key(sessionId: String) = PREFIX + sessionId
        internal fun valid(kcal: Double) = kcal.isFinite() && kcal in 0.0..20_000.0
        private fun parse(value: String?): Double? = value?.toDoubleOrNull()?.takeIf(::valid)
    }
}
