package app.repulse.core.activity

/**
 * Estimated energy for resistance training from body weight and active time, using the
 * Compendium of Physical Activities value for general resistance training (3.5 MET). It is an
 * estimate, not a measurement; heart-rate-based estimates need age and sex, which REPULSE
 * doesn't collect.
 */
fun strengthCalories(weightKg: Double?, activeSeconds: Long, met: Double = 3.5): CalorieEstimate? {
    if (weightKg == null || weightKg !in 25.0..350.0 || activeSeconds <= 0) return null
    val hours = activeSeconds / 3600.0
    val total = met * weightKg * hours
    val active = (met - 1.0) * weightKg * hours
    return CalorieEstimate(active.toInt(), total.toInt())
}

/**
 * Calories the watch measured, split into active and total. Health Services reports total energy
 * including resting, so resting (1 MET for the workout's active time) is taken off to get active
 * calories, the figure NutriJournal counts. Needs body weight for that split; returns null without it.
 */
fun measuredCalories(totalKcal: Double?, weightKg: Double?, activeSeconds: Long): CalorieEstimate? {
    if (totalKcal == null || !totalKcal.isFinite() || totalKcal <= 0.0) return null
    if (weightKg == null || !weightKg.isFinite() || weightKg !in 25.0..350.0 || activeSeconds <= 0) return null
    val resting = weightKg * activeSeconds / 3600.0
    val active = (totalKcal - resting).coerceAtLeast(0.0)
    return CalorieEstimate(active.toInt(), totalKcal.toInt(), measured = true)
}

/** The watch's measurement when there is one, otherwise [estimate]. */
fun preferMeasured(totalKcal: Double?, weightKg: Double?, activeSeconds: Long, estimate: CalorieEstimate?): CalorieEstimate? =
    measuredCalories(totalKcal, weightKg, activeSeconds) ?: estimate

/**
 * The calorie estimate for [s] by activity: walking from distance, running and cycling at fixed
 * METs, strength at the resistance-training MET. Phone, watch and the NutriJournal export use it.
 */
fun estimatedCalories(s: app.repulse.core.model.WorkoutSession, weightKg: Double?, activeSeconds: Long, meters: Double): CalorieEstimate? =
    when (OutdoorActivity.of(s)) {
        OutdoorActivity.WALK -> walkingCalories(weightKg, activeSeconds, meters)
        OutdoorActivity.RUN -> strengthCalories(weightKg, activeSeconds, 9.8)
        OutdoorActivity.CYCLE -> strengthCalories(weightKg, activeSeconds, 7.5)
        null -> strengthCalories(weightKg, activeSeconds)
    }
