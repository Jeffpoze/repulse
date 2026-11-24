package app.repulse.core.workout

import app.repulse.core.model.ExerciseKind
import app.repulse.core.model.Measurement
import app.repulse.core.model.Rod
import app.repulse.core.model.RodInventory
import app.repulse.core.model.RodSelection
import app.repulse.core.model.Side
import app.repulse.core.model.Weight
import kotlin.math.roundToInt

/** How a set felt, asked right after it's logged. */
enum class SetFeel(val label: String) { EASY("Easy"), NORMAL("Normal"), HARD("Hard") }

/**
 * What to do on the next set. Fields are null when they stay as they were. [message] says it in
 * plain words, e.g. "Next set: 12 reps" or "Next set: heavier rods, L 60 · R 60 lb".
 */
data class SetSuggestion(
    val reps: Int? = null,
    val weight: Weight? = null,
    val rods: RodSelection? = null,
    val durationSec: Int? = null,
    val message: String,
) {
    val changes: Boolean get() = reps != null || weight != null || rods != null || durationSec != null
}

/**
 * Simple progression: easy sets go up a step, hard sets come down one, normal ones stay. A step is
 * about 15% of the reps (at least 1), 5 lb on a free weight, 10 s on a hold, or the next rod
 * combination you own on each side of the PR3000 (reps change only at the ends of your rods).
 */
object SetCoach {
    fun suggest(
        kind: ExerciseKind,
        feel: SetFeel,
        done: Measurement,
        inventory: RodInventory? = null,
        selection: RodSelection? = null,
    ): SetSuggestion {
        val reps = done.reps
        if (feel == SetFeel.NORMAL) return SetSuggestion(message = "Keep it the same for the next set.")
        val up = feel == SetFeel.EASY
        return when (kind) {
            ExerciseKind.BODYWEIGHT -> repsStep(reps, up)
            ExerciseKind.EXTERNAL_WEIGHT -> {
                val w = done.weight
                if (w == null || w.value <= 0) repsStep(reps, up) else {
                    val next = (w.value + if (up) 5.0 else -5.0).coerceAtLeast(0.0)
                    if (next <= 0.0) repsStep(reps, up)
                    else SetSuggestion(weight = Weight(next, w.unit), message = "Next set: ${fmt(next)} ${w.unit.symbol} × ${reps ?: "same"} reps")
                }
            }
            ExerciseKind.ROD_MACHINE -> {
                val rods = if (inventory != null && selection != null) nextRods(inventory, selection, up) else null
                if (rods == null) repsStep(reps, up, atRodLimit = true)
                else {
                    val l = rods.second[Side.LEFT] ?: 0
                    val r = rods.second[Side.RIGHT] ?: 0
                    SetSuggestion(rods = rods.first, message = "Next set: ${if (up) "heavier" else "lighter"} rods, L $l · R $r lb")
                }
            }
            ExerciseKind.TIMED_HOLD -> {
                val d = done.durationSec ?: return SetSuggestion(message = "Keep it the same for the next set.")
                val next = (d + if (up) 10 else -10).coerceAtLeast(5)
                SetSuggestion(durationSec = next, message = "Next set: hold ${next / 60}:${(next % 60).let { if (it < 10) "0$it" else "$it" }}")
            }
            ExerciseKind.CARDIO -> SetSuggestion(message = if (up) "Push the pace a little next time." else "Ease off the pace next time.")
        }
    }

    private fun repsStep(reps: Int?, up: Boolean, atRodLimit: Boolean = false): SetSuggestion {
        if (reps == null || reps <= 0) return SetSuggestion(message = "Keep it the same for the next set.")
        val step = (reps * 0.15).roundToInt().coerceAtLeast(1)
        val next = (reps + if (up) step else -step).coerceAtLeast(1)
        val why = if (atRodLimit) (if (up) " (you're on your heaviest rods)" else " (you're on your lightest rods)") else ""
        return SetSuggestion(reps = next, message = "Next set: $next reps$why")
    }

    /**
     * The next heavier (or lighter) rod combination on each side that has rods selected, from the
     * rods you own: the smallest total above the current one, or the largest below it. Null when
     * no side can move.
     */
    fun nextRods(inventory: RodInventory, selection: RodSelection, up: Boolean): Pair<RodSelection, Map<Side, Int>>? {
        val ids = selection.rodIds.toMutableSet()
        val totals = mutableMapOf<Side, Int>()
        var moved = false
        for (side in Side.entries) {
            val rods = inventory.active(side)
            val current = rods.filter { it.id in selection }
            val now = current.sumOf { it.nominalLb }
            totals[side] = now
            if (current.isEmpty()) continue
            val best = subsets(rods)
                .filter { it.isNotEmpty() }
                .filter { if (up) it.sumOf { r -> r.nominalLb } > now else it.sumOf { r -> r.nominalLb } < now }
                .minByOrNull { score(it, current, down = !up) }
                ?: continue
            ids.removeAll(current.map { it.id }.toSet())
            ids.addAll(best.map { it.id })
            totals[side] = best.sumOf { it.nominalLb }
            moved = true
        }
        return if (moved) RodSelection(ids) to totals else null
    }

    /** Closest total first; among equal totals, the one that swaps the fewest rods. */
    private fun score(option: List<Rod>, current: List<Rod>, down: Boolean = false): Double {
        val total = option.sumOf { it.nominalLb }
        val now = current.sumOf { it.nominalLb }
        val swaps = (option.toSet() - current.toSet()).size + (current.toSet() - option.toSet()).size
        val gap = if (down) now - total else total - now
        return gap + swaps / 100.0
    }

    private fun subsets(rods: List<Rod>): List<List<Rod>> {
        val list = rods.take(10) // 2^10 combinations at most; a PR3000 has far fewer rods per side.
        return (0 until (1 shl list.size)).map { mask -> list.filterIndexed { i, _ -> mask and (1 shl i) != 0 } }
    }

    private fun fmt(v: Double) = if (v % 1.0 == 0.0) v.toInt().toString() else (kotlin.math.floor(v * 10 + 0.5) / 10).toString()
}
