package com.albertsalendah.cafecashier.data.db

import com.albertsalendah.cafecashier.domain.AuditAction
import com.albertsalendah.cafecashier.domain.UserRole
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

// saveSale and cancelOpenSale are plain Kotlin on top of the abstract insert/update/get methods, so
// they are tested here with an in-memory stand-in for those (InMemorySaleWriteDao). Room itself generates the real ones.
class SaleWriteDaoTest {

    private val day = 100L
    private val book = Book(id = 7, labelYear = 2026, labelNumber = 1, openedAt = 0, openedBusinessDate = 1, openingCash = 0)

    private fun dao() = InMemorySaleWriteDao().apply { openBook = book }

    private fun sale(id: Long = 0, status: SaleStatus = SaleStatus.OPEN, total: Long = 0) =
        Sale(id = id, status = status, orderType = OrderType.DINE_IN, createdAt = 1, total = total)

    private fun item(id: Long = 0, name: String = "x", qty: Int = 1, status: SaleItemStatus = SaleItemStatus.ACTIVE) =
        SaleItem(id = id, saleId = 0, productId = 1, productName = name, unitPrice = 1_000, quantity = qty, status = status)

    @Test
    fun aNewSaleIsInsertedWithItsLinesLinkedToIt() = runBlocking {
        val dao = dao()
        val id = dao.saveSale(sale(), listOf(item(name = "a"), item(name = "b")), businessDate = day)
        assertEquals(1L, id)
        val saved = dao.getItems(1)
        assertEquals(listOf("a", "b"), saved.map { it.productName })
        assertTrue(saved.all { it.saleId == 1L })
    }

    @Test
    fun savingAnOpenBillAgainUpdatesInPlaceAndAddsNewLines() = runBlocking {
        val dao = dao()
        dao.saveSale(sale(), listOf(item(name = "a"), item(name = "b")), businessDate = day)
        val existing = dao.getItems(1)
        val changed = listOf(
            existing[0].copy(quantity = 4),
            existing[1].copy(status = SaleItemStatus.CANCELLED),
            item(name = "c")
        )
        val id = dao.saveSale(sale(id = 1, total = 7_000), changed, businessDate = day)
        assertEquals(1L, id)
        assertEquals(1, dao.sales.size)               // no second sale
        assertEquals(7_000L, dao.sales[1L]!!.total)
        val saved = dao.getItems(1)
        assertEquals(3, saved.size)
        assertEquals(4, saved[0].quantity)
        assertEquals(SaleItemStatus.CANCELLED, saved[1].status)
        assertEquals("c", saved[2].productName)
        assertEquals(1L, saved[2].saleId)
    }

    @Test
    fun aSaleThatIsNoLongerOpenIsNotTouched() = runBlocking {
        val dao = dao()
        dao.saveSale(sale(), listOf(item(name = "a")), businessDate = day)
        dao.sales[1L] = dao.sales[1L]!!.copy(status = SaleStatus.PAID, total = 500)
        val before = dao.getItems(1)
        assertNull(dao.saveSale(sale(id = 1, total = 9_999), listOf(before[0].copy(quantity = 9)), businessDate = day))
        assertEquals(500L, dao.sales[1L]!!.total)
        assertEquals(before, dao.getItems(1))
        // an unknown id is refused too
        assertNull(dao.saveSale(sale(id = 42), emptyList(), businessDate = day))
    }

    @Test
    fun payingAnOpenBillTurnsItIntoAPaidSale() = runBlocking {
        val dao = dao()
        dao.saveSale(sale(), listOf(item(name = "a")), businessDate = day)
        val paid = sale(id = 1, status = SaleStatus.PAID, total = 1_000).copy(paidAt = 50, cashReceived = 2_000, changeAmount = 1_000)
        assertEquals(1L, dao.saveSale(paid, dao.getItems(1), businessDate = day))
        assertEquals(SaleStatus.PAID, dao.sales[1L]!!.status)
        // and it cannot be changed afterwards
        assertNull(dao.saveSale(sale(id = 1), emptyList(), businessDate = day))
    }

    @Test
    fun cancellingOnlyWorksOnOpenBillsAndKeepsTheLines() = runBlocking {
        val dao = dao()
        dao.saveSale(sale(total = 3_000), listOf(item(name = "a")), businessDate = day)
        assertTrue(dao.cancelOpenSale(1, "customer left", now = 77, businessDate = day))
        val s = dao.sales[1L]!!
        assertEquals(SaleStatus.CANCELLED, s.status)
        assertEquals("customer left", s.cancelReason)
        assertEquals(77L, s.cancelledAt)
        assertEquals(3_000L, s.total)
        assertEquals(1, dao.getItems(1).size)
        assertFalse(dao.cancelOpenSale(1, "again", now = 78, businessDate = day))    // already cancelled
        assertFalse(dao.cancelOpenSale(99, "none", now = 78, businessDate = day))    // unknown
    }
    // ---- bill numbers (design D2)
    @Test
    fun billNumbersCountUpPerBusinessDateAndRestartOnANewDay() = runBlocking {
        val dao = dao()
        dao.saveSale(sale(), listOf(item()), businessDate = 100)
        dao.saveSale(sale(), listOf(item()), businessDate = 100)
        dao.saveSale(sale(), listOf(item()), businessDate = 101)
        assertEquals(listOf(1, 2, 1), listOf(1L, 2L, 3L).map { dao.sales.getValue(it).billNumber })
        assertEquals(listOf(100L, 100L, 101L), listOf(1L, 2L, 3L).map { dao.sales.getValue(it).businessDate })
    }

    @Test
    fun savingAnOpenBillAgainKeepsItsNumberDateAndCreator() = runBlocking {
        val dao = dao()
        dao.saveSale(sale().copy(createdById = 2, createdByName = "Sari"), listOf(item()), businessDate = 100)
        dao.saveSale(sale(id = 1).copy(createdById = 9, createdByName = "Other"), dao.getItems(1), businessDate = 105)
        val s = dao.sales.getValue(1)
        assertEquals(1, s.billNumber)
        assertEquals(100L, s.businessDate)
        assertEquals(1L, s.createdAt)
        assertEquals("Sari", s.createdByName)
        assertEquals(1, dao.billCounters.getValue(100L))
        assertNull(dao.billCounters[105L])
    }

    // ---- payment needs an open book (Phase 4a) and stamps the day (session 8 fix)
    @Test
    fun aPaidSaleIsStampedWithTheOpenBookAndTheBusinessDate() = runBlocking {
        val dao = dao()
        dao.saveSale(sale(status = SaleStatus.PAID, total = 1_000).copy(paidAt = 5), listOf(item()), businessDate = 100)
        val s = dao.sales.getValue(1)
        assertEquals(7L, s.bookId)
        assertEquals(100L, s.paidBusinessDate)
    }

    @Test
    fun payingWithNoOpenBookSavesNothingAndDoesNotAdvanceTheCounter() = runBlocking {
        val dao = InMemorySaleWriteDao()   // no open book
        var refused = false
        try {
            dao.saveSale(sale(status = SaleStatus.PAID), listOf(item()), businessDate = 100)
        } catch (e: NoOpenBookException) {
            refused = true
        }
        assertTrue(refused)
        assertTrue(dao.sales.isEmpty())
        assertTrue(dao.items.isEmpty())
        assertTrue(dao.billCounters.isEmpty())
    }

    @Test
    fun anUnpaidBillNeverNeedsABook() = runBlocking {
        val dao = InMemorySaleWriteDao()
        assertEquals(1L, dao.saveSale(sale(), listOf(item()), businessDate = 100))
        assertNull(dao.sales.getValue(1).bookId)
        assertNull(dao.sales.getValue(1).paidBusinessDate)
    }

    @Test
    fun aBillSavedOnOneDayAndPaidOnTheNextCountsOnThePaymentDay() = runBlocking {
        val dao = dao()
        dao.saveSale(sale(), listOf(item()), businessDate = 4)
        dao.saveSale(sale(id = 1, status = SaleStatus.PAID, total = 1_000).copy(paidAt = 9), dao.getItems(1), businessDate = 5)
        val s = dao.sales.getValue(1)
        assertEquals(4L, s.businessDate)        // the bill keeps the day it was started
        assertEquals(5L, s.paidBusinessDate)    // the payment day is the day of payment
        assertEquals(1, s.billNumber)
    }

    // ---- cancelling
    @Test
    fun cancellingStampsTheDayAndWritesOneAuditRow() = runBlocking {
        val dao = dao()
        dao.saveSale(sale(total = 3_000), listOf(item()), businessDate = 100)
        assertTrue(dao.cancelOpenSale(1, "left", now = 77, businessDate = 102, by = Actor(2, "Sari"), byRole = UserRole.STAFF))
        assertEquals(102L, dao.sales.getValue(1).cancelledBusinessDate)
        assertEquals(1, dao.audit.size)
        assertEquals(AuditAction.BILL_CANCELLED, dao.audit.single().action)
        assertFalse(dao.cancelOpenSale(1, "again", now = 78, businessDate = 102))
        assertEquals(1, dao.audit.size)         // a failed cancel writes nothing
    }

    // ---- staff discount log (Phase 2)
    @Test
    fun aPaidSaleWithAStaffDiscountWritesOneAuditRowAndAPlainOneNone() = runBlocking {
        val dao = dao()
        val withDiscount = sale(status = SaleStatus.PAID, total = 900).copy(
            paidAt = 5, orderDiscountPercent = 10, orderDiscountName = "Staff", orderDiscountAmount = 100,
            orderDiscountByStaff = true, paidById = 3, paidByName = "Budi"
        )
        dao.saveSale(withDiscount, listOf(item()), businessDate = 100)
        dao.saveSale(sale(status = SaleStatus.PAID, total = 1_000).copy(paidAt = 6), listOf(item()), businessDate = 100)
        assertEquals(1, dao.audit.count { it.action == AuditAction.STAFF_DISCOUNT })
    }

    // ---- add-ons (Phase 7b)
    @Test
    fun addOnRowsAreWrittenForEachLineAndReplacedOnAnUpdate() = runBlocking {
        val dao = dao()
        fun opt(name: String, price: Long) = SaleItemOption(saleItemId = 0, name = name, price = price)
        dao.saveSale(
            sale(), listOf(item(name = "a"), item(name = "b")), businessDate = day,
            options = listOf(listOf(opt("Shot", 5_000), opt("Oat", 3_000)), emptyList())
        )
        val firstId = dao.getItems(1)[0].id
        assertEquals(listOf("Shot", "Oat"), dao.getOptions(1).map { it.name })
        assertTrue(dao.getOptions(1).all { it.saleItemId == firstId })
        // saving again with a different choice replaces the rows of that line
        val existing = dao.getItems(1)
        dao.saveSale(sale(id = 1), existing, businessDate = day, options = listOf(listOf(opt("Shot", 5_000)), emptyList()))
        assertEquals(listOf("Shot"), dao.getOptions(1).map { it.name })
        // a caller without add-ons leaves the rows alone
        dao.saveSale(sale(id = 1), dao.getItems(1), businessDate = day)
        assertEquals(listOf("Shot"), dao.getOptions(1).map { it.name })
    }

    // ---- saved cart (H5): removed in the same transaction as the save
    @Test
    fun theOwnersSavedCartIsRemovedWhenTheSaleIsSaved() = runBlocking {
        val dao = dao()
        dao.saveSale(sale(), listOf(item()), businessDate = day, cartOwnerId = 5)
        assertEquals(listOf(5L), dao.deletedCarts)
        // a refused save (not open any more) keeps the cart
        dao.sales[1L] = dao.sales.getValue(1).copy(status = SaleStatus.PAID)
        assertNull(dao.saveSale(sale(id = 1), emptyList(), businessDate = day, cartOwnerId = 6))
        assertEquals(listOf(5L), dao.deletedCarts)
    }
}
