package com.albertsalendah.cafecashier.ui.receipt

import android.content.Context
import com.albertsalendah.cafecashier.CafeCashierApp
import com.albertsalendah.cafecashier.R
import com.albertsalendah.cafecashier.data.db.OrderType
import com.albertsalendah.cafecashier.data.db.Settings
import com.albertsalendah.cafecashier.domain.AmountLabels
import com.albertsalendah.cafecashier.domain.ReceiptDoc
import com.albertsalendah.cafecashier.domain.ReceiptFlags
import com.albertsalendah.cafecashier.domain.ReceiptHeader
import com.albertsalendah.cafecashier.domain.ReceiptLabels
import com.albertsalendah.cafecashier.domain.buildReceipt
import com.albertsalendah.cafecashier.domain.buildRefundSlip
import com.albertsalendah.cafecashier.domain.isVoidedPaidSale
import com.albertsalendah.cafecashier.domain.receiptFileName
import com.albertsalendah.cafecashier.domain.refundSlipFileName
import com.albertsalendah.cafecashier.ui.formatRupiah
import com.albertsalendah.cafecashier.ui.order.billDateText
import java.time.Instant
import java.time.ZoneId
import java.time.format.DateTimeFormatter
import java.util.Locale

/** A receipt ready to be written to a file: the name it gets and what is on it. */
class ReceiptJob(val fileName: String, val doc: ReceiptDoc)

// Reads the saved sale (Phase 7d) and turns it into a ReceiptDoc with the words of the current language.
// The rules of what a receipt holds live in domain/Receipt.kt; this class only gathers the data and the words.
// Who may get a receipt is decided by the screens' view models (canShareReceipt), not here.
class ReceiptMaker(private val context: Context, private val app: CafeCashierApp) {

    private val locale: Locale get() = Locale.getDefault()

    private fun labels() = ReceiptLabels(
        amounts = AmountLabels(
            subtotal = context.getString(R.string.subtotal),
            productDiscounts = context.getString(R.string.product_discounts),
            orderDiscount = context.getString(R.string.order_discount_label),
            taxOnService = context.getString(R.string.tax_on_service),
            rounding = context.getString(R.string.rounding),
            service = { context.getString(R.string.service_with_percent, it) },
            tax = { context.getString(R.string.tax_with_percent, it) },
            taxIncluded = { context.getString(R.string.tax_included_note, it) }
        ),
        total = context.getString(R.string.total),
        cashReceived = context.getString(R.string.cash_received),
        change = context.getString(R.string.change_label),
        copyStamp = context.getString(R.string.receipt_copy_stamp),
        voidStamp = context.getString(R.string.receipt_void_stamp),
        refundStamp = context.getString(R.string.receipt_refund_stamp),
        refundTotal = context.getString(R.string.receipt_refunded_total),
        refundAmount = context.getString(R.string.receipt_refund_amount),
        table = { context.getString(R.string.bill_table, it) },
        cashier = { context.getString(R.string.receipt_cashier, it) },
        refundOf = { context.getString(R.string.receipt_refund_of, it) },
        refundedBy = { context.getString(R.string.receipt_refunded_by, it) },
        discountOff = { context.getString(R.string.line_discount_percent, it) }
    )

    private suspend fun header(): ReceiptHeader {
        val s = app.database.settingsDao().get() ?: Settings()
        return ReceiptHeader(
            storeName = s.storeName,
            address = s.address,
            footer = s.receiptFooter,
            logoName = s.logoPath
        )
    }

    private fun billText(number: Int, businessDate: Long): String = context.getString(
        R.string.bill_title,
        context.getString(R.string.bill_number, number, billDateText(businessDate))
    )

    private fun timeText(millis: Long): String =
        DateTimeFormatter.ofPattern("d MMM yyyy HH:mm", locale)
            .format(Instant.ofEpochMilli(millis).atZone(ZoneId.systemDefault()))

    /** The receipt of a sale. [copy] = a reprint (stamped COPY); the one handed over at payment is not. */
    suspend fun saleReceipt(saleId: Long, copy: Boolean): ReceiptJob? {
        val sale = app.database.saleDao().getById(saleId) ?: return null
        val items = app.database.saleItemDao().getBySale(saleId)
        val options = app.database.saleWriteDao().getOptions(saleId)
        val doc = buildReceipt(
            sale = sale,
            items = items,
            options = options,
            header = header(),
            billText = billText(sale.billNumber, sale.businessDate),
            orderTypeText = context.getString(
                if (sale.orderType == OrderType.TAKEAWAY) R.string.order_type_takeaway else R.string.order_type_dine_in
            ),
            flags = ReceiptFlags(copy = copy, voided = sale.isVoidedPaidSale()),
            labels = labels(),
            money = ::formatRupiah,
            time = this::timeText
        )
        return ReceiptJob(receiptFileName(sale), doc)
    }

    /** The slip of one refund of the sale. */
    suspend fun refundSlip(saleId: Long, refundId: Long): ReceiptJob? {
        val sale = app.database.saleDao().getById(saleId) ?: return null
        val refund = app.database.refundDao().getForSale(saleId).firstOrNull { it.id == refundId } ?: return null
        val doc = buildRefundSlip(
            sale = sale,
            refund = refund,
            header = header(),
            billText = billText(sale.billNumber, sale.businessDate),
            labels = labels(),
            money = ::formatRupiah,
            time = this::timeText
        )
        return ReceiptJob(refundSlipFileName(sale, refund), doc)
    }
}
