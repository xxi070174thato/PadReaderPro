package com.padreader.core.pdf

import android.graphics.Bitmap
import android.graphics.RectF
import android.net.Uri
import android.util.SizeF

data class PdfMetadata(val title: String, val pageCount: Int, val fileSizeBytes: Long)
data class PdfCharBox(val char: Char, val rect: RectF, val fontSize: Float, val isBold: Boolean, val fontName: String = "")
data class PdfOutlineNode(val title: String, val pageIndex: Int, val children: List<PdfOutlineNode> = emptyList())
data class PdfSearchHit(val pageIndex: Int, val snippet: String, val matchRect: RectF)

interface PdfDocumentEngine : AutoCloseable {
    suspend fun open(uri: Uri): PdfMetadata
    suspend fun getPageSize(pageIndex: Int): SizeF
    suspend fun renderPage(pageIndex: Int, targetWidth: Int, targetHeight: Int): Bitmap
    suspend fun renderTile(pageIndex: Int, region: RectF, scale: Float): Bitmap
    suspend fun extractChars(pageIndex: Int): List<PdfCharBox>
    suspend fun extractImageRects(pageIndex: Int): List<RectF>
    suspend fun extractImages(pageIndex: Int): List<ByteArray>
    suspend fun getOutline(): List<PdfOutlineNode>
    suspend fun search(query: String): List<PdfSearchHit>
}
