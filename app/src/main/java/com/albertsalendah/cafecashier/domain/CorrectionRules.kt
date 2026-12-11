package com.albertsalendah.cafecashier.domain

import com.albertsalendah.cafecashier.data.db.CorrectionEntry
import com.albertsalendah.cafecashier.data.db.CorrectionKind

// Correction entries (findings §4, Q23-Q27): a closed book is never reopened, so a mistake found later is a
// new entry in the open book, Admin only, with the Admin's PIN and a note. The original is never changed.
// Pure, so it is unit-tested on the JVM.

/** The kinds offered in the form, in this order. */
val CORRECTION_KINDS: List<CorrectionKind> = listOf(
    CorrectionKind.OPENING_CASH,
    CorrectionKind.CASH_COUNT,
    CorrectionKind.EXPENSE_MISSING,
    CorrectionKind.EXPENSE_CANCELLED,
    CorrectionKind.OTHER
)

/** These kinds are about an earlier book, so the Admin must say which. */
fun correctionNeedsOldBook(kind: CorrectionKind): Boolean = kind == CorrectionKind.CASH_COUNT ||
    kind == CorrectionKind.EXPENSE_MISSING || kind == CorrectionKind.EXPENSE_CANCELLED

/** "Other" may point at an earlier book but does not have to; an opening-cash fix is about the open book. */
fun correctionMayHaveOldBook(kind: CorrectionKind): Boolean = kind != CorrectionKind.OPENING_CASH

/** Q27: only an expense correction asks "Did the money move today?". */
fun correctionAsksMoneyMoved(kind: CorrectionKind): Boolean =
    kind == CorrectionKind.EXPENSE_MISSING || kind == CorrectionKind.EXPENSE_CANCELLED

/** Cancelling an expense of a closed book picks that expense; its amount comes from it. */
fun correctionTakesExpense(kind: CorrectionKind): Boolean = kind == CorrectionKind.EXPENSE_CANCELLED

/** The Admin chooses "more" or "less" cash for these kinds; an expense correction has a fixed direction. */
fun correctionHasDirection(kind: CorrectionKind): Boolean = !correctionAsksMoneyMoved(kind)

/**
 * The signed amount that is saved. Positive = more cash expected in the drawer, negative = less. A missing
 * expense means less cash; a cancelled one gives its amount back; the rest follow the Admin's choice.
 */
fun signedCorrectionAmount(kind: CorrectionKind, typed: Long, more: Boolean, expenseTotal: Long?): Long = when (kind) {
    CorrectionKind.EXPENSE_MISSING -> -typed
    CorrectionKind.EXPENSE_CANCELLED -> expenseTotal ?: 0L
    else -> if (more) typed else -typed
}

/** What the Admin typed, before it is checked. */
data class CorrectionInput(
    val kind: CorrectionKind,
    val forBookId: Long?,
    val typedAmount: Long,
    val more: Boolean,
    val movedToday: Boolean?,
    val expenseId: Long?,
    val note: String
)

enum class CorrectionError { OLD_BOOK_REQUIRED, EXPENSE_REQUIRED, MONEY_MOVED_REQUIRED, AMOUNT_REQUIRED, NOTE_REQUIRED }

/**
 * The first thing missing from [input], or null when it can be saved. [expenseTotal] is the picked expense's
 * amount (only for a cancelled expense).
 */
fun checkCorrection(input: CorrectionInput, expenseTotal: Long?): CorrectionError? {
    val kind = input.kind
    if (correctionNeedsOldBook(kind) && input.forBookId == null) return CorrectionError.OLD_BOOK_REQUIRED
    if (correctionTakesExpense(kind) && (input.expenseId == null || expenseTotal == null)) {
        return CorrectionError.EXPENSE_REQUIRED
    }
    if (correctionAsksMoneyMoved(kind) && input.movedToday == null) return CorrectionError.MONEY_MOVED_REQUIRED
    val amount = if (correctionTakesExpense(kind)) expenseTotal ?: 0L else input.typedAmount
    if (amount <= 0) return CorrectionError.AMOUNT_REQUIRED
    if (cleanAuditNote(input.note) == null) return CorrectionError.NOTE_REQUIRED
    return null
}

/**
 * Whether the entry changes today's expected cash. "No, the money did not move today" (Q27) only fixes the
 * record; every other correction moves the expected figure by its signed amount.
 */
fun correctionMovesCash(entry: CorrectionEntry): Boolean = entry.moneyMovedToday != false

/** The sum of the corrections that change expected cash. */
fun correctionsNet(entries: List<CorrectionEntry>): Long = entries.filter(::correctionMovesCash).sumOf { it.amount }
