package com.albertsalendah.cafecashier.ui.book

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import com.albertsalendah.cafecashier.R

// Shown when the person who took the latest payment presses Lock: count the drawer, or lock without counting.
// Tapping outside or Back stays signed in.
@Composable
fun LockHandoverDialog(viewModel: LockHandoverViewModel) {
    AlertDialog(
        onDismissRequest = viewModel::cancel,
        title = { Text(stringResource(R.string.handover_lock_title)) },
        text = {
            Column(
                modifier = Modifier.verticalScroll(rememberScrollState()),
                verticalArrangement = Arrangement.spacedBy(12.dp)
            ) {
                Text(
                    stringResource(R.string.handover_lock_hint),
                    style = MaterialTheme.typography.bodyMedium,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
                BlindCountEditor(input = viewModel.input, onCheck = viewModel::check)
                viewModel.message?.let {
                    Text(
                        stringResource(it),
                        style = MaterialTheme.typography.bodyMedium,
                        color = MaterialTheme.colorScheme.error
                    )
                }
            }
        },
        confirmButton = {
            TextButton(onClick = viewModel::saveAndLock, enabled = viewModel.input.done && !viewModel.busy) {
                Text(stringResource(R.string.handover_lock_save))
            }
        },
        dismissButton = {
            TextButton(onClick = viewModel::skip) { Text(stringResource(R.string.handover_lock_skip)) }
        }
    )
}
