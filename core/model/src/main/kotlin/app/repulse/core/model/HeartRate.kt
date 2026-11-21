package app.repulse.core.model

import java.time.Instant

/** One genuine heart-rate reading from the watch sensor. Zero is never recorded. */
data class HeartRateSample(val at: Instant, val bpm: Int)

data class HeartRateSummary(val avgBpm: Int, val maxBpm: Int, val minBpm: Int, val count: Int)

object HeartRate {
    /** Readings outside this range are treated as sensor glitches and dropped. */
    val PLAUSIBLE = 25..250

    /** A reading older than this is shown as unavailable rather than as the current rate. */
    const val STALE_AFTER_MS = 15_000L

    fun isPlausible(bpm: Double): Boolean = bpm.isFinite() && bpm.toInt() in PLAUSIBLE

    fun summarize(samples: List<HeartRateSample>): HeartRateSummary? {
        if (samples.isEmpty()) return null
        val values = samples.map { it.bpm }
        return HeartRateSummary(Math.round(values.average()).toInt(), values.max(), values.min(), values.size)
    }

    /** The current reading, or null when there is none or it is stale. */
    fun current(last: HeartRateSample?, now: Instant): Int? =
        last?.takeIf { now.toEpochMilli() - it.at.toEpochMilli() in 0..STALE_AFTER_MS }?.bpm
}
