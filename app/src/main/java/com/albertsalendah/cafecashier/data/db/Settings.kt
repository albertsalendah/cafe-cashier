package com.albertsalendah.cafecashier.data.db

import androidx.room.Dao
import androidx.room.Entity
import androidx.room.Insert
import androidx.room.OnConflictStrategy
import androidx.room.PrimaryKey
import androidx.room.Query
import androidx.room.Upsert
import com.albertsalendah.cafecashier.domain.DEFAULT_IDLE_LOCK_MINUTES
import kotlinx.coroutines.flow.Flow

// Rounding of the final total to Settings.roundingStep: up to the next step, to the nearest (half up),
// or down to the previous step (#18).
enum class RoundingMode { UP, NEAREST, DOWN }

const val DEFAULT_NEW_DAY_HOUR = 4

@Entity(tableName = "settings")
data class Settings(
    @PrimaryKey val id: Int = 1,           // single row, always id 1
    val storeName: String = "",
    val address: String = "",
    val receiptFooter: String = "",
    val logoPath: String? = null,
    val accentColor: Int? = null,          // ARGB

    // Pricing (design D1). Everything is off by default, which gives the old behaviour.
    val taxPercent: Int = 0,               // whole percent, 0 = no tax
    val pricesIncludeTax: Boolean = false, // true: the tax is inside the menu prices (#14)
    val servicePercent: Int = 0,           // whole percent, 0 = no service charge (#14)
    val serviceOnDineIn: Boolean = true,   // the service charge applies to Dine in (takeaway never)
    val taxOnService: Boolean = false,     // tax is also charged on the service charge
    val roundingStep: Long = 100,          // rupiah; 1 = no rounding
    val roundingMode: RoundingMode = RoundingMode.UP,   // #18
    // Goes up by 1 whenever a pricing setting above is saved with a change (Q47, design D4).
    val pricingVersion: Int = 0,

    // The hour (0..23, café local time) when a new business day starts (Q18, design D8). Sales before
    // it count on the previous date. It never closes or blocks anything.
    val newDayHour: Int = DEFAULT_NEW_DAY_HOUR,

    // Books and counts (Phase 4).
    val handoverEnabled: Boolean = true,   // count and accept the drawer when a different cashier starts
    val countTolerance: Long = 0,          // rupiah; a count difference above this needs a note

    // Idle lock (Phase 5a-2, #8/Q54): minutes without use before the app locks; 0 = off. A new install
    // starts at DEFAULT_IDLE_LOCK_MINUTES; a row that already exists keeps its value (0 before this phase).
    val idleLockMinutes: Int = DEFAULT_IDLE_LOCK_MINUTES,

    // Accounts are always on (Phase 1, N1). The Admin's recovery code, as a salted hash (the code itself is shown once and never stored).
    val recoveryHash: String? = null,
    val recoverySalt: String? = null
)

@Dao
interface SettingsDao {
    @Query("SELECT * FROM settings WHERE id = 1")
    fun observe(): Flow<Settings?>

    @Query("SELECT * FROM settings WHERE id = 1")
    suspend fun get(): Settings?

    @Upsert
    suspend fun upsert(settings: Settings)

    // Call once at app start (from the Application subclass) so the row always exists.
    @Insert(onConflict = OnConflictStrategy.IGNORE)
    suspend fun insertIfAbsent(settings: Settings)
}