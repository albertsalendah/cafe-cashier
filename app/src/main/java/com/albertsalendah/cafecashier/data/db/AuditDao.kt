package com.albertsalendah.cafecashier.data.db

import androidx.room.Dao
import androidx.room.Delete
import androidx.room.Insert
import androidx.room.Query
import androidx.room.Transaction
import androidx.room.Update
import androidx.room.Upsert
import kotlinx.coroutines.flow.Flow

/** A sale as the audit screen names it ("#17 · 1 Dec"): the short number and its business date. */
data class BillRef(val id: Long, val billNumber: Int, val businessDate: Long)

/** A person as the audit screen names them. */
data class UserNameRef(val id: Long, val name: String)

/** An expense as the audit screen shows it: what it was, its receipt photo and the negative-cash flag. */
data class ExpenseRef(
    val id: Long,
    val name: String,
    val categoryName: String,
    val photoPath: String?,
    val negativeCash: Boolean
)

/** A cash in or out as the audit screen shows it; [expectedCashAfter] is set only if it went below zero. */
data class CashRef(val id: Long, val reason: CashMovementReason, val expectedCashAfter: Long?)

/** A correction entry as the audit screen shows it: its kind and the earlier book it points at (if any). */
data class CorrectionRef(
    val id: Long,
    val kind: CorrectionKind,
    val moneyMovedToday: Boolean?,
    val forBookLabelYear: Int?,
    val forBookLabelNumber: Int?
)

// Reads for the Admin audit screen and the one allowed change to a row: the review (N3). An entry is
// never edited or deleted otherwise.
@Dao
interface AuditDao {

    // The newest entries first. The screen shows the latest [limit]; waiting items are always listed in full
    // by [observePending]. (A full export of the log comes with the exports, Phase 6.)
    @Query("SELECT * FROM audit_entry ORDER BY at DESC, id DESC LIMIT :limit")
    fun observeRecent(limit: Int): Flow<List<AuditEntry>>

    @Query("SELECT * FROM audit_entry WHERE status = 'PENDING' ORDER BY at DESC, id DESC")
    fun observePending(): Flow<List<AuditEntry>>

    @Query("SELECT COUNT(*) FROM audit_entry WHERE status = 'PENDING'")
    fun observePendingCount(): Flow<Int>

    // The time of the oldest item still waiting, for "oldest waiting: 3 days" (null = nothing waiting).
    @Query("SELECT MIN(at) FROM audit_entry WHERE status = 'PENDING'")
    fun observeOldestPendingAt(): Flow<Long?>

    @Query("SELECT id, billNumber, businessDate FROM sale WHERE id IN (:ids)")
    suspend fun billRefs(ids: List<Long>): List<BillRef>

    @Query("SELECT id, name FROM app_user WHERE id IN (:ids)")
    suspend fun userNames(ids: List<Long>): List<UserNameRef>

    // The names of what a menu or preset entry is about (G2.10). An add-on that was deleted has none left: its
    // delete entry carries the name.
    @Query("SELECT id, name FROM product WHERE id IN (:ids)")
    suspend fun productNames(ids: List<Long>): List<UserNameRef>

    @Query("SELECT id, name FROM category WHERE id IN (:ids)")
    suspend fun categoryNames(ids: List<Long>): List<UserNameRef>

    @Query("SELECT id, name FROM add_on_option WHERE id IN (:ids)")
    suspend fun addOnNames(ids: List<Long>): List<UserNameRef>

    @Query("SELECT id, name FROM order_discount WHERE id IN (:ids)")
    suspend fun discountNames(ids: List<Long>): List<UserNameRef>

    // Which of these people are Admins (an Admin's own entries can be reviewed by another Admin, G2.6).
    @Query("SELECT id FROM app_user WHERE role = 'ADMIN' AND id IN (:ids)")
    suspend fun adminIds(ids: List<Long>): List<Long>

    @Query("SELECT id, name, categoryName, photoPath, negativeCash FROM expense WHERE id IN (:ids)")
    suspend fun expenseRefs(ids: List<Long>): List<ExpenseRef>

    @Query("SELECT id, reason, expectedCashAfter FROM cash_movement WHERE id IN (:ids)")
    suspend fun cashRefs(ids: List<Long>): List<CashRef>

    @Query(
        "SELECT c.id AS id, c.kind AS kind, c.moneyMovedToday AS moneyMovedToday, " +
            "b.labelYear AS forBookLabelYear, b.labelNumber AS forBookLabelNumber " +
            "FROM correction_entry c LEFT JOIN book b ON b.id = c.forBookId WHERE c.id IN (:ids)"
    )
    suspend fun correctionRefs(ids: List<Long>): List<CorrectionRef>

    // Fills the review fields once. Only a PENDING entry changes, so a second tap, or a second Admin
    // reviewing at the same time, changes nothing. Returns the number of rows changed (1 or 0).
    @Query(
        "UPDATE audit_entry SET status = :status, reviewedAt = :at, reviewerId = :reviewerId, " +
            "reviewerName = :reviewerName, reviewNote = :note WHERE id = :id AND status = 'PENDING'"
    )
    suspend fun review(
        id: Long,
        status: ReviewStatus,
        at: Long,
        reviewerId: Long?,
        reviewerName: String?,
        note: String?
    ): Int

    // An Admin's own change is logged ("Logged", no waiting state). Another Admin may still approve or reject it
    // once (G2.6): only a "Logged" entry made by a different Admin, never the Admin's own entry.
    @Query(
        "UPDATE audit_entry SET status = :status, reviewedAt = :at, reviewerId = :reviewerId, " +
            "reviewerName = :reviewerName, reviewNote = :note WHERE id = :id AND status = 'NONE' " +
            "AND actorId IS NOT NULL AND actorId != :reviewerId " +
            "AND actorId IN (SELECT id FROM app_user WHERE role = 'ADMIN')"
    )
    suspend fun reviewPeer(
        id: Long,
        status: ReviewStatus,
        at: Long,
        reviewerId: Long?,
        reviewerName: String?,
        note: String?
    ): Int
}

// Writes that change a person or the Settings together with their audit rows, all or nothing (the same
// pattern as SaleWriteDao): a change is never saved without its log, or logged without being saved.
// The audit rows are built by the caller from what it knows (see domain/AuditRules.kt).
@Dao
abstract class AuditedWriteDao {

    @Insert
    abstract suspend fun insertUser(user: AppUser): Long

    @Update
    abstract suspend fun updateUser(user: AppUser)

    @Upsert
    abstract suspend fun upsertSettings(settings: Settings)

    @Insert
    abstract suspend fun insertAudit(entry: AuditEntry): Long

    @Insert
    abstract suspend fun insertDiscount(discount: OrderDiscount): Long

    @Update
    abstract suspend fun updateDiscount(discount: OrderDiscount)

    // A new person. [entriesFor] gets the new id and returns what to log about it.
    @Transaction
    open suspend fun addUser(user: AppUser, entriesFor: (Long) -> List<AuditEntry>): Long {
        val id = insertUser(user.copy(id = 0))
        entriesFor(id).forEach { insertAudit(it) }
        return id
    }

    @Transaction
    open suspend fun changeUser(user: AppUser, entries: List<AuditEntry>) {
        updateUser(user)
        entries.forEach { insertAudit(it) }
    }

    // A person and the Settings in one go: a new PIN together with a new recovery code (Phase 5a).
    @Transaction
    open suspend fun changeUserAndSettings(user: AppUser, settings: Settings, entries: List<AuditEntry>) {
        updateUser(user)
        upsertSettings(settings)
        entries.forEach { insertAudit(it) }
    }

    @Transaction
    open suspend fun changeSettings(settings: Settings, entries: List<AuditEntry>) {
        upsertSettings(settings)
        entries.forEach { insertAudit(it) }
    }

    // A new order discount preset (Phase 3). [entriesFor] gets the saved preset (with its id).
    @Transaction
    open suspend fun addDiscount(discount: OrderDiscount, entriesFor: (OrderDiscount) -> List<AuditEntry>): Long {
        val id = insertDiscount(discount.copy(id = 0))
        entriesFor(discount.copy(id = id)).forEach { insertAudit(it) }
        return id
    }

    // A preset edited, hidden or restored.
    @Transaction
    open suspend fun changeDiscount(discount: OrderDiscount, entries: List<AuditEntry>) {
        updateDiscount(discount)
        entries.forEach { insertAudit(it) }
    }

    // ---- the menu (G2.10): every change is saved together with its log rows, all or nothing ----

    @Insert
    abstract suspend fun insertCategory(category: Category): Long

    @Update
    abstract suspend fun updateCategory(category: Category)

    @Insert
    abstract suspend fun insertProduct(product: Product): Long

    @Update
    abstract suspend fun updateProduct(product: Product)

    @Insert
    abstract suspend fun insertAddOn(option: AddOnOption): Long

    @Update
    abstract suspend fun updateAddOn(option: AddOnOption)

    @Delete
    abstract suspend fun deleteAddOn(option: AddOnOption)

    @Transaction
    open suspend fun addCategory(category: Category, entriesFor: (Category) -> List<AuditEntry>): Long {
        val id = insertCategory(category.copy(id = 0))
        entriesFor(category.copy(id = id)).forEach { insertAudit(it) }
        return id
    }

    @Transaction
    open suspend fun changeCategory(category: Category, entries: List<AuditEntry>) {
        updateCategory(category)
        entries.forEach { insertAudit(it) }
    }

    @Transaction
    open suspend fun addProduct(product: Product, entriesFor: (Product) -> List<AuditEntry>): Long {
        val id = insertProduct(product.copy(id = 0))
        entriesFor(product.copy(id = id)).forEach { insertAudit(it) }
        return id
    }

    @Transaction
    open suspend fun changeProduct(product: Product, entries: List<AuditEntry>) {
        updateProduct(product)
        entries.forEach { insertAudit(it) }
    }

    @Transaction
    open suspend fun addAddOn(option: AddOnOption, entriesFor: (AddOnOption) -> List<AuditEntry>): Long {
        val id = insertAddOn(option.copy(id = 0))
        entriesFor(option.copy(id = id)).forEach { insertAudit(it) }
        return id
    }

    @Transaction
    open suspend fun changeAddOn(option: AddOnOption, entries: List<AuditEntry>) {
        updateAddOn(option)
        entries.forEach { insertAudit(it) }
    }

    @Transaction
    open suspend fun removeAddOn(option: AddOnOption, entries: List<AuditEntry>) {
        deleteAddOn(option)
        entries.forEach { insertAudit(it) }
    }
}
