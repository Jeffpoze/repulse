package app.repulse.mobile

import android.app.Application
import android.content.Context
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

/** The phone binary's single dependency graph. */
class AppContainer(context: Context) {
    val database = RepulseDatabase.build(context)
    val clock = AndroidWorkoutClock(context)
    val catalog = RoomCatalogRepository(database)
    val equipment = RoomEquipmentRepository(database)
    val sessions = RoomSessionRepository(database)
    val settings = RoomSettingsRepository(database)
    val controller = WorkoutController(sessions, catalog, clock)
    val scope = CoroutineScope(SupervisorJob() + Dispatchers.Default)

    init {
        scope.launch { Seeder.ensureSeeded(database) }
    }
}

class RepulseApplication : Application() {
    lateinit var container: AppContainer
        private set

    override fun onCreate() {
        super.onCreate()
        container = AppContainer(this)
    }
}
