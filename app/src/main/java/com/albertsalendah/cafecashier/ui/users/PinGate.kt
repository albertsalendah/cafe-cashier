package com.albertsalendah.cafecashier.ui.users

import com.albertsalendah.cafecashier.data.db.AppUser
import com.albertsalendah.cafecashier.domain.PinAttempts
import com.albertsalendah.cafecashier.domain.attemptKeyForUser
import com.albertsalendah.cafecashier.domain.verifySecret
import com.albertsalendah.cafecashier.domain.waitSeconds
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext

/** The answer of [PinGate.check]. */
sealed interface PinResult {
    data object Ok : PinResult
    data object Wrong : PinResult
    data class Locked(val seconds: Long) : PinResult
}

/** The app's wrong-PIN counters, set once when the app starts (see CafeCashierApp). */
object PinGates {
    lateinit var attempts: PinAttempts
}

/**
 * "Type your PIN again" for a risky action (findings §2, H2): checks the signed-in person's own PIN. After a
 * few wrong tries the same waiting times as the lock screen apply. The count is the one the lock screen uses
 * (kept on the phone, per person, [PinAttempts]), so leaving a screen or killing the app does not reset it
 * (G4.5). The PIN is never kept.
 */
class PinGate(private val attempts: PinAttempts = PinGates.attempts) {

    suspend fun check(user: AppUser, pin: String): PinResult = withContext(Dispatchers.Default) {
        val key = attemptKeyForUser(user.id)
        val wait = attempts.remainingMillis(key)
        if (wait > 0) return@withContext PinResult.Locked(waitSeconds(wait))
        if (!verifySecret(pin, user.pinSalt, user.pinHash)) {
            attempts.recordFailure(key)
            return@withContext PinResult.Wrong
        }
        attempts.recordSuccess(key)
        PinResult.Ok
    }
}
