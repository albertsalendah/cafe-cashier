package com.albertsalendah.cafecashier.ui.session

import androidx.activity.compose.BackHandler
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Button
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Scaffold
import androidx.compose.material3.SnackbarHost
import androidx.compose.material3.SnackbarHostState
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.TopAppBar
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import androidx.lifecycle.viewmodel.compose.viewModel
import com.albertsalendah.cafecashier.R
import com.albertsalendah.cafecashier.domain.MAX_USER_NAME_LENGTH
import com.albertsalendah.cafecashier.domain.UserFormError
import com.albertsalendah.cafecashier.ui.appViewModelFactory
import com.albertsalendah.cafecashier.ui.backup.BackupScreen
import com.albertsalendah.cafecashier.ui.users.PinField
import com.albertsalendah.cafecashier.ui.users.RecoveryCodeDialog
import com.albertsalendah.cafecashier.ui.users.userFormErrorText

// Shown while no user exists (a fresh install, N1): "Create Admin" or "Restore from backup".
@Composable
fun FirstRunScreen() {
    val viewModel = viewModel<FirstRunViewModel>(factory = appViewModelFactory())

    when (viewModel.step) {
        FirstRunStep.CHOOSE -> ChooseStep(viewModel)
        FirstRunStep.CREATE_ADMIN -> CreateAdminStep(viewModel)
        // The same Backup screen as in the Menu, restore part only. A restore restarts the app.
        FirstRunStep.RESTORE -> {
            BackHandler { viewModel.onBackToChoice() }
            BackupScreen(onBack = viewModel::onBackToChoice, restoreOnly = true)
        }
    }

    viewModel.recoveryCode?.let { code ->
        RecoveryCodeDialog(code = code, suggestSecondAdmin = true, onSaved = viewModel::onRecoveryCodeSaved)
    }
}

@Composable
private fun ChooseStep(viewModel: FirstRunViewModel) {
    Scaffold(modifier = Modifier.fillMaxSize()) { innerPadding ->
        Column(
            modifier = Modifier
                .fillMaxSize()
                .padding(innerPadding)
                .padding(24.dp)
                .verticalScroll(rememberScrollState()),
            verticalArrangement = Arrangement.spacedBy(16.dp)
        ) {
            Text(stringResource(R.string.first_run_title), style = MaterialTheme.typography.headlineSmall)
            Text(stringResource(R.string.first_run_intro), style = MaterialTheme.typography.bodyMedium)

            Button(
                onClick = { viewModel.onChoose(FirstRunStep.CREATE_ADMIN) },
                modifier = Modifier.fillMaxWidth()
            ) { Text(stringResource(R.string.first_run_create_admin)) }
            Text(
                stringResource(R.string.first_run_create_admin_help),
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant
            )

            OutlinedButton(
                onClick = { viewModel.onChoose(FirstRunStep.RESTORE) },
                modifier = Modifier.fillMaxWidth()
            ) { Text(stringResource(R.string.first_run_restore)) }
            Text(
                stringResource(R.string.first_run_restore_help),
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant
            )
        }
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun CreateAdminStep(viewModel: FirstRunViewModel) {
    val context = LocalContext.current
    val snackbarHostState = remember { SnackbarHostState() }
    // Plain remember on purpose: a PIN must not end up in saved instance state.
    var name by remember { mutableStateOf("") }
    var pin by remember { mutableStateOf("") }
    var pinAgain by remember { mutableStateOf("") }
    val error = viewModel.formError

    LaunchedEffect(Unit) {
        viewModel.messages.collect { snackbarHostState.showSnackbar(context.getString(it)) }
    }
    BackHandler { viewModel.onBackToChoice() }

    Scaffold(
        modifier = Modifier.fillMaxSize(),
        topBar = {
            TopAppBar(
                title = { Text(stringResource(R.string.accounts_setup_title)) },
                navigationIcon = {
                    TextButton(onClick = viewModel::onBackToChoice, enabled = !viewModel.busy) {
                        Text(stringResource(R.string.back))
                    }
                }
            )
        },
        snackbarHost = { SnackbarHost(snackbarHostState) }
    ) { innerPadding ->
        Column(
            modifier = Modifier
                .fillMaxSize()
                .padding(innerPadding)
                .padding(16.dp)
                .verticalScroll(rememberScrollState()),
            verticalArrangement = Arrangement.spacedBy(12.dp)
        ) {
            Text(stringResource(R.string.accounts_setup_intro), style = MaterialTheme.typography.bodyMedium)
            OutlinedTextField(
                value = name,
                onValueChange = { if (it.length <= MAX_USER_NAME_LENGTH) name = it },
                label = { Text(stringResource(R.string.user_name)) },
                singleLine = true,
                isError = error == UserFormError.NAME_INVALID,
                modifier = Modifier.fillMaxWidth()
            )
            PinField(stringResource(R.string.user_pin), pin, { pin = it }, error == UserFormError.PIN_INVALID)
            PinField(stringResource(R.string.user_pin_again), pinAgain, { pinAgain = it }, error == UserFormError.PIN_MISMATCH)
            if (error != null) {
                Text(userFormErrorText(error), color = MaterialTheme.colorScheme.error, style = MaterialTheme.typography.bodySmall)
            }
            Button(
                onClick = { viewModel.onCreateAdmin(name, pin, pinAgain) },
                enabled = !viewModel.busy,
                modifier = Modifier.fillMaxWidth()
            ) { Text(stringResource(R.string.first_run_create_admin)) }
        }
    }
}
