package com.albertsalendah.cafecashier.data.db

import androidx.room.Dao
import androidx.room.Insert
import androidx.room.Query
import androidx.room.Transaction
import androidx.room.Update
import com.albertsalendah.cafecashier.domain.AppArea
import com.albertsalendah.cafecashier.domain.AuditWho
import com.albertsalendah.cafecashier.domain.BillDecision
import com.albertsalendah.cafecashier.domain.ClosingReport
import com.albertsalendah.cafecashier.domain.CloseCountError
import com.albertsalendah.cafecashier.domain.HandoverNeed
import com.albertsalendah.cafecashier.domain.LastPayment
import com.albertsalendah.cafecashier.domain.ReportAggregates
import com.albertsalendah.cafecashier.domain.ReportCashierLine
import com.albertsalendah.cafecashier.domain.ReportDateLine
import com.albertsalendah.cafecashier.domain.ReportDiscountLine
import com.albertsalendah.cafecashier.domain.ReportPricingChange
import com.albertsalendah.cafecashier.domain.ReportRefunds
import com.albertsalendah.cafecashier.domain.ReportRejected
import com.albertsalendah.cafecashier.domain.ReportCorrection
import com.albertsalendah.cafecashier.domain.ReportCount
import com.albertsalendah.cafecashier.domain.ReportSales
import com.albertsalendah.cafecashier.domain.ReportVoided
import com.albertsalendah.cafecashier.domain.UserRole
import com.albertsalendah.cafecashier.domain.billCancelledEntry
import com.albertsalendah.cafecashier.domain.bookClosedEntry
import com.albertsalendah.cafecashier.domain.bookLabel
import com.albertsalendah.cafecashier.domain.bookLabelYear
import com.albertsalendah.cafecashier.domain.bookOpenedEntry
import com.albertsalendah.cafecashier.domain.buildClosingReport
import com.albertsalendah.cafecashier.domain.buildReportCash
import com.albertsalendah.cafecashier.domain.buildReportHandover
import com.albertsalendah.cafecashier.domain.buildReportRefunds
import com.albertsalendah.cafecashier.domain.calculateClosing
import com.albertsalendah.cafecashier.domain.ExpectedForCount
import com.albertsalendah.cafecashier.domain.canAccess
import com.albertsalendah.cafecashier.domain.correctionsAsOf
import com.albertsalendah.cafecashier.domain.expectedSinceCount
import com.albertsalendah.cafecashier.domain.expensesAsOf
import com.albertsalendah.cafecashier.domain.movementsAsOf
import com.albertsalendah.cafecashier.domain.canChangeOpeningCash
import com.albertsalendah.cafecashier.domain.checkCloseCount
import com.albertsalendah.cafecashier.domain.cleanAuditNote
import com.albertsalendah.cafecashier.domain.cleanOpeningNote
import com.albertsalendah.cafecashier.domain.decisionsComplete
import com.albertsalendah.cafecashier.domain.handoverDisputedEntry
import com.albertsalendah.cafecashier.domain.handoverNeed
import com.albertsalendah.cafecashier.domain.handoverNoOutgoingEntry
import com.albertsalendah.cafecashier.domain.leftInDrawer
import com.albertsalendah.cafecashier.domain.nextBookNumber
import com.albertsalendah.cafecashier.domain.openingCashChangedEntry
import com.albertsalendah.cafecashier.domain.reportCorrection
import com.albertsalendah.cafecashier.domain.outgoingOffered
import com.albertsalendah.cafecashier.domain.splitBills
import com.albertsalendah.cafecashier.domain.toAuditWho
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
    val decisions: List<BillDecision>,
    // The blind count (Phase 4c-1). [takenOut] is ignored for a staff close (no cash-out step: leftover = counted).
    val counted: Long,
    val countNote: String? = null,
    val takenOut: Long = 0
)

enum class HandoverSaveResult { SAVED, NO_OPEN_BOOK, NOT_ALLOWED, NOT_NEEDED, BAD_COUNT, NOTE_REQUIRED }

enum class IncomingChoice { ACCEPT, DISPUTE, COUNT_ALONE }

sealed interface CloseResult {
    data class Closed(val report: ClosingReport) : CloseResult
    data object NotOpen : CloseResult
    /** An Admin close needs every change of the book reviewed first (findings §3). */
    data class ReviewPending(val count: Int) : CloseResult
    /** A bill was saved or paid while the person was deciding: look at the list again. */
    data object BillsChanged : CloseResult
    /** The count, the note or the cash taken out is not acceptable (checked again inside the transaction). */
    data class CountInvalid(val error: CloseCountError) : CloseResult
    /** The person may not close the book (read again from the database, not trusted from the caller). */
    data object NotAllowed : CloseResult
}

enum class OpeningChangeResult { CHANGED, UNCHANGED, NOT_OPEN, HAS_SALES, NOT_ALLOWED, NEGATIVE, NOTE_REQUIRED }

// The aggregate queries use the same WHERE: PAID sales of one book (a voided sale is CANCELLED).
private const val PAID_IN_BOOK = "FROM sale WHERE bookId = :bookId AND status = 'PAID'"

/** Thrown inside a transaction that must not run without an open book (a payment). Rolls it back. */
class NoOpenBookException : Exception("No book is open")

/** The person is not signed in, was deactivated, or may not do this (checked again inside the transaction, G4.2). */
class NotAllowedException : Exception("Not allowed")

// Books (Phase 4a, N2). At most one book is OPEN at a time; the opening and its audit row are saved in one
// transaction (same pattern as AuditedWriteDao).
@Dao
abstract class BookDao {

    @Query("SELECT * FROM book WHERE status = 'OPEN' LIMIT 1")
    abstract fun observeOpenBook(): Flow<Book?>

    // Q20 (G6.3): how many books cover a business date: opened on or before it, and still open or closed after
    // its start. [today] keeps a future date from counting the open book. 0 = "No book on this day".
    @Query(
        "SELECT COUNT(*) FROM book WHERE openedBusinessDate <= :day AND :day <= :today " +
            "AND (closedAt IS NULL OR closedAt >= :dayStartMillis)"
    )
    abstract fun observeBooksCovering(day: Long, dayStartMillis: Long, today: Long): Flow<Int>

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
    // A voided sale is CANCELLED so it drops out; a refund never gives room back (it is not counted here).
    @Query(
        "SELECT COALESCE(SUM(orderDiscountAmount), 0) FROM sale " +
            "WHERE bookId = :bookId AND status = 'PAID' AND orderDiscountByStaff = 1 AND paidById = :userId"
    )
    abstract suspend fun staffDiscountUsed(bookId: Long, userId: Long): Long

    // Every sale ever paid in the book, voided ones included: after the first, opening cash is fixed.
    @Query("SELECT COUNT(*) FROM sale WHERE bookId = :bookId AND paidAt IS NOT NULL")
    abstract suspend fun salesEver(bookId: Long): Int

    @Query("SELECT COUNT(*) FROM sale WHERE bookId = :bookId AND paidAt IS NOT NULL")
    abstract fun observeSalesEver(bookId: Long): Flow<Int>

    @Query("SELECT * FROM app_user WHERE id = :id")
    abstract suspend fun getUser(id: Long): AppUser?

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
        // The person is read again here and must be allowed to open a book (the caller's role is not trusted).
        val opener = who?.id?.let { getUser(it) }
            ?.takeIf { it.active && canAccess(it.toSummary(), AppArea.OPEN_BOOK) }
            ?: throw NotAllowedException()
        if (getOpenBook() != null) return null
        val year = bookLabelYear(businessDate)
        val book = Book(
            labelYear = year,
            labelNumber = nextBookNumber(maxLabelNumber(year)),
            openedAt = openedAt,
            openedBusinessDate = businessDate,
            openedById = opener.id,
            openedByName = opener.name,
            openingCash = openingCash,
            suggestedOpeningCash = suggestedOpeningCash,
            openingCashNote = openingCashNote
        )
        val id = insertBook(book)
        insertAudit(bookOpenedEntry(openedAt, opener.toAuditWho(), book.copy(id = id)))
        return id
    }

    // Changes the opening cash of the open book before its first sale (findings §4), with a note, and logs
    // it. Everything is checked here, inside the transaction, against the database as it is now.
    @Transaction
    open suspend fun changeOpeningCash(
        bookId: Long,
        userId: Long,
        amount: Long,
        note: String,
        now: Long
    ): OpeningChangeResult {
        val user = getUser(userId)?.takeIf { it.active } ?: return OpeningChangeResult.NOT_ALLOWED
        val book = getOpenBook()
        if (book == null || book.id != bookId) return OpeningChangeResult.NOT_OPEN
        if (salesEver(book.id) > 0) return OpeningChangeResult.HAS_SALES
        if (!canChangeOpeningCash(book, user.id, user.role == UserRole.ADMIN, 0)) {
            return OpeningChangeResult.NOT_ALLOWED
        }
        if (amount < 0) return OpeningChangeResult.NEGATIVE
        if (amount == book.openingCash) return OpeningChangeResult.UNCHANGED
        val cleaned = cleanOpeningNote(note) ?: return OpeningChangeResult.NOTE_REQUIRED
        updateBook(book.copy(openingCash = amount, openingCashNote = cleaned))
        insertAudit(openingCashChangedEntry(now, user.toAuditWho(), book, amount, cleaned))
        return OpeningChangeResult.CHANGED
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

    @Query("SELECT * FROM expense WHERE bookId = :bookId ORDER BY id")
    abstract suspend fun bookExpenses(bookId: Long): List<Expense>

    @Query("SELECT * FROM cash_movement WHERE bookId = :bookId ORDER BY id")
    abstract suspend fun bookMovements(bookId: Long): List<CashMovement>

    @Query("SELECT * FROM correction_entry WHERE bookId = :bookId ORDER BY id")
    abstract suspend fun bookCorrections(bookId: Long): List<CorrectionEntry>

    @Query("SELECT * FROM book WHERE id = :id")
    abstract suspend fun bookById(id: Long): Book?

    // Refunds issued in this book (Phase 4c-3b), and the sales they refund (from any book).
    @Query("SELECT * FROM refund WHERE bookId = :bookId ORDER BY id")
    abstract suspend fun bookRefunds(bookId: Long): List<Refund>

    @Query("SELECT * FROM sale WHERE id IN (:ids)")
    abstract suspend fun salesByIds(ids: List<Long>): List<Sale>

    // Same time basis as pendingSince: the changes made since the book was opened.
    @Query(
        "SELECT action, amount, reviewNote AS note FROM audit_entry " +
            "WHERE status = 'REJECTED' AND at >= :since ORDER BY at"
    )
    abstract suspend fun rejectedSince(since: Long): List<ReportRejected>

    @Insert
    abstract suspend fun insertCount(record: CountRecord): Long

    // Cash is the only payment method (same query as CashDao.cashSales).
    @Query("SELECT COALESCE(SUM(total), 0) FROM sale WHERE bookId = :bookId AND status = 'PAID'")
    abstract suspend fun paidTotal(bookId: Long): Long

    @Query("SELECT countTolerance FROM settings WHERE id = 1")
    abstract suspend fun countTolerance(): Long?

    /** What should be in the drawer of this book right now (same sum as the Cash tab). */
    open suspend fun expectedCash(book: Book): Long =
        calculateClosing(
            book.openingCash, paidTotal(book.id), bookExpenses(book.id), bookMovements(book.id),
            bookCorrections(book.id), bookRefunds(book.id).sumOf { it.amount }
        ).expectedCash

    // Cash sales of this book as they stood at [at]: a sale voided only later still counts as paid then.
    @Query(
        "SELECT COALESCE(SUM(total), 0) FROM sale WHERE bookId = :bookId AND paidAt IS NOT NULL AND paidAt <= :at " +
            "AND (status = 'PAID' OR (status = 'CANCELLED' AND cancelledAt > :at))"
    )
    abstract suspend fun cashSalesAsOf(bookId: Long, at: Long): Long

    /** The expected cash of this book as it stood at [at] (what the count made then was compared with, in total). */
    open suspend fun expectedCashAsOf(book: Book, at: Long): Long =
        calculateClosing(
            book.openingCash, cashSalesAsOf(book.id, at), expensesAsOf(bookExpenses(book.id), at),
            movementsAsOf(bookMovements(book.id), at), correctionsAsOf(bookCorrections(book.id), at),
            bookRefunds(book.id).filter { it.at <= at }.sumOf { it.amount }
        ).expectedCash

    /**
     * What a count made now is compared with (Q12, G4.1): the previous count's counted figure plus only what
     * changed the drawer since then. The first count of a book starts from the opening cash. The difference of
     * a shift therefore belongs to that shift and is not carried into the next one.
     */
    open suspend fun expectedForCount(book: Book): ExpectedForCount {
        val last = bookCounts(book.id).lastOrNull() ?: return ExpectedForCount(expectedCash(book), false)
        return ExpectedForCount(
            expectedSinceCount(last.counted, expectedCash(book), expectedCashAsOf(book, last.at)), true
        )
    }

    open suspend fun expectedSinceLastCount(book: Book): Long = expectedForCount(book).expected

    // ---- handover of the drawer (Phase 4c-2; findings N5, H1) ----

    // Whoever took the latest payment of the book is its current cashier. Voided sales do not count.
    @Query(
        "SELECT paidById AS userId, paidByName AS name, paidAt AS at FROM sale " +
            "WHERE bookId = :bookId AND status = 'PAID' AND paidById IS NOT NULL AND paidAt IS NOT NULL " +
            "ORDER BY paidAt DESC, id DESC LIMIT 1"
    )
    abstract suspend fun lastPayment(bookId: Long): LastPayment?

    @Query("SELECT * FROM count_record WHERE bookId = :bookId ORDER BY id")
    abstract suspend fun bookCounts(bookId: Long): List<CountRecord>

    @Query("SELECT handoverEnabled FROM settings WHERE id = 1")
    abstract suspend fun handoverEnabled(): Boolean?

    @Query("SELECT COUNT(*) FROM app_user WHERE active = 1")
    abstract suspend fun activeUserCount(): Int

    /** What [userId] must do before taking a payment in the open book (nothing when no book is open). */
    open suspend fun handoverNeedFor(userId: Long): HandoverNeed {
        val book = getOpenBook() ?: return HandoverNeed.None
        return handoverNeed(handoverEnabled() ?: true, userId, lastPayment(book.id), bookCounts(book.id))
    }

    /** Whether [userId], locking now, is offered the outgoing count. */
    open suspend fun outgoingOfferedTo(userId: Long): Boolean {
        val book = getOpenBook() ?: return false
        return outgoingOffered(
            handoverEnabled() ?: true, userId, lastPayment(book.id), bookCounts(book.id), activeUserCount()
        )
    }

    // The outgoing cashier's blind count when locking. Checked again here with the expected cash of this
    // moment: a difference above the tolerance needs a note.
    @Transaction
    open suspend fun recordOutgoing(counted: Long, note: String?, who: AuditWho?, now: Long): HandoverSaveResult {
        val book = getOpenBook() ?: return HandoverSaveResult.NO_OPEN_BOOK
        val userId = who?.id ?: return HandoverSaveResult.NOT_ALLOWED
        if (!outgoingOfferedTo(userId)) return HandoverSaveResult.NOT_NEEDED
        val expected = expectedSinceLastCount(book)
        val cleaned = note?.let(::cleanAuditNote)
        when (checkCloseCount(counted, expected, countTolerance() ?: 0L, cleaned, 0L)) {
            CloseCountError.BAD_COUNT, CloseCountError.BAD_TAKEN_OUT -> return HandoverSaveResult.BAD_COUNT
            CloseCountError.NOTE_REQUIRED -> return HandoverSaveResult.NOTE_REQUIRED
            null -> Unit
        }
        insertCount(
            CountRecord(
                bookId = book.id, kind = CountKind.HANDOVER_OUT, at = now, byId = userId, byName = who.name,
                expected = expected, counted = counted, note = cleaned
            )
        )
        return HandoverSaveResult.SAVED
    }

    // The incoming cashier's answer. ACCEPT takes the outgoing figure as the starting figure; DISPUTE records
    // their own count next to it (a note is required) and tells the Admin; COUNT_ALONE is the blind count when
    // nobody counted (H1) and tells the Admin. The choice must match what is needed right now.
    @Transaction
    open suspend fun recordIncoming(
        choice: IncomingChoice,
        counted: Long?,
        note: String?,
        who: AuditWho?,
        now: Long
    ): HandoverSaveResult {
        val book = getOpenBook() ?: return HandoverSaveResult.NO_OPEN_BOOK
        val userId = who?.id ?: return HandoverSaveResult.NOT_ALLOWED
        val need = handoverNeedFor(userId)
        val cleaned = note?.let(::cleanAuditNote)
        when (choice) {
            IncomingChoice.ACCEPT -> {
                if (need !is HandoverNeed.Accept) return HandoverSaveResult.NOT_NEEDED
                insertCount(
                    CountRecord(
                        bookId = book.id, kind = CountKind.HANDOVER_IN, at = now, byId = userId, byName = who.name,
                        expected = need.outgoingCounted, counted = need.outgoingCounted,
                        handoverResult = HandoverResult.ACCEPTED
                    )
                )
            }

            IncomingChoice.DISPUTE -> {
                if (need !is HandoverNeed.Accept) return HandoverSaveResult.NOT_NEEDED
                if (counted == null || counted < 0) return HandoverSaveResult.BAD_COUNT
                if (cleaned == null) return HandoverSaveResult.NOTE_REQUIRED
                insertCount(
                    CountRecord(
                        bookId = book.id, kind = CountKind.HANDOVER_IN, at = now, byId = userId, byName = who.name,
                        expected = need.outgoingCounted, counted = counted, note = cleaned,
                        handoverResult = HandoverResult.DISPUTED
                    )
                )
                insertAudit(handoverDisputedEntry(now, who, book.id, need.outgoingCounted, counted, cleaned))
            }

            IncomingChoice.COUNT_ALONE -> {
                if (need !is HandoverNeed.CountAlone) return HandoverSaveResult.NOT_NEEDED
                if (counted == null) return HandoverSaveResult.BAD_COUNT
                val expected = expectedSinceLastCount(book)
                when (checkCloseCount(counted, expected, countTolerance() ?: 0L, cleaned, 0L)) {
                    CloseCountError.BAD_COUNT, CloseCountError.BAD_TAKEN_OUT -> return HandoverSaveResult.BAD_COUNT
                    CloseCountError.NOTE_REQUIRED -> return HandoverSaveResult.NOTE_REQUIRED
                    null -> Unit
                }
                insertCount(
                    CountRecord(
                        bookId = book.id, kind = CountKind.HANDOVER_IN, at = now, byId = userId, byName = who.name,
                        expected = expected, counted = counted, note = cleaned, noOutgoingCount = true
                    )
                )
                insertAudit(handoverNoOutgoingEntry(now, who, book.id, counted, cleaned))
            }
        }
        return HandoverSaveResult.SAVED
    }

    // The corrections entered in this book, each with the label of the earlier book it points at.
    open suspend fun reportCorrections(bookId: Long): List<ReportCorrection> =
        bookCorrections(bookId).map { entry ->
            reportCorrection(entry, entry.forBookId?.let { bookById(it) }?.let(::bookLabel))
        }

    // The refunds of this book with the bill each refunds and that sale's book label.
    open suspend fun reportRefunds(refunds: List<Refund>): ReportRefunds {
        val sales = if (refunds.isEmpty()) emptyList() else salesByIds(refunds.map { it.saleId }.distinct())
        val labels = sales.mapNotNull { it.bookId }.distinct()
            .mapNotNull { id -> bookById(id)?.let { id to bookLabel(it) } }.toMap()
        return buildReportRefunds(refunds, sales.associateBy { it.id }, labels)
    }

    // The pricing settings changed while the book was open (Q47): [until] is the close time (the preview and
    // the frozen copy both pass it).
    @Query(
        "SELECT at, field, oldValue, newValue FROM audit_entry WHERE action = 'SETTING_CHANGED' " +
            "AND field IN ('taxPercent', 'pricesIncludeTax', 'servicePercent', 'serviceOnDineIn', 'taxOnService', " +
            "'roundingStep', 'roundingMode') AND at >= :from AND at <= :until ORDER BY at, id"
    )
    abstract suspend fun pricingChangesBetween(from: Long, until: Long): List<ReportPricingChange>

    open suspend fun aggregates(book: Book, until: Long = Long.MAX_VALUE): ReportAggregates {
        val refunds = bookRefunds(book.id)
        return ReportAggregates(
            sales = salesTotals(book.id),
            voided = voidedTotals(book.id),
            discounts = discountLines(book.id),
            cashiers = cashierLines(book.id),
            dates = dateLines(book.id),
            cash = buildReportCash(bookExpenses(book.id), bookMovements(book.id), reportCorrections(book.id), refunds),
            rejected = rejectedSince(book.openedAt),
            handover = buildReportHandover(handoverEnabled() ?: true, bookCounts(book.id)),
            refunds = reportRefunds(refunds),
            pricingChanges = pricingChangesBetween(book.openedAt, until)
        )
    }

    // Closes the open book (findings §4): carries over or cancels every open bill, freezes the closing report
    // on the book, and logs the close, all in one transaction. A cancel is logged like any bill cancel.
    // Nothing changes when it returns anything but Closed. The blind count is checked here with the expected
    // cash of this moment, saved as a CLOSE count record, and leaves leftInDrawer (counted - taken out) on
    // the book for the next opening (Phase 4c-1).
    @Transaction
    open suspend fun closeBook(plan: ClosePlan): CloseResult {
        // The person is read again here and must be allowed to close (the role in the plan is not trusted).
        val closer = plan.who?.id?.let { getUser(it) }
            ?.takeIf { it.active && canAccess(it.toSummary(), AppArea.CLOSE_BOOK) }
            ?: return CloseResult.NotAllowed
        val who = closer.toAuditWho()
        val book = getOpenBook()
        if (book == null || book.id != plan.bookId) return CloseResult.NotOpen
        val byStaff = closer.role == UserRole.STAFF
        val unreviewed = pendingSince(book.openedAt)
        if (!byStaff && unreviewed > 0) return CloseResult.ReviewPending(unreviewed)

        val expectedInfo = expectedForCount(book)
        val expected = expectedInfo.expected
        val tolerance = countTolerance() ?: 0L
        val countNote = plan.countNote?.let(::cleanAuditNote)
        val takenOut = if (byStaff) 0L else plan.takenOut
        val countError = checkCloseCount(plan.counted, expected, tolerance, countNote, takenOut)
        if (countError != null) return CloseResult.CountInvalid(countError)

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
                        cancelledById = who.id,
                        cancelledByName = who.name
                    )
                )
                insertAudit(billCancelledEntry(plan.closedAt, who, sale, reason))
            }
        }

        val (carried, cancelled) = splitBills(open, plan.decisions)
        val aggregates = aggregates(book, plan.closedAt)
        val report = buildClosingReport(
            book = book,
            aggregates = aggregates,
            closedAt = plan.closedAt,
            closedBusinessDate = plan.closedBusinessDate,
            closedBy = who.name,
            closedByStaff = byStaff,
            unreviewed = unreviewed,
            carried = carried,
            cancelled = cancelled,
            count = ReportCount(
                expected = expected,
                sinceLastCount = expectedInfo.sinceLastCount,
                counted = plan.counted,
                note = countNote,
                tolerance = tolerance,
                takenOut = takenOut,
                leftInDrawer = leftInDrawer(plan.counted, takenOut)
            )
        )
        insertCount(
            CountRecord(
                bookId = book.id,
                kind = CountKind.CLOSE,
                at = plan.closedAt,
                byId = who.id,
                byName = who.name,
                expected = expected,
                counted = plan.counted,
                note = countNote
            )
        )
        updateBook(
            book.copy(
                status = BookStatus.CLOSED,
                closedAt = plan.closedAt,
                closedById = who.id,
                closedByName = who.name,
                closedByStaff = byStaff,
                unreviewedAtClose = unreviewed,
                leftInDrawer = leftInDrawer(plan.counted, takenOut),
                // The headline of the frozen report: net sales minus the refunds issued in this book (Q43, D7).
                salesTotal = aggregates.sales.netSales - aggregates.refunds.net,
                closingReport = report.toJson()
            )
        )
        insertAudit(bookClosedEntry(plan.closedAt, who, book, aggregates.sales.netSales))
        return CloseResult.Closed(report)
    }
}
