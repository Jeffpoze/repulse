package app.repulse.shared

import app.repulse.core.activity.BurnRateWindow
import app.repulse.core.activity.CalorieEstimate
import app.repulse.core.activity.OutdoorActivity
import app.repulse.core.activity.estimatedCalories
import app.repulse.core.activity.preferMeasured
import app.repulse.core.model.ExerciseKind
import app.repulse.core.model.Seed
import app.repulse.core.model.Side
import app.repulse.core.model.WeightUnit
import app.repulse.core.model.formatDuration
import app.repulse.core.model.formatNumber
import app.repulse.core.model.progress
import app.repulse.core.workout.ActiveTime
import app.repulse.core.workout.RestPolicy

/** One stat tile: "12" "sets" "Set · 10 reps". [unit] is "" when there is none. */
data class Tile(val value: String, val unit: String, val label: String)

data class DashboardInfo(
    val tiles: List<Tile>,
    /** Active calories a minute, -1 before there's a rate. */
    val rate: Double,
    val measured: Boolean,
    val activeKcal: Int,
    /** The Bowflex exercise on now ("" otherwise), with its station for the machine drawing. */
    val bowflexExerciseId: String,
    val bowflexStation: String,
    val bowflexName: String,
    val bowflexSetLine: String,
    val bowflexRods: String,
    val floorSeated: Boolean,
    /** "Body weight 198.42 lb · set by hand / Apple Health", or "" when unknown. */
    val bodyWeightText: String,
)

/** The live workout dashboard, worked out the same way as on Android. */
class DashboardApi internal constructor(private val app: RepulseApp) {
    private var burn = BurnRateWindow()
    private var burnFor: String? = null
    private var peakActiveKcal: Int = 0
    private var peakFor: String? = null

    fun current(heartRate: Int, meters: Double, watchTotalKcal: Double = -1.0, steps: Int = -1): DashboardInfo? {
        val s = app.active() ?: return null
        if (burnFor != s.id.value) {
            burn = BurnRateWindow()
            burnFor = s.id.value
        }
        if (peakFor != s.id.value) {
            peakActiveKcal = 0
            peakFor = s.id.value
        }
        val elapsedSec = ActiveTime.elapsedMs(s.clock, app.clock) / 1000
        val kg = app.effectiveWeightKg()
        val est: CalorieEstimate? = estimatedCalories(s, kg, elapsedSec, meters)
        val rawKcal: CalorieEstimate? = preferMeasured(
            watchTotalKcal.takeIf { it > 0.0 } ?: app.sessions.measuredCalories[s.id.value],
            kg,
            elapsedSec,
            est,
        )
        // Latch peak measured active calories so brief sensor drop doesn't make calories tick backward.
        val kcal = rawKcal?.let {
            if (it.measured) {
                peakActiveKcal = maxOf(peakActiveKcal, it.active)
                it.copy(active = peakActiveKcal)
            } else it
        }
        val rate = kcal?.let { burn.add(elapsedSec, it.active) }
        val outdoor = OutdoorActivity.of(s)
        val byId = app.catalogMap()
        val e = s.currentExerciseId?.let { byId[it] }
        val bowflex = e?.takeIf { it.kind == ExerciseKind.ROD_MACHINE }
        val p = s.progress(s.currentIndex)
        val se = s.exercises.getOrNull(s.currentIndex)
        val lastRods = e?.let { ex -> s.setsFor(ex.id).lastOrNull { it.measurement.rods?.isEmpty == false }?.measurement?.rods }
        val unit = app.weightUnitEnum()

        val tiles = buildList {
            add(Tile(formatDuration(elapsedSec), "", "Time"))
            if (outdoor != null) {
                if (meters < 1000.0 && meters > 0.0) {
                    add(Tile(meters.toInt().toString(), "m", "Distance"))
                } else {
                    add(Tile(formatNumber(meters / 1000.0), "km", "Distance"))
                }
                if (outdoor == OutdoorActivity.CYCLE) {
                    val speed = if (elapsedSec > 0 && meters > 0) formatNumber(meters * 3.6 / elapsedSec) else "—"
                    add(Tile(speed, "km/h", "Speed"))
                } else {
                    val pace = if (meters > 0 && elapsedSec > 0) formatDuration((elapsedSec * 1000 / meters).toLong()) else "—"
                    add(Tile(pace, "/km", "Pace"))
                }
                if (outdoor == OutdoorActivity.WALK && steps >= 0) {
                    add(Tile(thousands(steps), "", "Steps"))
                }
            } else {
                add(Tile(p?.let { if (it.target != null) "${minOf(it.next, it.target!!)}/${it.target}" else "${it.done}" } ?: "—", "sets", se?.targetReps?.let { "Set · $it reps" } ?: "Sets"))
                if (bowflex != null) add(Tile(lastRods?.let { "${it.nominalLb(Side.LEFT)}/${it.nominalLb(Side.RIGHT)}" } ?: "—", "lb", "Rods L/R"))
                val reps = s.liveSets.sumOf { it.measurement.reps ?: 0 }
                val rodVolume = s.liveSets.sumOf { set ->
                    val r = set.measurement.rods ?: return@sumOf 0
                    (set.measurement.reps ?: 0) * (r.nominalLb(Side.LEFT) + r.nominalLb(Side.RIGHT))
                }
                if (rodVolume > 0) add(Tile(thousands(rodVolume), "lb", "Volume · $reps reps")) else add(Tile(reps.toString(), "", "Total reps"))
            }
            add(Tile(kcal?.active?.toString() ?: "—", "cal", "Active calories" + if (kcal?.measured == true) " · watch" else if (kcal != null) " · est." else ""))
            add(Tile(if (heartRate > 0) heartRate.toString() else "—", "bpm", if (heartRate > 0) "Heart rate" else "Heart rate · watch"))
            val remaining = s.rest?.let { RestPolicy.remainingMs(it, app.clock) }?.takeIf { it > 0 }
            if (outdoor == null) add(Tile(remaining?.let { formatDuration((it + 999) / 1000) } ?: "—", "", if (remaining != null) "Rest left" else "Rest"))
        }
        val setLine = when {
            p == null -> ""
            p.target == null -> "${p.done} sets"
            p.complete -> "All ${p.target} sets done"
            else -> "Set ${p.next} of ${p.target}"
        }
        val weightSource = when {
            app.bodyWeightKg() > 0 -> "set by hand"
            app.journalWeightKg() > 0 -> "NutriJournal"
            else -> "Apple Health"
        }
        return DashboardInfo(
            tiles = tiles,
            rate = rate ?: -1.0,
            measured = kcal?.measured == true,
            activeKcal = kcal?.active ?: 0,
            bowflexExerciseId = bowflex?.id?.value ?: "",
            bowflexStation = bowflex?.station?.name ?: "",
            bowflexName = bowflex?.name ?: "",
            bowflexSetLine = listOf(setLine, se?.targetReps?.let { "$it reps" }).filter { !it.isNullOrEmpty() }.joinToString(" · "),
            bowflexRods = lastRods?.let { "Left ${it.nominalLb(Side.LEFT)} lb · Right ${it.nominalLb(Side.RIGHT)} lb" } ?: "",
            floorSeated = bowflex?.id == Seed.Ids.FLOOR_SEATED_ROW,
            bodyWeightText = kg?.let { "Body weight ${formatNumber(it / unit.toKg)} ${unit.symbol} · $weightSource" } ?: "",
        )
    }

    private fun thousands(n: Int): String = n.toString().reversed().chunked(3).joinToString(",").reversed()
}
