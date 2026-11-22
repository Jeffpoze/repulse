package app.repulse.core.model

enum class MuscleGroup(val title: String) {
    CHEST("Chest"),
    BACK("Back"),
    SHOULDERS("Shoulders"),
    BICEPS("Biceps"),
    TRICEPS("Triceps"),
    CORE("Core"),
    GLUTES("Glutes"),
    QUADS("Quads"),
    HAMSTRINGS("Hamstrings"),
    CALVES("Calves"),
    CARDIO("Cardio"),
}

/**
 * Primary muscles for built-in exercises, used for coverage and exercise info. Custom
 * exercises have none until the user can set them.
 */
object Muscles {
    private fun m(vararg g: MuscleGroup) = g.toList()
    private val C = MuscleGroup.CHEST; private val B = MuscleGroup.BACK; private val S = MuscleGroup.SHOULDERS
    private val BI = MuscleGroup.BICEPS; private val T = MuscleGroup.TRICEPS; private val CO = MuscleGroup.CORE
    private val G = MuscleGroup.GLUTES; private val Q = MuscleGroup.QUADS; private val H = MuscleGroup.HAMSTRINGS
    private val CA = MuscleGroup.CALVES; private val CD = MuscleGroup.CARDIO

    private val byId: Map<String, List<MuscleGroup>> = mapOf(
        "ex.pr3000.chest_press" to m(C, T, S),
        "ex.pr3000.decline_press" to m(C, T),
        "ex.pr3000.incline_press" to m(C, S, T),
        "ex.pr3000.seated_row" to m(B, BI),
        "ex.pr3000.floor_seated_row" to m(B, BI),
        "ex.pr3000.lat_pulldown" to m(B, BI),
        "ex.pr3000.reverse_pulldown" to m(B, BI),
        "ex.pr3000.stiff_arm_pulldown" to m(B, T),
        "ex.pr3000.high_rear_delt_row" to m(S, B),
        "ex.pr3000.shoulder_press" to m(S, T),
        "ex.pr3000.shrug" to m(B),
        "ex.pr3000.lateral_raise" to m(S),
        "ex.pr3000.internal_rotation" to m(S),
        "ex.pr3000.external_rotation" to m(S),
        "ex.pr3000.low_back_extension" to m(B, G),
        "ex.pr3000.triceps_pushdown" to m(T),
        "ex.pr3000.triceps_extension" to m(T),
        "ex.pr3000.triceps_kickback" to m(T),
        "ex.pr3000.biceps_curl" to m(BI),
        "ex.pr3000.abdominal_crunch" to m(CO),
        "ex.pr3000.trunk_rotation" to m(CO),
        "ex.pr3000.leg_extension" to m(Q),
        "ex.pr3000.squat" to m(Q, G, H),
        "ex.pr3000.hip_extension" to m(G, H),
        "ex.pr3000.hip_abduction" to m(G),
        "ex.pr3000.hip_adduction" to m(Q, G),
        "ex.pr3000.leg_kickback" to m(G, H),
        "ex.pr3000.calf_raise" to m(CA),
        "ex.bw.push_up" to m(C, T, S),
        "ex.bw.wall_push_up" to m(C, T, S),
        "ex.bw.pull_up" to m(B, BI),
        "ex.bw.squat" to m(Q, G),
        "ex.bw.lunge" to m(Q, G, H),
        "ex.bw.crunch" to m(CO),
        "ex.bw.dip" to m(T, C),
        "ex.fw.back_squat" to m(Q, G, H),
        "ex.fw.bench_press" to m(C, T, S),
        "ex.fw.deadlift" to m(H, G, B),
        "ex.fw.overhead_press" to m(S, T),
        "ex.fw.db_row" to m(B, BI),
        "ex.fw.db_curl" to m(BI),
        "ex.fw.goblet_squat" to m(Q, G),
        "ex.fw.kb_swing" to m(G, H, CO),
        "ex.hold.plank" to m(CO),
        "ex.hold.side_plank" to m(CO),
        "ex.hold.wall_sit" to m(Q),
        "ex.cardio.run" to m(CD),
        "ex.cardio.walk" to m(CD),
        "ex.cardio.cycle" to m(CD),
        "ex.cardio.row" to m(CD),
        "ex.cardio.elliptical" to m(CD),
        "ex.cardio.jump_rope" to m(CD),
    )

    fun of(id: ExerciseId): List<MuscleGroup> = byId[id.value].orEmpty()

    /** Every body area [id] works. An exercise can belong to several (chest press: Chest, Shoulders, Arms). */
    fun areasOf(id: ExerciseId): Set<BodyArea> = of(id).mapNotNullTo(linkedSetOf()) { BodyArea.of(it) }
}

/** Broad areas for choosing exercises, e.g. "chest day". Each groups one or more [MuscleGroup]s. */
enum class BodyArea(val title: String, val muscles: Set<MuscleGroup>) {
    CHEST("Chest", setOf(MuscleGroup.CHEST)),
    BACK("Back", setOf(MuscleGroup.BACK)),
    SHOULDERS("Shoulders", setOf(MuscleGroup.SHOULDERS)),
    ARMS("Arms", setOf(MuscleGroup.BICEPS, MuscleGroup.TRICEPS)),
    LEGS("Legs", setOf(MuscleGroup.GLUTES, MuscleGroup.QUADS, MuscleGroup.HAMSTRINGS, MuscleGroup.CALVES)),
    CORE("Core", setOf(MuscleGroup.CORE));

    companion object {
        fun of(group: MuscleGroup): BodyArea? = entries.firstOrNull { group in it.muscles }
    }
}
