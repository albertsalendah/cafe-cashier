package com.albertsalendah.cafecashier.data.db

import androidx.room.Database
import androidx.room.RoomDatabase

@Database(
    entities = [
        Category::class,
        Product::class,
        AddOnOption::class,
        OrderDiscount::class,
        Settings::class,
        Sale::class,
        SaleItem::class,
        ExpenseCategory::class,
        Expense::class,
        AppUser::class,
        // Schema v3 (findings §8 + design delta), all in one change. There is no 2 -> 3 migration: no real
        // data exists yet (H6), so test phones are cleared or reinstalled instead.
        SaleItemOption::class,
        BillCounter::class,
        Book::class,
        CountRecord::class,
        CashMovement::class,
        CorrectionEntry::class,
        Refund::class,
        AuditEntry::class,
        SavedCart::class,
        SavedCartLine::class
    ],
    version = 3,
    exportSchema = true
)
abstract class AppDatabase : RoomDatabase() {
    abstract fun categoryDao(): CategoryDao
    abstract fun productDao(): ProductDao
    abstract fun addOnOptionDao(): AddOnOptionDao
    abstract fun orderDiscountDao(): OrderDiscountDao
    abstract fun settingsDao(): SettingsDao
    abstract fun saleDao(): SaleDao
    abstract fun saleItemDao(): SaleItemDao
    abstract fun saleItemOptionDao(): SaleItemOptionDao
    abstract fun saleWriteDao(): SaleWriteDao
    abstract fun cashDao(): CashDao
    abstract fun expenseCategoryDao(): ExpenseCategoryDao
    abstract fun appUserDao(): AppUserDao
    abstract fun accountsDao(): AccountsDao
    abstract fun auditDao(): AuditDao
    abstract fun auditedWriteDao(): AuditedWriteDao
    abstract fun bookDao(): BookDao
    abstract fun refundDao(): RefundDao
    abstract fun reportDao(): ReportDao
    abstract fun savedCartDao(): SavedCartDao
}
