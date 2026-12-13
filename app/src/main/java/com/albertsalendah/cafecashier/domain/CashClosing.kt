package com.albertsalendah.cafecashier.domain

import com.albertsalendah.cafecashier.data.db.CashDirection
import com.albertsalendah.cafecashier.data.db.CashMovement
import com.albertsalendah.cafecashier.data.db.CorrectionEntry
import com.albertsalendah.cafecashier.data.db.Expense
import com.albertsalendah.cafecashier.data.db.ExpensePool

// The drawer of one book (Phase 4b). Calculated whenever it is needed and never stored, so it can't go
// out of sync. [openingCashSet] is false when there is no opening cash (it then counts as 0); a book
// always has one.
data class DayClosing(
    val openingCash: Long,
    val openingCashSet: Boolean,
    val cashSales: Long,
    val dailyCashExpenses: Long,
    val operationalExpenses: Long,
    val cashIn: Long = 0,
    val cashOut: Long = 0,
    // Correction entries of this book that change expected cash (Phase 4c-3a), signed.
    val corrections: Long = 0,
    // Cash handed back for refunds issued in this book (Phase 4c-3b).
    val refunds: Long = 0
) {
    // What should be in the drawer now. Operational expenses are paid from elsewhere, so they don't
    // reduce it.
    val expectedCash: Long get() =
        openingCash + cashSales + cashIn - cashOut - dailyCashExpenses + corrections - refunds
}

// [expenses] and [movements] are the book's; cancelled expenses are skipped. [refunds] is the cash given back
// for the book's refunds. Works with nothing at all (everything is just 0).
fun calculateClosing(
    openingCash: Long?,
    cashSales: Long,
    expenses: List<Expense>,
    movements: List<CashMovement> = emptyList(),
    corrections: List<CorrectionEntry> = emptyList(),
    refunds: Long = 0
): DayClosing {
    val counted = expenses.filter { !it.cancelled }
    return DayClosing(
        openingCash = openingCash ?: 0L,
        openingCashSet = openingCash != null,
        cashSales = cashSales,
        dailyCashExpenses = counted.filter { it.pool == ExpensePool.DAILY_CASH }.sumOf { it.total },
        operationalExpenses = counted.filter { it.pool == ExpensePool.OPERATIONAL }.sumOf { it.total },
        cashIn = movements.filter { it.direction == CashDirection.IN }.sumOf { it.amount },
        cashOut = movements.filter { it.direction == CashDirection.OUT }.sumOf { it.amount },
        corrections = correctionsNet(corrections),
        refunds = refunds
    )
}
