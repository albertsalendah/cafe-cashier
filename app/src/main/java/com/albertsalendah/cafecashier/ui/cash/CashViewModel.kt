package com.albertsalendah.cafecashier.ui.cash

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.albertsalendah.cafecashier.data.BusinessClock
import com.albertsalendah.cafecashier.data.db.DailyCash
import com.albertsalendah.cafecashier.data.db.BookDao
import com.albertsalendah.cafecashier.data.db.DailyCashDao
import com.albertsalendah.cafecashier.data.db.Expense
import com.albertsalendah.cafecashier.data.db.ExpenseCategory
import com.albertsalendah.cafecashier.data.db.ExpenseCategoryDao
import com.albertsalendah.cafecashier.data.db.ExpenseDao
import com.albertsalendah.cafecashier.data.db.ExpensePool
import com.albertsalendah.cafecashier.data.db.SaleDao
import com.albertsalendah.cafecashier.domain.DayClosing
import com.albertsalendah.cafecashier.domain.buildExpense
import com.albertsalendah.cafecashier.domain.calculateClosing
import com.albertsalendah.cafecashier.ui.session.SessionHolder
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.flatMapLatest
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.launch

// One expense with the name of its category (looked up among all categories, hidden ones included).
data class ExpenseRow(val expense: Expense, val categoryName: String)

// Everything the Cash tab shows for one day. [day] says which day it was built for.
data class CashUiState(
    val day: Long,
    val openingCash: Long?,            // null = not entered for this day
    val expenses: List<ExpenseRow>,    // cancelled ones included (shown struck through)
    val closing: DayClosing
)

@OptIn(ExperimentalCoroutinesApi::class)
class CashViewModel(
    private val dailyCashDao: DailyCashDao,
    private val expenseDao: ExpenseDao,
    private val expenseCategoryDao: ExpenseCategoryDao,
    private val saleDao: SaleDao,
    private val bookDao: BookDao,
    private val businessClock: BusinessClock,
    private val session: SessionHolder
) : ViewModel() {

    // The business date being looked at (epoch day, design D8). Starts on today.
    private val _day = MutableStateFlow(businessClock.today())
    val day: StateFlow<Long> = _day.asStateFlow()

    // The categories the expense form can pick from (hidden ones are left out). null = still loading.
    val categories: StateFlow<List<ExpenseCategory>?> = expenseCategoryDao.observeActive()
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), null)

    // Rebuilt whenever the day changes, and live: a new payment, expense or opening cash updates it.
    // null = still loading. After a day change this briefly still holds the old day; the screen
    // compares state.day with day and shows the loading spinner until they match.
    // The day's cash sales are the ones stamped with this business date when paid (like expenses).
    val state: StateFlow<CashUiState?> = _day.flatMapLatest { day ->
        combine(
            dailyCashDao.observe(day),
            expenseDao.observeByDay(day),
            saleDao.observeCashPaidTotalOnDay(day),
            expenseCategoryDao.observeAll()
        ) { dailyCash, expenses, cashSales, allCategories ->
            val names = allCategories.associate { it.id to it.name }
            CashUiState(
                day = day,
                openingCash = dailyCash?.openingCash,
                expenses = expenses.map { ExpenseRow(it, names[it.categoryId].orEmpty()) },
                closing = calculateClosing(dailyCash?.openingCash, cashSales, expenses)
            )
        }
    }.stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), null)

    // Today's business date, read fresh each time (the app may stay open past the new-day hour).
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

    // Sets (or changes) the opening cash of the day being shown. 0 is a valid amount.
    fun setOpeningCash(amount: Long) {
        val day = _day.value
        viewModelScope.launch { dailyCashDao.upsert(DailyCash(day = day, openingCash = amount)) }
    }

    // Saves an expense on the day being shown, with who entered it and when (#1). Does nothing if the
    // input isn't valid (the form keeps Save disabled in that case, so this is only a second guard).
    fun addExpense(categoryId: Long, name: String, unitAmount: Long, quantity: Int, pool: ExpensePool) {
        val day = _day.value
        viewModelScope.launch {
            val expense = buildExpense(
                categoryId, name, unitAmount, quantity, pool, day,
                createdAt = businessClock.now(),
                by = session.currentActor()
            ) ?: return@launch
            // The book that is open now (null if none: blocking waits for Phase 4b).
            expenseDao.insert(expense.copy(bookId = bookDao.getOpenBook()?.id))
        }
    }

    // Expenses are never deleted: a wrong one is cancelled, stays in the list struck through, and is
    // not counted in any sum. Who cancelled it and when are recorded (the reason comes with Phase 4).
    fun cancelExpense(expense: Expense) {
        viewModelScope.launch {
            val by = session.currentActor()
            expenseDao.update(
                expense.copy(
                    cancelled = true,
                    cancelledAt = businessClock.now(),
                    cancelledById = by?.id,
                    cancelledByName = by?.name
                )
            )
        }
    }
}
