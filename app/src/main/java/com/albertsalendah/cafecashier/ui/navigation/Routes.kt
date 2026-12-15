package com.albertsalendah.cafecashier.ui.navigation

import androidx.navigation3.runtime.NavKey
import kotlinx.serialization.Serializable

// Back-stack keys. Each must be @Serializable and a NavKey so the stack survives process death.
// The app's home: the bottom bar with the Order, Bills, Cash, Sales and Menu tabs.
@Serializable
data object Home : NavKey

@Serializable
data object Cart : NavKey

@Serializable
data object Checkout : NavKey

@Serializable
data object CategoryList : NavKey

@Serializable
data object ProductList : NavKey

@Serializable
data object AddOnList : NavKey

@Serializable
data object OrderDiscountList : NavKey

@Serializable
data object ExpenseCategoryList : NavKey

@Serializable
data object Settings : NavKey

@Serializable
data object Reports : NavKey

@Serializable
data object BackupRestore : NavKey

@Serializable
data object StaffAccounts : NavKey

// Admin only: the change log and what waits for a review (N3).
@Serializable
data object AuditLog : NavKey

// Closing the open book: bills to carry over or cancel, then "Review and close" (Phase 4a-2).
@Serializable
data object CloseBook : NavKey

// One person's access page; userId == null means "add a person".
@Serializable
data class UserAccess(val userId: Long? = null) : NavKey

// One sale of the history, in full (and where an Admin can void a paid sale).
@Serializable
data class SaleDetail(val saleId: Long) : NavKey

// productId == null means "new product"; categoryId preselects the category for a new product.
@Serializable
data class ProductEdit(val productId: Long? = null, val categoryId: Long? = null) : NavKey

// Admin only: closed books by year and month, and one book's frozen closing report (Phase 6b).
@Serializable
data object Books : NavKey

@Serializable
data class BookReport(val bookId: Long) : NavKey
