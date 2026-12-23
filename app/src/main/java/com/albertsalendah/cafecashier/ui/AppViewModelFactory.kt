package com.albertsalendah.cafecashier.ui

import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.platform.LocalContext
import androidx.lifecycle.ViewModel
import androidx.lifecycle.ViewModelProvider
import com.albertsalendah.cafecashier.CafeCashierApp
import com.albertsalendah.cafecashier.ui.backup.BackupViewModel
import com.albertsalendah.cafecashier.ui.bills.BillsViewModel
import com.albertsalendah.cafecashier.ui.book.BookViewModel
import com.albertsalendah.cafecashier.ui.book.CloseBookViewModel
import com.albertsalendah.cafecashier.ui.book.LockCartViewModel
import com.albertsalendah.cafecashier.ui.book.LockHandoverViewModel
import com.albertsalendah.cafecashier.ui.cash.CashViewModel
import com.albertsalendah.cafecashier.ui.cash.category.ExpenseCategoryListViewModel
import com.albertsalendah.cafecashier.ui.lock.LockViewModel
import com.albertsalendah.cafecashier.ui.menu.MenuHomeViewModel
import com.albertsalendah.cafecashier.ui.menu.addon.AddOnListViewModel
import com.albertsalendah.cafecashier.ui.menu.category.CategoryListViewModel
import com.albertsalendah.cafecashier.ui.menu.discount.OrderDiscountListViewModel
import com.albertsalendah.cafecashier.ui.menu.product.ProductListViewModel
import com.albertsalendah.cafecashier.ui.order.CartViewModel
import com.albertsalendah.cafecashier.ui.order.CheckoutViewModel
import com.albertsalendah.cafecashier.ui.order.OrderViewModel
import com.albertsalendah.cafecashier.ui.book.BooksViewModel
import com.albertsalendah.cafecashier.ui.reports.ReportsViewModel
import com.albertsalendah.cafecashier.ui.sales.SalesViewModel
import com.albertsalendah.cafecashier.ui.session.FirstRunViewModel
import com.albertsalendah.cafecashier.ui.settings.SettingsViewModel
import com.albertsalendah.cafecashier.ui.users.StaffAccountsViewModel

// Manual dependency wiring (no Hilt): every ViewModel is built from the app's single database.
// Add one branch per new ViewModel that needs no screen arguments. A ViewModel that needs an
// argument (like ProductEditViewModel, which needs the product id) is built with its own
// viewModelFactory { initializer { ... } } inside its screen instead. View models that record or check
// who is doing something get app.session and ask it at the moment of the action.
class AppViewModelFactory(private val app: CafeCashierApp) : ViewModelProvider.Factory {

    @Suppress("UNCHECKED_CAST")
    override fun <T : ViewModel> create(modelClass: Class<T>): T = when {
        modelClass.isAssignableFrom(MenuHomeViewModel::class.java) ->
            MenuHomeViewModel(app.database.appUserDao(), app.database.auditDao()) as T

        modelClass.isAssignableFrom(CategoryListViewModel::class.java) ->
            CategoryListViewModel(
                app.database.categoryDao(), app.database.productDao(), app.session, app.database.auditedWriteDao()
            ) as T

        modelClass.isAssignableFrom(ProductListViewModel::class.java) ->
            ProductListViewModel(
                app.database.categoryDao(), app.database.productDao(), app.businessClock, app.session,
                app.database.auditedWriteDao()
            ) as T

        modelClass.isAssignableFrom(AddOnListViewModel::class.java) ->
            AddOnListViewModel(
                app.database.categoryDao(), app.database.addOnOptionDao(), app.session, app.database.auditedWriteDao()
            ) as T

        modelClass.isAssignableFrom(OrderDiscountListViewModel::class.java) ->
            OrderDiscountListViewModel(
                app.database.orderDiscountDao(),
                app.database.auditedWriteDao(),
                app.session,
                app.businessClock
            ) as T

        modelClass.isAssignableFrom(OrderViewModel::class.java) ->
            OrderViewModel(
                app.database.categoryDao(),
                app.database.productDao(),
                app.database.settingsDao(),
                app.orderDraftHolder,
                app.businessClock
            ) as T

        modelClass.isAssignableFrom(CartViewModel::class.java) ->
            CartViewModel(
                app.database.settingsDao(),
                app.database.addOnOptionDao(),
                app.database.saleWriteDao(),
                app.orderDraftHolder,
                app.businessClock,
                app.session
            ) as T

        modelClass.isAssignableFrom(CheckoutViewModel::class.java) ->
            CheckoutViewModel(
                app.database.settingsDao(),
                app.database.orderDiscountDao(),
                app.database.bookDao(),
                app.database.saleWriteDao(),
                app.orderDraftHolder,
                app.businessClock,
                app.session
            ) as T

        modelClass.isAssignableFrom(BillsViewModel::class.java) ->
            BillsViewModel(
                app.database.saleDao(),
                app.database.saleWriteDao(),
                app.database.productDao(),
                app.database.bookDao(),
                app.orderDraftHolder,
                app.database.savedCartDao(),
                app.database.appUserDao(),
                app.database.settingsDao(),
                app.session,
                app.waitingCartService
            ) as T

        modelClass.isAssignableFrom(CashViewModel::class.java) ->
            CashViewModel(
                app.database.cashDao(),
                app.database.expenseCategoryDao(),
                app.database.bookDao(),
                app.database.refundDao(),
                app.imageStore,
                app.businessClock,
                app.session
            ) as T

        modelClass.isAssignableFrom(CloseBookViewModel::class.java) ->
            CloseBookViewModel(
                app.database.bookDao(), app.session, app.businessClock, app.waitingCartService, app.backupManager
            ) as T

        modelClass.isAssignableFrom(BookViewModel::class.java) ->
            BookViewModel(app.database.bookDao(), app.session, app.businessClock) as T

        modelClass.isAssignableFrom(ExpenseCategoryListViewModel::class.java) ->
            ExpenseCategoryListViewModel(app.database.expenseCategoryDao()) as T

        modelClass.isAssignableFrom(SalesViewModel::class.java) ->
            SalesViewModel(app.database.saleDao(), app.database.bookDao(), app.businessClock) as T

        modelClass.isAssignableFrom(ReportsViewModel::class.java) ->
            ReportsViewModel(
                app.database.reportDao(),
                app.database.settingsDao(),
                app.businessClock,
                app.reportDisplay,
                app.session
            ) as T

        modelClass.isAssignableFrom(BooksViewModel::class.java) ->
            BooksViewModel(
                app.database.bookDao(), app.database.reportDao(), app.businessClock,
                app.database.settingsDao(), app.session
            ) as T

        modelClass.isAssignableFrom(SettingsViewModel::class.java) ->
            SettingsViewModel(
                app.database.settingsDao(),
                app.imageStore,
                app.database.auditedWriteDao(),
                app.session,
                app.database.saleDao()
            ) as T

        modelClass.isAssignableFrom(BackupViewModel::class.java) ->
            BackupViewModel(app.backupManager, app.session) as T

        modelClass.isAssignableFrom(StaffAccountsViewModel::class.java) ->
            StaffAccountsViewModel(
                app.database.settingsDao(),
                app.database.appUserDao(),
                app.database.auditedWriteDao(),
                app.session,
                app.recoveryReminder
            ) as T

        modelClass.isAssignableFrom(FirstRunViewModel::class.java) ->
            FirstRunViewModel(app.database.accountsDao(), app.session, app.lastUserStore, app.recoveryReminder) as T

        modelClass.isAssignableFrom(LockCartViewModel::class.java) ->
            LockCartViewModel(app.orderDraftHolder, app.session, app.billSaver, app.waitingCartService) as T

        modelClass.isAssignableFrom(LockHandoverViewModel::class.java) ->
            LockHandoverViewModel(app.database.bookDao(), app.session, app.businessClock) as T

        modelClass.isAssignableFrom(LockViewModel::class.java) ->
            LockViewModel(
                app.database.settingsDao(),
                app.database.appUserDao(),
                app.session,
                app.pinAttempts,
                app.lastUserStore,
                app.database.auditedWriteDao()
            ) as T

        else -> throw IllegalArgumentException("Unknown ViewModel: ${modelClass.name}")
    }
}

// Usage inside a screen: viewModel<SomeViewModel>(factory = appViewModelFactory())
@Composable
fun appViewModelFactory(): AppViewModelFactory {
    val app = LocalContext.current.applicationContext as CafeCashierApp
    return remember(app) { AppViewModelFactory(app) }
}
