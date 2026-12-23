package com.albertsalendah.cafecashier.data.db

import androidx.room.Dao
import androidx.room.Insert
import androidx.room.Query
import androidx.room.Transaction
import androidx.room.Update
import androidx.room.Upsert
import com.albertsalendah.cafecashier.domain.AuditWho
import com.albertsalendah.cafecashier.domain.UserRole
import com.albertsalendah.cafecashier.domain.billCancelledEntry
import com.albertsalendah.cafecashier.domain.saleVoidedEntry
import com.albertsalendah.cafecashier.domain.staffDiscountEntry

// Writes a sale together with its lines, all or nothing. An abstract class (not an interface like
// SaleDao) so that saveSale and cancelOpenSale can be @Transaction methods with a body, the same
// pattern as ExpenseCategoryDao. Every write of a sale goes through here (bill number, book, who did it); SaleDao only reads.
@Dao
abstract class SaleWriteDao {

    @Query("SELECT * FROM sale WHERE id = :id")
    abstract suspend fun getSale(id: Long): Sale?

    @Query("SELECT * FROM sale_item WHERE saleId = :saleId ORDER BY id")
    abstract suspend fun getItems(saleId: Long): List<SaleItem>

    @Insert
    abstract suspend fun insertSale(sale: Sale): Long

    @Update
    abstract suspend fun updateSale(sale: Sale)

    @Insert
    abstract suspend fun insertItems(items: List<SaleItem>): List<Long>

    // The add-ons chosen on the lines of a sale (#13, sale_item_option).
    @Query(
        "SELECT sale_item_option.* FROM sale_item_option INNER JOIN sale_item ON sale_item.id = sale_item_option.saleItemId " +
            "WHERE sale_item.saleId = :saleId ORDER BY sale_item_option.id"
    )
    abstract suspend fun getOptions(saleId: Long): List<SaleItemOption>

    @Insert
    abstract suspend fun insertOptions(options: List<SaleItemOption>)

    @Query("DELETE FROM sale_item_option WHERE saleItemId IN (:itemIds)")
    abstract suspend fun deleteOptionsOf(itemIds: List<Long>)

    @Update
    abstract suspend fun updateItems(items: List<SaleItem>)

    // The change log (N3): rows about a cancel, a void or a staff discount are written in the same
    // transaction as the change itself.
    @Insert
    abstract suspend fun insertAudit(entry: AuditEntry): Long

    // The open book, for stamping a payment (Phase 4a).
    @Query("SELECT * FROM book WHERE status = 'OPEN' LIMIT 1")
    abstract suspend fun getOpenBook(): Book?

    // A sale with a refund is never voided: the same money would be undone twice (Phase 4c-3b).
    @Query("SELECT COUNT(*) FROM refund WHERE saleId = :saleId")
    abstract suspend fun refundCount(saleId: Long): Int

    @Query("SELECT lastNumber FROM bill_counter WHERE businessDate = :businessDate")
    abstract suspend fun lastBillNumber(businessDate: Long): Int?

    @Upsert
    abstract suspend fun upsertBillCounter(counter: BillCounter)

    // The person's waiting cart goes away in the same transaction that saves it as a bill or a payment
    // (H5, Phase 4d). Its lines go with it (foreign key cascade).
    @Query("DELETE FROM saved_cart WHERE userId = :userId")
    abstract suspend fun deleteSavedCart(userId: Long)

    // Saves a bill or a payment. [sale].id == 0 inserts a new sale with its lines; otherwise the
    // existing sale and its lines are updated (lines with id 0 are new ones), but only while that
    // sale is still OPEN. Returns the sale id, or null (nothing changed) if the sale is no longer
    // open, for example already paid or cancelled.
    //
    // Bill number (design D2): a new sale gets the next number of [businessDate] (the business date
    // right now), counted in bill_counter inside this same transaction, so two saves can never get the
    // same number and a number is never reused (a cancelled or voided bill keeps its own). An update
    // never touches the number, the business date or who created the sale, whatever [sale] says.
    //
    // Book (Phase 4a): a payment needs an open book (the one accepted exception to "never block selling",
    // findings §1). A PAID [sale] is stamped with the open book's id; with no open book nothing is saved
    // and NoOpenBookException is thrown (the transaction rolls back). A bill saved unpaid needs no book and
    // stays out of every book until it is paid.
    //
    // Saved cart (H5): [cartOwnerId] is the person whose cart this order came from. Their saved cart is
    // deleted in this same transaction, so a bill or payment and its waiting cart can never both exist.
    // Nothing is deleted when the save returns null.
    //
    // Add-ons (#13): [options] holds, for each of [items] in the same order, the add-ons chosen on that line.
    // They are written in this same transaction: the rows of a line that is updated are replaced by the
    // given ones. An empty [options] (a caller that has none) leaves the add-on rows alone.
    //
    // Day it counts on: when [sale] is PAID (a direct payment or paying a saved bill), [businessDate] is
    // also stamped as its paidBusinessDate, so Sales, Cash and Reports count it on that day for good.
    @Transaction
    open suspend fun saveSale(
        sale: Sale,
        items: List<SaleItem>,
        businessDate: Long,
        cartOwnerId: Long? = null,
        options: List<List<SaleItemOption>> = emptyList()
    ): Long? {
        val paying = sale.status == SaleStatus.PAID
        val bookId = if (paying) (getOpenBook() ?: throw NoOpenBookException()).id else null
        if (sale.id == 0L) {
            val number = (lastBillNumber(businessDate) ?: 0) + 1
            upsertBillCounter(BillCounter(businessDate = businessDate, lastNumber = number))
            val id = insertSale(
                sale.copy(
                    billNumber = number,
                    businessDate = businessDate,
                    paidBusinessDate = if (sale.status == SaleStatus.PAID) businessDate else null,
                    bookId = bookId,
                    cancelledBusinessDate = null
                )
            )
            val itemIds = insertItems(items.map { it.copy(id = 0L, saleId = id) })
            writeItemOptions(itemIds, options)
            if (sale.status == SaleStatus.PAID) staffDiscountEntry(sale.copy(id = id))?.let { insertAudit(it) }
            cartOwnerId?.let { deleteSavedCart(it) }
            return id
        }
        val existing = getSale(sale.id) ?: return null
        if (existing.status != SaleStatus.OPEN) return null
        updateSale(
            sale.copy(
                billNumber = existing.billNumber,
                businessDate = existing.businessDate,
                createdAt = existing.createdAt,
                createdById = existing.createdById,
                createdByName = existing.createdByName,
                carriedFromBookId = existing.carriedFromBookId,
                paidBusinessDate = if (sale.status == SaleStatus.PAID) businessDate else null,
                bookId = bookId,
                cancelledBusinessDate = null
            )
        )
        val savedAt = items.indices.filter { items[it].id != 0L }
        val addedAt = items.indices.filter { items[it].id == 0L }
        updateItems(savedAt.map { items[it].copy(saleId = sale.id) })
        val addedIds = insertItems(addedAt.map { items[it].copy(saleId = sale.id) })
        val itemIds = MutableList(items.size) { 0L }
        savedAt.forEach { itemIds[it] = items[it].id }
        addedAt.forEachIndexed { n, at -> itemIds[at] = addedIds[n] }
        writeItemOptions(itemIds, options)
        if (sale.status == SaleStatus.PAID) staffDiscountEntry(sale)?.let { insertAudit(it) }
        cartOwnerId?.let { deleteSavedCart(it) }
        return sale.id
    }

    // Replaces the add-on rows of the lines [itemIds] (in the order of [options]) with [options]. Called inside
    // saveSale's transaction. Nothing happens when [options] is empty or does not fit the lines.
    open suspend fun writeItemOptions(itemIds: List<Long>, options: List<List<SaleItemOption>>) {
        if (options.isEmpty() || options.size != itemIds.size) return
        deleteOptionsOf(itemIds)
        val rows = itemIds.indices.flatMap { n -> options[n].map { it.copy(id = 0L, saleItemId = itemIds[n]) } }
        if (rows.isNotEmpty()) insertOptions(rows)
    }

    // Cancels an open bill: status CANCELLED with the reason and time (and who did it, if known).
    // [businessDate] (the business date right now) is stamped as the day the cancel shows on in Sales.
    // Its lines and amounts stay as they were last saved. Returns false (nothing changed) if the
    // sale is not open.
    @Transaction
    open suspend fun cancelOpenSale(
        saleId: Long,
        reason: String,
        now: Long,
        businessDate: Long,
        by: Actor? = null,
        byRole: UserRole? = null
    ): Boolean {
        val existing = getSale(saleId) ?: return false
        if (existing.status != SaleStatus.OPEN) return false
        updateSale(
            existing.copy(
                status = SaleStatus.CANCELLED,
                cancelledAt = now,
                cancelledBusinessDate = businessDate,
                cancelReason = reason,
                cancelledById = by?.id,
                cancelledByName = by?.name
            )
        )
        insertAudit(billCancelledEntry(now, by?.let { AuditWho(it.id, it.name, byRole) }, existing, reason))
        return true
    }

    // A paid sale can be voided only while its own book is still open (findings Q43); after that only a
    // refund (Phase 4c) can undo it. A sale with no book (paid before books existed) cannot be voided.
    // Voids a PAID sale: status CANCELLED with the reason and time. Its paid time, payment details,
    // lines and amounts stay as they were, so the history still shows what was voided and when it was
    // paid. Every sum only counts PAID sales, so it drops out of the cash and the reports by itself.
    // It stays listed on the day it was paid (paidBusinessDate is kept).
    // Returns false (nothing changed) if the sale is not PAID, so a second tap can't void it twice.
    @Transaction
    open suspend fun voidPaidSale(
        saleId: Long,
        reason: String,
        now: Long,
        by: Actor? = null,
        byRole: UserRole? = null
    ): Boolean {
        val existing = getSale(saleId) ?: return false
        if (existing.status != SaleStatus.PAID) return false
        val openBook = getOpenBook()
        if (existing.bookId == null || existing.bookId != openBook?.id) return false
        if (refundCount(saleId) > 0) return false
        updateSale(
            existing.copy(
                status = SaleStatus.CANCELLED,
                cancelledAt = now,
                cancelReason = reason,
                cancelledById = by?.id,
                cancelledByName = by?.name
            )
        )
        insertAudit(saleVoidedEntry(now, by?.let { AuditWho(it.id, it.name, byRole) }, existing, reason))
        return true
    }
}
