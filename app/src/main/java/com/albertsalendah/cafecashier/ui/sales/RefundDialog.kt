package com.albertsalendah.cafecashier.ui.sales

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.unit.dp
import androidx.compose.ui.window.DialogProperties
import com.albertsalendah.cafecashier.R
import com.albertsalendah.cafecashier.data.db.Sale
import com.albertsalendah.cafecashier.domain.MAX_AUDIT_NOTE_LENGTH
import com.albertsalendah.cafecashier.ui.cash.NegativeCashDialog
import com.albertsalendah.cafecashier.ui.cleanAmountDigits
import com.albertsalendah.cafecashier.ui.components.ThousandsVisualTransformation
import com.albertsalendah.cafecashier.ui.formatRupiah
import com.albertsalendah.cafecashier.ui.order.billTitle
import com.albertsalendah.cafecashier.ui.users.PinField

// The refund of a paid sale (Admin, Phase 4c-3b): amount up to what is [left], a reason, and the Admin's own
// PIN. A refund that takes the drawer below zero asks first (Q19) with the same question as an expense.
@Composable
fun RefundDialog(form: RefundForm, sale: Sale, left: Long, viewModel: SaleDetailViewModel) {
    var pin by remember { mutableStateOf("") }

    if (form.askNegative) {
        NegativeCashDialog(
            canEditOpening = false,
            isAdmin = true,
            onCancel = viewModel::declineNegativeRefund,
            onContinue = viewModel::continueNegativeRefund,
            messageRes = R.string.refund_negative_message
        )
        return
    }

    AlertDialog(
        onDismissRequest = viewModel::closeRefundForm,
        properties = DialogProperties(dismissOnClickOutside = false),
        title = { Text(stringResource(R.string.refund_title)) },
        text = {
            Column(
                modifier = Modifier.verticalScroll(rememberScrollState()),
                verticalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                Text(billTitle(sale), style = MaterialTheme.typography.titleSmall)
                Text(
                    text = stringResource(R.string.refund_intro),
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
                Text(stringResource(R.string.refund_left, formatRupiah(left)))
                OutlinedTextField(
                    value = form.amountText,
                    onValueChange = { text -> viewModel.editRefund { it.copy(amountText = cleanAmountDigits(text)) } },
                    singleLine = true,
                    prefix = { Text("Rp ") },
                    label = { Text(stringResource(R.string.refund_amount)) },
                    keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number),
                    visualTransformation = ThousandsVisualTransformation,
                    isError = form.amount > left,
                    modifier = Modifier.fillMaxWidth()
                )
                OutlinedButton(
                    onClick = { viewModel.editRefund { it.copy(amountText = left.toString()) } },
                    enabled = !form.busy
                ) { Text(stringResource(R.string.refund_all)) }
                OutlinedTextField(
                    value = form.reason,
                    onValueChange = { text -> viewModel.editRefund { it.copy(reason = text.take(MAX_AUDIT_NOTE_LENGTH)) } },
                    label = { Text(stringResource(R.string.refund_reason)) },
                    modifier = Modifier.fillMaxWidth()
                )
                Text(
                    text = stringResource(R.string.refund_permanent_hint),
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )

                HorizontalDivider()
                PinField(
                    label = stringResource(R.string.refund_pin_label),
                    value = pin,
                    onChange = { pin = it },
                    isError = form.pinWrong
                )
                if (form.pinWrong) {
                    Text(stringResource(R.string.pin_wrong), color = MaterialTheme.colorScheme.error)
                }
                if (form.pinLockedSeconds > 0) {
                    Text(
                        stringResource(R.string.pin_locked, form.pinLockedSeconds),
                        color = MaterialTheme.colorScheme.error
                    )
                }
                form.error?.let {
                    Text(
                        text = stringResource(
                            when (it) {
                                RefundFormError.NOT_ALLOWED -> R.string.refund_error_not_allowed
                                RefundFormError.NO_OPEN_BOOK -> R.string.refund_needs_book
                                RefundFormError.NOT_PAID -> R.string.refund_error_not_paid
                                RefundFormError.NOTHING_LEFT -> R.string.refund_error_nothing_left
                                RefundFormError.BAD_AMOUNT -> R.string.refund_error_amount
                                RefundFormError.OVER_MAX -> R.string.refund_error_over
                                RefundFormError.REASON_REQUIRED -> R.string.refund_error_reason
                                RefundFormError.FAILED -> R.string.expense_error_failed
                            }
                        ),
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.error
                    )
                }
            }
        },
        confirmButton = {
            TextButton(
                onClick = {
                    viewModel.saveRefund(pin)
                    pin = ""
                },
                enabled = form.canSave(left) && pin.isNotEmpty()
            ) { Text(stringResource(R.string.refund_button)) }
        },
        dismissButton = {
            TextButton(onClick = viewModel::closeRefundForm, enabled = !form.busy) {
                Text(stringResource(R.string.cancel))
            }
        }
    )
}
