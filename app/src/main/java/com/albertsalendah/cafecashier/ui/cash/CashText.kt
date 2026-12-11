package com.albertsalendah.cafecashier.ui.cash

import androidx.annotation.StringRes
import com.albertsalendah.cafecashier.R
import com.albertsalendah.cafecashier.data.db.CashMovementReason
import com.albertsalendah.cafecashier.data.db.CorrectionKind

// The words for the reasons of a cash in or out, used by the Cash tab, the Audit log and the closing report.
@StringRes
fun cashReasonRes(reason: CashMovementReason): Int = when (reason) {
    CashMovementReason.OWNER_WITHDRAWAL -> R.string.cash_reason_owner_withdrawal
    CashMovementReason.BANK_DEPOSIT -> R.string.cash_reason_bank_deposit
    CashMovementReason.CHANGE_TOP_UP -> R.string.cash_reason_change_top_up
    CashMovementReason.OWNER_DEPOSIT -> R.string.cash_reason_owner_deposit
    CashMovementReason.OTHER -> R.string.cash_reason_other
}

// The words for the kinds of correction entry, used by the Cash tab, the Audit log and the closing report.
@StringRes
fun correctionKindRes(kind: CorrectionKind): Int = when (kind) {
    CorrectionKind.OPENING_CASH -> R.string.correction_kind_opening
    CorrectionKind.CASH_COUNT -> R.string.correction_kind_count
    CorrectionKind.EXPENSE_MISSING -> R.string.correction_kind_expense_missing
    CorrectionKind.EXPENSE_CANCELLED -> R.string.correction_kind_expense_cancelled
    CorrectionKind.OTHER -> R.string.correction_kind_other
}
