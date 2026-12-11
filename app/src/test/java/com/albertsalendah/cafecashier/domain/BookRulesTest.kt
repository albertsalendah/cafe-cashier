package com.albertsalendah.cafecashier.domain

import com.albertsalendah.cafecashier.data.db.Book
import com.albertsalendah.cafecashier.data.db.ReviewStatus
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Assert.assertFalse
import org.junit.Test
import java.time.LocalDate

class BookRulesTest {

    private val admin = AuditWho(1, "Richard", UserRole.ADMIN)
    private val staff = AuditWho(2, "Sari", UserRole.STAFF)

    private fun book(opening: Long = 100_000, suggested: Long? = null, note: String? = null) = Book(
        id = 7, labelYear = 2027, labelNumber = 3, openedAt = 1, openedBusinessDate = 1,
        openingCash = opening, suggestedOpeningCash = suggested, openingCashNote = note
    )

    @Test
    fun labelYearComesFromTheOpeningBusinessDate() {
        assertEquals(2027, bookLabelYear(LocalDate.of(2027, 1, 3).toEpochDay()))
        assertEquals(2026, bookLabelYear(LocalDate.of(2026, 12, 31).toEpochDay()))
    }

    @Test
    fun numberStartsAtOneAndNeverReusesOne() {
        assertEquals(1, nextBookNumber(null))
        assertEquals(5, nextBookNumber(4))
    }

    @Test
    fun labelHasThreeDigitCounter() {
        assertEquals("2027-001", bookLabel(2027, 1))
        assertEquals("2027-042", bookLabel(2027, 42))
        assertEquals("2027-1000", bookLabel(2027, 1000))
    }

    @Test
    fun openingCashOfZeroIsFineButNotBelowZero() {
        assertNull(checkOpening(0, null, ""))
        assertEquals(OpeningError.NEGATIVE, checkOpening(-1, null, ""))
    }

    @Test
    fun theFirstBookNeedsNoNote() {
        assertNull(checkOpening(250_000, null, ""))
    }

    @Test
    fun aDifferentAmountThanPrefilledNeedsANote() {
        assertEquals(OpeningError.NOTE_REQUIRED, checkOpening(90_000, 100_000, "  "))
        assertNull(checkOpening(90_000, 100_000, "Took 10k for change"))
        assertNull(checkOpening(100_000, 100_000, ""))
    }

    @Test
    fun openingEntryHoldsLabelAmountAndBookId() {
        val e = bookOpenedEntry(10, admin, book())
        assertEquals(AuditAction.BOOK_OPENED, e.action)
        assertEquals(AuditTarget.BOOK, e.targetType)
        assertEquals(7L, e.targetId)
        assertEquals(7L, e.bookId)
        assertEquals("2027-003", e.newValue)
        assertEquals(100_000L, e.amount)
        assertEquals(ReviewStatus.NONE, e.status)
    }

    @Test
    fun onlyAStaffMemberWhoChangedThePrefilledAmountIsFlagged() {
        assertEquals(ReviewStatus.NONE, bookOpenedEntry(10, staff, book()).status)
        assertEquals(ReviewStatus.NONE, bookOpenedEntry(10, staff, book(100_000, 100_000)).status)
        assertEquals(ReviewStatus.PENDING, bookOpenedEntry(10, staff, book(90_000, 100_000, "change")).status)
        assertEquals(ReviewStatus.NONE, bookOpenedEntry(10, admin, book(90_000, 100_000, "change")).status)
    }

    @Test
    fun openingCashCanBeChangedByTheOpenerOrAnAdminUntilTheFirstSale() {
        val book = Book(id = 1, labelYear = 2027, labelNumber = 1, openedAt = 0, openedBusinessDate = 0, openingCash = 5_000, openedById = 2)
        assertTrue(canChangeOpeningCash(book, userId = 2, isAdmin = false, salesEver = 0))
        assertTrue(canChangeOpeningCash(book, userId = 9, isAdmin = true, salesEver = 0))
        assertFalse(canChangeOpeningCash(book, userId = 9, isAdmin = false, salesEver = 0))
        assertFalse(canChangeOpeningCash(book, userId = 2, isAdmin = false, salesEver = 1))
        assertFalse(canChangeOpeningCash(book, userId = 9, isAdmin = true, salesEver = 1))
        assertFalse(canChangeOpeningCash(book, userId = null, isAdmin = true, salesEver = 0))
    }
}
