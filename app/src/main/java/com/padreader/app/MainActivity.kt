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
import com.padreader.core.database.BookEntity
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
import com.padreader.feature.reader.ReaderScreen
import com.padreader.feature.reader.StylusMappingConfig
import com.padreader.feature.reader.StylusPageController
import kotlinx.coroutines.launch
import org.json.JSONArray
import org.json.JSONObject
import java.io.File
import java.util.UUID

class MainActivity : ComponentActivity() {
    private var stylusController: StylusPageController? = null

    override fun dispatchKeyEvent(event: KeyEvent): Boolean {
        if (stylusController?.handleKeyEvent(event) == true) return true
        return super.dispatchKeyEvent(event)
    }

    override fun dispatchGenericMotionEvent(ev: MotionEvent): Boolean {
        if (stylusController?.handleMotionEvent(ev) == true) return true
        return super.dispatchGenericMotionEvent(ev)
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        enableEdgeToEdge()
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
                                    val meta = pdfEngine.open(uri)
                                    dao.upsertBook(BookEntity(UUID.randomUUID().toString(), meta.title, uri.toString(), null, meta.fileSizeBytes, meta.pageCount))
                                }
                            },
                            onOpenBook = { book -> activeBook = book; navController.navigate("reader") },
                            onToggleFavorite = { book ->
                                scope.launch { dao.updateFavorite(book.id, !book.isFavorite) }
                            }
                        )
                    }
                    composable("reader") {
                        val book = activeBook
                        if (book != null) {
                            var currentPage by remember(book.id) { mutableIntStateOf(book.currentPage) }
                            var mode by remember(book.id) { mutableStateOf(runCatching { ReadingMode.valueOf(book.readingMode) }.getOrDefault(ReadingMode.ORIGINAL)) }
                            var preset by remember { mutableStateOf(BackgroundPreset.WARM_PAPER) }
                            var pageTurnMode by remember { mutableStateOf(PageTurnMode.CURL_3D) }
                            var typography by remember { mutableStateOf(ReflowTypographyConfig()) }
                            var stylusEnabled by remember { mutableStateOf(true) }
                            var editableParagraphs by remember(book.id) { mutableStateOf<List<EditableParagraph>>(emptyList()) }
                            var isConverting by remember { mutableStateOf(false) }
                            var convertProgressText by remember { mutableStateOf("") }
                            val bookmarks by dao.observeBookmarks(book.id).collectAsState(initial = emptyList())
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
                                pdfEngine.open(Uri.parse(book.uriString))
                                leftBmp = pdfEngine.renderPage(currentPage, 1400, 1900)
                                rightBmp = if (currentPage + 1 < book.totalPages) pdfEngine.renderPage(currentPage + 1, 1400, 1900) else null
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
                                    if (!isConverting) {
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
                                onBack = { navController.popBackStack() }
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
