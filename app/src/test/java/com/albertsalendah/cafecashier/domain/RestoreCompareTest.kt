package com.albertsalendah.cafecashier.domain

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class RestoreCompareTest {

    private fun figures(
        sales: Int = 0, salesTotal: Long = 0, expenses: Int = 0, expensesTotal: Long = 0,
        bills: Int = 0, books: Int = 0, people: List<RestorePerson> = emptyList()
    ) = RestoreFigures(sales, salesTotal, expenses, expensesTotal, bills, books, people)

    private val noLoss = LostFigures(0, 0, 0, 0, 0)

    private fun row(c: RestoreComparison, item: RestoreItem) = c.rows.single { it.item == item }

    @Test
    fun moreInTheAppThanInTheBackupIsLost() {
        val c = compareRestore(figures(sales = 10, salesTotal = 500_000), figures(sales = 7, salesTotal = 300_000), noLoss)
        assertEquals(RestoreChange.LOST, row(c, RestoreItem.PAID_SALES).change)
        assertEquals(RestoreChange.LOST, row(c, RestoreItem.SALES_TOTAL).change)
    }

    @Test
    fun moreInTheBackupThanInTheAppComesBack() {
        val c = compareRestore(figures(expenses = 1), figures(expenses = 4), noLoss)
        assertEquals(RestoreChange.COMES_BACK, row(c, RestoreItem.EXPENSES).change)
    }

    @Test
    fun equalFiguresAreTheSame() {
        val c = compareRestore(figures(books = 3), figures(books = 3), noLoss)
        assertEquals(RestoreChange.SAME, row(c, RestoreItem.BOOKS).change)
        assertEquals(6, c.rows.size)
    }

    @Test
    fun rowsKeepTheNowAndBackupNumbers() {
        val c = compareRestore(figures(bills = 2), figures(bills = 5), noLoss)
        val r = row(c, RestoreItem.OPEN_BILLS)
        assertEquals(2L, r.now)
        assertEquals(5L, r.backup)
    }

    @Test
    fun theHeadlineHasSomethingToShowOnlyWhenSomethingIsLost() {
        assertFalse(noLoss.anything)
        assertTrue(LostFigures(1, 1000, 0, 0, 0).anything)
        assertTrue(LostFigures(0, 0, 2, 5000, 0).anything)
        assertTrue(LostFigures(0, 0, 0, 0, 1).anything)
    }

    @Test
    fun peopleAreMatchedByNameIgnoringCaseAndSpaces() {
        val now = figures(people = listOf(RestorePerson("Sari  Dewi", false, true)))
        val backup = figures(people = listOf(RestorePerson(" sari dewi ", false, true)))
        assertTrue(compareRestore(now, backup, noLoss).people.isEmpty())
    }

    @Test
    fun staffDifferencesAreListedByKind() {
        val now = figures(
            people = listOf(
                RestorePerson("Richard", true, true),
                RestorePerson("New Hire", false, true),
                RestorePerson("Wayan", false, true),
                RestorePerson("Made", false, false)
            )
        )
        val backup = figures(
            people = listOf(
                RestorePerson("Richard", true, true),
                RestorePerson("Old Staff", false, true),
                RestorePerson("Wayan", false, false),
                RestorePerson("Made", false, true)
            )
        )
        val people = compareRestore(now, backup, noLoss).people
        val byName = people.associate { it.name to it.change }
        assertEquals(PersonChange.GONE, byName["New Hire"])
        assertEquals(PersonChange.COMES_BACK, byName["Old Staff"])
        assertEquals(PersonChange.NOT_ACTIVE, byName["Wayan"])
        assertEquals(PersonChange.ACTIVE_AGAIN, byName["Made"])
        assertNull(byName["Richard"])
        assertEquals(4, people.size)
    }

    @Test
    fun theLostFiguresPassThroughUnchanged() {
        val lost = LostFigures(2, 80_000, 1, 10_000, 3)
        assertEquals(lost, compareRestore(figures(), figures(), lost).lost)
    }
}
