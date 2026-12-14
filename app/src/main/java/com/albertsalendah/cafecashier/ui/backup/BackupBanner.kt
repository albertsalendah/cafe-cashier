package com.albertsalendah.cafecashier.ui.backup

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.pluralStringResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.albertsalendah.cafecashier.CafeCashierApp
import com.albertsalendah.cafecashier.R
import com.albertsalendah.cafecashier.domain.BackupReminder
import com.albertsalendah.cafecashier.domain.backupReminder
import com.albertsalendah.cafecashier.domain.daysSinceBackup
import kotlinx.coroutines.delay

/** What the Admin's backup banner says (Phase 5c, findings #16a). */
sealed interface BackupBannerState {
    /** The automatic backup failed at this time and no later one has worked: red. */
    data class Failed(val at: Long) : BackupBannerState

    /** Nothing has been backed up yet although there are books. */
    data object Never : BackupBannerState

    /** The last backup is more than a day old. */
    data class Old(val days: Int) : BackupBannerState
}

/**
 * The banner to show on Home, or null. Only an Admin ([isAdmin]) gets one. A failed automatic backup comes
 * first; it goes away when a backup works again (or the folder is changed or removed). Re-checked every few
 * minutes, so an old backup turns into a banner without anybody touching the screen.
 */
@Composable
fun rememberBackupBannerState(isAdmin: Boolean): BackupBannerState? {
    if (!isAdmin) return null
    val app = LocalContext.current.applicationContext as CafeCashierApp
    val status = app.backupManager.status
    val last by status.lastBackupAt.collectAsStateWithLifecycle()
    val failedAt by status.failedAt.collectAsStateWithLifecycle()
    val books by remember { app.database.bookDao().observeLabels() }.collectAsStateWithLifecycle(initialValue = emptyList())
    var now by remember { mutableStateOf(System.currentTimeMillis()) }
    LaunchedEffect(Unit) {
        while (true) {
            delay(RECHECK_MILLIS)
            now = System.currentTimeMillis()
        }
    }

    val failed = failedAt
    if (failed != null) return BackupBannerState.Failed(failed)
    val lastBackup = last
    return when (backupReminder(now, lastBackup, hasData = books.isNotEmpty())) {
        BackupReminder.NONE -> null
        BackupReminder.NEVER -> BackupBannerState.Never
        BackupReminder.OLD -> BackupBannerState.Old(daysSinceBackup(now, lastBackup ?: now))
    }
}

private const val RECHECK_MILLIS = 5L * 60 * 1000

// Red for a failed automatic backup, the quieter colour for a reminder. Both say it in words and offer
// the way to the Backup & restore screen.
@Composable
fun BackupBanner(
    state: BackupBannerState,
    onOpenBackup: () -> Unit,
    modifier: Modifier = Modifier
) {
    val failed = state is BackupBannerState.Failed
    val container = if (failed) MaterialTheme.colorScheme.errorContainer else MaterialTheme.colorScheme.secondaryContainer
    val content = if (failed) MaterialTheme.colorScheme.onErrorContainer else MaterialTheme.colorScheme.onSecondaryContainer
    Column(
        modifier = modifier
            .fillMaxWidth()
            .background(container)
            .padding(horizontal = 16.dp, vertical = 8.dp),
        verticalArrangement = Arrangement.spacedBy(2.dp)
    ) {
        Text(
            text = when (state) {
                is BackupBannerState.Failed -> stringResource(R.string.backup_banner_failed, formatBackupTime(state.at))
                BackupBannerState.Never -> stringResource(R.string.backup_banner_never)
                is BackupBannerState.Old -> pluralStringResource(R.plurals.backup_banner_old, state.days, state.days)
            },
            style = MaterialTheme.typography.bodyMedium,
            color = content
        )
        TextButton(onClick = onOpenBackup) {
            Text(
                stringResource(if (failed) R.string.backup_banner_open else R.string.backup_banner_now),
                color = content
            )
        }
    }
}
