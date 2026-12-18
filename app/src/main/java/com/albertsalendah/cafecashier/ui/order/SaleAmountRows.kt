package com.albertsalendah.cafecashier.ui.order

import androidx.compose.runtime.Composable
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import com.albertsalendah.cafecashier.R
import com.albertsalendah.cafecashier.data.db.Sale
import com.albertsalendah.cafecashier.domain.AmountLabels
import com.albertsalendah.cafecashier.domain.SaleAmounts
import com.albertsalendah.cafecashier.domain.amountRows
import com.albertsalendah.cafecashier.ui.formatRupiah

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
    // The rows themselves are worked out by the pure amountRows() (also used by the receipt); the words come
    // from the string files here. Context.getString is used for the ones that take a number.
    val context = LocalContext.current
    val labels = AmountLabels(
        subtotal = stringResource(R.string.subtotal),
        productDiscounts = stringResource(R.string.product_discounts),
        orderDiscount = stringResource(R.string.order_discount_label),
        taxOnService = stringResource(R.string.tax_on_service),
        rounding = stringResource(R.string.rounding),
        service = { context.getString(R.string.service_with_percent, it) },
        tax = { context.getString(R.string.tax_with_percent, it) },
        taxIncluded = { context.getString(R.string.tax_included_note, it) }
    )
    val result = amountRows(amounts, taxPercent, servicePercent, pricesIncludeTax, labels, ::formatRupiah)
    return AmountTexts(result.rows, result.includedTaxNote)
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
