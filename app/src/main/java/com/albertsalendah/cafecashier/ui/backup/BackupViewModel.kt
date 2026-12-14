package com.albertsalendah.cafecashier.ui.backup

import android.net.Uri
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.albertsalendah.cafecashier.R
import com.albertsalendah.cafecashier.data.BackupManager
import com.albertsalendah.cafecashier.data.RestoreStage
import com.albertsalendah.cafecashier.domain.BackupManifest
import com.albertsalendah.cafecashier.domain.RestoreComparison
import com.albertsalendah.cafecashier.domain.UserRole
import com.albertsalendah.cafecashier.ui.session.SessionHolder
import com.albertsalendah.cafecashier.ui.users.PinGate
import com.albertsalendah.cafecashier.ui.users.PinResult
import kotlinx.coroutines.flow.MutableSharedFlow
import kotlinx.coroutines.flow.SharedFlow
import kotlinx.coroutines.flow.asSharedFlow
import kotlinx.coroutines.launch

/** A picked backup that passed the checks. [needsPin]: somebody is signed in, so their PIN is asked (not at first run). */
class PendingRestore(
    val manifest: BackupManifest,
    val comparison: RestoreComparison?,
    val needsPin: Boolean
)

// The Backup & restore screen. Backing up is one step (the system "save as" screen gives the target).
// Restoring is: pick a file -> it is unzipped and checked -> the user confirms -> the app restarts
// and swaps the data in at start-up (BackupManager / RestoreApplier). Nothing live changes before
// the user confirms. Phase 5b: the confirmation is a comparison screen (what would be lost, old against new,
// the staff accounts) with the Admin's own PIN, and the data that is replaced is kept for 30 days.
class BackupViewModel(
    private val backupManager: BackupManager,
    private val session: SessionHolder
) : ViewModel() {

    // Last backup time, the automatic-backup folder, its failure flag and the state of the running one (Phase 5c).
    val lastBackup = backupManager.status.lastBackupAt
    val folder = backupManager.status.folder
    val failedAt = backupManager.status.failedAt
    val autoRun = backupManager.autoRun

    // A backup or a check of a picked file is running.
    var busy by mutableStateOf(false)
        private set

    // A picked backup that passed the checks and waits for the user's yes.
    var pendingRestore by mutableStateOf<PendingRestore?>(null)
        private set

    // The PIN check of the confirm screen.
    var pinWrong by mutableStateOf(false)
        private set
    var pinLockedSeconds by mutableStateOf(0L)
        private set

    // When the restore happened whose replaced data is still kept (null = none kept).
    var previousCopyAt by mutableStateOf(backupManager.previousCopy()?.madeAt)
        private set

    private val pinGate = PinGate()

    // The user said yes; the screen restarts the app.
    var restarting by mutableStateOf(false)
        private set

    private val _messages = MutableSharedFlow<Int>(extraBufferCapacity = 1)
    val messages: SharedFlow<Int> = _messages.asSharedFlow()

    fun onBackupTargetPicked(uri: Uri) {
        if (busy || restarting) return
        busy = true
        viewModelScope.launch {
            val ok = backupManager.createBackup(uri)
            busy = false
            _messages.emit(if (ok) R.string.backup_saved else R.string.backup_failed)
        }
    }

    /** The Admin picked the folder for automatic backups: keep it and try it at once, so a problem shows now. */
    fun onFolderPicked(uri: Uri) {
        if (busy || restarting) return
        if (backupManager.setBackupFolder(uri)) {
            backupManager.startAutoBackup()
        } else {
            viewModelScope.launch { _messages.emit(R.string.backup_folder_failed) }
        }
    }

    /** "Back up to the folder now". */
    fun onBackupToFolderNow() {
        if (busy || restarting) return
        backupManager.startAutoBackup()
    }

    /** "Stop automatic backups". */
    fun onFolderCleared() {
        if (busy || restarting) return
        backupManager.clearBackupFolder()
    }

    fun onRestoreSourcePicked(uri: Uri) {
        if (busy || restarting) return
        busy = true
        viewModelScope.launch {
            val message = when (val result = backupManager.stageRestore(uri)) {
                is RestoreStage.Ready -> {
                    pinWrong = false
                    pinLockedSeconds = 0
                    pendingRestore = PendingRestore(result.manifest, result.comparison, session.currentAppUser() != null)
                    null
                }

                RestoreStage.NotABackup -> R.string.backup_not_a_backup
                RestoreStage.MadeByNewerApp -> R.string.backup_newer_app
                RestoreStage.MadeByOldApp -> R.string.backup_too_old
                RestoreStage.Failed -> R.string.backup_unreadable
            }
            busy = false
            if (message != null) _messages.emit(message)
        }
    }

    /** "Restore": checks the Admin's own PIN (not at first run) and marks the backup for the next start. */
    fun onRestoreConfirmed(pin: String) {
        val pending = pendingRestore ?: return
        if (busy || restarting) return
        busy = true
        pinWrong = false
        pinLockedSeconds = 0
        viewModelScope.launch {
            var adminName: String? = null
            var allowed = true
            if (pending.needsPin) {
                val user = session.currentAppUser()
                if (user == null || user.role != UserRole.ADMIN) {
                    allowed = false
                    _messages.emit(R.string.restore_admin_only)
                } else {
                    when (val check = pinGate.check(user, pin)) {
                        PinResult.Ok -> adminName = user.name
                        PinResult.Wrong -> {
                            pinWrong = true
                            allowed = false
                        }
                        is PinResult.Locked -> {
                            pinLockedSeconds = check.seconds
                            allowed = false
                        }
                    }
                }
            }
            if (allowed) {
                if (backupManager.confirmRestore(adminName, pending.manifest.createdAtMillis)) {
                    restarting = true
                } else {
                    onRestoreDeclined()
                    _messages.emit(R.string.backup_unreadable)
                }
            }
            busy = false
        }
    }

    /** "Save that copy to phone": the data a restore replaced, as a normal backup file. */
    fun onPreviousCopyTargetPicked(uri: Uri) {
        if (busy || restarting) return
        busy = true
        viewModelScope.launch {
            val ok = backupManager.savePreviousCopy(uri)
            busy = false
            _messages.emit(if (ok) R.string.backup_saved else R.string.backup_failed)
        }
    }

    fun onRestoreDeclined() {
        if (restarting) return
        pendingRestore = null
        pinWrong = false
        pinLockedSeconds = 0
        backupManager.discardStaged()
    }

    // Leaving the screen with an unconfirmed backup staged: throw it away. (At the next start the
    // app would also ignore it, because it was never confirmed.)
    override fun onCleared() {
        if (!restarting) backupManager.discardStaged()
    }
}
