package com.albertsalendah.cafecashier.ui.order

import com.albertsalendah.cafecashier.data.BusinessClock
import com.albertsalendah.cafecashier.data.db.Actor
import com.albertsalendah.cafecashier.data.db.SaleWriteDao
import com.albertsalendah.cafecashier.data.db.Settings
import com.albertsalendah.cafecashier.data.db.SettingsDao
import com.albertsalendah.cafecashier.domain.OrderDraft
import com.albertsalendah.cafecashier.domain.buildSale
import com.albertsalendah.cafecashier.domain.calculateSale
import com.albertsalendah.cafecashier.domain.pricing
import com.albertsalendah.cafecashier.domain.toCalcLines

// Saves an order as an open bill (a new one, or the saved bill the order was opened from) with the current
// pricing settings. Shared by the cart's "Save bill", the Lock prompt and the waiting carts. [owner] is who
// the bill is stamped with and whose waiting cart is removed in the same transaction (saveSale). Returns the
// sale id, or null when that bill is no longer open (nothing was changed).
class BillSaver(
    private val settingsDao: SettingsDao,
    private val saleWriteDao: SaleWriteDao,
    private val businessClock: BusinessClock
) {
    suspend fun saveAsBill(draft: OrderDraft, owner: Actor?): Long? {
        val s = settingsDao.get() ?: Settings()
        val pricing = s.pricing()
        val amounts = calculateSale(draft.toCalcLines(), null, draft.orderType, pricing)
        val built = buildSale(
            draft = draft,
            amounts = amounts,
            pricing = pricing,
            pricingVersion = s.pricingVersion,
            discount = null,
            now = businessClock.now(),
            by = owner
        )
        return saleWriteDao.saveSale(built.sale, built.items, businessClock.today(), owner?.id, built.options)
    }
}
