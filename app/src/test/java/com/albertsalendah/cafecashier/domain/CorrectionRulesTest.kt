package com.albertsalendah.cafecashier.domain

import com.albertsalendah.cafecashier.data.db.CorrectionEntry
import com.albertsalendah.cafecashier.data.db.CorrectionKind
import com.albertsalendah.cafecashier.data.db.ReviewStatus
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class CorrectionRulesTest {

    private fun input(
        kind: CorrectionKind = CorrectionKind.OTHER,
        forBookId: Long? = null,
        typed: Long = 10_000,
        more: Boolean = true,
        moved: Boolean? = null,
        expenseId: Long? = null,
        note: String = "counted wrong"
    ) = CorrectionInput(kind, forBookId, typed, more, moved, expenseId, note)

    private fun entry(amount: Long, moved: Boolean? = null) = CorrectionEntry(
        bookId = 2, kind = CorrectionKind.OTHER, amount = amount, moneyMovedToday = moved, note = "x", at = 0
    )

    @Test
    fun kindsThatPointAtAnEarlierBookNeedOneAndOpeningCashNeverHasOne() {
        assertTrue(correctionNeedsOldBook(CorrectionKind.CASH_COUNT))
        assertTrue(correctionNeedsOldBook(CorrectionKind.EXPENSE_MISSING))
        assertTrue(correctionNeedsOldBook(CorrectionKind.EXPENSE_CANCELLED))
        assertFalse(correctionNeedsOldBook(CorrectionKind.OTHER))
        assertTrue(correctionMayHaveOldBook(CorrectionKind.OTHER))
        assertFalse(correctionMayHaveOldBook(CorrectionKind.OPENING_CASH))
    }

    @Test
    fun onlyExpenseCorrectionsAskWhetherTheMoneyMovedToday() {
        assertTrue(correctionAsksMoneyMoved(CorrectionKind.EXPENSE_MISSING))
        assertTrue(correctionAsksMoneyMoved(CorrectionKind.EXPENSE_CANCELLED))
        assertFalse(correctionAsksMoneyMoved(CorrectionKind.CASH_COUNT))
        assertTrue(correctionHasDirection(CorrectionKind.OPENING_CASH))
        assertFalse(correctionHasDirection(CorrectionKind.EXPENSE_MISSING))
    }

    @Test
    fun theSavedAmountIsSignedByKind() {
        assertEquals(10_000L, signedCorrectionAmount(CorrectionKind.OTHER, 10_000, more = true, expenseTotal = null))
        assertEquals(-10_000L, signedCorrectionAmount(CorrectionKind.OPENING_CASH, 10_000, more = false, expenseTotal = null))
        assertEquals(-10_000L, signedCorrectionAmount(CorrectionKind.EXPENSE_MISSING, 10_000, more = true, expenseTotal = null))
        assertEquals(25_000L, signedCorrectionAmount(CorrectionKind.EXPENSE_CANCELLED, 0, more = false, expenseTotal = 25_000))
    }

    @Test
    fun aGoodOtherCorrectionHasNothingMissing() {
        assertNull(checkCorrection(input(), null))
        assertNull(checkCorrection(input(kind = CorrectionKind.OPENING_CASH), null))
    }

    @Test
    fun missingPartsAreReportedInOrder() {
        assertEquals(
            CorrectionError.OLD_BOOK_REQUIRED,
            checkCorrection(input(kind = CorrectionKind.CASH_COUNT), null)
        )
        assertEquals(
            CorrectionError.EXPENSE_REQUIRED,
            checkCorrection(input(kind = CorrectionKind.EXPENSE_CANCELLED, forBookId = 1, moved = true), null)
        )
        assertEquals(
            CorrectionError.MONEY_MOVED_REQUIRED,
            checkCorrection(input(kind = CorrectionKind.EXPENSE_MISSING, forBookId = 1), null)
        )
        assertEquals(CorrectionError.AMOUNT_REQUIRED, checkCorrection(input(typed = 0), null))
        assertEquals(CorrectionError.NOTE_REQUIRED, checkCorrection(input(note = "   "), null))
    }

    @Test
    fun aCancelledExpenseTakesItsAmountFromTheExpenseNotFromTheTypedField() {
        val cancel = input(kind = CorrectionKind.EXPENSE_CANCELLED, forBookId = 1, typed = 0, moved = false, expenseId = 7)
        assertNull(checkCorrection(cancel, expenseTotal = 40_000))
        assertEquals(CorrectionError.AMOUNT_REQUIRED, checkCorrection(cancel, expenseTotal = 0))
    }

    @Test
    fun onlyAnAnswerOfNoLeavesTheExpectedCashAlone() {
        assertTrue(correctionMovesCash(entry(5_000, moved = null)))
        assertTrue(correctionMovesCash(entry(5_000, moved = true)))
        assertFalse(correctionMovesCash(entry(5_000, moved = false)))
    }

    @Test
    fun correctionsNetAddsTheSignedAmountsThatMoveCash() {
        val list = listOf(entry(20_000), entry(-5_000, moved = true), entry(-99_000, moved = false))
        assertEquals(15_000L, correctionsNet(list))
        assertEquals(0L, correctionsNet(emptyList()))
    }

    @Test
    fun correctionsChangeTheExpectedCashOfTheDrawer() {
        val closing = calculateClosing(
            openingCash = 100_000, cashSales = 50_000, expenses = emptyList(),
            corrections = listOf(entry(-10_000), entry(30_000, moved = false))
        )
        assertEquals(-10_000L, closing.corrections)
        assertEquals(140_000L, closing.expectedCash)
    }

    @Test
    fun theAuditEntryOfACorrectionIsLoggedWithoutReviewForAnAdmin() {
        val e = entry(-10_000).copy(id = 3, bookId = 2)
        val audit = correctionEntryAudit(AuditWho(1, "Owner", UserRole.ADMIN), e)
        assertEquals(AuditAction.CORRECTION_ADDED, audit.action)
        assertEquals(AuditTarget.CORRECTION, audit.targetType)
        assertEquals(3L, audit.targetId)
        assertEquals(-10_000L, audit.amount)
        assertEquals("OTHER", audit.newValue)
        assertEquals(ReviewStatus.NONE, audit.status)
    }

    @Test
    fun aReportCorrectionKeepsTheEarlierBookLabelAndSurvivesTheJson() {
        val line = reportCorrection(entry(-5_000, moved = false).copy(kind = CorrectionKind.EXPENSE_MISSING), "2027-004")
        assertEquals("2027-004", line.forBook)
        assertFalse(line.movesCash)
        val cash = buildReportCash(emptyList(), emptyList(), listOf(line))
        assertEquals(listOf(line), cash.corrections)
    }
}
