package com.albertsalendah.cafecashier.domain

import com.albertsalendah.cafecashier.data.db.OrderType
import com.albertsalendah.cafecashier.data.db.Refund
import com.albertsalendah.cafecashier.data.db.Sale
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class RefundRulesTest {

    // net 30.000 + tax 3.150 + service 1.500 + rounding 50 = 34.700
    private val sale = Sale(
        orderType = OrderType.DINE_IN, createdAt = 0, id = 5, billNumber = 17, businessDate = 10, netAmount = 30_000, taxAmount = 3_150,
        serviceAmount = 1_500, rounding = 50, total = 34_700
    )

    private fun refundOf(split: RefundSplit, id: Long = 1) = Refund(
        id = id, saleId = 5, bookId = 1, amount = split.amount, netAmount = split.net, taxAmount = split.tax,
        serviceAmount = split.service, rounding = split.rounding, reason = "r", at = 0, businessDate = 10
    )

    @Test
    fun whatIsLeftNeverGoesBelowZero() {
        assertEquals(10_000L, refundableLeft(50_000, 40_000))
        assertEquals(0L, refundableLeft(50_000, 60_000))
    }

    @Test
    fun checkRefundReportsTheFirstProblem() {
        assertEquals(RefundError.NOT_PAID, checkRefund(false, 100, 10, "why"))
        assertEquals(RefundError.NOTHING_LEFT, checkRefund(true, 0, 10, "why"))
        assertEquals(RefundError.BAD_AMOUNT, checkRefund(true, 100, 0, "why"))
        assertEquals(RefundError.OVER_MAX, checkRefund(true, 100, 101, "why"))
        assertEquals(RefundError.REASON_REQUIRED, checkRefund(true, 100, 100, "  "))
        assertNull(checkRefund(true, 100, 100, "why"))
    }

    @Test
    fun aWholeSaleRefundCopiesTheSalesOwnSplit() {
        val split = refundSplit(sale, emptyList(), 34_700)
        assertEquals(RefundSplit(net = 30_000, tax = 3_150, service = 1_500, rounding = 50), split)
        assertEquals(34_700L, split.amount)
    }

    @Test
    fun partialRefundsAreProportionalAndAlwaysAddUpExactly() {
        val first = refundSplit(sale, emptyList(), 10_000)
        assertEquals(10_000L, first.amount)
        val second = refundSplit(sale, listOf(refundOf(first)), 12_345)
        assertEquals(12_345L, second.amount)
        val rest = 34_700L - 10_000 - 12_345
        val third = refundSplit(sale, listOf(refundOf(first, 1), refundOf(second, 2)), rest)
        // together they equal the sale's own parts
        val all = listOf(first, second, third)
        assertEquals(sale.netAmount, all.sumOf { it.net })
        assertEquals(sale.taxAmount, all.sumOf { it.tax })
        assertEquals(sale.serviceAmount, all.sumOf { it.service })
        assertEquals(sale.rounding, all.sumOf { it.rounding })
        assertEquals(sale.total, all.sumOf { it.amount })
    }

    @Test
    fun aSaleWithNothingExtraSplitsIntoNetOnly() {
        val plain = Sale(orderType = OrderType.TAKEAWAY, createdAt = 0, netAmount = 20_000, total = 20_000)
        assertEquals(RefundSplit(7_000, 0, 0, 0), refundSplit(plain, emptyList(), 7_000))
    }

    @Test
    fun belowZeroIsAskedOnlyWhenTheDrawerWouldGoNegative() {
        assertTrue(refundGoesBelowZero(10_000, 10_001))
        assertEquals(false, refundGoesBelowZero(10_000, 10_000))
    }

    @Test
    fun theClosingReportLinesNameTheBillAndTheSalesBook() {
        val first = refundOf(refundSplit(sale, emptyList(), 10_000))
        val report = buildReportRefunds(listOf(first), mapOf(5L to sale.copy(bookId = 3)), mapOf(3L to "2027-001"))
        assertEquals(1, report.count)
        assertEquals(10_000L, report.amount)
        assertEquals(first.netAmount, report.net)
        val line = report.lines.single()
        assertEquals(17, line.billNumber)
        assertEquals("2027-001", line.fromBook)
        assertEquals("r", line.reason)
    }

    @Test
    fun refundsComeOffTheExpectedCash() {
        val closing = calculateClosing(100_000, 50_000, emptyList(), refunds = 20_000)
        assertEquals(130_000L, closing.expectedCash)
    }

    @Test
    fun aRefundThatWentBelowZeroShowsInTheLowestExpectedCash() {
        val flagged = refundOf(RefundSplit(1, 0, 0, 0)).copy(expectedCashAfter = -5_000)
        assertEquals(-5_000L, buildReportCash(emptyList(), emptyList(), refunds = listOf(flagged)).lowestExpected)
    }
}
