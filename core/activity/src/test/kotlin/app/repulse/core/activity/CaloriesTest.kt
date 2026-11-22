package app.repulse.core.activity

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class CaloriesTest {
    @Test fun measuredTotalLosesRestingEnergyForActive() {
        // 80 kg for 30 minutes rests about 40 kcal, so 250 measured leaves 210 active.
        val c = measuredCalories(250.0, 80.0, 1800)!!
        assertEquals(210, c.active)
        assertEquals(250, c.total)
        assertTrue(c.measured)
    }

    @Test fun activeNeverGoesNegative() {
        assertEquals(0, measuredCalories(10.0, 80.0, 1800)!!.active)
    }

    @Test fun measuredNeedsWeightAndAPlausibleTotal() {
        assertNull(measuredCalories(250.0, null, 1800))
        assertNull(measuredCalories(null, 80.0, 1800))
        assertNull(measuredCalories(Double.NaN, 80.0, 1800))
        assertNull(measuredCalories(0.0, 80.0, 1800))
    }

    @Test fun estimateIsTheFallback() {
        val estimate = strengthCalories(80.0, 1800)!!
        assertFalse(estimate.measured)
        assertEquals(estimate, preferMeasured(null, 80.0, 1800, estimate))
        assertTrue(preferMeasured(300.0, 80.0, 1800, estimate)!!.measured)
    }
}
