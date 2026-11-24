package app.repulse.core.workout

import app.repulse.core.model.ActiveClock
import app.repulse.core.model.RestTimer
import app.repulse.core.model.addSeconds
import app.repulse.core.model.millisBetween

object RestPolicy {
    fun start(clock: WorkoutClock, durationSec: Int): RestTimer {
        val now = clock.now()
        return RestTimer(
            startedAt = now,
            durationSec = durationSec,
            deadlineElapsedMs = clock.elapsedRealtimeMs() + durationSec * 1000L,
            bootId = clock.bootId(),
            deadlineWall = now.addSeconds(durationSec.toLong()),
        )
    }

    /** Remaining time computed from the persisted deadline, never from a counting loop. */
    fun remainingMs(rest: RestTimer, clock: WorkoutClock): Long {
        val raw = if (clock.bootId() == rest.bootId) {
            rest.deadlineElapsedMs - clock.elapsedRealtimeMs()
        } else {
            millisBetween(clock.now(), rest.deadlineWall)
        }
        return raw.coerceIn(0, rest.durationSec * 1000L)
    }

    fun isDue(rest: RestTimer, clock: WorkoutClock): Boolean = remainingMs(rest, clock) == 0L

    /** True exactly when the alert should fire: due and not yet alerted. */
    fun shouldAlert(rest: RestTimer, clock: WorkoutClock): Boolean = !rest.alerted && isDue(rest, clock)

    fun extend(rest: RestTimer, deltaSec: Int): RestTimer {
        val newDuration = (rest.durationSec + deltaSec).coerceAtLeast(0)
        val applied = newDuration - rest.durationSec
        return rest.copy(
            durationSec = newDuration,
            deadlineElapsedMs = rest.deadlineElapsedMs + applied * 1000L,
            deadlineWall = rest.deadlineWall.addSeconds(applied.toLong()),
            alerted = false,
        )
    }
}

object ActiveTime {
    fun running(clock: WorkoutClock): ActiveClock =
        ActiveClock(0, clock.elapsedRealtimeMs(), clock.bootId(), clock.now())

    fun elapsedMs(active: ActiveClock, clock: WorkoutClock): Long {
        val since = active.runningSinceElapsedMs ?: return active.accumulatedMs
        val running = if (active.runningSinceBootId == clock.bootId()) {
            clock.elapsedRealtimeMs() - since
        } else {
            active.runningSinceWall?.let { millisBetween(it, clock.now()) } ?: 0L
        }
        return active.accumulatedMs + running.coerceAtLeast(0)
    }

    fun pause(active: ActiveClock, clock: WorkoutClock): ActiveClock =
        ActiveClock(accumulatedMs = elapsedMs(active, clock))

    fun resume(active: ActiveClock, clock: WorkoutClock): ActiveClock =
        if (active.runningSinceElapsedMs != null) active
        else active.copy(runningSinceElapsedMs = clock.elapsedRealtimeMs(), runningSinceBootId = clock.bootId(), runningSinceWall = clock.now())
}
