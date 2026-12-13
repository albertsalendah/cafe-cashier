package com.albertsalendah.cafecashier.domain

import com.albertsalendah.cafecashier.data.db.Refund
import com.albertsalendah.cafecashier.data.db.Sale
import kotlinx.serialization.Serializable

// Refunds (#2 option C, Q26, Q43): Admin only, with the Admin's PIN and a reason. The original sale stays in its
// own book; the refund is recorded in the open book, on the business date it is issued. Amount-based: any
// amount up to the sale's total minus the earlier refunds. Pure, so it is unit-tested on the JVM.

/** What is still left to refund of a sale with [saleTotal] after [refunded] was given back already. */
fun refundableLeft(saleTotal: Long, refunded: Long): Long = (saleTotal - refunded).coerceAtLeast(0L)

enum class RefundError { NOT_PAID, NOTHING_LEFT, BAD_AMOUNT, OVER_MAX, REASON_REQUIRED }

/** The first problem with a refund of [amount], or null when it can be saved. [left] = [refundableLeft]. */
fun checkRefund(paid: Boolean, left: Long, amount: Long, reason: String): RefundError? = when {
    !paid -> RefundError.NOT_PAID
    left <= 0L -> RefundError.NOTHING_LEFT
    amount <= 0L -> RefundError.BAD_AMOUNT
    amount > left -> RefundError.OVER_MAX
    cleanAuditNote(reason) == null -> RefundError.REASON_REQUIRED
    else -> null
}

/** How one refund is split, like a sale: amount = net + tax + service + rounding. */
data class RefundSplit(val net: Long, val tax: Long, val service: Long, val rounding: Long) {
    val amount: Long get() = net + tax + service + rounding
}

// a * b / c rounded half away from zero (c > 0). Used for the shares of tax, service and rounding.
private fun mulDivRound(a: Long, b: Long, c: Long): Long {
    val n = a * b
    return if (n >= 0) (n + c / 2) / c else -((-n + c / 2) / c)
}

/**
 * The split of a refund of [amount] of [sale], after the [earlier] refunds of the same sale (Q43). Each part is
 * the sale's part in proportion to everything refunded so far, minus what the earlier refunds already took,
 * and the net takes the rest. So the refunds of one sale always add up exactly: a refund of the whole
 * remaining amount gives back exactly what is left of each part (a whole-sale refund copies the sale's split).
 */
fun refundSplit(sale: Sale, earlier: List<Refund>, amount: Long): RefundSplit {
    val total = sale.total
    if (total <= 0L || amount <= 0L) return RefundSplit(0, 0, 0, 0)
    val after = (earlier.sumOf { it.amount } + amount).coerceAtMost(total)
    fun part(full: Long, earlierPart: Long) = mulDivRound(full, after, total) - earlierPart
    val tax = part(sale.taxAmount, earlier.sumOf { it.taxAmount })
    val service = part(sale.serviceAmount, earlier.sumOf { it.serviceAmount })
    val rounding = part(sale.rounding, earlier.sumOf { it.rounding })
    return RefundSplit(net = amount - tax - service - rounding, tax = tax, service = service, rounding = rounding)
}

/** Q19 for a refund: allowed, but asked first and flagged, when it takes the expected cash below zero. */
fun refundGoesBelowZero(expectedCash: Long, amount: Long): Boolean = expectedCash - amount < 0

// ---- closing report (frozen at close) ----

/** One refund of the book: the bill it refunds ("#17 · 1 Dec"), that sale's book, the amount and the reason. */
@Serializable
data class ReportRefundLine(
    val billNumber: Int,
    val billDate: Long,
    val fromBook: String? = null,
    val amount: Long,
    val reason: String
)

/**
 * The refunds issued in a book (Phase 4c-3b). They come off net sales, tax, service and the total (Q43); the
 * sales figures themselves still describe what was sold. A report frozen before 4c-3b has none.
 */
@Serializable
data class ReportRefunds(
    val count: Int = 0,
    val amount: Long = 0,
    val net: Long = 0,
    val tax: Long = 0,
    val service: Long = 0,
    val rounding: Long = 0,
    val lines: List<ReportRefundLine> = emptyList()
)

/** [sales] holds the refunded sales by id, [bookLabels] the labels of their books by book id. */
fun buildReportRefunds(refunds: List<Refund>, sales: Map<Long, Sale>, bookLabels: Map<Long, String>): ReportRefunds =
    ReportRefunds(
        count = refunds.size,
        amount = refunds.sumOf { it.amount },
        net = refunds.sumOf { it.netAmount },
        tax = refunds.sumOf { it.taxAmount },
        service = refunds.sumOf { it.serviceAmount },
        rounding = refunds.sumOf { it.rounding },
        lines = refunds.map { r ->
            val sale = sales[r.saleId]
            ReportRefundLine(
                billNumber = sale?.billNumber ?: 0,
                billDate = sale?.businessDate ?: 0L,
                fromBook = sale?.bookId?.let { bookLabels[it] },
                amount = r.amount,
                reason = r.reason
            )
        }
    )
