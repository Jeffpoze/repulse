package app.repulse.core.ai

import app.repulse.core.model.MuscleGroup
import app.repulse.core.model.epochMs
import app.repulse.core.model.formatNumber
import kotlin.math.roundToInt

/** Weekly targets the Summary rings use on both phones. */
const val AI_WEEKLY_WORKOUTS = 4
const val AI_WEEKLY_MINUTES = 150

/**
 * What REPULSE tells the AI: how the app works, a short summary of your training, and the tools
 * it can call for more detail. Built fresh from an [AiSnapshot] for every question.
 */
object AiContext {

    /** How REPULSE works, so the AI can answer "how do I…" questions about the app. */
    val APP_GUIDE = """
        REPULSE is a workout tracker for a Bowflex PR3000 home gym, bodyweight and free-weight training,
        and outdoor walks, runs and rides. It runs on Android phones with a Wear OS watch, and on iPhone
        with an Apple Watch. Main parts:
        - Summary tab: this week's rings (workouts out of $AI_WEEKLY_WORKOUTS, active minutes out of $AI_WEEKLY_MINUTES),
          calories, streak, muscles trained in the last 7 days, the latest workout, awards.
        - Workout tab: start the PR3000 full-body routine (or the 80-minute one), pick exercises by body area
          from a scroll wheel, push-ups and wall push-ups, outdoor walk/run/cycle with GPS map, or a custom
          workout. Saved routines can be edited under Routines; your own exercises under the exercise catalog.
        - During a workout: log each set (reps, Power Rod load per side, free weight, time or distance),
          the rest timer starts on its own with a big 5-second countdown, pause/resume, skip rest, end set,
          finish. Rods are picked per side (left/right) from your Power Rod inventory; loads are nominal rod
          ratings, not the true felt resistance. Presets save common rod combinations.
          The watch shows the timer, heart rate, rest and can count reps; the phone shows a lock-screen
          notification (Android) or Live Activity / Dynamic Island (iPhone) with pause, skip rest and end.
        - Progress tab: history of every workout (open one for sets, heart rate, calories, route and splits;
          sets can be corrected or deleted), training journal with weekly calories, personal bests, and
          achievements/badges.
        - Health: Android can send workouts to Health Connect (Samsung Health, Google Fit); iPhone uses Apple Health.
        - NutriJournal: pairs with the NutriJournal nutrition app to share workouts and body weight.
        - Backup: Android backs up to a file in Google Drive; workouts can be exported and restored.
        - Settings: weight unit (lb/kg), default rest time, auto-start rest, body weight.
        If you are unsure whether a feature exists, say so instead of guessing.
    """.trimIndent()

    /** The system instruction sent with every request. */
    fun system(s: AiSnapshot): String = buildString {
        appendLine("You are the REPULSE coach, an AI assistant inside the REPULSE fitness app on ${s.platform}.")
        appendLine("Help with training, recovery and nutrition questions using the person's real data below, and answer questions about how the app works.")
        appendLine("Be concise and specific: use their numbers, exercises and Power Rod loads. Use ${s.unit.symbol} for weights. Plain text with short lists; no tables.")
        appendLine("You are not a doctor: for pain, injury or medical issues, suggest seeing a professional.")
        appendLine("The summary below is current. For anything older or more detailed, call the tools instead of guessing; never invent workouts.")
        appendLine()
        appendLine("## How the app works")
        appendLine(APP_GUIDE)
        appendLine()
        append(summary(s))
    }

    /** A short, readable summary of the person's training (also used for "Open in ChatGPT"). */
    fun summary(s: AiSnapshot): String = buildString {
        val off = s.utcOffsetSec
        appendLine("## About me")
        appendLine("- Today: ${Dates.label(s.nowMs, off)}, ${Dates.time(s.nowMs, off)}")
        appendLine("- Goal: ${s.goal}")
        s.bodyWeightKg?.takeIf { it > 0 }?.let { kg ->
            val shown = if (s.unit.symbol == "kg") kg else kg / 0.45359237
            appendLine("- Body weight: ${formatNumber((shown * 10).roundToInt() / 10.0)} ${s.unit.symbol}")
        }
        s.health.forEach { appendLine("- $it") }
        s.screen?.let { appendLine("- I'm asking from this screen: $it") }
        appendLine()

        val today = Dates.day(s.nowMs, off)
        val newest = s.byNewest
        val week = newest.filter { today - Dates.day(it.startedAtMs, off) in 0..6 }
        appendLine("## Last 7 days")
        appendLine("- Workouts: ${week.size} (target $AI_WEEKLY_WORKOUTS a week)")
        appendLine("- Active minutes: ${week.sumOf { it.activeSeconds } / 60} (target $AI_WEEKLY_MINUTES)")
        appendLine("- Sets: ${week.sumOf { it.sets.size }}")
        val kcal = week.mapNotNull { it.activeKcal }.sum()
        if (kcal > 0) appendLine("- Active calories: $kcal kcal")
        val muscleSets = mutableMapOf<String, Int>()
        week.flatMap { it.sets }.forEach { set -> set.muscles.forEach { muscleSets[it] = (muscleSets[it] ?: 0) + 1 } }
        if (muscleSets.isNotEmpty()) {
            appendLine("- Sets per muscle: " + muscleSets.entries.sortedByDescending { it.value }.joinToString(", ") { "${it.key} ${it.value}" })
            val missed = MuscleGroup.entries.map { it.title }.filter { it !in muscleSets && it != MuscleGroup.CARDIO.title }
            if (missed.isNotEmpty()) appendLine("- Not trained: ${missed.joinToString(", ")}")
        }
        appendLine()

        val weeks = (0 until 4).map { w -> newest.filter { (today - Dates.day(it.startedAtMs, off)) in (w * 7L)..(w * 7L + 6) } }
        if (weeks.drop(1).any { it.isNotEmpty() }) {
            appendLine("## Weekly totals (most recent first, 7-day blocks)")
            weeks.forEachIndexed { i, list ->
                val label = if (i == 0) "Last 7 days" else "${i * 7 + 1}–${i * 7 + 7} days ago"
                appendLine("- $label: ${list.size} workouts, ${list.sumOf { it.activeSeconds } / 60} min, ${list.sumOf { it.sets.size }} sets")
            }
            appendLine()
        }

        appendLine("## Recent workouts (newest first; ${newest.size} in total)")
        if (newest.isEmpty()) appendLine("- None yet.")
        newest.take(10).forEach { appendLine("- " + line(it, off)) }
        appendLine()

        if (s.bests.isNotEmpty()) {
            appendLine("## Personal bests")
            s.bests.take(15).forEach { b ->
                val reps = b.reps?.takeIf { b.unit != "reps" }?.let { " × $it reps" } ?: ""
                appendLine("- ${b.exerciseName}: ${formatNumber(b.value)} ${b.unit}$reps (${b.metric}, ${Dates.label(b.at.epochMs(), off)})")
            }
        }
    }

    /** One line per workout: date, title, time, calories, distance, sets, heart rate. */
    fun line(w: AiWorkout, off: Int): String {
        val parts = mutableListOf("${Dates.label(w.startedAtMs, off)} ${Dates.time(w.startedAtMs, off)}", w.title, "${w.activeSeconds / 60} min")
        w.activeKcal?.let { parts += "$it kcal" + if (w.kcalMeasured) " (watch)" else " (estimate)" }
        if (w.meters >= 50) parts += "${formatNumber((w.meters / 10).roundToInt() / 100.0)} km"
        if (w.sets.isNotEmpty()) parts += "${w.sets.size} sets, ${w.sets.sumOf { it.reps ?: 0 }} reps"
        w.avgHr?.let { parts += "HR avg $it max ${w.maxHr}" }
        parts += "id ${w.id}"
        return parts.joinToString(" | ")
    }

    /** A workout in full: every set in order, grouped by exercise. */
    fun detail(w: AiWorkout, off: Int): String = buildString {
        appendLine(line(w, off))
        var last: String? = null
        var n = 0
        for (set in w.sets) {
            if (set.exercise != last) {
                last = set.exercise; n = 0
                appendLine("${set.exercise}" + (set.kind?.let { " (${it.title})" } ?: "") + if (set.muscles.isNotEmpty()) " – ${set.muscles.joinToString(", ")}" else "")
            }
            n++
            appendLine("  set $n: " + setText(set))
        }
    }

    internal fun setText(set: AiSet): String {
        val parts = mutableListOf<String>()
        set.reps?.let { parts += "$it reps" }
        set.load?.let { parts += it }
        set.durationSec?.let { parts += "${it}s" }
        set.meters?.takeIf { it > 0 }?.let { parts += "${formatNumber(it)} m" }
        set.note?.takeIf { it.isNotBlank() }?.let { parts += "note: $it" }
        return parts.joinToString(", ").ifEmpty { "logged" }
    }

    // ---- Tools the AI can call ----

    data class Param(val name: String, val type: String, val description: String, val required: Boolean = false)
    data class Tool(val name: String, val description: String, val params: List<Param>)

    val TOOLS = listOf(
        Tool(
            "list_workouts", "List finished workouts (one line each, newest first) between two dates, optionally only those whose title or exercises contain some text.",
            listOf(
                Param("from", "string", "First day, YYYY-MM-DD. Optional."),
                Param("to", "string", "Last day, YYYY-MM-DD. Optional."),
                Param("contains", "string", "Only workouts whose title or an exercise name contains this text. Optional."),
                Param("limit", "integer", "Maximum number of workouts (default 30, max 100)."),
            ),
        ),
        Tool("get_workout", "Every set of one workout (reps, Power Rod load or weight, time, distance), plus calories and heart rate.", listOf(Param("id", "string", "The workout id from a workout line.", true))),
        Tool(
            "exercise_history", "Every set of exercises whose name contains the given text, workout by workout, newest first. Use it for progress on one exercise.",
            listOf(Param("exercise", "string", "Part of the exercise name, e.g. \"chest press\" or \"run\".", true), Param("limit", "integer", "Maximum number of workouts (default 12).")),
        ),
        Tool("personal_bests", "Best set of every exercise ever logged.", emptyList()),
    )

    /** Runs a tool call from the AI against [s]; always returns text the AI can read. */
    fun runTool(name: String, args: Map<String, String>, s: AiSnapshot): String {
        val off = s.utcOffsetSec
        return when (name) {
            "list_workouts" -> {
                val from = Dates.parseIso(args["from"])
                val to = Dates.parseIso(args["to"])
                val text = args["contains"]?.trim()?.lowercase()?.takeIf { it.isNotEmpty() }
                val limit = args["limit"]?.toDoubleOrNull()?.toInt()?.coerceIn(1, 100) ?: 30
                val list = s.byNewest.filter { w ->
                    val d = Dates.day(w.startedAtMs, off)
                    (from == null || d >= from) && (to == null || d <= to) &&
                        (text == null || w.title.lowercase().contains(text) || w.sets.any { it.exercise.lowercase().contains(text) })
                }
                if (list.isEmpty()) "No workouts match." else "${list.size} workouts" + (if (list.size > limit) ", showing the newest $limit" else "") + ":\n" +
                    list.take(limit).joinToString("\n") { line(it, off) }
            }
            "get_workout" -> s.workouts.firstOrNull { it.id == args["id"]?.trim() }?.let { detail(it, off) } ?: "No workout with that id."
            "exercise_history" -> {
                val q = args["exercise"]?.trim()?.lowercase().orEmpty()
                if (q.isEmpty()) return "Give part of an exercise name."
                val limit = args["limit"]?.toDoubleOrNull()?.toInt()?.coerceIn(1, 50) ?: 12
                val hits = s.byNewest.mapNotNull { w -> w.sets.filter { it.exercise.lowercase().contains(q) }.takeIf { it.isNotEmpty() }?.let { w to it } }
                if (hits.isEmpty()) "No sets of an exercise matching \"$q\"." else hits.take(limit).joinToString("\n") { (w, sets) ->
                    "${Dates.label(w.startedAtMs, off)} – ${w.title}: " + sets.joinToString("; ") { "${it.exercise}: ${setText(it)}" }
                }
            }
            "personal_bests" -> if (s.bests.isEmpty()) "No personal bests yet." else s.bests.joinToString("\n") { b ->
                "${b.exerciseName}: ${formatNumber(b.value)} ${b.unit}" + (b.reps?.takeIf { b.unit != "reps" }?.let { " × $it reps" } ?: "") + " (${b.metric})"
            }
            else -> "Unknown tool $name."
        }
    }
}
