package com.albertsalendah.cafecashier.domain

import com.albertsalendah.cafecashier.data.db.AuditEntry
import com.albertsalendah.cafecashier.data.db.Book
import com.albertsalendah.cafecashier.data.db.ReviewStatus
import java.time.LocalDate

// Pure rules for books (Phase 4a, N2). No Android classes, so they are unit-tested on the JVM.

/** The year of the label: the year of the opening business date (café local time). */
fun bookLabelYear(openedBusinessDate: Long): Int = LocalDate.ofEpochDay(openedBusinessDate).year

/** The next label number of a year: one more than the highest used so far, starting at 1. Never reused. */
fun nextBookNumber(highestInYear: Int?): Int = (highestInYear ?: 0) + 1

/** "2027-001": year and the counter (three digits at least). The screen adds the date: "2027-001 · 3 Jan". */
fun bookLabel(year: Int, number: Int): String = "%d-%03d".format(year, number)

fun bookLabel(book: Book): String = bookLabel(book.labelYear, book.labelNumber)

/** Longest note kept for an opening cash that differs from the pre-filled amount. */
const val MAX_OPENING_NOTE_LENGTH = 200

enum class OpeningError { NEGATIVE, NOTE_REQUIRED }

/**
 * Checks the opening cash the opener typed. 0 is fine (an empty drawer). When an amount was pre-filled
 * ([suggested], the last book's leftover) and the opener typed another, a note is required (findings §4).
 * The first book has nothing pre-filled, so it needs no note.
 */
fun checkOpening(openingCash: Long, suggested: Long?, note: String): OpeningError? = when {
    openingCash < 0 -> OpeningError.NEGATIVE
    suggested != null && openingCash != suggested && cleanAuditNote(note) == null -> OpeningError.NOTE_REQUIRED
    else -> null
}

/** The opening note, cleaned, or null when none is needed or typed. */
fun cleanOpeningNote(raw: String): String? = cleanAuditNote(raw)?.take(MAX_OPENING_NOTE_LENGTH)

/**
 * Opening cash can be changed by the person who opened the book, or an Admin, until the first sale
 * (a voided one counts too). After that only a correction entry can fix it (Phase 4c).
 */
fun canChangeOpeningCash(book: Book, userId: Long?, isAdmin: Boolean, salesEver: Int): Boolean =
    salesEver == 0 && userId != null && (isAdmin || book.openedById == userId)

/**
 * The log row for a changed opening cash. A staff member's change waits for the Admin's review.
 */
fun openingCashChangedEntry(at: Long, who: AuditWho?, book: Book, newAmount: Long, note: String): AuditEntry =
    auditEntry(
        at = at,
        who = who,
        action = AuditAction.OPENING_CASH_CHANGED,
        targetType = AuditTarget.BOOK,
        targetId = book.id,
        field = AuditField.OPENING_CASH,
        oldValue = book.openingCash.toString(),
        newValue = newAmount.toString(),
        note = note,
        bookId = book.id
    )

/**
 * The log row for an opened book. Opening is routine, so it is "Logged", not waiting for review; only a
 * staff member who changed the pre-filled amount is flagged for the Admin.
 */
fun bookOpenedEntry(at: Long, who: AuditWho?, book: Book): AuditEntry {
    val changedAmount = book.suggestedOpeningCash != null && book.suggestedOpeningCash != book.openingCash
    val flagged = who?.role == UserRole.STAFF && changedAmount
    return auditEntry(
        at = at,
        who = who,
        action = AuditAction.BOOK_OPENED,
        targetType = AuditTarget.BOOK,
        targetId = book.id,
        newValue = bookLabel(book),
        note = book.openingCashNote,
        amount = book.openingCash,
        bookId = book.id
    ).copy(status = if (flagged) ReviewStatus.PENDING else ReviewStatus.NONE)
}

/**
 * The log row for a closed book. A staff member's close waits for the Admin's review (findings §3); an
 * Admin's own close is just logged. The amount is the net sales of the frozen report.
 */
fun bookClosedEntry(at: Long, who: AuditWho?, book: Book, netSales: Long): AuditEntry =
    auditEntry(
        at = at,
        who = who,
        action = AuditAction.BOOK_CLOSED,
        targetType = AuditTarget.BOOK,
        targetId = book.id,
        newValue = bookLabel(book),
        amount = netSales,
        bookId = book.id
    )

/**
 * How many days old an open book is on the business date [today]: 0 = opened today, 1 = from yesterday.
 * Drives the forgotten-close banner (yellow, red from 3 days; findings §4).
 */
fun openBookAgeDays(openedBusinessDate: Long, today: Long): Int =
    (today - openedBusinessDate).coerceAtLeast(0).toInt()

const val BOOK_BANNER_RED_DAYS = 3
