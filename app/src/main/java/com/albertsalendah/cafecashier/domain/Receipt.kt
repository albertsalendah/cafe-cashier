package com.albertsalendah.cafecashier.domain

import com.albertsalendah.cafecashier.data.db.Refund
import com.albertsalendah.cafecashier.data.db.Sale
import com.albertsalendah.cafecashier.data.db.SaleItem
import com.albertsalendah.cafecashier.data.db.SaleItemOption
import com.albertsalendah.cafecashier.data.db.SaleItemStatus
import com.albertsalendah.cafecashier.data.db.SaleStatus
import java.time.LocalDate
import kotlin.math.abs

// The receipt as a plain list of lines (design D6, Phase 7d). Built here from the saved sale, drawn elsewhere:
// the narrow PDF now, an ESC/POS printer encoder later. A renderer only draws these lines, it never decides what
// a receipt contains.
sealed interface ReceiptLine {
    data class Text(
        val text: String,
        val bold: Boolean = false,
        val centered: Boolean = false,
        val small: Boolean = false,
        val large: Boolean = false
    ) : ReceiptLine

    // Left text and right text on one line; [indent] pushes a small detail line in under its item.
    data class Row(
        val left: String,
        val right: String = "",
        val bold: Boolean = false,
        val small: Boolean = false,
        val indent: Boolean = false
    ) : ReceiptLine

    data object Divider : ReceiptLine
    data object Blank : ReceiptLine

    // The café's logo (file name in the image store). The renderer skips it when the file is gone.
    data class Logo(val fileName: String) : ReceiptLine
}

data class ReceiptDoc(val lines: List<ReceiptLine>)

/** What the Settings hold about the café, as printed at the top and bottom of every receipt. */
data class ReceiptHeader(
    val storeName: String = "",
    val address: String = "",
    val footer: String = "",
    val logoName: String? = null
)

/** COPY = a reprint (not the original handed over at payment); VOID = the sale was voided afterwards. */
data class ReceiptFlags(val copy: Boolean = false, val voided: Boolean = false)

// The fixed words of a receipt, supplied by the screen so this file stays free of Android classes.
data class ReceiptLabels(
    val amounts: AmountLabels,
    val total: String,
    val cashReceived: String,
    val change: String,
    val copyStamp: String,
    val voidStamp: String,
    val refundStamp: String,
    val refundTotal: String,
    val refundAmount: String,
    val table: (String) -> String,
    val cashier: (String) -> String,
    val refundOf: (bill: String) -> String,
    val refundedBy: (String) -> String,
    val discountOff: (percent: Int) -> String
)

// ---- Sale receipt ----

/**
 * The receipt of a paid sale. [billText] is the bill as the screens word it ("Bill #17 · 1 Dec"),
 * [orderTypeText] "Dine in" / "Takeaway", [money] and [time] format amounts and moments. Cancelled lines are left
 * out; a line shows its price with the add-ons, so the lines add up to the Subtotal and the discounts follow below.
 */
fun buildReceipt(
    sale: Sale,
    items: List<SaleItem>,
    options: List<SaleItemOption>,
    header: ReceiptHeader,
    billText: String,
    orderTypeText: String,
    flags: ReceiptFlags,
    labels: ReceiptLabels,
    money: (Long) -> String,
    time: (Long) -> String
): ReceiptDoc {
    val out = mutableListOf<ReceiptLine>()
    if (flags.voided) out += ReceiptLine.Text(labels.voidStamp, bold = true, centered = true, large = true)
    if (flags.copy) out += ReceiptLine.Text(labels.copyStamp, bold = true, centered = true)
    addHeader(out, header)
    out += ReceiptLine.Row(billText, bold = true)
    out += ReceiptLine.Row(time(sale.paidAt ?: sale.createdAt), orderTypeText, small = true)
    sale.tableNumber?.takeIf { it.isNotBlank() }?.let { out += ReceiptLine.Text(labels.table(it.trim()), small = true) }
    sale.customerName?.takeIf { it.isNotBlank() }?.let { out += ReceiptLine.Text(it.trim(), small = true) }
    (sale.paidByName ?: sale.createdByName)?.takeIf { it.isNotBlank() }
        ?.let { out += ReceiptLine.Text(labels.cashier(it), small = true) }
    out += ReceiptLine.Divider

    val optionsByItem = options.groupBy { it.saleItemId }
    items.filter { it.status == SaleItemStatus.ACTIVE }.forEach { item ->
        val addOns = optionsByItem[item.id].orEmpty()
        val gross = (item.unitPrice + addOns.sumOf { it.price }) * item.quantity
        out += ReceiptLine.Row("${item.quantity} × ${item.productName}", money(gross))
        if (addOns.isNotEmpty()) {
            addOns.forEach { a ->
                out += ReceiptLine.Row("+ ${a.name}", if (a.price > 0) money(a.price * item.quantity) else "", small = true, indent = true)
            }
        } else {
            // A sale saved before add-ons had their own rows: the names only.
            item.addOns.split(",").map { it.trim() }.filter { it.isNotEmpty() }
                .forEach { out += ReceiptLine.Row("+ $it", small = true, indent = true) }
        }
        if (item.discountPercent > 0) {
            out += ReceiptLine.Row(labels.discountOff(item.discountPercent), small = true, indent = true)
        }
        item.note?.takeIf { it.isNotBlank() }?.let { out += ReceiptLine.Row(it.trim(), small = true, indent = true) }
    }
    out += ReceiptLine.Divider

    val rows = amountRows(sale.toAmounts(), sale.taxPercent, sale.servicePercent, sale.pricesIncludeTax, labels.amounts, money)
    rows.rows.forEach { (label, value) -> out += ReceiptLine.Row(label, value) }
    out += ReceiptLine.Row(labels.total, money(sale.total), bold = true)
    rows.includedTaxNote?.let { out += ReceiptLine.Text(it, small = true) }
    sale.cashReceived?.let { received ->
        out += ReceiptLine.Row(labels.cashReceived, money(received))
        out += ReceiptLine.Row(labels.change, money(sale.changeAmount ?: 0L))
    }
    addFooter(out, header)
    return ReceiptDoc(out)
}

// ---- Refund slip ----

/** The slip of one refund: what was handed back, split like the sale, linked to the original bill. */
fun buildRefundSlip(
    sale: Sale,
    refund: Refund,
    header: ReceiptHeader,
    billText: String,
    labels: ReceiptLabels,
    money: (Long) -> String,
    time: (Long) -> String
): ReceiptDoc {
    val out = mutableListOf<ReceiptLine>()
    out += ReceiptLine.Text(labels.refundStamp, bold = true, centered = true, large = true)
    addHeader(out, header)
    out += ReceiptLine.Row(labels.refundOf(billText), bold = true)
    out += ReceiptLine.Row(time(refund.at), small = true)
    refund.byName?.takeIf { it.isNotBlank() }?.let { out += ReceiptLine.Text(labels.refundedBy(it), small = true) }
    out += ReceiptLine.Divider
    out += ReceiptLine.Row(labels.refundAmount, money(refund.netAmount))
    if (refund.serviceAmount > 0) out += ReceiptLine.Row(labels.amounts.service(sale.servicePercent), money(refund.serviceAmount))
    if (refund.taxAmount > 0) out += ReceiptLine.Row(labels.amounts.tax(sale.taxPercent), money(refund.taxAmount))
    if (refund.rounding != 0L) {
        val sign = if (refund.rounding > 0) "+" else "-"
        out += ReceiptLine.Row(labels.amounts.rounding, sign + money(abs(refund.rounding)))
    }
    out += ReceiptLine.Row(labels.refundTotal, money(refund.amount), bold = true)
    addFooter(out, header)
    return ReceiptDoc(out)
}

// The divider under the header is only added when something was printed above it.
private fun addHeader(out: MutableList<ReceiptLine>, header: ReceiptHeader) {
    val before = out.size
    header.logoName?.let { out += ReceiptLine.Logo(it) }
    header.storeName.trim().takeIf { it.isNotEmpty() }
        ?.let { out += ReceiptLine.Text(it, bold = true, centered = true, large = true) }
    header.address.lines().map { it.trim() }.filter { it.isNotEmpty() }
        .forEach { out += ReceiptLine.Text(it, centered = true, small = true) }
    if (out.size > before) out += ReceiptLine.Divider
}

private fun addFooter(out: MutableList<ReceiptLine>, header: ReceiptHeader) {
    val footer = header.footer.lines().map { it.trim() }.filter { it.isNotEmpty() }
    if (footer.isEmpty()) return
    out += ReceiptLine.Divider
    footer.forEach { out += ReceiptLine.Text(it, centered = true, small = true) }
}

private fun Sale.toAmounts() = SaleAmounts(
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

// ---- Who may share a receipt, and the file names ----

/**
 * Findings Tier 1 / design D5: staff may reprint receipts of PAID sales of the OPEN book; an Admin any paid
 * sale (also one voided later, which then carries the VOID stamp). A bill that was never paid has no receipt.
 */
fun canShareReceipt(isAdmin: Boolean, sale: Sale, openBookId: Long?): Boolean {
    if (sale.paidAt == null) return false
    if (isAdmin) return true
    return sale.status == SaleStatus.PAID && sale.bookId != null && sale.bookId == openBookId
}

/** The sale was paid and voided afterwards. */
fun Sale.isVoidedPaidSale(): Boolean = status == SaleStatus.CANCELLED && paidAt != null

/** Letters, digits and "-" only: "receipt-2026-12-17-17.pdf". */
fun receiptFileName(sale: Sale): String =
    "receipt-${LocalDate.ofEpochDay(sale.businessDate)}-${sale.billNumber}.pdf"

fun refundSlipFileName(sale: Sale, refund: Refund): String =
    "refund-${LocalDate.ofEpochDay(sale.businessDate)}-${sale.billNumber}-${refund.id}.pdf"
