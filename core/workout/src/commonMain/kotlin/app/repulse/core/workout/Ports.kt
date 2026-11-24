package app.repulse.core.workout

import app.repulse.core.model.Instant
import app.repulse.core.model.randomId

/** Injected time source. Platform code supplies SystemClock.elapsedRealtime and the boot count. */
interface WorkoutClock {
    fun now(): Instant
    fun elapsedRealtimeMs(): Long
    /** Changes on every reboot, so monotonic deadlines are only trusted on the same boot. */
    fun bootId(): String
    fun offsetSecondsAt(instant: Instant): Int
}

fun interface IdGenerator {
    fun newId(): String

    companion object {
        val Random = IdGenerator { randomId() }
    }
}
