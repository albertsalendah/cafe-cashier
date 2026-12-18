package com.albertsalendah.cafecashier.domain

import com.albertsalendah.cafecashier.data.db.Actor
import com.albertsalendah.cafecashier.data.db.OrderType
import com.albertsalendah.cafecashier.data.db.PaymentMethod
import com.albertsalendah.cafecashier.data.db.Sale
import com.albertsalendah.cafecashier.data.db.SaleItem
import com.albertsalendah.cafecashier.data.db.SaleItemOption
import com.albertsalendah.cafecashier.data.db.SaleItemStatus
import com.albertsalendah.cafecashier.data.db.SaleStatus
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class SaleBuilderTest {

    private val pricing = PricingSettings(taxPercent = 10, roundingStep = 100)

    private fun draft() = OrderDraft(orderType = OrderType.DINE_IN, tableNumber = " A3 ", customerName = "  ")
        .addProduct(1, 5, "Bakmi", 13_000, 10, categoryName = "Food")
        .addProduct(1, 5, "Bakmi", 13_000, 10, categoryName = "Food")
        .addProduct(2, 6, "Teh", 5_000, 0, categoryName = "Drinks")
        .let { it.updateLine(it.lines[1].id, listOf(DraftAddOn("Es", 1_000), DraftAddOn("Gula")), "less sweet") }

    private fun amounts(d: OrderDraft, discount: AppliedDiscount? = null, p: PricingSettings = pricing) =
        calculateSale(d.toCalcLines(), discount?.percent, d.orderType, p)

    @Test
    fun anOpenBillHasNoPaymentFields() {
        val d = draft()
        val s = buildSale(d, amounts(d), pricing, 3, null, now = 5_000).sale
        assertEquals(0L, s.id)
        assertEquals(SaleStatus.OPEN, s.status)
        assertNull(s.paidAt); assertNull(s.paymentMethod); assertNull(s.cashReceived); assertNull(s.changeAmount)
        assertNull(s.paidById); assertNull(s.paidByName)
        assertEquals(5_000L, s.createdAt)
        assertEquals("A3", s.tableNumber)      // trimmed
        assertNull(s.customerName)             // blank -> null
        assertNull(s.orderDiscountPercent)
        assertEquals(10, s.taxPercent)
        assertEquals(3, s.pricingVersion)
    }

    @Test
    fun aPaidSaleCopiesTheAmountsAndComputesTheChange() {
        val d = draft()
        val discount = AppliedDiscount("Staff meal", 10)
        val a = amounts(d, discount)
        val s = buildSale(d, a, pricing, 1, discount, now = 9_000, cashReceived = 100_000).sale
        assertEquals(SaleStatus.PAID, s.status)
        assertEquals(9_000L, s.paidAt)
        assertEquals(PaymentMethod.CASH, s.paymentMethod)
        assertEquals(100_000L, s.cashReceived)
        assertEquals(100_000L - a.total, s.changeAmount)
        assertEquals(10, s.orderDiscountPercent)
        assertEquals("Staff meal", s.orderDiscountName)
        assertEquals(a.orderDiscountAmount, s.orderDiscountAmount)
        assertEquals(a.subtotal, s.subtotal)
        assertEquals(a.productDiscountTotal, s.productDiscountTotal)
        assertEquals(a.netAmount, s.netAmount)
        assertEquals(a.taxAmount, s.taxAmount)
        assertEquals(a.serviceTaxAmount, s.serviceTaxAmount)
        assertEquals(a.serviceAmount, s.serviceAmount)
        assertEquals(a.rounding, s.rounding)
        assertEquals(a.total, s.total)
        // the stored amounts reconcile (design D1)
        assertEquals(s.total, s.netAmount + s.taxAmount + s.serviceAmount + s.rounding)
        assertEquals(s.netAmount + s.taxAmount - s.serviceTaxAmount, s.subtotal - s.productDiscountTotal - s.orderDiscountAmount + s.taxAmount)
    }

    @Test
    fun theSaleKeepsTheSettingsItWasPricedWith() {
        val d = draft()
        val p = PricingSettings(taxPercent = 11, pricesIncludeTax = true, servicePercent = 5, roundingStep = 500)
        val s = buildSale(d, amounts(d, p = p), p, 7, null, now = 1).sale
        assertEquals(11, s.taxPercent)
        assertTrue(s.pricesIncludeTax)
        assertEquals(5, s.servicePercent)
        assertEquals(7, s.pricingVersion)
    }

    @Test
    fun takeawayNeverKeepsATableNumberOrAServicePercent() {
        val d = draft().copy(orderType = OrderType.TAKEAWAY)
        val p = pricing.copy(servicePercent = 5)
        val s = buildSale(d, amounts(d, p = p), p, 1, null, 1).sale
        assertNull(s.tableNumber)
        assertEquals(0, s.servicePercent)
        assertEquals(0L, s.serviceAmount)
    }

    @Test
    fun billNumberAndBusinessDateAreCopiedFromTheDraft() {
        val d = draft().copy(billNumber = 17, businessDate = 20_800)
        val s = buildSale(d, amounts(d), pricing, 1, null, 1).sale
        assertEquals(17, s.billNumber)
        assertEquals(20_800L, s.businessDate)
        // a new order has none yet: the DAO gives them on the first insert
        val fresh = buildSale(draft(), amounts(draft()), pricing, 1, null, 1).sale
        assertEquals(0, fresh.billNumber)
    }

    @Test
    fun whoCreatedAndWhoPaidAreStampedFromTheActor() {
        val d = draft()
        val budi = Actor(3, "Budi")
        val open = buildSale(d, amounts(d), pricing, 1, null, 1, by = budi).sale
        assertEquals(3L, open.createdById); assertEquals("Budi", open.createdByName)
        assertNull(open.paidById)
        val paid = buildSale(d, amounts(d), pricing, 1, null, 2, cashReceived = 100_000, by = budi).sale
        assertEquals(3L, paid.paidById); assertEquals("Budi", paid.paidByName)
    }

    @Test
    fun theStaffFlagOnlyCountsWithAnActualDiscount() {
        val d = draft()
        val discount = AppliedDiscount("Happy hour", 10)
        assertTrue(buildSale(d, amounts(d, discount), pricing, 1, discount, 1, discountByStaff = true).sale.orderDiscountByStaff)
        assertFalse(buildSale(d, amounts(d, discount), pricing, 1, discount, 1, discountByStaff = false).sale.orderDiscountByStaff)
        assertFalse(buildSale(d, amounts(d), pricing, 1, null, 1, discountByStaff = true).sale.orderDiscountByStaff)
    }

    @Test
    fun linesAreSavedWithTheirSnapshotAddOnsAndStatus() {
        val d = draft()
        val items = buildSale(d, amounts(d), pricing, 1, null, 1).items
        assertEquals(2, items.size)
        assertEquals("Bakmi", items[0].productName)
        assertEquals("Food", items[0].categoryName)
        assertEquals(2, items[0].quantity)
        assertEquals(10, items[0].discountPercent)
        assertEquals("", items[0].addOns)
        assertEquals("Es, Gula", items[1].addOns)
        assertEquals("less sweet", items[1].note)
        assertTrue(items.all { it.status == SaleItemStatus.ACTIVE && it.id == 0L })
    }

    @Test
    fun addOnsBecomeOptionRowsParallelToTheLinesWithTheirPrices() {
        val d = draft()
        val options = buildSale(d, amounts(d), pricing, 1, null, 1).options
        assertEquals(2, options.size)
        assertTrue(options[0].isEmpty())
        assertEquals(listOf("Es" to 1_000L, "Gula" to 0L), options[1].map { it.name to it.price })
    }

    @Test
    fun existingBillKeepsItsIdsAndCreationTimeAndCancelledLinesStayCancelled() {
        val sale = Sale(id = 9, orderType = OrderType.TAKEAWAY, createdAt = 111)
        val saved = listOf(
            SaleItem(id = 70, saleId = 9, productId = 1, productName = "A", unitPrice = 1_000, quantity = 1),
            SaleItem(id = 71, saleId = 9, productId = 2, productName = "B", unitPrice = 2_000, quantity = 1)
        )
        var d = draftFromSale(sale, saved, mapOf(1L to 5L, 2L to 6L))
        d = d.removeLine(d.lines[1].id).addProduct(3, 7, "C", 3_000, 0)
        val none = PricingSettings()
        val built = buildSale(d, amounts(d, p = none), none, 1, null, now = 99_999)
        assertEquals(9L, built.sale.id)
        assertEquals(111L, built.sale.createdAt)
        assertEquals(listOf(70L, 71L, 0L), built.items.map { it.id })
        assertEquals(
            listOf(SaleItemStatus.ACTIVE, SaleItemStatus.CANCELLED, SaleItemStatus.ACTIVE),
            built.items.map { it.status }
        )
        assertEquals(4_000L, built.sale.total)
    }

    @Test
    fun savedAddOnRowsComeBackWithTheirPricesWhenABillIsReopened() {
        val sale = Sale(id = 4, orderType = OrderType.DINE_IN, createdAt = 1)
        val item = SaleItem(id = 8, saleId = 4, productId = 1, productName = "Kopi", unitPrice = 15_000, quantity = 1, addOns = "Shot, Oat")
        val rows = mapOf(8L to listOf(
            SaleItemOption(id = 1, saleItemId = 8, name = "Shot", price = 5_000),
            SaleItemOption(id = 2, saleItemId = 8, name = "Oat", price = 3_000)
        ))
        val d = draftFromSale(sale, listOf(item), mapOf(1L to 5L), rows)
        assertEquals(listOf(DraftAddOn("Shot", 5_000), DraftAddOn("Oat", 3_000)), d.lines[0].addOns)
        // 15.000 + 8.000 add-ons
        assertEquals(23_000L, calculateSale(d.toCalcLines(), null, OrderType.DINE_IN, PricingSettings()).total)
    }

    @Test
    fun draftFromSaleRestoresEverythingForEditing() {
        val sale = Sale(
            id = 4, orderType = OrderType.DINE_IN, tableNumber = "T2", customerName = "Budi", createdAt = 321
        )
        val items = listOf(
            SaleItem(
                id = 8, saleId = 4, productId = 1, productName = "Kopi", unitPrice = 15_000,
                discountPercent = 20, quantity = 3, addOns = "Es, Susu", note = "tanpa gula"
            ),
            SaleItem(
                id = 9, saleId = 4, productId = 2, productName = "Roti", unitPrice = 8_000, quantity = 1,
                status = SaleItemStatus.CANCELLED
            )
        )
        val d = draftFromSale(sale, items, mapOf(1L to 5L))
        assertEquals(4L, d.saleId)
        assertEquals(321L, d.createdAt)
        assertEquals("T2", d.tableNumber)
        assertEquals("Budi", d.customerName)
        assertEquals(3L, d.nextLineId)
        val kopi = d.lines[0]
        assertEquals(8L, kopi.itemId)
        assertEquals(5L, kopi.categoryId)
        assertEquals(listOf(DraftAddOn("Es"), DraftAddOn("Susu")), kopi.addOns)
        assertEquals("tanpa gula", kopi.note)
        assertEquals(20, kopi.discountPercent)
        assertFalse(kopi.cancelled)
        assertTrue(d.lines[1].cancelled)
        assertEquals(0L, d.lines[1].categoryId)   // unknown product -> no add-on options
        assertEquals(emptyList<DraftAddOn>(), d.lines[1].addOns)
        assertEquals(3, d.itemCount)
        // unchanged right after opening
        assertTrue(d.sameContentAs(d.copy()))
    }

    @Test
    fun quickCashStartsWithTheExactTotalThenRoundNotes() {
        assertEquals(listOf(23_000L, 25_000L, 30_000L, 40_000L, 50_000L), quickCashAmounts(23_000))
        assertEquals(listOf(50_000L, 60_000L, 100_000L), quickCashAmounts(50_000))
        assertEquals(listOf(100_000L), quickCashAmounts(100_000))      // already a round note
        assertEquals(listOf(32_400L, 35_000L, 40_000L, 50_000L, 100_000L), quickCashAmounts(32_400))
        assertTrue(quickCashAmounts(0).isEmpty())
        assertEquals(listOf(23_000L, 25_000L), quickCashAmounts(23_000, max = 2))
    }
}
