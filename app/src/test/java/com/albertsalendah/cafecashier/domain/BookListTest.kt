package com.albertsalendah.cafecashier.domain

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import java.time.LocalDate

class BookListTest {

    @Test
    fun monthsAreGroupedByYearNewestFirstWithSums() {
        val lines = listOf(
            BookMonthLine("2026-12", 3, 300_000),
            BookMonthLine("2027-01", 2, 150_000),
            BookMonthLine("2026-11", 1, 40_000)
        )
        val years = groupBookMonths(lines)
        assertEquals(listOf(2027, 2026), years.map { it.year })
        assertEquals(2, years[0].count)
        assertEquals(150_000L, years[0].salesTotal)
        assertEquals(4, years[1].count)
        assertEquals(340_000L, years[1].salesTotal)
        assertEquals(listOf("2026-12", "2026-11"), years[1].months.map { it.month })
        assertEquals(MonthGroup("2026-12", 3, 300_000), years[1].months[0])
    }

    @Test
    fun noBooksGivesNoGroupsAndEmptyMonthsAreLeftOut() {
        assertTrue(groupBookMonths(emptyList()).isEmpty())
        assertTrue(groupBookMonths(listOf(BookMonthLine("2026-12", 0, 0))).isEmpty())
    }

    @Test
    fun monthRangeCoversFirstToLastDayIncludingLeapFebruary() {
        val dec = monthRange("2026-12")
        assertEquals(LocalDate.of(2026, 12, 1).toEpochDay(), dec.fromDay)
        assertEquals(LocalDate.of(2026, 12, 31).toEpochDay(), dec.toDay)
        val feb = monthRange("2028-02")
        assertEquals(29L, feb.dayCount)
        assertEquals(28L, monthRange("2027-02").dayCount)
    }

    @Test
    fun monthKeyMatchesTheMonthRangeOfTheSameDay() {
        val day = LocalDate.of(2027, 3, 31).toEpochDay()
        assertEquals("2027-03", monthKey(day))
        assertTrue(day in monthRange(monthKey(day)).fromDay..monthRange(monthKey(day)).toDay)
        // The first day of a month and the last day of the month before fall in different keys.
        val first = LocalDate.of(2027, 4, 1).toEpochDay()
        assertEquals("2027-04", monthKey(first))
        assertEquals("2027-03", monthKey(first - 1))
    }

    @Test
    fun aBookRowKnowsItsLabel() {
        val row = BookRow(1, 2026, 3, 20_000, "Ana", 5, "Sari", true, 2, 40_000)
        assertEquals("2026-003", row.label)
    }
}
