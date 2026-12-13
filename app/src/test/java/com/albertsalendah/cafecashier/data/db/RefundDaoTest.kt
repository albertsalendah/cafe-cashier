package com.albertsalendah.cafecashier.data.db

import com.albertsalendah.cafecashier.domain.AUDIT_NEGATIVE_CASH
import com.albertsalendah.cafecashier.domain.AuditAction
import com.albertsalendah.cafecashier.domain.UserRole
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.emptyFlow
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

// issueRefund is plain Kotlin on top of the abstract queries, so it is tested with an in-memory stand-in.
class RefundDaoTest {

    private class FakeDao : RefundDao() {
        var book: Book? = Book(id = 7, labelYear = 2027, labelNumber = 2, openedAt = 0, openedBusinessDate = 0, openingCash = 100_000)
        var sale: Sale? = Sale(
            orderType = OrderType.DINE_IN, createdAt = 0, id = 5, status = SaleStatus.PAID, paidAt = 100, bookId = 3, netAmount = 30_000, taxAmount = 3_000,
            total = 33_000
        )
        var cashSalesTotal = 0L
        val users = listOf(
            AppUser(id = 1, name = "Ana", pinHash = "", pinSalt = "", role = UserRole.ADMIN, createdAt = 0),
            AppUser(id = 2, name = "Sari", pinHash = "", pinSalt = "", role = UserRole.STAFF, createdAt = 0)
        )
        val refunds = mutableListOf<Refund>()
        val audit = mutableListOf<AuditEntry>()

        override fun observeForSale(saleId: Long): Flow<List<Refund>> = emptyFlow()
        override suspend fun getForSale(saleId: Long) = refunds.filter { it.saleId == saleId }
        override fun observeBookLines(bookId: Long): Flow<List<RefundLine>> = emptyFlow()
        override fun observeBetween(fromDay: Long, toDay: Long): Flow<List<Refund>> = emptyFlow()
        override suspend fun getSale(id: Long) = sale?.takeIf { it.id == id }
        override suspend fun getOpenBook() = book
        override suspend fun getUser(id: Long) = users.firstOrNull { it.id == id }
        override suspend fun cashSales(bookId: Long) = cashSalesTotal
        override suspend fun bookExpenses(bookId: Long) = emptyList<Expense>()
        override suspend fun bookMovements(bookId: Long) = emptyList<CashMovement>()
        override suspend fun bookCorrections(bookId: Long) = emptyList<CorrectionEntry>()
        override suspend fun refundTotal(bookId: Long) = refunds.filter { it.bookId == bookId }.sumOf { it.amount }
        override suspend fun insertRefund(refund: Refund): Long {
            val id = refunds.size + 1L
            refunds += refund.copy(id = id)
            return id
        }
        override suspend fun insertAudit(entry: AuditEntry): Long {
            audit += entry
            return audit.size.toLong()
        }
    }

    private suspend fun FakeDao.refund(
        amount: Long, reason: String = "wrong order", userId: Long = 1, accept: Boolean = false
    ) = issueRefund(5, amount, reason, userId, now = 900, businessDate = 12, acceptNegative = accept)

    @Test
    fun onlyAnActiveAdminMayRefund() = runBlocking {
        val dao = FakeDao()
        assertEquals(IssueRefundResult.NOT_ALLOWED, dao.refund(1_000, userId = 2))
        assertEquals(IssueRefundResult.NOT_ALLOWED, dao.refund(1_000, userId = 99))
        assertTrue(dao.refunds.isEmpty() && dao.audit.isEmpty())
    }

    @Test
    fun itNeedsAnOpenBookAPaidSaleAnAmountAndAReason() = runBlocking {
        val dao = FakeDao()
        dao.book = null
        assertEquals(IssueRefundResult.NO_OPEN_BOOK, dao.refund(1_000))
        dao.book = FakeDao().book
        dao.sale = dao.sale!!.copy(status = SaleStatus.CANCELLED)
        assertEquals(IssueRefundResult.NOT_PAID, dao.refund(1_000))
        dao.sale = null
        assertEquals(IssueRefundResult.NOT_PAID, dao.refund(1_000))
        dao.sale = FakeDao().sale
        assertEquals(IssueRefundResult.BAD_AMOUNT, dao.refund(0))
        assertEquals(IssueRefundResult.REASON_REQUIRED, dao.refund(1_000, reason = "  "))
        assertTrue(dao.refunds.isEmpty() && dao.audit.isEmpty())
    }

    @Test
    fun aSavedRefundGoesInTheOpenBookWithTheSalesSplitAndALoggedAuditRow() = runBlocking {
        val dao = FakeDao()
        assertEquals(IssueRefundResult.SAVED, dao.refund(33_000))
        val saved = dao.refunds.single()
        assertEquals(7L, saved.bookId)           // the open book, not the sale's book 3
        assertEquals(12L, saved.businessDate)
        assertEquals(30_000L, saved.netAmount)
        assertEquals(3_000L, saved.taxAmount)
        assertNull(saved.expectedCashAfter)
        val row = dao.audit.single()
        assertEquals(AuditAction.REFUND_ISSUED, row.action)
        assertEquals(ReviewStatus.NONE, row.status)
        assertEquals(5L, row.targetId)
        assertEquals(33_000L, row.amount)
        assertEquals(7L, row.bookId)
        assertEquals("wrong order", row.note)
    }

    @Test
    fun theTotalOfRefundsNeverPassesTheSale() = runBlocking {
        val dao = FakeDao()
        assertEquals(IssueRefundResult.SAVED, dao.refund(20_000))
        assertEquals(IssueRefundResult.OVER_MAX, dao.refund(13_001))
        assertEquals(IssueRefundResult.SAVED, dao.refund(13_000))
        assertEquals(IssueRefundResult.NOTHING_LEFT, dao.refund(1))
        assertEquals(33_000L, dao.refunds.sumOf { it.amount })
        assertEquals(30_000L, dao.refunds.sumOf { it.netAmount })
    }

    @Test
    fun goingBelowZeroAsksFirstThenIsFlagged() = runBlocking {
        val dao = FakeDao()
        // expected cash = 100.000 opening: refunding 33.000 is fine, a second book's worth is not
        dao.sale = dao.sale!!.copy(total = 150_000, netAmount = 150_000, taxAmount = 0)
        assertEquals(IssueRefundResult.NEGATIVE_CASH, dao.refund(120_000))
        assertTrue(dao.refunds.isEmpty() && dao.audit.isEmpty())
        assertEquals(IssueRefundResult.SAVED, dao.refund(120_000, accept = true))
        assertEquals(-20_000L, dao.refunds.single().expectedCashAfter)
        assertEquals(AUDIT_NEGATIVE_CASH, dao.audit.single().newValue)
    }

    @Test
    fun earlierRefundsLowerTheExpectedCashForTheNextCheck() = runBlocking {
        val dao = FakeDao()
        dao.sale = dao.sale!!.copy(total = 150_000, netAmount = 150_000, taxAmount = 0)
        assertEquals(IssueRefundResult.SAVED, dao.refund(60_000))
        assertEquals(IssueRefundResult.NEGATIVE_CASH, dao.refund(50_000))   // 40.000 left in the drawer
        assertEquals(IssueRefundResult.SAVED, dao.refund(40_000))
    }
}
