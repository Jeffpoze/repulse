package app.repulse.core.database

import android.content.Context
import androidx.room.Database
import androidx.room.Room
import androidx.room.RoomDatabase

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
        HeartRateSampleEntity::class,
    ],
    version = 3,
    exportSchema = true,
)
abstract class RepulseDatabase : RoomDatabase() {
    abstract fun catalogDao(): CatalogDao
    abstract fun equipmentDao(): EquipmentDao
    abstract fun sessionDao(): SessionDao
    abstract fun kvDao(): KvDao
    abstract fun heartRateDao(): HeartRateDao
    abstract fun syncDao(): SyncDao

    companion object {
        const val NAME = "repulse.db"

        fun build(context: Context): RepulseDatabase =
            Room.databaseBuilder(context.applicationContext, RepulseDatabase::class.java, NAME)
                .addMigrations(*ALL_MIGRATIONS)
                .build()

        fun inMemory(context: Context): RepulseDatabase =
            Room.inMemoryDatabaseBuilder(context.applicationContext, RepulseDatabase::class.java).build()
    }
}
