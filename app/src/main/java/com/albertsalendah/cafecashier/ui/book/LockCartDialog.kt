package com.albertsalendah.cafecashier.ui.book

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import com.albertsalendah.cafecashier.R

// Shown when the Lock button is pressed with unsaved items in the cart. Tapping outside or Back stays
// signed in.
@Composable
fun LockCartDialog(viewModel: LockCartViewModel) {
    AlertDialog(
        onDismissRequest = viewModel::cancel,
        title = { Text(stringResource(R.string.lock_cart_title)) },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                Text(stringResource(R.string.lock_cart_message), style = MaterialTheme.typography.bodyMedium)
                viewModel.message?.let {
                    Text(stringResource(it), style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.error)
                }
                TextButton(onClick = viewModel::discardAndLock, enabled = !viewModel.busy) {
                    Text(stringResource(R.string.lock_cart_discard), color = MaterialTheme.colorScheme.error)
                }
            }
        },
        confirmButton = {
            if (viewModel.canSave) {
                TextButton(onClick = viewModel::saveAndLock, enabled = !viewModel.busy) {
                    Text(stringResource(R.string.lock_cart_save))
                }
            }
        },
        dismissButton = {
            TextButton(onClick = viewModel::keepAndLock, enabled = !viewModel.busy) {
                Text(stringResource(R.string.lock_cart_keep))
            }
        }
    )
}
