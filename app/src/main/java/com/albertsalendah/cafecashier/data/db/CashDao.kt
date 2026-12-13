package com.albertsalendah.cafecashier.data.db

import androidx.room.Dao
import androidx.room.Insert
import androidx.room.Query
import androidx.room.Transaction
import androidx.room.Update
import com.albertsalendah.cafecashier.domain.CorrectionError
import com.albertsalendah.cafecashier.domain.CorrectionInput
import com.albertsalendah.cafecashier.domain.UserRole
import com.albertsalendah.cafecashier.domain.checkCorrection
import com.albertsalendah.cafecashier.domain.correctionAsksMoneyMoved
import com.albertsalendah.cafecashier.domain.correctionEntryAudit
import com.albertsalendah.cafecashier.domain.correctionMayHaveOldBook
import com.albertsalendah.cafecashier.domain.correctionTakesExpense
import com.albertsalendah.cafecashier.domain.signedCorrectionAmount
import com.albertsalendah.cafecashier.domain.calculateClosing
import com.albertsalendah.cafecashier.domain.cashMovementEntry
import com.albertsalendah.cafecashier.domain.cashReasonsFor
import com.albertsalendah.cafecashier.domain.movementGoesBelowZero
import com.albertsalendah.cafecashier.domain.cleanAuditNote
import com.albertsalendah.cafecashier.domain.expenseAddedEntry
import com.albertsalendah.cafecashier.domain.expenseCancelledEntry
import com.albertsalendah.cafecashier.domain.ExpenseRefusal
import com.albertsalendah.cafecashier.domain.expenseRefusal
import com.albertsalendah.cafecashier.domain.takesDrawerBelowZero
import com.albertsalendah.cafecashier.domain.toAuditWho
import kotlinx.coroutines.flow.Flow

enum class AddExpenseResult {
    SAVED,
    NOT_ALLOWED,
    OPERATIONAL_ADMIN_ONLY,
    OVER_EACH_CAP,
    OVER_BOOK_CAP,
    NO_OPEN_BOOK,
    CATEGORY_GONE,      // hidden while the form was open
    NEGATIVE_CASH       // would take the drawer below zero and no reason was given: ask first (Q19)
}

enum class CancelExpenseResult {
    CANCELLED,
    NOT_ALLOWED,
    REASON_REQUIRED,
    GONE,               // not found, or already cancelled
    NOT_IN_OPEN_BOOK    // a closed book is never changed: that needs a correction entry (Phase 4c)
}

enum class AddCorrectionResult {
    SAVED,
    NOT_ALLOWED,
    NO_OPEN_BOOK,
    OLD_BOOK_REQUIRED,      // the kind needs the earlier book, or the one given is not a closed book
    EXPENSE_REQUIRED,       // no expense picked, or it is gone, not in that book, cancelled or already reversed
    MONEY_MOVED_REQUIRED,
    AMOUNT_REQUIRED,
    NOTE_REQUIRED
}

enum class AddMovementResult {
    SAVED,
    NOT_ALLOWED,
    NO_OPEN_BOOK,
    BAD_AMOUNT,
    BAD_REASON,         // a reason of the other direction
    NOTE_REQUIRED,
    NEGATIVE_CASH       // would take the drawer below zero and that was not accepted yet: ask first (Q19)
}

// The drawer of the open book: its expenses and the cash put in or taken out (Phase 4b). Each change is
// saved in one transaction with its audit row; the rules are checked inside it, against the database as it
// is now. Nothing here is ever deleted.
@Dao
abstract class CashDao {

    @Query("SELECT * FROM expense WHERE bookId = :bookId ORDER BY id")
    abstract fun observeBookExpenses(bookId: Long): Flow<List<Expense>>

    @Query("SELECT * FROM expense WHERE bookId = :bookId ORDER BY id")
    abstract suspend fun getBookExpenses(bookId: Long): List<Expense>

    // Cash is the only payment method, so this is what the sales of the book put into the drawer.
    @Query("SELECT COALESCE(SUM(total), 0) FROM sale WHERE bookId = :bookId AND status = 'PAID'")
    abstract fun observeCashSales(bookId: Long): Flow<Long>

    @Query("SELECT COALESCE(SUM(total), 0) FROM sale WHERE bookId = :bookId AND status = 'PAID'")
    abstract suspend fun cashSales(bookId: Long): Long

    @Query("SELECT * FROM cash_movement WHERE bookId = :bookId ORDER BY id")
    abstract fun observeBookMovements(bookId: Long): Flow<List<CashMovement>>

    @Query("SELECT * FROM cash_movement WHERE bookId = :bookId ORDER BY id")
    abstract suspend fun getBookMovements(bookId: Long): List<CashMovement>

    @Insert
    abstract suspend fun insertMovement(movement: CashMovement): Long

    @Query("SELECT * FROM correction_entry WHERE bookId = :bookId ORDER BY id")
    abstract fun observeBookCorrections(bookId: Long): Flow<List<CorrectionEntry>>

    @Query("SELECT * FROM correction_entry WHERE bookId = :bookId ORDER BY id")
    abstract suspend fun getBookCorrections(bookId: Long): List<CorrectionEntry>

    @Insert
    abstract suspend fun insertCorrection(entry: CorrectionEntry): Long

    // Cash handed back for the refunds of the book (Phase 4c-3b): part of the expected cash.
    @Query("SELECT COALESCE(SUM(amount), 0) FROM refund WHERE bookId = :bookId")
    abstract suspend fun refundTotal(bookId: Long): Long

    // The expenses an earlier correction already reversed (an expense is reversed once).
    @Query("SELECT expenseId FROM correction_entry WHERE kind = 'EXPENSE_CANCELLED' AND expenseId IS NOT NULL")
    abstract suspend fun reversedExpenseIds(): List<Long>

    // The closed books, newest first, for the "which book?" choice of a correction.
    @Query("SELECT * FROM book WHERE status = 'CLOSED' ORDER BY id DESC LIMIT :limit")
    abstract suspend fun recentClosedBooks(limit: Int): List<Book>

    @Query("SELECT * FROM book WHERE id = :id")
    abstract suspend fun getBook(id: Long): Book?

    @Query("SELECT * FROM book WHERE status = 'OPEN' LIMIT 1")
    abstract suspend fun getOpenBook(): Book?

    @Query("SELECT * FROM app_user WHERE id = :id")
    abstract suspend fun getUser(id: Long): AppUser?

    @Query("SELECT * FROM expense_category WHERE id = :id")
    abstract suspend fun getCategory(id: Long): ExpenseCategory?

    @Query("SELECT * FROM expense WHERE id = :id")
    abstract suspend fun getExpense(id: Long): Expense?

    @Insert
    abstract suspend fun insertExpense(expense: Expense): Long

    @Update
    abstract suspend fun updateExpense(expense: Expense)

    @Insert
    abstract suspend fun insertAudit(entry: AuditEntry): Long

    // [draft] comes from buildExpense, with its day and creation time. The book, the category's name and who
    // entered it are filled in here. [negativeReason] is what the person typed after choosing to continue
    // although the drawer goes below zero; without it such an expense is not saved.
    @Transaction
    open suspend fun addExpense(draft: Expense, userId: Long, negativeReason: String?): AddExpenseResult {
        val user = getUser(userId)?.takeIf { it.active } ?: return AddExpenseResult.NOT_ALLOWED
        val book = getOpenBook() ?: return AddExpenseResult.NO_OPEN_BOOK
        val category = getCategory(draft.categoryId)?.takeIf { !it.archived }
            ?: return AddExpenseResult.CATEGORY_GONE
        val expenses = getBookExpenses(book.id)
        val spent = expenses
            .filter { !it.cancelled && it.pool == ExpensePool.DAILY_CASH && it.createdById == user.id }
            .sumOf { it.total }
        when (expenseRefusal(user.toSummary(), draft.pool, draft.total, spent)) {
            ExpenseRefusal.NOT_ALLOWED -> return AddExpenseResult.NOT_ALLOWED
            ExpenseRefusal.OPERATIONAL_ADMIN_ONLY -> return AddExpenseResult.OPERATIONAL_ADMIN_ONLY
            ExpenseRefusal.OVER_EACH_CAP -> return AddExpenseResult.OVER_EACH_CAP
            ExpenseRefusal.OVER_BOOK_CAP -> return AddExpenseResult.OVER_BOOK_CAP
            null -> Unit
        }

        val expected = calculateClosing(
            book.openingCash, cashSales(book.id), expenses, getBookMovements(book.id), getBookCorrections(book.id),
            refundTotal(book.id)
        ).expectedCash
        val negative = takesDrawerBelowZero(expected, draft.pool, draft.total)
        val reason = negativeReason?.let(::cleanAuditNote)
        if (negative && reason == null) return AddExpenseResult.NEGATIVE_CASH

        val expense = draft.copy(
            id = 0,
            bookId = book.id,
            categoryName = category.name,
            createdById = user.id,
            createdByName = user.name,
            negativeCash = negative,
            negativeCashReason = if (negative) reason else null,
            expectedCashAfter = if (negative) expected - draft.total else null
        )
        val id = insertExpense(expense)
        insertAudit(expenseAddedEntry(user.toAuditWho(), expense.copy(id = id)))
        return AddExpenseResult.SAVED
    }

    // Cash in or out of the drawer of the open book: Admin only, with a reason and a note (Q14, Q15). It is
    // never edited or cancelled; a mistake is put right with an entry the other way. [acceptNegative] is true
    // once the person chose to continue although the drawer goes below zero; the note says why.
    @Transaction
    open suspend fun addMovement(
        direction: CashDirection,
        amount: Long,
        reason: CashMovementReason,
        note: String,
        userId: Long,
        now: Long,
        acceptNegative: Boolean
    ): AddMovementResult {
        val user = getUser(userId)?.takeIf { it.active && it.role == UserRole.ADMIN }
            ?: return AddMovementResult.NOT_ALLOWED
        val book = getOpenBook() ?: return AddMovementResult.NO_OPEN_BOOK
        if (amount <= 0) return AddMovementResult.BAD_AMOUNT
        if (reason !in cashReasonsFor(direction)) return AddMovementResult.BAD_REASON
        val cleaned = cleanAuditNote(note) ?: return AddMovementResult.NOTE_REQUIRED

        val expected = calculateClosing(
            book.openingCash, cashSales(book.id), getBookExpenses(book.id), getBookMovements(book.id),
            getBookCorrections(book.id), refundTotal(book.id)
        ).expectedCash
        val negative = movementGoesBelowZero(expected, direction, amount)
        if (negative && !acceptNegative) return AddMovementResult.NEGATIVE_CASH

        val movement = CashMovement(
            bookId = book.id,
            direction = direction,
            amount = amount,
            reason = reason,
            note = cleaned,
            at = now,
            byId = user.id,
            byName = user.name,
            expectedCashAfter = if (negative) expected - amount else null
        )
        val id = insertMovement(movement)
        insertAudit(cashMovementEntry(user.toAuditWho(), movement.copy(id = id)))
        return AddMovementResult.SAVED
    }

    // Admin only, with a reason (Q27, #5). The expense stays, struck through, and leaves every sum.
    @Transaction
    open suspend fun cancelExpense(expenseId: Long, userId: Long, reason: String, now: Long): CancelExpenseResult {
        val user = getUser(userId)?.takeIf { it.active && it.role == UserRole.ADMIN }
            ?: return CancelExpenseResult.NOT_ALLOWED
        val cleaned = cleanAuditNote(reason) ?: return CancelExpenseResult.REASON_REQUIRED
        val expense = getExpense(expenseId)?.takeIf { !it.cancelled } ?: return CancelExpenseResult.GONE
        val book = getOpenBook()
        if (book == null || expense.bookId != book.id) return CancelExpenseResult.NOT_IN_OPEN_BOOK
        updateExpense(
            expense.copy(
                cancelled = true,
                cancelledAt = now,
                cancelReason = cleaned,
                cancelledById = user.id,
                cancelledByName = user.name
            )
        )
        insertAudit(expenseCancelledEntry(now, user.toAuditWho(), expense, cleaned))
        return CancelExpenseResult.CANCELLED
    }

    // A correction entry in the open book: Admin only (the Admin's PIN is checked by the caller before this
    // runs). Everything is checked again here against the database as it is now. An earlier book is never
    // changed: the entry points back to it. An expense of a closed book is reversed once, by id.
    @Transaction
    open suspend fun addCorrection(input: CorrectionInput, userId: Long, now: Long): AddCorrectionResult {
        val user = getUser(userId)?.takeIf { it.active && it.role == UserRole.ADMIN }
            ?: return AddCorrectionResult.NOT_ALLOWED
        val book = getOpenBook() ?: return AddCorrectionResult.NO_OPEN_BOOK

        // The earlier book: closed, and not the open one.
        val forBook = input.forBookId?.let { getBook(it) }
        if (input.forBookId != null && (forBook == null || forBook.status != BookStatus.CLOSED)) {
            return AddCorrectionResult.OLD_BOOK_REQUIRED
        }
        if (input.forBookId != null && !correctionMayHaveOldBook(input.kind)) return AddCorrectionResult.OLD_BOOK_REQUIRED

        // The expense a cancelled-expense correction reverses.
        var expense: Expense? = null
        if (correctionTakesExpense(input.kind)) {
            expense = input.expenseId?.let { getExpense(it) }
            if (expense == null || expense.cancelled || expense.bookId != forBook?.id ||
                expense.id in reversedExpenseIds()
            ) {
                return AddCorrectionResult.EXPENSE_REQUIRED
            }
        }

        val problem = checkCorrection(input, expense?.total)
        if (problem != null) {
            return when (problem) {
                CorrectionError.OLD_BOOK_REQUIRED -> AddCorrectionResult.OLD_BOOK_REQUIRED
                CorrectionError.EXPENSE_REQUIRED -> AddCorrectionResult.EXPENSE_REQUIRED
                CorrectionError.MONEY_MOVED_REQUIRED -> AddCorrectionResult.MONEY_MOVED_REQUIRED
                CorrectionError.AMOUNT_REQUIRED -> AddCorrectionResult.AMOUNT_REQUIRED
                CorrectionError.NOTE_REQUIRED -> AddCorrectionResult.NOTE_REQUIRED
            }
        }
        val note = cleanAuditNote(input.note) ?: return AddCorrectionResult.NOTE_REQUIRED

        val entry = CorrectionEntry(
            bookId = book.id,
            forBookId = forBook?.id,
            kind = input.kind,
            amount = signedCorrectionAmount(input.kind, input.typedAmount, input.more, expense?.total),
            moneyMovedToday = if (correctionAsksMoneyMoved(input.kind)) input.movedToday else null,
            expenseId = expense?.id,
            note = note,
            at = now,
            byId = user.id,
            byName = user.name
        )
        val id = insertCorrection(entry)
        insertAudit(correctionEntryAudit(user.toAuditWho(), entry.copy(id = id)))
        return AddCorrectionResult.SAVED
    }
}
