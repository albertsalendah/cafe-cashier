package com.albertsalendah.cafecashier.ui.menu.product

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.albertsalendah.cafecashier.data.BusinessClock
import com.albertsalendah.cafecashier.domain.cleanAuditNote
import com.albertsalendah.cafecashier.domain.productHiddenEntry
import com.albertsalendah.cafecashier.domain.toAuditWho
import com.albertsalendah.cafecashier.ui.session.SessionHolder
import com.albertsalendah.cafecashier.data.db.AuditedWriteDao
import com.albertsalendah.cafecashier.data.db.Category
import com.albertsalendah.cafecashier.data.db.CategoryDao
import com.albertsalendah.cafecashier.data.db.Product
import com.albertsalendah.cafecashier.data.db.ProductDao
import com.albertsalendah.cafecashier.domain.MenuName
import com.albertsalendah.cafecashier.domain.isMenuNameTaken
import com.albertsalendah.cafecashier.domain.movedOrder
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

// One-shot message for the screen (a snackbar), then cleared with messageShown().
enum class ProductMessage { RestoreNameTaken }

@OptIn(ExperimentalCoroutinesApi::class)
class ProductListViewModel(
    categoryDao: CategoryDao,
    private val productDao: ProductDao,
    businessClock: BusinessClock,
    private val session: SessionHolder,
    private val audit: AuditedWriteDao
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
    // Unless a visible product has taken its name meanwhile (then rename one of them first, H4).
    fun restore(product: Product, note: String) {
        val reason = cleanAuditNote(note) ?: return
        viewModelScope.launch {
            val who = session.requireAdmin()?.toAuditWho() ?: return@launch
            val visible = productDao.getAllActive().map { MenuName(it.id, it.name) }
            if (isMenuNameTaken(product.name, visible, exceptId = product.id)) {
                _message.value = ProductMessage.RestoreNameTaken
                return@launch
            }
            audit.changeProduct(
                product.copy(archived = false),
                listOf(productHiddenEntry(System.currentTimeMillis(), who, product, false, reason))
            )
        }
    }

    // Move one place up or down in the manual order of the category (#25). The visible products get the
    // numbers 1..n in their new order; hidden ones keep theirs.
    fun move(product: Product, up: Boolean) {
        val shown = products.value ?: return
        val order = movedOrder(shown.map { it.id }, product.id, up) ?: return
        val byId = shown.associateBy { it.id }
        viewModelScope.launch {
            if (session.requireAdmin() == null) return@launch
            productDao.updateAll(order.mapIndexed { i, id -> byId.getValue(id).copy(sortOrder = i + 1) })
        }
    }

    private val _message = MutableStateFlow<ProductMessage?>(null)
    val message: StateFlow<ProductMessage?> = _message.asStateFlow()

    fun messageShown() {
        _message.value = null
    }
}
