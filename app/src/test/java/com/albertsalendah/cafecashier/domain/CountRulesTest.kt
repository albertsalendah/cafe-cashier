package com.albertsalendah.cafecashier.domain

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class CountRulesTest {

    @Test
    fun differenceIsCountedMinusExpected() {
        assertEquals(-5_000L, countDifference(expected = 105_000, counted = 100_000))
        assertEquals(2_000L, countDifference(expected = 98_000, counted = 100_000))
        assertEquals(0L, countDifference(expected = 7, counted = 7))
    }

    @Test
    fun aNoteIsNeededOnlyAboveTheTolerance() {
        // Tolerance 0: every difference needs a note, a perfect count does not.
        assertFalse(countNoteRequired(0, 0))
        assertTrue(countNoteRequired(1, 0))
        assertTrue(countNoteRequired(-1, 0))
        // Tolerance 1.000: up to and including 1.000 either way is fine.
        assertFalse(countNoteRequired(1_000, 1_000))
        assertFalse(countNoteRequired(-1_000, 1_000))
        assertTrue(countNoteRequired(1_001, 1_000))
        assertTrue(countNoteRequired(-1_001, 1_000))
    }

    @Test
    fun aNegativeToleranceIsTreatedAsZero() {
        assertTrue(countNoteRequired(1, -50))
        assertFalse(countNoteRequired(0, -50))
    }

    @Test
    fun notesTotalAddsEachDenomination() {
        val total = denominationsTotal(mapOf(100_000L to 2, 50_000L to 1, 1_000L to 3, 500L to 0))
        assertEquals(253_000L, total)
        assertEquals(0L, denominationsTotal(emptyMap()))
        assertEquals(0L, denominationsTotal(mapOf(100_000L to -4)))
    }

    @Test
    fun denominationsAreLargestFirstAndUnique() {
        assertEquals(COUNT_DENOMINATIONS.sortedDescending(), COUNT_DENOMINATIONS)
        assertEquals(COUNT_DENOMINATIONS.size, COUNT_DENOMINATIONS.toSet().size)
    }

    @Test
    fun leftInDrawerIsCountedMinusTakenOut() {
        assertEquals(150_000L, leftInDrawer(counted = 500_000, takenOut = 350_000))
        assertEquals(500_000L, leftInDrawer(counted = 500_000, takenOut = 0))
    }

    @Test
    fun closeCountAcceptsAGoodCount() {
        assertNull(checkCloseCount(counted = 100_000, expected = 100_000, tolerance = 0, note = null, takenOut = 0))
        assertNull(checkCloseCount(counted = 0, expected = 0, tolerance = 0, note = null, takenOut = 0))
    }

    @Test
    fun closeCountNeedsANoteForABigDifference() {
        assertEquals(
            CloseCountError.NOTE_REQUIRED,
            checkCloseCount(counted = 95_000, expected = 100_000, tolerance = 1_000, note = null, takenOut = 0)
        )
        assertNull(checkCloseCount(counted = 95_000, expected = 100_000, tolerance = 1_000, note = "Gave change", takenOut = 0))
        assertNull(checkCloseCount(counted = 99_500, expected = 100_000, tolerance = 1_000, note = null, takenOut = 0))
    }

    @Test
    fun closeCountRefusesNegativeCountAndBadTakenOut() {
        assertEquals(CloseCountError.BAD_COUNT, checkCloseCount(-1, 0, 0, null, 0))
        assertEquals(CloseCountError.BAD_TAKEN_OUT, checkCloseCount(100_000, 100_000, 0, null, 100_001))
        assertEquals(CloseCountError.BAD_TAKEN_OUT, checkCloseCount(100_000, 100_000, 0, null, -1))
        // Taking out everything that was counted is fine.
        assertNull(checkCloseCount(100_000, 100_000, 0, null, 100_000))
    }

    @Test
    fun expectedCashCanBeNegativeAndTheCountStillWorks() {
        assertNull(checkCloseCount(counted = 0, expected = -20_000, tolerance = 20_000, note = null, takenOut = 0))
        assertEquals(
            CloseCountError.NOTE_REQUIRED,
            checkCloseCount(counted = 0, expected = -20_000, tolerance = 0, note = null, takenOut = 0)
        )
    }
}
