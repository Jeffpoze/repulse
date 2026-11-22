package app.repulse.mobile.ui

import app.repulse.core.activity.CalorieEstimate
import app.repulse.core.activity.estimatedCalories
import app.repulse.core.activity.preferMeasured
import app.repulse.core.model.WorkoutSession
import app.repulse.mobile.AppContainer

/** Calories for a finished workout: the watch's measurement when it tracked it, otherwise the estimate. */
internal suspend fun AppContainer.caloriesFor(s: WorkoutSession, weightKg: Double?): CalorieEstimate? {
    val activeSeconds = s.clock.accumulatedMs / 1000
    return preferMeasured(measuredCalories.get(s.id.value), weightKg, activeSeconds, estimatedCalories(s, weightKg, activeSeconds, cardio.meters(s.id)))
}

/** Label under a calorie number, saying where it came from. */
internal fun calorieLabel(base: String, kcal: CalorieEstimate?): String = when {
    kcal == null -> base
    kcal.measured -> "$base · watch"
    else -> "$base · est."
}
