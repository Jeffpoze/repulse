package app.repulse.mobile

import android.app.Application
import app.repulse.core.database.JournalStore
import app.repulse.core.activity.CardioHost
import app.repulse.core.activity.CardioTracking
import android.content.Context
import app.repulse.core.database.AndroidWorkoutClock
import app.repulse.core.database.RepulseDatabase
import app.repulse.core.database.RoomCatalogRepository
import app.repulse.core.database.RoomEquipmentRepository
import app.repulse.core.database.RoomSessionRepository
import app.repulse.core.database.RoomSettingsRepository
import app.repulse.core.database.RoomHeartRateRepository
import app.repulse.core.database.MeasuredCaloriesStore
import app.repulse.core.database.Seeder
import app.repulse.core.database.SyncStore
import app.repulse.core.lansync.PhoneSyncServer
import app.repulse.core.model.Exercise
import app.repulse.core.model.RodInventory
import app.repulse.core.model.RodPreset
import app.repulse.core.model.Routine
import app.repulse.core.model.WorkoutSession
import app.repulse.core.workout.HistoryRow
import app.repulse.core.workout.UserSettings
import app.repulse.core.workout.WorkoutController
import app.repulse.core.workout.message
import app.repulse.core.workout.Insights
import app.repulse.mobile.ui.caloriesFor
import app.repulse.mobile.ui.journalWorkout
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.collect
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.mapLatest
import java.time.Duration
import java.time.Instant
import java.time.ZoneId
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.launch

/** The phone binary's single dependency graph. */
class AppContainer(context: Context) {
    val database = RepulseDatabase.build(context)
    val clock = AndroidWorkoutClock(context)
    val catalog = RoomCatalogRepository(database)
    val equipment = RoomEquipmentRepository(database)
    val sessions = RoomSessionRepository(database)
    val settings = RoomSettingsRepository(database)
    val controller = WorkoutController(sessions, catalog, clock)
    private val appContext = context.applicationContext
    val heartRates = RoomHeartRateRepository(database)
    val syncStore = SyncStore(database)
    /** Calories the watch measured, for watch workouts and for phone workouts it tracked. */
    val measuredCalories = MeasuredCaloriesStore(database)
    internal val backups = WorkoutBackups(appContext, syncStore)
    /** Home Wi-Fi sync with the paired watch (local network only). */
    val lastPhoneHeartRate = kotlinx.coroutines.flow.MutableStateFlow<Pair<String, app.repulse.core.model.HeartRateSample>?>(null)
    /** Reps the watch is counting for the phone's live workout: (session id, reps). */
    val lastPhoneReps = kotlinx.coroutines.flow.MutableStateFlow<Pair<String, Int>?>(null)
    val sync by lazy {
        PhoneSyncServer(
            appContext, syncStore, scope,
            // Shared while running or paused, so the watch can still resume or end it.
            liveWorkout = { active.value?.takeIf { it.isOpen }?.id?.value },
            liveTitle = { active.value?.takeIf { it.isOpen }?.title },
            followRoute = { routeLibrary.following.value?.let { app.repulse.core.activity.SavedRoutes.toJson(listOf(it)) } ?: "" },
            livePaused = { active.value?.status == app.repulse.core.model.SessionStatus.PAUSED },
            onControl = { id, action ->
                val s = active.value
                if (s == null || s.id.value != id) "That workout isn't running on the phone"
                else when (action) {
                    app.repulse.core.sync.ControlWorkout.PAUSE -> controller.dispatch(s.id, app.repulse.core.workout.WorkoutCommand.Pause).rejection()
                    app.repulse.core.sync.ControlWorkout.RESUME -> controller.dispatch(s.id, app.repulse.core.workout.WorkoutCommand.Resume).rejection()
                    app.repulse.core.sync.ControlWorkout.FINISH -> { cardio.finish(s); null }
                    else -> "Unknown command"
                }
            },
            onLiveHeartRate = { point ->
                val session = active.value
                val now = System.currentTimeMillis()
                if (session != null && session.id.value == point.sessionId &&
                    point.epochMs in maxOf(session.startedAt.toEpochMilli(), now - 15_000)..(now + 2_000)
                ) {
                    val sample = app.repulse.core.model.HeartRateSample(Instant.ofEpochMilli(point.epochMs), point.bpm)
                    val old = lastPhoneHeartRate.value
                    if (old == null || old.first != point.sessionId || sample.at > old.second.at) {
                        heartRates.add(session.id, listOf(sample))
                        lastPhoneHeartRate.value = session.id.value to sample
                    }
                }
            },
            onLiveReps = { r -> lastPhoneReps.value = r.sessionId to r.reps },
            liveTimer = {
                active.value?.takeIf { it.isOpen }?.let { s ->
                    val rest = s.rest
                    val left = rest?.let { app.repulse.core.workout.RestPolicy.remainingMs(it, clock) }?.takeIf { it > 0 }
                    val names = exercises.value.associate { it.id to it.name }
                    PhoneSyncServer.LiveTimer(
                        elapsedMs = app.repulse.core.workout.ActiveTime.elapsedMs(s.clock, clock),
                        restEndMs = left?.let { System.currentTimeMillis() + it },
                        restSec = rest?.durationSec?.takeIf { left != null },
                        set = app.repulse.core.workout.LiveWorkout.setLabel(s) { names[it] },
                    )
                }
            },
            onLiveCalories = { kcal ->
                val session = active.value
                if (session != null && session.id.value == kcal.sessionId) measuredCalories.record(kcal.sessionId, kcal.totalKcal)
            },
        )
    }
    val scope = CoroutineScope(SupervisorJob() + Dispatchers.Default)

    // Shared, app-lifetime streams so screens never re-subscribe on recomposition.
    val active: StateFlow<WorkoutSession?> = controller.active.stateIn(scope, SharingStarted.Eagerly, null)
    /** GPS routes of outdoor workouts (recorded here or synced from the watch). */
    val routes = app.repulse.core.database.RoomRouteRepository(database)
    val cardio = CardioTracking(appContext, active, controller, clock) { id, point ->
        scope.launch { routes.add(id, listOf(point)) }
        routeLibrary.onFix(id, point)
    }

    /** Saved routes you can follow, with off-route alerts and route bests. */
    internal val routeLibrary by lazy { RouteLibrary(appContext, this) }
    private val journalStore = JournalStore(database)
    internal val journal = NutriJournalSync(appContext, journalStore, sessions, heartRates, cardio, measuredCalories)
    val exercises: StateFlow<List<Exercise>> = catalog.observeExercises().stateIn(scope, SharingStarted.Eagerly, emptyList())
    val routines: StateFlow<List<Routine>> = catalog.observeRoutines().stateIn(scope, SharingStarted.Eagerly, emptyList())
    val inventory: StateFlow<RodInventory> = equipment.observeInventory().stateIn(scope, SharingStarted.Eagerly, RodInventory(emptyList()))
    val presets: StateFlow<List<RodPreset>> = equipment.observePresets().stateIn(scope, SharingStarted.Eagerly, emptyList())
    val userSettings: StateFlow<UserSettings> = settings.observe().stateIn(scope, SharingStarted.Eagerly, UserSettings())
    val history: StateFlow<List<HistoryRow>> = sessions.observeHistory().stateIn(scope, SharingStarted.Eagerly, emptyList())

    /** Home-screen stats, recomputed from the last ~13 months whenever history or the catalog changes. */
    @OptIn(ExperimentalCoroutinesApi::class)
    val insights: StateFlow<Insights?> = combine(history, exercises) { _, list -> list }
        .mapLatest { list ->
            val now = Instant.now()
            Insights.compute(sessions.finishedSince(now.minus(Duration.ofDays(400))), list.associateBy { it.id }, now, ZoneId.systemDefault())
        }
        .stateIn(scope, SharingStarted.Eagerly, null)

    /** Every finished workout as the journal and badges see it (with the calories NutriJournal counts). */
    @OptIn(ExperimentalCoroutinesApi::class)
    val journalWorkouts: StateFlow<List<app.repulse.core.activity.JournalWorkout>?> = combine(history, exercises, cardio.weight) { _, list, kg -> list to kg }
        .mapLatest { (list, kg) ->
            val byId = list.associateBy { it.id }
            sessions.finishedSince(Instant.EPOCH).map { journalWorkout(it, byId, kg) }
        }
        .stateIn(scope, SharingStarted.Eagerly, null)

    /** Progress journal: latest workout, weekly calories and records. */
    val trainingJournal: StateFlow<app.repulse.core.activity.Journal?> = journalWorkouts
        .map { list -> list?.let { app.repulse.core.activity.Journal.compute(it, Instant.now(), ZoneId.systemDefault()) } }
        .stateIn(scope, SharingStarted.Eagerly, null)

    /** The badge catalog with what you've earned, using the same weekly goals as the Summary rings. */
    val achievements: StateFlow<List<app.repulse.core.activity.Achievement>?> = journalWorkouts
        .map { list ->
            list?.let {
                app.repulse.core.activity.Achievements.evaluate(it, ZoneId.systemDefault(), app.repulse.mobile.ui.WEEKLY_WORKOUT_GOAL, app.repulse.mobile.ui.WEEKLY_MINUTE_GOAL)
            }
        }
        .stateIn(scope, SharingStarted.Eagerly, null)

    /** Optional: finished workouts to Health Connect (and from there Samsung Health, Google Fit). */
    internal val healthConnect = HealthConnectExport(appContext)

    /** The AI coach behind the floating button (Gemini or ChatGPT with your own key). */
    internal val ai by lazy { AiAssistant(appContext, this) }

    /** Encrypted sync with your other phones (Android or iPhone). */
    internal val phoneSync by lazy { PhoneSync(appContext, this) }

    /** Sends [list] to Health Connect when it's turned on; returns how many were written. */
    suspend fun sendToHealthConnect(list: List<WorkoutSession>): Int {
        val weight = cardio.weight.value
        return healthConnect.export(list) { s ->
            val hr = heartRates.observeSamples(s.id).first().map { Instant.ofEpochMilli(it.epochMs) to it.bpm }
            val kcal = caloriesFor(s, weight)
            HealthConnectExport.Details(
                activeKcal = kcal?.active,
                meters = cardio.distanceFor(s),
                heartRate = hr,
                route = routes.points(s.id),
                fromWatch = kcal?.measured == true || hr.isNotEmpty(),
            )
        }
    }

    /** Badges a just-finished workout earned (here or synced from the watch), for the celebration. */
    val celebration = kotlinx.coroutines.flow.MutableStateFlow<List<app.repulse.core.activity.Achievement>>(emptyList())

    /** Lets other screens open a Progress tab (e.g. Summary's "Show all" opens Achievements). */
    val progressTabRequest = kotlinx.coroutines.flow.MutableStateFlow<String?>(null)

    init {
        scope.launch { Seeder.ensureSeeded(database) }
        // Stop following a route when the outdoor workout that used it ends.
        scope.launch {
            var hadWorkout = false
            active.collect { s ->
                if (s == null && hadWorkout) {
                    routeLibrary.workoutEnded()
                    phoneSync.syncSoon(5_000)
                }
                hadWorkout = s != null
            }
        }
        // Celebrate badges earned by a workout that wasn't there before (not on the first load).
        scope.launch {
            var known: Set<app.repulse.core.model.SessionId>? = null
            achievements.collect { list ->
                val workouts = journalWorkouts.value ?: return@collect
                if (list == null) return@collect
                val ids = workouts.map { it.id }.toSet()
                val previous = known
                known = ids
                if (previous == null) return@collect
                val added = workouts.filter { it.id !in previous }
                // New finished workouts (here or from the watch) go to Health Connect when it's on.
                if (added.isNotEmpty()) launch { sendToHealthConnect(added.mapNotNull { sessions.session(it.id) }) }
                val fresh = added.maxByOrNull { it.startedAt } ?: return@collect
                val earned = app.repulse.core.activity.Achievements.earnedBy(list, fresh.id)
                if (earned.isNotEmpty()) celebration.value = earned
            }
        }
        // The watch uses the same body weight for its calorie numbers.
        scope.launch { cardio.weight.collect { syncStore.shareBodyWeight(it) } }
        // Stay reachable by the watch while a workout is open, even with the screen off.
        scope.launch {
            active.map { s -> s?.takeIf { it.isOpen }?.title }.distinctUntilChanged()
                .collect { title ->
                    WorkoutSyncService.update(appContext, title)
                    // Have the watch connect and follow along, even if REPULSE isn't open on it.
                    if (title != null) launch(Dispatchers.IO) { app.repulse.core.lansync.WearLink.wakeWatch(appContext, title) }
                }
        }
        scope.launch {
            sessions.observeHistory().collect {
                backups.save()
            }
        }
        scope.launch {
            journal.initialize()
            var previous = emptyMap<String, Long>()
            journalStore.outbox.observePending().collect { rows ->
                val pending = rows.associate { it.sessionId to it.updated }
                if (pending.any { (id, revision) -> previous[id] != revision }) journal.enqueue()
                previous = pending
            }
        }
        sync.start()
    }
}

class RepulseApplication : Application(), CardioHost {
    override val cardioTracking: CardioTracking get() = container.cardio
    lateinit var container: AppContainer
        private set

    override fun onCreate() {
        super.onCreate()
        container = AppContainer(this)
    }
}

private fun app.repulse.core.workout.Outcome.rejection(): String? =
    (this as? app.repulse.core.workout.Outcome.Rejected)?.error?.message()
