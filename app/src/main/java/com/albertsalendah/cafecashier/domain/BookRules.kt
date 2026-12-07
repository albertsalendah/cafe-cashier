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
