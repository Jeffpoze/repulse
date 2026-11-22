package app.repulse.core.database

import androidx.room.withTransaction

/** Operational state persists separately from the Keystore pairing secret. */
class JournalStore(private val db: RepulseDatabase) {
    val outbox = db.journalOutboxDao()
    private val kv = db.kvDao()

    suspend fun selectVault(vault: String, now: Long) = db.withTransaction {
        if (read("vault") != vault) {
            outbox.clear()
            write("cursor", "0")
            write("weights", "{}")
            write("last", "")
            write("vault", vault)
        }
        outbox.seed(now)
    }

    suspend fun read(key: String) = kv.get("nj.$key")

    suspend fun write(key: String, value: String) = kv.put(KvEntity("nj.$key", value))

    suspend fun applyPage(cursor: Long, weights: String, deleted: List<Pair<String, Long>>) = db.withTransaction {
        for ((id, stamp) in deleted) outbox.suppress(id, stamp)
        write("weights", weights)
        write("cursor", cursor.toString())
    }
}
