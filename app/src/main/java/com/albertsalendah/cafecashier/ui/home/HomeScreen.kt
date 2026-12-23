package com.albertsalendah.cafecashier.ui.home

import androidx.annotation.StringRes
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.statusBars
import androidx.compose.foundation.layout.windowInsetsPadding
import androidx.compose.foundation.layout.consumeWindowInsets
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.List
import androidx.compose.material.icons.filled.Lock
import androidx.compose.material.icons.filled.Menu
import androidx.compose.material.icons.filled.ShoppingCart
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.NavigationBar
import androidx.compose.material3.Badge
import androidx.compose.material3.BadgedBox
import androidx.compose.material3.NavigationBarItem
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.viewmodel.compose.viewModel
import com.albertsalendah.cafecashier.CafeCashierApp
import com.albertsalendah.cafecashier.R
import com.albertsalendah.cafecashier.domain.AppArea
import com.albertsalendah.cafecashier.domain.UserRole
import com.albertsalendah.cafecashier.domain.UserSummary
import com.albertsalendah.cafecashier.domain.canAccess
import com.albertsalendah.cafecashier.domain.canSeeCashTab
import com.albertsalendah.cafecashier.ui.appViewModelFactory
import com.albertsalendah.cafecashier.ui.backup.BackupBanner
import com.albertsalendah.cafecashier.ui.backup.RecoveryCodeBanner
import com.albertsalendah.cafecashier.ui.backup.RestoredBanner
import com.albertsalendah.cafecashier.ui.backup.rememberBackupBannerState
import com.albertsalendah.cafecashier.ui.bills.BillsScreen
import com.albertsalendah.cafecashier.ui.book.BookBanner
import com.albertsalendah.cafecashier.ui.book.BookState
import com.albertsalendah.cafecashier.ui.book.BookViewModel
import com.albertsalendah.cafecashier.ui.book.LockCartDialog
import com.albertsalendah.cafecashier.ui.book.LockCartViewModel
import com.albertsalendah.cafecashier.ui.book.LockHandoverDialog
import com.albertsalendah.cafecashier.ui.book.LockHandoverViewModel
import com.albertsalendah.cafecashier.ui.cash.CashScreen
import com.albertsalendah.cafecashier.ui.menu.MenuHomeScreen
import com.albertsalendah.cafecashier.ui.menu.MenuHomeViewModel
import com.albertsalendah.cafecashier.ui.order.OrderScreen
import com.albertsalendah.cafecashier.ui.sales.SalesScreen

// The Cash and Sales tabs' icons are the text "Rp" and "Σ": the app only has the core Material icon set,
// which has no money or sum icon.
// Each tab belongs to an area; a tab shows only if the signed-in person may open it
// (staff: Order, Bills, a today-only Sales view and, with the expense switch, a limited Cash tab;
// Admin: all).
private enum class HomeTab(
    val area: AppArea,
    @StringRes val label: Int,
    val icon: @Composable () -> Unit
) {
    ORDER(AppArea.ORDER, R.string.tab_order, { Icon(Icons.Filled.ShoppingCart, contentDescription = null) }),
    BILLS(AppArea.BILLS, R.string.tab_bills, { Icon(Icons.AutoMirrored.Filled.List, contentDescription = null) }),
    CASH(AppArea.CASH, R.string.tab_cash, { Text("Rp", fontWeight = FontWeight.Bold) }),
    SALES(AppArea.SALES, R.string.tab_sales, { Text("Σ", fontWeight = FontWeight.Bold) }),
    MENU(AppArea.MENU, R.string.tab_menu, { Icon(Icons.Filled.Menu, contentDescription = null) })
}

// The app's home: a bottom bar with Order, Bills, Cash, Sales and Menu. Every other screen (cart, categories,
// product form...) is pushed on top of it and covers the bar. The ViewModels belong to this
// back-stack entry, so switching tabs keeps each tab's state.
// A strip above the bar shows who is signed in and the Lock button.
@Composable
fun HomeScreen(
    currentUser: UserSummary,
    onLock: () -> Unit,
    onOpenCart: () -> Unit,
    onOpenExpenseCategories: () -> Unit,
    onOpenSale: (Long) -> Unit,
    onOpenReports: () -> Unit,
    onOpenCategories: () -> Unit,
    onOpenProducts: () -> Unit,
    onOpenAddOns: () -> Unit,
    onOpenOrderDiscounts: () -> Unit,
    onOpenSettings: () -> Unit,
    onOpenBackup: () -> Unit,
    onOpenStaffAccounts: () -> Unit,
    onOpenAuditLog: () -> Unit,
    onCloseBook: () -> Unit
) {
    // The Cash tab also shows, in a limited form, for staff with the expense switch.
    val tabs = HomeTab.entries.filter {
        if (it == HomeTab.CASH) canSeeCashTab(currentUser) else canAccess(currentUser, it.area)
    }
    var selected by rememberSaveable { mutableStateOf(HomeTab.ORDER) }
    // The saved tab may belong to someone with more rights (or after a role change): never show it then.
    val tab = if (selected in tabs) selected else tabs.firstOrNull() ?: HomeTab.ORDER

    // The forgotten-close banner (findings §4): an open book from an earlier day, shown on every tab.
    val bookViewModel = viewModel<BookViewModel>(factory = appViewModelFactory())
    val bookState by bookViewModel.state.collectAsStateWithLifecycle()
    val bookAge by bookViewModel.ageDays.collectAsStateWithLifecycle()
    val canClose by bookViewModel.canClose.collectAsStateWithLifecycle()
    val staleBook = (bookState as? BookState.Open)?.book?.takeIf { bookAge >= 1 }

    // The "restored from backup" notice (Phase 5b): shown until somebody dismisses it.
    val restoreNotice = (LocalContext.current.applicationContext as CafeCashierApp).restoreNotice
    val restoredAt by restoreNotice.backupAt.collectAsStateWithLifecycle()

    // The Admin's backup banner (Phase 5c): a failed automatic backup, or no backup for over a day.
    val backupBanner = rememberBackupBannerState(isAdmin = currentUser.role == UserRole.ADMIN)
    // The Admin is reminded while the recovery code of this phone was never saved (G1.6).
    val recoveryReminder = (LocalContext.current.applicationContext as CafeCashierApp).recoveryReminder
    val recoveryPendingFlag by recoveryReminder.pending.collectAsStateWithLifecycle()
    val recoveryPending = recoveryPendingFlag && currentUser.role == UserRole.ADMIN

    // The Admin's attention numbers for the Menu tab: how many Admins, and changes waiting for a review (G2.7).
    val menuHome = viewModel<MenuHomeViewModel>(factory = appViewModelFactory())
    val adminCount by menuHome.adminCount.collectAsStateWithLifecycle()
    val waitingChanges by menuHome.waiting.collectAsStateWithLifecycle()

    // The Lock button first offers the outgoing cashier's drawer count when it applies (findings N5).
    val lockHandover = viewModel<LockHandoverViewModel>(factory = appViewModelFactory())
    if (lockHandover.offering) LockHandoverDialog(lockHandover)

    // Before that, a cart with unsaved items asks what to do with it (H5).
    val lockCart = viewModel<LockCartViewModel>(factory = appViewModelFactory())
    if (lockCart.offering) LockCartDialog(lockCart)

    Scaffold(
        bottomBar = {
            Column {
                SessionStrip(currentUser) { lockCart.request { lockHandover.requestLock(onLock) } }
                NavigationBar {
                    tabs.forEach { entry ->
                        NavigationBarItem(
                            selected = tab == entry,
                            onClick = { selected = entry },
                            icon = {
                                // A dot with the number of changes waiting for review sits on the Menu tab (G2.7).
                                if (entry == HomeTab.MENU && waitingChanges > 0) {
                                    BadgedBox(badge = { Badge { Text(waitingChanges.toString()) } }) { entry.icon() }
                                } else {
                                    entry.icon()
                                }
                            },
                            label = { Text(stringResource(entry.label)) }
                        )
                    }
                }
            }
        }
    ) { innerPadding ->
        // The tabs have their own Scaffold and top bar; tell them the insets are already handled here.
        Column(modifier = Modifier.padding(innerPadding).consumeWindowInsets(innerPadding)) {
            // The first banner on screen sits under the status bar, so what is below must not pad for it again.
            val restoreAt = restoredAt
            val statusBarPadding = Modifier.windowInsetsPadding(WindowInsets.statusBars)
            if (restoreAt != null) {
                RestoredBanner(
                    backupAtMillis = restoreAt,
                    onDismiss = restoreNotice::dismiss,
                    modifier = statusBarPadding
                )
            }
            if (backupBanner != null) {
                BackupBanner(
                    state = backupBanner,
                    onOpenBackup = onOpenBackup,
                    modifier = if (restoreAt == null) statusBarPadding else Modifier
                )
            }
            if (recoveryPending) {
                RecoveryCodeBanner(
                    onOpen = onOpenStaffAccounts,
                    modifier = if (restoreAt == null && backupBanner == null) statusBarPadding else Modifier
                )
            }
            if (staleBook != null) {
                BookBanner(
                    book = staleBook,
                    ageDays = bookAge,
                    canClose = canClose,
                    onClose = onCloseBook,
                    modifier = if (restoreAt == null && backupBanner == null && !recoveryPending) statusBarPadding else Modifier
                )
            }
            Box(
                modifier = Modifier
                    .weight(1f)
                    .let {
                        if (staleBook != null || restoreAt != null || backupBanner != null || recoveryPending) {
                            it.consumeWindowInsets(WindowInsets.statusBars)
                        } else {
                            it
                        }
                    }
            ) {
            when (tab) {
                HomeTab.ORDER -> OrderScreen(onOpenCart = onOpenCart)
                HomeTab.BILLS -> BillsScreen(onOpenCart = onOpenCart)
                HomeTab.CASH -> CashScreen(
                    adminView = canAccess(currentUser, AppArea.CASH),
                    onOpenExpenseCategories = onOpenExpenseCategories
                )
                HomeTab.SALES -> SalesScreen(
                    onOpenSale = onOpenSale,
                    onOpenReports = onOpenReports,
                    fullHistory = canAccess(currentUser, AppArea.SALES_HISTORY),
                    onCloseBook = onCloseBook
                )
                HomeTab.MENU -> MenuHomeScreen(
                    onOpenCategories = onOpenCategories,
                    onOpenProducts = onOpenProducts,
                    onOpenAddOns = onOpenAddOns,
                    onOpenOrderDiscounts = onOpenOrderDiscounts,
                    onOpenSettings = onOpenSettings,
                    onOpenBackup = onOpenBackup,
                    onOpenStaffAccounts = onOpenStaffAccounts,
                    onOpenAuditLog = onOpenAuditLog,
                    onOpenTodaysBook = { selected = HomeTab.SALES },
                    adminCount = adminCount,
                    waiting = waitingChanges
                )
            }
            }
        }
    }
}

// Who is signed in, and the Lock button. Lives above the navigation bar so every tab shows it.
@Composable
private fun SessionStrip(user: UserSummary, onLock: () -> Unit) {
    val role = stringResource(if (user.role == UserRole.ADMIN) R.string.user_role_admin else R.string.user_role_staff)
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .background(MaterialTheme.colorScheme.surfaceContainer)
            .padding(start = 16.dp, end = 4.dp),
        verticalAlignment = Alignment.CenterVertically
    ) {
        Text(
            text = stringResource(R.string.session_user_line, user.name, role),
            style = MaterialTheme.typography.bodyMedium,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis,
            modifier = Modifier.weight(1f)
        )
        TextButton(onClick = onLock) {
            Icon(Icons.Filled.Lock, contentDescription = null, modifier = Modifier.size(18.dp))
            Spacer(Modifier.width(6.dp))
            Text(stringResource(R.string.lock_button))
        }
    }
}
