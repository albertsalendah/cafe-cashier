package com.albertsalendah.cafecashier.ui.reports

import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.rememberUpdatedState
import com.albertsalendah.cafecashier.data.MIME_CSV
import com.albertsalendah.cafecashier.data.MIME_PDF
import com.albertsalendah.cafecashier.data.ReportExporter
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.launch
import java.io.File

// "Save to phone" (Phase 6c): the system "save as" screen (CreateDocument) lets the person pick where the file
// goes, so the app needs no storage permission. [save] takes a file that is already written in the cache; the
// person's choice comes back later, so the file waits here until then. [onResult] gets true when the file was
// copied, false when it failed; nothing is called when the person backs out of the screen.
class FileSaver internal constructor(
    private val saveCsv: (File) -> Unit,
    private val savePdf: (File) -> Unit
) {
    fun save(file: File, mime: String) = if (mime == MIME_PDF) savePdf(file) else saveCsv(file)
}

@Composable
fun rememberFileSaver(exporter: ReportExporter, onResult: (Boolean) -> Unit): FileSaver {
    val scope = rememberCoroutineScope()
    val latestResult = rememberUpdatedState(onResult)
    val pending = remember { arrayOfNulls<File>(1) }

    fun finish(uri: android.net.Uri?) {
        val file = pending[0]
        pending[0] = null
        if (uri == null || file == null) return
        scope.launch {
            val ok = try {
                exporter.copyTo(file, uri)
                true
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                false
            }
            latestResult.value(ok)
        }
    }

    val csvLauncher = rememberLauncherForActivityResult(ActivityResultContracts.CreateDocument(MIME_CSV)) { finish(it) }
    val pdfLauncher = rememberLauncherForActivityResult(ActivityResultContracts.CreateDocument(MIME_PDF)) { finish(it) }

    return remember(csvLauncher, pdfLauncher) {
        FileSaver(
            saveCsv = { file -> pending[0] = file; csvLauncher.launch(file.name) },
            savePdf = { file -> pending[0] = file; pdfLauncher.launch(file.name) }
        )
    }
}
