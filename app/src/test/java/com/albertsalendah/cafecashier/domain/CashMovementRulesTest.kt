package com.albertsalendah.cafecashier.domain

import com.albertsalendah.cafecashier.data.db.CashDirection
import com.albertsalendah.cafecashier.data.db.CashMovementReason
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class CashMovementRulesTest {

    @Test
    fun eachDirectionOffersItsOwnReasonsEndingWithOther() {
        assertEquals(
            listOf(CashMovementReason.CHANGE_TOP_UP, CashMovementReason.OWNER_DEPOSIT, CashMovementReason.OTHER),
            cashReasonsFor(CashDirection.IN)
        )
        assertEquals(
            listOf(CashMovementReason.OWNER_WITHDRAWAL, CashMovementReason.BANK_DEPOSIT, CashMovementReason.OTHER),
            cashReasonsFor(CashDirection.OUT)
        )
    }

    @Test
    fun onlyCashGoingOutCanTakeTheDrawerBelowZero() {
        assertFalse(movementGoesBelowZero(10_000, CashDirection.OUT, 10_000))
        assertTrue(movementGoesBelowZero(10_000, CashDirection.OUT, 10_001))
        assertTrue(movementGoesBelowZero(-5, CashDirection.OUT, 1))
        assertFalse(movementGoesBelowZero(-5, CashDirection.IN, 1_000_000))
    }
}
