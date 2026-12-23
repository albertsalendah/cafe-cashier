package com.albertsalendah.cafecashier.ui.reports

import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.rememberScrollState
import androidx.compose.material3.Button
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FilterChip
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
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
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.pluralStringResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.viewmodel.compose.viewModel
import com.albertsalendah.cafecashier.R
import com.albertsalendah.cafecashier.data.MIME_CSV
import com.albertsalendah.cafecashier.data.MIME_PDF
import com.albertsalendah.cafecashier.data.ReportExporter
import com.albertsalendah.cafecashier.domain.EpochDayRange
import com.albertsalendah.cafecashier.domain.RangePreset
import com.albertsalendah.cafecashier.domain.productsCsv
import com.albertsalendah.cafecashier.ui.appViewModelFactory
import com.albertsalendah.cafecashier.ui.components.DayPickerDialog
import com.albertsalendah.cafecashier.ui.formatEpochDay
import com.albertsalendah.cafecashier.ui.formatRupiah
import kotlinx.coroutines.launch
import java.io.File
import java.time.LocalDate
import kotlin.coroutines.cancellation.CancellationException

private enum class PickingEnd { FROM, TO }

// Reports for a range of days (Phase 6a): the numbers are database totals (Q44), shown Simple or Full (Q41).
// The same figures are exportable as a PDF and CSV files. Voided sales are never part of the numbers.
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun ReportsScreen(onBack: () -> Unit, onOpenBooks: () -> Unit) {
    val viewModel = viewModel<ReportsViewModel>(factory = appViewModelFactory())
    val preset by viewModel.preset.collectAsStateWithLifecycle()
    val range by viewModel.range.collectAsStateWithLifecycle()
    val state by viewModel.state.collectAsStateWithLifecycle()
    val full by viewModel.full.collectAsStateWithLifecycle()
    // Only use the state when it was built for the range being shown (see ReportsViewModel.state).
    val ui = state?.takeIf { it.range == range }

    val context = LocalContext.current
    val exporter = remember(context) { ReportExporter(context) }
    val scope = rememberCoroutineScope()
    val snackbarHostState = remember { SnackbarHostState() }
    var exporting by rememberSaveable { mutableStateOf(false) }
    var picking by rememberSaveable { mutableStateOf<PickingEnd?>(null) }
    val exportFailed = stringResource(R.string.export_failed)
    val shareTitle = stringResource(R.string.export_share_title)

    val saveFailed = stringResource(R.string.export_save_failed)
    val savedMessage = stringResource(R.string.export_saved)
    val saver = rememberFileSaver(exporter) { ok ->
        scope.launch { snackbarHostState.showSnackbar(if (ok) savedMessage else saveFailed) }
    }

    // Writes one file off the main thread, then opens the share sheet ([share]) or the "save as" screen.
    fun export(mime: String, share: Boolean, makeFile: suspend () -> File) {
        if (exporting) return
        exporting = true
        scope.launch {
            var failed = false
            try {
                // Reports and their files are Admin only, checked again at the moment of the export (Q40).
                if (!viewModel.mayExport()) throw IllegalStateException("Not allowed")
                val file = makeFile()
                if (share) exporter.share(file, mime, shareTitle) else saver.save(file, mime)
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                failed = true
            } finally {
                exporting = false
            }
            // After the buttons are enabled again: showSnackbar waits until the message is gone.
            if (failed) snackbarHostState.showSnackbar(exportFailed)
        }
    }

    Scaffold(
        modifier = Modifier.fillMaxSize(),
        topBar = {
            TopAppBar(
                title = { Text(stringResource(R.string.reports_title)) },
                navigationIcon = { TextButton(onClick = onBack) { Text(stringResource(R.string.back)) } },
                actions = { TextButton(onClick = onOpenBooks) { Text(stringResource(R.string.books_title)) } }
            )
        },
        snackbarHost = { SnackbarHost(snackbarHostState) }
    ) { innerPadding ->
        Column(modifier = Modifier.padding(innerPadding)) {
            RangePicker(
                preset = preset,
                fromDay = range.fromDay,
                toDay = range.toDay,
                onPreset = viewModel::selectPreset,
                onPickFrom = { picking = PickingEnd.FROM },
                onPickTo = { picking = PickingEnd.TO }
            )
            HorizontalDivider()

            ViewSwitch(full = full, onChange = viewModel::setFull)

            if (ui == null) {
                Box(modifier = Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
                    CircularProgressIndicator()
                }
            } else {
                val f = ui.figures
                val before = ui.previous
                LazyColumn(
                    contentPadding = androidx.compose.foundation.layout.PaddingValues(16.dp),
                    verticalArrangement = Arrangement.spacedBy(16.dp)
                ) {
                    item(key = "sales") { SalesCard(f, before) }
                    if (f.range.dayCount > 1) item(key = "chart") { SalesChartCard(f) }
                    item(key = "expenses") { ExpensesCard(f) }
                    item(key = "balance") { BalanceCard(f) }

                    if (full && f.range.dayCount > 1 && f.perDay.isNotEmpty()) {
                        item(key = "days") {
                            Card(stringResource(R.string.report_per_day)) {
                                f.perDay.forEach {
                                    Line(
                                        label = formatEpochDay(it.date) + " · " +
                                            pluralStringResource(R.plurals.sales_count, it.count, it.count),
                                        value = formatRupiah(it.netSales)
                                    )
                                }
                            }
                        }
                    }

                    item(key = "products") { ProductsCard(f, before, showChange = full) }

                    // Q34/35: a range says how many books it touched and how many changes were not reviewed or
                    // were rejected, in the Simple view too (Full shows it at the end, with the other cards).
                    if (!full) item(key = "review") { ReviewCard(f) }

                    if (full) {
                        if (f.byHour.any { it.count > 0 || it.netSales != 0L }) {
                            item(key = "hours") { HoursCard(f) }
                        }
                        if (f.byWeekday.isNotEmpty() && f.range.dayCount > 1) {
                            item(key = "weekdays") { WeekdaysCard(f) }
                        }
                        if (f.categories.isNotEmpty()) item(key = "categories") { CategoriesCard(f) }
                        if (f.addOns.isNotEmpty()) item(key = "addons") { AddOnsCard(f) }
                        if (f.orderTypes.isNotEmpty()) item(key = "ordertypes") { OrderTypesCard(f) }
                        if (f.cashiers.isNotEmpty()) item(key = "cashiers") { CashiersCard(f) }
                        if (f.discounts.isNotEmpty()) item(key = "discounts") { DiscountsCard(f) }
                        item(key = "review") { ReviewCard(f) }
                    }

                    // ---- Export ----
                    item(key = "export") {
                        val labels = csvLabels(context)
                        val csvFile = { kind: CsvKind, name: String ->
                            suspend {
                                exporter.writeCsv(
                                    fileName(name, ui.range, "csv"),
                                    viewModel.csvText(kind, ui.range, labels)
                                )
                            }
                        }
                        Card(stringResource(R.string.report_export)) {
                            ExportRow(stringResource(R.string.export_pdf), !exporting, { share ->
                                export(MIME_PDF, share) {
                                    exporter.writePdf(fileName("report", ui.range, "pdf"), buildReportPdfDoc(context, ui))
                                }
                            })
                            ExportRow(stringResource(R.string.export_sales_csv), !exporting, { share ->
                                export(MIME_CSV, share, csvFile(CsvKind.SALES, "sales"))
                            })
                            ExportRow(stringResource(R.string.export_products_csv), !exporting, { share ->
                                export(MIME_CSV, share) {
                                    exporter.writeCsv(fileName("products", ui.range, "csv"), productsCsv(f.products, labels))
                                }
                            })
                            ExportRow(stringResource(R.string.export_expenses_csv), !exporting, { share ->
                                export(MIME_CSV, share, csvFile(CsvKind.EXPENSES, "expenses"))
                            })
                            ExportRow(stringResource(R.string.export_cash_csv), !exporting, { share ->
                                export(MIME_CSV, share, csvFile(CsvKind.CASH, "cash"))
                            })
                            ExportRow(stringResource(R.string.export_counts_csv), !exporting, { share ->
                                export(MIME_CSV, share, csvFile(CsvKind.COUNTS, "counts"))
                            })
                            ExportRow(stringResource(R.string.export_audit_csv), !exporting, { share ->
                                export(MIME_CSV, share, csvFile(CsvKind.AUDIT, "audit"))
                            })
                            Text(
                                stringResource(R.string.export_unencrypted_note),
                                style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant
                            )
                        }
                    }
                }
            }
        }
    }

    picking?.let { end ->
        DayPickerDialog(
            initialDay = if (end == PickingEnd.FROM) range.fromDay else range.toDay,
            onPicked = {
                if (end == PickingEnd.FROM) viewModel.setFrom(it) else viewModel.setTo(it)
                picking = null
            },
            onDismiss = { picking = null }
        )
    }
}

// One file to export: its name, then Share and Save to phone side by side.
@Composable
private fun ExportRow(label: String, enabled: Boolean, onExport: (share: Boolean) -> Unit) {
    Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
        Text(label, style = MaterialTheme.typography.bodyMedium)
        Row(horizontalArrangement = Arrangement.spacedBy(8.dp), modifier = Modifier.fillMaxWidth()) {
            Button(onClick = { onExport(true) }, enabled = enabled, modifier = Modifier.weight(1f)) {
                Text(stringResource(R.string.export_share))
            }
            OutlinedButton(onClick = { onExport(false) }, enabled = enabled, modifier = Modifier.weight(1f)) {
                Text(stringResource(R.string.export_save))
            }
        }
    }
}

// "sales_2026-11-01_to_2026-11-24.csv" (one date when the range is a single day).
private fun fileName(kind: String, range: EpochDayRange, extension: String): String {
    val from = LocalDate.ofEpochDay(range.fromDay)
    val to = LocalDate.ofEpochDay(range.toDay)
    val dates = if (from == to) "$from" else "${from}_to_$to"
    return "${kind}_$dates.$extension"
}

@Composable
private fun RangePicker(
    preset: RangePreset,
    fromDay: Long,
    toDay: Long,
    onPreset: (RangePreset) -> Unit,
    onPickFrom: () -> Unit,
    onPickTo: () -> Unit
) {
    Column(
        modifier = Modifier.padding(horizontal = 16.dp, vertical = 8.dp),
        verticalArrangement = Arrangement.spacedBy(8.dp)
    ) {
        Row(
            modifier = Modifier.horizontalScroll(rememberScrollState()),
            horizontalArrangement = Arrangement.spacedBy(8.dp)
        ) {
            for (entry in RangePreset.entries) {
                FilterChip(
                    selected = preset == entry,
                    onClick = { onPreset(entry) },
                    label = { Text(stringResource(presetLabel(entry))) }
                )
            }
        }
        if (preset == RangePreset.CUSTOM) {
            Row(
                horizontalArrangement = Arrangement.spacedBy(8.dp),
                verticalAlignment = Alignment.CenterVertically
            ) {
                OutlinedButton(onClick = onPickFrom, modifier = Modifier.weight(1f)) {
                    Text(stringResource(R.string.range_from, formatEpochDay(fromDay)))
                }
                OutlinedButton(onClick = onPickTo, modifier = Modifier.weight(1f)) {
                    Text(stringResource(R.string.range_to, formatEpochDay(toDay)))
                }
            }
        } else {
            Text(
                text = if (fromDay == toDay) formatEpochDay(fromDay)
                else stringResource(R.string.report_range_span, formatEpochDay(fromDay), formatEpochDay(toDay)),
                style = MaterialTheme.typography.bodyMedium,
                color = MaterialTheme.colorScheme.onSurfaceVariant
            )
        }
    }
}

private fun presetLabel(preset: RangePreset): Int = when (preset) {
    RangePreset.TODAY -> R.string.range_today
    RangePreset.YESTERDAY -> R.string.range_yesterday
    RangePreset.THIS_WEEK -> R.string.range_this_week
    RangePreset.THIS_MONTH -> R.string.range_this_month
    RangePreset.CUSTOM -> R.string.range_custom
}

@Composable
internal fun Card(title: String, content: @Composable () -> Unit) {
    OutlinedCard(modifier = Modifier.fillMaxWidth()) {
        Column(
            modifier = Modifier.padding(16.dp),
            verticalArrangement = Arrangement.spacedBy(6.dp)
        ) {
            Text(
                text = title,
                style = MaterialTheme.typography.labelLarge,
                color = MaterialTheme.colorScheme.primary
            )
            content()
        }
    }
}

@Composable
internal fun Line(
    label: String,
    value: String,
    bold: Boolean = false,
    valueColor: androidx.compose.ui.graphics.Color? = null
) {
    val style = if (bold) MaterialTheme.typography.titleMedium else MaterialTheme.typography.bodyMedium
    Row {
        Text(label, style = style, modifier = Modifier.weight(1f).padding(end = 12.dp))
        Text(
            text = value,
            style = style,
            color = valueColor ?: androidx.compose.ui.graphics.Color.Unspecified
        )
    }
}

// Simple (default) or Full, remembered on this phone.
@Composable
private fun ViewSwitch(full: Boolean, onChange: (Boolean) -> Unit) {
    Row(
        modifier = Modifier.padding(horizontal = 16.dp),
        horizontalArrangement = Arrangement.spacedBy(8.dp)
    ) {
        FilterChip(
            selected = !full,
            onClick = { onChange(false) },
            label = { Text(stringResource(R.string.report_view_simple)) }
        )
        FilterChip(
            selected = full,
            onClick = { onChange(true) },
            label = { Text(stringResource(R.string.report_view_full)) }
        )
    }
}
