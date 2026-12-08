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
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FilterChip
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Scaffold
import androidx.compose.material3.SnackbarHost
import androidx.compose.material3.SnackbarHostState
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.TopAppBar
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.pluralStringResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import androidx.lifecycle.viewmodel.compose.viewModel
import com.albertsalendah.cafecashier.R
import com.albertsalendah.cafecashier.data.db.Sale
import com.albertsalendah.cafecashier.domain.ClosingReport
import com.albertsalendah.cafecashier.ui.appViewModelFactory
import com.albertsalendah.cafecashier.ui.formatRupiah
import com.albertsalendah.cafecashier.ui.order.AmountRow
import com.albertsalendah.cafecashier.ui.order.billTitle
import com.albertsalendah.cafecashier.ui.users.PinField

// Closing the book (findings §4): 1) every open bill is carried over or cancelled, 2) the figures, the
// person's own PIN, and the red Close button. Everything is frozen only when the PIN is accepted.
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun CloseBookScreen(onBack: () -> Unit, onOpenAuditLog: () -> Unit) {
    val viewModel = viewModel<CloseBookViewModel>(factory = appViewModelFactory())
    val snackbarHost = remember { SnackbarHostState() }
    val context = LocalContext.current
    val message = viewModel.message
    LaunchedEffect(message) {
        if (message != null) {
            snackbarHost.showSnackbar(context.getString(message))
            viewModel.messageShown()
        }
    }

    Scaffold(
        modifier = Modifier.fillMaxSize(),
        snackbarHost = { SnackbarHost(snackbarHost) },
        topBar = {
            TopAppBar(
                title = { Text(stringResource(R.string.close_title)) },
                navigationIcon = {
                    // After closing there is nothing to go back to but the app.
                    TextButton(onClick = onBack) { Text(stringResource(R.string.back)) }
                }
            )
        }
    ) { innerPadding ->
        Box(modifier = Modifier.fillMaxSize().padding(innerPadding)) {
            when (viewModel.step) {
                CloseStep.LOADING -> Centered { CircularProgressIndicator() }
                CloseStep.NOTHING_OPEN -> Centered { InfoWithOk(R.string.close_nothing_open, onBack) }
                CloseStep.NOT_ALLOWED -> Centered { InfoWithOk(R.string.close_not_allowed, onBack) }
                CloseStep.BILLS -> BillsStep(viewModel)
                CloseStep.REVIEW -> ReviewStep(viewModel, onOpenAuditLog)
                CloseStep.DONE -> DoneStep(viewModel.report, onBack)
            }
        }
    }
}

@Composable
private fun Centered(content: @Composable () -> Unit) {
    Box(modifier = Modifier.fillMaxSize().padding(16.dp), contentAlignment = Alignment.Center) { content() }
}

@Composable
private fun InfoWithOk(textRes: Int, onOk: () -> Unit) {
    Column(horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.spacedBy(12.dp)) {
        Text(stringResource(textRes))
        Button(onClick = onOk) { Text(stringResource(R.string.ok)) }
    }
}

@Composable
private fun BillsStep(viewModel: CloseBookViewModel) {
    Column(
        modifier = Modifier.fillMaxSize().verticalScroll(rememberScrollState()).padding(16.dp),
        verticalArrangement = Arrangement.spacedBy(12.dp)
    ) {
        Text(stringResource(R.string.close_bills_title), style = MaterialTheme.typography.titleMedium)
        Text(
            stringResource(R.string.close_bills_hint),
            style = MaterialTheme.typography.bodyMedium,
            color = MaterialTheme.colorScheme.onSurfaceVariant
        )
        OutlinedButton(onClick = viewModel::carryAll) { Text(stringResource(R.string.close_carry_all)) }
        viewModel.bills.forEach { sale ->
            BillChoice(
                sale = sale,
                cancelReason = viewModel.cancelReasons[sale.id],
                onCancel = { viewModel.setCancel(sale.id, it) },
                onReason = { viewModel.setReason(sale.id, it) }
            )
            HorizontalDivider()
        }
        Button(
            onClick = viewModel::next,
            enabled = viewModel.billsComplete(),
            modifier = Modifier.fillMaxWidth()
        ) { Text(stringResource(R.string.close_next)) }
    }
}

@Composable
private fun BillChoice(
    sale: Sale,
    cancelReason: String?,
    onCancel: (Boolean) -> Unit,
    onReason: (String) -> Unit
) {
    val cancelling = cancelReason != null
    Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
        Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
            Text(billTitle(sale), style = MaterialTheme.typography.bodyLarge)
            Text(formatRupiah(sale.total), style = MaterialTheme.typography.bodyLarge)
        }
        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            FilterChip(
                selected = !cancelling,
                onClick = { onCancel(false) },
                label = { Text(stringResource(R.string.close_carry)) }
            )
            FilterChip(
                selected = cancelling,
                onClick = { onCancel(true) },
                label = { Text(stringResource(R.string.close_cancel_bill)) }
            )
        }
        if (cancelling) {
            OutlinedTextField(
                value = cancelReason.orEmpty(),
                onValueChange = onReason,
                label = { Text(stringResource(R.string.close_cancel_reason)) },
                modifier = Modifier.fillMaxWidth()
            )
        }
    }
}

@Composable
private fun ReviewStep(viewModel: CloseBookViewModel, onOpenAuditLog: () -> Unit) {
    var pin by remember { mutableStateOf("") }
    val preview = viewModel.preview
    Column(
        modifier = Modifier.fillMaxSize().verticalScroll(rememberScrollState()).padding(16.dp),
        verticalArrangement = Arrangement.spacedBy(12.dp)
    ) {
        Text(stringResource(R.string.close_review_title), style = MaterialTheme.typography.titleMedium)
        if (preview == null) {
            CircularProgressIndicator()
        } else {
            ReportSummary(preview)
        }

        val pending = viewModel.pendingReview
        if (pending > 0) {
            Text(
                text = if (viewModel.closedByStaff) {
                    pluralStringResource(R.plurals.close_pending_staff, pending, pending)
                } else {
                    pluralStringResource(R.plurals.close_pending_admin, pending, pending)
                },
                style = MaterialTheme.typography.bodyMedium,
                color = MaterialTheme.colorScheme.error
            )
            OutlinedButton(onClick = onOpenAuditLog) { Text(stringResource(R.string.close_open_audit)) }
        }

        HorizontalDivider()
        Text(
            stringResource(R.string.close_pin_hint),
            style = MaterialTheme.typography.bodyMedium,
            color = MaterialTheme.colorScheme.onSurfaceVariant
        )
        PinField(
            label = stringResource(R.string.close_pin_label),
            value = pin,
            onChange = { pin = it },
            isError = viewModel.pinWrong
        )
        if (viewModel.pinWrong) {
            Text(stringResource(R.string.pin_wrong), color = MaterialTheme.colorScheme.error)
        }
        if (viewModel.pinLockedSeconds > 0) {
            Text(
                stringResource(R.string.pin_locked, viewModel.pinLockedSeconds),
                color = MaterialTheme.colorScheme.error
            )
        }
        Button(
            onClick = {
                viewModel.close(pin)
                pin = ""
            },
            enabled = pin.isNotEmpty() && !viewModel.busy && preview != null,
            colors = ButtonDefaults.buttonColors(
                containerColor = MaterialTheme.colorScheme.error,
                contentColor = MaterialTheme.colorScheme.onError
            ),
            modifier = Modifier.fillMaxWidth()
        ) { Text(stringResource(R.string.close_button)) }
        if (viewModel.bills.isNotEmpty()) {
            TextButton(onClick = viewModel::back, modifier = Modifier.fillMaxWidth()) {
                Text(stringResource(R.string.back))
            }
        }
    }
}

@Composable
private fun DoneStep(report: ClosingReport?, onOk: () -> Unit) {
    Column(
        modifier = Modifier.fillMaxSize().verticalScroll(rememberScrollState()).padding(16.dp),
        verticalArrangement = Arrangement.spacedBy(12.dp)
    ) {
        Text(stringResource(R.string.close_done_title), style = MaterialTheme.typography.titleMedium)
        Text(
            stringResource(R.string.close_done_hint),
            style = MaterialTheme.typography.bodyMedium,
            color = MaterialTheme.colorScheme.onSurfaceVariant
        )
        if (report != null) ReportSummary(report)
        Button(onClick = onOk, modifier = Modifier.fillMaxWidth()) { Text(stringResource(R.string.ok)) }
    }
}

// The figures of a closing report (frozen after close, a preview before).
@Composable
private fun ReportSummary(report: ClosingReport) {
    Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
        Text(report.bookLabel, style = MaterialTheme.typography.titleSmall)
        if (report.spansDays > 1) {
            Text(
                stringResource(R.string.close_spans_days, report.spansDays),
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant
            )
        }
        AmountRow(stringResource(R.string.close_sales_count), report.sales.paidCount.toString())
        AmountRow(stringResource(R.string.close_net_sales), formatRupiah(report.sales.netSales), emphasised = true)
        AmountRow(stringResource(R.string.close_total), formatRupiah(report.sales.total))
        val discounts = report.sales.productDiscounts + report.sales.orderDiscounts
        if (discounts > 0) AmountRow(stringResource(R.string.close_discounts), formatRupiah(discounts))
        if (report.voided.count > 0) {
            AmountRow(
                stringResource(R.string.close_voided, report.voided.count),
                formatRupiah(report.voided.total)
            )
        }
        if (report.carried.count > 0) {
            AmountRow(
                stringResource(R.string.close_carried, report.carried.count),
                formatRupiah(report.carried.total)
            )
        }
        if (report.cancelled.count > 0) {
            AmountRow(
                stringResource(R.string.close_cancelled, report.cancelled.count),
                formatRupiah(report.cancelled.total)
            )
        }
        if (report.cashiers.size > 1) {
            HorizontalDivider()
            report.cashiers.forEach {
                AmountRow(
                    it.name ?: stringResource(R.string.book_unknown_person),
                    formatRupiah(it.netSales)
                )
            }
        }
        if (report.unreviewedAtClose > 0) {
            Text(
                pluralStringResource(R.plurals.close_unreviewed, report.unreviewedAtClose, report.unreviewedAtClose),
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.error
            )
        }
    }
}
