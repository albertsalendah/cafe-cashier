package com.albertsalendah.cafecashier.ui.reports

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.albertsalendah.cafecashier.data.BusinessClock
import com.albertsalendah.cafecashier.data.ReportDisplayStore
import com.albertsalendah.cafecashier.data.db.ReportDao
import com.albertsalendah.cafecashier.data.db.NotAllowedException
import com.albertsalendah.cafecashier.data.db.SettingsDao
import com.albertsalendah.cafecashier.ui.session.SessionHolder
import com.albertsalendah.cafecashier.domain.CsvLabels
import com.albertsalendah.cafecashier.domain.EpochDayRange
import com.albertsalendah.cafecashier.domain.RangePreset
import com.albertsalendah.cafecashier.domain.ReportFigures
import com.albertsalendah.cafecashier.domain.auditCsv
import com.albertsalendah.cafecashier.domain.bookLabelMap
import com.albertsalendah.cafecashier.domain.buildFigures
import com.albertsalendah.cafecashier.domain.cashCsv
import com.albertsalendah.cafecashier.domain.countsCsv
import com.albertsalendah.cafecashier.domain.dayRangeMillis
import com.albertsalendah.cafecashier.domain.expensesCsv
import com.albertsalendah.cafecashier.domain.presetRange
import com.albertsalendah.cafecashier.domain.previousRange
import com.albertsalendah.cafecashier.domain.salesCsv
import com.albertsalendah.cafecashier.domain.withFrom
import com.albertsalendah.cafecashier.domain.withTo
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.flatMapLatest
import kotlinx.coroutines.flow.mapLatest
import kotlinx.coroutines.flow.stateIn
import java.time.Instant
import java.time.ZoneId

// What the Reports screen shows and exports for one range: database totals, not rows (Q44). [previous] holds
// the totals of the period before, for the "change" lines (Q41).
data class ReportUiState(
    val range: EpochDayRange,
    val figures: ReportFigures,
    val previous: ReportFigures,
    val storeName: String,
    val zone: ZoneId
)

// The CSV files that are made from database rows when the button is tapped (the products file comes from
// the figures already on screen).
enum class CsvKind { SALES, EXPENSES, CASH, COUNTS, AUDIT }

@OptIn(ExperimentalCoroutinesApi::class)
class ReportsViewModel(
    private val reportDao: ReportDao,
    settingsDao: SettingsDao,
    private val businessClock: BusinessClock,
    private val displayStore: ReportDisplayStore,
    private val session: SessionHolder
) : ViewModel() {

    private val _preset = MutableStateFlow(RangePreset.TODAY)
    val preset: StateFlow<RangePreset> = _preset.asStateFlow()

    private val _range = MutableStateFlow(presetRange(RangePreset.TODAY, today())!!)
    val range: StateFlow<EpochDayRange> = _range.asStateFlow()

    /** Simple (false) or Full (true), remembered on this phone. */
    val full: StateFlow<Boolean> = displayStore.full

    fun setFull(full: Boolean) = displayStore.setFull(full)

    // Live: a new sale, a void, a refund or an expense loads the totals again. null = still loading. After a
    // range change this briefly still holds the old range; the screen compares state.range with range.
    // Ranges are business dates (Q34). Each sale counts on the business date stamped on it when it was
    // paid, so changing the new-day hour never moves old sales.
    val state: StateFlow<ReportUiState?> = _range.flatMapLatest { range ->
        combine(reportDao.observeChanges(), settingsDao.observe()) { _, settings ->
            settings?.storeName?.trim().orEmpty()
        }.mapLatest { storeName ->
            ReportUiState(
                range = range,
                figures = loadFigures(range, details = true),
                previous = loadFigures(previousRange(range), details = false),
                storeName = storeName,
                zone = businessClock.zone
            )
        }
    }.stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), null)

    private suspend fun loadFigures(range: EpochDayRange, details: Boolean): ReportFigures {
        val zone = businessClock.zone
        val hour = businessClock.newDayHour.value
        val offset = zone.rules.getOffset(Instant.ofEpochMilli(businessClock.now())).totalSeconds
        val raw = reportDao.load(
            fromDay = range.fromDay,
            toDay = range.toDay,
            fromMillis = dayRangeMillis(range.fromDay, zone, hour).fromMillis,
            toMillis = dayRangeMillis(range.toDay, zone, hour).toMillis,
            offsetSeconds = offset,
            details = details
        )
        return buildFigures(range, raw)
    }

    /**
     * The text of one CSV file for [range], read when the file is made. Sales, refunds and expenses follow the
     * business dates of the range; cash movements, corrections, counts and the audit log follow the time they
     * were made, from the start of the first business day to the end of the last one.
     */
    suspend fun csvText(kind: CsvKind, range: EpochDayRange, labels: CsvLabels): String {
        if (!mayExport()) throw NotAllowedException()
        val zone = businessClock.zone
        val hour = businessClock.newDayHour.value
        val fromMillis = dayRangeMillis(range.fromDay, zone, hour).fromMillis
        val toMillis = dayRangeMillis(range.toDay, zone, hour).toMillis
        val books = bookLabelMap(reportDao.allBookLabels())
        return when (kind) {
            CsvKind.SALES -> salesCsv(
                reportDao.salesForExport(range.fromDay, range.toDay),
                reportDao.refundsForExport(range.fromDay, range.toDay),
                books, zone, labels
            )
            CsvKind.EXPENSES -> expensesCsv(
                reportDao.expensesForExport(range.fromDay, range.toDay),
                reportDao.allExpenseCategories().associate { it.id to it.name },
                books, zone, labels
            )
            CsvKind.CASH -> cashCsv(
                reportDao.cashMovementsForExport(fromMillis, toMillis),
                reportDao.correctionsForExport(fromMillis, toMillis),
                books, zone, labels
            )
            CsvKind.COUNTS -> countsCsv(reportDao.countsForExport(fromMillis, toMillis), books, zone, labels)
            CsvKind.AUDIT -> auditCsv(reportDao.auditForExport(fromMillis, toMillis), books, zone, labels)
        }
    }

    /** Whether the signed-in person is an Admin right now. Every file made here asks this first (Q40). */
    suspend fun mayExport(): Boolean = session.requireAdmin() != null

    fun today(): Long = businessClock.today()

    // A ready-made range, or Custom (keeps the range as it is and lets the user move either end).
    fun selectPreset(preset: RangePreset) {
        _preset.value = preset
        presetRange(preset, today())?.let { _range.value = it }
    }

    fun setFrom(day: Long) {
        _preset.value = RangePreset.CUSTOM
        _range.value = _range.value.withFrom(day)
    }

    fun setTo(day: Long) {
        _preset.value = RangePreset.CUSTOM
        _range.value = _range.value.withTo(day)
    }
}
