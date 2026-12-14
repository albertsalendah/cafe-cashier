package com.albertsalendah.cafecashier.domain

// Remembers wrong PIN (and recovery code) tries and applies the waiting times of lockoutSeconds()
// (UserRules.kt). The state sits behind AttemptStore so the real app can keep it in SharedPreferences
// (it must survive the app being killed, or killing it would reset the lockout) while the tests use a map.
//
// The waiting time is measured with the phone's "time since boot" clock (SystemClock.elapsedRealtime),
// which setting the date or time cannot move, so changing the clock does not shorten a wait. That
// clock starts again at every restart of the phone: after one, the wall clock is the fallback, and a
// wall clock that went back counts as no time passed. The wait is capped at its normal length, so
// nobody is ever locked out for longer than that. Like the PIN itself this stops casual guessing, not
// a determined person (who can still restart the phone and then set the clock forward).

data class AttemptState(
    val failed: Int = 0,
    val lastFailureAt: Long = 0L,
    // elapsedRealtime at the last failure; 0 = unknown (older saved state)
    val lastFailureElapsed: Long = 0L
)

interface AttemptStore {
    fun read(key: String): AttemptState
    fun write(key: String, state: AttemptState)
    fun clear(key: String)
    fun clearAll()
}

/** Attempt key for one user's PIN. */
fun attemptKeyForUser(userId: Long): String = "user_$userId"

/** Attempt key for the recovery code (one counter for the whole app). */
const val RECOVERY_ATTEMPT_KEY = "recovery"

private const val MAX_COUNTED_FAILURES = 1_000_000

/**
 * Milliseconds still to wait after [failed] wrong tries, the last one at [lastWall] (wall clock) and
 * [lastElapsed] (time since boot). In the same boot only the time-since-boot clock counts. After a
 * restart of the phone ([nowElapsed] is smaller than [lastElapsed], or the old state has none) the wall
 * clock is used, and a wall clock that went back counts as no time passed. Never more than the normal wait.
 */
fun remainingWaitMillis(
    failed: Int,
    lastWall: Long,
    lastElapsed: Long,
    nowWall: Long,
    nowElapsed: Long
): Long {
    val longest = lockoutSeconds(failed) * 1000L
    if (longest == 0L) return 0L
    val sameBoot = lastElapsed > 0L && nowElapsed >= lastElapsed
    val passed = if (sameBoot) nowElapsed - lastElapsed else nowWall - lastWall
    return (longest - passed.coerceAtLeast(0L)).coerceIn(0L, longest)
}

class PinAttempts(
    private val store: AttemptStore,
    private val wallClock: () -> Long,
    private val elapsedClock: () -> Long
) {
    /** Milliseconds still to wait before [key] may be tried again (0 = go ahead). */
    fun remainingMillis(key: String): Long {
        val state = store.read(key)
        return remainingWaitMillis(state.failed, state.lastFailureAt, state.lastFailureElapsed, wallClock(), elapsedClock())
    }

    /** Counts one wrong try and returns the wait that now applies (0 for the first few). */
    fun recordFailure(key: String): Long {
        val state = store.read(key)
        store.write(
            key,
            AttemptState(minOf(state.failed + 1, MAX_COUNTED_FAILURES), wallClock(), elapsedClock())
        )
        return remainingMillis(key)
    }

    /** A right PIN (or code) starts the count again. */
    fun recordSuccess(key: String) {
        store.clear(key)
    }

    /** Forget everything, for example after a backup was restored (user ids may mean other people then). */
    fun clearAll() {
        store.clearAll()
    }
}

/** Whole seconds for a wait in milliseconds, rounded up, so "0 seconds" is never shown while still waiting. */
fun waitSeconds(millis: Long): Long = if (millis <= 0L) 0L else (millis + 999L) / 1000L
