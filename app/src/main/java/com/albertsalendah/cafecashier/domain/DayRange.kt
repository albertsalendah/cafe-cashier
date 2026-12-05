package com.albertsalendah.cafecashier.domain

import java.time.Instant
import java.time.LocalDate
import java.time.LocalTime
import java.time.ZoneId

// A span of epoch milliseconds: [fromMillis, toMillis) (start inclusive, end exclusive),
// the shape the sale queries expect.
data class MillisRange(val fromMillis: Long, val toMillis: Long)

// The café's business date (design D8): the calendar date of (now - new-day hour) in [zone], as an epoch
// day. With the new day starting at 04:00, a sale at 01:30 on 2 Dec belongs to 1 Dec. [newDayHour] is
// 0..23 (0 = midnight, plain calendar dates). Used for every "today" in the app.
fun businessDate(millis: Long, zone: ZoneId, newDayHour: Int): Long =
    Instant.ofEpochMilli(millis).atZone(zone)
        .minusHours(newDayHour.coerceIn(0, 23).toLong())
        .toLocalDate()
        .toEpochDay()

// The whole business day [epochDay] in [zone], as millisecond boundaries: from the new-day hour on that
// date to the new-day hour on the next date. Built from the two local start times (not "+ 24 hours"), so
// a day with a daylight-saving change is still one whole day, and two neighbouring days share a boundary:
// a payment is counted on one day only.
fun dayRangeMillis(epochDay: Long, zone: ZoneId, newDayHour: Int): MillisRange {
    val start = LocalTime.of(newDayHour.coerceIn(0, 23), 0)
    val date = LocalDate.ofEpochDay(epochDay)
    return MillisRange(
        fromMillis = date.atTime(start).atZone(zone).toInstant().toEpochMilli(),
        toMillis = date.plusDays(1).atTime(start).atZone(zone).toInstant().toEpochMilli()
    )
}

// Milliseconds from [millis] until the next business-day boundary in [zone] (always > 0).
fun millisUntilNextBusinessDay(millis: Long, zone: ZoneId, newDayHour: Int): Long {
    val today = businessDate(millis, zone, newDayHour)
    return dayRangeMillis(today, zone, newDayHour).toMillis - millis
}
