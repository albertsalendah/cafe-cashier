package com.albertsalendah.cafecashier.ui.book

import android.content.Context
import com.albertsalendah.cafecashier.R
import com.albertsalendah.cafecashier.data.db.CashDirection
import com.albertsalendah.cafecashier.data.db.CountKind
import com.albertsalendah.cafecashier.data.db.HandoverResult
import com.albertsalendah.cafecashier.domain.BookOutcomes
import com.albertsalendah.cafecashier.domain.ClosingReport
import com.albertsalendah.cafecashier.domain.PdfDoc
import com.albertsalendah.cafecashier.domain.PdfRow
import com.albertsalendah.cafecashier.domain.PdfSection
import com.albertsalendah.cafecashier.ui.audit.auditActionRes
import com.albertsalendah.cafecashier.ui.cash.cashReasonRes
import com.albertsalendah.cafecashier.ui.cash.correctionKindRes
import com.albertsalendah.cafecashier.ui.formatBillTime
import com.albertsalendah.cafecashier.ui.formatEpochDay
import com.albertsalendah.cafecashier.ui.formatRupiah
import com.albertsalendah.cafecashier.ui.order.billDateText

// The PDF of one closed book, made from the frozen closing report (Phase 6b); nothing is recalculated. It
// carries everything the report shows on screen, drawer figures included (the Books list is Admin only).
// Same plain "+" and "-" signs as the Reports PDF.
fun buildClosingPdfDoc(
    context: Context,
    report: ClosingReport,
    storeName: String,
    outcomes: BookOutcomes?
): PdfDoc {
    fun s(res: Int) = context.getString(res)
    fun s(res: Int, vararg args: Any) = context.getString(res, *args)
    fun plural(count: Int) = context.resources.getQuantityString(R.plurals.sales_count, count, count)
    fun signed(amount: Long) = (if (amount < 0) "-" else "+") + formatRupiah(kotlin.math.abs(amount))
    fun action(code: String) = auditActionRes(code)?.let(context::getString) ?: code
    val unknown = s(R.string.book_unknown_person)
    val sections = mutableListOf<PdfSection>()

    // ---- The book ----
    val book = mutableListOf<PdfRow>()
    book += PdfRow(s(R.string.book_opened_line, formatBillTime(report.openedAt), report.openedBy ?: unknown), "")
    book += PdfRow(s(R.string.book_closed_line, formatBillTime(report.closedAt), report.closedBy ?: unknown), "")
    if (report.spansDays > 1) book += PdfRow(s(R.string.close_spans_days, report.spansDays), "")
    if (report.closedByStaff && report.unreviewedAtClose > 0) {
        book += PdfRow(
            context.resources.getQuantityString(
                R.plurals.close_unreviewed, report.unreviewedAtClose, report.unreviewedAtClose
            ),
            ""
        )
    }
    sections += PdfSection(s(R.string.books_pdf_book), book)

    // ---- Sales ----
    val sales = mutableListOf<PdfRow>()
    val x = report.sales
    sales += PdfRow(s(R.string.close_sales_count), x.paidCount.toString())
    if (x.freeCount > 0) sales += PdfRow(s(R.string.report_free_sales), x.freeCount.toString())
    sales += PdfRow(s(R.string.close_net_sales), formatRupiah(x.netSales), bold = true)
    if (x.productDiscounts + x.orderDiscounts > 0) {
        sales += PdfRow(s(R.string.close_discounts), "-" + formatRupiah(x.productDiscounts + x.orderDiscounts))
    }
    if (x.tax != 0L) sales += PdfRow(s(R.string.report_tax_collected), formatRupiah(x.tax))
    if (x.service != 0L) sales += PdfRow(s(R.string.report_service_collected), formatRupiah(x.service))
    if (x.rounding != 0L) sales += PdfRow(s(R.string.rounding), signed(x.rounding))
    sales += PdfRow(s(R.string.close_total), formatRupiah(x.total), bold = true)
    if (report.voided.count > 0) {
        sales += PdfRow(s(R.string.close_voided, report.voided.count), formatRupiah(report.voided.total))
    }
    if (report.carried.count > 0) {
        sales += PdfRow(s(R.string.close_carried, report.carried.count), formatRupiah(report.carried.total))
    }
    if (report.cancelled.count > 0) {
        sales += PdfRow(s(R.string.close_cancelled, report.cancelled.count), formatRupiah(report.cancelled.total))
    }
    sections += PdfSection(s(R.string.report_sales_section), sales)

    // ---- Refunds ----
    if (report.refunds.count > 0) {
        val rows = mutableListOf<PdfRow>()
        report.refunds.lines.forEach { line ->
            rows += PdfRow(
                s(R.string.refund_of_bill, context.getString(R.string.bill_number, line.billNumber, billDateText(line.billDate))),
                "-" + formatRupiah(line.amount)
            )
            val detail = listOfNotNull(line.fromBook?.let { s(R.string.refund_sold_in_book, it) }, line.reason)
            if (detail.isNotEmpty()) rows += PdfRow("  " + detail.joinToString(" · "), "")
        }
        rows += PdfRow(s(R.string.refund_total_line, report.refunds.count), "-" + formatRupiah(report.refunds.amount))
        rows += PdfRow(s(R.string.close_net_after_refunds), formatRupiah(report.netAfterRefunds), bold = true)
        sections += PdfSection(s(R.string.refunds_title), rows)
    }

    // ---- By date, discounts, cashiers ----
    if (report.dates.size > 1) {
        sections += PdfSection(
            s(R.string.book_dates_title),
            report.dates.map { PdfRow(formatEpochDay(it.date) + " · " + plural(it.count), formatRupiah(it.netSales)) }
        )
    }
    if (report.discounts.isNotEmpty()) {
        sections += PdfSection(
            s(R.string.report_discounts_title),
            report.discounts.map {
                PdfRow(
                    s(R.string.report_discount_line, it.name ?: s(R.string.report_discount_unnamed), it.count),
                    "-" + formatRupiah(it.amount)
                )
            }
        )
    }
    if (report.cashiers.isNotEmpty()) {
        sections += PdfSection(
            s(R.string.report_cashiers_title),
            report.cashiers.map {
                PdfRow((it.name ?: s(R.string.report_not_recorded)) + " · " + plural(it.count), formatRupiah(it.netSales))
            }
        )
    }

    // ---- Drawer ----
    val cash = report.cash
    val drawer = mutableListOf<PdfRow>()
    drawer += PdfRow(s(R.string.opening_cash), formatRupiah(report.openingCash))
    if (report.openingChanged) {
        drawer += PdfRow("  " + s(R.string.book_opening_changed, formatRupiah(report.openingSuggested ?: 0L)), "")
        report.openingNote?.let { drawer += PdfRow("  " + s(R.string.close_count_note_shown, it), "") }
    }
    drawer += PdfRow(s(R.string.closing_cash_sales), "+" + formatRupiah(x.total))
    if (report.refunds.count > 0) drawer += PdfRow(s(R.string.refunds_title), "-" + formatRupiah(report.refunds.amount))
    cash.movements.forEach { line ->
        val out = line.direction == CashDirection.OUT
        drawer += PdfRow(
            s(if (out) R.string.cash_out_title else R.string.cash_in_title) + " · " + s(cashReasonRes(line.reason)),
            (if (out) "-" else "+") + formatRupiah(line.amount)
        )
        drawer += PdfRow("  " + line.note, "")
    }
    cash.corrections.forEach { line ->
        val label = s(correctionKindRes(line.kind)) +
            (line.forBook?.let { " · " + s(R.string.correction_for_book, it) } ?: "")
        drawer += PdfRow(label, if (line.movesCash) signed(line.amount) else s(R.string.correction_record_only))
        drawer += PdfRow("  " + line.note, "")
    }
    if (cash.drawerExpenses.isNotEmpty()) {
        drawer += PdfRow(s(R.string.closing_daily_expenses), "-" + formatRupiah(cash.drawerTotal))
        cash.drawerExpenses.forEach {
            drawer += PdfRow("  " + s(R.string.close_expense_line, it.name, it.count, formatRupiah(it.amount)), "")
        }
    }
    cash.lowestExpected?.let { drawer += PdfRow(s(R.string.close_went_negative, formatRupiah(it)), "") }
    if (cash.operationalTotal > 0) drawer += PdfRow(s(R.string.closing_operational), formatRupiah(cash.operationalTotal))
    sections += PdfSection(s(R.string.close_cash_title), drawer)

    report.count?.let { c ->
        val rows = mutableListOf<PdfRow>()
        rows += PdfRow(
            s(if (c.sinceLastCount) R.string.closing_expected_since_count else R.string.closing_expected),
            formatRupiah(c.expected)
        )
        rows += PdfRow(s(R.string.close_counted), formatRupiah(c.counted))
        rows += PdfRow(s(R.string.close_difference), signed(c.difference), bold = true)
        c.note?.let { rows += PdfRow("  " + s(R.string.close_count_note_shown, it), "") }
        if (c.takenOut > 0) rows += PdfRow(s(R.string.close_out_label), "-" + formatRupiah(c.takenOut))
        rows += PdfRow(s(R.string.close_left_in_drawer), formatRupiah(c.leftInDrawer))
        sections += PdfSection(s(R.string.close_count_summary_title), rows)
    }

    report.handover?.takeIf { !it.enabled || it.checkpoints.isNotEmpty() }?.let { h ->
        val rows = mutableListOf<PdfRow>()
        if (!h.enabled) rows += PdfRow(s(R.string.handover_off_note), "")
        h.checkpoints.forEach { point ->
            val name = point.by ?: s(R.string.handover_unknown)
            val label = when {
                point.kind == CountKind.HANDOVER_OUT -> s(R.string.handover_line_out, name)
                point.noOutgoing -> s(R.string.handover_line_alone, name)
                point.result == HandoverResult.DISPUTED -> s(R.string.handover_line_disputed, name)
                else -> s(R.string.handover_line_accepted, name)
            }
            rows += PdfRow(label, formatRupiah(point.counted))
            if (!(point.kind == CountKind.HANDOVER_IN && point.result == HandoverResult.ACCEPTED)) {
                val detail = if (point.result == HandoverResult.DISPUTED) R.string.handover_small_disputed
                else R.string.handover_small_expected
                rows += PdfRow("  " + s(detail, formatRupiah(point.expected), signed(point.difference)), "")
            }
            point.note?.let { rows += PdfRow("  " + s(R.string.close_count_note_shown, it), "") }
        }
        sections += PdfSection(s(R.string.handover_title), rows)
    }

    // ---- Pricing changes, rejected and not reviewed ----
    if (report.pricingChanges.isNotEmpty()) {
        sections += PdfSection(
            s(R.string.book_pricing_title),
            report.pricingChanges.map { PdfRow(pricingChangeLine(context, it), "") }
        )
    }
    if (report.rejected.isNotEmpty()) {
        sections += PdfSection(
            s(R.string.close_rejected_title),
            report.rejected.flatMap { item ->
                listOfNotNull(
                    PdfRow(action(item.action), item.amount?.let(::formatRupiah).orEmpty()),
                    item.note?.let { PdfRow("  $it", "") }
                )
            }
        )
    }
    if (outcomes != null && report.unreviewedAtClose > 0) {
        val c = outcomes.counts
        val rows = mutableListOf(PdfRow(s(R.string.books_outcomes_line, c.approved, c.rejected, c.waiting), ""))
        outcomes.rejected.forEach { item ->
            rows += PdfRow(action(item.action), item.amount?.let(::formatRupiah).orEmpty())
            item.note?.let { rows += PdfRow("  $it", "") }
        }
        sections += PdfSection(s(R.string.books_outcomes_title), rows)
    }

    val title = storeName.ifEmpty { s(R.string.books_pdf_title) }
    val subtitle = (if (storeName.isNotEmpty()) s(R.string.books_pdf_title) + " · " else "") + report.bookLabel
    return PdfDoc(title, subtitle, sections)
}
