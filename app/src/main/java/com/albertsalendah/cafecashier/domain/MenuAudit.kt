package com.albertsalendah.cafecashier.domain

import com.albertsalendah.cafecashier.data.db.AddOnOption
import com.albertsalendah.cafecashier.data.db.AuditEntry
import com.albertsalendah.cafecashier.data.db.Category
import com.albertsalendah.cafecashier.data.db.Product

// The change log for the menu (G2.10, findings: "every change recorded, a note on every change"). Only an Admin
// edits the menu, so these rows are "Logged". A change to something that exists needs the reason note (hide,
// restore, delete and every edit); creating a new item is only logged. Moving an item up or down in the manual
// order and changing a product photo are not logged: they change nothing a customer pays.
//
// Values are plain text and numbers; the audit screen turns the field codes into words (AuditText.kt). The name
// of a changed item comes from its id when the screen is drawn; for a created, hidden, restored or deleted item
// the name is stored on the row as the value, so a deleted add-on stays readable.

private fun changed(
    at: Long, who: AuditWho?, target: String, id: Long, field: String, before: String?, after: String?, note: String?
): AuditEntry? =
    if (before == after) null
    else auditEntry(at, who, AuditAction.MENU_CHANGED, target, id, field, before, after, note)

// ---- categories ----

fun categoryCreatedEntry(at: Long, who: AuditWho?, category: Category) =
    auditEntry(at, who, AuditAction.MENU_CREATED, AuditTarget.CATEGORY, category.id, newValue = category.name)

fun categoryChangeEntries(at: Long, who: AuditWho?, before: Category, newName: String, note: String?): List<AuditEntry> =
    listOfNotNull(changed(at, who, AuditTarget.CATEGORY, before.id, AuditField.NAME, before.name, newName, note))

fun categoryHiddenEntry(at: Long, who: AuditWho?, category: Category, hidden: Boolean, note: String?) =
    auditEntry(
        at, who, if (hidden) AuditAction.MENU_HIDDEN else AuditAction.MENU_RESTORED,
        AuditTarget.CATEGORY, category.id, newValue = category.name, note = note
    )

// ---- products ----

fun productCreatedEntry(at: Long, who: AuditWho?, product: Product) =
    auditEntry(
        at, who, AuditAction.MENU_CREATED, AuditTarget.PRODUCT, product.id,
        newValue = product.name, amount = product.price
    )

/** What differs between [before] and [after]: name, category, price, discount percent and its dates. */
fun productChangeEntries(
    at: Long, who: AuditWho?, before: Product, after: Product, categoryNames: Map<Long, String>, note: String?
): List<AuditEntry> {
    fun category(id: Long) = categoryNames[id] ?: id.toString()
    return listOfNotNull(
        changed(at, who, AuditTarget.PRODUCT, before.id, AuditField.NAME, before.name, after.name, note),
        changed(
            at, who, AuditTarget.PRODUCT, before.id, AuditField.CATEGORY,
            category(before.categoryId), category(after.categoryId), note
        ),
        changed(
            at, who, AuditTarget.PRODUCT, before.id, AuditField.PRICE,
            before.price.toString(), after.price.toString(), note
        ),
        changed(
            at, who, AuditTarget.PRODUCT, before.id, AuditField.DISCOUNT_PERCENT,
            before.discountPercent.toString(), after.discountPercent.toString(), note
        ),
        changed(
            at, who, AuditTarget.PRODUCT, before.id, AuditField.DISCOUNT_START,
            before.discountStartDay?.toString(), after.discountStartDay?.toString(), note
        ),
        changed(
            at, who, AuditTarget.PRODUCT, before.id, AuditField.DISCOUNT_END,
            before.discountEndDay?.toString(), after.discountEndDay?.toString(), note
        )
    )
}

/** True when saving [after] over [before] changes something that is logged (so the reason note is needed). */
fun productNeedsNote(before: Product, after: Product): Boolean =
    productChangeEntries(0, null, before, after, emptyMap(), null).isNotEmpty()

fun productHiddenEntry(at: Long, who: AuditWho?, product: Product, hidden: Boolean, note: String?) =
    auditEntry(
        at, who, if (hidden) AuditAction.MENU_HIDDEN else AuditAction.MENU_RESTORED,
        AuditTarget.PRODUCT, product.id, newValue = product.name, amount = product.price, note = note
    )

// ---- add-on options ----

fun addOnCreatedEntry(at: Long, who: AuditWho?, option: AddOnOption) =
    auditEntry(
        at, who, AuditAction.MENU_CREATED, AuditTarget.ADD_ON, option.id,
        newValue = option.name, amount = option.price
    )

fun addOnChangeEntries(
    at: Long, who: AuditWho?, before: AddOnOption, newName: String, newPrice: Long, note: String?
): List<AuditEntry> = listOfNotNull(
    changed(at, who, AuditTarget.ADD_ON, before.id, AuditField.NAME, before.name, newName, note),
    changed(at, who, AuditTarget.ADD_ON, before.id, AuditField.PRICE, before.price.toString(), newPrice.toString(), note)
)

/** An add-on is really deleted (past sales keep their own copy of it), so its name is kept on the row. */
fun addOnDeletedEntry(at: Long, who: AuditWho?, option: AddOnOption, note: String?) =
    auditEntry(
        at, who, AuditAction.MENU_DELETED, AuditTarget.ADD_ON, option.id,
        oldValue = option.name, amount = option.price, note = note
    )
