package com.albertsalendah.cafecashier.domain

import com.albertsalendah.cafecashier.data.db.Book
import com.albertsalendah.cafecashier.data.db.CashDirection
import com.albertsalendah.cafecashier.data.db.CashMovement
import com.albertsalendah.cafecashier.data.db.CashMovementReason
import com.albertsalendah.cafecashier.data.db.CorrectionEntry
import com.albertsalendah.cafecashier.data.db.CorrectionKind
import com.albertsalendah.cafecashier.data.db.Expense
import com.albertsalendah.cafecashier.data.db.ExpensePool
import com.albertsalendah.cafecashier.data.db.Refund
import com.albertsalendah.cafecashier.data.db.Sale
import kotlinx.serialization.Serializable
import kotlinx.serialization.json.Json

// The closing report of a book (Phase 4a-2, findings §4). Built once at close and stored as JSON on the book,
// then shown as it was and never recalculated (Q35). Pure, so it is unit-tested on the JVM. The small
// line classes double as the results of the aggregate queries in BookDao (the property names are the
// column names there), so none of them has default values (Room picks the one constructor).
//
// Added in Phase 6b: the opening-cash difference and the pricing changes made while the book was open (older
// reports have neither).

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

/** One expense category of the drawer: how many expenses and how much. */
@Serializable
data class ReportExpenseLine(val name: String, val count: Int, val amount: Long)

/**
 * A correction entered in this book (Phase 4c-3a). [forBook] is the label of the earlier book it points at.
 * [amount] is signed; when [movedToday] is false it is a record fix only and left out of the cash math.
 */
@Serializable
data class ReportCorrection(
    val kind: CorrectionKind,
    val forBook: String? = null,
    val amount: Long,
    val movedToday: Boolean? = null,
    val note: String
) {
    val movesCash: Boolean get() = movedToday != false
}

fun reportCorrection(entry: CorrectionEntry, forBookLabel: String?) = ReportCorrection(
    kind = entry.kind, forBook = forBookLabel, amount = entry.amount,
    movedToday = entry.moneyMovedToday, note = entry.note
)

@Serializable
data class ReportCashLine(
    val direction: CashDirection,
    val reason: CashMovementReason,
    val note: String,
    val amount: Long
)

/**
 * The drawer side of the report (Phase 4b-2). Cancelled expenses are not counted. Operational expenses are
 * one information line: they don't touch the drawer. [lowestExpected] is the lowest expected cash that an
 * expense, a cash out or a refund left behind, null when it never went below zero (Q19).
 */
@Serializable
data class ReportCash(
    val drawerExpenses: List<ReportExpenseLine> = emptyList(),
    val operationalTotal: Long = 0,
    val movements: List<ReportCashLine> = emptyList(),
    val lowestExpected: Long? = null,
    // Added in Phase 4c-3a; a report frozen before it has none.
    val corrections: List<ReportCorrection> = emptyList()
) {
    val drawerTotal: Long get() = drawerExpenses.sumOf { it.amount }
}

/**
 * A pricing setting (tax, service charge, rounding...) that was changed while the book was open (Q47):
 * [field] is the audit field code, [oldValue] and [newValue] the stored texts. Also a query result.
 */
@Serializable
data class ReportPricingChange(val at: Long, val field: String, val oldValue: String?, val newValue: String?)

/** A change of this book that an Admin rejected before the close. Also a query result (no defaults). */
@Serializable
data class ReportRejected(val action: String, val amount: Long?, val note: String?)

fun buildReportCash(
    expenses: List<Expense>,
    movements: List<CashMovement>,
    corrections: List<ReportCorrection> = emptyList(),
    refunds: List<Refund> = emptyList()
): ReportCash {
    val live = expenses.filter { !it.cancelled }
    val drawer = live.filter { it.pool == ExpensePool.DAILY_CASH }
        .groupBy { it.categoryName }
        .map { (name, rows) -> ReportExpenseLine(name, rows.size, rows.sumOf { it.total }) }
        .sortedWith(compareByDescending<ReportExpenseLine> { it.amount }.thenBy { it.name.lowercase() })
    return ReportCash(
        drawerExpenses = drawer,
        operationalTotal = live.filter { it.pool == ExpensePool.OPERATIONAL }.sumOf { it.total },
        movements = movements.map { ReportCashLine(it.direction, it.reason, it.note, it.amount) },
        lowestExpected = (
            live.mapNotNull { it.expectedCashAfter } + movements.mapNotNull { it.expectedCashAfter } +
                refunds.mapNotNull { it.expectedCashAfter }
            ).minOrNull(),
        corrections = corrections
    )
}

/**
 * The blind count of the close (Phase 4c-1). [expected] is what the app expected at that moment, [counted]
 * what was typed, [note] the counter's reason when the difference was above the [tolerance]. [takenOut] is
 * the cash an Admin took out at closing; [leftInDrawer] = counted - takenOut is the next opening cash.
 */
@Serializable
data class ReportCount(
    val expected: Long,
    val counted: Long,
    val note: String? = null,
    val tolerance: Long = 0,
    val takenOut: Long = 0,
    val leftInDrawer: Long,
    // True when [expected] starts from an earlier count of the same book (Q12); a report frozen before has false.
    val sinceLastCount: Boolean = false
) {
    val difference: Long get() = counted - expected
}

/** What the database says about one book, at one moment. */
data class ReportAggregates(
    val sales: ReportSales,
    val voided: ReportVoided,
    val discounts: List<ReportDiscountLine>,
    val cashiers: List<ReportCashierLine>,
    val dates: List<ReportDateLine>,
    val cash: ReportCash = ReportCash(),
    val rejected: List<ReportRejected> = emptyList(),
    val handover: ReportHandover? = null,
    val refunds: ReportRefunds = ReportRefunds(),
    val pricingChanges: List<ReportPricingChange> = emptyList()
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
    val spansDays: Int,         // calendar (business) days from the opening to the close, 1 = same day
    // Added in Phase 4b-2; a report frozen before it has none.
    val cash: ReportCash = ReportCash(),
    val rejected: List<ReportRejected> = emptyList(),
    // Added in Phase 4c-1; a report frozen before it has no count.
    val count: ReportCount? = null,
    // Added in Phase 4c-2; a report frozen before it has no handover part.
    val handover: ReportHandover? = null,
    // Added in Phase 4c-3b; a report frozen before it has no refunds.
    val refunds: ReportRefunds = ReportRefunds(),
    // Added in Phase 6b; a report frozen before it has none.
    val openingSuggested: Long? = null,         // what the opening was pre-filled with (null for the first book)
    val openingNote: String? = null,            // the opener's reason when the opening differs
    val pricingChanges: List<ReportPricingChange> = emptyList()
) {
    /** The opening cash was set to something other than the pre-filled amount. */
    val openingChanged: Boolean get() = openingSuggested != null && openingSuggested != openingCash

    /** Net sales minus the net part of the refunds issued in this book (Q43): the book's headline. */
    val netAfterRefunds: Long get() = sales.netSales - refunds.net

    /** What the sales took in, minus the cash handed back for refunds. */
    val totalAfterRefunds: Long get() = sales.total - refunds.amount
}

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
    cancelled: ReportBills,
    count: ReportCount? = null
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
    spansDays = (closedBusinessDate - book.openedBusinessDate + 1).coerceAtLeast(1).toInt(),
    cash = aggregates.cash,
    rejected = aggregates.rejected,
    count = count,
    handover = aggregates.handover,
    refunds = aggregates.refunds,
    openingSuggested = book.suggestedOpeningCash,
    openingNote = book.openingCashNote,
    pricingChanges = aggregates.pricingChanges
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
