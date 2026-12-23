package com.albertsalendah.cafecashier.ui.book

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Button
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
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
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.viewmodel.compose.viewModel
import androidx.lifecycle.viewmodel.initializer
import androidx.lifecycle.viewmodel.viewModelFactory
import com.albertsalendah.cafecashier.CafeCashierApp
import com.albertsalendah.cafecashier.R
import com.albertsalendah.cafecashier.data.MIME_PDF
import com.albertsalendah.cafecashier.data.ReportExporter
import com.albertsalendah.cafecashier.ui.reports.rememberFileSaver
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.launch

// One closed book's closing report, from the frozen copy (Phase 6b, Admin only, Q40). It shows everything the
// report holds, drawer figures included, and can be shared as a PDF made from the same copy.
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun BookReportScreen(bookId: Long, onBack: () -> Unit) {
    val app = LocalContext.current.applicationContext as CafeCashierApp
    val viewModel = viewModel<BookReportViewModel>(
        factory = viewModelFactory {
            initializer { BookReportViewModel(bookId, app.database.reportDao(), app.database.settingsDao(), app.session) }
        }
    )
    val state by viewModel.state.collectAsStateWithLifecycle()

    val context = LocalContext.current
    val exporter = remember(context) { ReportExporter(context) }
    val scope = rememberCoroutineScope()
    val snackbarHostState = remember { SnackbarHostState() }
    var exporting by remember { mutableStateOf(false) }
    val exportFailed = stringResource(R.string.export_failed)
    val shareTitle = stringResource(R.string.export_share_title)

    val saveFailed = stringResource(R.string.export_save_failed)
    val savedMessage = stringResource(R.string.export_saved)
    val saver = rememberFileSaver(exporter) { ok ->
        scope.launch { snackbarHostState.showSnackbar(if (ok) savedMessage else saveFailed) }
    }

    // Makes the PDF from the frozen copy, then opens the share sheet or the "save as" screen.
    fun exportPdf(current: BookReportState.Ready, share: Boolean) {
        exporting = true
        scope.launch {
            var failed = false
            try {
                if (!viewModel.mayView()) throw IllegalStateException("Not allowed")
                val doc = buildClosingPdfDoc(context, current.report, current.storeName, current.outcomes)
                val file = exporter.writePdf("closing-report_${current.report.bookLabel}.pdf", doc)
                if (share) exporter.share(file, MIME_PDF, shareTitle) else saver.save(file, MIME_PDF)
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                failed = true
            } finally {
                exporting = false
            }
            if (failed) snackbarHostState.showSnackbar(exportFailed)
        }
    }

    Scaffold(
        modifier = Modifier.fillMaxSize(),
        topBar = {
            TopAppBar(
                title = { Text(stringResource(R.string.books_report_title)) },
                navigationIcon = { TextButton(onClick = onBack) { Text(stringResource(R.string.back)) } }
            )
        },
        snackbarHost = { SnackbarHost(snackbarHostState) }
    ) { innerPadding ->
        when (val current = state) {
            BookReportState.Loading -> Centered(innerPadding) { CircularProgressIndicator() }
            BookReportState.NotFound -> Centered(innerPadding) { Message(stringResource(R.string.books_not_found)) }
            is BookReportState.NoReport -> Centered(innerPadding) {
                Column(horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    Text(current.bookLabel, style = MaterialTheme.typography.titleMedium)
                    Message(stringResource(R.string.books_report_missing))
                }
            }
            is BookReportState.Ready -> Column(
                modifier = Modifier
                    .fillMaxSize()
                    .padding(innerPadding)
                    .verticalScroll(rememberScrollState())
                    .padding(16.dp),
                verticalArrangement = Arrangement.spacedBy(16.dp)
            ) {
                ReportSummary(current.report, showDrawer = true, detailed = true, outcomes = current.outcomes)
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp), modifier = Modifier.fillMaxWidth()) {
                    Button(
                        enabled = !exporting,
                        modifier = Modifier.weight(1f),
                        onClick = { exportPdf(current, share = true) }
                    ) { Text(stringResource(R.string.books_share_pdf)) }
                    OutlinedButton(
                        enabled = !exporting,
                        modifier = Modifier.weight(1f),
                        onClick = { exportPdf(current, share = false) }
                    ) { Text(stringResource(R.string.export_save)) }
                }
                Text(
                    stringResource(R.string.export_unencrypted_note),
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
            }
        }
    }
}

@Composable
private fun Centered(padding: androidx.compose.foundation.layout.PaddingValues, content: @Composable () -> Unit) {
    Box(modifier = Modifier.fillMaxSize().padding(padding).padding(16.dp), contentAlignment = Alignment.Center) {
        content()
    }
}

@Composable
private fun Message(text: String) {
    Text(text, style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
}
