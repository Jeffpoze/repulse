package app.repulse.core.activity

import app.repulse.core.model.SessionId
import java.time.DayOfWeek
import java.time.Instant
import java.time.LocalDate
import java.time.ZoneId
import java.time.temporal.TemporalAdjusters

/** One finished workout as the journal sees it, with the calories NutriJournal counts. */
data class JournalWorkout(
    val id: SessionId,
    val title: String,
    val startedAt: Instant,
    val activeSeconds: Long,
    val kcal: CalorieEstimate?,
    val sets: Int,
    val reps: Int,
    /** Sum of reps × nominal rod pounds (both sides) over the workout's rod sets. */
    val rodVolumeLb: Int,
    /** Heaviest nominal rod load (both sides) in one set, with its exercise. */
    val heaviestRodLb: Int,
    val heaviestRodExercise: String?,
    val meters: Double,
    val outdoor: OutdoorActivity?,
    val bowflex: Boolean,
    /** Best value per exercise in this workout (exercise id → the personal-best measure). */
    val bests: Map<String, Double> = emptyMap(),
) {
    /** Average active calories a minute over the workout, or null for very short ones. */
    val burnRate: Double? get() = kcal?.let { averageRate(activeSeconds, it.active) }
}

data class WeekCalories(val weekStart: LocalDate, val activeKcal: Int, val activeMinutes: Long, val workouts: Int)

data class Award(val title: String, val detail: String, val at: Instant?, val kind: Kind) {
    enum class Kind { STREAK, RECORD, FIRST, STRENGTH }
}

data class Journal(
    val latest: JournalWorkout?,
    /** Oldest first, ending with the current week. */
    val weeks: List<WeekCalories>,
    val awards: List<Award>,
) {
    val thisWeek: WeekCalories? get() = weeks.lastOrNull()
    val lastWeek: WeekCalories? get() = weeks.getOrNull(weeks.size - 2)

    /** Average of the completed weeks shown (all but the current one), or null with none. */
    val weeklyAverage: Int? get() = weeks.dropLast(1).takeIf { it.isNotEmpty() }?.let { w -> w.sumOf { it.activeKcal } / w.size }

    companion object {
        /**
         * Builds the journal from finished workouts. Weeks start on Monday; [weekCount] includes
         * the current week. Calories are active calories, the figure NutriJournal counts as Burned.
         */
        fun compute(workouts: List<JournalWorkout>, now: Instant, zone: ZoneId, weekCount: Int = 4): Journal {
            val sorted = workouts.sortedBy { it.startedAt }
            fun weekOf(w: JournalWorkout): LocalDate = w.startedAt.atZone(zone).toLocalDate().with(TemporalAdjusters.previousOrSame(DayOfWeek.MONDAY))
            val thisMonday = now.atZone(zone).toLocalDate().with(TemporalAdjusters.previousOrSame(DayOfWeek.MONDAY))
            val byWeek = sorted.groupBy(::weekOf)
            val weeks = (weekCount - 1 downTo 0).map { back ->
                val start = thisMonday.minusWeeks(back.toLong())
                val list = byWeek[start].orEmpty()
                WeekCalories(start, list.sumOf { it.kcal?.active ?: 0 }, list.sumOf { it.activeSeconds } / 60, list.size)
            }
            return Journal(sorted.lastOrNull(), weeks, awards(sorted, byWeek, thisMonday, zone))
        }

        private fun awards(sorted: List<JournalWorkout>, byWeek: Map<LocalDate, List<JournalWorkout>>, thisMonday: LocalDate, zone: ZoneId): List<Award> {
            if (sorted.isEmpty()) return emptyList()
            val out = mutableListOf<Award>()
            fun date(w: JournalWorkout) = w.startedAt.atZone(zone).toLocalDate()

            // Streaks: weeks in a row with a workout, the current run and the best ever.
            val weeks = byWeek.keys
            var current = 0
            var w = if (thisMonday in weeks) thisMonday else thisMonday.minusWeeks(1)
            while (w in weeks) { current++; w = w.minusWeeks(1) }
            var best = 0
            var run = 0
            var prev: LocalDate? = null
            for (week in weeks.sorted()) {
                run = if (prev != null && week == prev.plusWeeks(1)) run + 1 else 1
                best = maxOf(best, run)
                prev = week
            }
            if (current > 0) out += Award("$current-week streak", "A workout every week, through this one", null, Award.Kind.STREAK)
            if (best > current && best > 1) out += Award("Best streak: $best weeks", "Your longest run of weeks with a workout", null, Award.Kind.STREAK)
            val days = sorted.map(::date).toSortedSet()
            var dayRun = 0
            var bestDays = 0
            var lastDay: LocalDate? = null
            for (d in days) {
                dayRun = if (lastDay != null && d == lastDay.plusDays(1)) dayRun + 1 else 1
                bestDays = maxOf(bestDays, dayRun)
                lastDay = d
            }
            if (bestDays >= 2) out += Award("$bestDays days in a row", "Most consecutive days trained", null, Award.Kind.STREAK)

            // Records.
            sorted.filter { it.kcal != null }.maxByOrNull { it.kcal!!.active }?.takeIf { it.kcal!!.active > 0 }?.let {
                out += Award("Most calories: ${it.kcal!!.active} cal", "${it.title}" + if (it.kcal.measured) " · measured by the watch" else " · estimated", it.startedAt, Award.Kind.RECORD)
            }
            sorted.maxByOrNull { it.activeSeconds }?.takeIf { it.activeSeconds >= 60 }?.let {
                out += Award("Longest workout: ${it.activeSeconds / 60} min", it.title, it.startedAt, Award.Kind.RECORD)
            }
            sorted.filter { it.outdoor != null }.maxByOrNull { it.meters }?.takeIf { it.meters >= 100 }?.let {
                out += Award("Farthest: %.2f km".format(it.meters / 1000), it.title, it.startedAt, Award.Kind.RECORD)
            }
            byWeek.maxByOrNull { (_, list) -> list.sumOf { it.kcal?.active ?: 0 } }?.let { (start, list) ->
                val kcal = list.sumOf { it.kcal?.active ?: 0 }
                if (kcal > 0) out += Award("Biggest week: $kcal cal", "Week of ${start.format(java.time.format.DateTimeFormatter.ofPattern("d MMM"))}", null, Award.Kind.RECORD)
            }

            // Strength: heaviest rods and biggest volume.
            sorted.filter { it.heaviestRodLb > 0 }.maxByOrNull { it.heaviestRodLb }?.let {
                out += Award("Heaviest rods: ${it.heaviestRodLb} lb", "${it.heaviestRodExercise ?: it.title} · nominal, both sides", it.startedAt, Award.Kind.STRENGTH)
            }
            sorted.filter { it.rodVolumeLb > 0 }.maxByOrNull { it.rodVolumeLb }?.let {
                out += Award("Biggest Bowflex volume: %,d lb".format(it.rodVolumeLb), it.title, it.startedAt, Award.Kind.STRENGTH)
            }

            // Firsts.
            out += Award("First workout", sorted.first().title, sorted.first().startedAt, Award.Kind.FIRST)
            sorted.firstOrNull { it.bowflex }?.let { out += Award("First Bowflex workout", it.title, it.startedAt, Award.Kind.FIRST) }
            sorted.firstOrNull { it.outdoor == OutdoorActivity.WALK }?.let { out += Award("First walk", it.title, it.startedAt, Award.Kind.FIRST) }
            sorted.firstOrNull { it.kcal?.measured == true }?.let { out += Award("First watch-measured workout", it.title, it.startedAt, Award.Kind.FIRST) }
            listOf(10, 25, 50, 100, 250).lastOrNull { sorted.size >= it }?.let { n ->
                out += Award("$n workouts", "Finished workouts so far: ${sorted.size}", sorted[n - 1].startedAt, Award.Kind.FIRST)
            }
            return out
        }
    }
}

/**
 * Awards in [after] that weren't in [before]: what the latest workout just earned (a longer streak,
 * a new record, a milestone). Compared by title, which carries the number ("3-week streak").
 */
fun newAwards(before: List<Award>, after: List<Award>): List<Award> {
    val old = before.map { it.title }.toSet()
    return after.filter { it.title !in old }
}
