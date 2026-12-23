package com.albertsalendah.cafecashier.ui.book

import android.net.Uri
import android.os.SystemClock
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateMapOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.albertsalendah.cafecashier.R
import com.albertsalendah.cafecashier.data.BackupManager
import com.albertsalendah.cafecashier.data.BusinessClock
import com.albertsalendah.cafecashier.data.db.Book
import com.albertsalendah.cafecashier.data.db.BookDao
import com.albertsalendah.cafecashier.data.db.CloseResult
import com.albertsalendah.cafecashier.data.db.ClosePlan
import com.albertsalendah.cafecashier.data.db.Sale
import com.albertsalendah.cafecashier.data.db.toSummary
import com.albertsalendah.cafecashier.domain.AppArea
import com.albertsalendah.cafecashier.domain.BillDecision
import com.albertsalendah.cafecashier.domain.ClosingReport
import com.albertsalendah.cafecashier.domain.MAX_AUDIT_NOTE_LENGTH
import com.albertsalendah.cafecashier.domain.ReportCount
import com.albertsalendah.cafecashier.domain.UserRole
import com.albertsalendah.cafecashier.domain.WaitingCart
import com.albertsalendah.cafecashier.domain.buildClosingReport
import com.albertsalendah.cafecashier.domain.canAccess
import com.albertsalendah.cafecashier.domain.countDifference
import com.albertsalendah.cafecashier.domain.countNoteRequired
import com.albertsalendah.cafecashier.domain.denominationsTotal
import com.albertsalendah.cafecashier.domain.cleanAuditNote
import com.albertsalendah.cafecashier.domain.decisionsComplete
import com.albertsalendah.cafecashier.domain.leftInDrawer
import com.albertsalendah.cafecashier.domain.remainingLockoutMillis
import com.albertsalendah.cafecashier.domain.splitBills
import com.albertsalendah.cafecashier.domain.toAuditWho
import com.albertsalendah.cafecashier.domain.verifySecret
import com.albertsalendah.cafecashier.ui.cleanAmountDigits
import com.albertsalendah.cafecashier.ui.order.CartActionResult
import com.albertsalendah.cafecashier.ui.order.WaitingCartService
import com.albertsalendah.cafecashier.ui.order.messageRes
import com.albertsalendah.cafecashier.ui.session.SessionHolder
import com.albertsalendah.cafecashier.ui.users.PinGate
import com.albertsalendah.cafecashier.ui.users.PinResult
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import kotlin.coroutines.cancellation.CancellationException

enum class CloseStep { LOADING, COUNT, BILLS, CASH_OUT, REVIEW, DONE, NOTHING_OPEN, NOT_ALLOWED }

// The closing flow (findings §4): 1) the blind count (the expected cash is shown only after the count is
// checked, and the count is then final; a difference above the tolerance needs a note), 2) every open bill
// is carried over or cancelled (with a reason), 3) cash taken out (Admin only; a staff close leaves
// everything counted in the drawer), 4) "Review and close": the figures, the person's own PIN, then the red
// Close button. Nothing is frozen until the PIN is accepted. The rules are checked here with the person
// signed in at that moment, and again inside the close transaction (BookDao.closeBook).
class CloseBookViewModel(
    private val dao: BookDao,
    private val session: SessionHolder,
    private val clock: BusinessClock,
    private val carts: WaitingCartService,
    private val backupManager: BackupManager
) : ViewModel() {

    var step by mutableStateOf(CloseStep.LOADING)
        private set
    var book by mutableStateOf<Book?>(null)
        private set
    var bills by mutableStateOf<List<Sale>>(emptyList())
        private set

    // Carts people left waiting (H5): listed with Save as bill / Discard, they never block the close.
    var waitingCarts by mutableStateOf<List<WaitingCart>>(emptyList())
        private set

    // A bill is carried over unless it has an entry here: the entry is its cancel reason (maybe still empty).
    val cancelReasons = mutableStateMapOf<Long, String>()

    var preview by mutableStateOf<ClosingReport?>(null)
        private set
    var pendingReview by mutableStateOf(0)
        private set
    var closedByStaff by mutableStateOf(false)
        private set
    var report by mutableStateOf<ClosingReport?>(null)
        private set

    // The blind count. [expected] stays null until the count is checked; after that the count is final.
    var countText by mutableStateOf("")
        private set
    var counted by mutableStateOf<Long?>(null)
        private set
    var expected by mutableStateOf<Long?>(null)
    // True when the expected cash starts from an earlier count of this book (Q12).
    var expectedSinceCount by mutableStateOf(false)
        private set
    var tolerance by mutableStateOf(0L)
        private set
    var countNote by mutableStateOf("")
        private set
    var takenOutText by mutableStateOf("")
        private set

    // The "Count by notes" helper: how many of each note or coin, as typed.
    var notesOpen by mutableStateOf(false)
        private set
    val noteQuantities = mutableStateMapOf<Long, String>()

    // The automatic backup that starts when the book is closed (Phase 5c), and the Admin's "save to phone".
    val autoRun = backupManager.autoRun
    var phoneBackupBusy by mutableStateOf(false)
        private set

    var busy by mutableStateOf(false)
        private set
    var pinWrong by mutableStateOf(false)
        private set
    var pinLockedSeconds by mutableStateOf(0L)
        private set
    var message by mutableStateOf<Int?>(null)
        private set

    // Wrong PINs typed on this screen; after a few, the same waiting times as the lock screen.
    private val pinGate = PinGate()

    init {
        load()
    }

    private fun load() {
        viewModelScope.launch {
            val user = session.currentAppUser()
            if (user == null || !canAccess(user.toSummary(), AppArea.CLOSE_BOOK)) {
                step = CloseStep.NOT_ALLOWED
                return@launch
            }
            closedByStaff = user.role == UserRole.STAFF
            val open = dao.getOpenBook()
            if (open == null) {
                step = CloseStep.NOTHING_OPEN
                return@launch
            }
            book = open
            bills = dao.getOpenSales()
            waitingCarts = carts.listAll()
            // Bills that are gone (paid or cancelled elsewhere) lose their choice.
            cancelReasons.keys.retainAll(bills.map { it.id }.toSet())
            tolerance = dao.countTolerance() ?: 0L
            // After a reload (a bill changed meanwhile) the count that was checked stays as it is.
            step = if (counted == null) CloseStep.COUNT else flow().first { it != CloseStep.COUNT }
            if (step == CloseStep.REVIEW) refreshPreview()
        }
    }

    // The steps of this person's close, in order.
    private fun flow(): List<CloseStep> = buildList {
        add(CloseStep.COUNT)
        if (bills.isNotEmpty() || waitingCarts.isNotEmpty() || step == CloseStep.BILLS) add(CloseStep.BILLS)
        if (!closedByStaff) add(CloseStep.CASH_OUT)
        add(CloseStep.REVIEW)
    }

    // ---- the count ----

    val countAmount: Long? get() = countText.toLongOrNull()

    /** The difference of the checked count: counted minus expected. */
    val difference: Long? get() {
        val c = counted ?: return null
        val e = expected ?: return null
        return countDifference(e, c)
    }

    val needsCountNote: Boolean get() = difference?.let { countNoteRequired(it, tolerance) } == true

    private val cleanCountNote: String? get() = cleanAuditNote(countNote)

    val countDone: Boolean get() = counted != null && (!needsCountNote || cleanCountNote != null)

    fun onCountChange(text: String) {
        if (counted != null) return
        countText = cleanAmountDigits(text, maxDigits = 10)
    }

    fun onCountNoteChange(text: String) {
        countNote = text.take(MAX_AUDIT_NOTE_LENGTH)
    }

    /** Locks the typed count and shows what was expected and the difference. */
    fun checkCount() {
        val typed = countAmount ?: return
        val current = book ?: return
        if (counted != null) return
        viewModelScope.launch {
            val info = dao.expectedForCount(current)
            expected = info.expected
            expectedSinceCount = info.sinceLastCount
            counted = typed
        }
    }

    fun openNotes() {
        notesOpen = true
    }

    fun closeNotes() {
        notesOpen = false
    }

    fun onNoteQuantity(value: Long, text: String) {
        noteQuantities[value] = text.filter { it.isDigit() }.take(4)
    }

    val notesTotal: Long
        get() = denominationsTotal(noteQuantities.mapValues { it.value.toIntOrNull() ?: 0 })

    /** Puts the notes total into the count field (it can still be edited until the count is checked). */
    fun useNotesTotal() {
        if (counted == null) countText = cleanAmountDigits(notesTotal.toString(), maxDigits = 10)
        notesOpen = false
    }

    // ---- cash taken out (Admin) ----

    fun onTakenOutChange(text: String) {
        takenOutText = cleanAmountDigits(text, maxDigits = 10)
    }

    val takenOut: Long get() = if (closedByStaff) 0L else (takenOutText.toLongOrNull() ?: 0L)

    val takenOutTooHigh: Boolean get() = counted?.let { takenOut > it } == true

    val drawerLeft: Long? get() = counted?.let { leftInDrawer(it, takenOut) }

    fun carryAll() {
        cancelReasons.clear()
    }

    fun setCancel(saleId: Long, cancel: Boolean) {
        if (cancel) cancelReasons.putIfAbsent(saleId, "") else cancelReasons.remove(saleId)
    }

    fun setReason(saleId: Long, text: String) {
        if (saleId in cancelReasons) cancelReasons[saleId] = text.take(200)
    }

    private var cartBusy = false

    /** Save a waiting cart as a bill under its owner's name; the new bill then needs a carry / cancel choice. */
    fun saveCart(userId: Long) = actOnCart { carts.saveAsBill(userId, canActForOthers = true) }

    /** Throw a waiting cart away (logged, no reason asked). */
    fun discardCart(userId: Long) = actOnCart { carts.discard(userId, canActForOthers = true) }

    private fun actOnCart(action: suspend () -> CartActionResult) {
        if (cartBusy || step != CloseStep.BILLS) return
        cartBusy = true
        viewModelScope.launch {
            try {
                message = action().messageRes()
                // Show the new situation without leaving the step or losing the choices made so far.
                bills = dao.getOpenSales()
                waitingCarts = carts.listAll()
                cancelReasons.keys.retainAll(bills.map { it.id }.toSet())
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                message = R.string.waiting_cart_failed
            } finally {
                cartBusy = false
            }
        }
    }

    private fun decisions(): List<BillDecision> = bills.map { sale ->
        val reason = cancelReasons[sale.id]
        BillDecision(sale.id, if (reason == null) null else (cleanAuditNote(reason) ?: ""))
    }

    /** Every cancelled bill has a reason. */
    fun billsComplete(): Boolean = decisionsComplete(bills.map { it.id }, decisions())

    /** The current step may be left forward. */
    val canGoNext: Boolean
        get() = when (step) {
            CloseStep.COUNT -> countDone
            CloseStep.BILLS -> billsComplete()
            CloseStep.CASH_OUT -> !takenOutTooHigh
            else -> false
        }

    val canGoBack: Boolean get() = flow().indexOf(step) > 0

    /** The step after this one is the final "Review and close". */
    val nextIsReview: Boolean
        get() {
            val steps = flow()
            val index = steps.indexOf(step)
            return index >= 0 && index + 1 == steps.lastIndex
        }

    fun next() {
        if (!canGoNext) return
        val steps = flow()
        val index = steps.indexOf(step)
        if (index < 0 || index >= steps.lastIndex) return
        step = steps[index + 1]
        if (step == CloseStep.REVIEW) viewModelScope.launch { refreshPreview() }
    }

    fun back() {
        val steps = flow()
        val index = steps.indexOf(step)
        if (index > 0) step = steps[index - 1]
    }

    // The count part of the report as it stands now; null until the count is checked.
    private fun currentCount(): ReportCount? {
        val c = counted ?: return null
        val e = expected ?: return null
        return ReportCount(
            expected = e,
            sinceLastCount = expectedSinceCount,
            counted = c,
            note = cleanCountNote,
            tolerance = tolerance,
            takenOut = takenOut,
            leftInDrawer = leftInDrawer(c, takenOut)
        )
    }

    fun messageShown() {
        message = null
    }

    private suspend fun refreshPreview() {
        val current = book ?: return
        val user = session.currentAppUser()
        val (carried, cancelled) = splitBills(bills, decisions())
        pendingReview = dao.pendingSince(current.openedAt)
        val moment = clock.moment()
        preview = buildClosingReport(
            book = current,
            aggregates = dao.aggregates(current),
            closedAt = moment.millis,
            closedBusinessDate = moment.day,
            closedBy = user?.name,
            closedByStaff = user?.role == UserRole.STAFF,
            unreviewed = if (user?.role == UserRole.STAFF) pendingReview else 0,
            carried = carried,
            cancelled = cancelled,
            count = currentCount()
        )
    }

    /** "Save a copy to phone" on the closing screen: Admin only, like the Backup screen. */
    fun onPhoneBackupPicked(uri: Uri) {
        if (phoneBackupBusy) return
        phoneBackupBusy = true
        viewModelScope.launch {
            try {
                val user = session.currentAppUser()
                val ok = user != null && user.role == UserRole.ADMIN && backupManager.createBackup(uri)
                message = if (ok) R.string.backup_saved else R.string.backup_failed
            } finally {
                phoneBackupBusy = false
            }
        }
    }

    /** The closing step: needs the signed-in person's own PIN. */
    fun close(pin: String) {
        val current = book ?: return
        val countedNow = counted ?: return
        if (step != CloseStep.REVIEW || busy) return
        pinLockedSeconds = 0
        busy = true
        viewModelScope.launch {
            try {
                val user = session.currentAppUser()
                if (user == null || !canAccess(user.toSummary(), AppArea.CLOSE_BOOK)) {
                    step = CloseStep.NOT_ALLOWED
                    return@launch
                }
                // The count of wrong tries is kept on the phone, shared with the lock screen (G4.5).
                when (val gate = pinGate.check(user, pin)) {
                    PinResult.Ok -> pinWrong = false
                    PinResult.Wrong -> {
                        pinWrong = true
                        return@launch
                    }
                    is PinResult.Locked -> {
                        pinLockedSeconds = gate.seconds
                        pinWrong = false
                        return@launch
                    }
                }
                val moment = clock.awaitMoment()
                val result = dao.closeBook(
                    ClosePlan(
                        bookId = current.id,
                        closedAt = moment.millis,
                        closedBusinessDate = moment.day,
                        who = user.toAuditWho(),
                        decisions = decisions(),
                        counted = countedNow,
                        countNote = cleanCountNote,
                        takenOut = takenOut
                    )
                )
                when (result) {
                    is CloseResult.Closed -> {
                        report = result.report
                        // The book is closed: back it up now (into the Admin's folder, if there is one).
                        backupManager.startAutoBackup()
                        step = CloseStep.DONE
                    }
                    CloseResult.NotOpen -> step = CloseStep.NOTHING_OPEN
                    CloseResult.NotAllowed -> step = CloseStep.NOT_ALLOWED
                    is CloseResult.ReviewPending -> {
                        pendingReview = result.count
                        message = R.string.close_review_pending
                    }
                    is CloseResult.CountInvalid -> {
                        // Most likely a sale or expense changed the expected cash while the count was being
                        // checked: show the figures of this moment on the count step.
                        message = R.string.close_count_invalid
                        val info = dao.expectedForCount(current)
                        expected = info.expected
                        expectedSinceCount = info.sinceLastCount
                        step = CloseStep.COUNT
                    }
                    CloseResult.BillsChanged -> {
                        message = R.string.close_bills_changed
                        step = CloseStep.LOADING
                        load()
                    }
                }
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                message = R.string.close_failed
            } finally {
                busy = false
            }
        }
    }
}
