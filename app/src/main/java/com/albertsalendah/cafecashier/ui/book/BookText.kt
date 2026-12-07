package com.albertsalendah.cafecashier.ui.book

import androidx.compose.runtime.Composable
import androidx.compose.ui.res.stringResource
import com.albertsalendah.cafecashier.R
import com.albertsalendah.cafecashier.data.db.Book
import com.albertsalendah.cafecashier.domain.bookLabel
import com.albertsalendah.cafecashier.ui.order.billDateText

// "2027-001 · 3 Jan": the book's label and the date it was opened.
@Composable
fun bookLabelText(book: Book): String =
    stringResource(R.string.book_label, bookLabel(book), billDateText(book.openedBusinessDate))
