package com.padreader.app

import android.content.Intent
import android.net.Uri
import android.os.Bundle
import android.view.KeyEvent
import android.view.MotionEvent
import android.widget.Toast
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.slideInHorizontally
import androidx.compose.animation.slideOutHorizontally
import androidx.compose.animation.core.spring
import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Shapes
import androidx.compose.material3.Typography
import androidx.compose.material3.darkColorScheme
import androidx.compose.material3.lightColorScheme
import androidx.compose.ui.unit.dp
import androidx.compose.runtime.*
import androidx.navigation.compose.NavHost
import androidx.navigation.compose.composable
import androidx.navigation.compose.rememberNavController
import com.padreader.core.database.AnnotationEntity
import com.padreader.core.database.BookEntity
import com.padreader.core.database.HighlightEntity
import com.padreader.core.database.VocabEntity
import com.padreader.core.database.BookmarkEntity
import com.padreader.core.database.ReaderDatabase
import com.padreader.core.database.ReflowCacheEntity
import com.padreader.core.ocr.MlKitChineseOcrEngine
import com.padreader.core.pdf.AndroidPdfDocumentEngine
import com.padreader.core.reflow.*
import com.padreader.core.renderer.AppleType
import com.padreader.core.renderer.BackgroundPreset
import com.padreader.core.renderer.applePalette
import com.padreader.core.renderer.PageTurnMode
import com.padreader.feature.library.LibraryScreen
import com.padreader.feature.reader.InkStroke
import com.padreader.feature.reader.ReaderScreen
import com.padreader.feature.reader.StylusMappingConfig
import com.padreader.feature.reader.StylusPageController
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import org.json.JSONArray
import org.json.JSONObject
import java.io.File
import java.util.UUID

class MainActivity : ComponentActivity() {
    private var stylusController: StylusPageController? = null
    var volumeKeysTurnPage: Boolean = false
    val isInPipState = androidx.compose.runtime.mutableStateOf(false)

    fun enterPip() {
        runCatching {
            val params = android.app.PictureInPictureParams.Builder()
                .setAspectRatio(android.util.Rational(3, 4))
                .build()
            enterPictureInPictureMode(params)
        }
    }

    override fun onPictureInPictureModeChanged(
        isInPictureInPictureMode: Boolean,
        newConfig: android.content.res.Configuration
    ) {
        super.onPictureInPictureModeChanged(isInPictureInPictureMode, newConfig)
        isInPipState.value = isInPictureInPictureMode
    }
    var onVolumePageTurn: ((Boolean) -> Unit)? = null
    private var wifiServer: WifiTransferServer? = null
    private lateinit var pdfEngine: AndroidPdfDocumentEngine

    override fun dispatchKeyEvent(event: KeyEvent): Boolean {
        if (stylusController?.handleKeyEvent(event) == true) return true
        val focused = currentFocus
        // Compose text fields focus the AndroidComposeView, not an
        // EditText; onCheckIsTextEditor is the reliable signal. Without
        // this, space/arrows in search/notes turned pages instead.
        val typing = focused is android.widget.EditText ||
            focused?.onCheckIsTextEditor() == true
        if (event.action == KeyEvent.ACTION_DOWN && event.repeatCount == 0 && onVolumePageTurn != null && !typing) {
            when (event.keyCode) {
                KeyEvent.KEYCODE_PAGE_DOWN, KeyEvent.KEYCODE_DPAD_RIGHT,
                KeyEvent.KEYCODE_SPACE -> { onVolumePageTurn?.invoke(true); return true }
                KeyEvent.KEYCODE_PAGE_UP, KeyEvent.KEYCODE_DPAD_LEFT -> {
                    onVolumePageTurn?.invoke(false); return true
                }
                KeyEvent.KEYCODE_VOLUME_DOWN -> if (volumeKeysTurnPage) {
                    onVolumePageTurn?.invoke(true); return true
                }
                KeyEvent.KEYCODE_VOLUME_UP -> if (volumeKeysTurnPage) {
                    onVolumePageTurn?.invoke(false); return true
                }
            }
        }
        return super.dispatchKeyEvent(event)
    }

    override fun onStop() {
        super.onStop()
        wifiServer?.stop()
    }

    override fun onDestroy() {
        wifiServer?.stop()
        if (::pdfEngine.isInitialized) runCatching { pdfEngine.close() }
        super.onDestroy()
    }

    override fun dispatchGenericMotionEvent(ev: MotionEvent): Boolean {
        if (stylusController?.handleMotionEvent(ev) == true) return true
        return super.dispatchGenericMotionEvent(ev)
    }

    private suspend fun importUri(
        dao: com.padreader.core.database.ReaderDao,
        pdfEngine: AndroidPdfDocumentEngine,
        uri: Uri
    ): Boolean {
        val fileName = queryDisplayName(uri) ?: return false
        val format = EbookParsers.formatOf(fileName) ?: return false
        return runCatching {
            withContext(Dispatchers.IO) {
                val bookId = UUID.randomUUID().toString()
                when {
                    format == "PDF" -> {
                        val pageCount = pdfPageCount(uri)
                        val size = contentResolver.openAssetFileDescriptor(uri, "r")
                            ?.use { it.length } ?: -1L
                        dao.upsertBook(
                            BookEntity(
                                bookId, fileName.substringBeforeLast('.'), uri.toString(), null,
                                size, pageCount, format = "PDF"
                            )
                        )
                    }
                    format in EbookParsers.COMIC_FORMATS -> {
                        val bytes = readUriBytes(uri)
                        val pages = extractComicPages(bookId, format, bytes)
                        require(pages > 0)
                        saveCoverCache(bookId, comicPageFile(bookId, 0))
                        dao.upsertBook(
                            BookEntity(
                                bookId, fileName.substringBeforeLast('.'), uri.toString(),
                                null, bytes.size.toLong(), pages, format = format
                            )
                        )
                    }
                    else -> {
                        val bytes = readUriBytes(uri)
                        importParsedEbook(dao, bookId, fileName, format, bytes, uri.toString())
                    }
                }
            }
            true
        }.getOrDefault(false)
    }

    private suspend fun importBytes(
        dao: com.padreader.core.database.ReaderDao,
        fileName: String,
        bytes: ByteArray
    ): Boolean {
        val format = EbookParsers.formatOf(fileName) ?: return false
        return runCatching {
            withContext(Dispatchers.IO) {
                val bookId = UUID.randomUUID().toString()
                // Persist the uploaded file so the book survives restarts.
                val dir = File(filesDir, "imports").apply { mkdirs() }
                val file = File(dir, "${bookId}_" + sanitizeFileName(File(fileName).name))
                file.writeBytes(bytes)
                if (format == "PDF") {
                    val pageCount = pdfPageCount(file)
                    dao.upsertBook(
                        BookEntity(
                            bookId, fileName.substringBeforeLast('.'),
                            Uri.fromFile(file).toString(), null,
                            bytes.size.toLong(), pageCount, format = "PDF"
                        )
                    )
                } else if (format in EbookParsers.COMIC_FORMATS) {
                    val pages = extractComicPages(bookId, format, bytes)
                    require(pages > 0)
                    saveCoverCache(bookId, comicPageFile(bookId, 0))
                    dao.upsertBook(
                        BookEntity(
                            bookId, fileName.substringBeforeLast('.'),
                            Uri.fromFile(file).toString(), null,
                            bytes.size.toLong(), pages, format = format
                        )
                    )
                } else {
                    importParsedEbook(
                        dao, bookId, fileName, format, bytes, Uri.fromFile(file).toString()
                    )
                }
            }
            true
        }.getOrDefault(false)
    }

    private suspend fun importParsedEbook(
        dao: com.padreader.core.database.ReaderDao,
        bookId: String,
        fileName: String,
        format: String,
        bytes: ByteArray,
        uriString: String
    ) {
        val parsed = EbookParsers.parse(format, bytes)
        require(parsed.paragraphs.isNotEmpty())
        val cleaned = SmartTypesetter.cleanParagraphs(parsed.paragraphs)
        parsed.coverBytes?.let { saveCoverCache(bookId, it) }
        if (parsed.images.isNotEmpty()) {
            val dir = File(filesDir, "book_images/$bookId").apply { mkdirs() }
            for ((name, data) in parsed.images) File(dir, name).writeBytes(data)
        }
        dao.upsertBook(
            BookEntity(
                bookId,
                parsed.title?.takeIf { it.isNotBlank() } ?: fileName.substringBeforeLast('.'),
                uriString, null, bytes.size.toLong(),
                parsed.chapterCount.coerceAtLeast(1),
                readingMode = ReadingMode.EDITABLE_REFLOW.name,
                format = format
            )
        )
        dao.replaceReflowCache(bookId, "EDITABLE_V2", encodeCachedParagraphs(bookId, cleaned))
    }

    private suspend fun buildBackupJson(
        dao: com.padreader.core.database.ReaderDao,
        books: List<BookEntity>
    ): String {
        val root = JSONObject()
        root.put("app", "PadReaderPro")
        root.put("version", 2)
        val bookArr = JSONArray()
        for (book in books) {
            bookArr.put(JSONObject().apply {
                put("title", book.title)
                put("format", book.format)
                put("collection", book.collection)
                put("currentPage", book.currentPage)
                put("totalPages", book.totalPages)
                put("isFavorite", book.isFavorite)
            })
        }
        root.put("books", bookArr)
        val titleById = books.associate { it.id to it.title }
        val formatById = books.associate { it.id to it.format }
        val highlightArr = JSONArray()
        for (h in dao.allHighlights()) {
            highlightArr.put(JSONObject().apply {
                put("bookTitle", titleById[h.bookId] ?: "")
                put("bookFormat", formatById[h.bookId] ?: "")
                put("pageIndex", h.pageIndex)
                put("selectedText", h.selectedText)
                put("colorArgb", h.colorArgb)
                put("note", h.note)
            })
        }
        root.put("highlights", highlightArr)
        val vocabArr = JSONArray()
        for (v in dao.allVocab()) {
            vocabArr.put(JSONObject().apply {
                put("word", v.word)
                put("definition", v.definition)
                put("bookTitle", v.bookTitle)
            })
        }
        root.put("vocab", vocabArr)
        val bookmarkArr = JSONArray()
        for (bm in dao.allBookmarks()) {
            bookmarkArr.put(JSONObject().apply {
                put("bookTitle", titleById[bm.bookId] ?: "")
                put("bookFormat", formatById[bm.bookId] ?: "")
                put("pageIndex", bm.pageIndex)
                put("label", bm.label)
            })
        }
        root.put("bookmarks", bookmarkArr)
        val annotationArr = JSONArray()
        for (an in dao.allAnnotations()) {
            annotationArr.put(JSONObject().apply {
                put("bookTitle", titleById[an.bookId] ?: "")
                put("bookFormat", formatById[an.bookId] ?: "")
                put("pageIndex", an.pageIndex)
                put("strokesJson", an.strokesJson)
            })
        }
        root.put("annotations", annotationArr)
        val statArr = JSONArray()
        for (st in dao.allStats()) {
            statArr.put(JSONObject().apply {
                put("date", st.date)
                put("bookTitle", titleById[st.bookId] ?: "")
                put("seconds", st.seconds)
            })
        }
        root.put("stats", statArr)
        return root.toString(2)
    }

    private suspend fun restoreBackupJson(
        dao: com.padreader.core.database.ReaderDao,
        books: List<BookEntity>,
        json: String
    ): Int {
        val root = JSONObject(json)
        require(root.optInt("version", 1) <= 2) { "备份版本过新，请升级应用" }
        var count = 0
        val byTitle = books.associateBy { it.title }
        val byTitleFormat = books.associateBy { it.title + "|" + it.format }
        fun findBook(title: String, format: String): BookEntity? =
            byTitleFormat[title + "|" + format] ?: byTitle[title]
        val existingHighlights = dao.getAllHighlights()
            .map { it.bookId + "|" + it.pageIndex + "|" + it.selectedText }.toHashSet()
        val existingVocab = dao.getAllVocab().map { it.word.lowercase() }.toHashSet()
        val highlights = root.optJSONArray("highlights") ?: JSONArray()
        for (i in 0 until highlights.length()) {
            val h = highlights.getJSONObject(i)
            val book = findBook(h.optString("bookTitle"), h.optString("bookFormat")) ?: continue
            val highlightKey = book.id + "|" + h.optInt("pageIndex") + "|" + h.optString("selectedText")
            if (!existingHighlights.add(highlightKey)) continue
            dao.insertHighlight(
                HighlightEntity(
                    bookId = book.id,
                    pageIndex = h.optInt("pageIndex"),
                    selectedText = h.optString("selectedText"),
                    colorArgb = h.optLong("colorArgb"),
                    note = h.optString("note")
                )
            )
            count++
        }
        val vocab = root.optJSONArray("vocab") ?: JSONArray()
        for (i in 0 until vocab.length()) {
            val v = vocab.getJSONObject(i)
            if (!existingVocab.add(v.optString("word").lowercase())) continue
            dao.insertVocab(
                VocabEntity(
                    word = v.optString("word"),
                    definition = v.optString("definition"),
                    bookTitle = v.optString("bookTitle")
                )
            )
            count++
        }
        val bookArr = root.optJSONArray("books") ?: JSONArray()
        for (i in 0 until bookArr.length()) {
            val b = bookArr.getJSONObject(i)
            val book = findBook(b.optString("title"), b.optString("format")) ?: continue
            val collection = b.optString("collection")
            if (collection.isNotBlank()) dao.updateCollection(book.id, collection)
            if (b.optBoolean("isFavorite")) dao.updateFavorite(book.id, true)
        }
        val bookmarks = root.optJSONArray("bookmarks") ?: JSONArray()
        for (i in 0 until bookmarks.length()) {
            val bm = bookmarks.getJSONObject(i)
            val book = findBook(bm.optString("bookTitle"), bm.optString("bookFormat")) ?: continue
            dao.insertBookmark(
                BookmarkEntity(
                    bookId = book.id,
                    pageIndex = bm.optInt("pageIndex"),
                    label = bm.optString("label")
                )
            )
            count++
        }
        val annotations = root.optJSONArray("annotations") ?: JSONArray()
        for (i in 0 until annotations.length()) {
            val an = annotations.getJSONObject(i)
            val book = findBook(an.optString("bookTitle"), an.optString("bookFormat")) ?: continue
            dao.saveAnnotation(
                AnnotationEntity(book.id, an.optInt("pageIndex"), an.optString("strokesJson"))
            )
            count++
        }
        return count
    }

    private fun encodeStrokes(strokes: List<InkStroke>): String {
        val arr = JSONArray()
        for (stroke in strokes) {
            val points = JSONArray()
            for ((x, y) in stroke.points) {
                points.put(JSONArray().put(x.toDouble()).put(y.toDouble()))
            }
            arr.put(JSONObject().apply {
                put("points", points)
                put("color", stroke.colorArgb)
                put("width", stroke.widthDp.toDouble())
            })
        }
        return arr.toString()
    }

    private fun decodeStrokes(json: String?): List<InkStroke> {
        if (json.isNullOrBlank()) return emptyList()
        return runCatching {
            val arr = JSONArray(json)
            (0 until arr.length()).map { i ->
                val obj = arr.getJSONObject(i)
                val pointsArr = obj.getJSONArray("points")
                val points = (0 until pointsArr.length()).map { j ->
                    val pair = pointsArr.getJSONArray(j)
                    pair.getDouble(0).toFloat() to pair.getDouble(1).toFloat()
                }
                InkStroke(
                    points = points,
                    colorArgb = obj.optLong("color"),
                    widthDp = obj.optDouble("width", 2.2).toFloat()
                )
            }
        }.getOrDefault(emptyList())
    }

    private fun sanitizeFileName(name: String): String =
        name.replace(Regex("[\\\\/:*?\"<>|]"), "_").trim().ifBlank { "book" }

    /** Write to public Downloads via MediaStore (scoped-storage safe). */
    private fun writeToDownloads(fileName: String, mimeType: String, bytes: ByteArray): Boolean {
        return runCatching {
            val values = android.content.ContentValues().apply {
                put(android.provider.MediaStore.Downloads.DISPLAY_NAME, sanitizeFileName(fileName))
                put(android.provider.MediaStore.Downloads.MIME_TYPE, mimeType)
                put(
                    android.provider.MediaStore.Downloads.RELATIVE_PATH,
                    android.os.Environment.DIRECTORY_DOWNLOADS
                )
            }
            values.put(android.provider.MediaStore.Downloads.IS_PENDING, 1)
            val uri = contentResolver.insert(
                android.provider.MediaStore.Downloads.EXTERNAL_CONTENT_URI, values
            ) ?: return false
            try {
                contentResolver.openOutputStream(uri)?.use { it.write(bytes) }
                    ?: error("无法写入下载目录")
                values.clear()
                values.put(android.provider.MediaStore.Downloads.IS_PENDING, 0)
                contentResolver.update(uri, values, null, null)
                true
            } catch (e: Exception) {
                runCatching { contentResolver.delete(uri, null, null) }
                false
            }
        }.getOrDefault(false)
    }

    /** Page count via a throwaway PdfRenderer; never touches the reader engine. */
    private fun pdfPageCount(file: File): Int =
        android.os.ParcelFileDescriptor.open(
            file, android.os.ParcelFileDescriptor.MODE_READ_ONLY
        ).use { fd ->
            android.graphics.pdf.PdfRenderer(fd).use { it.pageCount }
        }

    private fun pdfPageCount(uri: Uri): Int =
        (contentResolver.openFileDescriptor(uri, "r") ?: error("无法打开 PDF")).use { fd ->
            android.graphics.pdf.PdfRenderer(fd).use { it.pageCount }
        }

    private fun queryDisplayName(uri: Uri): String? =
        contentResolver.query(uri, arrayOf(android.provider.OpenableColumns.DISPLAY_NAME), null, null, null)
            ?.use { cursor -> if (cursor.moveToFirst()) cursor.getString(0) else null }

    private fun readUriBytes(uri: Uri): ByteArray =
        contentResolver.openInputStream(uri)?.use { it.readBytes() }
            ?: error("无法读取文件")

    private fun comicDir(bookId: String): File =
        File(filesDir, "comics/$bookId").apply { mkdirs() }

    private fun comicPageFile(bookId: String, page: Int): File =
        File(comicDir(bookId), "page_%05d.img".format(page))

    private fun saveCoverCache(bookId: String, bytes: ByteArray) {
        runCatching {
            val dir = File(cacheDir, "book_covers").apply { mkdirs() }
            File(dir, "$bookId.jpg").writeBytes(bytes)
        }
    }

    private fun saveCoverCache(bookId: String, imageFile: File) {
        runCatching { if (imageFile.exists()) saveCoverCache(bookId, imageFile.readBytes()) }
    }

    /**
     * Extract CBZ/CBR image pages in reading order; returns page count.
     * Two passes: first collect and sort entry names, then stream each
     * page straight to disk so a huge comic never sits in memory.
     */
    private fun extractComicPages(bookId: String, format: String, bytes: ByteArray): Int {
        val imageExt = setOf("jpg", "jpeg", "png", "webp", "gif", "bmp")
        fun isImage(name: String) =
            name.substringAfterLast('.', "").lowercase() in imageExt &&
                !name.contains("__MACOSX")
        if (format == "CBZ") {
            val names = mutableListOf<String>()
            java.util.zip.ZipInputStream(java.io.ByteArrayInputStream(bytes)).use { zip ->
                var entry = zip.nextEntry
                while (entry != null) {
                    if (!entry.isDirectory && isImage(entry.name)) names.add(entry.name)
                    entry = zip.nextEntry
                }
            }
            val sorted = names.sortedWith(naturalOrderComparator())
            val indexByName = sorted.withIndex().associate { it.value to it.index }
            java.util.zip.ZipInputStream(java.io.ByteArrayInputStream(bytes)).use { zip ->
                var entry = zip.nextEntry
                while (entry != null) {
                    val index = indexByName[entry.name]
                    if (index != null && !entry.isDirectory) {
                        comicPageFile(bookId, index).outputStream().use { out ->
                            zip.copyTo(out, 64 * 1024)
                        }
                    }
                    entry = zip.nextEntry
                }
            }
            return sorted.size
        }
        // CBR via junrar: stream each page to disk in sorted order.
        val temp = File(cacheDir, "import_$bookId.cbr")
        temp.writeBytes(bytes)
        try {
            val names = com.github.junrar.Archive(temp).use { archive ->
                archive.fileHeaders
                    .filter { !it.isDirectory && isImage(it.fileName) }
                    .map { it.fileName }
            }
            val sorted = names.sortedWith(naturalOrderComparator())
            com.github.junrar.Archive(temp).use { archive ->
                val byName = archive.fileHeaders.associateBy { it.fileName }
                sorted.forEachIndexed { index, name ->
                    val header = byName[name] ?: return@forEachIndexed
                    comicPageFile(bookId, index).outputStream().use { out ->
                        archive.extractFile(header, out)
                    }
                }
            }
            return sorted.size
        } finally {
            temp.delete()
        }
    }

    private fun naturalOrderComparator(): Comparator<String> = Comparator { a, b ->
        val pa = a.split(Regex("(?<=\\D)(?=\\d)|(?<=\\d)(?=\\D)"))
        val pb = b.split(Regex("(?<=\\D)(?=\\d)|(?<=\\d)(?=\\D)"))
        var result = 0
        for (i in 0 until minOf(pa.size, pb.size)) {
            val x = pa[i]; val y = pb[i]
            result = if (x.all { it.isDigit() } && y.all { it.isDigit() }) {
                x.toLongOrNull()?.compareTo(y.toLongOrNull() ?: 0L) ?: x.compareTo(y)
            } else x.lowercase().compareTo(y.lowercase())
            if (result != 0) break
        }
        if (result != 0) result else pa.size.compareTo(pb.size)
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        enableEdgeToEdge()
        // Prefer the highest refresh rate the panel offers (120/144Hz tablets).
        runCatching {
            val display = if (android.os.Build.VERSION.SDK_INT >= 30) display else @Suppress("DEPRECATION") windowManager.defaultDisplay
            val current = display?.mode
            val best = display?.supportedModes
                ?.filter { current == null ||
                    (it.physicalWidth == current.physicalWidth &&
                        it.physicalHeight == current.physicalHeight) }
                ?.maxByOrNull { it.refreshRate }
            if (best != null) {
                val attrs = window.attributes
                attrs.preferredDisplayModeId = best.modeId
                window.attributes = attrs
            }
        }
        val db = ReaderDatabase.getInstance(applicationContext)
        val dao = db.readerDao()
        val repository = BookRepository(dao, filesDir)
        pdfEngine = AndroidPdfDocumentEngine(applicationContext)
        val layoutAnalyzer = NativeLayoutAnalyzer()
        val editablePdfBuilder = EditablePdfBuilder(applicationContext)
        val ocrEngine = MlKitChineseOcrEngine()

        setContent {
            // Apple HIG theme: system tint, grouped background, label hierarchy,
            // HIG type scale and continuous-corner shapes. Dark mode follows the system.
            val darkTheme = isSystemInDarkTheme()
            val palette = applePalette(darkTheme)
            val colorScheme = if (darkTheme) {
                darkColorScheme(
                    primary = palette.tint,
                    background = palette.groupedBackground,
                    surface = palette.card,
                    onBackground = palette.label,
                    onSurface = palette.label,
                    onSurfaceVariant = palette.secondaryLabel,
                    outline = palette.separator,
                    surfaceVariant = palette.fill
                )
            } else {
                lightColorScheme(
                    primary = palette.tint,
                    background = palette.groupedBackground,
                    surface = palette.card,
                    onBackground = palette.label,
                    onSurface = palette.label,
                    onSurfaceVariant = palette.secondaryLabel,
                    outline = palette.separator,
                    surfaceVariant = palette.fill
                )
            }
            MaterialTheme(
                colorScheme = colorScheme,
                typography = Typography(
                    displayLarge = AppleType.largeTitle,
                    headlineLarge = AppleType.title1,
                    headlineMedium = AppleType.title2,
                    headlineSmall = AppleType.title3,
                    titleMedium = AppleType.headline,
                    bodyLarge = AppleType.body,
                    bodyMedium = AppleType.callout,
                    bodySmall = AppleType.subheadline,
                    labelMedium = AppleType.footnote,
                    labelSmall = AppleType.caption
                ),
                shapes = Shapes(
                    extraSmall = RoundedCornerShape(8.dp),
                    small = RoundedCornerShape(10.dp),
                    medium = RoundedCornerShape(16.dp),
                    large = RoundedCornerShape(20.dp),
                    extraLarge = RoundedCornerShape(28.dp)
                )
            ) {
                val navController = rememberNavController()
                val libraryViewModel = remember { LibraryViewModel(dao, repository) }
                val readerViewModel = remember { ReaderViewModel(repository) }
                val books by libraryViewModel.books.collectAsState()
                val stats by dao.observeStats().collectAsState(initial = emptyList())
                var wifiAddress by remember { mutableStateOf<String?>(null) }
                val appPrefs = remember {
                    getSharedPreferences("reader_prefs", android.content.Context.MODE_PRIVATE)
                }
                val scope = rememberCoroutineScope()
                var activeBook by remember { mutableStateOf<BookEntity?>(null) }

                NavHost(
                    navController = navController,
                    startDestination = "library",
                    // HIG push/pop: the new screen slides in over the old one
                    // with a spring, the old screen recedes slightly.
                    enterTransition = {
                        slideInHorizontally(spring(dampingRatio = 0.92f, stiffness = 380f)) { it / 3 } + fadeIn()
                    },
                    exitTransition = {
                        slideOutHorizontally(spring(dampingRatio = 0.92f, stiffness = 380f)) { -it / 5 } + fadeOut()
                    },
                    popEnterTransition = {
                        slideInHorizontally(spring(dampingRatio = 0.92f, stiffness = 380f)) { -it / 5 } + fadeIn()
                    },
                    popExitTransition = {
                        slideOutHorizontally(spring(dampingRatio = 0.92f, stiffness = 380f)) { it / 3 } + fadeOut()
                    }
                ) {
                    composable("library") {
                        LibraryScreen(
                            books = books,
                            onImportPdf = { uri ->
                                scope.launch {
                                    runCatching { contentResolver.takePersistableUriPermission(uri, Intent.FLAG_GRANT_READ_URI_PERMISSION) }
                                    val fileName = queryDisplayName(uri) ?: "未命名书籍"
                                    val format = EbookParsers.formatOf(fileName)
                                    if (format == null) {
                                        Toast.makeText(this@MainActivity, "不支持这个格式，支持 PDF、EPUB、TXT、MOBI、AZW3、FB2、DOCX、CBZ 等", Toast.LENGTH_LONG).show()
                                        return@launch
                                    }
                                    runCatching {
                                        withContext(Dispatchers.IO) {
                                            val bookId = UUID.randomUUID().toString()
                                            when {
                                                format == "PDF" -> {
                                                    val pageCount = pdfPageCount(uri)
                                                    val size = contentResolver.openAssetFileDescriptor(uri, "r")
                                                        ?.use { it.length } ?: -1L
                                                    dao.upsertBook(BookEntity(bookId, fileName.substringBeforeLast('.'), uri.toString(), null, size, pageCount, format = "PDF"))
                                                }
                                                format in EbookParsers.COMIC_FORMATS -> {
                                                    val bytes = readUriBytes(uri)
                                                    val pages = extractComicPages(bookId, format, bytes)
                                                    require(pages > 0) { "漫画包里没有图片" }
                                                    saveCoverCache(bookId, comicPageFile(bookId, 0))
                                                    dao.upsertBook(BookEntity(bookId, fileName.substringBeforeLast('.'), uri.toString(), null, bytes.size.toLong(), pages, format = format))
                                                }
                                                else -> {
                                                    val bytes = readUriBytes(uri)
                                                    val parsed = EbookParsers.parse(format, bytes)
                                                    require(parsed.paragraphs.isNotEmpty()) { "没有解析到文字内容" }
                                                    val cleaned = SmartTypesetter.cleanParagraphs(parsed.paragraphs)
                                                    parsed.coverBytes?.let { saveCoverCache(bookId, it) }
                                                    if (parsed.images.isNotEmpty()) {
                                                        val dir = File(filesDir, "book_images/$bookId").apply { mkdirs() }
                                                        for ((name, data) in parsed.images) File(dir, name).writeBytes(data)
                                                    }
                                                    dao.upsertBook(
                                                        BookEntity(
                                                            bookId,
                                                            parsed.title?.takeIf { it.isNotBlank() } ?: fileName.substringBeforeLast('.'),
                                                            uri.toString(), null, bytes.size.toLong(),
                                                            parsed.chapterCount.coerceAtLeast(1),
                                                            readingMode = ReadingMode.EDITABLE_REFLOW.name,
                                                            format = format
                                                        )
                                                    )
                                                    dao.replaceReflowCache(bookId, "EDITABLE_V2", encodeCachedParagraphs(bookId, cleaned))
                                                }
                                            }
                                        }
                                    }.onFailure {
                                        Toast.makeText(this@MainActivity, "导入失败：${it.message ?: "文件无法解析"}", Toast.LENGTH_LONG).show()
                                    }
                                }
                            },
                            onOpenBook = { book -> activeBook = book; navController.navigate("reader/${book.id}") },
                            onToggleFavorite = { book -> libraryViewModel.toggleFavorite(book) },
                            onRenameBook = { book, name -> libraryViewModel.rename(book, name) },
                            onSetCustomCover = { book, uri ->
                                scope.launch {
                                    runCatching {
                                        withContext(Dispatchers.IO) {
                                            val dir = File(filesDir, "custom_covers").apply { mkdirs() }
                                            val bytes = readUriBytes(uri)
                                            File(dir, "${book.id}.jpg").writeBytes(bytes)
                                        }
                                    }.onFailure {
                                        Toast.makeText(this@MainActivity, "封面设置失败，请选一张图片", Toast.LENGTH_SHORT).show()
                                    }
                                }
                            },
                            onResetCover = { book ->
                                scope.launch {
                                    withContext(Dispatchers.IO) {
                                        File(filesDir, "custom_covers/${book.id}.jpg").delete()
                                    }
                                }
                            },
                            stats = stats,
                            onBatchImport = { uris ->
                                scope.launch {
                                    var ok = 0
                                    for (uri in uris) {
                                        runCatching {
                                            contentResolver.takePersistableUriPermission(
                                                uri, Intent.FLAG_GRANT_READ_URI_PERMISSION
                                            )
                                        }
                                        if (importUri(dao, pdfEngine, uri)) ok++
                                    }
                                    Toast.makeText(
                                        this@MainActivity,
                                        "批量导入完成：成功 $ok / ${uris.size} 本",
                                        Toast.LENGTH_LONG
                                    ).show()
                                }
                            },
                            onDeleteBook = { book ->
                                scope.launch {
                                    withContext(Dispatchers.IO) {
                                        repository.deleteBook(book)
                                        File(cacheDir, "book_covers/${book.id}.jpg").delete()
                                        File(filesDir, "comics/${book.id}").deleteRecursively()
                                    }
                                }
                            },
                            onSetCollection = { book, name -> libraryViewModel.setCollection(book, name) },
                            onBackupExport = {
                                scope.launch {
                                    runCatching {
                                        val json = withContext(Dispatchers.IO) {
                                            buildBackupJson(dao, books)
                                        }
                                        val ok = withContext(Dispatchers.IO) {
                                            writeToDownloads(
                                                "PadReaderPro-backup.json",
                                                "application/json",
                                                json.toByteArray(Charsets.UTF_8)
                                            )
                                        }
                                        require(ok) { "写入下载目录失败" }
                                        Toast.makeText(
                                            this@MainActivity,
                                            "备份已保存到下载文件夹：PadReaderPro-backup.json",
                                            Toast.LENGTH_LONG
                                        ).show()
                                    }.onFailure {
                                        Toast.makeText(this@MainActivity, "备份失败：${it.message}", Toast.LENGTH_LONG).show()
                                    }
                                }
                            },
                            onBackupImport = { uri ->
                                scope.launch {
                                    runCatching {
                                        val json = withContext(Dispatchers.IO) {
                                            String(readUriBytes(uri), Charsets.UTF_8)
                                        }
                                        val count = withContext(Dispatchers.IO) {
                                            restoreBackupJson(dao, books, json)
                                        }
                                        Toast.makeText(
                                            this@MainActivity,
                                            "备份恢复完成，恢复 $count 条划线/生词",
                                            Toast.LENGTH_LONG
                                        ).show()
                                    }.onFailure {
                                        Toast.makeText(this@MainActivity, "恢复失败：${it.message}", Toast.LENGTH_LONG).show()
                                    }
                                }
                            },
                            wifiAddress = wifiAddress,
                            onStartWifi = {
                                scope.launch {
                                    wifiAddress = withContext(Dispatchers.IO) {
                                        wifiServer?.stop()
                                        val server = WifiTransferServer(cacheDir) { fileName, file ->
                                            scope.launch {
                                                val bytes = withContext(Dispatchers.IO) {
                                                    file.readBytes().also { file.delete() }
                                                }
                                                val ok = importBytes(dao, fileName, bytes)
                                                withContext(Dispatchers.Main) {
                                                    Toast.makeText(
                                                        this@MainActivity,
                                                        if (ok) "已接收《$fileName》" else "《$fileName》导入失败",
                                                        Toast.LENGTH_SHORT
                                                    ).show()
                                                }
                                            }
                                        }
                                        wifiServer = server
                                        server.start()
                                    }
                                }
                            },
                            onStopWifi = {
                                wifiServer?.stop()
                                wifiAddress = null
                            },
                        )
                    }
                    composable("reader/{bookId}") { backStackEntry ->
                        val routeBookId = backStackEntry.arguments?.getString("bookId")
                        val book = books.firstOrNull { it.id == routeBookId } ?: activeBook
                        if (book != null) {
                            var currentPage by remember(book.id) { mutableIntStateOf(book.currentPage) }
                            // Lifted from ReaderScreen so bitmap rendering uses
                            // exactly the layout the reader will show; the old
                            // split state could leave a forced spread blank.
                            var dualPageOverride by remember(book.id) {
                                val prefs = getSharedPreferences(
                                    "reader_prefs", MODE_PRIVATE
                                )
                                mutableStateOf<Boolean?>(
                                    if (prefs.contains("dual_page")) {
                                        prefs.getBoolean("dual_page", false)
                                    } else null
                                )
                            }
                            val isReflowOnly = book.format in EbookParsers.TEXT_FORMATS
                            var mode by remember(book.id) {
                                mutableStateOf(
                                    if (isReflowOnly) ReadingMode.EDITABLE_REFLOW
                                    else runCatching { ReadingMode.valueOf(book.readingMode) }.getOrDefault(ReadingMode.ORIGINAL)
                                )
                            }
                            val readerPrefs = remember {
                                getSharedPreferences("reader_prefs", MODE_PRIVATE)
                            }
                            var preset by remember {
                                mutableStateOf(
                                    runCatching {
                                        BackgroundPreset.valueOf(
                                            readerPrefs.getString("preset", "") ?: ""
                                        )
                                    }.getOrDefault(BackgroundPreset.WARM_PAPER)
                                )
                            }
                            var pageTurnMode by remember {
                                mutableStateOf(
                                    runCatching {
                                        PageTurnMode.valueOf(
                                            readerPrefs.getString("page_turn", "") ?: ""
                                        )
                                    }.getOrDefault(PageTurnMode.FADE)
                                )
                            }
                            LaunchedEffect(preset, pageTurnMode) {
                                readerPrefs.edit()
                                    .putString("preset", preset.name)
                                    .putString("page_turn", pageTurnMode.name)
                                    .apply()
                            }
                            val smallestWidthDp = resources.configuration.smallestScreenWidthDp
                            var typography by remember {
                                mutableStateOf(
                                    runCatching {
                                        val saved = readerPrefs.getString("typography", null)
                                        if (saved.isNullOrBlank()) null else {
                                            val o = JSONObject(saved)
                                            ReflowTypographyConfig(
                                                fontSizeSp = o.optDouble("fontSizeSp", 19.0).toFloat(),
                                                fontFamily = runCatching {
                                                    com.padreader.core.reflow.ReaderFontFamily
                                                        .valueOf(o.optString("fontFamily"))
                                                }.getOrDefault(
                                                    com.padreader.core.reflow.ReaderFontFamily.MISANS
                                                ),
                                                lineHeightMultiplier = o.optDouble("lineHeight", 1.65).toFloat(),
                                                paragraphSpacingDp = o.optDouble("paraSpacing", 14.0).toFloat(),
                                                horizontalMarginDp = o.optDouble("hMargin", 44.0).toFloat(),
                                                verticalMarginDp = o.optDouble("vMargin", 28.0).toFloat(),
                                                continuousScroll = o.optBoolean("continuous"),
                                                bilingualInterleave = o.optBoolean("bilingual", true),
                                                smartTypesetting = o.optBoolean("smart", true),
                                                firstLineIndent = o.optBoolean("indent", true),
                                                verticalPageTurn = o.optBoolean("verticalTurn"),
                                                customBackgroundArgb = o.optLong("customBg"),
                                                textColorArgb = o.optLong("textColor"),
                                                textAlign = runCatching {
                                                    com.padreader.core.reflow.ReaderTextAlign
                                                        .valueOf(o.optString("align"))
                                                }.getOrDefault(
                                                    com.padreader.core.reflow.ReaderTextAlign.JUSTIFY
                                                ),
                                                fontWeight = runCatching {
                                                    com.padreader.core.reflow.ReaderFontWeight
                                                        .valueOf(o.optString("weight"))
                                                }.getOrDefault(
                                                    com.padreader.core.reflow.ReaderFontWeight.NORMAL
                                                )
                                            )
                                        }
                                    }.getOrNull() ?: when {
                                        smallestWidthDp >= 800 -> ReflowTypographyConfig(
                                            fontSizeSp = 20f, horizontalMarginDp = 52f,
                                            verticalMarginDp = 32f
                                        )
                                        smallestWidthDp >= 600 -> ReflowTypographyConfig(
                                            fontSizeSp = 19f, horizontalMarginDp = 44f
                                        )
                                        else -> ReflowTypographyConfig(
                                            fontSizeSp = 17f, horizontalMarginDp = 24f,
                                            verticalMarginDp = 20f
                                        )
                                    }
                                )
                            }
                            LaunchedEffect(typography) {
                                val o = JSONObject().apply {
                                    put("fontSizeSp", typography.fontSizeSp.toDouble())
                                    put("fontFamily", typography.fontFamily.name)
                                    put("lineHeight", typography.lineHeightMultiplier.toDouble())
                                    put("paraSpacing", typography.paragraphSpacingDp.toDouble())
                                    put("hMargin", typography.horizontalMarginDp.toDouble())
                                    put("vMargin", typography.verticalMarginDp.toDouble())
                                    put("continuous", typography.continuousScroll)
                                    put("bilingual", typography.bilingualInterleave)
                                    put("smart", typography.smartTypesetting)
                                    put("indent", typography.firstLineIndent)
                                    put("verticalTurn", typography.verticalPageTurn)
                                    put("customBg", typography.customBackgroundArgb)
                                    put("textColor", typography.textColorArgb)
                                    put("align", typography.textAlign.name)
                                    put("weight", typography.fontWeight.name)
                                }
                                readerPrefs.edit().putString("typography", o.toString()).apply()
                            }
                            var stylusEnabled by remember { mutableStateOf(true) }
                            var editableParagraphs by remember(book.id) { mutableStateOf<List<EditableParagraph>>(emptyList()) }
                            var isConverting by remember { mutableStateOf(false) }
                            var convertProgressText by remember { mutableStateOf("") }
                            var convertJob by remember { mutableStateOf<kotlinx.coroutines.Job?>(null) }
                            // Leaving the reader cancels conversion: the PDF
                            // engine is shared, so a lingering job could
                            // extract the next book into this book's cache.
                            DisposableEffect(book.id) {
                                onDispose { convertJob?.cancel() }
                            }
                            var strokeSaveJob by remember { mutableStateOf<kotlinx.coroutines.Job?>(null) }
                            val bookmarks by dao.observeBookmarks(book.id).collectAsState(initial = emptyList())
                            val highlights by dao.observeHighlights(book.id).collectAsState(initial = emptyList())
                            val vocab by dao.observeVocab().collectAsState(initial = emptyList())
                            val annotation by dao.observeAnnotation(book.id, currentPage)
                                .collectAsState(initial = null)
                            var localStrokes by remember(book.id, currentPage) {
                                mutableStateOf<List<InkStroke>>(emptyList())
                            }
                            LaunchedEffect(annotation?.strokesJson) {
                                localStrokes = decodeStrokes(annotation?.strokesJson)
                            }
                            var keepScreenOn by remember {
                                mutableStateOf(appPrefs.getBoolean("keep_screen_on", false))
                            }
                            var volumeKeys by remember {
                                mutableStateOf(appPrefs.getBoolean("volume_keys", false))
                            }
                            // Reading time tracking for statistics.
                            LaunchedEffect(book.id) {
                                while (true) {
                                    kotlinx.coroutines.delay(30_000)
                                    if (!lifecycle.currentState.isAtLeast(
                                            androidx.lifecycle.Lifecycle.State.RESUMED
                                        )
                                    ) continue
                                    val date = java.time.LocalDate.now().toString()
                                    dao.addReadingSeconds(date, book.id, 30)
                                }
                            }
                            var turnSignal by remember { mutableStateOf(0) }
                            var turnForward by remember { mutableStateOf(true) }
                            DisposableEffect(book.id, volumeKeys) {
                                volumeKeysTurnPage = volumeKeys
                                onVolumePageTurn = { forward ->
                                    turnForward = forward
                                    turnSignal++
                                }
                                onDispose { onVolumePageTurn = null }
                            }
                            val fontPrefs = remember { getSharedPreferences("reader_prefs", android.content.Context.MODE_PRIVATE) }
                            var customFontPath by remember {
                                mutableStateOf(
                                    fontPrefs.getString("custom_font_path", null)
                                        ?.takeIf { File(it).exists() }
                                        ?: File(filesDir, "custom_font")
                                            .takeIf { it.exists() }?.absolutePath
                                )
                            }
                            var customFontName by remember {
                                mutableStateOf(fontPrefs.getString("custom_font_name", null))
                            }
                            var readerError by remember { mutableStateOf<String?>(null) }
                            var pageImageRects by remember {
                                mutableStateOf<List<android.graphics.RectF>>(emptyList())
                            }
                            var leftBmp by remember { mutableStateOf<android.graphics.Bitmap?>(null) }
                            var rightBmp by remember { mutableStateOf<android.graphics.Bitmap?>(null) }

                            // 启动时自动加载已缓存的全书可编辑段落
                            LaunchedEffect(book.id) {
                                runCatching {
                                    withContext(Dispatchers.IO) {
                                        val cached = dao.getAllReflowCache(book.id, "EDITABLE_V2")
                                        if (cached.isNotEmpty()) decodeCachedParagraphs(cached)
                                        else emptyList()
                                    }
                                }.onSuccess { if (it.isNotEmpty()) editableParagraphs = it }
                                    .onFailure {
                                        if (it is kotlinx.coroutines.CancellationException) throw it
                                        readerError = "缓存读取失败：${it.message}"
                                    }
                            }

                            DisposableEffect(book.id, book.totalPages, stylusEnabled) {
                                stylusController = StylusPageController(
                                    configProvider = { StylusMappingConfig(enabled = stylusEnabled) },
                                    onPrevPage = { turnForward = false; turnSignal++ },
                                    onNextPage = { turnForward = true; turnSignal++ }
                                )
                                onDispose { stylusController = null }
                            }

                            LaunchedEffect(book.id, currentPage, preset, typography.textColorArgb, dualPageOverride, mode, isInPipState.value) {
                              runCatching {
                                val isSpread = (dualPageOverride ?: (
                                    resources.configuration.orientation ==
                                        android.content.res.Configuration.ORIENTATION_LANDSCAPE
                                    )) &&
                                    resources.configuration.screenWidthDp >= 700 &&
                                    !isInPipState.value
                                // Reflow needs no page bitmap; rendering one
                                // anyway wasted memory and the render lock.
                                val needsBitmap = mode != ReadingMode.EDITABLE_REFLOW
                                // Render the spread the reader displays
                                // (even pairing), not currentPage+1 guess.
                                val leftPage = if (isSpread) {
                                    currentPage.coerceIn(0, (book.totalPages - 1).coerceAtLeast(0)) / 2 * 2
                                } else currentPage
                                val rightPage = leftPage + 1
                                when {
                                    !needsBitmap -> {
                                        leftBmp = null; rightBmp = null
                                        pageImageRects = emptyList()
                                    }
                                    book.format == "PDF" -> {
                                        pdfEngine.open(Uri.parse(book.uriString))
                                        val metrics = resources.displayMetrics
                                        val pageSize = pdfEngine.getPageSize(leftPage)
                                        val aspect = if (pageSize.width > 0) {
                                            pageSize.height / pageSize.width
                                        } else 1.36f
                                        // Render at the size actually displayed:
                                        // a spread page is ~half the window, not
                                        // the full window (old code rendered both
                                        // pages full-width: ~65MB of bitmaps).
                                        val displayW = if (isSpread) {
                                            metrics.widthPixels / 2
                                        } else metrics.widthPixels
                                        val renderW = displayW.coerceIn(900, 1800)
                                        val renderH = (renderW * aspect).toInt()
                                            .coerceIn(400, 2600)
                                        leftBmp = pdfEngine.renderPage(leftPage, renderW, renderH)
                                        rightBmp = if (isSpread && rightPage < book.totalPages) {
                                            val nextSize = pdfEngine.getPageSize(rightPage)
                                            val nextAspect = if (nextSize.width > 0) {
                                                nextSize.height / nextSize.width
                                            } else aspect
                                            pdfEngine.renderPage(
                                                rightPage, renderW,
                                                (renderW * nextAspect).toInt().coerceIn(400, 2600)
                                            )
                                        } else null
                                        pageImageRects = if (preset.shaderMode == 0 &&
                                            typography.textColorArgb == 0L
                                        ) emptyList() else runCatching {
                                            val rects = pdfEngine.extractImageRects(leftPage)
                                            rects.map { r ->
                                                android.graphics.RectF(
                                                    r.left / pageSize.width,
                                                    r.top / pageSize.height,
                                                    r.right / pageSize.width,
                                                    r.bottom / pageSize.height
                                                )
                                            }
                                        }.getOrDefault(emptyList())
                                        readerError = null
                                    }
                                    book.format in EbookParsers.COMIC_FORMATS -> {
                                        // Sampled decode: a full-size scan page
                                        // can be ~96MB; display needs far less.
                                        leftBmp = withContext(Dispatchers.IO) {
                                            decodeSampledBitmap(comicPageFile(book.id, leftPage))
                                        }
                                        rightBmp = if (isSpread && rightPage < book.totalPages) {
                                            withContext(Dispatchers.IO) {
                                                decodeSampledBitmap(comicPageFile(book.id, rightPage))
                                            }
                                        } else null
                                    }
                                    else -> { leftBmp = null; rightBmp = null }
                                }
                                readerViewModel.saveProgress(book.id, currentPage, mode.name)
                              }.onFailure {
                                if (it is kotlinx.coroutines.CancellationException) throw it
                                readerError = "打开失败：${it.message ?: "文件可能已被移动或删除"}"
                              }
                            }
                            if (readerError != null) {
                                androidx.compose.material3.AlertDialog(
                                    onDismissRequest = { readerError = null },
                                    title = { androidx.compose.material3.Text("无法打开这本书") },
                                    text = { androidx.compose.material3.Text(readerError ?: "") },
                                    confirmButton = {
                                        androidx.compose.material3.TextButton(
                                            onClick = { readerError = null; navController.popBackStack() }
                                        ) { androidx.compose.material3.Text("返回书架") }
                                    },
                                    dismissButton = {
                                        androidx.compose.material3.TextButton(
                                            onClick = { readerError = null }
                                        ) { androidx.compose.material3.Text("继续尝试") }
                                    }
                                )
                            }

                            ReaderScreen(
                                bookTitle = book.title,
                                totalPages = book.totalPages,
                                currentPage = currentPage,
                                readingMode = mode,
                                backgroundPreset = preset,
                                pageTurnMode = pageTurnMode,
                                typography = typography,
                                editableParagraphs = editableParagraphs,
                                bookmarks = bookmarks,
                                isConverting = isConverting,
                                convertProgressText = convertProgressText,
                                stylusEnabled = stylusEnabled,
                                customFontPath = customFontPath,
                                customFontName = customFontName,
                                leftBitmap = leftBmp,
                                rightBitmap = rightBmp,
                                onPageChange = { currentPage = it },
                                turnSignal = turnSignal,
                                turnForward = turnForward,
                                initialLocatorId = book.locatorParagraphId,
                                onLocatorChange = { paragraphId, page ->
                                    readerViewModel.saveLocator(book.id, paragraphId, page)
                                },
                                pageImageRects = pageImageRects,
                                onRequestHighRes = { scale ->
                                    if (book.format == "PDF") {
                                        scope.launch {
                                            runCatching {
                                                val pageSize = pdfEngine.getPageSize(currentPage)
                                                val aspect = if (pageSize.width > 0) {
                                                    pageSize.height / pageSize.width
                                                } else 1.36f
                                                val baseW = resources.displayMetrics.widthPixels
                                                var renderW = (baseW * scale).toInt()
                                                    .coerceIn(1400, 3000)
                                                // Cap total pixels (~8MP = 32MB) and
                                                // keep aspect instead of clamping
                                                // width/height independently.
                                                val maxPixels = 8_000_000.0
                                                if (renderW.toDouble() * renderW * aspect > maxPixels) {
                                                    renderW = kotlin.math.sqrt(maxPixels / aspect)
                                                        .toInt().coerceAtLeast(800)
                                                }
                                                leftBmp = pdfEngine.renderPage(
                                                    currentPage, renderW,
                                                    (renderW * aspect).toInt().coerceAtLeast(400)
                                                )
                                            }
                                        }
                                    }
                                },
                                onModeChange = { mode = it },
                                onBackgroundChange = { preset = it },
                                onPageTurnModeChange = { pageTurnMode = it },
                                onTypographyChange = { typography = it },
                                onStylusToggle = { stylusEnabled = it },
                                onConvertToEditablePdf = {
                                    if (isReflowOnly && !isConverting) {
                                        convertJob = scope.launch {
                                            isConverting = true
                                            convertProgressText = "正在重新解析全书..."
                                            runCatching {
                                                withContext(Dispatchers.IO) {
                                                    val bytes = readUriBytes(Uri.parse(book.uriString))
                                                    val parsed = EbookParsers.parse(book.format, bytes)
                                                    SmartTypesetter.cleanParagraphs(parsed.paragraphs)
                                                }
                                            }.onSuccess { cleaned ->
                                                dao.replaceReflowCache(book.id, "EDITABLE_V2", encodeCachedParagraphs(book.id, cleaned))
                                                editableParagraphs = cleaned
                                                Toast.makeText(this@MainActivity, "已重新解析全书", Toast.LENGTH_SHORT).show()
                                            }.onFailure {
                                                Toast.makeText(this@MainActivity, "解析失败：${it.message}", Toast.LENGTH_LONG).show()
                                            }
                                            isConverting = false
                                        }
                                    } else if (!isConverting) {
                                        // Whole-book layout/OCR/image work must
                                        // not run on Main (old code froze the
                                        // reader for the entire conversion).
                                        convertJob = scope.launch(Dispatchers.Default) {
                                          try {
                                            withContext(Dispatchers.Main) { isConverting = true }
                                            val allParagraphs = mutableListOf<EditableParagraph>()
                                            // 一次完整解析整本书（0 .. totalPages - 1）
                                            // Strictly in original PDF order: page 1 to
                                            // the last page, so reflow never scrambles
                                            // the book.
                                            val pageOrder = 0 until book.totalPages
                                            var failedPages = 0
                                            for (p in pageOrder) {
                                              try {
                                                kotlinx.coroutines.currentCoroutineContext().let { ctx -> if (!ctx[kotlinx.coroutines.Job]!!.isActive) throw kotlinx.coroutines.CancellationException() }
                                                if (p % 5 == 0 || p == book.totalPages - 1) {
                                                    withContext(Dispatchers.Main) {
                                                        convertProgressText =
                                                            "正在整书识别第 ${p + 1} / ${book.totalPages} 页..."
                                                    }
                                                }
                                                val chars = pdfEngine.extractChars(p)
                                                val size = pdfEngine.getPageSize(p)
                                                val nativeParas = layoutAnalyzer.extractStructuredParagraphs(p, chars, size)
                                                val nativeTextLength = nativeParas.sumOf { it.text.length }
                                                if (nativeTextLength >= 120) {
                                                    allParagraphs += nativeParas
                                                } else {
                                                    // Mixed page: sparse embedded text
                                                    // (scan plus a thin text layer).
                                                    // OCR as well and keep whichever
                                                    // route recovered more text.
                                                    val pageSize = pdfEngine.getPageSize(p)
                                                    val ocrW = 1400
                                                    val ocrH = (ocrW * pageSize.height / pageSize.width)
                                                        .toInt().coerceIn(600, 2400)
                                                    val ocrBmp = pdfEngine.renderPage(p, ocrW, ocrH)
                                                    val lines = ocrEngine.recognizeLines(ocrBmp)
                                                        .filterNot { line ->
                                                            val normY = (line.boundingBox.top / ocrH.toFloat()).coerceIn(0f, 1f)
                                                            WatermarkAndHeaderFilter.isWatermarkOrBoilerplate(line.text, normY)
                                                        }
                                                    val ocrParas = mergeOcrLinesToBookParagraphs(p, lines, layoutAnalyzer)
                                                    if (ocrParas.sumOf { it.text.length } > nativeTextLength) {
                                                        allParagraphs += ocrParas
                                                    } else {
                                                        allParagraphs += nativeParas
                                                    }
                                                }
                                                // Keep embedded PDF images in reflow.
                                                val pageImages = runCatching { pdfEngine.extractImages(p) }
                                                    .getOrDefault(emptyList())
                                                val imageTops = runCatching {
                                                    pdfEngine.extractImageRects(p)
                                                        .map { it.top }
                                                        .sorted()
                                                }.getOrDefault(emptyList())
                                                if (pageImages.isNotEmpty()) {
                                                    val dir = File(filesDir, "book_images/${book.id}")
                                                        .apply { mkdirs() }
                                                    pageImages.forEachIndexed { index, data ->
                                                        val name = "pdf_p${p}_$index.jpg"
                                                        File(dir, name).writeBytes(data)
                                                        allParagraphs += EditableParagraph(
                                                            id = "pdfimg_${p}_$index",
                                                            pageIndex = p,
                                                            columnIndex = 0,
                                                            anchorY = imageTops.getOrElse(index) { size.height * 0.5f },
                                                            text = "[[IMG:$name]]"
                                                        )
                                                    }
                                                }
                                              } catch (e: kotlinx.coroutines.CancellationException) {
                                                throw e
                                              } catch (e: Exception) {
                                                failedPages++
                                              }
                                            }
                                            if (failedPages > 0) {
                                                withContext(Dispatchers.Main) {
                                                    Toast.makeText(
                                                        this@MainActivity,
                                                        "$failedPages 页识别失败，已跳过",
                                                        Toast.LENGTH_LONG
                                                    ).show()
                                                }
                                            }
                                            val cleaned = withContext(Dispatchers.IO) {
                                                SmartTypesetter.cleanParagraphs(
                                                    WatermarkAndHeaderFilter
                                                        .removeRepeatedHeadersFooters(allParagraphs),
                                                    fromPdf = true
                                                )
                                            }
                                            if (cleaned.isEmpty()) {
                                                withContext(Dispatchers.Main) {
                                                    Toast.makeText(this@MainActivity, "未检测到可识别文本", Toast.LENGTH_SHORT).show()
                                                }
                                            } else {
                                                withContext(Dispatchers.Main) {
                                                    convertProgressText = "正在重建整本可编辑 PDF..."
                                                }
                                                val res = editablePdfBuilder.buildEditablePdf(book.id, cleaned)
                                                dao.updateEditablePdfPath(book.id, res.editablePdfPath)
                                                val encoded = withContext(Dispatchers.IO) {
                                                    encodeCachedParagraphs(book.id, res.paragraphs)
                                                }
                                                dao.replaceReflowCache(book.id, "EDITABLE_V2", encoded)
                                                withContext(Dispatchers.Main) {
                                                    editableParagraphs = res.paragraphs
                                                    Toast.makeText(this@MainActivity, "全书 ${book.totalPages} 页已完成重排，可在底部切换到可编辑重排", Toast.LENGTH_LONG).show()
                                                }
                                            }
                                          } catch (e: kotlinx.coroutines.CancellationException) {
                                            throw e
                                          } catch (e: Exception) {
                                            withContext(Dispatchers.Main) {
                                                Toast.makeText(
                                                    this@MainActivity,
                                                    "整书识别失败：${e.message}",
                                                    Toast.LENGTH_LONG
                                                ).show()
                                            }
                                          } finally {
                                            withContext(
                                                kotlinx.coroutines.NonCancellable + Dispatchers.Main
                                            ) { isConverting = false }
                                          }
                                        }
                                    }
                                },
                                onCancelConvert = {
                                    convertJob?.cancel()
                                    convertJob = null
                                    isConverting = false
                                    convertProgressText = ""
                                    Toast.makeText(this@MainActivity, "已取消整书识别", Toast.LENGTH_SHORT).show()
                                },
                                onAddBookmark = {
                                    scope.launch {
                                        dao.insertBookmark(BookmarkEntity(bookId = book.id, pageIndex = currentPage, label = "第 ${currentPage + 1} 页"))
                                        Toast.makeText(this@MainActivity, "已添加书签", Toast.LENGTH_SHORT).show()
                                    }
                                },
                                onDeleteBookmark = { bookmark ->
                                    scope.launch { dao.deleteBookmark(bookmark.id) }
                                },
                                onImportFont = { uri ->
                                    scope.launch {
                                        runCatching {
                                            val displayName = contentResolver.query(
                                                uri, arrayOf(android.provider.OpenableColumns.DISPLAY_NAME), null, null, null
                                            )?.use { cursor ->
                                                if (cursor.moveToFirst()) cursor.getString(0) else null
                                            } ?: "自定义字体"
                                            val fontsDir = File(filesDir, "custom_fonts")
                                                .apply { mkdirs() }
                                            val target = File(
                                                fontsDir,
                                                sanitizeFileName(displayName)
                                            )
                                            contentResolver.openInputStream(uri)?.use { input ->
                                                target.outputStream().use { output -> input.copyTo(output) }
                                            } ?: error("无法读取字体文件")
                                            fontPrefs.edit()
                                                .putString("custom_font_name", displayName)
                                                .putString("custom_font_path", target.absolutePath)
                                                .apply()
                                            customFontPath = target.absolutePath
                                            customFontName = displayName
                                            typography = typography.copy(fontFamily = ReaderFontFamily.CUSTOM)
                                            Toast.makeText(this@MainActivity, "已导入字体：$displayName", Toast.LENGTH_SHORT).show()
                                        }.onFailure {
                                            Toast.makeText(this@MainActivity, "字体导入失败，请选 .ttf / .otf 文件", Toast.LENGTH_SHORT).show()
                                        }
                                    }
                                },
                                onBack = { navController.popBackStack() },
                                isReflowOnly = isReflowOnly,
                                highlights = highlights,
                                onAddHighlight = { text, color, note ->
                                    scope.launch {
                                        val page = editableParagraphs
                                            .firstOrNull { it.text.contains(text.take(30)) }
                                            ?.pageIndex ?: currentPage
                                        dao.insertHighlight(
                                            HighlightEntity(
                                                bookId = book.id, pageIndex = page,
                                                selectedText = text, colorArgb = color, note = note
                                            )
                                        )
                                    }
                                },
                                onDeleteHighlight = { highlight ->
                                    scope.launch { dao.deleteHighlight(highlight.id) }
                                },
                                onUpdateHighlightNote = { highlight, note ->
                                    scope.launch { dao.updateHighlightNote(highlight.id, note) }
                                },
                                pageStrokes = localStrokes,
                                onStrokesChange = { strokes ->
                                    localStrokes = strokes
                                    strokeSaveJob?.cancel()
                                    strokeSaveJob = scope.launch {
                                        kotlinx.coroutines.delay(600)
                                        dao.saveAnnotation(
                                            AnnotationEntity(book.id, currentPage, encodeStrokes(strokes))
                                        )
                                    }
                                },
                                vocab = vocab,
                                onLookupWord = { text, callback ->
                                    scope.launch {
                                        val result = withContext(Dispatchers.IO) {
                                            runCatching { DictionaryClient.lookup(text) }
                                                .getOrElse { "查询失败：${it.message}" }
                                        }
                                        callback(result)
                                    }
                                },
                                onAddVocab = { word, definition ->
                                    scope.launch {
                                        dao.insertVocab(
                                            VocabEntity(
                                                word = word, definition = definition,
                                                bookTitle = book.title
                                            )
                                        )
                                        Toast.makeText(this@MainActivity, "已加入生词本", Toast.LENGTH_SHORT).show()
                                    }
                                },
                                onDeleteVocab = { entry ->
                                    scope.launch { dao.deleteVocab(entry.id) }
                                },
                                onExportBook = { format ->
                                    scope.launch {
                                        runCatching {
                                            if (editableParagraphs.isEmpty()) {
                                                error("先完成全书重排再导出")
                                            }
                                            val bytes = withContext(Dispatchers.IO) {
                                                if (format == "EPUB") {
                                                    BookExporters.exportEpub(
                                                        book.title, editableParagraphs,
                                                        File(filesDir, "book_images/${book.id}")
                                                            .listFiles()?.associate { it.name to it.readBytes() }
                                                            ?: emptyMap()
                                                    )
                                                } else {
                                                    BookExporters.exportTxt(book.title, editableParagraphs)
                                                }
                                            }
                                            val ext = if (format == "EPUB") "epub" else "txt"
                                            val mime = if (format == "EPUB") {
                                                "application/epub+zip"
                                            } else "text/plain"
                                            val fileName = sanitizeFileName(book.title) + "." + ext
                                            val ok = withContext(Dispatchers.IO) {
                                                writeToDownloads(fileName, mime, bytes)
                                            }
                                            require(ok) { "写入下载目录失败" }
                                            Toast.makeText(
                                                this@MainActivity,
                                                "已导出到下载文件夹：$fileName",
                                                Toast.LENGTH_LONG
                                            ).show()
                                        }.onFailure {
                                            Toast.makeText(this@MainActivity, "导出失败：${it.message}", Toast.LENGTH_LONG).show()
                                        }
                                    }
                                },
                                keepScreenOn = keepScreenOn,
                                onKeepScreenOnChange = { value ->
                                    keepScreenOn = value
                                    appPrefs.edit().putBoolean("keep_screen_on", value).apply()
                                },
                                imageBaseDir = File(filesDir, "book_images/${book.id}").absolutePath,
                                isInPip = isInPipState.value,
                                onEnterPip = { enterPip() },
                                volumeKeysTurnPage = volumeKeys,
                                onVolumeKeysChange = { value ->
                                    volumeKeys = value
                                    appPrefs.edit().putBoolean("volume_keys", value).apply()
                                },
                                dualPageOverride = dualPageOverride,
                                onDualPageOverrideChange = { value ->
                                    dualPageOverride = value
                                    if (value != null) {
                                        readerPrefs.edit()
                                            .putBoolean("dual_page", value)
                                            .apply()
                                    }
                                }
                            )
                        }
                    }
                }
            }
        }
    }
}

/** Decode an image file sampled to display size (comic pages). */
private fun decodeSampledBitmap(
    file: File,
    maxWidth: Int = 1800,
    maxHeight: Int = 2600
): android.graphics.Bitmap? {
    val bounds = android.graphics.BitmapFactory.Options().apply { inJustDecodeBounds = true }
    android.graphics.BitmapFactory.decodeFile(file.absolutePath, bounds)
    if (bounds.outWidth <= 0 || bounds.outHeight <= 0) return null
    var sample = 1
    while (bounds.outWidth / (sample * 2) >= maxWidth ||
        bounds.outHeight / (sample * 2) >= maxHeight
    ) sample *= 2
    return android.graphics.BitmapFactory.decodeFile(
        file.absolutePath,
        android.graphics.BitmapFactory.Options().apply { inSampleSize = sample }
    )
}

private fun mergeOcrLinesToBookParagraphs(
    pageIndex: Int,
    lines: List<com.padreader.core.ocr.OcrLineItem>,
    analyzer: NativeLayoutAnalyzer
): List<EditableParagraph> {
    if (lines.isEmpty()) return emptyList()
    val maxLineWidth = lines.maxOfOrNull { it.boundingBox.width() }?.coerceAtLeast(1f) ?: 1000f
    val medianHeight = lines.map { it.boundingBox.height() }.sorted().let { it[it.size / 2] }.coerceAtLeast(18f)
    val result = mutableListOf<EditableParagraph>()
    val buf = StringBuilder()
    var anchorY = lines.first().boundingBox.top
    var seq = 0
    val leftEdge = lines.minOf { it.boundingBox.left }

    for (i in lines.indices) {
        val line = lines[i]
        val isHeading = analyzer.isHeadingText(line.text, line.boundingBox.height(), medianHeight, false)
        if (isHeading && buf.isNotEmpty()) {
            result.add(EditableParagraph("ocr_p${pageIndex}_${seq++}", pageIndex, 0, anchorY, buf.toString(), 0))
            buf.clear()
        }
        if (buf.isEmpty()) anchorY = line.boundingBox.top
        if (buf.isNotEmpty()) {
            val last = buf.last(); val first = line.text.first()
            if (last == '-' && first.isLetter()) { buf.deleteCharAt(buf.lastIndex); buf.append(line.text) }
            else if (last.code < 128 && first.code < 128) buf.append(' ').append(line.text)
            else buf.append(line.text)
        } else buf.append(line.text)

        val next = lines.getOrNull(i + 1)
        val endsSentence = line.text.trimEnd().lastOrNull() in listOf('.', '!', '?', '。', '！', '？', '”', '"')
        val lineIsShort = line.boundingBox.width() < maxLineWidth * 0.72f
        val nextIndented = next != null && (next.boundingBox.left - leftEdge) > medianHeight * 1.4f
        val shouldBreak = next == null || isHeading ||
            line.boundingBox.width() < maxLineWidth * 0.50f ||
            (next.boundingBox.top - line.boundingBox.bottom) > medianHeight * 0.95f ||
            (nextIndented && (lineIsShort || endsSentence))
        if (shouldBreak) {
            result.add(EditableParagraph("ocr_p${pageIndex}_${seq++}", pageIndex, 0, anchorY, buf.toString(), if (isHeading) 1 else 0))
            buf.clear()
        }
    }
    return result
}

private fun encodeCachedParagraphs(
    bookId: String,
    paragraphs: List<EditableParagraph>
): List<ReflowCacheEntity> {
    // Chunk rows to ~180KB so a chapter-less book never exceeds the
    // Android CursorWindow limit when read back.
    val result = mutableListOf<ReflowCacheEntity>()
    for ((pageIdx, list) in paragraphs.groupBy { it.pageIndex }) {
        var chunkIndex = 0
        var arr = JSONArray()
        var approxSize = 2
        fun flush() {
            if (arr.length() == 0) return
            result.add(
                ReflowCacheEntity(
                    bookId = bookId, pageIndex = pageIdx, chunkIndex = chunkIndex++,
                    mode = "EDITABLE_V2", blocksJson = arr.toString(), confidence = 1f
                )
            )
            arr = JSONArray()
            approxSize = 2
        }
        for (para in list) {
            val obj = JSONObject().apply {
                put("id", para.id); put("col", para.columnIndex)
                put("y", para.anchorY.toDouble())
                put("text", para.text); put("h", para.headingLevel)
            }
            val objSize = obj.toString().length + 1
            if (approxSize + objSize > 180_000 && arr.length() > 0) flush()
            arr.put(obj)
            approxSize += objSize
        }
        flush()
    }
    return result
}

private fun decodeCachedParagraphs(caches: List<ReflowCacheEntity>): List<EditableParagraph> =
    caches.sortedWith(compareBy({ it.pageIndex }, { it.chunkIndex })).flatMap { c ->
        val arr = JSONArray(c.blocksJson)
        (0 until arr.length()).map { idx ->
            val obj = arr.getJSONObject(idx)
            EditableParagraph(
                id = obj.getString("id"),
                pageIndex = c.pageIndex,
                columnIndex = obj.getInt("col"),
                anchorY = obj.getDouble("y").toFloat(),
                text = obj.getString("text"),
                headingLevel = obj.getInt("h")
            )
        }
    }
