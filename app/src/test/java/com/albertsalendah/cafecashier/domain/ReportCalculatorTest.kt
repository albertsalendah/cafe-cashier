package com.albertsalendah.cafecashier.domain

import com.albertsalendah.cafecashier.data.db.OrderType
import org.junit.Assert.assertEquals
import org.junit.Test

// The small shared pieces. The figures of a range are in ReportFiguresTest; the SQL that produces them is
// checked against a real SQLite database by the phase check (see the handover).
class ReportCalculatorTest {

    @Test
    fun lineNetAmountMatchesTheSaleCalculator() {
        for ((price, qty, pct) in listOf(Triple(12_550L, 1, 10), Triple(3_333L, 3, 15), Triple(999L, 7, 33), Triple(5_000L, 2, 0))) {
            val calc = calculateSale(listOf(CalcLine(price, qty, pct)), null, OrderType.DINE_IN, PricingSettings())
            assertEquals(calc.subtotal - calc.productDiscountTotal, lineNetAmount(price, qty, pct))
        }
    }

    @Test
    fun lineNetAmountRoundsTheDiscountHalfUpOncePerLine() {
        // 12.550 - 10% = 1.255 discount -> 11.295
        assertEquals(11_295L, lineNetAmount(12_550, 1, 10))
        // 3 x 3.333 = 9.999; 15% = 1499.85 -> 1.500; 9.999 - 1.500 = 8.499
        assertEquals(8_499L, lineNetAmount(3_333, 3, 15))
    }

    @Test
    fun lineNetAmountKeepsTheDiscountPercentBetween0And100() {
        assertEquals(0L, lineNetAmount(10_000, 1, 150))
        assertEquals(10_000L, lineNetAmount(10_000, 1, -5))
    }

    @Test
    fun sharePercentRoundsHalfUpAndSurvivesAnEmptyWhole() {
        assertEquals(33, sharePercent(1, 3))
        assertEquals(67, sharePercent(2, 3))
        assertEquals(50, sharePercent(1, 2))
        assertEquals(0, sharePercent(5, 0))
    }

    @Test
    fun theExpenseSummaryTotalIsBothKinds() {
        assertEquals(580_000L, ExpenseSummary(80_000, 500_000, emptyList(), emptyList()).total)
    }
}
