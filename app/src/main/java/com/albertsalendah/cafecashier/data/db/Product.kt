package com.albertsalendah.cafecashier.data.db

import androidx.room.Dao
import androidx.room.Entity
import androidx.room.ForeignKey
import androidx.room.Index
import androidx.room.Insert
import androidx.room.PrimaryKey
import androidx.room.Query
import androidx.room.Update
import kotlinx.coroutines.flow.Flow

@Entity(
    tableName = "product",
    foreignKeys = [
        ForeignKey(
            entity = Category::class,
            parentColumns = ["id"],
            childColumns = ["categoryId"],
            onDelete = ForeignKey.RESTRICT
        )
    ],
    indices = [Index("categoryId")]
)
data class Product(
    @PrimaryKey(autoGenerate = true) val id: Long = 0,
    val categoryId: Long,
    val name: String,
    val price: Long,                       // whole rupiah
    val imagePath: String? = null,         // file path in app storage
    val discountPercent: Int = 0,          // whole percent, 0 = no discount
    val discountStartDay: Long? = null,    // epoch day, inclusive
    val discountEndDay: Long? = null,      // epoch day, inclusive (business date, design D8)
    val sortOrder: Int = 0,                // manual order in the menu (#25, Phase 7); ties sort by name
    val archived: Boolean = false
)

@Dao
interface ProductDao {
    @Query("SELECT * FROM product WHERE archived = 0 AND categoryId = :categoryId ORDER BY sortOrder, name")
    fun observeActiveByCategory(categoryId: Long): Flow<List<Product>>

    // For the "Show hidden" list, so hidden products can be restored.
    @Query("SELECT * FROM product WHERE archived = 1 AND categoryId = :categoryId ORDER BY sortOrder, name")
    fun observeArchivedByCategory(categoryId: Long): Flow<List<Product>>

    // Used to block archiving a category that still has active products.
    @Query("SELECT COUNT(*) FROM product WHERE categoryId = :categoryId AND archived = 0")
    suspend fun countActiveInCategory(categoryId: Long): Int

    @Query("SELECT * FROM product WHERE id = :id")
    suspend fun getById(id: Long): Product?

    // Every visible product of every category: product names are unique among them (H4).
    @Query("SELECT * FROM product WHERE archived = 0")
    fun observeAllActive(): Flow<List<Product>>

    @Query("SELECT * FROM product WHERE archived = 0")
    suspend fun getAllActive(): List<Product>

    // The highest manual order number in use in a category (hidden ones included); 0 while nothing was moved (#25).
    @Query("SELECT COALESCE(MAX(sortOrder), 0) FROM product WHERE categoryId = :categoryId")
    suspend fun maxSortOrder(categoryId: Long): Int

    @Insert
    suspend fun insert(product: Product): Long

    // Room runs a list update in one transaction (used to rewrite the manual order, #25).
    @Update
    suspend fun updateAll(products: List<Product>)

    // Archiving = update with archived = true. Products are never deleted.
    @Update
    suspend fun update(product: Product)
}