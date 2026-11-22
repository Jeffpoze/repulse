package app.repulse.core.sync

/** Pure merge and validation rules shared by both devices. */
object SyncRules {
    private val SHAREABLE = setOf("FINISHED", "DELETED")
    private val STATUSES = setOf("ACTIVE", "PAUSED", "FINISHED", "DELETED")
    private const val MAX_ID = 128
    private const val MAX_SETS_PER_SESSION = 5_000

    /** Only finished or deleted workouts leave the device; open ones belong to their device. */
    fun shareable(status: String): Boolean = status in SHAREABLE

    /**
     * Whether an incoming session row replaces the local one. Higher revision wins; an open local
     * workout is never overwritten; deleted (tombstoned) rows win over equal revisions so a
     * deletion can't be undone by an older copy.
     */
    fun incomingSessionWins(localRevision: Long?, localStatus: String?, incomingRevision: Long, incomingStatus: String): Boolean = when {
        localRevision == null -> true
        localStatus == "ACTIVE" || localStatus == "PAUSED" -> false
        localStatus == "DELETED" && incomingStatus != "DELETED" -> incomingRevision > localRevision
        incomingRevision > localRevision -> true
        incomingRevision == localRevision -> incomingStatus == "DELETED" && localStatus != "DELETED"
        else -> false
    }

    fun validSession(s: SessionDto): Boolean =
        s.id.isNotBlank() && s.id.length <= MAX_ID &&
            s.status in STATUSES && shareable(s.status) &&
            s.revision >= 1 && s.title.length <= 200 &&
            s.sets.size <= MAX_SETS_PER_SESSION &&
            s.sets.all { validSet(it) } &&
            s.exercises.all { it.exerciseId.isNotBlank() && it.exerciseId.length <= MAX_ID && it.position >= 0 }

    fun validSet(r: SetRevisionDto): Boolean =
        r.setId.isNotBlank() && r.setId.length <= MAX_ID && r.revision >= 1 &&
            (r.reps == null || r.reps in 0..1000) &&
            (r.weightValue == null || (r.weightValue.isFinite() && r.weightValue in 0.0..5000.0)) &&
            (r.durationSec == null || r.durationSec in 0..86_400) &&
            (r.distanceValue == null || (r.distanceValue.isFinite() && r.distanceValue >= 0.0)) &&
            (r.rodsJson == null || r.rodsJson.length <= 4_000)

    fun validHeartRate(h: HeartRateDto): Boolean = h.bpm in 25..250 && h.sessionId.length <= MAX_ID

    fun validRoutePoint(p: RoutePointDto): Boolean =
        p.sessionId.length <= MAX_ID && p.lat.isFinite() && p.lon.isFinite() && p.lat in -90.0..90.0 && p.lon in -180.0..180.0 &&
            p.acc.isFinite() && p.acc in 0f..200f && (p.alt == null || p.alt in -500.0..9_000.0)

    fun validCalories(c: CaloriesDto): Boolean =
        c.sessionId.isNotBlank() && c.sessionId.length <= MAX_ID && c.totalKcal.isFinite() && c.totalKcal in 0.0..20_000.0
}
