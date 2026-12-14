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
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import com.albertsalendah.cafecashier.R

// Shown on Home, to everyone signed in, after a restore until somebody dismisses it (Phase 5b, Q50):
// the app is back at the backup's state, so anything made after [backupAtMillis] is not in it.
@Composable
fun RestoredBanner(
    backupAtMillis: Long,
    onDismiss: () -> Unit,
    modifier: Modifier = Modifier
) {
    val container = MaterialTheme.colorScheme.tertiaryContainer
    val content = MaterialTheme.colorScheme.onTertiaryContainer
    Column(
        modifier = modifier
            .fillMaxWidth()
            .background(container)
            .padding(horizontal = 16.dp, vertical = 8.dp),
        verticalArrangement = Arrangement.spacedBy(2.dp)
    ) {
        Text(
            text = stringResource(R.string.restore_banner, formatBackupTime(backupAtMillis)),
            style = MaterialTheme.typography.bodyMedium,
            color = content
        )
        TextButton(onClick = onDismiss) { Text(stringResource(R.string.restore_banner_dismiss), color = content) }
    }
}
