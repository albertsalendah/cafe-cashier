package com.albertsalendah.cafecashier.ui.reports

import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.res.pluralStringResource
import androidx.compose.ui.res.stringResource
import com.albertsalendah.cafecashier.R
import com.albertsalendah.cafecashier.domain.BucketSize
import com.albertsalendah.cafecashier.domain.CategoryExpense
import com.albertsalendah.cafecashier.domain.ReportFigures
import com.albertsalendah.cafecashier.domain.bucketSizeFor
import com.albertsalendah.cafecashier.domain.busyHours
import com.albertsalendah.cafecashier.domain.chartBars
import com.albertsalendah.cafecashier.domain.fullWeek
import com.albertsalendah.cafecashier.domain.percentChange
import com.albertsalendah.cafecashier.domain.quantityChanges
import com.albertsalendah.cafecashier.domain.sharePercent
import com.albertsalendah.cafecashier.ui.formatEpochDay
import com.albertsalendah.cafecashier.ui.formatRupiah
import java.time.DayOfWeek
import java.time.format.TextStyle
import java.util.Locale
import kotlin.math.abs

// The cards of the Reports screen (Phase 6a). The figures come from ReportFigures; nothing is worked out here
// except wording.

private const val TOP_PRODUCTS = 10

// "Up 12% from the period before" in the error colour when it is down. Nothing is shown when there is no
// earlier period to compare with.
@Composable
private fun ChangeText(percent: Int?) {
    if (percent == null) return
    val text = when {
        percent > 0 -> stringResource(R.string.report_change_up, percent)
        percent < 0 -> stringResource(R.string.report_change_down, -percent)
        else -> stringResource(R.string.report_change_same)
    }
    Text(
        text = text,
        style = MaterialTheme.typography.bodySmall,
        color = if (percent < 0) MaterialTheme.colorScheme.error else MaterialTheme.colorScheme.onSurfaceVariant
    )
}

@Composable
private fun Hint(text: String) {
    Text(text, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
}

@Composable
internal fun SalesCard(f: ReportFigures, before: ReportFigures) {
    val h = f.headline
    // The earlier period only counts when something was sold in it.
    fun change(now: Long, then: Long): Int? = if (before.hasSales) percentChange(now, then) else null
    val b = before.headline
    Card(stringResource(R.string.report_sales_section)) {
        Text(
            text = stringResource(R.string.report_net_sales) + ": " + formatRupiah(h.netSales),
            style = MaterialTheme.typography.headlineSmall
        )
        Hint(stringResource(R.string.report_net_sales_hint))
        ChangeText(change(h.netSales, b.netSales))

        if (!f.hasSales && f.refunds.count == 0) {
            Text(
                text = stringResource(R.string.report_no_sales),
                color = MaterialTheme.colorScheme.onSurfaceVariant
            )
        } else {
            Line(stringResource(R.string.report_sale_count), h.saleCount.toString())
            ChangeText(change(h.saleCount.toLong(), b.saleCount.toLong()))
            if (h.freeCount > 0) Line(stringResource(R.string.report_free_sales), h.freeCount.toString())
            Line(stringResource(R.string.report_average_net), formatRupiah(h.averageSale))
            ChangeText(change(h.averageSale, b.averageSale))
            Line(stringResource(R.string.report_gross), formatRupiah(h.gross))
            if (h.productDiscounts > 0) {
                Line(stringResource(R.string.product_discounts), "-" + formatRupiah(h.productDiscounts))
            }
            if (h.orderDiscounts > 0) {
                Line(stringResource(R.string.order_discount_label), "-" + formatRupiah(h.orderDiscounts))
            }
            if (f.refunds.count > 0) {
                Line(
                    stringResource(
                        R.string.report_refunds_line,
                        pluralStringResource(R.plurals.sales_count, f.refunds.count, f.refunds.count)
                    ),
                    "-" + formatRupiah(f.refunds.net)
                )
                Hint(stringResource(R.string.report_refunds_hint))
            }
            if (h.tax != 0L) Line(stringResource(R.string.report_tax_collected), formatRupiah(h.tax))
            if (h.service != 0L) Line(stringResource(R.string.report_service_collected), formatRupiah(h.service))
            if (h.rounding != 0L) {
                val sign = if (h.rounding > 0) "+" else "-"
                Line(stringResource(R.string.rounding), sign + formatRupiah(abs(h.rounding)))
            }
            Line(stringResource(R.string.report_total_collected), formatRupiah(h.totalCollected), bold = true)
        }
        if (f.voided.count > 0) {
            Text(
                text = stringResource(
                    R.string.report_voided_note,
                    pluralStringResource(R.plurals.sales_count, f.voided.count, f.voided.count),
                    formatRupiah(f.voided.total)
                ),
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.error
            )
        }
    }
}

// Net sales per day (per week or month for a long range). A single day has nothing to compare, so no chart.
@Composable
internal fun SalesChartCard(f: ReportFigures) {
    if (f.range.dayCount < 2) return
    val bars = chartBars(f.range, f.perDay)
    val title = when (bucketSizeFor(f.range)) {
        BucketSize.DAY -> R.string.report_chart_day
        BucketSize.WEEK -> R.string.report_chart_week
        BucketSize.MONTH -> R.string.report_chart_month
    }
    Card(stringResource(title)) {
        if (f.perDay.isEmpty()) {
            Text(
                text = stringResource(R.string.report_chart_empty),
                color = MaterialTheme.colorScheme.onSurfaceVariant
            )
        } else {
            val highest = bars.maxOf { it.netSales }
            val heading = stringResource(title)
            BarChart(
                values = bars.map { it.netSales },
                description = heading,
                startLabel = formatEpochDay(bars.first().startDay),
                endLabel = formatEpochDay(bars.last().endDay)
            )
            Hint(stringResource(R.string.report_chart_highest, formatRupiah(highest)))
        }
    }
}

@Composable
internal fun ExpensesCard(f: ReportFigures) {
    val e = f.expenses
    Card(stringResource(R.string.report_expenses_section)) {
        Text(text = formatRupiah(e.total), style = MaterialTheme.typography.headlineSmall)
        ExpenseGroup(stringResource(R.string.expense_pool_daily), e.dailyCash, e.drawerCategories)
        ExpenseGroup(stringResource(R.string.expense_pool_operational), e.operational, e.operationalCategories)
    }
}

// One kind of expense (Drawer or Operational): its total, then each category with its share of that total.
@Composable
private fun ExpenseGroup(title: String, total: Long, categories: List<CategoryExpense>) {
    Line(title, formatRupiah(total), bold = true)
    categories.forEach {
        Line(
            label = "  " + stringResource(R.string.report_category_share, it.categoryName, sharePercent(it.total, total)),
            value = formatRupiah(it.total)
        )
    }
}

// Two balances, neither called profit (Q36): what the drawer should have gained, and that minus the costs
// paid from outside the drawer.
@Composable
internal fun BalanceCard(f: ReportFigures) {
    Card(stringResource(R.string.report_balance)) {
        Line(
            label = stringResource(R.string.report_cash_balance),
            value = formatRupiah(f.cashBalance),
            bold = true,
            valueColor = if (f.cashBalance < 0) MaterialTheme.colorScheme.error else null
        )
        Hint(stringResource(R.string.report_cash_balance_hint))
        Line(
            label = stringResource(R.string.report_after_operational),
            value = formatRupiah(f.afterOperational),
            bold = true,
            valueColor = if (f.afterOperational < 0) MaterialTheme.colorScheme.error else null
        )
        Hint(stringResource(R.string.report_after_operational_hint))
    }
}

@Composable
internal fun ProductsCard(f: ReportFigures, before: ReportFigures, showChange: Boolean) {
    val changes = if (showChange) quantityChanges(f.products, before) else emptyMap()
    Card(stringResource(R.string.report_top_products)) {
        if (f.products.isEmpty()) {
            Text(
                text = stringResource(R.string.report_products_empty),
                color = MaterialTheme.colorScheme.onSurfaceVariant
            )
        } else {
            f.products.take(TOP_PRODUCTS).forEachIndexed { i, p ->
                val delta = changes[p.productId]
                val suffix = if (delta == null || delta == 0) "" else " (" + (if (delta > 0) "+" else "") + delta + ")"
                Line(
                    label = "${i + 1}. ${p.name}  ×${p.quantity}$suffix",
                    value = formatRupiah(p.revenue)
                )
            }
            if (changes.isNotEmpty()) Hint(stringResource(R.string.report_products_change_hint))
            if (f.products.size > TOP_PRODUCTS) Hint(stringResource(R.string.report_products_more_in_csv))
        }
    }
}

@Composable
internal fun HoursCard(f: ReportFigures) {
    val hours = busyHours(f.byHour)
    if (hours.isEmpty()) return
    val title = stringResource(R.string.report_hours_title)
    Card(title) {
        BarChart(
            values = hours.map { it.netSales },
            description = title,
            startLabel = "%02d:00".format(hours.first().hour),
            endLabel = "%02d:00".format(hours.last().hour)
        )
        Hint(stringResource(R.string.report_chart_highest, formatRupiah(hours.maxOf { it.netSales })))
    }
}

@Composable
internal fun WeekdaysCard(f: ReportFigures) {
    val week = fullWeek(f.byWeekday)
    val title = stringResource(R.string.report_weekdays_title)
    Card(title) {
        BarChart(
            values = week.map { it.netSales },
            description = title,
            barLabels = week.map { DayOfWeek.of(it.weekday + 1).getDisplayName(TextStyle.SHORT, Locale.getDefault()) }
        )
        Hint(stringResource(R.string.report_chart_highest, formatRupiah(week.maxOf { it.netSales })))
    }
}

@Composable
internal fun CategoriesCard(f: ReportFigures) {
    Card(stringResource(R.string.report_categories_title)) {
        f.categories.forEach {
            Line(
                label = it.name.ifBlank { stringResource(R.string.report_no_category) } + "  ×${it.quantity}",
                value = formatRupiah(it.revenue)
            )
        }
    }
}

// Add-on revenue on its own (#13): the price of each add-on times the units sold, before any order discount or
// tax split, the same basis as the products. It is not part of the product figures above.
@Composable
internal fun AddOnsCard(f: ReportFigures) {
    Card(stringResource(R.string.report_add_ons_title)) {
        Line(label = stringResource(R.string.report_add_ons_total), value = formatRupiah(f.addOnRevenue))
        f.addOns.take(TOP_PRODUCTS).forEach {
            Line(label = "${it.name}  ×${it.quantity}", value = formatRupiah(it.revenue))
        }
        if (f.addOns.size > TOP_PRODUCTS) Hint(stringResource(R.string.report_add_ons_more))
    }
}

@Composable
internal fun OrderTypesCard(f: ReportFigures) {
    Card(stringResource(R.string.report_order_types_title)) {
        f.orderTypes.forEach {
            val name = when (it.type) {
                "TAKEAWAY" -> stringResource(R.string.order_type_takeaway)
                else -> stringResource(R.string.order_type_dine_in)
            }
            Line(
                label = name + " · " + pluralStringResource(R.plurals.sales_count, it.count, it.count),
                value = formatRupiah(it.netSales)
            )
        }
    }
}

@Composable
internal fun CashiersCard(f: ReportFigures) {
    Card(stringResource(R.string.report_cashiers_title)) {
        f.cashiers.forEach {
            Line(
                label = (it.name ?: stringResource(R.string.report_not_recorded)) + " · " +
                    pluralStringResource(R.plurals.sales_count, it.count, it.count),
                value = formatRupiah(it.netSales)
            )
        }
    }
}

@Composable
internal fun DiscountsCard(f: ReportFigures) {
    Card(stringResource(R.string.report_discounts_title)) {
        f.discounts.forEach {
            Line(
                label = stringResource(
                    R.string.report_discount_line,
                    it.name ?: stringResource(R.string.report_discount_unnamed),
                    it.count
                ),
                value = "-" + formatRupiah(it.amount)
            )
        }
    }
}

@Composable
internal fun ReviewCard(f: ReportFigures) {
    Card(stringResource(R.string.report_review_title)) {
        Line(stringResource(R.string.report_books_touched), f.booksTouched.toString())
        Line(stringResource(R.string.report_review_pending), f.review.pending.toString())
        Line(stringResource(R.string.report_review_rejected), f.review.rejected.toString())
        Hint(stringResource(R.string.report_review_hint))
    }
}
