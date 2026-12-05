package com.albertsalendah.cafecashier.ui.menu.product

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.albertsalendah.cafecashier.data.BusinessClock
import com.albertsalendah.cafecashier.data.db.Category
import com.albertsalendah.cafecashier.data.db.CategoryDao
import com.albertsalendah.cafecashier.data.db.Product
import com.albertsalendah.cafecashier.data.db.ProductDao
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.flatMapLatest
import kotlinx.coroutines.flow.flowOf
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.launch

@OptIn(ExperimentalCoroutinesApi::class)
class ProductListViewModel(
    categoryDao: CategoryDao,
    private val productDao: ProductDao,
    businessClock: BusinessClock
) : ViewModel() {

    // Today's business date (design D8), updated if it changes while the screen is open (#31).
    val today: StateFlow<Long> = businessClock.todayFlow
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), businessClock.today())

    // null = still loading.
    val categories: StateFlow<List<Category>?> = categoryDao.observeActive()
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), null)

    private val picked = MutableStateFlow<Long?>(null)

    // The chip that is selected. Falls back to the first category when nothing is picked yet,
    // or when the picked category was hidden in the meantime.
    val selectedCategoryId: StateFlow<Long?> = combine(categories, picked) { cats, id ->
        when {
            cats == null -> null
            cats.any { it.id == id } -> id
            else -> cats.firstOrNull()?.id
        }
    }.stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), null)

    // null = still loading. Switches to the new category's query whenever the chip changes.
    val products: StateFlow<List<Product>?> = selectedCategoryId
        .flatMapLatest { id ->
            if (id == null) flowOf(emptyList()) else productDao.observeActiveByCategory(id)
        }
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), null)

    private val _showHidden = MutableStateFlow(false)
    val showHidden: StateFlow<Boolean> = _showHidden.asStateFlow()

    // Hidden products of the selected category. Always queried (the screen needs the count to decide
    // whether to show the "Show hidden" switch), and it follows the selected chip.
    // Chips only list visible categories, so a hidden product always belongs to a visible one here
    // (hidden categories are restored first, from the category screen).
    val hiddenProducts: StateFlow<List<Product>> = selectedCategoryId
        .flatMapLatest { id ->
            if (id == null) flowOf(emptyList()) else productDao.observeArchivedByCategory(id)
        }
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), emptyList())

    fun selectCategory(id: Long) {
        picked.value = id
    }

    fun setShowHidden(show: Boolean) {
        _showHidden.value = show
    }

    // Bring a hidden product back. It moves from the hidden list to the active list by itself,
    // because both lists are live queries.
    fun restore(product: Product) {
        viewModelScope.launch { productDao.update(product.copy(archived = false)) }
    }
}
