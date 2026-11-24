package app.repulse.core.model

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class RodMathTest {
    private val inv = RodInventory(Seed.stockRods)
    private fun id(s: String) = RodId(s)

    @Test fun stockInventoryMatchesManual() {
        for (side in Side.entries) {
            assertEquals(listOf(5, 10, 10, 30, 50), inv.active(side).map { it.nominalLb })
            assertEquals(105, inv.active(side).sumOf { it.nominalLb })
        }
    }

    @Test fun duplicateTenPoundRodsHaveDistinctIdsAndLabels() {
        val tens = inv.active(Side.LEFT).filter { it.nominalLb == 10 }
        assertEquals(2, tens.map { it.id }.toSet().size)
        assertEquals(listOf("10 lb #1", "10 lb #2"), tens.map { inv.label(it) })
        assertEquals("50 lb", inv.label(inv.byId(id("rod.L.50"))!!))
        val sel = RodSelection(setOf(id("rod.L.10b")))
        val load = RodMath.snapshot(sel, inv)
        assertEquals(listOf(RodPick(id("rod.L.10b"), Side.LEFT, "10 lb #2", 10)), load.picks)
    }

    @Test fun bothTensCanBeSelectedTogether() {
        val sel = RodSelection().toggle(id("rod.R.10a")).toggle(id("rod.R.10b"))
        assertEquals(20, RodMath.nominalLb(sel, inv, Side.RIGHT))
        assertEquals(0, RodMath.nominalLb(sel, inv, Side.LEFT))
    }

    @Test fun presetFiftyPlusThirtyIsEightyPerSide() {
        val preset = Seed.presets.single()
        assertEquals("80 lb nominal per side", preset.describe())
        val applied = RodMath.applyPreset(preset, inv) as PresetResult.Applied
        assertEquals(80, RodMath.nominalLb(applied.selection, inv, Side.LEFT))
        assertEquals(80, RodMath.nominalLb(applied.selection, inv, Side.RIGHT))
    }

    @Test fun presetUnavailableWhenRodRetired() {
        val edited = RodInventory(inv.rods.map { if (it.id == id("rod.R.50")) it.copy(retired = true) else it })
        val result = RodMath.applyPreset(Seed.presets.single(), edited)
        assertEquals(PresetResult.Unavailable(emptyList(), listOf(50)), result)
    }

    @Test fun mirrorPreviewReportsMissingRods() {
        val upgraded = RodInventory(inv.rods + Rod(id("rod.L.custom5"), Side.LEFT, 5, 9))
        val sel = RodSelection(setOf(id("rod.L.5"), id("rod.L.custom5"), id("rod.L.50")))
        val preview = RodMath.mirrorPreview(sel, upgraded, Side.LEFT)
        assertFalse(preview.complete)
        assertEquals(listOf(5), preview.missingLb)
        assertEquals(55, RodMath.nominalLb(preview.result, upgraded, Side.RIGHT))
        assertEquals(60, RodMath.nominalLb(preview.result, upgraded, Side.LEFT))
    }

    @Test fun mirrorReplacesDestinationSide() {
        val sel = RodSelection(setOf(id("rod.L.30"), id("rod.R.5")))
        val preview = RodMath.mirrorPreview(sel, inv, Side.LEFT)
        assertTrue(preview.complete)
        assertEquals(setOf(id("rod.L.30"), id("rod.R.30")), preview.result.rodIds)
    }

    @Test fun unilateralLoads() {
        val load = RodMath.snapshot(RodSelection(setOf(id("rod.R.30"))), inv)
        assertTrue(load.isUnilateral)
        assertEquals("L none · R 30 lb nominal", load.summary())
        assertEquals(0, load.nominalLb(Side.LEFT))
    }

    @Test fun clearOneSide() {
        val sel = RodSelection(setOf(id("rod.L.30"), id("rod.R.30")))
        assertEquals(setOf(id("rod.L.30")), RodMath.clear(sel, inv, Side.RIGHT).rodIds)
        assertTrue(RodMath.clear(sel, inv).rodIds.isEmpty())
    }

    @Test fun lastUsedLoadRequiresActiveRods() {
        val load = RodMath.snapshot(RodSelection(setOf(id("rod.L.50"), id("rod.R.50"))), inv)
        val retired = RodInventory(inv.rods.map { if (it.id == id("rod.L.50")) it.copy(retired = true) else it })
        assertNull(RodMath.fromLoad(load, retired))
        assertEquals(setOf(id("rod.L.50"), id("rod.R.50")), RodMath.fromLoad(load, inv)!!.rodIds)
        assertEquals(setOf(id("rod.L.50")), RodMath.invalid(RodSelection(setOf(id("rod.L.50"))), retired))
    }

    @Test fun snapshotIsUnaffectedByLaterInventoryEdits() {
        val load = RodMath.snapshot(RodSelection(setOf(id("rod.L.10a"))), inv)
        val edited = RodInventory(inv.rods.filterNot { it.id == id("rod.L.10b") })
        assertEquals("10 lb", edited.label(edited.byId(id("rod.L.10a"))!!))
        assertEquals("10 lb #1", load.picks.single().label)
    }
}
