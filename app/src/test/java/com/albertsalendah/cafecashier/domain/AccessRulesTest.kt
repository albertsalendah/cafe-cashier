package com.albertsalendah.cafecashier.domain

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class AccessRulesTest {

    private val owner = UserSummary(1, "Richard", UserRole.ADMIN, active = true)
    private val anna = UserSummary(2, "Anna", UserRole.STAFF, active = true)
    private val gone = UserSummary(3, "Budi", UserRole.STAFF, active = false)
    private val users = listOf(owner, anna, gone)

    // ---- resolveAccess ----

    @Test
    fun noUsersMeansFirstRun() {
        assertEquals(Access.FirstRun, resolveAccess(emptyList(), signedInId = null, setupHold = false))
        assertEquals(Access.FirstRun, resolveAccess(emptyList(), signedInId = 1, setupHold = false))
    }

    @Test
    fun withoutASessionTheAppIsLocked() {
        assertEquals(Access.Locked, resolveAccess(users, signedInId = null, setupHold = false))
    }

    @Test
    fun aSignedInActiveUserGetsTheirOwnSummary() {
        assertEquals(Access.SignedIn(anna), resolveAccess(users, 2, false))
        assertEquals(Access.SignedIn(owner), resolveAccess(users, 1, false))
    }

    @Test
    fun aDeactivatedOrUnknownUserIsLockedOut() {
        assertEquals(Access.Locked, resolveAccess(users, 3, false))
        assertEquals(Access.Locked, resolveAccess(users, 99, false))
    }

    @Test
    fun aRoleOrSwitchChangeAppliesAtOnce() {
        val demoted = owner.copy(role = UserRole.STAFF)
        assertEquals(UserRole.STAFF, (resolveAccess(listOf(demoted, anna), 1, false) as Access.SignedIn).user.role)
        val trusted = anna.copy(permissions = StaffPermissions(canCloseBook = true))
        val user = (resolveAccess(listOf(owner, trusted), 2, false) as Access.SignedIn).user
        assertTrue(canAccess(user, AppArea.CLOSE_BOOK))
    }

    @Test
    fun theSetupHoldKeepsTheFirstRunScreenUntilReleased() {
        assertEquals(Access.FirstRun, resolveAccess(listOf(owner), signedInId = null, setupHold = true))
        assertEquals(Access.FirstRun, resolveAccess(listOf(owner), signedInId = 1, setupHold = true))
        assertEquals(Access.SignedIn(owner), resolveAccess(listOf(owner), signedInId = 1, setupHold = false))
    }

    // ---- canAccess ----

    @Test
    fun anActiveAdminMayDoEverything() {
        AppArea.entries.forEach { assertTrue("$it", canAccess(owner, it)) }
    }

    @Test
    fun staffWithDefaultSwitchesGetTierOneAndOpeningTheBook() {
        val allowed = AppArea.entries.filter { canAccess(anna, it) }.toSet()
        assertEquals(
            setOf(AppArea.ORDER, AppArea.BILLS, AppArea.CANCEL_BILL, AppArea.SALES, AppArea.OPEN_BOOK),
            allowed
        )
    }

    @Test
    fun staffNeverGetTierThree() {
        val everything = anna.copy(
            permissions = StaffPermissions(
                canOpenBook = true, canAddExpense = true, canApplyDiscount = true, canCloseBook = true
            )
        )
        listOf(
            AppArea.SALES_HISTORY, AppArea.CASH, AppArea.VOID_SALE, AppArea.REPORTS, AppArea.MENU,
            AppArea.SETTINGS, AppArea.BACKUP, AppArea.USERS
        ).forEach { assertFalse("$it", canAccess(everything, it)) }
        listOf(AppArea.OPEN_BOOK, AppArea.ADD_EXPENSE, AppArea.APPLY_DISCOUNT, AppArea.CLOSE_BOOK)
            .forEach { assertTrue("$it", canAccess(everything, it)) }
    }

    @Test
    fun aDeactivatedPersonMayDoNothing() {
        AppArea.entries.forEach { assertFalse("$it", canAccess(gone, it)) }
        AppArea.entries.forEach { assertFalse("$it", canAccess(owner.copy(active = false), it)) }
    }

    // ---- maxDiscountPercent ----

    @Test
    fun theDiscountCapFollowsRoleSwitchAndCap() {
        assertEquals(100, maxDiscountPercent(owner))
        assertNull(maxDiscountPercent(anna))   // switch off
        val capped = anna.copy(permissions = StaffPermissions(canApplyDiscount = true, discountCapPercent = 20))
        assertEquals(20, maxDiscountPercent(capped))
        val noLimit = anna.copy(permissions = StaffPermissions(canApplyDiscount = true, discountCapPercent = null))
        assertEquals(100, maxDiscountPercent(noLimit))
        assertNull(maxDiscountPercent(capped.copy(active = false)))
    }

    @Test
    fun theSameCartIsKeptOnlyForThePersonWhoLocked() {
        assertFalse(shouldClearDraft(lastUserId = null, newUserId = 2))   // first sign-in
        assertFalse(shouldClearDraft(lastUserId = 2, newUserId = 2))      // same person back
        assertTrue(shouldClearDraft(lastUserId = 2, newUserId = 1))       // someone else
    }
}
