package app.repulse.core.workout

import app.repulse.core.model.Exercise
import app.repulse.core.model.ExerciseId
import app.repulse.core.model.ExerciseKind
import app.repulse.core.model.Instant
import app.repulse.core.model.SessionStatus
import app.repulse.core.model.WeightUnit
import app.repulse.core.model.WorkoutSession
import app.repulse.core.model.epochMs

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

/** Your best set of each exercise in finished workouts, most recent first. */
fun personalBests(sessions: List<WorkoutSession>, exercises: Map<ExerciseId, Exercise>): List<PersonalBest> {
    val bests = mutableMapOf<ExerciseId, PersonalBest>()
    for (s in sessions) {
        if (s.status != SessionStatus.FINISHED) continue
        for (set in s.liveSets) {
            val e = exercises[set.exerciseId] ?: continue
            val candidate = bestOf(e, set.measurement, set.completedAt) ?: continue
            val old = bests[e.id]
            val better = old == null || candidate.value > old.value ||
                (candidate.value == old.value && (candidate.reps ?: 0) > (old.reps ?: 0))
            if (better) bests[e.id] = candidate
        }
    }
    return bests.values.sortedByDescending { it.at.epochMs() }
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
