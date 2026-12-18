package com.albertsalendah.cafecashier.domain

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.time.LocalDate

class ReportFiguresTest {

    private val day = LocalDate.of(2026, 11, 16).toEpochDay()        // a Monday
    private val range = EpochDayRange(day, day + 6)

    private fun sales(
        paid: Int = 0, free: Int = 0, gross: Long = 0, pd: Long = 0, od: Long = 0, net: Long = 0,
        tax: Long = 0, service: Long = 0, rounding: Long = 0, total: Long = 0
    ) = ReportSales(paid, free, gross, pd, od, net, tax, service, rounding, total)

    private fun raw(
        sales: ReportSales = NO_SALES,
        refunds: RefundTotals = NO_REFUNDS,
        drawer: List<ReportExpenseLine> = emptyList(),
        operational: List<ReportExpenseLine> = emptyList(),
        products: List<ProductTotal> = emptyList(),
        perDay: List<ReportDateLine> = emptyList(),
        addOns: List<AddOnTotal> = emptyList()
    ) = ReportRaw(
        sales = sales, voided = ReportVoided(0, 0), refunds = refunds, drawerExpenses = drawer,
        operationalExpenses = operational, products = products, perDay = perDay, addOns = addOns
    )

    @Test
    fun addOnsAreListedMostRevenueFirstAndSummedSeparately() {
        val f = buildFigures(
            range,
            raw(addOns = listOf(
                AddOnTotal("Oat milk", 4, 8_000),
                AddOnTotal("Extra shot", 3, 9_000),
                AddOnTotal("Ice", 10, 8_000),
                AddOnTotal("Boba", 4, 8_000)
            ))
        )
        assertEquals(listOf("Extra shot", "Ice", "Boba", "Oat milk"), f.addOns.map { it.name })
        assertEquals(33_000L, f.addOnRevenue)
        assertEquals(0L, buildFigures(range, raw()).addOnRevenue)
    }

    @Test
    fun aRangeWithNothingIsAllZeroAndDoesNotFail() {
        val f = buildFigures(range, raw())
        assertFalse(f.hasSales)
        assertEquals(0L, f.headline.netSales)
        assertEquals(0L, f.headline.averageSale)
        assertEquals(0L, f.cashBalance)
        assertEquals(0L, f.afterOperational)
        assertTrue(f.products.isEmpty())
    }

    @Test
    fun theHeadlineIsNetSalesAndFreeSalesAreLeftOutOfCountAndAverage() {
        val f = buildFigures(
            range,
            raw(sales(paid = 4, free = 1, gross = 70_000, pd = 3_000, od = 2_000, net = 60_000, tax = 6_000, service = 3_000, rounding = 100, total = 69_100))
        )
        with(f.headline) {
            assertEquals(3, saleCount)
            assertEquals(1, freeCount)
            assertEquals(60_000L, netSales)
            assertEquals(20_000L, averageSale)
            assertEquals(69_100L, totalCollected)
        }
        assertTrue(f.hasSales)
    }

    @Test
    fun theAverageRoundsHalfUp() {
        val f = buildFigures(range, raw(sales(paid = 2, net = 15, total = 15)))
        assertEquals(8L, f.headline.averageSale)   // 7.5 -> 8
    }

    @Test
    fun refundsAreTakenOffNetSalesTaxServiceRoundingAndTheTotal() {
        val f = buildFigures(
            range,
            raw(
                sales = sales(paid = 2, net = 50_000, tax = 5_000, service = 2_500, rounding = 200, total = 57_700),
                refunds = RefundTotals(count = 1, amount = 11_050, net = 10_000, tax = 1_000, service = 50, rounding = 0)
            ).let { it.copy(refunds = RefundTotals(1, 10_000 + 1_000 + 50, 10_000, 1_000, 50, 0)) }
        )
        with(f.headline) {
            assertEquals(40_000L, netSales)
            assertEquals(4_000L, tax)
            assertEquals(2_450L, service)
            assertEquals(200L, rounding)
            assertEquals(46_650L, totalCollected)
            assertEquals(25_000L, averageSale)   // refunds are not sales: 50.000 / 2
        }
    }

    @Test
    fun aRefundInARangeWithoutSalesStillShowsAsMinus() {
        val f = buildFigures(range, raw(refunds = RefundTotals(1, 5_000, 5_000, 0, 0, 0)))
        assertFalse(f.hasSales)
        assertEquals(-5_000L, f.headline.netSales)
        assertEquals(-5_000L, f.headline.totalCollected)
    }

    @Test
    fun balanceIsTotalCollectedMinusDrawerExpensesAndThenOperationalCosts() {
        val f = buildFigures(
            range,
            raw(
                sales = sales(paid = 1, net = 100_000, total = 110_000),
                drawer = listOf(ReportExpenseLine("Ingredients", 2, 30_000)),
                operational = listOf(ReportExpenseLine("Rent", 1, 500_000))
            )
        )
        assertEquals(80_000L, f.cashBalance)
        assertEquals(-420_000L, f.afterOperational)
    }

    @Test
    fun expenseCategoriesAreBiggestFirstWithABlankNameShownAsAQuestionMark() {
        val f = buildFigures(
            range,
            raw(drawer = listOf(ReportExpenseLine("Milk", 1, 5_000), ReportExpenseLine("", 1, 9_000), ReportExpenseLine("Beans", 3, 5_000)))
        )
        assertEquals(listOf("?", "Beans", "Milk"), f.expenses.drawerCategories.map { it.categoryName })
        assertEquals(19_000L, f.expenses.dailyCash)
        assertEquals(0L, f.expenses.operational)
    }

    @Test
    fun productsAreOrderedByQuantityThenRevenueThenName() {
        val f = buildFigures(
            range,
            raw(
                products = listOf(
                    ProductTotal(1, "B", 2, 10_000, 1), ProductTotal(2, "A", 2, 10_000, 2),
                    ProductTotal(3, "C", 2, 18_000, 3), ProductTotal(4, "D", 9, 9_000, 4)
                )
            )
        )
        assertEquals(listOf("D", "C", "A", "B"), f.products.map { it.name })
    }

    @Test
    fun theDaysComeOldestFirst() {
        val f = buildFigures(range, raw(perDay = listOf(ReportDateLine(day + 2, 1, 5), ReportDateLine(day, 2, 9))))
        assertEquals(listOf(day, day + 2), f.perDay.map { it.date })
    }

    // ---- comparison ----

    @Test
    fun thePreviousRangeIsTheSameLengthRightBefore() {
        assertEquals(EpochDayRange(day - 7, day - 1), previousRange(range))
        assertEquals(EpochDayRange(day - 1, day - 1), previousRange(EpochDayRange(day, day)))
    }

    @Test
    fun percentChangeRoundsHalfAwayFromZeroAndNeedsAnEarlierPeriod() {
        assertEquals(12, percentChange(112, 100))
        assertEquals(-12, percentChange(88, 100))
        assertEquals(0, percentChange(100, 100))
        assertEquals(17, percentChange(7, 6))       // 16.67
        assertEquals(-17, percentChange(5, 6))      // -16.67
        assertEquals(100, percentChange(200, 100))
        assertNull(percentChange(100, 0))
        assertNull(percentChange(100, -5))
    }

    @Test
    fun quantityChangesCountANewProductInFullAndNeedAnEarlierPeriodWithSales() {
        val now = listOf(ProductSales(1, "Latte", 10, 0), ProductSales(2, "Tea", 3, 0))
        val before = buildFigures(
            range,
            raw(sales = sales(paid = 1, net = 1, total = 1), products = listOf(ProductTotal(1, "Latte", 12, 0, 1)))
        )
        assertEquals(mapOf(1L to -2, 2L to 3), quantityChanges(now, before))
        assertEquals(emptyMap<Long, Int>(), quantityChanges(now, buildFigures(range, raw())))
        assertEquals(emptyMap<Long, Int>(), quantityChanges(now, null))
    }

    // ---- chart ----

    @Test
    fun theChartUsesADayPerBarUpToTwoMonthsAWeekUpToAYearThenAMonth() {
        assertEquals(BucketSize.DAY, bucketSizeFor(EpochDayRange(day, day + 61)))
        assertEquals(BucketSize.WEEK, bucketSizeFor(EpochDayRange(day, day + 62)))
        assertEquals(BucketSize.WEEK, bucketSizeFor(EpochDayRange(day, day + 365)))
        assertEquals(BucketSize.MONTH, bucketSizeFor(EpochDayRange(day, day + 366)))
    }

    @Test
    fun dailyBarsIncludeQuietDaysAsZero() {
        val bars = chartBars(EpochDayRange(day, day + 3), listOf(ReportDateLine(day, 1, 10), ReportDateLine(day + 2, 2, 30)))
        assertEquals(listOf(10L, 0L, 30L, 0L), bars.map { it.netSales })
        assertEquals(listOf(day, day + 1, day + 2, day + 3), bars.map { it.startDay })
    }

    @Test
    fun weeklyBarsStartOnMondayAndAreCutAtTheRangeEnds() {
        // Wed 18 Nov 2026 .. Tue 2 Feb 2027 is 77 days: weekly bars.
        val from = LocalDate.of(2026, 11, 18).toEpochDay()
        val to = LocalDate.of(2027, 2, 2).toEpochDay()
        val perDay = listOf(ReportDateLine(from, 1, 5), ReportDateLine(from + 4, 1, 7), ReportDateLine(from + 5, 1, 11), ReportDateLine(to, 1, 100))
        val bars = chartBars(EpochDayRange(from, to), perDay)
        assertEquals(from, bars.first().startDay)
        assertEquals(LocalDate.of(2026, 11, 22).toEpochDay(), bars.first().endDay)   // that Sunday
        assertEquals(5L + 7L, bars.first().netSales)                                  // Wed + Sun
        assertEquals(LocalDate.of(2026, 11, 23).toEpochDay(), bars[1].startDay)       // next Monday
        assertEquals(11L, bars[1].netSales)
        assertEquals(to, bars.last().endDay)
        assertEquals(100L, bars.last().netSales)
        assertEquals(bars.size, bars.map { it.startDay }.toSet().size)
        assertEquals(77L, bars.sumOf { it.endDay - it.startDay + 1 })                 // every day in exactly one bar
    }

    @Test
    fun monthlyBarsFollowCalendarMonths() {
        val from = LocalDate.of(2026, 1, 15).toEpochDay()
        val to = LocalDate.of(2027, 3, 10).toEpochDay()
        val bars = chartBars(EpochDayRange(from, to), listOf(ReportDateLine(from, 1, 4), ReportDateLine(LocalDate.of(2026, 2, 1).toEpochDay(), 1, 6)))
        assertEquals(LocalDate.of(2026, 1, 31).toEpochDay(), bars.first().endDay)
        assertEquals(4L, bars[0].netSales)
        assertEquals(LocalDate.of(2026, 2, 1).toEpochDay(), bars[1].startDay)
        assertEquals(6L, bars[1].netSales)
        assertEquals(15, bars.size)                                                   // Jan 2026 .. Mar 2027
        assertEquals(to, bars.last().endDay)
    }

    @Test
    fun busyHoursRunFromTheFirstToTheLastHourWithSalesAndFillTheGaps() {
        val lines = listOf(HourLine(10, 2, 20), HourLine(13, 1, 5), HourLine(15, 0, 0))
        assertEquals(listOf(10, 11, 12, 13), busyHours(lines).map { it.hour })
        assertEquals(listOf(20L, 0L, 0L, 5L), busyHours(lines).map { it.netSales })
        assertEquals(emptyList<HourLine>(), busyHours(emptyList()))
    }

    @Test
    fun theWeekHasSevenDaysMondayFirst() {
        val week = fullWeek(listOf(WeekdayLine(4, 3, 30), WeekdayLine(0, 1, 5)))
        assertEquals((0..6).toList(), week.map { it.weekday })
        assertEquals(listOf(5L, 0L, 0L, 0L, 30L, 0L, 0L), week.map { it.netSales })
    }
}
