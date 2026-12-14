package com.albertsalendah.cafecashier.domain

import java.util.concurrent.atomic.AtomicInteger

// The idle lock (Phase 5a-2, findings #8 / Q54): the app signs the person out after Settings.idleLockMinutes
// without use. Everything here is plain Kotlin so it can be tested; the Android side (touch events, the
// ticker, the lifecycle) is in MainActivity and ui/session/IdleLockWatcher.kt.
//
// Times are SystemClock.elapsedRealtime() values (time since boot, not moved by changing the phone's clock).

/** What Settings offers, in minutes; 0 = off. */
val IDLE_LOCK_CHOICES = listOf(0, 1, 5, 15, 30, 60)

/** What a new install starts with (existing installs keep what they have, 0 = off). */
const val DEFAULT_IDLE_LOCK_MINUTES = 5

/**
 * While the keyboard or a dialog / menu is in front, touches on it do not reach the activity, so a person
 * typing there looks idle. In that case the wait is at least this long.
 */
const val INPUT_GRACE_MILLIS = 5 * 60_000L

/** A camera / photo picker / file picker opened by the app keeps the lock off for at most this long. */
const val EXTERNAL_UI_MAX_MILLIS = 15 * 60_000L

fun idleLockMillis(minutes: Int): Long = if (minutes <= 0) 0L else minutes * 60_000L

data class IdleState(
    /** Last touch or key press in the app. */
    val lastActivity: Long,
    /** When the app opened another screen for a result (camera, picker); 0 = none open. */
    val externalSince: Long = 0L,
    /** Screens that must not be locked away (the recovery code that is shown only once). */
    val holds: Int = 0
)

/** True when the app should lock itself now. Never while off, held, or an external screen was opened a moment ago. */
fun shouldIdleLock(minutes: Int, state: IdleState, now: Long, inputInFront: Boolean): Boolean {
    val timeout = idleLockMillis(minutes)
    if (timeout == 0L || state.holds > 0) return false
    if (state.externalSince > 0L && now - state.externalSince < EXTERNAL_UI_MAX_MILLIS) return false
    val limit = if (inputInFront) maxOf(timeout, INPUT_GRACE_MILLIS) else timeout
    return now - state.lastActivity >= limit
}

/** The app-wide record of the last activity. [clock] is the time-since-boot clock. */
class IdleTracker(private val clock: () -> Long) {
    @Volatile private var lastActivity = clock()
    @Volatile private var externalSince = 0L
    private val holds = AtomicInteger(0)

    /** A touch or key press reached the app. */
    fun touch() {
        lastActivity = clock()
    }

    /** The app launched a camera, photo picker or file picker for a result. */
    fun externalOpened() {
        externalSince = clock()
    }

    /** That screen returned its result (or was cancelled). */
    fun externalClosed() {
        externalSince = 0L
        touch()
    }

    /** A screen that must not be locked away is showing (see [IdleState.holds]). */
    fun hold() {
        holds.incrementAndGet()
    }

    fun release() {
        holds.updateAndGet { (it - 1).coerceAtLeast(0) }
        touch()
    }

    fun shouldLock(minutes: Int, inputInFront: Boolean): Boolean =
        shouldIdleLock(minutes, IdleState(lastActivity, externalSince, holds.get()), clock(), inputInFront)
}
