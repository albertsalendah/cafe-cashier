package com.albertsalendah.cafecashier.ui.menu.discount

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.albertsalendah.cafecashier.data.BusinessClock
import com.albertsalendah.cafecashier.data.db.AuditedWriteDao
import com.albertsalendah.cafecashier.data.db.OrderDiscount
import com.albertsalendah.cafecashier.data.db.OrderDiscountDao
import com.albertsalendah.cafecashier.domain.cleanAuditNote
import com.albertsalendah.cafecashier.domain.cleanDiscountName
import com.albertsalendah.cafecashier.domain.cleanDiscountPercent
import com.albertsalendah.cafecashier.domain.discountChangeEntries
import com.albertsalendah.cafecashier.domain.discountCreatedEntry
import com.albertsalendah.cafecashier.domain.discountHiddenEntry
import com.albertsalendah.cafecashier.domain.isDiscountNameTaken
import com.albertsalendah.cafecashier.domain.toAuditWho
import com.albertsalendah.cafecashier.ui.session.SessionHolder
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.launch

// One-shot message for the screen to show once (a snackbar), then clear with messageShown().
enum class DiscountMessage { RestoreNameTaken }

// Order discount presets are percent only (#7/#23). Names are unique among the visible presets, presets are
// hidden (archived) and never deleted, and every create/rename/percent change/hide/restore is logged in the
// same transaction (N3). Only the Admin reaches this screen (Menu tab).
class OrderDiscountListViewModel(
    private val dao: OrderDiscountDao,
    private val audit: AuditedWriteDao,
    private val session: SessionHolder,
    private val clock: BusinessClock
) : ViewModel() {

    // null = still loading.
    val discounts: StateFlow<List<OrderDiscount>?> = dao.observeActive()
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), null)

    private val _showHidden = MutableStateFlow(false)
    val showHidden: StateFlow<Boolean> = _showHidden.asStateFlow()

    // Always queried: the screen needs the count to decide whether to show the "Show hidden" switch.
    val hiddenDiscounts: StateFlow<List<OrderDiscount>> = dao.observeArchived()
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), emptyList())

    private val _message = MutableStateFlow<DiscountMessage?>(null)
    val message: StateFlow<DiscountMessage?> = _message.asStateFlow()

    fun setShowHidden(show: Boolean) {
        _showHidden.value = show
    }

    /** Whether another visible preset already uses [name]. The dialog asks this while typing. */
    fun isNameTaken(name: String, exceptId: Long? = null): Boolean =
        isDiscountNameTaken(name, discounts.value.orEmpty(), exceptId)

    fun add(name: String, percent: Int) {
        val cleanName = cleanDiscountName(name) ?: return
        val cleanPercent = cleanDiscountPercent(percent) ?: return
        viewModelScope.launch {
            // Checked again against the database right before saving.
            if (isDiscountNameTaken(cleanName, dao.getAll())) return@launch
            val who = session.requireAdmin()?.toAuditWho() ?: return@launch
            val now = clock.now()
            audit.addDiscount(OrderDiscount(name = cleanName, percent = cleanPercent)) { saved ->
                listOf(discountCreatedEntry(now, who, saved))
            }
        }
    }

    // Changing a preset needs the reason note, which is logged with the change (G3.3).
    fun update(discount: OrderDiscount, name: String, percent: Int, note: String) {
        val cleanName = cleanDiscountName(name) ?: return
        val cleanPercent = cleanDiscountPercent(percent) ?: return
        val reason = cleanAuditNote(note) ?: return
        viewModelScope.launch {
            // A hidden preset is only checked against the visible ones, like when it is restored.
            if (isDiscountNameTaken(cleanName, dao.getAll(), exceptId = discount.id)) return@launch
            val who = session.requireAdmin()?.toAuditWho() ?: return@launch
            val entries = discountChangeEntries(clock.now(), who, discount, cleanName, cleanPercent, reason)
            if (entries.isEmpty()) return@launch
            audit.changeDiscount(discount.copy(name = cleanName, percent = cleanPercent), entries)
        }
    }

    // Presets are never deleted: they are hidden from the checkout. Past sales keep their own copy.
    fun archive(discount: OrderDiscount, note: String) {
        val reason = cleanAuditNote(note) ?: return
        viewModelScope.launch {
            val who = session.requireAdmin()?.toAuditWho() ?: return@launch
            audit.changeDiscount(
                discount.copy(archived = true),
                listOf(discountHiddenEntry(clock.now(), who, discount, hidden = true, note = reason))
            )
        }
    }

    // Bring a hidden preset back, unless a visible one has taken its name meanwhile (then rename first).
    fun restore(discount: OrderDiscount, note: String) {
        val reason = cleanAuditNote(note) ?: return
        viewModelScope.launch {
            if (isDiscountNameTaken(discount.name, dao.getAll(), exceptId = discount.id)) {
                _message.value = DiscountMessage.RestoreNameTaken
                return@launch
            }
            val who = session.requireAdmin()?.toAuditWho() ?: return@launch
            audit.changeDiscount(
                discount.copy(archived = false),
                listOf(discountHiddenEntry(clock.now(), who, discount, hidden = false, note = reason))
            )
        }
    }

    fun messageShown() {
        _message.value = null
    }
}
