package com.albertsalendah.cafecashier.ui.sales

import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.albertsalendah.cafecashier.data.BusinessClock
import com.albertsalendah.cafecashier.data.db.BookDao
import com.albertsalendah.cafecashier.data.db.IssueRefundResult
import com.albertsalendah.cafecashier.data.db.Refund
import com.albertsalendah.cafecashier.data.db.RefundDao
import com.albertsalendah.cafecashier.data.db.Sale
import com.albertsalendah.cafecashier.data.db.SaleDao
import com.albertsalendah.cafecashier.data.db.SaleItem
import com.albertsalendah.cafecashier.data.db.SaleItemDao
import com.albertsalendah.cafecashier.data.db.SaleItemOption
import com.albertsalendah.cafecashier.data.db.SaleItemOptionDao
import com.albertsalendah.cafecashier.data.db.SaleWriteDao
import com.albertsalendah.cafecashier.data.db.toActor
import com.albertsalendah.cafecashier.domain.UserRole
import com.albertsalendah.cafecashier.domain.cleanAuditNote
import com.albertsalendah.cafecashier.domain.canShareReceipt
import com.albertsalendah.cafecashier.domain.cleanVoidReason
import com.albertsalendah.cafecashier.ui.session.SessionHolder
import com.albertsalendah.cafecashier.ui.users.PinGate
import com.albertsalendah.cafecashier.ui.users.PinResult
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.launch
import kotlin.coroutines.cancellation.CancellationException

// [options] are the add-ons of the lines (sale_item_option rows, #13); a line without rows shows its display text.
data class SaleDetailState(val sale: Sale, val items: List<SaleItem>, val options: List<SaleItemOption> = emptyList())

/** What the void dialog shows about the PIN check (see SaleDetailViewModel.void). */
data class VoidPinState(
    val busy: Boolean = false,
    val pinWrong: Boolean = false,
    val lockedSeconds: Long = 0,
    val finished: Boolean = false
)

enum class RefundFormError { NOT_ALLOWED, NO_OPEN_BOOK, NOT_PAID, NOTHING_LEFT, BAD_AMOUNT, OVER_MAX, REASON_REQUIRED, FAILED }

/**
 * The refund being typed (Admin, Phase 4c-3b). Held here so it survives rotation and the below-zero question.
 * The PIN is typed in the dialog and never stored; [pinCheckedFor] remembers whose PIN was already accepted,
 * so "Continue" after the below-zero question does not ask for it again.
 */
data class RefundForm(
    val token: Long,
    val amountText: String = "",
    val reason: String = "",
    val busy: Boolean = false,
    val pinWrong: Boolean = false,
    val pinLockedSeconds: Long = 0,
    val pinCheckedFor: Long? = null,
    val askNegative: Boolean = false,       // the "drawer would go below zero" question is showing
    val negativeAccepted: Boolean = false,  // they chose Continue
    val error: RefundFormError? = null
) {
    val amount: Long get() = amountText.toLongOrNull() ?: 0L

    fun canSave(left: Long): Boolean = !busy && amount in 1..left && cleanAuditNote(reason) != null
}

// Voiding is Admin only (tier 3). The screen hides the button for others, and [void] checks again here,
// with the person signed in at that moment, who is also recorded on the sale.
// (A void also asks for the Admin's PIN again, H2: see [pinGate].) Only while the sale's book is
// open and the sale has no refund: see [voidable] and SaleWriteDao.voidPaidSale.
//
// Refunds (Phase 4c-3b) are Admin only with the Admin's PIN, need an open book, and are checked again in
// RefundDao.issueRefund.
class SaleDetailViewModel(
    private val saleId: Long,
    saleDao: SaleDao,
    saleItemDao: SaleItemDao,
    saleItemOptionDao: SaleItemOptionDao,
    private val saleWriteDao: SaleWriteDao,
    bookDao: BookDao,
    private val refundDao: RefundDao,
    private val businessClock: BusinessClock,
    private val session: SessionHolder,
    private val now: () -> Long = System::currentTimeMillis
) : ViewModel() {

    // null = still loading or the sale doesn't exist (the screen shows "not found" after a moment of spinner;
    // see [loaded]).
    val state: StateFlow<SaleDetailState?> = combine(
        saleDao.observeById(saleId),
        saleItemDao.observeBySale(saleId),
        saleItemOptionDao.observeBySale(saleId)
    ) { sale, items, options -> sale?.let { SaleDetailState(it, items, options) } }
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), null)

    /** The refunds of this sale, oldest first (any book). */
    val refunds: StateFlow<List<Refund>> = refundDao.observeForSale(saleId)
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), emptyList())

    /** A refund is recorded in the open book, so it needs one (findings §4). */
    val bookOpen: StateFlow<Boolean> = bookDao.observeOpenBook().map { it != null }
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), false)

    // A paid sale can be voided only while its own book is open (findings §3): once the book is closed
    // its report is frozen. A sale with no book (from before books) can no longer be voided. A sale with a
    // refund is never voided (the same money would be undone twice).
    val voidable: StateFlow<Boolean> = combine(
        saleDao.observeById(saleId),
        bookDao.observeOpenBook(),
        refundDao.observeForSale(saleId)
    ) { sale, open, refunds -> sale?.bookId != null && sale.bookId == open?.id && refunds.isEmpty() }
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), false)

    // Receipt reprint (Phase 7d, design D5): staff only for a PAID sale of the open book, an Admin for any paid
    // sale (a voided one then carries the VOID stamp). The screen offers the buttons only when this is true.
    val receiptAllowed: StateFlow<Boolean> = combine(
        saleDao.observeById(saleId),
        bookDao.observeOpenBook(),
        session.currentUser
    ) { sale, open, user -> sale != null && canShareReceipt(user?.role == UserRole.ADMIN, sale, open?.id) }
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), false)

    // A refund slip is Admin only (the refund itself is).
    val refundSlipAllowed: StateFlow<Boolean> = session.currentUser.map { it?.role == UserRole.ADMIN }
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), false)

    private val _voiding = MutableStateFlow(false)
    val voiding: StateFlow<Boolean> = _voiding.asStateFlow()

    private val _failed = MutableStateFlow(false)
    val failed: StateFlow<Boolean> = _failed.asStateFlow()

    fun failureShown() {
        _failed.value = false
    }

    // The "type your PIN again" part of the void dialog (Phase 5a, H2): [finished] tells the screen to close it.
    var voidPinState by mutableStateOf(VoidPinState())
        private set

    /** The void dialog was closed (cancelled, or it finished). */
    fun voidDialogClosed() {
        if (!_voiding.value) voidPinState = VoidPinState()
    }

    // Voids the paid sale. Needs a reason (blank is refused) and the Admin's own PIN typed again. The sale
    // stays in the history, marked as voided, and no longer counts in the closing cash or the reports.
    // Does nothing twice.
    fun void(reason: String, pin: String) {
        val clean = cleanVoidReason(reason) ?: return
        if (pin.isEmpty() || _voiding.value) return
        _voiding.value = true
        voidPinState = VoidPinState(busy = true)
        viewModelScope.launch {
            var next = VoidPinState(finished = true)
            try {
                val user = session.currentAppUser()
                if (user == null || user.role != UserRole.ADMIN) {
                    _failed.value = true
                } else {
                    when (val gate = pinGate.check(user, pin)) {
                        PinResult.Ok -> {
                            val ok = saleWriteDao.voidPaidSale(saleId, clean, now(), by = user.toActor(), byRole = user.role)
                            if (!ok) _failed.value = true
                        }
                        PinResult.Wrong -> next = VoidPinState(pinWrong = true)
                        is PinResult.Locked -> next = VoidPinState(lockedSeconds = gate.seconds)
                    }
                }
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                _failed.value = true
            } finally {
                _voiding.value = false
            }
            voidPinState = next
        }
    }

    // ---- refund (Admin, Admin PIN) ----

    var refundForm by mutableStateOf<RefundForm?>(null)
        private set

    private var nextToken = 0L
    private val pinGate = PinGate()

    /** The snackbar "Refund saved" after the dialog closed. */
    private val _refundSaved = MutableStateFlow(false)
    val refundSaved: StateFlow<Boolean> = _refundSaved.asStateFlow()

    fun refundSavedShown() {
        _refundSaved.value = false
    }

    fun openRefundForm() {
        if (refundForm == null) refundForm = RefundForm(token = ++nextToken)
    }

    fun closeRefundForm() {
        if (refundForm?.busy == false) refundForm = null
    }

    // Any change to the amount or the reason asks the below-zero question again.
    fun editRefund(change: (RefundForm) -> RefundForm) {
        val current = refundForm ?: return
        if (current.busy) return
        refundForm = change(current).copy(error = null, negativeAccepted = false, askNegative = false)
    }

    fun continueNegativeRefund() {
        val current = refundForm ?: return
        refundForm = current.copy(askNegative = false, negativeAccepted = true)
        submitRefund(pin = null)
    }

    fun declineNegativeRefund() {
        val current = refundForm ?: return
        refundForm = current.copy(askNegative = false, negativeAccepted = false)
    }

    fun saveRefund(pin: String) {
        if (pin.isEmpty()) return
        submitRefund(pin)
    }

    // [pin] is null only after the below-zero question, when the same Admin's PIN was accepted already.
    private fun submitRefund(pin: String?) {
        val current = refundForm ?: return
        if (current.busy) return
        refundForm = current.copy(busy = true, error = null, pinWrong = false, pinLockedSeconds = 0)
        viewModelScope.launch {
            var result: IssueRefundResult? = null
            var wrongPin = false
            var lockedSeconds = 0L
            var checkedFor = current.pinCheckedFor
            try {
                val user = session.currentAppUser()
                if (user == null || user.role != UserRole.ADMIN) {
                    result = IssueRefundResult.NOT_ALLOWED
                } else {
                    val pinOk = if (pin == null) {
                        checkedFor == user.id
                    } else {
                        when (val gate = pinGate.check(user, pin)) {
                            PinResult.Ok -> true
                            PinResult.Wrong -> {
                                wrongPin = true
                                false
                            }
                            is PinResult.Locked -> {
                                lockedSeconds = gate.seconds
                                false
                            }
                        }
                    }
                    if (pinOk) {
                        checkedFor = user.id
                        // The time and the business date come from one instant (G0.2).
                        val moment = businessClock.awaitMoment()
                        result = refundDao.issueRefund(
                            saleId = saleId,
                            amount = current.amount,
                            reason = current.reason,
                            userId = user.id,
                            now = moment.millis,
                            businessDate = moment.day,
                            acceptNegative = current.negativeAccepted
                        )
                    } else if (pin == null) {
                        wrongPin = true     // the PIN must be typed again (another person signed in meanwhile)
                    }
                }
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                result = null
            }
            val shown = refundForm?.takeIf { it.token == current.token } ?: return@launch
            refundForm = when {
                result == IssueRefundResult.SAVED -> null
                result == IssueRefundResult.NEGATIVE_CASH ->
                    shown.copy(busy = false, askNegative = true, pinCheckedFor = checkedFor)
                wrongPin -> shown.copy(busy = false, pinWrong = true, pinCheckedFor = null)
                lockedSeconds > 0 -> shown.copy(busy = false, pinLockedSeconds = lockedSeconds, pinCheckedFor = null)
                else -> shown.copy(busy = false, error = refundErrorFor(result), pinCheckedFor = checkedFor)
            }
            if (result == IssueRefundResult.SAVED) _refundSaved.value = true
        }
    }

    private fun refundErrorFor(result: IssueRefundResult?): RefundFormError = when (result) {
        IssueRefundResult.NOT_ALLOWED -> RefundFormError.NOT_ALLOWED
        IssueRefundResult.NO_OPEN_BOOK -> RefundFormError.NO_OPEN_BOOK
        IssueRefundResult.NOT_PAID -> RefundFormError.NOT_PAID
        IssueRefundResult.NOTHING_LEFT -> RefundFormError.NOTHING_LEFT
        IssueRefundResult.BAD_AMOUNT -> RefundFormError.BAD_AMOUNT
        IssueRefundResult.OVER_MAX -> RefundFormError.OVER_MAX
        IssueRefundResult.REASON_REQUIRED -> RefundFormError.REASON_REQUIRED
        IssueRefundResult.SAVED, IssueRefundResult.NEGATIVE_CASH, null -> RefundFormError.FAILED
    }
}
