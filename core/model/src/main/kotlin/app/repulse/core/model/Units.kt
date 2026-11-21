package app.repulse.core.model

enum class WeightUnit(val symbol: String, val toKg: Double) {
    LB("lb", 0.45359237),
    KG("kg", 1.0),
}

/** An external (free) weight such as a barbell or dumbbell. Never used for Power Rod ratings. */
data class Weight(val value: Double, val unit: WeightUnit) {
    init {
        require(value.isFinite() && value >= 0.0) { "Weight must be a finite, non-negative number" }
    }

    fun to(target: WeightUnit): Double = value * unit.toKg / target.toKg

    fun format(): String = "${formatNumber(value)} ${unit.symbol}"
}

enum class DistanceUnit(val symbol: String, val meters: Double) {
    METERS("m", 1.0),
    KILOMETERS("km", 1000.0),
    MILES("mi", 1609.344),
}

data class Distance(val value: Double, val unit: DistanceUnit) {
    init {
        require(value.isFinite() && value >= 0.0) { "Distance must be a finite, non-negative number" }
    }

    fun inMeters(): Double = value * unit.meters

    fun format(): String = "${formatNumber(value)} ${unit.symbol}"
}

fun formatNumber(value: Double): String {
    val rounded = Math.round(value * 100.0) / 100.0
    return if (rounded == Math.floor(rounded)) rounded.toLong().toString() else rounded.toString()
}

fun formatDuration(totalSeconds: Long): String {
    val s = totalSeconds.coerceAtLeast(0)
    val h = s / 3600
    val m = (s % 3600) / 60
    val sec = s % 60
    return if (h > 0) "%d:%02d:%02d".format(h, m, sec) else "%d:%02d".format(m, sec)
}
