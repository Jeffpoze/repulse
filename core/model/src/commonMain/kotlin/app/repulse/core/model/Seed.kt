package app.repulse.core.model

/**
 * Built-in data with fixed IDs so the phone and watch agree without sync. Seeded once; the user
 * can edit or archive anything afterwards.
 */
object Seed {
    const val VERSION = 5

    /** Rest between sets on the Bowflex routine (also the app default). */
    const val PR3000_REST_SEC = 30

    object Ids {
        val CHEST_PRESS = ExerciseId("ex.pr3000.chest_press")
        val FLOOR_SEATED_ROW = ExerciseId("ex.pr3000.floor_seated_row")
        val SEATED_ROW = ExerciseId("ex.pr3000.seated_row")
        val LAT_PULLDOWN = ExerciseId("ex.pr3000.lat_pulldown")
        val LEG_EXTENSION = ExerciseId("ex.pr3000.leg_extension")
        val PUSH_UP = ExerciseId("ex.bw.push_up")
        val WALL_PUSH_UP = ExerciseId("ex.bw.wall_push_up")
        val ABDOMINAL_CRUNCH = ExerciseId("ex.pr3000.abdominal_crunch")
        val INCLINE_PRESS = ExerciseId("ex.pr3000.incline_press")
        val HIGH_REAR_DELT_ROW = ExerciseId("ex.pr3000.high_rear_delt_row")
        val PR3000_80_ROUTINE = RoutineId("routine.pr3000.eighty_per_side")
        val PR3000_ROUTINE = RoutineId("routine.pr3000.full_body")
        val PRESET_50_30 = PresetId("preset.pr3000.50_30")
    }

    /** Rest between sets on the default back-friendly routine (60–90 s recommended). */
    const val PR3000_ROUTINE_REST_SEC = 60

    const val PR3000_ROUTINE_NAME = "Bowflex PR3000 — Full Body"

    val pr3000Exercises = listOf(
        Exercise(
            Ids.CHEST_PRESS, "Chest press", ExerciseKind.ROD_MACHINE, Pr3000Station.CHEST,
            stationVerified = false, manualName = "Bench Press",
            stationNote = "Manual: Bench Press (p. 19), seated with your back against the Seat Back Pad. Its set-up is shown only in pictures, so check the station on your machine.",
            builtIn = true,
        ),
        Exercise(
            Ids.SEATED_ROW, "Seated row", ExerciseKind.ROD_MACHINE, Pr3000Station.SEAT,
            stationVerified = false, manualName = null,
            stationNote = "Previously saved row entry. For the floor-seated variation, choose Seated row (on the floor).",
            builtIn = true,
        ),
        Exercise(
            Ids.LAT_PULLDOWN, "Lat pulldown", ExerciseKind.ROD_MACHINE, Pr3000Station.UPPER_PULLEYS,
            stationVerified = true, manualName = "Narrow Pulldowns with Handgrips",
            stationNote = "Manual: Narrow Pulldowns with Handgrips (p. 24), using the Lat Cross Bar with Pulleys.",
            builtIn = true,
        ),
        Exercise(
            Ids.LEG_EXTENSION, "Leg extension", ExerciseKind.ROD_MACHINE, Pr3000Station.LEG_ATTACHMENT,
            stationVerified = true, manualName = "Leg Extension",
            stationNote = "Manual: Leg Extension (p. 28), using the Leg Attachment.",
            builtIn = true,
        ),
        Exercise(
            Ids.FLOOR_SEATED_ROW, "Seated row (on the floor)", ExerciseKind.ROD_MACHINE,
            Pr3000Station.LOW_PULLEYS,
            stationNote = "Personal variation for logging. The PR3000 owner’s manual does not document this setup.",
            builtIn = true,
        ),
        manualExercise("decline_press", "Decline bench press", Pr3000Station.CHEST, 19, stationVerified = false),
        manualExercise(
            "incline_press", "Incline chest press", Pr3000Station.CHEST, 20,
            note = "New. Replaces wall push-ups and emphasizes your upper chest.",
        ),
        manualExercise(
            "high_rear_delt_row", "Crossover high rear delt row", Pr3000Station.UPPER_PULLEYS, 20,
            note = "New. Replaces your floor-seated row. Targets your upper back and rear shoulders.",
        ),
        manualExercise("shoulder_press", "Seated shoulder press", Pr3000Station.CHEST, 21, stationVerified = false),
        manualExercise("shrug", "Shoulder shrug", Pr3000Station.LOW_PULLEYS, 21),
        manualExercise("lateral_raise", "Lateral shoulder raise", Pr3000Station.LOW_PULLEYS, 22),
        manualExercise("internal_rotation", "Internal shoulder rotation", Pr3000Station.CHEST, 22),
        manualExercise("external_rotation", "External shoulder rotation", Pr3000Station.CHEST, 23),
        manualExercise("low_back_extension", "Standing low back extension", Pr3000Station.LOW_PULLEYS, 23),
        manualExercise("stiff_arm_pulldown", "Stiff-arm pulldown", Pr3000Station.UPPER_PULLEYS, 24),
        manualExercise("reverse_pulldown", "Reverse-grip pulldown", Pr3000Station.UPPER_PULLEYS, 25),
        manualExercise("triceps_pushdown", "Triceps pushdown", Pr3000Station.UPPER_PULLEYS, 25),
        manualExercise("triceps_extension", "Triceps extension", Pr3000Station.CHEST, 26),
        manualExercise("biceps_curl", "Seated biceps curl", Pr3000Station.LOW_PULLEYS, 26),
        manualExercise("triceps_kickback", "Triceps kickback", Pr3000Station.CHEST, 27),
        manualExercise(
            "abdominal_crunch", "Seated abdominal crunch", Pr3000Station.CHEST, 27,
            note = "New. Direct abdominal training without getting on the floor. Start light and stop if it aggravates your back.",
        ),
        manualExercise("trunk_rotation", "Trunk rotation", Pr3000Station.CHEST, 28),
        manualExercise("squat", "Squat", Pr3000Station.LOW_PULLEYS, 29),
        manualExercise("hip_extension", "Standing hip extension", Pr3000Station.LOW_PULLEYS, 29),
        manualExercise("hip_abduction", "Standing hip abduction", Pr3000Station.LOW_PULLEYS, 30),
        manualExercise("hip_adduction", "Standing hip adduction", Pr3000Station.LOW_PULLEYS, 30),
        manualExercise("leg_kickback", "Standing leg kickback", Pr3000Station.LOW_PULLEYS, 31),
        manualExercise("calf_raise", "Standing calf raise", Pr3000Station.LOW_PULLEYS, 31),
    )

    private fun manualExercise(
        id: String,
        name: String,
        station: Pr3000Station,
        page: Int,
        stationVerified: Boolean = true,
        note: String? = null,
    ) = Exercise(
        ExerciseId("ex.pr3000.$id"),
        name,
        ExerciseKind.ROD_MACHINE,
        station,
        stationVerified = stationVerified,
        stationNote = listOfNotNull(
            note,
            if (stationVerified) "PR3000 owner’s manual, p. $page (2009 edition)."
            else "PR3000 owner’s manual, p. $page (2009 edition). Check the illustrated setup for this exercise.",
        ).joinToString(" "),
        builtIn = true,
    )

    private fun ex(id: String, name: String, kind: ExerciseKind) = Exercise(ExerciseId(id), name, kind, builtIn = true)

    val generalExercises = listOf(
        Exercise(Ids.WALL_PUSH_UP, "Wall push-ups", ExerciseKind.BODYWEIGHT, builtIn = true),
        Exercise(Ids.PUSH_UP, "Push-ups", ExerciseKind.BODYWEIGHT, builtIn = true),
        ex("ex.bw.pull_up", "Pull-ups", ExerciseKind.BODYWEIGHT),
        ex("ex.bw.squat", "Bodyweight squats", ExerciseKind.BODYWEIGHT),
        ex("ex.bw.lunge", "Lunges", ExerciseKind.BODYWEIGHT),
        ex("ex.bw.crunch", "Crunches", ExerciseKind.BODYWEIGHT),
        ex("ex.bw.dip", "Dips", ExerciseKind.BODYWEIGHT),
        ex("ex.fw.back_squat", "Barbell back squat", ExerciseKind.EXTERNAL_WEIGHT),
        ex("ex.fw.bench_press", "Barbell bench press", ExerciseKind.EXTERNAL_WEIGHT),
        ex("ex.fw.deadlift", "Deadlift", ExerciseKind.EXTERNAL_WEIGHT),
        ex("ex.fw.overhead_press", "Overhead press", ExerciseKind.EXTERNAL_WEIGHT),
        ex("ex.fw.db_row", "Dumbbell row", ExerciseKind.EXTERNAL_WEIGHT),
        ex("ex.fw.db_curl", "Dumbbell curl", ExerciseKind.EXTERNAL_WEIGHT),
        ex("ex.fw.goblet_squat", "Goblet squat", ExerciseKind.EXTERNAL_WEIGHT),
        ex("ex.fw.kb_swing", "Kettlebell swing", ExerciseKind.EXTERNAL_WEIGHT),
        ex("ex.hold.plank", "Plank", ExerciseKind.TIMED_HOLD),
        ex("ex.hold.side_plank", "Side plank", ExerciseKind.TIMED_HOLD),
        ex("ex.hold.wall_sit", "Wall sit", ExerciseKind.TIMED_HOLD),
        ex("ex.cardio.run", "Running", ExerciseKind.CARDIO),
        ex("ex.cardio.walk", "Walking", ExerciseKind.CARDIO),
        ex("ex.cardio.cycle", "Cycling", ExerciseKind.CARDIO),
        ex("ex.cardio.row", "Rowing machine", ExerciseKind.CARDIO),
        ex("ex.cardio.elliptical", "Elliptical", ExerciseKind.CARDIO),
        ex("ex.cardio.jump_rope", "Jump rope", ExerciseKind.CARDIO),
    )

    val exercises: List<Exercise> get() = pr3000Exercises + generalExercises

    /** Stock PR3000 rods per the manual (p. 8): per side one 5, two 10, one 30 and one 50 lb rod. */
    val stockRods: List<Rod> = Side.entries.flatMap { side ->
        val s = side.short
        listOf(
            Rod(RodId("rod.$s.5"), side, 5, 0),
            Rod(RodId("rod.$s.10a"), side, 10, 1),
            Rod(RodId("rod.$s.10b"), side, 10, 2),
            Rod(RodId("rod.$s.30"), side, 30, 3),
            Rod(RodId("rod.$s.50"), side, 50, 4),
        )
    }

    val presets = listOf(RodPreset(Ids.PRESET_50_30, "50 + 30 lb per side", listOf(50, 30), listOf(50, 30)))

    /**
     * Default routine: no floor exercises, easy on the back, more chest and abs. 15 sets, three
     * times a week. Reps are the top of each range (crunch 10–15, the rest 10–12).
     */
    val pr3000Routine = Routine(
        Ids.PR3000_ROUTINE,
        PR3000_ROUTINE_NAME,
        listOf(
            RoutineEntry(Ids.ABDOMINAL_CRUNCH, targetSets = 2, targetReps = 15, restSec = PR3000_ROUTINE_REST_SEC),
            RoutineEntry(Ids.CHEST_PRESS, targetSets = 3, targetReps = 12, restSec = PR3000_ROUTINE_REST_SEC),
            RoutineEntry(Ids.LAT_PULLDOWN, targetSets = 3, targetReps = 12, restSec = PR3000_ROUTINE_REST_SEC),
            RoutineEntry(Ids.HIGH_REAR_DELT_ROW, targetSets = 2, targetReps = 12, restSec = PR3000_ROUTINE_REST_SEC),
            RoutineEntry(Ids.INCLINE_PRESS, targetSets = 2, targetReps = 12, restSec = PR3000_ROUTINE_REST_SEC),
            RoutineEntry(Ids.LEG_EXTENSION, targetSets = 3, targetReps = 12, restSec = PR3000_ROUTINE_REST_SEC),
        ),
        builtIn = true,
    )
    val pr3000EightyRoutine = Routine(
        Ids.PR3000_80_ROUTINE,
        "Bowflex PR3000 · 80 lb per side",
        listOf(
            RoutineEntry(Ids.CHEST_PRESS, targetSets = 3, targetReps = 12, restSec = PR3000_REST_SEC),
            RoutineEntry(Ids.FLOOR_SEATED_ROW, targetSets = 2, restSec = PR3000_REST_SEC),
            RoutineEntry(Ids.LAT_PULLDOWN, targetSets = 2, restSec = PR3000_REST_SEC),
            RoutineEntry(Ids.LEG_EXTENSION, targetSets = 2, restSec = PR3000_REST_SEC),
            RoutineEntry(Ids.WALL_PUSH_UP, targetSets = 2, restSec = PR3000_REST_SEC),
        ),
        builtIn = true,
    )
}
