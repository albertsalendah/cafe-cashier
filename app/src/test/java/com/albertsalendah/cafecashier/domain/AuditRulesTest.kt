package com.albertsalendah.cafecashier.domain

import com.albertsalendah.cafecashier.data.db.AppUser
import com.albertsalendah.cafecashier.data.db.OrderType
import com.albertsalendah.cafecashier.data.db.ReviewStatus
import com.albertsalendah.cafecashier.data.db.Sale
import com.albertsalendah.cafecashier.data.db.SaleStatus
import com.albertsalendah.cafecashier.data.db.Settings
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class AuditRulesTest {

    private val admin = AuditWho(1, "Richard", UserRole.ADMIN)
    private val staff = AuditWho(2, "Sari", UserRole.STAFF)

    private fun user(p: StaffPermissions = StaffPermissions(), role: UserRole = UserRole.STAFF) = AppUser(
        id = 2, name = "Sari", role = role, pinHash = "h", pinSalt = "s", createdAt = 1,
        canOpenBook = p.canOpenBook, canAddExpense = p.canAddExpense, expenseCapEach = p.expenseCapEach,
        expenseCapPerBook = p.expenseCapPerBook, canApplyDiscount = p.canApplyDiscount,
        discountCapPercent = p.discountCapPercent, discountCapPerBook = p.discountCapPerBook,
        canCloseBook = p.canCloseBook
    )

    // ---- status ----

    @Test
    fun aStaffChangeWaitsForReviewAndAnAdminChangeDoesNot() {
        assertEquals(ReviewStatus.PENDING, auditEntry(1, staff, AuditAction.BILL_CANCELLED).status)
        assertEquals(ReviewStatus.NONE, auditEntry(1, admin, AuditAction.SALE_VOIDED).status)
        assertEquals(ReviewStatus.NONE, auditEntry(1, null, AuditAction.SETTING_CHANGED).status)
    }

    // ---- switches and caps ----

    @Test
    fun noDifferenceMeansNothingToLog() {
        assertTrue(permissionChanges(StaffPermissions(), StaffPermissions()).isEmpty())
    }

    @Test
    fun turningOnDiscountsLogsTheSwitchAndBothCapsWithTheirOldValuesUnset() {
        val new = StaffPermissions(canApplyDiscount = true, discountCapPercent = 10, discountCapPerBook = 50_000)
        val changes = permissionChanges(StaffPermissions(), new)
        assertEquals(
            listOf(
                FieldChange(AuditField.CAN_APPLY_DISCOUNT, "false", "true"),
                FieldChange(AuditField.DISCOUNT_CAP_PERCENT, AUDIT_NOT_SET, "10"),
                FieldChange(AuditField.DISCOUNT_CAP_PER_BOOK, AUDIT_NOT_SET, "50000")
            ),
            changes
        )
    }

    @Test
    fun aDeliberateNoLimitIsLoggedAsNoLimitNotAsEmpty() {
        val old = StaffPermissions(canAddExpense = true, expenseCapEach = 20_000, expenseCapPerBook = 100_000)
        val new = old.copy(expenseCapPerBook = null)
        assertEquals(
            listOf(FieldChange(AuditField.EXPENSE_CAP_PER_BOOK, "100000", AUDIT_NO_LIMIT)),
            permissionChanges(old, new)
        )
    }

    @Test
    fun turningASwitchOffLogsOnlyTheSwitch() {
        val old = StaffPermissions(canAddExpense = true, expenseCapEach = 20_000, expenseCapPerBook = 100_000)
        val new = StaffPermissions()
        assertEquals(
            listOf(FieldChange(AuditField.CAN_ADD_EXPENSE, "true", "false")),
            permissionChanges(old, new)
        )
    }

    // ---- a person ----

    @Test
    fun changingSwitchesRoleOrActiveStateNeedsANoteButRenamingDoesNot() {
        val old = user()
        val renamed = userChange(old, "Sari W", UserRole.STAFF, StaffPermissions())
        assertNotNull(renamed.renamed)
        assertTrue(!renamed.needsNote)

        val switched = userChange(old, "Sari", UserRole.STAFF, StaffPermissions(canCloseBook = true))
        assertTrue(switched.needsNote)

        val promoted = userChange(old, "Sari", UserRole.ADMIN, StaffPermissions())
        assertEquals(FieldChange(AuditField.ROLE, "STAFF", "ADMIN"), promoted.role)
        assertTrue(promoted.needsNote)

        val deactivated = UserChange(null, null, activeChanged = false, permissions = emptyList())
        assertTrue(deactivated.needsNote)
    }

    @Test
    fun anAdminsSwitchesAreNotComparedBecauseTheyDoNothing() {
        val old = user(role = UserRole.ADMIN)
        val change = userChange(old, "Sari", UserRole.ADMIN, StaffPermissions(canCloseBook = true))
        assertTrue(change.permissions.isEmpty())
        assertTrue(change.isEmpty)
    }

    @Test
    fun theNoteGoesOnEveryRowThatNeedsOneAndEachRowKeepsTheActor() {
        val change = userChange(user(), "Sari", UserRole.STAFF, StaffPermissions(canCloseBook = true))
        val rows = userChangeEntries(5, admin, 2, change, "She closes on Sundays")
        assertEquals(1, rows.size)
        val row = rows.single()
        assertEquals(AuditAction.ACCESS_CHANGED, row.action)
        assertEquals(AuditField.CAN_CLOSE_BOOK, row.field)
        assertEquals("She closes on Sundays", row.note)
        assertEquals(2L, row.targetId)
        assertEquals("Richard", row.actorName)
        assertEquals(ReviewStatus.NONE, row.status)
    }

    @Test
    fun aNewStaffMemberWithDefaultSwitchesNeedsNoNoteAndOneWithMoreAccessDoes() {
        assertTrue(!newUserNeedsNote(UserRole.STAFF, StaffPermissions()))
        assertTrue(newUserNeedsNote(UserRole.STAFF, StaffPermissions(canCloseBook = true)))
        assertTrue(!newUserNeedsNote(UserRole.ADMIN, StaffPermissions(canCloseBook = true)))
    }

    @Test
    fun aNewPersonIsLoggedOnceWithTheirRole() {
        val rows = newUserEntries(5, admin, 9, UserRole.STAFF, StaffPermissions(), null)
        assertEquals(listOf(AuditAction.USER_CREATED), rows.map { it.action })
        assertEquals("STAFF", rows.single().newValue)
    }

    @Test
    fun aPinChangeNeverStoresAPinAndRemembersTheRecoveryCodeRoute() {
        val plain = pinChangedEntry(1, admin, 1)
        val viaCode = pinChangedEntry(1, admin, 1, viaRecoveryCode = true)
        assertNull(plain.newValue)
        assertEquals(AUDIT_VIA_RECOVERY_CODE, viaCode.newValue)
        assertNull(plain.oldValue)
    }

    // ---- settings ----

    @Test
    fun onlyControlledSettingsThatChangedAreLogged() {
        val old = Settings()
        assertTrue(settingsChanges(old, old.copy(storeName = "Other name")).isEmpty())
        val changes = settingsChanges(old, old.copy(taxPercent = 10, newDayHour = 5))
        assertEquals(
            setOf(AuditField.TAX_PERCENT, AuditField.NEW_DAY_HOUR),
            changes.map { it.field }.toSet()
        )
        val tax = changes.first { it.field == AuditField.TAX_PERCENT }
        assertEquals("10", tax.new)
        val rows = settingsEntries(7, admin, changes)
        assertTrue(rows.all { it.action == AuditAction.SETTING_CHANGED && it.status == ReviewStatus.NONE })
    }

    // ---- sales ----

    private fun paidSale(byStaff: Boolean, discount: Long = 5_000, name: String? = "Staff meal") = Sale(
        id = 17, status = SaleStatus.PAID, orderType = OrderType.DINE_IN, createdAt = 1_000, paidAt = 2_000,
        paidById = 2, paidByName = "Sari", orderDiscountPercent = 10, orderDiscountName = name,
        orderDiscountByStaff = byStaff, orderDiscountAmount = discount, total = 45_000
    )

    @Test
    fun aStaffDiscountIsFlaggedAtPaymentWithItsAmountAndName() {
        val e = staffDiscountEntry(paidSale(byStaff = true))!!
        assertEquals(AuditAction.STAFF_DISCOUNT, e.action)
        assertEquals(ReviewStatus.PENDING, e.status)
        assertEquals(17L, e.targetId)
        assertEquals(5_000L, e.amount)
        assertEquals("Staff meal · 10%", e.newValue)
        assertEquals(2_000L, e.at)
        assertEquals("Sari", e.actorName)
    }

    @Test
    fun noEntryWhenTheDiscountIsNotFromStaffOrIsZero() {
        assertNull(staffDiscountEntry(paidSale(byStaff = false)))
        assertNull(staffDiscountEntry(paidSale(byStaff = true, discount = 0)))
        assertEquals("10%", staffDiscountEntry(paidSale(byStaff = true, name = " "))!!.newValue)
    }

    @Test
    fun aVoidCarriesTheSaleTotalAndTheReason() {
        val e = saleVoidedEntry(9, admin, paidSale(byStaff = false), "wrong order")
        assertEquals(AuditAction.SALE_VOIDED, e.action)
        assertEquals(45_000L, e.amount)
        assertEquals("wrong order", e.note)
        assertEquals(ReviewStatus.NONE, e.status)
    }

    @Test
    fun aStaffCancelWaitsForReviewButAnAdminCancelDoesNot() {
        val sale = paidSale(byStaff = false)
        assertEquals(ReviewStatus.PENDING, billCancelledEntry(9, staff, sale, "left").status)
        assertEquals(ReviewStatus.NONE, billCancelledEntry(9, admin, sale, "left").status)
    }

    @Test
    fun theFirstAdminIsLoggedAsAnAdminAction() {
        val e = firstAdminEntry(3, 1, "Richard")
        assertEquals(AuditAction.FIRST_ADMIN_CREATED, e.action)
        assertEquals(ReviewStatus.NONE, e.status)
        assertEquals(1L, e.targetId)
    }

    // ---- review ----

    @Test
    fun approvingNeedsNoReasonButRejectingDoes() {
        assertNull(checkReview(approve = true, note = "", reviewerIsAdmin = true))
        assertEquals(ReviewError.NOTE_REQUIRED, checkReview(approve = false, note = "   ", reviewerIsAdmin = true))
        assertNull(checkReview(approve = false, note = "no receipt", reviewerIsAdmin = true))
    }

    @Test
    fun onlyAnAdminReviews() {
        assertEquals(ReviewError.NOT_ADMIN, checkReview(approve = true, note = "", reviewerIsAdmin = false))
        assertEquals(ReviewError.NOT_ADMIN, checkReview(approve = false, note = "x", reviewerIsAdmin = false))
    }

    // ---- small helpers ----

    @Test
    fun aNoteIsTrimmedCollapsedAndShortened() {
        assertNull(cleanAuditNote("   "))
        assertEquals("a b", cleanAuditNote("  a \n  b "))
        assertEquals(MAX_AUDIT_NOTE_LENGTH, cleanAuditNote("x".repeat(500))!!.length)
    }

    @Test
    fun waitingDaysCountsWholeDaysAndNeverGoesNegative() {
        val day = 24L * 60 * 60 * 1000
        assertEquals(0L, waitingDays(1_000, 1_000 + day - 1))
        assertEquals(3L, waitingDays(1_000, 1_000 + 3 * day + 5))
        assertEquals(0L, waitingDays(10_000, 5_000))
    }

    // ---- restored backup (Phase 5b) ----

    @Test
    fun aRestoreIsLoggedWithTheAdminNameAsTextAndNoActorId() {
        val entry = restoredBackupEntry(5_000, "Richard", 4_000)
        assertEquals(AuditAction.BACKUP_RESTORED, entry.action)
        assertEquals(AuditField.BACKUP_MADE_AT, entry.field)
        assertEquals("4000", entry.newValue)
        assertNull(entry.actorId)
        assertEquals("Richard", entry.actorName)
        assertEquals(ReviewStatus.NONE, entry.status)
    }

    @Test
    fun aFirstRunRestoreIsLoggedWithoutAName() {
        assertNull(restoredBackupEntry(5_000, null, 4_000).actorName)
    }
}
