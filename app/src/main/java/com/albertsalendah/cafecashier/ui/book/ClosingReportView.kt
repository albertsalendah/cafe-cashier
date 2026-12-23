package com.albertsalendah.cafecashier.ui.book

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.pluralStringResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import com.albertsalendah.cafecashier.R
import com.albertsalendah.cafecashier.data.db.CashDirection
import com.albertsalendah.cafecashier.data.db.CountKind
import com.albertsalendah.cafecashier.data.db.HandoverResult
import com.albertsalendah.cafecashier.domain.BookOutcomes
import com.albertsalendah.cafecashier.domain.ClosingReport
import com.albertsalendah.cafecashier.domain.ReportCount
import com.albertsalendah.cafecashier.domain.ReportHandover
import com.albertsalendah.cafecashier.domain.ReportRefunds
import com.albertsalendah.cafecashier.ui.audit.auditActionTitle
import com.albertsalendah.cafecashier.ui.cash.cashReasonRes
import com.albertsalendah.cafecashier.ui.cash.correctionKindRes
import com.albertsalendah.cafecashier.ui.formatBillTime
import com.albertsalendah.cafecashier.ui.formatEpochDay
import com.albertsalendah.cafecashier.ui.formatRupiah
import com.albertsalendah.cafecashier.ui.order.AmountRow
import com.albertsalendah.cafecashier.ui.order.billNumberText

// The closing report on screen. It is used by the closing flow (preview and the final screen) and by the
// Books list (the frozen copy, Phase 6b). Moved here from CloseBookScreen so both share it.

// The figures of a closing report (frozen after close, a preview before). [showDrawer] is false for a staff
// closer: the drawer figures stay with the Admin (blind count). [detailed] adds who opened and closed it and
// when; it is on in the Books list and off in the closing flow, which has just shown those. [outcomes] is
// what became of the changes that were waiting at close (Books list only).
@Composable
internal fun ReportSummary(
    report: ClosingReport,
    showDrawer: Boolean = !report.closedByStaff,
    detailed: Boolean = false,
    outcomes: BookOutcomes? = null
) {
    val context = LocalContext.current
    Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
        Text(report.bookLabel, style = MaterialTheme.typography.titleSmall)
        if (detailed) {
            val unknown = stringResource(R.string.book_unknown_person)
            SmallNote(
                stringResource(R.string.book_opened_line, formatBillTime(report.openedAt), report.openedBy ?: unknown)
            )
            SmallNote(
                stringResource(R.string.book_closed_line, formatBillTime(report.closedAt), report.closedBy ?: unknown)
            )
        }
        if (report.spansDays > 1) {
            Text(
                stringResource(R.string.close_spans_days, report.spansDays),
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant
            )
        }
        AmountRow(stringResource(R.string.close_sales_count), report.sales.paidCount.toString())
        if (report.sales.freeCount > 0) {
            AmountRow(stringResource(R.string.report_free_sales), report.sales.freeCount.toString())
        }
        AmountRow(stringResource(R.string.close_net_sales), formatRupiah(report.sales.netSales), emphasised = true)
        if (report.sales.tax != 0L) {
            AmountRow(stringResource(R.string.report_tax_collected), formatRupiah(report.sales.tax))
        }
        if (report.sales.service != 0L) {
            AmountRow(stringResource(R.string.report_service_collected), formatRupiah(report.sales.service))
        }
        if (report.sales.rounding != 0L) {
            AmountRow(stringResource(R.string.rounding), signedAmountText(report.sales.rounding))
        }
        AmountRow(stringResource(R.string.close_total), formatRupiah(report.sales.total))
        val discounts = report.sales.productDiscounts + report.sales.orderDiscounts
        if (discounts > 0) AmountRow(stringResource(R.string.close_discounts), formatRupiah(discounts))
        if (report.refunds.count > 0) RefundsBlock(report.refunds, report.netAfterRefunds)
        if (report.voided.count > 0) {
            AmountRow(
                stringResource(R.string.close_voided, report.voided.count),
                formatRupiah(report.voided.total)
            )
        }
        if (report.carried.count > 0) {
            AmountRow(
                stringResource(R.string.close_carried, report.carried.count),
                formatRupiah(report.carried.total)
            )
        }
        if (report.cancelled.count > 0) {
            AmountRow(
                stringResource(R.string.close_cancelled, report.cancelled.count),
                formatRupiah(report.cancelled.total)
            )
        }
        if (report.dates.size > 1) {
            HorizontalDivider()
            Text(stringResource(R.string.book_dates_title), style = MaterialTheme.typography.titleSmall)
            report.dates.forEach {
                WrapRow(
                    formatEpochDay(it.date) + " · " + pluralStringResource(R.plurals.sales_count, it.count, it.count),
                    formatRupiah(it.netSales)
                )
            }
        }
        if (report.discounts.isNotEmpty()) {
            HorizontalDivider()
            Text(stringResource(R.string.report_discounts_title), style = MaterialTheme.typography.titleSmall)
            report.discounts.forEach {
                WrapRow(
                    stringResource(
                        R.string.report_discount_line,
                        it.name ?: stringResource(R.string.report_discount_unnamed), it.count
                    ),
                    formatRupiah(it.amount)
                )
            }
        }
        if (report.cashiers.isNotEmpty()) {
            HorizontalDivider()
            Text(stringResource(R.string.report_cashiers_title), style = MaterialTheme.typography.titleSmall)
            report.cashiers.forEach {
                WrapRow(it.name ?: stringResource(R.string.report_not_recorded), formatRupiah(it.netSales))
            }
        }
        report.count?.let { CountSummary(it) }
        // Drawer figures stay with the Admin: a staff closer counts blind, so no cash in/out or expected cash here.
        if (showDrawer) {
            CashSummary(report)
            report.handover?.let { HandoverSummary(it) }
        }
        if (report.pricingChanges.isNotEmpty()) {
            HorizontalDivider()
            Text(stringResource(R.string.book_pricing_title), style = MaterialTheme.typography.titleSmall)
            report.pricingChanges.forEach { SmallNote(pricingChangeLine(context, it)) }
        }
        if (report.rejected.isNotEmpty()) {
            HorizontalDivider()
            Text(stringResource(R.string.close_rejected_title), style = MaterialTheme.typography.titleSmall)
            report.rejected.forEach { item ->
                WrapRow(auditActionTitle(item.action), item.amount?.let(::formatRupiah).orEmpty())
                item.note?.let { SmallNote(it) }
            }
        }
        if (report.unreviewedAtClose > 0) {
            Text(
                pluralStringResource(R.plurals.close_unreviewed, report.unreviewedAtClose, report.unreviewedAtClose),
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.error
            )
        }
        if (outcomes != null && report.unreviewedAtClose > 0) OutcomesBlock(outcomes)
    }
}

// What became of the changes that were still waiting when a staff member closed the book (Books list only).
@Composable
private fun OutcomesBlock(outcomes: BookOutcomes) {
    HorizontalDivider()
    Text(stringResource(R.string.books_outcomes_title), style = MaterialTheme.typography.titleSmall)
    val c = outcomes.counts
    SmallNote(stringResource(R.string.books_outcomes_line, c.approved, c.rejected, c.waiting))
    outcomes.rejected.forEach { item ->
        WrapRow(auditActionTitle(item.action), item.amount?.let(::formatRupiah).orEmpty())
        item.note?.let { SmallNote(it) }
    }
}

// Refunds issued in this book (Q43): they come off net sales and the total; each line names the bill, the book
// it was sold in and the reason.
@Composable
private fun RefundsBlock(refunds: ReportRefunds, netAfterRefunds: Long) {
    HorizontalDivider()
    Text(stringResource(R.string.refunds_title), style = MaterialTheme.typography.titleSmall)
    refunds.lines.forEach { line ->
        val bill = stringResource(R.string.refund_of_bill, billNumberText(line.billNumber, line.billDate))
        WrapRow(bill, "− " + formatRupiah(line.amount))
        SmallNote(
            listOfNotNull(
                line.fromBook?.let { stringResource(R.string.refund_sold_in_book, it) },
                line.reason
            ).joinToString(" · ")
        )
    }
    WrapRow(stringResource(R.string.refund_total_line, refunds.count), "− " + formatRupiah(refunds.amount))
    WrapRow(stringResource(R.string.close_net_after_refunds), formatRupiah(netAfterRefunds))
    HorizontalDivider()
}

// The blind count of the close: expected, counted, the difference with its note, cash taken out and what stays.
@Composable
private fun CountSummary(count: ReportCount) {
    HorizontalDivider()
    Text(stringResource(R.string.close_count_summary_title), style = MaterialTheme.typography.titleSmall)
    WrapRow(
        stringResource(if (count.sinceLastCount) R.string.closing_expected_since_count else R.string.closing_expected),
        formatRupiah(count.expected)
    )
    WrapRow(stringResource(R.string.close_counted), formatRupiah(count.counted))
    WrapRow(stringResource(R.string.close_difference), signedAmountText(count.difference))
    count.note?.let { SmallNote(stringResource(R.string.close_count_note_shown, it)) }
    if (count.takenOut > 0) {
        WrapRow(stringResource(R.string.close_out_label), "− " + formatRupiah(count.takenOut))
    }
    WrapRow(stringResource(R.string.close_left_in_drawer), formatRupiah(count.leftInDrawer))
}

// Handover checkpoints of the book (findings N5): who counted when, the difference of each shift, and a note
// when the handover switch was off. Admin only, like the rest of the drawer figures.
@Composable
private fun HandoverSummary(handover: ReportHandover) {
    if (handover.enabled && handover.checkpoints.isEmpty()) return
    HorizontalDivider()
    Text(stringResource(R.string.handover_title), style = MaterialTheme.typography.titleSmall)
    if (!handover.enabled) SmallNote(stringResource(R.string.handover_off_note))
    handover.checkpoints.forEach { point ->
        val name = point.by ?: stringResource(R.string.handover_unknown)
        val label = when {
            point.kind == CountKind.HANDOVER_OUT -> stringResource(R.string.handover_line_out, name)
            point.noOutgoing -> stringResource(R.string.handover_line_alone, name)
            point.result == HandoverResult.DISPUTED -> stringResource(R.string.handover_line_disputed, name)
            else -> stringResource(R.string.handover_line_accepted, name)
        }
        WrapRow(label, formatRupiah(point.counted))
        val detail = when {
            point.kind == CountKind.HANDOVER_IN && point.result == HandoverResult.ACCEPTED -> null
            point.result == HandoverResult.DISPUTED ->
                stringResource(R.string.handover_small_disputed, formatRupiah(point.expected), signedAmountText(point.difference))
            else ->
                stringResource(R.string.handover_small_expected, formatRupiah(point.expected), signedAmountText(point.difference))
        }
        detail?.let { SmallNote(it) }
        point.note?.let { SmallNote(stringResource(R.string.close_count_note_shown, it)) }
    }
}

// The drawer side: opening cash, cash sales, every cash in and out, drawer expenses by category, and the
// operational expenses as one line apart. The expected and counted cash join it with the blind count (4c).
@Composable
private fun CashSummary(report: ClosingReport) {
    val cash = report.cash
    HorizontalDivider()
    Text(stringResource(R.string.close_cash_title), style = MaterialTheme.typography.titleSmall)
    WrapRow(stringResource(R.string.opening_cash), formatRupiah(report.openingCash))
    if (report.openingChanged) {
        SmallNote(stringResource(R.string.book_opening_changed, formatRupiah(report.openingSuggested ?: 0L)))
        report.openingNote?.let { SmallNote(stringResource(R.string.close_count_note_shown, it)) }
    }
    WrapRow(stringResource(R.string.closing_cash_sales), "+ " + formatRupiah(report.sales.total))
    if (report.refunds.count > 0) {
        WrapRow(stringResource(R.string.refunds_title), "− " + formatRupiah(report.refunds.amount))
    }
    cash.movements.forEach { line ->
        val goingOut = line.direction == CashDirection.OUT
        val kind = stringResource(if (goingOut) R.string.cash_out_title else R.string.cash_in_title)
        WrapRow(
            kind + " · " + stringResource(cashReasonRes(line.reason)),
            (if (goingOut) "− " else "+ ") + formatRupiah(line.amount)
        )
        SmallNote(line.note)
    }
    cash.corrections.forEach { line ->
        val label = stringResource(correctionKindRes(line.kind)) +
            (line.forBook?.let { " · " + stringResource(R.string.correction_for_book, it) } ?: "")
        WrapRow(label, if (line.movesCash) signedAmountText(line.amount) else stringResource(R.string.correction_record_only))
        SmallNote(line.note)
    }
    if (cash.drawerExpenses.isNotEmpty()) {
        WrapRow(stringResource(R.string.closing_daily_expenses), "− " + formatRupiah(cash.drawerTotal))
        cash.drawerExpenses.forEach {
            SmallNote(
                stringResource(R.string.close_expense_line, it.name, it.count, formatRupiah(it.amount))
            )
        }
    }
    cash.lowestExpected?.let {
        Text(
            stringResource(R.string.close_went_negative, formatRupiah(it)),
            style = MaterialTheme.typography.bodySmall,
            color = MaterialTheme.colorScheme.error
        )
    }
    if (cash.operationalTotal > 0) {
        WrapRow(stringResource(R.string.closing_operational), formatRupiah(cash.operationalTotal))
    }
}

// Like AmountRow, but a long label wraps instead of pushing the amount off the screen.
@Composable
internal fun WrapRow(label: String, value: String) {
    Row(modifier = Modifier.fillMaxWidth()) {
        Text(label, style = MaterialTheme.typography.bodyLarge, modifier = Modifier.weight(1f).padding(end = 12.dp))
        Text(value, style = MaterialTheme.typography.bodyLarge)
    }
}

@Composable
internal fun SmallNote(text: String) {
    Text(
        text,
        style = MaterialTheme.typography.bodySmall,
        color = MaterialTheme.colorScheme.onSurfaceVariant
    )
}
