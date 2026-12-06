package com.albertsalendah.cafecashier.data.db

import androidx.room.Entity
import androidx.room.Index
import androidx.room.PrimaryKey

// NONE: nothing to review (an Admin's own change). PENDING: a staff change, already in effect, waiting
// for an Admin. APPROVED / REJECTED: reviewed (a rejection never deletes or edits anything, Q-approval).
enum class ReviewStatus { NONE, PENDING, APPROVED, REJECTED }

// The change log (N3/N4, Phase 2): every change, who and when, old and new value, the reason. Never edited
// or deleted in the app, except that the review fields are filled once (AuditDao.review). A reversing entry
// points to the entry it undoes with [reversesEntryId] (nothing writes one yet; Phase 4 does).
//
// [action] is a stable code such as "SALE_VOIDED" or "SETTING_CHANGED"; [targetType] + [targetId] name
// the row it is about ("sale", 42). Old and new values are short texts (a number, a name, a switch).
@Entity(
    tableName = "audit_entry",
    indices = [Index("at"), Index("status"), Index("bookId"), Index(value = ["targetType", "targetId"])]
)
data class AuditEntry(
    @PrimaryKey(autoGenerate = true) val id: Long = 0,
    val at: Long,                           // epoch millis
    val actorId: Long? = null,              // null when the person is not in this database (e.g. after a restore)
    val actorName: String? = null,
    val action: String,
    val targetType: String? = null,
    val targetId: Long? = null,
    val bookId: Long? = null,               // the book that was open at the time, if any
    val field: String? = null,
    val oldValue: String? = null,
    val newValue: String? = null,
    val note: String? = null,
    val amount: Long? = null,               // money involved, for the closing report and review totals
    val status: ReviewStatus = ReviewStatus.NONE,
    val reviewedAt: Long? = null,
    val reviewerId: Long? = null,
    val reviewerName: String? = null,
    val reviewNote: String? = null,         // required on reject
    val reversesEntryId: Long? = null
)
