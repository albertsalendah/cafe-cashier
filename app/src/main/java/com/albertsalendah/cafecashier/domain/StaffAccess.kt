package com.albertsalendah.cafecashier.domain

// The tier-2 switches of one staff member and the rules for their caps (findings §2). Pure, so it is
// unit-tested on the JVM. An Admin may do all of it anyway; the switches only matter for staff.
//
// Caps: when a switch that has caps is on, every cap is required and above 0, or a deliberate
// "No limit" (stored as null, shown with a warning). The expense cap per expense may not be above the
// cap per book. A switch that is off stores no caps.

data class StaffPermissions(
    val canOpenBook: Boolean = true,
    val canAddExpense: Boolean = false,
    val expenseCapEach: Long? = null,
    val expenseCapPerBook: Long? = null,
    val canApplyDiscount: Boolean = false,
    val discountCapPercent: Int? = null,
    val discountCapPerBook: Long? = null,
    val canCloseBook: Boolean = false
)

/** What was typed for one cap: digits, or "No limit" ticked. */
data class CapInput(val text: String = "", val noLimit: Boolean = false)

enum class AccessFormError {
    EXPENSE_CAP_EACH,           // missing or 0
    EXPENSE_CAP_BOOK,           // missing or 0
    EXPENSE_EACH_ABOVE_BOOK,    // per expense > per book
    DISCOUNT_CAP_PERCENT,       // missing, 0 or above 100
    DISCOUNT_CAP_BOOK           // missing or 0
}

/** Either the switches to save, or the first problem found. */
sealed interface AccessFormResult {
    data class Ok(val permissions: StaffPermissions) : AccessFormResult
    data class Invalid(val error: AccessFormError) : AccessFormResult
}

/** Longest cap that can be typed (digits): far from overflowing a Long. */
const val MAX_CAP_DIGITS = 12

private sealed interface Cap {
    data object NoLimit : Cap
    data class Amount(val value: Long) : Cap
    data object Bad : Cap
}

private fun parse(input: CapInput, max: Long): Cap {
    if (input.noLimit) return Cap.NoLimit
    val value = input.text.trim().takeIf { it.isNotEmpty() && it.length <= MAX_CAP_DIGITS && it.all(Char::isDigit) }
        ?.toLongOrNull() ?: return Cap.Bad
    return if (value in 1..max) Cap.Amount(value) else Cap.Bad
}

private fun Cap.valueOrNull(): Long? = (this as? Cap.Amount)?.value

fun checkAccessForm(
    canOpenBook: Boolean,
    canAddExpense: Boolean,
    expenseEach: CapInput,
    expensePerBook: CapInput,
    canApplyDiscount: Boolean,
    discountPercent: CapInput,
    discountPerBook: CapInput,
    canCloseBook: Boolean
): AccessFormResult {
    var expenseEachValue: Long? = null
    var expenseBookValue: Long? = null
    if (canAddExpense) {
        val each = parse(expenseEach, Long.MAX_VALUE)
        if (each == Cap.Bad) return AccessFormResult.Invalid(AccessFormError.EXPENSE_CAP_EACH)
        val book = parse(expensePerBook, Long.MAX_VALUE)
        if (book == Cap.Bad) return AccessFormResult.Invalid(AccessFormError.EXPENSE_CAP_BOOK)
        expenseEachValue = each.valueOrNull()
        expenseBookValue = book.valueOrNull()
        // "No limit" per book allows any per-expense cap; a per-book number must cover one expense.
        if (expenseBookValue != null && (expenseEachValue == null || expenseEachValue > expenseBookValue)) {
            return AccessFormResult.Invalid(AccessFormError.EXPENSE_EACH_ABOVE_BOOK)
        }
    }
    var percentValue: Int? = null
    var discountBookValue: Long? = null
    if (canApplyDiscount) {
        val percent = parse(discountPercent, 100)
        if (percent == Cap.Bad) return AccessFormResult.Invalid(AccessFormError.DISCOUNT_CAP_PERCENT)
        val book = parse(discountPerBook, Long.MAX_VALUE)
        if (book == Cap.Bad) return AccessFormResult.Invalid(AccessFormError.DISCOUNT_CAP_BOOK)
        percentValue = percent.valueOrNull()?.toInt()
        discountBookValue = book.valueOrNull()
    }
    return AccessFormResult.Ok(
        StaffPermissions(
            canOpenBook = canOpenBook,
            canAddExpense = canAddExpense,
            expenseCapEach = expenseEachValue,
            expenseCapPerBook = expenseBookValue,
            canApplyDiscount = canApplyDiscount,
            discountCapPercent = percentValue,
            discountCapPerBook = discountBookValue,
            canCloseBook = canCloseBook
        )
    )
}

/** The form's starting text for a stored cap: its digits, or "No limit" when a switch is on with no cap. */
fun capInputOf(value: Long?, switchOn: Boolean): CapInput = when {
    value != null -> CapInput(value.toString())
    switchOn -> CapInput(noLimit = true)
    else -> CapInput()
}
