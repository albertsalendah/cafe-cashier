package com.albertsalendah.cafecashier.data

import android.content.Context
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow

// "The recovery code was never saved" (G1.6). The code is shown once, when the first Admin is made; if the app
// dies before the Admin tapped "I have saved it", the code is gone and nobody would know. This flag is set the
// moment the Admin is created and cleared when the code is saved (or a new one is made and saved), and while it is
// up the Admin sees a banner on Home. Kept on this phone only (SharedPreferences), like the restore notice.
class RecoveryReminderStore(context: Context) {
    private val prefs = context.applicationContext.getSharedPreferences("recovery_reminder", Context.MODE_PRIVATE)

    private val _pending = MutableStateFlow(prefs.getBoolean(KEY, false))

    /** True while the recovery code of this phone has not been saved. */
    val pending: StateFlow<Boolean> = _pending.asStateFlow()

    fun markPending() {
        prefs.edit().putBoolean(KEY, true).commit()
        _pending.value = true
    }

    fun clear() {
        prefs.edit().remove(KEY).commit()
        _pending.value = false
    }

    private companion object {
        const val KEY = "pending"
    }
}
