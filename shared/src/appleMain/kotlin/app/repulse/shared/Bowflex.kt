package app.repulse.shared

import app.repulse.core.model.BodyArea
import app.repulse.core.model.Exercise
import app.repulse.core.model.ExerciseId
import app.repulse.core.model.ExerciseKind
import app.repulse.core.model.Measurement
import app.repulse.core.model.Muscles
import app.repulse.core.model.PresetResult
import app.repulse.core.model.Pr3000Station
import app.repulse.core.model.RodId
import app.repulse.core.model.RodMath
import app.repulse.core.model.RodSelection
import app.repulse.core.model.Seed
import app.repulse.core.model.SessionStatus
import app.repulse.core.model.SetId
import app.repulse.core.model.Side
import app.repulse.core.model.formatDuration
import app.repulse.core.model.progress
import app.repulse.core.model.restSecFor
import app.repulse.core.workout.ActiveTime
import app.repulse.core.workout.Outcome
import app.repulse.core.workout.SetCoach
import app.repulse.core.workout.SetFeel
import app.repulse.core.workout.WorkoutCommand
import app.repulse.core.workout.bestOf
import app.repulse.core.workout.message
import app.repulse.core.workout.newRecord
import app.repulse.core.workout.personalBests
import kotlinx.coroutines.runBlocking

data class ExerciseInfo(
    val id: String,
    val name: String,
    val kind: String,
    val kindLabel: String,
    /** Pr3000Station name, or "" off the machine. */
    val station: String,
    val stationTitle: String,
    /** 1–5 on the machine, 0 off it. */
    val stationNumber: Int,
    val manualName: String,
    val stationNote: String,
    val stationVerified: Boolean,
    val floorSeated: Boolean,
    val areas: List<String>,
    val muscles: List<String>,
    val usesReps: Boolean,
    val usesRods: Boolean,
    val builtIn: Boolean,
)

data class NamedItem(val key: String, val title: String)

data class RodInfo(val id: String, val side: String, val nominalLb: Int, val label: String, val retired: Boolean = false)

/** An exercise in the open workout, for the exercise chips and "Up next". */
data class SessionItem(
    val index: Int,
    val exerciseId: String,
    val name: String,
    val kind: String,
    val done: Int,
    /** 0 without a target. */
    val target: Int,
    val targetReps: Int,
    val restSec: Int,
    val skipped: Boolean,
    val current: Boolean,
    /** "Set 2 of 3 · target 10 reps" */
    val progressText: String,
    /** "3 sets · 10 reps · rest 0:30" */
    val targetsText: String,
)

data class SessionInfo(val title: String, val statusText: String, val paused: Boolean, val currentExerciseId: String, val items: List<SessionItem>)

data class SetInfo(
    val id: String,
    val number: Int,
    val text: String,
    val revision: Int,
    val reps: Int,
    val rodIds: List<String>,
    val weightValue: Double = 0.0,
    val weightUnit: String = "LB",
    val durationSec: Int = 0,
    val distanceValue: Double = 0.0,
    val distanceUnit: String = "METERS",
)

/** [error] or [message] ("New best! …") are "" when there's nothing to say. */
data class RecordResult(val error: String, val message: String)

/** The next-set suggestion after "How was it?". [reps] is 0 when unchanged; [rodIds] apply only when [hasRods]. */
data class Suggestion(val message: String, val changes: Boolean, val reps: Int, val hasRods: Boolean, val rodIds: List<String>)

data class RodResult(val rodIds: List<String>, val message: String)

data class LastUsed(val summary: String, val rodIds: List<String>, val available: Boolean)

data class RoutineInfo(val id: String, val name: String, val detail: String, val builtIn: Boolean, val exerciseCount: Int)

data class RoutineEntryInfo(val exerciseId: String, val exerciseName: String, val targetSets: Int, val targetReps: Int, val restSec: Int)

data class RoutineDetailInfo(val id: String, val name: String, val builtIn: Boolean, val entries: List<RoutineEntryInfo>)

/** The Bowflex PR3000 screen, as on Android: machine view, body areas, list, rods and sets. */
class BowflexApi internal constructor(private val app: RepulseApp) {
    private fun inv() = app.equipment.inventory()

    fun stations(): List<NamedItem> = Pr3000Station.entries.map { NamedItem(it.name, it.title) }
    fun areas(): List<NamedItem> = BodyArea.entries.map { NamedItem(it.name, it.title) }

    fun exercise(id: String): ExerciseInfo? = app.catalog.exerciseById(ExerciseId(id))?.let(::info)

    fun machineExercises(): List<ExerciseInfo> = app.catalog.activeExercisesNow().filter { it.station != null }.map(::info)

    fun atStation(station: String): List<ExerciseInfo> = machineExercises().filter { it.station == station }

    fun offMachine(): List<ExerciseInfo> = buildList {
        val byId = app.catalogMap()
        addAll(listOfNotNull(byId[Seed.Ids.WALL_PUSH_UP], byId[Seed.Ids.PUSH_UP]))
        addAll(app.active()?.exercises.orEmpty().mapNotNull { byId[it.exerciseId] }.filter { it.station == null })
    }.distinctBy { it.id }.map(::info)

    /** This body area's exercises, machine first, for the scroll wheel. */
    fun inArea(area: String): List<ExerciseInfo> {
        val a = BodyArea.valueOf(area)
        return (machineExercises() + offMachine()).distinctBy { it.id }.filter { e -> a in Muscles.areasOf(ExerciseId(e.id)) }
    }

    fun search(query: String): List<ExerciseInfo> {
        val q = query.trim()
        fun matches(e: ExerciseInfo) = q.isEmpty() || e.name.contains(q, true) || e.manualName.contains(q, true) ||
            (e.id == Seed.Ids.FLOOR_SEATED_ROW.value && "floor row".contains(q, true))
        return (machineExercises() + offMachine()).distinctBy { it.id }.filter(::matches)
    }

    /** Every active exercise (built-in + custom). */
    fun catalog(): List<ExerciseInfo> = app.catalog.activeExercisesNow().map(::info)

    fun routines(): List<RoutineInfo> = app.catalog.allRoutinesNow().map { r ->
        val rest = r.entries.firstOrNull()?.restSec ?: app.defaultRestSec()
        RoutineInfo(
            id = r.id.value,
            name = r.name,
            detail = "${r.entries.size} exercises · $rest s rest",
            builtIn = r.builtIn,
            exerciseCount = r.entries.size,
        )
    }

    fun routineDetail(id: String): RoutineDetailInfo? {
        val r = app.catalog.allRoutinesNow().firstOrNull { it.id.value == id } ?: return null
        val byId = app.catalogMap()
        return RoutineDetailInfo(
            id = r.id.value,
            name = r.name,
            builtIn = r.builtIn,
            entries = r.entries.map { entry ->
                RoutineEntryInfo(
                    exerciseId = entry.exerciseId.value,
                    exerciseName = byId[entry.exerciseId]?.name ?: entry.exerciseId.value,
                    targetSets = entry.targetSets ?: 0,
                    targetReps = entry.targetReps ?: 0,
                    restSec = entry.restSec ?: 0,
                )
            },
        )
    }

    // Rods ---------------------------------------------------------------------------------

    fun rods(side: String): List<RodInfo> {
        val inventory = inv()
        return inventory.active(Side.valueOf(side)).map { RodInfo(it.id.value, it.side.name, it.nominalLb, inventory.label(it), retired = false) }
    }

    /** All rods (active + retired) for the Equipment & settings screen. */
    fun allRods(side: String): List<RodInfo> {
        val inventory = inv()
        val s = Side.valueOf(side)
        return inventory.rods.filter { it.side == s }
            .sortedWith(compareBy({ it.position }, { it.id.value }))
            .map { RodInfo(it.id.value, it.side.name, it.nominalLb, inventory.label(it), retired = it.retired) }
    }

    fun addRod(side: String, nominalLb: Int): String? {
        if (nominalLb !in 1..1000) return "Rod rating must be between 1 and 1000 lb."
        app.equipment.addRod(Side.valueOf(side), nominalLb)
        return null
    }

    fun setRodRetired(rodId: String, retired: Boolean) {
        app.equipment.setRetired(RodId(rodId), retired)
    }

    fun sideTotal(side: String, rodIds: List<String>): Int = RodMath.nominalLb(sel(rodIds), inv(), Side.valueOf(side))

    /** "50 lb + 30 lb" or "No rods selected". */
    fun sideText(side: String, rodIds: List<String>): String {
        val inventory = inv()
        val chosen = RodMath.selected(sel(rodIds), inventory, Side.valueOf(side))
        return if (chosen.isEmpty()) "No rods selected" else chosen.sortedByDescending { it.nominalLb }.joinToString(" + ") { inventory.label(it) }
    }

    fun clearSide(side: String, rodIds: List<String>): List<String> = ids(RodMath.clear(sel(rodIds), inv(), Side.valueOf(side)))

    fun presets(): List<NamedItem> = Seed.presets.map { NamedItem(it.id.value, "${it.name} (${it.describe()})") }

    fun applyPreset(id: String): RodResult {
        val preset = Seed.presets.firstOrNull { it.id.value == id } ?: return RodResult(emptyList(), "Unknown preset")
        return when (val r = RodMath.applyPreset(preset, inv())) {
            is PresetResult.Applied -> RodResult(ids(r.selection), "")
            is PresetResult.Unavailable -> RodResult(emptyList(), "Can't apply “${preset.name}”: missing " + listOfNotNull(
                r.missingLeftLb.takeIf { it.isNotEmpty() }?.let { "left ${it.joinToString(" + ")} lb" },
                r.missingRightLb.takeIf { it.isNotEmpty() }?.let { "right ${it.joinToString(" + ")} lb" },
            ).joinToString(" and ") + " in your active rods.")
        }
    }

    /** Mirror one side onto the other; [RodResult.message] explains a partial mirror. */
    fun mirror(from: String, rodIds: List<String>): RodResult {
        val p = RodMath.mirrorPreview(sel(rodIds), inv(), Side.valueOf(from))
        val dest = p.from.other
        val note = if (p.complete) "" else "Your ${dest.label.lowercase()} side has no free rod for: ${p.missingLb.joinToString(", ") { "$it lb" }}."
        return RodResult(ids(p.result), note)
    }

    fun lastUsed(exerciseId: String): LastUsed? = runBlocking {
        val load = app.sessions.lastRodLoad(ExerciseId(exerciseId))?.takeIf { !it.isEmpty } ?: return@runBlocking null
        val s = RodMath.fromLoad(load, inv())
        LastUsed(load.summary(), s?.let(::ids) ?: emptyList(), s != null)
    }

    // The workout --------------------------------------------------------------------------

    fun session(): SessionInfo? {
        val s = app.active() ?: return null
        val paused = s.status == SessionStatus.PAUSED
        val byId = app.catalogMap()
        return SessionInfo(
            title = s.title,
            statusText = (if (paused) "Paused" else "Active") + " · ${formatDuration(ActiveTime.elapsedMs(s.clock, app.clock) / 1000)} · ${s.liveSets.size} sets",
            paused = paused,
            currentExerciseId = s.currentExerciseId?.value ?: "",
            items = s.exercises.mapIndexed { i, se ->
                val p = s.progress(i)!!
                val rest = se.restSec ?: app.defaultRestSec()
                val ex = byId[se.exerciseId]
                SessionItem(
                    index = i, exerciseId = se.exerciseId.value, name = ex?.name ?: se.exerciseId.value,
                    kind = ex?.kind?.name ?: ExerciseKind.BODYWEIGHT.name,
                    done = p.done, target = p.target ?: 0, targetReps = se.targetReps ?: 0, restSec = rest, skipped = se.skipped,
                    current = i == s.currentIndex,
                    progressText = when {
                        p.target == null -> if (p.done == 0) "No sets yet" else "${p.done} sets done"
                        p.complete -> "All ${p.target} sets done"
                        else -> "Set ${p.next} of ${p.target}"
                    } + (se.targetReps?.let { " · target $it reps" } ?: ""),
                    targetsText = listOfNotNull(se.targetSets?.let { "$it sets" }, se.targetReps?.let { "$it reps" }, "rest ${formatDuration(rest.toLong())}").joinToString(" · "),
                )
            },
        )
    }

    fun startRoutine(id: String): Boolean = app.startRoutine(id)

    /** Picks an exercise; in an open workout it's added (or selected) there too. */
    fun choose(exerciseId: String): String? {
        app.active() ?: return null
        return app.command(WorkoutCommand.AddExercise(ExerciseId(exerciseId)))
    }

    fun selectIndex(index: Int): String? = app.command(WorkoutCommand.SelectExercise(index))
    fun setSkipped(index: Int, skipped: Boolean): String? = app.command(WorkoutCommand.SetSkipped(index, skipped))

    /** Targets for one exercise in this workout; 0 clears sets or reps. */
    fun setTargets(index: Int, sets: Int, reps: Int, restSec: Int): String? =
        app.command(WorkoutCommand.SetTargets(index, sets.takeIf { it > 0 }, reps.takeIf { it > 0 }, restSec))

    /** Ends a set of [exerciseId] with [reps] and, on the machine, [rodIds]. Starts the workout if none is open. */
    fun record(exerciseId: String, reps: Int, rodIds: List<String>): RecordResult = runBlocking {
        val byId = app.catalogMap()
        val e = byId[ExerciseId(exerciseId)] ?: return@runBlocking RecordResult("Choose an exercise first.", "")
        val inventory = inv()
        val rods = if (e.kind == ExerciseKind.ROD_MACHINE) {
            val invalid = RodMath.invalid(sel(rodIds), inventory)
            if (invalid.isNotEmpty()) return@runBlocking RecordResult("Some selected rods were retired. Check your selection.", "")
            RodMath.snapshot(sel(rodIds), inventory)
        } else null
        val m = Measurement(reps = reps.takeIf { it > 0 }, rods = rods)
        val session = app.active() ?: app.controller.start("Bowflex PR3000", null, listOf(e.id))
        val earlier = session.setsFor(e.id).map { it.measurement }
        val previous = personalBests(app.sessions.current.values.toList(), byId).firstOrNull { it.exerciseId == e.id }
        val o = app.controller.dispatch(session.id, WorkoutCommand.AddSet(SetId(app.controller.newSetId()), e.id, m))
        if (o is Outcome.Rejected) return@runBlocking RecordResult(o.error.message(), "")
        val after = (o as Outcome.Ok).session
        val target = after.progress(after.currentIndex)
        val last = target?.complete == true && after.exercises.drop(after.currentIndex + 1).none { !it.skipped }
        if (!last && app.autoStartRest()) {
            app.controller.dispatch(session.id, WorkoutCommand.StartRest(after.restSecFor(e.id, app.defaultRestSec())))
        }
        RecordResult("", recordMessage(e, m, previous, earlier) ?: "")
    }

    /** What to do next after a set felt [feel] (EASY, NORMAL, HARD). */
    fun suggest(exerciseId: String, reps: Int, rodIds: List<String>, feel: String): Suggestion {
        val e = app.catalog.exerciseById(ExerciseId(exerciseId)) ?: return Suggestion("", false, 0, false, emptyList())
        val inventory = inv()
        val m = Measurement(reps = reps.takeIf { it > 0 }, rods = if (e.kind == ExerciseKind.ROD_MACHINE) RodMath.snapshot(sel(rodIds), inventory) else null)
        val s = SetCoach.suggest(e.kind, SetFeel.valueOf(feel), m, inventory.takeIf { e.kind == ExerciseKind.ROD_MACHINE }, sel(rodIds).takeIf { e.kind == ExerciseKind.ROD_MACHINE })
        return Suggestion(s.message, s.changes, s.reps ?: 0, s.rods != null, s.rods?.let(::ids) ?: emptyList())
    }

    fun sets(exerciseId: String): List<SetInfo> {
        val s = app.active() ?: return emptyList()
        return s.setsFor(ExerciseId(exerciseId)).mapIndexed { i, set -> set.toInfo(i + 1) }
    }

    /** Corrects a set's reps (and rods when [rodIds] is not null). */
    fun amend(setId: String, reps: Int, rodIds: List<String>?): String? {
        val s = app.active() ?: return "No workout is open"
        val old = s.liveSets.firstOrNull { it.id.value == setId } ?: return "That set is gone"
        val rods = if (rodIds != null && old.measurement.rods != null) RodMath.snapshot(sel(rodIds), inv()) else old.measurement.rods
        return app.command(WorkoutCommand.AmendSet(old.id, old.measurement.copy(reps = reps.takeIf { it > 0 }, rods = rods)))
    }

    fun delete(setId: String): String? = app.command(WorkoutCommand.DeleteSet(SetId(setId)))

    internal fun sel(ids: List<String>) = RodSelection(ids.map(::RodId).toSet())
    private fun ids(s: RodSelection) = s.rodIds.map { it.value }

    internal fun info(e: Exercise) = ExerciseInfo(
        id = e.id.value, name = e.name, kind = e.kind.name,
        kindLabel = if (e.kind == ExerciseKind.ROD_MACHINE && e.station != null) "PR3000 · ${e.station!!.title}" else e.kind.title,
        station = e.station?.name ?: "", stationTitle = e.station?.title ?: "", stationNumber = e.station?.let { it.ordinal + 1 } ?: 0,
        manualName = e.manualName ?: "", stationNote = e.stationNote ?: "", stationVerified = e.stationVerified,
        floorSeated = e.id == Seed.Ids.FLOOR_SEATED_ROW,
        areas = Muscles.areasOf(e.id).map { it.title }, muscles = Muscles.of(e.id).map { it.title },
        usesReps = e.kind.usesReps, usesRods = e.kind == ExerciseKind.ROD_MACHINE,
        builtIn = e.builtIn,
    )
}

internal fun app.repulse.core.model.SetEntry.toInfo(number: Int) = SetInfo(
    id = id.value,
    number = number,
    text = describe(measurement),
    revision = revision,
    reps = measurement.reps ?: 0,
    rodIds = measurement.rods?.picks?.map { it.rodId.value } ?: emptyList(),
    weightValue = measurement.weight?.value ?: 0.0,
    weightUnit = measurement.weight?.unit?.name ?: "LB",
    durationSec = measurement.durationSec ?: 0,
    distanceValue = measurement.distance?.value ?: 0.0,
    distanceUnit = measurement.distance?.unit?.name ?: "METERS",
)

/** "10 reps · L 50 + 30 · R 50 + 30 lb nominal", as on Android. */
internal fun describe(m: Measurement): String = listOfNotNull(
    m.reps?.let { "$it reps" },
    m.weight?.let { "${trim(it.value)} ${it.unit.symbol}" },
    m.rods?.summary(),
    m.durationSec?.let { formatDuration(it.toLong()) },
    m.distance?.let { "${trim(it.value)} ${it.unit.symbol}" },
).joinToString(" · ")

internal fun trim(v: Double) = if (v % 1.0 == 0.0) v.toLong().toString() else (kotlin.math.floor(v * 100 + 0.5) / 100).toString()

/** "New best! Chest press: 180 lb (was 160)" when this set beats your best; null otherwise. */
internal fun recordMessage(e: Exercise, m: Measurement, previous: app.repulse.core.workout.PersonalBest?, earlier: List<Measurement>): String? {
    val now = app.repulse.core.model.instantNow()
    val record = newRecord(bestOf(e, m, now), previous, earlier.mapNotNull { bestOf(e, it, now) }) ?: return null
    val unit = if (e.kind == ExerciseKind.BODYWEIGHT) "reps" else record.unit
    return "New best! ${e.name}: ${trim(record.value)} $unit (was ${trim(previous!!.value)})"
}
