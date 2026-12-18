package com.albertsalendah.cafecashier.ui.bills

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.albertsalendah.cafecashier.R
import com.albertsalendah.cafecashier.data.db.AppUserDao
import com.albertsalendah.cafecashier.data.db.BookDao
import com.albertsalendah.cafecashier.data.db.ProductDao
import com.albertsalendah.cafecashier.data.db.Sale
import com.albertsalendah.cafecashier.data.db.SaleDao
import com.albertsalendah.cafecashier.data.db.SaleStatus
import com.albertsalendah.cafecashier.data.db.SaleWriteDao
import com.albertsalendah.cafecashier.data.db.SavedCartDao
import com.albertsalendah.cafecashier.data.db.Settings
import com.albertsalendah.cafecashier.data.db.SettingsDao
import com.albertsalendah.cafecashier.domain.UserRole
import com.albertsalendah.cafecashier.domain.WaitingCart
import com.albertsalendah.cafecashier.domain.bookLabel
import com.albertsalendah.cafecashier.domain.draftFromSale
import com.albertsalendah.cafecashier.domain.pricing
import com.albertsalendah.cafecashier.domain.waitingCarts
import com.albertsalendah.cafecashier.ui.order.CartActionResult
import com.albertsalendah.cafecashier.ui.order.OrderDraftHolder
import com.albertsalendah.cafecashier.ui.order.WaitingCartService
import com.albertsalendah.cafecashier.ui.order.messageRes
import com.albertsalendah.cafecashier.ui.session.SessionHolder
import kotlinx.coroutines.flow.MutableSharedFlow
import kotlinx.coroutines.flow.SharedFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asSharedFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.launch
import kotlin.coroutines.cancellation.CancellationException

class BillsViewModel(
    saleDao: SaleDao,
    private val saleWriteDao: SaleWriteDao,
    private val productDao: ProductDao,
    bookDao: BookDao,
    private val holder: OrderDraftHolder,
    savedCartDao: SavedCartDao,
    appUserDao: AppUserDao,
    settingsDao: SettingsDao,
    private val session: SessionHolder,
    private val carts: WaitingCartService
) : ViewModel() {

    // The open bills, newest first. null until the first load.
    val bills: StateFlow<List<Sale>?> = saleDao.observeByStatus(SaleStatus.OPEN)
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), null)

    // Book id -> "2027-001", to mark a bill carried over from an earlier book.
    val bookLabels: StateFlow<Map<Long, String>> = bookDao.observeLabels()
        .map { list -> list.associate { it.id to bookLabel(it.labelYear, it.labelNumber) } }
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), emptyMap())

    // The current Settings.pricingVersion (null until read). An open bill saved under another version is marked
    // "amount may change at payment" (Q47, design D4).
    val pricingVersion: StateFlow<Int?> = settingsDao.observe()
        .map { (it ?: Settings()).pricingVersion }
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), null)

    // The carts people left waiting (H5), shown to an Admin only. The signed-in person's own cart is the live
    // one on the Order tab, so it is not listed.
    val waitingCarts: StateFlow<List<WaitingCart>> = combine(
        savedCartDao.observeCarts(),
        savedCartDao.observeLines(),
        appUserDao.observeAll(),
        settingsDao.observe(),
        session.currentUser
    ) { cartRows, lines, users, settings, me ->
        if (me?.role != UserRole.ADMIN) {
            emptyList()
        } else {
            waitingCarts(cartRows, lines, users, (settings ?: Settings()).pricing(), excludeUserId = me.id)
        }
    }.stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), emptyList())

    private val _messages = MutableSharedFlow<Int>(extraBufferCapacity = 1)
    val messages: SharedFlow<Int> = _messages.asSharedFlow()

    // Opening a different bill would throw away an order that has not been saved: the screen asks first.
    fun needsReplaceConfirm(saleId: Long): Boolean =
        holder.draft.value.saleId != saleId && holder.hasUnsavedChanges()

    // Load the bill into the order being edited, then call [onOpened] (the screen opens the cart).
    // If that very bill is already loaded it is left as it is, so unsaved edits are kept.
    fun open(saleId: Long, onOpened: () -> Unit) {
        if (holder.draft.value.saleId == saleId) {
            onOpened()
            return
        }
        viewModelScope.launch {
            try {
                val sale = saleWriteDao.getSale(saleId)
                if (sale == null || sale.status != SaleStatus.OPEN) {
                    _messages.tryEmit(R.string.bill_not_open)
                    return@launch
                }
                val items = saleWriteDao.getItems(saleId)
                val categories = items.map { it.productId }.distinct()
                    .mapNotNull { id -> productDao.getById(id)?.let { id to it.categoryId } }
                    .toMap()
                val options = saleWriteDao.getOptions(saleId).groupBy { it.saleItemId }
                holder.load(draftFromSale(sale, items, categories, options))
                onOpened()
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                _messages.tryEmit(R.string.bill_open_failed)
            }
        }
    }

    private var cartBusy = false

    /** Save someone's waiting cart as a bill under their name (Admin only). */
    fun saveCart(userId: Long) = actOnCart { carts.saveAsBill(userId, canActForOthers = true) }

    /** Throw someone's waiting cart away; logged, no reason asked (Admin only). */
    fun discardCart(userId: Long) = actOnCart { carts.discard(userId, canActForOthers = true) }

    private fun actOnCart(action: suspend () -> CartActionResult) {
        if (cartBusy) return
        cartBusy = true
        viewModelScope.launch {
            try {
                val admin = session.currentAppUser()?.role == UserRole.ADMIN
                val result = if (admin) action() else CartActionResult.NOT_ALLOWED
                _messages.tryEmit(result.messageRes())
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                _messages.tryEmit(R.string.waiting_cart_failed)
            } finally {
                cartBusy = false
            }
        }
    }
}
