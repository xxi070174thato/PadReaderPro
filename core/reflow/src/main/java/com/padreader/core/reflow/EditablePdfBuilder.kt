package com.padreader.core.reflow

import android.content.Context
import android.graphics.Color
import android.graphics.Paint
import android.graphics.Typeface
import android.graphics.pdf.PdfDocument
import android.text.Layout
import android.text.StaticLayout
import android.text.TextPaint
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import java.io.File
import java.io.FileOutputStream

class EditablePdfBuilder(private val context: Context) {
    suspend fun buildEditablePdf(
        bookId: String,
        paragraphs: List<EditableParagraph>,
        pageWidthPt: Int = 595,
        pageHeightPt: Int = 842
    ): EditableDocumentResult = withContext(Dispatchers.IO) {
        val cleaned = WatermarkAndHeaderFilter.removeRepeatedHeadersFooters(paragraphs)
        val outDir = File(context.filesDir, "editable_pdfs").apply { mkdirs() }
        val outFile = File(outDir, "${bookId}_editable.pdf")
        val doc = PdfDocument()
        val margin = 52f
        val contentWidth = (pageWidthPt - margin * 2).toInt()
        val bodyPaint = TextPaint(Paint.ANTI_ALIAS_FLAG).apply { color = Color.BLACK; textSize = 11.5f; typeface = Typeface.SERIF }
        val headingPaint = TextPaint(Paint.ANTI_ALIAS_FLAG).apply { color = Color.BLACK; textSize = 16f; typeface = Typeface.create(Typeface.SERIF, Typeface.BOLD) }

        var pageNum = 1
        var currentPage = doc.startPage(PdfDocument.PageInfo.Builder(pageWidthPt, pageHeightPt, pageNum).create())
        var cursorY = margin

        for (para in cleaned) {
            val isHeading = para.headingLevel > 0
            val paint = if (isHeading) headingPaint else bodyPaint
            val formattedText = if (!isHeading && para.text.firstOrNull()?.code?.let { it in 0x4E00..0x9FFF } == true) {
                "　　" + para.text.trimStart()
            } else {
                para.text
            }
            val layout = StaticLayout.Builder.obtain(formattedText, 0, formattedText.length, paint, contentWidth)
                .setAlignment(if (isHeading) Layout.Alignment.ALIGN_CENTER else Layout.Alignment.ALIGN_NORMAL)
                .setLineSpacing(0f, 1.5f)
                .build()
            if (cursorY + layout.height > pageHeightPt - margin) {
                doc.finishPage(currentPage); pageNum++
                currentPage = doc.startPage(PdfDocument.PageInfo.Builder(pageWidthPt, pageHeightPt, pageNum).create())
                cursorY = margin
            }
            currentPage.canvas.save(); currentPage.canvas.translate(margin, cursorY); layout.draw(currentPage.canvas); currentPage.canvas.restore()
            cursorY += layout.height + if (isHeading) 18f else 11f
        }
        doc.finishPage(currentPage)
        FileOutputStream(outFile).use { doc.writeTo(it) }
        doc.close()
        EditableDocumentResult(outFile.absolutePath, cleaned)
    }
}
