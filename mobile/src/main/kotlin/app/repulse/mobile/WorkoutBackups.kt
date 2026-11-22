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
    /** Optional: one backup file in Google Drive (or any cloud app) kept up to date. */
    private val _drive = MutableStateFlow(settings.getString(DRIVE, null))
    val drive = _drive.asStateFlow()
    private val _driveStatus = MutableStateFlow(settings.getString(DRIVE_STATUS, null))
    val driveStatus = _driveStatus.asStateFlow()

    /**
     * Keeps [uri] (a file you created in Google Drive through the system picker) updated with each
     * automatic backup. Drive gives access to that one file only, never the rest of your Drive.
     */
    suspend fun useDriveFile(uri: Uri) {
        withContext(Dispatchers.IO) {
            lock.withLock {
                resolver.takePersistableUriPermission(uri, FLAGS)
                val previous = _drive.value?.let(Uri::parse)
                settings.edit().putString(DRIVE, uri.toString()).remove(DRIVE_STATUS).apply()
                _drive.value = uri.toString()
                _driveStatus.value = null
                if (previous != null && previous != uri) runCatching { resolver.releasePersistableUriPermission(previous, FLAGS) }
            }
        }
        save(force = true)
    }

    suspend fun stopDrive() = withContext(Dispatchers.IO) {
        lock.withLock {
            _drive.value?.let { runCatching { resolver.releasePersistableUriPermission(Uri.parse(it), FLAGS) } }
            settings.edit().remove(DRIVE).remove(DRIVE_STATUS).apply()
            _drive.value = null
            _driveStatus.value = null
        }
    }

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
            val tree = _folder.value?.let(Uri::parse)
            val drive = _drive.value?.let(Uri::parse)
            if (tree == null && drive == null) return@withLock
            val bytes = try {
                val snapshot = store.exportSessions()
                if (snapshot.sessions.isEmpty() && !force) return@withLock
                WorkoutBackupCodec.encode(snapshot, store.exportTemplates().exercises)
            } catch (exception: CancellationException) {
                throw exception
            } catch (_: Exception) {
                _status.value = "Backup failed. Try again."
                return@withLock
            }
            val digest = MessageDigest.getInstance("SHA-256").digest(bytes).joinToString("") { "%02x".format(it) }
            if (!force && digest == settings.getString(DIGEST, null)) return@withLock
            val label = DateTimeFormatter.ofPattern("MMM d, HH:mm").withZone(ZoneId.systemDefault()).format(Instant.now())
            if (tree != null) {
                try {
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
                    val status = "Last backup: $label"
                    settings.edit().putString(STATUS, status).apply()
                    _status.value = status
                } catch (exception: CancellationException) {
                    throw exception
                } catch (_: Exception) {
                    _status.value = "Backup failed. Check the folder or choose it again."
                }
            }
            if (drive != null) {
                try {
                    // "wt" replaces the file's contents, so Drive keeps one current backup.
                    resolver.openOutputStream(drive, "wt")?.use { it.write(bytes) } ?: error("Could not write backup")
                    val status = "Saved to Google Drive: $label"
                    settings.edit().putString(DRIVE_STATUS, status).apply()
                    _driveStatus.value = status
                } catch (exception: CancellationException) {
                    throw exception
                } catch (_: Exception) {
                    _driveStatus.value = "Couldn't save to Google Drive. Check you're online, or choose the file again."
                }
            }
            settings.edit().putString(DIGEST, digest).apply()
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
        const val DRIVE = "drive"
        const val DRIVE_STATUS = "drive_status"
        const val FLAGS = Intent.FLAG_GRANT_READ_URI_PERMISSION or Intent.FLAG_GRANT_WRITE_URI_PERMISSION
    }
}
