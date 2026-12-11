package com.albertsalendah.cafecashier.domain

import com.albertsalendah.cafecashier.data.db.Expense
import com.albertsalendah.cafecashier.data.db.ExpensePool
import com.albertsalendah.cafecashier.data.db.OrderType
import com.albertsalendah.cafecashier.data.db.Sale
import com.albertsalendah.cafecashier.data.db.SaleStatus
import java.time.Instant
import java.time.LocalDate
import java.time.ZoneId
import java.time.format.DateTimeFormatter
import java.util.Locale

// CSV files for the report export. The column names and the status words come from [CsvLabels]: English
// by default, the app's language when the files are made from the app. Dates, times and amounts stay
// in a plain machine format (2026-11-21, whole numbers without separators) so spreadsheets can sort and
// add them, and every text goes through csvText.

// The words in a CSV file that are not data: column names and status words.
data class CsvLabels(
    val salesHeader: List<String>,
    val productsHeader: List<String>,
    val expensesHeader: List<String>,
    val paid: String,
    val voided: String,
    val active: String,
    val cancelled: String,
    val dineIn: String,
    val takeaway: String,
    val dailyCash: String,
    val operational: String
) {
    companion object {
        const val SALES_COLUMNS = 17
        const val PRODUCTS_COLUMNS = 3
        const val EXPENSES_COLUMNS = 8

        val ENGLISH = CsvLabels(
            salesHeader = listOf(
                "sale_id", "status", "paid_at", "order_type", "table", "customer", "subtotal", "product_discounts",
                "order_discount", "tax_percent", "tax", "rounding", "total", "cash_received", "change",
                "voided_at", "void_reason"
            ),
            productsHeader = listOf("product", "quantity_sold", "revenue"),
            expensesHeader = listOf("date", "category", "description", "unit_amount", "quantity", "total", "pool", "status"),
            paid = "PAID",
            voided = "VOIDED",
            active = "ACTIVE",
            cancelled = "CANCELLED",
            dineIn = "DINE_IN",
            takeaway = "TAKEAWAY",
            dailyCash = "DAILY_CASH",
            operational = "OPERATIONAL"
        )
    }

    /** True when the three header lists have the number of columns the files are written with. */
    val isComplete: Boolean
        get() = salesHeader.size == SALES_COLUMNS &&
            productsHeader.size == PRODUCTS_COLUMNS &&
            expensesHeader.size == EXPENSES_COLUMNS
}

// Excel only reads UTF-8 correctly (names with accents) when the file starts with this mark.
const val CSV_BOM = "﻿"

private val CSV_TIME = DateTimeFormatter.ofPattern("yyyy-MM-dd HH:mm", Locale.ROOT)
private val CSV_DATE = DateTimeFormatter.ofPattern("yyyy-MM-dd", Locale.ROOT)

// One text cell. Quoted when it holds a comma, a quote or a line break (quotes doubled). A text that
// starts with = + - @ or a tab/return would be run as a formula by spreadsheets, so it gets a leading '.
fun csvText(value: String): String {
    val guarded = if (value.isNotEmpty() && value[0] in "=+-@\t\r") "'$value" else value
    val needsQuotes = guarded.any { it == ',' || it == '"' || it == '\n' || it == '\r' }
    return if (needsQuotes) "\"" + guarded.replace("\"", "\"\"") + "\"" else guarded
}

private fun csvRow(vararg cells: String): String = cells.joinToString(",") + "\r\n"

private fun time(millis: Long?, zone: ZoneId): String =
    if (millis == null) "" else CSV_TIME.format(Instant.ofEpochMilli(millis).atZone(zone))

// One row per sale: the paid ones and the voided ones (status VOIDED, with the void time and reason),
// oldest first. [sales] may mix both.
fun salesCsv(sales: List<Sale>, zone: ZoneId, labels: CsvLabels = CsvLabels.ENGLISH): String = buildString {
    append(CSV_BOM)
    append(csvRow(*labels.salesHeader.map(::csvText).toTypedArray()))
    sales.filter { it.paidAt != null }.sortedWith(compareBy<Sale> { it.paidAt }.thenBy { it.id }).forEach { s ->
        val voided = s.status == SaleStatus.CANCELLED
        append(
            csvRow(
                s.id.toString(),
                if (voided) labels.voided else labels.paid,
                time(s.paidAt, zone),
                when (s.orderType) {
                    OrderType.DINE_IN -> labels.dineIn
                    OrderType.TAKEAWAY -> labels.takeaway
                },
                csvText(s.tableNumber.orEmpty()),
                csvText(s.customerName.orEmpty()),
                s.subtotal.toString(),
                s.productDiscountTotal.toString(),
                s.orderDiscountAmount.toString(),
                s.taxPercent.toString(),
                s.taxAmount.toString(),
                s.rounding.toString(),
                s.total.toString(),
                s.cashReceived?.toString().orEmpty(),
                s.changeAmount?.toString().orEmpty(),
                if (voided) time(s.cancelledAt, zone) else "",
                if (voided) csvText(s.cancelReason.orEmpty()) else ""
            )
        )
    }
}

// One row per product sold (all of them, not only the top 10).
fun productsCsv(products: List<ProductSales>, labels: CsvLabels = CsvLabels.ENGLISH): String = buildString {
    append(CSV_BOM)
    append(csvRow(*labels.productsHeader.map(::csvText).toTypedArray()))
    products.forEach { append(csvRow(csvText(it.name), it.quantity.toString(), it.revenue.toString())) }
}

// One row per expense, cancelled ones included (status CANCELLED) so the file matches the screen.
fun expensesCsv(
    expenses: List<Expense>,
    categoryNames: Map<Long, String>,
    labels: CsvLabels = CsvLabels.ENGLISH
): String = buildString {
    append(CSV_BOM)
    append(csvRow(*labels.expensesHeader.map(::csvText).toTypedArray()))
    expenses.forEach { e ->
        append(
            csvRow(
                CSV_DATE.format(LocalDate.ofEpochDay(e.day)),
                csvText(e.categoryName.ifEmpty { categoryNames[e.categoryId].orEmpty() }),
                csvText(e.name),
                e.unitAmount.toString(),
                e.quantity.toString(),
                e.total.toString(),
                when (e.pool) {
                    ExpensePool.DAILY_CASH -> labels.dailyCash
                    ExpensePool.OPERATIONAL -> labels.operational
                },
                if (e.cancelled) labels.cancelled else labels.active
            )
        )
    }
}
