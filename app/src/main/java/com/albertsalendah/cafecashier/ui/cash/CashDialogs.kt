package com.albertsalendah.cafecashier.ui.cash

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.FilterChip
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.unit.dp
import androidx.compose.ui.window.DialogProperties
import coil3.compose.AsyncImage
import com.albertsalendah.cafecashier.R
import com.albertsalendah.cafecashier.data.db.CancelExpenseResult
import com.albertsalendah.cafecashier.data.db.CashDirection
import com.albertsalendah.cafecashier.data.db.Expense
import com.albertsalendah.cafecashier.data.db.ExpenseCategory
import com.albertsalendah.cafecashier.data.db.ExpensePool
import com.albertsalendah.cafecashier.domain.MAX_AUDIT_NOTE_LENGTH
import com.albertsalendah.cafecashier.domain.MAX_EXPENSE_QUANTITY
import com.albertsalendah.cafecashier.domain.cashReasonsFor
import com.albertsalendah.cafecashier.ui.cleanAmountDigits
import com.albertsalendah.cafecashier.ui.components.ThousandsVisualTransformation
import com.albertsalendah.cafecashier.ui.formatBillTime
import com.albertsalendah.cafecashier.ui.formatRupiah
import java.io.File

// Adds an expense to the open book. What is typed lives in the ViewModel ([form]), so nothing is lost on
// rotation, a trip to the camera or the opening-cash editor. Tapping outside does not close it.
@Composable
fun ExpenseDialog(
    form: ExpenseForm,
    categories: List<ExpenseCategory>,
    viewModel: CashViewModel,
    onTakePhoto: () -> Unit,
    onChoosePhoto: () -> Unit
) {
    var categoryMenuOpen by remember { mutableStateOf(false) }
    val selected = categories.firstOrNull { it.id == form.categoryId }
    val draft = form.draft()

    AlertDialog(
        onDismissRequest = viewModel::closeForm,
        properties = DialogProperties(dismissOnClickOutside = false),
        title = { Text(stringResource(R.string.add_expense)) },
        text = {
            if (categories.isEmpty()) {
                Text(
                    stringResource(
                        if (form.isAdmin) R.string.expense_no_categories else R.string.expense_no_categories_staff
                    )
                )
            } else {
                Column(
                    modifier = Modifier.verticalScroll(rememberScrollState()),
                    verticalArrangement = Arrangement.spacedBy(12.dp)
                ) {
                    if (form.needsReason) {
                        Text(
                            text = stringResource(R.string.expense_negative_banner),
                            color = MaterialTheme.colorScheme.error,
                            style = MaterialTheme.typography.titleSmall
                        )
                        OutlinedTextField(
                            value = form.negativeReason,
                            onValueChange = { text ->
                                viewModel.edit { it.copy(negativeReason = text.take(MAX_AUDIT_NOTE_LENGTH)) }
                            },
                            label = { Text(stringResource(R.string.expense_negative_reason)) },
                            isError = form.negativeReason.isBlank(),
                            modifier = Modifier.fillMaxWidth()
                        )
                    }

                    // Category picker: a button showing the current category that opens a menu
                    // (same pattern as the product form).
                    Box {
                        OutlinedButton(
                            onClick = { categoryMenuOpen = true },
                            modifier = Modifier.fillMaxWidth()
                        ) {
                            Text(stringResource(R.string.category_label) + ": " + (selected?.name ?: "-"))
                        }
                        DropdownMenu(
                            expanded = categoryMenuOpen,
                            onDismissRequest = { categoryMenuOpen = false }
                        ) {
                            categories.forEach { category ->
                                DropdownMenuItem(
                                    text = { Text(category.name) },
                                    onClick = {
                                        viewModel.pickCategory(category)
                                        categoryMenuOpen = false
                                    }
                                )
                            }
                        }
                    }

                    OutlinedTextField(
                        value = form.name,
                        onValueChange = { text -> viewModel.edit { it.copy(name = text) } },
                        singleLine = true,
                        label = { Text(stringResource(R.string.expense_description)) },
                        modifier = Modifier.fillMaxWidth()
                    )

                    OutlinedTextField(
                        value = form.amountText,
                        onValueChange = { text -> viewModel.edit { it.copy(amountText = cleanAmountDigits(text)) } },
                        singleLine = true,
                        prefix = { Text("Rp ") },
                        label = { Text(stringResource(R.string.expense_amount)) },
                        keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number),
                        visualTransformation = ThousandsVisualTransformation,
                        modifier = Modifier.fillMaxWidth()
                    )

                    OutlinedTextField(
                        value = form.quantityText,
                        onValueChange = { text ->
                            viewModel.edit {
                                it.copy(
                                    quantityText = cleanAmountDigits(
                                        text,
                                        maxDigits = MAX_EXPENSE_QUANTITY.toString().length
                                    )
                                )
                            }
                        },
                        singleLine = true,
                        label = { Text(stringResource(R.string.expense_quantity)) },
                        keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number),
                        modifier = Modifier.fillMaxWidth()
                    )

                    // Staff get no kind chips: theirs always come out of the drawer (Q28).
                    if (form.isAdmin) {
                        PoolChips(form.pool) { pool -> viewModel.edit { it.copy(pool = pool) } }
                    }
                    Text(
                        text = stringResource(
                            if (form.pool == ExpensePool.DAILY_CASH) R.string.expense_lowers_drawer
                            else R.string.expense_not_from_drawer
                        ),
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )

                    // The optional receipt photo (Q30).
                    when {
                        form.importing -> Text(stringResource(R.string.expense_photo_loading))
                        form.photoName != null -> {
                            ReceiptPhoto(viewModel.photoFile(form.photoName))
                            TextButton(onClick = viewModel::removePhoto) {
                                Text(stringResource(R.string.remove_photo))
                            }
                        }
                        else -> Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                            OutlinedButton(onClick = onTakePhoto) { Text(stringResource(R.string.expense_take_photo)) }
                            OutlinedButton(onClick = onChoosePhoto) { Text(stringResource(R.string.choose_photo)) }
                        }
                    }

                    if (draft != null) {
                        Text(
                            text = stringResource(R.string.expense_total, formatRupiah(draft.total)),
                            style = MaterialTheme.typography.titleMedium
                        )
                    }

                    form.error?.let {
                        Text(
                            text = stringResource(expenseErrorText(it)),
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.error
                        )
                    }
                }
            }
        },
        confirmButton = {
            TextButton(onClick = viewModel::save, enabled = form.canSave) { Text(stringResource(R.string.save)) }
        },
        dismissButton = {
            TextButton(onClick = viewModel::closeForm, enabled = !form.busy) {
                Text(stringResource(R.string.cancel))
            }
        }
    )
}

private fun expenseErrorText(error: ExpenseFormError): Int = when (error) {
    ExpenseFormError.NOT_ALLOWED -> R.string.expense_error_not_allowed
    ExpenseFormError.OPERATIONAL_ADMIN_ONLY -> R.string.expense_error_operational
    ExpenseFormError.OVER_EACH_CAP -> R.string.expense_error_over_each
    ExpenseFormError.OVER_BOOK_CAP -> R.string.expense_error_over_book
    ExpenseFormError.NO_OPEN_BOOK -> R.string.expense_needs_book
    ExpenseFormError.CATEGORY_GONE -> R.string.expense_error_category
    ExpenseFormError.PHOTO_FAILED -> R.string.photo_failed
    ExpenseFormError.NO_CAMERA -> R.string.expense_error_no_camera
    ExpenseFormError.FAILED -> R.string.expense_error_failed
}

@Composable
fun PoolChips(selected: ExpensePool, onSelect: (ExpensePool) -> Unit) {
    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
        ExpensePool.entries.forEach { pool ->
            FilterChip(
                selected = selected == pool,
                onClick = { onSelect(pool) },
                label = { Text(poolLabel(pool)) }
            )
        }
    }
}

@Composable
private fun ReceiptPhoto(file: File) {
    AsyncImage(
        model = file,
        contentDescription = stringResource(R.string.expense_photo),
        contentScale = ContentScale.Fit,
        modifier = Modifier
            .fillMaxWidth()
            .height(220.dp)
    )
}

// Saving would take the drawer below zero (Q19). Never blocked, and no numbers are shown (blind count).
@Composable
fun NegativeCashDialog(
    canEditOpening: Boolean,
    isAdmin: Boolean,
    onCancel: () -> Unit,
    onContinue: () -> Unit,
    messageRes: Int = R.string.expense_negative_message
) {
    val hint = when {
        canEditOpening -> R.string.expense_negative_hint_edit
        isAdmin -> R.string.expense_negative_hint_admin
        else -> R.string.expense_negative_hint_ask
    }
    AlertDialog(
        onDismissRequest = onCancel,
        properties = DialogProperties(dismissOnClickOutside = false),
        title = { Text(stringResource(R.string.expense_negative_title)) },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                Text(stringResource(messageRes))
                Text(stringResource(hint), style = MaterialTheme.typography.bodySmall)
            }
        },
        confirmButton = { TextButton(onClick = onContinue) { Text(stringResource(R.string.expense_continue)) } },
        dismissButton = { TextButton(onClick = onCancel) { Text(stringResource(R.string.cancel)) } }
    )
}

@Composable
fun ExpenseDetailDialog(
    expense: Expense,
    photoFile: File?,
    canCancel: Boolean,
    onCancelExpense: () -> Unit,
    onDismiss: () -> Unit
) {
    val unknown = stringResource(R.string.book_unknown_person)
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text(expense.name) },
        text = {
            Column(
                modifier = Modifier.verticalScroll(rememberScrollState()),
                verticalArrangement = Arrangement.spacedBy(6.dp)
            ) {
                Text(formatRupiah(expense.total), style = MaterialTheme.typography.titleMedium)
                if (expense.quantity > 1) {
                    Text(
                        stringResource(
                            R.string.line_quantity_price,
                            expense.quantity,
                            formatRupiah(expense.unitAmount)
                        )
                    )
                }
                Text(listOf(expense.categoryName, poolLabel(expense.pool)).filter { it.isNotEmpty() }.joinToString(" · "))
                Text(
                    stringResource(
                        R.string.expense_entered_line,
                        formatBillTime(expense.createdAt),
                        expense.createdByName ?: unknown
                    )
                )
                if (expense.negativeCash) {
                    Text(
                        stringResource(R.string.expense_negative_detail, expense.negativeCashReason.orEmpty()),
                        color = MaterialTheme.colorScheme.error
                    )
                }
                if (expense.cancelled) {
                    Text(
                        stringResource(
                            R.string.expense_cancelled_line,
                            expense.cancelledByName ?: unknown,
                            expense.cancelReason.orEmpty()
                        ),
                        color = MaterialTheme.colorScheme.error
                    )
                }
                if (photoFile != null) {
                    ReceiptPhoto(photoFile)
                } else {
                    Text(
                        stringResource(R.string.expense_no_photo),
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                }
            }
        },
        confirmButton = { TextButton(onClick = onDismiss) { Text(stringResource(R.string.close)) } },
        dismissButton = {
            if (canCancel) {
                TextButton(onClick = onCancelExpense) { Text(stringResource(R.string.expense_cancel_action)) }
            }
        }
    )
}

@Composable
fun CancelExpenseDialog(expense: Expense, viewModel: CashViewModel, onDone: () -> Unit) {
    var reason by rememberSaveable(expense.id) { mutableStateOf("") }
    var error by rememberSaveable(expense.id) { mutableStateOf<Int?>(null) }
    var busy by remember(expense.id) { mutableStateOf(false) }

    AlertDialog(
        onDismissRequest = { if (!busy) onDone() },
        title = { Text(stringResource(R.string.expense_cancel_title)) },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                Text(stringResource(R.string.expense_cancel_message, expense.name, formatRupiah(expense.total)))
                OutlinedTextField(
                    value = reason,
                    onValueChange = {
                        reason = it.take(MAX_AUDIT_NOTE_LENGTH)
                        error = null
                    },
                    label = { Text(stringResource(R.string.expense_cancel_reason)) },
                    modifier = Modifier.fillMaxWidth()
                )
                error?.let {
                    Text(
                        stringResource(it),
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.error
                    )
                }
            }
        },
        confirmButton = {
            TextButton(
                enabled = reason.isNotBlank() && !busy,
                onClick = {
                    busy = true
                    viewModel.cancelExpense(expense.id, reason) { result ->
                        busy = false
                        when (result) {
                            CancelExpenseResult.CANCELLED, CancelExpenseResult.GONE -> onDone()
                            CancelExpenseResult.NOT_ALLOWED -> error = R.string.expense_cancel_not_allowed
                            CancelExpenseResult.REASON_REQUIRED -> error = R.string.expense_cancel_reason_required
                            CancelExpenseResult.NOT_IN_OPEN_BOOK -> error = R.string.expense_cancel_closed_book
                            null -> error = R.string.expense_error_failed
                        }
                    }
                }
            ) { Text(stringResource(R.string.expense_cancel_action)) }
        },
        dismissButton = {
            TextButton(enabled = !busy, onClick = onDone) { Text(stringResource(R.string.expense_keep)) }
        }
    )
}

// Cash put into or taken out of the drawer (Admin): amount, reason, and a note that is always required.
@Composable
fun CashMovementDialog(form: CashForm, viewModel: CashViewModel) {
    val goingOut = form.direction == CashDirection.OUT
    AlertDialog(
        onDismissRequest = viewModel::closeCashForm,
        properties = DialogProperties(dismissOnClickOutside = false),
        title = { Text(stringResource(if (goingOut) R.string.cash_out_title else R.string.cash_in_title)) },
        text = {
            Column(
                modifier = Modifier.verticalScroll(rememberScrollState()),
                verticalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                if (form.negativeAccepted) {
                    Text(
                        text = stringResource(R.string.cash_negative_banner),
                        color = MaterialTheme.colorScheme.error,
                        style = MaterialTheme.typography.titleSmall
                    )
                }
                OutlinedTextField(
                    value = form.amountText,
                    onValueChange = { text -> viewModel.editCash { it.copy(amountText = cleanAmountDigits(text)) } },
                    singleLine = true,
                    prefix = { Text("Rp ") },
                    label = { Text(stringResource(R.string.cash_amount)) },
                    keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number),
                    visualTransformation = ThousandsVisualTransformation,
                    modifier = Modifier.fillMaxWidth()
                )
                // One chip per line: the longer reasons don't fit side by side on a narrow phone.
                cashReasonsFor(form.direction).forEach { reason ->
                    FilterChip(
                        selected = form.reason == reason,
                        onClick = { viewModel.editCash { it.copy(reason = reason) } },
                        label = { Text(stringResource(cashReasonRes(reason))) }
                    )
                }
                OutlinedTextField(
                    value = form.note,
                    onValueChange = { text ->
                        viewModel.editCash { it.copy(note = text.take(MAX_AUDIT_NOTE_LENGTH)) }
                    },
                    label = { Text(stringResource(R.string.cash_note)) },
                    modifier = Modifier.fillMaxWidth()
                )
                Text(
                    text = stringResource(R.string.cash_permanent_hint),
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
                form.error?.let {
                    Text(
                        text = stringResource(
                            when (it) {
                                CashFormError.NOT_ALLOWED -> R.string.cash_error_not_allowed
                                CashFormError.NO_OPEN_BOOK -> R.string.cash_error_no_book
                                CashFormError.FAILED -> R.string.expense_error_failed
                            }
                        ),
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.error
                    )
                }
            }
        },
        confirmButton = {
            TextButton(onClick = viewModel::saveCash, enabled = form.canSave) {
                Text(stringResource(R.string.save))
            }
        },
        dismissButton = {
            TextButton(onClick = viewModel::closeCashForm, enabled = !form.busy) {
                Text(stringResource(R.string.cancel))
            }
        }
    )
}
