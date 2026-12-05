package com.albertsalendah.cafecashier.data.db

import androidx.room.Dao
import androidx.room.Entity
import androidx.room.Index
import androidx.room.Insert
import androidx.room.PrimaryKey
import androidx.room.Query
import androidx.room.Update
import kotlinx.coroutines.flow.Flow

enum class SaleStatus { OPEN, PAID, CANCELLED }

enum class OrderType { DINE_IN, TAKEAWAY }

enum class PaymentMethod { CASH }

@Entity(
    tableName = "sale",
    indices = [
        Index("status"),
        Index("paidAt"),
        Index("paidBusinessDate"),
        Index("cancelledBusinessDate"),
        Index("bookId"),
        // Safety net for the bill number (design D2): one number per business date, never twice.
        Index(value = ["businessDate", "billNumber"], unique = true)
    ]
)
data class Sale(
    @PrimaryKey(autoGenerate = true) val id: Long = 0,     // hidden running id; people see the bill number
    val status: SaleStatus = SaleStatus.OPEN,
    val orderType: OrderType,
    val tableNumber: String? = null,
    val customerName: String? = null,
    val createdAt: Long,                    // epoch millis
    val paidAt: Long? = null,               // epoch millis (the day it counts on is paidBusinessDate)
    val cancelledAt: Long? = null,          // cancel time of an open bill, or void time of a paid sale
    val cancelReason: String? = null,
    val paymentMethod: PaymentMethod? = null,   // null until paid
    val cashReceived: Long? = null,
    val changeAmount: Long? = null,

    // Bill number (Q48, design D2): "#17 · 1 Dec". Given once, when the row is first inserted, by
    // SaleWriteDao.saveSale; never changed afterwards (paying, editing, carrying over and voiding keep it).
    // [businessDate] is the epoch day of the café's business date at that moment (new-day hour applied).
    val billNumber: Int = 0,
    val businessDate: Long = 0,

    // The business date the sale counts on in Sales, Cash and Reports, stamped by SaleWriteDao when the sale
    // is paid ([paidBusinessDate]) or when an unpaid bill is cancelled ([cancelledBusinessDate]). Stored,
    // never worked out again from the time, so changing the new-day hour later never moves old sales to
    // another day. A bill saved before the new-day hour and paid after it keeps its bill date in
    // [businessDate] but counts on the day it was paid.
    val paidBusinessDate: Long? = null,
    val cancelledBusinessDate: Long? = null,

    // Books (Phase 4). [bookId] is the book the sale was paid in (null while open). A bill that was carried
    // over at a book close keeps the book it came from in [carriedFromBookId].
    val bookId: Long? = null,
    val carriedFromBookId: Long? = null,

    // Amounts, all whole rupiah (design D1). Both identities always hold:
    //   subtotal - productDiscountTotal - orderDiscountAmount = D (the discounted amount)
    //   total = netAmount + taxAmount + serviceAmount + rounding
    val subtotal: Long = 0,                 // gross: sum of qty x (unit price + add-ons), before any discount
    val productDiscountTotal: Long = 0,
    val orderDiscountPercent: Int? = null,  // the preset's percent as applied to this sale (null = none)
    val orderDiscountName: String? = null,  // the preset's name as it was then (Phase 3 fills it)
    val orderDiscountByStaff: Boolean = false,  // chosen by a staff member: flagged, counts toward their cap (H3)
    val orderDiscountAmount: Long = 0,
    val netAmount: Long = 0,                // net sales: after discounts, without tax, service and rounding
    val taxPercent: Int = 0,                // whole percent, snapshot of the setting at sale time
    val pricesIncludeTax: Boolean = false,  // snapshot: tax was worked out from inside the prices
    val taxAmount: Long = 0,                // goods tax + tax on the service charge
    val serviceTaxAmount: Long = 0,         // the part of taxAmount charged on the service charge
    val servicePercent: Int = 0,            // snapshot; 0 when no service charge applied (takeaway, or off)
    val serviceAmount: Long = 0,
    val rounding: Long = 0,                 // signed: + rounded up, - rounded down
    val total: Long = 0,
    // Settings.pricingVersion when the sale was last saved. An open bill whose number differs from the
    // current one is marked "amount may change at payment" (Q47, design D4).
    val pricingVersion: Int = 0,

    // Who handled the sale. The name is saved as it was at that moment, so renaming or deactivating a
    // user never changes history.
    val createdById: Long? = null,
    val createdByName: String? = null,
    val paidById: Long? = null,
    val paidByName: String? = null,
    val cancelledById: Long? = null,          // who cancelled the open bill, or voided the paid sale
    val cancelledByName: String? = null
)

// No delete: a wrong sale is cancelled (status CANCELLED + reason) and stays in the history.
@Dao
interface SaleDao {
    @Query("SELECT * FROM sale WHERE id = :id")
    suspend fun getById(id: Long): Sale?

    @Query("SELECT * FROM sale WHERE id = :id")
    fun observeById(id: Long): Flow<Sale?>

    @Query("SELECT * FROM sale WHERE status = :status ORDER BY createdAt DESC")
    fun observeByStatus(status: SaleStatus): Flow<List<Sale>>

    // Days are business dates (epoch days), both ends included. Each sale counts on the day stamped on it
    // when it was paid (paidBusinessDate), never on a day worked out from its time.
    @Query(
        "SELECT * FROM sale WHERE status = 'PAID' " +
            "AND paidBusinessDate >= :fromDay AND paidBusinessDate <= :toDay ORDER BY paidAt"
    )
    fun observePaidOnDays(fromDay: Long, toDay: Long): Flow<List<Sale>>

    // COALESCE so a day with no cash sales gives 0, not NULL (the old app crashed here).
    @Query(
        "SELECT COALESCE(SUM(total), 0) FROM sale " +
            "WHERE status = 'PAID' AND paymentMethod = 'CASH' AND paidBusinessDate = :day"
    )
    suspend fun sumCashPaidOnDay(day: Long): Long

    // Sales history for one day: everything paid on it, whether it is still PAID or was voided later
    // (CANCELLED with a paidAt), plus bills that were cancelled on it without ever being paid. Newest first.
    @Query(
        "SELECT * FROM sale WHERE " +
            "(paidAt IS NOT NULL AND status IN ('PAID', 'CANCELLED') AND paidBusinessDate = :day) " +
            "OR (status = 'CANCELLED' AND paidAt IS NULL AND cancelledBusinessDate = :day) " +
            "ORDER BY COALESCE(paidAt, cancelledAt) DESC, id DESC"
    )
    fun observeHistoryOnDay(day: Long): Flow<List<Sale>>

    // Sales that were paid in the range and voided afterwards. Reports list them apart from the totals.
    @Query(
        "SELECT * FROM sale WHERE status = 'CANCELLED' AND paidAt IS NOT NULL " +
            "AND paidBusinessDate >= :fromDay AND paidBusinessDate <= :toDay ORDER BY paidAt"
    )
    fun observeVoidedOnDays(fromDay: Long, toDay: Long): Flow<List<Sale>>

    // Same sum as above, but live: the Cash tab's closing view updates when a payment comes in.
    @Query(
        "SELECT COALESCE(SUM(total), 0) FROM sale " +
            "WHERE status = 'PAID' AND paymentMethod = 'CASH' AND paidBusinessDate = :day"
    )
    fun observeCashPaidTotalOnDay(day: Long): Flow<Long>

    @Insert
    suspend fun insert(sale: Sale): Long

    @Update
    suspend fun update(sale: Sale)
}
