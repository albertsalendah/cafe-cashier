package com.albertsalendah.cafecashier.ui.book

import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.albertsalendah.cafecashier.R
import com.albertsalendah.cafecashier.data.BusinessClock
import com.albertsalendah.cafecashier.data.db.BookDao
import com.albertsalendah.cafecashier.data.db.HandoverSaveResult
import com.albertsalendah.cafecashier.domain.toAuditWho
import com.albertsalendah.cafecashier.ui.session.SessionHolder
import kotlinx.coroutines.launch

// The outgoing cashier's count when pressing Lock (findings N5, H1; owner choice in session 12). The offer
// only appears for the person who took the latest payment of the open book while handover is on and more than
// one person can sign in. "Lock without counting" is always possible; the next cashier then counts alone and
// the record is flagged "no outgoing count". Auto-lock and a restart never ask.
class LockHandoverViewModel(
    private val dao: BookDao,
    private val session: SessionHolder,
    private val businessClock: BusinessClock
) : ViewModel() {

    val input = BlindCountInput()

    var offering by mutableStateOf(false)
        private set
    var busy by mutableStateOf(false)
        private set
    var message by mutableStateOf<Int?>(null)
        private set

    private var lockNow: (() -> Unit)? = null

    /** The Lock button: asks for a count when it applies, otherwise locks at once. */
    fun requestLock(lock: () -> Unit) {
        viewModelScope.launch {
            val user = session.currentAppUser()
            if (user != null && dao.outgoingOfferedTo(user.id)) {
                lockNow = lock
                input.reset()
                message = null
                offering = true
            } else {
                lock()
            }
        }
    }

    fun check() {
        viewModelScope.launch {
            val book = dao.getOpenBook()
            if (book == null) {
                finish()
                return@launch
            }
            input.reveal(dao.expectedSinceLastCount(book), dao.countTolerance() ?: 0L)
        }
    }

    fun saveAndLock() {
        val counted = input.counted ?: return
        if (!input.done || busy) return
        busy = true
        viewModelScope.launch {
            val result = dao.recordOutgoing(
                counted = counted,
                note = input.cleanNote,
                who = session.currentAppUser()?.toAuditWho(),
                now = businessClock.now()
            )
            busy = false
            when (result) {
                // Nothing more to ask (also when the book closed or the situation changed meanwhile).
                HandoverSaveResult.SAVED, HandoverSaveResult.NOT_NEEDED, HandoverSaveResult.NO_OPEN_BOOK -> finish()
                HandoverSaveResult.NOTE_REQUIRED -> {
                    // The expected cash moved after the check: show the new figures, ask for a note.
                    message = R.string.close_count_invalid
                    dao.getOpenBook()?.let { input.updateExpected(dao.expectedSinceLastCount(it)) }
                }
                HandoverSaveResult.NOT_ALLOWED, HandoverSaveResult.BAD_COUNT -> message = R.string.handover_save_failed
            }
        }
    }

    /** Lock without counting (the next cashier will count alone). */
    fun skip() = finish()

    /** Stay signed in. */
    fun cancel() {
        offering = false
        lockNow = null
    }

    private fun finish() {
        offering = false
        val lock = lockNow
        lockNow = null
        lock?.invoke()
    }
}
