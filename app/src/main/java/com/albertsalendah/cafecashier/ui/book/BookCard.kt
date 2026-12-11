package com.albertsalendah.cafecashier.ui.book

import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedCard
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.pluralStringResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.viewmodel.compose.viewModel
import com.albertsalendah.cafecashier.R
import com.albertsalendah.cafecashier.ui.appViewModelFactory
import com.albertsalendah.cafecashier.ui.formatBillTime
import com.albertsalendah.cafecashier.ui.formatRupiah

// "Today's book" (findings §4): at the top of the Sales tab for everyone. It shows the open book, its sales
// so far and who opened it, or says no book is open and, for people who may open one, offers to open it.
// "Close for today" is for people who may close.
@Composable
fun BookCard(onClose: () -> Unit, modifier: Modifier = Modifier) {
    val viewModel = viewModel<BookViewModel>(factory = appViewModelFactory())
    val state by viewModel.state.collectAsStateWithLifecycle()
    val canOpen by viewModel.canOpen.collectAsStateWithLifecycle()
    val canClose by viewModel.canClose.collectAsStateWithLifecycle()
    val canEditOpening by viewModel.canEditOpening.collectAsStateWithLifecycle()
    var showOpen by rememberSaveable { mutableStateOf(false) }
    var showChange by rememberSaveable { mutableStateOf(false) }

    when (val current = state) {
        BookState.Loading -> Unit
        BookState.None -> OutlinedCard(modifier = modifier.fillMaxWidth()) {
            Column(modifier = Modifier.padding(16.dp)) {
                Text(stringResource(R.string.book_card_title), style = MaterialTheme.typography.labelLarge)
                Text(
                    text = stringResource(R.string.book_none),
                    style = MaterialTheme.typography.titleMedium
                )
                if (canOpen) {
                    Button(
                        onClick = { showOpen = true },
                        modifier = Modifier.padding(top = 8.dp)
                    ) { Text(stringResource(R.string.book_open_button)) }
                } else {
                    Text(
                        text = stringResource(R.string.book_none_ask),
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                }
            }
        }

        is BookState.Open -> OutlinedCard(modifier = modifier.fillMaxWidth()) {
            Column(modifier = Modifier.padding(16.dp)) {
                Text(stringResource(R.string.book_card_title), style = MaterialTheme.typography.labelLarge)
                Text(bookLabelText(current.book), style = MaterialTheme.typography.titleMedium)
                Text(
                    text = stringResource(R.string.book_net_sales, formatRupiah(current.netSales)),
                    style = MaterialTheme.typography.headlineSmall
                )
                Text(
                    text = pluralStringResource(R.plurals.sales_count, current.paidCount, current.paidCount),
                    style = MaterialTheme.typography.bodyMedium,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
                Text(
                    text = stringResource(
                        R.string.book_opened_line,
                        formatBillTime(current.book.openedAt),
                        current.book.openedByName ?: stringResource(R.string.book_unknown_person)
                    ),
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
                // The opener (or an Admin) can fix a mistyped opening cash until the first sale.
                if (canEditOpening) {
                    TextButton(onClick = { showChange = true }) {
                        Text(stringResource(R.string.opening_change_title))
                    }
                }
                // Only for people who may close (hidden, not greyed, for the others). It starts the closing
                // flow; nothing is closed until the PIN is accepted there.
                if (canClose) {
                    Button(
                        onClick = onClose,
                        colors = ButtonDefaults.buttonColors(
                            containerColor = MaterialTheme.colorScheme.error,
                            contentColor = MaterialTheme.colorScheme.onError
                        ),
                        modifier = Modifier.padding(top = 8.dp)
                    ) { Text(stringResource(R.string.book_close_button)) }
                }
            }
        }
    }

    if (showOpen) OpenBookDialog(viewModel = viewModel, onDismiss = { showOpen = false })
    if (showChange) ChangeOpeningDialog(viewModel = viewModel, onDismiss = { showChange = false })
}
