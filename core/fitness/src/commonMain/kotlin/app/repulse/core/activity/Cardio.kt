package app.repulse.core.activity

import app.repulse.core.model.ExerciseId
import app.repulse.core.model.WorkoutSession
import kotlin.math.roundToInt

enum class OutdoorActivity(val exerciseId: ExerciseId, val title: String, val maxMetersPerSecond: Double) {
    WALK(ExerciseId("ex.cardio.walk"), "Outdoor walk", 3.5),
    RUN(ExerciseId("ex.cardio.run"), "Outdoor run", 9.0),
    CYCLE(ExerciseId("ex.cardio.cycle"), "Outdoor cycle", 25.0);

    companion object {
        fun of(session: WorkoutSession?): OutdoorActivity? {
            if (session == null || session.routineId != null) return null
            return entries.firstOrNull { session.title == it.title && session.exercises.firstOrNull()?.exerciseId == it.exerciseId }
        }
    }
}


/** [measured] is true when the numbers come from the watch's sensors rather than an estimate. */
data class CalorieEstimate(val active: Int, val total: Int, val measured: Boolean = false)

fun walkingCalories(weightKg: Double?, activeSeconds: Long, meters: Double): CalorieEstimate? {
    if (weightKg == null || !weightKg.isFinite() || weightKg !in 25.0..350.0 || activeSeconds <= 0 || meters <= 0) return null
    val mph = meters / 1609.344 * 3600 / activeSeconds
    val met = when {
        mph < 2.0 -> 2.3
        mph < 2.8 -> 3.0
        mph < 3.5 -> 3.8
        else -> 4.8
    }
    val resting = 3.5 * weightKg / 200 * activeSeconds / 60
    return CalorieEstimate(((met - 1) * resting).roundToInt(), (met * resting).roundToInt())
}
