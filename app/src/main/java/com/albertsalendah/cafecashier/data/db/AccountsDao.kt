package com.albertsalendah.cafecashier.data.db

import androidx.room.Dao
import androidx.room.Insert
import androidx.room.Query
import androidx.room.Transaction
import androidx.room.Update
import com.albertsalendah.cafecashier.domain.UserRole
import com.albertsalendah.cafecashier.domain.firstAdminEntry

// The first run (N1) touches two tables (the first Admin and the Settings row with the recovery code),
// so it is one all-or-nothing @Transaction, the same pattern as SaleWriteDao.
@Dao
abstract class AccountsDao {

    @Query("SELECT * FROM settings WHERE id = 1")
    abstract suspend fun getSettings(): Settings?

    @Update
    abstract suspend fun updateSettings(settings: Settings)

    @Insert
    abstract suspend fun insertUser(user: AppUser): Long

    @Query("SELECT COUNT(*) FROM app_user")
    abstract suspend fun userCount(): Int

    // The change log (N3): "first Admin created" is written in the same transaction.
    @Insert
    abstract suspend fun insertAudit(entry: AuditEntry): Long

    // Creates the first Admin and saves the recovery code's hash and salt. Returns the new Admin's id,
    // or null (nothing changed) if any user exists already or the Settings row is missing.
    @Transaction
    open suspend fun setUpAccounts(admin: AppUser, recoveryHash: String, recoverySalt: String): Long? {
        if (userCount() > 0) return null
        val settings = getSettings() ?: return null
        val id = insertUser(admin.copy(id = 0, role = UserRole.ADMIN, active = true))
        updateSettings(
            settings.copy(recoveryHash = recoveryHash, recoverySalt = recoverySalt)
        )
        insertAudit(firstAdminEntry(admin.createdAt, id, admin.name))
        return id
    }
}
