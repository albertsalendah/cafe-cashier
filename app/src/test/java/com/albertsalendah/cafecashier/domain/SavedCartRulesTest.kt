package com.albertsalendah.cafecashier.domain

import com.albertsalendah.cafecashier.data.db.AppUser
import com.albertsalendah.cafecashier.data.db.AuditEntry
import com.albertsalendah.cafecashier.data.db.OrderType
import com.albertsalendah.cafecashier.data.db.ReviewStatus
import com.albertsalendah.cafecashier.data.db.Sale
import com.albertsalendah.cafecashier.data.db.SaleItem
import com.albertsalendah.cafecashier.data.db.SaleStatus
import com.albertsalendah.cafecashier.data.db.StoredCart
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class SavedCartRulesTest {

    private fun draft() = OrderDraft(
        orderType = OrderType.TAKEAWAY, tableNumber = "A3", customerName = "Budi", nextLineId = 3,
        lines = listOf(
            DraftLine(id = 1, productId = 10, categoryId = 2, categoryName = "Coffee", productName = "Latte",
                unitPrice = 25_000, discountPercent = 10, quantity = 2, addOns = listOf(DraftAddOn("Oat milk", 2_000), DraftAddOn("Extra shot", 3_000)), note = "less ice"),
            DraftLine(id = 2, productId = 11, categoryId = 3, productName = "Toast", unitPrice = 15_000, discountPercent = 0, quantity = 1)
        )
    )

    private fun stored(d: OrderDraft, sale: Sale? = null, items: List<SaleItem> = emptyList()) = StoredCart(
        cart = d.toSavedCart(userId = 4, now = 500), lines = d.toSavedCartLines(4).mapIndexed { i, l -> l.copy(id = i + 1L) },
        sale = sale, items = items
    )

    @Test
    fun aNewOrderComesBackExactlyAsItWas() {
        val d = draft()
        val restored = restoreCart(stored(d))!!
        assertEquals(d, restored.draft)
        assertNull(restored.baseline)
    }

    @Test
    fun addOnsSurviveTheRoundTrip() {
        val line = restoreCart(stored(draft()))!!.draft.lines[0]
        assertEquals(listOf(DraftAddOn("Oat milk", 2_000), DraftAddOn("Extra shot", 3_000)), line.addOns)
        assertTrue(restoreCart(stored(draft()))!!.draft.lines[1].addOns.isEmpty())
    }

    @Test
    fun addOnTextRoundTripsWithPricesAndOldPlainTextReadsAsFree() {
        val list = listOf(DraftAddOn("Oat, milk", 2_000), DraftAddOn("\"Shot\"", 0))
        assertEquals(list, decodeAddOns(encodeAddOns(list)))
        assertEquals("", encodeAddOns(emptyList()))
        assertEquals(emptyList<DraftAddOn>(), decodeAddOns(""))
        assertEquals(listOf(DraftAddOn("Oat milk"), DraftAddOn("Extra shot")), decodeAddOns("Oat milk, Extra shot"))
        assertEquals(emptyList<DraftAddOn>(), decodeAddOns("[broken"))
    }

    @Test
    fun theSavedRowsCarryTheOwner() {
        val d = draft()
        assertEquals(4L, d.toSavedCart(4, 500).userId)
        assertEquals(listOf(4L, 4L), d.toSavedCartLines(4).map { it.userId })
        assertEquals(d.lines[0].addOns, decodeAddOns(d.toSavedCartLines(4)[0].addOns))
    }

    @Test
    fun onlyRealWorkIsWorthSaving() {
        assertFalse(worthSaving(OrderDraft(), null))                         // empty order
        assertTrue(worthSaving(draft(), null))                               // new order with lines
        val bill = draft().copy(saleId = 9, billNumber = 3)
        assertFalse(worthSaving(bill, bill))                                 // opened bill, untouched
        assertTrue(worthSaving(bill.changeQuantity(1, 1), bill))             // opened bill, edited
    }

    @Test
    fun anOpenedBillComesBackWhileItIsStillOpen() {
        val sale = Sale(
            orderType = OrderType.TAKEAWAY, createdAt = 50, id = 9, status = SaleStatus.OPEN, billNumber = 3,
            businessDate = 12, tableNumber = "A3", customerName = "Budi"
        )
        val items = listOf(
            SaleItem(id = 21, saleId = 9, productId = 10, productName = "Latte", categoryName = "Coffee", unitPrice = 25_000,
                discountPercent = 10, quantity = 2, addOns = "Oat milk, Extra shot", note = "less ice"),
            SaleItem(id = 22, saleId = 9, productId = 11, productName = "Toast", unitPrice = 15_000, quantity = 1)
        )
        val opened = draftFromSale(sale, items, mapOf(10L to 2L, 11L to 3L))
        val edited = opened.changeQuantity(1, 1)
        val restored = restoreCart(stored(edited, sale, items))
        assertNotNull(restored)
        assertEquals(9L, restored!!.draft.saleId)
        assertEquals(3, restored.draft.billNumber)
        assertEquals(opened, restored.baseline)
        assertEquals(3, restored.draft.lines[0].quantity)
        assertTrue(worthSaving(restored.draft, restored.baseline))
    }

    @Test
    fun aBillThatIsNoLongerOpenDropsTheCart() {
        val paid = Sale(orderType = OrderType.DINE_IN, createdAt = 50, id = 9, status = SaleStatus.PAID)
        val bill = draft().copy(saleId = 9)
        assertNull(restoreCart(stored(bill, paid)))
        assertNull(restoreCart(stored(bill, null)))       // the bill is gone
    }

    // ---- waiting carts list ----

    private fun users() = listOf(
        AppUser(id = 1, name = "Ana", pinHash = "", pinSalt = "", role = UserRole.ADMIN, createdAt = 0),
        AppUser(id = 4, name = "Sari", pinHash = "", pinSalt = "", role = UserRole.STAFF, createdAt = 0),
        AppUser(id = 5, name = "Budi", pinHash = "", pinSalt = "", role = UserRole.STAFF, createdAt = 0)
    )

    @Test
    fun theWaitingListCountsItemsAndTheTotal() {
        val d = draft()
        val cart = d.toSavedCart(4, now = 500)
        val rows = waitingCarts(listOf(cart), d.toSavedCartLines(4), users(), PricingSettings())
        assertEquals(1, rows.size)
        val row = rows[0]
        assertEquals("Sari", row.ownerName)
        assertEquals(3, row.itemCount)                       // 2 lattes + 1 toast
        assertEquals(calculateSale(d.toCalcLines(), null, d.orderType, PricingSettings()).total, row.total)
        assertFalse(row.editsBill)
    }

    @Test
    fun theSignedInPersonsOwnCartIsLeftOut() {
        val d = draft()
        val carts = listOf(d.toSavedCart(4, 500), d.toSavedCart(5, 900))
        val lines = d.toSavedCartLines(4) + d.toSavedCartLines(5)
        val rows = waitingCarts(carts, lines, users(), PricingSettings(), excludeUserId = 4)
        assertEquals(listOf(5L), rows.map { it.userId })
        assertEquals(listOf(5L, 4L), waitingCarts(carts, lines, users(), PricingSettings()).map { it.userId })  // newest first
    }

    @Test
    fun cancelledLinesAreNotCountedAndAnEditedBillIsMarked() {
        val d = draft().let { it.copy(saleId = 9, lines = it.lines.mapIndexed { i, l -> if (i == 1) l.copy(cancelled = true) else l }) }
        val rows = waitingCarts(listOf(d.toSavedCart(4, 1)), d.toSavedCartLines(4), users(), PricingSettings())
        assertEquals(2, rows[0].itemCount)
        assertTrue(rows[0].editsBill)
    }

    @Test
    fun anUnknownOwnerHasNoName() {
        val d = draft()
        val rows = waitingCarts(listOf(d.toSavedCart(77, 1)), d.toSavedCartLines(77), users(), PricingSettings())
        assertEquals("", rows[0].ownerName)
    }

    // ---- the discard log row ----

    @Test
    fun anAdminDiscardingIsJustLogged() {
        val e = cartDiscardedEntry(10, AuditWho(1, "Ana", UserRole.ADMIN), ownerId = 4, itemCount = 3, total = 45_000)
        assertEquals(AuditAction.CART_DISCARDED, e.action)
        assertEquals(AuditTarget.USER, e.targetType)
        assertEquals(4L, e.targetId)
        assertEquals("3", e.newValue)
        assertEquals(45_000L, e.amount)
        assertEquals(ReviewStatus.NONE, e.status)
    }

    @Test
    fun staffThrowingAwayTheirOwnCartIsJustLogged() {
        val e = cartDiscardedEntry(10, AuditWho(4, "Sari", UserRole.STAFF), ownerId = 4, itemCount = 1, total = 10)
        assertEquals(ReviewStatus.NONE, e.status)
    }

    @Test
    fun staffThrowingAwaySomeoneElsesCartWaitsForReview() {
        val e = cartDiscardedEntry(10, AuditWho(5, "Budi", UserRole.STAFF), ownerId = 4, itemCount = 1, total = 10)
        assertEquals(ReviewStatus.PENDING, e.status)
    }
}
