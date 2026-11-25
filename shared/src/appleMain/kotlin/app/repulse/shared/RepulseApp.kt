package app.repulse.shared

import app.repulse.core.activity.OutdoorActivity
import app.repulse.core.activity.routeGpx
import app.repulse.core.activity.routeStats
import app.repulse.core.model.Distance
import app.repulse.core.model.DistanceUnit
import app.repulse.core.model.Exercise
import app.repulse.core.model.ExerciseId
import app.repulse.core.model.ExerciseKind
import app.repulse.core.model.Limits
import app.repulse.core.model.Measurement
import app.repulse.core.model.Pr3000Station
import app.repulse.core.model.RodMath
import app.repulse.core.model.RoutePoint
import app.repulse.core.model.Routine
import app.repulse.core.model.RoutineEntry
import app.repulse.core.model.RoutineId
import app.repulse.core.model.Seed
import app.repulse.core.model.SessionExercise
import app.repulse.core.model.SessionId
import app.repulse.core.model.SessionStatus
import app.repulse.core.model.SetId
import app.repulse.core.model.Side
import app.repulse.core.model.Weight
import app.repulse.core.model.WeightUnit
import app.repulse.core.model.WorkoutSession
import app.repulse.core.model.epochMs
import app.repulse.core.model.formatDuration
import app.repulse.core.model.formatNumber
import app.repulse.core.model.progress
import app.repulse.core.model.randomId
import app.repulse.core.model.restSecFor
import app.repulse.core.workout.ActiveTime
import app.repulse.core.workout.LiveWorkout
import app.repulse.core.workout.Outcome
import app.repulse.core.workout.RestPolicy
import app.repulse.core.workout.SetCoach
import app.repulse.core.workout.SetFeel
import app.repulse.core.workout.WorkoutCommand
import app.repulse.core.workout.WorkoutController
import app.repulse.core.workout.clockText
import app.repulse.core.workout.message
import app.repulse.core.workout.personalBests
import kotlinx.coroutines.runBlocking
import platform.Foundation.NSDate
import platform.Foundation.NSTimeZone
import platform.Foundation.localTimeZone
import kotlinx.serialization.encodeToString

/** An exercise you can start from the Workout screen. */
data class ChoiceItem(val id: String, val name: String, val kind: String, val sets: Int, val reps: Int, val restSec: Int)

/** Everything the live workout screen, the Live Activity and the watch show, worked out once. */
data class LiveState(
    val sessionId: String,
    val title: String,
    val exerciseName: String,
    val exerciseKind: String,
    val usesReps: Boolean,
    val paused: Boolean,
    val elapsedMs: Long,
    /** -1 when not resting. */
    val restLeftMs: Long,
    val restTotalSec: Int,
    /** 5…1 in the last five seconds of a rest, else 0. */
    val countdown: Int,
    val setLabel: String,
    val setsDone: Int,
    /** 0 without a target. */
    val setsTarget: Int,
    val plannedReps: Int,
    val totalReps: Int,
    val clockText: String,
    val restText: String,
    /** Wall-clock times for the system timers (epoch ms): when the running time was 0, and when the rest ends (0 if none). */
    val timerStartEpochMs: Long,
    val restEndEpochMs: Long,
    /** Which Workout-tab card shows this workout: bowflex, Push-ups, Wall push-ups, walk, run, cycle or custom. */
    val cardKind: String,
    val setCount: Int,
    val currentExerciseId: String,
    val usesRods: Boolean,
    val exerciseCount: Int,
    val isOutdoor: Boolean,
    val freeWeightVolumeText: String,
)

data class SummaryMuscle(val name: String, val sets: Int)
data class SummaryBest(val exercise: String, val value: String, val unit: String, val metric: String)

data class HistoryItem(
    val id: String,
    val title: String,
    val startedAtEpochMs: Long,
    val endedAtEpochMs: Long,
    val sets: Int,
    val reps: Int,
    val durationText: String,
    val activeSeconds: Long,
    val elapsedSeconds: Long,
    val activeCalories: Int,
    val totalCalories: Int,
    val caloriesMeasured: Boolean,
    val cardKind: String,
    val meters: Double,
    val avgHr: Int,
    val maxHr: Int,
)

data class HeartRatePoint(val epochMs: Long, val bpm: Int)

data class SessionExerciseGroup(
    val exerciseId: String,
    val exerciseName: String,
    val kind: String,
    val sets: List<SetInfo>,
)

data class SessionDetailInfo(
    val id: String,
    val title: String,
    val startedAtEpochMs: Long,
    val endedAtEpochMs: Long,
    val startOffsetSec: Int,
    val activeSeconds: Long,
    val elapsedSeconds: Long,
    val activeKcal: Int,
    val totalKcal: Int,
    val caloriesMeasured: Boolean,
    val totalsSummary: String,
    val cardKind: String,
    val outdoorKind: String,
    val meters: Double,
    val avgHr: Int,
    val maxHr: Int,
    val hrSamples: List<HeartRatePoint>,
    val groups: List<SessionExerciseGroup>,
    val earnedBadges: List<BadgeItem>,
    val records: List<String>,
)

data class RoutineEntryInput(val exerciseId: String, val targetSets: Int, val targetReps: Int, val restSec: Int)

data class RestorePreview(val valid: Boolean, val error: String, val workoutCount: Int, val exerciseCount: Int)
data class RestoreResult(val error: String, val sessionsRestored: Int, val setsRestored: Int, val exercisesRestored: Int)

data class CloudRoute(val sessionId: String, val points: List<RoutePointInput>)
data class CloudMergeResult(val ok: Boolean, val sessionsMerged: Int, val savedRoutesJson: String, val deletedRouteIds: List<String>, val routes: List<CloudRoute>)
data class RoutePointInput(val epochMs: Long, val latitude: Double, val longitude: Double, val accuracyM: Float, val altitudeM: Double)
data class RouteSplitInfo(val index: Int, val label: String, val paceText: String)
data class RouteSummaryInfo(
    val meters: Double,
    val movingSeconds: Long,
    val movingTimeText: String,
    val movingPaceText: String,
    val elevationGainM: Int,
    val splits: List<RouteSplitInfo>,
)

/**
 * The REPULSE workout engine for the iPhone and Apple Watch apps, with simple calls for Swift.
 * Workouts are kept in a JSON file; [persist] is called with the new contents after each change.
 */
class RepulseApp(storedJson: String?, private val persist: (String) -> Unit) {
    internal val clock = AppleClock()

    /** Non-empty when storedJson was unreadable — prevents silently overwriting corrupt files. */
    val loadError: String

    internal val sessions: StoredSessions
    internal val catalog: AppleCatalog
    internal val equipment: AppleEquipment
    internal val controller: WorkoutController

    init {
        val trimmed = storedJson?.trim()
        val parsed = if (trimmed.isNullOrEmpty()) {
            loadError = ""
            StoredDb()
        } else {
            val attempt = runCatching { storageJson.decodeFromString(StoredDb.serializer(), trimmed) }
            if (attempt.isSuccess) {
                loadError = ""
                attempt.getOrThrow()
            } else {
                loadError = attempt.exceptionOrNull()?.message ?: "Could not read saved workout data."
                StoredDb()
            }
        }
        sessions = StoredSessions(parsed, persist, persistEnabled = loadError.isEmpty())
        catalog = AppleCatalog(sessions)
        equipment = AppleEquipment(sessions)
        controller = WorkoutController(sessions, catalog, clock)
    }

    /** The Bowflex PR3000: stations, body areas, rods and set logging. */
    val bowflex = BowflexApi(this)

    /** The live workout dashboard: tiles, burn rate, the exercise list and the set list. */
    val dashboard = DashboardApi(this)

    private val insightsEngine = InsightsEngine(this)

    internal fun catalogMap(): Map<ExerciseId, Exercise> = catalog.allExercisesNow().associateBy { it.id }

    // Settings & Body Weight -----------------------------------------------------------------

    private var healthWeightKg: Double? = null
    private var nutriJournalWeightKg: Double? = null

    fun bodyWeightKg(): Double = sessions.settings.bodyWeightKg ?: 0.0
    fun hasManualWeight(): Boolean = sessions.settings.bodyWeightKg != null
    fun healthWeightKg(): Double = healthWeightKg ?: 0.0
    fun journalWeightKg(): Double = nutriJournalWeightKg ?: 0.0
    fun setHealthWeightKg(kg: Double) { healthWeightKg = kg.takeIf { it in 25.0..350.0 } }
    fun setJournalWeightKg(kg: Double) { nutriJournalWeightKg = kg.takeIf { it in 25.0..350.0 } }
    fun effectiveWeightKg(): Double? = sessions.settings.bodyWeightKg ?: nutriJournalWeightKg ?: healthWeightKg
    fun effectiveWeightKgOrZero(): Double = effectiveWeightKg() ?: 0.0

    fun setBodyWeightKg(kg: Double) {
        sessions.settings = sessions.settings.copy(bodyWeightKg = kg.takeIf { it in 25.0..350.0 })
    }

    fun clearBodyWeight() {
        sessions.settings = sessions.settings.copy(bodyWeightKg = null)
    }

    fun defaultRestSec(): Int = sessions.settings.defaultRestSec
    fun setDefaultRestSec(seconds: Int): String? {
        if (seconds !in Limits.MIN_REST_SEC..Limits.MAX_REST_SEC) {
            return "Default rest must be between ${Limits.MIN_REST_SEC} and ${Limits.MAX_REST_SEC} seconds."
        }
        sessions.settings = sessions.settings.copy(defaultRestSec = seconds)
        return null
    }

    fun autoStartRest(): Boolean = sessions.settings.autoStartRest
    fun setAutoStartRest(enabled: Boolean) {
        sessions.settings = sessions.settings.copy(autoStartRest = enabled)
    }

    fun weightUnit(): String = weightUnitEnum().name
    fun weightUnitSymbol(): String = weightUnitEnum().symbol
    internal fun weightUnitEnum(): WeightUnit =
        runCatching { WeightUnit.valueOf(sessions.settings.weightUnit) }.getOrDefault(WeightUnit.LB)

    fun setWeightUnit(unit: String) {
        val parsed = runCatching { WeightUnit.valueOf(unit) }.getOrDefault(WeightUnit.LB)
        sessions.settings = sessions.settings.copy(weightUnit = parsed.name)
    }

    // Insights, Journal & 28 Achievements ----------------------------------------------------

    fun insights(): InsightsSnapshot = insightsEngine.computeInsights()
    fun journal(): JournalSnapshot = insightsEngine.computeJournal(4)
    fun earnedBadges(sessionId: String): List<BadgeItem> = insightsEngine.earnedBy(sessionId)

    fun muscleCoverage(sinceEpochMs: Long): List<SummaryMuscle> =
        insightsEngine.computeInsights().muscleSets7d

    fun summaryBests(): List<SummaryBest> =
        insightsEngine.computeInsights().bests.take(4).map {
            SummaryBest(it.exerciseName, it.valueText, it.unit, it.metric)
        }

    // Active Workout State & Controls --------------------------------------------------------

    /** Reps for the next set (changed with − / +, or by a set rating). Reset when the exercise changes. */
    private var planned: Pair<String, Int>? = null

    internal fun active(): WorkoutSession? = sessions.current.values.firstOrNull { it.isOpen }

    fun startOutdoor(kind: String): Boolean = runBlocking {
        val activity = OutdoorActivity.entries.firstOrNull { it.name.equals(kind, ignoreCase = true) }
            ?: return@runBlocking false
        if (active() != null) return@runBlocking false
        controller.start(activity.title, null, listOf(activity.exerciseId))
        planned = null
        true
    }

    fun finishOutdoor(meters: Double, steps: Int = -1): String? = runBlocking {
        val session = active() ?: return@runBlocking "No workout is open"
        val activity = OutdoorActivity.of(session) ?: return@runBlocking "No outdoor workout is open"
        val activeSec = (ActiveTime.elapsedMs(session.clock, clock) / 1000).coerceIn(1, 86_400)
        val measurement = Measurement(
            durationSec = activeSec.toInt(),
            distance = meters.takeIf { it.isFinite() && it > 0 }?.let { Distance(it, DistanceUnit.METERS) },
        )
        val note = if (activity == OutdoorActivity.WALK && steps > 0) "$steps steps" else null
        (controller.finishTracked(session.id, activity.exerciseId, measurement, note) as? Outcome.Rejected)?.error?.message()
    }

    fun startCustom(): Boolean = runBlocking {
        if (active() != null) return@runBlocking false
        controller.start("Workout", null, emptyList())
        planned = null
        true
    }

    fun choices(): List<ChoiceItem> = listOf(
        ChoiceItem(Seed.Ids.PUSH_UP.value, "Push-ups", ExerciseKind.BODYWEIGHT.name, 3, 10, 30),
        ChoiceItem(Seed.Ids.WALL_PUSH_UP.value, "Wall push-ups", ExerciseKind.BODYWEIGHT.name, 3, 10, 30),
    )

    fun hasActive(): Boolean = active() != null

    /** Starts one exercise with targets; returns false if a workout is already open. */
    fun startExercise(exerciseId: String, sets: Int, reps: Int, restSec: Int): Boolean = runBlocking {
        if (active() != null) return@runBlocking false
        val id = ExerciseId(exerciseId)
        val name = catalog.exerciseById(id)?.name ?: "Workout"
        controller.startWith(name, null, listOf(SessionExercise(id, targetSets = sets, targetReps = reps, restSec = restSec)))
        planned = null
        true
    }

    /** Repeats a finished workout with the same title, routine and exercise targets. */
    fun repeatWorkout(sessionId: String): Boolean = runBlocking {
        if (active() != null) return@runBlocking false
        val old = sessions.current[SessionId(sessionId)] ?: return@runBlocking false
        val exercises = old.exercises.map { it.copy(skipped = false) }
        controller.startWith(old.title, old.routineId, exercises)
        planned = null
        true
    }

    /** Ids of the built-in Bowflex routines. */
    fun fullBodyRoutineId(): String = Seed.Ids.PR3000_ROUTINE.value
    fun eightyRoutineId(): String = Seed.Ids.PR3000_80_ROUTINE.value

    /** Adds an exercise to the open workout and makes it current. */
    fun addExercise(exerciseId: String): String? = command(WorkoutCommand.AddExercise(ExerciseId(exerciseId)))

    fun startRoutine(routineId: String): Boolean = runBlocking {
        if (active() != null) return@runBlocking false
        planned = null
        controller.startRoutine(RoutineId(routineId)) != null
    }

    fun live(): LiveState? {
        val s = active() ?: return null
        val byId = catalogMap()
        val e = s.exercises.getOrNull(s.currentIndex)
        val exObj = e?.let { byId[it.exerciseId] }
        val p = s.progress(s.currentIndex)
        val paused = s.status == SessionStatus.PAUSED
        val elapsed = ActiveTime.elapsedMs(s.clock, clock)
        val left = s.rest?.let { RestPolicy.remainingMs(it, clock) }?.takeIf { it > 0 && !paused }
        val now = clock.now().epochMs()
        val key = "${s.id.value}:${s.currentIndex}"
        val reps = planned?.takeIf { it.first == key }?.second ?: e?.targetReps ?: 10
        val unit = weightUnitEnum()
        val fwVolKg = s.liveSets.sumOf { set ->
            val w = set.measurement.weight ?: return@sumOf 0.0
            val r = set.measurement.reps ?: 0
            w.to(WeightUnit.KG) * r
        }
        val fwText = if (fwVolKg > 0.0) "${formatNumber(fwVolKg / unit.toKg)} ${unit.symbol}" else ""
        return LiveState(
            sessionId = s.id.value,
            title = s.title,
            exerciseName = exObj?.name ?: "Choose exercise",
            exerciseKind = exObj?.kind?.name ?: "",
            usesReps = exObj?.kind?.usesReps ?: false,
            paused = paused,
            elapsedMs = elapsed,
            restLeftMs = left ?: -1,
            restTotalSec = s.rest?.durationSec ?: 0,
            countdown = LiveWorkout.countdown(left) ?: 0,
            setLabel = LiveWorkout.setLabel(s) { byId[it]?.name } ?: "",
            setsDone = p?.done ?: 0,
            setsTarget = p?.target ?: 0,
            plannedReps = reps,
            totalReps = s.liveSets.sumOf { it.measurement.reps ?: 0 },
            clockText = clockText(elapsed),
            restText = left?.let { formatDuration((it + 999) / 1000) } ?: "",
            timerStartEpochMs = now - elapsed,
            restEndEpochMs = left?.let { now + it } ?: 0,
            cardKind = cardKind(s),
            setCount = s.liveSets.size,
            currentExerciseId = e?.exerciseId?.value ?: "",
            usesRods = exObj?.kind == ExerciseKind.ROD_MACHINE,
            exerciseCount = s.exercises.size,
            isOutdoor = OutdoorActivity.of(s) != null,
            freeWeightVolumeText = fwText,
        )
    }

    private fun cardKind(s: WorkoutSession): String = when (OutdoorActivity.of(s)) {
        OutdoorActivity.WALK -> "walk"
        OutdoorActivity.RUN -> "run"
        OutdoorActivity.CYCLE -> "cycle"
        null -> when {
            s.routineId == Seed.Ids.PR3000_ROUTINE || s.routineId == Seed.Ids.PR3000_80_ROUTINE || s.title.contains("Bowflex", true) -> "bowflex"
            s.title == "Push-ups" -> "Push-ups"
            s.title == "Wall push-ups" -> "Wall push-ups"
            else -> "custom"
        }
    }

    fun setPlannedReps(reps: Int) {
        val s = active() ?: return
        planned = "${s.id.value}:${s.currentIndex}" to reps.coerceIn(1, 999)
    }

    /** Ends a rep-only set and starts rest (skipping on the final set). */
    fun endSet(reps: Int): String? = endSetFull(reps, 0.0, weightUnit(), 0, 0.0, "METERS").error.ifEmpty { null }

    /** Ends a set supporting all measurement types (reps, weight, duration, distance) with PR check. */
    fun endSetFull(
        reps: Int,
        weightValue: Double,
        weightUnit: String,
        durationSec: Int,
        distanceValue: Double,
        distanceUnit: String,
    ): RecordResult = runBlocking {
        val s = active() ?: return@runBlocking RecordResult("No workout is open", "")
        val exId = s.currentExerciseId ?: return@runBlocking RecordResult("Choose an exercise first", "")
        val byId = catalogMap()
        val ex = byId[exId] ?: return@runBlocking RecordResult("Unknown exercise", "")
        val measurement = Measurement(
            reps = reps.takeIf { it > 0 },
            weight = weightValue.takeIf { it > 0.0 }?.let {
                Weight(it, runCatching { WeightUnit.valueOf(weightUnit) }.getOrDefault(WeightUnit.LB))
            },
            durationSec = durationSec.takeIf { it > 0 },
            distance = distanceValue.takeIf { it > 0.0 }?.let {
                Distance(it, runCatching { DistanceUnit.valueOf(distanceUnit) }.getOrDefault(DistanceUnit.METERS))
            },
        )
        val earlier = s.setsFor(exId).map { it.measurement }
        val previous = personalBests(sessions.current.values.toList(), byId).firstOrNull { it.exerciseId == exId }
        val o = controller.dispatch(s.id, WorkoutCommand.AddSet(SetId(controller.newSetId()), exId, measurement))
        if (o is Outcome.Rejected) return@runBlocking RecordResult(o.error.message(), "")
        val after = (o as Outcome.Ok).session
        val target = after.progress(after.currentIndex)
        val last = target?.complete == true && after.exercises.drop(after.currentIndex + 1).none { !it.skipped }
        if (!last && sessions.settings.autoStartRest && ex.kind != ExerciseKind.CARDIO) {
            controller.dispatch(s.id, WorkoutCommand.StartRest(after.restSecFor(exId, sessions.settings.defaultRestSec)))
        }
        RecordResult("", recordMessage(ex, measurement, previous, earlier) ?: "")
    }

    /** How the last set felt: EASY, NORMAL or HARD. Applies the suggested reps and returns the message. */
    fun rateLastSet(feel: String): String {
        val s = active() ?: return ""
        val last = s.liveSets.maxByOrNull { it.completedAt.epochMs() } ?: return ""
        val kind = catalog.exerciseById(last.exerciseId)?.kind ?: return ""
        val suggestion = SetCoach.suggest(kind, SetFeel.valueOf(feel), last.measurement)
        suggestion.reps?.let { setPlannedReps(it) }
        return suggestion.message
    }

    fun pause() = command(WorkoutCommand.Pause)
    fun resume() = command(WorkoutCommand.Resume)
    fun skipRest() = command(WorkoutCommand.CancelRest)

    /** Starts a rest for the current exercise (its own rest, else the default). */
    fun startRest(): String? {
        val s = active() ?: return "No workout is open"
        val rest = s.currentExerciseId?.let { s.restSecFor(it, sessions.settings.defaultRestSec) } ?: sessions.settings.defaultRestSec
        return command(WorkoutCommand.StartRest(rest))
    }

    fun extendRest(seconds: Int) = command(WorkoutCommand.ExtendRest(seconds))
    fun finish() = command(WorkoutCommand.Finish)

    /** True once per rest, when it has just ended (for the rest-done buzz). */
    fun takeRestAlert(): Boolean = runBlocking {
        val s = active() ?: return@runBlocking false
        val rest = s.rest ?: return@runBlocking false
        if (s.status != SessionStatus.ACTIVE || !RestPolicy.shouldAlert(rest, clock)) return@runBlocking false
        val o = controller.dispatch(s.id, WorkoutCommand.MarkRestAlerted)
        o is Outcome.Ok && o.changed
    }

    // Heart Rate & Watch Calories ------------------------------------------------------------

    fun recordHeartRate(sessionId: String, bpm: Int, epochMs: Long) {
        sessions.recordHeartRate(sessionId, bpm, epochMs)
    }

    fun heartRateSamples(sessionId: String): List<HeartRatePoint> =
        sessions.heartRateFor(sessionId).map { HeartRatePoint(it.at.epochMs(), it.bpm) }

    fun setMeasuredCalories(sessionId: String, totalKcal: Double) {
        sessions.setMeasuredCalories(sessionId, totalKcal)
    }

    fun measuredCalories(sessionId: String): Double = sessions.measuredCalories[sessionId] ?: 0.0

    // History & Session Details --------------------------------------------------------------

    /**
     * Your training as the AI coach sees it (shared with Android, see core/ai), read fresh for each
     * question. [health] holds extra lines such as today's steps; [screen] says what you're looking at.
     */
    fun aiSnapshot(goal: String, health: List<String>, screen: String?): app.repulse.core.ai.AiSnapshot {
        val exercises = catalogMap()
        val unit = weightUnitEnum()
        val finished = sessions.current.values.filter { it.status == SessionStatus.FINISHED }
        val workouts = finished.map { s ->
            val meters = s.liveSets.sumOf { it.measurement.distance?.inMeters() ?: 0.0 }
            val kcal = insightsEngine.caloriesForSession(s, meters)
            app.repulse.core.ai.AiWorkout.from(s, exercises, unit, kcal?.active, kcal?.measured == true, sessions.heartRateFor(s.id.value).map { it.bpm }, meters)
        }
        val nowMs = app.repulse.core.model.instantNow().epochMs()
        return app.repulse.core.ai.AiSnapshot(
            nowMs = nowMs,
            utcOffsetSec = NSTimeZone.localTimeZone.secondsFromGMTForDate(NSDate()).toInt(),
            platform = "iPhone",
            goal = goal,
            unit = unit,
            bodyWeightKg = effectiveWeightKg(),
            workouts = workouts,
            bests = personalBests(finished, exercises),
            health = health,
            screen = screen,
        )
    }

    fun history(): List<HistoryItem> = sessions.rows(sessions.current.values).mapNotNull { row ->
        val s = sessions.current[row.id] ?: return@mapNotNull null
        val meters = s.liveSets.sumOf { it.measurement.distance?.inMeters() ?: 0.0 }
        val kcal = insightsEngine.caloriesForSession(s, meters)
        val endedMs = s.endedAt?.epochMs() ?: s.startedAt.epochMs()
        val elapsedSec = ((endedMs - s.startedAt.epochMs()) / 1000).coerceAtLeast(s.clock.accumulatedMs / 1000)
        val hrs = sessions.heartRateFor(s.id.value)
        HistoryItem(
            id = s.id.value,
            title = s.title,
            startedAtEpochMs = s.startedAt.epochMs(),
            endedAtEpochMs = endedMs,
            sets = s.liveSets.size,
            reps = s.liveSets.sumOf { it.measurement.reps ?: 0 },
            durationText = formatDuration(s.clock.accumulatedMs / 1000),
            activeSeconds = s.clock.accumulatedMs / 1000,
            elapsedSeconds = elapsedSec,
            activeCalories = kcal?.active ?: -1,
            totalCalories = kcal?.total ?: -1,
            caloriesMeasured = kcal?.measured == true,
            cardKind = cardKind(s),
            meters = meters,
            avgHr = if (hrs.isEmpty()) 0 else hrs.sumOf { it.bpm } / hrs.size,
            maxHr = hrs.maxOfOrNull { it.bpm } ?: 0,
        )
    }

    fun sessionDetail(sessionId: String): SessionDetailInfo? {
        val s = sessions.current[SessionId(sessionId)] ?: return null
        val byId = catalogMap()
        val meters = s.liveSets.sumOf { it.measurement.distance?.inMeters() ?: 0.0 }
        val kcal = insightsEngine.caloriesForSession(s, meters)
        val activeSec = s.clock.accumulatedMs / 1000
        val endedMs = s.endedAt?.epochMs() ?: (s.startedAt.epochMs() + activeSec * 1000)
        val elapsedSec = ((endedMs - s.startedAt.epochMs()) / 1000).coerceAtLeast(activeSec)
        val hrs = sessions.heartRateFor(s.id.value)
        val avgHr = if (hrs.isEmpty()) 0 else hrs.sumOf { it.bpm } / hrs.size
        val maxHr = hrs.maxOfOrNull { it.bpm } ?: 0

        val unit = weightUnitEnum()
        val fwVolKg = s.liveSets.sumOf { set -> (set.measurement.weight?.to(WeightUnit.KG) ?: 0.0) * (set.measurement.reps ?: 0) }
        val bwReps = s.liveSets.filter { byId[it.exerciseId]?.kind == ExerciseKind.BODYWEIGHT }.sumOf { it.measurement.reps ?: 0 }
        val rodSets = s.liveSets.count { it.measurement.rods?.isEmpty == false }
        val totals = buildList {
            add("${s.liveSets.size} sets")
            if (fwVolKg > 0.0) add("free-weight volume ${formatNumber(fwVolKg / unit.toKg)} ${unit.symbol}")
            if (bwReps > 0) add("bodyweight reps $bwReps")
            if (rodSets > 0) add("Power Rod sets $rodSets")
        }.joinToString(" · ")

        val groups = s.liveSets.groupBy { it.exerciseId }.map { (exId, list) ->
            val ex = byId[exId]
            SessionExerciseGroup(
                exerciseId = exId.value,
                exerciseName = ex?.name ?: exId.value,
                kind = ex?.kind?.name ?: ExerciseKind.BODYWEIGHT.name,
                sets = list.mapIndexed { idx, set -> set.toInfo(idx + 1) },
            )
        }

        return SessionDetailInfo(
            id = s.id.value,
            title = s.title,
            startedAtEpochMs = s.startedAt.epochMs(),
            endedAtEpochMs = endedMs,
            startOffsetSec = s.startOffsetSeconds,
            activeSeconds = activeSec,
            elapsedSeconds = elapsedSec,
            activeKcal = kcal?.active ?: -1,
            totalKcal = kcal?.total ?: -1,
            caloriesMeasured = kcal?.measured == true,
            totalsSummary = totals,
            cardKind = cardKind(s),
            outdoorKind = OutdoorActivity.of(s)?.name ?: "",
            meters = meters,
            avgHr = avgHr,
            maxHr = maxHr,
            hrSamples = hrs.map { HeartRatePoint(it.at.epochMs(), it.bpm) },
            groups = groups,
            earnedBadges = insightsEngine.earnedBy(s.id.value),
            records = workoutRecords(s.id.value),
        )
    }

    /** Edits a set in either an active or finished session (immutable revision). */
    fun amendSessionSet(
        sessionId: String,
        setId: String,
        reps: Int,
        weightValue: Double,
        weightUnit: String,
        durationSec: Int,
        distanceValue: Double,
        distanceUnit: String,
        rodIds: List<String>?,
    ): String? = runBlocking {
        val sid = SessionId(sessionId)
        val s = sessions.current[sid] ?: return@runBlocking "Workout not found"
        val old = s.liveSets.firstOrNull { it.id.value == setId } ?: return@runBlocking "That set is gone"
        val rods = if (rodIds != null && old.measurement.rods != null) {
            RodMath.snapshot(bowflex.sel(rodIds), equipment.inventory())
        } else old.measurement.rods
        val m = Measurement(
            reps = reps.takeIf { it > 0 },
            weight = weightValue.takeIf { it > 0.0 }?.let {
                Weight(it, runCatching { WeightUnit.valueOf(weightUnit) }.getOrDefault(WeightUnit.LB))
            },
            rods = rods,
            durationSec = durationSec.takeIf { it > 0 },
            distance = distanceValue.takeIf { it > 0.0 }?.let {
                Distance(it, runCatching { DistanceUnit.valueOf(distanceUnit) }.getOrDefault(DistanceUnit.METERS))
            },
        )
        (controller.dispatch(sid, WorkoutCommand.AmendSet(old.id, m)) as? Outcome.Rejected)?.error?.message()
    }

    fun deleteSessionSet(sessionId: String, setId: String): String? = runBlocking {
        (controller.dispatch(SessionId(sessionId), WorkoutCommand.DeleteSet(SetId(setId))) as? Outcome.Rejected)?.error?.message()
    }

    fun workoutRecords(sessionId: String): List<String> {
        val session = sessions.current[SessionId(sessionId)] ?: return emptyList()
        val byId = catalogMap()
        val previous = personalBests(sessions.current.values.filter { it.startedAt.epochMs() < session.startedAt.epochMs() }, byId)
            .associateBy { it.exerciseId }
        return personalBests(listOf(session), byId)
            .filter { candidate -> previous[candidate.exerciseId]?.let { candidate.value > it.value } == true }
            .map { "${it.exerciseName} · ${formatNumber(it.value)} ${it.unit}" }
    }

    fun deleteWorkout(sessionId: String): String? = runBlocking {
        val err = (controller.dispatch(SessionId(sessionId), WorkoutCommand.DeleteSession) as? Outcome.Rejected)?.error?.message()
        if (err == null) sessions.deleteSessionArtifacts(sessionId)
        err
    }

    fun historySets(sessionId: String): List<String> {
        val s = sessions.current[SessionId(sessionId)] ?: return emptyList()
        val byId = catalogMap()
        return s.liveSets.map { set ->
            "${byId[set.exerciseId]?.name ?: "Exercise"} · ${describe(set.measurement)}"
        }
    }

    // Routines & Exercise Catalog CRUD -------------------------------------------------------

    fun saveRoutine(id: String, name: String, entries: List<RoutineEntryInput>): String? = runBlocking {
        val trimmed = name.trim()
        if (trimmed.isEmpty()) return@runBlocking "Routine name is required."
        if (trimmed.length > 80) return@runBlocking "Routine name is too long."
        val rid = RoutineId(id.ifBlank { "routine.custom.${randomId().take(8)}" })
        val builtIn = id == Seed.Ids.PR3000_ROUTINE.value || id == Seed.Ids.PR3000_80_ROUTINE.value
        val mapped = entries.map {
            RoutineEntry(
                exerciseId = ExerciseId(it.exerciseId),
                targetSets = it.targetSets.takeIf { v -> v > 0 },
                targetReps = it.targetReps.takeIf { v -> v > 0 },
                restSec = it.restSec.takeIf { v -> v > 0 },
            )
        }
        catalog.saveRoutine(Routine(rid, trimmed, mapped, builtIn = builtIn))
        null
    }

    fun archiveRoutine(id: String) = runBlocking {
        catalog.archiveRoutine(RoutineId(id))
    }

    fun saveCustomExercise(name: String, kind: String, station: String): String? = runBlocking {
        val trimmed = name.trim()
        if (trimmed.isEmpty()) return@runBlocking "Exercise name is required."
        if (trimmed.length > 60) return@runBlocking "Exercise name is too long."
        val exKind = runCatching { ExerciseKind.valueOf(kind) }.getOrNull() ?: return@runBlocking "Invalid exercise kind."
        val prStation = if (exKind == ExerciseKind.ROD_MACHINE && station.isNotBlank()) {
            runCatching { Pr3000Station.valueOf(station) }.getOrNull()
        } else null
        val ex = Exercise(
            id = ExerciseId("ex.custom.${randomId().take(8)}"),
            name = trimmed,
            kind = exKind,
            station = prStation,
            builtIn = false,
            archived = false,
        )
        catalog.upsertExercise(ex)
        null
    }

    fun archiveExercise(id: String) {
        catalog.archiveExercise(ExerciseId(id))
    }

    // Backups & Restore (Android-compatible WorkoutBackup + iOS StoredDb) --------------------

    /** Exports Android-compatible WorkoutBackup JSON (interoperable with Pixel & iPhone). */
    fun exportJson(): String = encodeAndroidBackup(
        sessions = sessions.current.values,
        revisions = sessions.revs,
        heartRate = sessions.heartRates,
        measuredCalories = sessions.measuredCalories,
        customExercises = sessions.customExercises.values.toList(),
    )

    fun previewRestore(rawJson: String): RestorePreview {
        val res = runCatching { decodeAnyBackup(rawJson) }
        if (res.isFailure) {
            return RestorePreview(false, res.exceptionOrNull()?.message ?: "Unrecognized backup file.", 0, 0)
        }
        val d = res.getOrThrow()
        val finished = d.sessions.count { it.first.status == SessionStatus.FINISHED }
        return RestorePreview(true, "", finished, d.customExercises.size)
    }

    fun mergeRestore(rawJson: String): RestoreResult {
        val res = runCatching { decodeAnyBackup(rawJson) }
        if (res.isFailure) {
            return RestoreResult(res.exceptionOrNull()?.message ?: "Could not read backup file.", 0, 0, 0)
        }
        val (s, r, e) = sessions.mergeBackup(res.getOrThrow())
        catalog.refresh()
        return RestoreResult("", s, r, e)
    }

    // Standalone Apple Watch -> iPhone Session Sync ------------------------------------------

    fun exportFinishedSessionJson(sessionId: String): String {
        val s = sessions.current[SessionId(sessionId)] ?: return ""
        val revs = sessions.revs.filter { it.sessionId == s.id }.ifEmpty { s.sets }
        val hrs = sessions.heartRates.filter { it.sessionId == sessionId }
        val kcal = sessions.measuredCalories[sessionId]
        return storageJson.encodeToString(
            RemoteWatchPayload(
                session = s.stored(),
                revisions = revs.map { it.stored() },
                heartRate = hrs,
                measuredTotalKcal = kcal,
            ),
        )
    }

    fun mergeRemoteSessionJson(rawJson: String): Boolean {
        val payload = runCatching { storageJson.decodeFromString(RemoteWatchPayload.serializer(), rawJson) }.getOrNull()
            ?: return false
        val ws = payload.session.session()
        val revs = payload.revisions.map { it.entry() }.ifEmpty { ws.sets }
        val decoded = DecodedBackup(
            sessions = listOf(ws to revs),
            heartRate = payload.heartRate,
            measuredCalories = payload.measuredTotalKcal?.let { mapOf(ws.id.value to it) } ?: emptyMap(),
            customExercises = emptyList(),
        )
        sessions.mergeBackup(decoded)
        return true
    }

    // Phone-to-phone sync (Android ↔ iPhone, see CloudSync) ----------------------------------

    /** This iPhone's data for the sync relay. GPS points come from the Swift route files. */
    fun cloudPayloadJson(
        deviceName: String,
        routes: Map<String, List<RoutePointInput>>,
        savedRoutesJson: String,
        deletedRouteIds: List<String>,
        nowMs: Long,
    ): String {
        val finished = sessions.current.values.filter { it.status == SessionStatus.FINISHED || it.status == SessionStatus.DELETED }
        val ids = finished.map { it.id.value }.toSet()
        val snapshot = app.repulse.core.sync.Snapshot(
            sessions = finished.map { it.toSyncDto(sessions.revs) },
            heartRate = sessions.heartRates.filter { it.sessionId in ids }.map { app.repulse.core.sync.HeartRateDto(it.sessionId, it.epochMs, it.bpm) },
            calories = sessions.measuredCalories.filterKeys { it in ids }.map { (sid, kcal) -> app.repulse.core.sync.CaloriesDto(sid, kcal) },
            route = routes.filterKeys { it in ids }.flatMap { (sid, pts) ->
                pts.map { app.repulse.core.sync.RoutePointDto(sid, it.epochMs, it.latitude, it.longitude, it.accuracyM, it.altitudeM.takeIf { a -> a.isFinite() && a > -1000.0 }) }
            },
        )
        return app.repulse.core.sync.CloudSync.encode(
            app.repulse.core.sync.CloudPayload(
                deviceName = deviceName, platform = "iPhone", sentAtMs = nowMs, workouts = snapshot,
                exercises = sessions.customExercises.values.map { it.toSyncDto() },
                savedRoutes = savedRoutesJson, deletedRouteIds = deletedRouteIds,
            ),
        )
    }

    /** Merges another phone's payload (already decrypted). GPS points and saved routes go back to Swift. */
    fun mergeCloudPayload(json: String): CloudMergeResult {
        val p = app.repulse.core.sync.CloudSync.decode(json) ?: return CloudMergeResult(false, 0, "[]", emptyList(), emptyList())
        val decoded = DecodedBackup(
            sessions = p.workouts.sessions.map { it.toWorkoutSession() },
            heartRate = p.workouts.heartRate.map { StoredHeartRate(it.sessionId, it.epochMs, it.bpm) },
            measuredCalories = p.workouts.calories.associate { it.sessionId to it.totalKcal },
            customExercises = p.exercises.mapNotNull { e ->
                runCatching {
                    Exercise(
                        id = ExerciseId(e.id), name = e.name, kind = ExerciseKind.valueOf(e.kind),
                        station = e.station?.let(Pr3000Station::valueOf), stationVerified = e.stationVerified,
                        manualName = e.manualName, stationNote = e.stationNote, builtIn = false, archived = e.archived,
                    )
                }.getOrNull()
            },
        )
        val (merged, _, _) = sessions.mergeBackup(decoded)
        catalog.refresh()
        val routes = p.workouts.route.groupBy { it.sessionId }.map { (sid, pts) ->
            CloudRoute(sid, pts.sortedBy { it.epochMs }.map { RoutePointInput(it.epochMs, it.lat, it.lon, it.acc, it.alt ?: -9999.0) })
        }
        return CloudMergeResult(true, merged, p.savedRoutes, p.deletedRouteIds, routes)
    }

    // Route Statistics & GPX Export ----------------------------------------------------------

    fun routeSummary(points: List<RoutePointInput>, maxMetersPerSecond: Double): RouteSummaryInfo {
        val mapped = points.map {
            RoutePoint(it.epochMs, it.latitude, it.longitude, it.accuracyM, it.altitudeM.takeIf { a -> a.isFinite() && a > -1000.0 })
        }
        val stats = routeStats(mapped, maxMetersPerSecond)
        val paceSec = if (stats.meters > 0 && stats.movingSeconds > 0) (stats.movingSeconds * 1000.0 / stats.meters).toLong() else 0L
        return RouteSummaryInfo(
            meters = stats.meters,
            movingSeconds = stats.movingSeconds,
            movingTimeText = formatDuration(stats.movingSeconds),
            movingPaceText = if (paceSec > 0) formatDuration(paceSec) else "—",
            elevationGainM = stats.elevationGainM?.toInt() ?: -1,
            splits = stats.splits.map { sp ->
                val label = if (sp.partial) "${formatNumber(sp.meters / 1000.0)} km" else "km ${sp.index}"
                RouteSplitInfo(sp.index, label, "${formatDuration(sp.secondsPerKm)} /km")
            },
        )
    }

    fun exportRouteGpx(name: String, points: List<RoutePointInput>): String {
        val mapped = points.map {
            RoutePoint(it.epochMs, it.latitude, it.longitude, it.accuracyM, it.altitudeM.takeIf { a -> a.isFinite() && a > -1000.0 })
        }
        return routeGpx(name, mapped)
    }

    /** Saves a finished outdoor workout's GPS track as a route to follow (null when under 200 m). */
    fun makeSavedRoute(id: String, name: String, cardKind: String, sessionId: String, points: List<RoutePointInput>, nowMs: Long): app.repulse.core.activity.SavedRoute? =
        app.repulse.core.activity.SavedRoutes.fromWorkout(id, name, cardKind.uppercase(), sessionId, points.toRoutePoints(), nowMs)

    /** The time [sessionId] took to complete [route], or null when it didn't complete it. */
    fun routeEffort(route: app.repulse.core.activity.SavedRoute, sessionId: String, points: List<RoutePointInput>): app.repulse.core.activity.RouteEffort? =
        app.repulse.core.activity.SavedRoutes.matchEffort(route, sessionId, points.toRoutePoints())

    private fun List<RoutePointInput>.toRoutePoints() = map {
        RoutePoint(it.epochMs, it.latitude, it.longitude, it.accuracyM, it.altitudeM.takeIf { a -> a.isFinite() && a > -1000.0 })
    }

    internal fun command(c: WorkoutCommand): String? = runBlocking {
        val s = active() ?: return@runBlocking "No workout is open"
        (controller.dispatch(s.id, c) as? Outcome.Rejected)?.error?.message()
    }
}
