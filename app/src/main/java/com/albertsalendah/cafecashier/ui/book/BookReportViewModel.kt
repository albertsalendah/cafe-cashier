package com.albertsalendah.cafecashier.ui.book

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.albertsalendah.cafecashier.data.db.Book
import com.albertsalendah.cafecashier.data.db.BookStatus
import com.albertsalendah.cafecashier.data.db.ReportDao
import com.albertsalendah.cafecashier.data.db.SettingsDao
import com.albertsalendah.cafecashier.domain.BookOutcomes
import com.albertsalendah.cafecashier.domain.ClosingReport
import com.albertsalendah.cafecashier.domain.bookLabel
import com.albertsalendah.cafecashier.domain.closingReportFromJson
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.launch

/** What the closing report screen of one book shows. */
sealed interface BookReportState {
    data object Loading : BookReportState
    data object NotFound : BookReportState

    /** The book is there but its frozen report is missing or can't be read (a newer app wrote it, say). */
    data class NoReport(val bookLabel: String) : BookReportState

    data class Ready(
        val book: Book,
        val report: ClosingReport,
        val storeName: String,
        val outcomes: BookOutcomes?     // only for a book closed by staff with changes not reviewed
    ) : BookReportState
}

// One closed book: its frozen closing report (never recalculated, Q35) and, for a book that was closed with
// changes not reviewed, what became of them since. Read once when the screen opens.
class BookReportViewModel(
    private val bookId: Long,
    private val reportDao: ReportDao,
    private val settingsDao: SettingsDao
) : ViewModel() {

    private val _state = MutableStateFlow<BookReportState>(BookReportState.Loading)
    val state: StateFlow<BookReportState> = _state.asStateFlow()

    init {
        viewModelScope.launch { _state.value = load() }
    }

    private suspend fun load(): BookReportState {
        val book = reportDao.bookById(bookId)?.takeIf { it.status == BookStatus.CLOSED }
            ?: return BookReportState.NotFound
        val report = closingReportFromJson(book.closingReport)
            ?: return BookReportState.NoReport(bookLabel(book))
        val closedAt = book.closedAt ?: report.closedAt
        val outcomes = if (report.unreviewedAtClose > 0) {
            BookOutcomes(
                counts = reportDao.reviewOutcomes(book.openedAt, closedAt),
                rejected = reportDao.rejectedAfterClose(book.openedAt, closedAt)
            )
        } else {
            null
        }
        val store = settingsDao.observe().first()?.storeName?.trim().orEmpty()
        return BookReportState.Ready(book, report, store, outcomes)
    }
}
