package com.albertsalendah.cafecashier.ui.book

import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.albertsalendah.cafecashier.R
import com.albertsalendah.cafecashier.ui.order.BillSaver
import com.albertsalendah.cafecashier.ui.order.OrderDraftHolder
import com.albertsalendah.cafecashier.ui.order.WaitingCartService
import com.albertsalendah.cafecashier.ui.session.SessionHolder
import kotlinx.coroutines.launch
import kotlin.coroutines.cancellation.CancellationException

// The Lock button with items in the cart (H5): save them as a bill, keep the cart for the next sign-in, or
// discard it. Tapping outside stays signed in. Only the Lock button asks; auto-lock and another person
// signing in never do. When this finishes, the screen carries on with the handover count (if it applies).
class LockCartViewModel(
    private val holder: OrderDraftHolder,
    private val session: SessionHolder,
    private val billSaver: BillSaver,
    private val carts: WaitingCartService
) : ViewModel() {

    var offering by mutableStateOf(false)
        private set
    var busy by mutableStateOf(false)
        private set
    var message by mutableStateOf<Int?>(null)
        private set

    private var proceed: (() -> Unit)? = null

    /** Something worth a bill can be saved (a cart of only cancelled lines cannot). */
    val canSave: Boolean get() = holder.draft.value.activeLines.isNotEmpty()

    /** The Lock button: asks when the cart holds unsaved work, otherwise carries on at once. */
    fun request(next: () -> Unit) {
        if (holder.hasUnsavedChanges()) {
            proceed = next
            message = null
            offering = true
        } else {
            next()
        }
    }

    fun saveAndLock() {
        if (busy) return
        busy = true
        viewModelScope.launch {
            try {
                val owner = session.currentActor()
                val id = billSaver.saveAsBill(holder.draft.value, owner)
                if (id == null) {
                    // The bill was paid or cancelled elsewhere meanwhile: nothing was saved.
                    message = R.string.bill_not_open
                } else {
                    holder.clear()
                    finish()
                }
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                message = R.string.bill_save_failed
            } finally {
                busy = false
            }
        }
    }

    /** The cart stays in the database (the keeper writes it when the app locks). */
    fun keepAndLock() {
        if (!busy) finish()
    }

    fun discardAndLock() {
        if (busy) return
        busy = true
        viewModelScope.launch {
            try {
                carts.discardLive(holder.draft.value)
                finish()
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                message = R.string.waiting_cart_failed
            } finally {
                busy = false
            }
        }
    }

    /** Stay signed in. */
    fun cancel() {
        offering = false
        proceed = null
    }

    private fun finish() {
        offering = false
        val next = proceed
        proceed = null
        next?.invoke()
    }
}
