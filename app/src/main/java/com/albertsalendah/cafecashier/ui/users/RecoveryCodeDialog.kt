package com.albertsalendah.cafecashier.ui.users

import android.content.Intent
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import com.albertsalendah.cafecashier.R
import com.albertsalendah.cafecashier.domain.formatRecoveryCode

// The recovery code, shown once (first run, and "New recovery code" in Staff accounts). Cannot be
// dismissed by tapping outside or Back: the only way out is the button, so nobody closes it by accident
// before saving the code. Carries the plain warning about losing both the PIN and the code (#16c) and,
// at first run, the suggestion to add a second Admin.
@Composable
fun RecoveryCodeDialog(code: String, suggestSecondAdmin: Boolean, onSaved: () -> Unit) {
    val context = LocalContext.current
    val shown = formatRecoveryCode(code)
    AlertDialog(
        onDismissRequest = { },
        title = { Text(stringResource(R.string.recovery_title)) },
        text = {
            Column(
                verticalArrangement = Arrangement.spacedBy(12.dp),
                modifier = Modifier.verticalScroll(rememberScrollState())
            ) {
                Text(stringResource(R.string.recovery_explain), style = MaterialTheme.typography.bodyMedium)
                Text(shown, style = MaterialTheme.typography.headlineMedium)
                OutlinedButton(
                    onClick = {
                        val send = Intent(Intent.ACTION_SEND).apply {
                            type = "text/plain"
                            putExtra(Intent.EXTRA_TEXT, context.getString(R.string.recovery_share_text, shown))
                        }
                        context.startActivity(
                            Intent.createChooser(send, context.getString(R.string.recovery_share_title))
                        )
                    },
                    modifier = Modifier.fillMaxWidth()
                ) { Text(stringResource(R.string.recovery_share)) }
                Text(
                    stringResource(R.string.recovery_lose_both_warning),
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.error
                )
                if (suggestSecondAdmin) {
                    Text(
                        stringResource(R.string.second_admin_suggestion),
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                }
            }
        },
        confirmButton = {
            TextButton(onClick = onSaved) { Text(stringResource(R.string.recovery_saved)) }
        }
    )
}
