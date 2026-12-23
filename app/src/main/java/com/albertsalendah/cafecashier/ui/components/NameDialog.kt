package com.albertsalendah.cafecashier.ui.components

import androidx.compose.foundation.layout.Column
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.res.stringResource
import com.albertsalendah.cafecashier.R
import com.albertsalendah.cafecashier.domain.cleanAuditNote

// One dialog for adding or renaming something that only has a name (categories, add-on options).
// [extra] is placed under the text field, for a "Hide from menu" or "Delete" button and its help text.
// [requireReason] (an existing item is being renamed): a reason box is shown once the name differs, Save stays off
// until it is filled, and [onSaveWithReason] is called instead of [onSave] (G2.2, G2.10).
// [isTaken] says whether the typed name already belongs to another visible item (H4): Save stays off and
// [takenText] is shown under the field.
@Composable
fun NameDialog(
    title: String,
    label: String,
    initialName: String,
    onSave: (String) -> Unit,
    onDismiss: () -> Unit,
    extra: (@Composable () -> Unit)? = null,
    isTaken: (String) -> Boolean = { false },
    takenText: String? = null,
    requireReason: Boolean = false,
    onSaveWithReason: ((name: String, reason: String) -> Unit)? = null
) {
    var name by rememberSaveable { mutableStateOf(initialName) }
    var reason by rememberSaveable { mutableStateOf("") }
    val taken = name.isNotBlank() && isTaken(name)
    val renamed = requireReason && name.trim() != initialName
    val reasonOk = !renamed || cleanAuditNote(reason) != null

    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text(title) },
        text = {
            Column {
                OutlinedTextField(
                    value = name,
                    onValueChange = { name = it },
                    singleLine = true,
                    label = { Text(label) },
                    isError = taken,
                    supportingText = if (taken && takenText != null) {
                        { Text(takenText) }
                    } else null
                )
                if (renamed) ReasonField(reason, { reason = it })
                extra?.invoke()
            }
        },
        confirmButton = {
            // Blank and taken names are rejected by keeping Save disabled.
            TextButton(
                onClick = { if (requireReason && onSaveWithReason != null) onSaveWithReason(name, reason) else onSave(name) },
                enabled = name.isNotBlank() && !taken && reasonOk
            ) {
                Text(stringResource(R.string.save))
            }
        },
        dismissButton = {
            TextButton(onClick = onDismiss) { Text(stringResource(R.string.cancel)) }
        }
    )
}
