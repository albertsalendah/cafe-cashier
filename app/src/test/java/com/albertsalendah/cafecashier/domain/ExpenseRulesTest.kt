package com.albertsalendah.cafecashier.domain

import com.albertsalendah.cafecashier.data.db.ExpensePool
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class ExpenseRulesTest {

    private val admin = UserSummary(1, "Ana", UserRole.ADMIN, true, StaffPermissions())

    private fun staff(each: Long? = 50_000, perBook: Long? = 100_000, switchOn: Boolean = true) = UserSummary(
        2, "Sari", UserRole.STAFF, true,
        StaffPermissions(canAddExpense = switchOn, expenseCapEach = each, expenseCapPerBook = perBook)
    )

    @Test
    fun anAdminIsNeverLimited() {
        assertNull(expenseRefusal(admin, ExpensePool.OPERATIONAL, 9_999_999, 9_999_999))
    }

    @Test
    fun staffNeedTheSwitchAndMayOnlyUseTheDrawer() {
        assertEquals(
            ExpenseRefusal.NOT_ALLOWED,
            expenseRefusal(staff(switchOn = false), ExpensePool.DAILY_CASH, 1_000, 0)
        )
        assertEquals(
            ExpenseRefusal.OPERATIONAL_ADMIN_ONLY,
            expenseRefusal(staff(), ExpensePool.OPERATIONAL, 1_000, 0)
        )
    }

    @Test
    fun theCapsAreReachedButNeverPassed() {
        assertNull(expenseRefusal(staff(), ExpensePool.DAILY_CASH, 50_000, 50_000))
        assertEquals(ExpenseRefusal.OVER_EACH_CAP, expenseRefusal(staff(), ExpensePool.DAILY_CASH, 50_001, 0))
        assertEquals(ExpenseRefusal.OVER_BOOK_CAP, expenseRefusal(staff(), ExpensePool.DAILY_CASH, 50_000, 50_001))
    }

    @Test
    fun noLimitMeansNoLimit() {
        assertNull(expenseRefusal(staff(each = null, perBook = null), ExpensePool.DAILY_CASH, 9_999_999, 9_999_999))
        assertNull(expenseRefusal(staff(perBook = null), ExpensePool.DAILY_CASH, 50_000, 9_999_999))
    }

    @Test
    fun onlyADrawerExpenseCanTakeTheDrawerBelowZero() {
        assertFalse(takesDrawerBelowZero(10_000, ExpensePool.DAILY_CASH, 10_000))
        assertTrue(takesDrawerBelowZero(10_000, ExpensePool.DAILY_CASH, 10_001))
        assertTrue(takesDrawerBelowZero(-1, ExpensePool.DAILY_CASH, 1))
        assertFalse(takesDrawerBelowZero(0, ExpensePool.OPERATIONAL, 10_000))
    }

    @Test
    fun theCashTabShowsForAnAdminAndForStaffWithTheSwitch() {
        assertTrue(canSeeCashTab(admin))
        assertTrue(canSeeCashTab(staff()))
        assertFalse(canSeeCashTab(staff(switchOn = false)))
        assertFalse(canSeeCashTab(staff().copy(active = false)))
    }
}
