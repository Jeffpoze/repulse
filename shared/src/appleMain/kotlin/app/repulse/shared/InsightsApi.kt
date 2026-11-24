package app.repulse.shared

import app.repulse.core.activity.CalorieEstimate
import app.repulse.core.activity.OutdoorActivity
import app.repulse.core.activity.averageRate
import app.repulse.core.activity.estimatedCalories
import app.repulse.core.activity.preferMeasured
import app.repulse.core.model.Exercise
import app.repulse.core.model.ExerciseId
import app.repulse.core.model.ExerciseKind
import app.repulse.core.model.MuscleGroup
import app.repulse.core.model.Muscles
import app.repulse.core.model.SessionStatus
import app.repulse.core.model.Side
import app.repulse.core.model.WorkoutSession
import app.repulse.core.model.epochMs
import app.repulse.core.model.formatNumber
import app.repulse.core.workout.bestOf
import app.repulse.core.workout.personalBests
import platform.Foundation.NSDate
import platform.Foundation.NSTimeZone
import platform.Foundation.dateWithTimeIntervalSince1970
import platform.Foundation.localTimeZone
import kotlin.math.abs
import kotlin.math.floor
import kotlin.math.roundToLong

const val WEEKLY_WORKOUT_GOAL = 4
const val WEEKLY_MINUTE_GOAL = 150

data class PersonalBestItem(
    val exerciseId: String,
    val exerciseName: String,
    val metric: String,
    val value: Double,
    val valueText: String,
    val unit: String,
    val reps: Int,
    val achievedAtEpochMs: Long,
)

data class TrainingDayItem(
    val dayIso: String,
    val epochDay: Int,
    val workouts: Int,
    val sets: Int,
    val activeMillis: Long,
)

data class ProgressSetItem(
    val atEpochMs: Long,
    val reps: Int,
    val nominalRodsLb: Int,
    val rodSummary: String,
)

data class ExerciseTrendItem(
    val exerciseId: String,
    val exerciseName: String,
    val usesRods: Boolean,
    val sets: List<ProgressSetItem>,
)

data class InsightsSnapshot(
    val weekStartIso: String,
    val todayIso: String,
    val todayDayOfWeek: Int, // 1=Mon .. 7=Sun
    val daysTrained: List<Int>, // 1=Mon .. 7=Sun
    val weekWorkouts: Int,
    val weekSets: Int,
    val weekActiveMinutes: Long,
    val weekStreak: Int,
    val totalWorkouts: Int,
    val muscleSets7d: List<SummaryMuscle>,
    val bests: List<PersonalBestItem>,
    val dailySets: List<Int>, // 7 entries Mon..Sun
    val trainingDays: List<TrainingDayItem>,
    val exerciseProgress: List<ExerciseTrendItem>,
)

data class BadgeItem(
    val id: String,
    val title: String,
    val description: String,
    /** STAR, FLAME, BOLT, CALENDAR, TROPHY, HEART, MACHINE, WALK, CHECK */
    val icon: String,
    /** GOLD, ORANGE, PINK, GREEN, BLUE, PURPLE, MINT */
    val color: String,
    val repeatable: Boolean,
    val unlocked: Boolean,
    val times: Int,
    val workoutIds: List<String>,
    val firstEpochMs: Long,
    val latestEpochMs: Long,
    val progress: String,
)

data class WeekCaloriesItem(
    val weekStartIso: String,
    val label: String,
    val activeKcal: Int,
    val activeMinutes: Long,
    val workouts: Int,
)

data class AwardItem(
    val title: String,
    val detail: String,
    val atEpochMs: Long,
    /** STREAK, RECORD, FIRST, STRENGTH */
    val kind: String,
)

data class JournalWorkoutItem(
    val id: String,
    val title: String,
    val startedAtEpochMs: Long,
    val activeSeconds: Long,
    val activeKcal: Int,
    val totalKcal: Int,
    val measured: Boolean,
    val burnRate: Double,
    val sets: Int,
    val reps: Int,
    val rodVolumeLb: Int,
    val heaviestRodLb: Int,
    val heaviestRodExercise: String,
    val meters: Double,
    val outdoorKind: String,
    val bowflex: Boolean,
    val avgHr: Int,
    val maxHr: Int,
)

data class JournalSnapshot(
    val latest: JournalWorkoutItem?,
    val weeks: List<WeekCaloriesItem>,
    /** -1 when none. */
    val weeklyAverage: Int,
    val awards: List<AwardItem>,
    val badges: List<BadgeItem>,
)

// Pure-Kotlin civil date helpers (Howard Hinnant algorithm) -----------------------------------

private val MONTH_SHORT = arrayOf("Jan", "Feb", "Mar", "Apr", "May", "Jun", "Jul", "Aug", "Sep", "Oct", "Nov", "Dec")

internal data class LocalDay(val year: Int, val month: Int, val day: Int, val epochDay: Int) : Comparable<LocalDay> {
    /** 1 = Monday .. 7 = Sunday */
    val dayOfWeek: Int get() = Math.floorMod(epochDay + 3, 7) + 1
    val mondayEpochDay: Int get() = epochDay - (dayOfWeek - 1)
    val iso: String get() = "${year.toString().padStart(4, '0')}-${month.toString().padStart(2, '0')}-${day.toString().padStart(2, '0')}"
    val shortLabel: String get() = "$day ${MONTH_SHORT[(month - 1).coerceIn(0, 11)]}"
    override fun compareTo(other: LocalDay): Int = epochDay.compareTo(other.epochDay)

    companion object {
        fun fromEpochDay(z: Int): LocalDay {
            val z2 = z + 719468
            val era = (if (z2 >= 0) z2 else z2 - 146096) / 146097
            val doe = z2 - era * 146097
            val yoe = (doe - doe / 1460 + doe / 36524 - doe / 146096) / 365
            val y = yoe + era * 400
            val doy = doe - (365 * yoe + yoe / 4 - yoe / 100)
            val mp = (5 * doy + 2) / 153
            val d = doy - (153 * mp + 2) / 5 + 1
            val m = mp + if (mp < 10) 3 else -9
            val year = y + if (m <= 2) 1 else 0
            return LocalDay(year, m, d, z)
        }

        fun fromEpochMs(epochMs: Long): LocalDay {
            val tzOffsetSec = NSTimeZone.localTimeZone
                .secondsFromGMTForDate(NSDate.dateWithTimeIntervalSince1970(epochMs / 1000.0))
                .toLong()
            val localSec = (epochMs / 1000L) + tzOffsetSec
            val epochDay = floorDivLong(localSec, 86_400L).toInt()
            return fromEpochDay(epochDay)
        }
    }
}

private object Math {
    fun floorMod(a: Int, b: Int): Int {
        val r = a % b
        return if (r < 0) r + b else r
    }
}

private fun floorDivLong(a: Long, b: Long): Long {
    val q = a / b
    val r = a % b
    return if (r != 0L && (a xor b) < 0L) q - 1L else q
}

private fun formatThousands(n: Int): String =
    n.toString().reversed().chunked(3).joinToString(",").reversed()

private fun formatOneDecimal(v: Double): String {
    val scaled = (v * 10.0).roundToLong()
    val sign = if (scaled < 0) "-" else ""
    val a = abs(scaled)
    return "$sign${a / 10}.${a % 10}"
}

private fun formatTwoDecimals(v: Double): String {
    val scaled = (v * 100.0).roundToLong()
    val sign = if (scaled < 0) "-" else ""
    val a = abs(scaled)
    val frac = (a % 100).toString().padStart(2, '0')
    return "$sign${a / 100}.$frac"
}

private data class InternalBadgeDef(
    val id: String,
    val title: String,
    val description: String,
    val icon: String,
    val color: String,
    val repeatable: Boolean = false,
)

private val BADGE_CATALOG: List<InternalBadgeDef> = buildList {
    add(InternalBadgeDef("first_workout", "First Workout", "Finish your first workout.", "STAR", "GOLD"))
    add(InternalBadgeDef("first_bowflex", "Bowflex Debut", "Finish a workout on the PR3000.", "MACHINE", "ORANGE"))
    add(InternalBadgeDef("first_walk", "First Steps", "Finish an outdoor walk.", "WALK", "GREEN"))
    add(InternalBadgeDef("first_watch", "Measured", "Finish a workout with calories measured by the watch.", "HEART", "PINK"))
    for ((n, c) in listOf(10 to "BLUE", 25 to "PURPLE", 50 to "GOLD", 100 to "PINK")) {
        add(InternalBadgeDef("workouts_$n", "$n Workouts", "Finish $n workouts.", "TROPHY", c))
    }
    for ((n, c) in listOf(2 to "ORANGE", 4 to "PINK", 8 to "PURPLE", 12 to "GOLD")) {
        add(InternalBadgeDef("streak_$n", "$n-Week Streak", "Work out at least once a week for $n weeks in a row.", "FLAME", c))
    }
    add(InternalBadgeDef("perfect_week", "Perfect Week", "Finish your weekly workout goal in one week (Monday to Sunday).", "CALENDAR", "MINT", repeatable = true))
    add(InternalBadgeDef("active_week", "150-Minute Week", "Be active for 150 minutes in one week.", "BOLT", "GOLD", repeatable = true))
    add(InternalBadgeDef("new_best", "New Personal Best", "Beat your best on any exercise.", "STAR", "PINK", repeatable = true))
    for ((lb, c) in listOf(100 to "GREEN", 150 to "BLUE", 200 to "PURPLE", 300 to "GOLD")) {
        add(InternalBadgeDef("rods_$lb", "$lb lb Rods", "Use $lb lb of Power Rods (both sides, nominal) in one set.", "MACHINE", c))
    }
    for ((lb, c) in listOf(5_000 to "ORANGE", 10_000 to "PINK", 20_000 to "GOLD")) {
        val f = formatThousands(lb)
        add(InternalBadgeDef("volume_$lb", "$f lb Session", "Move $f lb on the PR3000 in one workout (reps × nominal rods).", "BOLT", c))
    }
    for ((cal, c) in listOf(100 to "ORANGE", 250 to "PINK", 500 to "GOLD")) {
        add(InternalBadgeDef("burn_$cal", "$cal Calorie Burn", "Burn $cal active calories in one workout.", "FLAME", c))
    }
    add(InternalBadgeDef("walk_1k", "1 km Walk", "Walk 1 km in one outdoor walk.", "WALK", "GREEN"))
    add(InternalBadgeDef("walk_5k", "5 km Walk", "Walk 5 km in one outdoor walk.", "WALK", "BLUE"))
    for ((km, c) in listOf(10 to "MINT", 50 to "BLUE", 100 to "GOLD")) {
        add(InternalBadgeDef("distance_$km", "$km km Total", "Cover $km km in walks, runs and rides altogether.", "WALK", c))
    }
}

private data class InternalJournalWorkout(
    val id: String,
    val title: String,
    val startedAtMs: Long,
    val day: LocalDay,
    val activeSeconds: Long,
    val kcal: CalorieEstimate?,
    val sets: Int,
    val reps: Int,
    val rodVolumeLb: Int,
    val heaviestRodLb: Int,
    val heaviestRodExercise: String?,
    val meters: Double,
    val outdoor: OutdoorActivity?,
    val bowflex: Boolean,
    val bests: Map<String, Double>,
    val avgHr: Int,
    val maxHr: Int,
) {
    val burnRate: Double? get() = kcal?.let { averageRate(activeSeconds, it.active) }
}

/** Computes Insights, 28 Achievements, and 4-week Training Journal identically to Android. */
internal class InsightsEngine(private val app: RepulseApp) {

    fun computeInsights(): InsightsSnapshot {
        val nowMs = app.clock.now().epochMs()
        val today = LocalDay.fromEpochMs(nowMs)
        val weekStartDay = LocalDay.fromEpochDay(today.mondayEpochDay)
        val byId = app.catalogMap()
        val done = app.sessions.current.values.filter { it.status == SessionStatus.FINISHED }

        val sessionDays = done.associateWith { LocalDay.fromEpochMs(it.startedAt.epochMs()) }
        val thisWeek = done.filter {
            val d = sessionDays[it]!!
            d.epochDay in weekStartDay.epochDay..today.epochDay
        }

        val weeksTrained = sessionDays.values.map { it.mondayEpochDay }.toSet()
        var streak = 0
        var w = if (weekStartDay.epochDay in weeksTrained) weekStartDay.epochDay else weekStartDay.epochDay - 7
        while (w in weeksTrained) {
            streak++
            w -= 7
        }

        val sinceMs = nowMs - 7L * 24 * 3600 * 1000
        val muscleCounts = mutableMapOf<MuscleGroup, Int>()
        done.filter { it.startedAt.epochMs() > sinceMs }.flatMap { it.liveSets }.forEach { set ->
            Muscles.of(set.exerciseId).forEach { g -> muscleCounts[g] = (muscleCounts[g] ?: 0) + 1 }
        }
        val allMuscles = MuscleGroup.entries
            .filter { it != MuscleGroup.CARDIO }
            .map { g -> SummaryMuscle(g.title, muscleCounts[g] ?: 0) }

        val bests = personalBests(done, byId).map {
            PersonalBestItem(
                exerciseId = it.exerciseId.value,
                exerciseName = it.exerciseName,
                metric = it.metric,
                value = it.value,
                valueText = formatNumber(it.value),
                unit = it.unit,
                reps = it.reps ?: 0,
                achievedAtEpochMs = it.at.epochMs(),
            )
        }

        val trainingDays = done
            .filter { sessionDays[it]!!.epochDay <= today.epochDay }
            .groupBy { sessionDays[it]!! }
            .entries
            .sortedBy { it.key.epochDay }
            .map { (day, list) ->
                TrainingDayItem(
                    dayIso = day.iso,
                    epochDay = day.epochDay,
                    workouts = list.size,
                    sets = list.sumOf { it.liveSets.size },
                    activeMillis = list.sumOf { it.clock.accumulatedMs },
                )
            }

        val dailySets = (1..7).map { dow ->
            thisWeek.filter { sessionDays[it]!!.dayOfWeek == dow }.sumOf { it.liveSets.size }
        }

        val exerciseProgress = done.flatMap { it.liveSets }
            .groupBy { it.exerciseId }
            .entries
            .mapNotNull { (exId, sets) ->
                val ex = byId[exId] ?: return@mapNotNull null
                val recent = sets.sortedByDescending { it.completedAt.epochMs() }
                    .mapNotNull { set ->
                        val reps = set.measurement.reps ?: return@mapNotNull null
                        val rods = set.measurement.rods
                        val nom = rods?.let { it.nominalLb(Side.LEFT) + it.nominalLb(Side.RIGHT) } ?: 0
                        ProgressSetItem(
                            atEpochMs = set.completedAt.epochMs(),
                            reps = reps,
                            nominalRodsLb = nom,
                            rodSummary = rods?.summary() ?: "",
                        )
                    }
                    .take(12)
                    .reversed()
                if (recent.isEmpty()) null
                else ExerciseTrendItem(exId.value, ex.name, ex.kind == ExerciseKind.ROD_MACHINE, recent)
            }
            .sortedBy { it.exerciseName }

        return InsightsSnapshot(
            weekStartIso = weekStartDay.iso,
            todayIso = today.iso,
            todayDayOfWeek = today.dayOfWeek,
            daysTrained = thisWeek.map { sessionDays[it]!!.dayOfWeek }.distinct().sorted(),
            weekWorkouts = thisWeek.size,
            weekSets = thisWeek.sumOf { it.liveSets.size },
            weekActiveMinutes = thisWeek.sumOf { it.clock.accumulatedMs } / 60_000,
            weekStreak = streak,
            totalWorkouts = done.size,
            muscleSets7d = allMuscles,
            bests = bests,
            dailySets = dailySets,
            trainingDays = trainingDays,
            exerciseProgress = exerciseProgress,
        )
    }

    fun computeJournal(weekCount: Int = 4): JournalSnapshot {
        val nowMs = app.clock.now().epochMs()
        val today = LocalDay.fromEpochMs(nowMs)
        val thisMonday = today.mondayEpochDay
        val byId = app.catalogMap()
        val done = app.sessions.current.values
            .filter { it.status == SessionStatus.FINISHED }
            .sortedBy { it.startedAt.epochMs() }

        val jWorkouts = done.map { toJournalWorkout(it, byId) }
        val byWeek = jWorkouts.groupBy { it.day.mondayEpochDay }
        val weeks = (weekCount - 1 downTo 0).map { back ->
            val mondayEpoch = thisMonday - back * 7
            val monday = LocalDay.fromEpochDay(mondayEpoch)
            val list = byWeek[mondayEpoch].orEmpty()
            WeekCaloriesItem(
                weekStartIso = monday.iso,
                label = if (back == 0) "This week" else monday.shortLabel,
                activeKcal = list.sumOf { it.kcal?.active ?: 0 },
                activeMinutes = list.sumOf { it.activeSeconds } / 60,
                workouts = list.size,
            )
        }
        val prevWeeks = weeks.dropLast(1)
        val weeklyAvg = if (prevWeeks.isEmpty()) -1 else prevWeeks.sumOf { it.activeKcal } / prevWeeks.size
        val awards = computeAwards(jWorkouts, byWeek, thisMonday)
        val badges = evaluateBadges(jWorkouts, thisMonday)

        return JournalSnapshot(
            latest = jWorkouts.lastOrNull()?.toPublic(),
            weeks = weeks,
            weeklyAverage = weeklyAvg,
            awards = awards,
            badges = badges,
        )
    }

    fun earnedBy(sessionId: String): List<BadgeItem> =
        computeJournal().badges.filter { sessionId in it.workoutIds }

    internal fun caloriesForSession(s: WorkoutSession, meters: Double): CalorieEstimate? {
        val activeSec = s.clock.accumulatedMs / 1000
        val weightKg = app.effectiveWeightKg()
        val est = estimatedCalories(s, weightKg, activeSec, meters)
        val measured = app.sessions.measuredCalories[s.id.value]
        return preferMeasured(measured, weightKg, activeSec, est)
    }

    private fun toJournalWorkout(s: WorkoutSession, byId: Map<ExerciseId, Exercise>): InternalJournalWorkout {
        val meters = s.liveSets.sumOf { it.measurement.distance?.inMeters() ?: 0.0 }
        val activeSec = s.clock.accumulatedMs / 1000
        val kcal = caloriesForSession(s, meters)
        val sets = s.liveSets
        val reps = sets.sumOf { it.measurement.reps ?: 0 }
        var rodVolume = 0
        var heaviestRod = 0
        var heaviestEx: String? = null
        val bests = mutableMapOf<String, Double>()
        var hasRodSet = false

        for (set in sets) {
            val r = set.measurement.rods
            if (r != null && !r.isEmpty) {
                hasRodSet = true
                val lb = r.nominalLb(Side.LEFT) + r.nominalLb(Side.RIGHT)
                rodVolume += (set.measurement.reps ?: 0) * lb
                if (lb > heaviestRod) {
                    heaviestRod = lb
                    heaviestEx = byId[set.exerciseId]?.name
                }
            }
            val ex = byId[set.exerciseId]
            if (ex != null) {
                val b = bestOf(ex, set.measurement, set.completedAt)
                if (b != null) {
                    val prev = bests[ex.id.value]
                    if (prev == null || b.value > prev) bests[ex.id.value] = b.value
                }
            }
        }

        val outdoor = OutdoorActivity.of(s)
        val bowflex = hasRodSet || s.title.contains("Bowflex", true) || s.title.contains("PR3000", true) ||
            s.exercises.any { byId[it.exerciseId]?.kind == ExerciseKind.ROD_MACHINE }

        val hrs = app.sessions.heartRateFor(s.id.value)
        val avgHr = if (hrs.isEmpty()) 0 else hrs.sumOf { it.bpm } / hrs.size
        val maxHr = hrs.maxOfOrNull { it.bpm } ?: 0

        return InternalJournalWorkout(
            id = s.id.value,
            title = s.title,
            startedAtMs = s.startedAt.epochMs(),
            day = LocalDay.fromEpochMs(s.startedAt.epochMs()),
            activeSeconds = activeSec,
            kcal = kcal,
            sets = sets.size,
            reps = reps,
            rodVolumeLb = rodVolume,
            heaviestRodLb = heaviestRod,
            heaviestRodExercise = heaviestEx,
            meters = meters,
            outdoor = outdoor,
            bowflex = bowflex,
            bests = bests,
            avgHr = avgHr,
            maxHr = maxHr,
        )
    }

    private fun InternalJournalWorkout.toPublic() = JournalWorkoutItem(
        id = id,
        title = title,
        startedAtEpochMs = startedAtMs,
        activeSeconds = activeSeconds,
        activeKcal = kcal?.active ?: -1,
        totalKcal = kcal?.total ?: -1,
        measured = kcal?.measured == true,
        burnRate = burnRate ?: -1.0,
        sets = sets,
        reps = reps,
        rodVolumeLb = rodVolumeLb,
        heaviestRodLb = heaviestRodLb,
        heaviestRodExercise = heaviestRodExercise ?: "",
        meters = meters,
        outdoorKind = outdoor?.name ?: "",
        bowflex = bowflex,
        avgHr = avgHr,
        maxHr = maxHr,
    )

    private fun computeAwards(
        sorted: List<InternalJournalWorkout>,
        byWeek: Map<Int, List<InternalJournalWorkout>>,
        thisMonday: Int,
    ): List<AwardItem> {
        if (sorted.isEmpty()) return emptyList()
        val out = mutableListOf<AwardItem>()

        val weeks = byWeek.keys
        var current = 0
        var w = if (thisMonday in weeks) thisMonday else thisMonday - 7
        while (w in weeks) { current++; w -= 7 }
        var best = 0
        var run = 0
        var prev: Int? = null
        for (week in weeks.sorted()) {
            run = if (prev != null && week == prev + 7) run + 1 else 1
            best = maxOf(best, run)
            prev = week
        }
        if (current > 0) out += AwardItem("$current-week streak", "A workout every week, through this one", 0, "STREAK")
        if (best > current && best > 1) out += AwardItem("Best streak: $best weeks", "Your longest run of weeks with a workout", 0, "STREAK")

        val days = sorted.map { it.day.epochDay }.distinct().sorted()
        var dayRun = 0
        var bestDays = 0
        var lastDay: Int? = null
        for (d in days) {
            dayRun = if (lastDay != null && d == lastDay + 1) dayRun + 1 else 1
            bestDays = maxOf(bestDays, dayRun)
            lastDay = d
        }
        if (bestDays >= 2) out += AwardItem("$bestDays days in a row", "Most consecutive days trained", 0, "STREAK")

        // Records
        sorted.filter { it.kcal != null }.maxByOrNull { it.kcal!!.active }?.takeIf { it.kcal!!.active > 0 }?.let {
            out += AwardItem(
                "Most calories: ${it.kcal!!.active} cal",
                it.title + if (it.kcal.measured) " · measured by the watch" else " · estimated",
                it.startedAtMs,
                "RECORD",
            )
        }
        sorted.maxByOrNull { it.activeSeconds }?.takeIf { it.activeSeconds >= 60 }?.let {
            out += AwardItem("Longest workout: ${it.activeSeconds / 60} min", it.title, it.startedAtMs, "RECORD")
        }
        sorted.filter { it.outdoor != null }.maxByOrNull { it.meters }?.takeIf { it.meters >= 100 }?.let {
            out += AwardItem("Farthest: ${formatTwoDecimals(it.meters / 1000.0)} km", it.title, it.startedAtMs, "RECORD")
        }
        byWeek.maxByOrNull { (_, list) -> list.sumOf { it.kcal?.active ?: 0 } }?.let { (mondayEpoch, list) ->
            val kcal = list.sumOf { it.kcal?.active ?: 0 }
            if (kcal > 0) out += AwardItem("Biggest week: $kcal cal", "Week of ${LocalDay.fromEpochDay(mondayEpoch).shortLabel}", 0, "RECORD")
        }

        // Strength
        sorted.filter { it.heaviestRodLb > 0 }.maxByOrNull { it.heaviestRodLb }?.let {
            out += AwardItem("Heaviest rods: ${it.heaviestRodLb} lb", "${it.heaviestRodExercise ?: it.title} · nominal, both sides", it.startedAtMs, "STRENGTH")
        }
        sorted.filter { it.rodVolumeLb > 0 }.maxByOrNull { it.rodVolumeLb }?.let {
            out += AwardItem("Biggest Bowflex volume: ${formatThousands(it.rodVolumeLb)} lb", it.title, it.startedAtMs, "STRENGTH")
        }

        // Firsts
        out += AwardItem("First workout", sorted.first().title, sorted.first().startedAtMs, "FIRST")
        sorted.firstOrNull { it.bowflex }?.let { out += AwardItem("First Bowflex workout", it.title, it.startedAtMs, "FIRST") }
        sorted.firstOrNull { it.outdoor == OutdoorActivity.WALK }?.let { out += AwardItem("First walk", it.title, it.startedAtMs, "FIRST") }
        sorted.firstOrNull { it.kcal?.measured == true }?.let { out += AwardItem("First watch-measured workout", it.title, it.startedAtMs, "FIRST") }
        listOf(10, 25, 50, 100, 250).lastOrNull { sorted.size >= it }?.let { n ->
            out += AwardItem("$n workouts", "Finished workouts so far: ${sorted.size}", sorted[n - 1].startedAtMs, "FIRST")
        }
        return out
    }

    private fun evaluateBadges(sorted: List<InternalJournalWorkout>, thisMonday: Int): List<BadgeItem> {
        val earned = mutableMapOf<String, MutableList<InternalJournalWorkout>>()
        fun award(id: String, w: InternalJournalWorkout) { earned.getOrPut(id) { mutableListOf() } += w }
        fun once(id: String, w: InternalJournalWorkout) { if (id !in earned) award(id, w) }

        val weekCounts = mutableMapOf<Int, Int>()
        val weekMinutes = mutableMapOf<Int, Long>()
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

            val wk = w.day.mondayEpochDay
            var streak = 0
            var cursor = wk
            while (cursor == wk || weekCounts.containsKey(cursor)) { streak++; cursor -= 7 }
            for (n in listOf(2, 4, 8, 12)) if (streak >= n) once("streak_$n", w)

            val inWeek = (weekCounts[wk] ?: 0) + 1
            weekCounts[wk] = inWeek
            if (inWeek == WEEKLY_WORKOUT_GOAL) award("perfect_week", w)
            val before = weekMinutes[wk] ?: 0L
            val after = before + w.activeSeconds / 60
            weekMinutes[wk] = after
            if (before < WEEKLY_MINUTE_GOAL && after >= WEEKLY_MINUTE_GOAL) award("active_week", w)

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

        val thisWeek = weekCounts[thisMonday] ?: 0
        return BADGE_CATALOG.map { b ->
            val list = earned[b.id]
            val progress = when {
                b.id.startsWith("workouts_") -> "$count of ${b.id.removePrefix("workouts_")} workouts"
                b.id == "perfect_week" -> "$thisWeek of $WEEKLY_WORKOUT_GOAL workouts this week"
                b.id.startsWith("rods_") -> "Heaviest so far: $heaviest lb"
                b.id.startsWith("distance_") -> "${formatOneDecimal(meters / 1000.0)} km so far"
                else -> ""
            }
            BadgeItem(
                id = b.id,
                title = b.title,
                description = b.description,
                icon = b.icon,
                color = b.color,
                repeatable = b.repeatable,
                unlocked = list != null,
                times = list?.size ?: 0,
                workoutIds = list?.map { it.id } ?: emptyList(),
                firstEpochMs = list?.first()?.startedAtMs ?: 0L,
                latestEpochMs = list?.last()?.startedAtMs ?: 0L,
                progress = if (list != null && !b.repeatable) "" else progress,
            )
        }
    }
}
