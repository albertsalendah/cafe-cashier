package com.albertsalendah.cafecashier.ui.users

import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.albertsalendah.cafecashier.data.db.AppUser
import com.albertsalendah.cafecashier.data.db.AppUserDao
import com.albertsalendah.cafecashier.data.db.AuditedWriteDao
import com.albertsalendah.cafecashier.data.db.permissions
import com.albertsalendah.cafecashier.data.db.toSummary
import com.albertsalendah.cafecashier.data.db.withPermissions
import com.albertsalendah.cafecashier.domain.AccessFormError
import com.albertsalendah.cafecashier.domain.AccessFormResult
import com.albertsalendah.cafecashier.domain.CapInput
import com.albertsalendah.cafecashier.domain.MAX_AUDIT_NOTE_LENGTH
import com.albertsalendah.cafecashier.domain.MAX_CAP_DIGITS
import com.albertsalendah.cafecashier.domain.StaffPermissions
import com.albertsalendah.cafecashier.domain.UserFormError
import com.albertsalendah.cafecashier.domain.UserChange
import com.albertsalendah.cafecashier.domain.UserRole
import com.albertsalendah.cafecashier.domain.UserSummary
import com.albertsalendah.cafecashier.domain.canDeactivate
import com.albertsalendah.cafecashier.domain.capInputOf
import com.albertsalendah.cafecashier.domain.checkAccessForm
import com.albertsalendah.cafecashier.domain.checkUserForm
import com.albertsalendah.cafecashier.domain.cleanAuditNote
import com.albertsalendah.cafecashier.domain.cleanUserName
import com.albertsalendah.cafecashier.domain.generateSalt
import com.albertsalendah.cafecashier.domain.hashSecret
import com.albertsalendah.cafecashier.domain.isUserNameTaken
import com.albertsalendah.cafecashier.domain.newUserEntries
import com.albertsalendah.cafecashier.domain.newUserNeedsNote
import com.albertsalendah.cafecashier.domain.pinChangedEntry
import com.albertsalendah.cafecashier.domain.toAuditWho
import com.albertsalendah.cafecashier.domain.userChange
import com.albertsalendah.cafecashier.domain.userChangeEntries
import com.albertsalendah.cafecashier.ui.session.SessionHolder
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

/** Which cap field the person is typing in. */
enum class CapField { EXPENSE_EACH, EXPENSE_BOOK, DISCOUNT_PERCENT, DISCOUNT_BOOK }

// One person's page (Admin only, findings §2): name, role, PIN, and for staff the tier-2 switches with
// their caps, grouped by risk. [userId] null = a new person. A switch that has caps forces the caps to be
// typed (or "No limit" ticked on purpose) before Save works. Deactivating and reactivating are here too.
// Every change is logged in the same transaction as the change (Phase 2); a change of switches, caps,
// role or active state needs a reason (findings §2/§3), typed in [reason].
class UserAccessViewModel(
    private val appUserDao: AppUserDao,
    private val audit: AuditedWriteDao,
    private val session: SessionHolder,
    private val userId: Long?
) : ViewModel() {

    /** False until an existing person was read (always true for a new one). */
    var loaded by mutableStateOf(userId == null)
        private set
    var existing by mutableStateOf<AppUser?>(null)
        private set

    var name by mutableStateOf("")
        private set
    var role by mutableStateOf(UserRole.STAFF)
        private set

    var canOpenBook by mutableStateOf(StaffPermissions().canOpenBook)
        private set
    var canAddExpense by mutableStateOf(false)
        private set
    var expenseEach by mutableStateOf(CapInput())
        private set
    var expensePerBook by mutableStateOf(CapInput())
        private set
    var canApplyDiscount by mutableStateOf(false)
        private set
    var discountPercent by mutableStateOf(CapInput())
        private set
    var discountPerBook by mutableStateOf(CapInput())
        private set
    var canCloseBook by mutableStateOf(false)
        private set

    var formError by mutableStateOf<UserFormError?>(null)
        private set
    var accessError by mutableStateOf<AccessFormError?>(null)
        private set
    var busy by mutableStateOf(false)
        private set

    /** The reason for the change, typed by the Admin. Only needed when access, role or active state changes. */
    var reason by mutableStateOf("")
        private set
    var reasonMissing by mutableStateOf(false)
        private set

    // "Type your own PIN again" before setting a new PIN for someone who exists already (Phase 5a, H2).
    var adminPinWrong by mutableStateOf(false)
        private set
    var adminPinLockedSeconds by mutableStateOf(0L)
        private set
    private val pinGate = PinGate()

    /** Set once the page should close (saved, or the person was not found). */
    var finished by mutableStateOf(false)
        private set

    init {
        if (userId != null) {
            viewModelScope.launch {
                val user = appUserDao.getById(userId)
                if (user == null) {
                    finished = true
                    return@launch
                }
                existing = user
                name = user.name
                role = user.role
                fill(user.permissions())
                loaded = true
            }
        }
    }

    private fun fill(p: StaffPermissions) {
        canOpenBook = p.canOpenBook
        canAddExpense = p.canAddExpense
        expenseEach = capInputOf(p.expenseCapEach, p.canAddExpense)
        expensePerBook = capInputOf(p.expenseCapPerBook, p.canAddExpense)
        canApplyDiscount = p.canApplyDiscount
        discountPercent = capInputOf(p.discountCapPercent?.toLong(), p.canApplyDiscount)
        discountPerBook = capInputOf(p.discountCapPerBook, p.canApplyDiscount)
        canCloseBook = p.canCloseBook
    }

    // ---- typing ----

    fun onReasonChange(value: String) {
        if (value.length <= MAX_AUDIT_NOTE_LENGTH) reason = value
        reasonMissing = false
    }

    fun onNameChange(value: String) { name = value; formError = null }
    fun onRoleChange(value: UserRole) { role = value; formError = null }
    fun onOpenBookChange(on: Boolean) { canOpenBook = on }
    fun onCloseBookChange(on: Boolean) { canCloseBook = on }

    fun onAddExpenseChange(on: Boolean) {
        canAddExpense = on
        accessError = null
    }

    fun onApplyDiscountChange(on: Boolean) {
        canApplyDiscount = on
        accessError = null
    }

    fun onCapText(field: CapField, text: String) {
        val max = if (field == CapField.DISCOUNT_PERCENT) 3 else MAX_CAP_DIGITS
        if (text.length > max || !text.all(Char::isDigit)) return
        update(field) { it.copy(text = text) }
    }

    fun onCapNoLimit(field: CapField, noLimit: Boolean) = update(field) { it.copy(noLimit = noLimit) }

    private fun update(field: CapField, change: (CapInput) -> CapInput) {
        accessError = null
        when (field) {
            CapField.EXPENSE_EACH -> expenseEach = change(expenseEach)
            CapField.EXPENSE_BOOK -> expensePerBook = change(expensePerBook)
            CapField.DISCOUNT_PERCENT -> discountPercent = change(discountPercent)
            CapField.DISCOUNT_BOOK -> discountPerBook = change(discountPerBook)
        }
    }

    // ---- saving ----

    /**
     * [pin] is null when an existing person's PIN is left as it is. A new person always needs one.
     * [adminPin] is the signed-in Admin's own PIN, needed only to set a new PIN for an existing person.
     */
    fun onSave(pin: String?, pinAgain: String?, adminPin: String? = null) {
        if (busy || !loaded) return
        // Busy from the first tap, before any check, so a second tap does nothing (G2.3).
        busy = true
        adminPinWrong = false
        adminPinLockedSeconds = 0
        viewModelScope.launch {
          try {
            val users = summaries()
            val error = checkUserForm(
                name, role,
                pin = if (userId == null) pin.orEmpty() else pin,
                pinAgain = pinAgain,
                users = users,
                editingId = userId
            )
            formError = error
            if (error != null) return@launch
            val cleanName = cleanUserName(name) ?: return@launch

            // An Admin may do everything: the switches only matter for staff, so they are kept as they were.
            val permissions = if (role == UserRole.ADMIN) {
                existing?.permissions() ?: StaffPermissions()
            } else {
                when (val result = checkAccessForm(
                    canOpenBook, canAddExpense, expenseEach, expensePerBook,
                    canApplyDiscount, discountPercent, discountPerBook, canCloseBook
                )) {
                    is AccessFormResult.Invalid -> {
                        accessError = result.error
                        return@launch
                    }
                    is AccessFormResult.Ok -> result.permissions
                }
            }
            accessError = null

            // Only an Admin changes people (the page is Admin only; checked again at the moment of saving).
            val actor = session.currentAppUser()?.takeIf { it.role == UserRole.ADMIN } ?: return@launch
            val who = actor.toAuditWho()
            val reasonText = cleanAuditNote(reason)
            val now = System.currentTimeMillis()
            val current = existing
            if (current == null) {
                if (newUserNeedsNote(role, permissions) && reasonText == null) {
                    reasonMissing = true
                    return@launch
                }
                val (hash, salt) = hashed(pin.orEmpty())
                val newUser = AppUser(
                    name = cleanName, role = role, pinHash = hash, pinSalt = salt, createdAt = now
                ).withPermissions(permissions)
                audit.addUser(newUser) { id -> newUserEntries(now, who, id, role, permissions, reasonText) }
            } else {
                // Read again: only this page's fields change, nothing else saved meanwhile is lost.
                val fresh = appUserDao.getById(current.id) ?: current
                val change = userChange(fresh, cleanName, role, permissions)
                if (change.needsNote && reasonText == null) {
                    reasonMissing = true
                    return@launch
                }
                // Setting a new PIN for someone is as risky as the PIN itself: the Admin types their own again.
                if (pin != null) {
                    when (val gate = pinGate.check(actor, adminPin.orEmpty())) {
                        PinResult.Ok -> Unit
                        PinResult.Wrong -> {
                            adminPinWrong = true
                            return@launch
                        }
                        is PinResult.Locked -> {
                            adminPinLockedSeconds = gate.seconds
                            return@launch
                        }
                    }
                }
                var updated = fresh.copy(name = cleanName, role = role).withPermissions(permissions)
                val entries = userChangeEntries(now, who, fresh.id, change, reasonText).toMutableList()
                if (pin != null) {
                    val (hash, salt) = hashed(pin)
                    updated = updated.copy(pinHash = hash, pinSalt = salt)
                    entries += pinChangedEntry(now, who, fresh.id)
                }
                audit.changeUser(updated, entries)
            }
            finished = true
          } finally {
            busy = false
          }
        }
    }

    fun onSetActive(active: Boolean) {
        val user = existing ?: return
        if (busy) return
        busy = true
        viewModelScope.launch {
          try {
            val actor = session.currentAppUser()?.takeIf { it.role == UserRole.ADMIN } ?: return@launch
            val all = summaries()
            if (!active && !canDeactivate(all, user.id)) {
                formError = UserFormError.LAST_ADMIN
                return@launch
            }
            if (active && isUserNameTaken(user.name, all, user.id)) {
                formError = UserFormError.NAME_TAKEN
                return@launch
            }
            val reasonText = cleanAuditNote(reason)
            if (reasonText == null) {
                reasonMissing = true
                return@launch
            }
            val fresh = appUserDao.getById(user.id) ?: user
            val entries = userChangeEntries(
                System.currentTimeMillis(), actor.toAuditWho(), fresh.id,
                UserChange(renamed = null, role = null, activeChanged = active, permissions = emptyList()),
                reasonText
            )
            audit.changeUser(fresh.copy(active = active), entries)
            finished = true
          } finally {
            busy = false
          }
        }
    }

    private suspend fun summaries(): List<UserSummary> =
        appUserDao.observeAll().first().map { it.toSummary() }

    // Salted hash (hash to salt), computed off the main thread (it is deliberately slow).
    private suspend fun hashed(secret: String): Pair<String, String> = withContext(Dispatchers.Default) {
        val salt = generateSalt()
        hashSecret(secret, salt) to salt
    }
}
