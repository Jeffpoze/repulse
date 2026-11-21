package app.repulse.core.model

/** How a set of this exercise is measured. Each kind has its own validation rules. */
enum class ExerciseKind(val title: String) {
    /** Reps against Power Rod resistance; load is a manual record of the rods clipped on. */
    ROD_MACHINE("Power Rod machine"),
    /** Reps with an external weight (barbell, dumbbell, kettlebell). */
    EXTERNAL_WEIGHT("Free weight"),
    /** Reps with body weight only. */
    BODYWEIGHT("Bodyweight"),
    /** A timed hold such as a plank. */
    TIMED_HOLD("Timed hold"),
    /** Duration with optional distance. */
    CARDIO("Cardio"),
    ;

    val usesReps: Boolean get() = this == ROD_MACHINE || this == EXTERNAL_WEIGHT || this == BODYWEIGHT
}

/**
 * Stations on the Bowflex PR3000. Part names come from the "Features and Use" parts list in the
 * PR3000 owner's manual (p. 7).
 */
enum class Pr3000Station(val title: String, val manualPart: String) {
    UPPER_PULLEYS("Upper pulleys", "Lat Cross Bar with Pulleys"),
    CHEST("Chest station", "Chest Bar"),
    SEAT("Seat", "Seat Assembly"),
    LEG_ATTACHMENT("Leg attachment", "Leg Attachment"),
    LOW_PULLEYS("Low pulleys", "Squat Pulley Frame"),
}

data class Exercise(
    val id: ExerciseId,
    val name: String,
    val kind: ExerciseKind,
    val station: Pr3000Station? = null,
    /** True when the station mapping was checked against the owner's manual text. */
    val stationVerified: Boolean = false,
    /** The manual's own name for the variant this exercise maps to, when there is one. */
    val manualName: String? = null,
    val stationNote: String? = null,
    val builtIn: Boolean = false,
    val archived: Boolean = false,
) {
    init {
        require(name.isNotBlank()) { "Exercise name is required" }
        require(station == null || kind == ExerciseKind.ROD_MACHINE) { "Only Power Rod exercises have a PR3000 station" }
    }
}
