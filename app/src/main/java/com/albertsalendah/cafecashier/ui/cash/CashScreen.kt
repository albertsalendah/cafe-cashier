package com.albertsalendah.cafecashier.ui.cash

import android.content.ActivityNotFoundException
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.PickVisualMediaRequest
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.ExtendedFloatingActionButton
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.ListItem
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedCard
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.TopAppBar
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextDecoration
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.viewmodel.compose.viewModel
import com.albertsalendah.cafecashier.R
import com.albertsalendah.cafecashier.data.db.CashDirection
import com.albertsalendah.cafecashier.data.db.CashMovement
import com.albertsalendah.cafecashier.domain.correctionMovesCash
import com.albertsalendah.cafecashier.data.db.Expense
import com.albertsalendah.cafecashier.data.db.ExpensePool
import com.albertsalendah.cafecashier.data.receiptCameraFile
import com.albertsalendah.cafecashier.data.receiptCameraUri
import com.albertsalendah.cafecashier.domain.DayClosing
import com.albertsalendah.cafecashier.ui.appViewModelFactory
import com.albertsalendah.cafecashier.ui.book.BookCard
import com.albertsalendah.cafecashier.ui.book.BookViewModel
import com.albertsalendah.cafecashier.ui.book.ChangeOpeningDialog
import com.albertsalendah.cafecashier.ui.book.bookLabelText
import com.albertsalendah.cafecashier.ui.book.signedAmountText
import com.albertsalendah.cafecashier.ui.formatBillTime
import com.albertsalendah.cafecashier.ui.formatRupiah
import com.albertsalendah.cafecashier.data.db.RefundLine
import com.albertsalendah.cafecashier.ui.order.billNumberText

// The Cash tab: the drawer of the open book (Phase 4b). An Admin sees opening cash + cash sales + cash in
// - cash out - drawer expenses, every expense, and can put cash in or take it out; staff with the expense
// switch ([adminView] false) see only their own expenses and never the expected cash. All of it needs an
// open book.
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun CashScreen(adminView: Boolean, onOpenExpenseCategories: () -> Unit) {
    val viewModel = viewModel<CashViewModel>(factory = appViewModelFactory())
    val bookViewModel = viewModel<BookViewModel>(factory = appViewModelFactory())
    val state by viewModel.state.collectAsStateWithLifecycle()
    val categories by viewModel.categories.collectAsStateWithLifecycle()
    val canEditOpening by bookViewModel.canEditOpening.collectAsStateWithLifecycle()
    val context = LocalContext.current

    var showOpeningDialog by rememberSaveable { mutableStateOf(false) }
    // Ids (not objects) so the state survives rotation.
    var detailId by rememberSaveable { mutableStateOf<Long?>(null) }
    var cancellingId by rememberSaveable { mutableStateOf<Long?>(null) }

    // Registered here, not in the dialog, so a result still arrives if the screen was rebuilt meanwhile.
    val gallery = rememberLauncherForActivityResult(ActivityResultContracts.PickVisualMedia()) { uri ->
        if (uri != null) viewModel.addPhoto(uri)
    }
    val camera = rememberLauncherForActivityResult(ActivityResultContracts.TakePicture()) { taken ->
        if (taken) {
            viewModel.addPhoto(receiptCameraUri(context)) { receiptCameraFile(context).delete() }
        } else {
            receiptCameraFile(context).delete()
        }
    }

    val open = state as? CashUiState.Open

    Scaffold(
        modifier = Modifier.fillMaxSize(),
        topBar = {
            TopAppBar(
                title = { Text(stringResource(R.string.cash_title)) },
                actions = {
                    if (adminView) {
                        TextButton(onClick = onOpenExpenseCategories) {
                            Text(stringResource(R.string.expense_categories))
                        }
                    }
                }
            )
        },
        floatingActionButton = {
            // Wait for the categories to load, so the form doesn't flash "add a category first".
            if (open != null && categories != null) {
                ExtendedFloatingActionButton(onClick = viewModel::openForm) {
                    Text(stringResource(R.string.add_expense))
                }
            }
        }
    ) { innerPadding ->
        Box(modifier = Modifier.padding(innerPadding).fillMaxSize()) {
            when (val current = state) {
                CashUiState.Loading -> CircularProgressIndicator(modifier = Modifier.align(Alignment.Center))

                CashUiState.NoBook -> Column(
                    modifier = Modifier.padding(16.dp),
                    verticalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    BookCard(onClose = {})
                    Text(
                        text = stringResource(R.string.expense_needs_book),
                        style = MaterialTheme.typography.bodyMedium,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                }

                is CashUiState.Open -> LazyColumn(
                    modifier = Modifier.fillMaxSize(),
                    // Space at the bottom so the last row isn't hidden behind the button.
                    contentPadding = PaddingValues(bottom = 88.dp)
                ) {
                    item(key = "book") {
                        Text(
                            text = bookLabelText(current.book),
                            style = MaterialTheme.typography.titleMedium,
                            modifier = Modifier.padding(start = 16.dp, end = 16.dp, top = 12.dp, bottom = 4.dp)
                        )
                    }

                    current.drawer?.let { drawer ->
                        item(key = "opening") {
                            ListItem(
                                headlineContent = { Text(stringResource(R.string.opening_cash)) },
                                supportingContent = {
                                    Text(
                                        stringResource(
                                            if (canEditOpening) R.string.opening_cash_tap_to_change
                                            else R.string.opening_cash_fixed
                                        )
                                    )
                                },
                                trailingContent = { Text(formatRupiah(current.book.openingCash)) },
                                modifier = if (canEditOpening) {
                                    Modifier.clickable { showOpeningDialog = true }
                                } else Modifier
                            )
                            HorizontalDivider()
                        }
                        item(key = "drawer") {
                            DrawerCard(drawer = drawer, modifier = Modifier.padding(16.dp))
                        }
                        item(key = "cash-buttons") {
                            Row(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .padding(horizontal = 16.dp),
                                horizontalArrangement = Arrangement.spacedBy(8.dp)
                            ) {
                                OutlinedButton(
                                    onClick = { viewModel.openCashForm(CashDirection.IN) },
                                    modifier = Modifier.weight(1f)
                                ) { Text(stringResource(R.string.cash_in_title)) }
                                OutlinedButton(
                                    onClick = { viewModel.openCashForm(CashDirection.OUT) },
                                    modifier = Modifier.weight(1f)
                                ) { Text(stringResource(R.string.cash_out_title)) }
                            }
                        }
                        item(key = "correction-button") {
                            OutlinedButton(
                                onClick = viewModel::openCorrectionForm,
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .padding(start = 16.dp, end = 16.dp, top = 8.dp)
                            ) { Text(stringResource(R.string.correction_button)) }
                        }
                        if (current.corrections.isNotEmpty()) {
                            item(key = "correction-header") {
                                Text(
                                    text = stringResource(R.string.corrections_title),
                                    style = MaterialTheme.typography.titleMedium,
                                    modifier = Modifier.padding(start = 16.dp, end = 16.dp, top = 16.dp, bottom = 4.dp)
                                )
                            }
                            items(current.corrections, key = { "correction-${it.entry.id}" }) { row ->
                                CorrectionItem(row)
                                HorizontalDivider()
                            }
                        }
                        if (current.refunds.isNotEmpty()) {
                            item(key = "refund-header") {
                                Text(
                                    text = stringResource(R.string.refunds_title),
                                    style = MaterialTheme.typography.titleMedium,
                                    modifier = Modifier.padding(start = 16.dp, end = 16.dp, top = 16.dp, bottom = 4.dp)
                                )
                            }
                            items(current.refunds, key = { "refund-${it.id}" }) { line ->
                                RefundItem(line)
                                HorizontalDivider()
                            }
                        }
                        if (current.movements.isNotEmpty()) {
                            item(key = "cash-header") {
                                Text(
                                    text = stringResource(R.string.cash_movements_title),
                                    style = MaterialTheme.typography.titleMedium,
                                    modifier = Modifier.padding(start = 16.dp, end = 16.dp, top = 16.dp, bottom = 4.dp)
                                )
                            }
                            items(current.movements, key = { "cash-${it.id}" }) { movement ->
                                MovementItem(movement)
                                HorizontalDivider()
                            }
                        }
                    }

                    item(key = "expenses-header") {
                        Column(modifier = Modifier.padding(start = 16.dp, end = 16.dp, top = 8.dp, bottom = 4.dp)) {
                            Text(
                                text = stringResource(
                                    if (adminView) R.string.expenses_title else R.string.expenses_title_own
                                ),
                                style = MaterialTheme.typography.titleMedium
                            )
                            if (current.expenses.isNotEmpty()) {
                                Text(
                                    text = stringResource(R.string.expenses_hint),
                                    style = MaterialTheme.typography.bodySmall,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant
                                )
                            }
                        }
                    }

                    if (current.expenses.isEmpty()) {
                        item(key = "expenses-empty") {
                            Text(
                                text = stringResource(R.string.expenses_empty),
                                style = MaterialTheme.typography.bodyMedium,
                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                                modifier = Modifier.padding(horizontal = 16.dp, vertical = 8.dp)
                            )
                        }
                    } else {
                        items(current.expenses, key = { "expense-${it.id}" }) { expense ->
                            ExpenseItem(
                                expense = expense,
                                adminView = adminView,
                                onClick = { detailId = expense.id }
                            )
                            HorizontalDivider()
                        }
                    }
                }
            }
        }
    }

    viewModel.form?.let { form ->
        ExpenseDialog(
            form = form,
            categories = categories.orEmpty(),
            viewModel = viewModel,
            onTakePhoto = {
                try {
                    receiptCameraFile(context).delete()
                    camera.launch(receiptCameraUri(context))
                } catch (e: ActivityNotFoundException) {
                    viewModel.photoError(ExpenseFormError.NO_CAMERA)
                }
            },
            onChoosePhoto = {
                gallery.launch(PickVisualMediaRequest(ActivityResultContracts.PickVisualMedia.ImageOnly))
            }
        )
        if (form.askNegative) {
            NegativeCashDialog(
                canEditOpening = canEditOpening,
                isAdmin = form.isAdmin,
                // Cancel goes back to the form; whoever may still change the opening cash gets that editor first.
                onCancel = {
                    viewModel.declineNegative()
                    if (canEditOpening) showOpeningDialog = true
                },
                onContinue = viewModel::continueNegative
            )
        }
    }

    viewModel.cashForm?.let { form ->
        CashMovementDialog(form = form, viewModel = viewModel)
        if (form.askNegative) {
            NegativeCashDialog(
                canEditOpening = canEditOpening,
                isAdmin = true,
                onCancel = {
                    viewModel.declineNegativeCash()
                    if (canEditOpening) showOpeningDialog = true
                },
                onContinue = viewModel::continueNegativeCash,
                messageRes = R.string.cash_negative_message
            )
        }
    }

    viewModel.correctionForm?.let { form ->
        CorrectionDialog(form = form, viewModel = viewModel)
    }

    // After the forms, so it opens on top of them.
    if (showOpeningDialog) {
        ChangeOpeningDialog(viewModel = bookViewModel, onDismiss = { showOpeningDialog = false })
    }

    open?.expenses?.firstOrNull { it.id == detailId }?.let { expense ->
        ExpenseDetailDialog(
            expense = expense,
            photoFile = expense.photoPath?.let(viewModel::photoFile),
            canCancel = adminView && !expense.cancelled,
            onCancelExpense = {
                detailId = null
                cancellingId = expense.id
            },
            onDismiss = { detailId = null }
        )
    }

    open?.expenses?.firstOrNull { it.id == cancellingId && !it.cancelled }?.let { expense ->
        CancelExpenseDialog(
            expense = expense,
            viewModel = viewModel,
            onDone = { cancellingId = null }
        )
    }
}

// opening + cash sales - drawer expenses = expected cash in the drawer. The expected amount turns red when
// it is below zero. Operational expenses are listed apart: they don't touch the drawer.
@Composable
private fun DrawerCard(drawer: DayClosing, modifier: Modifier = Modifier) {
    OutlinedCard(modifier = modifier.fillMaxWidth()) {
        Column(
            modifier = Modifier.padding(16.dp),
            verticalArrangement = Arrangement.spacedBy(8.dp)
        ) {
            Text(
                text = stringResource(R.string.closing_title),
                style = MaterialTheme.typography.titleMedium
            )
            DrawerRow(stringResource(R.string.opening_cash), formatRupiah(drawer.openingCash))
            DrawerRow(stringResource(R.string.closing_cash_sales), "+ " + formatRupiah(drawer.cashSales))
            if (drawer.cashIn > 0) {
                DrawerRow(stringResource(R.string.cash_in_title), "+ " + formatRupiah(drawer.cashIn))
            }
            if (drawer.cashOut > 0) {
                DrawerRow(stringResource(R.string.cash_out_title), "− " + formatRupiah(drawer.cashOut))
            }
            DrawerRow(
                stringResource(R.string.closing_daily_expenses),
                "− " + formatRupiah(drawer.dailyCashExpenses)
            )
            if (drawer.corrections != 0L) {
                DrawerRow(stringResource(R.string.corrections_title), signedAmountText(drawer.corrections))
            }
            if (drawer.refunds > 0) {
                DrawerRow(stringResource(R.string.refunds_title), "− " + formatRupiah(drawer.refunds))
            }
            HorizontalDivider()
            DrawerRow(
                label = stringResource(R.string.closing_expected),
                value = formatRupiah(drawer.expectedCash),
                bold = true,
                color = if (drawer.expectedCash < 0) MaterialTheme.colorScheme.error else Color.Unspecified
            )
            DrawerRow(
                label = stringResource(R.string.closing_operational),
                value = formatRupiah(drawer.operationalExpenses),
                color = MaterialTheme.colorScheme.onSurfaceVariant
            )
        }
    }
}

@Composable
private fun DrawerRow(
    label: String,
    value: String,
    bold: Boolean = false,
    color: Color = Color.Unspecified
) {
    val weight = if (bold) FontWeight.Bold else null
    Row(
        modifier = Modifier.fillMaxWidth(),
        horizontalArrangement = Arrangement.SpaceBetween,
        verticalAlignment = Alignment.Top
    ) {
        Text(
            text = label,
            color = color,
            fontWeight = weight,
            modifier = Modifier
                .weight(1f)
                .padding(end = 12.dp)
        )
        Text(text = value, color = color, fontWeight = weight)
    }
}

@Composable
fun poolLabel(pool: ExpensePool): String = stringResource(
    if (pool == ExpensePool.DAILY_CASH) R.string.expense_pool_daily else R.string.expense_pool_operational
)

// One cash in or out: reason, "note · time · who (· flag)" and the signed amount.
@Composable
private fun MovementItem(movement: CashMovement) {
    val goingOut = movement.direction == CashDirection.OUT
    val negativeText = stringResource(R.string.expense_flag_negative)
    val detail = listOfNotNull(
        movement.note,
        formatBillTime(movement.at),
        movement.byName,
        negativeText.takeIf { movement.expectedCashAfter != null }
    ).joinToString(" · ")
    ListItem(
        overlineContent = {
            Text(stringResource(if (goingOut) R.string.cash_out_title else R.string.cash_in_title))
        },
        headlineContent = { Text(stringResource(cashReasonRes(movement.reason))) },
        supportingContent = { Text(detail) },
        trailingContent = { Text((if (goingOut) "− " else "+ ") + formatRupiah(movement.amount)) }
    )
}

// One refund issued in this book: "Refund of #17 · 1 Dec", "reason · time · who (· flag)" and the amount handed
// back. The sale itself may be from an earlier book.
@Composable
private fun RefundItem(line: RefundLine) {
    val detail = listOfNotNull(
        line.reason,
        formatBillTime(line.at),
        line.byName,
        stringResource(R.string.expense_flag_negative).takeIf { line.expectedCashAfter != null }
    ).joinToString(" · ")
    ListItem(
        overlineContent = { Text(stringResource(R.string.refund_button)) },
        headlineContent = {
            Text(stringResource(R.string.refund_of_bill, billNumberText(line.billNumber, line.saleBusinessDate)))
        },
        supportingContent = { Text(detail) },
        trailingContent = { Text("− " + formatRupiah(line.amount)) }
    )
}

// One correction entry: its kind, "note · for book · time · who" and the signed amount ("record only" when it
// does not change the expected cash).
@Composable
private fun CorrectionItem(row: CorrectionRow) {
    val entry = row.entry
    val recordOnly = stringResource(R.string.correction_record_only).takeIf { !correctionMovesCash(entry) }
    val detail = listOfNotNull(
        entry.note,
        row.forBookLabel?.let { stringResource(R.string.correction_for_book, it) },
        formatBillTime(entry.at),
        entry.byName,
        recordOnly
    ).joinToString(" · ")
    ListItem(
        overlineContent = { Text(stringResource(R.string.corrections_item_label)) },
        headlineContent = { Text(stringResource(correctionKindRes(entry.kind))) },
        supportingContent = { Text(detail) },
        trailingContent = { Text(signedAmountText(entry.amount)) }
    )
}

// One expense: name, "Category (· kind) (· 3 × Rp 5.000) (· by Sari) (· ...)" and the total. A cancelled
// expense stays in the list with its name and total struck through.
@Composable
private fun ExpenseItem(expense: Expense, adminView: Boolean, onClick: () -> Unit) {
    val cancelled = expense.cancelled
    val strike = if (cancelled) TextDecoration.LineThrough else TextDecoration.None
    val textColor = if (cancelled) MaterialTheme.colorScheme.onSurfaceVariant else Color.Unspecified

    val kindText = poolLabel(expense.pool)
    val quantityText = stringResource(R.string.line_quantity_price, expense.quantity, formatRupiah(expense.unitAmount))
    val cancelledText = stringResource(R.string.expense_cancelled)
    val negativeText = stringResource(R.string.expense_flag_negative)
    val byText = expense.createdByName?.let { stringResource(R.string.expense_by, it) }
    val detail = listOfNotNull(
        expense.categoryName.ifEmpty { null },
        kindText.takeIf { adminView },
        quantityText.takeIf { expense.quantity > 1 },
        byText?.takeIf { adminView },
        negativeText.takeIf { expense.negativeCash },
        cancelledText.takeIf { cancelled }
    ).joinToString(" · ")

    ListItem(
        headlineContent = { Text(expense.name, textDecoration = strike, color = textColor) },
        supportingContent = { Text(detail) },
        trailingContent = { Text(formatRupiah(expense.total), textDecoration = strike, color = textColor) },
        modifier = Modifier.clickable(onClick = onClick)
    )
}
