package com.albertsalendah.cafecashier.domain

import java.time.LocalDate
import java.time.ZoneId
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class DayRangeTest {

    private val makassar = ZoneId.of("Asia/Makassar")   // UTC+8, no daylight saving
    private val hour = 3_600_000L

    @Test
    fun aDayStartsAtLocalMidnightNotUtcMidnight() {
        val day = LocalDate.of(2026, 11, 21).toEpochDay()
        val range = dayRangeMillis(day, makassar, 0)
        // Local midnight in UTC+8 is 16:00 UTC the evening before.
        assertEquals(LocalDate.of(2026, 11, 20).atTime(16, 0).toEpochSecond(java.time.ZoneOffset.UTC) * 1000, range.fromMillis)
        assertEquals(24 * hour, range.toMillis - range.fromMillis)
    }

    @Test
    fun neighbouringDaysShareABoundary() {
        val day = LocalDate.of(2026, 11, 21).toEpochDay()
        assertEquals(dayRangeMillis(day, makassar, 0).toMillis, dayRangeMillis(day + 1, makassar, 0).fromMillis)
    }

    @Test
    fun theLastMillisecondBelongsToTheDayAndMidnightToTheNext() {
        val day = LocalDate.of(2026, 11, 21).toEpochDay()
        val today = dayRangeMillis(day, makassar, 0)
        val tomorrow = dayRangeMillis(day + 1, makassar, 0)
        val lastMoment = today.toMillis - 1
        // fromMillis inclusive, toMillis exclusive, as the sale queries use them.
        assertTrue(lastMoment >= today.fromMillis && lastMoment < today.toMillis)
        assertTrue(!(lastMoment >= tomorrow.fromMillis && lastMoment < tomorrow.toMillis))
        assertTrue(today.toMillis >= tomorrow.fromMillis && today.toMillis < tomorrow.toMillis)
    }

    @Test
    fun aDaylightSavingDayIsStillOneCalendarDay() {
        val ny = ZoneId.of("America/New_York")
        val springForward = LocalDate.of(2026, 3, 8).toEpochDay()   // 23-hour day
        val fallBack = LocalDate.of(2026, 11, 1).toEpochDay()       // 25-hour day
        val short = dayRangeMillis(springForward, ny, 0)
        val long = dayRangeMillis(fallBack, ny, 0)
        assertEquals(23 * hour, short.toMillis - short.fromMillis)
        assertEquals(25 * hour, long.toMillis - long.fromMillis)
    }
    // ---- the new-day hour (design D8): the business day runs from that hour to the same hour next day
    @Test
    fun aDayWithANewDayHourStartsAtThatHour() {
        val day = LocalDate.of(2026, 11, 21).toEpochDay()
        val range = dayRangeMillis(day, makassar, 4)
        // 04:00 Makassar = 20:00 UTC the evening before.
        assertEquals(LocalDate.of(2026, 11, 20).atTime(20, 0).toEpochSecond(java.time.ZoneOffset.UTC) * 1000, range.fromMillis)
        assertEquals(24 * hour, range.toMillis - range.fromMillis)
        assertEquals(range.toMillis, dayRangeMillis(day + 1, makassar, 4).fromMillis)
    }

    private fun millisAt(y: Int, m: Int, d: Int, h: Int, min: Int) =
        LocalDate.of(y, m, d).atTime(h, min).atZone(makassar).toInstant().toEpochMilli()

    @Test
    fun businessDateSwitchesAtTheNewDayHour() {
        val dec1 = LocalDate.of(2026, 12, 1).toEpochDay()
        assertEquals(dec1 - 1, businessDate(millisAt(2026, 12, 1, 3, 59), makassar, 4))
        assertEquals(dec1, businessDate(millisAt(2026, 12, 1, 4, 0), makassar, 4))
        assertEquals(dec1, businessDate(millisAt(2026, 12, 1, 23, 59), makassar, 4))
        // a sale at 01:30 or 03:59 on 2 Dec still belongs to 1 Dec; 04:00 starts 2 Dec
        assertEquals(dec1, businessDate(millisAt(2026, 12, 2, 1, 30), makassar, 4))
        assertEquals(dec1, businessDate(millisAt(2026, 12, 2, 3, 59), makassar, 4))
        assertEquals(dec1 + 1, businessDate(millisAt(2026, 12, 2, 4, 0), makassar, 4))
    }

    @Test
    fun withHourZeroTheBusinessDateIsTheCalendarDate() {
        val dec2 = LocalDate.of(2026, 12, 2).toEpochDay()
        assertEquals(dec2, businessDate(millisAt(2026, 12, 2, 0, 0), makassar, 0))
        assertEquals(dec2, businessDate(millisAt(2026, 12, 2, 23, 59), makassar, 0))
    }

    @Test
    fun aChangedNewDayHourMovesTheBoundary() {
        val at = millisAt(2026, 12, 2, 5, 0)
        val dec2 = LocalDate.of(2026, 12, 2).toEpochDay()
        assertEquals(dec2, businessDate(at, makassar, 4))
        assertEquals(dec2 - 1, businessDate(at, makassar, 6))
    }

    @Test
    fun theMomentInsideTheRangeBelongsToThatBusinessDate() {
        val at = millisAt(2026, 12, 2, 1, 30)
        val day = businessDate(at, makassar, 4)
        val range = dayRangeMillis(day, makassar, 4)
        assertTrue(at >= range.fromMillis && at < range.toMillis)
    }

    @Test
    fun millisUntilTheNextBusinessDayIsAlwaysPositive() {
        for (h in 0..23) {
            for (minute in listOf(0, 1, 59)) {
                val at = millisAt(2026, 12, 2, h, minute)
                assertTrue(millisUntilNextBusinessDay(at, makassar, 4) in 1..(24 * hour))
            }
        }
        // exactly at the boundary the whole next day is left
        assertEquals(24 * hour, millisUntilNextBusinessDay(millisAt(2026, 12, 2, 4, 0), makassar, 4))
        assertEquals(1L, millisUntilNextBusinessDay(millisAt(2026, 12, 2, 4, 0) - 1, makassar, 4))
    }
}
