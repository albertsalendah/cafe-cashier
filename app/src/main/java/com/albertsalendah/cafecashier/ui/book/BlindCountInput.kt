package com.albertsalendah.cafecashier.ui.book

import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateMapOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import com.albertsalendah.cafecashier.domain.MAX_AUDIT_NOTE_LENGTH
import com.albertsalendah.cafecashier.domain.cleanAuditNote
import com.albertsalendah.cafecashier.domain.countDifference
import com.albertsalendah.cafecashier.domain.countNoteRequired
import com.albertsalendah.cafecashier.domain.denominationsTotal
import com.albertsalendah.cafecashier.ui.cleanAmountDigits
import com.albertsalendah.cafecashier.ui.formatRupiah

// One blind count of the drawer for the handover screens (findings Q10-Q12): the expected cash stays hidden
// until the count is checked, the count is then final, and a difference above the tolerance needs a note.
// The closing flow has its own copy of this logic inside CloseBookViewModel.
class BlindCountInput {
    var countText by mutableStateOf("")
        private set
    var counted by mutableStateOf<Long?>(null)
        private set
    var expected by mutableStateOf<Long?>(null)
        private set
    var tolerance by mutableStateOf(0L)
        private set
    var note by mutableStateOf("")
        private set
    var notesOpen by mutableStateOf(false)
        private set
    val quantities = mutableStateMapOf<Long, String>()

    val countAmount: Long? get() = countText.toLongOrNull()

    /** Counted minus expected, once the count is checked. */
    val difference: Long?
        get() {
            val c = counted ?: return null
            val e = expected ?: return null
            return countDifference(e, c)
        }

    val needsNote: Boolean get() = difference?.let { countNoteRequired(it, tolerance) } == true

    val cleanNote: String? get() = cleanAuditNote(note)

    /** Checked, and the note is there when one is needed. */
    val done: Boolean get() = counted != null && (!needsNote || cleanNote != null)

    val notesTotal: Long get() = denominationsTotal(quantities.mapValues { it.value.toIntOrNull() ?: 0 })

    fun onCountChange(text: String) {
        if (counted != null) return
        countText = cleanAmountDigits(text, maxDigits = 10)
    }

    fun onNoteChange(text: String) {
        note = text.take(MAX_AUDIT_NOTE_LENGTH)
    }

    /** Locks the typed count and shows what was expected. */
    fun reveal(expectedNow: Long, toleranceNow: Long) {
        val typed = countAmount ?: return
        if (counted != null) return
        expected = expectedNow
        tolerance = toleranceNow
        counted = typed
    }

    /** The expected cash moved after the check: show the figure of this moment (the count stays). */
    fun updateExpected(expectedNow: Long) {
        if (counted != null) expected = expectedNow
    }

    fun openNotes() {
        notesOpen = true
    }

    fun closeNotes() {
        notesOpen = false
    }

    fun onQuantity(value: Long, text: String) {
        quantities[value] = text.filter { it.isDigit() }.take(4)
    }

    fun useNotesTotal() {
        if (counted == null) countText = cleanAmountDigits(notesTotal.toString(), maxDigits = 10)
        notesOpen = false
    }

    fun reset() {
        countText = ""
        counted = null
        expected = null
        note = ""
        notesOpen = false
        quantities.clear()
    }
}

fun signedAmountText(amount: Long): String = when {
    amount > 0 -> "+ " + formatRupiah(amount)
    amount < 0 -> "− " + formatRupiah(-amount)
    else -> formatRupiah(0)
}
