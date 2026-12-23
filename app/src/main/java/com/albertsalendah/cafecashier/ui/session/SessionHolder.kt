package com.albertsalendah.cafecashier.ui.session

import com.albertsalendah.cafecashier.data.db.Actor
import com.albertsalendah.cafecashier.data.db.AppUser
import com.albertsalendah.cafecashier.data.db.AppUserDao
import com.albertsalendah.cafecashier.data.db.toActor
import com.albertsalendah.cafecashier.data.db.toSummary
import com.albertsalendah.cafecashier.domain.Access
import com.albertsalendah.cafecashier.domain.UserRole
import com.albertsalendah.cafecashier.domain.UserSummary
import com.albertsalendah.cafecashier.domain.resolveAccess
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.map

// Who is signed in. One instance for the whole app (CafeCashierApp.session). It keeps only the user's
// id, in memory: killing or restarting the app locks it again, on purpose (a shared café phone).
// What the app shows is worked out by [access] from the users and that id, so a user who is
// deactivated, or whose role or switches change, is affected at once.
//
// View models never keep the person they were created with: they ask [currentActor] / [currentUser]
// at the moment of the action, because someone else may have signed in since.
//
// [onSignedIn] and [onSignedOut] tell the saved cart keeper to show that person's cart or to keep it and
// empty the screen's order (the app passes SavedCartKeeper::signedIn and ::signedOut).
class SessionHolder(
    private val appUserDao: AppUserDao,
    private val onSignedIn: (Long) -> Unit,
    private val onSignedOut: () -> Unit
) {
    private val signedInId = MutableStateFlow<Long?>(null)
    private val setupHold = MutableStateFlow(false)

    val access: Flow<Access> = combine(
        appUserDao.observeAll(),
        signedInId,
        setupHold
    ) { users, id, hold ->
        resolveAccess(users = users.map { it.toSummary() }, signedInId = id, setupHold = hold)
    }.distinctUntilChanged()

    /** The signed-in person as stored right now; null while locked (or deactivated). Live. */
    val currentUser: Flow<UserSummary?> = combine(appUserDao.observeAll(), signedInId) { users, id ->
        users.firstOrNull { it.id == id && it.active }?.toSummary()
    }.distinctUntilChanged()

    /** Whether the signed-in person is an Admin, live (false while locked). */
    val isAdmin: Flow<Boolean> = currentUser.map { it?.role == UserRole.ADMIN }
        .distinctUntilChanged()

    /** The signed-in person's row, read now; null while locked or if they were deactivated. */
    suspend fun currentAppUser(): AppUser? =
        signedInId.value?.let { appUserDao.getById(it) }?.takeIf { it.active }

    /**
     * The signed-in person, read now, but only if they are an Admin; null while locked, deactivated or staff.
     * Every action only an Admin may do asks this at the moment of the action (rule #6), not just the screen.
     */
    suspend fun requireAdmin(): AppUser? = currentAppUser()?.takeIf { it.role == UserRole.ADMIN }

    /** Who to stamp on a sale or an expense right now (id and name as they are at this moment). */
    suspend fun currentActor(): Actor? = currentAppUser()?.toActor()

    /** Call only after the PIN was checked (or the recovery code and a new PIN were accepted). */
    fun signIn(userId: Long) {
        signedInId.value = userId
        onSignedIn(userId)
    }

    /** The Lock button. Also called by the lock screen itself, so a stale id can never sign anyone in again. */
    fun signOut() {
        if (signedInId.value == null) return
        signedInId.value = null
        onSignedOut()
    }

    /** After a restore or at first run: forget who was signed in. */
    fun reset() {
        signedInId.value = null
        onSignedOut()
    }

    /**
     * Keeps the first-run screen up while the first Admin has been created but has not yet saved the
     * recovery code (otherwise the lock screen would appear at once and the one-time code would be lost).
     */
    fun holdForSetup(on: Boolean) {
        setupHold.value = on
    }
}
