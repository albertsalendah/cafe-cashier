package com.albertsalendah.cafecashier.ui.session

import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.albertsalendah.cafecashier.R
import com.albertsalendah.cafecashier.data.LastUserStore
import com.albertsalendah.cafecashier.data.RecoveryReminderStore
import com.albertsalendah.cafecashier.data.db.AccountsDao
import com.albertsalendah.cafecashier.data.db.AppUser
import com.albertsalendah.cafecashier.domain.UserFormError
import com.albertsalendah.cafecashier.domain.UserRole
import com.albertsalendah.cafecashier.domain.checkUserForm
import com.albertsalendah.cafecashier.domain.cleanUserName
import com.albertsalendah.cafecashier.domain.generateRecoveryCode
import com.albertsalendah.cafecashier.domain.generateSalt
import com.albertsalendah.cafecashier.domain.hashSecret
import com.albertsalendah.cafecashier.domain.normalizeRecoveryCode
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.MutableSharedFlow
import kotlinx.coroutines.flow.SharedFlow
import kotlinx.coroutines.flow.asSharedFlow
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

enum class FirstRunStep { CHOOSE, CREATE_ADMIN, RESTORE }

// The first run (N1): no user exists yet. Either create the first Admin (name, PIN, then the recovery
// code shown once) or restore a backup. Nothing to protect yet, so no PIN is asked for either.
//
// From creating the Admin until the recovery code was saved, the session is held on this screen
// (SessionHolder.holdForSetup): otherwise the new user would make the lock screen appear at once and
// the one-time code would be lost. Saving the code signs the new Admin in and lets go.
class FirstRunViewModel(
    private val accountsDao: AccountsDao,
    private val session: SessionHolder,
    private val lastUser: LastUserStore,
    private val reminder: RecoveryReminderStore
) : ViewModel() {

    var step by mutableStateOf(FirstRunStep.CHOOSE)
        private set
    var formError by mutableStateOf<UserFormError?>(null)
        private set
    var busy by mutableStateOf(false)
        private set

    /** Shown once, right after the Admin was made. Only kept in memory. */
    var recoveryCode by mutableStateOf<String?>(null)
        private set

    private val _messages = MutableSharedFlow<Int>(extraBufferCapacity = 1)
    val messages: SharedFlow<Int> = _messages.asSharedFlow()

    private var newAdminId: Long? = null

    fun onChoose(next: FirstRunStep) {
        if (busy) return
        formError = null
        step = next
    }

    fun onBackToChoice() {
        if (busy || recoveryCode != null) return
        formError = null
        step = FirstRunStep.CHOOSE
    }

    fun onCreateAdmin(name: String, pin: String, pinAgain: String) {
        if (busy || step != FirstRunStep.CREATE_ADMIN) return
        val error = checkUserForm(name, UserRole.ADMIN, pin, pinAgain, emptyList(), null)
        formError = error
        if (error != null) return
        val cleanName = cleanUserName(name) ?: return
        busy = true
        session.holdForSetup(true)
        viewModelScope.launch {
            val code = generateRecoveryCode()
            val (pinHash, pinSalt) = hashed(pin)
            val (recoveryHash, recoverySalt) = hashed(normalizeRecoveryCode(code))
            val admin = AppUser(
                name = cleanName, role = UserRole.ADMIN,
                pinHash = pinHash, pinSalt = pinSalt,
                createdAt = System.currentTimeMillis()
            )
            val id = accountsDao.setUpAccounts(admin, recoveryHash, recoverySalt)
            busy = false
            if (id != null) {
                newAdminId = id
                // From now until the code is saved, a banner reminds the Admin if the app dies first (G1.6).
                reminder.markPending()
                recoveryCode = code
            } else {
                session.holdForSetup(false)
                _messages.emit(R.string.accounts_setup_failed)
            }
        }
    }

    fun onRecoveryCodeSaved() {
        val id = newAdminId ?: return
        newAdminId = null
        recoveryCode = null
        reminder.clear()
        // The lock screen preselects this person from now on (it was only set by the lock screen before).
        lastUser.set(id)
        // Signed in first, then let go: the app goes straight to the Home screen, never the lock screen.
        session.signIn(id)
        session.holdForSetup(false)
        step = FirstRunStep.CHOOSE
    }

    // The code dialog cannot be closed without saving, but never leave the app held open.
    override fun onCleared() {
        if (newAdminId != null) session.holdForSetup(false)
    }

    // Salted hash (hash to salt), computed off the main thread (it is deliberately slow).
    private suspend fun hashed(secret: String): Pair<String, String> = withContext(Dispatchers.Default) {
        val salt = generateSalt()
        hashSecret(secret, salt) to salt
    }
}
