package com.albertsalendah.cafecashier.data.db

import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

// Who cancelled or voided a sale is saved with it (the shared InMemorySaleWriteDao stands in for the queries).
class SaleStampTest {

    private val sari = Actor(2, "Sari")
    private val book = Book(id = 7, labelYear = 2026, labelNumber = 1, openedAt = 0, openedBusinessDate = 1, openingCash = 0)
    private val day = 100L

    private fun sale(status: SaleStatus) = Sale(
        id = 1, status = status, orderType = OrderType.DINE_IN, createdAt = 1_000,
        bookId = if (status == SaleStatus.PAID) book.id else null,
        paidAt = if (status == SaleStatus.PAID) 2_000 else null,
        createdById = 2, createdByName = "Sari",
        paidById = if (status == SaleStatus.PAID) 3 else null,
        paidByName = if (status == SaleStatus.PAID) "Budi" else null
    )

    @Test
    fun cancellingAnOpenBillRecordsWhoDidIt() = runBlocking {
        val dao = InMemorySaleWriteDao().apply { sales[1] = sale(SaleStatus.OPEN) }
        assertTrue(dao.cancelOpenSale(1, "left", now = 5, businessDate = day, by = sari))
        val s = dao.sales.getValue(1)
        assertEquals(2L, s.cancelledById)
        assertEquals("Sari", s.cancelledByName)
        assertEquals("Sari", s.createdByName) // the creator is untouched
    }

    @Test
    fun voidingAPaidSaleRecordsWhoDidItAndKeepsWhoCreatedAndPaid() = runBlocking {
        val dao = InMemorySaleWriteDao().apply { openBook = book; sales[1] = sale(SaleStatus.PAID) }
        assertTrue(dao.voidPaidSale(1, "wrong", now = 9, by = Actor(1, "Richard")))
        val s = dao.sales.getValue(1)
        assertEquals(1L, s.cancelledById)
        assertEquals("Richard", s.cancelledByName)
        assertEquals("Sari", s.createdByName)
        assertEquals("Budi", s.paidByName)
        assertEquals(3L, s.paidById)
    }

    @Test
    fun withoutAnActorNobodyIsRecorded() = runBlocking {
        val dao = InMemorySaleWriteDao().apply { sales[1] = Sale(id = 1, orderType = OrderType.DINE_IN, createdAt = 1) }
        assertTrue(dao.cancelOpenSale(1, "x", now = 5, businessDate = day))
        assertNull(dao.sales.getValue(1).cancelledById)
        assertNull(dao.sales.getValue(1).cancelledByName)
    }
}
