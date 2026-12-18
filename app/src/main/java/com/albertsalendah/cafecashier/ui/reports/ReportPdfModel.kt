package com.albertsalendah.cafecashier.ui.reports

import android.content.Context
import com.albertsalendah.cafecashier.R
import com.albertsalendah.cafecashier.domain.CategoryExpense
import com.albertsalendah.cafecashier.domain.PdfDoc
import com.albertsalendah.cafecashier.domain.PdfRow
import com.albertsalendah.cafecashier.domain.PdfSection
import com.albertsalendah.cafecashier.domain.sharePercent
import com.albertsalendah.cafecashier.ui.formatEpochDay
import com.albertsalendah.cafecashier.ui.formatRupiah

const val PDF_TOP_PRODUCTS = 20

// "16 Nov 2026" for one day, "10 Nov 2026 – 16 Nov 2026" for a span.
fun rangeText(context: Context, from: Long, to: Long): String =
    if (from == to) formatEpochDay(from)
    else context.getString(R.string.report_range_span, formatEpochDay(from), formatEpochDay(to))

// The same figures as the Reports screen, worded for print. The PDF lists the top 20 products and always
// carries the category, add-on, order type, cashier and discount cards (when they have lines).
fun buildReportPdfDoc(context: Context, ui: ReportUiState): PdfDoc {
    val f = ui.figures
    val h = f.headline
    val e = f.expenses
    val sections = mutableListOf<PdfSection>()
    fun plural(count: Int) = context.resources.getQuantityString(R.plurals.sales_count, count, count)

    val sales = mutableListOf<PdfRow>()
    sales += PdfRow(context.getString(R.string.report_net_sales), formatRupiah(h.netSales), bold = true)
    sales += PdfRow(context.getString(R.string.report_sale_count), h.saleCount.toString())
    if (h.freeCount > 0) sales += PdfRow(context.getString(R.string.report_free_sales), h.freeCount.toString())
    sales += PdfRow(context.getString(R.string.report_average_net), formatRupiah(h.averageSale))
    sales += PdfRow(context.getString(R.string.report_gross), formatRupiah(h.gross))
    if (h.productDiscounts > 0) {
        sales += PdfRow(context.getString(R.string.product_discounts), "-" + formatRupiah(h.productDiscounts))
    }
    if (h.orderDiscounts > 0) {
        sales += PdfRow(context.getString(R.string.order_discount_label), "-" + formatRupiah(h.orderDiscounts))
    }
    if (f.refunds.count > 0) {
        sales += PdfRow(
            context.getString(R.string.report_refunds_line, plural(f.refunds.count)),
            "-" + formatRupiah(f.refunds.net)
        )
    }
    if (h.tax != 0L) sales += PdfRow(context.getString(R.string.report_tax_collected), formatRupiah(h.tax))
    if (h.service != 0L) sales += PdfRow(context.getString(R.string.report_service_collected), formatRupiah(h.service))
    if (h.rounding != 0L) {
        val sign = if (h.rounding > 0) "+" else "-"
        sales += PdfRow(context.getString(R.string.rounding), sign + formatRupiah(kotlin.math.abs(h.rounding)))
    }
    sales += PdfRow(context.getString(R.string.report_total_collected), formatRupiah(h.totalCollected), bold = true)
    sections += PdfSection(context.getString(R.string.report_sales_section), sales)

    val expenses = mutableListOf<PdfRow>()
    fun group(titleRes: Int, total: Long, categories: List<CategoryExpense>) {
        expenses += PdfRow(context.getString(titleRes), formatRupiah(total), bold = true)
        categories.forEach {
            expenses += PdfRow(
                "  " + context.getString(R.string.report_category_share, it.categoryName, sharePercent(it.total, total)),
                formatRupiah(it.total)
            )
        }
    }
    group(R.string.expense_pool_daily, e.dailyCash, e.drawerCategories)
    group(R.string.expense_pool_operational, e.operational, e.operationalCategories)
    expenses += PdfRow(context.getString(R.string.report_total), formatRupiah(e.total), bold = true)
    sections += PdfSection(context.getString(R.string.report_expenses_section), expenses)

    sections += PdfSection(
        context.getString(R.string.report_balance),
        listOf(
            PdfRow(context.getString(R.string.report_cash_balance), formatRupiah(f.cashBalance), bold = true),
            PdfRow(context.getString(R.string.report_after_operational), formatRupiah(f.afterOperational), bold = true)
        )
    )

    if (f.voided.count > 0) {
        sections += PdfSection(
            context.getString(R.string.report_voided_section),
            listOf(PdfRow(context.getString(R.string.report_voided_count, f.voided.count), formatRupiah(f.voided.total)))
        )
    }

    if (f.range.dayCount > 1 && f.perDay.isNotEmpty()) {
        sections += PdfSection(
            context.getString(R.string.report_per_day),
            f.perDay.map {
                PdfRow(
                    formatEpochDay(it.date) + "  (" + context.getString(R.string.report_sales_n, it.count) + ")",
                    formatRupiah(it.netSales)
                )
            }
        )
    }

    if (f.products.isNotEmpty()) {
        sections += PdfSection(
            context.getString(R.string.report_top_products),
            f.products.take(PDF_TOP_PRODUCTS).mapIndexed { i, p ->
                PdfRow("${i + 1}. ${p.name}  ×${p.quantity}", formatRupiah(p.revenue))
            }
        )
    }

    if (f.categories.isNotEmpty()) {
        sections += PdfSection(
            context.getString(R.string.report_categories_title),
            f.categories.map {
                PdfRow(
                    it.name.ifBlank { context.getString(R.string.report_no_category) } + "  ×${it.quantity}",
                    formatRupiah(it.revenue)
                )
            }
        )
    }
    if (f.addOns.isNotEmpty()) {
        sections += PdfSection(
            context.getString(R.string.report_add_ons_title),
            listOf(PdfRow(context.getString(R.string.report_add_ons_total), formatRupiah(f.addOnRevenue), bold = true)) +
                f.addOns.take(PDF_TOP_PRODUCTS).map { PdfRow("${it.name}  ×${it.quantity}", formatRupiah(it.revenue)) }
        )
    }
    if (f.orderTypes.isNotEmpty()) {
        sections += PdfSection(
            context.getString(R.string.report_order_types_title),
            f.orderTypes.map {
                val name = context.getString(
                    if (it.type == "TAKEAWAY") R.string.order_type_takeaway else R.string.order_type_dine_in
                )
                PdfRow("$name · ${plural(it.count)}", formatRupiah(it.netSales))
            }
        )
    }
    if (f.cashiers.isNotEmpty()) {
        sections += PdfSection(
            context.getString(R.string.report_cashiers_title),
            f.cashiers.map {
                PdfRow(
                    (it.name ?: context.getString(R.string.report_not_recorded)) + " · " + plural(it.count),
                    formatRupiah(it.netSales)
                )
            }
        )
    }
    if (f.discounts.isNotEmpty()) {
        sections += PdfSection(
            context.getString(R.string.report_discounts_title),
            f.discounts.map {
                PdfRow(
                    context.getString(
                        R.string.report_discount_line,
                        it.name ?: context.getString(R.string.report_discount_unnamed),
                        it.count
                    ),
                    "-" + formatRupiah(it.amount)
                )
            }
        )
    }

    val title = ui.storeName.ifEmpty { context.getString(R.string.report_pdf_title) }
    val subtitle = buildString {
        if (ui.storeName.isNotEmpty()) append(context.getString(R.string.report_pdf_title)).append(" · ")
        append(rangeText(context, f.range.fromDay, f.range.toDay))
    }
    return PdfDoc(title, subtitle, sections)
}
