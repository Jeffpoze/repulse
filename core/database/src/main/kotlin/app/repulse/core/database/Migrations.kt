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

val ALL_MIGRATIONS = arrayOf(MIGRATION_1_2)
