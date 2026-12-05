package com.albertsalendah.cafecashier.data.db

import androidx.room.Entity
import androidx.room.PrimaryKey

// The last bill number given on each business date (Q48, design D2). One row per date; the next bill of
// that date gets lastNumber + 1. Read and written only inside SaleWriteDao.saveSale.
@Entity(tableName = "bill_counter")
data class BillCounter(
    @PrimaryKey val businessDate: Long,     // epoch day
    val lastNumber: Int
)
