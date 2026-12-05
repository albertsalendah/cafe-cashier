package com.albertsalendah.cafecashier.ui.menu.discount

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.albertsalendah.cafecashier.data.db.OrderDiscount
import com.albertsalendah.cafecashier.data.db.OrderDiscountDao
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.launch

// Order discount presets are percent only (#7/#23). Unique names and archiving come with Phase 3.
class OrderDiscountListViewModel(
    private val dao: OrderDiscountDao
) : ViewModel() {

    // null = still loading.
    val discounts: StateFlow<List<OrderDiscount>?> = dao.observeAll()
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), null)

    fun add(name: String, percent: Int) {
        val clean = cleanPercent(percent) ?: return
        val trimmed = name.trim()
        if (trimmed.isEmpty()) return
        viewModelScope.launch { dao.insert(OrderDiscount(name = trimmed, percent = clean)) }
    }

    fun update(discount: OrderDiscount, name: String, percent: Int) {
        val clean = cleanPercent(percent) ?: return
        val trimmed = name.trim()
        if (trimmed.isEmpty()) return
        viewModelScope.launch { dao.update(discount.copy(name = trimmed, percent = clean)) }
    }

    // A real delete for now: sales snapshot the name and percent they used, so past sales are not affected.
    fun delete(discount: OrderDiscount) {
        viewModelScope.launch { dao.delete(discount) }
    }

    // A discount of 0 does nothing, so it is rejected; the most is 100.
    private fun cleanPercent(percent: Int): Int? = if (percent <= 0) null else percent.coerceAtMost(100)
}
