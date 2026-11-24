package app.repulse.core.ai

import app.repulse.core.model.Exercise
import app.repulse.core.model.ExerciseId
import app.repulse.core.model.ExerciseKind
import app.repulse.core.model.Muscles
import app.repulse.core.model.SessionStatus
import app.repulse.core.model.WeightUnit
import app.repulse.core.model.WorkoutSession
import app.repulse.core.model.epochMs
import app.repulse.core.model.formatNumber
import app.repulse.core.workout.PersonalBest

/** One set as the AI sees it, already in your units. */
data class AiSet(
    val exercise: String,
    val kind: ExerciseKind?,
    val muscles: List<String>,
    val reps: Int?,
    /** "40 lb" free weight, or the Power Rod load ("L 50 · R 50 lb nominal"). */
    val load: String?,
    val durationSec: Int?,
    val meters: Double?,
    val note: String?,
)

/** A finished workout with what both apps know about it. */
data class AiWorkout(
    val id: String,
    val title: String,
    val startedAtMs: Long,
    val activeSeconds: Long,
    val activeKcal: Int?,
    val kcalMeasured: Boolean,
    val avgHr: Int?,
    val maxHr: Int?,
    val meters: Double,
    val sets: List<AiSet>,
) {
    companion object {
        /** Builds the AI's view of [session]; the same on Android and iPhone. */
        fun from(
            session: WorkoutSession,
            exercises: Map<ExerciseId, Exercise>,
            unit: WeightUnit,
            activeKcal: Int?,
            kcalMeasured: Boolean,
            heartRates: List<Int>,
            meters: Double,
        ): AiWorkout = AiWorkout(
            id = session.id.value,
            title = session.title,
            startedAtMs = session.startedAt.epochMs(),
            activeSeconds = session.clock.accumulatedMs / 1000,
            activeKcal = activeKcal?.takeIf { it > 0 },
            kcalMeasured = kcalMeasured,
            avgHr = heartRates.takeIf { it.isNotEmpty() }?.let { it.sum() / it.size },
            maxHr = heartRates.maxOrNull(),
            meters = meters,
            sets = session.liveSets.sortedBy { it.completedAt.epochMs() }.map { set ->
                val e = exercises[set.exerciseId]
                val m = set.measurement
                AiSet(
                    exercise = e?.name ?: set.exerciseId.value,
                    kind = e?.kind,
                    muscles = Muscles.of(set.exerciseId).map { it.title },
                    reps = m.reps,
                    load = m.rods?.takeIf { !it.isEmpty }?.summary()
                        ?: m.weight?.let { "${formatNumber(it.to(unit))} ${unit.symbol}" },
                    durationSec = m.durationSec,
                    meters = m.distance?.inMeters(),
                    note = set.note,
                )
            },
        )

        /** Only finished workouts go to the AI. */
        fun finished(sessions: List<WorkoutSession>): List<WorkoutSession> = sessions.filter { it.status == SessionStatus.FINISHED }
    }
}

/**
 * Everything REPULSE tells the AI, gathered fresh before each question so answers always use your
 * latest workouts. [health] holds extra lines the app knows (steps, resting heart rate…).
 */
data class AiSnapshot(
    val nowMs: Long,
    /** Your time zone's current offset from UTC, for dates like "Mon 24 Nov". */
    val utcOffsetSec: Int,
    val platform: String,
    val goal: String,
    val unit: WeightUnit,
    val bodyWeightKg: Double?,
    val workouts: List<AiWorkout>,
    val bests: List<PersonalBest>,
    val health: List<String> = emptyList(),
    /** The screen you asked from, e.g. "Workout summary: Full body", so "this" makes sense. */
    val screen: String? = null,
) {
    /** Newest first. */
    val byNewest: List<AiWorkout> get() = workouts.sortedByDescending { it.startedAtMs }
}

/** Calendar dates without a date library (shared code has none): days since 1970 → y/m/d. */
internal object Dates {
    private val weekdays = listOf("Thu", "Fri", "Sat", "Sun", "Mon", "Tue", "Wed")
    private val months = listOf("Jan", "Feb", "Mar", "Apr", "May", "Jun", "Jul", "Aug", "Sep", "Oct", "Nov", "Dec")

    fun day(ms: Long, offsetSec: Int): Long = (ms + offsetSec * 1000L).floorDiv(86_400_000L)

    /** Howard Hinnant's civil_from_days. */
    fun ymd(day: Long): Triple<Int, Int, Int> {
        val z = day + 719_468
        val era = z.floorDiv(146_097L)
        val doe = z - era * 146_097
        val yoe = (doe - doe / 1460 + doe / 36_524 - doe / 146_096) / 365
        val doy = doe - (365 * yoe + yoe / 4 - yoe / 100)
        val mp = (5 * doy + 2) / 153
        val d = (doy - (153 * mp + 2) / 5 + 1).toInt()
        val m = (if (mp < 10) mp + 3 else mp - 9).toInt()
        val y = (yoe + era * 400 + if (m <= 2) 1 else 0).toInt()
        return Triple(y, m, d)
    }

    fun daysFromYmd(y: Int, m: Int, d: Int): Long {
        val yy = if (m <= 2) y - 1L else y.toLong()
        val era = yy.floorDiv(400L)
        val yoe = yy - era * 400
        val mp = if (m > 2) m - 3 else m + 9
        val doy = (153 * mp + 2) / 5 + d - 1
        val doe = yoe * 365 + yoe / 4 - yoe / 100 + doy
        return era * 146_097 + doe - 719_468
    }

    /** "Mon 24 Nov 2026". */
    fun label(ms: Long, offsetSec: Int): String {
        val day = day(ms, offsetSec)
        val (y, m, d) = ymd(day)
        return "${weekdays[day.mod(7L).toInt()]} $d ${months[m - 1]} $y"
    }

    /** "2026-11-24". */
    fun iso(ms: Long, offsetSec: Int): String {
        val (y, m, d) = ymd(day(ms, offsetSec))
        return "$y-${pad(m)}-${pad(d)}"
    }

    /** "18:05". */
    fun time(ms: Long, offsetSec: Int): String {
        val minutes = ((ms + offsetSec * 1000L).floorDiv(60_000L)).mod(1440L).toInt()
        return "${pad(minutes / 60)}:${pad(minutes % 60)}"
    }

    /** Day number for "2026-11-24", or null. */
    fun parseIso(text: String?): Long? {
        val parts = text?.trim()?.take(10)?.split("-")?.mapNotNull { it.toIntOrNull() } ?: return null
        if (parts.size != 3 || parts[1] !in 1..12 || parts[2] !in 1..31) return null
        return daysFromYmd(parts[0], parts[1], parts[2])
    }

    private fun pad(n: Int) = if (n < 10) "0$n" else "$n"
}
