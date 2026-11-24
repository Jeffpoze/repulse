package app.repulse.core.activity

/** Burn-rate gauge range: 0 to 20 active calories a minute covers walking to hard intervals. */
const val BURN_RATE_MAX = 20.0

/**
 * Live burn rate in active calories per minute, from the same running active-calorie number the
 * workout shows (and NutriJournal counts). Uses the change over the last [windowSec] seconds once
 * there is enough history, otherwise the workout's average so far.
 */
class BurnRateWindow(private val windowSec: Long = 120, private val minSpanSec: Long = 30) {
    private val points = ArrayDeque<Pair<Long, Int>>()
    private val lock = app.repulse.core.model.SyncLock()

    /** Adds the active calories at [elapsedSec] of active time and returns the current rate. */
    fun add(elapsedSec: Long, activeKcal: Int): Double? = lock.locked { addLocked(elapsedSec, activeKcal) }

    private fun addLocked(elapsedSec: Long, activeKcal: Int): Double? {
        // Time went backwards: a different workout or a corrected clock. Start over.
        if (points.isNotEmpty() && elapsedSec < points.last().first) points.clear()
        if (points.isEmpty() || elapsedSec > points.last().first) points.addLast(elapsedSec to activeKcal)
        // Keep one point at or before the window's start so the span covers the whole window.
        while (points.size > 2 && points[1].first <= elapsedSec - windowSec) points.removeFirst()
        return rate(elapsedSec, activeKcal)
    }

    private fun rate(elapsedSec: Long, activeKcal: Int): Double? {
        val first = points.first()
        val span = elapsedSec - first.first
        if (span >= minSpanSec) return ((activeKcal - first.second).coerceAtLeast(0) * 60.0 / span)
        return averageRate(elapsedSec, activeKcal)
    }
}

/** Active calories a minute averaged over the workout so far, or null in its first minute. */
fun averageRate(elapsedSec: Long, activeKcal: Int): Double? =
    if (elapsedSec < 60) null else activeKcal.coerceAtLeast(0) * 60.0 / elapsedSec
