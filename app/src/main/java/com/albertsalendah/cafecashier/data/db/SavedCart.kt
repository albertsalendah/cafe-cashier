package com.albertsalendah.cafecashier.data.db

import androidx.room.Entity
import androidx.room.ForeignKey
import androidx.room.Index
import androidx.room.PrimaryKey

// The cart a person is building, saved as it changes so it survives an app kill (H5, Phase 4d). One per
// person. Removed in the same transaction that saves it as a bill or pays it, or when it is discarded.
// A cart is not a sale: it has no bill number. Read and written through SavedCartDao (Phase 4d).
@Entity(
    tableName = "saved_cart",
    foreignKeys = [ForeignKey(entity = AppUser::class, parentColumns = ["id"], childColumns = ["userId"], onDelete = ForeignKey.RESTRICT)]
)
data class SavedCart(
    @PrimaryKey val userId: Long,
    val orderType: OrderType,
    val tableNumber: String = "",
    val customerName: String = "",
    val saleId: Long? = null,               // set when the cart is an opened saved bill
    val saleCreatedAt: Long? = null,
    val nextLineId: Long = 1,
    val updatedAt: Long
)

// One line of a saved cart, the same fields as an order draft line.
@Entity(
    tableName = "saved_cart_line",
    foreignKeys = [ForeignKey(entity = SavedCart::class, parentColumns = ["userId"], childColumns = ["userId"], onDelete = ForeignKey.CASCADE)],
    indices = [Index("userId")]
)
data class SavedCartLine(
    @PrimaryKey(autoGenerate = true) val id: Long = 0,
    val userId: Long,
    val lineId: Long,                       // the draft's own line id
    val productId: Long,
    val categoryId: Long,
    val categoryName: String = "",
    val productName: String,
    val unitPrice: Long,
    val discountPercent: Int,
    val quantity: Int,
    val addOns: String = "",                // chosen add-ons with prices as a JSON text (encodeAddOns); older rows: names joined by ", "
    val note: String? = null,
    val itemId: Long? = null,               // the SaleItem id when the line came from a saved bill
    val cancelled: Boolean = false
)
