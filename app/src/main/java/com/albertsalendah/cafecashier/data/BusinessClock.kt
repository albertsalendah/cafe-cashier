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
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.flatMapLatest
import kotlinx.coroutines.flow.flow
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.launch
import java.time.Clock
import java.time.ZoneId

// Wakes at least this often, so a phone that slept through the new-day hour catches up within a minute
// of waking (delay() does not count deep sleep).
private const val TICK_MILLIS = 60_000L

// An instant and the business date it falls on, read together (G0.2): a save that stamps both a time and a
// business date takes them from ONE of these, so they can never land on different sides of the new-day hour.
data class Moment(val millis: Long, val day: Long)

// The café's business date (design D8), one instance for the whole app (CafeCashierApp.businessClock).
// "Today" everywhere (Sales, Cash, Reports, bill numbers, product discount windows) comes from here, read
// fresh each time, never remembered (#31). The new-day hour comes from Settings and follows its changes.
@OptIn(ExperimentalCoroutinesApi::class)
class BusinessClock(
    settings: Flow<Settings?>,
    scope: CoroutineScope,
    private val clock: Clock = Clock.systemDefaultZone()
) {
    // The default until the settings row is read (moments after the app starts). [loaded] turns true once
    // the real hour has been read (G0.1); the hour is set first, so whoever sees [loaded] reads the real one.
    private val hour = MutableStateFlow(DEFAULT_NEW_DAY_HOUR)
    private val loaded = MutableStateFlow(false)

    val newDayHour: StateFlow<Int> = hour

    // True once the new-day hour has been read from the settings. The app shows nothing before that.
    val isLoaded: StateFlow<Boolean> = loaded

    init {
        scope.launch {
            settings
                .map { it?.newDayHour ?: DEFAULT_NEW_DAY_HOUR }
                .distinctUntilChanged()
                .collect {
                    hour.value = it
                    loaded.value = true
                }
        }
    }

    val zone: ZoneId get() = clock.zone

    fun now(): Long = clock.millis()

    // The time and today's business date, read together from one instant. Use this for every save that
    // stamps both (pay, open and close a book, refund, cancel a bill).
    fun moment(): Moment {
        val now = clock.millis()
        return Moment(now, businessDate(now, clock.zone, newDayHour.value))
    }

    // Same, but waits until the new-day hour has been read from the settings (G0.1), so a save right at app
    // start never uses the default hour.
    suspend fun awaitMoment(): Moment {
        loaded.first { it }
        return moment()
    }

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
