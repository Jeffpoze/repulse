package app.repulse.core.workout

import app.repulse.core.model.ExerciseId
import app.repulse.core.model.WorkoutSession
import app.repulse.core.model.progress

/**
 * What the live timer shows on phone and watch: the workout's running time, the rest countdown
 * inside it while resting, the current set, and the big 5-4-3-2-1 at the end of a rest.
 */
object LiveWorkout {
    /** The last seconds of a rest get a full-screen countdown and a tick each second. */
    const val COUNTDOWN_SECONDS = 5

    /** 5, 4, 3, 2 or 1 in the last five seconds of a rest; null otherwise. */
    fun countdown(restRemainingMs: Long?): Int? {
        val ms = restRemainingMs ?: return null
        if (ms <= 0 || ms > COUNTDOWN_SECONDS * 1000L) return null
        return ((ms + 999) / 1000).toInt()
    }

    /** "Set 2 of 3 · Push-ups", "All 3 sets done · Push-ups", or "4 sets · Chest press" without a target. */
    fun setLabel(s: WorkoutSession, name: (ExerciseId) -> String?): String? {
        val se = s.exercises.getOrNull(s.currentIndex) ?: return null
        val p = s.progress(s.currentIndex) ?: return null
        val sets = when {
            p.target == null -> "${p.done} sets"
            p.complete -> "All ${p.target} sets done"
            else -> "Set ${p.next} of ${p.target}"
        }
        return listOfNotNull(sets, name(se.exerciseId)).joinToString(" · ")
    }
}

/** m:ss, or h:mm:ss past an hour. */
fun clockText(ms: Long): String {
    val total = (ms.coerceAtLeast(0) / 1000)
    val h = total / 3600
    val m = (total % 3600) / 60
    val s = total % 60
    return if (h > 0) "$h:${two(m)}:${two(s)}" else "$m:${two(s)}"
}

private fun two(n: Long): String = if (n < 10) "0$n" else n.toString()
