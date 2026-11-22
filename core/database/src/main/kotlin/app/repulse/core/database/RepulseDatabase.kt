package app.repulse.core.database

import android.content.Context
import androidx.room.Database
import androidx.room.Room
import androidx.room.RoomDatabase
import androidx.sqlite.db.SupportSQLiteDatabase

@Database(
    entities = [
        ExerciseEntity::class,
        RoutineEntity::class,
        RoutineEntryEntity::class,
        RodEntity::class,
        RodPresetEntity::class,
        SessionEntity::class,
        SessionExerciseEntity::class,
        SetRevisionEntity::class,
        KvEntity::class,
        JournalOutboxRow::class,
        HeartRateSampleEntity::class,
        RoutePointEntity::class,
    ],
    version = 5,
    exportSchema = true,
)
abstract class RepulseDatabase : RoomDatabase() {
    abstract fun catalogDao(): CatalogDao
    abstract fun equipmentDao(): EquipmentDao
    abstract fun sessionDao(): SessionDao
    abstract fun kvDao(): KvDao
    abstract fun heartRateDao(): HeartRateDao
    abstract fun routeDao(): RouteDao
    abstract fun syncDao(): SyncDao
    abstract fun journalOutboxDao(): JournalOutboxDao

    companion object {
        private val journalCallback = object : Callback() {
            override fun onCreate(db: SupportSQLiteDatabase) = createJournalTriggers(db)
        }

        const val NAME = "repulse.db"

        fun build(context: Context): RepulseDatabase =
            Room.databaseBuilder(context.applicationContext, RepulseDatabase::class.java, NAME)
                .addMigrations(*ALL_MIGRATIONS)
                .addCallback(journalCallback)
                .build()

        fun inMemory(context: Context): RepulseDatabase =
            Room.inMemoryDatabaseBuilder(context.applicationContext, RepulseDatabase::class.java).addCallback(journalCallback).build()
    }
}
