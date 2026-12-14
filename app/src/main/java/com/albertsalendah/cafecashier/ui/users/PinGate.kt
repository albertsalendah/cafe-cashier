package com.albertsalendah.cafecashier.ui.users

import android.os.SystemClock
import com.albertsalendah.cafecashier.data.db.AppUser
import com.albertsalendah.cafecashier.domain.remainingLockoutMillis
import com.albertsalendah.cafecashier.domain.verifySecret
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext

/** The answer of [PinGate.check]. */
sealed interface PinResult {
    data object Ok : PinResult
    data object Wrong : PinResult
    data class Locked(val seconds: Long) : PinResult
}

/**
 * "Type your PIN again" for a risky action (findings §2, H2): checks the signed-in person's own PIN. After a
 * few wrong tries the same waiting times as the lock screen apply (the count lives in this object, so one
 * per screen / view model). The PIN is never kept. The waiting time counts on the time-since-boot clock, so
 * changing the phone's time does not shorten it.
 */
class PinGate(private val now: () -> Long = SystemClock::elapsedRealtime) {
    private var failed = 0
    private var lastFailureAt = 0L

    suspend fun check(user: AppUser, pin: String): PinResult {
        val wait = remainingLockoutMillis(failed, lastFailureAt, now())
        if (wait > 0) return PinResult.Locked((wait + 999) / 1000)
        val ok = withContext(Dispatchers.Default) { verifySecret(pin, user.pinSalt, user.pinHash) }
        if (!ok) {
            failed++
            lastFailureAt = now()
            return PinResult.Wrong
        }
        failed = 0
        return PinResult.Ok
    }
}
