package com.albertsalendah.cafecashier.ui.order

import androidx.compose.runtime.Composable
import androidx.compose.ui.res.stringResource
import com.albertsalendah.cafecashier.R
import com.albertsalendah.cafecashier.data.db.OrderType
import com.albertsalendah.cafecashier.data.db.Sale
import com.albertsalendah.cafecashier.domain.OrderDraft
import java.time.LocalDate
import java.time.format.DateTimeFormatter
import java.util.Locale

// The date part of a bill number: "1 Dec", or "1 Dec 2025" when it is not the current year (design D2).
fun billDateText(businessDate: Long, currentYear: Int = LocalDate.now().year, locale: Locale = Locale.getDefault()): String {
    val date = LocalDate.ofEpochDay(businessDate)
    val pattern = if (date.year == currentYear) "d MMM" else "d MMM yyyy"
    return date.format(DateTimeFormatter.ofPattern(pattern, locale))
}

// "#17 · 1 Dec": the short bill number of its business date (Q48).
@Composable
fun billNumberText(number: Int, businessDate: Long): String =
    stringResource(R.string.bill_number, number, billDateText(businessDate))

@Composable
fun billNumberText(sale: Sale): String = billNumberText(sale.billNumber, sale.businessDate)

// "Bill #17 · 1 Dec"
@Composable
fun billTitle(sale: Sale): String = stringResource(R.string.bill_title, billNumberText(sale))

// "Bill #3 · 1 Dec" or, for a Dine in bill with a table, "Bill #3 · 1 Dec · Table A3". Only meant for a
// draft that came from a saved bill; for a new order it returns "New order".
@Composable
fun billLabel(draft: OrderDraft): String {
    val number = draft.billNumber
    val date = draft.businessDate
    if (draft.saleId == null || number == null || date == null) return stringResource(R.string.new_order)
    val bill = stringResource(R.string.bill_title, billNumberText(number, date))
    val table = draft.tableNumber.trim()
    return if (draft.orderType == OrderType.DINE_IN && table.isNotEmpty()) {
        bill + " · " + stringResource(R.string.bill_table, table)
    } else {
        bill
    }
}
