package com.albertsalendah.cafecashier.ui.menu.discount

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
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
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.unit.dp
import com.albertsalendah.cafecashier.R
import com.albertsalendah.cafecashier.domain.cleanAuditNote
import com.albertsalendah.cafecashier.ui.components.ReasonField
import com.albertsalendah.cafecashier.domain.MAX_DISCOUNT_NAME_LENGTH

// Add or edit an order discount: a name and a percent (presets are percent only, #7/#23).
// Same structure as NameDialog; [extra] sits under the fields, for the Hide button when editing.
// [isNameTaken] says whether another visible discount already has the typed name (Save stays off then).
@Composable
fun OrderDiscountDialog(
    title: String,
    initialName: String,
    initialPercent: Int?,
    onSave: (name: String, percent: Int) -> Unit,
    onDismiss: () -> Unit,
    isNameTaken: (String) -> Boolean,
    extra: (@Composable () -> Unit)? = null,
    requireReason: Boolean = false,
    onSaveWithReason: ((name: String, percent: Int, reason: String) -> Unit)? = null
) {
    var name by rememberSaveable { mutableStateOf(initialName) }
    var valueText by rememberSaveable { mutableStateOf(initialPercent?.toString() ?: "") }
    var reason by rememberSaveable { mutableStateOf("") }

    val value = valueText.toIntOrNull() ?: 0
    val taken = name.isNotBlank() && isNameTaken(name)
    // Changing an existing preset needs the reason, saved in the change log (G3.3).
    val changed = requireReason && (name.trim() != initialName || value != (initialPercent ?: 0))
    val reasonOk = !changed || cleanAuditNote(reason) != null

    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text(title) },
        text = {
            Column(
                modifier = Modifier.verticalScroll(rememberScrollState()),
                verticalArrangement = Arrangement.spacedBy(12.dp)
            ) {
                OutlinedTextField(
                    value = name,
                    onValueChange = { name = it.take(MAX_DISCOUNT_NAME_LENGTH) },
                    singleLine = true,
                    isError = taken,
                    supportingText = if (taken) {
                        { Text(stringResource(R.string.order_discount_name_taken)) }
                    } else null,
                    label = { Text(stringResource(R.string.order_discount_name)) },
                    modifier = Modifier.fillMaxWidth()
                )

                OutlinedTextField(
                    value = valueText,
                    onValueChange = { valueText = cleanPercentText(it) },
                    singleLine = true,
                    label = { Text(stringResource(R.string.order_discount_value)) },
                    suffix = { Text("%") },
                    keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number),
                    modifier = Modifier.fillMaxWidth()
                )

                if (changed) ReasonField(reason, { reason = it })
                extra?.invoke()
            }
        },
        confirmButton = {
            // Save stays disabled for a blank or taken name, a value of 0, or a missing reason.
            TextButton(
                onClick = {
                    if (requireReason && onSaveWithReason != null) onSaveWithReason(name, value, reason) else onSave(name, value)
                },
                enabled = name.isNotBlank() && !taken && value > 0 && reasonOk
            ) { Text(stringResource(R.string.save)) }
        },
        dismissButton = {
            TextButton(onClick = onDismiss) { Text(stringResource(R.string.cancel)) }
        }
    )
}

// Digits only, no leading zeros, at most 100.
private fun cleanPercentText(raw: String): String {
    val digits = raw.filter { it.isDigit() }.trimStart('0').take(3)
    return if ((digits.toIntOrNull() ?: 0) > 100) "100" else digits
}
