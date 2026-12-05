package com.albertsalendah.cafecashier.data.db

import androidx.room.Entity
import androidx.room.Index
import androidx.room.PrimaryKey

enum class BookStatus { OPEN, CLOSED }

// A book: one drawer session from opening to closing (N2, findings §4). Built in Phase 4; the DAO comes
// with it. At most one book is OPEN at a time. A closed book is never changed again: later corrections
// are entries in the open book that point back to it.
//
// Label "2027-001 · 3 Jan": [labelYear] is the year of the opening date (café local time) and
// [labelNumber] counts up from 1 each January. Never renamed, never reused.
@Entity(
    tableName = "book",
    indices = [
        Index(value = ["labelYear", "labelNumber"], unique = true),
        Index("status"),
        Index("openedBusinessDate")
    ]
)
data class Book(
    @PrimaryKey(autoGenerate = true) val id: Long = 0,
    val labelYear: Int,
    val labelNumber: Int,
    val status: BookStatus = BookStatus.OPEN,

    val openedAt: Long,                     // epoch millis
    val openedBusinessDate: Long,           // epoch day; the Books list groups by it (design D7)
    val openedById: Long? = null,
    val openedByName: String? = null,
    // Opening cash as confirmed by the opener. [suggestedOpeningCash] is what was pre-filled (the previous
    // book's leftover; null for the first book); a different amount needs [openingCashNote].
    val openingCash: Long,
    val suggestedOpeningCash: Long? = null,
    val openingCashNote: String? = null,

    val closedAt: Long? = null,
    val closedById: Long? = null,
    val closedByName: String? = null,
    val closedByStaff: Boolean = false,     // a trusted staff member closed it (changes may be unreviewed)
    val unreviewedAtClose: Int = 0,         // "Closed with 2 changes not reviewed"
    val leftInDrawer: Long? = null,         // counted - taken out; pre-fills the next opening
    // The headline net sales of the frozen closing report; the Books list month header sums it (D7).
    val salesTotal: Long? = null,
    // The closing report frozen at close (JSON), shown and printed as it was, never recalculated (Q35).
    val closingReport: String? = null
)
