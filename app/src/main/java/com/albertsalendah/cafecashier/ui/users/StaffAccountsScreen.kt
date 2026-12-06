package com.albertsalendah.cafecashier.ui.users

import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.ListItem
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.TopAppBar
import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import androidx.lifecycle.viewmodel.compose.viewModel
import com.albertsalendah.cafecashier.R
import com.albertsalendah.cafecashier.ui.appViewModelFactory

// Menu > Staff accounts (Admin only): everyone who can sign in, and a new recovery code. Tapping a
// person (or "Add user") opens their access page. Staff never get here: the Menu tab is Admin only.
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun StaffAccountsScreen(onBack: () -> Unit, onOpenUser: (Long?) -> Unit) {
    val viewModel = viewModel<StaffAccountsViewModel>(factory = appViewModelFactory())
    val users by viewModel.users.collectAsState()

    Scaffold(
        modifier = Modifier.fillMaxSize(),
        topBar = {
            TopAppBar(
                title = { Text(stringResource(R.string.staff_accounts_title)) },
                navigationIcon = {
                    TextButton(onClick = onBack) { Text(stringResource(R.string.back)) }
                }
            )
        }
    ) { innerPadding ->
        Column(
            modifier = Modifier
                .fillMaxSize()
                .padding(innerPadding)
                .verticalScroll(rememberScrollState())
        ) {
            Text(
                stringResource(R.string.users_section),
                style = MaterialTheme.typography.titleMedium,
                modifier = Modifier.padding(start = 16.dp, top = 16.dp, end = 16.dp, bottom = 4.dp)
            )
            users.orEmpty().forEach { user ->
                ListItem(
                    headlineContent = { Text(user.name) },
                    supportingContent = { Text(roleLine(user)) },
                    modifier = Modifier.clickable { onOpenUser(user.id) }
                )
                HorizontalDivider()
            }
            Column(
                modifier = Modifier.padding(16.dp),
                verticalArrangement = Arrangement.spacedBy(12.dp)
            ) {
                Button(onClick = { onOpenUser(null) }, modifier = Modifier.fillMaxWidth()) {
                    Text(stringResource(R.string.add_user))
                }
                OutlinedButton(onClick = viewModel::onNewRecoveryCode, modifier = Modifier.fillMaxWidth()) {
                    Text(stringResource(R.string.new_recovery_code))
                }
            }
        }
    }

    when (val dialog = viewModel.dialog) {
        null -> Unit
        AccountsDialog.AdminPin -> AdminPinDialog(viewModel)
        is AccountsDialog.RecoveryCode -> RecoveryCodeDialog(
            code = dialog.code,
            suggestSecondAdmin = false,
            onSaved = viewModel::onRecoveryCodeSaved
        )
    }
}

@Composable
private fun AdminPinDialog(viewModel: StaffAccountsViewModel) {
    var pin by remember { mutableStateOf("") }
    AlertDialog(
        onDismissRequest = viewModel::onDismiss,
        title = { Text(stringResource(R.string.admin_pin_title)) },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                Text(stringResource(R.string.admin_pin_new_code), style = MaterialTheme.typography.bodyMedium)
                PinField(stringResource(R.string.user_pin), pin, { pin = it }, viewModel.pinWrong)
                if (viewModel.pinLockedSeconds > 0) {
                    Text(
                        stringResource(R.string.pin_locked, viewModel.pinLockedSeconds.toInt()),
                        color = MaterialTheme.colorScheme.error,
                        style = MaterialTheme.typography.bodySmall
                    )
                } else if (viewModel.pinWrong) {
                    Text(
                        stringResource(R.string.pin_wrong),
                        color = MaterialTheme.colorScheme.error,
                        style = MaterialTheme.typography.bodySmall
                    )
                }
            }
        },
        confirmButton = {
            TextButton(onClick = { viewModel.onAdminPinSubmit(pin) }, enabled = !viewModel.busy) {
                Text(stringResource(R.string.ok))
            }
        },
        dismissButton = {
            TextButton(onClick = viewModel::onDismiss, enabled = !viewModel.busy) {
                Text(stringResource(R.string.cancel))
            }
        }
    )
}
