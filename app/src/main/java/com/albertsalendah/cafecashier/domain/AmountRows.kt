package com.albertsalendah.cafecashier.domain

import kotlin.math.abs

// The words of the amount rows above a total. The cart, the checkout, the sale detail and the receipt all
// use the same rows; only the strings come from the screen (design D1, Phase 7d).
data class AmountLabels(
    val subtotal: String,
    val productDiscounts: String,
    val orderDiscount: String,
    val taxOnService: String,
    val rounding: String,
    val service: (percent: Int) -> String,
    val tax: (percent: Int) -> String,
    val taxIncluded: (amount: String) -> String
)

data class AmountRows(val rows: List<Pair<String, String>>, val includedTaxNote: String?)

// The rows in the order of design D1:
//   prices exclusive: Subtotal, discounts, Service, Tax, Rounding
//   prices inclusive: Subtotal, discounts, Service, Tax on service, Rounding
//     and below the total the note "Tax included in prices: Rp ..." ([AmountRows.includedTaxNote])
// A row that is 0 is left out. Rounding is shown with its sign.
fun amountRows(
    amounts: SaleAmounts,
    taxPercent: Int,
    servicePercent: Int,
    pricesIncludeTax: Boolean,
    labels: AmountLabels,
    money: (Long) -> String
): AmountRows {
    val rows = mutableListOf<Pair<String, String>>()
    rows += labels.subtotal to money(amounts.subtotal)
    if (amounts.productDiscountTotal > 0) {
        rows += labels.productDiscounts to "-" + money(amounts.productDiscountTotal)
    }
    if (amounts.orderDiscountAmount > 0) {
        rows += labels.orderDiscount to "-" + money(amounts.orderDiscountAmount)
    }
    if (amounts.serviceAmount > 0) {
        rows += labels.service(servicePercent) to money(amounts.serviceAmount)
    }
    if (pricesIncludeTax) {
        if (amounts.serviceTaxAmount > 0) rows += labels.taxOnService to money(amounts.serviceTaxAmount)
    } else if (amounts.taxAmount > 0) {
        rows += labels.tax(taxPercent) to money(amounts.taxAmount)
    }
    if (amounts.rounding != 0L) {
        val sign = if (amounts.rounding > 0) "+" else "-"
        rows += labels.rounding to sign + money(abs(amounts.rounding))
    }
    val note = if (pricesIncludeTax && amounts.goodsTaxAmount > 0) labels.taxIncluded(money(amounts.goodsTaxAmount)) else null
    return AmountRows(rows, note)
}
