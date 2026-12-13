package com.albertsalendah.cafecashier.data.db

import com.albertsalendah.cafecashier.domain.AuditAction
import com.albertsalendah.cafecashier.domain.UserRole
import com.albertsalendah.cafecashier.domain.buildExpense
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.emptyFlow
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.Assert.assertFalse

// addExpense and cancelExpense are plain Kotlin on top of the abstract queries, so they are tested with an
// in-memory stand-in for those (Room generates the real ones, and the transaction).
class CashDaoTest {

    private class FakeDao : CashDao() {
        var book: Book? = Book(id = 7, labelYear = 2027, labelNumber = 1, openedAt = 0, openedBusinessDate = 0, openingCash = 100_000)
        var sales = 0L
        val users = mutableListOf(
            AppUser(id = 1, name = "Ana", pinHash = "", pinSalt = "", role = UserRole.ADMIN, createdAt = 0),
            AppUser(
                id = 2, name = "Sari", pinHash = "", pinSalt = "", role = UserRole.STAFF,
                canAddExpense = true, expenseCapEach = 60_000, expenseCapPerBook = 100_000, createdAt = 0
            )
        )
        var category = ExpenseCategory(id = 3, name = "Supplies")
        val expenses = mutableListOf<Expense>()
        val movements = mutableListOf<CashMovement>()
        val audit = mutableListOf<AuditEntry>()
        val corrections = mutableListOf<CorrectionEntry>()
        val closedBooks = mutableListOf<Book>()

        override fun observeBookCorrections(bookId: Long): Flow<List<CorrectionEntry>> = emptyFlow()
        override suspend fun getBookCorrections(bookId: Long) = corrections.filter { it.bookId == bookId }
        override suspend fun insertCorrection(entry: CorrectionEntry): Long {
            val id = corrections.size + 1L
            corrections += entry.copy(id = id)
            return id
        }
        override suspend fun reversedExpenseIds() =
            corrections.filter { it.kind == CorrectionKind.EXPENSE_CANCELLED }.mapNotNull { it.expenseId }
        override suspend fun recentClosedBooks(limit: Int) = closedBooks.take(limit)
        override suspend fun getBook(id: Long) = closedBooks.firstOrNull { it.id == id } ?: book?.takeIf { it.id == id }

        override fun observeBookExpenses(bookId: Long): Flow<List<Expense>> = emptyFlow()
        override suspend fun getBookExpenses(bookId: Long) = expenses.filter { it.bookId == bookId }
        override fun observeBookMovements(bookId: Long): Flow<List<CashMovement>> = emptyFlow()
        override suspend fun getBookMovements(bookId: Long) = movements.filter { it.bookId == bookId }
        override suspend fun insertMovement(movement: CashMovement): Long {
            val id = movements.size + 1L
            movements += movement.copy(id = id)
            return id
        }
        var refunded = 0L
        override suspend fun refundTotal(bookId: Long) = refunded
        override fun observeCashSales(bookId: Long): Flow<Long> = emptyFlow()
        override suspend fun cashSales(bookId: Long) = sales
        override suspend fun getOpenBook() = book
        override suspend fun getUser(id: Long) = users.firstOrNull { it.id == id }
        override suspend fun getCategory(id: Long) = category.takeIf { it.id == id }
        override suspend fun getExpense(id: Long) = expenses.firstOrNull { it.id == id }
        override suspend fun insertExpense(expense: Expense): Long {
            val id = expenses.size + 1L
            expenses += expense.copy(id = id)
            return id
        }
        override suspend fun updateExpense(expense: Expense) {
            expenses[expenses.indexOfFirst { it.id == expense.id }] = expense
        }
        override suspend fun insertAudit(entry: AuditEntry): Long {
            audit += entry
            return audit.size.toLong()
        }
    }

    private fun draft(amount: Long, pool: ExpensePool = ExpensePool.DAILY_CASH) =
        buildExpense(3, "Soap", amount, 1, pool, day = 10, createdAt = 500)!!

    @Test
    fun aStaffExpenseJoinsTheBookKeepsTheCategoryNameAndWaitsForReview() = runBlocking {
        val dao = FakeDao()
        assertEquals(AddExpenseResult.SAVED, dao.addExpense(draft(40_000), 2, null))
        val saved = dao.expenses.single()
        assertEquals(7L, saved.bookId)
        assertEquals("Supplies", saved.categoryName)
        assertEquals("Sari", saved.createdByName)
        assertNull(saved.expectedCashAfter)
        val row = dao.audit.single()
        assertEquals(AuditAction.EXPENSE_ADDED, row.action)
        assertEquals(ReviewStatus.PENDING, row.status)
        assertEquals(40_000L, row.amount)
        assertEquals(saved.id, row.targetId)
    }

    @Test
    fun nothingIsSavedWithoutAnOpenBookOrAVisibleCategory() = runBlocking {
        val dao = FakeDao()
        dao.book = null
        assertEquals(AddExpenseResult.NO_OPEN_BOOK, dao.addExpense(draft(1_000), 1, null))
        dao.book = FakeDao().book
        dao.category = dao.category.copy(archived = true)
        assertEquals(AddExpenseResult.CATEGORY_GONE, dao.addExpense(draft(1_000), 1, null))
        assertTrue(dao.expenses.isEmpty() && dao.audit.isEmpty())
    }

    @Test
    fun theBookCapCountsOnlyThisPersonsLiveDrawerExpenses() = runBlocking {
        val dao = FakeDao()
        dao.addExpense(draft(60_000), 2, null)
        dao.addExpense(draft(30_000), 1, null)      // the Admin's does not count for Sari
        assertEquals(AddExpenseResult.OVER_BOOK_CAP, dao.addExpense(draft(40_001), 2, null))
        assertEquals(CancelExpenseResult.CANCELLED, dao.cancelExpense(1, 1, "wrong", 900))
        assertEquals(AddExpenseResult.SAVED, dao.addExpense(draft(60_000), 2, null))    // room given back
    }

    @Test
    fun goingBelowZeroNeedsAReasonAndIsFlagged() = runBlocking {
        val dao = FakeDao()
        dao.sales = 20_000
        assertEquals(AddExpenseResult.NEGATIVE_CASH, dao.addExpense(draft(150_000), 1, null))
        assertEquals(AddExpenseResult.NEGATIVE_CASH, dao.addExpense(draft(150_000), 1, "   "))
        assertTrue(dao.expenses.isEmpty())
        assertEquals(AddExpenseResult.SAVED, dao.addExpense(draft(150_000), 1, "paid the supplier"))
        val saved = dao.expenses.single()
        assertTrue(saved.negativeCash)
        assertEquals("paid the supplier", saved.negativeCashReason)
        assertEquals(-30_000L, saved.expectedCashAfter)
        assertEquals("paid the supplier", dao.audit.single().note)
        assertEquals(ReviewStatus.NONE, dao.audit.single().status)
    }

    @Test
    fun anOperationalExpenseNeverAsksAndIsAdminOnly() = runBlocking {
        val dao = FakeDao()
        assertEquals(
            AddExpenseResult.OPERATIONAL_ADMIN_ONLY,
            dao.addExpense(draft(1_000, ExpensePool.OPERATIONAL), 2, null)
        )
        assertEquals(AddExpenseResult.SAVED, dao.addExpense(draft(900_000, ExpensePool.OPERATIONAL), 1, null))
    }

    @Test
    fun cancellingIsAdminOnlyNeedsAReasonAndOnlyInTheOpenBook() = runBlocking {
        val dao = FakeDao()
        dao.addExpense(draft(10_000), 2, null)
        assertEquals(CancelExpenseResult.NOT_ALLOWED, dao.cancelExpense(1, 2, "x", 900))
        assertEquals(CancelExpenseResult.REASON_REQUIRED, dao.cancelExpense(1, 1, " ", 900))
        val open = dao.book
        dao.book = open!!.copy(id = 8)
        assertEquals(CancelExpenseResult.NOT_IN_OPEN_BOOK, dao.cancelExpense(1, 1, "x", 900))
        dao.book = open
        assertEquals(CancelExpenseResult.CANCELLED, dao.cancelExpense(1, 1, "typed twice", 900))
        assertEquals(CancelExpenseResult.GONE, dao.cancelExpense(1, 1, "again", 901))
        val saved = dao.expenses.single()
        assertTrue(saved.cancelled)
        assertEquals("typed twice", saved.cancelReason)
        assertEquals("Ana", saved.cancelledByName)
        assertEquals(AuditAction.EXPENSE_CANCELLED, dao.audit.last().action)
        assertEquals(2, dao.audit.size)
    }

    private suspend fun FakeDao.move(
        direction: CashDirection, amount: Long, userId: Long = 1, note: String = "bank run",
        reason: CashMovementReason = if (direction == CashDirection.OUT) CashMovementReason.BANK_DEPOSIT
        else CashMovementReason.CHANGE_TOP_UP,
        accept: Boolean = false
    ) = addMovement(direction, amount, reason, note, userId, 700, accept)

    @Test
    fun cashInAndOutAreAdminOnlyNeedANoteAndAGoodAmountAndReason() = runBlocking {
        val dao = FakeDao()
        assertEquals(AddMovementResult.NOT_ALLOWED, dao.move(CashDirection.IN, 5_000, userId = 2))
        assertEquals(AddMovementResult.BAD_AMOUNT, dao.move(CashDirection.IN, 0))
        assertEquals(AddMovementResult.NOTE_REQUIRED, dao.move(CashDirection.IN, 5_000, note = "  "))
        assertEquals(
            AddMovementResult.BAD_REASON,
            dao.move(CashDirection.IN, 5_000, reason = CashMovementReason.BANK_DEPOSIT)
        )
        dao.book = null
        assertEquals(AddMovementResult.NO_OPEN_BOOK, dao.move(CashDirection.IN, 5_000))
        assertTrue(dao.movements.isEmpty() && dao.audit.isEmpty())
    }

    @Test
    fun aSavedMovementIsLoggedAsAdminAndMovesTheExpectedCash() = runBlocking {
        val dao = FakeDao()
        assertEquals(AddMovementResult.SAVED, dao.move(CashDirection.OUT, 30_000))
        assertEquals(AddMovementResult.SAVED, dao.move(CashDirection.IN, 10_000))
        val out = dao.movements.first()
        assertEquals(7L, out.bookId)
        assertEquals("Ana", out.byName)
        assertNull(out.expectedCashAfter)
        val row = dao.audit.first()
        assertEquals(AuditAction.CASH_OUT, row.action)
        assertEquals(ReviewStatus.NONE, row.status)
        assertEquals(30_000L, row.amount)
        assertEquals("bank run", row.note)
        assertEquals(AuditAction.CASH_IN, dao.audit.last().action)
        // 100.000 opening - 30.000 + 10.000: 80.000 is left, so taking 80.001 out goes below zero
        assertEquals(AddMovementResult.NEGATIVE_CASH, dao.move(CashDirection.OUT, 80_001))
    }

    @Test
    fun aCashOutBelowZeroAsksFirstThenIsFlaggedButACashInNeverAsks() = runBlocking {
        val dao = FakeDao()
        assertEquals(AddMovementResult.NEGATIVE_CASH, dao.move(CashDirection.OUT, 150_000))
        assertTrue(dao.movements.isEmpty())
        assertEquals(AddMovementResult.SAVED, dao.move(CashDirection.OUT, 150_000, accept = true))
        assertEquals(-50_000L, dao.movements.single().expectedCashAfter)
        assertEquals(AddMovementResult.SAVED, dao.move(CashDirection.IN, 500_000))
        assertFalse(dao.movements.last().expectedCashAfter != null)
    }

    @Test
    fun anExpenseSeesCashOutWhenCheckingTheDrawer() = runBlocking {
        val dao = FakeDao()
        dao.move(CashDirection.OUT, 90_000)
        // 10.000 is left in the drawer, so a 20.000 drawer expense now goes below zero
        assertEquals(AddExpenseResult.NEGATIVE_CASH, dao.addExpense(draft(20_000), 1, null))
    }

    // ---- correction entries (Phase 4c-3a) ----

    private fun dao(): FakeDao {
        val dao = FakeDao()
        dao.closedBooks += Book(
            id = 5, labelYear = 2027, labelNumber = 0, status = BookStatus.CLOSED, openedAt = 0,
            openedBusinessDate = 0, openingCash = 0
        )
        dao.expenses += Expense(
            id = 1, categoryId = 3, name = "Gas", unitAmount = 40_000, quantity = 1, total = 40_000,
            pool = ExpensePool.DAILY_CASH, day = 0, bookId = 5
        )
        return dao
    }

    private fun fix(
        kind: CorrectionKind,
        forBookId: Long? = null,
        typed: Long = 10_000,
        more: Boolean = true,
        moved: Boolean? = null,
        expenseId: Long? = null,
        note: String = "why"
    ) = com.albertsalendah.cafecashier.domain.CorrectionInput(kind, forBookId, typed, more, moved, expenseId, note)

    @Test
    fun anAdminCorrectionJoinsTheOpenBookMovesExpectedCashAndIsLoggedWithoutReview() = runBlocking {
        val dao = dao()
        assertEquals(AddCorrectionResult.SAVED, dao.addCorrection(fix(CorrectionKind.OPENING_CASH, more = false), 1, 900))
        val saved = dao.corrections.single()
        assertEquals(7L, saved.bookId)
        assertNull(saved.forBookId)
        assertEquals(-10_000L, saved.amount)
        assertEquals("Ana", saved.byName)
        val row = dao.audit.single()
        assertEquals(AuditAction.CORRECTION_ADDED, row.action)
        assertEquals(ReviewStatus.NONE, row.status)
        assertEquals(saved.id, row.targetId)
        // The new expected cash (100.000 - 10.000) is what the next expense is checked against.
        assertEquals(AddExpenseResult.NEGATIVE_CASH, dao.addExpense(draft(95_000), 1, null))
        assertEquals(AddExpenseResult.SAVED, dao.addExpense(draft(90_000), 1, null))
    }

    @Test
    fun staffCannotAddACorrectionAndNothingIsSavedWithoutAnOpenBook() = runBlocking {
        val dao = dao()
        assertEquals(AddCorrectionResult.NOT_ALLOWED, dao.addCorrection(fix(CorrectionKind.OTHER), 2, 900))
        dao.book = null
        assertEquals(AddCorrectionResult.NO_OPEN_BOOK, dao.addCorrection(fix(CorrectionKind.OTHER), 1, 900))
        assertTrue(dao.corrections.isEmpty() && dao.audit.isEmpty())
    }

    @Test
    fun theEarlierBookMustBeAClosedOneAndOpeningCashCannotPointAtOne() = runBlocking {
        val dao = dao()
        assertEquals(AddCorrectionResult.OLD_BOOK_REQUIRED, dao.addCorrection(fix(CorrectionKind.CASH_COUNT), 1, 900))
        assertEquals(AddCorrectionResult.OLD_BOOK_REQUIRED, dao.addCorrection(fix(CorrectionKind.CASH_COUNT, forBookId = 7), 1, 900))
        assertEquals(AddCorrectionResult.OLD_BOOK_REQUIRED, dao.addCorrection(fix(CorrectionKind.CASH_COUNT, forBookId = 99), 1, 900))
        assertEquals(AddCorrectionResult.OLD_BOOK_REQUIRED, dao.addCorrection(fix(CorrectionKind.OPENING_CASH, forBookId = 5), 1, 900))
        assertEquals(AddCorrectionResult.SAVED, dao.addCorrection(fix(CorrectionKind.CASH_COUNT, forBookId = 5), 1, 900))
        assertEquals(5L, dao.corrections.single().forBookId)
    }

    @Test
    fun aMissingExpenseTakesCashOutOnlyIfTheMoneyMovedToday() = runBlocking {
        val dao = dao()
        assertEquals(
            AddCorrectionResult.MONEY_MOVED_REQUIRED,
            dao.addCorrection(fix(CorrectionKind.EXPENSE_MISSING, forBookId = 5), 1, 900)
        )
        assertEquals(
            AddCorrectionResult.SAVED,
            dao.addCorrection(fix(CorrectionKind.EXPENSE_MISSING, forBookId = 5, moved = false), 1, 900)
        )
        assertEquals(
            AddCorrectionResult.SAVED,
            dao.addCorrection(fix(CorrectionKind.EXPENSE_MISSING, forBookId = 5, moved = true, typed = 7_000), 1, 901)
        )
        assertEquals(listOf(-10_000L, -7_000L), dao.corrections.map { it.amount })
        assertEquals(listOf<Boolean?>(false, true), dao.corrections.map { it.moneyMovedToday })
        // Only the one that moved cash counts: 100.000 - 7.000, so a 94.000 expense goes below zero.
        assertEquals(AddExpenseResult.NEGATIVE_CASH, dao.addExpense(draft(94_000), 1, null))
        assertEquals(AddExpenseResult.SAVED, dao.addExpense(draft(93_000), 1, null))
    }

    @Test
    fun anExpenseOfAClosedBookIsReversedOnceAndTheExpenseRowStaysAsItWas() = runBlocking {
        val dao = dao()
        val cancel = fix(CorrectionKind.EXPENSE_CANCELLED, forBookId = 5, typed = 0, moved = true, expenseId = 1)
        assertEquals(AddCorrectionResult.SAVED, dao.addCorrection(cancel, 1, 900))
        val saved = dao.corrections.single()
        assertEquals(40_000L, saved.amount)
        assertEquals(1L, saved.expenseId)
        assertFalse(dao.expenses.single().cancelled)
        assertEquals(AddCorrectionResult.EXPENSE_REQUIRED, dao.addCorrection(cancel, 1, 901))
        assertEquals(1, dao.corrections.size)
    }

    @Test
    fun anExpenseOfAnotherBookOrAnAlreadyCancelledOneCannotBeReversed() = runBlocking {
        val dao = dao()
        dao.closedBooks += dao.closedBooks.single().copy(id = 6, labelNumber = 1)
        val wrongBook = fix(CorrectionKind.EXPENSE_CANCELLED, forBookId = 6, typed = 0, moved = false, expenseId = 1)
        assertEquals(AddCorrectionResult.EXPENSE_REQUIRED, dao.addCorrection(wrongBook, 1, 900))
        dao.expenses[0] = dao.expenses[0].copy(cancelled = true)
        val gone = fix(CorrectionKind.EXPENSE_CANCELLED, forBookId = 5, typed = 0, moved = false, expenseId = 1)
        assertEquals(AddCorrectionResult.EXPENSE_REQUIRED, dao.addCorrection(gone, 1, 900))
        assertTrue(dao.corrections.isEmpty())
    }

    @Test
    fun aCorrectionNeedsAnAmountAndAReason() = runBlocking {
        val dao = dao()
        assertEquals(AddCorrectionResult.AMOUNT_REQUIRED, dao.addCorrection(fix(CorrectionKind.OTHER, typed = 0), 1, 900))
        assertEquals(AddCorrectionResult.NOTE_REQUIRED, dao.addCorrection(fix(CorrectionKind.OTHER, note = "  "), 1, 900))
        assertTrue(dao.corrections.isEmpty() && dao.audit.isEmpty())
    }
}
