package com.albertsalendah.cafecashier.domain

// Pure rules for the menu (Phase 7c): unique names (H4) and manual order (#25). No Android classes, so they
// are unit-tested on the JVM.

/** A visible (not hidden) category or product, for the name check. */
data class MenuName(val id: Long, val name: String)

/** The name trimmed with inner spaces collapsed, or null if it is blank. */
fun cleanMenuName(raw: String): String? = raw.trim().replace(Regex("\\s+"), " ").ifEmpty { null }

/**
 * Whether another VISIBLE item already has this name, ignoring case, leading/trailing spaces and repeated
 * inner spaces (the same rule as staff names and discount presets, H4). [visible] must hold only items that
 * are not hidden: a hidden item never counts. [exceptId] is the item being edited.
 */
fun isMenuNameTaken(name: String, visible: List<MenuName>, exceptId: Long? = null): Boolean {
    val key = cleanMenuName(name) ?: return false
    return visible.any { it.id != exceptId && cleanMenuName(it.name).equals(key, ignoreCase = true) }
}

/**
 * The order number of a NEW item, given the highest order number already used in its list (hidden items
 * included). While nobody has ever moved anything (all 0) a new item stays 0 and the list keeps sorting by
 * name; once a manual order exists the new item goes to the end of it.
 */
fun nextSortOrder(highest: Int): Int = if (highest > 0) highest + 1 else 0

/**
 * The ids in their new order after moving [id] one place up or down, or null when it cannot move (not in the
 * list, already first / last). [ids] are the visible items in the order they are shown now.
 */
fun movedOrder(ids: List<Long>, id: Long, up: Boolean): List<Long>? {
    val from = ids.indexOf(id)
    if (from < 0) return null
    val to = if (up) from - 1 else from + 1
    if (to !in ids.indices) return null
    return ids.toMutableList().also { java.util.Collections.swap(it, from, to) }
}
