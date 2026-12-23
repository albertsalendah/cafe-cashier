package com.albertsalendah.cafecashier.ui.book

import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedCard
import androidx.compose.material3.Scaffold
import androidx.compose.material3.SnackbarHost
import androidx.compose.material3.SnackbarHostState
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.TopAppBar
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.pluralStringResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.viewmodel.compose.viewModel
import com.albertsalendah.cafecashier.R
import com.albertsalendah.cafecashier.data.MIME_PDF
import com.albertsalendah.cafecashier.data.ReportExporter
import com.albertsalendah.cafecashier.domain.BookRow
import com.albertsalendah.cafecashier.domain.MonthGroup
import com.albertsalendah.cafecashier.domain.YearGroup
import com.albertsalendah.cafecashier.ui.appViewModelFactory
import com.albertsalendah.cafecashier.ui.formatBillTime
import com.albertsalendah.cafecashier.ui.formatRupiah
import com.albertsalendah.cafecashier.ui.order.billDateText
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.launch
import java.time.YearMonth
import java.time.format.DateTimeFormatter
import java.util.Locale

// "December 2026" for a "2026-12" month key, in the language of the phone.
private fun monthTitle(month: String): String =
    YearMonth.parse(month).format(DateTimeFormatter.ofPattern("MMMM yyyy", Locale.getDefault()))
        .replaceFirstChar { it.titlecase(Locale.getDefault()) }

// The Books list (Phase 6b, design D7; Admin only, Q40): today's open book on top, then closed books by year
// and month. A header shows how many books and their sales total (from the figures frozen at close). Tap a
// closed book for its closing report.
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun BooksScreen(onBack: () -> Unit, onOpenBook: (Long) -> Unit) {
    val viewModel = viewModel<BooksViewModel>(factory = appViewModelFactory())
    val open by viewModel.openBook.collectAsStateWithLifecycle()
    val years by viewModel.years.collectAsStateWithLifecycle()
    val expandedYears by viewModel.expandedYears.collectAsStateWithLifecycle()
    val expandedMonths by viewModel.expandedMonths.collectAsStateWithLifecycle()
    val booksByMonth by viewModel.booksByMonth.collectAsStateWithLifecycle()

    // One tap on "PDF" in a row makes the closing report PDF from the frozen copy and opens the share sheet (G6.5).
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    val exporter = remember(context) { ReportExporter(context) }
    val snackbarHostState = remember { SnackbarHostState() }
    var pdfBusy by remember { mutableStateOf(false) }
    val exportFailed = stringResource(R.string.export_failed)
    val shareTitle = stringResource(R.string.export_share_title)
    fun sharePdf(bookId: Long) {
        if (pdfBusy) return
        pdfBusy = true
        scope.launch {
            var failed = false
            try {
                val ready = viewModel.readyReport(bookId) ?: throw IllegalStateException("No report")
                val doc = buildClosingPdfDoc(context, ready.report, ready.storeName, ready.outcomes)
                val file = exporter.writePdf("closing-report_${ready.report.bookLabel}.pdf", doc)
                exporter.share(file, MIME_PDF, shareTitle)
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                failed = true
            } finally {
                pdfBusy = false
            }
            if (failed) snackbarHostState.showSnackbar(exportFailed)
        }
    }

    Scaffold(
        modifier = Modifier.fillMaxSize(),
        snackbarHost = { SnackbarHost(snackbarHostState) },
        topBar = {
            TopAppBar(
                title = { Text(stringResource(R.string.books_title)) },
                navigationIcon = { TextButton(onClick = onBack) { Text(stringResource(R.string.back)) } }
            )
        }
    ) { innerPadding ->
        val groups = years
        if (groups == null || open is BookState.Loading) {
            Box(modifier = Modifier.fillMaxSize().padding(innerPadding), contentAlignment = Alignment.Center) {
                CircularProgressIndicator()
            }
            return@Scaffold
        }
        LazyColumn(
            modifier = Modifier.fillMaxSize().padding(innerPadding),
            contentPadding = androidx.compose.foundation.layout.PaddingValues(16.dp),
            verticalArrangement = Arrangement.spacedBy(8.dp)
        ) {
            (open as? BookState.Open)?.let { current ->
                item(key = "open") { OpenBookCard(current) }
            }
            if (groups.isEmpty()) {
                item(key = "empty") {
                    Text(
                        stringResource(R.string.books_empty),
                        style = MaterialTheme.typography.bodyMedium,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                        modifier = Modifier.padding(top = 8.dp)
                    )
                }
            }
            groups.forEach { group ->
                val yearOpen = group.year in expandedYears
                item(key = "y${group.year}") {
                    YearHeader(group, yearOpen) { viewModel.toggleYear(group.year) }
                }
                if (yearOpen) {
                    group.months.forEach { month ->
                        val monthOpen = month.month in expandedMonths
                        item(key = "m${month.month}") {
                            MonthHeader(month, monthOpen) { viewModel.toggleMonth(month.month) }
                        }
                        if (monthOpen) {
                            items(booksByMonth[month.month].orEmpty(), key = { "b${it.id}" }) { row ->
                                BookRowItem(row, onPdf = { sharePdf(row.id) }) { onOpenBook(row.id) }
                            }
                        }
                    }
                }
            }
        }
    }
}

@Composable
private fun OpenBookCard(current: BookState.Open) {
    OutlinedCard(modifier = Modifier.fillMaxWidth()) {
        Column(modifier = Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(2.dp)) {
            Text(stringResource(R.string.books_open_now), style = MaterialTheme.typography.labelLarge)
            Text(bookLabelText(current.book), style = MaterialTheme.typography.titleMedium)
            Text(
                stringResource(R.string.book_net_sales, formatRupiah(current.netSales)),
                style = MaterialTheme.typography.titleLarge
            )
            Text(
                pluralStringResource(R.plurals.sales_count, current.paidCount, current.paidCount),
                style = MaterialTheme.typography.bodyMedium,
                color = MaterialTheme.colorScheme.onSurfaceVariant
            )
            Text(
                stringResource(
                    R.string.book_opened_line,
                    formatBillTime(current.book.openedAt),
                    current.book.openedByName ?: stringResource(R.string.book_unknown_person)
                ),
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant
            )
        }
    }
}

@Composable
private fun GroupLine(
    title: String,
    count: Int,
    total: Long,
    expanded: Boolean,
    big: Boolean,
    onClick: () -> Unit
) {
    Column(modifier = Modifier.fillMaxWidth().clickable(onClick = onClick).padding(vertical = 8.dp)) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Text(if (expanded) "▾" else "▸", modifier = Modifier.padding(end = 8.dp))
            Text(
                title,
                style = if (big) MaterialTheme.typography.titleLarge else MaterialTheme.typography.titleMedium,
                modifier = Modifier.weight(1f)
            )
            Text(formatRupiah(total), style = MaterialTheme.typography.titleSmall)
        }
        Text(
            pluralStringResource(R.plurals.books_count, count, count),
            style = MaterialTheme.typography.bodySmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
            modifier = Modifier.padding(start = 24.dp)
        )
    }
    HorizontalDivider()
}

@Composable
private fun YearHeader(group: YearGroup, expanded: Boolean, onClick: () -> Unit) =
    GroupLine(group.year.toString(), group.count, group.salesTotal, expanded, big = true, onClick = onClick)

@Composable
private fun MonthHeader(month: MonthGroup, expanded: Boolean, onClick: () -> Unit) =
    Box(modifier = Modifier.padding(start = 16.dp)) {
        GroupLine(monthTitle(month.month), month.count, month.salesTotal, expanded, big = false, onClick = onClick)
    }

@Composable
private fun BookRowItem(row: BookRow, onPdf: () -> Unit, onClick: () -> Unit) {
    OutlinedCard(
        onClick = onClick,
        modifier = Modifier.fillMaxWidth().padding(start = 32.dp)
    ) {
        Column(modifier = Modifier.padding(12.dp), verticalArrangement = Arrangement.spacedBy(2.dp)) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Text(
                    stringResource(R.string.book_label, row.label, billDateText(row.openedBusinessDate)),
                    style = MaterialTheme.typography.titleSmall,
                    modifier = Modifier.weight(1f)
                )
                row.salesTotal?.let { Text(formatRupiah(it), style = MaterialTheme.typography.titleSmall) }
                // A closed book has a frozen closing report: its PDF is one tap away.
                if (row.closedAt != null) TextButton(onClick = onPdf) { Text(stringResource(R.string.books_pdf_button)) }
            }
            row.closedAt?.let {
                Text(
                    stringResource(
                        R.string.book_closed_line,
                        formatBillTime(it),
                        row.closedByName ?: stringResource(R.string.book_unknown_person)
                    ),
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
            }
            if (row.closedByStaff) {
                Text(
                    if (row.unreviewedAtClose > 0) {
                        pluralStringResource(R.plurals.books_closed_by_staff_unreviewed, row.unreviewedAtClose, row.unreviewedAtClose)
                    } else {
                        stringResource(R.string.books_closed_by_staff)
                    },
                    style = MaterialTheme.typography.bodySmall,
                    color = if (row.unreviewedAtClose > 0) MaterialTheme.colorScheme.error
                    else MaterialTheme.colorScheme.onSurfaceVariant
                )
            }
        }
    }
}
