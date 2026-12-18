package com.albertsalendah.cafecashier.data.db

// A stand-in for the abstract queries of SaleWriteDao, shared by the sale tests (Room writes the real ones).
// saveSale, cancelOpenSale and voidPaidSale are plain Kotlin on top of these, so they run for real in the tests.
// When SaleWriteDao gets a new abstract query, add it here once instead of in every test.
class InMemorySaleWriteDao : SaleWriteDao() {
    val sales = mutableMapOf<Long, Sale>()
    val items = mutableListOf<SaleItem>()
    val options = mutableListOf<SaleItemOption>()
    val audit = mutableListOf<AuditEntry>()
    val billCounters = mutableMapOf<Long, Int>()
    val refundCounts = mutableMapOf<Long, Int>()
    val deletedCarts = mutableListOf<Long>()

    /** The book a payment is stamped with; null = no open book. */
    var openBook: Book? = null

    private var nextSale = 1L
    private var nextItem = 1L
    private var nextOption = 1L

    override suspend fun getSale(id: Long): Sale? = sales[id]
    override suspend fun getItems(saleId: Long): List<SaleItem> =
        items.filter { it.saleId == saleId }.sortedBy { it.id }

    override suspend fun insertSale(sale: Sale): Long {
        val id = nextSale++
        sales[id] = sale.copy(id = id)
        return id
    }

    override suspend fun updateSale(sale: Sale) { sales[sale.id] = sale }

    override suspend fun insertItems(items: List<SaleItem>): List<Long> = items.map {
        val id = nextItem++
        this.items += it.copy(id = id)
        id
    }

    override suspend fun updateItems(items: List<SaleItem>) {
        items.forEach { new ->
            val i = this.items.indexOfFirst { it.id == new.id }
            require(i >= 0) { "no such item ${new.id}" }
            this.items[i] = new
        }
    }

    override suspend fun getOptions(saleId: Long): List<SaleItemOption> {
        val ids = getItems(saleId).map { it.id }.toSet()
        return options.filter { it.saleItemId in ids }
    }

    override suspend fun insertOptions(options: List<SaleItemOption>) {
        options.forEach { this.options += it.copy(id = nextOption++) }
    }

    override suspend fun deleteOptionsOf(itemIds: List<Long>) {
        options.removeAll { it.saleItemId in itemIds }
    }

    override suspend fun insertAudit(entry: AuditEntry): Long {
        audit += entry
        return audit.size.toLong()
    }

    override suspend fun getOpenBook(): Book? = openBook
    override suspend fun refundCount(saleId: Long): Int = refundCounts[saleId] ?: 0
    override suspend fun lastBillNumber(businessDate: Long): Int? = billCounters[businessDate]
    override suspend fun upsertBillCounter(counter: BillCounter) { billCounters[counter.businessDate] = counter.lastNumber }
    override suspend fun deleteSavedCart(userId: Long) { deletedCarts += userId }
}
