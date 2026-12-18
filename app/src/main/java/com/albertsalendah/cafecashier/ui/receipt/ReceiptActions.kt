package com.albertsalendah.cafecashier.ui.receipt

import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.ui.platform.LocalContext
import com.albertsalendah.cafecashier.CafeCashierApp
import com.albertsalendah.cafecashier.R
import com.albertsalendah.cafecashier.data.MIME_PDF
import com.albertsalendah.cafecashier.data.ReportExporter
import com.albertsalendah.cafecashier.ui.reports.rememberFileSaver
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.launch

// "Share" and "Save to phone" for a receipt or a refund slip (Phase 7d). The screen shows the buttons only when
// its view model allows them; [busy] is true while a file is being written, so a double tap does nothing.
// [onMessage] gets a string resource to show in the screen's snackbar.
class ReceiptActions internal constructor(
    val busy: Boolean,
    private val launchJob: (job: suspend (ReceiptMaker) -> ReceiptJob?, share: Boolean) -> Unit
) {
    fun shareReceipt(saleId: Long, copy: Boolean) = launchJob({ it.saleReceipt(saleId, copy) }, true)
    fun saveReceipt(saleId: Long, copy: Boolean) = launchJob({ it.saleReceipt(saleId, copy) }, false)
    fun shareRefundSlip(saleId: Long, refundId: Long) = launchJob({ it.refundSlip(saleId, refundId) }, true)
    fun saveRefundSlip(saleId: Long, refundId: Long) = launchJob({ it.refundSlip(saleId, refundId) }, false)
}

@Composable
fun rememberReceiptActions(onMessage: (Int) -> Unit): ReceiptActions {
    val context = LocalContext.current
    val app = context.applicationContext as CafeCashierApp
    val exporter = remember(context) { ReportExporter(context) }
    val maker = remember(context) { ReceiptMaker(context, app) }
    val scope = rememberCoroutineScope()
    val latestMessage = rememberUpdatedState(onMessage)
    var busy by remember { mutableStateOf(false) }

    val saver = rememberFileSaver(exporter) { ok ->
        latestMessage.value(if (ok) R.string.export_saved else R.string.export_save_failed)
    }
    val shareTitle = context.getString(R.string.receipt_share_title)

    return remember(busy, exporter, maker, saver) {
        ReceiptActions(busy) { job, share ->
            if (!busy) {
                busy = true
                scope.launch {
                    var failed = false
                    try {
                        val made = job(maker)
                        if (made == null) {
                            failed = true
                        } else {
                            val file = exporter.writeReceipt(made.fileName, made.doc) { name ->
                                app.imageStore.fileFor(name)
                            }
                            if (share) exporter.share(file, MIME_PDF, shareTitle) else saver.save(file, MIME_PDF)
                        }
                    } catch (e: CancellationException) {
                        throw e
                    } catch (e: Exception) {
                        failed = true
                    } finally {
                        busy = false
                    }
                    if (failed) latestMessage.value(R.string.export_failed)
                }
            }
        }
    }
}
