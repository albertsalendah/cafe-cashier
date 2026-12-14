package com.albertsalendah.cafecashier.data

import android.content.Context
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow

// The "Restored from backup of ..." notice shown on Home after a restore (Phase 5b, Q50) until somebody
// dismisses it. Kept on this phone only (SharedPreferences), not in the database, so it is not part of any
// backup and does not come back with a restore.
class RestoreNoticeStore(context: Context) {
    private val prefs = context.applicationContext.getSharedPreferences("restore_notice", Context.MODE_PRIVATE)

    private val _backupAt = MutableStateFlow(prefs.getLong(KEY, 0L).takeIf { it > 0L })

    /** When the restored backup was made, while the notice is up; null otherwise. */
    val backupAt: StateFlow<Long?> = _backupAt.asStateFlow()

    fun show(backupAtMillis: Long) {
        prefs.edit().putLong(KEY, backupAtMillis).commit()
        _backupAt.value = backupAtMillis
    }

    fun dismiss() {
        prefs.edit().remove(KEY).commit()
        _backupAt.value = null
    }

    private companion object {
        const val KEY = "backup_at"
    }
}
