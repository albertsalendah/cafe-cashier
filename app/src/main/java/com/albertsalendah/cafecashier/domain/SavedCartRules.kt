package com.albertsalendah.cafecashier.domain

import com.albertsalendah.cafecashier.data.db.AppUser
import com.albertsalendah.cafecashier.data.db.SaleStatus
import com.albertsalendah.cafecashier.data.db.SavedCart
import com.albertsalendah.cafecashier.data.db.SavedCartLine
import com.albertsalendah.cafecashier.data.db.StoredCart
import kotlinx.serialization.builtins.ListSerializer
import kotlinx.serialization.json.Json

/**
 * The order to show again, plus what it was opened from. [baseline] is the saved bill as it is in the
 * database (null for a brand new order); the holder uses it to tell whether the order was changed.
 */
data class RestoredCart(val draft: OrderDraft, val baseline: OrderDraft?)

private val addOnJson = Json { ignoreUnknownKeys = true }

/**
 * The add-ons of a cart line as the text kept in `saved_cart_line.addOns`: a small JSON list with each name
 * and price (#13), so a waiting cart keeps the prices it was taken with. Empty = no add-ons.
 */
fun encodeAddOns(addOns: List<DraftAddOn>): String =
    if (addOns.isEmpty()) "" else addOnJson.encodeToString(ListSerializer(DraftAddOn.serializer()), addOns)

/** Reads the text above. Plain names joined with ", " (a cart kept before add-ons had prices) come back at price 0. */
fun decodeAddOns(text: String): List<DraftAddOn> {
    if (text.isBlank()) return emptyList()
    if (!text.trimStart().startsWith("[")) return addOnsFromText(text)
    return try {
        addOnJson.decodeFromString(ListSerializer(DraftAddOn.serializer()), text)
    } catch (e: IllegalArgumentException) {
        emptyList()
    }
}

/** The draft as a saved cart row of [userId]. */
fun OrderDraft.toSavedCart(userId: Long, now: Long): SavedCart = SavedCart(
    userId = userId,
    orderType = orderType,
    tableNumber = tableNumber,
    customerName = customerName,
    saleId = saleId,
    saleCreatedAt = createdAt,
    nextLineId = nextLineId,
    updatedAt = now
)

/** The draft's lines as saved cart lines of [userId] (add-ons with their prices in one JSON text, see [encodeAddOns]). */
fun OrderDraft.toSavedCartLines(userId: Long): List<SavedCartLine> = lines.map {
    SavedCartLine(
        userId = userId,
        lineId = it.id,
        productId = it.productId,
        categoryId = it.categoryId,
        categoryName = it.categoryName,
        productName = it.productName,
        unitPrice = it.unitPrice,
        discountPercent = it.discountPercent,
        quantity = it.quantity,
        addOns = encodeAddOns(it.addOns),
        note = it.note,
        itemId = it.itemId,
        cancelled = it.cancelled
    )
}

private fun SavedCartLine.toDraftLine() = DraftLine(
    id = lineId,
    productId = productId,
    categoryId = categoryId,
    categoryName = categoryName,
    productName = productName,
    unitPrice = unitPrice,
    discountPercent = discountPercent,
    quantity = quantity,
    addOns = decodeAddOns(addOns),
    note = note,
    itemId = itemId,
    cancelled = cancelled
)

/**
 * Whether a cart is worth keeping in the database: a new order that has lines, or a saved bill that
 * was changed since it was opened. An untouched opened bill and an empty order are not kept.
 */
fun worthSaving(draft: OrderDraft, baseline: OrderDraft?): Boolean =
    if (baseline == null) draft.lines.isNotEmpty() else !draft.sameContentAs(baseline)

/**
 * Puts a stored cart back together. A cart that was opened from a saved bill comes back only while
 * that bill is still OPEN; if it was paid, cancelled or voided meanwhile (for example by another
 * person) the changes have nothing left to apply to and the result is null: the caller removes the cart.
 */
fun restoreCart(stored: StoredCart): RestoredCart? {
    val cart = stored.cart
    val base = cart.toDraft(stored.lines)
    if (cart.saleId == null) return RestoredCart(draft = base, baseline = null)
    val sale = stored.sale?.takeIf { it.status == SaleStatus.OPEN } ?: return null
    val categories = stored.lines.associate { it.productId to it.categoryId }
    val baseline = draftFromSale(sale, stored.items, categories, stored.options.groupBy { it.saleItemId })
    val draft = base.copy(
        saleId = sale.id,
        createdAt = sale.createdAt,
        billNumber = sale.billNumber,
        businessDate = sale.businessDate
    )
    return RestoredCart(draft = draft, baseline = baseline)
}

/** The cart's own content as a draft, without looking up the bill it may have been opened from. */
fun SavedCart.toDraft(lines: List<SavedCartLine>): OrderDraft = OrderDraft(
    orderType = orderType,
    tableNumber = tableNumber,
    customerName = customerName,
    lines = lines.map { it.toDraftLine() },
    nextLineId = nextLineId
)

/**
 * One line of the "Waiting carts" list: whose cart, how many items (cancelled lines left out), what it
 * would cost now, and whether it holds changes to a saved bill instead of a new order.
 */
data class WaitingCart(
    val userId: Long,
    val ownerName: String,
    val itemCount: Int,
    val total: Long,
    val editsBill: Boolean,
    val updatedAt: Long
)

/**
 * The waiting carts, newest change first. [excludeUserId] is the signed-in person: their own cart is the
 * live one on the Order tab, so it is not "waiting" for them (null lists every cart, as the closing flow
 * does). A cart whose owner is not in [users] shows an empty name.
 */
fun waitingCarts(
    carts: List<SavedCart>,
    lines: List<SavedCartLine>,
    users: List<AppUser>,
    pricing: PricingSettings,
    excludeUserId: Long? = null
): List<WaitingCart> {
    val linesByUser = lines.groupBy { it.userId }
    val names = users.associate { it.id to it.name }
    return carts
        .filter { it.userId != excludeUserId }
        .map { cart ->
            val draft = cart.toDraft(linesByUser[cart.userId].orEmpty())
            val amounts = calculateSale(draft.toCalcLines(), null, draft.orderType, pricing)
            WaitingCart(
                userId = cart.userId,
                ownerName = names[cart.userId].orEmpty(),
                itemCount = draft.itemCount,
                total = amounts.total,
                editsBill = cart.saleId != null,
                updatedAt = cart.updatedAt
            )
        }
        .sortedByDescending { it.updatedAt }
}
