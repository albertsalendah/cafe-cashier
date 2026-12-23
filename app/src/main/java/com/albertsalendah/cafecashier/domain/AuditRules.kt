package com.albertsalendah.cafecashier.domain

import com.albertsalendah.cafecashier.data.db.AppUser
import com.albertsalendah.cafecashier.data.db.AuditEntry
import com.albertsalendah.cafecashier.data.db.CashDirection
import com.albertsalendah.cafecashier.data.db.CashMovement
import com.albertsalendah.cafecashier.data.db.CorrectionEntry
import com.albertsalendah.cafecashier.data.db.Expense
import com.albertsalendah.cafecashier.data.db.Refund
import com.albertsalendah.cafecashier.data.db.ReviewStatus
import com.albertsalendah.cafecashier.data.db.Sale
import com.albertsalendah.cafecashier.data.db.Settings
import com.albertsalendah.cafecashier.data.db.permissions

// Pure rules for the change log (N3, findings §3). No Android classes, so they are unit-tested on the JVM.
//
// What is stored is language-neutral on purpose (stable codes, plain numbers, "true"/"false"): the log is
// permanent, the screen turns the codes into words in the language chosen at that moment.

/** Stable codes for what happened. The screen has a text for each (an unknown code shows as it is). */
object AuditAction {
    const val FIRST_ADMIN_CREATED = "FIRST_ADMIN_CREATED"
    const val USER_CREATED = "USER_CREATED"
    const val USER_RENAMED = "USER_RENAMED"
    const val USER_ROLE_CHANGED = "USER_ROLE_CHANGED"
    const val USER_DEACTIVATED = "USER_DEACTIVATED"
    const val USER_REACTIVATED = "USER_REACTIVATED"
    const val ACCESS_CHANGED = "ACCESS_CHANGED"
    const val PIN_CHANGED = "PIN_CHANGED"
    const val RECOVERY_CODE_RENEWED = "RECOVERY_CODE_RENEWED"
    const val BACKUP_RESTORED = "BACKUP_RESTORED"
    const val SETTING_CHANGED = "SETTING_CHANGED"
    const val SALE_VOIDED = "SALE_VOIDED"
    const val BILL_CANCELLED = "BILL_CANCELLED"
    const val STAFF_DISCOUNT = "STAFF_DISCOUNT"
    const val DISCOUNT_CREATED = "DISCOUNT_CREATED"
    const val DISCOUNT_RENAMED = "DISCOUNT_RENAMED"
    const val DISCOUNT_PERCENT_CHANGED = "DISCOUNT_PERCENT_CHANGED"
    const val DISCOUNT_HIDDEN = "DISCOUNT_HIDDEN"
    const val DISCOUNT_RESTORED = "DISCOUNT_RESTORED"
    const val BOOK_OPENED = "BOOK_OPENED"
    const val BOOK_CLOSED = "BOOK_CLOSED"
    const val OPENING_CASH_CHANGED = "OPENING_CASH_CHANGED"
    const val EXPENSE_ADDED = "EXPENSE_ADDED"
    const val EXPENSE_CANCELLED = "EXPENSE_CANCELLED"
    const val CASH_IN = "CASH_IN"
    const val CASH_OUT = "CASH_OUT"
    const val HANDOVER_DISPUTED = "HANDOVER_DISPUTED"
    const val HANDOVER_NO_OUTGOING = "HANDOVER_NO_OUTGOING"
    const val CORRECTION_ADDED = "CORRECTION_ADDED"
    const val REFUND_ISSUED = "REFUND_ISSUED"
    const val CART_DISCARDED = "CART_DISCARDED"
    const val CART_LOST = "CART_LOST"
    const val MENU_CREATED = "MENU_CREATED"
    const val MENU_CHANGED = "MENU_CHANGED"
    const val MENU_HIDDEN = "MENU_HIDDEN"
    const val MENU_RESTORED = "MENU_RESTORED"
    const val MENU_DELETED = "MENU_DELETED"
}

/** What an entry is about (with [AuditEntry.targetId]). */
object AuditTarget {
    const val USER = "user"
    const val SALE = "sale"
    const val SETTINGS = "settings"
    const val DISCOUNT = "discount"
    const val BOOK = "book"
    const val EXPENSE = "expense"
    const val CASH = "cash"
    const val CORRECTION = "correction"
    const val CATEGORY = "category"
    const val PRODUCT = "product"
    const val ADD_ON = "addon"
}

/** Stable codes for the thing that changed ([AuditEntry.field]). */
object AuditField {
    // A person
    const val NAME = "name"
    const val ROLE = "role"
    const val CAN_OPEN_BOOK = "canOpenBook"
    const val CAN_ADD_EXPENSE = "canAddExpense"
    const val EXPENSE_CAP_EACH = "expenseCapEach"
    const val EXPENSE_CAP_PER_BOOK = "expenseCapPerBook"
    const val CAN_APPLY_DISCOUNT = "canApplyDiscount"
    const val DISCOUNT_CAP_PERCENT = "discountCapPercent"
    const val DISCOUNT_CAP_PER_BOOK = "discountCapPerBook"
    const val CAN_CLOSE_BOOK = "canCloseBook"

    // Settings
    const val TAX_PERCENT = "taxPercent"
    const val PRICES_INCLUDE_TAX = "pricesIncludeTax"
    const val SERVICE_PERCENT = "servicePercent"
    const val SERVICE_ON_DINE_IN = "serviceOnDineIn"
    const val TAX_ON_SERVICE = "taxOnService"
    const val ROUNDING_STEP = "roundingStep"
    const val ROUNDING_MODE = "roundingMode"
    const val NEW_DAY_HOUR = "newDayHour"
    const val HANDOVER_ENABLED = "handoverEnabled"
    const val COUNT_TOLERANCE = "countTolerance"
    const val IDLE_LOCK_MINUTES = "idleLockMinutes"
    const val BACKUP_MADE_AT = "backupMadeAt"       // the time a restored backup was made (epoch millis)

    // A discount preset (Phase 3); also a product's own discount
    const val DISCOUNT_PERCENT = "discountPercent"

    // A menu item (G2.10): the price of a product or add-on, the category of a product, its discount dates
    const val PRICE = "price"
    const val CATEGORY = "category"
    const val DISCOUNT_START = "discountStart"      // an epoch day
    const val DISCOUNT_END = "discountEnd"          // an epoch day

    // A sale
    const val ORDER_DISCOUNT = "orderDiscount"

    // A book
    const val OPENING_CASH = "openingCash"

    // A correction entry (Phase 4c-3a): its kind is the value
    const val CORRECTION_KIND = "correctionKind"

    // A discarded cart (Phase 4d): the number of items in it is the value
    const val CART_ITEMS = "cartItems"
}

/** A cap that was set to "No limit" on purpose. */
const val AUDIT_NO_LIMIT = "NO_LIMIT"

/** Stored as the new value of a refund that took the drawer below zero (Q19); the screen shows the flag. */
const val AUDIT_NEGATIVE_CASH = "NEGATIVE_CASH"

/** A cap that does not apply (its switch is off). */
const val AUDIT_NOT_SET = "NOT_SET"

/** Longest reason note (and review note) that is kept. */
const val MAX_AUDIT_NOTE_LENGTH = 200

/** The reason typed by the Admin, trimmed and shortened, or null when it is blank. */
fun cleanAuditNote(raw: String): String? =
    raw.trim().replace(Regex("\\s+"), " ").take(MAX_AUDIT_NOTE_LENGTH).takeIf { it.isNotEmpty() }

/** Who did it, as the log needs them. [role] decides whether the change waits for review. */
data class AuditWho(val id: Long?, val name: String?, val role: UserRole?)

fun AppUser.toAuditWho() = AuditWho(id, name, role)

/**
 * A staff change takes effect at once and waits for an Admin ("waiting for approval", findings §3). An
 * Admin's own change needs no approval. Someone unknown (no one signed in) is logged as not needing review.
 */
fun reviewStatusFor(role: UserRole?): ReviewStatus =
    if (role == UserRole.STAFF) ReviewStatus.PENDING else ReviewStatus.NONE

fun auditEntry(
    at: Long,
    who: AuditWho?,
    action: String,
    targetType: String? = null,
    targetId: Long? = null,
    field: String? = null,
    oldValue: String? = null,
    newValue: String? = null,
    note: String? = null,
    amount: Long? = null,
    bookId: Long? = null
) = AuditEntry(
    at = at,
    actorId = who?.id,
    actorName = who?.name,
    action = action,
    targetType = targetType,
    targetId = targetId,
    field = field,
    oldValue = oldValue,
    newValue = newValue,
    note = note,
    amount = amount,
    bookId = bookId,
    status = reviewStatusFor(who?.role)
)

/** One thing that changed: its code and the old and new value as text. */
data class FieldChange(val field: String, val old: String?, val new: String?)

// ---- a person's switches and caps ----

private fun capText(value: Long?, switchOn: Boolean): String =
    if (!switchOn) AUDIT_NOT_SET else value?.toString() ?: AUDIT_NO_LIMIT

/**
 * What differs between [old] and [new] switches. A cap is only compared while its switch is on in [new]
 * (turning a switch off clears its caps, which is not a separate change).
 */
fun permissionChanges(old: StaffPermissions, new: StaffPermissions): List<FieldChange> = buildList {
    fun flag(field: String, before: Boolean, after: Boolean) {
        if (before != after) add(FieldChange(field, before.toString(), after.toString()))
    }

    fun cap(field: String, before: String, after: String) {
        if (before != after) add(FieldChange(field, before, after))
    }

    flag(AuditField.CAN_OPEN_BOOK, old.canOpenBook, new.canOpenBook)
    flag(AuditField.CAN_ADD_EXPENSE, old.canAddExpense, new.canAddExpense)
    if (new.canAddExpense) {
        cap(
            AuditField.EXPENSE_CAP_EACH,
            capText(old.expenseCapEach, old.canAddExpense), capText(new.expenseCapEach, true)
        )
        cap(
            AuditField.EXPENSE_CAP_PER_BOOK,
            capText(old.expenseCapPerBook, old.canAddExpense), capText(new.expenseCapPerBook, true)
        )
    }
    flag(AuditField.CAN_APPLY_DISCOUNT, old.canApplyDiscount, new.canApplyDiscount)
    if (new.canApplyDiscount) {
        cap(
            AuditField.DISCOUNT_CAP_PERCENT,
            capText(old.discountCapPercent?.toLong(), old.canApplyDiscount),
            capText(new.discountCapPercent?.toLong(), true)
        )
        cap(
            AuditField.DISCOUNT_CAP_PER_BOOK,
            capText(old.discountCapPerBook, old.canApplyDiscount), capText(new.discountCapPerBook, true)
        )
    }
    flag(AuditField.CAN_CLOSE_BOOK, old.canCloseBook, new.canCloseBook)
}

/** The person-level changes the Admin saved on one access page. Each one needs the reason note. */
data class UserChange(
    val renamed: FieldChange?,
    val role: FieldChange?,
    val activeChanged: Boolean?,        // the new active state when it changed, otherwise null
    val permissions: List<FieldChange>
) {
    /** A note is required for a rename, switch/cap changes, a role change and deactivate/reactivate (findings §2, §3; G2.2). */
    val needsNote: Boolean get() = renamed != null || role != null || activeChanged != null || permissions.isNotEmpty()
    val isEmpty: Boolean get() = !needsNote
}

fun userChange(old: AppUser, newName: String, newRole: UserRole, newPermissions: StaffPermissions): UserChange =
    UserChange(
        renamed = if (old.name != newName) FieldChange(AuditField.NAME, old.name, newName) else null,
        role = if (old.role != newRole) FieldChange(AuditField.ROLE, old.role.name, newRole.name) else null,
        activeChanged = null,
        permissions = if (newRole == UserRole.STAFF) permissionChanges(old.permissions(), newPermissions) else emptyList()
    )

/** Rows to log for [change] on the person [userId] (the note goes on every row that needs one). */
fun userChangeEntries(at: Long, who: AuditWho?, userId: Long, change: UserChange, note: String?): List<AuditEntry> =
    buildList {
        change.renamed?.let {
            add(auditEntry(at, who, AuditAction.USER_RENAMED, AuditTarget.USER, userId, it.field, it.old, it.new, note))
        }
        change.role?.let {
            add(auditEntry(at, who, AuditAction.USER_ROLE_CHANGED, AuditTarget.USER, userId, it.field, it.old, it.new, note))
        }
        change.activeChanged?.let { active ->
            val action = if (active) AuditAction.USER_REACTIVATED else AuditAction.USER_DEACTIVATED
            add(auditEntry(at, who, action, AuditTarget.USER, userId, note = note))
        }
        change.permissions.forEach {
            add(auditEntry(at, who, AuditAction.ACCESS_CHANGED, AuditTarget.USER, userId, it.field, it.old, it.new, note))
        }
    }

/** What to log when a new person is added: the person, plus any switch that differs from the defaults. */
fun newUserEntries(
    at: Long, who: AuditWho?, userId: Long, role: UserRole, permissions: StaffPermissions, note: String?
): List<AuditEntry> = buildList {
    add(auditEntry(at, who, AuditAction.USER_CREATED, AuditTarget.USER, userId, AuditField.ROLE, null, role.name))
    if (role == UserRole.STAFF) {
        permissionChanges(StaffPermissions(), permissions).forEach {
            add(auditEntry(at, who, AuditAction.ACCESS_CHANGED, AuditTarget.USER, userId, it.field, it.old, it.new, note))
        }
    }
}

/** A new person whose switches differ from the defaults needs the note too. */
fun newUserNeedsNote(role: UserRole, permissions: StaffPermissions): Boolean =
    role == UserRole.STAFF && permissionChanges(StaffPermissions(), permissions).isNotEmpty()

/** Stored as the new value of a PIN change made with the recovery code (the PIN itself is never stored). */
const val AUDIT_VIA_RECOVERY_CODE = "RECOVERY_CODE"

fun pinChangedEntry(at: Long, who: AuditWho?, userId: Long, viaRecoveryCode: Boolean = false) =
    auditEntry(
        at, who, AuditAction.PIN_CHANGED, AuditTarget.USER, userId,
        newValue = if (viaRecoveryCode) AUDIT_VIA_RECOVERY_CODE else null
    )

fun recoveryCodeRenewedEntry(at: Long, who: AuditWho?) =
    auditEntry(at, who, AuditAction.RECOVERY_CODE_RENEWED, AuditTarget.SETTINGS)

/**
 * "Restored backup made at [backupAt], by Admin [adminName]" (Phase 5b, Q50). The Admin is kept as text and
 * the actor id is null, because ids in the restored database may differ. [adminName] is null at first run.
 * An Admin's own action, so it is only logged.
 */
fun restoredBackupEntry(at: Long, adminName: String?, backupAt: Long) = AuditEntry(
    at = at,
    actorId = null,
    actorName = adminName,
    action = AuditAction.BACKUP_RESTORED,
    field = AuditField.BACKUP_MADE_AT,
    newValue = backupAt.toString()
)

fun firstAdminEntry(at: Long, adminId: Long, adminName: String) =
    auditEntry(at, AuditWho(adminId, adminName, UserRole.ADMIN), AuditAction.FIRST_ADMIN_CREATED, AuditTarget.USER, adminId)

// ---- settings ----

/** The controlled settings that differ between [old] and [new] (the café name, address, footer, logo and colour are not logged). */
fun settingsChanges(old: Settings, new: Settings): List<FieldChange> = buildList {
    fun change(field: String, before: Any, after: Any) {
        if (before != after) add(FieldChange(field, before.toString(), after.toString()))
    }
    change(AuditField.TAX_PERCENT, old.taxPercent, new.taxPercent)
    change(AuditField.PRICES_INCLUDE_TAX, old.pricesIncludeTax, new.pricesIncludeTax)
    change(AuditField.SERVICE_PERCENT, old.servicePercent, new.servicePercent)
    change(AuditField.SERVICE_ON_DINE_IN, old.serviceOnDineIn, new.serviceOnDineIn)
    change(AuditField.TAX_ON_SERVICE, old.taxOnService, new.taxOnService)
    change(AuditField.ROUNDING_STEP, old.roundingStep, new.roundingStep)
    change(AuditField.ROUNDING_MODE, old.roundingMode.name, new.roundingMode.name)
    change(AuditField.NEW_DAY_HOUR, old.newDayHour, new.newDayHour)
    change(AuditField.HANDOVER_ENABLED, old.handoverEnabled, new.handoverEnabled)
    change(AuditField.COUNT_TOLERANCE, old.countTolerance, new.countTolerance)
    change(AuditField.IDLE_LOCK_MINUTES, old.idleLockMinutes, new.idleLockMinutes)
}

/** One row per changed setting; each carries the reason note the Admin typed (G2.2). */
fun settingsEntries(at: Long, who: AuditWho?, changes: List<FieldChange>, note: String? = null): List<AuditEntry> =
    changes.map {
        auditEntry(at, who, AuditAction.SETTING_CHANGED, AuditTarget.SETTINGS, null, it.field, it.old, it.new, note)
    }

// ---- sales ----

fun saleVoidedEntry(at: Long, who: AuditWho?, sale: Sale, reason: String) =
    auditEntry(at, who, AuditAction.SALE_VOIDED, AuditTarget.SALE, sale.id, note = reason, amount = sale.total)

fun billCancelledEntry(at: Long, who: AuditWho?, sale: Sale, reason: String) =
    auditEntry(at, who, AuditAction.BILL_CANCELLED, AuditTarget.SALE, sale.id, note = reason, amount = sale.total)

/**
 * A discount chosen by a staff member at payment: flagged for review (#7/#23). The money has already
 * moved, so a rejection only marks it (findings §3). Null when [sale] was not paid with a staff discount.
 */
fun staffDiscountEntry(sale: Sale): AuditEntry? {
    val percent = sale.orderDiscountPercent ?: return null
    if (!sale.orderDiscountByStaff || sale.orderDiscountAmount <= 0) return null
    val name = sale.orderDiscountName?.takeIf { it.isNotBlank() }
    return auditEntry(
        at = sale.paidAt ?: sale.createdAt,
        who = AuditWho(sale.paidById, sale.paidByName, UserRole.STAFF),
        action = AuditAction.STAFF_DISCOUNT,
        targetType = AuditTarget.SALE,
        targetId = sale.id,
        field = AuditField.ORDER_DISCOUNT,
        newValue = if (name != null) "$name · $percent%" else "$percent%",
        amount = sale.orderDiscountAmount
    )
}

// ---- expenses ----

/**
 * A new expense. A staff member's waits for review (the money has moved, so a rejection only marks it).
 * The note is the reason given when it took the drawer below zero (Q19).
 */
fun expenseAddedEntry(who: AuditWho?, expense: Expense) =
    auditEntry(
        expense.createdAt, who, AuditAction.EXPENSE_ADDED, AuditTarget.EXPENSE, expense.id,
        note = expense.negativeCashReason, amount = expense.total, bookId = expense.bookId
    )

fun expenseCancelledEntry(at: Long, who: AuditWho?, expense: Expense, reason: String) =
    auditEntry(
        at, who, AuditAction.EXPENSE_CANCELLED, AuditTarget.EXPENSE, expense.id,
        note = reason, amount = expense.total, bookId = expense.bookId
    )

// ---- cash in and out ----

/** Admin only, so it is "Logged". The note is the one typed with the movement. */
fun cashMovementEntry(who: AuditWho?, movement: CashMovement) =
    auditEntry(
        movement.at, who,
        if (movement.direction == CashDirection.IN) AuditAction.CASH_IN else AuditAction.CASH_OUT,
        AuditTarget.CASH, movement.id,
        note = movement.note, amount = movement.amount, bookId = movement.bookId
    )

/**
 * The incoming cashier disputed the outgoing cashier's figure (N5). The amount is the gap between the two
 * counts; the note is the incoming cashier's reason. A staff entry waits for the Admin's review.
 */
fun handoverDisputedEntry(at: Long, who: AuditWho?, bookId: Long, outgoingCounted: Long, incomingCounted: Long, note: String?) =
    auditEntry(
        at, who, AuditAction.HANDOVER_DISPUTED, AuditTarget.BOOK, bookId,
        note = note, amount = kotlin.math.abs(incomingCounted - outgoingCounted), bookId = bookId
    )

/** Nobody counted when the previous cashier left (H1): the Admin is told. The amount is the starting figure counted. */
fun handoverNoOutgoingEntry(at: Long, who: AuditWho?, bookId: Long, counted: Long, note: String?) =
    auditEntry(
        at, who, AuditAction.HANDOVER_NO_OUTGOING, AuditTarget.BOOK, bookId,
        note = note, amount = counted, bookId = bookId
    )

/**
 * A correction entry (Q23-Q27, Admin only, so "Logged"). The field holds its kind, the amount is signed
 * (+ more cash expected, - less), the note is the Admin's reason. The old book it points at is read from the
 * correction row itself, so the audit screen can name it.
 */
fun correctionEntryAudit(who: AuditWho?, entry: CorrectionEntry) =
    auditEntry(
        entry.at, who, AuditAction.CORRECTION_ADDED, AuditTarget.CORRECTION, entry.id,
        field = AuditField.CORRECTION_KIND, newValue = entry.kind.name,
        note = entry.note, amount = entry.amount, bookId = entry.bookId
    )

/**
 * A refund (Phase 4c-3b): about the refunded sale, so the audit screen names the bill and opens it. The amount
 * is the cash handed back, the note the Admin's reason. Admin only, so it is "Logged".
 */
fun refundIssuedEntry(who: AuditWho?, refund: Refund) =
    auditEntry(
        refund.at, who, AuditAction.REFUND_ISSUED, AuditTarget.SALE, refund.saleId,
        newValue = if (refund.expectedCashAfter != null) AUDIT_NEGATIVE_CASH else null,
        note = refund.reason, amount = refund.amount, bookId = refund.bookId
    )

/**
 * A waiting cart was thrown away (H5, no reason asked). The entry is about the cart's owner ([ownerId]); the
 * value is how many items it held and the amount is what it would have cost. It only needs a review when a
 * staff member discards the cart of someone else; throwing away your own cart, or an Admin discarding any
 * cart, is just logged.
 */
fun cartDiscardedEntry(at: Long, who: AuditWho?, ownerId: Long, itemCount: Int, total: Long, bookId: Long? = null): AuditEntry {
    val entry = auditEntry(
        at, who, AuditAction.CART_DISCARDED, AuditTarget.USER, ownerId,
        field = AuditField.CART_ITEMS, newValue = itemCount.toString(), amount = total, bookId = bookId
    )
    val othersCart = who?.id != null && who.id != ownerId
    return if (who?.role == UserRole.STAFF && othersCart) entry else entry.copy(status = ReviewStatus.NONE)
}

/**
 * A waiting cart that could not be read back (it was saved by an older version of the app, or its bill is gone)
 * was removed (G4.6, G7.2). Nobody did it, so there is no name; the entry is about the cart's owner and the
 * value is how many lines it held.
 */
fun cartLostEntry(at: Long, ownerId: Long, lineCount: Int) =
    auditEntry(
        at, null, AuditAction.CART_LOST, AuditTarget.USER, ownerId,
        field = AuditField.CART_ITEMS, newValue = lineCount.toString()
    )

// ---- review ----

enum class ReviewError { NOT_ADMIN, NOTE_REQUIRED }

/** Approve needs nothing; Reject needs a reason (findings §3). Returns the problem, or null when fine. */
fun checkReview(approve: Boolean, note: String, reviewerIsAdmin: Boolean): ReviewError? = when {
    !reviewerIsAdmin -> ReviewError.NOT_ADMIN
    !approve && cleanAuditNote(note) == null -> ReviewError.NOTE_REQUIRED
    else -> null
}

/** Whole days since [oldestAt], for "oldest waiting: N days". 0 = less than a day. */
fun waitingDays(oldestAt: Long, now: Long): Long = ((now - oldestAt).coerceAtLeast(0)) / MILLIS_PER_DAY_AUDIT

private const val MILLIS_PER_DAY_AUDIT = 24L * 60 * 60 * 1000
