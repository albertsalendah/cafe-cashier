package com.albertsalendah.cafecashier.data.db

import androidx.room.Dao
import androidx.room.Delete
import androidx.room.Entity
import androidx.room.Insert
import androidx.room.PrimaryKey
import androidx.room.Query
import androidx.room.Update
import kotlinx.coroutines.flow.Flow

@Entity(tableName = "order_discount")
data class OrderDiscount(
    @PrimaryKey(autoGenerate = true) val id: Long = 0,
    val name: String,
    val percent: Int,                      // whole percent, 1..100 (presets are percent only, #7/#23)
    val archived: Boolean = false          // Phase 3: presets are hidden, never deleted
)

@Dao
interface OrderDiscountDao {
    @Query("SELECT * FROM order_discount ORDER BY name")
    fun observeAll(): Flow<List<OrderDiscount>>

    @Insert
    suspend fun insert(discount: OrderDiscount): Long

    @Update
    suspend fun update(discount: OrderDiscount)

    // Safe to hard-delete for now: sales snapshot the percent they used. Phase 3 replaces this with archiving.
    @Delete
    suspend fun delete(discount: OrderDiscount)
}