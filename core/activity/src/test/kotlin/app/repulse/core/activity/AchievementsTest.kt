package app.repulse.core.activity

import app.repulse.core.model.SessionId
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.time.LocalDateTime
import java.time.ZoneOffset

class AchievementsTest {
    private val zone = ZoneOffset.UTC

    private fun w(
        day: String, minutes: Long = 30, kcal: Int = 50, rods: Int = 0, volume: Int = 0, meters: Double = 0.0,
        outdoor: OutdoorActivity? = null, measured: Boolean = false, bests: Map<String, Double> = emptyMap(), id: String = day,
    ) = JournalWorkout(
        SessionId(id), "Workout", LocalDateTime.parse("${day}T08:00").toInstant(ZoneOffset.UTC), minutes * 60,
        CalorieEstimate(kcal, kcal + 30, measured), 3, 30, volume, rods, null, meters, outdoor, bowflex = rods > 0, bests = bests,
    )

    private fun eval(list: List<JournalWorkout>) = Achievements.evaluate(list, zone, weeklyWorkoutGoal = 3, weeklyMinuteGoal = 150).associateBy { it.badge.id }

    @Test fun firstsAreEarnedByTheWorkoutThatDidIt() {
        val a = eval(listOf(w("2026-11-02"), w("2026-11-03", rods = 120, id = "bow"), w("2026-11-04", meters = 1200.0, outdoor = OutdoorActivity.WALK, id = "walk")))
        assertEquals(listOf(SessionId("2026-11-02")), a["first_workout"]!!.earned!!.workouts)
        assertEquals(listOf(SessionId("bow")), a["first_bowflex"]!!.earned!!.workouts)
        assertEquals(listOf(SessionId("bow")), a["rods_100"]!!.earned!!.workouts)
        assertFalse(a["rods_150"]!!.unlocked)
        assertEquals("Heaviest so far: 120 lb", a["rods_150"]!!.progress)
        assertEquals(listOf(SessionId("walk")), a["walk_1k"]!!.earned!!.workouts)
    }

    @Test fun perfectAndActiveWeeksRepeatOncePerWeek() {
        val week1 = listOf(w("2026-11-02", 60), w("2026-11-03", 60), w("2026-11-04", 60), w("2026-11-05", 60))
        val week2 = listOf(w("2026-11-09", 60), w("2026-11-10", 60), w("2026-11-11", 60))
        val a = eval(week1 + week2)
        assertEquals(2, a["perfect_week"]!!.earned!!.times)
        assertEquals(listOf(SessionId("2026-11-04"), SessionId("2026-11-11")), a["perfect_week"]!!.earned!!.workouts)
        // 150 minutes is crossed by the third 60-minute workout of each week.
        assertEquals(listOf(SessionId("2026-11-04"), SessionId("2026-11-11")), a["active_week"]!!.earned!!.workouts)
        assertTrue(a["streak_2"]!!.unlocked)
        assertFalse(a["streak_4"]!!.unlocked)
    }

    @Test fun newBestNeedsAnEarlierValueToBeat() {
        val a = eval(listOf(w("2026-11-02", bests = mapOf("chest" to 120.0)), w("2026-11-04", bests = mapOf("chest" to 120.0)), w("2026-11-06", bests = mapOf("chest" to 140.0), id = "pr")))
        assertEquals(listOf(SessionId("pr")), a["new_best"]!!.earned!!.workouts)
    }

    @Test fun workoutCountProgressAndEarnedBy() {
        val list = (1..10).map { w("2026-10-%02d".format(it)) }
        val all = Achievements.evaluate(list, zone, 3, 150)
        val a = all.associateBy { it.badge.id }
        assertEquals(listOf(SessionId("2026-10-10")), a["workouts_10"]!!.earned!!.workouts)
        assertEquals("10 of 25 workouts", a["workouts_25"]!!.progress)
        assertNull(a["workouts_10"]!!.progress)
        assertTrue(Achievements.earnedBy(all, SessionId("2026-10-10")).any { it.badge.id == "workouts_10" })
    }

    @Test fun burnAndDistanceTiers() {
        val a = eval(listOf(w("2026-11-02", kcal = 260, meters = 6000.0, outdoor = OutdoorActivity.WALK), w("2026-11-03", meters = 5000.0, outdoor = OutdoorActivity.RUN)))
        assertTrue(a["burn_250"]!!.unlocked)
        assertFalse(a["burn_500"]!!.unlocked)
        assertTrue(a["walk_5k"]!!.unlocked)
        assertTrue(a["distance_10"]!!.unlocked)
    }
}
