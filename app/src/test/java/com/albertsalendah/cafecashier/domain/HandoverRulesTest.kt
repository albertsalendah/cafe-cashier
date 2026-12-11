package com.albertsalendah.cafecashier.domain

import com.albertsalendah.cafecashier.data.db.CountKind
import com.albertsalendah.cafecashier.data.db.CountRecord
import com.albertsalendah.cafecashier.data.db.HandoverResult
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class HandoverRulesTest {

    private val sari = 1L
    private val budi = 2L
    private val last = LastPayment(userId = sari, name = "Sari", at = 1_000)

    private fun out(by: Long = sari, at: Long = 2_000, counted: Long = 150_000, expected: Long = 155_000) = CountRecord(
        id = at, bookId = 1, kind = CountKind.HANDOVER_OUT, at = at, byId = by, byName = "n$by",
        expected = expected, counted = counted
    )

    private fun incoming(by: Long = budi, at: Long = 3_000, result: HandoverResult? = HandoverResult.ACCEPTED) = CountRecord(
        id = at, bookId = 1, kind = CountKind.HANDOVER_IN, at = at, byId = by, byName = "n$by",
        expected = 150_000, counted = 150_000, handoverResult = result
    )

    @Test
    fun noHandoverWhenTheSwitchIsOffNobodySoldBeforeOrItIsTheSamePerson() {
        assertEquals(HandoverNeed.None, handoverNeed(false, budi, last, listOf(out())))
        assertEquals(HandoverNeed.None, handoverNeed(true, budi, null, emptyList()))
        assertEquals(HandoverNeed.None, handoverNeed(true, sari, last, listOf(out())))
        assertEquals(HandoverNeed.None, handoverNeed(true, null, last, listOf(out())))
    }

    @Test
    fun aDifferentCashierAcceptsTheOutgoingCount() {
        val need = handoverNeed(true, budi, last, listOf(out(counted = 150_000)))
        assertEquals(HandoverNeed.Accept("Sari", 150_000), need)
    }

    @Test
    fun withoutAnOutgoingCountTheIncomingCashierCountsAlone() {
        assertEquals(HandoverNeed.CountAlone("Sari"), handoverNeed(true, budi, last, emptyList()))
    }

    @Test
    fun anOutgoingCountFromBeforeTheLastPaymentDoesNotCount() {
        // Sari counted at 500, then took one more payment at 1.000: the old count is stale.
        assertEquals(HandoverNeed.CountAlone("Sari"), handoverNeed(true, budi, last, listOf(out(at = 500))))
    }

    @Test
    fun anOutgoingCountByAnotherPersonDoesNotCount() {
        assertEquals(HandoverNeed.CountAlone("Sari"), handoverNeed(true, budi, last, listOf(out(by = 9))))
    }

    @Test
    fun theLatestOutgoingCountWins() {
        val counts = listOf(out(at = 2_000, counted = 100_000), out(at = 2_500, counted = 120_000))
        assertEquals(HandoverNeed.Accept("Sari", 120_000), handoverNeed(true, budi, last, counts))
    }

    @Test
    fun onceTheIncomingCashierHasAnsweredNothingMoreIsAsked() {
        assertEquals(HandoverNeed.None, handoverNeed(true, budi, last, listOf(out(), incoming())))
        assertEquals(HandoverNeed.None, handoverNeed(true, budi, last, listOf(incoming(result = null))))
    }

    @Test
    fun anAnswerByAnotherPersonDoesNotAnswerForMe() {
        val counts = listOf(out(), incoming(by = 7))
        assertEquals(HandoverNeed.Accept("Sari", 150_000), handoverNeed(true, budi, last, counts))
    }

    @Test
    fun theClosingCountIsNeverAHandoverCheckpoint() {
        val close = CountRecord(id = 9, bookId = 1, kind = CountKind.CLOSE, at = 5_000, byId = sari, expected = 1, counted = 1)
        assertEquals(HandoverNeed.CountAlone("Sari"), handoverNeed(true, budi, last, listOf(close)))
    }

    @Test
    fun theOutgoingCountIsOfferedToTheLatestPayerOnlyOnceAndOnlyWithTwoPeople() {
        assertTrue(outgoingOffered(true, sari, last, emptyList(), activeUsers = 2))
        // Not the latest payer, switch off, one cashier, nobody signed in, no sale yet.
        assertFalse(outgoingOffered(true, budi, last, emptyList(), activeUsers = 2))
        assertFalse(outgoingOffered(false, sari, last, emptyList(), activeUsers = 2))
        assertFalse(outgoingOffered(true, sari, last, emptyList(), activeUsers = 1))
        assertFalse(outgoingOffered(true, null, last, emptyList(), activeUsers = 2))
        assertFalse(outgoingOffered(true, sari, null, emptyList(), activeUsers = 2))
        // Already counted since the last payment.
        assertFalse(outgoingOffered(true, sari, last, listOf(out()), activeUsers = 2))
        // An older count (before the last payment) does not stop a new offer.
        assertTrue(outgoingOffered(true, sari, last, listOf(out(at = 500)), activeUsers = 2))
    }

    @Test
    fun theReportListsEveryCheckpointButNotTheClosingCount() {
        val close = CountRecord(id = 9, bookId = 1, kind = CountKind.CLOSE, at = 9_000, byId = sari, expected = 1, counted = 1)
        val alone = CountRecord(
            id = 4, bookId = 1, kind = CountKind.HANDOVER_IN, at = 4_000, byId = budi, byName = "Budi",
            expected = 160_000, counted = 158_000, note = "Gave change", noOutgoingCount = true
        )
        val report = buildReportHandover(true, listOf(out(), incoming(), alone, close))
        assertTrue(report.enabled)
        assertEquals(3, report.checkpoints.size)
        assertEquals(-5_000L, report.checkpoints[0].difference)
        assertEquals(HandoverResult.ACCEPTED, report.checkpoints[1].result)
        assertTrue(report.checkpoints[2].noOutgoing)
        assertEquals(-2_000L, report.checkpoints[2].difference)
        assertFalse(buildReportHandover(false, emptyList()).enabled)
    }
}
