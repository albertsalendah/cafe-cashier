package com.albertsalendah.cafecashier.ui.order

import androidx.compose.runtime.Composable
import androidx.compose.ui.res.stringResource
import com.albertsalendah.cafecashier.R
import com.albertsalendah.cafecashier.data.db.Sale
import com.albertsalendah.cafecashier.domain.SaleAmounts
import com.albertsalendah.cafecashier.ui.formatRupiah
import kotlin.math.abs

// The amount rows above the total, as label + value texts, in the order of design D1:
//   prices exclusive: Subtotal, discounts, Service, Tax, Rounding
//   prices inclusive: Subtotal, discounts, Service, Tax on service, Rounding
//     and below the total the note "Tax included in prices: Rp ..." ([includedTaxNote])
// A row that is 0 is left out. Rounding is shown with its sign. The cart, the checkout and the sale
// detail all draw these, each with its own row style.
data class AmountTexts(val rows: List<Pair<String, String>>, val includedTaxNote: String?)

@Composable
fun amountTexts(
    amounts: SaleAmounts,
    taxPercent: Int,
    servicePercent: Int,
    pricesIncludeTax: Boolean
): AmountTexts {
    val rows = mutableListOf<Pair<String, String>>()
    rows += stringResource(R.string.subtotal) to formatRupiah(amounts.subtotal)
    if (amounts.productDiscountTotal > 0) {
        rows += stringResource(R.string.product_discounts) to "-" + formatRupiah(amounts.productDiscountTotal)
    }
    if (amounts.orderDiscountAmount > 0) {
        rows += stringResource(R.string.order_discount_label) to "-" + formatRupiah(amounts.orderDiscountAmount)
    }
    if (amounts.serviceAmount > 0) {
        rows += stringResource(R.string.service_with_percent, servicePercent) to formatRupiah(amounts.serviceAmount)
    }
    if (pricesIncludeTax) {
        if (amounts.serviceTaxAmount > 0) {
            rows += stringResource(R.string.tax_on_service) to formatRupiah(amounts.serviceTaxAmount)
        }
    } else if (amounts.taxAmount > 0) {
        rows += stringResource(R.string.tax_with_percent, taxPercent) to formatRupiah(amounts.taxAmount)
    }
    if (amounts.rounding != 0L) {
        val sign = if (amounts.rounding > 0) "+" else "-"
        rows += stringResource(R.string.rounding) to sign + formatRupiah(abs(amounts.rounding))
    }
    val note = if (pricesIncludeTax && amounts.goodsTaxAmount > 0) {
        stringResource(R.string.tax_included_note, formatRupiah(amounts.goodsTaxAmount))
    } else {
        null
    }
    return AmountTexts(rows, note)
}

// The stored amounts of a saved sale, in the calculator's shape.
fun Sale.amounts(): SaleAmounts = SaleAmounts(
    subtotal = subtotal,
    productDiscountTotal = productDiscountTotal,
    orderDiscountAmount = orderDiscountAmount,
    netAmount = netAmount,
    taxAmount = taxAmount,
    serviceTaxAmount = serviceTaxAmount,
    serviceAmount = serviceAmount,
    rounding = rounding,
    total = total
)

@Composable
fun amountTexts(sale: Sale): AmountTexts =
    amountTexts(sale.amounts(), sale.taxPercent, sale.servicePercent, sale.pricesIncludeTax)
