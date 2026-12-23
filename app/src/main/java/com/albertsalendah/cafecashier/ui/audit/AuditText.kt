package com.albertsalendah.cafecashier.ui.audit

import androidx.annotation.StringRes
import androidx.compose.runtime.Composable
import androidx.compose.ui.res.stringResource
import com.albertsalendah.cafecashier.R
import com.albertsalendah.cafecashier.data.db.CorrectionKind
import com.albertsalendah.cafecashier.data.db.CorrectionRef
import com.albertsalendah.cafecashier.data.db.ReviewStatus
import com.albertsalendah.cafecashier.domain.AUDIT_NEGATIVE_CASH
import com.albertsalendah.cafecashier.domain.AUDIT_NOT_SET
import com.albertsalendah.cafecashier.domain.AUDIT_NO_LIMIT
import com.albertsalendah.cafecashier.domain.AUDIT_VIA_RECOVERY_CODE
import com.albertsalendah.cafecashier.domain.AuditAction
import com.albertsalendah.cafecashier.domain.AuditField
import com.albertsalendah.cafecashier.domain.UserRole
import com.albertsalendah.cafecashier.domain.bookLabel
import com.albertsalendah.cafecashier.ui.backup.formatBackupTime
import com.albertsalendah.cafecashier.ui.book.signedAmountText
import com.albertsalendah.cafecashier.ui.cash.cashReasonRes
import com.albertsalendah.cafecashier.ui.cash.correctionKindRes
import com.albertsalendah.cafecashier.ui.formatEpochDay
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
    AuditAction.BACKUP_RESTORED -> R.string.audit_action_backup_restored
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
    AuditAction.OPENING_CASH_CHANGED -> R.string.audit_action_opening_changed
    AuditAction.EXPENSE_ADDED -> R.string.audit_action_expense_added
    AuditAction.EXPENSE_CANCELLED -> R.string.audit_action_expense_cancelled
    AuditAction.CASH_IN -> R.string.audit_action_cash_in
    AuditAction.CASH_OUT -> R.string.audit_action_cash_out
    AuditAction.HANDOVER_DISPUTED -> R.string.audit_action_handover_disputed
    AuditAction.HANDOVER_NO_OUTGOING -> R.string.audit_action_handover_no_outgoing
    AuditAction.CORRECTION_ADDED -> R.string.audit_action_correction_added
    AuditAction.REFUND_ISSUED -> R.string.audit_action_refund_issued
    AuditAction.CART_DISCARDED -> R.string.audit_action_cart_discarded
    AuditAction.CART_LOST -> R.string.audit_action_cart_lost
    AuditAction.MENU_CREATED -> R.string.audit_action_menu_created
    AuditAction.MENU_CHANGED -> R.string.audit_action_menu_changed
    AuditAction.MENU_HIDDEN -> R.string.audit_action_menu_hidden
    AuditAction.MENU_RESTORED -> R.string.audit_action_menu_restored
    AuditAction.MENU_DELETED -> R.string.audit_action_menu_deleted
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
    AuditField.BACKUP_MADE_AT -> R.string.audit_field_backup_made_at
    AuditField.ORDER_DISCOUNT -> R.string.audit_field_order_discount
    AuditField.DISCOUNT_PERCENT -> R.string.audit_field_discount_preset_percent
    AuditField.OPENING_CASH -> R.string.opening_cash
    AuditField.CORRECTION_KIND -> R.string.audit_field_correction_kind
    AuditField.CART_ITEMS -> R.string.audit_field_cart_items
    AuditField.PRICE -> R.string.audit_field_price
    AuditField.CATEGORY -> R.string.audit_field_category
    AuditField.DISCOUNT_START -> R.string.audit_field_discount_start
    AuditField.DISCOUNT_END -> R.string.audit_field_discount_end
    else -> null
}

private val RUPIAH_FIELDS = setOf(
    AuditField.EXPENSE_CAP_EACH, AuditField.EXPENSE_CAP_PER_BOOK, AuditField.DISCOUNT_CAP_PER_BOOK,
    AuditField.ROUNDING_STEP, AuditField.COUNT_TOLERANCE, AuditField.OPENING_CASH, AuditField.PRICE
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
        value == AUDIT_NEGATIVE_CASH -> stringResource(R.string.expense_flag_negative)
        value == "true" -> stringResource(R.string.audit_on)
        value == "false" -> stringResource(R.string.audit_off)
        value == AUDIT_VIA_RECOVERY_CODE -> stringResource(R.string.audit_via_recovery_code)
        field in RUPIAH_FIELDS -> value.toLongOrNull()?.let(::formatRupiah) ?: value
        field in PERCENT_FIELDS -> "$value%"
        field == AuditField.DISCOUNT_START || field == AuditField.DISCOUNT_END ->
            value.toLongOrNull()?.let { formatEpochDay(it) } ?: value
        field == AuditField.BACKUP_MADE_AT -> value.toLongOrNull()?.let(::formatBackupTime) ?: value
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
        field == AuditField.CORRECTION_KIND ->
            CorrectionKind.entries.firstOrNull { it.name == value }?.let { stringResource(correctionKindRes(it)) } ?: value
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

/** The label of the earlier book a correction points at ("2027-004"), or null. */
private fun correctionForBook(ref: CorrectionRef): String? {
    val year = ref.forBookLabelYear ?: return null
    val number = ref.forBookLabelNumber ?: return null
    return bookLabel(year, number)
}

/** "Bill #17 · 1 Dec", "Sari" or "Cleaning supplies · Soap": what the entry is about. */
@Composable
fun auditTargetText(row: AuditRow): String? = when {
    row.bill != null -> stringResource(R.string.bill_title, billNumberText(row.bill.billNumber, row.bill.businessDate))
    row.userName != null -> row.userName
    row.targetName != null -> row.targetName
    row.expense != null -> listOf(row.expense.categoryName, row.expense.name)
        .filter { it.isNotEmpty() }.joinToString(" · ")
    row.cash != null -> stringResource(cashReasonRes(row.cash.reason))
    row.correction != null && correctionForBook(row.correction) != null ->
        stringResource(R.string.correction_for_book, correctionForBook(row.correction).orEmpty())
    else -> null
}

/** The one-line detail of a row: "Max discount %: 10% → No limit", "Rp 25.000", ... */
@Composable
fun auditDetailLine(row: AuditRow): String? {
    val e = row.entry
    val field = e.field
    val refundFlag = stringResource(R.string.expense_flag_negative)
        .takeIf { e.action == AuditAction.REFUND_ISSUED && e.newValue == AUDIT_NEGATIVE_CASH }
    val changed = if (field != null && (e.oldValue != null || e.newValue != null)) {
        if (e.oldValue == null) {
            stringResource(R.string.audit_value_set, auditFieldLabel(field), auditValueText(field, e.newValue))
        } else {
            stringResource(
                R.string.audit_value_change,
                auditFieldLabel(field), auditValueText(field, e.oldValue), auditValueText(field, e.newValue)
            )
        }
    } else if (field == null && e.newValue != null && e.action != AuditAction.REFUND_ISSUED) {
        auditValueText(null, e.newValue)    // e.g. a PIN changed with the recovery code
    } else if (field == null && e.oldValue != null && e.action == AuditAction.MENU_DELETED) {
        e.oldValue                          // the name of an add-on that no longer exists
    } else {
        null
    }
    val amount = e.amount?.let { if (e.action == AuditAction.CORRECTION_ADDED) signedAmountText(it) else formatRupiah(it) }
    // What the Admin should look at on a new expense: drawer below zero, or staff without a receipt photo.
    val added = row.expense?.takeIf { e.action == AuditAction.EXPENSE_ADDED }
    val negative = stringResource(R.string.expense_flag_negative)
        .takeIf { added?.negativeCash == true || row.cash?.expectedCashAfter != null }
    val noPhoto = stringResource(R.string.expense_no_photo).takeIf {
        added != null && added.photoPath == null && e.status != ReviewStatus.NONE
    }
    val recordOnly = stringResource(R.string.correction_record_only).takeIf { row.correction?.moneyMovedToday == false }
    return listOfNotNull(changed, amount, recordOnly, negative, refundFlag, noPhoto).takeIf { it.isNotEmpty() }?.joinToString(" · ")
}
