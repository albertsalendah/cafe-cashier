package com.albertsalendah.cafecashier.ui.book

import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateListOf
import androidx.compose.runtime.mutableStateMapOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.albertsalendah.cafecashier.R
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
import com.albertsalendah.cafecashier.domain.UserRole
import com.albertsalendah.cafecashier.domain.buildClosingReport
import com.albertsalendah.cafecashier.domain.canAccess
import com.albertsalendah.cafecashier.domain.cleanAuditNote
import com.albertsalendah.cafecashier.domain.decisionsComplete
import com.albertsalendah.cafecashier.domain.remainingLockoutMillis
import com.albertsalendah.cafecashier.domain.splitBills
import com.albertsalendah.cafecashier.domain.toAuditWho
import com.albertsalendah.cafecashier.domain.verifySecret
import com.albertsalendah.cafecashier.ui.session.SessionHolder
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import kotlin.coroutines.cancellation.CancellationException

enum class CloseStep { LOADING, BILLS, REVIEW, DONE, NOTHING_OPEN, NOT_ALLOWED }

// The closing flow (findings §4): 1) every open bill is carried over or cancelled (with a reason),
// 2) "Review and close": the figures, the person's own PIN, then the red Close button. Nothing is frozen
// until the PIN is accepted. The rules are checked here with the person signed in at that moment, and again
// inside the close transaction (BookDao.closeBook). The blind count and the cash taken out are added by
// Phase 4c; until then the close records no counted cash.
class CloseBookViewModel(
    private val dao: BookDao,
    private val session: SessionHolder,
    private val clock: BusinessClock
) : ViewModel() {

    var step by mutableStateOf(CloseStep.LOADING)
        private set
    var book by mutableStateOf<Book?>(null)
        private set
    var bills by mutableStateOf<List<Sale>>(emptyList())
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

    var busy by mutableStateOf(false)
        private set
    var pinWrong by mutableStateOf(false)
        private set
    var pinLockedSeconds by mutableStateOf(0L)
        private set
    var message by mutableStateOf<Int?>(null)
        private set

    // Wrong PINs typed on this screen; after a few, the same waiting times as the lock screen.
    private var failedPins = 0
    private var lastPinFailureAt = 0L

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
            // Bills that are gone (paid or cancelled elsewhere) lose their choice.
            cancelReasons.keys.retainAll(bills.map { it.id }.toSet())
            step = if (bills.isEmpty()) CloseStep.REVIEW else CloseStep.BILLS
            if (step == CloseStep.REVIEW) refreshPreview()
        }
    }

    fun carryAll() {
        cancelReasons.clear()
    }

    fun setCancel(saleId: Long, cancel: Boolean) {
        if (cancel) cancelReasons.putIfAbsent(saleId, "") else cancelReasons.remove(saleId)
    }

    fun setReason(saleId: Long, text: String) {
        if (saleId in cancelReasons) cancelReasons[saleId] = text.take(200)
    }

    private fun decisions(): List<BillDecision> = bills.map { sale ->
        val reason = cancelReasons[sale.id]
        BillDecision(sale.id, if (reason == null) null else (cleanAuditNote(reason) ?: ""))
    }

    /** Every cancelled bill has a reason. */
    fun billsComplete(): Boolean = decisionsComplete(bills.map { it.id }, decisions())

    fun next() {
        if (step != CloseStep.BILLS || !billsComplete()) return
        step = CloseStep.REVIEW
        viewModelScope.launch { refreshPreview() }
    }

    fun back() {
        if (step == CloseStep.REVIEW && bills.isNotEmpty()) step = CloseStep.BILLS
    }

    fun messageShown() {
        message = null
    }

    private suspend fun refreshPreview() {
        val current = book ?: return
        val user = session.currentAppUser()
        val (carried, cancelled) = splitBills(bills, decisions())
        pendingReview = dao.pendingSince(current.openedAt)
        preview = buildClosingReport(
            book = current,
            aggregates = dao.aggregates(current.id),
            closedAt = clock.now(),
            closedBusinessDate = clock.today(),
            closedBy = user?.name,
            closedByStaff = user?.role == UserRole.STAFF,
            unreviewed = if (user?.role == UserRole.STAFF) pendingReview else 0,
            carried = carried,
            cancelled = cancelled
        )
    }

    /** The closing step: needs the signed-in person's own PIN. */
    fun close(pin: String) {
        val current = book ?: return
        if (step != CloseStep.REVIEW || busy) return
        val wait = remainingLockoutMillis(failedPins, lastPinFailureAt, System.currentTimeMillis())
        if (wait > 0) {
            pinLockedSeconds = (wait + 999) / 1000
            pinWrong = false
            return
        }
        pinLockedSeconds = 0
        busy = true
        viewModelScope.launch {
            try {
                val user = session.currentAppUser()
                if (user == null || !canAccess(user.toSummary(), AppArea.CLOSE_BOOK)) {
                    step = CloseStep.NOT_ALLOWED
                    return@launch
                }
                val ok = withContext(Dispatchers.Default) { verifySecret(pin, user.pinSalt, user.pinHash) }
                if (!ok) {
                    failedPins++
                    lastPinFailureAt = System.currentTimeMillis()
                    pinWrong = true
                    return@launch
                }
                failedPins = 0
                pinWrong = false
                val result = dao.closeBook(
                    ClosePlan(
                        bookId = current.id,
                        closedAt = clock.now(),
                        closedBusinessDate = clock.today(),
                        who = user.toAuditWho(),
                        decisions = decisions()
                    )
                )
                when (result) {
                    is CloseResult.Closed -> {
                        report = result.report
                        step = CloseStep.DONE
                    }
                    CloseResult.NotOpen -> step = CloseStep.NOTHING_OPEN
                    is CloseResult.ReviewPending -> {
                        pendingReview = result.count
                        message = R.string.close_review_pending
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
