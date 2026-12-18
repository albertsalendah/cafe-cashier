package com.albertsalendah.cafecashier.data.db

import androidx.room.Dao
import androidx.room.Insert
import androidx.room.Query
import androidx.room.Transaction
import kotlinx.coroutines.flow.Flow

// A saved cart as it is stored, with the saved bill it was opened from (if any), read in one go.
data class StoredCart(
    val cart: SavedCart,
    val lines: List<SavedCartLine>,
    val sale: Sale?,
    val items: List<SaleItem>,
    val options: List<SaleItemOption> = emptyList()   // the add-ons of those items (#13)
)

// Reads and writes the saved cart of one person (H5, Phase 4d). An abstract class so that replaceCart
// and loadFor can be @Transaction methods with a body, the same pattern as SaleWriteDao. The cart of a
// person is removed together with saving their bill or payment by SaleWriteDao.saveSale.
@Dao
abstract class SavedCartDao {

    @Query("SELECT * FROM saved_cart WHERE userId = :userId")
    abstract suspend fun getCart(userId: Long): SavedCart?

    @Query("SELECT * FROM saved_cart_line WHERE userId = :userId ORDER BY id")
    abstract suspend fun getLines(userId: Long): List<SavedCartLine>

    @Query("SELECT * FROM sale WHERE id = :id")
    abstract suspend fun getSale(id: Long): Sale?

    @Query("SELECT * FROM sale_item WHERE saleId = :saleId ORDER BY id")
    abstract suspend fun getItems(saleId: Long): List<SaleItem>

    @Query(
        "SELECT sale_item_option.* FROM sale_item_option INNER JOIN sale_item ON sale_item.id = sale_item_option.saleItemId " +
            "WHERE sale_item.saleId = :saleId ORDER BY sale_item_option.id"
    )
    abstract suspend fun getOptions(saleId: Long): List<SaleItemOption>

    // Every waiting cart and its lines, live (the Bills tab) and once (the closing flow).
    @Query("SELECT * FROM saved_cart ORDER BY updatedAt DESC")
    abstract fun observeCarts(): Flow<List<SavedCart>>

    @Query("SELECT * FROM saved_cart_line ORDER BY id")
    abstract fun observeLines(): Flow<List<SavedCartLine>>

    @Query("SELECT * FROM saved_cart ORDER BY updatedAt DESC")
    abstract suspend fun getAllCarts(): List<SavedCart>

    @Query("SELECT * FROM saved_cart_line ORDER BY id")
    abstract suspend fun getAllLines(): List<SavedCartLine>

    // The change log (N3): a discard writes its row in the same transaction.
    @Insert
    abstract suspend fun insertAudit(entry: AuditEntry): Long

    @Insert
    abstract suspend fun insertCart(cart: SavedCart)

    @Insert
    abstract suspend fun insertLines(lines: List<SavedCartLine>)

    // Deleting the cart deletes its lines too (foreign key cascade).
    @Query("DELETE FROM saved_cart WHERE userId = :userId")
    abstract suspend fun deleteCart(userId: Long)

    // Replaces the person's cart and all its lines, all or nothing.
    @Transaction
    open suspend fun replaceCart(cart: SavedCart, lines: List<SavedCartLine>) {
        deleteCart(cart.userId)
        insertCart(cart)
        if (lines.isNotEmpty()) insertLines(lines.map { it.copy(id = 0L, userId = cart.userId) })
    }

    // Throws the person's cart away and logs it, all or nothing. The cart row may not exist yet (the
    // order was changed less than a moment ago), the log row is written anyway.
    @Transaction
    open suspend fun discardCart(userId: Long, entry: AuditEntry) {
        deleteCart(userId)
        insertAudit(entry)
    }

    // The person's cart with what is needed to put it back (null: they have none).
    @Transaction
    open suspend fun loadFor(userId: Long): StoredCart? {
        val cart = getCart(userId) ?: return null
        val saleId = cart.saleId
        return StoredCart(
            cart = cart,
            lines = getLines(userId),
            sale = saleId?.let { getSale(it) },
            items = if (saleId != null) getItems(saleId) else emptyList(),
            options = if (saleId != null) getOptions(saleId) else emptyList()
        )
    }
}
