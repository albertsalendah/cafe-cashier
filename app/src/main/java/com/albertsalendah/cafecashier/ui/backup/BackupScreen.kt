package com.albertsalendah.cafecashier.ui.backup

import androidx.activity.compose.BackHandler
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.ElevatedCard
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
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
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.pluralStringResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.viewmodel.compose.viewModel
import com.albertsalendah.cafecashier.R
import com.albertsalendah.cafecashier.data.AutoRun
import com.albertsalendah.cafecashier.domain.LostFigures
import com.albertsalendah.cafecashier.domain.PREVIOUS_DATA_KEEP_MILLIS
import com.albertsalendah.cafecashier.domain.PersonChange
import com.albertsalendah.cafecashier.domain.RestoreChange
import com.albertsalendah.cafecashier.domain.RestoreItem
import com.albertsalendah.cafecashier.domain.backupFileName
import com.albertsalendah.cafecashier.ui.appViewModelFactory
import com.albertsalendah.cafecashier.ui.formatRupiah
import com.albertsalendah.cafecashier.ui.users.PinField
import com.jakewharton.processphoenix.ProcessPhoenix
import java.time.ZoneId

// Save everything to one file, or bring a saved file back. The file goes through the system
// "save as" and "open" screens, so the app needs no storage permission.
// [restoreOnly]: the first-run screen's "Restore from backup" (N1): only the restore part is shown.
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun BackupScreen(onBack: () -> Unit, restoreOnly: Boolean = false) {
    val viewModel = viewModel<BackupViewModel>(factory = appViewModelFactory())
    val context = LocalContext.current
    val snackbarHostState = remember { SnackbarHostState() }
    val working = viewModel.busy || viewModel.restarting

    val saveLauncher = rememberLauncherForActivityResult(
        ActivityResultContracts.CreateDocument("application/zip")
    ) { uri -> if (uri != null) viewModel.onBackupTargetPicked(uri) }

    // Any file type: the app checks the content itself (some file managers label a zip oddly).
    val openLauncher = rememberLauncherForActivityResult(
        ActivityResultContracts.OpenDocument()
    ) { uri -> if (uri != null) viewModel.onRestoreSourcePicked(uri) }

    // The folder for automatic backups (Phase 5c). The system keeps the permission we ask for after the pick.
    val folderLauncher = rememberLauncherForActivityResult(
        ActivityResultContracts.OpenDocumentTree()
    ) { uri -> if (uri != null) viewModel.onFolderPicked(uri) }

    val previousLauncher = rememberLauncherForActivityResult(
        ActivityResultContracts.CreateDocument("application/zip")
    ) { uri -> if (uri != null) viewModel.onPreviousCopyTargetPicked(uri) }

    // The Admin's own PIN on the comparison screen. Never saved with the screen state.
    var restorePin by remember { mutableStateOf("") }
    val pending = viewModel.pendingRestore

    LaunchedEffect(Unit) {
        viewModel.messages.collect { snackbarHostState.showSnackbar(context.getString(it)) }
    }

    // The restore was confirmed: restart the app. The swap happens in CafeCashierApp at the next start.
    LaunchedEffect(viewModel.restarting) {
        if (viewModel.restarting) ProcessPhoenix.triggerRebirth(context)
    }

    // No leaving while a backup is being written or a restore is on its way.
    BackHandler(enabled = working) { }
    // Back on the comparison screen = "do not restore".
    BackHandler(enabled = pending != null && !working) {
        restorePin = ""
        viewModel.onRestoreDeclined()
    }

    Scaffold(
        modifier = Modifier.fillMaxSize(),
        topBar = {
            TopAppBar(
                title = {
                    Text(
                        stringResource(
                            when {
                                pending != null -> R.string.restore_compare_title
                                restoreOnly -> R.string.first_run_restore
                                else -> R.string.backup_title
                            }
                        )
                    )
                },
                navigationIcon = {
                    TextButton(
                        onClick = {
                            if (pending != null) {
                                restorePin = ""
                                viewModel.onRestoreDeclined()
                            } else {
                                onBack()
                            }
                        },
                        enabled = !working
                    ) { Text(stringResource(R.string.back)) }
                }
            )
        },
        snackbarHost = { SnackbarHost(snackbarHostState) }
    ) { innerPadding ->
        Column(
            modifier = Modifier
                .fillMaxSize()
                .padding(innerPadding)
                .padding(16.dp)
                .verticalScroll(rememberScrollState()),
            verticalArrangement = Arrangement.spacedBy(16.dp)
        ) {
          if (pending != null) {
            // ---- The comparison screen (Phase 5b): what the restore would change, then the Admin's PIN ----
            RestoreCompareContent(
                pending = pending,
                pin = restorePin,
                onPinChange = { restorePin = it },
                pinWrong = viewModel.pinWrong,
                pinLockedSeconds = viewModel.pinLockedSeconds,
                working = working,
                onRestore = {
                    viewModel.onRestoreConfirmed(restorePin)
                    restorePin = ""
                },
                onCancel = {
                    restorePin = ""
                    viewModel.onRestoreDeclined()
                }
            )
          } else {
            // ---- Back up ----
            if (!restoreOnly) {
                Text(stringResource(R.string.backup_section_backup), style = MaterialTheme.typography.titleMedium)
                Text(stringResource(R.string.backup_explain), style = MaterialTheme.typography.bodyMedium)
                val lastBackupAt by viewModel.lastBackup.collectAsStateWithLifecycle()
                val last = lastBackupAt
                Text(
                    text = if (last == null) {
                        stringResource(R.string.backup_never)
                    } else {
                        stringResource(R.string.backup_last, formatBackupTime(last))
                    },
                    style = MaterialTheme.typography.bodyMedium,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
                Button(
                    onClick = { saveLauncher.launch(backupFileName(System.currentTimeMillis(), ZoneId.systemDefault())) },
                    enabled = !working,
                    modifier = Modifier.fillMaxWidth()
                ) { Text(stringResource(R.string.backup_now)) }
                // #16b: the file is not password protected. #16c: a backup carries the same PINs and recovery
                // code, so it cannot replace them.
                Text(
                    stringResource(R.string.backup_unencrypted_warning),
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.error
                )
                Text(
                    stringResource(R.string.recovery_lose_both_warning),
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.error
                )

                HorizontalDivider()

                // ---- Automatic backup after each closed book (Phase 5c, #16a) ----
                AutoBackupSection(
                    viewModel = viewModel,
                    working = working,
                    onPickFolder = { folderLauncher.launch(null) }
                )

                HorizontalDivider()
            }

            // ---- Restore ----
            Text(stringResource(R.string.backup_section_restore), style = MaterialTheme.typography.titleMedium)
            Text(stringResource(R.string.backup_restore_explain), style = MaterialTheme.typography.bodyMedium)
            OutlinedButton(
                onClick = { openLauncher.launch(arrayOf("*/*")) },
                enabled = !working,
                modifier = Modifier.fillMaxWidth()
            ) { Text(stringResource(R.string.backup_restore_pick)) }

            // ---- The data the last restore replaced (kept 30 days, Q50) ----
            val previousAt = viewModel.previousCopyAt
            if (!restoreOnly && previousAt != null) {
                HorizontalDivider()
                Text(stringResource(R.string.restore_previous_title), style = MaterialTheme.typography.titleMedium)
                Text(
                    stringResource(
                        R.string.restore_previous_explain,
                        formatBackupTime(previousAt),
                        formatBackupTime(previousAt + PREVIOUS_DATA_KEEP_MILLIS)
                    ),
                    style = MaterialTheme.typography.bodyMedium
                )
                OutlinedButton(
                    onClick = { previousLauncher.launch(backupFileName(previousAt, ZoneId.systemDefault())) },
                    enabled = !working,
                    modifier = Modifier.fillMaxWidth()
                ) { Text(stringResource(R.string.restore_previous_save)) }
            }

            if (working) {
                Row(
                    horizontalArrangement = Arrangement.spacedBy(12.dp),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    CircularProgressIndicator(modifier = Modifier.size(24.dp), strokeWidth = 3.dp)
                    Text(
                        stringResource(if (viewModel.restarting) R.string.backup_restarting else R.string.backup_working),
                        style = MaterialTheme.typography.bodyMedium
                    )
                }
            }
          }
        }
    }
}

// The folder for automatic backups: pick it once, the app saves a dated file there after every closed book and
// keeps the newest 14. A failure shows here, in a red banner on Home and on the closing screen.
@Composable
private fun AutoBackupSection(viewModel: BackupViewModel, working: Boolean, onPickFolder: () -> Unit) {
    val folder by viewModel.folder.collectAsStateWithLifecycle()
    val failedAt by viewModel.failedAt.collectAsStateWithLifecycle()
    val run by viewModel.autoRun.collectAsStateWithLifecycle()
    val error = MaterialTheme.colorScheme.error

    Text(stringResource(R.string.backup_auto_title), style = MaterialTheme.typography.titleMedium)
    Text(stringResource(R.string.backup_auto_explain), style = MaterialTheme.typography.bodyMedium)
    Text(
        text = folder?.let { stringResource(R.string.backup_auto_folder, it.name) }
            ?: stringResource(R.string.backup_auto_no_folder),
        style = MaterialTheme.typography.bodyMedium,
        color = MaterialTheme.colorScheme.onSurfaceVariant
    )

    // How the last try went: the one running now, else the failure that is still waiting for a good one.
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

        else -> failedAt?.let {
            Text(
                stringResource(R.string.backup_auto_failed, formatBackupTime(it)),
                style = MaterialTheme.typography.bodyMedium,
                color = error
            )
        }
    }

    OutlinedButton(
        onClick = onPickFolder,
        enabled = !working,
        modifier = Modifier.fillMaxWidth()
    ) {
        Text(stringResource(if (folder == null) R.string.backup_auto_choose else R.string.backup_auto_change))
    }
    if (folder != null) {
        OutlinedButton(
            onClick = viewModel::onBackupToFolderNow,
            enabled = !working && run !is AutoRun.Running,
            modifier = Modifier.fillMaxWidth()
        ) { Text(stringResource(R.string.backup_auto_now)) }
        TextButton(onClick = viewModel::onFolderCleared, enabled = !working) {
            Text(stringResource(R.string.backup_auto_stop))
        }
    }
    Text(
        stringResource(R.string.backup_keep_elsewhere),
        style = MaterialTheme.typography.bodySmall,
        color = MaterialTheme.colorScheme.onSurfaceVariant
    )
}

// What the restore would change, in words and colours that always come with a label (red = lost, green =
// comes back, amber = the staff accounts change, grey = same), stacked in cards so it reads on a phone.
@Composable
private fun RestoreCompareContent(
    pending: PendingRestore,
    pin: String,
    onPinChange: (String) -> Unit,
    pinWrong: Boolean,
    pinLockedSeconds: Long,
    working: Boolean,
    onRestore: () -> Unit,
    onCancel: () -> Unit
) {
    val comparison = pending.comparison
    Text(
        stringResource(R.string.restore_compare_intro, formatBackupTime(pending.manifest.createdAtMillis)),
        style = MaterialTheme.typography.bodyLarge
    )

    // The red headline: what exists now but was made after the backup.
    if (comparison == null) {
        Text(stringResource(R.string.restore_compare_unavailable), style = MaterialTheme.typography.bodyMedium)
    } else if (comparison.lost.anything) {
        ElevatedCard(
            colors = CardDefaults.elevatedCardColors(
                containerColor = MaterialTheme.colorScheme.errorContainer,
                contentColor = MaterialTheme.colorScheme.onErrorContainer
            ),
            modifier = Modifier.fillMaxWidth()
        ) {
            Column(modifier = Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(4.dp)) {
                Text(stringResource(R.string.restore_lost_title), style = MaterialTheme.typography.titleMedium)
                LostLines(comparison.lost)
                Text(
                    stringResource(R.string.restore_lost_since, formatBackupTime(pending.manifest.createdAtMillis)),
                    style = MaterialTheme.typography.bodySmall
                )
            }
        }
    } else {
        Text(
            stringResource(R.string.restore_nothing_lost),
            style = MaterialTheme.typography.bodyMedium,
            color = changeColor(RestoreChange.COMES_BACK)
        )
    }

    // Old against new, one card per item.
    if (comparison != null) {
        for (row in comparison.rows) {
            ElevatedCard(modifier = Modifier.fillMaxWidth()) {
                Column(modifier = Modifier.padding(12.dp), verticalArrangement = Arrangement.spacedBy(2.dp)) {
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Text(
                            stringResource(restoreItemRes(row.item)),
                            style = MaterialTheme.typography.titleSmall,
                            modifier = Modifier.weight(1f)
                        )
                        Text(
                            stringResource(restoreChangeRes(row.change)),
                            style = MaterialTheme.typography.labelLarge,
                            color = changeColor(row.change)
                        )
                    }
                    val money = row.item == RestoreItem.SALES_TOTAL || row.item == RestoreItem.EXPENSES_TOTAL
                    Text(
                        stringResource(
                            R.string.restore_now_backup,
                            if (money) formatRupiah(row.now) else row.now.toString(),
                            if (money) formatRupiah(row.backup) else row.backup.toString()
                        ),
                        style = MaterialTheme.typography.bodyMedium
                    )
                }
            }
        }

        // The staff accounts go back to the backup's state too.
        ElevatedCard(modifier = Modifier.fillMaxWidth()) {
            Column(modifier = Modifier.padding(12.dp), verticalArrangement = Arrangement.spacedBy(4.dp)) {
                Text(stringResource(R.string.restore_people_title), style = MaterialTheme.typography.titleSmall)
                if (comparison.people.isEmpty()) {
                    Text(stringResource(R.string.restore_people_same), style = MaterialTheme.typography.bodyMedium)
                }
                for (person in comparison.people) {
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Text(person.name, style = MaterialTheme.typography.bodyMedium, modifier = Modifier.weight(1f))
                        Text(
                            stringResource(personChangeRes(person.change)),
                            style = MaterialTheme.typography.labelLarge,
                            color = amber()
                        )
                    }
                }
            }
        }
    }

    // PINs, staff and the recovery code come back as they were in the backup (old backup = old PINs).
    Text(
        stringResource(R.string.restore_accounts_warning),
        style = MaterialTheme.typography.bodyMedium,
        color = MaterialTheme.colorScheme.error
    )
    Text(stringResource(R.string.restore_keep_copy), style = MaterialTheme.typography.bodyMedium)
    // Q53: one phone per café.
    Text(
        stringResource(R.string.restore_new_phone_note),
        style = MaterialTheme.typography.bodyMedium,
        color = MaterialTheme.colorScheme.onSurfaceVariant
    )

    if (pending.needsPin) {
        PinField(
            label = stringResource(R.string.restore_pin_label),
            value = pin,
            onChange = onPinChange,
            isError = pinWrong
        )
        if (pinWrong) Text(stringResource(R.string.pin_wrong), color = MaterialTheme.colorScheme.error)
        if (pinLockedSeconds > 0) {
            Text(stringResource(R.string.pin_locked, pinLockedSeconds), color = MaterialTheme.colorScheme.error)
        }
    }
    Button(
        onClick = onRestore,
        enabled = !working && (!pending.needsPin || pin.isNotEmpty()),
        colors = ButtonDefaults.buttonColors(
            containerColor = MaterialTheme.colorScheme.error,
            contentColor = MaterialTheme.colorScheme.onError
        ),
        modifier = Modifier.fillMaxWidth()
    ) { Text(stringResource(R.string.backup_confirm_action)) }
    OutlinedButton(
        onClick = onCancel,
        enabled = !working,
        modifier = Modifier.fillMaxWidth()
    ) { Text(stringResource(R.string.cancel)) }
    if (working) {
        Row(horizontalArrangement = Arrangement.spacedBy(12.dp), verticalAlignment = Alignment.CenterVertically) {
            CircularProgressIndicator(modifier = Modifier.size(24.dp), strokeWidth = 3.dp)
            Text(stringResource(R.string.backup_working), style = MaterialTheme.typography.bodyMedium)
        }
    }
}

@Composable
private fun LostLines(lost: LostFigures) {
    if (lost.paidSales > 0) {
        Text(
            pluralStringResource(R.plurals.restore_lost_sales, lost.paidSales, lost.paidSales, formatRupiah(lost.salesTotal)),
            style = MaterialTheme.typography.bodyMedium
        )
    }
    if (lost.expenses > 0) {
        Text(
            pluralStringResource(R.plurals.restore_lost_expenses, lost.expenses, lost.expenses, formatRupiah(lost.expensesTotal)),
            style = MaterialTheme.typography.bodyMedium
        )
    }
    if (lost.openBills > 0) {
        Text(
            pluralStringResource(R.plurals.restore_lost_bills, lost.openBills, lost.openBills),
            style = MaterialTheme.typography.bodyMedium
        )
    }
}

private fun restoreItemRes(item: RestoreItem): Int = when (item) {
    RestoreItem.PAID_SALES -> R.string.restore_item_sales
    RestoreItem.SALES_TOTAL -> R.string.restore_item_sales_total
    RestoreItem.EXPENSES -> R.string.restore_item_expenses
    RestoreItem.EXPENSES_TOTAL -> R.string.restore_item_expenses_total
    RestoreItem.OPEN_BILLS -> R.string.restore_item_open_bills
    RestoreItem.BOOKS -> R.string.restore_item_books
}

// Colour is never the only sign: every state also has a word.
private fun restoreChangeRes(change: RestoreChange): Int = when (change) {
    RestoreChange.LOST -> R.string.restore_change_lost
    RestoreChange.COMES_BACK -> R.string.restore_change_back
    RestoreChange.SAME -> R.string.restore_change_same
}

private fun personChangeRes(change: PersonChange): Int = when (change) {
    PersonChange.GONE -> R.string.restore_person_gone
    PersonChange.COMES_BACK -> R.string.restore_person_back
    PersonChange.ACTIVE_AGAIN -> R.string.restore_person_active
    PersonChange.NOT_ACTIVE -> R.string.restore_person_inactive
}

@Composable
private fun changeColor(change: RestoreChange): Color = when (change) {
    RestoreChange.LOST -> MaterialTheme.colorScheme.error
    RestoreChange.COMES_BACK -> if (isSystemInDarkTheme()) Color(0xFF81C784) else Color(0xFF2E7D32)
    RestoreChange.SAME -> MaterialTheme.colorScheme.onSurfaceVariant
}

@Composable
private fun amber(): Color = if (isSystemInDarkTheme()) Color(0xFFFFB74D) else Color(0xFF9A5B00)
