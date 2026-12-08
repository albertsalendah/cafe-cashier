package com.albertsalendah.cafecashier.ui.sales

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.albertsalendah.cafecashier.data.db.BookDao
import com.albertsalendah.cafecashier.data.db.Sale
import com.albertsalendah.cafecashier.data.db.SaleDao
import com.albertsalendah.cafecashier.data.db.SaleItem
import com.albertsalendah.cafecashier.data.db.SaleItemDao
import com.albertsalendah.cafecashier.data.db.SaleWriteDao
import com.albertsalendah.cafecashier.data.db.toActor
import com.albertsalendah.cafecashier.domain.UserRole
import com.albertsalendah.cafecashier.domain.cleanVoidReason
import com.albertsalendah.cafecashier.ui.session.SessionHolder
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.launch
import kotlin.coroutines.cancellation.CancellationException

data class SaleDetailState(val sale: Sale, val items: List<SaleItem>)

// Voiding is Admin only (tier 3). The screen hides the button for others, and [void] checks again here,
// with the person signed in at that moment, who is also recorded on the sale.
// (The "type your PIN again" check for a void (H2) comes with Phase 5.) Only while the sale's book is
// open: see [voidable] and SaleWriteDao.voidPaidSale.
class SaleDetailViewModel(
    private val saleId: Long,
    saleDao: SaleDao,
    saleItemDao: SaleItemDao,
    private val saleWriteDao: SaleWriteDao,
    bookDao: BookDao,
    private val session: SessionHolder,
    private val now: () -> Long = System::currentTimeMillis
) : ViewModel() {

    // null = still loading or the sale doesn't exist (the screen shows "not found" after a moment of spinner;
    // see [loaded]).
    val state: StateFlow<SaleDetailState?> = combine(
        saleDao.observeById(saleId),
        saleItemDao.observeBySale(saleId)
    ) { sale, items -> sale?.let { SaleDetailState(it, items) } }
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), null)

    // A paid sale can be voided only while its own book is open (findings §3): once the book is closed
    // its report is frozen. A sale with no book (from before books) can no longer be voided.
    val voidable: StateFlow<Boolean> = combine(
        saleDao.observeById(saleId),
        bookDao.observeOpenBook()
    ) { sale, open -> sale?.bookId != null && sale.bookId == open?.id }
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), false)

    private val _voiding = MutableStateFlow(false)
    val voiding: StateFlow<Boolean> = _voiding.asStateFlow()

    private val _failed = MutableStateFlow(false)
    val failed: StateFlow<Boolean> = _failed.asStateFlow()

    fun failureShown() {
        _failed.value = false
    }

    // Voids the paid sale. Needs a reason (blank is refused). The sale stays in the history, marked as
    // voided, and no longer counts in the closing cash or the reports. Does nothing twice.
    fun void(reason: String) {
        val clean = cleanVoidReason(reason) ?: return
        if (_voiding.value) return
        _voiding.value = true
        viewModelScope.launch {
            try {
                val user = session.currentAppUser()
                val ok = user != null && user.role == UserRole.ADMIN &&
                    saleWriteDao.voidPaidSale(saleId, clean, now(), by = user.toActor(), byRole = user.role)
                if (!ok) _failed.value = true
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                _failed.value = true
            } finally {
                _voiding.value = false
            }
        }
    }
}
