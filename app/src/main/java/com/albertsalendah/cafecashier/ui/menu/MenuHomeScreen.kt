package com.albertsalendah.cafecashier.ui.menu

import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.ElevatedCard
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.ListItem
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.TopAppBar
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.albertsalendah.cafecashier.CafeCashierApp
import com.albertsalendah.cafecashier.R

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun MenuHomeScreen(
    onOpenCategories: () -> Unit,
    onOpenProducts: () -> Unit,
    onOpenAddOns: () -> Unit,
    onOpenOrderDiscounts: () -> Unit,
    onOpenSettings: () -> Unit,
    onOpenBackup: () -> Unit,
    onOpenStaffAccounts: () -> Unit,
    onOpenAuditLog: () -> Unit,
    onOpenTodaysBook: () -> Unit
) {
    // #16c: while only one active Admin exists, suggest a second one (a lost PIN plus a lost recovery code
    // is otherwise unrecoverable). Starts at 2 so the banner never flashes while loading.
    val dao = (LocalContext.current.applicationContext as CafeCashierApp).database.appUserDao()
    val adminCount by remember(dao) { dao.observeActiveAdminCount() }.collectAsStateWithLifecycle(initialValue = 2)
    // N3: changes waiting for the Admin's review, shown on the Audit log row.
    val auditDao = (LocalContext.current.applicationContext as CafeCashierApp).database.auditDao()
    val waiting by remember(auditDao) { auditDao.observePendingCount() }.collectAsStateWithLifecycle(initialValue = 0)

    Scaffold(
        modifier = Modifier.fillMaxSize(),
        topBar = { TopAppBar(title = { Text(stringResource(R.string.menu_title)) }) }
    ) { innerPadding ->
        // One row per menu area.
        Column(
            modifier = Modifier
                .padding(innerPadding)
                .verticalScroll(rememberScrollState())
        ) {
            if (adminCount == 1) OneAdminBanner(onOpenStaffAccounts)
            ListItem(
                headlineContent = { Text(stringResource(R.string.categories)) },
                modifier = Modifier.clickable(onClick = onOpenCategories)
            )
            HorizontalDivider()
            ListItem(
                headlineContent = { Text(stringResource(R.string.products)) },
                modifier = Modifier.clickable(onClick = onOpenProducts)
            )
            HorizontalDivider()
            ListItem(
                headlineContent = { Text(stringResource(R.string.add_ons)) },
                modifier = Modifier.clickable(onClick = onOpenAddOns)
            )
            HorizontalDivider()
            ListItem(
                headlineContent = { Text(stringResource(R.string.order_discounts)) },
                modifier = Modifier.clickable(onClick = onOpenOrderDiscounts)
            )
            HorizontalDivider()
            ListItem(
                headlineContent = { Text(stringResource(R.string.settings_title)) },
                supportingContent = { Text(stringResource(R.string.settings_hint)) },
                modifier = Modifier.clickable(onClick = onOpenSettings)
            )
            HorizontalDivider()
            ListItem(
                headlineContent = { Text(stringResource(R.string.backup_title)) },
                supportingContent = { Text(stringResource(R.string.backup_menu_hint)) },
                modifier = Modifier.clickable(onClick = onOpenBackup)
            )
            HorizontalDivider()
            ListItem(
                headlineContent = { Text(stringResource(R.string.staff_accounts_title)) },
                supportingContent = { Text(stringResource(R.string.staff_accounts_menu_hint)) },
                modifier = Modifier.clickable(onClick = onOpenStaffAccounts)
            )
            HorizontalDivider()
            ListItem(
                headlineContent = { Text(stringResource(R.string.audit_title)) },
                supportingContent = {
                    Text(
                        if (waiting > 0) stringResource(R.string.audit_menu_waiting, waiting)
                        else stringResource(R.string.audit_menu_hint)
                    )
                },
                modifier = Modifier.clickable(onClick = onOpenAuditLog)
            )
            HorizontalDivider()
            // The same "Today's book" card as on the Sales tab (findings §4): this row takes the Admin there.
            ListItem(
                headlineContent = { Text(stringResource(R.string.book_card_title)) },
                supportingContent = { Text(stringResource(R.string.book_menu_hint)) },
                modifier = Modifier.clickable(onClick = onOpenTodaysBook)
            )
            HorizontalDivider()
        }
    }
}

@Composable
private fun OneAdminBanner(onOpenStaffAccounts: () -> Unit) {
    ElevatedCard(
        colors = CardDefaults.elevatedCardColors(
            containerColor = MaterialTheme.colorScheme.errorContainer,
            contentColor = MaterialTheme.colorScheme.onErrorContainer
        ),
        modifier = Modifier
            .fillMaxWidth()
            .padding(16.dp)
    ) {
        Column(
            modifier = Modifier.padding(start = 16.dp, top = 16.dp, end = 8.dp, bottom = 4.dp),
            verticalArrangement = Arrangement.spacedBy(4.dp)
        ) {
            Text(stringResource(R.string.one_admin_title), style = MaterialTheme.typography.titleSmall)
            Text(stringResource(R.string.second_admin_suggestion), style = MaterialTheme.typography.bodySmall)
            TextButton(onClick = onOpenStaffAccounts) { Text(stringResource(R.string.one_admin_action)) }
        }
    }
}
