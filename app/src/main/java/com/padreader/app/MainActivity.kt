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

    override fun dispatchKeyEvent(event: KeyEvent): Boolean {
        if (stylusController?.handleKeyEvent(event) == true) return true
        if (event.action == KeyEvent.ACTION_DOWN && onVolumePageTurn != null) {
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

    override fun onDestroy() {
        wifiServer?.stop()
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
                        val meta = pdfEngine.open(uri)
                        dao.upsertBook(
                            BookEntity(
                                bookId, meta.title, uri.toString(), null,
                                meta.fileSizeBytes, meta.pageCount, format = "PDF"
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
        if (format == "PDF") return false
        return runCatching {
            withContext(Dispatchers.IO) {
                val bookId = UUID.randomUUID().toString()
                // Persist the uploaded file so the book survives restarts.
                val dir = File(filesDir, "imports").apply { mkdirs() }
                val file = File(dir, "${bookId}_$fileName")
                file.writeBytes(bytes)
                if (format in EbookParsers.COMIC_FORMATS) {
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
        dao.saveReflowCacheBatch(encodeCachedParagraphs(bookId, cleaned))
    }

    private suspend fun buildBackupJson(
        dao: com.padreader.core.database.ReaderDao,
        books: List<BookEntity>
    ): String {
        val root = JSONObject()
        root.put("app", "PadReaderPro")
        root.put("version", 1)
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
        val highlightArr = JSONArray()
        for (h in dao.allHighlights()) {
            highlightArr.put(JSONObject().apply {
                put("bookTitle", titleById[h.bookId] ?: "")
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
        return root.toString(2)
    }

    private suspend fun restoreBackupJson(
        dao: com.padreader.core.database.ReaderDao,
        books: List<BookEntity>,
        json: String
    ): Int {
        val root = JSONObject(json)
        var count = 0
        val byTitle = books.associateBy { it.title }
        val highlights = root.optJSONArray("highlights") ?: JSONArray()
        for (i in 0 until highlights.length()) {
            val h = highlights.getJSONObject(i)
            val book = byTitle[h.optString("bookTitle")] ?: continue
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
            val book = byTitle[b.optString("title")] ?: continue
            val collection = b.optString("collection")
            if (collection.isNotBlank()) dao.updateCollection(book.id, collection)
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

    /** Extract CBZ/CBR image pages in reading order; returns page count. */
    private fun extractComicPages(bookId: String, format: String, bytes: ByteArray): Int {
        val imageExt = setOf("jpg", "jpeg", "png", "webp", "gif", "bmp")
        val images = mutableListOf<Pair<String, ByteArray>>()
        if (format == "CBZ") {
            java.util.zip.ZipInputStream(java.io.ByteArrayInputStream(bytes)).use { zip ->
                var entry = zip.nextEntry
                while (entry != null) {
                    if (!entry.isDirectory && entry.name.substringAfterLast('.', "").lowercase() in imageExt &&
                        !entry.name.contains("__MACOSX")
                    ) {
                        images.add(entry.name to zip.readBytes())
                    }
                    entry = zip.nextEntry
                }
            }
        } else { // CBR via junrar
            val temp = File(cacheDir, "import_$bookId.cbr")
            temp.writeBytes(bytes)
            try {
                com.github.junrar.Archive(temp).use { archive ->
                    for (header in archive.fileHeaders) {
                        val name = header.fileName
                        if (!header.isDirectory && name.substringAfterLast('.', "").lowercase() in imageExt) {
                            val out = java.io.ByteArrayOutputStream()
                            archive.extractFile(header, out)
                            images.add(name to out.toByteArray())
                        }
                    }
                }
            } finally {
                temp.delete()
            }
        }
        val sorted = images.sortedWith(compareBy(naturalOrderComparator()) { it.first })
        sorted.forEachIndexed { index, (_, data) -> comicPageFile(bookId, index).writeBytes(data) }
        return sorted.size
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
            val best = display?.supportedModes?.maxByOrNull { it.refreshRate }
            if (best != null) {
                val attrs = window.attributes
                attrs.preferredDisplayModeId = best.modeId
                window.attributes = attrs
            }
        }
        val db = ReaderDatabase.getInstance(applicationContext)
        val dao = db.readerDao()
        val pdfEngine = AndroidPdfDocumentEngine(applicationContext)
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
                val books by dao.observeAllBooks().collectAsState(initial = emptyList())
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
                                                    val meta = pdfEngine.open(uri)
                                                    dao.upsertBook(BookEntity(bookId, meta.title, uri.toString(), null, meta.fileSizeBytes, meta.pageCount, format = "PDF"))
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
                                                    dao.saveReflowCacheBatch(encodeCachedParagraphs(bookId, cleaned))
                                                }
                                            }
                                        }
                                    }.onFailure {
                                        Toast.makeText(this@MainActivity, "导入失败：${it.message ?: "文件无法解析"}", Toast.LENGTH_LONG).show()
                                    }
                                }
                            },
                            onOpenBook = { book -> activeBook = book; navController.navigate("reader") },
                            onToggleFavorite = { book ->
                                scope.launch { dao.updateFavorite(book.id, !book.isFavorite) }
                            },
                            onRenameBook = { book, name ->
                                scope.launch { dao.updateTitle(book.id, name) }
                            },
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
                                        dao.deleteBook(book.id)
                                        dao.deleteReflowCache(book.id)
                                        dao.deleteBookmarksOf(book.id)
                                        dao.deleteHighlightsOf(book.id)
                                        dao.deleteAnnotationsOf(book.id)
                                        File(filesDir, "custom_covers/${book.id}.jpg").delete()
                                        File(cacheDir, "book_covers/${book.id}.jpg").delete()
                                        File(filesDir, "comics/${book.id}").deleteRecursively()
                                    }
                                }
                            },
                            onSetCollection = { book, name ->
                                scope.launch { dao.updateCollection(book.id, name) }
                            },
                            onBackupExport = {
                                scope.launch {
                                    runCatching {
                                        val json = withContext(Dispatchers.IO) {
                                            buildBackupJson(dao, books)
                                        }
                                        val dir = File(
                                            android.os.Environment.getExternalStoragePublicDirectory(
                                                android.os.Environment.DIRECTORY_DOWNLOADS
                                            ), ""
                                        )
                                        val file = File(dir, "PadReaderPro-backup.json")
                                        withContext(Dispatchers.IO) { file.writeText(json) }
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
                                        val server = WifiTransferServer { fileName, bytes ->
                                            scope.launch {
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
                    composable("reader") {
                        val book = activeBook
                        if (book != null) {
                            var currentPage by remember(book.id) { mutableIntStateOf(book.currentPage) }
                            val isReflowOnly = book.format in EbookParsers.TEXT_FORMATS
                            var mode by remember(book.id) {
                                mutableStateOf(
                                    if (isReflowOnly) ReadingMode.EDITABLE_REFLOW
                                    else runCatching { ReadingMode.valueOf(book.readingMode) }.getOrDefault(ReadingMode.ORIGINAL)
                                )
                            }
                            var preset by remember { mutableStateOf(BackgroundPreset.WARM_PAPER) }
                            var pageTurnMode by remember { mutableStateOf(PageTurnMode.CURL_3D) }
                            val smallestWidthDp = resources.configuration.smallestScreenWidthDp
                            var typography by remember {
                                mutableStateOf(
                                    when {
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
                            var stylusEnabled by remember { mutableStateOf(true) }
                            var editableParagraphs by remember(book.id) { mutableStateOf<List<EditableParagraph>>(emptyList()) }
                            var isConverting by remember { mutableStateOf(false) }
                            var convertProgressText by remember { mutableStateOf("") }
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
                                    val date = java.text.SimpleDateFormat(
                                        "yyyy-MM-dd", java.util.Locale.getDefault()
                                    ).format(java.util.Date())
                                    dao.addReadingSeconds(date, book.id, 30)
                                }
                            }
                            DisposableEffect(book.id, volumeKeys) {
                                volumeKeysTurnPage = volumeKeys
                                onVolumePageTurn = { forward ->
                                    currentPage = if (forward) {
                                        (currentPage + 1).coerceAtMost((book.totalPages - 1).coerceAtLeast(0))
                                    } else {
                                        (currentPage - 1).coerceAtLeast(0)
                                    }
                                }
                                onDispose { onVolumePageTurn = null }
                            }
                            val fontPrefs = remember { getSharedPreferences("reader_prefs", android.content.Context.MODE_PRIVATE) }
                            var customFontPath by remember {
                                mutableStateOf(File(filesDir, "custom_font").takeIf { it.exists() }?.absolutePath)
                            }
                            var customFontName by remember {
                                mutableStateOf(fontPrefs.getString("custom_font_name", null))
                            }
                            var leftBmp by remember { mutableStateOf<android.graphics.Bitmap?>(null) }
                            var rightBmp by remember { mutableStateOf<android.graphics.Bitmap?>(null) }

                            // 启动时自动加载已缓存的全书可编辑段落
                            LaunchedEffect(book.id) {
                                val cached = dao.getAllReflowCache(book.id, "EDITABLE_V2")
                                if (cached.isNotEmpty()) {
                                    editableParagraphs = decodeCachedParagraphs(cached)
                                }
                            }

                            DisposableEffect(book.id, book.totalPages, stylusEnabled) {
                                stylusController = StylusPageController(
                                    configProvider = { StylusMappingConfig(enabled = stylusEnabled) },
                                    onPrevPage = { currentPage = (currentPage - 1).coerceAtLeast(0) },
                                    onNextPage = { currentPage = (currentPage + 1).coerceAtMost((book.totalPages - 1).coerceAtLeast(0)) }
                                )
                                onDispose { stylusController = null }
                            }

                            LaunchedEffect(book.id, currentPage) {
                                when {
                                    book.format == "PDF" -> {
                                        pdfEngine.open(Uri.parse(book.uriString))
                                        leftBmp = pdfEngine.renderPage(currentPage, 1400, 1900)
                                        rightBmp = if (currentPage + 1 < book.totalPages) pdfEngine.renderPage(currentPage + 1, 1400, 1900) else null
                                    }
                                    book.format in EbookParsers.COMIC_FORMATS -> {
                                        leftBmp = withContext(Dispatchers.IO) {
                                            android.graphics.BitmapFactory.decodeFile(comicPageFile(book.id, currentPage).absolutePath)
                                        }
                                        rightBmp = if (currentPage + 1 < book.totalPages) withContext(Dispatchers.IO) {
                                            android.graphics.BitmapFactory.decodeFile(comicPageFile(book.id, currentPage + 1).absolutePath)
                                        } else null
                                    }
                                    else -> { leftBmp = null; rightBmp = null }
                                }
                                dao.updateProgress(book.id, currentPage, null, mode.name)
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
                                onModeChange = { mode = it },
                                onBackgroundChange = { preset = it },
                                onPageTurnModeChange = { pageTurnMode = it },
                                onTypographyChange = { typography = it },
                                onStylusToggle = { stylusEnabled = it },
                                onConvertToEditablePdf = {
                                    if (isReflowOnly && !isConverting) {
                                        scope.launch {
                                            isConverting = true
                                            convertProgressText = "正在重新解析全书..."
                                            runCatching {
                                                withContext(Dispatchers.IO) {
                                                    val bytes = readUriBytes(Uri.parse(book.uriString))
                                                    val parsed = EbookParsers.parse(book.format, bytes)
                                                    SmartTypesetter.cleanParagraphs(parsed.paragraphs)
                                                }
                                            }.onSuccess { cleaned ->
                                                dao.saveReflowCacheBatch(encodeCachedParagraphs(book.id, cleaned))
                                                editableParagraphs = cleaned
                                                Toast.makeText(this@MainActivity, "已重新解析全书", Toast.LENGTH_SHORT).show()
                                            }.onFailure {
                                                Toast.makeText(this@MainActivity, "解析失败：${it.message}", Toast.LENGTH_LONG).show()
                                            }
                                            isConverting = false
                                        }
                                    } else if (!isConverting) {
                                        scope.launch {
                                            isConverting = true
                                            val allParagraphs = mutableListOf<EditableParagraph>()
                                            // 一次完整解析整本书（0 .. totalPages - 1）
                                            for (p in 0 until book.totalPages) {
                                                convertProgressText = "正在整书识别第 ${p + 1} / ${book.totalPages} 页..."
                                                val chars = pdfEngine.extractChars(p)
                                                val size = pdfEngine.getPageSize(p)
                                                val nativeParas = layoutAnalyzer.extractStructuredParagraphs(p, chars, size)
                                                if (nativeParas.isNotEmpty()) {
                                                    allParagraphs += nativeParas
                                                } else {
                                                    val ocrBmp = pdfEngine.renderPage(p, 1240, 1754)
                                                    val lines = ocrEngine.recognizeLines(ocrBmp)
                                                        .filterNot { line ->
                                                            val normY = (line.boundingBox.top / 1754f).coerceIn(0f, 1f)
                                                            WatermarkAndHeaderFilter.isWatermarkOrBoilerplate(line.text, normY)
                                                        }
                                                    allParagraphs += mergeOcrLinesToBookParagraphs(p, lines, layoutAnalyzer)
                                                }
                                            }
                                            val cleaned = SmartTypesetter.cleanParagraphs(WatermarkAndHeaderFilter.removeRepeatedHeadersFooters(allParagraphs))
                                            if (cleaned.isEmpty()) {
                                                Toast.makeText(this@MainActivity, "未检测到可识别文本", Toast.LENGTH_SHORT).show()
                                            } else {
                                                convertProgressText = "正在重建整本可编辑 PDF..."
                                                val res = editablePdfBuilder.buildEditablePdf(book.id, cleaned)
                                                dao.updateEditablePdfPath(book.id, res.editablePdfPath)
                                                dao.saveReflowCacheBatch(encodeCachedParagraphs(book.id, res.paragraphs))
                                                editableParagraphs = res.paragraphs
                                                Toast.makeText(this@MainActivity, "全书 ${book.totalPages} 页已完成重排，可在底部切换到可编辑重排", Toast.LENGTH_LONG).show()
                                            }
                                            isConverting = false
                                        }
                                    }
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
                                            val target = File(filesDir, "custom_font")
                                            contentResolver.openInputStream(uri)?.use { input ->
                                                target.outputStream().use { output -> input.copyTo(output) }
                                            } ?: error("无法读取字体文件")
                                            fontPrefs.edit().putString("custom_font_name", displayName).apply()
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
                                    scope.launch {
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
                                                    BookExporters.exportEpub(book.title, editableParagraphs)
                                                } else {
                                                    BookExporters.exportTxt(book.title, editableParagraphs)
                                                }
                                            }
                                            val dir = android.os.Environment
                                                .getExternalStoragePublicDirectory(
                                                    android.os.Environment.DIRECTORY_DOWNLOADS
                                                )
                                            val ext = if (format == "EPUB") "epub" else "txt"
                                            val file = File(dir, "${book.title}.$ext")
                                            withContext(Dispatchers.IO) { file.writeBytes(bytes) }
                                            Toast.makeText(
                                                this@MainActivity,
                                                "已导出到下载文件夹：${file.name}",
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
                                }
                            )
                        }
                    }
                }
            }
        }
    }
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
        val leftEdge = lines.minOf { it.boundingBox.left }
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

private fun encodeCachedParagraphs(bookId: String, paragraphs: List<EditableParagraph>): List<ReflowCacheEntity> =
    paragraphs.groupBy { it.pageIndex }.map { (pageIdx, list) ->
        val arr = JSONArray()
        list.forEach { p ->
            arr.put(JSONObject().apply {
                put("id", p.id); put("col", p.columnIndex); put("y", p.anchorY.toDouble())
                put("text", p.text); put("h", p.headingLevel)
            })
        }
        ReflowCacheEntity(bookId = bookId, pageIndex = pageIdx, mode = "EDITABLE_V2", blocksJson = arr.toString(), confidence = 1f)
    }

private fun decodeCachedParagraphs(caches: List<ReflowCacheEntity>): List<EditableParagraph> =
    caches.flatMap { c ->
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
