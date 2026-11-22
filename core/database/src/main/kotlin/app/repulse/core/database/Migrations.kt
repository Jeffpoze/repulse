package app.repulse.core.database

import androidx.room.migration.Migration
import androidx.sqlite.db.SupportSQLiteDatabase

/** v1 → v2: adds heart-rate samples. Existing data is untouched. */
val MIGRATION_1_2 = object : Migration(1, 2) {
    override fun migrate(db: SupportSQLiteDatabase) {
        db.execSQL(
            "CREATE TABLE IF NOT EXISTS `heart_rate_sample` (`sessionId` TEXT NOT NULL, `epochMs` INTEGER NOT NULL, " +
                "`bpm` INTEGER NOT NULL, PRIMARY KEY(`sessionId`, `epochMs`))",
        )
    }
}

/** v2 → v3: per-exercise targets (sets, reps, rest) in a workout. Existing rows get no targets. */
val MIGRATION_2_3 = object : Migration(2, 3) {
    override fun migrate(db: SupportSQLiteDatabase) {
        db.execSQL("ALTER TABLE `session_exercise` ADD COLUMN `targetSets` INTEGER")
        db.execSQL("ALTER TABLE `session_exercise` ADD COLUMN `targetReps` INTEGER")
        db.execSQL("ALTER TABLE `session_exercise` ADD COLUMN `restSec` INTEGER")
    }
}

val MIGRATION_3_4 = object : Migration(3, 4) {
    override fun migrate(db: SupportSQLiteDatabase) {
        db.execSQL("CREATE TABLE IF NOT EXISTS nj_outbox (sessionId TEXT NOT NULL PRIMARY KEY, updated INTEGER NOT NULL, pending INTEGER NOT NULL, suppressed INTEGER NOT NULL, wire TEXT)")
        createJournalTriggers(db)
    }
}

/** v4 → v5: GPS route points for outdoor workouts. Existing data is untouched. */
val MIGRATION_4_5 = object : Migration(4, 5) {
    override fun migrate(db: SupportSQLiteDatabase) {
        db.execSQL(
            "CREATE TABLE IF NOT EXISTS `route_point` (`sessionId` TEXT NOT NULL, `epochMs` INTEGER NOT NULL, " +
                "`latitude` REAL NOT NULL, `longitude` REAL NOT NULL, `accuracyM` REAL NOT NULL, `altitudeM` REAL, " +
                "PRIMARY KEY(`sessionId`, `epochMs`))",
        )
    }
}

val ALL_MIGRATIONS = arrayOf(MIGRATION_1_2, MIGRATION_2_3, MIGRATION_3_4, MIGRATION_4_5)
