package com.albertsalendah.cafecashier.ui.order

import com.albertsalendah.cafecashier.data.db.SavedCartDao
import com.albertsalendah.cafecashier.domain.cartLostEntry
import com.albertsalendah.cafecashier.domain.restoreCart
import com.albertsalendah.cafecashier.domain.toSavedCart
import com.albertsalendah.cafecashier.domain.toSavedCartLines
import com.albertsalendah.cafecashier.domain.worthSaving
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.channels.Channel
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.collectLatest
import kotlinx.coroutines.launch
import kotlin.coroutines.cancellation.CancellationException

// Keeps each person's cart in the database (H5, Phase 4d): the order in the holder is written a moment
// after it changes, written for sure when the person locks, and put back when they sign in again. So a
// cart survives Lock, another person using the phone, and Android killing the app.
//
// Everything runs one command at a time on a single queue, so a sign-in, a sign-out and a save can never
// overlap. Saving is best effort: a failed write leaves the last saved cart as it was.
class SavedCartKeeper(
    private val dao: SavedCartDao,
    private val holder: OrderDraftHolder,
    private val now: () -> Long,
    scope: CoroutineScope
) {
    private sealed interface Command {
        data class SignedIn(val userId: Long) : Command
        data object SignedOut : Command
        data object Save : Command
    }

    private val commands = Channel<Command>(Channel.UNLIMITED)

    // Whose cart the holder shows right now. Null while locked, and until their cart has been loaded
    // (so an empty holder can never overwrite a cart that was not read back yet).
    private var owner: Long? = null

    init {
        scope.launch {
            for (command in commands) {
                try {
                    handle(command)
                } catch (e: CancellationException) {
                    throw e
                } catch (e: Exception) {
                    // Best effort: keep going with the next command.
                }
            }
        }
        scope.launch {
            holder.draft.collectLatest {
                delay(SAVE_DELAY_MS)
                commands.trySend(Command.Save)
            }
        }
    }

    /** [userId] signed in (the PIN was checked): show their saved cart. */
    fun signedIn(userId: Long) {
        commands.trySend(Command.SignedIn(userId))
    }

    /** The app was locked: keep the cart in the database and empty the holder. */
    fun signedOut() {
        commands.trySend(Command.SignedOut)
    }

    private suspend fun handle(command: Command) {
        when (command) {
            Command.Save -> owner?.let { persist(it) }
            Command.SignedOut -> leave()
            is Command.SignedIn -> {
                if (owner == command.userId) return
                leave()
                val stored = dao.loadFor(command.userId)
                val restored = stored?.let { restoreCart(it) }
                // A cart that cannot be read back (an older format, or its bill is gone) is removed, but never
                // silently: the change log says so (G4.6, G7.2).
                if (stored != null && restored == null) {
                    dao.discardCart(command.userId, cartLostEntry(now(), command.userId, stored.lines.size))
                }
                if (restored != null) holder.restore(restored.draft, restored.baseline)
                owner = command.userId
            }
        }
    }

    // Write the current owner's cart, then empty the holder so the next person starts clean.
    private suspend fun leave() {
        owner?.let { persist(it) }
        owner = null
        holder.clear()
    }

    private suspend fun persist(userId: Long) {
        val draft = holder.draft.value
        if (worthSaving(draft, holder.baseline())) {
            dao.replaceCart(draft.toSavedCart(userId, now()), draft.toSavedCartLines(userId))
        } else {
            dao.deleteCart(userId)
        }
    }

    private companion object {
        const val SAVE_DELAY_MS = 400L
    }
}
