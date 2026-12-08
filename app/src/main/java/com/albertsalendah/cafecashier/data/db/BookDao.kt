package com.albertsalendah.cafecashier.data.db

import androidx.room.Dao
import androidx.room.Insert
import androidx.room.Query
import androidx.room.Transaction
import androidx.room.Update
import com.albertsalendah.cafecashier.domain.AuditWho
import com.albertsalendah.cafecashier.domain.BillDecision
import com.albertsalendah.cafecashier.domain.ClosingReport
import com.albertsalendah.cafecashier.domain.ReportAggregates
import com.albertsalendah.cafecashier.domain.ReportCashierLine
import com.albertsalendah.cafecashier.domain.ReportDateLine
import com.albertsalendah.cafecashier.domain.ReportDiscountLine
import com.albertsalendah.cafecashier.domain.ReportSales
import com.albertsalendah.cafecashier.domain.ReportVoided
import com.albertsalendah.cafecashier.domain.UserRole
import com.albertsalendah.cafecashier.domain.billCancelledEntry
import com.albertsalendah.cafecashier.domain.bookClosedEntry
import com.albertsalendah.cafecashier.domain.bookLabelYear
import com.albertsalendah.cafecashier.domain.bookOpenedEntry
import com.albertsalendah.cafecashier.domain.buildClosingReport
import com.albertsalendah.cafecashier.domain.decisionsComplete
import com.albertsalendah.cafecashier.domain.nextBookNumber
import com.albertsalendah.cafecashier.domain.splitBills
import com.albertsalendah.cafecashier.domain.toJson
import kotlinx.coroutines.flow.Flow

/** What the "Today's book" card shows: paid sales so far (voided ones left out) and their net sales. */
data class BookSalesSummary(val paidCount: Int, val netSales: Long)

/** A book's id and label parts, for marking carried-over bills ("from book 2027-001"). */
data class BookLabelRef(val id: Long, val labelYear: Int, val labelNumber: Int)

/** Everything the close transaction needs to know. [decisions] has one entry per open bill. */
data class ClosePlan(
    val bookId: Long,
    val closedAt: Long,
    val closedBusinessDate: Long,
    val who: AuditWho?,
    val decisions: List<BillDecision>
)

sealed interface CloseResult {
    data class Closed(val report: ClosingReport) : CloseResult
    data object NotOpen : CloseResult
    /** An Admin close needs every change of the book reviewed first (findings §3). */
    data class ReviewPending(val count: Int) : CloseResult
    /** A bill was saved or paid while the person was deciding: look at the list again. */
    data object BillsChanged : CloseResult
}

// The aggregate queries use the same WHERE: PAID sales of one book (a voided sale is CANCELLED).
private const val PAID_IN_BOOK = "FROM sale WHERE bookId = :bookId AND status = 'PAID'"

/** Thrown inside a transaction that must not run without an open book (a payment). Rolls it back. */
class NoOpenBookException : Exception("No book is open")

// Books (Phase 4a, N2). At most one book is OPEN at a time; the opening and its audit row are saved in one
// transaction (same pattern as AuditedWriteDao).
@Dao
abstract class BookDao {

    @Query("SELECT * FROM book WHERE status = 'OPEN' LIMIT 1")
    abstract fun observeOpenBook(): Flow<Book?>

    @Query("SELECT * FROM book WHERE status = 'OPEN' LIMIT 1")
    abstract suspend fun getOpenBook(): Book?

    @Query(
        "SELECT COUNT(*) AS paidCount, COALESCE(SUM(netAmount), 0) AS netSales " +
            "FROM sale WHERE bookId = :bookId AND status = 'PAID'"
    )
    abstract fun observeSalesSummary(bookId: Long): Flow<BookSalesSummary>

    // What the last closed book left in the drawer: pre-fills the next opening (null until a close records it).
    @Query("SELECT leftInDrawer FROM book WHERE status = 'CLOSED' ORDER BY id DESC LIMIT 1")
    abstract suspend fun lastLeftInDrawer(): Long?

    @Query("SELECT MAX(labelNumber) FROM book WHERE labelYear = :year")
    abstract suspend fun maxLabelNumber(year: Int): Int?

    // H3: the order discount this person has given in [bookId]: their PAID sales with a staff discount.
    // A voided sale is CANCELLED so it drops out; a refund (Phase 4c) never gives room back.
    @Query(
        "SELECT COALESCE(SUM(orderDiscountAmount), 0) FROM sale " +
            "WHERE bookId = :bookId AND status = 'PAID' AND orderDiscountByStaff = 1 AND paidById = :userId"
    )
    abstract suspend fun staffDiscountUsed(bookId: Long, userId: Long): Long

    @Insert
    abstract suspend fun insertBook(book: Book): Long

    @Insert
    abstract suspend fun insertAudit(entry: AuditEntry): Long

    // Opens a new book, unless one is already open (then returns null and changes nothing). The label
    // number is the next one of the opening date's year (never reused). Returns the new book's id.
    @Transaction
    open suspend fun openBook(
        openedAt: Long,
        businessDate: Long,
        who: AuditWho?,
        openingCash: Long,
        suggestedOpeningCash: Long?,
        openingCashNote: String?
    ): Long? {
        if (getOpenBook() != null) return null
        val year = bookLabelYear(businessDate)
        val book = Book(
            labelYear = year,
            labelNumber = nextBookNumber(maxLabelNumber(year)),
            openedAt = openedAt,
            openedBusinessDate = businessDate,
            openedById = who?.id,
            openedByName = who?.name,
            openingCash = openingCash,
            suggestedOpeningCash = suggestedOpeningCash,
            openingCashNote = openingCashNote
        )
        val id = insertBook(book)
        insertAudit(bookOpenedEntry(openedAt, who, book.copy(id = id)))
        return id
    }

    // ---- closing (Phase 4a-2) ----

    @Query("SELECT id, labelYear, labelNumber FROM book")
    abstract fun observeLabels(): Flow<List<BookLabelRef>>

    @Query("SELECT * FROM sale WHERE status = 'OPEN' ORDER BY createdAt")
    abstract suspend fun getOpenSales(): List<Sale>

    @Update
    abstract suspend fun updateBook(book: Book)

    @Update
    abstract suspend fun updateSale(sale: Sale)

    // A carried bill remembers the book it first came from, even if it is carried again later.
    @Query("UPDATE sale SET carriedFromBookId = COALESCE(carriedFromBookId, :bookId) WHERE id = :saleId AND status = 'OPEN'")
    abstract suspend fun carryOver(saleId: Long, bookId: Long)

    // Changes waiting for review since [since] (the opening of the book): an Admin close needs this to be 0.
    @Query("SELECT COUNT(*) FROM audit_entry WHERE status = 'PENDING' AND at >= :since")
    abstract suspend fun pendingSince(since: Long): Int

    @Query(
        "SELECT COUNT(*) AS paidCount, COALESCE(SUM(CASE WHEN total = 0 THEN 1 ELSE 0 END), 0) AS freeCount, " +
            "COALESCE(SUM(subtotal), 0) AS subtotal, COALESCE(SUM(productDiscountTotal), 0) AS productDiscounts, " +
            "COALESCE(SUM(orderDiscountAmount), 0) AS orderDiscounts, COALESCE(SUM(netAmount), 0) AS netSales, " +
            "COALESCE(SUM(taxAmount), 0) AS tax, COALESCE(SUM(serviceAmount), 0) AS service, " +
            "COALESCE(SUM(rounding), 0) AS rounding, COALESCE(SUM(total), 0) AS total " + PAID_IN_BOOK
    )
    abstract suspend fun salesTotals(bookId: Long): ReportSales

    // Sales that were paid in this book and voided later.
    @Query(
        "SELECT COUNT(*) AS count, COALESCE(SUM(total), 0) AS total FROM sale " +
            "WHERE bookId = :bookId AND status = 'CANCELLED' AND paidAt IS NOT NULL"
    )
    abstract suspend fun voidedTotals(bookId: Long): ReportVoided

    @Query(
        "SELECT orderDiscountName AS name, COUNT(*) AS count, COALESCE(SUM(orderDiscountAmount), 0) AS amount " +
            PAID_IN_BOOK + " AND orderDiscountPercent IS NOT NULL GROUP BY orderDiscountName ORDER BY amount DESC"
    )
    abstract suspend fun discountLines(bookId: Long): List<ReportDiscountLine>

    @Query(
        "SELECT paidByName AS name, COUNT(*) AS count, COALESCE(SUM(netAmount), 0) AS netSales " +
            PAID_IN_BOOK + " GROUP BY paidById, paidByName ORDER BY netSales DESC"
    )
    abstract suspend fun cashierLines(bookId: Long): List<ReportCashierLine>

    @Query(
        "SELECT paidBusinessDate AS date, COUNT(*) AS count, COALESCE(SUM(netAmount), 0) AS netSales " +
            PAID_IN_BOOK + " AND paidBusinessDate IS NOT NULL GROUP BY paidBusinessDate ORDER BY paidBusinessDate"
    )
    abstract suspend fun dateLines(bookId: Long): List<ReportDateLine>

    open suspend fun aggregates(bookId: Long) = ReportAggregates(
        sales = salesTotals(bookId),
        voided = voidedTotals(bookId),
        discounts = discountLines(bookId),
        cashiers = cashierLines(bookId),
        dates = dateLines(bookId)
    )

    // Closes the open book (findings §4): carries over or cancels every open bill, freezes the closing report
    // on the book, and logs the close, all in one transaction. A cancel is logged like any bill cancel.
    // Nothing changes when it returns anything but Closed. leftInDrawer stays empty until the count step
    // (Phase 4c).
    @Transaction
    open suspend fun closeBook(plan: ClosePlan): CloseResult {
        val book = getOpenBook()
        if (book == null || book.id != plan.bookId) return CloseResult.NotOpen
        val byStaff = plan.who?.role == UserRole.STAFF
        val unreviewed = pendingSince(book.openedAt)
        if (!byStaff && unreviewed > 0) return CloseResult.ReviewPending(unreviewed)

        val open = getOpenSales()
        if (!decisionsComplete(open.map { it.id }, plan.decisions)) return CloseResult.BillsChanged
        val byId = plan.decisions.associateBy { it.saleId }
        for (sale in open) {
            val reason = byId.getValue(sale.id).cancelReason
            if (reason == null) {
                carryOver(sale.id, book.id)
            } else {
                updateSale(
                    sale.copy(
                        status = SaleStatus.CANCELLED,
                        cancelledAt = plan.closedAt,
                        cancelledBusinessDate = plan.closedBusinessDate,
                        cancelReason = reason,
                        cancelledById = plan.who?.id,
                        cancelledByName = plan.who?.name
                    )
                )
                insertAudit(billCancelledEntry(plan.closedAt, plan.who, sale, reason))
            }
        }

        val (carried, cancelled) = splitBills(open, plan.decisions)
        val aggregates = aggregates(book.id)
        val report = buildClosingReport(
            book = book,
            aggregates = aggregates,
            closedAt = plan.closedAt,
            closedBusinessDate = plan.closedBusinessDate,
            closedBy = plan.who?.name,
            closedByStaff = byStaff,
            unreviewed = unreviewed,
            carried = carried,
            cancelled = cancelled
        )
        updateBook(
            book.copy(
                status = BookStatus.CLOSED,
                closedAt = plan.closedAt,
                closedById = plan.who?.id,
                closedByName = plan.who?.name,
                closedByStaff = byStaff,
                unreviewedAtClose = unreviewed,
                salesTotal = aggregates.sales.netSales,
                closingReport = report.toJson()
            )
        )
        insertAudit(bookClosedEntry(plan.closedAt, plan.who, book, aggregates.sales.netSales))
        return CloseResult.Closed(report)
    }
}
