package app.repulse.core.model

data class RoutineEntry(
    val exerciseId: ExerciseId,
    val targetSets: Int? = null,
    val targetReps: Int? = null,
    val restSec: Int? = null,
)

data class Routine(
    val id: RoutineId,
    val name: String,
    val entries: List<RoutineEntry>,
    val builtIn: Boolean = false,
)
