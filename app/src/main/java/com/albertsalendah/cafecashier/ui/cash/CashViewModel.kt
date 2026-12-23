package com.albertsalendah.cafecashier.ui.cash

import android.net.Uri
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.albertsalendah.cafecashier.data.BusinessClock
import com.albertsalendah.cafecashier.data.MAX_RECEIPT_SIDE
import com.albertsalendah.cafecashier.data.ProductImageStore
import com.albertsalendah.cafecashier.data.db.AddExpenseResult
import com.albertsalendah.cafecashier.data.db.AddCorrectionResult
import com.albertsalendah.cafecashier.data.db.AddMovementResult
import com.albertsalendah.cafecashier.data.db.Book
import com.albertsalendah.cafecashier.data.db.BookDao
import com.albertsalendah.cafecashier.data.db.CancelExpenseResult
import com.albertsalendah.cafecashier.data.db.CashDao
import com.albertsalendah.cafecashier.data.db.CashDirection
import com.albertsalendah.cafecashier.data.db.CashMovement
import com.albertsalendah.cafecashier.data.db.CashMovementReason
import com.albertsalendah.cafecashier.data.db.CorrectionEntry
import com.albertsalendah.cafecashier.data.db.CorrectionKind
import com.albertsalendah.cafecashier.data.db.Expense
import com.albertsalendah.cafecashier.data.db.ExpenseCategory
import com.albertsalendah.cafecashier.data.db.ExpenseCategoryDao
import com.albertsalendah.cafecashier.data.db.ExpensePool
import com.albertsalendah.cafecashier.data.db.RefundDao
import com.albertsalendah.cafecashier.data.db.RefundLine
import com.albertsalendah.cafecashier.domain.AppArea
import com.albertsalendah.cafecashier.domain.DayClosing
import com.albertsalendah.cafecashier.domain.CorrectionInput
import com.albertsalendah.cafecashier.domain.UserRole
import com.albertsalendah.cafecashier.domain.buildExpense
import com.albertsalendah.cafecashier.domain.calculateClosing
import com.albertsalendah.cafecashier.domain.bookLabel
import com.albertsalendah.cafecashier.domain.canAccess
import com.albertsalendah.cafecashier.domain.checkCorrection
import com.albertsalendah.cafecashier.domain.correctionAsksMoneyMoved
import com.albertsalendah.cafecashier.domain.correctionMayHaveOldBook
import com.albertsalendah.cafecashier.domain.correctionTakesExpense
import com.albertsalendah.cafecashier.domain.cashReasonsFor
import com.albertsalendah.cafecashier.ui.session.SessionHolder
import com.albertsalendah.cafecashier.ui.users.PinGate
import com.albertsalendah.cafecashier.ui.users.PinResult
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.flatMapLatest
import kotlinx.coroutines.flow.flowOf
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.launch
import java.io.File
import kotlin.coroutines.cancellation.CancellationException

/** What the Cash tab shows: the drawer of the open book (findings §4). */
sealed interface CashUiState {
    data object Loading : CashUiState
    data object NoBook : CashUiState

    /**
     * [expenses] are all of the book's for an Admin, only their own for staff. [drawer] is null and
     * [movements] empty for staff: they never see the expected cash (blind count).
     */
    data class Open(
        val book: Book,
        val expenses: List<Expense>,
        val drawer: DayClosing?,
        val movements: List<CashMovement>,
        val corrections: List<CorrectionRow> = emptyList(),
        val refunds: List<RefundLine> = emptyList()
    ) : CashUiState
}

/** A correction entry of the open book with the label of the earlier book it points at. */
data class CorrectionRow(val entry: CorrectionEntry, val forBookLabel: String?)

enum class ExpenseFormError {
    NOT_ALLOWED, OPERATIONAL_ADMIN_ONLY, OVER_EACH_CAP, OVER_BOOK_CAP, NO_OPEN_BOOK, CATEGORY_GONE,
    PHOTO_FAILED, NO_CAMERA, FAILED
}

/**
 * The expense being typed. It lives here, not in the dialog, so it survives rotation, a trip to the camera
 * and the opening-cash editor (Q19: typed data is kept).
 */
data class ExpenseForm(
    val token: Long,                    // tells two forms apart (a photo may arrive after its form closed)
    val userId: Long,
    val isAdmin: Boolean,
    val categoryId: Long?,
    val pool: ExpensePool,
    val name: String = "",
    val amountText: String = "",
    val quantityText: String = "1",
    val photoName: String? = null,
    val importing: Boolean = false,
    val busy: Boolean = false,
    val askNegative: Boolean = false,       // the "drawer would go below zero" question is showing
    val negativeAccepted: Boolean = false,  // they chose Continue: a reason is now required
    val negativeReason: String = "",
    val error: ExpenseFormError? = null
) {
    /** The expense as typed, or null while something is missing. Also what gets saved. */
    fun draft(): Expense? = buildExpense(
        categoryId = categoryId,
        name = name,
        unitAmount = amountText.toLongOrNull() ?: 0L,
        quantity = quantityText.toIntOrNull() ?: 0,
        pool = pool,
        day = 0,
        photoPath = photoName
    )

    val needsReason: Boolean get() = negativeAccepted && pool == ExpensePool.DAILY_CASH

    val canSave: Boolean
        get() = draft() != null && !busy && !importing && (!needsReason || negativeReason.isNotBlank())
}

enum class CashFormError { NOT_ALLOWED, NO_OPEN_BOOK, FAILED }

/** The cash in or out being typed; held here for the same reason as [ExpenseForm]. */
data class CashForm(
    val token: Long,
    val direction: CashDirection,
    val reason: CashMovementReason,
    val amountText: String = "",
    val note: String = "",
    val busy: Boolean = false,
    val askNegative: Boolean = false,
    val negativeAccepted: Boolean = false,
    val error: CashFormError? = null
) {
    val amount: Long get() = amountText.toLongOrNull() ?: 0L
    val canSave: Boolean get() = amount > 0 && note.isNotBlank() && !busy
}

enum class CorrectionFormError {
    NOT_ALLOWED, NO_OPEN_BOOK, OLD_BOOK_REQUIRED, EXPENSE_GONE, MONEY_MOVED_REQUIRED, AMOUNT_REQUIRED, NOTE_REQUIRED,
    FAILED
}

/**
 * The correction entry being typed (Admin, Phase 4c-3a). Held here like [ExpenseForm]. The PIN is typed in
 * the dialog and never stored. [closedBooks] and [expenses] are the choices that are offered.
 */
data class CorrectionForm(
    val token: Long,
    val kind: CorrectionKind = CorrectionKind.OPENING_CASH,
    val more: Boolean = true,
    val amountText: String = "",
    val movedToday: Boolean? = null,
    val forBookId: Long? = null,
    val expenseId: Long? = null,
    val note: String = "",
    val closedBooks: List<Book> = emptyList(),
    val expenses: List<Expense> = emptyList(),
    val busy: Boolean = false,
    val pinWrong: Boolean = false,
    val pinLockedSeconds: Long = 0,
    val error: CorrectionFormError? = null
) {
    val typedAmount: Long get() = amountText.toLongOrNull() ?: 0L
    val pickedExpense: Expense? get() = expenses.firstOrNull { it.id == expenseId }

    fun input() = CorrectionInput(
        kind = kind, forBookId = forBookId, typedAmount = typedAmount, more = more,
        movedToday = movedToday.takeIf { correctionAsksMoneyMoved(kind) },
        expenseId = expenseId.takeIf { correctionTakesExpense(kind) },
        note = note
    )

    val canSave: Boolean get() = !busy && checkCorrection(input(), pickedExpense?.total) == null
}

@OptIn(ExperimentalCoroutinesApi::class)
class CashViewModel(
    private val cashDao: CashDao,
    private val expenseCategoryDao: ExpenseCategoryDao,
    private val bookDao: BookDao,
    refundDao: RefundDao,
    private val imageStore: ProductImageStore,
    private val businessClock: BusinessClock,
    private val session: SessionHolder
) : ViewModel() {

    // The categories the expense form can pick from (hidden ones are left out). null = still loading.
    val categories: StateFlow<List<ExpenseCategory>?> = expenseCategoryDao.observeActive()
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), null)

    val state: StateFlow<CashUiState> =
        combine(bookDao.observeOpenBook(), session.currentUser) { book, user -> book to user }
            .flatMapLatest { (book, user) ->
                when {
                    user == null -> flowOf<CashUiState>(CashUiState.Loading)
                    book == null -> flowOf<CashUiState>(CashUiState.NoBook)
                    else -> combine(
                        cashDao.observeBookExpenses(book.id),
                        cashDao.observeCashSales(book.id),
                        cashDao.observeBookMovements(book.id),
                        cashDao.observeBookCorrections(book.id),
                        refundDao.observeBookLines(book.id)
                    ) { expenses, cashSales, movements, corrections, refunds ->
                        val admin = canAccess(user, AppArea.CASH)
                        CashUiState.Open(
                            book = book,
                            expenses = if (admin) expenses else expenses.filter { it.createdById == user.id },
                            drawer = if (admin) {
                                calculateClosing(
                                    book.openingCash, cashSales, expenses, movements, corrections,
                                    refunds.sumOf { it.amount }
                                )
                            } else null,
                            movements = if (admin) movements else emptyList(),
                            corrections = if (admin) {
                                corrections.map { CorrectionRow(it, it.forBookId?.let { id -> cashDao.getBook(id) }?.let(::bookLabel)) }
                            } else emptyList(),
                            refunds = if (admin) refunds else emptyList()
                        )
                    }
                }
            }.stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), CashUiState.Loading)

    var form by mutableStateOf<ExpenseForm?>(null)
        private set

    private var nextToken = 0L

    fun photoFile(name: String): File = imageStore.fileFor(name)

    fun openForm() {
        if (form != null) return
        viewModelScope.launch {
            val user = session.currentAppUser() ?: return@launch
            val isAdmin = user.role == UserRole.ADMIN
            val first = categories.value?.firstOrNull()
            form = ExpenseForm(
                token = ++nextToken,
                userId = user.id,
                isAdmin = isAdmin,
                categoryId = first?.id,
                // Staff add drawer expenses only (Q28); an Admin starts from the category's default (Q29).
                pool = if (isAdmin) first?.defaultPool ?: ExpensePool.DAILY_CASH else ExpensePool.DAILY_CASH
            )
        }
    }

    /** Typing in the form. Any change clears the last error. */
    fun edit(change: (ExpenseForm) -> ExpenseForm) {
        val current = form ?: return
        if (current.busy) return
        form = change(current).copy(error = null)
    }

    fun pickCategory(category: ExpenseCategory) = edit {
        it.copy(categoryId = category.id, pool = if (it.isAdmin) category.defaultPool else ExpensePool.DAILY_CASH)
    }

    // Leaving the form throws away a photo that was added but not saved.
    fun closeForm() {
        val current = form ?: return
        if (current.busy) return
        imageStore.delete(current.photoName)
        form = null
    }

    fun photoError(error: ExpenseFormError) {
        form = form?.copy(error = error)
    }

    /** Copies a taken or chosen receipt photo into app storage. [cleanUp] runs once it has been read. */
    fun addPhoto(uri: Uri, cleanUp: () -> Unit = {}) {
        val token = form?.token
        if (token == null) {
            cleanUp()
            return
        }
        form = form?.copy(importing = true, error = null)
        viewModelScope.launch {
            val name = imageStore.import(uri, MAX_RECEIPT_SIDE)
            cleanUp()
            val current = form
            if (current == null || current.token != token) {
                imageStore.delete(name)
            } else if (name == null) {
                form = current.copy(importing = false, error = ExpenseFormError.PHOTO_FAILED)
            } else {
                imageStore.delete(current.photoName)
                form = current.copy(importing = false, photoName = name)
            }
        }
    }

    fun removePhoto() {
        val current = form ?: return
        if (current.busy) return
        imageStore.delete(current.photoName)
        form = current.copy(photoName = null, error = null)
    }

    fun continueNegative() {
        form = form?.copy(askNegative = false, negativeAccepted = true)
    }

    fun declineNegative() {
        form = form?.copy(askNegative = false)
    }

    // The rules are checked again inside the save transaction, with the person signed in right now.
    fun save() {
        val current = form ?: return
        if (!current.canSave) return
        val draft = current.draft() ?: return
        form = current.copy(busy = true, error = null)
        viewModelScope.launch {
            val result = try {
                val user = session.currentAppUser()
                if (user == null || user.id != current.userId) {
                    AddExpenseResult.NOT_ALLOWED
                } else {
                    val moment = businessClock.awaitMoment()
                    cashDao.addExpense(
                        draft.copy(day = moment.day, createdAt = moment.millis),
                        user.id,
                        current.negativeReason.takeIf { current.needsReason }
                    )
                }
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                null
            }
            val shown = form?.takeIf { it.token == current.token } ?: return@launch
            form = when (result) {
                AddExpenseResult.SAVED -> null          // the photo now belongs to the saved expense
                AddExpenseResult.NEGATIVE_CASH -> shown.copy(busy = false, askNegative = true)
                else -> shown.copy(busy = false, error = errorFor(result))
            }
        }
    }

    private fun errorFor(result: AddExpenseResult?): ExpenseFormError = when (result) {
        AddExpenseResult.NOT_ALLOWED -> ExpenseFormError.NOT_ALLOWED
        AddExpenseResult.OPERATIONAL_ADMIN_ONLY -> ExpenseFormError.OPERATIONAL_ADMIN_ONLY
        AddExpenseResult.OVER_EACH_CAP -> ExpenseFormError.OVER_EACH_CAP
        AddExpenseResult.OVER_BOOK_CAP -> ExpenseFormError.OVER_BOOK_CAP
        AddExpenseResult.NO_OPEN_BOOK -> ExpenseFormError.NO_OPEN_BOOK
        AddExpenseResult.CATEGORY_GONE -> ExpenseFormError.CATEGORY_GONE
        else -> ExpenseFormError.FAILED
    }

    /** Cancels an expense of the open book (Admin, reason required). [onResult] gets null if saving failed. */
    fun cancelExpense(expenseId: Long, reason: String, onResult: (CancelExpenseResult?) -> Unit) {
        viewModelScope.launch {
            val result = try {
                val user = session.currentAppUser()
                if (user == null) CancelExpenseResult.NOT_ALLOWED
                else cashDao.cancelExpense(expenseId, user.id, reason, businessClock.now())
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                null
            }
            onResult(result)
        }
    }

    // ---- cash in and out (Admin) ----

    var cashForm by mutableStateOf<CashForm?>(null)
        private set

    fun openCashForm(direction: CashDirection) {
        if (cashForm != null) return
        cashForm = CashForm(token = ++nextToken, direction = direction, reason = cashReasonsFor(direction).first())
    }

    fun editCash(change: (CashForm) -> CashForm) {
        val current = cashForm ?: return
        if (current.busy) return
        cashForm = change(current).copy(error = null)
    }

    fun closeCashForm() {
        if (cashForm?.busy == false) cashForm = null
    }

    fun continueNegativeCash() {
        cashForm = cashForm?.copy(askNegative = false, negativeAccepted = true)
    }

    fun declineNegativeCash() {
        cashForm = cashForm?.copy(askNegative = false)
    }

    fun saveCash() {
        val current = cashForm ?: return
        if (!current.canSave) return
        cashForm = current.copy(busy = true, error = null)
        viewModelScope.launch {
            val result = try {
                val user = session.currentAppUser()
                if (user == null) AddMovementResult.NOT_ALLOWED
                else cashDao.addMovement(
                    current.direction, current.amount, current.reason, current.note, user.id,
                    businessClock.now(), current.negativeAccepted
                )
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                null
            }
            val shown = cashForm?.takeIf { it.token == current.token } ?: return@launch
            cashForm = when (result) {
                AddMovementResult.SAVED -> null
                AddMovementResult.NEGATIVE_CASH -> shown.copy(busy = false, askNegative = true)
                AddMovementResult.NOT_ALLOWED -> shown.copy(busy = false, error = CashFormError.NOT_ALLOWED)
                AddMovementResult.NO_OPEN_BOOK -> shown.copy(busy = false, error = CashFormError.NO_OPEN_BOOK)
                else -> shown.copy(busy = false, error = CashFormError.FAILED)
            }
        }
    }

    // ---- correction entries (Admin, Admin PIN) ----

    var correctionForm by mutableStateOf<CorrectionForm?>(null)
        private set

    private val pinGate = PinGate()

    fun openCorrectionForm() {
        if (correctionForm != null) return
        val token = ++nextToken
        correctionForm = CorrectionForm(token = token)
        viewModelScope.launch {
            val books = try {
                cashDao.recentClosedBooks(CORRECTION_BOOK_CHOICES)
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                emptyList()
            }
            correctionForm = correctionForm?.takeIf { it.token == token }?.copy(closedBooks = books) ?: correctionForm
        }
    }

    fun closeCorrectionForm() {
        if (correctionForm?.busy == false) correctionForm = null
    }

    fun editCorrection(change: (CorrectionForm) -> CorrectionForm) {
        val current = correctionForm ?: return
        if (current.busy) return
        correctionForm = change(current).copy(error = null)
    }

    /** A new kind starts the kind-specific answers over; the typed amount and note stay. */
    fun pickCorrectionKind(kind: CorrectionKind) = editCorrection {
        it.copy(
            kind = kind,
            movedToday = null,
            expenseId = null,
            expenses = emptyList(),
            forBookId = it.forBookId.takeIf { _ -> correctionMayHaveOldBook(kind) }
        )
    }

    /** The earlier book (null = none). For a cancelled expense its expenses that can still be reversed load. */
    fun pickCorrectionBook(bookId: Long?) {
        val current = correctionForm ?: return
        if (current.busy) return
        val token = current.token
        correctionForm = current.copy(forBookId = bookId, expenseId = null, expenses = emptyList(), error = null)
        if (bookId == null || !correctionTakesExpense(current.kind)) return
        viewModelScope.launch {
            val choices = try {
                val reversed = cashDao.reversedExpenseIds().toSet()
                cashDao.getBookExpenses(bookId).filter { !it.cancelled && it.id !in reversed }
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                emptyList()
            }
            val now = correctionForm
            if (now != null && now.token == token && now.forBookId == bookId) {
                correctionForm = now.copy(expenses = choices)
            }
        }
    }

    /** Saves the entry after the Admin's own PIN is accepted. Everything is checked again in the transaction. */
    fun saveCorrection(pin: String) {
        val current = correctionForm ?: return
        if (!current.canSave || pin.isEmpty()) return
        correctionForm = current.copy(busy = true, error = null, pinWrong = false, pinLockedSeconds = 0)
        viewModelScope.launch {
            var result: AddCorrectionResult? = null
            var wrongPin = false
            var lockedSeconds = 0L
            try {
                val user = session.currentAppUser()
                if (user == null || user.role != UserRole.ADMIN) {
                    result = AddCorrectionResult.NOT_ALLOWED
                } else {
                    when (val gate = pinGate.check(user, pin)) {
                        PinResult.Ok -> result = cashDao.addCorrection(current.input(), user.id, businessClock.now())
                        PinResult.Wrong -> wrongPin = true
                        is PinResult.Locked -> lockedSeconds = gate.seconds
                    }
                }
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                result = null
            }
            val shown = correctionForm?.takeIf { it.token == current.token } ?: return@launch
            correctionForm = when {
                result == AddCorrectionResult.SAVED -> null
                wrongPin -> shown.copy(busy = false, pinWrong = true)
                lockedSeconds > 0 -> shown.copy(busy = false, pinLockedSeconds = lockedSeconds)
                else -> shown.copy(busy = false, error = correctionErrorFor(result))
            }
        }
    }

    private fun correctionErrorFor(result: AddCorrectionResult?): CorrectionFormError = when (result) {
        AddCorrectionResult.NOT_ALLOWED -> CorrectionFormError.NOT_ALLOWED
        AddCorrectionResult.NO_OPEN_BOOK -> CorrectionFormError.NO_OPEN_BOOK
        AddCorrectionResult.OLD_BOOK_REQUIRED -> CorrectionFormError.OLD_BOOK_REQUIRED
        AddCorrectionResult.EXPENSE_REQUIRED -> CorrectionFormError.EXPENSE_GONE
        AddCorrectionResult.MONEY_MOVED_REQUIRED -> CorrectionFormError.MONEY_MOVED_REQUIRED
        AddCorrectionResult.AMOUNT_REQUIRED -> CorrectionFormError.AMOUNT_REQUIRED
        AddCorrectionResult.NOTE_REQUIRED -> CorrectionFormError.NOTE_REQUIRED
        else -> CorrectionFormError.FAILED
    }

    override fun onCleared() {
        // A save still running keeps its photo; otherwise an unsaved one is removed.
        form?.takeIf { !it.busy }?.let { imageStore.delete(it.photoName) }
    }
}

// How many of the latest closed books a correction can point at.
private const val CORRECTION_BOOK_CHOICES = 12
