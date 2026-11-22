package app.repulse.core.workout

import app.repulse.core.model.Exercise
import app.repulse.core.model.ExerciseId
import app.repulse.core.model.ExerciseKind
import app.repulse.core.model.MuscleGroup
import app.repulse.core.model.Muscles
import app.repulse.core.model.SessionStatus
import app.repulse.core.model.RodLoad
import app.repulse.core.model.WeightUnit
import app.repulse.core.model.WorkoutSession
import java.time.DayOfWeek
import java.time.Instant
import java.time.LocalDate
import java.time.ZoneId
import java.time.temporal.TemporalAdjusters

/** A best set for one exercise. [value] is in [unit]; what it measures depends on the kind. */
data class PersonalBest(
    val exerciseId: ExerciseId,
    val exerciseName: String,
    val value: Double,
    val unit: String,
    val metric: String,
    val reps: Int?,
    val at: Instant,
)

data class TrainingDay(val workouts: Int, val sets: Int, val activeMillis: Long)

data class ProgressSet(val at: Instant, val reps: Int, val rods: RodLoad?)

data class Insights(
    val weekStart: LocalDate,
    val daysTrained: Set<DayOfWeek>,
    val weekWorkouts: Int,
    val weekSets: Int,
    val weekActiveMinutes: Long,
    /** Consecutive weeks (including this one if trained) with at least one finished workout. */
    val weekStreak: Int,
    val totalWorkouts: Int,
    /** Working sets per muscle group over the last 7 days. */
    val muscleSets7d: Map<MuscleGroup, Int>,
    val bests: List<PersonalBest>,
    val dailySets: List<Int> = emptyList(),
    val through: LocalDate? = null,
    val trainingDays: Map<LocalDate, TrainingDay> = emptyMap(),
    val exerciseProgress: Map<ExerciseId, List<ProgressSet>> = emptyMap(),
) {
    companion object {
        /**
         * All figures come from finished sessions only. Rod values are nominal ratings and are
         * never mixed with free-weight loads.
         */
        fun compute(sessions: List<WorkoutSession>, exercises: Map<ExerciseId, Exercise>, now: Instant, zone: ZoneId): Insights {
            val done = sessions.filter { it.status == SessionStatus.FINISHED }
            val today = now.atZone(zone).toLocalDate()
            val weekStart = today.with(TemporalAdjusters.previousOrSame(DayOfWeek.MONDAY))
            fun day(s: WorkoutSession) = s.startedAt.atZone(zone).toLocalDate()
            val thisWeek = done.filter { day(it) in weekStart..today }

            val weeksTrained = done.map { day(it).with(TemporalAdjusters.previousOrSame(DayOfWeek.MONDAY)) }.toSet()
            var streak = 0
            var w = if (weekStart in weeksTrained) weekStart else weekStart.minusWeeks(1)
            while (w in weeksTrained) { streak++; w = w.minusWeeks(1) }

            val since = now.minusSeconds(7L * 24 * 3600)
            val muscle = mutableMapOf<MuscleGroup, Int>()
            done.filter { it.startedAt.isAfter(since) }.flatMap { it.liveSets }.forEach { set ->
                Muscles.of(set.exerciseId).forEach { g -> muscle[g] = (muscle[g] ?: 0) + 1 }
            }

            val bests = mutableMapOf<ExerciseId, PersonalBest>()
            for (s in done) for (set in s.liveSets) {
                val e = exercises[set.exerciseId] ?: continue
                val m = set.measurement
                val candidate = bestOf(e, m, set.completedAt) ?: continue
                val old = bests[e.id]
                val better = old == null || candidate.value > old.value ||
                    (candidate.value == old.value && (candidate.reps ?: 0) > (old.reps ?: 0))
                if (better) bests[e.id] = candidate
            }

            return Insights(
                weekStart = weekStart,
                daysTrained = thisWeek.map { day(it).dayOfWeek }.toSet(),
                weekWorkouts = thisWeek.size,
                weekSets = thisWeek.sumOf { it.liveSets.size },
                weekActiveMinutes = thisWeek.sumOf { it.clock.accumulatedMs } / 60_000,
                weekStreak = streak,
                totalWorkouts = done.size,
                muscleSets7d = muscle,
                bests = bests.values.sortedByDescending { it.at },
                through = today,
                trainingDays = done.filter { !day(it).isAfter(today) }.groupBy(::day).mapValues { (_, sessions) ->
                    TrainingDay(sessions.size, sessions.sumOf { it.liveSets.size }, sessions.sumOf { it.clock.accumulatedMs })
                },
                dailySets = DayOfWeek.entries.map { weekday -> thisWeek.filter { day(it).dayOfWeek == weekday }.sumOf { it.liveSets.size } },
                exerciseProgress = done.flatMap { it.liveSets }.groupBy { it.exerciseId }.mapValues { (_, sets) ->
                    sets.sortedByDescending { it.completedAt }.mapNotNull { set ->
                        set.measurement.reps?.let { ProgressSet(set.completedAt, it, set.measurement.rods) }
                    }.take(12).reversed()
                },
            )
        }
    }
}

/**
 * What a set counts for in personal bests: nominal rods (both sides) for the PR3000, weight in lb,
 * reps for bodyweight, seconds for holds, km for cardio. Null when the set has none of that.
 */
fun bestOf(e: Exercise, m: app.repulse.core.model.Measurement, at: Instant): PersonalBest? = when (e.kind) {
    ExerciseKind.ROD_MACHINE -> m.rods?.takeIf { !it.isEmpty }?.let { r ->
        PersonalBest(e.id, e.name, r.picks.sumOf { it.nominalLb }.toDouble(), "lb", "nominal rods (both sides)", m.reps, at)
    }
    ExerciseKind.EXTERNAL_WEIGHT -> m.weight?.let { PersonalBest(e.id, e.name, it.to(WeightUnit.LB), "lb", "weight", m.reps, at) }
    ExerciseKind.BODYWEIGHT -> m.reps?.let { PersonalBest(e.id, e.name, it.toDouble(), "reps", "reps", it, at) }
    ExerciseKind.TIMED_HOLD -> m.durationSec?.let { PersonalBest(e.id, e.name, it.toDouble(), "s", "hold", null, at) }
    ExerciseKind.CARDIO -> m.distance?.let { PersonalBest(e.id, e.name, it.inMeters() / 1000.0, "km", "distance", null, at) }
}

/**
 * A set that beats [previous] (your best from finished workouts) and every earlier set of the same
 * exercise in this workout. Null when it doesn't, or when there's no earlier best to beat.
 */
fun newRecord(candidate: PersonalBest?, previous: PersonalBest?, earlierThisWorkout: List<PersonalBest>): PersonalBest? {
    if (candidate == null || previous == null) return null
    val bar = maxOf(previous.value, earlierThisWorkout.maxOfOrNull { it.value } ?: Double.NEGATIVE_INFINITY)
    return candidate.takeIf { it.value > bar }
}
