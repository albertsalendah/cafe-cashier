package com.albertsalendah.cafecashier.ui.audit

import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FilterChip
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.ListItem
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.TopAppBar
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.pluralStringResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.viewmodel.compose.viewModel
import androidx.lifecycle.viewmodel.initializer
import androidx.lifecycle.viewmodel.viewModelFactory
import coil3.compose.AsyncImage
import com.albertsalendah.cafecashier.CafeCashierApp
import com.albertsalendah.cafecashier.R
import com.albertsalendah.cafecashier.ui.book.bookLabelText
import com.albertsalendah.cafecashier.data.db.ReviewStatus
import com.albertsalendah.cafecashier.domain.AuditAction
import com.albertsalendah.cafecashier.domain.AuditTarget
import com.albertsalendah.cafecashier.domain.ReviewError
import com.albertsalendah.cafecashier.domain.waitingDays
import com.albertsalendah.cafecashier.ui.formatBillTime

// A review of these only marks them: nothing can be undone.
private val MARKS_ONLY_ACTIONS =
    setOf(
        AuditAction.STAFF_DISCOUNT, AuditAction.BILL_CANCELLED, AuditAction.EXPENSE_ADDED,
        AuditAction.HANDOVER_DISPUTED, AuditAction.HANDOVER_NO_OUTGOING
    )

// Menu > Audit log (Admin only): who changed what, and what still waits for a review (N3). Waiting
// items first; "All" shows the latest entries. Tapping an entry opens its detail, where a waiting entry
// is approved or rejected (a rejection needs a reason and never undoes or edits anything).
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun AuditScreen(onBack: () -> Unit, onOpenSale: (Long) -> Unit) {
    val app = LocalContext.current.applicationContext as CafeCashierApp
    val viewModel = viewModel<AuditViewModel>(
        factory = viewModelFactory {
            initializer { AuditViewModel(app.database.auditDao(), app.session, app.database.bookDao(), app.businessClock) }
        }
    )
    val filter by viewModel.filter.collectAsStateWithLifecycle()
    val rows by viewModel.rows.collectAsStateWithLifecycle()
    val pending by viewModel.pendingCount.collectAsStateWithLifecycle()
    val oldest by viewModel.oldestPendingAt.collectAsStateWithLifecycle()
    val longOpen by viewModel.longOpenBook.collectAsStateWithLifecycle()
    var openId by rememberSaveable { mutableStateOf<Long?>(null) }

    Scaffold(
        modifier = Modifier.fillMaxSize(),
        topBar = {
            TopAppBar(
                title = { Text(stringResource(R.string.audit_title)) },
                navigationIcon = { TextButton(onClick = onBack) { Text(stringResource(R.string.back)) } }
            )
        }
    ) { innerPadding ->
        Column(Modifier.fillMaxSize().padding(innerPadding)) {
            WaitingSummary(pending, oldest, now = System.currentTimeMillis())
            // Q21: a book that stays open for days is flagged for the Admin (selling is never blocked).
            longOpen?.let { (book, days) ->
                Text(
                    text = pluralStringResource(R.plurals.audit_book_open_days, days, bookLabelText(book), days),
                    style = MaterialTheme.typography.bodyMedium,
                    color = MaterialTheme.colorScheme.error,
                    modifier = Modifier.padding(horizontal = 16.dp, vertical = 8.dp)
                )
            }
            Row(
                modifier = Modifier.padding(horizontal = 16.dp, vertical = 8.dp),
                horizontalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                FilterChip(
                    selected = filter == AuditFilter.WAITING,
                    onClick = { viewModel.setFilter(AuditFilter.WAITING) },
                    label = { Text(stringResource(R.string.audit_filter_waiting)) }
                )
                FilterChip(
                    selected = filter == AuditFilter.ALL,
                    onClick = { viewModel.setFilter(AuditFilter.ALL) },
                    label = { Text(stringResource(R.string.audit_filter_all)) }
                )
            }
            HorizontalDivider()
            val list = rows
            when {
                list == null -> Box(Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
                    CircularProgressIndicator()
                }

                list.isEmpty() -> Box(Modifier.fillMaxSize().padding(24.dp), contentAlignment = Alignment.Center) {
                    Text(
                        stringResource(
                            if (filter == AuditFilter.WAITING) R.string.audit_empty_waiting else R.string.audit_empty_all
                        ),
                        style = MaterialTheme.typography.bodyMedium
                    )
                }

                else -> LazyColumn(Modifier.fillMaxSize()) {
                    items(list, key = { it.entry.id }) { row ->
                        AuditListItem(row, onClick = { openId = row.entry.id })
                        HorizontalDivider()
                    }
                }
            }
        }
    }

    // The open entry is looked up in the list again each time, so its review result shows at once.
    val shown = openId?.let { id -> rows?.firstOrNull { it.entry.id == id } }
    if (shown != null) {
        AuditDetailDialog(
            row = shown,
            viewModel = viewModel,
            onOpenSale = { id -> openId = null; onOpenSale(id) },
            onClose = { openId = null; viewModel.clearReviewMessage() }
        )
    }
}

@Composable
private fun WaitingSummary(pending: Int, oldestAt: Long?, now: Long) {
    val text = if (pending == 0 || oldestAt == null) {
        stringResource(R.string.audit_summary_none)
    } else {
        val days = waitingDays(oldestAt, now).toInt()
        val age = if (days == 0) {
            stringResource(R.string.audit_age_today)
        } else {
            pluralStringResource(R.plurals.audit_age_days, days, days)
        }
        stringResource(R.string.audit_summary_waiting, pending, age)
    }
    Text(
        text,
        style = MaterialTheme.typography.titleSmall,
        color = if (pending > 0) MaterialTheme.colorScheme.error else MaterialTheme.colorScheme.onSurface,
        modifier = Modifier.padding(start = 16.dp, top = 12.dp, end = 16.dp)
    )
}

@Composable
private fun AuditListItem(row: AuditRow, onClick: () -> Unit) {
    val e = row.entry
    val target = auditTargetText(row)
    val detail = auditDetailLine(row)
    val title = listOfNotNull(auditActionTitle(e.action), target).joinToString(" · ")
    ListItem(
        overlineContent = {
            Text(listOfNotNull(e.actorName, formatBillTime(e.at)).joinToString(" · "))
        },
        headlineContent = { Text(title) },
        supportingContent = {
            val lines = listOfNotNull(detail, e.note)
            if (lines.isNotEmpty()) Text(lines.joinToString("\n"))
        },
        trailingContent = { StatusLabel(e.status) },
        modifier = Modifier.clickable(onClick = onClick)
    )
}

// A word, not only a colour (a waiting item is easy to miss for people who can't tell colours apart).
@Composable
private fun StatusLabel(status: ReviewStatus) {
    val color = when (status) {
        ReviewStatus.PENDING, ReviewStatus.REJECTED -> MaterialTheme.colorScheme.error
        ReviewStatus.APPROVED -> MaterialTheme.colorScheme.primary
        ReviewStatus.NONE -> MaterialTheme.colorScheme.onSurfaceVariant
    }
    Text(
        auditStatusLabel(status),
        style = MaterialTheme.typography.labelMedium,
        fontWeight = if (status == ReviewStatus.PENDING) FontWeight.Bold else FontWeight.Normal,
        color = color
    )
}

@Composable
private fun AuditDetailDialog(
    row: AuditRow,
    viewModel: AuditViewModel,
    onOpenSale: (Long) -> Unit,
    onClose: () -> Unit
) {
    val e = row.entry
    var rejecting by rememberSaveable(e.id) { mutableStateOf(false) }
    var rejectNote by rememberSaveable(e.id) { mutableStateOf("") }
    // A waiting item, or another Admin's logged change that this Admin may still approve or reject (G2.6).
    val waiting = e.status == ReviewStatus.PENDING || row.peerReview

    AlertDialog(
        onDismissRequest = { if (!viewModel.busy) onClose() },
        title = { Text(auditActionTitle(e.action)) },
        text = {
            Column(
                verticalArrangement = Arrangement.spacedBy(6.dp),
                modifier = Modifier.verticalScroll(rememberScrollState())
            ) {
                DetailLine(R.string.audit_detail_by, e.actorName ?: stringResource(R.string.audit_value_none))
                DetailLine(R.string.audit_detail_when, formatBillTime(e.at))
                auditTargetText(row)?.let { DetailLine(R.string.audit_detail_about, it) }
                auditDetailLine(row)?.let { DetailLine(R.string.audit_detail_change, it) }
                e.note?.let { DetailLine(R.string.audit_detail_reason, it) }
                DetailLine(R.string.audit_detail_status, auditStatusLabel(e.status))
                if (e.reviewedAt != null) {
                    DetailLine(
                        R.string.audit_detail_reviewed,
                        stringResource(
                            R.string.audit_reviewed_by,
                            e.reviewerName ?: stringResource(R.string.audit_value_none),
                            formatBillTime(e.reviewedAt)
                        )
                    )
                    e.reviewNote?.let { DetailLine(R.string.audit_detail_review_note, it) }
                }
                if (e.targetType == AuditTarget.SALE && e.targetId != null && row.bill != null) {
                    TextButton(onClick = { onOpenSale(e.targetId) }) {
                        Text(stringResource(R.string.audit_open_sale))
                    }
                }
                row.expense?.photoPath?.let { photo ->
                    val app = LocalContext.current.applicationContext as CafeCashierApp
                    AsyncImage(
                        model = app.imageStore.fileFor(photo),
                        contentDescription = stringResource(R.string.expense_photo),
                        contentScale = ContentScale.Fit,
                        modifier = Modifier.fillMaxWidth().height(220.dp)
                    )
                }
                if (row.peerReview) {
                    Text(stringResource(R.string.audit_peer_review_hint), style = MaterialTheme.typography.bodySmall)
                }
                if (waiting && e.action in MARKS_ONLY_ACTIONS) {
                    // Money has moved, or a cancel cannot be taken back: a review only marks it.
                    Text(stringResource(R.string.audit_review_marks_only), style = MaterialTheme.typography.bodySmall)
                }
                if (waiting && rejecting) {
                    OutlinedTextField(
                        value = rejectNote,
                        onValueChange = { if (it.length <= 200) rejectNote = it; viewModel.clearReviewMessage() },
                        label = { Text(stringResource(R.string.audit_reject_reason_label)) },
                        isError = viewModel.reviewError == ReviewError.NOTE_REQUIRED,
                        minLines = 2,
                        modifier = Modifier.fillMaxWidth()
                    )
                }
                val message = when {
                    viewModel.reviewError == ReviewError.NOTE_REQUIRED -> R.string.audit_reject_reason_required
                    viewModel.reviewError == ReviewError.NOT_ADMIN -> R.string.audit_not_admin
                    viewModel.alreadyReviewed -> R.string.audit_already_reviewed
                    viewModel.reviewFailed -> R.string.audit_review_failed
                    else -> null
                }
                if (message != null) {
                    Text(stringResource(message), color = MaterialTheme.colorScheme.error, style = MaterialTheme.typography.bodySmall)
                }
            }
        },
        confirmButton = {
            if (waiting && !rejecting) {
                TextButton(
                    onClick = { viewModel.review(e.id, approve = true, note = "", onDone = onClose) },
                    enabled = !viewModel.busy
                ) { Text(stringResource(R.string.audit_approve)) }
            } else if (waiting) {
                TextButton(
                    onClick = { viewModel.review(e.id, approve = false, note = rejectNote, onDone = onClose) },
                    enabled = !viewModel.busy
                ) { Text(stringResource(R.string.audit_reject_confirm)) }
            } else {
                TextButton(onClick = onClose) { Text(stringResource(R.string.close)) }
            }
        },
        dismissButton = {
            if (waiting && !rejecting) {
                Row {
                    TextButton(onClick = { rejecting = true }, enabled = !viewModel.busy) {
                        Text(stringResource(R.string.audit_reject))
                    }
                    TextButton(onClick = onClose, enabled = !viewModel.busy) { Text(stringResource(R.string.close)) }
                }
            } else if (waiting) {
                TextButton(onClick = { rejecting = false; viewModel.clearReviewMessage() }, enabled = !viewModel.busy) {
                    Text(stringResource(R.string.cancel))
                }
            }
        }
    )
}

@Composable
private fun DetailLine(label: Int, value: String) {
    Column {
        Text(stringResource(label), style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
        Text(value, style = MaterialTheme.typography.bodyMedium)
    }
}
