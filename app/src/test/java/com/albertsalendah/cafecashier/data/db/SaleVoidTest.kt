package com.albertsalendah.cafecashier.data.db

import com.albertsalendah.cafecashier.domain.AuditAction
import com.albertsalendah.cafecashier.domain.UserRole
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

// voidPaidSale is plain Kotlin on top of the abstract get/update methods, so it is tested with an
// in-memory stand-in for those (InMemorySaleWriteDao, shared with SaleWriteDaoTest).
class SaleVoidTest {

    private val openBook = Book(id = 7, labelYear = 2026, labelNumber = 1, openedAt = 0, openedBusinessDate = 1, openingCash = 0)

    private fun dao(vararg sales: Sale, book: Book? = openBook) = InMemorySaleWriteDao().apply {
        this.openBook = book
        sales.forEach { this.sales[it.id] = it }
    }

    private fun sale(id: Long, status: SaleStatus, bookId: Long? = openBook.id) = Sale(
        id = id, status = status, orderType = OrderType.DINE_IN, createdAt = 1_000, bookId = bookId,
        paidAt = if (status == SaleStatus.OPEN) null else 2_000,
        paymentMethod = if (status == SaleStatus.OPEN) null else PaymentMethod.CASH,
        cashReceived = 50_000, changeAmount = 5_000, subtotal = 45_000, total = 45_000
    )

    @Test
    fun voidingAPaidSaleCancelsItAndKeepsItsPaymentDetails() = runBlocking {
        val dao = dao(sale(1, SaleStatus.PAID))
        assertTrue(dao.voidPaidSale(1, "Customer returned it", now = 9_000))
        val voided = dao.sales.getValue(1)
        assertEquals(SaleStatus.CANCELLED, voided.status)
        assertEquals("Customer returned it", voided.cancelReason)
        assertEquals(9_000L, voided.cancelledAt)
        assertEquals(2_000L, voided.paidAt)
        assertEquals(PaymentMethod.CASH, voided.paymentMethod)
        assertEquals(45_000L, voided.total)
        assertEquals(50_000L, voided.cashReceived)
    }

    @Test
    fun voidingTwiceChangesNothingTheSecondTime() = runBlocking {
        val dao = dao(sale(1, SaleStatus.PAID))
        assertTrue(dao.voidPaidSale(1, "first", now = 9_000))
        assertFalse(dao.voidPaidSale(1, "second", now = 99_000))
        assertEquals("first", dao.sales.getValue(1).cancelReason)
        assertEquals(9_000L, dao.sales.getValue(1).cancelledAt)
    }

    @Test
    fun anOpenBillCannotBeVoided() = runBlocking {
        val dao = dao(sale(1, SaleStatus.OPEN))
        assertFalse(dao.voidPaidSale(1, "x", now = 9_000))
        assertEquals(SaleStatus.OPEN, dao.sales.getValue(1).status)
        assertNull(dao.sales.getValue(1).cancelReason)
    }

    // Findings Q43: a paid sale can be voided only while its own book is open.
    @Test
    fun aSaleOfAClosedBookCannotBeVoided() = runBlocking {
        val dao = dao(sale(1, SaleStatus.PAID), book = openBook.copy(id = 8))   // another book is open now
        assertFalse(dao.voidPaidSale(1, "x", now = 9_000))
        assertEquals(SaleStatus.PAID, dao.sales.getValue(1).status)
    }

    @Test
    fun withNoOpenBookNothingCanBeVoided() = runBlocking {
        val dao = dao(sale(1, SaleStatus.PAID), book = null)
        assertFalse(dao.voidPaidSale(1, "x", now = 9_000))
    }

    @Test
    fun aSaleFromBeforeBooksCannotBeVoided() = runBlocking {
        val dao = dao(sale(1, SaleStatus.PAID, bookId = null))
        assertFalse(dao.voidPaidSale(1, "x", now = 9_000))
    }

    @Test
    fun aSaleWithARefundCannotBeVoided() = runBlocking {
        val dao = dao(sale(1, SaleStatus.PAID)).apply { refundCounts[1] = 1 }
        assertFalse(dao.voidPaidSale(1, "x", now = 9_000))
        assertEquals(SaleStatus.PAID, dao.sales.getValue(1).status)
    }

    @Test
    fun voidingWritesOneAuditRowWithTheTotal() = runBlocking {
        val dao = dao(sale(1, SaleStatus.PAID))
        assertTrue(dao.voidPaidSale(1, "wrong", now = 9_000, by = Actor(1, "Richard"), byRole = UserRole.ADMIN))
        assertEquals(1, dao.audit.size)
        assertEquals(AuditAction.SALE_VOIDED, dao.audit.single().action)
        assertEquals(45_000L, dao.audit.single().amount)
    }

    @Test
    fun aMissingSaleReturnsFalse() = runBlocking {
        assertFalse(dao().voidPaidSale(42, "x", now = 1))
    }
}
