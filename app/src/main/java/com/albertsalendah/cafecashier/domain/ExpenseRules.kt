package com.albertsalendah.cafecashier.domain

import com.albertsalendah.cafecashier.data.db.ExpensePool

// Who may save which expense (findings §2, Q28) and when the drawer goes below zero (Q19). Pure, so it is
// unit-tested on the JVM.

enum class ExpenseRefusal {
    NOT_ALLOWED,                // no expense switch
    OPERATIONAL_ADMIN_ONLY,     // staff add drawer expenses only
    OVER_EACH_CAP,              // this one expense is above the person's limit
    OVER_BOOK_CAP               // it would take the person's total in this book above the limit
}

/**
 * Null when [user] may save an expense of [total] in [pool]. [spentInBook] is what this person already
 * spent from the drawer in the open book (cancelled expenses left out, so cancelling gives room back).
 * An Admin is never limited; a null cap is "No limit". A cap is never overshot.
 */
fun expenseRefusal(user: UserSummary, pool: ExpensePool, total: Long, spentInBook: Long): ExpenseRefusal? {
    if (!canAccess(user, AppArea.ADD_EXPENSE)) return ExpenseRefusal.NOT_ALLOWED
    if (user.role == UserRole.ADMIN) return null
    if (pool != ExpensePool.DAILY_CASH) return ExpenseRefusal.OPERATIONAL_ADMIN_ONLY
    val each = user.permissions.expenseCapEach
    if (each != null && total > each) return ExpenseRefusal.OVER_EACH_CAP
    val perBook = user.permissions.expenseCapPerBook
    if (perBook != null && total > perBook - spentInBook) return ExpenseRefusal.OVER_BOOK_CAP
    return null
}

/** Whether saving this expense leaves the expected drawer cash below zero. Operational never touches it. */
fun takesDrawerBelowZero(expectedCash: Long, pool: ExpensePool, total: Long): Boolean =
    pool == ExpensePool.DAILY_CASH && expectedCash - total < 0
