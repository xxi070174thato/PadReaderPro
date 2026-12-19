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

    private val maxCacheKb = minOf(Runtime.getRuntime().maxMemory() / 1024L / 8L, 48L * 1024L).toInt()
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
                    // An image larger than the whole cache would evict
                    // everything and then itself; don't cache it.
                    if (bitmap.byteCount / 1024 < maxCacheKb) pageCache.put(key, bitmap)
                    bitmap
                }
            }
        }

    override suspend fun renderTile(pageIndex: Int, region: RectF, scale: Float): Bitmap =
        withContext(Dispatchers.IO) {
            renderMutex.withLock {
                val r = renderer ?: error("PDF 尚未打开")
                r.openPage(pageIndex).use { page ->
                    var w = (region.width() * scale).toInt().coerceAtLeast(1)
                    var h = (region.height() * scale).toInt().coerceAtLeast(1)
                    val maxPixels = 16_000_000L
                    if (w.toLong() * h > maxPixels) {
                        val shrink = kotlin.math.sqrt(maxPixels.toDouble() / (w.toLong() * h))
                        w = (w * shrink).toInt().coerceAtLeast(1)
                        h = (h * shrink).toInt().coerceAtLeast(1)
                    }
                    val bitmap = Bitmap.createBitmap(w, h, Bitmap.Config.ARGB_8888)
                    bitmap.eraseColor(Color.WHITE)
                    val effectiveScale = w / region.width().coerceAtLeast(1f)
                    val matrix = Matrix().apply {
                        postScale(effectiveScale, effectiveScale)
                        postTranslate(-region.left * effectiveScale, -region.top * effectiveScale)
                    }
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

    override suspend fun extractImageRects(pageIndex: Int): List<RectF> = withContext(Dispatchers.IO) {
        textMutex.withLock {
            val doc = pdDocument ?: return@withLock emptyList()
            if (pageIndex < 0 || pageIndex >= doc.numberOfPages) return@withLock emptyList()
            val rects = mutableListOf<RectF>()
            runCatching {
                val page = doc.getPage(pageIndex)
                val pageHeight = page.mediaBox.height
                val engine = object : com.tom_roush.pdfbox.contentstream.PDFStreamEngine() {
                    override fun processOperator(
                        operator: com.tom_roush.pdfbox.contentstream.operator.Operator,
                        operands: MutableList<com.tom_roush.pdfbox.cos.COSBase>
                    ) {
                        if (operator.name == "Do" && operands.isNotEmpty()) {
                            val name = operands[0] as? com.tom_roush.pdfbox.cos.COSName
                            val xObject = name?.let {
                                runCatching { resources.getXObject(it) }.getOrNull()
                            }
                            if (xObject is com.tom_roush.pdfbox.pdmodel.graphics.image.PDImageXObject) {
                                val ctm = graphicsState.currentTransformationMatrix
                                val x = ctm.translateX
                                val w = kotlin.math.abs(ctm.scaleX)
                                val h = kotlin.math.abs(ctm.scaleY)
                                val top = pageHeight - ctm.translateY - h
                                if (w > 40f && h > 30f) {
                                    rects.add(RectF(x, top, x + w, top + h))
                                }
                            }
                        }
                        super.processOperator(operator, operands)
                    }
                }
                engine.processPage(page)
            }
            rects
        }
    }

    /** Extract embedded raster images of a page as JPEG bytes (large ones only). */
    override suspend fun extractImages(pageIndex: Int): List<ByteArray> = withContext(Dispatchers.IO) {
        textMutex.withLock {
            val doc = pdDocument ?: return@withLock emptyList()
            if (pageIndex < 0 || pageIndex >= doc.numberOfPages) return@withLock emptyList()
            val images = mutableListOf<ByteArray>()
            runCatching {
                val resources = doc.getPage(pageIndex).resources ?: return@runCatching
                for (name in resources.xObjectNames) {
                    val xObject = runCatching { resources.getXObject(name) }.getOrNull()
                    val image = xObject as? com.tom_roush.pdfbox.pdmodel.graphics.image.PDImageXObject
                        ?: continue
                    if (image.width < 200 || image.height < 150) continue
                    // Never decode a multi-megapixel embedded image at full
                    // size just to re-encode it for reflow display.
                    if (image.width.toLong() * image.height > 12_000_000L) continue
                    val bitmap = runCatching { image.image }.getOrNull() ?: continue
                    val out = java.io.ByteArrayOutputStream()
                    bitmap.compress(android.graphics.Bitmap.CompressFormat.JPEG, 85, out)
                    if (out.size() > 8 * 1024) images.add(out.toByteArray())
                    if (images.size >= 4) break
                }
            }
            images
        }
    }
    override suspend fun getOutline(): List<PdfOutlineNode> = withContext(Dispatchers.IO) {
        textMutex.withLock {
            val doc = pdDocument ?: return@withLock emptyList()
            val outline = doc.documentCatalog?.documentOutline ?: return@withLock emptyList()
            fun convert(
                item: com.tom_roush.pdfbox.pdmodel.interactive.documentnavigation.outline.PDOutlineItem
            ): PdfOutlineNode {
                val pageIndex = runCatching {
                    val page = item.findDestinationPage(doc)
                    if (page != null) doc.pages.indexOf(page) else -1
                }.getOrDefault(-1)
                val children = mutableListOf<PdfOutlineNode>()
                var child = item.firstChild
                while (child != null) {
                    children.add(convert(child))
                    child = child.nextSibling
                }
                return PdfOutlineNode(item.title.orEmpty(), pageIndex.coerceAtLeast(0), children)
            }
            val result = mutableListOf<PdfOutlineNode>()
            var item = outline.firstChild
            while (item != null) {
                result.add(convert(item))
                item = item.nextSibling
            }
            result
        }
    }

    override suspend fun search(query: String): List<PdfSearchHit> = withContext(Dispatchers.IO) {
        if (query.isBlank()) return@withContext emptyList()
        textMutex.withLock {
            val doc = pdDocument ?: return@withLock emptyList()
            val hits = mutableListOf<PdfSearchHit>()
            val stripper = PDFTextStripper()
            for (pageIndex in 0 until doc.numberOfPages) {
                if (hits.size >= 200) break
                stripper.startPage = pageIndex + 1
                stripper.endPage = pageIndex + 1
                val text = runCatching { stripper.getText(doc) }.getOrDefault("")
                var from = 0
                while (true) {
                    val at = text.indexOf(query, from, ignoreCase = true)
                    if (at < 0) break
                    val snippet = text.substring(
                        (at - 30).coerceAtLeast(0),
                        (at + query.length + 30).coerceAtMost(text.length)
                    ).replace("\n", " ")
                    hits.add(PdfSearchHit(pageIndex, snippet, RectF()))
                    from = at + query.length
                    if (hits.size >= 200) break
                }
            }
            hits
        }
    }

    override fun close() {
        // Best-effort: never throw while tearing down, even if a page is
        // still open on another thread.
        runCatching { closeInternal() }
    }

    private fun closeInternal() {
        pageCache.evictAll()
        runCatching { pdDocument?.close() }
        pdDocument = null
        runCatching { renderer?.close() }; renderer = null
        runCatching { fileDescriptor?.close() }; fileDescriptor = null
        currentUri = null
    }
}
