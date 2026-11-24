package app.repulse.core.workout

import java.time.Instant

class FakeClock(var wall: Instant = Instant.parse("2026-11-21T15:00:00Z"), var elapsed: Long = 1_000_000L, var boot: String = "1") : WorkoutClock {
    override fun now(): Instant = wall
    override fun elapsedRealtimeMs(): Long = elapsed
    override fun bootId(): String = boot
    override fun offsetSecondsAt(instant: Instant): Int = -5 * 3600

    fun advance(ms: Long) {
        wall = wall.plusMillis(ms)
        elapsed += ms
    }

    /** Simulates a reboot: the monotonic clock restarts, wall time continues. */
    fun reboot(downtimeMs: Long) {
        wall = wall.plusMillis(downtimeMs)
        elapsed = 5_000
        boot = (boot.toInt() + 1).toString()
    }
}
