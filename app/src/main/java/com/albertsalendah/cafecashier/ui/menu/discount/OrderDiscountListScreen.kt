package com.albertsalendah.cafecashier.ui.menu.discount

import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.ExtendedFloatingActionButton
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.ListItem
import androidx.compose.material3.MaterialTheme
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
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.pluralStringResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.viewmodel.compose.viewModel
import com.albertsalendah.cafecashier.R
import com.albertsalendah.cafecashier.data.db.OrderDiscount
import com.albertsalendah.cafecashier.ui.appViewModelFactory
import com.albertsalendah.cafecashier.ui.components.ReasonDialog
import com.albertsalendah.cafecashier.ui.components.ShowHiddenRow

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun OrderDiscountListScreen() {
    val viewModel = viewModel<OrderDiscountListViewModel>(factory = appViewModelFactory())
    val discounts by viewModel.discounts.collectAsStateWithLifecycle()
    val hidden by viewModel.hiddenDiscounts.collectAsStateWithLifecycle()
    val showHidden by viewModel.showHidden.collectAsStateWithLifecycle()
    val message by viewModel.message.collectAsStateWithLifecycle()
    val discountList = discounts
    val showingHidden = showHidden && hidden.isNotEmpty()

    // Which dialog is open. Ids (not objects) so the state survives rotation.
    var showAdd by rememberSaveable { mutableStateOf(false) }
    var editingId by rememberSaveable { mutableStateOf<Long?>(null) }
    var hidingId by rememberSaveable { mutableStateOf<Long?>(null) }
    var restoringId by rememberSaveable { mutableStateOf<Long?>(null) }

    val snackbarHostState = remember { SnackbarHostState() }
    val takenText = stringResource(R.string.discount_restore_name_taken)
    // Clear the message only after the snackbar has been shown (changing the key would cancel it).
    LaunchedEffect(message) {
        if (message == DiscountMessage.RestoreNameTaken) {
            snackbarHostState.showSnackbar(takenText)
            viewModel.messageShown()
        }
    }

    Scaffold(
        modifier = Modifier.fillMaxSize(),
        topBar = { TopAppBar(title = { Text(stringResource(R.string.order_discounts)) }) },
        snackbarHost = { SnackbarHost(snackbarHostState) },
        floatingActionButton = {
            ExtendedFloatingActionButton(onClick = { showAdd = true }) {
                Text(stringResource(R.string.add_order_discount))
            }
        }
    ) { innerPadding ->
        if (discountList == null) {
            Box(
                modifier = Modifier
                    .fillMaxSize()
                    .padding(innerPadding),
                contentAlignment = Alignment.Center
            ) { CircularProgressIndicator() }
        } else {
            Column(modifier = Modifier.padding(innerPadding)) {
                if (hidden.isNotEmpty()) {
                    ShowHiddenRow(
                        checked = showHidden,
                        onCheckedChange = viewModel::setShowHidden,
                        summary = pluralStringResource(R.plurals.hidden_discounts_count, hidden.size, hidden.size)
                    )
                    HorizontalDivider()
                }

                if (discountList.isEmpty() && !showingHidden) {
                    Box(
                        modifier = Modifier
                            .fillMaxSize()
                            .padding(16.dp),
                        contentAlignment = Alignment.Center
                    ) { Text(stringResource(R.string.order_discounts_empty)) }
                } else {
                    LazyColumn(
                        // Space at the bottom so the last row isn't hidden behind the button.
                        contentPadding = PaddingValues(bottom = 88.dp)
                    ) {
                        items(discountList, key = { "active-${it.id}" }) { discount ->
                            ListItem(
                                headlineContent = { Text(discount.name) },
                                supportingContent = { Text(discountValueText(discount)) },
                                modifier = Modifier.clickable { editingId = discount.id }
                            )
                            HorizontalDivider()
                        }

                        if (showingHidden) {
                            item(key = "hidden-header") {
                                Text(
                                    text = stringResource(R.string.hidden_section),
                                    style = MaterialTheme.typography.labelLarge,
                                    color = MaterialTheme.colorScheme.primary,
                                    modifier = Modifier.padding(start = 16.dp, top = 16.dp, bottom = 4.dp)
                                )
                            }
                            items(hidden, key = { "hidden-${it.id}" }) { discount ->
                                // Tap to rename or change a hidden preset (e.g. to free its name before restoring).
                                ListItem(
                                    headlineContent = {
                                        Text(text = discount.name, color = MaterialTheme.colorScheme.onSurfaceVariant)
                                    },
                                    supportingContent = { Text(discountValueText(discount)) },
                                    trailingContent = {
                                        TextButton(onClick = { restoringId = discount.id }) {
                                            Text(stringResource(R.string.restore))
                                        }
                                    },
                                    modifier = Modifier.clickable { editingId = discount.id }
                                )
                                HorizontalDivider()
                            }
                        }
                    }
                }
            }
        }
    }

    if (showAdd) {
        OrderDiscountDialog(
            title = stringResource(R.string.add_order_discount),
            initialName = "",
            initialPercent = null,
            onSave = { name, percent ->
                viewModel.add(name, percent)
                showAdd = false
            },
            onDismiss = { showAdd = false },
            isNameTaken = { viewModel.isNameTaken(it) }
        )
    }

    // An open dialog may be for a visible or a hidden preset.
    (discountList.orEmpty() + hidden).firstOrNull { it.id == editingId }?.let { discount ->
        OrderDiscountDialog(
            title = stringResource(R.string.edit_order_discount),
            initialName = discount.name,
            initialPercent = discount.percent,
            onSave = { _, _ -> editingId = null },
            requireReason = true,
            onSaveWithReason = { name, percent, reason ->
                viewModel.update(discount, name, percent, reason)
                editingId = null
            },
            onDismiss = { editingId = null },
            isNameTaken = { viewModel.isNameTaken(it, exceptId = discount.id) },
            // Only a visible preset can be hidden; a hidden one has its Restore button in the list.
            extra = {
                if (!discount.archived) {
                    TextButton(onClick = {
                        editingId = null
                        hidingId = discount.id
                    }) { Text(stringResource(R.string.hide_discount)) }
                }
            }
        )
    }

    // Presets are hidden, never deleted: confirm first and say what is not affected.
    discountList?.firstOrNull { it.id == hidingId }?.let { discount ->
        ReasonDialog(
            title = stringResource(R.string.hide_item_title, discount.name),
            message = stringResource(R.string.hide_order_discount_message),
            confirmText = stringResource(R.string.hide),
            onConfirm = { reason ->
                viewModel.archive(discount, reason)
                hidingId = null
            },
            onDismiss = { hidingId = null }
        )
    }

    // Bringing a hidden preset back is a change too: it asks for the reason.
    hidden.firstOrNull { it.id == restoringId }?.let { discount ->
        ReasonDialog(
            title = stringResource(R.string.restore_item_title, discount.name),
            message = null,
            confirmText = stringResource(R.string.restore),
            onConfirm = { reason ->
                viewModel.restore(discount, reason)
                restoringId = null
            },
            onDismiss = { restoringId = null }
        )
    }
}

// "10%"
@Composable
private fun discountValueText(discount: OrderDiscount): String =
    stringResource(R.string.order_discount_value_percent, discount.percent)
