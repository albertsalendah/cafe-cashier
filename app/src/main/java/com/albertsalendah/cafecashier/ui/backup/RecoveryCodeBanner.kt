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

// Shown on Home to an Admin while the recovery code was never saved (G1.6): the app was closed before the code
// was written down, so a lost PIN could not be recovered. The button opens Staff accounts, where a new code
// can be made (it needs the Admin's PIN, and the old code stops working).
@Composable
fun RecoveryCodeBanner(onOpen: () -> Unit, modifier: Modifier = Modifier) {
    val container = MaterialTheme.colorScheme.errorContainer
    val content = MaterialTheme.colorScheme.onErrorContainer
    Column(
        modifier = modifier
            .fillMaxWidth()
            .background(container)
            .padding(horizontal = 16.dp, vertical = 8.dp),
        verticalArrangement = Arrangement.spacedBy(2.dp)
    ) {
        Text(
            text = stringResource(R.string.recovery_banner),
            style = MaterialTheme.typography.bodyMedium,
            color = content
        )
        TextButton(onClick = onOpen) { Text(stringResource(R.string.recovery_banner_action), color = content) }
    }
}
