package com.albertsalendah.cafecashier.domain

import kotlin.math.abs

// The blind count at closing (findings §4, Q10-Q13). Pure rules; the screens and BookDao use them.

/** The notes and coins offered by the "Count by notes" helper, largest first. */
val COUNT_DENOMINATIONS: List<Long> = listOf(100_000L, 50_000L, 20_000L, 10_000L, 5_000L, 2_000L, 1_000L, 500L, 200L, 100L)

/** Counted minus expected: positive = more cash than expected, negative = a shortage. */
fun countDifference(expected: Long, counted: Long): Long = counted - expected

/** A difference above the tolerance needs a note from the counter (Q12). The tolerance 0 means any difference. */
fun countNoteRequired(difference: Long, tolerance: Long): Boolean = abs(difference) > tolerance.coerceAtLeast(0)

/** What the "Count by notes" helper adds up. Quantities below 0 count as 0. */
fun denominationsTotal(quantities: Map<Long, Int>): Long =
    quantities.entries.sumOf { (value, quantity) -> value * quantity.coerceAtLeast(0) }

/** Counted minus what the Admin takes out: the next opening cash (Q13). */
fun leftInDrawer(counted: Long, takenOut: Long): Long = counted - takenOut

enum class CloseCountError {
    /** The counted total is missing or below 0. */
    BAD_COUNT,
    /** The difference is above the tolerance and no note was written. */
    NOTE_REQUIRED,
    /** Cash taken out is below 0 or more than was counted. */
    BAD_TAKEN_OUT
}

/** Checks the count part of a close. [note] is already cleaned (blank = null). Null means all is well. */
fun checkCloseCount(
    counted: Long,
    expected: Long,
    tolerance: Long,
    note: String?,
    takenOut: Long
): CloseCountError? = when {
    counted < 0 -> CloseCountError.BAD_COUNT
    takenOut < 0 || takenOut > counted -> CloseCountError.BAD_TAKEN_OUT
    countNoteRequired(countDifference(expected, counted), tolerance) && note == null -> CloseCountError.NOTE_REQUIRED
    else -> null
}
