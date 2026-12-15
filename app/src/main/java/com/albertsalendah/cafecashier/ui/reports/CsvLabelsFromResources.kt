package com.albertsalendah.cafecashier.ui.reports

import android.content.Context
import com.albertsalendah.cafecashier.R
import com.albertsalendah.cafecashier.domain.CsvLabels

// The words of the CSV files in the app's current language (strings_csv.xml). If a translation ever has
// the wrong number of columns, the English words are used instead of writing a broken file.
fun csvLabels(context: Context): CsvLabels {
    val r = context.resources
    val labels = CsvLabels(
        salesHeader = r.getStringArray(R.array.csv_sales_header).toList(),
        productsHeader = r.getStringArray(R.array.csv_products_header).toList(),
        expensesHeader = r.getStringArray(R.array.csv_expenses_header).toList(),
        cashHeader = r.getStringArray(R.array.csv_cash_header).toList(),
        countsHeader = r.getStringArray(R.array.csv_counts_header).toList(),
        auditHeader = r.getStringArray(R.array.csv_audit_header).toList(),
        paid = r.getString(R.string.csv_paid),
        voided = r.getString(R.string.csv_voided),
        refund = r.getString(R.string.csv_refund),
        active = r.getString(R.string.csv_active),
        cancelled = r.getString(R.string.csv_cancelled),
        dineIn = r.getString(R.string.csv_dine_in),
        takeaway = r.getString(R.string.csv_takeaway),
        dailyCash = r.getString(R.string.csv_daily_cash),
        operational = r.getString(R.string.csv_operational),
        yes = r.getString(R.string.csv_yes),
        no = r.getString(R.string.csv_no),
        cashIn = r.getString(R.string.csv_cash_in),
        cashOut = r.getString(R.string.csv_cash_out),
        correction = r.getString(R.string.csv_correction)
    )
    return if (labels.isComplete) labels else CsvLabels.ENGLISH
}
