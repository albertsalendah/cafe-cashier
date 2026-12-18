package com.albertsalendah.cafecashier.domain

import com.albertsalendah.cafecashier.data.db.Actor
import com.albertsalendah.cafecashier.data.db.OrderType
import com.albertsalendah.cafecashier.data.db.PaymentMethod
import com.albertsalendah.cafecashier.data.db.Sale
import com.albertsalendah.cafecashier.data.db.SaleItem
import com.albertsalendah.cafecashier.data.db.SaleItemOption
import com.albertsalendah.cafecashier.data.db.SaleItemStatus
import com.albertsalendah.cafecashier.data.db.SaleStatus

/**
 * A sale row with its lines, ready to be written in one go. [options] holds, for each line in the same
 * order, the add-ons chosen on it (saleItemId is filled in when they are written).
 */
data class SaleWithItems(
    val sale: Sale,
    val items: List<SaleItem>,
    val options: List<List<SaleItemOption>> = emptyList()
)

/**
 * Add-on names are also saved on a line as one display text, joined with this. Since #13 the add-ons and their
 * prices live in sale_item_option rows; the text is read back only for a line that has no rows (older data).
 */
const val ADD_ON_SEPARATOR = ", "

/** The add-ons of a line that only has the display text: every name, price 0. */
fun addOnsFromText(text: String): List<DraftAddOn> =
    if (text.isBlank()) emptyList() else text.split(ADD_ON_SEPARATOR).map { DraftAddOn(it) }

/** The order discount preset chosen at checkout, as it is copied onto the sale. */
data class AppliedDiscount(val name: String, val percent: Int)

/**
 * Turns the draft into the rows to save.
 *
 * - [cashReceived] == null: an open bill (status OPEN, nothing about payment).
 * - [cashReceived] given: a paid sale (status PAID, paid now, cash, change = received - total).
 * - [amounts] is what the calculator produced for exactly this draft with [pricing] and [discount];
 *   the amounts and the pricing snapshot are copied onto the sale as they are. An open bill has no
 *   order discount. [pricingVersion] is Settings.pricingVersion at this moment (design D4).
 * - An existing bill keeps its id, creation time, bill number and business date; every line keeps its
 *   item id (new lines get 0, which Room replaces with a new id). The sale id on the items is filled in
 *   when they are written. A new sale has bill number 0 here: SaleWriteDao.saveSale gives it one.
 * - Cancelled lines are saved as CANCELLED items, so they stay visible in the history.
 * - A table number only counts for Dine In; blank table and customer names are saved as null.
 * - [by] is the person signed in right now (#1): saved as who created it, and for a payment also as
 *   who paid it. An existing bill keeps its creator (SaleWriteDao.saveSale). [discountByStaff] marks an
 *   order discount chosen by a staff member (flagged, counts toward their cap, H3).
 */
fun buildSale(
    draft: OrderDraft,
    amounts: SaleAmounts,
    pricing: PricingSettings,
    pricingVersion: Int,
    discount: AppliedDiscount?,
    now: Long,
    cashReceived: Long? = null,
    by: Actor? = null,
    discountByStaff: Boolean = false
): SaleWithItems {
    val paid = cashReceived != null
    val sale = Sale(
        id = draft.saleId ?: 0L,
        status = if (paid) SaleStatus.PAID else SaleStatus.OPEN,
        orderType = draft.orderType,
        tableNumber = if (draft.orderType == OrderType.DINE_IN) draft.tableNumber.trim().ifEmpty { null } else null,
        customerName = draft.customerName.trim().ifEmpty { null },
        createdAt = draft.createdAt ?: now,
        paidAt = if (paid) now else null,
        paymentMethod = if (paid) PaymentMethod.CASH else null,
        cashReceived = cashReceived,
        changeAmount = if (cashReceived != null) cashReceived - amounts.total else null,
        billNumber = draft.billNumber ?: 0,
        businessDate = draft.businessDate ?: 0L,
        subtotal = amounts.subtotal,
        productDiscountTotal = amounts.productDiscountTotal,
        orderDiscountPercent = discount?.percent,
        orderDiscountName = discount?.name,
        orderDiscountByStaff = discount != null && discountByStaff,
        orderDiscountAmount = amounts.orderDiscountAmount,
        netAmount = amounts.netAmount,
        taxPercent = pricing.taxPercent,
        pricesIncludeTax = pricing.pricesIncludeTax,
        taxAmount = amounts.taxAmount,
        serviceTaxAmount = amounts.serviceTaxAmount,
        servicePercent = pricing.servicePercentFor(draft.orderType),
        serviceAmount = amounts.serviceAmount,
        rounding = amounts.rounding,
        total = amounts.total,
        pricingVersion = pricingVersion,
        createdById = by?.id,
        createdByName = by?.name,
        paidById = if (paid) by?.id else null,
        paidByName = if (paid) by?.name else null
    )
    val items = draft.lines.map { line ->
        SaleItem(
            id = line.itemId ?: 0L,
            saleId = draft.saleId ?: 0L,
            productId = line.productId,
            productName = line.productName,
            categoryName = line.categoryName,
            unitPrice = line.unitPrice,
            discountPercent = line.discountPercent,
            quantity = line.quantity,
            addOns = line.addOns.joinToString(ADD_ON_SEPARATOR) { it.name },
            note = line.note,
            status = if (line.cancelled) SaleItemStatus.CANCELLED else SaleItemStatus.ACTIVE
        )
    }
    val options = draft.lines.map { line ->
        line.addOns.map { SaleItemOption(saleItemId = line.itemId ?: 0L, name = it.name, price = it.price) }
    }
    return SaleWithItems(sale, items, options)
}

/**
 * Turns a saved bill back into a draft so it can be edited, paid or cancelled.
 * [categoryIdByProduct] gives each product's category (for the add-on options); a product that is
 * not in the map gets category 0, which simply has no options. [optionsByItem] holds the saved add-on
 * rows by sale item id; a line without rows falls back to the names in its display text, price 0.
 */
fun draftFromSale(
    sale: Sale,
    items: List<SaleItem>,
    categoryIdByProduct: Map<Long, Long>,
    optionsByItem: Map<Long, List<SaleItemOption>> = emptyMap()
): OrderDraft {
    val lines = items.mapIndexed { index, item ->
        DraftLine(
            id = index + 1L,
            productId = item.productId,
            categoryId = categoryIdByProduct[item.productId] ?: 0L,
            categoryName = item.categoryName,
            productName = item.productName,
            unitPrice = item.unitPrice,
            discountPercent = item.discountPercent,
            quantity = item.quantity,
            addOns = optionsByItem[item.id]?.map { DraftAddOn(it.name, it.price) } ?: addOnsFromText(item.addOns),
            note = item.note,
            itemId = item.id,
            cancelled = item.status == SaleItemStatus.CANCELLED
        )
    }
    return OrderDraft(
        orderType = sale.orderType,
        tableNumber = sale.tableNumber ?: "",
        customerName = sale.customerName ?: "",
        lines = lines,
        nextLineId = lines.size + 1L,
        saleId = sale.id,
        createdAt = sale.createdAt,
        billNumber = sale.billNumber,
        businessDate = sale.businessDate
    )
}

private val CASH_NOTES = listOf(5_000L, 10_000L, 20_000L, 50_000L, 100_000L)

/**
 * Quick buttons for the cash field: the exact total first, then the next round amounts above it
 * (the total rounded up to a 5.000, 10.000, 20.000, 50.000 or 100.000 note), at most [max] in all.
 * A total of 0 or less has nothing to suggest.
 */
fun quickCashAmounts(total: Long, max: Int = 5): List<Long> {
    if (total <= 0L) return emptyList()
    val rounded = CASH_NOTES
        .map { note -> (total + note - 1) / note * note }
        .filter { it > total }
        .distinct()
    return (listOf(total) + rounded).take(max)
}
