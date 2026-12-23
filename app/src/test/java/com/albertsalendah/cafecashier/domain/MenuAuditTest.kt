package com.albertsalendah.cafecashier.domain

import com.albertsalendah.cafecashier.data.db.AddOnOption
import com.albertsalendah.cafecashier.data.db.Category
import com.albertsalendah.cafecashier.data.db.OrderDiscount
import com.albertsalendah.cafecashier.data.db.Product
import com.albertsalendah.cafecashier.data.db.Settings
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class MenuAuditTest {

    private val admin = AuditWho(1, "Richard", UserRole.ADMIN)

    private fun product(price: Long = 20_000, percent: Int = 0, name: String = "Latte", category: Long = 1) = Product(
        id = 7, categoryId = category, name = name, price = price, discountPercent = percent
    )

    @Test
    fun aProductChangeIsOneRowPerChangedFieldEachWithTheNote() {
        val rows = productChangeEntries(
            at = 5, who = admin, before = product(), after = product(price = 25_000, percent = 10),
            categoryNames = mapOf(1L to "Coffee"), note = "new supplier price"
        )
        assertEquals(listOf(AuditField.PRICE, AuditField.DISCOUNT_PERCENT), rows.map { it.field })
        assertTrue(rows.all { it.action == AuditAction.MENU_CHANGED && it.targetType == AuditTarget.PRODUCT })
        assertTrue(rows.all { it.targetId == 7L && it.note == "new supplier price" && it.actorId == 1L })
        assertEquals("20000", rows[0].oldValue)
        assertEquals("25000", rows[0].newValue)
    }

    @Test
    fun movingAProductToAnotherCategoryLogsTheCategoryNames() {
        val rows = productChangeEntries(
            0, admin, product(category = 1), product(category = 2), mapOf(1L to "Coffee", 2L to "Tea"), "moved"
        )
        assertEquals(1, rows.size)
        assertEquals(AuditField.CATEGORY, rows[0].field)
        assertEquals("Coffee", rows[0].oldValue)
        assertEquals("Tea", rows[0].newValue)
    }

    @Test
    fun nothingChangedMeansNothingToLogAndNoNoteNeeded() {
        assertTrue(productChangeEntries(0, admin, product(), product(), emptyMap(), null).isEmpty())
        assertFalse(productNeedsNote(product(), product()))
        assertTrue(productNeedsNote(product(), product(price = 1)))
        // the photo and the manual order are not logged
        assertFalse(productNeedsNote(product(), product().copy(imagePath = "x.jpg", sortOrder = 9)))
    }

    @Test
    fun aDiscountDateChangeIsLoggedAsEpochDays() {
        val rows = productChangeEntries(
            0, admin, product(percent = 10), product(percent = 10).copy(discountEndDay = 20_000L), emptyMap(), "ends"
        )
        assertEquals(AuditField.DISCOUNT_END, rows.single().field)
        assertNull(rows.single().oldValue)
        assertEquals("20000", rows.single().newValue)
    }

    @Test
    fun creatingAnItemIsLoggedWithItsNameAndNoNote() {
        val created = productCreatedEntry(1, admin, product())
        assertEquals(AuditAction.MENU_CREATED, created.action)
        assertEquals("Latte", created.newValue)
        assertEquals(20_000L, created.amount)
        assertNull(created.note)
    }

    @Test
    fun hidingAndRestoringCarryTheReason() {
        val hidden = productHiddenEntry(1, admin, product(), hidden = true, note = "discontinued")
        val back = categoryHiddenEntry(1, admin, Category(id = 3, name = "Snacks"), hidden = false, note = "back in season")
        assertEquals(AuditAction.MENU_HIDDEN, hidden.action)
        assertEquals("discontinued", hidden.note)
        assertEquals(AuditAction.MENU_RESTORED, back.action)
        assertEquals("Snacks", back.newValue)
    }

    @Test
    fun anAddOnChangeLogsNameAndPriceAndADeleteKeepsTheName() {
        val before = AddOnOption(id = 4, categoryId = 1, name = "Extra shot", price = 5_000)
        val rows = addOnChangeEntries(0, admin, before, "Double shot", 8_000, "bigger shot")
        assertEquals(listOf(AuditField.NAME, AuditField.PRICE), rows.map { it.field })
        val deleted = addOnDeletedEntry(0, admin, before, "not offered")
        assertEquals(AuditAction.MENU_DELETED, deleted.action)
        assertEquals("Extra shot", deleted.oldValue)
        assertEquals("not offered", deleted.note)
    }

    @Test
    fun settingsAndPresetChangesNowCarryTheirReason() {
        val old = Settings()
        val rows = settingsEntries(0, admin, settingsChanges(old, old.copy(taxPercent = 10)), "tax law")
        assertEquals("tax law", rows.single().note)
        val preset = OrderDiscount(id = 2, name = "Staff", percent = 10)
        val presetRows = discountChangeEntries(0, admin, preset, "Staff meal", 20, "new policy")
        assertEquals(2, presetRows.size)
        assertTrue(presetRows.all { it.note == "new policy" })
        assertEquals("new policy", discountHiddenEntry(0, admin, preset, hidden = true, note = "new policy").note)
    }

    @Test
    fun aCartThatCouldNotBeRestoredIsLoggedWithoutAName() {
        val entry = cartLostEntry(9, ownerId = 3, lineCount = 4)
        assertEquals(AuditAction.CART_LOST, entry.action)
        assertNull(entry.actorId)
        assertEquals(3L, entry.targetId)
        assertEquals("4", entry.newValue)
    }
}
