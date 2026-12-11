package com.albertsalendah.cafecashier.ui.book

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.unit.dp
import com.albertsalendah.cafecashier.R
import com.albertsalendah.cafecashier.domain.COUNT_DENOMINATIONS
import com.albertsalendah.cafecashier.ui.components.ThousandsVisualTransformation
import com.albertsalendah.cafecashier.ui.formatRupiah

@Composable
private fun CountRow(label: String, value: String) {
    Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
        Text(label, style = MaterialTheme.typography.bodyLarge)
        Text(value, style = MaterialTheme.typography.bodyLarge)
    }
}

// The count fields: before the check a hidden expected amount, the count field, "Count by notes" and
// "Check count"; after it the expected, counted and difference rows and the note field when a difference needs one.
@Composable
fun BlindCountEditor(input: BlindCountInput, onCheck: () -> Unit, modifier: Modifier = Modifier) {
    val counted = input.counted
    val difference = input.difference
    Column(modifier = modifier, verticalArrangement = Arrangement.spacedBy(12.dp)) {
        if (counted == null) {
            Text(stringResource(R.string.close_expected_hidden), style = MaterialTheme.typography.bodyLarge)
            OutlinedTextField(
                value = input.countText,
                onValueChange = input::onCountChange,
                singleLine = true,
                prefix = { Text("Rp ") },
                label = { Text(stringResource(R.string.close_count_label)) },
                keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number),
                visualTransformation = ThousandsVisualTransformation,
                modifier = Modifier.fillMaxWidth()
            )
            OutlinedButton(onClick = input::openNotes) { Text(stringResource(R.string.close_count_by_notes)) }
            Button(
                onClick = onCheck,
                enabled = input.countAmount != null,
                modifier = Modifier.fillMaxWidth()
            ) { Text(stringResource(R.string.close_count_check)) }
        } else {
            CountRow(stringResource(R.string.closing_expected), formatRupiah(input.expected ?: 0L))
            CountRow(stringResource(R.string.close_counted), formatRupiah(counted))
            if (difference != null) CountRow(stringResource(R.string.close_difference), signedAmountText(difference))
            Text(
                stringResource(R.string.close_count_locked),
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant
            )
            if (difference != null && difference != 0L) {
                if (input.needsNote) {
                    Text(
                        stringResource(R.string.close_count_note_needed, formatRupiah(input.tolerance)),
                        style = MaterialTheme.typography.bodyMedium,
                        color = MaterialTheme.colorScheme.error
                    )
                }
                OutlinedTextField(
                    value = input.note,
                    onValueChange = input::onNoteChange,
                    label = { Text(stringResource(R.string.close_count_note_label)) },
                    modifier = Modifier.fillMaxWidth()
                )
            }
        }
    }
    if (input.notesOpen) CountNotesDialog(input)
}

// "Count by notes": how many of each note or coin; the total goes into the count field.
@Composable
private fun CountNotesDialog(input: BlindCountInput) {
    AlertDialog(
        onDismissRequest = input::closeNotes,
        title = { Text(stringResource(R.string.close_notes_title)) },
        text = {
            Column(
                modifier = Modifier.verticalScroll(rememberScrollState()),
                verticalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                Text(
                    stringResource(R.string.close_notes_hint),
                    style = MaterialTheme.typography.bodyMedium,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
                COUNT_DENOMINATIONS.forEach { value ->
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Text(formatRupiah(value), modifier = Modifier.weight(1f))
                        OutlinedTextField(
                            value = input.quantities[value].orEmpty(),
                            onValueChange = { input.onQuantity(value, it) },
                            singleLine = true,
                            keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number),
                            modifier = Modifier.width(96.dp)
                        )
                    }
                }
                HorizontalDivider()
                CountRow(stringResource(R.string.close_notes_total), formatRupiah(input.notesTotal))
            }
        },
        confirmButton = {
            TextButton(onClick = input::useNotesTotal) { Text(stringResource(R.string.close_notes_use)) }
        },
        dismissButton = {
            TextButton(onClick = input::closeNotes) { Text(stringResource(R.string.cancel)) }
        }
    )
}
