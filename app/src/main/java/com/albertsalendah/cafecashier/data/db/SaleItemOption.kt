package com.albertsalendah.cafecashier.data.db

import androidx.room.Entity
import androidx.room.ForeignKey
import androidx.room.Index
import androidx.room.PrimaryKey

// One chosen add-on on a sale line, with its name and price as they were at sale time (#13).
// Written from Phase 7 on; the DAO comes with that phase. [groupName] is empty until option groups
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
