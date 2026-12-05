package com.albertsalendah.cafecashier.data

import com.albertsalendah.cafecashier.data.db.DEFAULT_NEW_DAY_HOUR
import com.albertsalendah.cafecashier.data.db.Settings
import com.albertsalendah.cafecashier.domain.MillisRange
import com.albertsalendah.cafecashier.domain.businessDate
import com.albertsalendah.cafecashier.domain.dayRangeMillis
import com.albertsalendah.cafecashier.domain.millisUntilNextBusinessDay
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.flatMapLatest
import kotlinx.coroutines.flow.flow
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.stateIn
import java.time.Clock
import java.time.ZoneId

// Wakes at least this often, so a phone that slept through the new-day hour catches up within a minute
// of waking (delay() does not count deep sleep).
private const val TICK_MILLIS = 60_000L

// The café's business date (design D8), one instance for the whole app (CafeCashierApp.businessClock).
// "Today" everywhere (Sales, Cash, Reports, bill numbers, product discount windows) comes from here, read
// fresh each time, never remembered (#31). The new-day hour comes from Settings and follows its changes.
@OptIn(ExperimentalCoroutinesApi::class)
class BusinessClock(
    settings: Flow<Settings?>,
    scope: CoroutineScope,
    private val clock: Clock = Clock.systemDefaultZone()
) {
    // The default until the settings row is read (moments after the app starts).
    val newDayHour: StateFlow<Int> = settings
        .map { it?.newDayHour ?: DEFAULT_NEW_DAY_HOUR }
        .distinctUntilChanged()
        .stateIn(scope, SharingStarted.Eagerly, DEFAULT_NEW_DAY_HOUR)

    val zone: ZoneId get() = clock.zone

    fun now(): Long = clock.millis()

    // Today's business date as an epoch day.
    fun today(): Long = businessDate(clock.millis(), clock.zone, newDayHour.value)

    // The millisecond span of business date [day] with the current new-day hour.
    fun range(day: Long): MillisRange = dayRangeMillis(day, clock.zone, newDayHour.value)

    // Today's business date, emitted again when it changes (at the new-day hour, or when the hour is changed).
    val todayFlow: Flow<Long> = newDayHour.flatMapLatest { hour ->
        flow {
            while (true) {
                val now = clock.millis()
                emit(businessDate(now, clock.zone, hour))
                delay(minOf(millisUntilNextBusinessDay(now, clock.zone, hour), TICK_MILLIS))
            }
        }
    }.distinctUntilChanged()
}
