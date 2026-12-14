package com.albertsalendah.cafecashier.ui.users

import android.os.SystemClock
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.albertsalendah.cafecashier.data.db.AppUser
import com.albertsalendah.cafecashier.data.db.AppUserDao
import com.albertsalendah.cafecashier.data.db.AuditedWriteDao
import com.albertsalendah.cafecashier.data.db.SettingsDao
import com.albertsalendah.cafecashier.domain.UserRole
import com.albertsalendah.cafecashier.domain.generateRecoveryCode
import com.albertsalendah.cafecashier.domain.generateSalt
import com.albertsalendah.cafecashier.domain.hashSecret
import com.albertsalendah.cafecashier.domain.normalizeRecoveryCode
import com.albertsalendah.cafecashier.domain.recoveryCodeRenewedEntry
import com.albertsalendah.cafecashier.domain.remainingLockoutMillis
import com.albertsalendah.cafecashier.domain.toAuditWho
import com.albertsalendah.cafecashier.domain.verifySecret
import com.albertsalendah.cafecashier.ui.session.SessionHolder
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

/** The one dialog that is open (if any). */
sealed interface AccountsDialog {
    /** An Admin PIN before a new recovery code is made. */
    data object AdminPin : AccountsDialog

    /** Shown once, right after it was made. Only kept in memory. */
    data class RecoveryCode(val code: String) : AccountsDialog
}

// Menu > Staff accounts (Admin only): the list of users and a new recovery code. Accounts are always
// on; the first Admin is made on the first-run screen. Adding and editing a person, their switches and
// deactivating them happen on the person's own access page (UserAccessScreen). A new recovery code
// asks for an Admin PIN first. Hashing runs off the main thread.
class StaffAccountsViewModel(
    private val settingsDao: SettingsDao,
    appUserDao: AppUserDao,
    private val audit: AuditedWriteDao,
    private val session: SessionHolder
) : ViewModel() {

    val users: StateFlow<List<AppUser>?> = appUserDao.observeAll()
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5000), null)

    var dialog by mutableStateOf<AccountsDialog?>(null)
        private set
    var pinWrong by mutableStateOf(false)
        private set
    var pinLockedSeconds by mutableStateOf(0L)
        private set
    var busy by mutableStateOf(false)
        private set

    // Wrong Admin PINs typed on this screen; after a few, the same waiting times as the lock screen.
    private var failedPins = 0
    private var lastPinFailureAt = 0L

    fun onNewRecoveryCode() {
        if (busy) return
        pinWrong = false
        pinLockedSeconds = 0
        dialog = AccountsDialog.AdminPin
    }

    fun onAdminPinSubmit(pin: String) {
        if (dialog != AccountsDialog.AdminPin || busy) return
        val wait = remainingLockoutMillis(failedPins, lastPinFailureAt, SystemClock.elapsedRealtime())
        if (wait > 0) {
            pinLockedSeconds = (wait + 999) / 1000
            pinWrong = false
            return
        }
        pinLockedSeconds = 0
        val admins = users.value.orEmpty().filter { it.active && it.role == UserRole.ADMIN }
        busy = true
        viewModelScope.launch {
            val ok = withContext(Dispatchers.Default) {
                admins.any { verifySecret(pin, it.pinSalt, it.pinHash) }
            }
            if (!ok) {
                failedPins++
                lastPinFailureAt = SystemClock.elapsedRealtime()
                pinWrong = true
                busy = false
                return@launch
            }
            failedPins = 0
            pinWrong = false
            val code = generateRecoveryCode()
            val (hash, salt) = withContext(Dispatchers.Default) {
                val s = generateSalt()
                hashSecret(normalizeRecoveryCode(code), s) to s
            }
            val settings = settingsDao.get()
            dialog = if (settings != null) {
                // The change and its log row are saved together (Phase 2).
                val who = session.currentAppUser()?.toAuditWho()
                audit.changeSettings(
                    settings.copy(recoveryHash = hash, recoverySalt = salt),
                    listOf(recoveryCodeRenewedEntry(System.currentTimeMillis(), who))
                )
                AccountsDialog.RecoveryCode(code)
            } else {
                null
            }
            busy = false
        }
    }

    fun onRecoveryCodeSaved() {
        dialog = null
    }

    fun onDismiss() {
        if (busy) return
        dialog = null
        pinWrong = false
        pinLockedSeconds = 0
    }
}
