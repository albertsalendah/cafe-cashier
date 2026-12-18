package com.albertsalendah.cafecashier.domain

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class MenuRulesTest {

    private val visible = listOf(MenuName(1, "Hot Coffee"), MenuName(2, "Teh  Manis"))

    @Test
    fun namesAreComparedIgnoringCaseAndSpaces() {
        assertTrue(isMenuNameTaken("hot coffee", visible))
        assertTrue(isMenuNameTaken("  HOT   COFFEE ", visible))
        assertTrue(isMenuNameTaken("teh manis", visible))
        assertFalse(isMenuNameTaken("Hot Coffees", visible))
    }

    @Test
    fun theItemBeingEditedDoesNotCountAgainstItself() {
        assertFalse(isMenuNameTaken("Hot coffee", visible, exceptId = 1))
        assertTrue(isMenuNameTaken("Hot coffee", visible, exceptId = 2))
    }

    @Test
    fun aBlankNameIsNeverTakenAndIsNotAValidName() {
        assertFalse(isMenuNameTaken("   ", visible))
        assertNull(cleanMenuName("   "))
        assertEquals("Es Teh", cleanMenuName("  Es   Teh "))
    }

    @Test
    fun aNewItemStaysInNameOrderUntilSomeoneHasMovedSomething() {
        assertEquals(0, nextSortOrder(0))
        assertEquals(4, nextSortOrder(3))
    }

    @Test
    fun movingSwapsWithTheNeighbourAndStopsAtTheEnds() {
        val ids = listOf(10L, 20L, 30L)
        assertEquals(listOf(20L, 10L, 30L), movedOrder(ids, 20, up = true))
        assertEquals(listOf(10L, 30L, 20L), movedOrder(ids, 20, up = false))
        assertNull(movedOrder(ids, 10, up = true))
        assertNull(movedOrder(ids, 30, up = false))
        assertNull(movedOrder(ids, 99, up = true))
    }
}
