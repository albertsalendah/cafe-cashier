package com.albertsalendah.cafecashier.data.db

import androidx.room.Dao
import androidx.room.Insert
import androidx.room.Query
import androidx.room.Transaction
import com.albertsalendah.cafecashier.domain.RefundError
import com.albertsalendah.cafecashier.domain.UserRole
import com.albertsalendah.cafecashier.domain.calculateClosing
import com.albertsalendah.cafecashier.domain.checkRefund
import com.albertsalendah.cafecashier.domain.cleanAuditNote
import com.albertsalendah.cafecashier.domain.refundGoesBelowZero
import com.albertsalendah.cafecashier.domain.refundIssuedEntry
import com.albertsalendah.cafecashier.domain.refundSplit
import com.albertsalendah.cafecashier.domain.refundableLeft
import com.albertsalendah.cafecashier.domain.toAuditWho
import kotlinx.coroutines.flow.Flow

enum class IssueRefundResult {
    SAVED,
    NOT_ALLOWED,
    NO_OPEN_BOOK,
    NOT_PAID,           // not found, not paid, or voided meanwhile
    NOTHING_LEFT,       // already refunded in full
    BAD_AMOUNT,
    OVER_MAX,           // more than is left to refund (another refund may have been saved meanwhile)
    REASON_REQUIRED,
    NEGATIVE_CASH       // would take the drawer below zero and that was not accepted yet: ask first (Q19)
}

/** A refund of the open book as the Cash tab lists it, with the bill it refunds ("#17 · 1 Dec"). */
data class RefundLine(
    val id: Long,
    val saleId: Long,
    val amount: Long,
    val reason: String,
    val at: Long,
    val byName: String?,
    val expectedCashAfter: Long?,
    val billNumber: Int,
    val saleBusinessDate: Long
)

// Refunds (Phase 4c-3b; #2 option C, Q26, Q43). A refund is saved in one transaction with its audit row; the
// rules are checked inside it, against the database as it is now. The sale itself is never changed, and a
// refund is never edited or deleted.
@Dao
abstract class RefundDao {

    @Query("SELECT * FROM refund WHERE saleId = :saleId ORDER BY id")
    abstract fun observeForSale(saleId: Long): Flow<List<Refund>>

    @Query("SELECT * FROM refund WHERE saleId = :saleId ORDER BY id")
    abstract suspend fun getForSale(saleId: Long): List<Refund>

    @Query(
        "SELECT r.id AS id, r.saleId AS saleId, r.amount AS amount, r.reason AS reason, r.at AS at, " +
            "r.byName AS byName, r.expectedCashAfter AS expectedCashAfter, s.billNumber AS billNumber, " +
            "s.businessDate AS saleBusinessDate FROM refund r JOIN sale s ON s.id = r.saleId " +
            "WHERE r.bookId = :bookId ORDER BY r.id"
    )
    abstract fun observeBookLines(bookId: Long): Flow<List<RefundLine>>

    // Reports count a refund on the business date it was issued (Q43).
    @Query("SELECT * FROM refund WHERE businessDate BETWEEN :fromDay AND :toDay ORDER BY id")
    abstract fun observeBetween(fromDay: Long, toDay: Long): Flow<List<Refund>>

    @Query("SELECT * FROM sale WHERE id = :id")
    abstract suspend fun getSale(id: Long): Sale?

    @Query("SELECT * FROM book WHERE status = 'OPEN' LIMIT 1")
    abstract suspend fun getOpenBook(): Book?

    @Query("SELECT * FROM app_user WHERE id = :id")
    abstract suspend fun getUser(id: Long): AppUser?

    // The drawer of the open book, for the below-zero check (same sum as CashDao and BookDao).
    @Query("SELECT COALESCE(SUM(total), 0) FROM sale WHERE bookId = :bookId AND status = 'PAID'")
    abstract suspend fun cashSales(bookId: Long): Long

    @Query("SELECT * FROM expense WHERE bookId = :bookId ORDER BY id")
    abstract suspend fun bookExpenses(bookId: Long): List<Expense>

    @Query("SELECT * FROM cash_movement WHERE bookId = :bookId ORDER BY id")
    abstract suspend fun bookMovements(bookId: Long): List<CashMovement>

    @Query("SELECT * FROM correction_entry WHERE bookId = :bookId ORDER BY id")
    abstract suspend fun bookCorrections(bookId: Long): List<CorrectionEntry>

    @Query("SELECT COALESCE(SUM(amount), 0) FROM refund WHERE bookId = :bookId")
    abstract suspend fun refundTotal(bookId: Long): Long

    @Insert
    abstract suspend fun insertRefund(refund: Refund): Long

    @Insert
    abstract suspend fun insertAudit(entry: AuditEntry): Long

    // Refunds [amount] of the paid sale [saleId] in the open book: Admin only (the Admin's PIN is checked by the
    // caller before this runs), with a reason. Any age, no cap; at most what is left of the sale. The split
    // follows the sale's (refundSplit). [acceptNegative] is true once the Admin chose to continue although
    // the drawer goes below zero; the refund is then flagged.
    @Transaction
    open suspend fun issueRefund(
        saleId: Long,
        amount: Long,
        reason: String,
        userId: Long,
        now: Long,
        businessDate: Long,
        acceptNegative: Boolean
    ): IssueRefundResult {
        val user = getUser(userId)?.takeIf { it.active && it.role == UserRole.ADMIN }
            ?: return IssueRefundResult.NOT_ALLOWED
        val book = getOpenBook() ?: return IssueRefundResult.NO_OPEN_BOOK
        val sale = getSale(saleId)
        val earlier = getForSale(saleId)
        val left = refundableLeft(sale?.total ?: 0L, earlier.sumOf { it.amount })
        val paid = sale != null && sale.status == SaleStatus.PAID && sale.paidAt != null
        when (checkRefund(paid, left, amount, reason)) {
            RefundError.NOT_PAID -> return IssueRefundResult.NOT_PAID
            RefundError.NOTHING_LEFT -> return IssueRefundResult.NOTHING_LEFT
            RefundError.BAD_AMOUNT -> return IssueRefundResult.BAD_AMOUNT
            RefundError.OVER_MAX -> return IssueRefundResult.OVER_MAX
            RefundError.REASON_REQUIRED -> return IssueRefundResult.REASON_REQUIRED
            null -> Unit
        }
        val cleaned = cleanAuditNote(reason) ?: return IssueRefundResult.REASON_REQUIRED

        val expected = calculateClosing(
            book.openingCash, cashSales(book.id), bookExpenses(book.id), bookMovements(book.id),
            bookCorrections(book.id), refundTotal(book.id)
        ).expectedCash
        val negative = refundGoesBelowZero(expected, amount)
        if (negative && !acceptNegative) return IssueRefundResult.NEGATIVE_CASH

        val split = refundSplit(sale!!, earlier, amount)
        val refund = Refund(
            saleId = saleId,
            bookId = book.id,
            amount = amount,
            netAmount = split.net,
            taxAmount = split.tax,
            serviceAmount = split.service,
            rounding = split.rounding,
            reason = cleaned,
            at = now,
            businessDate = businessDate,
            byId = user.id,
            byName = user.name,
            expectedCashAfter = if (negative) expected - amount else null
        )
        val id = insertRefund(refund)
        insertAudit(refundIssuedEntry(user.toAuditWho(), refund.copy(id = id)))
        return IssueRefundResult.SAVED
    }
}
