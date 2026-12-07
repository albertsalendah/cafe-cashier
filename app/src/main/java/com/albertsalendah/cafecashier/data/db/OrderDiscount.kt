package com.albertsalendah.cafecashier.data.db

import androidx.room.Dao
import androidx.room.Entity
import androidx.room.PrimaryKey
import androidx.room.Query
import kotlinx.coroutines.flow.Flow

@Entity(tableName = "order_discount")
data class OrderDiscount(
    @PrimaryKey(autoGenerate = true) val id: Long = 0,
    val name: String,
    val percent: Int,                      // whole percent, 1..100 (presets are percent only, #7/#23)
    val archived: Boolean = false          // hidden from checkout; never deleted (past sales keep the name and percent)
)

@Dao
interface OrderDiscountDao {
    // Everything, hidden ones too: the checkout checks the preset it was given against this list.
    @Query("SELECT * FROM order_discount ORDER BY name")
    fun observeAll(): Flow<List<OrderDiscount>>

    @Query("SELECT * FROM order_discount WHERE archived = 0 ORDER BY name")
    fun observeActive(): Flow<List<OrderDiscount>>

    @Query("SELECT * FROM order_discount WHERE archived = 1 ORDER BY name")
    fun observeArchived(): Flow<List<OrderDiscount>>

    @Query("SELECT * FROM order_discount")
    suspend fun getAll(): List<OrderDiscount>

    // No delete: a preset is hidden (archived), never removed. Writes go through AuditedWriteDao so
    // each change is logged in the same transaction.
}
