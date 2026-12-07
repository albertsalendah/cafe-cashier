package com.albertsalendah.cafecashier.domain

import com.albertsalendah.cafecashier.data.db.OrderDiscount
import com.albertsalendah.cafecashier.data.db.ReviewStatus
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class DiscountRulesTest {

    private val admin = AuditWho(1, "Richard", UserRole.ADMIN)
    private val presets = listOf(
        OrderDiscount(id = 1, name = "Staff meal", percent = 100),
        OrderDiscount(id = 2, name = "Happy hour", percent = 10),
        OrderDiscount(id = 3, name = "Old promo", percent = 5, archived = true)
    )

    // ---- names ----

    @Test
    fun nameIsTrimmedAndSpacesCollapsed() {
        assertEquals("Staff meal", cleanDiscountName("  Staff    meal "))
        assertNull(cleanDiscountName("   "))
        assertNull(cleanDiscountName("x".repeat(MAX_DISCOUNT_NAME_LENGTH + 1)))
    }

    @Test
    fun nameTakenIgnoresCaseAndSpaces() {
        assertTrue(isDiscountNameTaken("  staff   MEAL ", presets))
        assertFalse(isDiscountNameTaken("Student", presets))
    }

    @Test
    fun hiddenPresetsAndTheOneBeingEditedDoNotCount() {
        assertFalse(isDiscountNameTaken("Old promo", presets))
        assertFalse(isDiscountNameTaken("Happy hour", presets, exceptId = 2))
        assertTrue(isDiscountNameTaken("Happy hour", presets, exceptId = 1))
    }

    @Test
    fun percentIsKeptBetweenOneAndHundred() {
        assertNull(cleanDiscountPercent(0))
        assertNull(cleanDiscountPercent(-5))
        assertEquals(100, cleanDiscountPercent(150))
        assertEquals(15, cleanDiscountPercent(15))
    }

    // ---- the staff cap (H3) ----

    @Test
    fun adminIsNeverCapped() {
        assertTrue(discountWithinCap(UserRole.ADMIN, 1_000, 999_999, 50_000))
    }

    @Test
    fun staffWithNoLimitIsNeverCapped() {
        assertTrue(discountWithinCap(UserRole.STAFF, null, 999_999, 50_000))
    }

    @Test
    fun staffMayGiveUpToTheCapExactly() {
        assertTrue(discountWithinCap(UserRole.STAFF, 20_000, 12_000, 8_000))
        assertFalse(discountWithinCap(UserRole.STAFF, 20_000, 12_000, 8_001))
    }

    @Test
    fun aDiscountThatOnlyPartlyFitsIsRefused() {
        assertFalse(discountWithinCap(UserRole.STAFF, 10_000, 5_000, 8_000))
    }

    @Test
    fun aDiscountOfNothingIsAlwaysFine() {
        assertTrue(discountWithinCap(UserRole.STAFF, 10_000, 10_000, 0))
    }

    // ---- change log ----

    @Test
    fun createdEntryNamesTheDiscountAndIsNotWaitingForReview() {
        val e = discountCreatedEntry(100, admin, presets[0])
        assertEquals(AuditAction.DISCOUNT_CREATED, e.action)
        assertEquals(AuditTarget.DISCOUNT, e.targetType)
        assertEquals(1L, e.targetId)
        assertEquals("Staff meal · 100%", e.newValue)
        assertEquals(ReviewStatus.NONE, e.status)
    }

    @Test
    fun oneRowPerThingThatChanged() {
        val before = presets[1]
        val both = discountChangeEntries(5, admin, before, "Happy hour 2", 15)
        assertEquals(listOf(AuditAction.DISCOUNT_RENAMED, AuditAction.DISCOUNT_PERCENT_CHANGED), both.map { it.action })
        assertEquals("Happy hour" to "Happy hour 2", both[0].oldValue to both[0].newValue)
        assertEquals("10" to "15", both[1].oldValue to both[1].newValue)

        assertEquals(1, discountChangeEntries(5, admin, before, "Happy hour", 20).size)
        assertTrue(discountChangeEntries(5, admin, before, "Happy hour", 10).isEmpty())
    }

    @Test
    fun hidingAndRestoringUseTheirOwnActions() {
        assertEquals(AuditAction.DISCOUNT_HIDDEN, discountHiddenEntry(1, admin, presets[1], hidden = true).action)
        assertEquals(AuditAction.DISCOUNT_RESTORED, discountHiddenEntry(1, admin, presets[2], hidden = false).action)
    }
}
