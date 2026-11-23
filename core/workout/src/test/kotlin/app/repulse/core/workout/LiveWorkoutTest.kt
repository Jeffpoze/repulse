package app.repulse.core.workout

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class LiveWorkoutTest {
    @Test fun countdownCoversTheLastFiveSecondsOnly() {
        assertNull(LiveWorkout.countdown(null))
        assertNull(LiveWorkout.countdown(5_001))
        assertEquals(5, LiveWorkout.countdown(5_000))
        assertEquals(5, LiveWorkout.countdown(4_001))
        assertEquals(4, LiveWorkout.countdown(4_000))
        assertEquals(1, LiveWorkout.countdown(1))
        assertNull(LiveWorkout.countdown(0))
    }

    @Test fun clockTextShowsMinutesThenHours() {
        assertEquals("0:05", clockText(5_400))
        assertEquals("12:34", clockText((12 * 60 + 34) * 1000L))
        assertEquals("1:02:03", clockText((3600 + 2 * 60 + 3) * 1000L))
    }
}
