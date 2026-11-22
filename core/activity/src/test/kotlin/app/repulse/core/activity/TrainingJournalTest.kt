package app.repulse.core.activity

import app.repulse.core.model.SessionId
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.time.LocalDateTime
import java.time.ZoneId
import java.time.ZoneOffset

class TrainingJournalTest {
    private val zone: ZoneId = ZoneOffset.UTC
    // Sunday 22 Nov 2026, so this week started Monday 16 Nov.
    private val now = LocalDateTime.of(2026, 11, 22, 12, 0).toInstant(ZoneOffset.UTC)

    private fun w(
        day: String, kcal: Int?, minutes: Long = 30, measured: Boolean = false,
        rods: Int = 0, volume: Int = 0, meters: Double = 0.0, outdoor: OutdoorActivity? = null, title: String = "Workout",
    ) = JournalWorkout(
        SessionId(day + title), title, LocalDateTime.parse("${day}T08:00").toInstant(ZoneOffset.UTC), minutes * 60,
        kcal?.let { CalorieEstimate(it, it + 40, measured) }, 3, 30, volume, rods, if (rods > 0) "Chest press" else null,
        meters, outdoor, bowflex = rods > 0,
    )

    @Test fun weeksEndWithThisWeekAndAverageTheCompletedOnes() {
        val j = Journal.compute(
            listOf(w("2026-10-27", 100), w("2026-11-03", 200), w("2026-11-10", 300), w("2026-11-20", 50), w("2026-11-21", 70)),
            now, zone,
        )
        assertEquals(listOf(100, 200, 300, 120), j.weeks.map { it.activeKcal })
        assertEquals(120, j.thisWeek!!.activeKcal)
        assertEquals(300, j.lastWeek!!.activeKcal)
        assertEquals(200, j.weeklyAverage)
        assertEquals(2, j.thisWeek!!.workouts)
    }

    @Test fun emptyJournalHasNoLatestOrAverageButFourWeeks() {
        val j = Journal.compute(emptyList(), now, zone)
        assertNull(j.latest)
        assertEquals(4, j.weeks.size)
        assertEquals(0, j.weeklyAverage)
        assertTrue(j.awards.isEmpty())
    }

    @Test fun latestIsTheMostRecentWorkout() {
        val j = Journal.compute(listOf(w("2026-11-21", 70, title = "B"), w("2026-11-20", 50, title = "A")), now, zone)
        assertEquals("B", j.latest!!.title)
    }

    @Test fun awardsCoverStreaksRecordsStrengthAndFirsts() {
        val j = Journal.compute(
            listOf(
                w("2026-11-09", 80, rods = 120, volume = 2400, title = "Bowflex"),
                w("2026-11-16", 150, measured = true, minutes = 45),
                w("2026-11-17", 60, meters = 3200.0, outdoor = OutdoorActivity.WALK, title = "Walk"),
            ),
            now, zone,
        )
        val titles = j.awards.map { it.title }
        assertTrue(titles.contains("2-week streak"))
        assertTrue(titles.contains("2 days in a row"))
        assertTrue(titles.contains("Most calories: 150 cal"))
        assertTrue(titles.contains("Longest workout: 45 min"))
        assertTrue(titles.contains("Farthest: 3.20 km"))
        assertTrue(titles.contains("Heaviest rods: 120 lb"))
        assertTrue(titles.contains("First Bowflex workout"))
        assertTrue(titles.contains("First walk"))
        assertTrue(titles.contains("First watch-measured workout"))
    }

    @Test fun newAwardsAreWhatTheLatestWorkoutEarned() {
        val before = Journal.compute(listOf(w("2026-11-09", 80, rods = 120, title = "Bowflex")), now, zone).awards
        val after = Journal.compute(
            listOf(w("2026-11-09", 80, rods = 120, title = "Bowflex"), w("2026-11-16", 150, rods = 140, title = "Bowflex")),
            now, zone,
        ).awards
        val earned = newAwards(before, after).map { it.title }
        assertTrue(earned.contains("Heaviest rods: 140 lb"))
        assertTrue(earned.contains("Most calories: 150 cal"))
        assertTrue(earned.contains("2-week streak"))
        assertTrue(earned.none { it == "First workout" || it == "First Bowflex workout" })
    }

    @Test fun burnRateIsAverageActiveCaloriesPerMinute() {
        assertEquals(5.0, w("2026-11-20", 150, minutes = 30).burnRate!!, 0.001)
    }
}
