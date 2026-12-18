package com.albertsalendah.cafecashier.data.db

import androidx.room.Dao
import androidx.room.Entity
import androidx.room.Insert
import androidx.room.PrimaryKey
import androidx.room.Query
import androidx.room.Update
import kotlinx.coroutines.flow.Flow

@Entity(tableName = "category")
data class Category(
    @PrimaryKey(autoGenerate = true) val id: Long = 0,
    val name: String,
    val sortOrder: Int = 0,
    val archived: Boolean = false
)

@Dao
interface CategoryDao {
    @Query("SELECT * FROM category WHERE archived = 0 ORDER BY sortOrder, name")
    fun observeActive(): Flow<List<Category>>

    // For the "Show hidden" list, so hidden categories can be restored.
    @Query("SELECT * FROM category WHERE archived = 1 ORDER BY sortOrder, name")
    fun observeArchived(): Flow<List<Category>>

    @Query("SELECT * FROM category WHERE id = :id")
    suspend fun getById(id: Long): Category?

    // Every visible category, for the name check (H4) when one is added, renamed or restored.
    @Query("SELECT * FROM category WHERE archived = 0")
    suspend fun getAllActive(): List<Category>

    // The highest manual order number in use (hidden ones included); 0 while nothing was ever moved (#25).
    @Query("SELECT COALESCE(MAX(sortOrder), 0) FROM category")
    suspend fun maxSortOrder(): Int

    @Insert
    suspend fun insert(category: Category): Long

    // Room runs a list update in one transaction (used to rewrite the manual order, #25).
    @Update
    suspend fun updateAll(categories: List<Category>)

    // Archiving = update with archived = true. Categories are never deleted.
    @Update
    suspend fun update(category: Category)
}