package com.albertsalendah.cafecashier.ui.cash

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.FilterChip
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.MaterialTheme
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
import com.albertsalendah.cafecashier.data.db.CorrectionKind
import com.albertsalendah.cafecashier.domain.CORRECTION_KINDS
import com.albertsalendah.cafecashier.domain.MAX_AUDIT_NOTE_LENGTH
import com.albertsalendah.cafecashier.domain.correctionAsksMoneyMoved
import com.albertsalendah.cafecashier.domain.correctionHasDirection
import com.albertsalendah.cafecashier.domain.correctionMayHaveOldBook
import com.albertsalendah.cafecashier.domain.correctionNeedsOldBook
import com.albertsalendah.cafecashier.domain.correctionTakesExpense
import com.albertsalendah.cafecashier.ui.book.bookLabelText
import com.albertsalendah.cafecashier.ui.cleanAmountDigits
import com.albertsalendah.cafecashier.ui.components.ThousandsVisualTransformation
import com.albertsalendah.cafecashier.ui.formatRupiah
import com.albertsalendah.cafecashier.ui.users.PinField

// A correction entry for the open book (Admin, Admin PIN; findings Q23-Q27). A closed book is never reopened:
// this adds a visible entry here that may point back at the earlier book. What is typed lives in the
// ViewModel ([form]); the PIN is typed here and never stored. Tapping outside does not close it.
@Composable
fun CorrectionDialog(form: CorrectionForm, viewModel: CashViewModel) {
    var pin by remember(form.token) { mutableStateOf("") }
    val kind = form.kind

    AlertDialog(
        onDismissRequest = viewModel::closeCorrectionForm,
        properties = DialogProperties(dismissOnClickOutside = false),
        title = { Text(stringResource(R.string.correction_title)) },
        text = {
            Column(
                modifier = Modifier.verticalScroll(rememberScrollState()),
                verticalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                Text(
                    text = stringResource(R.string.correction_intro),
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )

                // What is being corrected: one chip per line, the names are long.
                CORRECTION_KINDS.forEach { option ->
                    FilterChip(
                        selected = kind == option,
                        onClick = { viewModel.pickCorrectionKind(option) },
                        label = { Text(stringResource(correctionKindRes(option))) }
                    )
                }
                HorizontalDivider()

                // The earlier book.
                if (correctionMayHaveOldBook(kind)) {
                    Text(
                        text = stringResource(
                            if (correctionNeedsOldBook(kind)) R.string.correction_pick_book
                            else R.string.correction_pick_book_optional
                        ),
                        style = MaterialTheme.typography.titleSmall
                    )
                    if (!correctionNeedsOldBook(kind)) {
                        FilterChip(
                            selected = form.forBookId == null,
                            onClick = { viewModel.pickCorrectionBook(null) },
                            label = { Text(stringResource(R.string.correction_no_book)) }
                        )
                    }
                    if (form.closedBooks.isEmpty()) {
                        Text(
                            text = stringResource(R.string.correction_no_closed_books),
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                    }
                    form.closedBooks.forEach { book ->
                        FilterChip(
                            selected = form.forBookId == book.id,
                            onClick = { viewModel.pickCorrectionBook(book.id) },
                            label = { Text(bookLabelText(book)) }
                        )
                    }
                }

                // The expense of that book that is reversed.
                if (correctionTakesExpense(kind) && form.forBookId != null) {
                    Text(stringResource(R.string.correction_pick_expense), style = MaterialTheme.typography.titleSmall)
                    if (form.expenses.isEmpty()) {
                        Text(
                            text = stringResource(R.string.correction_no_expenses),
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                    }
                    form.expenses.forEach { expense ->
                        FilterChip(
                            selected = form.expenseId == expense.id,
                            onClick = { viewModel.editCorrection { it.copy(expenseId = expense.id) } },
                            label = {
                                Text(
                                    listOf(expense.categoryName, expense.name).filter { it.isNotEmpty() }
                                        .joinToString(" · ") + " · " + formatRupiah(expense.total)
                                )
                            }
                        )
                    }
                }

                // Q27: did the money move today?
                if (correctionAsksMoneyMoved(kind)) {
                    Text(stringResource(R.string.correction_moved_title), style = MaterialTheme.typography.titleSmall)
                    FilterChip(
                        selected = form.movedToday == true,
                        onClick = { viewModel.editCorrection { it.copy(movedToday = true) } },
                        label = { Text(stringResource(R.string.correction_moved_yes)) }
                    )
                    FilterChip(
                        selected = form.movedToday == false,
                        onClick = { viewModel.editCorrection { it.copy(movedToday = false) } },
                        label = { Text(stringResource(R.string.correction_moved_no)) }
                    )
                    Text(
                        text = stringResource(
                            when (form.movedToday) {
                                true -> R.string.correction_moved_yes_hint
                                false -> R.string.correction_moved_no_hint
                                null -> R.string.correction_moved_hint
                            }
                        ),
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                }

                // The amount: typed, or taken from the cancelled expense.
                if (correctionTakesExpense(kind)) {
                    form.pickedExpense?.let {
                        Text(
                            stringResource(R.string.correction_amount_from_expense, formatRupiah(it.total)),
                            style = MaterialTheme.typography.bodyMedium
                        )
                    }
                } else {
                    OutlinedTextField(
                        value = form.amountText,
                        onValueChange = { text ->
                            viewModel.editCorrection { it.copy(amountText = cleanAmountDigits(text)) }
                        },
                        singleLine = true,
                        prefix = { Text("Rp ") },
                        label = { Text(stringResource(R.string.cash_amount)) },
                        keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number),
                        visualTransformation = ThousandsVisualTransformation,
                        modifier = Modifier.fillMaxWidth()
                    )
                }
                if (correctionHasDirection(kind)) {
                    FilterChip(
                        selected = form.more,
                        onClick = { viewModel.editCorrection { it.copy(more = true) } },
                        label = { Text(stringResource(R.string.correction_more)) }
                    )
                    FilterChip(
                        selected = !form.more,
                        onClick = { viewModel.editCorrection { it.copy(more = false) } },
                        label = { Text(stringResource(R.string.correction_less)) }
                    )
                } else if (kind == CorrectionKind.EXPENSE_MISSING) {
                    Text(
                        text = stringResource(R.string.correction_missing_direction),
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                }

                OutlinedTextField(
                    value = form.note,
                    onValueChange = { text ->
                        viewModel.editCorrection { it.copy(note = text.take(MAX_AUDIT_NOTE_LENGTH)) }
                    },
                    label = { Text(stringResource(R.string.correction_note)) },
                    modifier = Modifier.fillMaxWidth()
                )
                Text(
                    text = stringResource(R.string.cash_permanent_hint),
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )

                HorizontalDivider()
                PinField(
                    label = stringResource(R.string.correction_pin_label),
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
                                CorrectionFormError.NOT_ALLOWED -> R.string.cash_error_not_allowed
                                CorrectionFormError.NO_OPEN_BOOK -> R.string.cash_error_no_book
                                CorrectionFormError.OLD_BOOK_REQUIRED -> R.string.correction_error_book
                                CorrectionFormError.EXPENSE_GONE -> R.string.correction_error_expense
                                CorrectionFormError.MONEY_MOVED_REQUIRED -> R.string.correction_error_moved
                                CorrectionFormError.AMOUNT_REQUIRED -> R.string.correction_error_amount
                                CorrectionFormError.NOTE_REQUIRED -> R.string.correction_error_note
                                CorrectionFormError.FAILED -> R.string.expense_error_failed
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
                    viewModel.saveCorrection(pin)
                    pin = ""
                },
                enabled = form.canSave && pin.isNotEmpty()
            ) { Text(stringResource(R.string.save)) }
        },
        dismissButton = {
            TextButton(onClick = viewModel::closeCorrectionForm, enabled = !form.busy) {
                Text(stringResource(R.string.cancel))
            }
        }
    )
}
