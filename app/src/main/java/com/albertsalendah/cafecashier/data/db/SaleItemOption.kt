package com.albertsalendah.cafecashier.data.db

import androidx.room.Dao
import androidx.room.Entity
import androidx.room.ForeignKey
import androidx.room.Index
import androidx.room.PrimaryKey
import androidx.room.Query
import kotlinx.coroutines.flow.Flow

// One chosen add-on on a sale line, with its name and price as they were at sale time (#13).
// Written from Phase 7b on (SaleWriteDao.saveSale). [groupName] is empty until option groups
// (required / single choice, sizes) exist, so they can be added later without redoing the data.
@Entity(
    tableName = "sale_item_option",
    foreignKeys = [
        ForeignKey(
            entity = SaleItem::class,
            parentColumns = ["id"],
            childColumns = ["saleItemId"],
            onDelete = ForeignKey.RESTRICT
        )
    ],
    indices = [Index("saleItemId")]
)
data class SaleItemOption(
    @PrimaryKey(autoGenerate = true) val id: Long = 0,
    val saleItemId: Long,
    val name: String,
    val price: Long,                        // whole rupiah for one unit of the line
    val groupName: String? = null
)

// Read side of the add-ons of a sale (the sale detail, later the receipt). Written by SaleWriteDao.saveSale.
@Dao
interface SaleItemOptionDao {
    // Every add-on of every line of one sale, oldest first.
    @Query(
        "SELECT sale_item_option.* FROM sale_item_option INNER JOIN sale_item ON sale_item.id = sale_item_option.saleItemId " +
            "WHERE sale_item.saleId = :saleId ORDER BY sale_item_option.id"
    )
    fun observeBySale(saleId: Long): Flow<List<SaleItemOption>>
}
