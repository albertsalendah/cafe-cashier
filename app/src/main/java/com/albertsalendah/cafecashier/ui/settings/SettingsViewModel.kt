package com.albertsalendah.cafecashier.ui.settings

import android.net.Uri
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.albertsalendah.cafecashier.data.ProductImageStore
import com.albertsalendah.cafecashier.data.db.AuditedWriteDao
import com.albertsalendah.cafecashier.data.db.DEFAULT_NEW_DAY_HOUR
import com.albertsalendah.cafecashier.data.db.RoundingMode
import com.albertsalendah.cafecashier.data.db.SaleDao
import com.albertsalendah.cafecashier.data.db.SaleStatus
import com.albertsalendah.cafecashier.data.db.Settings
import com.albertsalendah.cafecashier.data.db.SettingsDao
import com.albertsalendah.cafecashier.domain.DEFAULT_IDLE_LOCK_MINUTES
import com.albertsalendah.cafecashier.domain.IDLE_LOCK_CHOICES
import com.albertsalendah.cafecashier.domain.PricingSettings
import com.albertsalendah.cafecashier.domain.openBillsWarningCount
import com.albertsalendah.cafecashier.domain.parseCountTolerance
import com.albertsalendah.cafecashier.domain.parseServicePercent
import com.albertsalendah.cafecashier.domain.parseRoundingStep
import com.albertsalendah.cafecashier.domain.pricingChanged
import com.albertsalendah.cafecashier.domain.MAX_AUDIT_NOTE_LENGTH
import com.albertsalendah.cafecashier.domain.cleanAuditNote
import com.albertsalendah.cafecashier.domain.settingsChanges
import com.albertsalendah.cafecashier.domain.settingsEntries
import com.albertsalendah.cafecashier.domain.toAuditWho
import com.albertsalendah.cafecashier.domain.parseTaxPercent
import com.albertsalendah.cafecashier.ui.cleanAmountDigits
import com.albertsalendah.cafecashier.ui.session.SessionHolder
import java.io.File
import kotlinx.coroutines.launch

private const val MAX_NAME_LENGTH = 60
private const val MAX_TEXT_LENGTH = 200

// The Settings form: nothing is saved until Save. Tax and the service charge are optional: switched off =
// percent 0, and no such line appears anywhere in the app. A pricing change that would touch open bills
// asks first (Q47). The logo file lives next to the product photos
// (ProductImageStore); a picture copied in during this edit is deleted again unless Save keeps it.
class SettingsViewModel(
    private val settingsDao: SettingsDao,
    private val imageStore: ProductImageStore,
    private val audit: AuditedWriteDao,
    private val session: SessionHolder,
    private val saleDao: SaleDao
) : ViewModel() {

    // False until the saved settings have been read into the fields.
    var ready by mutableStateOf(false)
        private set

    var storeName by mutableStateOf("")
        private set
    var address by mutableStateOf("")
        private set
    var receiptFooter by mutableStateOf("")
        private set

    var taxEnabled by mutableStateOf(false)
        private set
    var taxText by mutableStateOf("")
        private set
    var pricesIncludeTax by mutableStateOf(false)
        private set
    var serviceEnabled by mutableStateOf(false)
        private set
    var serviceText by mutableStateOf("")
        private set
    var taxOnService by mutableStateOf(false)
        private set
    var roundingText by mutableStateOf("")
        private set
    var roundingMode by mutableStateOf(RoundingMode.UP)
        private set
    var newDayHour by mutableStateOf(DEFAULT_NEW_DAY_HOUR)
        private set
    var toleranceText by mutableStateOf("0")
        private set
    var handoverEnabled by mutableStateOf(true)
        private set
    var idleLockMinutes by mutableStateOf(DEFAULT_IDLE_LOCK_MINUTES)
        private set

    var accentColor by mutableStateOf<Int?>(null)
        private set

    var logoName by mutableStateOf<String?>(null)
        private set
    var importing by mutableStateOf(false)
        private set
    var logoFailed by mutableStateOf(false)
        private set
    var saving by mutableStateOf(false)
        private set

    // Set while the "N open bills will be charged with the new rate" question is showing (Q47).
    var openBillsWarning by mutableStateOf<Int?>(null)
        private set

    val logoFile: File? get() = logoName?.let(imageStore::fileFor)

    private var original = Settings()
    private val imported = mutableSetOf<String>()
    private var savedOk = false

    init {
        viewModelScope.launch {
            val s = settingsDao.get() ?: Settings()
            original = s
            storeName = s.storeName
            address = s.address
            receiptFooter = s.receiptFooter
            taxEnabled = s.taxPercent > 0
            taxText = if (s.taxPercent > 0) s.taxPercent.toString() else ""
            pricesIncludeTax = s.pricesIncludeTax
            serviceEnabled = s.servicePercent > 0
            serviceText = if (s.servicePercent > 0) s.servicePercent.toString() else ""
            taxOnService = s.taxOnService
            roundingText = s.roundingStep.toString()
            roundingMode = s.roundingMode
            newDayHour = s.newDayHour
            toleranceText = s.countTolerance.toString()
            handoverEnabled = s.handoverEnabled
            idleLockMinutes = s.idleLockMinutes
            accentColor = s.accentColor
            logoName = s.logoPath
            ready = true
        }
    }

    // What Save would store, or null while a field is not valid yet.
    private val taxToSave: Int? get() = parseTaxPercent(taxEnabled, taxText)
    private val serviceToSave: Int? get() = parseServicePercent(serviceEnabled, serviceText)
    private val stepToSave: Long? get() = parseRoundingStep(roundingText)
    private val toleranceToSave: Long? get() = parseCountTolerance(toleranceText)

    val taxInvalid: Boolean get() = taxEnabled && taxText.isNotEmpty() && taxToSave == null
    // The pricing as typed so far, for the example under the fields; null while a field is not valid yet.
    val previewPricing: PricingSettings?
        get() {
            val tax = taxToSave ?: return null
            val service = serviceToSave ?: return null
            val step = stepToSave ?: return null
            return PricingSettings(
                taxPercent = tax,
                pricesIncludeTax = pricesIncludeTax,
                servicePercent = service,
                taxOnService = taxOnService,
                roundingStep = step,
                roundingMode = roundingMode
            )
        }

    val serviceInvalid: Boolean get() = serviceEnabled && serviceText.isNotEmpty() && serviceToSave == null
    val roundingInvalid: Boolean get() = roundingText.isNotEmpty() && stepToSave == null
    val toleranceInvalid: Boolean get() = toleranceToSave == null

    // The reason for the change (G2.2): needed when a logged setting (tax, service, rounding, new-day hour,
    // handover, tolerance, idle lock) differs from what is saved. The café name, address, footer, logo and
    // colour are not logged, so they need none.
    var reasonText by mutableStateOf("")
        private set

    fun onReasonChange(value: String) {
        if (value.length <= MAX_AUDIT_NOTE_LENGTH) reasonText = value
    }

    private fun typedSettings(): Settings? {
        val tax = taxToSave ?: return null
        val service = serviceToSave ?: return null
        val step = stepToSave ?: return null
        val tolerance = toleranceToSave ?: return null
        return original.copy(
            taxPercent = tax, pricesIncludeTax = pricesIncludeTax, servicePercent = service,
            taxOnService = taxOnService, roundingStep = step, roundingMode = roundingMode,
            newDayHour = newDayHour, countTolerance = tolerance, handoverEnabled = handoverEnabled,
            idleLockMinutes = idleLockMinutes
        )
    }

    val needsReason: Boolean get() = ready && typedSettings()?.let { settingsChanges(original, it).isNotEmpty() } == true

    val reasonMissing: Boolean get() = needsReason && cleanAuditNote(reasonText) == null

    val canSave: Boolean get() = ready && !saving && !importing && !reasonMissing && taxToSave != null && serviceToSave != null &&
            stepToSave != null && toleranceToSave != null

    // Something differs from what is saved.
    val isDirty: Boolean
        get() = ready && (
            storeName.trim() != original.storeName ||
                address.trim() != original.address ||
                receiptFooter.trim() != original.receiptFooter ||
                taxEnabled != (original.taxPercent > 0) ||
                (if (taxEnabled) taxText else "") != (if (original.taxPercent > 0) original.taxPercent.toString() else "") ||
                pricesIncludeTax != original.pricesIncludeTax ||
                serviceEnabled != (original.servicePercent > 0) ||
                (if (serviceEnabled) serviceText else "") != (if (original.servicePercent > 0) original.servicePercent.toString() else "") ||
                taxOnService != original.taxOnService ||
                roundingText != original.roundingStep.toString() ||
                roundingMode != original.roundingMode ||
                newDayHour != original.newDayHour ||
                (toleranceToSave ?: -1L) != original.countTolerance ||
                handoverEnabled != original.handoverEnabled ||
                idleLockMinutes != original.idleLockMinutes ||
                accentColor != original.accentColor ||
                logoName != original.logoPath
            )

    fun onStoreNameChange(value: String) {
        storeName = value.take(MAX_NAME_LENGTH)
    }

    fun onAddressChange(value: String) {
        address = value.take(MAX_TEXT_LENGTH)
    }

    fun onReceiptFooterChange(value: String) {
        receiptFooter = value.take(MAX_TEXT_LENGTH)
    }

    fun onTaxEnabledChange(enabled: Boolean) {
        taxEnabled = enabled
    }

    fun onTaxTextChange(value: String) {
        taxText = cleanAmountDigits(value, maxDigits = 3)
    }

    fun onPricesIncludeTaxChange(value: Boolean) {
        pricesIncludeTax = value
    }

    fun onServiceEnabledChange(enabled: Boolean) {
        serviceEnabled = enabled
    }

    fun onServiceTextChange(value: String) {
        serviceText = cleanAmountDigits(value, maxDigits = 3)
    }

    fun onTaxOnServiceChange(value: Boolean) {
        taxOnService = value
    }

    fun onRoundingModeChange(mode: RoundingMode) {
        roundingMode = mode
    }

    fun onRoundingChange(value: String) {
        roundingText = cleanAmountDigits(value, maxDigits = 6)
    }

    fun onToleranceChange(value: String) {
        toleranceText = cleanAmountDigits(value, maxDigits = 7)
    }

    fun onHandoverEnabledChange(enabled: Boolean) {
        handoverEnabled = enabled
    }

    fun onIdleLockChange(minutes: Int) {
        if (minutes in IDLE_LOCK_CHOICES) idleLockMinutes = minutes
    }

    fun onNewDayHourChange(hour: Int) {
        newDayHour = hour.coerceIn(0, 23)
    }

    fun onAccentChange(argb: Int?) {
        accentColor = argb
    }

    // Copies the picked picture into app storage (downscaled). Nothing is permanent until Save.
    fun onLogoPicked(uri: Uri) {
        logoFailed = false
        importing = true
        viewModelScope.launch {
            val name = imageStore.import(uri)
            importing = false
            if (name == null) {
                logoFailed = true
                return@launch
            }
            dropUnsavedLogo() // replaces a logo picked earlier in this same edit
            imported += name
            logoName = name
        }
    }

    fun onLogoRemoved() {
        logoFailed = false
        dropUnsavedLogo()
        logoName = null
    }

    // Deletes the current logo only if it was copied in during this edit. The saved logo is kept
    // until Save, so leaving the screen without saving changes nothing.
    private fun dropUnsavedLogo() {
        val current = logoName
        if (current != null && current in imported) {
            imageStore.delete(current)
            imported -= current
        }
    }

    // Saves the form and calls [onDone]. The PIN fields of the stored row are left untouched. When a pricing
    // setting changed and open bills wait, nothing is saved yet: [openBillsWarning] is set and the screen asks;
    // its "Save" calls this again with [confirmed] = true (Q47).
    fun save(onDone: () -> Unit, confirmed: Boolean = false) {
        val tax = taxToSave ?: return
        val service = serviceToSave ?: return
        val step = stepToSave ?: return
        val tolerance = toleranceToSave ?: return
        if (!canSave) return
        saving = true
        viewModelScope.launch {
            // Only an Admin may change the settings, checked now, and the change is never logged without a name.
            val admin = session.requireAdmin()
            if (admin == null) {
                saving = false
                return@launch
            }
            val current = settingsDao.get() ?: Settings()
            val updated = current.copy(
                storeName = storeName.trim(),
                address = address.trim(),
                receiptFooter = receiptFooter.trim(),
                taxPercent = tax,
                pricesIncludeTax = pricesIncludeTax,
                servicePercent = service,
                taxOnService = taxOnService,
                roundingStep = step,
                roundingMode = roundingMode,
                newDayHour = newDayHour,
                countTolerance = tolerance,
                handoverEnabled = handoverEnabled,
                idleLockMinutes = idleLockMinutes,
                logoPath = logoName,
                accentColor = accentColor
            )
            if (!confirmed && pricingChanged(current, updated)) {
                val warn = openBillsWarningCount(current, updated, saleDao.countByStatus(SaleStatus.OPEN))
                if (warn != null) {
                    openBillsWarning = warn
                    saving = false
                    return@launch
                }
            }
            // A pricing change marks the open bills "amount may change at payment" (design D4).
            val version = if (pricingChanged(current, updated)) current.pricingVersion + 1 else current.pricingVersion
            // The change and its log rows (tax, service, rounding, new-day hour...) are saved together (Phase 2).
            val saved = updated.copy(pricingVersion = version)
            val who = admin.toAuditWho()
            val changes = settingsChanges(current, saved)
            val note = cleanAuditNote(reasonText)
            // A logged change needs its reason (checked again here, not only on the screen).
            if (changes.isNotEmpty() && note == null) {
                saving = false
                return@launch
            }
            val entries = settingsEntries(System.currentTimeMillis(), who, changes, note)
            audit.changeSettings(saved, entries)
            savedOk = true
            // The logo that was replaced or removed is no longer used, and neither is a picture
            // picked along the way that is not the final one.
            if (current.logoPath != logoName) imageStore.delete(current.logoPath)
            imported.filter { it != logoName }.forEach(imageStore::delete)
            saving = false
            onDone()
        }
    }

    // The answer to the open-bills question.
    fun confirmOpenBillsWarning(onDone: () -> Unit) {
        openBillsWarning = null
        save(onDone, confirmed = true)
    }

    fun dismissOpenBillsWarning() {
        openBillsWarning = null
    }

    // Left without saving (Cancel, Back): throw away pictures copied in during this edit.
    override fun onCleared() {
        if (!savedOk) imported.forEach(imageStore::delete)
    }
}
