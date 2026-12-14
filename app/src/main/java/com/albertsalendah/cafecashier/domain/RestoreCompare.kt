package com.albertsalendah.cafecashier.domain

// What the restore screen shows before the Admin says yes (Phase 5b, findings Q50 / #10): what would be
// lost, old against new per item, and what happens to the staff accounts. Plain data and rules; the
// numbers are read from the two databases in data/BackupManager.kt.

/** The figures of one database. Only paid sales and expenses that are not cancelled count. */
data class RestoreFigures(
    val paidSales: Int,
    val salesTotal: Long,
    val expenses: Int,
    val expensesTotal: Long,
    val openBills: Int,
    val books: Int,
    val people: List<RestorePerson>
)

data class RestorePerson(val name: String, val admin: Boolean, val active: Boolean)

/** What exists now but was made after the backup: it would not come back. */
data class LostFigures(
    val paidSales: Int,
    val salesTotal: Long,
    val expenses: Int,
    val expensesTotal: Long,
    val openBills: Int
) {
    val anything: Boolean get() = paidSales > 0 || expenses > 0 || openBills > 0
}

enum class RestoreItem { PAID_SALES, SALES_TOTAL, EXPENSES, EXPENSES_TOTAL, OPEN_BILLS, BOOKS }

/** [LOST]: the app has more than the backup. [COMES_BACK]: the backup has more. */
enum class RestoreChange { LOST, COMES_BACK, SAME }

data class RestoreRow(val item: RestoreItem, val now: Long, val backup: Long) {
    val change: RestoreChange
        get() = when {
            backup < now -> RestoreChange.LOST
            backup > now -> RestoreChange.COMES_BACK
            else -> RestoreChange.SAME
        }
}

enum class PersonChange {
    /** In the app now, not in the backup: the account disappears. */
    GONE,

    /** In the backup, not in the app now: the account comes back. */
    COMES_BACK,

    /** Inactive now, active in the backup: can sign in again. */
    ACTIVE_AGAIN,

    /** Active now, inactive in the backup: can no longer sign in. */
    NOT_ACTIVE
}

data class PersonDifference(val name: String, val change: PersonChange)

data class RestoreComparison(
    val lost: LostFigures,
    val rows: List<RestoreRow>,
    val people: List<PersonDifference>
)

/** People are matched by name ignoring case, outer spaces and repeated inner spaces (same rule as staff names). */
private fun personKey(name: String) = name.trim().replace(Regex("\\s+"), " ").lowercase()

fun compareRestore(now: RestoreFigures, backup: RestoreFigures, lost: LostFigures): RestoreComparison {
    val rows = listOf(
        RestoreRow(RestoreItem.PAID_SALES, now.paidSales.toLong(), backup.paidSales.toLong()),
        RestoreRow(RestoreItem.SALES_TOTAL, now.salesTotal, backup.salesTotal),
        RestoreRow(RestoreItem.EXPENSES, now.expenses.toLong(), backup.expenses.toLong()),
        RestoreRow(RestoreItem.EXPENSES_TOTAL, now.expensesTotal, backup.expensesTotal),
        RestoreRow(RestoreItem.OPEN_BILLS, now.openBills.toLong(), backup.openBills.toLong()),
        RestoreRow(RestoreItem.BOOKS, now.books.toLong(), backup.books.toLong())
    )
    val nowPeople = now.people.associateBy { personKey(it.name) }
    val backupPeople = backup.people.associateBy { personKey(it.name) }
    val differences = buildList {
        for ((key, person) in nowPeople) {
            val old = backupPeople[key]
            when {
                old == null -> add(PersonDifference(person.name, PersonChange.GONE))
                person.active && !old.active -> add(PersonDifference(person.name, PersonChange.NOT_ACTIVE))
                !person.active && old.active -> add(PersonDifference(person.name, PersonChange.ACTIVE_AGAIN))
            }
        }
        for ((key, person) in backupPeople) {
            if (key !in nowPeople) add(PersonDifference(person.name, PersonChange.COMES_BACK))
        }
    }.sortedWith(compareBy({ it.change }, { it.name.lowercase() }))
    return RestoreComparison(lost, rows, differences)
}
