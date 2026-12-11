package com.albertsalendah.cafecashier.ui.audit

import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.albertsalendah.cafecashier.data.db.AuditDao
import com.albertsalendah.cafecashier.data.db.AuditEntry
import com.albertsalendah.cafecashier.data.db.BillRef
import com.albertsalendah.cafecashier.data.db.CashRef
import com.albertsalendah.cafecashier.data.db.CorrectionRef
import com.albertsalendah.cafecashier.data.db.ExpenseRef
import com.albertsalendah.cafecashier.data.db.ReviewStatus
import com.albertsalendah.cafecashier.domain.AuditTarget
import com.albertsalendah.cafecashier.domain.ReviewError
import com.albertsalendah.cafecashier.domain.UserRole
import com.albertsalendah.cafecashier.domain.checkReview
import com.albertsalendah.cafecashier.domain.cleanAuditNote
import com.albertsalendah.cafecashier.ui.session.SessionHolder
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.flatMapLatest
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.launch
import kotlin.coroutines.cancellation.CancellationException

enum class AuditFilter { WAITING, ALL }

/** An entry with what it points at, so the list can say "Bill #17 · 1 Dec", "Sari" or the expense. */
data class AuditRow(
    val entry: AuditEntry,
    val bill: BillRef?,
    val userName: String?,
    val expense: ExpenseRef? = null,
    val cash: CashRef? = null,
    val correction: CorrectionRef? = null
)

// How many entries "All" shows. Waiting items are always listed in full.
private const val ALL_LIMIT = 500

// The Admin audit screen (N3, findings §3): what changed, who did it, and what still waits for a review.
// Reviewing fills the review fields of a PENDING entry once; it never edits or deletes the entry.
class AuditViewModel(
    private val auditDao: AuditDao,
    private val session: SessionHolder,
    private val now: () -> Long = System::currentTimeMillis
) : ViewModel() {

    private val _filter = MutableStateFlow(AuditFilter.WAITING)
    val filter: StateFlow<AuditFilter> = _filter.asStateFlow()

    val pendingCount: StateFlow<Int> = auditDao.observePendingCount()
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), 0)

    val oldestPendingAt: StateFlow<Long?> = auditDao.observeOldestPendingAt()
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), null)

    // Null until the first load.
    @OptIn(ExperimentalCoroutinesApi::class)
    val rows: StateFlow<List<AuditRow>?> = _filter.flatMapLatest { f ->
        if (f == AuditFilter.WAITING) auditDao.observePending() else auditDao.observeRecent(ALL_LIMIT)
    }.map { list -> withNames(list) }
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), null)

    var busy by mutableStateOf(false)
        private set

    /** The last review problem, shown in the detail dialog until it is dismissed or tried again. */
    var reviewError by mutableStateOf<ReviewError?>(null)
        private set

    /** True when the item was reviewed by someone else first (nothing changed). */
    var alreadyReviewed by mutableStateOf(false)
        private set

    fun setFilter(value: AuditFilter) {
        _filter.value = value
    }

    fun clearReviewMessage() {
        reviewError = null
        alreadyReviewed = false
    }

    // Approves or rejects one waiting item. Checked here, with the person signed in right now (not
    // only hidden on screen): only an Admin reviews, and a rejection needs a reason. [onDone] runs once the
    // review was saved.
    fun review(entryId: Long, approve: Boolean, note: String, onDone: () -> Unit) {
        if (busy) return
        viewModelScope.launch {
            val user = session.currentAppUser()
            val problem = checkReview(approve, note, reviewerIsAdmin = user?.role == UserRole.ADMIN)
            reviewError = problem
            alreadyReviewed = false
            if (problem != null || user == null) return@launch
            busy = true
            try {
                val changed = auditDao.review(
                    id = entryId,
                    status = if (approve) ReviewStatus.APPROVED else ReviewStatus.REJECTED,
                    at = now(),
                    reviewerId = user.id,
                    reviewerName = user.name,
                    note = cleanAuditNote(note)
                )
                if (changed == 0) alreadyReviewed = true
                onDone()
            } catch (e: CancellationException) {
                throw e
            } finally {
                busy = false
            }
        }
    }

    private suspend fun withNames(list: List<AuditEntry>): List<AuditRow> {
        val saleIds = list.filter { it.targetType == AuditTarget.SALE }.mapNotNull { it.targetId }.distinct()
        val userIds = list.filter { it.targetType == AuditTarget.USER }.mapNotNull { it.targetId }.distinct()
        val bills = if (saleIds.isEmpty()) emptyMap() else auditDao.billRefs(saleIds).associateBy { it.id }
        val users = if (userIds.isEmpty()) emptyMap() else auditDao.userNames(userIds).associate { it.id to it.name }
        val expenseIds = list.filter { it.targetType == AuditTarget.EXPENSE }.mapNotNull { it.targetId }.distinct()
        val expenses = if (expenseIds.isEmpty()) emptyMap() else auditDao.expenseRefs(expenseIds).associateBy { it.id }
        val cashIds = list.filter { it.targetType == AuditTarget.CASH }.mapNotNull { it.targetId }.distinct()
        val cash = if (cashIds.isEmpty()) emptyMap() else auditDao.cashRefs(cashIds).associateBy { it.id }
        val correctionIds = list.filter { it.targetType == AuditTarget.CORRECTION }.mapNotNull { it.targetId }.distinct()
        val corrections = if (correctionIds.isEmpty()) emptyMap()
        else auditDao.correctionRefs(correctionIds).associateBy { it.id }
        return list.map { e ->
            AuditRow(
                entry = e,
                bill = if (e.targetType == AuditTarget.SALE) bills[e.targetId] else null,
                userName = if (e.targetType == AuditTarget.USER) users[e.targetId] else null,
                expense = if (e.targetType == AuditTarget.EXPENSE) expenses[e.targetId] else null,
                cash = if (e.targetType == AuditTarget.CASH) cash[e.targetId] else null,
                correction = if (e.targetType == AuditTarget.CORRECTION) corrections[e.targetId] else null
            )
        }
    }
}
