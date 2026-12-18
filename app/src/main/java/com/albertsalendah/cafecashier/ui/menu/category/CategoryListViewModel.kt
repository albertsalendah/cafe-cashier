package com.albertsalendah.cafecashier.ui.menu.category

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.albertsalendah.cafecashier.data.db.Category
import com.albertsalendah.cafecashier.data.db.CategoryDao
import com.albertsalendah.cafecashier.data.db.ProductDao
import com.albertsalendah.cafecashier.domain.MenuName
import com.albertsalendah.cafecashier.domain.cleanMenuName
import com.albertsalendah.cafecashier.domain.isMenuNameTaken
import com.albertsalendah.cafecashier.domain.movedOrder
import com.albertsalendah.cafecashier.domain.nextSortOrder
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.launch

// One-shot messages for the screen to show once (a snackbar), then clear with messageShown().
enum class CategoryMessage { ArchiveBlockedHasProducts, RestoreNameTaken }

class CategoryListViewModel(
    private val categoryDao: CategoryDao,
    private val productDao: ProductDao
) : ViewModel() {

    // null = still loading (so the screen doesn't flash "no categories" before the first query returns).
    // WhileSubscribed(5000) keeps the query alive across a rotation instead of restarting it.
    val categories: StateFlow<List<Category>?> = categoryDao.observeActive()
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), null)

    private val _showHidden = MutableStateFlow(false)
    val showHidden: StateFlow<Boolean> = _showHidden.asStateFlow()

    // Always queried: the screen needs the count to decide whether to show the "Show hidden" switch.
    val hiddenCategories: StateFlow<List<Category>> = categoryDao.observeArchived()
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), emptyList())

    private val _message = MutableStateFlow<CategoryMessage?>(null)
    val message: StateFlow<CategoryMessage?> = _message.asStateFlow()

    fun setShowHidden(show: Boolean) {
        _showHidden.value = show
    }

    // Whether another visible category already has this name (H4), for the dialog while typing.
    fun isNameTaken(name: String, exceptId: Long? = null): Boolean =
        isMenuNameTaken(name, categories.value.orEmpty().map { MenuName(it.id, it.name) }, exceptId)

    // A new category goes to the end of the manual order once one exists, else it stays in name order (#25).
    fun add(name: String) {
        val clean = cleanMenuName(name) ?: return
        viewModelScope.launch {
            // Checked again against the database (H4), not only in the dialog.
            if (taken(clean, null)) return@launch
            categoryDao.insert(Category(name = clean, sortOrder = nextSortOrder(categoryDao.maxSortOrder())))
        }
    }

    fun rename(category: Category, name: String) {
        val clean = cleanMenuName(name) ?: return
        viewModelScope.launch {
            if (taken(clean, category.id)) return@launch
            categoryDao.update(category.copy(name = clean))
        }
    }

    private suspend fun taken(name: String, exceptId: Long?): Boolean =
        isMenuNameTaken(name, categoryDao.getAllActive().map { MenuName(it.id, it.name) }, exceptId)

    // Move one place up or down in the manual order (#25). The visible categories get the numbers 1..n in
    // their new order; hidden ones keep theirs.
    fun move(category: Category, up: Boolean) {
        val shown = categories.value ?: return
        val order = movedOrder(shown.map { it.id }, category.id, up) ?: return
        val byId = shown.associateBy { it.id }
        viewModelScope.launch {
            categoryDao.updateAll(order.mapIndexed { i, id -> byId.getValue(id).copy(sortOrder = i + 1) })
        }
    }

    // Categories are never deleted. A category with active products can't be hidden.
    fun archive(category: Category) {
        viewModelScope.launch {
            if (productDao.countActiveInCategory(category.id) > 0) {
                _message.value = CategoryMessage.ArchiveBlockedHasProducts
            } else {
                categoryDao.update(category.copy(archived = true))
            }
        }
    }

    // Bring a hidden category back. It moves from the hidden list to the active list by itself,
    // because both lists are live queries.
    // Unless a visible category has taken its name meanwhile (then rename one of them first, H4).
    fun restore(category: Category) {
        viewModelScope.launch {
            if (taken(category.name, category.id)) {
                _message.value = CategoryMessage.RestoreNameTaken
                return@launch
            }
            categoryDao.update(category.copy(archived = false))
        }
    }

    fun messageShown() {
        _message.value = null
    }
}
