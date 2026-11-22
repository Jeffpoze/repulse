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
