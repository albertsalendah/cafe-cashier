package com.albertsalendah.cafecashier.data

import android.graphics.BitmapFactory
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Paint
import android.graphics.Typeface
import android.graphics.pdf.PdfDocument
import com.albertsalendah.cafecashier.domain.ReceiptDoc
import com.albertsalendah.cafecashier.domain.ReceiptLine
import java.io.File
import java.io.FileOutputStream
import kotlin.math.ceil

// Draws a ReceiptDoc as ONE narrow page, 80 mm wide, as long as the receipt needs (a paper roll, not A4).
// It only draws what the model says. [logoFile] turns the logo's file name into the stored file (null = gone).
// A first pass measures with no canvas to get the height, a second pass draws.
class ReceiptPdfWriter(private val logoFile: (String) -> File?) {

    private val pageWidth = 227          // 80 mm in points
    private val margin = 10f
    private val contentWidth get() = pageWidth - 2 * margin

    private fun paint(size: Float, bold: Boolean = false) = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        textSize = size
        typeface = if (bold) Typeface.DEFAULT_BOLD else Typeface.DEFAULT
        color = Color.BLACK
    }

    private val normal = paint(9f)
    private val normalBold = paint(9f, bold = true)
    private val small = paint(7.5f)
    private val smallBold = paint(7.5f, bold = true)
    private val large = paint(13f, bold = true)
    private val rule = Paint().apply {
        color = Color.DKGRAY
        strokeWidth = 0.6f
        pathEffect = android.graphics.DashPathEffect(floatArrayOf(2f, 2f), 0f)
    }

    fun write(doc: ReceiptDoc, target: File) {
        val height = ceil(draw(doc, null) + margin).toInt().coerceAtLeast(100)
        val pdf = PdfDocument()
        try {
            val page = pdf.startPage(PdfDocument.PageInfo.Builder(pageWidth, height, 1).create())
            draw(doc, page.canvas)
            pdf.finishPage(page)
            FileOutputStream(target).use { pdf.writeTo(it) }
        } finally {
            pdf.close()
        }
    }

    // Returns the y position after the last line. With a null [canvas] nothing is drawn.
    private fun draw(doc: ReceiptDoc, canvas: Canvas?): Float {
        var y = margin
        val right = pageWidth - margin
        doc.lines.forEach { line ->
            when (line) {
                is ReceiptLine.Blank -> y += 8f
                is ReceiptLine.Divider -> {
                    y += 4f
                    canvas?.drawLine(margin, y, right, y, rule)
                    y += 6f
                }
                is ReceiptLine.Logo -> {
                    val bitmap = logoFile(line.fileName)?.let { decodeSmall(it) }
                    if (bitmap != null) {
                        val scale = minOf(90f / bitmap.width, 60f / bitmap.height)
                        val w = bitmap.width * scale
                        val h = bitmap.height * scale
                        canvas?.drawBitmap(
                            bitmap, null,
                            android.graphics.RectF((pageWidth - w) / 2f, y, (pageWidth + w) / 2f, y + h), null
                        )
                        y += h + 6f
                        bitmap.recycle()
                    }
                }
                is ReceiptLine.Text -> {
                    val p = when {
                        line.large -> large
                        line.small && line.bold -> smallBold
                        line.small -> small
                        line.bold -> normalBold
                        else -> normal
                    }
                    wrap(line.text, p, contentWidth, contentWidth).forEach { text ->
                        y += p.textSize + 2f
                        if (canvas != null) {
                            val x = if (line.centered) (pageWidth - p.measureText(text)) / 2f else margin
                            canvas.drawText(text, x, y, p)
                        }
                        y += 2f
                    }
                }
                is ReceiptLine.Row -> {
                    val p = when {
                        line.small && line.bold -> smallBold
                        line.small -> small
                        line.bold -> normalBold
                        else -> normal
                    }
                    val left = margin + if (line.indent) 8f else 0f
                    val rightWidth = if (line.right.isEmpty()) 0f else p.measureText(line.right) + 8f
                    val lines = wrap(line.left, p, right - left - rightWidth, right - left)
                    lines.forEachIndexed { index, text ->
                        y += p.textSize + 2f
                        if (canvas != null) {
                            canvas.drawText(text, left, y, p)
                            if (index == 0 && line.right.isNotEmpty()) {
                                p.textAlign = Paint.Align.RIGHT
                                canvas.drawText(line.right, right, y, p)
                                p.textAlign = Paint.Align.LEFT
                            }
                        }
                        y += 2f
                    }
                }
            }
        }
        return y
    }

    // A logo is small on paper: read it downscaled so a big photo doesn't fill the memory.
    private fun decodeSmall(file: File): android.graphics.Bitmap? {
        if (!file.exists()) return null
        val bounds = BitmapFactory.Options().apply { inJustDecodeBounds = true }
        BitmapFactory.decodeFile(file.path, bounds)
        if (bounds.outWidth <= 0 || bounds.outHeight <= 0) return null
        var sample = 1
        while (bounds.outWidth / (sample * 2) >= 360 && bounds.outHeight / (sample * 2) >= 240) sample *= 2
        return BitmapFactory.decodeFile(file.path, BitmapFactory.Options().apply { inSampleSize = sample })
    }

    // Breaks [text] into lines: the first at most [firstWidth] wide, the others [restWidth], at a space where
    // there is one. Always returns at least one line.
    private fun wrap(text: String, paint: Paint, firstWidth: Float, restWidth: Float): List<String> {
        val lines = mutableListOf<String>()
        var rest = text
        while (true) {
            val width = if (lines.isEmpty()) firstWidth else restWidth
            val fits = paint.breakText(rest, true, width.coerceAtLeast(1f), null)
            if (fits >= rest.length) {
                lines += rest
                return lines
            }
            val space = rest.lastIndexOf(' ', fits)
            val cut = if (space > 0) space else fits.coerceAtLeast(1)
            lines += rest.take(cut).trimEnd()
            rest = rest.drop(cut).trimStart()
            if (rest.isEmpty()) return lines
        }
    }
}
