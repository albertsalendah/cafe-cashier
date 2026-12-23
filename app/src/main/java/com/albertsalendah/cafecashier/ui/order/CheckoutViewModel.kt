package com.albertsalendah.cafecashier.ui.order

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.albertsalendah.cafecashier.R
import com.albertsalendah.cafecashier.data.BusinessClock
import com.albertsalendah.cafecashier.data.db.BookDao
import com.albertsalendah.cafecashier.data.db.HandoverSaveResult
import com.albertsalendah.cafecashier.data.db.IncomingChoice
import com.albertsalendah.cafecashier.data.db.NoOpenBookException
import com.albertsalendah.cafecashier.data.db.OrderDiscount
import com.albertsalendah.cafecashier.data.db.OrderDiscountDao
import com.albertsalendah.cafecashier.data.db.SaleWriteDao
import com.albertsalendah.cafecashier.data.db.Settings
import com.albertsalendah.cafecashier.data.db.SettingsDao
import com.albertsalendah.cafecashier.data.db.toActor
import com.albertsalendah.cafecashier.data.db.toSummary
import com.albertsalendah.cafecashier.domain.AppliedDiscount
import com.albertsalendah.cafecashier.domain.HandoverNeed
import com.albertsalendah.cafecashier.domain.MAX_AUDIT_NOTE_LENGTH
import com.albertsalendah.cafecashier.domain.OrderDraft
import com.albertsalendah.cafecashier.domain.PricingSettings
import com.albertsalendah.cafecashier.domain.SaleAmounts
import com.albertsalendah.cafecashier.domain.UserRole
import com.albertsalendah.cafecashier.domain.buildSale
import com.albertsalendah.cafecashier.domain.openBookAgeDays
import com.albertsalendah.cafecashier.domain.cleanAuditNote
import com.albertsalendah.cafecashier.domain.calculateSale
import com.albertsalendah.cafecashier.domain.discountWithinCap
import com.albertsalendah.cafecashier.domain.maxDiscountPercent
import com.albertsalendah.cafecashier.domain.pricing
import com.albertsalendah.cafecashier.domain.toAuditWho
import com.albertsalendah.cafecashier.domain.toCalcLines
import com.albertsalendah.cafecashier.ui.book.BlindCountInput
import com.albertsalendah.cafecashier.ui.session.SessionHolder
import kotlinx.coroutines.flow.MutableSharedFlow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharedFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asSharedFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.launch
import kotlin.coroutines.cancellation.CancellationException

// Where the checkout is: still choosing, writing to the database, or paid (with what to show).
sealed interface PayState {
    data object Editing : PayState
    data object Saving : PayState
    data class Paid(val saleId: Long, val total: Long, val cashReceived: Long, val change: Long) : PayState
}

// Longest cash amount that can be typed (digits). Plenty for rupiah and far from overflowing a Long.
private const val MAX_CASH_DIGITS = 12

class CheckoutViewModel(
    private val settingsDao: SettingsDao,
    private val orderDiscountDao: OrderDiscountDao,
    private val bookDao: BookDao,
    private val saleWriteDao: SaleWriteDao,
    private val holder: OrderDraftHolder,
    private val businessClock: BusinessClock,
    private val session: SessionHolder
) : ViewModel() {

    val draft: StateFlow<OrderDraft> = holder.draft

    // The named order discounts the signed-in person may pick (tier 2, findings §2): an Admin any, staff
    // with the "Apply discount" switch those up to their max percent, anyone else none (the picker is then
    // hidden). null until the first load.
    val discounts: StateFlow<List<OrderDiscount>?> = combine(
        orderDiscountDao.observeAll(),
        session.currentUser
    ) { list, user ->
        val max = user?.let(::maxDiscountPercent)
        // Hidden (archived) presets are never offered.
        if (max == null) emptyList() else list.filter { !it.archived && it.percent <= max }
    }.stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), null)

    private val _selectedDiscountId = MutableStateFlow<Long?>(null)
    val selectedDiscountId: StateFlow<Long?> = _selectedDiscountId.asStateFlow()

    // The chosen discount as the calculator needs it. If it was hidden meanwhile, none applies.
    val amounts: StateFlow<SaleAmounts> = orderAmounts(
        holder.draft,
        settingsDao.observe(),
        combine(discounts, _selectedDiscountId) { list, id ->
            list?.firstOrNull { it.id == id }?.percent
        }
    ).stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), SaleAmounts.ZERO)

    // The pricing settings, for the labels next to the amounts: "Tax (10%)", "Service (5%)". Same settings
    // row the amounts use.
    val pricing: StateFlow<PricingSettings> = settingsDao.observe()
        .map { (it ?: Settings()).pricing() }
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), PricingSettings())

    // What was typed in the cash field: digits only.
    private val _cashText = MutableStateFlow("")
    val cashText: StateFlow<String> = _cashText.asStateFlow()

    // ---- handover of the drawer (findings N5, H1) ----
    // A person who is not the book's current cashier must accept or dispute the previous cashier's count, or
    // count alone when nobody counted, before taking a payment. Orders and saved bills are never interrupted.
    private val _handover = MutableStateFlow<HandoverNeed>(HandoverNeed.None)
    val handover: StateFlow<HandoverNeed> = _handover.asStateFlow()

    // The blind count of the "count alone" case (H1).
    val countInput = BlindCountInput()

    private val _disputing = MutableStateFlow(false)
    val disputing: StateFlow<Boolean> = _disputing.asStateFlow()
    private val _disputeText = MutableStateFlow("")
    val disputeText: StateFlow<String> = _disputeText.asStateFlow()
    private val _disputeNote = MutableStateFlow("")
    val disputeNote: StateFlow<String> = _disputeNote.asStateFlow()
    private val _handoverBusy = MutableStateFlow(false)
    val handoverBusy: StateFlow<Boolean> = _handoverBusy.asStateFlow()

    init {
        refreshHandover()
    }

    fun refreshHandover() {
        viewModelScope.launch {
            val user = session.currentAppUser()
            _handover.value = if (user == null) HandoverNeed.None else bookDao.handoverNeedFor(user.id)
        }
    }

    fun startDispute() {
        _disputeText.value = ""
        _disputeNote.value = ""
        _disputing.value = true
    }

    fun cancelDispute() {
        _disputing.value = false
    }

    fun setDisputeText(text: String) {
        _disputeText.value = text.filter { it.isDigit() }.take(MAX_CASH_DIGITS)
    }

    fun setDisputeNote(text: String) {
        _disputeNote.value = text.take(MAX_AUDIT_NOTE_LENGTH)
    }

    val canSendDispute: Boolean
        get() = _disputeText.value.isNotEmpty() && cleanAuditNote(_disputeNote.value) != null

    fun acceptHandover() = saveHandover(IncomingChoice.ACCEPT, null, null)

    fun sendDispute() {
        if (!canSendDispute) return
        saveHandover(IncomingChoice.DISPUTE, _disputeText.value.toLongOrNull(), _disputeNote.value)
    }

    /** The blind count when nobody counted: shows the expected cash and the difference, then final. */
    fun checkAloneCount() {
        viewModelScope.launch {
            val book = bookDao.getOpenBook() ?: return@launch
            countInput.reveal(bookDao.expectedSinceLastCount(book), bookDao.countTolerance() ?: 0L)
        }
    }

    fun saveAloneCount() {
        val counted = countInput.counted ?: return
        if (!countInput.done) return
        saveHandover(IncomingChoice.COUNT_ALONE, counted, countInput.cleanNote)
    }

    private fun saveHandover(choice: IncomingChoice, counted: Long?, note: String?) {
        if (_handoverBusy.value) return
        _handoverBusy.value = true
        viewModelScope.launch {
            try {
                val result = bookDao.recordIncoming(
                    choice, counted, note, session.currentAppUser()?.toAuditWho(), businessClock.now()
                )
                when (result) {
                    HandoverSaveResult.SAVED -> {
                        _disputing.value = false
                        refreshHandover()
                    }
                    // Things changed meanwhile (another cashier, the book closed): look again.
                    HandoverSaveResult.NOT_NEEDED, HandoverSaveResult.NO_OPEN_BOOK -> refreshHandover()
                    HandoverSaveResult.NOTE_REQUIRED -> {
                        _messages.tryEmit(R.string.close_count_invalid)
                        bookDao.getOpenBook()?.let { countInput.updateExpected(bookDao.expectedSinceLastCount(it)) }
                    }
                    HandoverSaveResult.NOT_ALLOWED, HandoverSaveResult.BAD_COUNT ->
                        _messages.tryEmit(R.string.handover_save_failed)
                }
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                _messages.tryEmit(R.string.handover_save_failed)
            } finally {
                _handoverBusy.value = false
            }
        }
    }

    private val _payState = MutableStateFlow<PayState>(PayState.Editing)
    val payState: StateFlow<PayState> = _payState.asStateFlow()

    private val _messages = MutableSharedFlow<Int>(extraBufferCapacity = 1)
    val messages: SharedFlow<Int> = _messages.asSharedFlow()

    // Tapping the chosen discount again takes it off. A staff member whose total discount cap would be
    // passed by this one is told so and the discount is not selected (H3).
    fun selectDiscount(id: Long?) {
        if (id == null || id == _selectedDiscountId.value) {
            _selectedDiscountId.value = null
            return
        }
        viewModelScope.launch {
            val percent = discounts.value?.firstOrNull { it.id == id }?.percent ?: return@launch
            val user = session.currentAppUser()
            val pricing = (settingsDao.get() ?: Settings()).pricing()
            val current = holder.draft.value
            val amount = calculateSale(current.toCalcLines(), percent, current.orderType, pricing).orderDiscountAmount
            if (discountWithinCap(user?.role, user?.discountCapPerBook, staffDiscountUsedInBook(user?.id), amount)) {
                _selectedDiscountId.value = id
            } else {
                _messages.tryEmit(R.string.discount_limit_reached)
            }
        }
    }

    // H3: how much order discount this person has already given in the open book (their PAID sales with a
    // staff discount; voided sales left out; a refund gives no room back). No open book: nothing given yet.
    private suspend fun staffDiscountUsedInBook(userId: Long?): Long {
        if (userId == null) return 0L
        val book = bookDao.getOpenBook() ?: return 0L
        return bookDao.staffDiscountUsed(book.id, userId)
    }

    fun setCashText(text: String) {
        _cashText.value = text.filter { it.isDigit() }.take(MAX_CASH_DIGITS)
    }

    // An empty field counts as 0 (so a total of 0, e.g. a 100% discount, can still be confirmed).
    fun cashAmount(text: String): Long = text.toLongOrNull() ?: 0L

    // Q18: the book is still open from an earlier date and nobody has acknowledged it today. Returns the date the
    // book was opened on (to show), or null when no acknowledgement is needed.
    suspend fun dateAckNeeded(): Long? {
        val book = bookDao.getOpenBook() ?: return null
        val today = businessClock.today()
        if (openBookAgeDays(book.openedBusinessDate, today) < 1 || NewDateAck.ackedDay == today) return null
        return book.openedBusinessDate
    }

    fun acknowledgeDate() {
        NewDateAck.ackedDay = businessClock.today()
    }

    // Pay in cash: saves the order (a new sale, or the opened bill) as PAID in one transaction.
    // Guarded so a double tap can't pay twice. On success the draft is cleared and the state
    // becomes Paid; on failure nothing was saved and the cashier can try again.
    fun pay() {
        if (_payState.value != PayState.Editing) return
        if (_handover.value !is HandoverNeed.None) return
        val current = holder.draft.value
        if (current.activeLines.isEmpty()) return
        val total = amounts.value.total
        val cash = cashAmount(_cashText.value)
        if (cash < total) return
        _payState.value = PayState.Saving
        viewModelScope.launch {
            try {
                val s = settingsDao.get() ?: Settings()
                val pricing = s.pricing()
                // Read straight from the database, not from the screen's state, and check again who is
                // signed in right now and what they may give.
                val user = session.currentAppUser()
                // Nobody signed in (locked, or deactivated meanwhile): nothing is saved, so no sale ever has
                // no name on it (G1.1).
                if (user == null) {
                    _messages.tryEmit(R.string.not_signed_in)
                    _payState.value = PayState.Editing
                    return@launch
                }
                // The handover is checked again at the moment of payment (something may have changed).
                if (bookDao.handoverNeedFor(user.id) !is HandoverNeed.None) {
                    refreshHandover()
                    _payState.value = PayState.Editing
                    return@launch
                }
                val chosenId = _selectedDiscountId.value
                val chosen = orderDiscountDao.observeAll().first().firstOrNull { it.id == chosenId }
                val discount = chosen?.takeIf { !it.archived }?.let { AppliedDiscount(it.name, it.percent) }
                val max = user?.toSummary()?.let(::maxDiscountPercent)
                // A chosen preset that was hidden meanwhile is refused like one that is not allowed.
                val hiddenMeanwhile = chosenId != null && discount == null
                if (hiddenMeanwhile || (discount != null && (max == null || discount.percent > max))) {
                    _messages.tryEmit(R.string.discount_not_allowed)
                    _selectedDiscountId.value = null
                    _payState.value = PayState.Editing
                    return@launch
                }
                // Recompute from the very draft being saved, so what is stored is what was calculated.
                val finalAmounts = calculateSale(current.toCalcLines(), discount?.percent, current.orderType, pricing)
                // The staff total cap (H3), checked again at payment: if it is passed, the discount is taken off
                // and the cashier can pay at full price.
                if (!discountWithinCap(
                        user?.role, user?.discountCapPerBook,
                        staffDiscountUsedInBook(user?.id), finalAmounts.orderDiscountAmount
                    )
                ) {
                    _messages.tryEmit(R.string.discount_limit_reached)
                    _selectedDiscountId.value = null
                    _payState.value = PayState.Editing
                    return@launch
                }
                if (cash < finalAmounts.total) {
                    _payState.value = PayState.Editing
                    return@launch
                }
                // The time and the business date come from one instant (G0.2).
                val moment = businessClock.awaitMoment()
                val built = buildSale(
                    draft = current,
                    amounts = finalAmounts,
                    pricing = pricing,
                    pricingVersion = s.pricingVersion,
                    discount = discount,
                    now = moment.millis,
                    cashReceived = cash,
                    by = user.toActor(),
                    discountByStaff = user.role == UserRole.STAFF
                )
                val id = saleWriteDao.saveSale(built.sale, built.items, moment.day, user.id, built.options)
                if (id == null) {
                    _messages.tryEmit(R.string.bill_not_open)
                    _payState.value = PayState.Editing
                } else {
                    holder.clear()
                    _payState.value = PayState.Paid(id, finalAmounts.total, cash, cash - finalAmounts.total)
                }
            } catch (e: CancellationException) {
                throw e
            } catch (e: NoOpenBookException) {
                // Nothing was saved: no book is open (it was closed meanwhile). The screen offers to open one.
                _messages.tryEmit(R.string.book_needed_for_payment)
                _payState.value = PayState.Editing
            } catch (e: Exception) {
                _messages.tryEmit(R.string.pay_failed)
                _payState.value = PayState.Editing
            }
        }
    }
}
