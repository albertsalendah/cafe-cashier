package com.albertsalendah.cafecashier.domain

import com.albertsalendah.cafecashier.data.db.OrderType
import com.albertsalendah.cafecashier.data.db.Refund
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

class ReceiptTest {

    private val money: (Long) -> String = { "Rp$it" }
    private val time: (Long) -> String = { "T$it" }

    private val labels = ReceiptLabels(
        amounts = AmountLabels(
            subtotal = "Subtotal", productDiscounts = "Product discounts", orderDiscount = "Order discount",
            taxOnService = "Tax on service", rounding = "Rounding",
            service = { "Service($it%)" }, tax = { "Tax($it%)" }, taxIncluded = { "Tax included: $it" }
        ),
        total = "Total", cashReceived = "Cash", change = "Change",
        copyStamp = "COPY", voidStamp = "VOID", refundStamp = "REFUND",
        refundTotal = "Refunded", refundAmount = "Amount",
        table = { "Table $it" }, cashier = { "Cashier $it" },
        refundOf = { "Refund of $it" }, refundedBy = { "By $it" }, discountOff = { "$it% off" }
    )

    private val header = ReceiptHeader("Cafe Satu", "Jl. Mawar 1\n\nMakassar", "Thank you\nSee you", logoName = "logo.png")

    private fun sale(
        status: SaleStatus = SaleStatus.PAID, tax: Long = 0, service: Long = 0, includes: Boolean = false,
        rounding: Long = 0, total: Long = 46_000, subtotal: Long = 46_000
    ) = Sale(
        id = 5, orderType = OrderType.DINE_IN, createdAt = 10, paidAt = 20, status = status, tableNumber = "A3",
        paidByName = "Sari", billNumber = 17, businessDate = 20_800, bookId = 3,
        subtotal = subtotal, netAmount = subtotal, taxAmount = tax, serviceAmount = service,
        pricesIncludeTax = includes, rounding = rounding, total = total, cashReceived = 50_000, changeAmount = 4_000
    )

    private val items = listOf(
        SaleItem(id = 1, saleId = 5, productId = 1, productName = "Latte", unitPrice = 20_000, quantity = 2, discountPercent = 10, note = "hot"),
        SaleItem(id = 2, saleId = 5, productId = 2, productName = "Tea", unitPrice = 6_000, quantity = 1, status = SaleItemStatus.CANCELLED),
        SaleItem(id = 3, saleId = 5, productId = 3, productName = "Cake", unitPrice = 3_000, quantity = 2, addOns = "Cream, Berry")
    )
    private val options = listOf(SaleItemOption(saleItemId = 1, name = "Shot", price = 3_000))

    private fun build(flags: ReceiptFlags = ReceiptFlags(), s: Sale = sale()) =
        buildReceipt(s, items, options, header, "Bill #17 · 17 Dec", "Dine in", flags, labels, money, time).lines

    @Test
    fun linesShowTheirPriceWithAddOnsAndCancelledLinesAreLeftOut() {
        val rows = build().filterIsInstance<ReceiptLine.Row>()
        assertTrue(rows.any { it.left == "2 × Latte" && it.right == "Rp46000" })        // (20.000 + 3.000) x 2
        assertTrue(rows.any { it.left == "+ Shot" && it.right == "Rp6000" && it.indent })  // add-on price x quantity
        assertTrue(rows.any { it.left == "10% off" && it.indent })
        assertTrue(rows.any { it.left == "hot" && it.indent })
        assertTrue(rows.none { it.left.contains("Tea") })
        // An old line without option rows: names only, no price.
        assertTrue(rows.any { it.left == "+ Cream" && it.right == "" })
        assertTrue(rows.any { it.left == "+ Berry" && it.right == "" })
    }

    @Test
    fun headerHasLogoNameAddressBillAndTotalsAreInOrder() {
        val lines = build()
        assertEquals(ReceiptLine.Logo("logo.png"), lines[0])
        assertEquals(ReceiptLine.Text("Cafe Satu", bold = true, centered = true, large = true), lines[1])
        assertEquals(ReceiptLine.Text("Jl. Mawar 1", centered = true, small = true), lines[2])
        assertEquals(ReceiptLine.Text("Makassar", centered = true, small = true), lines[3])   // the blank address line is dropped
        val text = lines.filterIsInstance<ReceiptLine.Row>().map { it.left }
        assertTrue(text.indexOf("Bill #17 · 17 Dec") < text.indexOf("Subtotal"))
        assertTrue(text.indexOf("Subtotal") < text.indexOf("Total"))
        assertTrue(text.indexOf("Total") < text.indexOf("Cash"))
        assertTrue(text.indexOf("Cash") < text.indexOf("Change"))
        assertTrue(lines.contains(ReceiptLine.Text("Table A3", small = true)))
        assertTrue(lines.contains(ReceiptLine.Text("Cashier Sari", small = true)))
        assertEquals(ReceiptLine.Text("See you", centered = true, small = true), lines.last())
    }

    @Test
    fun copyAndVoidStampsOnlyWhenFlagged() {
        assertTrue(build().none { it is ReceiptLine.Text && (it.text == "COPY" || it.text == "VOID") })
        val copy = build(ReceiptFlags(copy = true))
        assertTrue(copy.any { it is ReceiptLine.Text && it.text == "COPY" })
        val voided = build(ReceiptFlags(copy = true, voided = true))
        assertEquals("VOID", (voided[0] as ReceiptLine.Text).text)
        assertTrue((voided[0] as ReceiptLine.Text).large)
    }

    @Test
    fun amountRowsFollowTheSaleAndZeroRowsAreLeftOut() {
        val plain = build().filterIsInstance<ReceiptLine.Row>().map { it.left }
        assertTrue(plain.none { it.startsWith("Tax") || it.startsWith("Service") || it == "Rounding" })
        val full = build(s = sale(tax = 4_000, service = 2_000, rounding = -50, total = 51_950, subtotal = 46_000))
            .filterIsInstance<ReceiptLine.Row>()
        assertTrue(full.any { it.left.startsWith("Service") && it.right == "Rp2000" })
        assertTrue(full.any { it.left.startsWith("Tax") && it.right == "Rp4000" })
        assertTrue(full.any { it.left == "Rounding" && it.right == "-Rp50" })
    }

    @Test
    fun inclusiveTaxShowsTheNoteBelowTheTotal() {
        val lines = build(s = sale(tax = 4_000, includes = true))
        val total = lines.indexOfFirst { it is ReceiptLine.Row && it.left == "Total" }
        assertEquals(ReceiptLine.Text("Tax included: Rp4000", small = true), lines[total + 1])
        assertTrue(lines.filterIsInstance<ReceiptLine.Row>().none { it.left.startsWith("Tax(") })
    }

    @Test
    fun refundSlipShowsTheSplitAndTheTotalHandedBack() {
        val refund = Refund(
            id = 9, saleId = 5, bookId = 3, amount = 11_000, netAmount = 10_000, taxAmount = 1_000, serviceAmount = 0,
            rounding = 0, reason = "wrong order", at = 99, businessDate = 20_801, byName = "Admin"
        )
        val lines = buildRefundSlip(sale(), refund, header, "Bill #17 · 17 Dec", labels, money, time).lines
        assertEquals("REFUND", (lines[0] as ReceiptLine.Text).text)
        val rows = lines.filterIsInstance<ReceiptLine.Row>()
        assertTrue(rows.any { it.left == "Refund of Bill #17 · 17 Dec" })
        assertTrue(rows.any { it.left == "Amount" && it.right == "Rp10000" })
        assertTrue(rows.any { it.left.startsWith("Tax") && it.right == "Rp1000" })
        assertTrue(rows.none { it.left.startsWith("Service") })
        assertTrue(rows.any { it.left == "Refunded" && it.right == "Rp11000" && it.bold })
        assertTrue(lines.contains(ReceiptLine.Text("By Admin", small = true)))
        // The reason is an internal note and is not printed.
        assertTrue(lines.none { it is ReceiptLine.Text && it.text.contains("wrong order") })
    }

    @Test
    fun staffMayShareOnlyPaidSalesOfTheOpenBookAndAdminAnyPaidSale() {
        val paid = sale()
        assertTrue(canShareReceipt(isAdmin = false, sale = paid, openBookId = 3))
        assertFalse(canShareReceipt(isAdmin = false, sale = paid, openBookId = 4))
        assertFalse(canShareReceipt(isAdmin = false, sale = paid, openBookId = null))
        assertTrue(canShareReceipt(isAdmin = true, sale = paid, openBookId = null))
        val voided = sale(status = SaleStatus.CANCELLED)
        assertTrue(voided.isVoidedPaidSale())
        assertTrue(canShareReceipt(isAdmin = true, sale = voided, openBookId = 3))
        assertFalse(canShareReceipt(isAdmin = false, sale = voided, openBookId = 3))
        val neverPaid = sale(status = SaleStatus.OPEN).copy(paidAt = null)
        assertFalse(canShareReceipt(isAdmin = true, sale = neverPaid, openBookId = 3))
    }

    @Test
    fun fileNamesUseOnlyLettersDigitsAndDashes() {
        val s = sale()
        assertEquals("receipt-2026-12-13-17.pdf", receiptFileName(s))
        val refund = Refund(
            id = 9, saleId = 5, bookId = 3, amount = 1, netAmount = 1, taxAmount = 0, serviceAmount = 0,
            rounding = 0, reason = "x", at = 1, businessDate = 1
        )
        assertEquals("refund-2026-12-13-17-9.pdf", refundSlipFileName(s, refund))
    }

    @Test
    fun amountRowsPureFunctionOrdersRowsPerDesignD1() {
        val a = SaleAmounts(
            subtotal = 100, productDiscountTotal = 10, orderDiscountAmount = 5, netAmount = 85, taxAmount = 8,
            serviceTaxAmount = 0, serviceAmount = 4, rounding = 3, total = 100
        )
        val r = amountRows(a, 10, 5, false, labels.amounts, money)
        assertEquals(
            listOf("Subtotal", "Product discounts", "Order discount", "Service(5%)", "Tax(10%)", "Rounding"),
            r.rows.map { it.first }
        )
        assertEquals("+Rp3", r.rows.last().second)
        assertNull(r.includedTaxNote)
    }
}
