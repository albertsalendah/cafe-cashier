package com.albertsalendah.cafecashier.domain

import com.albertsalendah.cafecashier.data.db.CashDirection
import com.albertsalendah.cafecashier.data.db.CashMovement
import com.albertsalendah.cafecashier.data.db.CashMovementReason
import com.albertsalendah.cafecashier.data.db.Expense
import com.albertsalendah.cafecashier.data.db.ExpensePool
import com.albertsalendah.cafecashier.data.db.OrderType
import com.albertsalendah.cafecashier.data.db.Sale
import com.albertsalendah.cafecashier.data.db.SaleStatus
import java.time.ZoneId
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class CsvLabelsTest {

    private val zone = ZoneId.of("UTC")

    // Indonesian-style words, to check that the labels are really used.
    private val id = CsvLabels.ENGLISH.copy(
        salesHeader = CsvLabels.ENGLISH.salesHeader.mapIndexed { i, _ -> "Kolom$i" },
        productsHeader = listOf("Produk", "Jumlah terjual", "Pendapatan"),
        paid = "Lunas", voided = "Void", refund = "Refund", active = "Aktif", cancelled = "Dibatalkan",
        dineIn = "Makan di tempat", takeaway = "Bawa pulang", dailyCash = "Laci kas", operational = "Operasional",
        yes = "ya", no = "tidak", cashIn = "Kas masuk", cashOut = "Kas keluar"
    )

    @Test
    fun englishLabelsAreCompleteAndTheDefault() {
        assertTrue(CsvLabels.ENGLISH.isComplete)
        assertTrue(salesCsv(emptyList(), emptyList(), emptyMap(), zone).removePrefix(CSV_BOM).startsWith("book,business_date,bill_number,"))
        assertEquals(
            salesCsv(emptyList(), emptyList(), emptyMap(), zone),
            salesCsv(emptyList(), emptyList(), emptyMap(), zone, CsvLabels.ENGLISH)
        )
    }

    @Test
    fun labelsWithTheWrongNumberOfColumnsAreNotComplete() {
        assertTrue(id.isComplete)
        assertFalse(id.copy(salesHeader = id.salesHeader.dropLast(1)).isComplete)
        assertFalse(id.copy(productsHeader = listOf("Produk")).isComplete)
        assertFalse(id.copy(expensesHeader = id.expensesHeader + "x").isComplete)
        assertFalse(id.copy(cashHeader = emptyList()).isComplete)
        assertFalse(id.copy(countsHeader = id.countsHeader.drop(1)).isComplete)
        assertFalse(id.copy(auditHeader = id.auditHeader + "x").isComplete)
    }

    @Test
    fun theGivenWordsAreUsedButDatesAndNumbersStayPlain() {
        val voided = Sale(
            id = 1, status = SaleStatus.CANCELLED, orderType = OrderType.TAKEAWAY, createdAt = 1_000,
            paidAt = 2_000, cancelledAt = 3_000, total = 10_000, paidBusinessDate = 20_000, businessDate = 20_000
        )
        val rows = salesCsv(listOf(voided), emptyList(), emptyMap(), zone, id).removePrefix(CSV_BOM).split("\r\n")
        assertTrue(rows[0].startsWith("Kolom0,Kolom1,"))
        val cells = rows[1].split(",")
        assertEquals("Void", cells[5])
        assertEquals("Bawa pulang", cells[7])
        assertEquals("10000", cells[23])
        assertEquals("1970-01-01 00:00", cells[6])

        val exp = Expense(
            id = 1, categoryId = 1, name = "Gula", unitAmount = 5_000, quantity = 2, total = 10_000,
            pool = ExpensePool.DAILY_CASH, day = 20_000, photoPath = "x"
        )
        val e = expensesCsv(listOf(exp, exp.copy(pool = ExpensePool.OPERATIONAL, cancelled = true, photoPath = null)), emptyMap(), emptyMap(), zone, id)
            .removePrefix(CSV_BOM).split("\r\n").filter { it.isNotEmpty() }
        assertTrue(e[1].contains(",Laci kas,,ya,Aktif,"))
        assertTrue(e[2].contains(",Operasional,,tidak,Dibatalkan,"))

        val cash = cashCsv(
            listOf(CashMovement(id = 1, bookId = 1, direction = CashDirection.OUT, amount = 5, reason = CashMovementReason.OTHER, note = "n", at = 1)),
            emptyList(), emptyMap(), zone, id
        ).removePrefix(CSV_BOM).split("\r\n")
        assertTrue(cash[1].contains(",Kas keluar,OTHER,-5,"))
    }

    @Test
    fun aHeaderWithACommaIsQuoted() {
        val labels = id.copy(productsHeader = listOf("Produk, nama", "Jumlah", "Pendapatan"))
        assertEquals("\"Produk, nama\",Jumlah,Pendapatan", productsCsv(emptyList(), labels).removePrefix(CSV_BOM).split("\r\n")[0])
    }
}
