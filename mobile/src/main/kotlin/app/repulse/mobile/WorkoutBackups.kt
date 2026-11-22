package app.repulse.mobile

import android.content.Context
import android.content.Intent
import android.net.Uri
import android.provider.DocumentsContract
import app.repulse.core.database.SyncStore
import app.repulse.core.database.WorkoutBackup
import app.repulse.core.database.WorkoutBackupCodec
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import java.security.MessageDigest
import java.time.Instant
import java.time.ZoneId
import java.time.format.DateTimeFormatter

internal class WorkoutBackups(context: Context, private val store: SyncStore) {
    private val resolver = context.contentResolver
    private val settings = context.getSharedPreferences("workout_backup", Context.MODE_PRIVATE)
    private val lock = Mutex()
    private val _folder = MutableStateFlow(settings.getString(FOLDER, null))
    val folder = _folder.asStateFlow()
    private val _status = MutableStateFlow(settings.getString(STATUS, null))
    val status = _status.asStateFlow()

    suspend fun changeFolder(uri: Uri) = withContext(Dispatchers.IO) {
        lock.withLock {
            resolver.takePersistableUriPermission(uri, FLAGS)
            val previous = _folder.value?.let(Uri::parse)
            settings.edit().putString(FOLDER, uri.toString()).remove(DIGEST).remove(STATUS).apply()
            _folder.value = uri.toString()
            _status.value = null
            if (previous != null && previous != uri) {
                runCatching { resolver.releasePersistableUriPermission(previous, FLAGS) }
            }
        }
    }

    suspend fun disable() = withContext(Dispatchers.IO) {
        lock.withLock {
            _folder.value?.let { runCatching { resolver.releasePersistableUriPermission(Uri.parse(it), FLAGS) } }
            settings.edit().remove(FOLDER).remove(DIGEST).remove(STATUS).apply()
            _folder.value = null
            _status.value = null
        }
    }

    suspend fun save(force: Boolean = false) = withContext(Dispatchers.IO) {
        lock.withLock {
            val tree = _folder.value?.let(Uri::parse) ?: return@withLock
            try {
                val snapshot = store.exportSessions()
                if (snapshot.sessions.isEmpty() && !force) return@withLock
                val exercises = store.exportTemplates().exercises
                val bytes = WorkoutBackupCodec.encode(snapshot, exercises)
                val digest = MessageDigest.getInstance("SHA-256").digest(bytes).joinToString("") { "%02x".format(it) }
                if (!force && digest == settings.getString(DIGEST, null)) return@withLock
                val parent = DocumentsContract.buildDocumentUriUsingTree(tree, DocumentsContract.getTreeDocumentId(tree))
                val timestamp = DateTimeFormatter.ofPattern("yyyyMMdd-HHmmss-SSS").withZone(ZoneId.systemDefault()).format(Instant.now())
                val file = DocumentsContract.createDocument(resolver, parent, "application/json", "REPULSE-$timestamp.json")
                    ?: error("Could not create backup")
                try {
                    resolver.openOutputStream(file, "w")?.use { it.write(bytes) } ?: error("Could not write backup")
                } catch (exception: Exception) {
                    runCatching { DocumentsContract.deleteDocument(resolver, file) }
                    throw exception
                }
                val label = DateTimeFormatter.ofPattern("MMM d, HH:mm").withZone(ZoneId.systemDefault()).format(Instant.now())
                val status = "Last backup: $label"
                settings.edit().putString(DIGEST, digest).putString(STATUS, status).apply()
                _status.value = status
            } catch (exception: CancellationException) {
                throw exception
            } catch (_: Exception) {
                _status.value = "Backup failed. Check the folder or choose it again."
            }
        }
    }

    suspend fun read(uri: Uri): WorkoutBackup = withContext(Dispatchers.IO) {
        resolver.openInputStream(uri)?.use { stream ->
            val output = java.io.ByteArrayOutputStream()
            val buffer = ByteArray(8192)
            while (true) {
                val count = stream.read(buffer)
                if (count < 0) break
                require(output.size() <= WorkoutBackupCodec.MAX_BYTES - count)
                output.write(buffer, 0, count)
            }
            WorkoutBackupCodec.decode(output.toByteArray())
        } ?: error("Could not open backup")
    }

    suspend fun restore(backup: WorkoutBackup) = store.restoreWorkouts(backup)

    private companion object {
        const val FOLDER = "folder"
        const val DIGEST = "digest"
        const val STATUS = "status"
        const val FLAGS = Intent.FLAG_GRANT_READ_URI_PERMISSION or Intent.FLAG_GRANT_WRITE_URI_PERMISSION
    }
}
