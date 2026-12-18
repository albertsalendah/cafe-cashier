package com.albertsalendah.cafecashier.data.db

import androidx.room.Dao
import androidx.room.Query
import androidx.room.Transaction
import com.albertsalendah.cafecashier.domain.AddOnTotal
import com.albertsalendah.cafecashier.domain.BookLabelRow
import com.albertsalendah.cafecashier.domain.BookMonthLine
import com.albertsalendah.cafecashier.domain.BookRow
import com.albertsalendah.cafecashier.domain.CategorySales
import com.albertsalendah.cafecashier.domain.HourLine
import com.albertsalendah.cafecashier.domain.OrderTypeLine
import com.albertsalendah.cafecashier.domain.ProductTotal
import com.albertsalendah.cafecashier.domain.RefundExportRow
import com.albertsalendah.cafecashier.domain.RefundTotals
import com.albertsalendah.cafecashier.domain.ReviewOutcomes
import com.albertsalendah.cafecashier.domain.ReportCashierLine
import com.albertsalendah.cafecashier.domain.ReportDateLine
import com.albertsalendah.cafecashier.domain.ReportDiscountLine
import com.albertsalendah.cafecashier.domain.ReportExpenseLine
import com.albertsalendah.cafecashier.domain.ReportRaw
import com.albertsalendah.cafecashier.domain.ReportRejected
import com.albertsalendah.cafecashier.domain.ReportSales
import com.albertsalendah.cafecashier.domain.ReportVoided
import com.albertsalendah.cafecashier.domain.ReviewCounts
import com.albertsalendah.cafecashier.domain.WeekdayLine
import kotlinx.coroutines.flow.Flow

// Sales that count in a range: PAID, on the business date stamped when they were paid (never worked out from
// the time again). A voided sale is CANCELLED with a paidAt and is not in these totals.
private const val PAID = "FROM sale WHERE status = 'PAID' AND paidBusinessDate BETWEEN :fromDay AND :toDay"

// How many sales to count: free ones (total 0) are counted apart and left out of counts and averages.
private const val COUNTED = "COALESCE(SUM(CASE WHEN total <> 0 THEN 1 ELSE 0 END), 0)"

// One line's revenue, same rounding as lineNetAmount(): half up once per line.
private const val LINE_REVENUE = "(i.unitPrice * i.quantity - (i.unitPrice * i.quantity * i.discountPercent + 50) / 100)"
private const val PAID_LINES =
    "FROM sale_item i JOIN sale s ON s.id = i.saleId WHERE s.status = 'PAID' " +
        "AND s.paidBusinessDate BETWEEN :fromDay AND :toDay AND i.status = 'ACTIVE' AND i.quantity > 0"

private const val EXPENSE_LINES =
    "SELECT COALESCE(NULLIF(e.categoryName, ''), c.name, '?') AS name, COUNT(*) AS count, " +
        "COALESCE(SUM(e.total), 0) AS amount FROM expense e LEFT JOIN expense_category c ON c.id = e.categoryId " +
        "WHERE e.cancelled = 0 AND e.day BETWEEN :fromDay AND :toDay AND e.pool = "
private const val EXPENSE_GROUP = " GROUP BY COALESCE(NULLIF(e.categoryName, ''), c.name, '?')"

// Reports read totals from the database instead of loading every sale (Q44, Phase 6a). Nothing here writes.
@Dao
abstract class ReportDao {

    /** Emits whenever a table the reports read changes; the Reports screen then loads again. */
    @Query(
        "SELECT EXISTS(SELECT 1 FROM sale) + EXISTS(SELECT 1 FROM sale_item) + EXISTS(SELECT 1 FROM expense) + " +
            "EXISTS(SELECT 1 FROM refund) + EXISTS(SELECT 1 FROM audit_entry)"
    )
    abstract fun observeChanges(): Flow<Int>

    @Query(
        "SELECT COUNT(*) AS paidCount, COALESCE(SUM(CASE WHEN total = 0 THEN 1 ELSE 0 END), 0) AS freeCount, " +
            "COALESCE(SUM(subtotal), 0) AS subtotal, COALESCE(SUM(productDiscountTotal), 0) AS productDiscounts, " +
            "COALESCE(SUM(orderDiscountAmount), 0) AS orderDiscounts, COALESCE(SUM(netAmount), 0) AS netSales, " +
            "COALESCE(SUM(taxAmount), 0) AS tax, COALESCE(SUM(serviceAmount), 0) AS service, " +
            "COALESCE(SUM(rounding), 0) AS rounding, COALESCE(SUM(total), 0) AS total " + PAID
    )
    abstract suspend fun salesTotals(fromDay: Long, toDay: Long): ReportSales

    @Query(
        "SELECT COUNT(*) AS count, COALESCE(SUM(total), 0) AS total FROM sale WHERE status = 'CANCELLED' " +
            "AND paidAt IS NOT NULL AND paidBusinessDate BETWEEN :fromDay AND :toDay"
    )
    abstract suspend fun voidedTotals(fromDay: Long, toDay: Long): ReportVoided

    // Refunds count on the business date they were issued, whatever the date of the sale (Q43).
    @Query(
        "SELECT COUNT(*) AS count, COALESCE(SUM(amount), 0) AS amount, COALESCE(SUM(netAmount), 0) AS net, " +
            "COALESCE(SUM(taxAmount), 0) AS tax, COALESCE(SUM(serviceAmount), 0) AS service, " +
            "COALESCE(SUM(rounding), 0) AS rounding FROM refund WHERE businessDate BETWEEN :fromDay AND :toDay"
    )
    abstract suspend fun refundTotals(fromDay: Long, toDay: Long): RefundTotals

    @Query(
        "SELECT paidBusinessDate AS date, " + COUNTED + " AS count, COALESCE(SUM(netAmount), 0) AS netSales " +
            PAID + " GROUP BY paidBusinessDate ORDER BY paidBusinessDate"
    )
    abstract suspend fun dayLines(fromDay: Long, toDay: Long): List<ReportDateLine>

    // The name shown is the one on the newest line (MAX(i.id) makes SQLite take the other columns from it).
    @Query(
        "SELECT i.productId AS productId, i.productName AS name, SUM(i.quantity) AS quantity, " +
            "SUM(" + LINE_REVENUE + ") AS revenue, MAX(i.id) AS lastLine " + PAID_LINES + " GROUP BY i.productId"
    )
    abstract suspend fun productTotals(fromDay: Long, toDay: Long): List<ProductTotal>

    // The add-ons sold (#13): each chosen add-on counts once per unit of its line, at the price saved with it.
    // Same lines as the products (PAID, active, in range), grouped by the name saved with the add-on.
    @Query(
        "SELECT o.name AS name, SUM(i.quantity) AS quantity, SUM(o.price * i.quantity) AS revenue " +
            "FROM sale_item_option o JOIN sale_item i ON i.id = o.saleItemId JOIN sale s ON s.id = i.saleId " +
            "WHERE s.status = 'PAID' AND s.paidBusinessDate BETWEEN :fromDay AND :toDay " +
            "AND i.status = 'ACTIVE' AND i.quantity > 0 GROUP BY o.name"
    )
    abstract suspend fun addOnTotals(fromDay: Long, toDay: Long): List<AddOnTotal>

    // By the category name saved on the line when it was sold (Q37); '' for a line without one.
    @Query(
        "SELECT i.categoryName AS name, SUM(i.quantity) AS quantity, SUM(" + LINE_REVENUE + ") AS revenue " +
            PAID_LINES + " GROUP BY i.categoryName"
    )
    abstract suspend fun categoryTotals(fromDay: Long, toDay: Long): List<CategorySales>

    @Query(
        "SELECT orderType AS type, " + COUNTED + " AS count, COALESCE(SUM(netAmount), 0) AS netSales " +
            PAID + " GROUP BY orderType"
    )
    abstract suspend fun orderTypeLines(fromDay: Long, toDay: Long): List<OrderTypeLine>

    @Query(
        "SELECT paidByName AS name, " + COUNTED + " AS count, COALESCE(SUM(netAmount), 0) AS netSales " +
            PAID + " GROUP BY paidById, paidByName"
    )
    abstract suspend fun cashierLines(fromDay: Long, toDay: Long): List<ReportCashierLine>

    // Order discounts by preset name; a free sale made by a 100% discount is counted here.
    @Query(
        "SELECT orderDiscountName AS name, COUNT(*) AS count, COALESCE(SUM(orderDiscountAmount), 0) AS amount " +
            PAID + " AND orderDiscountPercent IS NOT NULL GROUP BY orderDiscountName"
    )
    abstract suspend fun discountLines(fromDay: Long, toDay: Long): List<ReportDiscountLine>

    // The hour on the café's clock: [offsetSeconds] is the phone's UTC offset.
    @Query(
        "SELECT CAST(strftime('%H', paidAt / 1000 + :offsetSeconds, 'unixepoch') AS INTEGER) AS hour, " +
            COUNTED + " AS count, COALESCE(SUM(netAmount), 0) AS netSales " + PAID + " AND paidAt IS NOT NULL GROUP BY hour"
    )
    abstract suspend fun hourLines(fromDay: Long, toDay: Long, offsetSeconds: Int): List<HourLine>

    // Epoch day 0 was a Thursday, so (day + 3) % 7 gives 0 = Monday .. 6 = Sunday.
    @Query(
        "SELECT ((paidBusinessDate + 3) % 7) AS weekday, " + COUNTED + " AS count, " +
            "COALESCE(SUM(netAmount), 0) AS netSales " + PAID + " GROUP BY weekday"
    )
    abstract suspend fun weekdayLines(fromDay: Long, toDay: Long): List<WeekdayLine>

    @Query(EXPENSE_LINES + "'DAILY_CASH'" + EXPENSE_GROUP)
    abstract suspend fun drawerExpenseLines(fromDay: Long, toDay: Long): List<ReportExpenseLine>

    @Query(EXPENSE_LINES + "'OPERATIONAL'" + EXPENSE_GROUP)
    abstract suspend fun operationalExpenseLines(fromDay: Long, toDay: Long): List<ReportExpenseLine>

    // How many different books the range's sales, expenses and refunds were entered in.
    @Query(
        "SELECT COUNT(*) FROM (" +
            "SELECT bookId FROM sale WHERE status = 'PAID' AND paidBusinessDate BETWEEN :fromDay AND :toDay " +
            "AND bookId IS NOT NULL UNION " +
            "SELECT bookId FROM expense WHERE day BETWEEN :fromDay AND :toDay AND bookId IS NOT NULL UNION " +
            "SELECT bookId FROM refund WHERE businessDate BETWEEN :fromDay AND :toDay)"
    )
    abstract suspend fun booksTouched(fromDay: Long, toDay: Long): Int

    // Changes made in the range that are still waiting for review or were rejected. Counts only: the amounts
    // are on the closing report of each book.
    @Query(
        "SELECT COALESCE(SUM(CASE WHEN status = 'PENDING' THEN 1 ELSE 0 END), 0) AS pending, " +
            "COALESCE(SUM(CASE WHEN status = 'REJECTED' THEN 1 ELSE 0 END), 0) AS rejected " +
            "FROM audit_entry WHERE at >= :fromMillis AND at < :toMillis"
    )
    abstract suspend fun reviewCounts(fromMillis: Long, toMillis: Long): ReviewCounts

    // ---- The Books list (Phase 6b, design D7) ----

    // One line per month that has closed books; the month is the one of the business date the book was opened.
    @Query(
        "SELECT strftime('%Y-%m', openedBusinessDate * 86400, 'unixepoch') AS month, COUNT(*) AS count, " +
            "COALESCE(SUM(salesTotal), 0) AS salesTotal FROM book WHERE status = 'CLOSED' GROUP BY month " +
            "ORDER BY month DESC"
    )
    abstract fun observeBookMonths(): Flow<List<BookMonthLine>>

    // The closed books of one month, read only when the month is opened. Without the frozen report text.
    @Query(
        "SELECT id, labelYear, labelNumber, openedBusinessDate, openedByName, closedAt, closedByName, " +
            "closedByStaff, unreviewedAtClose, salesTotal FROM book WHERE status = 'CLOSED' " +
            "AND openedBusinessDate BETWEEN :fromDay AND :toDay ORDER BY openedBusinessDate DESC, id DESC"
    )
    abstract fun observeClosedBooks(fromDay: Long, toDay: Long): Flow<List<BookRow>>

    @Query("SELECT * FROM book WHERE id = :id")
    abstract suspend fun bookById(id: Long): Book?

    // What became of the staff changes that were waiting at close: reviewed since, or still waiting.
    @Query(
        "SELECT COALESCE(SUM(CASE WHEN status = 'APPROVED' AND reviewedAt > :closedAt THEN 1 ELSE 0 END), 0) AS approved, " +
            "COALESCE(SUM(CASE WHEN status = 'REJECTED' AND reviewedAt > :closedAt THEN 1 ELSE 0 END), 0) AS rejected, " +
            "COALESCE(SUM(CASE WHEN status = 'PENDING' THEN 1 ELSE 0 END), 0) AS waiting " +
            "FROM audit_entry WHERE at >= :openedAt AND at <= :closedAt"
    )
    abstract suspend fun reviewOutcomes(openedAt: Long, closedAt: Long): ReviewOutcomes

    @Query(
        "SELECT action, amount, reviewNote AS note FROM audit_entry WHERE status = 'REJECTED' " +
            "AND reviewedAt > :closedAt AND at >= :openedAt AND at <= :closedAt ORDER BY id"
    )
    abstract suspend fun rejectedAfterClose(openedAt: Long, closedAt: Long): List<ReportRejected>

    // ---- Rows for the CSV files and the PDF, read only when a file is made ----

    @Query(
        "SELECT * FROM sale WHERE paidAt IS NOT NULL AND status IN ('PAID', 'CANCELLED') " +
            "AND paidBusinessDate BETWEEN :fromDay AND :toDay ORDER BY paidAt, id"
    )
    abstract suspend fun salesForExport(fromDay: Long, toDay: Long): List<Sale>

    @Query("SELECT * FROM expense WHERE day BETWEEN :fromDay AND :toDay ORDER BY day, id")
    abstract suspend fun expensesForExport(fromDay: Long, toDay: Long): List<Expense>

    @Query("SELECT * FROM expense_category")
    abstract suspend fun allExpenseCategories(): List<ExpenseCategory>

    // Refunds issued in the range (they count on the day they are issued), with the bill they belong to.
    @Query(
        "SELECT r.saleId AS saleId, r.bookId AS bookId, r.amount AS amount, r.netAmount AS netAmount, " +
            "r.taxAmount AS taxAmount, r.serviceAmount AS serviceAmount, r.rounding AS rounding, r.reason AS reason, " +
            "r.at AS at, r.businessDate AS businessDate, r.byName AS byName, s.billNumber AS billNumber, " +
            "s.businessDate AS billDate FROM refund r JOIN sale s ON s.id = r.saleId " +
            "WHERE r.businessDate BETWEEN :fromDay AND :toDay ORDER BY r.at, r.id"
    )
    abstract suspend fun refundsForExport(fromDay: Long, toDay: Long): List<RefundExportRow>

    @Query("SELECT id, labelYear, labelNumber FROM book")
    abstract suspend fun allBookLabels(): List<BookLabelRow>

    @Query("SELECT * FROM cash_movement WHERE at >= :fromMillis AND at < :toMillis ORDER BY at, id")
    abstract suspend fun cashMovementsForExport(fromMillis: Long, toMillis: Long): List<CashMovement>

    @Query("SELECT * FROM correction_entry WHERE at >= :fromMillis AND at < :toMillis ORDER BY at, id")
    abstract suspend fun correctionsForExport(fromMillis: Long, toMillis: Long): List<CorrectionEntry>

    @Query("SELECT * FROM count_record WHERE at >= :fromMillis AND at < :toMillis ORDER BY at, id")
    abstract suspend fun countsForExport(fromMillis: Long, toMillis: Long): List<CountRecord>

    @Query("SELECT * FROM audit_entry WHERE at >= :fromMillis AND at < :toMillis ORDER BY at, id")
    abstract suspend fun auditForExport(fromMillis: Long, toMillis: Long): List<AuditEntry>

    /**
     * Everything for one range, read in one transaction so the numbers fit together. With [details] false only
     * what a comparison needs is read: the sales, voided and refund totals and the products (the period
     * before, Q41). [fromMillis]..[toMillis] is the same span in time, for the change counts.
     */
    @Transaction
    open suspend fun load(
        fromDay: Long,
        toDay: Long,
        fromMillis: Long,
        toMillis: Long,
        offsetSeconds: Int,
        details: Boolean
    ): ReportRaw {
        val base = ReportRaw(
            sales = salesTotals(fromDay, toDay),
            voided = voidedTotals(fromDay, toDay),
            refunds = refundTotals(fromDay, toDay),
            products = productTotals(fromDay, toDay)
        )
        if (!details) return base
        return base.copy(
            perDay = dayLines(fromDay, toDay),
            addOns = addOnTotals(fromDay, toDay),
            categories = categoryTotals(fromDay, toDay),
            orderTypes = orderTypeLines(fromDay, toDay),
            cashiers = cashierLines(fromDay, toDay),
            discounts = discountLines(fromDay, toDay),
            byHour = hourLines(fromDay, toDay, offsetSeconds),
            byWeekday = weekdayLines(fromDay, toDay),
            drawerExpenses = drawerExpenseLines(fromDay, toDay),
            operationalExpenses = operationalExpenseLines(fromDay, toDay),
            booksTouched = booksTouched(fromDay, toDay),
            review = reviewCounts(fromMillis, toMillis)
        )
    }
}
