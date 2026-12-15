package com.albertsalendah.cafecashier.domain

import com.albertsalendah.cafecashier.data.db.AuditEntry
import com.albertsalendah.cafecashier.data.db.CashDirection
import com.albertsalendah.cafecashier.data.db.CashMovement
import com.albertsalendah.cafecashier.data.db.CorrectionEntry
import com.albertsalendah.cafecashier.data.db.CountKind
import com.albertsalendah.cafecashier.data.db.CountRecord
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

// CSV files for the report export (Phase 6c fills out the files of Phase 6a). The column names and the
// status words come from [CsvLabels]: English by default, the app's language when the files are made from
// the app. Dates, times and amounts stay in a plain machine format (2026-11-21, whole numbers without
// separators) so spreadsheets can sort and add them, and every text goes through csvText. Codes such as an
// audit action or a cash reason are written as the stable code, not translated.

// The words in a CSV file that are not data: column names and status words.
data class CsvLabels(
    val salesHeader: List<String>,
    val productsHeader: List<String>,
    val expensesHeader: List<String>,
    val cashHeader: List<String>,
    val countsHeader: List<String>,
    val auditHeader: List<String>,
    val paid: String,
    val voided: String,
    val refund: String,
    val active: String,
    val cancelled: String,
    val dineIn: String,
    val takeaway: String,
    val dailyCash: String,
    val operational: String,
    val yes: String,
    val no: String,
    val cashIn: String,
    val cashOut: String,
    val correction: String
) {
    companion object {
        const val SALES_COLUMNS = 30
        const val PRODUCTS_COLUMNS = 3
        const val EXPENSES_COLUMNS = 17
        const val CASH_COLUMNS = 10
        const val COUNTS_COLUMNS = 10
        const val AUDIT_COLUMNS = 16

        val ENGLISH = CsvLabels(
            salesHeader = listOf(
                "book", "business_date", "bill_number", "bill_date", "sale_id", "kind", "time", "order_type", "table",
                "customer", "created_by", "cashier", "discount_name", "discount_percent", "discount_by_staff",
                "subtotal", "product_discounts", "order_discount", "net_sales", "tax_percent", "tax", "service",
                "rounding", "total", "cash_received", "change", "original_sale_id", "voided_at", "voided_by", "reason"
            ),
            productsHeader = listOf("product", "quantity_sold", "revenue"),
            expensesHeader = listOf(
                "date", "time", "book", "category", "description", "unit_amount", "quantity", "total", "kind",
                "entered_by", "receipt_photo", "status", "cancelled_at", "cancelled_by", "cancel_reason",
                "cash_went_negative", "negative_reason"
            ),
            cashHeader = listOf(
                "book", "time", "type", "reason", "amount", "for_book", "money_moved_today", "note", "by",
                "expected_cash_after"
            ),
            countsHeader = listOf(
                "book", "time", "kind", "counted_by", "expected", "counted", "difference", "note",
                "handover_result", "no_outgoing_count"
            ),
            auditHeader = listOf(
                "time", "who", "action", "target_type", "target_id", "book", "field", "old_value", "new_value",
                "note", "amount", "review_status", "reviewed_at", "reviewed_by", "review_note", "reverses_entry_id"
            ),
            paid = "PAID",
            voided = "VOIDED",
            refund = "REFUND",
            active = "ACTIVE",
            cancelled = "CANCELLED",
            dineIn = "DINE_IN",
            takeaway = "TAKEAWAY",
            dailyCash = "DAILY_CASH",
            operational = "OPERATIONAL",
            yes = "yes",
            no = "no",
            cashIn = "CASH_IN",
            cashOut = "CASH_OUT",
            correction = "CORRECTION"
        )
    }

    /** True when every header list has the number of columns the files are written with. */
    val isComplete: Boolean
        get() = salesHeader.size == SALES_COLUMNS &&
            productsHeader.size == PRODUCTS_COLUMNS &&
            expensesHeader.size == EXPENSES_COLUMNS &&
            cashHeader.size == CASH_COLUMNS &&
            countsHeader.size == COUNTS_COLUMNS &&
            auditHeader.size == AUDIT_COLUMNS
}

// A refund with the bill it belongs to (query result: property names are the column names).
data class RefundExportRow(
    val saleId: Long,
    val bookId: Long,
    val amount: Long,
    val netAmount: Long,
    val taxAmount: Long,
    val serviceAmount: Long,
    val rounding: Long,
    val reason: String,
    val at: Long,
    val businessDate: Long,
    val byName: String?,
    val billNumber: Int,
    val billDate: Long
)

// A book's label parts (query result).
data class BookLabelRow(val id: Long, val labelYear: Int, val labelNumber: Int)

fun bookLabelMap(rows: List<BookLabelRow>): Map<Long, String> =
    rows.associate { it.id to bookLabel(it.labelYear, it.labelNumber) }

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

private fun header(cells: List<String>): String = csvRow(*cells.map(::csvText).toTypedArray())

private fun time(millis: Long?, zone: ZoneId): String =
    if (millis == null || millis <= 0) "" else CSV_TIME.format(Instant.ofEpochMilli(millis).atZone(zone))

private fun date(epochDay: Long?): String = if (epochDay == null) "" else CSV_DATE.format(LocalDate.ofEpochDay(epochDay))

private fun text(value: String?): String = csvText(value.orEmpty())

private fun number(value: Long?): String = value?.toString().orEmpty()

private fun book(id: Long?, books: Map<Long, String>): String = if (id == null) "" else csvText(books[id].orEmpty())

private fun yesNo(value: Boolean?, labels: CsvLabels): String =
    when (value) { true -> labels.yes; false -> labels.no; null -> "" }

// One row per sale (paid, status PAID, or voided, status VOIDED, with the void time, person and reason) and
// one row per refund (kind REFUND; its amounts are negative so a column adds up to the real figure; the bill
// number, bill date and original_sale_id name the sale it belongs to). Oldest first. "business_date" is the day
// the row counts on in the reports; "bill_date" is the date inside the bill number (#17 · 1 Dec).
fun salesCsv(
    sales: List<Sale>,
    refunds: List<RefundExportRow>,
    books: Map<Long, String>,
    zone: ZoneId,
    labels: CsvLabels = CsvLabels.ENGLISH
): String = buildString {
    append(CSV_BOM)
    append(header(labels.salesHeader))
    class Row(val at: Long, val id: Long, val cells: String)
    val rows = mutableListOf<Row>()
    sales.filter { it.paidAt != null }.forEach { s ->
        val voided = s.status == SaleStatus.CANCELLED
        rows += Row(
            s.paidAt ?: 0, s.id,
            csvRow(
                book(s.bookId, books),
                date(s.paidBusinessDate),
                s.billNumber.toString(),
                date(s.businessDate),
                s.id.toString(),
                if (voided) labels.voided else labels.paid,
                time(s.paidAt, zone),
                when (s.orderType) {
                    OrderType.DINE_IN -> labels.dineIn
                    OrderType.TAKEAWAY -> labels.takeaway
                },
                text(s.tableNumber),
                text(s.customerName),
                text(s.createdByName),
                text(s.paidByName),
                text(s.orderDiscountName),
                number(s.orderDiscountPercent?.toLong()),
                if (s.orderDiscountAmount > 0 || s.orderDiscountPercent != null) yesNo(s.orderDiscountByStaff, labels) else "",
                s.subtotal.toString(),
                s.productDiscountTotal.toString(),
                s.orderDiscountAmount.toString(),
                s.netAmount.toString(),
                s.taxPercent.toString(),
                s.taxAmount.toString(),
                s.serviceAmount.toString(),
                s.rounding.toString(),
                s.total.toString(),
                number(s.cashReceived),
                number(s.changeAmount),
                "",
                if (voided) time(s.cancelledAt, zone) else "",
                if (voided) text(s.cancelledByName) else "",
                if (voided) text(s.cancelReason) else ""
            )
        )
    }
    refunds.forEach { r ->
        rows += Row(
            r.at, r.saleId,
            csvRow(
                book(r.bookId, books),
                date(r.businessDate),
                r.billNumber.toString(),
                date(r.billDate),
                "",
                labels.refund,
                time(r.at, zone),
                "", "", "", "",
                text(r.byName),
                "", "", "", "", "", "",
                (-r.netAmount).toString(),
                "",
                (-r.taxAmount).toString(),
                (-r.serviceAmount).toString(),
                (-r.rounding).toString(),
                (-r.amount).toString(),
                "", "",
                r.saleId.toString(),
                "", "",
                text(r.reason)
            )
        )
    }
    rows.sortedWith(compareBy<Row> { it.at }.thenBy { it.id }).forEach { append(it.cells) }
}

// One row per product sold (all of them, not only the top 10).
fun productsCsv(products: List<ProductSales>, labels: CsvLabels = CsvLabels.ENGLISH): String = buildString {
    append(CSV_BOM)
    append(header(labels.productsHeader))
    products.forEach { append(csvRow(csvText(it.name), it.quantity.toString(), it.revenue.toString())) }
}

// One row per expense, cancelled ones included (status CANCELLED, with who, when and why) so the file matches
// the screen. "kind" is Drawer or Operational. Receipt photos are not exported, only whether there is one.
fun expensesCsv(
    expenses: List<Expense>,
    categoryNames: Map<Long, String>,
    books: Map<Long, String>,
    zone: ZoneId,
    labels: CsvLabels = CsvLabels.ENGLISH
): String = buildString {
    append(CSV_BOM)
    append(header(labels.expensesHeader))
    expenses.forEach { e ->
        append(
            csvRow(
                date(e.day),
                time(e.createdAt, zone).substringAfter(' ', ""),
                book(e.bookId, books),
                csvText(e.categoryName.ifEmpty { categoryNames[e.categoryId].orEmpty() }),
                csvText(e.name),
                e.unitAmount.toString(),
                e.quantity.toString(),
                e.total.toString(),
                when (e.pool) {
                    ExpensePool.DAILY_CASH -> labels.dailyCash
                    ExpensePool.OPERATIONAL -> labels.operational
                },
                text(e.createdByName),
                yesNo(e.photoPath != null, labels),
                if (e.cancelled) labels.cancelled else labels.active,
                if (e.cancelled) time(e.cancelledAt, zone) else "",
                if (e.cancelled) text(e.cancelledByName) else "",
                if (e.cancelled) text(e.cancelReason) else "",
                yesNo(e.negativeCash, labels),
                text(e.negativeCashReason)
            )
        )
    }
}

// Cash put in or taken out (amount negative for cash out) and correction entries (signed), oldest first.
// "for_book" is the old book a correction points back to; "money_moved_today" is the yes/no choice of a
// correction. "expected_cash_after" is filled only when the drawer was taken below zero.
fun cashCsv(
    movements: List<CashMovement>,
    corrections: List<CorrectionEntry>,
    books: Map<Long, String>,
    zone: ZoneId,
    labels: CsvLabels = CsvLabels.ENGLISH
): String = buildString {
    append(CSV_BOM)
    append(header(labels.cashHeader))
    class Row(val at: Long, val order: Int, val id: Long, val cells: String)
    val rows = mutableListOf<Row>()
    movements.forEach { m ->
        val out = m.direction == CashDirection.OUT
        rows += Row(
            m.at, 0, m.id,
            csvRow(
                book(m.bookId, books), time(m.at, zone),
                if (out) labels.cashOut else labels.cashIn,
                m.reason.name,
                (if (out) -m.amount else m.amount).toString(),
                "", "",
                text(m.note), text(m.byName), number(m.expectedCashAfter)
            )
        )
    }
    corrections.forEach { c ->
        rows += Row(
            c.at, 1, c.id,
            csvRow(
                book(c.bookId, books), time(c.at, zone), labels.correction, c.kind.name,
                c.amount.toString(),
                book(c.forBookId, books),
                yesNo(c.moneyMovedToday, labels),
                text(c.note), text(c.byName), ""
            )
        )
    }
    rows.sortedWith(compareBy<Row> { it.at }.thenBy { it.order }.thenBy { it.id }).forEach { append(it.cells) }
}

// The blind counts: handover counts and the count at closing. difference = counted - expected.
fun countsCsv(
    counts: List<CountRecord>,
    books: Map<Long, String>,
    zone: ZoneId,
    labels: CsvLabels = CsvLabels.ENGLISH
): String = buildString {
    append(CSV_BOM)
    append(header(labels.countsHeader))
    counts.sortedWith(compareBy<CountRecord> { it.at }.thenBy { it.id }).forEach { c ->
        append(
            csvRow(
                book(c.bookId, books), time(c.at, zone), c.kind.name, text(c.byName),
                c.expected.toString(), c.counted.toString(), (c.counted - c.expected).toString(),
                text(c.note),
                c.handoverResult?.name.orEmpty(),
                if (c.kind == CountKind.HANDOVER_IN) yesNo(c.noOutgoingCount, labels) else ""
            )
        )
    }
}

// The audit log, oldest first: every recorded change with who, when, old and new value, note and review.
fun auditCsv(
    entries: List<AuditEntry>,
    books: Map<Long, String>,
    zone: ZoneId,
    labels: CsvLabels = CsvLabels.ENGLISH
): String = buildString {
    append(CSV_BOM)
    append(header(labels.auditHeader))
    entries.sortedWith(compareBy<AuditEntry> { it.at }.thenBy { it.id }).forEach { e ->
        append(
            csvRow(
                time(e.at, zone), text(e.actorName), csvText(e.action), text(e.targetType), number(e.targetId),
                book(e.bookId, books), text(e.field), text(e.oldValue), text(e.newValue), text(e.note),
                number(e.amount), e.status.name, time(e.reviewedAt, zone), text(e.reviewerName),
                text(e.reviewNote), number(e.reversesEntryId)
            )
        )
    }
}
