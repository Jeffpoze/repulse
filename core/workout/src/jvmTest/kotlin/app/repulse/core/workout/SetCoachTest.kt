package app.repulse.core.workout

import app.repulse.core.model.ExerciseKind
import app.repulse.core.model.Measurement
import app.repulse.core.model.Rod
import app.repulse.core.model.RodId
import app.repulse.core.model.RodInventory
import app.repulse.core.model.RodSelection
import app.repulse.core.model.Side
import app.repulse.core.model.Weight
import app.repulse.core.model.WeightUnit
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class SetCoachTest {
    // 5, 10, 30 and 50 lb rods on each side.
    private val inventory = RodInventory(
        Side.entries.flatMap { side ->
            listOf(5, 10, 30, 50).mapIndexed { i, lb -> Rod(RodId("${side.short}$lb"), side, lb, i) }
        },
    )
    private fun sel(vararg ids: String) = RodSelection(ids.map { RodId(it) }.toSet())

    @Test fun easyBodyweightAddsAboutFifteenPercent() {
        assertEquals(12, SetCoach.suggest(ExerciseKind.BODYWEIGHT, SetFeel.EASY, Measurement(reps = 10)).reps)
        assertEquals(4, SetCoach.suggest(ExerciseKind.BODYWEIGHT, SetFeel.EASY, Measurement(reps = 3)).reps)
    }

    @Test fun hardBodyweightTakesSomeAwayButNeverBelowOne() {
        assertEquals(8, SetCoach.suggest(ExerciseKind.BODYWEIGHT, SetFeel.HARD, Measurement(reps = 10)).reps)
        assertEquals(1, SetCoach.suggest(ExerciseKind.BODYWEIGHT, SetFeel.HARD, Measurement(reps = 1)).reps)
    }

    @Test fun normalKeepsEverything() {
        val s = SetCoach.suggest(ExerciseKind.BODYWEIGHT, SetFeel.NORMAL, Measurement(reps = 10))
        assertFalse(s.changes)
    }

    @Test fun freeWeightMovesFivePounds() {
        val s = SetCoach.suggest(ExerciseKind.EXTERNAL_WEIGHT, SetFeel.EASY, Measurement(reps = 8, weight = Weight(25.0, WeightUnit.LB)))
        assertEquals(30.0, s.weight!!.value, 0.0)
        assertNull(s.reps)
    }

    @Test fun easyRodsPickTheNextHeavierCombinationOnEachSide() {
        // 30 per side → next heavier you own is 35 (30 + 5).
        val s = SetCoach.suggest(ExerciseKind.ROD_MACHINE, SetFeel.EASY, Measurement(reps = 10), inventory, sel("L30", "R30"))
        assertEquals(sel("L30", "L5", "R30", "R5"), s.rods)
        assertTrue(s.message.contains("L 35 · R 35"))
    }

    @Test fun hardRodsPickTheNextLighterCombination() {
        // 50 per side → the closest below is 45 (30 + 10 + 5).
        val s = SetCoach.suggest(ExerciseKind.ROD_MACHINE, SetFeel.HARD, Measurement(reps = 10), inventory, sel("L50", "R50"))
        assertEquals(sel("L30", "L10", "L5", "R30", "R10", "R5"), s.rods)
    }

    @Test fun atTheHeaviestRodsEasyAddsRepsInstead() {
        val all = sel("L5", "L10", "L30", "L50", "R5", "R10", "R30", "R50")
        val s = SetCoach.suggest(ExerciseKind.ROD_MACHINE, SetFeel.EASY, Measurement(reps = 10), inventory, all)
        assertNull(s.rods)
        assertEquals(12, s.reps)
    }

    @Test fun oneSidedRodsOnlyMoveThatSide() {
        val s = SetCoach.suggest(ExerciseKind.ROD_MACHINE, SetFeel.EASY, Measurement(reps = 10), inventory, sel("L10"))
        assertEquals(sel("L10", "L5"), s.rods)
    }

    @Test fun holdsMoveTenSeconds() {
        assertEquals(40, SetCoach.suggest(ExerciseKind.TIMED_HOLD, SetFeel.EASY, Measurement(durationSec = 30)).durationSec)
        assertEquals(20, SetCoach.suggest(ExerciseKind.TIMED_HOLD, SetFeel.HARD, Measurement(durationSec = 30)).durationSec)
    }
}

class NewRecordTest {
    private val chest = app.repulse.core.model.Exercise(
        app.repulse.core.model.ExerciseId("ex.pr3000.chest_press"), "Chest press", ExerciseKind.ROD_MACHINE,
    )
    private fun rods(lb: Int) = Measurement(reps = 10, rods = app.repulse.core.model.RodLoad(listOf(app.repulse.core.model.RodPick(RodId("L$lb"), Side.LEFT, "$lb lb", lb))))
    private val at = java.time.Instant.EPOCH

    @Test fun beatsThePreviousBestAndEarlierSetsToday() {
        val previous = bestOf(chest, rods(160), at)
        assertEquals(180.0, newRecord(bestOf(chest, rods(180), at), previous, emptyList())!!.value, 0.0)
        assertNull(newRecord(bestOf(chest, rods(170), at), previous, listOf(bestOf(chest, rods(175), at)!!)))
        assertNull(newRecord(bestOf(chest, rods(160), at), previous, emptyList()))
    }

    @Test fun noRecordWithoutAnEarlierBest() {
        assertNull(newRecord(bestOf(chest, rods(100), at), null, emptyList()))
    }
}
