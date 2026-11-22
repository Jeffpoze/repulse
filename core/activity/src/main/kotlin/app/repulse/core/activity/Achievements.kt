package app.repulse.core.activity

import app.repulse.core.model.SessionId
import java.time.DayOfWeek
import java.time.Instant
import java.time.LocalDate
import java.time.ZoneId
import java.time.temporal.TemporalAdjusters

enum class BadgeIcon { STAR, FLAME, BOLT, CALENDAR, TROPHY, HEART, MACHINE, WALK, CHECK }
enum class BadgeColor { GOLD, ORANGE, PINK, GREEN, BLUE, PURPLE, MINT }

/** One badge in the catalog. Repeatable badges can be earned again (a perfect week, a new best). */
data class Badge(
    val id: String,
    val title: String,
    val description: String,
    val icon: BadgeIcon,
    val color: BadgeColor,
    val repeatable: Boolean = false,
)

/** A badge you've earned: by which workouts, first and latest dates, and how many times. */
data class Earned(val workouts: List<SessionId>, val first: Instant, val latest: Instant) {
    val times: Int get() = workouts.size
}

/** A badge with your status: earned (and by what), or locked with how close you are. */
data class Achievement(val badge: Badge, val earned: Earned?, val progress: String?) {
    val unlocked: Boolean get() = earned != null
}

/**
 * The badge catalog and the rules that award it, worked out from finished workouts in date order
 * so each badge knows which workout earned it. Weekly goals match the Summary rings.
 */
object Achievements {
    val catalog: List<Badge> = buildList {
        add(Badge("first_workout", "First Workout", "Finish your first workout.", BadgeIcon.STAR, BadgeColor.GOLD))
        add(Badge("first_bowflex", "Bowflex Debut", "Finish a workout on the PR3000.", BadgeIcon.MACHINE, BadgeColor.ORANGE))
        add(Badge("first_walk", "First Steps", "Finish an outdoor walk.", BadgeIcon.WALK, BadgeColor.GREEN))
        add(Badge("first_watch", "Measured", "Finish a workout with calories measured by the watch.", BadgeIcon.HEART, BadgeColor.PINK))
        for ((n, c) in listOf(10 to BadgeColor.BLUE, 25 to BadgeColor.PURPLE, 50 to BadgeColor.GOLD, 100 to BadgeColor.PINK)) {
            add(Badge("workouts_$n", "$n Workouts", "Finish $n workouts.", BadgeIcon.TROPHY, c))
        }
        for ((n, c) in listOf(2 to BadgeColor.ORANGE, 4 to BadgeColor.PINK, 8 to BadgeColor.PURPLE, 12 to BadgeColor.GOLD)) {
            add(Badge("streak_$n", "$n-Week Streak", "Work out at least once a week for $n weeks in a row.", BadgeIcon.FLAME, c))
        }
        add(Badge("perfect_week", "Perfect Week", "Finish your weekly workout goal in one week (Monday to Sunday).", BadgeIcon.CALENDAR, BadgeColor.MINT, repeatable = true))
        add(Badge("active_week", "150-Minute Week", "Be active for 150 minutes in one week.", BadgeIcon.BOLT, BadgeColor.GOLD, repeatable = true))
        add(Badge("new_best", "New Personal Best", "Beat your best on any exercise.", BadgeIcon.STAR, BadgeColor.PINK, repeatable = true))
        for ((lb, c) in listOf(100 to BadgeColor.GREEN, 150 to BadgeColor.BLUE, 200 to BadgeColor.PURPLE, 300 to BadgeColor.GOLD)) {
            add(Badge("rods_$lb", "$lb lb Rods", "Use $lb lb of Power Rods (both sides, nominal) in one set.", BadgeIcon.MACHINE, c))
        }
        for ((lb, c) in listOf(5_000 to BadgeColor.ORANGE, 10_000 to BadgeColor.PINK, 20_000 to BadgeColor.GOLD)) {
            add(Badge("volume_$lb", "%,d lb Session".format(lb), "Move %,d lb on the PR3000 in one workout (reps × nominal rods).".format(lb), BadgeIcon.BOLT, c))
        }
        for ((cal, c) in listOf(100 to BadgeColor.ORANGE, 250 to BadgeColor.PINK, 500 to BadgeColor.GOLD)) {
            add(Badge("burn_$cal", "$cal Calorie Burn", "Burn $cal active calories in one workout.", BadgeIcon.FLAME, c))
        }
        add(Badge("walk_1k", "1 km Walk", "Walk 1 km in one outdoor walk.", BadgeIcon.WALK, BadgeColor.GREEN))
        add(Badge("walk_5k", "5 km Walk", "Walk 5 km in one outdoor walk.", BadgeIcon.WALK, BadgeColor.BLUE))
        for ((km, c) in listOf(10 to BadgeColor.MINT, 50 to BadgeColor.BLUE, 100 to BadgeColor.GOLD)) {
            add(Badge("distance_$km", "$km km Total", "Cover $km km in walks, runs and rides altogether.", BadgeIcon.WALK, c))
        }
    }

    fun evaluate(workouts: List<JournalWorkout>, zone: ZoneId, weeklyWorkoutGoal: Int, weeklyMinuteGoal: Int): List<Achievement> {
        val sorted = workouts.sortedBy { it.startedAt }
        val earned = mutableMapOf<String, MutableList<JournalWorkout>>()
        fun award(id: String, w: JournalWorkout) { earned.getOrPut(id) { mutableListOf() } += w }
        fun once(id: String, w: JournalWorkout) { if (id !in earned) award(id, w) }
        fun week(w: JournalWorkout): LocalDate = w.startedAt.atZone(zone).toLocalDate().with(TemporalAdjusters.previousOrSame(DayOfWeek.MONDAY))

        val weekCounts = mutableMapOf<LocalDate, Int>()
        val weekMinutes = mutableMapOf<LocalDate, Long>()
        val bests = mutableMapOf<String, Double>()
        var count = 0
        var meters = 0.0
        var heaviest = 0
        for (w in sorted) {
            count++
            once("first_workout", w)
            if (w.bowflex) once("first_bowflex", w)
            if (w.outdoor == OutdoorActivity.WALK) once("first_walk", w)
            if (w.kcal?.measured == true) once("first_watch", w)
            for (n in listOf(10, 25, 50, 100)) if (count == n) once("workouts_$n", w)

            // Streak: weeks in a row with a workout, ending with this workout's week.
            val wk = week(w)
            var streak = 0
            var cursor = wk
            while (cursor == wk || weekCounts.containsKey(cursor)) { streak++; cursor = cursor.minusWeeks(1) }
            for (n in listOf(2, 4, 8, 12)) if (streak >= n) once("streak_$n", w)

            val inWeek = (weekCounts[wk] ?: 0) + 1
            weekCounts[wk] = inWeek
            if (inWeek == weeklyWorkoutGoal) award("perfect_week", w)
            val before = weekMinutes[wk] ?: 0L
            val after = before + w.activeSeconds / 60
            weekMinutes[wk] = after
            if (before < weeklyMinuteGoal && after >= weeklyMinuteGoal) award("active_week", w)

            // A new best on any exercise you'd done before.
            var beat = false
            for ((exercise, value) in w.bests) {
                val old = bests[exercise]
                if (old != null && value > old) beat = true
                if (old == null || value > old) bests[exercise] = value
            }
            if (beat) award("new_best", w)

            heaviest = maxOf(heaviest, w.heaviestRodLb)
            for (lb in listOf(100, 150, 200, 300)) if (w.heaviestRodLb >= lb) once("rods_$lb", w)
            for (lb in listOf(5_000, 10_000, 20_000)) if (w.rodVolumeLb >= lb) once("volume_$lb", w)
            val active = w.kcal?.active ?: 0
            for (cal in listOf(100, 250, 500)) if (active >= cal) once("burn_$cal", w)
            if (w.outdoor == OutdoorActivity.WALK && w.meters >= 1_000) once("walk_1k", w)
            if (w.outdoor == OutdoorActivity.WALK && w.meters >= 5_000) once("walk_5k", w)
            if (w.outdoor != null) meters += w.meters
            for (km in listOf(10, 50, 100)) if (meters >= km * 1_000) once("distance_$km", w)
        }

        val thisWeek = weekCounts[LocalDate.now(zone).with(TemporalAdjusters.previousOrSame(DayOfWeek.MONDAY))] ?: 0
        return catalog.map { b ->
            val by = earned[b.id]
            val e = by?.let { list -> Earned(list.map { it.id }, list.first().startedAt, list.last().startedAt) }
            val progress = when {
                b.id.startsWith("workouts_") -> "$count of ${b.id.removePrefix("workouts_")} workouts"
                b.id == "perfect_week" -> "$thisWeek of $weeklyWorkoutGoal workouts this week"
                b.id.startsWith("rods_") -> "Heaviest so far: $heaviest lb"
                b.id.startsWith("distance_") -> "%.1f km so far".format(meters / 1000)
                else -> null
            }
            Achievement(b, e, if (e != null && !b.repeatable) null else progress)
        }
    }

    /** Badges [workout] earned, in catalog order. */
    fun earnedBy(achievements: List<Achievement>, workout: SessionId): List<Achievement> =
        achievements.filter { a -> a.earned?.workouts?.contains(workout) == true }
}
