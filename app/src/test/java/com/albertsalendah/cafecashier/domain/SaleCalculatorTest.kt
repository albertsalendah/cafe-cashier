package com.albertsalendah.cafecashier.domain

import com.albertsalendah.cafecashier.data.db.OrderType
import com.albertsalendah.cafecashier.data.db.RoundingMode
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import java.util.Random

// The amount engine (design D1). Expected numbers are worked out by hand in the comments.
class SaleCalculatorTest {

    private fun line(price: Long, qty: Int, percent: Int = 0, addOn: Long = 0, cancelled: Boolean = false) =
        CalcLine(unitPrice = price, quantity = qty, discountPercent = percent, addOnPerUnit = addOn, cancelled = cancelled)

    private val off = PricingSettings()   // everything off: no tax, no service, no rounding

    private fun calc(
        lines: List<CalcLine>,
        order: Int? = null,
        type: OrderType = OrderType.DINE_IN,
        pricing: PricingSettings = off
    ) = calculateSale(lines, order, type, pricing)

    @Test
    fun emptyOrderIsAllZero() {
        assertEquals(SaleAmounts.ZERO, calc(emptyList(), pricing = PricingSettings(taxPercent = 11, roundingStep = 100)))
    }

    @Test
    fun plainOrderWithoutDiscountOrTax() {
        val a = calc(listOf(line(12_000, 2)))
        assertEquals(24_000L, a.subtotal)
        assertEquals(24_000L, a.netAmount)
        assertEquals(24_000L, a.total)
        assertEquals(0L, a.taxAmount + a.serviceAmount + a.rounding + a.productDiscountTotal + a.orderDiscountAmount)
    }

    @Test
    fun productDiscountRoundsHalfUp() {
        // 12.550 x 15% = 1.882,5 -> 1.883
        val a = calc(listOf(line(12_550, 1, percent = 15)))
        assertEquals(1_883L, a.productDiscountTotal)
        assertEquals(10_667L, a.total)
    }

    @Test
    fun productDiscountIsRoundedOncePerLineNotPerUnit() {
        // per line: 25.100 x 15% = 3.765 (per unit it would be 2 x 1.883 = 3.766)
        val a = calc(listOf(line(12_550, 2, percent = 15)))
        assertEquals(3_765L, a.productDiscountTotal)
        assertEquals(21_335L, a.total)
    }

    @Test
    fun hundredPercentMakesTheLineFreeAndMoreIsTreatedAsHundred() {
        val free = calc(listOf(line(10_000, 1, percent = 100)))
        assertEquals(10_000L, free.productDiscountTotal)
        assertEquals(0L, free.total)
        val tooHigh = calc(listOf(line(10_000, 1, percent = 150)))
        assertEquals(free, tooHigh)
    }

    @Test
    fun cancelledAndZeroQuantityLinesAreIgnored() {
        val a = calc(listOf(line(10_000, 1), line(5_000, 3, percent = 10, cancelled = true), line(7_000, 0)))
        assertEquals(10_000L, a.subtotal)
        assertEquals(0L, a.productDiscountTotal)
        assertEquals(10_000L, a.total)
    }

    // ---- add-ons (#13): charged in full, never discounted by the product percent, order discount does reach them
    @Test
    fun addOnsAreChargedInFullAndNotDiscountedByTheProductPercent() {
        // (10.000 + 3.000) x 2 = 26.000 subtotal; product discount = 20.000 x 10% = 2.000 (base only)
        val a = calc(listOf(line(10_000, 2, percent = 10, addOn = 3_000)))
        assertEquals(26_000L, a.subtotal)
        assertEquals(2_000L, a.productDiscountTotal)
        assertEquals(24_000L, a.total)
    }

    @Test
    fun theOrderDiscountAlsoReachesTheAddOns() {
        // subtotal 13.000 (10.000 + 3.000), no product discount; order 10% of 13.000 = 1.300
        val a = calc(listOf(line(10_000, 1, addOn = 3_000)), order = 10)
        assertEquals(1_300L, a.orderDiscountAmount)
        assertEquals(11_700L, a.total)
    }

    @Test
    fun orderPercentDiscountComesAfterProductDiscounts() {
        // 10.000 - 10% = 9.000, then order 10% of 9.000 = 900
        val a = calc(listOf(line(10_000, 1, percent = 10)), order = 10)
        assertEquals(1_000L, a.productDiscountTotal)
        assertEquals(900L, a.orderDiscountAmount)
        assertEquals(8_100L, a.total)
    }

    @Test
    fun orderPercentDiscountRoundsHalfUp() {
        // 12.345 x 10% = 1.234,5 -> 1.235
        val a = calc(listOf(line(12_345, 1)), order = 10)
        assertEquals(1_235L, a.orderDiscountAmount)
        assertEquals(11_110L, a.total)
    }

    @Test
    fun noOrderDiscountAndZeroPercentAreTheSame() {
        val lines = listOf(line(10_000, 1))
        assertEquals(calc(lines, order = null), calc(lines, order = 0))
    }

    // ---- tax: exclusive and inclusive prices
    @Test
    fun exclusiveTaxIsAddedOnTheDiscountedAmount() {
        // 10.000 - 10% = 9.000; tax 11% = 990
        val a = calc(listOf(line(10_000, 1, percent = 10)), pricing = PricingSettings(taxPercent = 11))
        assertEquals(9_000L, a.netAmount)
        assertEquals(990L, a.taxAmount)
        assertEquals(9_990L, a.total)
    }

    @Test
    fun taxRoundsHalfUp() {
        // 1.050 x 10% = 105 exactly; 1.055 x 10% = 105,5 -> 106
        assertEquals(106L, calc(listOf(line(1_055, 1)), pricing = PricingSettings(taxPercent = 10)).taxAmount)
    }

    @Test
    fun inclusivePricesHideTheTaxInsideTheTotal() {
        // D = 11.100, r = 11: goods tax = 11.100 x 11 / 111 = 1.100, net = 10.000, total stays 11.100
        val a = calc(listOf(line(11_100, 1)), pricing = PricingSettings(taxPercent = 11, pricesIncludeTax = true))
        assertEquals(1_100L, a.taxAmount)
        assertEquals(10_000L, a.netAmount)
        assertEquals(1_100L, a.goodsTaxAmount)
        assertEquals(11_100L, a.total)
    }

    @Test
    fun exclusiveAndInclusivePricesGiveTheSameNetForTheSameMenuAmount() {
        val net = 30_000L
        val r = 10
        val exclusive = calc(listOf(line(net, 1)), pricing = PricingSettings(taxPercent = r, servicePercent = 5, taxOnService = true))
        val inclusive = calc(
            listOf(line(33_000, 1)),
            pricing = PricingSettings(taxPercent = r, pricesIncludeTax = true, servicePercent = 5, taxOnService = true)
        )
        assertEquals(exclusive.netAmount, inclusive.netAmount)
        assertEquals(exclusive.serviceAmount, inclusive.serviceAmount)
        assertEquals(exclusive.taxAmount, inclusive.taxAmount)
        assertEquals(exclusive.total, inclusive.total)
    }

    // ---- service charge (#14)
    @Test
    fun serviceIsChargedOnDineInOnly() {
        val pricing = PricingSettings(servicePercent = 5)
        val lines = listOf(line(20_000, 1))
        assertEquals(1_000L, calc(lines, type = OrderType.DINE_IN, pricing = pricing).serviceAmount)
        assertEquals(0L, calc(lines, type = OrderType.TAKEAWAY, pricing = pricing).serviceAmount)
        assertEquals(21_000L, calc(lines, type = OrderType.DINE_IN, pricing = pricing).total)
        assertEquals(20_000L, calc(lines, type = OrderType.TAKEAWAY, pricing = pricing).total)
    }

    @Test
    fun serviceSwitchedOffMeansNoServiceEvenWithAPercent() {
        val a = calc(listOf(line(20_000, 1)), pricing = PricingSettings(servicePercent = 5, serviceOnDineIn = false))
        assertEquals(0L, a.serviceAmount)
    }

    @Test
    fun serviceIsBasedOnTheNetAmountAfterDiscounts() {
        // 20.000 - order 50% = 10.000 net; 5% = 500
        val a = calc(listOf(line(20_000, 1)), order = 50, pricing = PricingSettings(servicePercent = 5))
        assertEquals(500L, a.serviceAmount)
    }

    @Test
    fun taxOnServiceOnlyWhenSwitchedOn() {
        val lines = listOf(line(30_000, 1))
        val base = PricingSettings(taxPercent = 10, servicePercent = 5)
        // service 1.500; goods tax 3.000; service tax 150 only when on
        val off = calc(lines, pricing = base)
        val on = calc(lines, pricing = base.copy(taxOnService = true))
        assertEquals(0L, off.serviceTaxAmount)
        assertEquals(3_000L, off.taxAmount)
        assertEquals(150L, on.serviceTaxAmount)
        assertEquals(3_150L, on.taxAmount)                       // taxAmount = goods tax + service tax
        assertEquals(3_000L, on.goodsTaxAmount)
    }

    // ---- design D1 worked example
    @Test
    fun theWorkedExampleOfTheDesign() {
        // prices include 10% tax, dine-in, service 5%, tax on service on, step 100, UP:
        // D 33.000 -> goods tax 3.000, net 30.000 -> service 1.500 -> service tax 150 -> 34.650 -> total 34.700
        val pricing = PricingSettings(
            taxPercent = 10, pricesIncludeTax = true, servicePercent = 5, taxOnService = true,
            roundingStep = 100, roundingMode = RoundingMode.UP
        )
        val a = calc(listOf(line(33_000, 1)), pricing = pricing)
        assertEquals(30_000L, a.netAmount)
        assertEquals(3_150L, a.taxAmount)
        assertEquals(150L, a.serviceTaxAmount)
        assertEquals(1_500L, a.serviceAmount)
        assertEquals(50L, a.rounding)
        assertEquals(34_700L, a.total)
    }

    // ---- rounding
    @Test
    fun roundingUpGoesToTheNextStep() {
        val a = calc(listOf(line(23_050, 1)), pricing = PricingSettings(roundingStep = 100))
        assertEquals(50L, a.rounding)
        assertEquals(23_100L, a.total)
    }

    @Test
    fun roundingNearestIsHalfUpAndDownGoesBack() {
        fun total(v: Long, mode: RoundingMode) =
            calc(listOf(line(v, 1)), pricing = PricingSettings(roundingStep = 100, roundingMode = mode))
        assertEquals(23_000L, total(23_049, RoundingMode.NEAREST).total)
        assertEquals(23_100L, total(23_050, RoundingMode.NEAREST).total)   // exactly half goes up
        assertEquals(-49L, total(23_049, RoundingMode.DOWN).rounding)
        assertEquals(23_000L, total(23_099, RoundingMode.DOWN).total)
    }

    @Test
    fun noRoundingWhenAlreadyOnTheStepOrTheStepIsOneOrLess() {
        assertEquals(0L, calc(listOf(line(23_000, 1)), pricing = PricingSettings(roundingStep = 100)).rounding)
        assertEquals(0L, calc(listOf(line(23_049, 1)), pricing = PricingSettings(roundingStep = 1)).rounding)
        assertEquals(0L, calc(listOf(line(23_049, 1)), pricing = PricingSettings(roundingStep = 0)).rounding)
    }

    @Test
    fun aNonZeroAmountNeverRoundsDownToZeroButARealZeroStaysZero() {
        val down = PricingSettings(roundingStep = 100, roundingMode = RoundingMode.DOWN)
        val tiny = calc(listOf(line(50, 1)), pricing = down)
        assertEquals(100L, tiny.total)           // one step is charged instead of 0
        val nearest = calc(listOf(line(40, 1)), pricing = PricingSettings(roundingStep = 100, roundingMode = RoundingMode.NEAREST))
        assertEquals(100L, nearest.total)
        val free = calc(listOf(line(10_000, 1, percent = 100)), pricing = down)
        assertEquals(0L, free.total)
        assertEquals(0L, free.rounding)
    }

    @Test
    fun roundingForIsSignedAndNeverNegativeInput() {
        assertEquals(50L, roundingFor(23_050, 100, RoundingMode.UP))
        assertEquals(-50L, roundingFor(23_050, 100, RoundingMode.DOWN))
        assertEquals(0L, roundingFor(-5, 100, RoundingMode.UP))
    }

    // ---- reconciliation (design D1): holds for any mix of settings
    @Test
    fun theAmountsReconcileForManyRandomCombinations() {
        val random = Random(8)   // fixed seed: the same 20.000 cases every run
        repeat(20_000) {
            val lines = List(random.nextInt(4) + 1) {
                line(
                    price = (random.nextInt(200) + 1) * 500L + random.nextInt(3) * 7L,
                    qty = random.nextInt(4) + 1,
                    percent = if (random.nextBoolean()) 0 else random.nextInt(101),
                    addOn = if (random.nextInt(3) == 0) random.nextInt(10) * 500L else 0L,
                    cancelled = random.nextInt(8) == 0
                )
            }
            val pricing = PricingSettings(
                taxPercent = random.nextInt(25),
                pricesIncludeTax = random.nextBoolean(),
                servicePercent = random.nextInt(16),
                serviceOnDineIn = random.nextInt(5) != 0,
                taxOnService = random.nextBoolean(),
                roundingStep = listOf(1L, 50L, 100L, 500L, 1_000L)[random.nextInt(5)],
                roundingMode = RoundingMode.entries[random.nextInt(3)]
            )
            val order = if (random.nextBoolean()) null else random.nextInt(101)
            val type = if (random.nextBoolean()) OrderType.DINE_IN else OrderType.TAKEAWAY
            val a = calc(lines, order, type, pricing)

            val message = "lines=$lines order=$order type=$type pricing=$pricing -> $a"
            assertEquals(message, a.total, a.netAmount + a.taxAmount + a.serviceAmount + a.rounding)
            assertEquals(message, a.discounted, a.subtotal - a.productDiscountTotal - a.orderDiscountAmount)
            assertTrue(message, a.total >= 0 && a.netAmount >= 0 && a.taxAmount >= 0 && a.serviceAmount >= 0)
            assertEquals(message, a.taxAmount - a.serviceTaxAmount, a.goodsTaxAmount)
            if (pricing.roundingStep > 1 && a.total > 0) assertEquals(message, 0L, a.total % pricing.roundingStep)
            if (type == OrderType.TAKEAWAY) assertEquals(message, 0L, a.serviceAmount)
        }
    }
}
