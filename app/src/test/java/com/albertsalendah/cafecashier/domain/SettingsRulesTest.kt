package com.albertsalendah.cafecashier.domain

import com.albertsalendah.cafecashier.data.db.RoundingMode
import com.albertsalendah.cafecashier.data.db.Settings
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class SettingsRulesTest {

    @Test
    fun taxSwitchedOffAlwaysGivesZeroWhateverTheTextSays() {
        assertEquals(0, parseTaxPercent(enabled = false, text = ""))
        assertEquals(0, parseTaxPercent(enabled = false, text = "11"))
        assertEquals(0, parseTaxPercent(enabled = false, text = "abc"))
    }

    @Test
    fun taxSwitchedOnNeedsAWholePercentFromOneToOneHundred() {
        assertEquals(11, parseTaxPercent(true, "11"))
        assertEquals(11, parseTaxPercent(true, " 11 "))
        assertEquals(1, parseTaxPercent(true, "1"))
        assertEquals(100, parseTaxPercent(true, "100"))
        assertNull(parseTaxPercent(true, ""))
        assertNull(parseTaxPercent(true, "0"))
        assertNull(parseTaxPercent(true, "101"))
        assertNull(parseTaxPercent(true, "-5"))
        assertNull(parseTaxPercent(true, "10.5"))
    }

    @Test
    fun roundingStepNeedsAWholeNumberFromOneUpToTheMaximum() {
        assertEquals(1L, parseRoundingStep("1"))
        assertEquals(100L, parseRoundingStep("100"))
        assertEquals(MAX_ROUNDING_STEP, parseRoundingStep(MAX_ROUNDING_STEP.toString()))
        assertNull(parseRoundingStep(""))
        assertNull(parseRoundingStep("0"))
        assertNull(parseRoundingStep("-100"))
        assertNull(parseRoundingStep((MAX_ROUNDING_STEP + 1).toString()))
        assertNull(parseRoundingStep("1.5"))
    }

    @Test
    fun countToleranceIsZeroWhenBlankAndOtherwiseAWholeNumberUpToTheMaximum() {
        assertEquals(0L, parseCountTolerance(""))
        assertEquals(0L, parseCountTolerance("  "))
        assertEquals(0L, parseCountTolerance("0"))
        assertEquals(1_000L, parseCountTolerance("1000"))
        assertEquals(MAX_COUNT_TOLERANCE, parseCountTolerance(MAX_COUNT_TOLERANCE.toString()))
        assertNull(parseCountTolerance((MAX_COUNT_TOLERANCE + 1).toString()))
        assertNull(parseCountTolerance("-1"))
        assertNull(parseCountTolerance("1.5"))
    }

    @Test
    fun serviceSwitchedOffAlwaysGivesZeroWhateverTheTextSays() {
        assertEquals(0, parseServicePercent(enabled = false, text = ""))
        assertEquals(0, parseServicePercent(enabled = false, text = "5"))
        assertEquals(0, parseServicePercent(enabled = false, text = "abc"))
    }

    @Test
    fun serviceSwitchedOnNeedsAWholePercentFromOneToOneHundred() {
        assertEquals(5, parseServicePercent(true, "5"))
        assertEquals(5, parseServicePercent(true, " 5 "))
        assertEquals(100, parseServicePercent(true, "100"))
        assertNull(parseServicePercent(true, ""))
        assertNull(parseServicePercent(true, "0"))
        assertNull(parseServicePercent(true, "101"))
        assertNull(parseServicePercent(true, "2.5"))
    }

    @Test
    fun openBillsWarningNamesTheCountOnlyWhenPricingChangesAndBillsAreOpen() {
        val old = Settings(taxPercent = 10)
        assertEquals(3, openBillsWarningCount(old, old.copy(taxPercent = 11), openBills = 3))
        assertEquals(3, openBillsWarningCount(old, old.copy(servicePercent = 5), openBills = 3))
        assertEquals(1, openBillsWarningCount(old, old.copy(roundingMode = RoundingMode.DOWN), openBills = 1))
        assertEquals(2, openBillsWarningCount(old, old.copy(pricesIncludeTax = true), openBills = 2))
        assertEquals(2, openBillsWarningCount(old, old.copy(taxOnService = true), openBills = 2))
    }

    @Test
    fun noWarningWithoutOpenBillsOrWithoutAPricingChange() {
        val old = Settings(taxPercent = 10)
        assertNull(openBillsWarningCount(old, old.copy(taxPercent = 11), openBills = 0))
        // A change that is not a pricing setting (new-day hour, tolerance, name) leaves open bills alone.
        assertNull(openBillsWarningCount(old, old.copy(newDayHour = 2, countTolerance = 500, storeName = "X"), openBills = 4))
        assertNull(openBillsWarningCount(old, old, openBills = 4))
    }
}
