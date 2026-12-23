package com.albertsalendah.cafecashier.ui.book

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.albertsalendah.cafecashier.data.BusinessClock
import com.albertsalendah.cafecashier.data.db.Book
import com.albertsalendah.cafecashier.data.db.BookDao
import com.albertsalendah.cafecashier.data.db.NotAllowedException
import com.albertsalendah.cafecashier.data.db.OpeningChangeResult
import com.albertsalendah.cafecashier.data.db.toSummary
import com.albertsalendah.cafecashier.domain.AppArea
import com.albertsalendah.cafecashier.domain.OpeningError
import com.albertsalendah.cafecashier.domain.UserRole
import com.albertsalendah.cafecashier.domain.canChangeOpeningCash
import com.albertsalendah.cafecashier.domain.canAccess
import com.albertsalendah.cafecashier.domain.checkOpening
import com.albertsalendah.cafecashier.domain.cleanOpeningNote
import com.albertsalendah.cafecashier.domain.openBookAgeDays
import com.albertsalendah.cafecashier.domain.toAuditWho
import com.albertsalendah.cafecashier.ui.session.SessionHolder
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.flatMapLatest
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.flowOf
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.launch

/** The book as the screens see it. [Loading] only until the first query returns. */
sealed interface BookState {
    data object Loading : BookState
    data object None : BookState
    data class Open(val book: Book, val paidCount: Int, val netSales: Long) : BookState
}

enum class OpenBookResult { OPENED, ALREADY_OPEN, NEGATIVE, NOTE_REQUIRED, NOT_ALLOWED, FAILED }

// The open book and opening it: used by the "Today's book" card on the Sales tab and by the checkout
// shortcut. The rules (who may open, the opening cash and its note) are checked here at the moment of
// opening, not only hidden in the UI.
@OptIn(ExperimentalCoroutinesApi::class)
class BookViewModel(
    private val dao: BookDao,
    private val session: SessionHolder,
    private val clock: BusinessClock
) : ViewModel() {

    val state: StateFlow<BookState> = dao.observeOpenBook().flatMapLatest { book ->
        if (book == null) {
            flowOf<BookState>(BookState.None)
        } else {
            dao.observeSalesSummary(book.id).map { BookState.Open(book, it.paidCount, it.netSales) }
        }
    }.stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), BookState.Loading)

    // Whether the signed-in person may open the book (Admin, or staff with the switch).
    val canOpen: StateFlow<Boolean> = session.currentUser
        .map { user -> user != null && canAccess(user, AppArea.OPEN_BOOK) }
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), false)

    // Whether the signed-in person may close the book (Admin, or trusted staff with the switch).
    val canClose: StateFlow<Boolean> = session.currentUser
        .map { user -> user != null && canAccess(user, AppArea.CLOSE_BOOK) }
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), false)

    // How old the open book is on today's business date (0 = opened today). Moves on by itself at the
    // new-day hour; drives the forgotten-close banner.
    val ageDays: StateFlow<Int> = combine(state, clock.todayFlow) { current, today ->
        if (current is BookState.Open) openBookAgeDays(current.book.openedBusinessDate, today) else 0
    }.stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), 0)

    // Whether the signed-in person may still change the opening cash: the opener or an Admin, until the
    // book's first sale.
    val canEditOpening: StateFlow<Boolean> = dao.observeOpenBook().flatMapLatest { book ->
        if (book == null) {
            flowOf(false)
        } else {
            combine(dao.observeSalesEver(book.id), session.currentUser) { salesEver, user ->
                user != null && canChangeOpeningCash(book, user.id, user.role == UserRole.ADMIN, salesEver)
            }
        }
    }.stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), false)

    /** Changes the opening cash; [onResult] gets null if saving failed. */
    fun changeOpeningCash(bookId: Long, amount: Long, note: String, onResult: (OpeningChangeResult?) -> Unit) {
        viewModelScope.launch {
            val result = try {
                val user = session.currentAppUser()
                if (user == null) OpeningChangeResult.NOT_ALLOWED
                else dao.changeOpeningCash(bookId, user.id, amount, note, clock.now())
            } catch (e: kotlinx.coroutines.CancellationException) {
                throw e
            } catch (e: Exception) {
                null
            }
            onResult(result)
        }
    }

    // What was left in the drawer last time, pre-filled in the opening dialog; null for the first book.
    private val _suggested = MutableStateFlow<Long?>(null)
    val suggested: StateFlow<Long?> = _suggested.asStateFlow()

    fun prepareOpening() {
        viewModelScope.launch { _suggested.value = dao.lastLeftInDrawer() }
    }

    /** Opens a book with [openingCash]. [note] is needed when it differs from the pre-filled amount. */
    fun open(openingCash: Long, note: String, onResult: (OpenBookResult) -> Unit) {
        viewModelScope.launch {
            val result = try {
                openNow(openingCash, note)
            } catch (e: kotlinx.coroutines.CancellationException) {
                throw e
            } catch (e: NotAllowedException) {
                OpenBookResult.NOT_ALLOWED
            } catch (e: Exception) {
                OpenBookResult.FAILED
            }
            onResult(result)
        }
    }

    private suspend fun openNow(openingCash: Long, note: String): OpenBookResult {
        val user = session.currentAppUser() ?: return OpenBookResult.NOT_ALLOWED
        if (!canAccess(user.toSummary(), AppArea.OPEN_BOOK)) return OpenBookResult.NOT_ALLOWED
        val suggested = dao.lastLeftInDrawer()
        when (checkOpening(openingCash, suggested, note)) {
            OpeningError.NEGATIVE -> return OpenBookResult.NEGATIVE
            OpeningError.NOTE_REQUIRED -> return OpenBookResult.NOTE_REQUIRED
            null -> Unit
        }
        val moment = clock.awaitMoment()
        val id = dao.openBook(
            openedAt = moment.millis,
            businessDate = moment.day,
            who = user.toAuditWho(),
            openingCash = openingCash,
            suggestedOpeningCash = suggested,
            openingCashNote = cleanOpeningNote(note)
        )
        return if (id == null) OpenBookResult.ALREADY_OPEN else OpenBookResult.OPENED
    }
}
