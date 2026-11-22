package app.repulse.mobile.ui

import app.repulse.core.activity.CalorieEstimate
import app.repulse.core.activity.OutdoorActivity
import app.repulse.core.activity.preferMeasured
import app.repulse.core.activity.strengthCalories
import app.repulse.core.activity.walkingCalories
import app.repulse.core.model.WorkoutSession
import app.repulse.mobile.AppContainer

/** The estimate for [s] from body weight, active time and activity type. */
internal fun estimatedCalories(s: WorkoutSession, weightKg: Double?, activeSeconds: Long, meters: Double): CalorieEstimate? =
    when (OutdoorActivity.of(s)) {
        OutdoorActivity.WALK -> walkingCalories(weightKg, activeSeconds, meters)
        OutdoorActivity.RUN -> strengthCalories(weightKg, activeSeconds, 9.8)
        OutdoorActivity.CYCLE -> strengthCalories(weightKg, activeSeconds, 7.5)
        null -> strengthCalories(weightKg, activeSeconds)
    }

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
