package com.padreader.core.pdf

import android.content.Context
import android.graphics.Bitmap
import android.graphics.Color
import android.graphics.Matrix
import android.graphics.Rect
import android.graphics.RectF
import android.graphics.pdf.PdfRenderer
import android.net.Uri
import android.os.ParcelFileDescriptor
import android.util.LruCache
import android.util.SizeF
import com.tom_roush.pdfbox.android.PDFBoxResourceLoader
import com.tom_roush.pdfbox.pdmodel.PDDocument
import com.tom_roush.pdfbox.text.PDFTextStripper
import com.tom_roush.pdfbox.text.TextPosition
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext

class AndroidPdfDocumentEngine(private val context: Context) : PdfDocumentEngine {
    private val renderMutex = Mutex()
    private val textMutex = Mutex()
    private var fileDescriptor: ParcelFileDescriptor? = null
    private var renderer: PdfRenderer? = null
    private var pdDocument: PDDocument? = null
    private var currentUri: Uri? = null

    private val maxCacheKb = (Runtime.getRuntime().maxMemory() / 1024L / 8L).toInt()
    private val pageCache = object : LruCache<String, Bitmap>(maxCacheKb) {
        override fun sizeOf(key: String, value: Bitmap): Int = value.byteCount / 1024
    }

    init {
        PDFBoxResourceLoader.init(context.applicationContext)
    }

    override suspend fun open(uri: Uri): PdfMetadata = withContext(Dispatchers.IO) {
        renderMutex.withLock {
            if (currentUri == uri && renderer != null) {
                val r = renderer!!
                return@withLock PdfMetadata(
                    title = uri.lastPathSegment?.substringAfterLast('/') ?: "未命名文档.pdf",
                    pageCount = r.pageCount,
                    fileSizeBytes = fileDescriptor?.statSize ?: 0L
                )
            }
            closeInternal()
            currentUri = uri
            val pfd = context.contentResolver.openFileDescriptor(uri, "r") ?: error("无法打开 PDF 文件: $uri")
            fileDescriptor = pfd
            val pdfRenderer = PdfRenderer(pfd)
            renderer = pdfRenderer
            runCatching {
                context.contentResolver.openInputStream(uri)?.use { stream ->
                    pdDocument = PDDocument.load(stream)
                }
            }
            val title = uri.lastPathSegment?.substringAfterLast('/') ?: "未命名文档.pdf"
            PdfMetadata(title = title, pageCount = pdfRenderer.pageCount, fileSizeBytes = pfd.statSize)
        }
    }

    override suspend fun getPageSize(pageIndex: Int): SizeF = withContext(Dispatchers.IO) {
        renderMutex.withLock {
            val r = renderer ?: error("PDF 尚未打开")
            r.openPage(pageIndex).use { SizeF(it.width.toFloat(), it.height.toFloat()) }
        }
    }

    override suspend fun renderPage(pageIndex: Int, targetWidth: Int, targetHeight: Int): Bitmap =
        withContext(Dispatchers.IO) {
            val key = "${pageIndex}_${targetWidth}x${targetHeight}"
            pageCache.get(key)?.let { if (!it.isRecycled) return@withContext it }

            renderMutex.withLock {
                pageCache.get(key)?.let { if (!it.isRecycled) return@withLock it }
                val r = renderer ?: error("PDF 尚未打开")
                r.openPage(pageIndex).use { page ->
                    val bitmap = Bitmap.createBitmap(targetWidth.coerceAtLeast(1), targetHeight.coerceAtLeast(1), Bitmap.Config.ARGB_8888)
                    bitmap.eraseColor(Color.WHITE)
                    page.render(bitmap, null, null, PdfRenderer.Page.RENDER_MODE_FOR_DISPLAY)
                    pageCache.put(key, bitmap)
                    bitmap
                }
            }
        }

    override suspend fun renderTile(pageIndex: Int, region: RectF, scale: Float): Bitmap =
        withContext(Dispatchers.IO) {
            renderMutex.withLock {
                val r = renderer ?: error("PDF 尚未打开")
                r.openPage(pageIndex).use { page ->
                    val w = (region.width() * scale).toInt().coerceAtLeast(1)
                    val h = (region.height() * scale).toInt().coerceAtLeast(1)
                    val bitmap = Bitmap.createBitmap(w, h, Bitmap.Config.ARGB_8888)
                    bitmap.eraseColor(Color.WHITE)
                    val matrix = Matrix().apply { postTranslate(-region.left, -region.top); postScale(scale, scale) }
                    page.render(bitmap, Rect(0, 0, w, h), matrix, PdfRenderer.Page.RENDER_MODE_FOR_DISPLAY)
                    bitmap
                }
            }
        }

    override suspend fun extractChars(pageIndex: Int): List<PdfCharBox> = withContext(Dispatchers.IO) {
        textMutex.withLock {
            val doc = pdDocument ?: return@withLock emptyList()
            if (pageIndex < 0 || pageIndex >= doc.numberOfPages) return@withLock emptyList()
            val collected = mutableListOf<PdfCharBox>()
            runCatching {
                val stripper = object : PDFTextStripper() {
                    init { startPage = pageIndex + 1; endPage = pageIndex + 1; sortByPosition = true }
                    override fun writeString(text: String?, textPositions: MutableList<TextPosition>?) {
                        if (textPositions == null) return
                        for (tp in textPositions) {
                            val unicode = tp.unicode?.takeIf { it.isNotEmpty() } ?: continue
                            val top = tp.yDirAdj - tp.heightDir
                            val bottom = tp.yDirAdj
                            val fontName = tp.font?.name.orEmpty()
                            // A TextPosition can hold several characters (ligatures
                            // like "fi"); keep every character, splitting the width.
                            val charWidth = tp.widthDirAdj / unicode.length.coerceAtLeast(1)
                            unicode.forEachIndexed { index, ch ->
                                val left = tp.xDirAdj + charWidth * index
                                collected.add(
                                    PdfCharBox(
                                        char = ch,
                                        rect = RectF(left, top, left + charWidth, bottom),
                                        fontSize = tp.fontSizeInPt.takeIf { it > 0f } ?: 11f,
                                        isBold = fontName.contains("Bold", ignoreCase = true),
                                        fontName = fontName
                                    )
                                )
                            }
                        }
                    }
                }
                stripper.getText(doc)
            }
            collected
        }
    }

    override suspend fun extractImageRects(pageIndex: Int): List<RectF> = emptyList()
    override suspend fun getOutline(): List<PdfOutlineNode> = emptyList()
    override suspend fun search(query: String): List<PdfSearchHit> = emptyList()

    override fun close() { closeInternal() }

    private fun closeInternal() {
        pageCache.evictAll()
        runCatching { pdDocument?.close() }
        pdDocument = null
        renderer?.close(); renderer = null
        fileDescriptor?.close(); fileDescriptor = null
        currentUri = null
    }
}
