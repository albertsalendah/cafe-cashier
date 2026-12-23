package com.albertsalendah.cafecashier.domain

import com.albertsalendah.cafecashier.data.db.CashMovement
import com.albertsalendah.cafecashier.data.db.CorrectionEntry
import com.albertsalendah.cafecashier.data.db.Expense

// Q12 (G4.1): every count is compared with the cash expected SINCE THE PREVIOUS COUNT, so a difference belongs
// to the shift that counted it and is never blamed on the next one. The previous count's counted figure
// (whatever it was: an accepted handover, a dispute, a count alone or the opening cash for the first count)
// is the starting figure. Pure rules; BookDao feeds them with the book's records.

/** The book's expenses as they stood at [at]: later ones are left out, and one cancelled only after [at] counts as not cancelled. */
fun expensesAsOf(expenses: List<Expense>, at: Long): List<Expense> =
    expenses.filter { it.createdAt <= at }
        .map { if (it.cancelled && (it.cancelledAt ?: 0L) <= at) it else it.copy(cancelled = false) }

/** The cash movements and corrections made up to [at] (the later ones belong to the next shift). */
fun movementsAsOf(movements: List<CashMovement>, at: Long): List<CashMovement> = movements.filter { it.at <= at }

fun correctionsAsOf(corrections: List<CorrectionEntry>, at: Long): List<CorrectionEntry> =
    corrections.filter { it.at <= at }

/**
 * The expected cash for a count made now: the previous count's [lastCounted] plus whatever changed the drawer
 * since then ([expectedNow] minus [expectedAtLastCount], both worked out for the whole book).
 */
fun expectedSinceCount(lastCounted: Long, expectedNow: Long, expectedAtLastCount: Long): Long =
    lastCounted + (expectedNow - expectedAtLastCount)

/** The expected cash for a count and whether it starts from an earlier count of the book. */
data class ExpectedForCount(val expected: Long, val sinceLastCount: Boolean)
