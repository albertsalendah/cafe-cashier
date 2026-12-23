package com.albertsalendah.cafecashier.ui.order

import com.albertsalendah.cafecashier.data.BusinessClock
import com.albertsalendah.cafecashier.data.db.Actor
import com.albertsalendah.cafecashier.data.db.NotAllowedException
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
        // A bill always has a name on it: with nobody signed in nothing is saved (G1.1).
        if (owner == null) throw NotAllowedException()
        val s = settingsDao.get() ?: Settings()
        val pricing = s.pricing()
        val amounts = calculateSale(draft.toCalcLines(), null, draft.orderType, pricing)
        // The time and the business date come from one instant (G0.2).
        val moment = businessClock.awaitMoment()
        val built = buildSale(
            draft = draft,
            amounts = amounts,
            pricing = pricing,
            pricingVersion = s.pricingVersion,
            discount = null,
            now = moment.millis,
            by = owner
        )
        return saleWriteDao.saveSale(built.sale, built.items, moment.day, owner.id, built.options)
    }
}
