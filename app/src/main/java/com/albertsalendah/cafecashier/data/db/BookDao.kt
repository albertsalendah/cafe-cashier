package com.albertsalendah.cafecashier.data.db

import androidx.room.Dao
import androidx.room.Insert
import androidx.room.Query
import androidx.room.Transaction
import com.albertsalendah.cafecashier.domain.AuditWho
import com.albertsalendah.cafecashier.domain.bookLabelYear
import com.albertsalendah.cafecashier.domain.bookOpenedEntry
import com.albertsalendah.cafecashier.domain.nextBookNumber
import kotlinx.coroutines.flow.Flow

/** What the "Today's book" card shows: paid sales so far (voided ones left out) and their net sales. */
data class BookSalesSummary(val paidCount: Int, val netSales: Long)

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
}
