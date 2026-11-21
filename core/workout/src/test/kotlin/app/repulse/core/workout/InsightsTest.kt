package app.repulse.core.workout

import app.repulse.core.model.ActiveClock
import app.repulse.core.model.Measurement
import app.repulse.core.model.MuscleGroup
import app.repulse.core.model.RodId
import app.repulse.core.model.RodLoad
import app.repulse.core.model.RodPick
import app.repulse.core.model.Seed
import app.repulse.core.model.SessionId
import app.repulse.core.model.SessionStatus
import app.repulse.core.model.SetEntry
import app.repulse.core.model.SetId
import app.repulse.core.model.Side
import app.repulse.core.model.WorkoutSession
import org.junit.Assert.assertEquals
import org.junit.Test
import java.time.DayOfWeek
import java.time.Instant
import java.time.ZoneOffset

class InsightsTest {
    private val zone = ZoneOffset.UTC
    private val now = Instant.parse("2026-11-21T18:00:00Z") // Saturday
    private val catalog = Seed.exercises.associateBy { it.id }

    private fun rods(vararg lb: Int) = RodLoad(lb.mapIndexed { i, v -> RodPick(RodId("r$i"), if (i % 2 == 0) Side.LEFT else Side.RIGHT, "$v lb", v) })

    private fun session(id: String, at: String, status: SessionStatus = SessionStatus.FINISHED, vararg sets: Pair<app.repulse.core.model.ExerciseId, Measurement>): WorkoutSession {
        val start = Instant.parse(at)
        return WorkoutSession(
            SessionId(id), "t", null, status, start, 0,
            sets = sets.mapIndexed { i, (e, m) -> SetEntry(SetId("$id-$i"), SessionId(id), e, 1, m, start.plusSeconds(60L * i), 0) },
            clock = ActiveClock(accumulatedMs = 30 * 60_000),
        )
    }

    @Test fun weeklyStatsStreakMusclesAndBests() {
        val sessions = listOf(
            session("a", "2026-11-17T18:00:00Z", SessionStatus.FINISHED,
                Seed.Ids.LAT_PULLDOWN to Measurement(reps = 10, rods = rods(50, 50)),
                Seed.Ids.WALL_PUSH_UP to Measurement(reps = 15)),
            session("b", "2026-11-20T18:00:00Z", SessionStatus.FINISHED,
                Seed.Ids.LAT_PULLDOWN to Measurement(reps = 8, rods = rods(50, 30, 50, 30))),
            session("c", "2026-11-10T18:00:00Z", SessionStatus.FINISHED, Seed.Ids.WALL_PUSH_UP to Measurement(reps = 20)),
            session("d", "2026-11-21T17:00:00Z", SessionStatus.ACTIVE, Seed.Ids.WALL_PUSH_UP to Measurement(reps = 99)),
        )
        val i = Insights.compute(sessions, catalog, now, zone)
        assertEquals(setOf(DayOfWeek.TUESDAY, DayOfWeek.FRIDAY), i.daysTrained)
        assertEquals(2, i.weekWorkouts)
        assertEquals(3, i.weekSets)
        assertEquals(60, i.weekActiveMinutes)
        assertEquals(2, i.weekStreak)
        assertEquals(3, i.totalWorkouts)
        assertEquals(2, i.muscleSets7d[MuscleGroup.BACK])
        assertEquals(1, i.muscleSets7d[MuscleGroup.CHEST])
        val lat = i.bests.first { it.exerciseId == Seed.Ids.LAT_PULLDOWN }
        assertEquals(160.0, lat.value, 0.0)
        assertEquals(8, lat.reps)
        // The unfinished session's 99 reps never count.
        assertEquals(20.0, i.bests.first { it.exerciseId == Seed.Ids.WALL_PUSH_UP }.value, 0.0)
    }

    @Test fun streakIsZeroAfterAMissedWeek() {
        val i = Insights.compute(listOf(session("x", "2026-11-03T18:00:00Z")), catalog, now, zone)
        assertEquals(0, i.weekStreak)
        assertEquals(0, i.weekWorkouts)
    }

    @Test fun everyBuiltInExerciseHasMuscles() {
        val missing = Seed.exercises.filter { app.repulse.core.model.Muscles.of(it.id).isEmpty() }.map { it.id.value }
        assertEquals(emptyList<String>(), missing)
    }
}
