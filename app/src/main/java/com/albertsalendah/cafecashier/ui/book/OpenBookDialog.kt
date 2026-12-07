package com.albertsalendah.cafecashier.ui.book

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.albertsalendah.cafecashier.R
import com.albertsalendah.cafecashier.ui.cleanAmountDigits
import com.albertsalendah.cafecashier.ui.components.ThousandsVisualTransformation
import com.albertsalendah.cafecashier.ui.formatRupiah

// Opens a book: the opening cash is confirmed on the spot (0 is allowed; the first book is typed by hand).
// When the last book left an amount in the drawer it is pre-filled, and a different amount needs a note.
@Composable
fun OpenBookDialog(viewModel: BookViewModel, onDismiss: () -> Unit) {
    LaunchedEffect(viewModel) { viewModel.prepareOpening() }
    val suggested by viewModel.suggested.collectAsStateWithLifecycle()

    var cashText by rememberSaveable { mutableStateOf("") }
    var touched by rememberSaveable { mutableStateOf(false) }
    var note by rememberSaveable { mutableStateOf("") }
    var error by rememberSaveable { mutableStateOf<Int?>(null) }
    var busy by rememberSaveable { mutableStateOf(false) }

    // Pre-fill once, as long as the person has not typed anything.
    LaunchedEffect(suggested) {
        if (!touched) suggested?.let { cashText = it.toString() }
    }

    val amount = cashText.toLongOrNull()
    val differs = suggested != null && amount != null && amount != suggested

    AlertDialog(
        onDismissRequest = { if (!busy) onDismiss() },
        title = { Text(stringResource(R.string.book_open_title)) },
        text = {
            Column(
                modifier = Modifier.verticalScroll(rememberScrollState()),
                verticalArrangement = Arrangement.spacedBy(12.dp)
            ) {
                suggested?.let {
                    Text(
                        text = stringResource(R.string.book_opening_suggested, formatRupiah(it)),
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                }
                OutlinedTextField(
                    value = cashText,
                    onValueChange = {
                        touched = true
                        cashText = cleanAmountDigits(it)
                        error = null
                    },
                    singleLine = true,
                    prefix = { Text("Rp ") },
                    label = { Text(stringResource(R.string.opening_cash)) },
                    keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number),
                    visualTransformation = ThousandsVisualTransformation,
                    modifier = Modifier.fillMaxWidth()
                )
                if (differs) {
                    OutlinedTextField(
                        value = note,
                        onValueChange = {
                            note = it.take(200)
                            error = null
                        },
                        label = { Text(stringResource(R.string.book_opening_note)) },
                        modifier = Modifier.fillMaxWidth()
                    )
                }
                error?.let {
                    Text(
                        text = stringResource(it),
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.error
                    )
                }
            }
        },
        confirmButton = {
            TextButton(
                enabled = amount != null && !busy,
                onClick = {
                    busy = true
                    viewModel.open(amount ?: 0L, note) { result ->
                        busy = false
                        when (result) {
                            OpenBookResult.OPENED, OpenBookResult.ALREADY_OPEN -> onDismiss()
                            OpenBookResult.NEGATIVE -> error = R.string.book_opening_invalid
                            OpenBookResult.NOTE_REQUIRED -> error = R.string.book_opening_note_required
                            OpenBookResult.NOT_ALLOWED -> error = R.string.book_open_not_allowed
                            OpenBookResult.FAILED -> error = R.string.book_open_failed
                        }
                    }
                }
            ) { Text(stringResource(R.string.book_open_confirm)) }
        },
        dismissButton = {
            TextButton(enabled = !busy, onClick = onDismiss) { Text(stringResource(R.string.cancel)) }
        }
    )
}
