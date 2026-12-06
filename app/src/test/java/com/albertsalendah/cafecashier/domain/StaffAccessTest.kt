package com.albertsalendah.cafecashier.domain

import org.junit.Assert.assertEquals
import org.junit.Test

class StaffAccessTest {

    private fun check(
        expense: Boolean = false,
        each: CapInput = CapInput(),
        perBook: CapInput = CapInput(),
        discount: Boolean = false,
        percent: CapInput = CapInput(),
        discountBook: CapInput = CapInput()
    ) = checkAccessForm(true, expense, each, perBook, discount, percent, discountBook, false)

    private fun invalid(error: AccessFormError) = AccessFormResult.Invalid(error)

    @Test
    fun switchesOffNeedNoCapsAndStoreNone() {
        val result = check(each = CapInput("5000")) as AccessFormResult.Ok
        assertEquals(StaffPermissions(), result.permissions)
    }

    @Test
    fun anExpenseSwitchNeedsBothCapsAboveZero() {
        assertEquals(invalid(AccessFormError.EXPENSE_CAP_EACH), check(expense = true))
        assertEquals(invalid(AccessFormError.EXPENSE_CAP_EACH), check(expense = true, each = CapInput("0"), perBook = CapInput("10")))
        assertEquals(invalid(AccessFormError.EXPENSE_CAP_BOOK), check(expense = true, each = CapInput("10")))
    }

    @Test
    fun oneExpenseMayNotBeAboveTheBookTotal() {
        assertEquals(
            invalid(AccessFormError.EXPENSE_EACH_ABOVE_BOOK),
            check(expense = true, each = CapInput("60000"), perBook = CapInput("50000"))
        )
        // A book total with no per-expense limit is just as wrong: one expense could take it all at once.
        assertEquals(
            invalid(AccessFormError.EXPENSE_EACH_ABOVE_BOOK),
            check(expense = true, each = CapInput(noLimit = true), perBook = CapInput("50000"))
        )
        val ok = check(expense = true, each = CapInput("50000"), perBook = CapInput("50000")) as AccessFormResult.Ok
        assertEquals(50_000L, ok.permissions.expenseCapEach)
        assertEquals(50_000L, ok.permissions.expenseCapPerBook)
    }

    @Test
    fun noLimitIsStoredAsNull() {
        val ok = check(expense = true, each = CapInput("20000"), perBook = CapInput(noLimit = true)) as AccessFormResult.Ok
        assertEquals(20_000L, ok.permissions.expenseCapEach)
        assertEquals(null, ok.permissions.expenseCapPerBook)
    }

    @Test
    fun theDiscountPercentIsFromOneToHundred() {
        assertEquals(invalid(AccessFormError.DISCOUNT_CAP_PERCENT), check(discount = true, percent = CapInput("0"), discountBook = CapInput("1")))
        assertEquals(invalid(AccessFormError.DISCOUNT_CAP_PERCENT), check(discount = true, percent = CapInput("101"), discountBook = CapInput("1")))
        assertEquals(invalid(AccessFormError.DISCOUNT_CAP_BOOK), check(discount = true, percent = CapInput("20")))
        val ok = check(discount = true, percent = CapInput("100"), discountBook = CapInput("30000")) as AccessFormResult.Ok
        assertEquals(100, ok.permissions.discountCapPercent)
        assertEquals(30_000L, ok.permissions.discountCapPerBook)
    }

    @Test
    fun aStoredCapGoesBackIntoTheForm() {
        assertEquals(CapInput("15000"), capInputOf(15_000, switchOn = true))
        assertEquals(CapInput(noLimit = true), capInputOf(null, switchOn = true))
        assertEquals(CapInput(), capInputOf(null, switchOn = false))
    }
}
