package com.albertsalendah.cafecashier.data.db

import androidx.room.Dao
import androidx.room.Entity
import androidx.room.Insert
import androidx.room.PrimaryKey
import androidx.room.Query
import androidx.room.Update
import com.albertsalendah.cafecashier.domain.StaffPermissions
import com.albertsalendah.cafecashier.domain.UserRole
import com.albertsalendah.cafecashier.domain.UserSummary
import kotlinx.coroutines.flow.Flow

// A person who signs in (accounts are always on). Never deleted: a user who
// leaves is deactivated, so old sales keep pointing at a real row. The PIN is stored as a salted hash
// (see domain/UserRules.kt), never as digits.
@Entity(tableName = "app_user")
data class AppUser(
    @PrimaryKey(autoGenerate = true) val id: Long = 0,
    val name: String,
    val role: UserRole,
    val pinHash: String,
    val pinSalt: String,
    val active: Boolean = true,
    val createdAt: Long,                    // epoch millis

    // Per-person switches for staff (tier 2, Phase 1). An Admin can do all of it anyway.
    // A cap of null while its switch is on means a deliberate "No limit" (the form makes the Admin
    // choose that, with a warning); caps are whole rupiah or whole percent and always > 0 otherwise.
    val canOpenBook: Boolean = true,
    val canAddExpense: Boolean = false,         // drawer expenses only
    val expenseCapEach: Long? = null,           // max for one expense
    val expenseCapPerBook: Long? = null,        // max total of their expenses in one book
    val canApplyDiscount: Boolean = false,
    val discountCapPercent: Int? = null,        // highest preset percent they may choose
    val discountCapPerBook: Long? = null,       // max total of their order discounts in one book (H3)
    val canCloseBook: Boolean = false           // no cap (Q18)
)

/** Who did something, as saved on a sale: the id for linking and the name as it was at that moment. */
data class Actor(val id: Long, val name: String)

fun AppUser.toActor() = Actor(id, name)

fun AppUser.permissions() = StaffPermissions(
    canOpenBook = canOpenBook,
    canAddExpense = canAddExpense,
    expenseCapEach = expenseCapEach,
    expenseCapPerBook = expenseCapPerBook,
    canApplyDiscount = canApplyDiscount,
    discountCapPercent = discountCapPercent,
    discountCapPerBook = discountCapPerBook,
    canCloseBook = canCloseBook
)

fun AppUser.withPermissions(p: StaffPermissions) = copy(
    canOpenBook = p.canOpenBook,
    canAddExpense = p.canAddExpense,
    expenseCapEach = p.expenseCapEach,
    expenseCapPerBook = p.expenseCapPerBook,
    canApplyDiscount = p.canApplyDiscount,
    discountCapPercent = p.discountCapPercent,
    discountCapPerBook = p.discountCapPerBook,
    canCloseBook = p.canCloseBook
)

fun AppUser.toSummary() = UserSummary(id, name, role, active, permissions())

@Dao
interface AppUserDao {
    // Everyone, active first (the Users screen), then by name.
    @Query("SELECT * FROM app_user ORDER BY active DESC, name COLLATE NOCASE")
    fun observeAll(): Flow<List<AppUser>>

    // Only those who may sign in (the lock screen).
    @Query("SELECT * FROM app_user WHERE active = 1 ORDER BY name COLLATE NOCASE")
    fun observeActive(): Flow<List<AppUser>>

    @Query("SELECT * FROM app_user WHERE id = :id")
    suspend fun getById(id: Long): AppUser?

    @Query("SELECT COUNT(*) FROM app_user")
    suspend fun count(): Int

    // For the "add a second Admin" banner (#16c).
    @Query("SELECT COUNT(*) FROM app_user WHERE active = 1 AND role = 'ADMIN'")
    fun observeActiveAdminCount(): Flow<Int>

    @Insert
    suspend fun insert(user: AppUser): Long

    @Update
    suspend fun update(user: AppUser)
}
