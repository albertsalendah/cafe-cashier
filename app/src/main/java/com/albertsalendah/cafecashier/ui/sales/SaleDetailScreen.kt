package com.albertsalendah.cafecashier.ui.sales

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.ExperimentalMaterial3Api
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
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.style.TextDecoration
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.viewmodel.compose.viewModel
import androidx.lifecycle.viewmodel.initializer
import androidx.lifecycle.viewmodel.viewModelFactory
import com.albertsalendah.cafecashier.CafeCashierApp
import com.albertsalendah.cafecashier.R
import com.albertsalendah.cafecashier.data.db.Refund
import com.albertsalendah.cafecashier.data.db.Sale
import com.albertsalendah.cafecashier.data.db.SaleItem
import com.albertsalendah.cafecashier.data.db.SaleItemOption
import com.albertsalendah.cafecashier.data.db.SaleItemStatus
import com.albertsalendah.cafecashier.domain.HistoryStatus
import com.albertsalendah.cafecashier.domain.cleanVoidReason
import com.albertsalendah.cafecashier.ui.users.PinField
import com.albertsalendah.cafecashier.domain.historyStatus
import com.albertsalendah.cafecashier.domain.lineNetAmount
import com.albertsalendah.cafecashier.domain.refundableLeft
import com.albertsalendah.cafecashier.ui.addOnLabel
import com.albertsalendah.cafecashier.ui.formatBillTime
import com.albertsalendah.cafecashier.ui.formatRupiah
import com.albertsalendah.cafecashier.ui.order.amountTexts
import com.albertsalendah.cafecashier.ui.order.billTitle
import com.albertsalendah.cafecashier.ui.order.orderTypeLabel
import com.albertsalendah.cafecashier.ui.receipt.rememberReceiptActions
import kotlinx.coroutines.launch
import java.time.LocalDate

// One sale in full: its lines, every amount that makes up the total, the cash received and change,
// who created, paid and cancelled it, and (for a paid sale, Admin only: [canVoid]) a Void button.
// A voided sale shows when and why it was voided. Its refunds are listed below; an Admin ([canRefund])
// may refund what is left while a book is open (Phase 4c-3b).
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun SaleDetailScreen(saleId: Long, canVoid: Boolean, canRefund: Boolean, onBack: () -> Unit) {
    val app = LocalContext.current.applicationContext as CafeCashierApp
    val viewModel = viewModel<SaleDetailViewModel>(
        factory = viewModelFactory {
            initializer {
                SaleDetailViewModel(
                    saleId = saleId,
                    saleDao = app.database.saleDao(),
                    saleItemDao = app.database.saleItemDao(),
                    saleItemOptionDao = app.database.saleItemOptionDao(),
                    saleWriteDao = app.database.saleWriteDao(),
                    bookDao = app.database.bookDao(),
                    refundDao = app.database.refundDao(),
                    businessClock = app.businessClock,
                    session = app.session
                )
            }
        }
    )
    val state by viewModel.state.collectAsStateWithLifecycle()
    val voiding by viewModel.voiding.collectAsStateWithLifecycle()
    val failed by viewModel.failed.collectAsStateWithLifecycle()
    val voidable by viewModel.voidable.collectAsStateWithLifecycle()
    val refunds by viewModel.refunds.collectAsStateWithLifecycle()
    val bookOpen by viewModel.bookOpen.collectAsStateWithLifecycle()
    val refundSaved by viewModel.refundSaved.collectAsStateWithLifecycle()
    val receiptAllowed by viewModel.receiptAllowed.collectAsStateWithLifecycle()
    val refundSlipAllowed by viewModel.refundSlipAllowed.collectAsStateWithLifecycle()
    var showVoid by rememberSaveable { mutableStateOf(false) }
    var reason by rememberSaveable { mutableStateOf("") }
    // The PIN is never saved with the screen state.
    var voidPin by remember { mutableStateOf("") }
    val voidState = viewModel.voidPinState
    LaunchedEffect(voidState.finished) {
        if (voidState.finished) {
            showVoid = false
            reason = ""
            voidPin = ""
            viewModel.voidDialogClosed()
        }
    }

    val snackbarHostState = remember { SnackbarHostState() }
    val receiptScope = rememberCoroutineScope()
    val receiptContext = LocalContext.current
    val receipt = rememberReceiptActions { res ->
        receiptScope.launch { snackbarHostState.showSnackbar(receiptContext.getString(res)) }
    }
    val failedText = stringResource(R.string.void_failed)
    LaunchedEffect(failed) {
        if (failed) {
            snackbarHostState.showSnackbar(failedText)
            viewModel.failureShown()
        }
    }
    val savedText = stringResource(R.string.refund_saved)
    LaunchedEffect(refundSaved) {
        if (refundSaved) {
            snackbarHostState.showSnackbar(savedText)
            viewModel.refundSavedShown()
        }
    }

    Scaffold(
        modifier = Modifier.fillMaxSize(),
        topBar = {
            TopAppBar(
                title = { Text(state?.sale?.let { billTitle(it) } ?: "") },
                navigationIcon = {
                    TextButton(onClick = onBack) { Text(stringResource(R.string.back)) }
                }
            )
        },
        snackbarHost = { SnackbarHost(snackbarHostState) }
    ) { innerPadding ->
        val detail = state
        if (detail == null) {
            Box(
                modifier = Modifier
                    .fillMaxSize()
                    .padding(innerPadding),
                contentAlignment = Alignment.Center
            ) { CircularProgressIndicator() }
        } else {
            val sale = detail.sale
            val status = historyStatus(sale)
            Column(
                modifier = Modifier
                    .fillMaxSize()
                    .padding(innerPadding)
                    .padding(16.dp)
                    .verticalScroll(rememberScrollState()),
                verticalArrangement = Arrangement.spacedBy(12.dp)
            ) {
                Header(sale, status)
                HorizontalDivider()
                val optionsByItem = detail.options.groupBy { it.saleItemId }
                detail.items.forEach { LineRow(it, optionsByItem[it.id].orEmpty()) }
                HorizontalDivider()
                Amounts(sale, voided = status != HistoryStatus.PAID)
                if (status == HistoryStatus.VOIDED || status == HistoryStatus.CANCELLED) {
                    HorizontalDivider()
                    VoidInfo(sale, status)
                }
                People(sale, status)
                val left = refundableLeft(sale.total, refunds.sumOf { it.amount })
                if (refunds.isNotEmpty()) {
                    HorizontalDivider()
                    RefundsInfo(
                        sale = sale,
                        refunds = refunds,
                        slipAllowed = refundSlipAllowed && canRefund,
                        slipBusy = receipt.busy,
                        onShareSlip = { id -> if (viewModel.refundSlipAllowed.value) receipt.shareRefundSlip(sale.id, id) },
                        onSaveSlip = { id -> if (viewModel.refundSlipAllowed.value) receipt.saveRefundSlip(sale.id, id) }
                    )
                }
                if (receiptAllowed) {
                    HorizontalDivider()
                    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        OutlinedButton(
                            onClick = { if (viewModel.receiptAllowed.value) receipt.shareReceipt(sale.id, copy = true) },
                            enabled = !receipt.busy,
                            modifier = Modifier.weight(1f)
                        ) { Text(stringResource(R.string.receipt_share)) }
                        OutlinedButton(
                            onClick = { if (viewModel.receiptAllowed.value) receipt.saveReceipt(sale.id, copy = true) },
                            enabled = !receipt.busy,
                            modifier = Modifier.weight(1f)
                        ) { Text(stringResource(R.string.receipt_save)) }
                    }
                }
                if (status == HistoryStatus.PAID && canRefund && left > 0) {
                    if (bookOpen) {
                        OutlinedButton(
                            onClick = viewModel::openRefundForm,
                            modifier = Modifier.fillMaxWidth()
                        ) { Text(stringResource(R.string.refund_button)) }
                    } else {
                        Text(
                            text = stringResource(R.string.refund_needs_book),
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                    }
                }
                if (status == HistoryStatus.PAID && canVoid && !voidable) {
                    Text(
                        text = stringResource(
                            if (refunds.isNotEmpty()) R.string.refund_no_void else R.string.void_book_closed
                        ),
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                }
                if (status == HistoryStatus.PAID && canVoid && voidable) {
                    Button(
                        onClick = { showVoid = true },
                        enabled = !voiding,
                        colors = ButtonDefaults.buttonColors(
                            containerColor = MaterialTheme.colorScheme.error,
                            contentColor = MaterialTheme.colorScheme.onError
                        ),
                        modifier = Modifier.fillMaxWidth()
                    ) { Text(stringResource(R.string.void_sale)) }
                }
            }
        }
    }

    val refundForm = viewModel.refundForm
    val detailForRefund = state
    if (refundForm != null && detailForRefund != null) {
        RefundDialog(
            form = refundForm,
            sale = detailForRefund.sale,
            left = refundableLeft(detailForRefund.sale.total, refunds.sumOf { it.amount }),
            viewModel = viewModel
        )
    }

    if (showVoid) {
        AlertDialog(
            onDismissRequest = {
                if (!voidState.busy) {
                    showVoid = false
                    voidPin = ""
                    viewModel.voidDialogClosed()
                }
            },
            title = { Text(stringResource(R.string.void_sale_title)) },
            text = {
                Column(verticalArrangement = Arrangement.spacedBy(12.dp)) {
                    Text(stringResource(R.string.void_sale_message))
                    OutlinedTextField(
                        value = reason,
                        onValueChange = { reason = it.take(200) },
                        label = { Text(stringResource(R.string.void_reason)) },
                        minLines = 2,
                        modifier = Modifier.fillMaxWidth()
                    )
                    PinField(
                        label = stringResource(R.string.refund_pin_label),
                        value = voidPin,
                        onChange = { voidPin = it },
                        isError = voidState.pinWrong
                    )
                    if (voidState.pinWrong) {
                        Text(stringResource(R.string.pin_wrong), color = MaterialTheme.colorScheme.error)
                    }
                    if (voidState.lockedSeconds > 0) {
                        Text(
                            stringResource(R.string.pin_locked, voidState.lockedSeconds),
                            color = MaterialTheme.colorScheme.error
                        )
                    }
                }
            },
            confirmButton = {
                TextButton(
                    onClick = {
                        viewModel.void(reason, voidPin)
                        voidPin = ""
                    },
                    enabled = cleanVoidReason(reason) != null && voidPin.isNotEmpty() && !voidState.busy
                ) { Text(stringResource(R.string.void_sale)) }
            },
            dismissButton = {
                TextButton(
                    onClick = {
                        showVoid = false
                        voidPin = ""
                        viewModel.voidDialogClosed()
                    },
                    enabled = !voidState.busy
                ) { Text(stringResource(R.string.cancel)) }
            }
        )
    }
}

@Composable
private fun Header(sale: Sale, status: HistoryStatus?) {
    Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Text(
                text = saleTitle(sale),
                style = MaterialTheme.typography.titleLarge,
                modifier = Modifier.weight(1f)
            )
            if (status != null) {
                Text(
                    text = historyStatusLabel(status),
                    color = historyStatusColor(status),
                    style = MaterialTheme.typography.labelLarge
                )
            }
        }
        val today = LocalDate.now()
        val whenText = formatBillTime(sale.paidAt ?: sale.cancelledAt ?: sale.createdAt, today)
        Text(
            text = "${orderTypeLabel(sale.orderType)} · $whenText",
            style = MaterialTheme.typography.bodyMedium,
            color = MaterialTheme.colorScheme.onSurfaceVariant
        )
        val customer = sale.customerName?.takeIf { it.isNotBlank() }
        if (customer != null && saleTitleIsNotCustomer(sale)) {
            Text(
                text = customer,
                style = MaterialTheme.typography.bodyMedium,
                color = MaterialTheme.colorScheme.onSurfaceVariant
            )
        }
    }
}

// The customer is already the title when there is no table, so only repeat it below when the title is the table.
private fun saleTitleIsNotCustomer(sale: Sale): Boolean =
    sale.tableNumber?.isNotBlank() == true && sale.orderType == com.albertsalendah.cafecashier.data.db.OrderType.DINE_IN

@Composable
private fun LineRow(item: SaleItem, addOns: List<SaleItemOption>) {
    val cancelled = item.status == SaleItemStatus.CANCELLED
    val strike = if (cancelled) TextDecoration.LineThrough else null
    Row(verticalAlignment = Alignment.Top) {
        Column(modifier = Modifier.weight(1f)) {
            Text(
                text = "${item.quantity} × ${item.productName}",
                textDecoration = strike,
                style = MaterialTheme.typography.bodyLarge
            )
            val details = listOfNotNull(
                // The saved add-ons with their prices; a line from before they had rows shows its text.
                if (addOns.isNotEmpty()) addOns.joinToString(", ") { addOnLabel(it.name, it.price) }
                else item.addOns.takeIf { it.isNotBlank() },
                item.note?.takeIf { it.isNotBlank() },
                if (item.discountPercent > 0) stringResource(R.string.line_discount_percent, item.discountPercent) else null,
                if (cancelled) stringResource(R.string.expense_cancelled) else null
            )
            if (details.isNotEmpty()) {
                Text(
                    text = details.joinToString(" · "),
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
            }
        }
        Text(
            text = formatRupiah(
                lineNetAmount(item.unitPrice, item.quantity, item.discountPercent) +
                    addOns.sumOf { it.price } * item.quantity
            ),
            textDecoration = strike
        )
    }
}

// Subtotal, discounts, tax, rounding and the total, then cash received and change. Rows that are 0 are
// left out, so a sale with no tax shows no tax line at all.
@Composable
private fun Amounts(sale: Sale, voided: Boolean) {
    val strike = if (voided) TextDecoration.LineThrough else null
    Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
        val amountRows = amountTexts(sale)
        amountRows.rows.forEach { (label, value) -> AmountLine(label, value) }
        AmountLine(
            label = stringResource(R.string.total),
            value = formatRupiah(sale.total),
            bold = true,
            strike = strike
        )
        amountRows.includedTaxNote?.let {
            Text(it, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
        }
        val received = sale.cashReceived
        if (received != null) {
            AmountLine(stringResource(R.string.cash_received), formatRupiah(received))
            AmountLine(stringResource(R.string.change_label), formatRupiah(sale.changeAmount ?: 0L))
        }
    }
}

@Composable
private fun AmountLine(label: String, value: String, bold: Boolean = false, strike: TextDecoration? = null) {
    val style = if (bold) MaterialTheme.typography.titleMedium else MaterialTheme.typography.bodyMedium
    Row {
        Text(label, style = style, modifier = Modifier.weight(1f))
        Text(value, style = style, textDecoration = strike)
    }
}

// Who created, paid and cancelled or voided it (#1), with the name as it was at that moment.
// Sales made before accounts existed have no names: their lines are left out.
@Composable
private fun People(sale: Sale, status: HistoryStatus?) {
    val lines = listOfNotNull(
        sale.createdByName?.let { stringResource(R.string.sale_created_by, it) },
        sale.paidByName?.let { stringResource(R.string.sale_paid_by, it) },
        sale.cancelledByName?.let {
            stringResource(
                if (status == HistoryStatus.VOIDED) R.string.sale_voided_by else R.string.sale_cancelled_by,
                it
            )
        }
    )
    if (lines.isEmpty()) return
    HorizontalDivider()
    Column(verticalArrangement = Arrangement.spacedBy(2.dp)) {
        lines.forEach {
            Text(it, style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
        }
    }
}

@Composable
private fun VoidInfo(sale: Sale, status: HistoryStatus) {
    Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
        val at = sale.cancelledAt
        Text(
            text = if (status == HistoryStatus.VOIDED) stringResource(R.string.voided_info_title)
            else stringResource(R.string.cancelled_info_title),
            style = MaterialTheme.typography.titleSmall,
            color = historyStatusColor(status)
        )
        if (at != null) {
            Text(formatBillTime(at), style = MaterialTheme.typography.bodyMedium)
        }
        sale.cancelReason?.takeIf { it.isNotBlank() }?.let {
            Text(
                text = stringResource(R.string.void_reason_line, it),
                style = MaterialTheme.typography.bodyMedium
            )
        }
        if (status == HistoryStatus.VOIDED) {
            Text(
                text = stringResource(R.string.voided_not_counted),
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant
            )
        }
    }
}

// The refunds of the sale (any book): "Refunded Rp 20.000 of Rp 50.000", then each refund with its amount,
// when, who and why.
@Composable
private fun RefundsInfo(
    sale: Sale,
    refunds: List<Refund>,
    slipAllowed: Boolean,
    slipBusy: Boolean,
    onShareSlip: (Long) -> Unit,
    onSaveSlip: (Long) -> Unit
) {
    Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
        Text(
            text = stringResource(R.string.refunds_title),
            style = MaterialTheme.typography.titleSmall,
            color = MaterialTheme.colorScheme.error
        )
        Text(
            text = stringResource(
                R.string.refund_summary,
                formatRupiah(refunds.sumOf { it.amount }),
                formatRupiah(sale.total)
            ),
            style = MaterialTheme.typography.bodyMedium
        )
        refunds.forEach { refund ->
            AmountLine(
                label = listOfNotNull(formatBillTime(refund.at), refund.byName).joinToString(" · "),
                value = "− " + formatRupiah(refund.amount)
            )
            Text(
                text = stringResource(R.string.void_reason_line, refund.reason),
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant
            )
            if (slipAllowed) {
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    TextButton(onClick = { onShareSlip(refund.id) }, enabled = !slipBusy) {
                        Text(stringResource(R.string.refund_slip_share))
                    }
                    TextButton(onClick = { onSaveSlip(refund.id) }, enabled = !slipBusy) {
                        Text(stringResource(R.string.refund_slip_save))
                    }
                }
            }
        }
    }
}
