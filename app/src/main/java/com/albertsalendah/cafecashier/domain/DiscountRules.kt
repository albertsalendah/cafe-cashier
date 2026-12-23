package com.albertsalendah.cafecashier.domain

import com.albertsalendah.cafecashier.data.db.AuditEntry
import com.albertsalendah.cafecashier.data.db.OrderDiscount

// Pure rules for the order discount presets (#7/#23) and the staff discount cap (H3). No Android classes,
// so they are unit-tested on the JVM.

const val MAX_DISCOUNT_NAME_LENGTH = 30

/** The name trimmed with inner spaces collapsed, or null if it is blank or too long. */
fun cleanDiscountName(raw: String): String? {
    val name = raw.trim().replace(Regex("\\s+"), " ")
    if (name.isEmpty() || name.length > MAX_DISCOUNT_NAME_LENGTH) return null
    return name
}

/**
 * Whether another VISIBLE (not hidden) preset already has this name, ignoring case, leading/trailing
 * spaces and repeated inner spaces (the same rule as staff names). [exceptId] is the preset being edited.
 */
fun isDiscountNameTaken(name: String, presets: List<OrderDiscount>, exceptId: Long? = null): Boolean {
    val key = name.trim().replace(Regex("\\s+"), " ")
    return presets.any { !it.archived && it.id != exceptId && it.name.equals(key, ignoreCase = true) }
}

/** The percent kept to 1..100, or null when it would do nothing (0 or less). */
fun cleanDiscountPercent(percent: Int): Int? = if (percent <= 0) null else percent.coerceAtMost(100)

// ---- the staff total cap (H3) ----

/**
 * Whether [role] may give a discount worth [discountAmount] when they have already given [usedInBook] in
 * the open book. Only staff are capped; an Admin never is. [capPerBook] null = "No limit". A discount
 * that would take the total over the cap is refused, so staff never go over it (the sale then goes
 * through at full price: findings H3). A discount worth nothing is always fine.
 */
fun discountWithinCap(role: UserRole?, capPerBook: Long?, usedInBook: Long, discountAmount: Long): Boolean {
    if (role != UserRole.STAFF) return true
    if (capPerBook == null || discountAmount <= 0) return true
    return usedInBook + discountAmount <= capPerBook
}

// ---- change log for the presets ----

/** One preset saved with a new name and/or percent: one log row per thing that changed. */
fun discountChangeEntries(
    at: Long,
    who: AuditWho?,
    before: OrderDiscount,
    newName: String,
    newPercent: Int,
    note: String? = null
): List<AuditEntry> = buildList {
    if (before.name != newName) {
        add(
            auditEntry(
                at, who, AuditAction.DISCOUNT_RENAMED, AuditTarget.DISCOUNT, before.id,
                field = AuditField.NAME, oldValue = before.name, newValue = newName, note = note
            )
        )
    }
    if (before.percent != newPercent) {
        add(
            auditEntry(
                at, who, AuditAction.DISCOUNT_PERCENT_CHANGED, AuditTarget.DISCOUNT, before.id,
                field = AuditField.DISCOUNT_PERCENT, oldValue = before.percent.toString(),
                newValue = newPercent.toString(), note = note
            )
        )
    }
}

/** A new preset. The value is "Staff meal · 100%" (name and percent, as the screen shows it). */
fun discountCreatedEntry(at: Long, who: AuditWho?, discount: OrderDiscount) =
    auditEntry(
        at, who, AuditAction.DISCOUNT_CREATED, AuditTarget.DISCOUNT, discount.id,
        newValue = discountLabel(discount)
    )

/** A preset hidden ([hidden] true) or brought back. Nothing is ever deleted. */
fun discountHiddenEntry(at: Long, who: AuditWho?, discount: OrderDiscount, hidden: Boolean, note: String? = null) =
    auditEntry(
        at, who,
        if (hidden) AuditAction.DISCOUNT_HIDDEN else AuditAction.DISCOUNT_RESTORED,
        AuditTarget.DISCOUNT, discount.id,
        newValue = discountLabel(discount), note = note
    )

private fun discountLabel(discount: OrderDiscount) = "${discount.name} · ${discount.percent}%"
