package com.albertsalendah.cafecashier.ui.sales

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.albertsalendah.cafecashier.data.BusinessClock
import com.albertsalendah.cafecashier.data.db.BookDao
import com.albertsalendah.cafecashier.data.db.Sale
import com.albertsalendah.cafecashier.data.db.SaleDao
import com.albertsalendah.cafecashier.domain.HistorySummary
import com.albertsalendah.cafecashier.domain.summarizeHistory
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.Job
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.flatMapLatest
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.launch

// One day of the sales history, newest first.
data class SalesUiState(
    val day: Long,
    val sales: List<Sale>,
    val summary: HistorySummary,
    val hasBook: Boolean = true      // false: no book covers this date ("No book on this day", Q20)
)

@OptIn(ExperimentalCoroutinesApi::class)
class SalesViewModel(
    saleDao: SaleDao,
    bookDao: BookDao,
    private val businessClock: BusinessClock
) : ViewModel() {

    // The business date being looked at (epoch day, design D8). Starts on today.
    private val _day = MutableStateFlow(businessClock.today())
    val day: StateFlow<Long> = _day.asStateFlow()

    // Live: a new payment or a void updates the list. null = still loading. After a day change this
    // briefly still holds the old day; the screen compares state.day with day (same as the Cash tab).
    // Each sale shows on the business date stamped on it when it was paid or cancelled, so changing the
    // new-day hour never moves old sales.
    val state: StateFlow<SalesUiState?> = _day.flatMapLatest { day ->
        combine(
            saleDao.observeHistoryOnDay(day),
            bookDao.observeBooksCovering(day, businessClock.range(day).fromMillis, businessClock.today())
        ) { sales, books ->
            SalesUiState(day, sales, summarizeHistory(sales), hasBook = books > 0 || sales.isNotEmpty())
        }
    }.stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), null)

    // Read fresh each time (the app may stay open past the new-day hour).
    fun today(): Long = businessClock.today()

    fun selectDay(day: Long) {
        _day.value = day
    }

    fun previousDay() {
        _day.value -= 1
    }

    fun nextDay() {
        _day.value += 1
    }

    fun goToToday() {
        _day.value = today()
    }

    private var followJob: Job? = null

    // The staff view (tier 1, design D5) has no day picker: it always shows today, and moves on by
    // itself at the new-day hour. Safe to call more than once.
    fun followToday() {
        if (followJob != null) return
        followJob = viewModelScope.launch {
            businessClock.todayFlow.collect { _day.value = it }
        }
    }
}
