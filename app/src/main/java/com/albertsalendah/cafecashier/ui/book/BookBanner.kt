package com.albertsalendah.cafecashier.ui.book

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.pluralStringResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import com.albertsalendah.cafecashier.R
import com.albertsalendah.cafecashier.data.db.Book
import com.albertsalendah.cafecashier.domain.BOOK_BANNER_RED_DAYS
import com.albertsalendah.cafecashier.domain.bookLabel

// Shown on every tab when the open book is from an earlier day (findings §4): yellow, red from 3 days.
// Selling is never blocked. People who may close get "Close it now". [ageDays] is at least 1.
@Composable
fun BookBanner(
    book: Book,
    ageDays: Int,
    canClose: Boolean,
    onClose: () -> Unit,
    modifier: Modifier = Modifier
) {
    val red = ageDays >= BOOK_BANNER_RED_DAYS
    val container = if (red) MaterialTheme.colorScheme.errorContainer else MaterialTheme.colorScheme.tertiaryContainer
    val content = if (red) MaterialTheme.colorScheme.onErrorContainer else MaterialTheme.colorScheme.onTertiaryContainer
    Column(
        modifier = modifier
            .fillMaxWidth()
            .background(container)
            .padding(horizontal = 16.dp, vertical = 8.dp),
        verticalArrangement = Arrangement.spacedBy(2.dp)
    ) {
        Text(
            text = if (ageDays == 1) {
                stringResource(R.string.book_banner_yesterday, bookLabel(book))
            } else {
                pluralStringResource(R.plurals.book_banner_days, ageDays, bookLabel(book), ageDays)
            },
            style = MaterialTheme.typography.bodyMedium,
            color = content
        )
        if (canClose) {
            TextButton(onClick = onClose) { Text(stringResource(R.string.book_close_now), color = content) }
        }
    }
}
