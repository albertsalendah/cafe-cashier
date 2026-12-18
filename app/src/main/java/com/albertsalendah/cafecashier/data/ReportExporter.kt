package com.albertsalendah.cafecashier.data

import android.content.Context
import android.content.Intent
import android.net.Uri
import androidx.core.content.FileProvider
import com.albertsalendah.cafecashier.domain.PdfDoc
import com.albertsalendah.cafecashier.domain.ReceiptDoc
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import java.io.File

const val MIME_CSV = "text/csv"
const val MIME_PDF = "application/pdf"

// Writes the report files into the app's cache folder (cacheDir/exports) and hands them to the share
// sheet through the FileProvider declared in the manifest. Old exports are removed before each new
// one, so the cache never grows.
class ReportExporter(private val context: Context) {

    private val dir: File get() = File(context.cacheDir, "exports")

    private fun freshDir(): File {
        val d = dir
        d.listFiles()?.forEach { it.delete() }
        d.mkdirs()
        return d
    }

    // [text] already starts with the UTF-8 mark (see CsvExport).
    suspend fun writeCsv(fileName: String, text: String): File = withContext(Dispatchers.IO) {
        File(freshDir(), fileName).also { it.writeText(text, Charsets.UTF_8) }
    }

    suspend fun writePdf(fileName: String, doc: PdfDoc): File = withContext(Dispatchers.IO) {
        File(freshDir(), fileName).also { ReportPdfWriter().write(doc, it) }
    }

    // A receipt or refund slip: one narrow page (Phase 7d). [logoFile] finds the café logo in the image store.
    suspend fun writeReceipt(fileName: String, doc: ReceiptDoc, logoFile: (String) -> File?): File =
        withContext(Dispatchers.IO) {
            File(freshDir(), fileName).also { ReceiptPdfWriter(logoFile).write(doc, it) }
        }

    // Copies [file] into the place the person chose in the system "save as" screen (Save to phone). The
    // screen hands us a content address, so no storage permission is needed. Throws if it can't be written.
    suspend fun copyTo(file: File, destination: Uri) = withContext(Dispatchers.IO) {
        val out = context.contentResolver.openOutputStream(destination)
            ?: throw java.io.IOException("Can't open the chosen place")
        out.use { target -> file.inputStream().use { it.copyTo(target) } }
    }

    // Opens the system share sheet for [file]. Receivers get read access to this one file only.
    fun share(file: File, mimeType: String, chooserTitle: String) {
        val uri = FileProvider.getUriForFile(context, "${context.packageName}.fileprovider", file)
        val send = Intent(Intent.ACTION_SEND).apply {
            type = mimeType
            putExtra(Intent.EXTRA_STREAM, uri)
            addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
        }
        val chooser = Intent.createChooser(send, chooserTitle).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
        context.startActivity(chooser)
    }
}
