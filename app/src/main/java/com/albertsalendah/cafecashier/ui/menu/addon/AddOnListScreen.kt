package com.albertsalendah.cafecashier.ui.menu.addon

import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.ExtendedFloatingActionButton
import androidx.compose.material3.FilterChip
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.ListItem
import androidx.compose.material3.OutlinedTextField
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
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.viewmodel.compose.viewModel
import com.albertsalendah.cafecashier.R
import com.albertsalendah.cafecashier.ui.appViewModelFactory
import com.albertsalendah.cafecashier.ui.cleanAmountDigits
import com.albertsalendah.cafecashier.domain.cleanAuditNote
import com.albertsalendah.cafecashier.ui.components.ReasonDialog
import com.albertsalendah.cafecashier.ui.components.ReasonField
import com.albertsalendah.cafecashier.ui.components.ThousandsVisualTransformation
import com.albertsalendah.cafecashier.ui.formatRupiah

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun AddOnListScreen() {
    val viewModel = viewModel<AddOnListViewModel>(factory = appViewModelFactory())
    val categories by viewModel.categories.collectAsStateWithLifecycle()
    val selectedId by viewModel.selectedCategoryId.collectAsStateWithLifecycle()
    val addOns by viewModel.addOns.collectAsStateWithLifecycle()
    val categoryList = categories
    val addOnList = addOns

    // Which dialog is open. Ids (not objects) so the state survives rotation.
    var showAdd by rememberSaveable { mutableStateOf(false) }
    var editingId by rememberSaveable { mutableStateOf<Long?>(null) }
    var deletingId by rememberSaveable { mutableStateOf<Long?>(null) }

    Scaffold(
        modifier = Modifier.fillMaxSize(),
        topBar = { TopAppBar(title = { Text(stringResource(R.string.add_ons)) }) },
        floatingActionButton = {
            // Add-ons belong to a category, so there is nothing to add until one exists.
            if (!categoryList.isNullOrEmpty()) {
                ExtendedFloatingActionButton(onClick = { showAdd = true }) {
                    Text(stringResource(R.string.add_add_on))
                }
            }
        }
    ) { innerPadding ->
        when {
            categoryList == null -> Box(
                modifier = Modifier
                    .fillMaxSize()
                    .padding(innerPadding),
                contentAlignment = Alignment.Center
            ) { CircularProgressIndicator() }

            categoryList.isEmpty() -> Box(
                modifier = Modifier
                    .fillMaxSize()
                    .padding(innerPadding)
                    .padding(16.dp),
                contentAlignment = Alignment.Center
            ) { Text(stringResource(R.string.add_category_first_add_ons)) }

            else -> Column(modifier = Modifier.padding(innerPadding)) {
                LazyRow(
                    contentPadding = PaddingValues(horizontal = 16.dp, vertical = 8.dp),
                    horizontalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    items(categoryList, key = { it.id }) { category ->
                        FilterChip(
                            selected = category.id == selectedId,
                            onClick = { viewModel.selectCategory(category.id) },
                            label = { Text(category.name) }
                        )
                    }
                }
                HorizontalDivider()

                when {
                    addOnList == null -> Box(
                        modifier = Modifier.fillMaxSize(),
                        contentAlignment = Alignment.Center
                    ) { CircularProgressIndicator() }

                    addOnList.isEmpty() -> Box(
                        modifier = Modifier.fillMaxSize(),
                        contentAlignment = Alignment.Center
                    ) { Text(stringResource(R.string.add_ons_empty)) }

                    else -> LazyColumn(
                        // Space at the bottom so the last row isn't hidden behind the button.
                        contentPadding = PaddingValues(bottom = 88.dp)
                    ) {
                        items(addOnList, key = { it.id }) { option ->
                            ListItem(
                                headlineContent = { Text(option.name) },
                                supportingContent = {
                                    Text(
                                        if (option.price > 0) "+" + formatRupiah(option.price)
                                        else stringResource(R.string.add_on_free)
                                    )
                                },
                                modifier = Modifier.clickable { editingId = option.id }
                            )
                            HorizontalDivider()
                        }
                    }
                }
            }
        }
    }

    val categoryId = selectedId
    if (showAdd && categoryId != null) {
        AddOnDialog(
            title = stringResource(R.string.add_add_on),
            initialName = "",
            initialPrice = 0,
            onSave = { name, price ->
                viewModel.add(categoryId, name, price)
                showAdd = false
            },
            onDismiss = { showAdd = false }
        )
    }

    addOnList?.firstOrNull { it.id == editingId }?.let { option ->
        AddOnDialog(
            title = stringResource(R.string.edit_add_on),
            initialName = option.name,
            initialPrice = option.price,
            onSave = { _, _ -> editingId = null },
            requireReason = true,
            onSaveWithReason = { name, price, reason ->
                viewModel.update(option, name, price, reason)
                editingId = null
            },
            onDismiss = { editingId = null },
            extra = {
                TextButton(onClick = {
                    editingId = null
                    deletingId = option.id
                }) { Text(stringResource(R.string.delete)) }
            }
        )
    }

    // A real delete (there is no hide for add-ons), so confirm first and say what is not affected.
    addOnList?.firstOrNull { it.id == deletingId }?.let { option ->
        ReasonDialog(
            title = stringResource(R.string.delete_item_title, option.name),
            message = stringResource(R.string.delete_add_on_message),
            confirmText = stringResource(R.string.delete),
            onConfirm = { reason ->
                viewModel.delete(option, reason)
                deletingId = null
            },
            onDismiss = { deletingId = null }
        )
    }
}

// Add or edit one add-on: its name and what it adds to the price of one unit of the line (Rp 0 = free, #13).
// [extra] is placed under the fields, for the Delete button. Save stays off while the name is blank.
@Composable
private fun AddOnDialog(
    title: String,
    initialName: String,
    initialPrice: Long,
    onSave: (name: String, price: Long) -> Unit,
    onDismiss: () -> Unit,
    extra: (@Composable () -> Unit)? = null,
    requireReason: Boolean = false,
    onSaveWithReason: ((name: String, price: Long, reason: String) -> Unit)? = null
) {
    var name by rememberSaveable { mutableStateOf(initialName) }
    var priceText by rememberSaveable { mutableStateOf(if (initialPrice > 0) initialPrice.toString() else "") }
    var reason by rememberSaveable { mutableStateOf("") }
    // Changing an existing option (its name or price) needs the reason, saved in the change log (G2.10).
    val changed = requireReason && (name.trim() != initialName || (priceText.toLongOrNull() ?: 0L) != initialPrice)
    val reasonOk = !changed || cleanAuditNote(reason) != null

    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text(title) },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                OutlinedTextField(
                    value = name,
                    onValueChange = { name = it },
                    singleLine = true,
                    label = { Text(stringResource(R.string.add_on_name)) }
                )
                OutlinedTextField(
                    value = priceText,
                    onValueChange = { priceText = cleanAmountDigits(it, maxDigits = 9) },
                    singleLine = true,
                    prefix = { Text("Rp ") },
                    label = { Text(stringResource(R.string.add_on_price)) },
                    supportingText = { Text(stringResource(R.string.add_on_price_hint)) },
                    keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number),
                    visualTransformation = ThousandsVisualTransformation
                )
                if (changed) ReasonField(reason, { reason = it })
                extra?.invoke()
            }
        },
        confirmButton = {
            TextButton(
                onClick = {
                    val price = priceText.toLongOrNull() ?: 0L
                    if (requireReason && onSaveWithReason != null) onSaveWithReason(name, price, reason) else onSave(name, price)
                },
                enabled = name.isNotBlank() && reasonOk
            ) { Text(stringResource(R.string.save)) }
        },
        dismissButton = {
            TextButton(onClick = onDismiss) { Text(stringResource(R.string.cancel)) }
        }
    )
}
