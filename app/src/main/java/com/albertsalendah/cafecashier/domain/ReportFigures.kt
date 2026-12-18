package com.albertsalendah.cafecashier.domain

import java.time.DayOfWeek
import java.time.LocalDate
import java.time.temporal.TemporalAdjusters

// The figures of the Reports screen (Phase 6a, Q36-Q44). Reports read database totals (SUM/COUNT in
// data/db/ReportDao) instead of loading every sale, so a year of sales opens as fast as a day. The small
// line classes double as query results (their property names are the column names, no default values).
// Pure, so it is unit-tested on the JVM.

/** Refunds issued in the range, on the business date they were issued (Q43). [amount] is the cash handed back. */
data class RefundTotals(
    val count: Int,
    val amount: Long,
    val net: Long,
    val tax: Long,
    val service: Long,
    val rounding: Long
)

/** One product's total as the query returns it; [lastLine] is the newest line, whose name is the one shown. */
data class ProductTotal(val productId: Long, val name: String, val quantity: Int, val revenue: Long, val lastLine: Long)

/**
 * One add-on's total: how many times it was chosen (a line of 2 with the add-on counts 2) and what it
 * brought in at its saved price (#13). Same basis as the product lines: after nothing, before the order
 * discount and the tax split; the product discount never applies to an add-on.
 */
data class AddOnTotal(val name: String, val quantity: Int, val revenue: Long)

/** A menu category's units and revenue ([name] is empty for a product that had no category). */
data class CategorySales(val name: String, val quantity: Int, val revenue: Long)

/** [type] is DINE_IN or TAKEAWAY. */
data class OrderTypeLine(val type: String, val count: Int, val netSales: Long)

/** [hour] is 0..23 on the café's clock, the hour the payment was made. */
data class HourLine(val hour: Int, val count: Int, val netSales: Long)

/** [weekday] is 0 = Monday .. 6 = Sunday, of the business date. */
data class WeekdayLine(val weekday: Int, val count: Int, val netSales: Long)

/** Changes of the range that were not reviewed (waiting) or rejected by an Admin. Counts only, no amounts. */
data class ReviewCounts(val pending: Int, val rejected: Int)

// Everything the queries return for one range, before it is put together.
data class ReportRaw(
    val sales: ReportSales,
    val voided: ReportVoided,
    val refunds: RefundTotals,
    val perDay: List<ReportDateLine> = emptyList(),
    val products: List<ProductTotal> = emptyList(),
    val addOns: List<AddOnTotal> = emptyList(),
    val categories: List<CategorySales> = emptyList(),
    val orderTypes: List<OrderTypeLine> = emptyList(),
    val cashiers: List<ReportCashierLine> = emptyList(),
    val discounts: List<ReportDiscountLine> = emptyList(),
    val byHour: List<HourLine> = emptyList(),
    val byWeekday: List<WeekdayLine> = emptyList(),
    val drawerExpenses: List<ReportExpenseLine> = emptyList(),
    val operationalExpenses: List<ReportExpenseLine> = emptyList(),
    val booksTouched: Int = 0,
    val review: ReviewCounts = ReviewCounts(0, 0)
)

val NO_SALES = ReportSales(0, 0, 0, 0, 0, 0, 0, 0, 0, 0)
val NO_REFUNDS = RefundTotals(0, 0, 0, 0, 0, 0)

// The sales numbers of a range with refunds already taken off (Q36, Q38, Q43). Net sales is after discounts
// and before tax, service charge and rounding; the service charge is shown apart and is not revenue (Q38).
// Free sales (total Rp 0) are counted apart and left out of the average (Q14).
data class SalesHeadline(
    val saleCount: Int,
    val freeCount: Int,
    val gross: Long,
    val productDiscounts: Long,
    val orderDiscounts: Long,
    val netBeforeRefunds: Long,
    val refundedNet: Long,
    val tax: Long,                  // collected, minus the tax of refunds
    val service: Long,              // collected, minus the service charge of refunds
    val rounding: Long,             // signed, refunds' rounding taken off
    val totalCollected: Long        // what the drawer took in, minus the cash handed back
) {
    /** The big number: net sales after refunds. */
    val netSales: Long get() = netBeforeRefunds - refundedNet

    // Net sales per paid sale (before refunds, which are not sales), rounded half up; 0 without sales.
    val averageSale: Long get() = if (saleCount == 0) 0L else (netBeforeRefunds + saleCount / 2) / saleCount
}

data class ReportFigures(
    val range: EpochDayRange,
    val headline: SalesHeadline,
    val refunds: RefundTotals,
    val voided: ReportVoided,
    val perDay: List<ReportDateLine>,       // days that had sales, oldest first
    val products: List<ProductSales>,       // every product sold, best first
    val addOns: List<AddOnTotal>,           // every add-on chosen, most revenue first (#13)
    val categories: List<CategorySales>,
    val orderTypes: List<OrderTypeLine>,
    val cashiers: List<ReportCashierLine>,
    val discounts: List<ReportDiscountLine>,
    val byHour: List<HourLine>,
    val byWeekday: List<WeekdayLine>,
    val expenses: ExpenseSummary,
    val booksTouched: Int,
    val review: ReviewCounts
) {
    /** What the add-ons brought in (their own report line, #13); 0 when none was sold. */
    val addOnRevenue: Long get() = addOns.sumOf { it.revenue }

    /** True when anything was paid in the range, free sales included. */
    val hasSales: Boolean get() = headline.saleCount + headline.freeCount > 0

    /** Total collected minus the drawer expenses: what the drawer should have gained. Not profit (Q36). */
    val cashBalance: Long get() = headline.totalCollected - expenses.dailyCash

    /** The cash balance minus the operational costs, which are paid from outside the drawer. Not profit. */
    val afterOperational: Long get() = cashBalance - expenses.operational
}

fun buildFigures(range: EpochDayRange, raw: ReportRaw): ReportFigures {
    val s = raw.sales
    val r = raw.refunds
    val headline = SalesHeadline(
        saleCount = s.paidCount - s.freeCount,
        freeCount = s.freeCount,
        gross = s.subtotal,
        productDiscounts = s.productDiscounts,
        orderDiscounts = s.orderDiscounts,
        netBeforeRefunds = s.netSales,
        refundedNet = r.net,
        tax = s.tax - r.tax,
        service = s.service - r.service,
        rounding = s.rounding - r.rounding,
        totalCollected = s.total - r.amount
    )

    val products = raw.products
        .map { ProductSales(it.productId, it.name, it.quantity, it.revenue) }
        .sortedWith(
            compareByDescending<ProductSales> { it.quantity }
                .thenByDescending { it.revenue }
                .thenBy { it.name.lowercase() }
        )

    fun categories(lines: List<ReportExpenseLine>) = lines
        .groupBy { it.name.ifBlank { "?" } }
        .map { (name, rows) -> CategoryExpense(name, rows.sumOf { it.amount }) }
        .sortedWith(compareByDescending<CategoryExpense> { it.total }.thenBy { it.categoryName.lowercase() })
    val drawer = categories(raw.drawerExpenses)
    val operational = categories(raw.operationalExpenses)

    return ReportFigures(
        range = range,
        headline = headline,
        refunds = r,
        voided = raw.voided,
        perDay = raw.perDay.sortedBy { it.date },
        products = products,
        addOns = raw.addOns.sortedWith(compareByDescending<AddOnTotal> { it.revenue }.thenByDescending { it.quantity }.thenBy { it.name.lowercase() }),
        categories = raw.categories.sortedWith(compareByDescending<CategorySales> { it.revenue }.thenBy { it.name.lowercase() }),
        orderTypes = raw.orderTypes.sortedByDescending { it.netSales },
        cashiers = raw.cashiers.sortedByDescending { it.netSales },
        discounts = raw.discounts.sortedByDescending { it.amount },
        byHour = raw.byHour.sortedBy { it.hour },
        byWeekday = raw.byWeekday.sortedBy { it.weekday },
        expenses = ExpenseSummary(drawer.sumOf { it.total }, operational.sumOf { it.total }, drawer, operational),
        booksTouched = raw.booksTouched,
        review = raw.review
    )
}

// ---- Comparison with the period before (Q41) ----

/** The range of the same length that ends the day before [range] starts. */
fun previousRange(range: EpochDayRange): EpochDayRange {
    val days = range.dayCount
    return EpochDayRange(range.fromDay - days, range.fromDay - 1)
}

/**
 * How much [current] is above (+) or below (-) [previous], as a whole percent rounded half away from zero.
 * null when there is nothing to compare with (the earlier period had no sales).
 */
fun percentChange(current: Long, previous: Long): Int? {
    if (previous <= 0L) return null
    val diff = (current - previous) * 100
    val half = previous / 2
    return (if (diff >= 0) (diff + half) / previous else -((-diff + half) / previous)).toInt()
}

/** How many more (+) or fewer (-) of each product were sold than in [previous]; a new product counts all. */
fun quantityChanges(current: List<ProductSales>, previous: ReportFigures?): Map<Long, Int> {
    if (previous == null || !previous.hasSales) return emptyMap()
    val before = previous.products.associate { it.productId to it.quantity }
    return current.associate { it.productId to it.quantity - (before[it.productId] ?: 0) }
}

// ---- Chart buckets ----

enum class BucketSize { DAY, WEEK, MONTH }

/** One bar of the sales chart: the days [startDay]..[endDay] (inside the range) and their net sales. */
data class ChartBar(val startDay: Long, val endDay: Long, val netSales: Long)

const val CHART_DAILY_MAX_DAYS = 62L
const val CHART_WEEKLY_MAX_DAYS = 366L

// A day per bar up to two months, a week per bar up to a year, a month per bar beyond that.
fun bucketSizeFor(range: EpochDayRange): BucketSize = when {
    range.dayCount <= CHART_DAILY_MAX_DAYS -> BucketSize.DAY
    range.dayCount <= CHART_WEEKLY_MAX_DAYS -> BucketSize.WEEK
    else -> BucketSize.MONTH
}

/**
 * The bars of the chart, oldest first, with a bar of 0 for a day, week or month without sales so the
 * chart is honest about gaps. Weeks start on Monday and months on the 1st; the first and last bar are cut
 * at the range's own ends.
 */
fun chartBars(range: EpochDayRange, perDay: List<ReportDateLine>): List<ChartBar> {
    val byDay = perDay.associate { it.date to it.netSales }
    val size = bucketSizeFor(range)
    val bars = mutableListOf<ChartBar>()
    var start = range.fromDay
    while (start <= range.toDay) {
        val date = LocalDate.ofEpochDay(start)
        val end = when (size) {
            BucketSize.DAY -> start
            BucketSize.WEEK -> date.with(TemporalAdjusters.nextOrSame(DayOfWeek.SUNDAY)).toEpochDay()
            BucketSize.MONTH -> date.with(TemporalAdjusters.lastDayOfMonth()).toEpochDay()
        }.coerceAtMost(range.toDay)
        var sum = 0L
        for (day in start..end) sum += byDay[day] ?: 0L
        bars += ChartBar(start, end, sum)
        start = end + 1
    }
    return bars
}

/** The hours from the first to the last one that had a sale, with 0 for quiet hours in between. */
fun busyHours(lines: List<HourLine>): List<HourLine> {
    val active = lines.filter { it.count > 0 || it.netSales != 0L }
    if (active.isEmpty()) return emptyList()
    val byHour = lines.associateBy { it.hour }
    return (active.minOf { it.hour }..active.maxOf { it.hour }).map { byHour[it] ?: HourLine(it, 0, 0) }
}

/** All seven weekdays, Monday first, with 0 for a day that had no sales. */
fun fullWeek(lines: List<WeekdayLine>): List<WeekdayLine> {
    val byDay = lines.associateBy { it.weekday }
    return (0..6).map { byDay[it] ?: WeekdayLine(it, 0, 0) }
}
