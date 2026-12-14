package com.albertsalendah.cafecashier.domain

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class PinAttemptsTest {

    private class MapStore : AttemptStore {
        val map = mutableMapOf<String, AttemptState>()
        override fun read(key: String) = map[key] ?: AttemptState()
        override fun write(key: String, state: AttemptState) { map[key] = state }
        override fun clear(key: String) { map.remove(key) }
        override fun clearAll() { map.clear() }
    }

    private var now = 1_000_000L
    private var elapsed = 500_000L
    private val store = MapStore()
    private val attempts = PinAttempts(store, { now }, { elapsed })

    // Time passes on both clocks, like it does on a phone.
    private fun pass(millis: Long) {
        now += millis
        elapsed += millis
    }

    private fun fail(key: String, times: Int): Long {
        var wait = 0L
        repeat(times) { wait = attempts.recordFailure(key) }
        return wait
    }

    @Test
    fun theFirstFourWrongTriesAreFree() {
        assertEquals(0L, fail("a", 4))
        assertEquals(0L, attempts.remainingMillis("a"))
    }

    @Test
    fun theFifthWrongTryWaitsThirtySecondsAndItCountsDown() {
        assertEquals(30_000L, fail("a", 5))
        pass(10_000)
        assertEquals(20_000L, attempts.remainingMillis("a"))
        pass(20_000)
        assertEquals(0L, attempts.remainingMillis("a"))
    }

    @Test
    fun theWaitsGrowWithEveryWrongTry() {
        assertEquals(30_000L, fail("a", 5))
        pass(30_000)
        assertEquals(60_000L, attempts.recordFailure("a"))
        pass(60_000)
        assertEquals(300_000L, attempts.recordFailure("a"))
        pass(300_000)
        assertEquals(900_000L, attempts.recordFailure("a"))
        pass(900_000)
        assertEquals(900_000L, attempts.recordFailure("a"))      // stays at fifteen minutes
    }

    @Test
    fun aRightPinStartsTheCountAgain() {
        fail("a", 5)
        attempts.recordSuccess("a")
        assertEquals(0L, attempts.remainingMillis("a"))
        assertEquals(0L, fail("a", 4))
    }

    @Test
    fun usersAndTheRecoveryCodeAreCountedSeparately() {
        fail(attemptKeyForUser(1), 5)
        assertEquals(30_000L, attempts.remainingMillis(attemptKeyForUser(1)))
        assertEquals(0L, attempts.remainingMillis(attemptKeyForUser(2)))
        assertEquals(0L, attempts.remainingMillis(RECOVERY_ATTEMPT_KEY))
    }

    @Test
    fun theCountSurvivesANewInstanceOnTheSameStore() {
        // What killing the app does: a new PinAttempts, the same saved state.
        fail("a", 6)
        val afterRestart = PinAttempts(store, { now }, { elapsed })
        assertEquals(60_000L, afterRestart.remainingMillis("a"))
    }

    @Test
    fun aClockSetFarBackNeverWaitsLongerThanTheNormalWait() {
        fail("a", 5)
        now -= 10_000_000
        assertEquals(30_000L, attempts.remainingMillis("a"))
    }

    @Test
    fun changingThePhoneTimeDoesNotShortenTheWait() {
        fail("a", 5)
        now += 10_000_000          // the date set forward; no real time passed
        assertEquals(30_000L, attempts.remainingMillis("a"))
        elapsed += 12_000          // 12 real seconds
        now += 12_000
        assertEquals(18_000L, attempts.remainingMillis("a"))
    }

    @Test
    fun aClockSetBackDoesNotStretchTheWait() {
        fail("a", 5)
        elapsed += 20_000
        now -= 10_000_000
        assertEquals(10_000L, attempts.remainingMillis("a"))
    }

    @Test
    fun afterARestartOfThePhoneTheWallClockIsTheFallback() {
        fail("a", 5)
        elapsed = 5_000            // the phone started again: time since boot is small
        now += 10_000
        assertEquals(20_000L, attempts.remainingMillis("a"))
        now += 20_000
        assertEquals(0L, attempts.remainingMillis("a"))
    }

    @Test
    fun afterARestartAWallClockSetBackStillWaitsTheFullTime() {
        fail("a", 5)
        elapsed = 5_000
        now -= 10_000_000
        assertEquals(30_000L, attempts.remainingMillis("a"))
    }

    @Test
    fun savedStateWithoutAnElapsedTimeUsesTheWallClock() {
        store.write("a", AttemptState(failed = 5, lastFailureAt = now))
        pass(10_000)
        assertEquals(20_000L, attempts.remainingMillis("a"))
    }

    @Test
    fun theWaitFunctionIsZeroWhileTheCountIsFree() {
        assertEquals(0L, remainingWaitMillis(4, 1_000, 500, 1_000, 500))
        assertEquals(30_000L, remainingWaitMillis(5, 1_000, 500, 1_000, 500))
    }

    @Test
    fun clearAllForgetsEveryone() {
        fail("a", 5)
        fail("b", 6)
        attempts.clearAll()
        assertEquals(0L, attempts.remainingMillis("a"))
        assertEquals(0L, attempts.remainingMillis("b"))
        assertTrue(store.map.isEmpty())
    }

    @Test
    fun waitSecondsRoundsUp() {
        assertEquals(0L, waitSeconds(0))
        assertEquals(0L, waitSeconds(-5))
        assertEquals(1L, waitSeconds(1))
        assertEquals(1L, waitSeconds(1000))
        assertEquals(2L, waitSeconds(1001))
        assertEquals(30L, waitSeconds(30_000))
    }
}
