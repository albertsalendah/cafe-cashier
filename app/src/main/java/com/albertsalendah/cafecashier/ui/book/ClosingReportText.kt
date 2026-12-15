package com.albertsalendah.cafecashier.ui.book

import android.content.Context
import com.albertsalendah.cafecashier.R
import com.albertsalendah.cafecashier.domain.AUDIT_NOT_SET
import com.albertsalendah.cafecashier.domain.AuditField
import com.albertsalendah.cafecashier.domain.ReportPricingChange
import com.albertsalendah.cafecashier.ui.audit.auditFieldRes
import com.albertsalendah.cafecashier.ui.formatBillTime
import com.albertsalendah.cafecashier.ui.formatRupiah

private val PERCENT_PRICING = setOf(AuditField.TAX_PERCENT, AuditField.SERVICE_PERCENT)

/** "Tax rate: 0% → 10% (at 15:02)": one pricing change made while a book was open (Q47), on screen and in the PDF. */
fun pricingChangeLine(context: Context, change: ReportPricingChange): String {
    fun value(v: String?): String = when {
        v == null || v == AUDIT_NOT_SET -> context.getString(R.string.audit_value_none)
        v == "true" -> context.getString(R.string.audit_on)
        v == "false" -> context.getString(R.string.audit_off)
        change.field in PERCENT_PRICING -> "$v%"
        change.field == AuditField.ROUNDING_STEP -> v.toLongOrNull()?.let(::formatRupiah) ?: v
        change.field == AuditField.ROUNDING_MODE -> when (v) {
            "UP" -> context.getString(R.string.audit_rounding_up)
            "NEAREST" -> context.getString(R.string.audit_rounding_nearest)
            "DOWN" -> context.getString(R.string.audit_rounding_down)
            else -> v
        }
        else -> v
    }
    val field = auditFieldRes(change.field)?.let(context::getString) ?: change.field
    return context.getString(
        R.string.book_pricing_change_line,
        field, value(change.oldValue), value(change.newValue), formatBillTime(change.at)
    )
}
