package com.albertsalendah.cafecashier.ui.menu.product

import android.net.Uri
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.albertsalendah.cafecashier.data.BusinessClock
import com.albertsalendah.cafecashier.data.ProductImageStore
import com.albertsalendah.cafecashier.data.db.Category
import com.albertsalendah.cafecashier.data.db.CategoryDao
import com.albertsalendah.cafecashier.data.db.Product
import com.albertsalendah.cafecashier.data.db.ProductDao
import com.albertsalendah.cafecashier.domain.MenuName
import com.albertsalendah.cafecashier.domain.cleanMenuName
import com.albertsalendah.cafecashier.domain.isMenuNameTaken
import com.albertsalendah.cafecashier.domain.nextSortOrder
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.launch
import java.io.File

// What the "are you sure?" popup has to explain when a discount is saved with a missing date.
sealed interface DiscountDateWarning {
    data object NoDates : DiscountDateWarning
    data class NoEndDate(val startDay: Long) : DiscountDateWarning
    data class NoStartDate(val endDay: Long) : DiscountDateWarning

    // The end date is already behind us, so the discount would never apply to any sale.
    data class EndInPast(val endDay: Long) : DiscountDateWarning
}

// productId == null means a new product. Built with its own factory in ProductEditScreen
// because it needs the id (the shared AppViewModelFactory has no arguments).
class ProductEditViewModel(
    private val productDao: ProductDao,
    categoryDao: CategoryDao,
    private val productId: Long?,
    initialCategoryId: Long?,
    private val imageStore: ProductImageStore,
    private val businessClock: BusinessClock
) : ViewModel() {

    // Today's business date (design D8), updated if it changes while the screen is open (#31).
    val today: StateFlow<Long> = businessClock.todayFlow
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), businessClock.today())

    // null = still loading.
    val categories: StateFlow<List<Category>?> = categoryDao.observeActive()
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), null)

    var name by mutableStateOf("")
        private set
    var priceText by mutableStateOf("")
        private set
    var categoryId by mutableStateOf(initialCategoryId)
        private set

    // Discount: whole percent as typed digits ("" = none), and an optional window of epoch days
    // (both ends inclusive, null = open on that side; see domain/DiscountWindow.kt).
    var discountText by mutableStateOf("")
        private set
    var discountStartDay by mutableStateOf<Long?>(null)
        private set
    var discountEndDay by mutableStateOf<Long?>(null)
        private set

    // Photo (optional): the stored file name, null = no photo. It is either the product's saved
    // photo or one copied in during this edit (listed in [imported]) that becomes permanent on Save.
    var imageName by mutableStateOf<String?>(null)
        private set
    var importing by mutableStateOf(false)
        private set
    var photoFailed by mutableStateOf(false)
        private set

    val imageFile: File? get() = imageName?.let(imageStore::fileFor)

    private var savedImageName: String? = null
    private val imported = mutableSetOf<String>()
    private var saved = false

    // False while an existing product is still being loaded from the database.
    var ready by mutableStateOf(productId == null)
        private set

    // True if the product to edit no longer exists (the screen then just closes).
    var missing by mutableStateOf(false)
        private set

    private var original: Product? = null
    private var busy = false

    val isNew: Boolean get() = productId == null

    private val price: Long? get() = priceText.toLongOrNull()

    val discountPercent: Int get() = discountText.toIntOrNull() ?: 0

    // The dates only matter while there is a discount; with 0% they are not saved.
    val datesInvalid: Boolean
        get() {
            val start = discountStartDay
            val end = discountEndDay
            return discountPercent > 0 && start != null && end != null && end < start
        }

    // Non-null when the discount would be saved with an end date in the past, or with a missing start
    // and/or end date. The screen asks the user to confirm before saving in that case.
    // An existing discount that was not changed in this edit is not asked about again (renaming a
    // product must not re-ask about its old discount).
    val dateWarning: DiscountDateWarning?
        get() {
            val percent = discountPercent
            if (percent <= 0) return null
            val start = discountStartDay
            val end = discountEndDay
            val saved = original
            if (saved != null &&
                saved.discountPercent == percent &&
                saved.discountStartDay == start &&
                saved.discountEndDay == end
            ) return null

            // Most serious first: a discount that can never apply.
            if (end != null && end < businessClock.today()) return DiscountDateWarning.EndInPast(end)
            return when {
                start != null && end != null -> null
                start != null -> DiscountDateWarning.NoEndDate(start)
                end != null -> DiscountDateWarning.NoStartDate(end)
                else -> DiscountDateWarning.NoDates
            }
        }

    // The visible products of every category, for the name check (H4): product names are unique among them.
    private var visibleNames by mutableStateOf(emptyList<MenuName>())

    // Another visible product already has the typed name (ignoring case and spaces). Save stays off.
    val nameTaken: Boolean
        get() = name.isNotBlank() && isMenuNameTaken(name, visibleNames, exceptId = productId)

    val canSave: Boolean
        get() = name.isNotBlank() && !nameTaken && (price ?: 0L) > 0L && categoryId != null &&
            !datesInvalid && !importing

    init {
        viewModelScope.launch {
            productDao.observeAllActive().collect { list -> visibleNames = list.map { MenuName(it.id, it.name) } }
        }
        if (productId != null) {
            viewModelScope.launch {
                val product = productDao.getById(productId)
                if (product == null) {
                    missing = true
                } else {
                    original = product
                    name = product.name
                    priceText = product.price.toString()
                    categoryId = product.categoryId
                    imageName = product.imagePath
                    savedImageName = product.imagePath
                    if (product.discountPercent > 0) {
                        discountText = product.discountPercent.toString()
                        discountStartDay = product.discountStartDay
                        discountEndDay = product.discountEndDay
                    }
                }
                ready = true
            }
        }
    }

    fun onNameChange(value: String) {
        name = value
    }

    // Digits only, whole rupiah. 12 digits is far above any real price and fits in a Long.
    fun onPriceChange(value: String) {
        priceText = value.filter { it.isDigit() }.take(12)
    }

    fun onCategoryChange(id: Long) {
        categoryId = id
    }

    // Digits only, at most 100 (a bigger number is clamped to 100).
    fun onDiscountChange(value: String) {
        val number = value.filter { it.isDigit() }.take(3).toIntOrNull()
        discountText = when {
            number == null -> ""
            number > 100 -> "100"
            else -> number.toString()
        }
    }

    // Copies the picked photo into app storage (downscaled). Nothing is permanent until Save.
    fun onPhotoPicked(uri: Uri) {
        photoFailed = false
        importing = true
        viewModelScope.launch {
            val name = imageStore.import(uri)
            importing = false
            if (name == null) {
                photoFailed = true
                return@launch
            }
            dropUnsavedPhoto() // replaces a photo picked earlier in this same edit
            imported += name
            imageName = name
        }
    }

    fun onPhotoRemoved() {
        photoFailed = false
        dropUnsavedPhoto()
        imageName = null
    }

    // Deletes the current photo only if it was copied in during this edit. The product's saved
    // photo is kept until Save, so Cancel leaves it untouched.
    private fun dropUnsavedPhoto() {
        val current = imageName
        if (current != null && current in imported) {
            imageStore.delete(current)
            imported -= current
        }
    }

    // The form was left without saving (Cancel, back, or after hiding): throw away photos copied in
    // during this edit.
    override fun onCleared() {
        if (!saved) imported.forEach(imageStore::delete)
    }

    fun onDiscountStartChange(epochDay: Long?) {
        discountStartDay = epochDay
    }

    fun onDiscountEndChange(epochDay: Long?) {
        discountEndDay = epochDay
    }

    fun save(onDone: () -> Unit) {
        val category = categoryId ?: return
        val priceValue = price ?: return
        if (!canSave || busy) return
        busy = true

        val percent = discountPercent
        // No discount = no dates stored.
        val start = if (percent > 0) discountStartDay else null
        val end = if (percent > 0) discountEndDay else null

        val cleanName = cleanMenuName(name) ?: return
        viewModelScope.launch {
            // Checked again against the database (H4), not only in the form.
            val visible = productDao.getAllActive().map { MenuName(it.id, it.name) }
            if (isMenuNameTaken(cleanName, visible, exceptId = productId)) {
                busy = false
                return@launch
            }
            val existing = original
            if (existing == null) {
                productDao.insert(
                    Product(
                        categoryId = category,
                        name = cleanName,
                        sortOrder = nextSortOrder(productDao.maxSortOrder(category)),
                        price = priceValue,
                        discountPercent = percent,
                        discountStartDay = start,
                        discountEndDay = end,
                        imagePath = imageName
                    )
                )
            } else {
                // A product moved to another category goes to the end of that category's manual order (#25).
                val order = if (category == existing.categoryId) existing.sortOrder
                else nextSortOrder(productDao.maxSortOrder(category))
                productDao.update(
                    existing.copy(
                        categoryId = category,
                        name = cleanName,
                        sortOrder = order,
                        price = priceValue,
                        discountPercent = percent,
                        discountStartDay = start,
                        discountEndDay = end,
                        imagePath = imageName
                    )
                )
            }
            // The photo is now permanent. Delete the old file if it was replaced or removed, and any
            // photo picked along the way that is not the final one.
            saved = true
            val keep = imageName
            if (savedImageName != keep) imageStore.delete(savedImageName)
            imported.filter { it != keep }.forEach(imageStore::delete)
            imported.clear()
            onDone()
        }
    }

    // Products are never deleted; hiding sets archived = true.
    fun hide(onDone: () -> Unit) {
        val existing = original ?: return
        if (busy) return
        busy = true
        viewModelScope.launch {
            productDao.update(existing.copy(archived = true))
            onDone()
        }
    }
}
