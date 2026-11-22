package app.repulse.core.activity

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class BurnRateTest {
    @Test fun noRateInTheFirstMinute() {
        val w = BurnRateWindow()
        assertNull(w.add(0, 0))
        assertNull(w.add(20, 2))
    }

    @Test fun averagesUntilTheWindowHasEnoughSpan() {
        // 10 cal in 2 minutes is 5 cal/min.
        assertEquals(5.0, averageRate(120, 10)!!, 0.001)
    }

    @Test fun followsTheLastTwoMinutes() {
        val w = BurnRateWindow(windowSec = 120)
        // Slow start: 2 cal/min for 5 minutes, then 8 cal/min.
        var kcal = 0.0
        for (sec in 0L..300L step 10) { w.add(sec, kcal.toInt()); kcal += 2.0 / 6 }
        var rate = 0.0
        for (sec in 310L..600L step 10) { kcal += 8.0 / 6; rate = w.add(sec, kcal.toInt())!! }
        assertEquals(8.0, rate, 0.6)
    }

    @Test fun neverNegativeWhenTheNumberDips() {
        val w = BurnRateWindow()
        w.add(0, 20)
        assertEquals(0.0, w.add(60, 15)!!, 0.0)
    }

    @Test fun restartsWhenTimeGoesBackwards() {
        val w = BurnRateWindow()
        w.add(600, 50)
        // A new workout at 90 s with 6 cal: only its own average counts.
        assertEquals(4.0, w.add(90, 6)!!, 0.001)
    }
}
