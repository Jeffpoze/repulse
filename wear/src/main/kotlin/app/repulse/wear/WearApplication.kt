package app.repulse.wear

import android.app.Application
import app.repulse.core.activity.CardioHost
import app.repulse.core.activity.CardioTracking
import app.repulse.core.activity.OutdoorActivity
import app.repulse.core.activity.REMOTE_OUTDOOR_WALK
import android.content.Context
import android.os.VibrationEffect
import android.os.VibratorManager
import app.repulse.core.database.AndroidWorkoutClock
import app.repulse.core.database.RepulseDatabase
import app.repulse.core.database.RoomCatalogRepository
import app.repulse.core.database.RoomEquipmentRepository
import app.repulse.core.database.MeasuredCaloriesStore
import app.repulse.core.database.RoomHeartRateRepository
import app.repulse.core.database.SyncStore
import app.repulse.core.lansync.WatchSyncClient
import app.repulse.core.model.RoutineId
import app.repulse.core.database.RoomSessionRepository
import app.repulse.core.database.RoomSettingsRepository
import app.repulse.core.database.Seeder
import app.repulse.core.model.Exercise
import app.repulse.core.model.RodInventory
import app.repulse.core.model.RodPreset
import app.repulse.core.model.Routine
import app.repulse.core.model.WorkoutSession
import app.repulse.core.workout.HistoryRow
import app.repulse.core.workout.UserSettings
import app.repulse.core.workout.WorkoutController
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.launch

/** The watch binary's single dependency graph. Its local database works with no phone. */
class WearContainer(context: Context) {
    val database = RepulseDatabase.build(context)
    val clock = AndroidWorkoutClock(context)
    val catalog = RoomCatalogRepository(database)
    val equipment = RoomEquipmentRepository(database)
    val sessions = RoomSessionRepository(database)
    val settings = RoomSettingsRepository(database)
    val controller = WorkoutController(sessions, catalog, clock)
    val scope = CoroutineScope(SupervisorJob() + Dispatchers.Default)

    // Shared, app-lifetime streams so screens never re-subscribe on recomposition.
    val active: StateFlow<WorkoutSession?> = controller.active.stateIn(scope, SharingStarted.Eagerly, null)
    /** GPS routes of outdoor workouts recorded on the watch; synced to the phone when finished. */
    val routes = app.repulse.core.database.RoomRouteRepository(database)
    val cardio = CardioTracking(context.applicationContext, active, controller, clock) { id, point ->
        scope.launch { routes.add(id, listOf(point)) }
        routeFollow.onFix(id, point)
    }
    val exercises: StateFlow<List<Exercise>> = catalog.observeExercises().stateIn(scope, SharingStarted.Eagerly, emptyList())
    val routines: StateFlow<List<Routine>> = catalog.observeRoutines().stateIn(scope, SharingStarted.Eagerly, emptyList())
    val inventory: StateFlow<RodInventory> = equipment.observeInventory().stateIn(scope, SharingStarted.Eagerly, RodInventory(emptyList()))
    val presets: StateFlow<List<RodPreset>> = equipment.observePresets().stateIn(scope, SharingStarted.Eagerly, emptyList())
    val userSettings: StateFlow<UserSettings> = settings.observe().stateIn(scope, SharingStarted.Eagerly, UserSettings())
    val history: StateFlow<List<HistoryRow>> = sessions.observeHistory().stateIn(scope, SharingStarted.Eagerly, emptyList())
    private val appContext = context.applicationContext
    val heartRates = RoomHeartRateRepository(database)
    /** Calories the watch measured; synced to the phone with each finished workout. */
    val measuredCalories = MeasuredCaloriesStore(database)
    val heartRate = HeartRateMonitor(appContext, scope, heartRates) { id, kcal -> measuredCalories.record(id.value, kcal) }
    val syncStore = SyncStore(database)

    /** Home Wi-Fi sync with the paired phone. The phone can start a routine here. */
    /** Wrist rep counting (beta), shared by the watch's workout screens. */
    internal val reps = RepCounting(appContext)

    val sync = WatchSyncClient(
        appContext, syncStore, scope,
        liveReps = { id -> id?.let { reps.countFor(it)?.let { n -> app.repulse.core.sync.LiveRepsDto(id, n) } } },
        liveHeartRate = { id ->
            if (id == null || active.value != null) null else {
                app.repulse.core.model.HeartRate.current(heartRate.last.value, java.time.Instant.now())?.let { bpm ->
                    heartRate.last.value?.let { sample -> app.repulse.core.sync.HeartRateDto(id, sample.at.toEpochMilli(), bpm) }
                }
            }
        },
        liveCalories = { id ->
            if (id == null || active.value != null) null
            else heartRate.calories.value?.takeIf { it.first.value == id }?.let { app.repulse.core.sync.CaloriesDto(id, it.second) }
        },
    ) { routineId ->
        when {
            sessions.active() != null -> "A workout is already running on the watch"
            routineId == REMOTE_OUTDOOR_WALK -> {
                val walk = OutdoorActivity.WALK
                controller.start(walk.title, null, listOf(walk.exerciseId))
                null
            }
            controller.startRoutine(RoutineId(routineId)) == null -> "That routine isn't on the watch yet. Sync first."
            else -> null
        }
    }

    /** The saved route picked on the phone, followed with this watch's GPS. */
    internal val routeFollow by lazy { WearRouteFollow(appContext, scope, sync.followRoute) }

    init {
        scope.launch { Seeder.ensureSeeded(database) }
        routeFollow
        // Body weight from the phone (NutriJournal's or set there by hand). A weight set on the watch still wins.
        scope.launch { syncStore.observeBodyWeight().collect { cardio.setJournalWeight(it) } }
    }

    /** One short buzz per second of the 5-4-3-2-1 before a rest ends (a little longer on 1). */
    fun vibrateTick(n: Int) {
        appContext.getSystemService(VibratorManager::class.java)?.defaultVibrator
            ?.vibrate(VibrationEffect.createOneShot(if (n == 1) 140L else 70L, VibrationEffect.DEFAULT_AMPLITUDE))
    }

    fun vibrateRestDone() {
        appContext.getSystemService(VibratorManager::class.java)?.defaultVibrator
            ?.vibrate(VibrationEffect.createWaveform(longArrayOf(0, 300, 150, 300, 150, 500), -1))
    }
}

class WearApplication : Application(), CardioHost {
    override val cardioTracking: CardioTracking get() = container.cardio
    lateinit var container: WearContainer
        private set

    override fun onCreate() {
        super.onCreate()
        container = WearContainer(this)
    }
}
