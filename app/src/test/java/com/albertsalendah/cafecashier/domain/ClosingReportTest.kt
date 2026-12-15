package com.albertsalendah.cafecashier.domain

import com.albertsalendah.cafecashier.data.db.Book
import com.albertsalendah.cafecashier.data.db.OrderType
import com.albertsalendah.cafecashier.data.db.ReviewStatus
import com.albertsalendah.cafecashier.data.db.Sale
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class ClosingReportTest {

    private val admin = AuditWho(1, "Richard", UserRole.ADMIN)
    private val staff = AuditWho(2, "Sari", UserRole.STAFF)

    private val book = Book(
        id = 7, labelYear = 2027, labelNumber = 3, openedAt = 1_000, openedBusinessDate = 100,
        openedByName = "Richard", openingCash = 100_000
    )

    private fun bill(id: Long, total: Long) =
        Sale(id = id, orderType = OrderType.DINE_IN, createdAt = 1, total = total)

    private val aggregates = ReportAggregates(
        sales = ReportSales(3, 1, 90_000, 5_000, 5_000, 80_000, 8_000, 4_000, 0, 92_000),
        voided = ReportVoided(1, 20_000),
        discounts = listOf(ReportDiscountLine("Member", 2, 10_000)),
        cashiers = listOf(ReportCashierLine("Sari", 3, 80_000)),
        dates = listOf(ReportDateLine(100, 2, 50_000), ReportDateLine(101, 1, 30_000))
    )

    private fun report(closedDate: Long = 100, unreviewed: Int = 0, byStaff: Boolean = false) = buildClosingReport(
        book = book,
        aggregates = aggregates,
        closedAt = 5_000,
        closedBusinessDate = closedDate,
        closedBy = "Richard",
        closedByStaff = byStaff,
        unreviewed = unreviewed,
        carried = ReportBills(1, 15_000),
        cancelled = ReportBills(0, 0)
    )

    @Test
    fun everyBillNeedsADecisionAndEveryCancelNeedsAReason() {
        val ids = listOf(1L, 2L)
        assertFalse(decisionsComplete(ids, listOf(BillDecision(1, null))))
        assertTrue(decisionsComplete(ids, listOf(BillDecision(1, null), BillDecision(2, null))))
        assertFalse(decisionsComplete(ids, listOf(BillDecision(1, null), BillDecision(2, ""))))
        assertFalse(decisionsComplete(ids, listOf(BillDecision(1, null), BillDecision(2, "   "))))
        assertTrue(decisionsComplete(ids, listOf(BillDecision(1, null), BillDecision(2, "customer left"))))
        assertTrue(decisionsComplete(emptyList(), emptyList()))
    }

    @Test
    fun splitBillsCountsAndTotalsCarriedAndCancelled() {
        val open = listOf(bill(1, 10_000), bill(2, 25_000), bill(3, 5_000))
        val (carried, cancelled) = splitBills(open, listOf(BillDecision(1, null), BillDecision(2, "left"), BillDecision(3, null)))
        assertEquals(ReportBills(2, 15_000), carried)
        assertEquals(ReportBills(1, 25_000), cancelled)
    }

    @Test
    fun reportTakesTheBookAndTheAggregates() {
        val r = report()
        assertEquals("2027-003", r.bookLabel)
        assertEquals(100_000, r.openingCash)
        assertEquals(80_000, r.sales.netSales)
        assertEquals(1, r.voided.count)
        assertEquals(ReportBills(1, 15_000), r.carried)
    }

    @Test
    fun spansDaysCountsCalendarDaysIncludingBothEnds() {
        assertEquals(1, report(closedDate = 100).spansDays)
        assertEquals(2, report(closedDate = 101).spansDays)
        assertEquals(4, report(closedDate = 103).spansDays)
        assertEquals(1, report(closedDate = 90).spansDays)
    }

    @Test
    fun jsonRoundTripKeepsEverything() {
        val r = report(closedDate = 101, unreviewed = 2, byStaff = true)
        assertEquals(r, closingReportFromJson(r.toJson()))
    }

    @Test
    fun unreadableJsonGivesNull() {
        assertNull(closingReportFromJson(null))
        assertNull(closingReportFromJson(""))
        assertNull(closingReportFromJson("{not json"))
        assertNotNull(closingReportFromJson(report().toJson()))
    }

    @Test
    fun closeEntryIsPendingOnlyForStaff() {
        assertEquals(ReviewStatus.NONE, bookClosedEntry(10, admin, book, 80_000).status)
        assertEquals(ReviewStatus.PENDING, bookClosedEntry(10, staff, book, 80_000).status)
        val e = bookClosedEntry(10, admin, book, 80_000)
        assertEquals(AuditAction.BOOK_CLOSED, e.action)
        assertEquals("2027-003", e.newValue)
        assertEquals(7L, e.bookId)
    }

    @Test
    fun openBookAgeCountsDaysAndNeverGoesNegative() {
        assertEquals(0, openBookAgeDays(100, 100))
        assertEquals(1, openBookAgeDays(100, 101))
        assertEquals(3, openBookAgeDays(100, 103))
        assertEquals(0, openBookAgeDays(100, 99))
        assertTrue(openBookAgeDays(100, 103) >= BOOK_BANNER_RED_DAYS)
    }

    @Test
    fun theCountTravelsWithTheFrozenReport() {
        val count = ReportCount(
            expected = 105_000, counted = 100_000, note = "Gave change", tolerance = 1_000,
            takenOut = 60_000, leftInDrawer = 40_000
        )
        val withCount = report().copy(count = count)
        val back = closingReportFromJson(withCount.toJson())
        assertEquals(count, back?.count)
        assertEquals(-5_000L, back?.count?.difference)
    }

    @Test
    fun aReportFrozenBeforeTheCountStillReads() {
        val json = report().toJson().replace(Regex(",\"count\":null"), "")
        val old = closingReportFromJson(json)
        assertNull(old?.count)
        assertEquals("2027-003", old?.bookLabel)
    }

    @Test
    fun buildClosingReportKeepsTheCountItIsGiven() {
        val count = ReportCount(expected = 10, counted = 10, leftInDrawer = 10)
        val built = buildClosingReport(
            book = book, aggregates = aggregates, closedAt = 5_000, closedBusinessDate = 100, closedBy = "Richard",
            closedByStaff = false, unreviewed = 0, carried = ReportBills(0, 0), cancelled = ReportBills(0, 0),
            count = count
        )
        assertEquals(count, built.count)
        assertNull(report().count)
    }

    @Test
    fun theHandoverTravelsWithTheFrozenReportAndOlderReportsHaveNone() {
        val handover = ReportHandover(
            enabled = false,
            checkpoints = listOf(
                ReportCheckpoint(
                    kind = com.albertsalendah.cafecashier.data.db.CountKind.HANDOVER_IN, by = "Budi", at = 3_000,
                    expected = 150_000, counted = 140_000, note = "Short", noOutgoing = true
                )
            )
        )
        val back = closingReportFromJson(report().copy(handover = handover).toJson())
        assertEquals(handover, back?.handover)
        assertNull(report().handover)
        val old = closingReportFromJson(report().toJson().replace(Regex(",\"handover\":null"), ""))
        assertNull(old?.handover)
    }

    @Test
    fun theOpeningDifferenceAndPricingChangesTravelWithTheFrozenReport() {
        val changes = listOf(
            ReportPricingChange(2_000, "taxPercent", "0", "10"),
            ReportPricingChange(3_000, "roundingMode", null, "NEAREST")
        )
        val differentBook = book.copy(suggestedOpeningCash = 120_000, openingCashNote = "Bank deposit")
        val built = buildClosingReport(
            book = differentBook, aggregates = aggregates.copy(pricingChanges = changes), closedAt = 5_000,
            closedBusinessDate = 100, closedBy = "Richard", closedByStaff = false, unreviewed = 0,
            carried = ReportBills(0, 0), cancelled = ReportBills(0, 0)
        )
        assertEquals(120_000L, built.openingSuggested)
        assertEquals("Bank deposit", built.openingNote)
        assertTrue(built.openingChanged)
        val back = closingReportFromJson(built.toJson())
        assertEquals(changes, back?.pricingChanges)
        assertEquals(120_000L, back?.openingSuggested)
        assertEquals("Bank deposit", back?.openingNote)
    }

    @Test
    fun theOpeningIsNotChangedWhenItMatchesTheSuggestionOrThereWasNone() {
        assertFalse(report().openingChanged)    // the first book has no suggestion
        val same = report().copy(openingSuggested = 100_000L, openingCash = 100_000L)
        assertFalse(same.openingChanged)
        assertTrue(same.copy(openingCash = 90_000L).openingChanged)
    }

    @Test
    fun aReportFrozenBeforePhase6bStillReadsWithNoOpeningDifferenceOrPricingChanges() {
        val json = report().toJson()
            .replace(Regex(",\"openingSuggested\":null"), "")
            .replace(Regex(",\"openingNote\":null"), "")
            .replace(Regex(",\"pricingChanges\":\\[\\]"), "")
        assertFalse(json.contains("pricingChanges"))
        val old = closingReportFromJson(json)
        assertEquals("2027-003", old?.bookLabel)
        assertNull(old?.openingSuggested)
        assertTrue(old?.pricingChanges?.isEmpty() == true)
        assertFalse(old?.openingChanged == true)
    }
}
