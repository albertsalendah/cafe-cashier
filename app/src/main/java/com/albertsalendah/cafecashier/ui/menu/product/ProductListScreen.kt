package com.albertsalendah.cafecashier.ui.menu.product

import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.ExtendedFloatingActionButton
import androidx.compose.material3.FilterChip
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
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.pluralStringResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.SpanStyle
import androidx.compose.ui.text.buildAnnotatedString
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.withStyle
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.viewmodel.compose.viewModel
import com.albertsalendah.cafecashier.CafeCashierApp
import com.albertsalendah.cafecashier.R
import com.albertsalendah.cafecashier.domain.discountStatus
import com.albertsalendah.cafecashier.ui.appViewModelFactory
import com.albertsalendah.cafecashier.ui.components.MoveButtons
import com.albertsalendah.cafecashier.ui.components.ProductImage
import com.albertsalendah.cafecashier.ui.components.ReasonDialog
import com.albertsalendah.cafecashier.ui.components.ShowHiddenRow
import com.albertsalendah.cafecashier.ui.formatRupiah

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun ProductListScreen(
    onAddProduct: (categoryId: Long?) -> Unit,
    onEditProduct: (productId: Long) -> Unit
) {
    val viewModel = viewModel<ProductListViewModel>(factory = appViewModelFactory())
    val categories by viewModel.categories.collectAsStateWithLifecycle()
    val selectedId by viewModel.selectedCategoryId.collectAsStateWithLifecycle()
    val products by viewModel.products.collectAsStateWithLifecycle()
    val hidden by viewModel.hiddenProducts.collectAsStateWithLifecycle()
    val showHidden by viewModel.showHidden.collectAsStateWithLifecycle()
    var restoringId by rememberSaveable { mutableStateOf<Long?>(null) }
    val categoryList = categories
    val productList = products
    val today by viewModel.today.collectAsStateWithLifecycle()
    // The switch only exists while the selected category has hidden products. If the last one is
    // restored while the switch is on, treat it as off.
    val hasHidden = hidden.isNotEmpty()
    val showingHidden = showHidden && hasHidden
    val context = LocalContext.current
    val imageStore = remember { (context.applicationContext as CafeCashierApp).imageStore }

    val message by viewModel.message.collectAsStateWithLifecycle()
    val snackbarHostState = remember { SnackbarHostState() }
    val restoreTakenText = stringResource(R.string.product_restore_name_taken)
    // Clear the message only after the snackbar has been shown (changing the key would cancel it).
    LaunchedEffect(message) {
        if (message == ProductMessage.RestoreNameTaken) {
            snackbarHostState.showSnackbar(restoreTakenText)
            viewModel.messageShown()
        }
    }

    Scaffold(
        modifier = Modifier.fillMaxSize(),
        topBar = { TopAppBar(title = { Text(stringResource(R.string.products)) }) },
        snackbarHost = { SnackbarHost(snackbarHostState) },
        floatingActionButton = {
            // Products need a category, so there is nothing to add until one exists.
            if (!categoryList.isNullOrEmpty()) {
                ExtendedFloatingActionButton(onClick = { onAddProduct(selectedId) }) {
                    Text(stringResource(R.string.add_product))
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
            ) { Text(stringResource(R.string.add_category_first)) }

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
                if (hasHidden) {
                    ShowHiddenRow(
                        checked = showHidden,
                        onCheckedChange = viewModel::setShowHidden,
                        summary = pluralStringResource(R.plurals.hidden_products_count, hidden.size, hidden.size)
                    )
                    HorizontalDivider()
                }

                when {
                    productList == null -> Box(
                        modifier = Modifier.fillMaxSize(),
                        contentAlignment = Alignment.Center
                    ) { CircularProgressIndicator() }

                    productList.isEmpty() && !showingHidden -> Box(
                        modifier = Modifier.fillMaxSize(),
                        contentAlignment = Alignment.Center
                    ) { Text(stringResource(R.string.products_empty)) }

                    else -> LazyColumn(
                        // Space at the bottom so the last row isn't hidden behind the button.
                        contentPadding = PaddingValues(bottom = 88.dp)
                    ) {
                        itemsIndexed(productList, key = { _, it -> "active-${it.id}" }) { index, product ->
                            ListItem(
                                leadingContent = {
                                    ProductImage(
                                        imageFile = product.imagePath?.let(imageStore::fileFor),
                                        name = product.name,
                                        modifier = Modifier.size(56.dp)
                                    )
                                },
                                headlineContent = { Text(product.name) },
                                supportingContent = {
                                    // Status uses the same window rule as the checkout, so "green" here
                                    // means customers really get the discount today.
                                    val status = discountStatus(
                                        product.discountPercent,
                                        product.discountStartDay,
                                        product.discountEndDay,
                                        today
                                    )
                                    val label = discountLabel(status, product.discountPercent)
                                    Text(
                                        buildAnnotatedString {
                                            append(formatRupiah(product.price))
                                            if (label != null) {
                                                append(" · ")
                                                withStyle(SpanStyle(color = label.color, fontWeight = FontWeight.Medium)) {
                                                    append(label.text)
                                                }
                                            }
                                        }
                                    )
                                },
                                trailingContent = {
                                    MoveButtons(
                                        canMoveUp = index > 0,
                                        canMoveDown = index < productList.lastIndex,
                                        onUp = { viewModel.move(product, up = true) },
                                        onDown = { viewModel.move(product, up = false) }
                                    )
                                },
                                modifier = Modifier.clickable { onEditProduct(product.id) }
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
                            items(hidden, key = { "hidden-${it.id}" }) { product ->
                                ListItem(
                                    leadingContent = {
                                        ProductImage(
                                            imageFile = product.imagePath?.let(imageStore::fileFor),
                                            name = product.name,
                                            modifier = Modifier.size(56.dp)
                                        )
                                    },
                                    headlineContent = {
                                        Text(
                                            text = product.name,
                                            color = MaterialTheme.colorScheme.onSurfaceVariant
                                        )
                                    },
                                    supportingContent = {
                                        Text(
                                            text = formatRupiah(product.price),
                                            color = MaterialTheme.colorScheme.onSurfaceVariant
                                        )
                                    },
                                    trailingContent = {
                                        TextButton(onClick = { restoringId = product.id }) {
                                            Text(stringResource(R.string.restore))
                                        }
                                    }
                                )
                                HorizontalDivider()
                            }
                        }
                    }
                }
            }
        }
    }

    // Bringing a hidden product back is a change too: it asks for the reason (G2.10).
    hidden.firstOrNull { it.id == restoringId }?.let { product ->
        ReasonDialog(
            title = stringResource(R.string.restore_item_title, product.name),
            message = null,
            confirmText = stringResource(R.string.restore),
            onConfirm = { reason ->
                viewModel.restore(product, reason)
                restoringId = null
            },
            onDismiss = { restoringId = null }
        )
    }
}
