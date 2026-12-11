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
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.albertsalendah.cafecashier.R
import com.albertsalendah.cafecashier.data.db.Book
import com.albertsalendah.cafecashier.data.db.OpeningChangeResult
import com.albertsalendah.cafecashier.domain.MAX_OPENING_NOTE_LENGTH
import com.albertsalendah.cafecashier.ui.cleanAmountDigits
import com.albertsalendah.cafecashier.ui.components.ThousandsVisualTransformation

// Changes the open book's opening cash before its first sale (findings §4). A note is required and the
// change is logged.
@Composable
fun ChangeOpeningDialog(viewModel: BookViewModel, onDismiss: () -> Unit) {
    val state by viewModel.state.collectAsStateWithLifecycle()
    val book = (state as? BookState.Open)?.book ?: return
    ChangeOpeningContent(book, viewModel, onDismiss)
}

@Composable
private fun ChangeOpeningContent(book: Book, viewModel: BookViewModel, onDismiss: () -> Unit) {
    var cashText by rememberSaveable(book.id) { mutableStateOf(book.openingCash.toString()) }
    var note by rememberSaveable(book.id) { mutableStateOf("") }
    var error by rememberSaveable(book.id) { mutableStateOf<Int?>(null) }
    var busy by remember { mutableStateOf(false) }
    val amount = cashText.toLongOrNull()

    AlertDialog(
        onDismissRequest = { if (!busy) onDismiss() },
        title = { Text(stringResource(R.string.opening_change_title)) },
        text = {
            Column(
                modifier = Modifier.verticalScroll(rememberScrollState()),
                verticalArrangement = Arrangement.spacedBy(12.dp)
            ) {
                OutlinedTextField(
                    value = cashText,
                    onValueChange = {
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
                OutlinedTextField(
                    value = note,
                    onValueChange = {
                        note = it.take(MAX_OPENING_NOTE_LENGTH)
                        error = null
                    },
                    label = { Text(stringResource(R.string.opening_change_note)) },
                    modifier = Modifier.fillMaxWidth()
                )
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
                enabled = amount != null && amount != book.openingCash && note.isNotBlank() && !busy,
                onClick = {
                    busy = true
                    viewModel.changeOpeningCash(book.id, amount ?: 0L, note) { result ->
                        busy = false
                        when (result) {
                            OpeningChangeResult.CHANGED, OpeningChangeResult.UNCHANGED -> onDismiss()
                            OpeningChangeResult.HAS_SALES -> error = R.string.opening_change_has_sales
                            OpeningChangeResult.NOT_ALLOWED -> error = R.string.opening_change_not_allowed
                            OpeningChangeResult.NOT_OPEN -> error = R.string.book_needed_ask
                            OpeningChangeResult.NEGATIVE -> error = R.string.book_opening_invalid
                            OpeningChangeResult.NOTE_REQUIRED -> error = R.string.book_opening_note_required
                            null -> error = R.string.opening_change_failed
                        }
                    }
                }
            ) { Text(stringResource(R.string.save)) }
        },
        dismissButton = {
            TextButton(enabled = !busy, onClick = onDismiss) { Text(stringResource(R.string.cancel)) }
        }
    )
}
