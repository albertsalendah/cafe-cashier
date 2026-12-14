package com.albertsalendah.cafecashier.ui.book

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.ElevatedCard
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
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.viewmodel.compose.viewModel
import com.albertsalendah.cafecashier.R
import com.albertsalendah.cafecashier.data.AutoRun
import com.albertsalendah.cafecashier.data.db.CashDirection
import com.albertsalendah.cafecashier.data.db.Sale
import com.albertsalendah.cafecashier.data.db.CountKind
import com.albertsalendah.cafecashier.data.db.HandoverResult
import com.albertsalendah.cafecashier.domain.COUNT_DENOMINATIONS
import com.albertsalendah.cafecashier.domain.ClosingReport
import com.albertsalendah.cafecashier.domain.backupFileName
import com.albertsalendah.cafecashier.domain.ReportCount
import com.albertsalendah.cafecashier.domain.ReportHandover
import com.albertsalendah.cafecashier.ui.appViewModelFactory
import com.albertsalendah.cafecashier.ui.audit.auditActionTitle
import com.albertsalendah.cafecashier.ui.bills.DiscardCartDialog
import com.albertsalendah.cafecashier.ui.bills.WaitingCartRow
import com.albertsalendah.cafecashier.ui.cash.cashReasonRes
import com.albertsalendah.cafecashier.ui.cash.correctionKindRes
import com.albertsalendah.cafecashier.ui.components.ThousandsVisualTransformation
import com.albertsalendah.cafecashier.domain.ReportRefunds
import com.albertsalendah.cafecashier.ui.order.billNumberText
import com.albertsalendah.cafecashier.ui.formatRupiah
import com.albertsalendah.cafecashier.ui.order.AmountRow
import com.albertsalendah.cafecashier.ui.order.billTitle
import com.albertsalendah.cafecashier.ui.users.PinField
import java.time.ZoneId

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
                CloseStep.COUNT -> CountStep(viewModel)
                CloseStep.BILLS -> BillsStep(viewModel)
                CloseStep.CASH_OUT -> CashOutStep(viewModel)
                CloseStep.REVIEW -> ReviewStep(viewModel, onOpenAuditLog)
                CloseStep.DONE -> DoneStep(viewModel, onBack)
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
        if (viewModel.waitingCarts.isNotEmpty()) {
            Text(stringResource(R.string.waiting_carts_title), style = MaterialTheme.typography.titleMedium)
            SmallNote(stringResource(R.string.close_carts_hint))
            var discardOwnerId by remember { mutableStateOf<Long?>(null) }
            viewModel.waitingCarts.forEach { cart ->
                WaitingCartRow(
                    cart = cart,
                    onSave = { viewModel.saveCart(cart.userId) },
                    onDiscard = { discardOwnerId = cart.userId }
                )
                HorizontalDivider()
            }
            discardOwnerId?.let { ownerId ->
                val cart = viewModel.waitingCarts.firstOrNull { it.userId == ownerId }
                if (cart == null) {
                    discardOwnerId = null
                } else {
                    DiscardCartDialog(
                        cart = cart,
                        onConfirm = {
                            discardOwnerId = null
                            viewModel.discardCart(ownerId)
                        },
                        onDismiss = { discardOwnerId = null }
                    )
                }
            }
        }
        NextBackButtons(viewModel)
    }
}

// "Next" (or "Review and close" before the last step) and Back for the steps before the review.
@Composable
private fun NextBackButtons(viewModel: CloseBookViewModel) {
    Button(
        onClick = viewModel::next,
        enabled = viewModel.canGoNext,
        modifier = Modifier.fillMaxWidth()
    ) {
        Text(stringResource(if (viewModel.nextIsReview) R.string.close_next else R.string.close_step_next))
    }
    if (viewModel.canGoBack) {
        TextButton(onClick = viewModel::back, modifier = Modifier.fillMaxWidth()) {
            Text(stringResource(R.string.back))
        }
    }
}

// The blind count (Q10, Q11): the expected cash is hidden until the count is checked; after that the count
// is final and a difference above the tolerance needs a note.
@Composable
private fun CountStep(viewModel: CloseBookViewModel) {
    val counted = viewModel.counted
    val difference = viewModel.difference
    Column(
        modifier = Modifier.fillMaxSize().verticalScroll(rememberScrollState()).padding(16.dp),
        verticalArrangement = Arrangement.spacedBy(12.dp)
    ) {
        Text(stringResource(R.string.close_count_title), style = MaterialTheme.typography.titleMedium)
        Text(
            stringResource(R.string.close_count_hint),
            style = MaterialTheme.typography.bodyMedium,
            color = MaterialTheme.colorScheme.onSurfaceVariant
        )
        if (counted == null) {
            Text(stringResource(R.string.close_expected_hidden), style = MaterialTheme.typography.bodyLarge)
            OutlinedTextField(
                value = viewModel.countText,
                onValueChange = viewModel::onCountChange,
                singleLine = true,
                prefix = { Text("Rp ") },
                label = { Text(stringResource(R.string.close_count_label)) },
                keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number),
                visualTransformation = ThousandsVisualTransformation,
                modifier = Modifier.fillMaxWidth()
            )
            OutlinedButton(onClick = viewModel::openNotes) { Text(stringResource(R.string.close_count_by_notes)) }
            Button(
                onClick = viewModel::checkCount,
                enabled = viewModel.countAmount != null,
                modifier = Modifier.fillMaxWidth()
            ) { Text(stringResource(R.string.close_count_check)) }
        } else {
            WrapRow(stringResource(R.string.closing_expected), formatRupiah(viewModel.expected ?: 0L))
            WrapRow(stringResource(R.string.close_counted), formatRupiah(counted))
            if (difference != null) WrapRow(stringResource(R.string.close_difference), signedRupiah(difference))
            SmallNote(stringResource(R.string.close_count_locked))
            if (difference != null && difference != 0L) {
                if (viewModel.needsCountNote) {
                    Text(
                        stringResource(R.string.close_count_note_needed, formatRupiah(viewModel.tolerance)),
                        style = MaterialTheme.typography.bodyMedium,
                        color = MaterialTheme.colorScheme.error
                    )
                }
                OutlinedTextField(
                    value = viewModel.countNote,
                    onValueChange = viewModel::onCountNoteChange,
                    label = { Text(stringResource(R.string.close_count_note_label)) },
                    modifier = Modifier.fillMaxWidth()
                )
            }
            NextBackButtons(viewModel)
        }
    }
    if (viewModel.notesOpen) NotesDialog(viewModel)
}

// "Count by notes" (Q10): how many of each note or coin; the total goes into the count field.
@Composable
private fun NotesDialog(viewModel: CloseBookViewModel) {
    AlertDialog(
        onDismissRequest = viewModel::closeNotes,
        title = { Text(stringResource(R.string.close_notes_title)) },
        text = {
            Column(
                modifier = Modifier.verticalScroll(rememberScrollState()),
                verticalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                Text(
                    stringResource(R.string.close_notes_hint),
                    style = MaterialTheme.typography.bodyMedium,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
                COUNT_DENOMINATIONS.forEach { value ->
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Text(formatRupiah(value), modifier = Modifier.weight(1f))
                        OutlinedTextField(
                            value = viewModel.noteQuantities[value].orEmpty(),
                            onValueChange = { viewModel.onNoteQuantity(value, it) },
                            singleLine = true,
                            keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number),
                            modifier = Modifier.width(96.dp)
                        )
                    }
                }
                HorizontalDivider()
                WrapRow(stringResource(R.string.close_notes_total), formatRupiah(viewModel.notesTotal))
            }
        },
        confirmButton = {
            TextButton(onClick = viewModel::useNotesTotal) { Text(stringResource(R.string.close_notes_use)) }
        },
        dismissButton = {
            TextButton(onClick = viewModel::closeNotes) { Text(stringResource(R.string.cancel)) }
        }
    )
}

// Admin only: the cash taken out of the drawer; what stays becomes the next opening cash (Q13).
@Composable
private fun CashOutStep(viewModel: CloseBookViewModel) {
    Column(
        modifier = Modifier.fillMaxSize().verticalScroll(rememberScrollState()).padding(16.dp),
        verticalArrangement = Arrangement.spacedBy(12.dp)
    ) {
        Text(stringResource(R.string.close_out_title), style = MaterialTheme.typography.titleMedium)
        Text(
            stringResource(R.string.close_out_hint),
            style = MaterialTheme.typography.bodyMedium,
            color = MaterialTheme.colorScheme.onSurfaceVariant
        )
        WrapRow(stringResource(R.string.close_counted), formatRupiah(viewModel.counted ?: 0L))
        OutlinedTextField(
            value = viewModel.takenOutText,
            onValueChange = viewModel::onTakenOutChange,
            singleLine = true,
            prefix = { Text("Rp ") },
            label = { Text(stringResource(R.string.close_out_label)) },
            keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number),
            visualTransformation = ThousandsVisualTransformation,
            isError = viewModel.takenOutTooHigh,
            supportingText = if (viewModel.takenOutTooHigh) {
                ({ Text(stringResource(R.string.close_out_too_high)) })
            } else null,
            modifier = Modifier.fillMaxWidth()
        )
        WrapRow(stringResource(R.string.close_left_in_drawer), formatRupiah(viewModel.drawerLeft ?: 0L))
        NextBackButtons(viewModel)
    }
}

private fun signedRupiah(amount: Long): String = when {
    amount > 0 -> "+ " + formatRupiah(amount)
    amount < 0 -> "− " + formatRupiah(-amount)
    else -> formatRupiah(0)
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

        val waiting = viewModel.waitingCarts.size
        if (waiting > 0) {
            SmallNote(pluralStringResource(R.plurals.close_review_carts, waiting, waiting))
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
        if (viewModel.canGoBack) {
            TextButton(onClick = viewModel::back, modifier = Modifier.fillMaxWidth()) {
                Text(stringResource(R.string.back))
            }
        }
    }
}

@Composable
private fun DoneStep(viewModel: CloseBookViewModel, onOk: () -> Unit) {
    val report = viewModel.report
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
        BackupAfterClose(viewModel)
        if (report != null) ReportSummary(report)
        Button(onClick = onOk, modifier = Modifier.fillMaxWidth()) { Text(stringResource(R.string.ok)) }
    }
}

// The backup that follows the close (Phase 5c, #16a): how the automatic one went, a red warning if it failed,
// and for an Admin "Back up now?" with Save to phone. Staff only hear that it failed (they cannot export data).
@Composable
private fun BackupAfterClose(viewModel: CloseBookViewModel) {
    val run by viewModel.autoRun.collectAsStateWithLifecycle()
    val admin = !viewModel.closedByStaff
    val saveLauncher = rememberLauncherForActivityResult(
        ActivityResultContracts.CreateDocument("application/zip")
    ) { uri -> if (uri != null) viewModel.onPhoneBackupPicked(uri) }

    val showsSomething = admin || run is AutoRun.Running || run is AutoRun.Saved || run is AutoRun.Failed
    if (!showsSomething) return
    ElevatedCard(modifier = Modifier.fillMaxWidth()) {
        Column(modifier = Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
            Text(stringResource(R.string.backup_close_title), style = MaterialTheme.typography.titleSmall)
            when (val state = run) {
                is AutoRun.Running -> Row(
                    horizontalArrangement = Arrangement.spacedBy(12.dp),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    CircularProgressIndicator(modifier = Modifier.size(20.dp), strokeWidth = 2.dp)
                    Text(stringResource(R.string.backup_auto_running, state.folderName), style = MaterialTheme.typography.bodyMedium)
                }

                is AutoRun.Saved -> Text(
                    stringResource(R.string.backup_auto_saved, state.folderName),
                    style = MaterialTheme.typography.bodyMedium
                )

                AutoRun.Failed -> Text(
                    stringResource(if (admin) R.string.backup_close_failed_admin else R.string.backup_close_failed_staff),
                    style = MaterialTheme.typography.bodyMedium,
                    color = MaterialTheme.colorScheme.error
                )

                else -> if (admin) Text(stringResource(R.string.backup_close_no_folder), style = MaterialTheme.typography.bodyMedium)
            }
            if (admin) {
                OutlinedButton(
                    onClick = { saveLauncher.launch(backupFileName(System.currentTimeMillis(), ZoneId.systemDefault())) },
                    enabled = !viewModel.phoneBackupBusy,
                    modifier = Modifier.fillMaxWidth()
                ) { Text(stringResource(R.string.backup_close_save_phone)) }
                Text(
                    stringResource(R.string.backup_keep_elsewhere),
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
            }
        }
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
        if (report.refunds.count > 0) RefundsBlock(report.refunds, report.netAfterRefunds)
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
        report.count?.let { CountSummary(it) }
        // Drawer figures stay with the Admin: a staff closer counts blind, so no cash in/out or expected cash here.
        if (!report.closedByStaff) {
            CashSummary(report)
            report.handover?.let { HandoverSummary(it) }
        }
        if (report.rejected.isNotEmpty()) {
            HorizontalDivider()
            Text(stringResource(R.string.close_rejected_title), style = MaterialTheme.typography.titleSmall)
            report.rejected.forEach { item ->
                WrapRow(auditActionTitle(item.action), item.amount?.let(::formatRupiah).orEmpty())
                item.note?.let { SmallNote(it) }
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

// Refunds issued in this book (Q43): they come off net sales and the total; each line names the bill, the book
// it was sold in and the reason.
@Composable
private fun RefundsBlock(refunds: ReportRefunds, netAfterRefunds: Long) {
    HorizontalDivider()
    Text(stringResource(R.string.refunds_title), style = MaterialTheme.typography.titleSmall)
    refunds.lines.forEach { line ->
        val bill = stringResource(R.string.refund_of_bill, billNumberText(line.billNumber, line.billDate))
        WrapRow(bill, "− " + formatRupiah(line.amount))
        SmallNote(
            listOfNotNull(
                line.fromBook?.let { stringResource(R.string.refund_sold_in_book, it) },
                line.reason
            ).joinToString(" · ")
        )
    }
    WrapRow(stringResource(R.string.refund_total_line, refunds.count), "− " + formatRupiah(refunds.amount))
    WrapRow(stringResource(R.string.close_net_after_refunds), formatRupiah(netAfterRefunds))
    HorizontalDivider()
}

// The blind count of the close: expected, counted, the difference with its note, cash taken out and what stays.
@Composable
private fun CountSummary(count: ReportCount) {
    HorizontalDivider()
    Text(stringResource(R.string.close_count_summary_title), style = MaterialTheme.typography.titleSmall)
    WrapRow(stringResource(R.string.closing_expected), formatRupiah(count.expected))
    WrapRow(stringResource(R.string.close_counted), formatRupiah(count.counted))
    WrapRow(stringResource(R.string.close_difference), signedRupiah(count.difference))
    count.note?.let { SmallNote(stringResource(R.string.close_count_note_shown, it)) }
    if (count.takenOut > 0) {
        WrapRow(stringResource(R.string.close_out_label), "− " + formatRupiah(count.takenOut))
    }
    WrapRow(stringResource(R.string.close_left_in_drawer), formatRupiah(count.leftInDrawer))
}

// Handover checkpoints of the book (findings N5): who counted when, the difference of each shift, and a note
// when the handover switch was off. Admin only, like the rest of the drawer figures.
@Composable
private fun HandoverSummary(handover: ReportHandover) {
    if (handover.enabled && handover.checkpoints.isEmpty()) return
    HorizontalDivider()
    Text(stringResource(R.string.handover_title), style = MaterialTheme.typography.titleSmall)
    if (!handover.enabled) SmallNote(stringResource(R.string.handover_off_note))
    handover.checkpoints.forEach { point ->
        val name = point.by ?: stringResource(R.string.handover_unknown)
        val label = when {
            point.kind == CountKind.HANDOVER_OUT -> stringResource(R.string.handover_line_out, name)
            point.noOutgoing -> stringResource(R.string.handover_line_alone, name)
            point.result == HandoverResult.DISPUTED -> stringResource(R.string.handover_line_disputed, name)
            else -> stringResource(R.string.handover_line_accepted, name)
        }
        WrapRow(label, formatRupiah(point.counted))
        val detail = when {
            point.kind == CountKind.HANDOVER_IN && point.result == HandoverResult.ACCEPTED -> null
            point.result == HandoverResult.DISPUTED ->
                stringResource(R.string.handover_small_disputed, formatRupiah(point.expected), signedRupiah(point.difference))
            else ->
                stringResource(R.string.handover_small_expected, formatRupiah(point.expected), signedRupiah(point.difference))
        }
        detail?.let { SmallNote(it) }
        point.note?.let { SmallNote(stringResource(R.string.close_count_note_shown, it)) }
    }
}

// The drawer side: opening cash, cash sales, every cash in and out, drawer expenses by category, and the
// operational expenses as one line apart. The expected and counted cash join it with the blind count (4c).
@Composable
private fun CashSummary(report: ClosingReport) {
    val cash = report.cash
    HorizontalDivider()
    Text(stringResource(R.string.close_cash_title), style = MaterialTheme.typography.titleSmall)
    WrapRow(stringResource(R.string.opening_cash), formatRupiah(report.openingCash))
    WrapRow(stringResource(R.string.closing_cash_sales), "+ " + formatRupiah(report.sales.total))
    if (report.refunds.count > 0) {
        WrapRow(stringResource(R.string.refunds_title), "− " + formatRupiah(report.refunds.amount))
    }
    cash.movements.forEach { line ->
        val goingOut = line.direction == CashDirection.OUT
        val kind = stringResource(if (goingOut) R.string.cash_out_title else R.string.cash_in_title)
        WrapRow(
            kind + " · " + stringResource(cashReasonRes(line.reason)),
            (if (goingOut) "− " else "+ ") + formatRupiah(line.amount)
        )
        SmallNote(line.note)
    }
    cash.corrections.forEach { line ->
        val label = stringResource(correctionKindRes(line.kind)) +
            (line.forBook?.let { " · " + stringResource(R.string.correction_for_book, it) } ?: "")
        WrapRow(label, if (line.movesCash) signedRupiah(line.amount) else stringResource(R.string.correction_record_only))
        SmallNote(line.note)
    }
    if (cash.drawerExpenses.isNotEmpty()) {
        WrapRow(stringResource(R.string.closing_daily_expenses), "− " + formatRupiah(cash.drawerTotal))
        cash.drawerExpenses.forEach {
            SmallNote(
                stringResource(R.string.close_expense_line, it.name, it.count, formatRupiah(it.amount))
            )
        }
    }
    cash.lowestExpected?.let {
        Text(
            stringResource(R.string.close_went_negative, formatRupiah(it)),
            style = MaterialTheme.typography.bodySmall,
            color = MaterialTheme.colorScheme.error
        )
    }
    if (cash.operationalTotal > 0) {
        WrapRow(stringResource(R.string.closing_operational), formatRupiah(cash.operationalTotal))
    }
}

// Like AmountRow, but a long label wraps instead of pushing the amount off the screen.
@Composable
private fun WrapRow(label: String, value: String) {
    Row(modifier = Modifier.fillMaxWidth()) {
        Text(label, style = MaterialTheme.typography.bodyLarge, modifier = Modifier.weight(1f).padding(end = 12.dp))
        Text(value, style = MaterialTheme.typography.bodyLarge)
    }
}

@Composable
private fun SmallNote(text: String) {
    Text(
        text,
        style = MaterialTheme.typography.bodySmall,
        color = MaterialTheme.colorScheme.onSurfaceVariant
    )
}
