package com.albertsalendah.cafecashier.ui.book

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.albertsalendah.cafecashier.data.BusinessClock
import com.albertsalendah.cafecashier.data.db.BookDao
import com.albertsalendah.cafecashier.data.db.ReportDao
import com.albertsalendah.cafecashier.data.db.SettingsDao
import com.albertsalendah.cafecashier.ui.session.SessionHolder
import com.albertsalendah.cafecashier.domain.BookRow
import com.albertsalendah.cafecashier.domain.YearGroup
import com.albertsalendah.cafecashier.domain.groupBookMonths
import com.albertsalendah.cafecashier.domain.monthKey
import com.albertsalendah.cafecashier.domain.monthRange
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.flatMapLatest
import kotlinx.coroutines.flow.flowOf
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.stateIn
import java.time.LocalDate

// The Books list (Phase 6b, design D7): the open book on top (live), then closed books by year and month. The
// current year and the current month start open. A month's books are read only while the month is open.
@OptIn(ExperimentalCoroutinesApi::class)
class BooksViewModel(
    bookDao: BookDao,
    private val reportDao: ReportDao,
    clock: BusinessClock,
    private val settingsDao: SettingsDao,
    private val session: SessionHolder
) : ViewModel() {

    /** The closing report of a closed book for its PDF (Admin only; null if it cannot be shown). */
    suspend fun readyReport(bookId: Long): BookReportState.Ready? =
        loadClosedBookReport(bookId, reportDao, settingsDao, session) as? BookReportState.Ready


    val openBook: StateFlow<BookState> = bookDao.observeOpenBook().flatMapLatest { book ->
        if (book == null) {
            flowOf<BookState>(BookState.None)
        } else {
            bookDao.observeSalesSummary(book.id).map { BookState.Open(book, it.paidCount, it.netSales) }
        }
    }.stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), BookState.Loading)

    /** Null until the first query returns. */
    val years: StateFlow<List<YearGroup>?> = reportDao.observeBookMonths()
        .map { groupBookMonths(it) }
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), null)

    private val _expandedYears = MutableStateFlow(setOf(LocalDate.ofEpochDay(clock.today()).year))
    val expandedYears: StateFlow<Set<Int>> = _expandedYears.asStateFlow()

    private val _expandedMonths = MutableStateFlow(setOf(monthKey(clock.today())))
    val expandedMonths: StateFlow<Set<String>> = _expandedMonths.asStateFlow()

    /** The closed books of each open month, newest first. */
    val booksByMonth: StateFlow<Map<String, List<BookRow>>> = _expandedMonths.flatMapLatest { months ->
        if (months.isEmpty()) {
            flowOf(emptyMap())
        } else {
            combine(
                months.map { month ->
                    val range = monthRange(month)
                    reportDao.observeClosedBooks(range.fromDay, range.toDay).map { month to it }
                }
            ) { it.toMap() }
        }
    }.stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), emptyMap())

    fun toggleYear(year: Int) {
        _expandedYears.value = _expandedYears.value.let { if (year in it) it - year else it + year }
    }

    fun toggleMonth(month: String) {
        _expandedMonths.value = _expandedMonths.value.let { if (month in it) it - month else it + month }
    }
}
