package com.albertsalendah.cafecashier.ui.users

import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Button
import androidx.compose.material3.Checkbox
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FilterChip
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.TopAppBar
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.input.VisualTransformation
import androidx.compose.ui.unit.dp
import androidx.lifecycle.viewmodel.compose.viewModel
import androidx.lifecycle.viewmodel.initializer
import androidx.lifecycle.viewmodel.viewModelFactory
import com.albertsalendah.cafecashier.CafeCashierApp
import com.albertsalendah.cafecashier.R
import com.albertsalendah.cafecashier.domain.AccessFormError
import com.albertsalendah.cafecashier.domain.CapInput
import com.albertsalendah.cafecashier.domain.MAX_USER_NAME_LENGTH
import com.albertsalendah.cafecashier.domain.UserFormError
import com.albertsalendah.cafecashier.domain.UserRole
import com.albertsalendah.cafecashier.ui.components.ThousandsVisualTransformation

// Menu > Staff accounts > a person (Admin only). Same pattern as ProductEditScreen: the view model takes
// the id, so it is built here. [userId] null = add a new person.
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun UserAccessScreen(userId: Long?, onDone: () -> Unit) {
    val app = LocalContext.current.applicationContext as CafeCashierApp
    val viewModel = viewModel<UserAccessViewModel>(
        key = "user-access-$userId",
        factory = viewModelFactory {
            initializer {
                UserAccessViewModel(app.database.appUserDao(), app.database.auditedWriteDao(), app.session, userId)
            }
        }
    )
    LaunchedEffect(viewModel.finished) { if (viewModel.finished) onDone() }

    val existing = viewModel.existing
    val editing = userId != null
    // Plain remember on purpose: a PIN must not end up in saved instance state.
    var changePin by remember { mutableStateOf(!editing) }
    var pin by remember { mutableStateOf("") }
    var pinAgain by remember { mutableStateOf("") }
    var adminPin by remember { mutableStateOf("") }
    val error = viewModel.formError

    Scaffold(
        modifier = Modifier.fillMaxSize(),
        topBar = {
            TopAppBar(
                title = {
                    Text(stringResource(if (editing) R.string.user_dialog_edit_title else R.string.user_dialog_add_title))
                },
                navigationIcon = {
                    TextButton(onClick = onDone, enabled = !viewModel.busy) { Text(stringResource(R.string.back)) }
                }
            )
        }
    ) { innerPadding ->
        if (!viewModel.loaded) {
            Box(Modifier.fillMaxSize().padding(innerPadding), contentAlignment = Alignment.Center) {
                CircularProgressIndicator()
            }
            return@Scaffold
        }
        Column(
            modifier = Modifier
                .fillMaxSize()
                .padding(innerPadding)
                .padding(16.dp)
                .verticalScroll(rememberScrollState()),
            verticalArrangement = Arrangement.spacedBy(12.dp)
        ) {
            // ---- who ----
            OutlinedTextField(
                value = viewModel.name,
                onValueChange = { if (it.length <= MAX_USER_NAME_LENGTH) viewModel.onNameChange(it) },
                label = { Text(stringResource(R.string.user_name)) },
                singleLine = true,
                isError = error == UserFormError.NAME_INVALID || error == UserFormError.NAME_TAKEN,
                modifier = Modifier.fillMaxWidth()
            )
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                UserRole.entries.reversed().forEach { r ->
                    FilterChip(
                        selected = viewModel.role == r,
                        onClick = { viewModel.onRoleChange(r) },
                        label = { Text(roleName(r)) }
                    )
                }
            }
            if (editing) {
                CheckRow(stringResource(R.string.user_set_new_pin), changePin) { changePin = it }
            }
            if (changePin) {
                PinField(stringResource(R.string.user_pin), pin, { pin = it }, error == UserFormError.PIN_INVALID)
                PinField(stringResource(R.string.user_pin_again), pinAgain, { pinAgain = it }, error == UserFormError.PIN_MISMATCH)
                if (editing) {
                    // Changing someone's PIN needs the Admin's own PIN again (Phase 5a).
                    Text(stringResource(R.string.user_admin_pin_help), style = MaterialTheme.typography.bodySmall)
                    PinField(stringResource(R.string.user_admin_pin_label), adminPin, { adminPin = it }, viewModel.adminPinWrong)
                    if (viewModel.adminPinWrong) ErrorLine(stringResource(R.string.pin_wrong))
                    if (viewModel.adminPinLockedSeconds > 0) {
                        ErrorLine(stringResource(R.string.pin_locked, viewModel.adminPinLockedSeconds))
                    }
                }
            }
            if (error != null) ErrorLine(userFormErrorText(error))

            HorizontalDivider()

            // ---- what they may do ----
            Text(stringResource(R.string.access_title), style = MaterialTheme.typography.titleMedium)
            if (viewModel.role == UserRole.ADMIN) {
                Text(stringResource(R.string.access_admin_all), style = MaterialTheme.typography.bodyMedium)
            } else {
                StaffSwitches(viewModel)
            }

            // The reason for the change: needed when access, role or active state changes (Phase 2).
            OutlinedTextField(
                value = viewModel.reason,
                onValueChange = viewModel::onReasonChange,
                label = { Text(stringResource(R.string.audit_reason_label)) },
                supportingText = { Text(stringResource(R.string.audit_reason_help)) },
                isError = viewModel.reasonMissing,
                minLines = 2,
                modifier = Modifier.fillMaxWidth()
            )
            if (viewModel.reasonMissing) ErrorLine(stringResource(R.string.audit_reason_required))

            Button(
                onClick = {
                    viewModel.onSave(
                        pin = if (changePin) pin else null,
                        pinAgain = if (changePin) pinAgain else null,
                        adminPin = if (changePin && editing) adminPin else null
                    )
                    adminPin = ""
                },
                enabled = !viewModel.busy,
                modifier = Modifier.fillMaxWidth()
            ) { Text(stringResource(R.string.save)) }

            // ---- deactivate / reactivate ----
            if (existing != null) {
                HorizontalDivider()
                if (existing.active) {
                    Text(stringResource(R.string.deactivate_help), style = MaterialTheme.typography.bodySmall)
                    OutlinedButton(
                        onClick = { viewModel.onSetActive(false) },
                        enabled = !viewModel.busy,
                        modifier = Modifier.fillMaxWidth()
                    ) { Text(stringResource(R.string.deactivate_user)) }
                } else {
                    Text(stringResource(R.string.user_deactivated_info), style = MaterialTheme.typography.bodySmall)
                    OutlinedButton(
                        onClick = { viewModel.onSetActive(true) },
                        enabled = !viewModel.busy,
                        modifier = Modifier.fillMaxWidth()
                    ) { Text(stringResource(R.string.reactivate_user)) }
                }
                if (viewModel.reasonMissing) ErrorLine(stringResource(R.string.audit_reason_required))
            }
        }
    }
}

// The tier-2 switches, grouped by risk (lowest first), each with a plain explanation.
@Composable
private fun StaffSwitches(viewModel: UserAccessViewModel) {
    val accessError = viewModel.accessError
    Text(stringResource(R.string.access_always), style = MaterialTheme.typography.bodySmall)

    GroupTitle(stringResource(R.string.access_group_book))
    SwitchRow(
        title = stringResource(R.string.access_open_book),
        help = stringResource(R.string.access_open_book_help),
        checked = viewModel.canOpenBook,
        onChange = viewModel::onOpenBookChange
    )
    SwitchRow(
        title = stringResource(R.string.access_close_book),
        help = stringResource(R.string.access_close_book_help),
        checked = viewModel.canCloseBook,
        onChange = viewModel::onCloseBookChange
    )

    GroupTitle(stringResource(R.string.access_group_money))
    SwitchRow(
        title = stringResource(R.string.access_add_expense),
        help = stringResource(R.string.access_add_expense_help),
        checked = viewModel.canAddExpense,
        onChange = viewModel::onAddExpenseChange
    )
    if (viewModel.canAddExpense) {
        CapRow(
            label = stringResource(R.string.access_cap_expense_each),
            input = viewModel.expenseEach,
            rupiah = true,
            isError = accessError == AccessFormError.EXPENSE_CAP_EACH || accessError == AccessFormError.EXPENSE_EACH_ABOVE_BOOK,
            onText = { viewModel.onCapText(CapField.EXPENSE_EACH, it) },
            onNoLimit = { viewModel.onCapNoLimit(CapField.EXPENSE_EACH, it) }
        )
        CapRow(
            label = stringResource(R.string.access_cap_expense_book),
            input = viewModel.expensePerBook,
            rupiah = true,
            isError = accessError == AccessFormError.EXPENSE_CAP_BOOK,
            onText = { viewModel.onCapText(CapField.EXPENSE_BOOK, it) },
            onNoLimit = { viewModel.onCapNoLimit(CapField.EXPENSE_BOOK, it) }
        )
    }
    SwitchRow(
        title = stringResource(R.string.access_apply_discount),
        help = stringResource(R.string.access_apply_discount_help),
        checked = viewModel.canApplyDiscount,
        onChange = viewModel::onApplyDiscountChange
    )
    if (viewModel.canApplyDiscount) {
        CapRow(
            label = stringResource(R.string.access_cap_discount_percent),
            input = viewModel.discountPercent,
            rupiah = false,
            isError = accessError == AccessFormError.DISCOUNT_CAP_PERCENT,
            onText = { viewModel.onCapText(CapField.DISCOUNT_PERCENT, it) },
            onNoLimit = { viewModel.onCapNoLimit(CapField.DISCOUNT_PERCENT, it) }
        )
        CapRow(
            label = stringResource(R.string.access_cap_discount_book),
            input = viewModel.discountPerBook,
            rupiah = true,
            isError = accessError == AccessFormError.DISCOUNT_CAP_BOOK,
            onText = { viewModel.onCapText(CapField.DISCOUNT_BOOK, it) },
            onNoLimit = { viewModel.onCapNoLimit(CapField.DISCOUNT_BOOK, it) }
        )
    }
    if (accessError != null) ErrorLine(accessErrorText(accessError))
}

@Composable
private fun accessErrorText(error: AccessFormError): String = stringResource(
    when (error) {
        AccessFormError.EXPENSE_CAP_EACH -> R.string.access_error_expense_each
        AccessFormError.EXPENSE_CAP_BOOK -> R.string.access_error_expense_book
        AccessFormError.EXPENSE_EACH_ABOVE_BOOK -> R.string.access_error_expense_each_above_book
        AccessFormError.DISCOUNT_CAP_PERCENT -> R.string.access_error_discount_percent
        AccessFormError.DISCOUNT_CAP_BOOK -> R.string.access_error_discount_book
    }
)

@Composable
private fun GroupTitle(text: String) {
    Text(
        text,
        style = MaterialTheme.typography.labelLarge,
        color = MaterialTheme.colorScheme.primary,
        modifier = Modifier.padding(top = 8.dp)
    )
}

@Composable
private fun SwitchRow(title: String, help: String, checked: Boolean, onChange: (Boolean) -> Unit) {
    Row(
        verticalAlignment = Alignment.CenterVertically,
        modifier = Modifier
            .fillMaxWidth()
            .clickable { onChange(!checked) }
    ) {
        Column(modifier = Modifier.weight(1f).padding(end = 12.dp)) {
            Text(title, style = MaterialTheme.typography.bodyLarge)
            Text(help, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
        }
        Switch(checked = checked, onCheckedChange = onChange)
    }
}

// One cap: digits (rupiah shown with thousands dots, or a percent), or "No limit" ticked on purpose,
// which shows a warning.
@Composable
private fun CapRow(
    label: String,
    input: CapInput,
    rupiah: Boolean,
    isError: Boolean,
    onText: (String) -> Unit,
    onNoLimit: (Boolean) -> Unit
) {
    val rupiahPrefix = stringResource(R.string.access_rupiah_prefix)
    val prefix: (@Composable () -> Unit)? = if (rupiah) { { Text(rupiahPrefix) } } else null
    val suffix: (@Composable () -> Unit)? = if (rupiah) null else { { Text("%") } }
    Column(modifier = Modifier.padding(start = 16.dp), verticalArrangement = Arrangement.spacedBy(4.dp)) {
        OutlinedTextField(
            value = if (input.noLimit) "" else input.text,
            onValueChange = onText,
            label = { Text(label) },
            prefix = prefix,
            suffix = suffix,
            enabled = !input.noLimit,
            singleLine = true,
            isError = isError,
            keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number),
            visualTransformation = if (rupiah) ThousandsVisualTransformation else VisualTransformation.None,
            modifier = Modifier.fillMaxWidth()
        )
        CheckRow(stringResource(R.string.access_no_limit), input.noLimit, onNoLimit)
        if (input.noLimit) {
            Text(
                stringResource(R.string.access_no_limit_warning),
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.error
            )
        }
    }
}

@Composable
private fun CheckRow(text: String, checked: Boolean, onChange: (Boolean) -> Unit) {
    Row(
        verticalAlignment = Alignment.CenterVertically,
        modifier = Modifier
            .fillMaxWidth()
            .clickable { onChange(!checked) }
    ) {
        Checkbox(checked = checked, onCheckedChange = onChange)
        Text(text)
    }
}

@Composable
private fun ErrorLine(text: String) {
    Text(text, color = MaterialTheme.colorScheme.error, style = MaterialTheme.typography.bodySmall)
}
