package com.albertsalendah.cafecashier.domain

import com.albertsalendah.cafecashier.data.db.CashDirection
import com.albertsalendah.cafecashier.data.db.CashMovement
import com.albertsalendah.cafecashier.data.db.CashMovementReason
import com.albertsalendah.cafecashier.data.db.CorrectionKind
import com.albertsalendah.cafecashier.data.db.Expense
import com.albertsalendah.cafecashier.data.db.ExpensePool
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class ReportCashTest {

    private fun expense(
        total: Long, name: String, pool: ExpensePool = ExpensePool.DAILY_CASH, cancelled: Boolean = false,
        after: Long? = null, categoryId: Long = 1, day: Long = 10
    ) = Expense(
        categoryId = categoryId, categoryName = name, name = "x", unitAmount = total, quantity = 1, total = total,
        pool = pool, day = day, cancelled = cancelled, expectedCashAfter = after
    )

    private fun move(direction: CashDirection, amount: Long, after: Long? = null) = CashMovement(
        bookId = 1, direction = direction, amount = amount, reason = CashMovementReason.OTHER, note = "n", at = 0,
        expectedCashAfter = after
    )

    @Test
    fun drawerExpensesAreGroupedByTheSavedCategoryNameBiggestFirstAndCancelledOnesSkipped() {
        val cash = buildReportCash(
            listOf(
                expense(10_000, "Supplies"), expense(5_000, "Supplies"), expense(40_000, "Gas"),
                expense(99_000, "Gas", cancelled = true), expense(500_000, "Rent", ExpensePool.OPERATIONAL)
            ),
            emptyList()
        )
        assertEquals(listOf(ReportExpenseLine("Gas", 1, 40_000), ReportExpenseLine("Supplies", 2, 15_000)), cash.drawerExpenses)
        assertEquals(55_000L, cash.drawerTotal)
        assertEquals(500_000L, cash.operationalTotal)
    }

    @Test
    fun movementsAreListedInOrderWithTheirReasonAndNote() {
        val cash = buildReportCash(emptyList(), listOf(move(CashDirection.OUT, 70_000), move(CashDirection.IN, 5_000)))
        assertEquals(
            listOf(
                ReportCashLine(CashDirection.OUT, CashMovementReason.OTHER, "n", 70_000),
                ReportCashLine(CashDirection.IN, CashMovementReason.OTHER, "n", 5_000)
            ),
            cash.movements
        )
    }

    @Test
    fun theLowestExpectedCashComesFromExpensesAndCashOutsButNotFromCancelledExpenses() {
        assertNull(buildReportCash(listOf(expense(1, "A")), listOf(move(CashDirection.OUT, 1))).lowestExpected)
        val cash = buildReportCash(
            listOf(expense(1, "A", after = -30_000), expense(1, "A", cancelled = true, after = -900_000)),
            listOf(move(CashDirection.OUT, 1, after = -80_000), move(CashDirection.OUT, 1, after = -5_000))
        )
        assertEquals(-80_000L, cash.lowestExpected)
    }

    @Test
    fun aReportFrozenBeforeThisPhaseStillReads() {
        val oldJson = """{"version":1,"bookLabel":"2027-001","openedAt":1,"openedBusinessDate":1,"openedBy":null,
            "openingCash":0,"closedAt":2,"closedBy":null,"closedByStaff":false,"unreviewedAtClose":0,
            "sales":{"paidCount":0,"freeCount":0,"subtotal":0,"productDiscounts":0,"orderDiscounts":0,"netSales":0,
            "tax":0,"service":0,"rounding":0,"total":0},"voided":{"count":0,"total":0},"discounts":[],"cashiers":[],
            "dates":[],"carried":{"count":0,"total":0},"cancelled":{"count":0,"total":0},"spansDays":1}"""
        val report = closingReportFromJson(oldJson)!!
        assertEquals(ReportCash(), report.cash)
        assertEquals(emptyList<ReportRejected>(), report.rejected)
    }

    @Test
    fun cashAndRejectedItemsSurviveTheJsonRoundTrip() {
        val cash = buildReportCash(listOf(expense(10_000, "Gas", after = -1)), listOf(move(CashDirection.IN, 5)))
        val report = ClosingReport(
            bookLabel = "2027-001", openedAt = 1, openedBusinessDate = 1, openedBy = null, openingCash = 0,
            closedAt = 2, closedBy = null, closedByStaff = false, unreviewedAtClose = 0,
            sales = ReportSales(0, 0, 0, 0, 0, 0, 0, 0, 0, 0), voided = ReportVoided(0, 0), discounts = emptyList(),
            cashiers = emptyList(), dates = emptyList(), carried = ReportBills(0, 0), cancelled = ReportBills(0, 0),
            spansDays = 1, cash = cash, rejected = listOf(ReportRejected("EXPENSE_ADDED", 10_000, "not ours"))
        )
        assertEquals(report, closingReportFromJson(report.toJson()))
    }

    @Test
    fun correctionsTravelWithTheFrozenReportAndOlderReportsHaveNone() {
        val line = ReportCorrection(CorrectionKind.CASH_COUNT, "2027-003", -7_000, null, "recount")
        val report = ClosingReport(
            bookLabel = "2027-004", openedAt = 1, openedBusinessDate = 1, openedBy = null, openingCash = 0,
            closedAt = 2, closedBy = null, closedByStaff = false, unreviewedAtClose = 0,
            sales = ReportSales(0, 0, 0, 0, 0, 0, 0, 0, 0, 0), voided = ReportVoided(0, 0), discounts = emptyList(),
            cashiers = emptyList(), dates = emptyList(), carried = ReportBills(0, 0), cancelled = ReportBills(0, 0),
            spansDays = 1, cash = buildReportCash(emptyList(), emptyList(), listOf(line))
        )
        assertEquals(listOf(line), closingReportFromJson(report.toJson())!!.cash.corrections)
        assertEquals(emptyList<ReportCorrection>(), ReportCash().corrections)
    }

    @Test
    fun sharePercentRoundsHalfUpAndNeverDividesByZero() {
        assertEquals(0, sharePercent(5, 0))
        assertEquals(100, sharePercent(7, 7))
        assertEquals(33, sharePercent(1, 3))
        assertEquals(67, sharePercent(2, 3))
        assertEquals(13, sharePercent(1, 8))     // 12.5 -> 13
    }

    @Test
    fun reportExpensesAreGroupedPerKindBySavedNameWithAFallbackForOldRows() {
        val day = 10L
        val r = buildReport(
            EpochDayRange(day, day), emptyList(), emptyList(), emptyList(),
            listOf(
                expense(30_000, "Old name", categoryId = 1),                  // renamed since: the saved name stays
                expense(10_000, "", categoryId = 2),                          // from before the snapshot
                expense(400_000, "Rent", ExpensePool.OPERATIONAL, categoryId = 3),
                expense(1_000, "Gone", cancelled = true)
            ),
            mapOf(1L to "New name", 2L to "Milk", 3L to "Rent")
        )
        assertEquals(40_000L, r.expenses.dailyCash)
        assertEquals(listOf(CategoryExpense("Old name", 30_000), CategoryExpense("Milk", 10_000)), r.expenses.drawerCategories)
        assertEquals(listOf(CategoryExpense("Rent", 400_000)), r.expenses.operationalCategories)
        assertEquals(440_000L, r.expenses.total)
    }
}
