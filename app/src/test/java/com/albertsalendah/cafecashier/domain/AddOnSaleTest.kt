package com.albertsalendah.cafecashier.domain

import com.albertsalendah.cafecashier.data.db.OrderType
import com.albertsalendah.cafecashier.data.db.Sale
import com.albertsalendah.cafecashier.data.db.SaleItem
import com.albertsalendah.cafecashier.data.db.SaleItemOption
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

// Priced add-ons on a sale (#13): the option rows written next to the lines, and the amounts they feed.
class AddOnSaleTest {

    private val pricing = PricingSettings()

    private fun draft(): OrderDraft {
        val d = OrderDraft(orderType = OrderType.DINE_IN)
            .addProduct(1, 5, "Latte", 20_000, 50)
            .addProduct(2, 6, "Tea", 5_000, 0)
        return d.updateLine(d.lines[0].id, listOf(DraftAddOn("Shot", 3_000), DraftAddOn("Ice")), null)
            .changeQuantity(d.lines[0].id, 1)
    }

    private fun amounts(d: OrderDraft) = calculateSale(d.toCalcLines(), null, OrderType.DINE_IN, pricing)

    @Test
    fun addOnsAreSavedAsOptionRowsParallelToTheLinesAndAsDisplayText() {
        val d = draft()
        val built = buildSale(d, amounts(d), pricing, 1, null, now = 1)
        assertEquals(2, built.options.size)
        assertEquals(listOf("Shot" to 3_000L, "Ice" to 0L), built.options[0].map { it.name to it.price })
        assertTrue(built.options[1].isEmpty())
        assertEquals("Shot, Ice", built.items[0].addOns)
    }

    @Test
    fun addOnsAreAddedPerUnitAndNotDiscounted() {
        val d = draft()   // 2 x Latte 20.000 at 50% = 20.000, plus 2 x 3.000 add-ons; Tea 5.000
        val a = amounts(d)
        assertEquals(2 * (20_000L + 3_000L) + 5_000L, a.subtotal)
        assertEquals(20_000L, a.productDiscountTotal)
        assertEquals(31_000L, a.total)
    }

    @Test
    fun draftFromSaleReadsTheOptionRowsAndFallsBackToTheTextAtPriceZero() {
        val sale = Sale(id = 4, orderType = OrderType.DINE_IN, createdAt = 1)
        val items = listOf(
            SaleItem(id = 8, saleId = 4, productId = 1, productName = "Latte", unitPrice = 20_000, quantity = 1, addOns = "Shot, Oat"),
            SaleItem(id = 9, saleId = 4, productId = 2, productName = "Tea", unitPrice = 8_000, quantity = 1, addOns = "Ice")
        )
        val options = mapOf(
            8L to listOf(
                SaleItemOption(saleItemId = 8, name = "Shot", price = 3_000),
                SaleItemOption(saleItemId = 8, name = "Oat", price = 2_000)
            )
        )
        val d = draftFromSale(sale, items, mapOf(1L to 5L, 2L to 6L), options)
        assertEquals(listOf(DraftAddOn("Shot", 3_000), DraftAddOn("Oat", 2_000)), d.lines[0].addOns)
        assertEquals(listOf(DraftAddOn("Ice", 0)), d.lines[1].addOns)
    }
}
