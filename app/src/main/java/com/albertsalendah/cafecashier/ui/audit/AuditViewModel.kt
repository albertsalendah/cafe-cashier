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
import com.albertsalendah.cafecashier.data.db.UserNameRef
import com.albertsalendah.cafecashier.domain.AuditTarget
import com.albertsalendah.cafecashier.domain.ReviewError
import com.albertsalendah.cafecashier.domain.UserRole
import com.albertsalendah.cafecashier.domain.checkReview
import com.albertsalendah.cafecashier.data.BusinessClock
import com.albertsalendah.cafecashier.data.db.Book
import com.albertsalendah.cafecashier.data.db.BookDao
import com.albertsalendah.cafecashier.domain.cleanAuditNote
import com.albertsalendah.cafecashier.domain.openBookAgeDays
import com.albertsalendah.cafecashier.ui.session.SessionHolder
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.combine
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
    val correction: CorrectionRef? = null,
    // The name of the product, category, add-on or discount preset the entry is about (G2.10).
    val targetName: String? = null,
    // A "Logged" entry made by another Admin: this Admin may still approve or reject it once (G2.6).
    val peerReview: Boolean = false
)

// How many entries "All" shows. Waiting items are always listed in full.
private const val ALL_LIMIT = 500

// The Admin audit screen (N3, findings §3): what changed, who did it, and what still waits for a review.
// Reviewing fills the review fields of a PENDING entry once; it never edits or deletes the entry.
class AuditViewModel(
    private val auditDao: AuditDao,
    private val session: SessionHolder,
    bookDao: BookDao,
    clock: BusinessClock,
    private val now: () -> Long = System::currentTimeMillis
) : ViewModel() {

    // Q21: the open book and how many days it has been open, when that is a day or more; null otherwise.
    val longOpenBook: StateFlow<Pair<Book, Int>?> = combine(bookDao.observeOpenBook(), clock.todayFlow) { book, today ->
        book?.let { it to openBookAgeDays(it.openedBusinessDate, today) }?.takeIf { it.second >= 1 }
    }.stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), null)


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

    /** True when saving the review failed (a database problem): nothing was saved (G2.4). */
    var reviewFailed by mutableStateOf(false)
        private set

    fun setFilter(value: AuditFilter) {
        _filter.value = value
    }

    fun clearReviewMessage() {
        reviewError = null
        alreadyReviewed = false
        reviewFailed = false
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
            reviewFailed = false
            if (problem != null || user == null) return@launch
            busy = true
            try {
                val status = if (approve) ReviewStatus.APPROVED else ReviewStatus.REJECTED
                var changed = auditDao.review(
                    id = entryId, status = status, at = now(),
                    reviewerId = user.id, reviewerName = user.name, note = cleanAuditNote(note)
                )
                // Not waiting: it may be an Admin's own logged change that this other Admin reviews (G2.6).
                if (changed == 0) {
                    changed = auditDao.reviewPeer(
                        id = entryId, status = status, at = now(),
                        reviewerId = user.id, reviewerName = user.name, note = cleanAuditNote(note)
                    )
                }
                // Closing the dialog here hid the message: it stays open when someone else was first (G2.5).
                if (changed == 0) alreadyReviewed = true else onDone()
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                reviewFailed = true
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
        val menuNames = HashMap<String, Map<Long, String>>()
        suspend fun load(type: String, query: suspend (List<Long>) -> List<UserNameRef>) {
            val ids = list.filter { it.targetType == type }.mapNotNull { it.targetId }.distinct()
            if (ids.isNotEmpty()) menuNames[type] = query(ids).associate { it.id to it.name }
        }
        load(AuditTarget.PRODUCT, auditDao::productNames)
        load(AuditTarget.CATEGORY, auditDao::categoryNames)
        load(AuditTarget.ADD_ON, auditDao::addOnNames)
        load(AuditTarget.DISCOUNT, auditDao::discountNames)
        // Another Admin may review an Admin's logged change.
        val me = session.currentAppUser()?.takeIf { it.role == UserRole.ADMIN }
        val loggedActorIds = list.filter { it.status == ReviewStatus.NONE }.mapNotNull { it.actorId }.distinct()
        val admins = if (me == null || loggedActorIds.isEmpty()) emptySet() else auditDao.adminIds(loggedActorIds).toSet()
        return list.map { e ->
            AuditRow(
                entry = e,
                bill = if (e.targetType == AuditTarget.SALE) bills[e.targetId] else null,
                userName = if (e.targetType == AuditTarget.USER) users[e.targetId] else null,
                expense = if (e.targetType == AuditTarget.EXPENSE) expenses[e.targetId] else null,
                cash = if (e.targetType == AuditTarget.CASH) cash[e.targetId] else null,
                correction = if (e.targetType == AuditTarget.CORRECTION) corrections[e.targetId] else null,
                targetName = menuNames[e.targetType]?.get(e.targetId),
                peerReview = me != null && e.status == ReviewStatus.NONE && e.actorId != null &&
                    e.actorId != me.id && e.actorId in admins
            )
        }
    }
}
