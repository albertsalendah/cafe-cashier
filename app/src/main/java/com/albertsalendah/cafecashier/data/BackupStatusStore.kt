package com.albertsalendah.cafecashier.data

import android.content.Context
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow

/** The folder the Admin picked for automatic backups: the tree address the system gave and its shown name. */
data class BackupFolder(val uri: String, val name: String)

// What this phone knows about its backups (Phase 5c): when the last one was made (by hand or automatic), the
// folder chosen for automatic backups, and whether the last automatic backup failed. Kept in SharedPreferences,
// per phone: not in the database, so it is never part of a backup and does not change with a restore (after a
// restore on a new phone the Admin picks the folder again, findings #16a). The flows let the Home banner and
// the Backup screen update by themselves.
class BackupStatusStore(context: Context) {
    // Same file and key as before Phase 5c, so an existing "last backup" time is kept.
    private val prefs = context.applicationContext.getSharedPreferences("backup", Context.MODE_PRIVATE)

    private val _lastBackupAt = MutableStateFlow(prefs.getLong(KEY_LAST_BACKUP, 0L).takeIf { it > 0L })
    val lastBackupAt: StateFlow<Long?> = _lastBackupAt.asStateFlow()

    private val _folder = MutableStateFlow(readFolder())
    val folder: StateFlow<BackupFolder?> = _folder.asStateFlow()

    private val _failedAt = MutableStateFlow(prefs.getLong(KEY_FAILED_AT, 0L).takeIf { it > 0L })

    /** When the last automatic backup failed, until one works again (or the folder is changed or removed). */
    val failedAt: StateFlow<Long?> = _failedAt.asStateFlow()

    fun recordBackup(at: Long) {
        prefs.edit().putLong(KEY_LAST_BACKUP, at).apply()
        _lastBackupAt.value = at
    }

    fun setFolder(folder: BackupFolder) {
        prefs.edit().putString(KEY_FOLDER_URI, folder.uri).putString(KEY_FOLDER_NAME, folder.name)
            .remove(KEY_FAILED_AT).apply()
        _folder.value = folder
        _failedAt.value = null
    }

    fun clearFolder() {
        prefs.edit().remove(KEY_FOLDER_URI).remove(KEY_FOLDER_NAME).remove(KEY_FAILED_AT).apply()
        _folder.value = null
        _failedAt.value = null
    }

    fun recordFailure(at: Long) {
        prefs.edit().putLong(KEY_FAILED_AT, at).apply()
        _failedAt.value = at
    }

    fun clearFailure() {
        prefs.edit().remove(KEY_FAILED_AT).apply()
        _failedAt.value = null
    }

    private fun readFolder(): BackupFolder? {
        val uri = prefs.getString(KEY_FOLDER_URI, null) ?: return null
        return BackupFolder(uri, prefs.getString(KEY_FOLDER_NAME, null) ?: uri)
    }

    private companion object {
        const val KEY_LAST_BACKUP = "last_backup_at"
        const val KEY_FOLDER_URI = "folder_uri"
        const val KEY_FOLDER_NAME = "folder_name"
        const val KEY_FAILED_AT = "auto_failed_at"
    }
}
