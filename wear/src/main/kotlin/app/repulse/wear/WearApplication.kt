package app.repulse.wear

import android.app.Application
import android.content.Context
import android.os.VibrationEffect
import android.os.VibratorManager
import app.repulse.core.database.AndroidWorkoutClock
import app.repulse.core.database.RepulseDatabase
import app.repulse.core.database.RoomCatalogRepository
import app.repulse.core.database.RoomEquipmentRepository
import app.repulse.core.database.RoomSessionRepository
import app.repulse.core.database.RoomSettingsRepository
import app.repulse.core.database.Seeder
import app.repulse.core.workout.WorkoutController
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
    private val appContext = context.applicationContext

    init {
        scope.launch { Seeder.ensureSeeded(database) }
    }

    fun vibrateRestDone() {
        appContext.getSystemService(VibratorManager::class.java)?.defaultVibrator
            ?.vibrate(VibrationEffect.createWaveform(longArrayOf(0, 300, 150, 300, 150, 500), -1))
    }
}

class WearApplication : Application() {
    lateinit var container: WearContainer
        private set

    override fun onCreate() {
        super.onCreate()
        container = WearContainer(this)
    }
}
