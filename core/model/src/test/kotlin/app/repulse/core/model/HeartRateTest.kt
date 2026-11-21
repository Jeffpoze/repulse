package app.repulse.core.model

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.time.Instant

class HeartRateTest {
    private val t0 = Instant.parse("2026-11-21T20:00:00Z")

    @Test fun summaryOfSamples() {
        val s = HeartRate.summarize(listOf(HeartRateSample(t0, 100), HeartRateSample(t0.plusSeconds(1), 140), HeartRateSample(t0.plusSeconds(2), 121)))!!
        assertEquals(HeartRateSummary(120, 140, 100, 3), s)
        assertNull(HeartRate.summarize(emptyList()))
    }

    @Test fun staleOrMissingReadingIsNotShown() {
        val last = HeartRateSample(t0, 132)
        assertEquals(132, HeartRate.current(last, t0.plusSeconds(10)))
        assertNull(HeartRate.current(last, t0.plusSeconds(16)))
        assertNull(HeartRate.current(null, t0))
    }

    @Test fun implausibleReadingsRejected() {
        assertFalse(HeartRate.isPlausible(0.0))
        assertFalse(HeartRate.isPlausible(Double.NaN))
        assertFalse(HeartRate.isPlausible(300.0))
        assertTrue(HeartRate.isPlausible(62.0))
    }
}
