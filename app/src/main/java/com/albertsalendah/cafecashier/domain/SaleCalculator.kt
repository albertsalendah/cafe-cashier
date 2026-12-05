package com.albertsalendah.cafecashier.domain

import com.albertsalendah.cafecashier.data.db.OrderType
import com.albertsalendah.cafecashier.data.db.RoundingMode
import com.albertsalendah.cafecashier.data.db.Settings

/**
 * One order line as the calculator sees it.
 * [discountPercent] is the product discount that applies right now (0 if none or outside its date
 * window, see [effectiveDiscountPercent]); it is also what gets saved on the SaleItem.
 * [addOnPerUnit] is the sum of the chosen add-on prices for one unit (0 until add-ons get prices, #13).
 */
data class CalcLine(
    val unitPrice: Long,
    val quantity: Int,
    val discountPercent: Int = 0,
    val addOnPerUnit: Long = 0,
    val cancelled: Boolean = false
)

/**
 * The pricing settings the calculator needs, copied from [Settings] (see [pricing]).
 * The defaults are "everything off": no tax, no service charge, no rounding.
 */
data class PricingSettings(
    val taxPercent: Int = 0,
    val pricesIncludeTax: Boolean = false,
    val servicePercent: Int = 0,
    val serviceOnDineIn: Boolean = true,
    val taxOnService: Boolean = false,
    val roundingStep: Long = 1,
    val roundingMode: RoundingMode = RoundingMode.UP
)

fun Settings.pricing(): PricingSettings = PricingSettings(
    taxPercent = taxPercent,
    pricesIncludeTax = pricesIncludeTax,
    servicePercent = servicePercent,
    serviceOnDineIn = serviceOnDineIn,
    taxOnService = taxOnService,
    roundingStep = roundingStep,
    roundingMode = roundingMode
)

/**
 * The service charge percent that applies to an order of [orderType]: only Dine in, only when the
 * switch is on, never Takeaway (#14). This is also the percent saved on the sale.
 */
fun PricingSettings.servicePercentFor(orderType: OrderType): Int =
    if (orderType == OrderType.DINE_IN && serviceOnDineIn) servicePercent.coerceIn(0, 100) else 0

/**
 * Every amount a Sale row stores, all whole rupiah (design D1). Both always hold:
 *   subtotal - productDiscountTotal - orderDiscountAmount = [discounted]
 *   total = netAmount + taxAmount + serviceAmount + rounding
 */
data class SaleAmounts(
    val subtotal: Long,
    val productDiscountTotal: Long,
    val orderDiscountAmount: Long,
    val netAmount: Long,            // net sales: after discounts, without tax, service and rounding
    val taxAmount: Long,            // goods tax + tax on the service charge
    val serviceTaxAmount: Long,     // the part of taxAmount charged on the service charge
    val serviceAmount: Long,
    val rounding: Long,             // signed
    val total: Long
) {
    /** D: what is left after all discounts (still including the tax when prices include tax). */
    val discounted: Long get() = subtotal - productDiscountTotal - orderDiscountAmount

    /** The tax on the goods alone (inside the prices when they include tax). */
    val goodsTaxAmount: Long get() = taxAmount - serviceTaxAmount

    companion object {
        val ZERO = SaleAmounts(0, 0, 0, 0, 0, 0, 0, 0, 0)
    }
}

/**
 * Pure sale math, the only place it lives (design D1). An open bill is always recomputed from its lines.
 * Everything is whole rupiah; every "round" below is half up, done once where it says.
 *
 * 1. Line gross = (unit price + add-ons per unit) x quantity. Subtotal = sum of line gross.
 * 2. Product discount = round(unit price x quantity x percent), on the base price only (add-ons are
 *    charged in full), rounded once per line.
 * 3. Order discount = round((subtotal - product discounts) x percent), on everything left.
 * 4. D = subtotal - product discounts - order discount.
 * 5. Prices exclusive: net = D, goods tax = round(D x r / 100).
 *    Prices inclusive: goods tax = round(D x r / (100 + r)), net = D - goods tax.
 * 6. Service (Dine in only, switch on) = round(net x s / 100): based on the net in both modes.
 * 7. Tax on service = round(service x r / 100) when that switch is on, else 0.
 * 8. Tax = goods tax + tax on service.
 * 9. Before rounding = net + tax + service.
 * 10. Rounding to the step: UP, NEAREST (half up) or DOWN; a step of 1 or less means none. A non-zero
 *     amount never rounds to 0 (it is charged one step instead); a real 0 (100% discount) stays 0.
 * 11. Total = before rounding + rounding.
 *
 * Cancelled lines and lines with a quantity of 0 are ignored. Percents are limited to 0..100.
 */
fun calculateSale(
    lines: List<CalcLine>,
    orderDiscountPercent: Int?,
    orderType: OrderType,
    pricing: PricingSettings
): SaleAmounts {
    var subtotal = 0L
    var productDiscountTotal = 0L
    for (line in lines) {
        if (line.cancelled || line.quantity <= 0) continue
        val base = line.unitPrice * line.quantity
        subtotal += base + line.addOnPerUnit * line.quantity
        productDiscountTotal += percentOf(base, line.discountPercent.toLong())
    }
    val afterProductDiscounts = subtotal - productDiscountTotal
    val orderDiscountAmount = percentOf(afterProductDiscounts, (orderDiscountPercent ?: 0).toLong())
    val discounted = afterProductDiscounts - orderDiscountAmount

    val r = pricing.taxPercent.toLong().coerceIn(0L, 100L)
    val goodsTax: Long
    val net: Long
    if (pricing.pricesIncludeTax) {
        goodsTax = divideHalfUp(discounted * r, 100L + r)
        net = discounted - goodsTax
    } else {
        net = discounted
        goodsTax = percentOf(discounted, r)
    }

    val serviceAmount = percentOf(net, pricing.servicePercentFor(orderType).toLong())
    val serviceTaxAmount = if (pricing.taxOnService) percentOf(serviceAmount, r) else 0L
    val taxAmount = goodsTax + serviceTaxAmount

    val beforeRounding = net + taxAmount + serviceAmount
    val rounding = roundingFor(beforeRounding, pricing.roundingStep, pricing.roundingMode)
    return SaleAmounts(
        subtotal = subtotal,
        productDiscountTotal = productDiscountTotal,
        orderDiscountAmount = orderDiscountAmount,
        netAmount = net,
        taxAmount = taxAmount,
        serviceTaxAmount = serviceTaxAmount,
        serviceAmount = serviceAmount,
        rounding = rounding,
        total = beforeRounding + rounding
    )
}

/** amount x percent / 100 rounded half up. The percent is limited to 0..100; the amount is never negative. */
private fun percentOf(amount: Long, percent: Long): Long =
    divideHalfUp(amount * percent.coerceIn(0L, 100L), 100L)

/** a / b rounded half up, for a >= 0 and b > 0. */
private fun divideHalfUp(a: Long, b: Long): Long = (2 * a + b) / (2 * b)

/**
 * The signed amount to add to [value] (never negative) to land on a multiple of [step] in [mode].
 * A step of 1 or less means no rounding. A positive value never becomes 0: it is charged one step.
 */
internal fun roundingFor(value: Long, step: Long, mode: RoundingMode): Long {
    if (step <= 1L || value <= 0L) return 0L
    val remainder = value % step
    if (remainder == 0L) return 0L
    val rounding = when (mode) {
        RoundingMode.UP -> step - remainder
        RoundingMode.DOWN -> -remainder
        RoundingMode.NEAREST -> if (remainder * 2 >= step) step - remainder else -remainder
    }
    return if (value + rounding == 0L) step - value else rounding
}
