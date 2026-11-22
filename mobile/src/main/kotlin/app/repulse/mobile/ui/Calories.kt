package app.repulse.mobile.ui

import app.repulse.core.activity.CalorieEstimate
import app.repulse.core.activity.estimatedCalories
import app.repulse.core.activity.preferMeasured
import app.repulse.core.model.WorkoutSession
import app.repulse.mobile.AppContainer

/** Calories for a finished workout: the watch's measurement when it tracked it, otherwise the estimate. */
internal suspend fun AppContainer.caloriesFor(s: WorkoutSession, weightKg: Double?): CalorieEstimate? {
    val activeSeconds = s.clock.accumulatedMs / 1000
    return preferMeasured(measuredCalories.get(s.id.value), weightKg, activeSeconds, estimatedCalories(s, weightKg, activeSeconds, cardio.distanceFor(s)))
}

/** Label under a calorie number, saying where it came from. */
internal fun calorieLabel(base: String, kcal: CalorieEstimate?): String = when {
    kcal == null -> base
    kcal.measured -> "$base · watch"
    else -> "$base · est."
}

/** A finished workout as the Progress journal sees it, with the same calories as NutriJournal. */
internal suspend fun AppContainer.journalWorkout(
    s: WorkoutSession,
    byId: Map<app.repulse.core.model.ExerciseId, app.repulse.core.model.Exercise>,
    weightKg: Double?,
): app.repulse.core.activity.JournalWorkout {
    val rodSets = s.liveSets.filter { it.measurement.rods?.isEmpty == false }
    fun total(r: app.repulse.core.model.RodLoad) = r.picks.sumOf { it.nominalLb }
    val heaviest = rodSets.maxByOrNull { total(it.measurement.rods!!) }
    return app.repulse.core.activity.JournalWorkout(
        id = s.id,
        title = s.title,
        startedAt = s.startedAt,
        activeSeconds = s.clock.accumulatedMs / 1000,
        kcal = caloriesFor(s, weightKg),
        sets = s.liveSets.size,
        reps = s.liveSets.sumOf { it.measurement.reps ?: 0 },
        rodVolumeLb = rodSets.sumOf { (it.measurement.reps ?: 0) * total(it.measurement.rods!!) },
        heaviestRodLb = heaviest?.let { total(it.measurement.rods!!) } ?: 0,
        heaviestRodExercise = heaviest?.let { byId[it.exerciseId]?.name },
        meters = cardio.distanceFor(s),
        outdoor = app.repulse.core.activity.OutdoorActivity.of(s),
        bowflex = s.exercises.any { byId[it.exerciseId]?.station != null },
        bests = s.liveSets.mapNotNull { set -> byId[set.exerciseId]?.let { app.repulse.core.workout.bestOf(it, set.measurement, set.completedAt) } }
            .groupBy { it.exerciseId.value }.mapValues { (_, list) -> list.maxOf { it.value } },
    )
}
