package com.albertsalendah.cafecashier.ui.order

import com.albertsalendah.cafecashier.R
import com.albertsalendah.cafecashier.data.BusinessClock
import com.albertsalendah.cafecashier.data.db.AppUserDao
import com.albertsalendah.cafecashier.data.db.SavedCartDao
import com.albertsalendah.cafecashier.data.db.SettingsDao
import com.albertsalendah.cafecashier.data.db.Settings
import com.albertsalendah.cafecashier.data.db.toActor
import com.albertsalendah.cafecashier.domain.OrderDraft
import com.albertsalendah.cafecashier.domain.WaitingCart
import com.albertsalendah.cafecashier.domain.calculateSale
import com.albertsalendah.cafecashier.domain.cartDiscardedEntry
import com.albertsalendah.cafecashier.domain.pricing
import com.albertsalendah.cafecashier.domain.restoreCart
import com.albertsalendah.cafecashier.domain.toAuditWho
import com.albertsalendah.cafecashier.domain.toCalcLines
import com.albertsalendah.cafecashier.domain.toDraft
import com.albertsalendah.cafecashier.domain.waitingCarts
import com.albertsalendah.cafecashier.ui.session.SessionHolder
import kotlinx.coroutines.flow.first

enum class CartActionResult {
    SAVED,
    DISCARDED,
    GONE,        // the cart was already gone
    STALE,       // it changed a bill that is no longer open: the cart was removed instead
    EMPTY,       // nothing left in it that can be saved as a bill
    NOT_ALLOWED
}

/** The text for a snackbar after acting on a cart. */
fun CartActionResult.messageRes(): Int = when (this) {
    CartActionResult.SAVED -> R.string.waiting_cart_saved
    CartActionResult.DISCARDED -> R.string.waiting_cart_discarded
    CartActionResult.GONE -> R.string.waiting_cart_gone
    CartActionResult.STALE -> R.string.waiting_cart_stale
    CartActionResult.EMPTY -> R.string.waiting_cart_empty
    CartActionResult.NOT_ALLOWED -> R.string.waiting_cart_failed
}

// What can be done with a person's saved cart: save it as a bill under the owner's name, or throw it away
// (logged, no reason asked). Used by the Bills tab, the closing flow and the Lock prompt (H5, Phase 4d).
// Anyone may act on their own cart; acting on someone else's needs [canActForOthers] (an Admin, or the
// person closing the book). When the cart acted on is the signed-in person's own, the live order is
// emptied too, so the keeper does not save it again.
class WaitingCartService(
    private val dao: SavedCartDao,
    private val appUserDao: AppUserDao,
    private val settingsDao: SettingsDao,
    private val billSaver: BillSaver,
    private val holder: OrderDraftHolder,
    private val session: SessionHolder,
    private val businessClock: BusinessClock
) {
    /** The waiting carts right now (for the closing flow), everyone's including the signed-in person's. */
    suspend fun listAll(): List<WaitingCart> {
        val pricing = (settingsDao.get() ?: Settings()).pricing()
        return waitingCarts(dao.getAllCarts(), dao.getAllLines(), appUserDao.observeAll().first(), pricing)
    }

    suspend fun saveAsBill(userId: Long, canActForOthers: Boolean): CartActionResult {
        val me = session.currentAppUser() ?: return CartActionResult.NOT_ALLOWED
        if (userId != me.id && !canActForOthers) return CartActionResult.NOT_ALLOWED
        val stored = dao.loadFor(userId) ?: return CartActionResult.GONE
        val restored = restoreCart(stored)
        if (restored == null) {
            dao.deleteCart(userId)
            clearIfOwn(userId)
            return CartActionResult.STALE
        }
        if (restored.draft.activeLines.isEmpty()) return CartActionResult.EMPTY
        val owner = appUserDao.getById(userId)?.toActor() ?: return CartActionResult.NOT_ALLOWED
        val id = billSaver.saveAsBill(restored.draft, owner)
        if (id == null) {
            dao.deleteCart(userId)
            clearIfOwn(userId)
            return CartActionResult.STALE
        }
        clearIfOwn(userId)
        return CartActionResult.SAVED
    }

    suspend fun discard(userId: Long, canActForOthers: Boolean): CartActionResult {
        val me = session.currentAppUser() ?: return CartActionResult.NOT_ALLOWED
        if (userId != me.id && !canActForOthers) return CartActionResult.NOT_ALLOWED
        val stored = dao.loadFor(userId) ?: return CartActionResult.GONE
        discardDraft(userId, stored.cart.toDraft(stored.lines))
        clearIfOwn(userId)
        return CartActionResult.DISCARDED
    }

    /** Throws [draft] (the signed-in person's live order, maybe not saved yet) away and logs it. */
    suspend fun discardLive(draft: OrderDraft) {
        val me = session.currentAppUser() ?: return
        discardDraft(me.id, draft)
        holder.clear()
    }

    private suspend fun discardDraft(ownerId: Long, draft: OrderDraft) {
        val pricing = (settingsDao.get() ?: Settings()).pricing()
        val total = calculateSale(draft.toCalcLines(), null, draft.orderType, pricing).total
        val who = session.currentAppUser()?.toAuditWho()
        dao.discardCart(ownerId, cartDiscardedEntry(businessClock.now(), who, ownerId, draft.itemCount, total))
    }

    private suspend fun clearIfOwn(userId: Long) {
        if (session.currentAppUser()?.id == userId) holder.clear()
    }
}
