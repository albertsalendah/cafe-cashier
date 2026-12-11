package com.albertsalendah.cafecashier.domain

import com.albertsalendah.cafecashier.data.db.CountKind
import com.albertsalendah.cafecashier.data.db.CountRecord
import com.albertsalendah.cafecashier.data.db.HandoverResult
import kotlinx.serialization.Serializable

// Handover of the drawer between cashiers (findings §4, N5, H1). Pure rules; BookDao and the screens use them.
//
// The "current cashier" of a book is whoever took the latest payment in it. The outgoing cashier may count
// the drawer when locking (HANDOVER_OUT); a different person who then opens checkout must accept or dispute
// that figure (HANDOVER_IN), or count alone when nobody counted (H1). Nothing here ever blocks selling.

/** The latest paid sale of the book: who took it and when. Also the shape of the BookDao query. */
data class LastPayment(val userId: Long, val name: String?, val at: Long)

sealed interface HandoverNeed {
    /** Nothing to do: switch off, no one sold before, the same person, or this person already took over. */
    data object None : HandoverNeed

    /** The outgoing cashier counted [outgoingCounted]: the incoming cashier accepts or disputes it. */
    data class Accept(val fromName: String?, val outgoingCounted: Long) : HandoverNeed

    /** Nobody counted when [fromName] left (H1): the incoming cashier counts alone. */
    data class CountAlone(val fromName: String?) : HandoverNeed
}

/** What [userId] has to do before taking a payment in this book. [counts] are the book's count records. */
fun handoverNeed(enabled: Boolean, userId: Long?, last: LastPayment?, counts: List<CountRecord>): HandoverNeed {
    if (!enabled || userId == null || last == null || last.userId == userId) return HandoverNeed.None
    val since = counts.filter { it.kind != CountKind.CLOSE && it.at >= last.at }
    if (since.any { it.kind == CountKind.HANDOVER_IN && it.byId == userId }) return HandoverNeed.None
    val outgoing = since.lastOrNull { it.kind == CountKind.HANDOVER_OUT && it.byId == last.userId }
    return if (outgoing != null) HandoverNeed.Accept(last.name, outgoing.counted)
    else HandoverNeed.CountAlone(last.name)
}

/**
 * Whether the person locking now is offered the outgoing count: handover is on, they took the latest payment
 * of the open book, and they have not counted since. [activeUsers] below 2 means one cashier: no handover.
 */
fun outgoingOffered(
    enabled: Boolean,
    userId: Long?,
    last: LastPayment?,
    counts: List<CountRecord>,
    activeUsers: Int
): Boolean = enabled && activeUsers >= 2 && userId != null && last?.userId == userId &&
    counts.none { it.kind == CountKind.HANDOVER_OUT && it.byId == userId && it.at >= last.at }

/** One handover checkpoint as the closing report shows it. */
@Serializable
data class ReportCheckpoint(
    val kind: CountKind,
    val by: String?,
    val at: Long,
    val expected: Long,
    val counted: Long,
    val note: String? = null,
    val result: HandoverResult? = null,
    val noOutgoing: Boolean = false
) {
    val difference: Long get() = counted - expected
}

/** The handover part of a closing report: whether it was on at the close, and every checkpoint of the book. */
@Serializable
data class ReportHandover(
    val enabled: Boolean = true,
    val checkpoints: List<ReportCheckpoint> = emptyList()
)

fun buildReportHandover(enabled: Boolean, counts: List<CountRecord>): ReportHandover = ReportHandover(
    enabled = enabled,
    checkpoints = counts.filter { it.kind != CountKind.CLOSE }.map {
        ReportCheckpoint(
            kind = it.kind, by = it.byName, at = it.at, expected = it.expected, counted = it.counted,
            note = it.note, result = it.handoverResult, noOutgoing = it.noOutgoingCount
        )
    }
)
