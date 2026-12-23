package com.albertsalendah.cafecashier.ui.components

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import com.albertsalendah.cafecashier.R
import com.albertsalendah.cafecashier.domain.MAX_AUDIT_NOTE_LENGTH
import com.albertsalendah.cafecashier.domain.cleanAuditNote

// "A note on every change" (findings, principles): the box for the reason that is saved with a change in the
// change log. Used by the dialogs and forms that change something that already exists.
@Composable
fun ReasonField(value: String, onChange: (String) -> Unit, modifier: Modifier = Modifier) {
    OutlinedTextField(
        value = value,
        onValueChange = { if (it.length <= MAX_AUDIT_NOTE_LENGTH) onChange(it) },
        label = { Text(stringResource(R.string.audit_reason_label)) },
        minLines = 2,
        modifier = modifier.fillMaxWidth()
    )
}

// A yes/no question that also asks for the reason: confirm stays off until a reason is typed. [message] is the
// explanation above the box (null for none).
@Composable
fun ReasonDialog(
    title: String,
    message: String?,
    confirmText: String,
    onConfirm: (reason: String) -> Unit,
    onDismiss: () -> Unit
) {
    var reason by rememberSaveable { mutableStateOf("") }
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text(title) },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(12.dp)) {
                if (message != null) Text(message)
                ReasonField(reason, { reason = it })
            }
        },
        confirmButton = {
            TextButton(onClick = { onConfirm(reason) }, enabled = cleanAuditNote(reason) != null) { Text(confirmText) }
        },
        dismissButton = {
            TextButton(onClick = onDismiss) { Text(stringResource(R.string.cancel)) }
        }
    )
}
