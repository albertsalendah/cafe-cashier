package com.albertsalendah.cafecashier.ui.order

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.unit.dp
import androidx.compose.ui.window.DialogProperties
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.albertsalendah.cafecashier.R
import com.albertsalendah.cafecashier.domain.HandoverNeed
import com.albertsalendah.cafecashier.ui.book.BlindCountEditor
import com.albertsalendah.cafecashier.ui.components.ThousandsVisualTransformation
import com.albertsalendah.cafecashier.ui.formatRupiah

// Before a different cashier takes a payment (findings N5, H1): accept or dispute the previous cashier's
// count, or count the drawer alone when nobody counted. It must be answered, but a dispute never blocks selling.
// Back leaves the checkout (the order stays as it is).
@Composable
fun IncomingHandoverDialog(viewModel: CheckoutViewModel, need: HandoverNeed, onLeave: () -> Unit) {
    val busy by viewModel.handoverBusy.collectAsStateWithLifecycle()
    val disputing by viewModel.disputing.collectAsStateWithLifecycle()
    val fixed = DialogProperties(dismissOnClickOutside = false)
    when (need) {
        HandoverNeed.None -> Unit

        is HandoverNeed.Accept -> if (!disputing) {
            AlertDialog(
                onDismissRequest = onLeave,
                properties = fixed,
                title = { Text(stringResource(R.string.handover_in_title)) },
                text = {
                    Text(
                        stringResource(
                            R.string.handover_in_text,
                            need.fromName ?: stringResource(R.string.handover_previous_cashier),
                            formatRupiah(need.outgoingCounted)
                        )
                    )
                },
                confirmButton = {
                    TextButton(onClick = viewModel::acceptHandover, enabled = !busy) {
                        Text(stringResource(R.string.handover_accept))
                    }
                },
                dismissButton = {
                    TextButton(onClick = viewModel::startDispute, enabled = !busy) {
                        Text(stringResource(R.string.handover_dispute))
                    }
                }
            )
        } else {
            val countText by viewModel.disputeText.collectAsStateWithLifecycle()
            val noteText by viewModel.disputeNote.collectAsStateWithLifecycle()
            AlertDialog(
                onDismissRequest = viewModel::cancelDispute,
                properties = fixed,
                title = { Text(stringResource(R.string.handover_dispute_title)) },
                text = {
                    Column(
                        modifier = Modifier.verticalScroll(rememberScrollState()),
                        verticalArrangement = Arrangement.spacedBy(12.dp)
                    ) {
                        Text(
                            stringResource(R.string.handover_dispute_hint),
                            style = MaterialTheme.typography.bodyMedium,
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                        OutlinedTextField(
                            value = countText,
                            onValueChange = viewModel::setDisputeText,
                            singleLine = true,
                            prefix = { Text("Rp ") },
                            label = { Text(stringResource(R.string.handover_dispute_count)) },
                            keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number),
                            visualTransformation = ThousandsVisualTransformation,
                            modifier = Modifier.fillMaxWidth()
                        )
                        OutlinedTextField(
                            value = noteText,
                            onValueChange = viewModel::setDisputeNote,
                            label = { Text(stringResource(R.string.handover_dispute_note)) },
                            modifier = Modifier.fillMaxWidth()
                        )
                    }
                },
                confirmButton = {
                    TextButton(onClick = viewModel::sendDispute, enabled = viewModel.canSendDispute && !busy) {
                        Text(stringResource(R.string.handover_dispute_send))
                    }
                },
                dismissButton = {
                    TextButton(onClick = viewModel::cancelDispute) { Text(stringResource(R.string.back)) }
                }
            )
        }

        is HandoverNeed.CountAlone -> AlertDialog(
            onDismissRequest = onLeave,
            properties = fixed,
            title = { Text(stringResource(R.string.handover_alone_title)) },
            text = {
                Column(
                    modifier = Modifier.verticalScroll(rememberScrollState()),
                    verticalArrangement = Arrangement.spacedBy(12.dp)
                ) {
                    Text(
                        stringResource(
                            R.string.handover_alone_text,
                            need.fromName ?: stringResource(R.string.handover_previous_cashier)
                        ),
                        style = MaterialTheme.typography.bodyMedium,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                    BlindCountEditor(input = viewModel.countInput, onCheck = viewModel::checkAloneCount)
                }
            },
            confirmButton = {
                TextButton(onClick = viewModel::saveAloneCount, enabled = viewModel.countInput.done && !busy) {
                    Text(stringResource(R.string.handover_alone_save))
                }
            },
            dismissButton = {
                TextButton(onClick = onLeave) { Text(stringResource(R.string.back)) }
            }
        )
    }
}
