package com.albertsalendah.cafecashier.domain

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class IdleRulesTest {

    private val minute = 60_000L

    @Test
    fun offNeverLocks() {
        assertFalse(shouldIdleLock(0, IdleState(lastActivity = 0), now = 100 * minute, inputInFront = false))
        assertFalse(shouldIdleLock(-3, IdleState(lastActivity = 0), now = 100 * minute, inputInFront = false))
    }

    @Test
    fun locksAfterTheChosenTimeWithoutUse() {
        val state = IdleState(lastActivity = 10 * minute)
        assertFalse(shouldIdleLock(5, state, now = 14 * minute + 59_999, inputInFront = false))
        assertTrue(shouldIdleLock(5, state, now = 15 * minute, inputInFront = false))
        assertTrue(shouldIdleLock(5, state, now = 500 * minute, inputInFront = false))
    }

    @Test
    fun theKeyboardOrADialogInFrontGivesAtLeastFiveMinutes() {
        val state = IdleState(lastActivity = 0)
        assertTrue(shouldIdleLock(1, state, now = 2 * minute, inputInFront = false))
        assertFalse(shouldIdleLock(1, state, now = 2 * minute, inputInFront = true))
        assertFalse(shouldIdleLock(1, state, now = 5 * minute - 1, inputInFront = true))
        assertTrue(shouldIdleLock(1, state, now = 5 * minute, inputInFront = true))
    }

    @Test
    fun aLongerChoiceIsNotShortenedByTheGrace() {
        val state = IdleState(lastActivity = 0)
        assertFalse(shouldIdleLock(15, state, now = 14 * minute, inputInFront = true))
        assertTrue(shouldIdleLock(15, state, now = 15 * minute, inputInFront = true))
    }

    @Test
    fun anExternalScreenKeepsTheLockOffForAWhileOnly() {
        val state = IdleState(lastActivity = 0, externalSince = 1 * minute)
        assertFalse(shouldIdleLock(1, state, now = 10 * minute, inputInFront = false))
        assertFalse(shouldIdleLock(1, state, now = 1 * minute + EXTERNAL_UI_MAX_MILLIS - 1, inputInFront = false))
        assertTrue(shouldIdleLock(1, state, now = 1 * minute + EXTERNAL_UI_MAX_MILLIS, inputInFront = false))
    }

    @Test
    fun aHeldScreenNeverLocks() {
        val state = IdleState(lastActivity = 0, holds = 1)
        assertFalse(shouldIdleLock(1, state, now = 1000 * minute, inputInFront = false))
    }

    @Test
    fun theChoicesAreOffAndFiveSizes() {
        assertEquals(listOf(0, 1, 5, 15, 30, 60), IDLE_LOCK_CHOICES)
        assertEquals(0L, idleLockMillis(0))
        assertEquals(5 * minute, idleLockMillis(5))
        assertTrue(DEFAULT_IDLE_LOCK_MINUTES in IDLE_LOCK_CHOICES)
    }

    // ---- the tracker ----

    private var now = 1_000_000L
    private val tracker = IdleTracker { now }

    @Test
    fun aTouchStartsTheCountAgain() {
        now += 4 * minute
        tracker.touch()
        now += 4 * minute
        assertFalse(tracker.shouldLock(5, false))
        now += 1 * minute
        assertTrue(tracker.shouldLock(5, false))
    }

    @Test
    fun theTimeStartsWhenTheTrackerIsMade() {
        now += 5 * minute
        assertTrue(tracker.shouldLock(5, false))
    }

    @Test
    fun anExternalScreenIsForgottenWhenItReturns() {
        tracker.externalOpened()
        now += 10 * minute
        assertFalse(tracker.shouldLock(1, false))
        tracker.externalClosed()
        assertFalse(tracker.shouldLock(1, false))      // the return counts as use
        now += 1 * minute
        assertTrue(tracker.shouldLock(1, false))
    }

    @Test
    fun holdsAreCountedAndReleasingStartsTheCountAgain() {
        tracker.hold()
        tracker.hold()
        now += 30 * minute
        tracker.release()
        assertFalse(tracker.shouldLock(1, false))      // one is still held
        tracker.release()
        assertFalse(tracker.shouldLock(1, false))      // just released: counts as use
        now += 1 * minute
        assertTrue(tracker.shouldLock(1, false))
        tracker.release()                              // an extra release never goes below zero
        now += 1 * minute
        assertTrue(tracker.shouldLock(1, false))
    }
}
