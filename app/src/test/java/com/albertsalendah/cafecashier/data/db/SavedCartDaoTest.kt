package com.albertsalendah.cafecashier.data.db

import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.emptyFlow
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import kotlinx.coroutines.runBlocking
import org.junit.Test

// replaceCart and loadFor are plain Kotlin on top of the abstract queries, so they are tested with an
// in-memory stand-in (the foreign key cascade is imitated by deleteCart).
class SavedCartDaoTest {

    private class FakeDao : SavedCartDao() {
        val carts = mutableMapOf<Long, SavedCart>()
        val lines = mutableListOf<SavedCartLine>()
        var sale: Sale? = null
        var saleItems = emptyList<SaleItem>()
        private var nextId = 1L

        val audit = mutableListOf<AuditEntry>()
        override fun observeCarts(): Flow<List<SavedCart>> = emptyFlow()
        override fun observeLines(): Flow<List<SavedCartLine>> = emptyFlow()
        override suspend fun getAllCarts() = carts.values.toList()
        override suspend fun getAllLines() = lines.toList()
        override suspend fun insertAudit(entry: AuditEntry): Long {
            audit += entry
            return audit.size.toLong()
        }
        override suspend fun getCart(userId: Long) = carts[userId]
        override suspend fun getLines(userId: Long) = lines.filter { it.userId == userId }.sortedBy { it.id }
        override suspend fun getSale(id: Long) = sale?.takeIf { it.id == id }
        override suspend fun getItems(saleId: Long) = saleItems.filter { it.saleId == saleId }
        override suspend fun getOptions(saleId: Long): List<SaleItemOption> = emptyList()
        override suspend fun insertCart(cart: SavedCart) {
            check(cart.userId !in carts) { "unique constraint" }
            carts[cart.userId] = cart
        }
        override suspend fun insertLines(lines: List<SavedCartLine>) {
            for (l in lines) {
                check(l.userId in carts) { "foreign key" }
                this.lines += l.copy(id = nextId++)
            }
        }
        override suspend fun deleteCart(userId: Long) {
            carts.remove(userId)
            lines.removeAll { it.userId == userId }
        }
    }

    private fun cart(userId: Long, saleId: Long? = null) =
        SavedCart(userId = userId, orderType = OrderType.DINE_IN, saleId = saleId, updatedAt = 1)

    private fun line(userId: Long, lineId: Long, name: String = "Latte") = SavedCartLine(
        userId = userId, lineId = lineId, productId = 10, categoryId = 2, productName = name, unitPrice = 25_000,
        discountPercent = 0, quantity = 1
    )

    @Test
    fun savingAgainReplacesTheOldCartAndLines() = runBlocking {
        val dao = FakeDao()
        dao.replaceCart(cart(1), listOf(line(1, 1), line(1, 2)))
        dao.replaceCart(cart(1).copy(tableNumber = "B1"), listOf(line(1, 1, "Mocha")))
        val stored = dao.loadFor(1)!!
        assertEquals("B1", stored.cart.tableNumber)
        assertEquals(listOf("Mocha"), stored.lines.map { it.productName })
    }

    @Test
    fun eachPersonHasTheirOwnCart() = runBlocking {
        val dao = FakeDao()
        dao.replaceCart(cart(1), listOf(line(1, 1)))
        dao.replaceCart(cart(2), listOf(line(2, 1, "Tea")))
        dao.deleteCart(1)
        assertNull(dao.loadFor(1))
        assertEquals(listOf("Tea"), dao.loadFor(2)!!.lines.map { it.productName })
    }

    @Test
    fun anOpenedBillIsLoadedWithItsLines() = runBlocking {
        val dao = FakeDao()
        dao.sale = Sale(orderType = OrderType.DINE_IN, createdAt = 0, id = 9, status = SaleStatus.OPEN)
        dao.saleItems = listOf(SaleItem(id = 5, saleId = 9, productId = 10, productName = "Latte", unitPrice = 25_000, quantity = 1))
        dao.replaceCart(cart(1, saleId = 9), listOf(line(1, 1)))
        val stored = dao.loadFor(1)!!
        assertEquals(9L, stored.sale?.id)
        assertEquals(1, stored.items.size)
    }

    @Test
    fun aNewOrderLoadsWithoutABill() = runBlocking {
        val dao = FakeDao()
        dao.replaceCart(cart(1), emptyList())
        val stored = dao.loadFor(1)!!
        assertNull(stored.sale)
        assertTrue(stored.items.isEmpty())
    }

    @Test
    fun discardingRemovesTheCartAndLogsItInOneGo() = runBlocking {
        val dao = FakeDao()
        dao.replaceCart(cart(1), listOf(line(1, 1)))
        dao.replaceCart(cart(2), listOf(line(2, 1)))
        dao.discardCart(1, AuditEntry(at = 5, action = "CART_DISCARDED"))
        assertNull(dao.loadFor(1))
        assertEquals(1, dao.loadFor(2)!!.lines.size)
        assertEquals(1, dao.audit.size)
    }

    @Test
    fun discardingStillLogsWhenTheCartWasNeverWritten() = runBlocking {
        val dao = FakeDao()
        dao.discardCart(3, AuditEntry(at = 5, action = "CART_DISCARDED"))
        assertEquals(1, dao.audit.size)
    }
}
