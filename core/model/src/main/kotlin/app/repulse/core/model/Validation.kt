package app.repulse.core.model

object Limits {
    const val MAX_REPS = 1000
    const val MAX_WEIGHT_KG = 1000.0
    const val MAX_DURATION_SEC = 24 * 3600
    const val MAX_DISTANCE_M = 1_000_000.0
    const val MIN_REST_SEC = 5
    const val MAX_REST_SEC = 3600
}

object SetValidator {
    /** Returns human-readable problems; empty means valid. */
    fun validate(kind: ExerciseKind, m: Measurement): List<String> {
        val problems = mutableListOf<String>()
        fun reps() {
            val r = m.reps
            if (r == null) problems += "Enter reps" else if (r !in 1..Limits.MAX_REPS) problems += "Reps must be 1–${Limits.MAX_REPS}"
        }
        fun noWeight() { if (m.weight != null) problems += "This exercise has no external weight" }
        fun noRods() { if (m.rods != null && !m.rods.isEmpty) problems += "This exercise has no Power Rods" }
        fun noDistance() { if (m.distance != null) problems += "This exercise has no distance" }
        fun duration(required: Boolean) {
            val d = m.durationSec
            if (d == null) { if (required) problems += "Enter a duration" }
            else if (d !in 1..Limits.MAX_DURATION_SEC) problems += "Duration must be 1 s – 24 h"
        }
        when (kind) {
            ExerciseKind.ROD_MACHINE -> {
                reps(); noWeight(); noDistance()
                if (m.rods == null || m.rods.isEmpty) problems += "Select at least one rod"
                if (m.durationSec != null) problems += "This exercise has no duration"
            }
            ExerciseKind.EXTERNAL_WEIGHT -> {
                reps(); noRods(); noDistance()
                val w = m.weight
                if (w == null) problems += "Enter the weight"
                else if (w.to(WeightUnit.KG) <= 0.0 || w.to(WeightUnit.KG) > Limits.MAX_WEIGHT_KG) problems += "Weight must be above 0 and at most 1000 kg"
                if (m.durationSec != null) problems += "This exercise has no duration"
            }
            ExerciseKind.BODYWEIGHT -> {
                reps(); noRods(); noWeight(); noDistance()
                if (m.durationSec != null) problems += "This exercise has no duration"
            }
            ExerciseKind.TIMED_HOLD -> {
                duration(required = true); noRods(); noWeight(); noDistance()
                if (m.reps != null) problems += "Timed holds have no reps"
            }
            ExerciseKind.CARDIO -> {
                duration(required = true); noRods(); noWeight()
                if (m.reps != null) problems += "Cardio has no reps"
                m.distance?.let { if (it.inMeters() <= 0.0 || it.inMeters() > Limits.MAX_DISTANCE_M) problems += "Distance must be above 0 and at most 1000 km" }
            }
        }
        return problems
    }
}

object Targets {
    const val MAX_SETS = 20
    fun validSets(v: Int?) = v == null || v in 1..MAX_SETS
    fun validReps(v: Int?) = v == null || v in 1..Limits.MAX_REPS
    fun validRest(v: Int?) = v == null || v in Limits.MIN_REST_SEC..Limits.MAX_REST_SEC
}
