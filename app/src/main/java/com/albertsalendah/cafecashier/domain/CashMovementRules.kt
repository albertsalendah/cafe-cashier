package com.albertsalendah.cafecashier.domain

import com.albertsalendah.cafecashier.data.db.CashDirection
import com.albertsalendah.cafecashier.data.db.CashMovementReason

// Cash put into or taken out of the drawer (findings §4, Q14, Q15). Admin only, so staff cannot hide a
// shortage. Pure, so it is unit-tested on the JVM.

/** The reasons offered for one direction. */
fun cashReasonsFor(direction: CashDirection): List<CashMovementReason> = when (direction) {
    CashDirection.IN -> listOf(
        CashMovementReason.CHANGE_TOP_UP, CashMovementReason.OWNER_DEPOSIT, CashMovementReason.OTHER
    )
    CashDirection.OUT -> listOf(
        CashMovementReason.OWNER_WITHDRAWAL, CashMovementReason.BANK_DEPOSIT, CashMovementReason.OTHER
    )
}

/** Whether this movement leaves the expected drawer cash below zero. Only cash going out can. */
fun movementGoesBelowZero(expectedCash: Long, direction: CashDirection, amount: Long): Boolean =
    direction == CashDirection.OUT && expectedCash - amount < 0
