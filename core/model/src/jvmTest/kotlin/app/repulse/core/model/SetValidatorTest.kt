package app.repulse.core.model

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class SetValidatorTest {
    private val rods = RodLoad(listOf(RodPick(RodId("rod.L.50"), Side.LEFT, "50 lb", 50)))

    @Test fun rodSetNeedsRepsAndRods() {
        assertTrue(SetValidator.validate(ExerciseKind.ROD_MACHINE, Measurement(reps = 10, rods = rods)).isEmpty())
        assertEquals(listOf("Select at least one rod"), SetValidator.validate(ExerciseKind.ROD_MACHINE, Measurement(reps = 10)))
        assertEquals(listOf("Enter reps"), SetValidator.validate(ExerciseKind.ROD_MACHINE, Measurement(rods = rods)))
    }

    @Test fun bodyweightRejectsRodsAndWeight() {
        assertTrue(SetValidator.validate(ExerciseKind.BODYWEIGHT, Measurement(reps = 12)).isEmpty())
        assertTrue(SetValidator.validate(ExerciseKind.BODYWEIGHT, Measurement(reps = 12, rods = rods)).isNotEmpty())
        assertTrue(SetValidator.validate(ExerciseKind.BODYWEIGHT, Measurement(reps = 12, weight = Weight(10.0, WeightUnit.LB))).isNotEmpty())
        assertTrue(SetValidator.validate(ExerciseKind.BODYWEIGHT, Measurement(reps = 0)).isNotEmpty())
    }

    @Test fun freeWeightNeedsPositiveWeight() {
        assertTrue(SetValidator.validate(ExerciseKind.EXTERNAL_WEIGHT, Measurement(reps = 5, weight = Weight(135.0, WeightUnit.LB))).isEmpty())
        assertTrue(SetValidator.validate(ExerciseKind.EXTERNAL_WEIGHT, Measurement(reps = 5, weight = Weight(0.0, WeightUnit.KG))).isNotEmpty())
        assertTrue(SetValidator.validate(ExerciseKind.EXTERNAL_WEIGHT, Measurement(reps = 5, weight = Weight(2500.0, WeightUnit.LB))).isNotEmpty())
    }

    @Test fun holdsAndCardioUseDuration() {
        assertTrue(SetValidator.validate(ExerciseKind.TIMED_HOLD, Measurement(durationSec = 60)).isEmpty())
        assertTrue(SetValidator.validate(ExerciseKind.TIMED_HOLD, Measurement(reps = 1, durationSec = 60)).isNotEmpty())
        assertTrue(SetValidator.validate(ExerciseKind.CARDIO, Measurement(durationSec = 1800, distance = Distance(5.0, DistanceUnit.KILOMETERS))).isEmpty())
        assertTrue(SetValidator.validate(ExerciseKind.CARDIO, Measurement(distance = Distance(5.0, DistanceUnit.KILOMETERS))).isNotEmpty())
    }

    @Test fun unitConversions() {
        assertEquals(100.0, Weight(45.359237, WeightUnit.KG).to(WeightUnit.LB), 1e-9)
        assertEquals(1609.344, Distance(1.0, DistanceUnit.MILES).inMeters(), 1e-9)
        assertEquals("1:02:03", formatDuration(3723))
        assertEquals("2.5", formatNumber(2.5))
    }

    @Test fun seedRoutineOrder() {
        assertEquals(
            listOf(
                "Seated abdominal crunch", "Chest press", "Lat pulldown",
                "Crossover high rear delt row", "Incline chest press", "Leg extension",
            ),
            Seed.pr3000Routine.entries.map { e -> Seed.exercises.first { it.id == e.exerciseId }.name },
        )
        assertEquals(listOf(2, 3, 3, 2, 2, 3), Seed.pr3000Routine.entries.map { it.targetSets })
        assertEquals(15, Seed.pr3000Routine.entries.sumOf { it.targetSets ?: 0 })
        assertTrue(Seed.pr3000Routine.entries.all { it.restSec == Seed.PR3000_ROUTINE_REST_SEC })
    }
}
