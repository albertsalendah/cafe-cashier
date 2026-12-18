package com.albertsalendah.cafecashier.data

import com.albertsalendah.cafecashier.data.db.DEFAULT_NEW_DAY_HOUR
import com.albertsalendah.cafecashier.data.db.Settings
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.MutableStateFlow
import org.junit.Assert.assertEquals
import org.junit.Test
import java.time.Clock
import java.time.Instant
import java.time.LocalDate
import java.time.ZoneId

// "Today" for the whole app comes from here (design D8, #31): read fresh each time, never remembered.
class BusinessClockTest {

    private val makassar = ZoneId.of("Asia/Makassar")   // UTC+8

    private fun clockAt(utc: String) = Clock.fixed(Instant.parse(utc), makassar)

    private fun businessClock(settings: Settings?, clock: Clock) =
        BusinessClock(MutableStateFlow(settings), CoroutineScope(Dispatchers.Unconfined), clock)

    @Test
    fun beforeTheNewDayHourTodayIsStillYesterday() {
        // 19:30 UTC on 1 Dec = 03:30 on 2 Dec in Makassar: still the business day of 1 Dec
        val clock = businessClock(Settings(newDayHour = 4), clockAt("2026-12-01T19:30:00Z"))
        assertEquals(LocalDate.of(2026, 12, 1).toEpochDay(), clock.today())
    }

    @Test
    fun atTheNewDayHourTheNewDayBegins() {
        val clock = businessClock(Settings(newDayHour = 4), clockAt("2026-12-01T20:00:00Z"))   // 04:00 on 2 Dec
        assertEquals(LocalDate.of(2026, 12, 2).toEpochDay(), clock.today())
    }

    @Test
    fun theDefaultHourAppliesUntilTheSettingsAreRead() {
        val clock = businessClock(null, clockAt("2026-12-01T19:30:00Z"))
        assertEquals(DEFAULT_NEW_DAY_HOUR, clock.newDayHour.value)
        assertEquals(LocalDate.of(2026, 12, 1).toEpochDay(), clock.today())
    }

    @Test
    fun aChangedNewDayHourMovesTodayWithoutRestartingTheApp() {
        val settings = MutableStateFlow<Settings?>(Settings(newDayHour = 4))
        val clock = BusinessClock(settings, CoroutineScope(Dispatchers.Unconfined), clockAt("2026-12-01T21:30:00Z"))  // 05:30 on 2 Dec
        assertEquals(LocalDate.of(2026, 12, 2).toEpochDay(), clock.today())
        settings.value = Settings(newDayHour = 6)
        assertEquals(LocalDate.of(2026, 12, 1).toEpochDay(), clock.today())
    }

    @Test
    fun rangeUsesTheCurrentHourAndNeighbouringDaysShareABoundary() {
        val clock = businessClock(Settings(newDayHour = 4), clockAt("2026-12-01T21:30:00Z"))
        val day = clock.today()
        assertEquals(clock.range(day).toMillis, clock.range(day + 1).fromMillis)
        assertEquals(24 * 3_600_000L, clock.range(day).toMillis - clock.range(day).fromMillis)
    }
}
