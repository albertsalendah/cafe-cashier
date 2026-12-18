package com.albertsalendah.cafecashier.domain

import com.albertsalendah.cafecashier.data.db.Settings

const val MAX_TAX_PERCENT = 100

// The hours the "New day starts at" setting offers: midnight to 08:00 (design D8, default 04:00).
val NEW_DAY_HOUR_CHOICES: List<Int> = (0..8).toList()

// True when saving [new] over [old] changes any pricing setting (tax, include-tax, service, rounding).
// Settings.pricingVersion then goes up by 1, which marks the open bills (Q47, design D4).
fun pricingChanged(old: Settings, new: Settings): Boolean = old.pricing() != new.pricing()

const val MAX_ROUNDING_STEP = 100_000L

const val MAX_SERVICE_PERCENT = 100

// The service charge is optional, like the tax: switched off = 0 (no service line anywhere). Returns the
// percent to save, or null when it is switched on but the text is not a whole number from 1 to 100.
fun parseServicePercent(enabled: Boolean, text: String): Int? {
    if (!enabled) return 0
    val value = text.trim().toIntOrNull() ?: return null
    return value.takeIf { it in 1..MAX_SERVICE_PERCENT }
}

// How many open bills a pricing change would touch (Q47): saving [new] over [old] while [openBills] bills
// wait warns "N open bills will be charged with the new rate when paid". Null = nothing to warn about
// (no pricing setting changed, or no open bill).
fun openBillsWarningCount(old: Settings, new: Settings, openBills: Int): Int? =
    openBills.takeIf { it > 0 && pricingChanged(old, new) }

// Tax is optional. Returns the percent to save: 0 when tax is switched off (the whole app then shows no
// tax anywhere), or null when it is switched on but the text is not a whole number from 1 to 100.
fun parseTaxPercent(enabled: Boolean, text: String): Int? {
    if (!enabled) return 0
    val value = text.trim().toIntOrNull() ?: return null
    return value.takeIf { it in 1..MAX_TAX_PERCENT }
}

// The rounding step in rupiah, or null when the text is not a whole number from 1 to MAX_ROUNDING_STEP.
// 1 means "no rounding" (see calculateSale).
fun parseRoundingStep(text: String): Long? {
    val value = text.trim().toLongOrNull() ?: return null
    return value.takeIf { it in 1..MAX_ROUNDING_STEP }
}

// The count tolerance in rupiah: blank counts as 0 (any difference needs a note), otherwise a whole number
// from 0 to MAX_COUNT_TOLERANCE, or null when it is not valid.
const val MAX_COUNT_TOLERANCE = 1_000_000L

fun parseCountTolerance(text: String): Long? {
    val trimmed = text.trim()
    if (trimmed.isEmpty()) return 0L
    return trimmed.toLongOrNull()?.takeIf { it in 0..MAX_COUNT_TOLERANCE }
}
