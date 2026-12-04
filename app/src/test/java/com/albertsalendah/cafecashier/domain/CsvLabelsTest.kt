package com.albertsalendah.cafecashier.domain

import com.albertsalendah.cafecashier.data.db.Expense
import com.albertsalendah.cafecashier.data.db.ExpensePool
import com.albertsalendah.cafecashier.data.db.OrderType
import com.albertsalendah.cafecashier.data.db.Sale
import com.albertsalendah.cafecashier.data.db.SaleStatus
import java.time.LocalDateTime
import java.time.ZoneId
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class CsvLabelsTest {

    private val zone = ZoneId.of("UTC")
    private fun at(y: Int, m: Int, d: Int, h: Int, min: Int) =
        LocalDateTime.of(y, m, d, h, min).atZone(zone).toInstant().toEpochMilli()

    // Indonesian-style words, to check that the labels are really used.
    private val id = CsvLabels(
        salesHeader = listOf(
            "ID penjualan", "Status", "Dibayar pada", "Jenis pesanan", "Meja", "Pelanggan", "Subtotal", "Diskon produk",
            "Diskon pesanan", "Persen pajak", "Pajak", "Pembulatan", "Total", "Uang diterima", "Kembalian",
            "Di-void pada", "Alasan void"
        ),
        productsHeader = listOf("Produk", "Jumlah terjual", "Pendapatan"),
        expensesHeader = listOf("Tanggal", "Kategori", "Keterangan", "Harga satuan", "Jumlah", "Total", "Kelompok", "Status"),
        paid = "Lunas", voided = "Void", active = "Aktif", cancelled = "Dibatalkan",
        dineIn = "Makan di tempat", takeaway = "Bawa pulang", dailyCash = "Kas harian", operational = "Operasional"
    )

    @Test
    fun englishLabelsAreCompleteAndTheDefault() {
        assertTrue(CsvLabels.ENGLISH.isComplete)
        assertTrue(salesCsv(emptyList(), zone).removePrefix(CSV_BOM).startsWith("sale_id,status,paid_at,"))
        assertEquals(salesCsv(emptyList(), zone), salesCsv(emptyList(), zone, CsvLabels.ENGLISH))
    }

    @Test
    fun labelsWithTheWrongNumberOfColumnsAreNotComplete() {
        assertTrue(id.isComplete)
        assertFalse(id.copy(salesHeader = id.salesHeader.dropLast(1)).isComplete)
        assertFalse(id.copy(productsHeader = listOf("Produk")).isComplete)
        assertFalse(id.copy(expensesHeader = id.expensesHeader + "x").isComplete)
    }

    @Test
    fun salesCsvUsesTheGivenWordsButKeepsDatesAndNumbersPlain() {
        val voided = Sale(
            id = 1, status = SaleStatus.CANCELLED, orderType = OrderType.TAKEAWAY, createdAt = at(2026, 11, 21, 8, 0),
            paidAt = at(2026, 11, 21, 8, 5), cancelledAt = at(2026, 11, 21, 8, 40), cancelReason = "Salah pesan",
            subtotal = 10_000, total = 10_000, cashReceived = 10_000, changeAmount = 0
        )
        val paid = Sale(
            id = 2, status = SaleStatus.PAID, orderType = OrderType.DINE_IN, createdAt = at(2026, 11, 21, 9, 0),
            paidAt = at(2026, 11, 21, 9, 30), subtotal = 30_000, total = 30_000, cashReceived = 50_000, changeAmount = 20_000
        )
        val lines = salesCsv(listOf(paid, voided), zone, id).removePrefix(CSV_BOM).split("\r\n").filter { it.isNotEmpty() }
        assertEquals(3, lines.size)
        assertTrue(lines[0].startsWith("ID penjualan,Status,Dibayar pada,Jenis pesanan,"))
        assertEquals("1,Void,2026-11-21 08:05,Bawa pulang,,,10000,0,0,0,0,0,10000,10000,0,2026-11-21 08:40,Salah pesan", lines[1])
        assertEquals("2,Lunas,2026-11-21 09:30,Makan di tempat,,,30000,0,0,0,0,0,30000,50000,20000,,", lines[2])
    }

    @Test
    fun productsAndExpensesUseTheGivenWords() {
        assertEquals(
            "Produk,Jumlah terjual,Pendapatan",
            productsCsv(listOf(ProductSales(2, "Teh", 1, 10_000)), id).removePrefix(CSV_BOM).split("\r\n")[0]
        )
        val rows = listOf(
            Expense(id = 1, categoryId = 1, name = "Gula", unitAmount = 5_000, quantity = 2, total = 10_000, pool = ExpensePool.DAILY_CASH, day = 20_000),
            Expense(id = 2, categoryId = 2, name = "Sewa", unitAmount = 1_000_000, quantity = 1, total = 1_000_000, pool = ExpensePool.OPERATIONAL, day = 20_000, cancelled = true)
        )
        val lines = expensesCsv(rows, mapOf(1L to "Bahan", 2L to "Sewa"), id).removePrefix(CSV_BOM).split("\r\n").filter { it.isNotEmpty() }
        assertEquals("Tanggal,Kategori,Keterangan,Harga satuan,Jumlah,Total,Kelompok,Status", lines[0])
        assertTrue(lines[1].endsWith(",10000,Kas harian,Aktif"))
        assertTrue(lines[2].endsWith(",1000000,Operasional,Dibatalkan"))
    }

    @Test
    fun aHeaderWithACommaIsQuoted() {
        val labels = id.copy(productsHeader = listOf("Produk, nama", "Jumlah", "Pendapatan"))
        assertEquals("\"Produk, nama\",Jumlah,Pendapatan", productsCsv(emptyList(), labels).removePrefix(CSV_BOM).split("\r\n")[0])
    }
}
