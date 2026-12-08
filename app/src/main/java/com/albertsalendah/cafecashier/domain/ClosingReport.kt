package com.albertsalendah.cafecashier.domain

import com.albertsalendah.cafecashier.data.db.Book
import com.albertsalendah.cafecashier.data.db.Sale
import kotlinx.serialization.Serializable
import kotlinx.serialization.json.Json

// The closing report of a book (Phase 4a-2, findings §4). Built once at close and stored as JSON on the book,
// then shown as it was and never recalculated (Q35). Pure, so it is unit-tested on the JVM. The small
// line classes double as the results of the aggregate queries in BookDao (the property names are the
// column names there), so none of them has default values (Room picks the one constructor).
//
// Not in the report yet (later phases): expected/counted cash and the difference, cash in/out, expenses,
// corrections, refunds, handover checkpoints, pricing-change notes.

@Serializable
data class ReportSales(
    val paidCount: Int,
    val freeCount: Int,         // paid sales with a total of Rp 0 (shown apart, left out of averages)
    val subtotal: Long,
    val productDiscounts: Long,
    val orderDiscounts: Long,
    val netSales: Long,
    val tax: Long,
    val service: Long,
    val rounding: Long,
    val total: Long
)

@Serializable
data class ReportVoided(val count: Int, val total: Long)

@Serializable
data class ReportDiscountLine(val name: String?, val count: Int, val amount: Long)

@Serializable
data class ReportCashierLine(val name: String?, val count: Int, val netSales: Long)

@Serializable
data class ReportDateLine(val date: Long, val count: Int, val netSales: Long)

/** A count and the total of some bills (carried over, or cancelled at close). */
@Serializable
data class ReportBills(val count: Int, val total: Long)

/** What the database says about the sales of one book, at one moment. */
data class ReportAggregates(
    val sales: ReportSales,
    val voided: ReportVoided,
    val discounts: List<ReportDiscountLine>,
    val cashiers: List<ReportCashierLine>,
    val dates: List<ReportDateLine>
)

@Serializable
data class ClosingReport(
    val version: Int = 1,
    val bookLabel: String,
    val openedAt: Long,
    val openedBusinessDate: Long,
    val openedBy: String?,
    val openingCash: Long,
    val closedAt: Long,
    val closedBy: String?,
    val closedByStaff: Boolean,
    val unreviewedAtClose: Int,
    val sales: ReportSales,
    val voided: ReportVoided,
    val discounts: List<ReportDiscountLine>,
    val cashiers: List<ReportCashierLine>,
    val dates: List<ReportDateLine>,
    val carried: ReportBills,
    val cancelled: ReportBills,
    val spansDays: Int          // calendar (business) days from the opening to the close, 1 = same day
)

/** What to do with one open bill at close: carry it over (null reason) or cancel it with a reason. */
data class BillDecision(val saleId: Long, val cancelReason: String?)

/** Every open bill has a decision, and every cancel has a reason (findings §4, Q16). */
fun decisionsComplete(openIds: List<Long>, decisions: List<BillDecision>): Boolean {
    val byId = decisions.associateBy { it.saleId }
    return openIds.all { id ->
        val d = byId[id] ?: return@all false
        d.cancelReason == null || cleanAuditNote(d.cancelReason) != null
    }
}

/** The bills carried over and the bills cancelled, with their totals, for the report. */
fun splitBills(open: List<Sale>, decisions: List<BillDecision>): Pair<ReportBills, ReportBills> {
    val cancelIds = decisions.filter { it.cancelReason != null }.map { it.saleId }.toSet()
    val cancelled = open.filter { it.id in cancelIds }
    val carried = open.filter { it.id !in cancelIds }
    return ReportBills(carried.size, carried.sumOf { it.total }) to
        ReportBills(cancelled.size, cancelled.sumOf { it.total })
}

fun buildClosingReport(
    book: Book,
    aggregates: ReportAggregates,
    closedAt: Long,
    closedBusinessDate: Long,
    closedBy: String?,
    closedByStaff: Boolean,
    unreviewed: Int,
    carried: ReportBills,
    cancelled: ReportBills
) = ClosingReport(
    bookLabel = bookLabel(book),
    openedAt = book.openedAt,
    openedBusinessDate = book.openedBusinessDate,
    openedBy = book.openedByName,
    openingCash = book.openingCash,
    closedAt = closedAt,
    closedBy = closedBy,
    closedByStaff = closedByStaff,
    unreviewedAtClose = unreviewed,
    sales = aggregates.sales,
    voided = aggregates.voided,
    discounts = aggregates.discounts,
    cashiers = aggregates.cashiers,
    dates = aggregates.dates,
    carried = carried,
    cancelled = cancelled,
    spansDays = (closedBusinessDate - book.openedBusinessDate + 1).coerceAtLeast(1).toInt()
)

private val reportJson = Json { ignoreUnknownKeys = true; encodeDefaults = true }

fun ClosingReport.toJson(): String = reportJson.encodeToString(ClosingReport.serializer(), this)

/** The stored report, or null when it is missing or unreadable. */
fun closingReportFromJson(text: String?): ClosingReport? =
    if (text.isNullOrBlank()) null
    else try {
        reportJson.decodeFromString(ClosingReport.serializer(), text)
    } catch (e: Exception) {
        null
    }
