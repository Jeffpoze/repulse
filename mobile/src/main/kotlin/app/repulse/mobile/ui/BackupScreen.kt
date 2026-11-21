package app.repulse.mobile.ui

import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import app.repulse.core.database.WorkoutBackup
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.launch

@Composable
internal fun BackupScreen(nav: Navigator) {
    val backups = LocalContainer.current.backups
    val scope = rememberCoroutineScope()
    val folder by backups.folder.collectAsStateWithLifecycle()
    val status by backups.status.collectAsStateWithLifecycle()
    var message by remember { mutableStateOf<String?>(null) }
    var preview by remember { mutableStateOf<WorkoutBackup?>(null) }

    val chooseFolder = rememberLauncherForActivityResult(ActivityResultContracts.OpenDocumentTree()) { uri ->
        if (uri != null) scope.launch {
            try {
                backups.changeFolder(uri)
                backups.save(force = true)
            } catch (exception: CancellationException) {
                throw exception
            } catch (_: Exception) {
                message = "Could not use that folder. Choose a writable folder."
            }
        }
    }
    val chooseBackup = rememberLauncherForActivityResult(ActivityResultContracts.OpenDocument()) { uri ->
        if (uri != null) scope.launch {
            try {
                preview = backups.read(uri)
            } catch (exception: CancellationException) {
                throw exception
            } catch (_: Exception) {
                message = "Could not read a supported REPULSE backup."
            }
        }
    }
    RepulseScaffold(title = "Workout backups", onBack = { nav.back() }) {
        Hint("Save finished workouts, sets, rod choices and heart-rate readings to a folder you choose. Synced watch workouts are backed up after they reach this phone.")
        Button(onClick = { message = null; chooseFolder.launch(null) }) {
            Text(if (folder == null) "Choose backup folder" else "Change backup folder")
        }
        if (folder != null) {
            status?.let { Hint(it) }
            OutlinedButton(onClick = { scope.launch { backups.save(force = true) } }) { Text("Back up now") }
            TextButton(onClick = { scope.launch { backups.disable() } }) { Text("Turn off automatic backups") }
        }
        OutlinedButton(onClick = { message = null; chooseBackup.launch(arrayOf("application/json", "application/octet-stream", "text/*")) }) {
            Text("Restore from file")
        }
        message?.let { Hint(it) }
    }
    preview?.let { backup ->
        AlertDialog(
            onDismissRequest = { preview = null },
            title = { Text("Restore workout history?") },
            text = {
                Text("${backup.workouts.sessions.count { it.status == "FINISHED" }} finished workouts found. Newer corrections and deletions are applied by workout ID. Other local workouts are kept.")
            },
            confirmButton = {
                TextButton(onClick = {
                    preview = null
                    scope.launch {
                        try {
                            val result = backups.restore(backup)
                            message = "Restored ${result.sessions} workout changes and ${result.setRevisions} set changes."
                        } catch (exception: CancellationException) {
                            throw exception
                        } catch (_: Exception) {
                            message = "Restore failed. Workout history was unchanged."
                        }
                    }
                }) { Text("Merge backup") }
            },
            dismissButton = { TextButton(onClick = { preview = null }) { Text("Cancel") } },
        )
    }
}
