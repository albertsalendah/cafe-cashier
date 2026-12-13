package com.albertsalendah.cafecashier.ui.bills

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.ListItem
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.pluralStringResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import com.albertsalendah.cafecashier.R
import com.albertsalendah.cafecashier.domain.WaitingCart
import com.albertsalendah.cafecashier.ui.formatRupiah

// A cart someone left waiting: "Sari" with "3 items · Rp 45.000" below, and the two actions. Used by the
// Bills tab and the closing flow.
@Composable
fun WaitingCartRow(cart: WaitingCart, onSave: () -> Unit, onDiscard: () -> Unit) {
    val items = pluralStringResource(R.plurals.waiting_cart_items, cart.itemCount, cart.itemCount)
    val detail = listOfNotNull(
        stringResource(R.string.waiting_cart_detail, items, formatRupiah(cart.total)),
        stringResource(R.string.waiting_cart_edits_bill).takeIf { cart.editsBill }
    ).joinToString(" · ")
    Column {
        ListItem(
            headlineContent = { Text(cart.ownerName.ifEmpty { stringResource(R.string.waiting_cart_unknown_owner) }) },
            supportingContent = { Text(detail) }
        )
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 8.dp),
            horizontalArrangement = Arrangement.End
        ) {
            TextButton(onClick = onDiscard) { Text(stringResource(R.string.discard)) }
            TextButton(onClick = onSave) { Text(stringResource(R.string.waiting_cart_save)) }
        }
    }
}

// "Discard this cart?" (no reason is asked; the discard is logged).
@Composable
fun DiscardCartDialog(cart: WaitingCart, onConfirm: () -> Unit, onDismiss: () -> Unit) {
    val itemsText = pluralStringResource(R.plurals.waiting_cart_items, cart.itemCount, cart.itemCount)
    val owner = cart.ownerName.ifEmpty { stringResource(R.string.waiting_cart_unknown_owner) }
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text(stringResource(R.string.waiting_cart_discard_title)) },
        text = { Text(stringResource(R.string.waiting_cart_discard_message, owner, itemsText)) },
        confirmButton = { TextButton(onClick = onConfirm) { Text(stringResource(R.string.discard)) } },
        dismissButton = { TextButton(onClick = onDismiss) { Text(stringResource(R.string.cancel)) } }
    )
}
