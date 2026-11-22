package app.repulse.core.database

import androidx.room.Dao
import androidx.room.Entity
import androidx.room.PrimaryKey
import androidx.room.Query
import androidx.sqlite.db.SupportSQLiteDatabase
import kotlinx.coroutines.flow.Flow

@Entity(tableName = "nj_outbox")
data class JournalOutboxRow(
    @PrimaryKey val sessionId: String,
    val updated: Long,
    val pending: Boolean,
    val suppressed: Boolean,
    val wire: String? = null,
)

@Dao
interface JournalOutboxDao {
    @Query("SELECT * FROM nj_outbox WHERE pending = 1 AND suppressed = 0 ORDER BY updated, sessionId")
    fun observePending(): Flow<List<JournalOutboxRow>>

    @Query("SELECT * FROM nj_outbox WHERE pending = 1 AND suppressed = 0 ORDER BY updated, sessionId LIMIT 100")
    suspend fun pending(): List<JournalOutboxRow>

    @Query("UPDATE nj_outbox SET pending = 0 WHERE sessionId = :id AND updated = :updated")
    suspend fun acknowledge(id: String, updated: Long)

    @Query("UPDATE nj_outbox SET wire = :wire WHERE sessionId = :id AND updated = :updated AND pending = 1 AND suppressed = 0")
    suspend fun retain(id: String, updated: Long, wire: String): Int

    @Query("INSERT INTO nj_outbox(sessionId, updated, pending, suppressed) VALUES (:id, :updated, 0, 1) ON CONFLICT(sessionId) DO UPDATE SET suppressed = 1, pending = 0, updated = MAX(nj_outbox.updated, excluded.updated), wire = NULL")
    suspend fun suppress(id: String, updated: Long)

    /** Sends a finished workout to NutriJournal again, e.g. after the watch's calories arrive. */
    @Query("UPDATE nj_outbox SET updated = updated + 1, wire = NULL, pending = CASE WHEN suppressed = 0 THEN 1 ELSE 0 END WHERE sessionId = :id")
    suspend fun requeue(id: String)

    @Query("DELETE FROM nj_outbox")
    suspend fun clear()

    @Query("INSERT OR IGNORE INTO nj_outbox (sessionId, updated, pending, suppressed) SELECT id, :updated, 1, 0 FROM session WHERE status = 'FINISHED' AND endedAtMs IS NOT NULL")
    suspend fun seed(updated: Long)

    @Query("SELECT COUNT(*) FROM session WHERE id = :id")
    suspend fun owns(id: String): Int
}

internal fun createJournalTriggers(db: SupportSQLiteDatabase) {
    for (event in listOf("INSERT", "UPDATE")) {
        db.execSQL(
            """
            CREATE TRIGGER IF NOT EXISTS nj_session_${event.lowercase()}
            AFTER $event ON session
            WHEN (NEW.status = 'FINISHED' AND NEW.endedAtMs IS NOT NULL)
              OR (NEW.status = 'DELETED' AND EXISTS (SELECT 1 FROM nj_outbox WHERE sessionId = NEW.id))
            BEGIN
                INSERT INTO nj_outbox(sessionId, updated, pending, suppressed)
                VALUES (NEW.id, CAST(strftime('%s','now') AS INTEGER) * 1000, 1, 0)
                ON CONFLICT(sessionId) DO UPDATE SET
                    updated = MAX(excluded.updated, nj_outbox.updated + 1),
                    wire = NULL,
                    pending = CASE WHEN nj_outbox.suppressed = 0 THEN 1 ELSE 0 END;
            END
            """.trimIndent(),
        )
    }
}
