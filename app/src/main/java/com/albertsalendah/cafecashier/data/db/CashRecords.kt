package com.albertsalendah.cafecashier.data.db

import androidx.room.Entity
import androidx.room.ForeignKey
import androidx.room.Index
import androidx.room.PrimaryKey

// The money records around a book (findings §4, Phase 4). Every record keeps who made it (id + name as it was) and when. None is ever edited or deleted.

enum class CountKind {
    HANDOVER_OUT,   // the outgoing cashier counts and locks
    HANDOVER_IN,    // the incoming cashier accepts or disputes (or counts alone when there was no outgoing count)
    CLOSE           // the blind count at closing
}

enum class HandoverResult { ACCEPTED, DISPUTED }

// One blind count of the drawer (Q10-Q12, N5, H1).
@Entity(
    tableName = "count_record",
    foreignKeys = [ForeignKey(entity = Book::class, parentColumns = ["id"], childColumns = ["bookId"], onDelete = ForeignKey.RESTRICT)],
    indices = [Index("bookId")]
)
data class CountRecord(
    @PrimaryKey(autoGenerate = true) val id: Long = 0,
    val bookId: Long,
    val kind: CountKind,
    val at: Long,
    val byId: Long? = null,
    val byName: String? = null,
    val expected: Long,                     // what the app expected at that moment
    val counted: Long,                      // what was typed
    val note: String? = null,               // required when the difference is above the tolerance
    val handoverResult: HandoverResult? = null,     // HANDOVER_IN only
    val noOutgoingCount: Boolean = false            // HANDOVER_IN only: the outgoing cashier never counted (H1)
)

enum class CashDirection { IN, OUT }

enum class CashMovementReason { OWNER_WITHDRAWAL, BANK_DEPOSIT, CHANGE_TOP_UP, OWNER_DEPOSIT, OTHER }

// Cash put into or taken out of the drawer, Admin only (Q14, Q15).
@Entity(
    tableName = "cash_movement",
    foreignKeys = [ForeignKey(entity = Book::class, parentColumns = ["id"], childColumns = ["bookId"], onDelete = ForeignKey.RESTRICT)],
    indices = [Index("bookId")]
)
data class CashMovement(
    @PrimaryKey(autoGenerate = true) val id: Long = 0,
    val bookId: Long,
    val direction: CashDirection,
    val amount: Long,                       // > 0
    val reason: CashMovementReason,
    val note: String,                       // required
    val at: Long,
    val byId: Long? = null,
    val byName: String? = null,
    val expectedCashAfter: Long? = null     // set only when this cash out took the drawer below zero (Q19)
)

enum class CorrectionKind {
    OPENING_CASH,       // opening cash fixed after the first sale
    CASH_COUNT,         // a wrong count in an earlier book
    EXPENSE_MISSING,    // an expense found after its book closed (Q27)
    EXPENSE_CANCELLED,  // an expense of a closed book cancelled (reversing entry)
    OTHER
}

// A correction entry, Admin only with the Admin PIN (Q23-Q27). It lives in the book where it is entered
// ([bookId], always the open one) and may point back to the old book it corrects ([forBookId]).
@Entity(
    tableName = "correction_entry",
    foreignKeys = [ForeignKey(entity = Book::class, parentColumns = ["id"], childColumns = ["bookId"], onDelete = ForeignKey.RESTRICT)],
    indices = [Index("bookId"), Index("forBookId")]
)
data class CorrectionEntry(
    @PrimaryKey(autoGenerate = true) val id: Long = 0,
    val bookId: Long,
    val forBookId: Long? = null,
    val kind: CorrectionKind,
    val amount: Long,                       // signed: + more cash expected, - less
    // "Did the money move today?" (Q27): true changes today's expected cash, false only fixes the record.
    // null where the question does not apply.
    val moneyMovedToday: Boolean? = null,
    val expenseId: Long? = null,            // the expense it adds or cancels, if any
    val note: String,                       // required
    val at: Long,
    val byId: Long? = null,
    val byName: String? = null
)

// A refund of a paid sale, Admin only (#2 option C, Q26, Q43). Counted in the book and on the date where it
// is issued; the original sale is never changed. The split copies the original sale's exact split for a
// whole-sale refund, so net sales, tax, service and the total all go down by the right amounts.
@Entity(
    tableName = "refund",
    foreignKeys = [
        ForeignKey(entity = Sale::class, parentColumns = ["id"], childColumns = ["saleId"], onDelete = ForeignKey.RESTRICT),
        ForeignKey(entity = Book::class, parentColumns = ["id"], childColumns = ["bookId"], onDelete = ForeignKey.RESTRICT)
    ],
    indices = [Index("saleId"), Index("bookId"), Index("at")]
)
data class Refund(
    @PrimaryKey(autoGenerate = true) val id: Long = 0,
    val saleId: Long,
    val bookId: Long,
    val amount: Long,                       // cash handed back; = net + tax + service + rounding below
    val netAmount: Long,
    val taxAmount: Long,
    val serviceAmount: Long,
    val rounding: Long,
    val reason: String,                     // required
    val at: Long,
    val businessDate: Long,                 // epoch day
    val byId: Long? = null,
    val byName: String? = null,
    val expectedCashAfter: Long? = null     // set only when this refund took the drawer below zero (Q19, 4c-3b)
)
