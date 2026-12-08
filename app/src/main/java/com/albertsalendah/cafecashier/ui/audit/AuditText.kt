package com.albertsalendah.cafecashier.ui.audit

import androidx.annotation.StringRes
import androidx.compose.runtime.Composable
import androidx.compose.ui.res.stringResource
import com.albertsalendah.cafecashier.R
import com.albertsalendah.cafecashier.data.db.ReviewStatus
import com.albertsalendah.cafecashier.domain.AUDIT_NOT_SET
import com.albertsalendah.cafecashier.domain.AUDIT_NO_LIMIT
import com.albertsalendah.cafecashier.domain.AUDIT_VIA_RECOVERY_CODE
import com.albertsalendah.cafecashier.domain.AuditAction
import com.albertsalendah.cafecashier.domain.AuditField
import com.albertsalendah.cafecashier.domain.UserRole
import com.albertsalendah.cafecashier.ui.formatRupiah
import com.albertsalendah.cafecashier.ui.order.billNumberText
import com.albertsalendah.cafecashier.ui.users.roleName

// Turns the stored codes of the change log into words, in the language chosen now. The log itself is
// language-neutral (see domain/AuditRules.kt). An unknown code (a newer app wrote it) shows as it is.

@StringRes
fun auditActionRes(action: String): Int? = when (action) {
    AuditAction.FIRST_ADMIN_CREATED -> R.string.audit_action_first_admin
    AuditAction.USER_CREATED -> R.string.audit_action_user_created
    AuditAction.USER_RENAMED -> R.string.audit_action_user_renamed
    AuditAction.USER_ROLE_CHANGED -> R.string.audit_action_role_changed
    AuditAction.USER_DEACTIVATED -> R.string.audit_action_deactivated
    AuditAction.USER_REACTIVATED -> R.string.audit_action_reactivated
    AuditAction.ACCESS_CHANGED -> R.string.audit_action_access_changed
    AuditAction.PIN_CHANGED -> R.string.audit_action_pin_changed
    AuditAction.RECOVERY_CODE_RENEWED -> R.string.audit_action_recovery_renewed
    AuditAction.SETTING_CHANGED -> R.string.audit_action_setting_changed
    AuditAction.SALE_VOIDED -> R.string.audit_action_sale_voided
    AuditAction.BILL_CANCELLED -> R.string.audit_action_bill_cancelled
    AuditAction.STAFF_DISCOUNT -> R.string.audit_action_staff_discount
    AuditAction.DISCOUNT_CREATED -> R.string.audit_action_discount_created
    AuditAction.DISCOUNT_RENAMED -> R.string.audit_action_discount_renamed
    AuditAction.DISCOUNT_PERCENT_CHANGED -> R.string.audit_action_discount_percent_changed
    AuditAction.DISCOUNT_HIDDEN -> R.string.audit_action_discount_hidden
    AuditAction.DISCOUNT_RESTORED -> R.string.audit_action_discount_restored
    AuditAction.BOOK_OPENED -> R.string.audit_action_book_opened
    AuditAction.BOOK_CLOSED -> R.string.audit_action_book_closed
    else -> null
}

@StringRes
fun auditFieldRes(field: String): Int? = when (field) {
    AuditField.NAME -> R.string.audit_field_name
    AuditField.ROLE -> R.string.audit_field_role
    AuditField.CAN_OPEN_BOOK -> R.string.access_open_book
    AuditField.CAN_ADD_EXPENSE -> R.string.access_add_expense
    AuditField.EXPENSE_CAP_EACH -> R.string.access_cap_expense_each
    AuditField.EXPENSE_CAP_PER_BOOK -> R.string.access_cap_expense_book
    AuditField.CAN_APPLY_DISCOUNT -> R.string.audit_field_apply_discount
    AuditField.DISCOUNT_CAP_PERCENT -> R.string.audit_field_discount_percent
    AuditField.DISCOUNT_CAP_PER_BOOK -> R.string.audit_field_discount_book
    AuditField.CAN_CLOSE_BOOK -> R.string.access_close_book
    AuditField.TAX_PERCENT -> R.string.audit_field_tax
    AuditField.PRICES_INCLUDE_TAX -> R.string.audit_field_prices_include_tax
    AuditField.SERVICE_PERCENT -> R.string.audit_field_service
    AuditField.SERVICE_ON_DINE_IN -> R.string.audit_field_service_dine_in
    AuditField.TAX_ON_SERVICE -> R.string.audit_field_tax_on_service
    AuditField.ROUNDING_STEP -> R.string.audit_field_rounding_step
    AuditField.ROUNDING_MODE -> R.string.audit_field_rounding_mode
    AuditField.NEW_DAY_HOUR -> R.string.audit_field_new_day
    AuditField.HANDOVER_ENABLED -> R.string.audit_field_handover
    AuditField.COUNT_TOLERANCE -> R.string.audit_field_tolerance
    AuditField.IDLE_LOCK_MINUTES -> R.string.audit_field_idle_lock
    AuditField.ORDER_DISCOUNT -> R.string.audit_field_order_discount
    AuditField.DISCOUNT_PERCENT -> R.string.audit_field_discount_preset_percent
    else -> null
}

private val RUPIAH_FIELDS = setOf(
    AuditField.EXPENSE_CAP_EACH, AuditField.EXPENSE_CAP_PER_BOOK, AuditField.DISCOUNT_CAP_PER_BOOK,
    AuditField.ROUNDING_STEP, AuditField.COUNT_TOLERANCE
)

private val PERCENT_FIELDS = setOf(
    AuditField.DISCOUNT_CAP_PERCENT, AuditField.TAX_PERCENT, AuditField.SERVICE_PERCENT,
    AuditField.DISCOUNT_PERCENT
)

@Composable
fun auditActionTitle(action: String): String = auditActionRes(action)?.let { stringResource(it) } ?: action

@Composable
fun auditFieldLabel(field: String): String = auditFieldRes(field)?.let { stringResource(it) } ?: field

/** One stored value as words: On/Off, "No limit", Rp amounts, percents, an hour, a role. */
@Composable
fun auditValueText(field: String?, value: String?): String {
    val none = stringResource(R.string.audit_value_none)
    if (value == null || value == AUDIT_NOT_SET) return none
    return when {
        value == AUDIT_NO_LIMIT -> stringResource(R.string.audit_no_limit)
        value == "true" -> stringResource(R.string.audit_on)
        value == "false" -> stringResource(R.string.audit_off)
        value == AUDIT_VIA_RECOVERY_CODE -> stringResource(R.string.audit_via_recovery_code)
        field in RUPIAH_FIELDS -> value.toLongOrNull()?.let(::formatRupiah) ?: value
        field in PERCENT_FIELDS -> "$value%"
        field == AuditField.NEW_DAY_HOUR -> value.toIntOrNull()?.let { "%02d:00".format(it) } ?: value
        field == AuditField.IDLE_LOCK_MINUTES -> when (val minutes = value.toIntOrNull()) {
            null -> value
            0 -> stringResource(R.string.audit_off)
            else -> stringResource(R.string.audit_minutes, minutes)
        }
        field == AuditField.ROUNDING_MODE -> when (value) {
            "UP" -> stringResource(R.string.audit_rounding_up)
            "NEAREST" -> stringResource(R.string.audit_rounding_nearest)
            "DOWN" -> stringResource(R.string.audit_rounding_down)
            else -> value
        }
        field == AuditField.ROLE -> UserRole.entries.firstOrNull { it.name == value }?.let { roleName(it) } ?: value
        else -> value
    }
}

@Composable
fun auditStatusLabel(status: ReviewStatus): String = stringResource(
    when (status) {
        ReviewStatus.NONE -> R.string.audit_status_logged
        ReviewStatus.PENDING -> R.string.audit_status_pending
        ReviewStatus.APPROVED -> R.string.audit_status_approved
        ReviewStatus.REJECTED -> R.string.audit_status_rejected
    }
)

/** "Bill #17 · 1 Dec" or "Sari": what the entry is about, when it points at a sale or a person. */
@Composable
fun auditTargetText(row: AuditRow): String? = when {
    row.bill != null -> stringResource(R.string.bill_title, billNumberText(row.bill.billNumber, row.bill.businessDate))
    row.userName != null -> row.userName
    else -> null
}

/** The one-line detail of a row: "Max discount %: 10% → No limit", "Rp 25.000", ... */
@Composable
fun auditDetailLine(row: AuditRow): String? {
    val e = row.entry
    val field = e.field
    val changed = if (field != null && (e.oldValue != null || e.newValue != null)) {
        if (e.oldValue == null) {
            stringResource(R.string.audit_value_set, auditFieldLabel(field), auditValueText(field, e.newValue))
        } else {
            stringResource(
                R.string.audit_value_change,
                auditFieldLabel(field), auditValueText(field, e.oldValue), auditValueText(field, e.newValue)
            )
        }
    } else if (field == null && e.newValue != null) {
        auditValueText(null, e.newValue)    // e.g. a PIN changed with the recovery code
    } else {
        null
    }
    val amount = e.amount?.let(::formatRupiah)
    return listOfNotNull(changed, amount).takeIf { it.isNotEmpty() }?.joinToString(" · ")
}
