package com.albertsalendah.cafecashier.domain

import java.time.LocalDate
import java.time.YearMonth

// The Books list (Phase 6b, design D7): closed books grouped year -> month by the business date they were
// opened. A month header shows how many books and the sales total, summed from the headline frozen on each
// book at close, so the header always agrees with the frozen copies. The books of a month are read only when
// the month is opened. The classes double as query results (property names are the column names).

/** One month of closed books: [month] is "2026-12", [salesTotal] the sum of the frozen headlines. */
data class BookMonthLine(val month: String, val count: Int, val salesTotal: Long)

/** One closed book as a list row: everything but the frozen report itself (which can be large). */
data class BookRow(
    val id: Long,
    val labelYear: Int,
    val labelNumber: Int,
    val openedBusinessDate: Long,
    val openedByName: String?,
    val closedAt: Long?,
    val closedByName: String?,
    val closedByStaff: Boolean,
    val unreviewedAtClose: Int,
    val salesTotal: Long?
) {
    val label: String get() = bookLabel(labelYear, labelNumber)
}

/** What happened to the changes that were still waiting when a staff member closed the book. */
data class ReviewOutcomes(val approved: Int, val rejected: Int, val waiting: Int)

data class MonthGroup(val month: String, val count: Int, val salesTotal: Long)

data class YearGroup(val year: Int, val count: Int, val salesTotal: Long, val months: List<MonthGroup>)

/** The days a "2026-12" month covers, first to last. */
fun monthRange(month: String): EpochDayRange {
    val ym = YearMonth.parse(month)
    return EpochDayRange(ym.atDay(1).toEpochDay(), ym.atEndOfMonth().toEpochDay())
}

/** "2026-12" for the month of a business date. */
fun monthKey(day: Long): String = YearMonth.from(LocalDate.ofEpochDay(day)).toString()

/** Years newest first, each with its months newest first; a year's numbers are the sum of its months. */
fun groupBookMonths(lines: List<BookMonthLine>): List<YearGroup> =
    lines.filter { it.count > 0 }
        .groupBy { it.month.substringBefore('-').toInt() }
        .map { (year, rows) ->
            YearGroup(
                year = year,
                count = rows.sumOf { it.count },
                salesTotal = rows.sumOf { it.salesTotal },
                months = rows.sortedByDescending { it.month }.map { MonthGroup(it.month, it.count, it.salesTotal) }
            )
        }
        .sortedByDescending { it.year }

/** The outcomes of the changes waiting at close, with the rejected ones named (shown next to a frozen report). */
data class BookOutcomes(val counts: ReviewOutcomes, val rejected: List<ReportRejected>)
