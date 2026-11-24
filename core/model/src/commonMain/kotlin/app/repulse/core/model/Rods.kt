package app.repulse.core.model

/**
 * Sides are REPULSE's own convention (the manual does not define one): as you sit on the seat,
 * facing away from the rod box.
 */
enum class Side(val label: String, val short: String) {
    LEFT("Left", "L"),
    RIGHT("Right", "R"),
    ;

    val other: Side get() = if (this == LEFT) RIGHT else LEFT
}

/** One physical Power Rod the user owns. IDs stay stable even when two rods share a rating. */
data class Rod(
    val id: RodId,
    val side: Side,
    val nominalLb: Int,
    val position: Int,
    val retired: Boolean = false,
) {
    init {
        require(nominalLb in 1..1000) { "Rod rating must be between 1 and 1000 lb" }
    }
}

data class RodInventory(val rods: List<Rod>) {
    fun active(side: Side): List<Rod> =
        rods.filter { it.side == side && !it.retired }.sortedWith(compareBy({ it.position }, { it.id.value }))

    fun byId(id: RodId): Rod? = rods.firstOrNull { it.id == id }

    /** "10 lb" or, when the side has duplicates of that rating, "10 lb #2". */
    fun label(rod: Rod): String {
        val same = rods.filter { it.side == rod.side && it.nominalLb == rod.nominalLb }
            .sortedWith(compareBy({ it.position }, { it.id.value }))
        return if (same.size > 1) "${rod.nominalLb} lb #${same.indexOf(rod) + 1}" else "${rod.nominalLb} lb"
    }
}

/** Immutable snapshot of one rod as recorded on a set. */
data class RodPick(val rodId: RodId, val side: Side, val label: String, val nominalLb: Int)

/**
 * The rods recorded for a set. Sums are nominal rod ratings, which differ from the actual
 * resistance felt; they are never mixed with free-weight volume.
 */
data class RodLoad(val picks: List<RodPick>) {
    fun side(side: Side): List<RodPick> = picks.filter { it.side == side }
    fun nominalLb(side: Side): Int = side(side).sumOf { it.nominalLb }
    val isEmpty: Boolean get() = picks.isEmpty()
    val isUnilateral: Boolean get() = side(Side.LEFT).isEmpty() != side(Side.RIGHT).isEmpty()

    fun sideSummary(side: Side): String {
        val list = side(side).sortedByDescending { it.nominalLb }
        if (list.isEmpty()) return "${side.short} none"
        val total = list.sumOf { it.nominalLb }
        return if (list.size == 1) "${side.short} $total" else "${side.short} $total (${list.joinToString("+") { it.nominalLb.toString() }})"
    }

    fun summary(): String = "${sideSummary(Side.LEFT)} · ${sideSummary(Side.RIGHT)} lb nominal"
}

data class RodPreset(val id: PresetId, val name: String, val leftLb: List<Int>, val rightLb: List<Int>) {
    fun describe(): String {
        val l = leftLb.sum()
        val r = rightLb.sum()
        return if (l == r && leftLb.sorted() == rightLb.sorted()) "$l lb nominal per side" else "L $l / R $r lb nominal"
    }
}

/** The editable set of rods currently selected in the UI. */
data class RodSelection(val rodIds: Set<RodId> = emptySet()) {
    fun toggle(id: RodId): RodSelection = RodSelection(if (id in rodIds) rodIds - id else rodIds + id)
    operator fun contains(id: RodId): Boolean = id in rodIds
}

data class MirrorPreview(
    val from: Side,
    val result: RodSelection,
    /** Ratings on the source side with no free matching rod on the destination side. */
    val missingLb: List<Int>,
) {
    val complete: Boolean get() = missingLb.isEmpty()
}

sealed interface PresetResult {
    data class Applied(val selection: RodSelection) : PresetResult
    data class Unavailable(val missingLeftLb: List<Int>, val missingRightLb: List<Int>) : PresetResult
}

object RodMath {
    fun selected(selection: RodSelection, inventory: RodInventory, side: Side): List<Rod> =
        inventory.active(side).filter { it.id in selection }

    fun nominalLb(selection: RodSelection, inventory: RodInventory, side: Side): Int =
        selected(selection, inventory, side).sumOf { it.nominalLb }

    /** Selected IDs that are unknown or retired in the current inventory. */
    fun invalid(selection: RodSelection, inventory: RodInventory): Set<RodId> =
        selection.rodIds.filterTo(mutableSetOf()) { id -> inventory.byId(id)?.retired != false }

    fun clear(selection: RodSelection, inventory: RodInventory, side: Side? = null): RodSelection =
        if (side == null) RodSelection() else RodSelection(selection.rodIds.filterTo(mutableSetOf()) { inventory.byId(it)?.side != side })

    fun snapshot(selection: RodSelection, inventory: RodInventory): RodLoad {
        val picks = Side.entries.flatMap { side ->
            selected(selection, inventory, side).map { RodPick(it.id, it.side, inventory.label(it), it.nominalLb) }
        }
        return RodLoad(picks)
    }

    /** Copies [from]'s rods to the other side by rating, replacing the other side. */
    fun mirrorPreview(selection: RodSelection, inventory: RodInventory, from: Side): MirrorPreview {
        val source = selected(selection, inventory, from)
        val available = inventory.active(from.other).toMutableList()
        val chosen = mutableSetOf<RodId>()
        val missing = mutableListOf<Int>()
        for (rod in source) {
            val match = available.firstOrNull { it.nominalLb == rod.nominalLb }
            if (match == null) missing += rod.nominalLb else {
                available.remove(match)
                chosen += match.id
            }
        }
        val kept = source.map { it.id }.toSet()
        return MirrorPreview(from, RodSelection(kept + chosen), missing)
    }

    fun applyPreset(preset: RodPreset, inventory: RodInventory): PresetResult {
        val ids = mutableSetOf<RodId>()
        val missing = mutableMapOf<Side, List<Int>>()
        for ((side, wanted) in listOf(Side.LEFT to preset.leftLb, Side.RIGHT to preset.rightLb)) {
            val pool = inventory.active(side).toMutableList()
            val miss = mutableListOf<Int>()
            for (lb in wanted) {
                val rod = pool.firstOrNull { it.nominalLb == lb }
                if (rod == null) miss += lb else {
                    pool.remove(rod)
                    ids += rod.id
                }
            }
            missing[side] = miss
        }
        val ml = missing[Side.LEFT].orEmpty()
        val mr = missing[Side.RIGHT].orEmpty()
        return if (ml.isEmpty() && mr.isEmpty()) PresetResult.Applied(RodSelection(ids)) else PresetResult.Unavailable(ml, mr)
    }

    /** Re-select a previously recorded load if every rod is still in the active inventory. */
    fun fromLoad(load: RodLoad, inventory: RodInventory): RodSelection? {
        val ok = load.picks.all { p -> inventory.byId(p.rodId)?.let { !it.retired && it.side == p.side } == true }
        return if (ok) RodSelection(load.picks.map { it.rodId }.toSet()) else null
    }
}
