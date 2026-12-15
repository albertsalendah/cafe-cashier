package com.albertsalendah.cafecashier.domain

// Small shared pieces of the Reports screen, the CSV files and the PDF. All amounts are whole rupiah. The
// figures of a range come from database totals (data/db/ReportDao, Phase 6a) and are put together in
// ReportFigures.kt.

// [revenue] is after the product discount but before any order discount and tax (those belong to the
// whole sale, not to a product).
data class ProductSales(val productId: Long, val name: String, val quantity: Int, val revenue: Long)

data class CategoryExpense(val categoryName: String, val total: Long)

// Each kind lists its own categories, biggest first (Q45). A category's share is of its own kind's total.
data class ExpenseSummary(
    val dailyCash: Long,
    val operational: Long,
    val drawerCategories: List<CategoryExpense>,
    val operationalCategories: List<CategoryExpense>
) {
    val total: Long get() = dailyCash + operational
}

/** [part] as a whole percent of [whole], rounded half up; 0 when there is nothing to share. */
fun sharePercent(part: Long, whole: Long): Int =
    if (whole <= 0L) 0 else ((part * 100 + whole / 2) / whole).toInt()

// One line's revenue: price x quantity minus the product discount, rounded half up once per line,
// exactly like calculateSale does for productDiscountTotal. The product and category totals in
// ReportDao use the same formula in SQL.
fun lineNetAmount(unitPrice: Long, quantity: Int, discountPercent: Int): Long {
    val gross = unitPrice * quantity
    val discount = (gross * discountPercent.toLong().coerceIn(0L, 100L) + 50L) / 100L
    return gross - discount
}
