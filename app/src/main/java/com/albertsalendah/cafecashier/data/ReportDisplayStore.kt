package com.albertsalendah.cafecashier.data

import android.content.Context
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow

// How this phone shows the Reports screen (Phase 6a, Q41): Simple (the default) or Full. The last choice is
// kept in SharedPreferences, per phone: it is a display setting, not business data, so it is not in the
// database, not in backups and not in the audit log.
class ReportDisplayStore(context: Context) {
    private val prefs = context.applicationContext.getSharedPreferences("report_display", Context.MODE_PRIVATE)

    private val _full = MutableStateFlow(prefs.getBoolean(KEY_FULL, false))

    /** True for the Full view, false for the Simple one. */
    val full: StateFlow<Boolean> = _full.asStateFlow()

    fun setFull(full: Boolean) {
        prefs.edit().putBoolean(KEY_FULL, full).apply()
        _full.value = full
    }

    private companion object {
        const val KEY_FULL = "full"
    }
}
