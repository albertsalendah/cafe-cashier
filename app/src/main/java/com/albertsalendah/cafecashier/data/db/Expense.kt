package com.albertsalendah.cafecashier.data.db

import androidx.room.Entity
import androidx.room.ForeignKey
import androidx.room.Index
import androidx.room.PrimaryKey

// DAILY_CASH reduces the cash drawer; OPERATIONAL does not.
enum class ExpensePool { DAILY_CASH, OPERATIONAL }

@Entity(
    tableName = "expense",
    foreignKeys = [
        ForeignKey(
            entity = ExpenseCategory::class,
            parentColumns = ["id"],
            childColumns = ["categoryId"],
            onDelete = ForeignKey.RESTRICT
        )
    ],
    indices = [Index("categoryId"), Index("day"), Index("bookId")]
)
data class Expense(
    @PrimaryKey(autoGenerate = true) val id: Long = 0,
    val categoryId: Long,
    val categoryName: String = "",          // the category's name when saved, so a rename never rewrites history (Q45)
    val name: String,
    val unitAmount: Long,                   // whole rupiah
    val quantity: Int,
    val total: Long,                        // unitAmount x quantity, stored so it never changes retroactively
    val pool: ExpensePool,
    val day: Long,                          // business date as an epoch day (design D8)
    val bookId: Long? = null,               // the book it was entered in (Phase 4)
    val photoPath: String? = null,          // optional receipt photo in app storage (Q30)
    val createdAt: Long = 0,                // epoch millis
    val createdById: Long? = null,
    val createdByName: String? = null,
    // Saved although it made the expected drawer cash negative (Q19): flagged, with the reason given.
    val negativeCash: Boolean = false,
    val negativeCashReason: String? = null,
    val expectedCashAfter: Long? = null,    // expected drawer cash right after saving, only when negativeCash
    val cancelled: Boolean = false,         // a wrong expense is cancelled, never deleted
    val cancelledAt: Long? = null,
    val cancelReason: String? = null,
    val cancelledById: Long? = null,
    val cancelledByName: String? = null
)
