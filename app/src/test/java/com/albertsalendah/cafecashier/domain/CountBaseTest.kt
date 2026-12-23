package com.albertsalendah.cafecashier.domain

import com.albertsalendah.cafecashier.data.db.CashDirection
import com.albertsalendah.cafecashier.data.db.CashMovement
import com.albertsalendah.cafecashier.data.db.CashMovementReason
import com.albertsalendah.cafecashier.data.db.Expense
import com.albertsalendah.cafecashier.data.db.ExpensePool
import org.junit.Assert.assertEquals
import org.junit.Test

class CountBaseTest {

    private fun expense(createdAt: Long, total: Long, cancelled: Boolean = false, cancelledAt: Long? = null) = Expense(
        categoryId = 1, name = "x", unitAmount = total, quantity = 1, total = total, pool = ExpensePool.DAILY_CASH,
        day = 0, createdAt = createdAt, cancelled = cancelled, cancelledAt = cancelledAt
    )

    @Test
    fun aShortageIsNotRepeatedAtTheNextCount() {
        // Opening 100.000, morning shift sells 50.000 but counts 145.000 (5.000 short).
        val firstExpected = 100_000L + 50_000L
        assertEquals(-5_000L, countDifference(firstExpected, 145_000L))
        // The afternoon shift sells 30.000 and counts exactly what it should from the 145.000 start.
        val expectedNow = 100_000L + 50_000L + 30_000L
        val expectedAtFirstCount = 150_000L
        val second = expectedSinceCount(145_000L, expectedNow, expectedAtFirstCount)
        assertEquals(175_000L, second)
        assertEquals(0L, countDifference(second, 175_000L))
    }

    @Test
    fun aDisputeFigureBecomesTheNewStart() {
        // The incoming cashier disputed and counted 140.000: the next count starts from that figure.
        assertEquals(160_000L, expectedSinceCount(140_000L, expectedNow = 170_000L, expectedAtLastCount = 150_000L))
    }

    @Test
    fun expensesAfterTheCountAreNotInIt() {
        val list = listOf(expense(createdAt = 10, total = 5_000), expense(createdAt = 30, total = 7_000))
        assertEquals(listOf(5_000L), expensesAsOf(list, at = 20).map { it.total })
    }

    @Test
    fun anExpenseCancelledAfterTheCountStillCountedThen() {
        val cancelledLater = expense(createdAt = 10, total = 5_000, cancelled = true, cancelledAt = 50)
        val asOf = expensesAsOf(listOf(cancelledLater), at = 20).single()
        assertEquals(false, asOf.cancelled)
        val cancelledBefore = expense(createdAt = 10, total = 5_000, cancelled = true, cancelledAt = 15)
        assertEquals(true, expensesAsOf(listOf(cancelledBefore), at = 20).single().cancelled)
    }

    @Test
    fun movementsAreSplitAtTheCount() {
        fun cash(at: Long) = CashMovement(
            bookId = 1, direction = CashDirection.OUT, amount = 1_000, reason = CashMovementReason.OTHER, note = "n", at = at
        )
        assertEquals(1, movementsAsOf(listOf(cash(10), cash(30)), at = 20).size)
    }
}
