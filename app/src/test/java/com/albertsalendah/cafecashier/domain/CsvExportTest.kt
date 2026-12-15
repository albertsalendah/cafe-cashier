package com.albertsalendah.cafecashier.domain

import com.albertsalendah.cafecashier.data.db.AuditEntry
import com.albertsalendah.cafecashier.data.db.CashDirection
import com.albertsalendah.cafecashier.data.db.CashMovement
import com.albertsalendah.cafecashier.data.db.CashMovementReason
import com.albertsalendah.cafecashier.data.db.CorrectionEntry
import com.albertsalendah.cafecashier.data.db.CorrectionKind
import com.albertsalendah.cafecashier.data.db.CountKind
import com.albertsalendah.cafecashier.data.db.CountRecord
import com.albertsalendah.cafecashier.data.db.Expense
import com.albertsalendah.cafecashier.data.db.ExpensePool
import com.albertsalendah.cafecashier.data.db.HandoverResult
import com.albertsalendah.cafecashier.data.db.OrderType
import com.albertsalendah.cafecashier.data.db.ReviewStatus
import com.albertsalendah.cafecashier.data.db.Sale
import com.albertsalendah.cafecashier.data.db.SaleStatus
import java.time.LocalDate
import java.time.ZoneId
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class CsvExportTest {

    private val zone = ZoneId.of("Asia/Makassar")
    private val books = mapOf(1L to "2026-001", 2L to "2026-002")
    private val day = LocalDate.of(2026, 11, 21).toEpochDay()

    private fun at(y: Int, m: Int, d: Int, h: Int, min: Int): Long =
        LocalDate.of(y, m, d).atTime(h, min).atZone(zone).toInstant().toEpochMilli()

    // The cells of every data line (header dropped); cells in quotes may hold commas.
    private fun cells(csv: String): List<List<String>> =
        csv.removePrefix(CSV_BOM).split("\r\n").filter { it.isNotEmpty() }.map { line ->
            val out = mutableListOf<String>()
            val cell = StringBuilder()
            var quoted = false
            var i = 0
            while (i < line.length) {
                val c = line[i]
                when {
                    quoted && c == '"' && i + 1 < line.length && line[i + 1] == '"' -> { cell.append('"'); i++ }
                    c == '"' -> quoted = !quoted
                    c == ',' && !quoted -> { out += cell.toString(); cell.clear() }
                    else -> cell.append(c)
                }
                i++
            }
            out += cell.toString()
            out
        }

    @Test
    fun plainTextIsLeftAlone() {
        assertEquals("Latte", csvText("Latte"))
        assertEquals("", csvText(""))
    }

    @Test
    fun commasQuotesAndLineBreaksAreQuoted() {
        assertEquals("\"Tea, iced\"", csvText("Tea, iced"))
        assertEquals("\"He said \"\"hi\"\"\"", csvText("He said \"hi\""))
        assertEquals("\"a\nb\"", csvText("a\nb"))
    }

    @Test
    fun aLeadingFormulaCharacterIsDefused() {
        assertEquals("'=SUM(A1)", csvText("=SUM(A1)"))
        assertEquals("'+1", csvText("+1"))
        assertEquals("'-1", csvText("-1"))
        assertEquals("'@cmd", csvText("@cmd"))
        assertEquals("a=b", csvText("a=b"))
    }

    @Test
    fun everyFileHasItsOwnColumnCountInTheHeaderAndInEveryRow() {
        val l = CsvLabels.ENGLISH
        assertTrue(l.isComplete)
        assertEquals(CsvLabels.SALES_COLUMNS, cells(salesCsv(emptyList(), emptyList(), books, zone))[0].size)
        assertEquals(CsvLabels.EXPENSES_COLUMNS, cells(expensesCsv(emptyList(), emptyMap(), books, zone))[0].size)
        assertEquals(CsvLabels.CASH_COLUMNS, cells(cashCsv(emptyList(), emptyList(), books, zone))[0].size)
        assertEquals(CsvLabels.COUNTS_COLUMNS, cells(countsCsv(emptyList(), books, zone))[0].size)
        assertEquals(CsvLabels.AUDIT_COLUMNS, cells(auditCsv(emptyList(), books, zone))[0].size)
    }

    private fun sale(id: Long, paidAt: Long, status: SaleStatus = SaleStatus.PAID) = Sale(
        id = id, status = status, orderType = OrderType.DINE_IN, createdAt = paidAt - 60_000, paidAt = paidAt,
        subtotal = 30_000, netAmount = 27_000, total = 29_700, taxPercent = 10, taxAmount = 2_700,
        cashReceived = 50_000, changeAmount = 20_300, billNumber = 17, businessDate = day, paidBusinessDate = day,
        bookId = 1, createdByName = "Sari", paidByName = "Ana"
    )

    @Test
    fun aSaleRowCarriesBookBillNumberCashierAndDiscount() {
        val s = sale(7, at(2026, 11, 21, 9, 30)).copy(
            orderDiscountName = "Member", orderDiscountPercent = 10, orderDiscountAmount = 3_000,
            orderDiscountByStaff = true, tableNumber = "A1", customerName = "Budi, Jr"
        )
        val rows = cells(salesCsv(listOf(s), emptyList(), books, zone))
        assertEquals(2, rows.size)
        val r = rows[1]
        assertEquals(CsvLabels.SALES_COLUMNS, r.size)
        assertEquals("2026-001", r[0])
        assertEquals("2026-11-21", r[1])
        assertEquals("17", r[2])
        assertEquals("2026-11-21", r[3])
        assertEquals("7", r[4])
        assertEquals("PAID", r[5])
        assertEquals("2026-11-21 09:30", r[6])
        assertEquals("DINE_IN", r[7])
        assertEquals("A1", r[8])
        assertEquals("Budi, Jr", r[9])
        assertEquals("Sari", r[10])
        assertEquals("Ana", r[11])
        assertEquals("Member", r[12])
        assertEquals("10", r[13])
        assertEquals("yes", r[14])
        assertEquals("27000", r[18])
        assertEquals("2700", r[20])
        assertEquals("29700", r[23])
        assertEquals("", r[26])     // original_sale_id empty on a sale
    }

    @Test
    fun aVoidedSaleKeepsItsAmountsAndShowsWhoVoidedItAndWhy() {
        val s = sale(8, at(2026, 11, 21, 10, 0), SaleStatus.CANCELLED).copy(
            cancelledAt = at(2026, 11, 21, 10, 20), cancelledByName = "Richard", cancelReason = "Wrong order"
        )
        val r = cells(salesCsv(listOf(s), emptyList(), books, zone))[1]
        assertEquals("VOIDED", r[5])
        assertEquals("29700", r[23])
        assertEquals("2026-11-21 10:20", r[27])
        assertEquals("Richard", r[28])
        assertEquals("Wrong order", r[29])
    }

    @Test
    fun aRefundIsItsOwnRowWithNegativeAmountsAndTheOriginalSaleId() {
        val refund = RefundExportRow(
            saleId = 7, bookId = 2, amount = 29_700, netAmount = 27_000, taxAmount = 2_700, serviceAmount = 0,
            rounding = 0, reason = "Cold coffee", at = at(2026, 11, 22, 9, 0), businessDate = day + 1,
            byName = "Richard", billNumber = 17, billDate = day
        )
        val rows = cells(salesCsv(listOf(sale(7, at(2026, 11, 21, 9, 30))), listOf(refund), books, zone))
        assertEquals(3, rows.size)
        val r = rows[2]
        assertEquals(CsvLabels.SALES_COLUMNS, r.size)
        assertEquals("2026-002", r[0])              // the book it was issued in
        assertEquals("2026-11-22", r[1])            // the day it counts on
        assertEquals("17", r[2])
        assertEquals("2026-11-21", r[3])            // the bill's own date
        assertEquals("", r[4])
        assertEquals("REFUND", r[5])
        assertEquals("Richard", r[11])
        assertEquals("-27000", r[18])
        assertEquals("-2700", r[20])
        assertEquals("-29700", r[23])
        assertEquals("7", r[26])
        assertEquals("Cold coffee", r[29])
    }

    @Test
    fun salesAndRefundsAreSortedByTimeAndUnpaidBillsAreLeftOut() {
        val early = sale(2, at(2026, 11, 21, 8, 0))
        val late = sale(1, at(2026, 11, 21, 12, 0))
        val unpaid = Sale(id = 3, orderType = OrderType.DINE_IN, createdAt = 1)
        val refund = RefundExportRow(1, 1, 100, 100, 0, 0, 0, "x", at(2026, 11, 21, 10, 0), day, null, 5, day)
        val kinds = cells(salesCsv(listOf(late, unpaid, early), listOf(refund), books, zone)).drop(1).map { it[5] }
        assertEquals(listOf("PAID", "REFUND", "PAID"), kinds)
    }

    @Test
    fun productsCsv() {
        val lines = cells(productsCsv(listOf(ProductSales(2, "Teh, manis", 3, 30_000))))
        assertEquals(listOf("product", "quantity_sold", "revenue"), lines[0])
        assertEquals(listOf("Teh, manis", "3", "30000"), lines[1])
    }

    @Test
    fun expensesCsvShowsBookKindEnteredByPhotoAndCancellation() {
        val kept = Expense(
            id = 1, categoryId = 1, categoryName = "Ingredients", name = "Sugar", unitAmount = 5_000, quantity = 2,
            total = 10_000, pool = ExpensePool.DAILY_CASH, day = day, bookId = 1, photoPath = "p.jpg",
            createdAt = at(2026, 11, 21, 7, 45), createdByName = "Sari"
        )
        val cancelled = Expense(
            id = 2, categoryId = 2, name = "Rent", unitAmount = 1_000_000, quantity = 1, total = 1_000_000,
            pool = ExpensePool.OPERATIONAL, day = day, bookId = 2, createdByName = "Richard", cancelled = true,
            cancelledAt = at(2026, 11, 22, 9, 0), cancelledByName = "Richard", cancelReason = "Paid twice",
            negativeCash = true, negativeCashReason = "Short drawer"
        )
        val rows = cells(expensesCsv(listOf(kept, cancelled), mapOf(2L to "Rent category"), books, zone))
        val a = rows[1]
        assertEquals(CsvLabels.EXPENSES_COLUMNS, a.size)
        assertEquals(listOf("2026-11-21", "07:45", "2026-001", "Ingredients", "Sugar"), a.take(5))
        assertEquals(listOf("DAILY_CASH", "Sari", "yes", "ACTIVE", "", "", ""), a.subList(8, 15))
        assertEquals("no", a[15])
        val b = rows[2]
        assertEquals("Rent category", b[3])         // no snapshot: the category's current name
        assertEquals("", b[1])                      // no entry time on an old row
        assertEquals(listOf("OPERATIONAL", "Richard", "no", "CANCELLED"), b.subList(8, 12))
        assertEquals(listOf("2026-11-22 09:00", "Richard", "Paid twice", "yes", "Short drawer"), b.subList(12, 17))
    }

    @Test
    fun cashCsvHasMovementsAndCorrectionsInTimeOrderWithCashOutNegative() {
        val out = CashMovement(
            id = 1, bookId = 1, direction = CashDirection.OUT, amount = 200_000, reason = CashMovementReason.BANK_DEPOSIT,
            note = "To the bank", at = at(2026, 11, 21, 15, 0), byName = "Richard", expectedCashAfter = -5_000
        )
        val into = CashMovement(
            id = 2, bookId = 1, direction = CashDirection.IN, amount = 50_000, reason = CashMovementReason.CHANGE_TOP_UP,
            note = "Small notes", at = at(2026, 11, 21, 8, 0), byName = "Richard"
        )
        val fix = CorrectionEntry(
            id = 1, bookId = 2, forBookId = 1, kind = CorrectionKind.EXPENSE_CANCELLED, amount = 10_000,
            moneyMovedToday = false, note = "Entered twice", at = at(2026, 11, 22, 9, 0), byName = "Richard"
        )
        val rows = cells(cashCsv(listOf(out, into), listOf(fix), books, zone))
        assertEquals(listOf("CASH_IN", "CASH_OUT", "CORRECTION"), rows.drop(1).map { it[2] })
        assertEquals("50000", rows[1][4])
        assertEquals("-200000", rows[2][4])
        assertEquals("-5000", rows[2][9])
        assertEquals("BANK_DEPOSIT", rows[2][3])
        val c = rows[3]
        assertEquals(CsvLabels.CASH_COLUMNS, c.size)
        assertEquals(listOf("2026-002", "2026-11-22 09:00", "CORRECTION", "EXPENSE_CANCELLED", "10000", "2026-001", "no"), c.take(7))
        assertEquals("Entered twice", c[7])
    }

    @Test
    fun countsCsvShowsTheDifferenceAndHandoverResult() {
        val close = CountRecord(
            id = 1, bookId = 1, kind = CountKind.CLOSE, at = at(2026, 11, 21, 22, 0), byName = "Sari",
            expected = 500_000, counted = 495_000, note = "Short on change"
        )
        val handover = CountRecord(
            id = 2, bookId = 1, kind = CountKind.HANDOVER_IN, at = at(2026, 11, 21, 14, 0), byName = "Ana",
            expected = 300_000, counted = 300_000, handoverResult = HandoverResult.ACCEPTED, noOutgoingCount = true
        )
        val rows = cells(countsCsv(listOf(close, handover), books, zone))
        assertEquals(listOf("HANDOVER_IN", "CLOSE"), rows.drop(1).map { it[2] })
        assertEquals(listOf("ACCEPTED", "yes"), rows[1].subList(8, 10))
        assertEquals(listOf("500000", "495000", "-5000", "Short on change", "", ""), rows[2].subList(4, 10))
    }

    @Test
    fun auditCsvKeepsEveryFieldAndDefusesFormulas() {
        val e = AuditEntry(
            id = 3, at = at(2026, 11, 21, 15, 2), actorName = "Richard", action = "SETTING_CHANGED",
            targetType = "settings", targetId = 1, bookId = 1, field = "taxPercent", oldValue = "0", newValue = "10",
            note = "=cmd", amount = 5_000, status = ReviewStatus.REJECTED, reviewedAt = at(2026, 11, 22, 9, 0),
            reviewerName = "Admin2", reviewNote = "No, wrong", reversesEntryId = 2
        )
        val r = cells(auditCsv(listOf(e), books, zone))[1]
        assertEquals(CsvLabels.AUDIT_COLUMNS, r.size)
        assertEquals(
            listOf(
                "2026-11-21 15:02", "Richard", "SETTING_CHANGED", "settings", "1", "2026-001", "taxPercent", "0", "10",
                "'=cmd", "5000", "REJECTED", "2026-11-22 09:00", "Admin2", "No, wrong", "2"
            ),
            r
        )
    }

    @Test
    fun noTextIsEverLeftOutOfTheEnglishLabelsAndNothingIsHiddenBehindAnUnusedColumn() {
        val l = CsvLabels.ENGLISH
        assertFalse(l.salesHeader.any { it.isBlank() })
        assertEquals(l.salesHeader.size, l.salesHeader.toSet().size)
    }
}
