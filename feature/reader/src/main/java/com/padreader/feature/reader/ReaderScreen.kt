package com.padreader.feature.reader

import android.app.Activity
import android.content.res.Configuration
import android.graphics.Bitmap
import android.net.Uri
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.slideInVertically
import androidx.compose.animation.slideOutVertically
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.detectHorizontalDragGestures
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.interaction.collectIsPressedAsState
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.text.selection.SelectionContainer
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.automirrored.filled.List
import androidx.compose.material.icons.filled.BookmarkAdd
import androidx.compose.material.icons.filled.Check
import androidx.compose.material.icons.filled.ChevronLeft
import androidx.compose.material.icons.filled.ChevronRight
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.filled.Delete
import androidx.compose.material.icons.filled.Edit
import androidx.compose.material.icons.filled.FormatSize
import androidx.compose.material.icons.filled.Draw
import androidx.compose.material.icons.filled.EditNote
import androidx.compose.material.icons.filled.MoreVert
import androidx.compose.material.icons.filled.PlayArrow
import androidx.compose.material.icons.filled.Search
import androidx.compose.material.icons.filled.Stop
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.TextButton
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.OutlinedTextFieldDefaults
import androidx.compose.material3.Slider
import androidx.compose.material3.SliderDefaults
import androidx.compose.material3.Switch
import androidx.compose.material3.SwitchDefaults
import androidx.compose.material3.Text
import androidx.compose.material3.rememberModalBottomSheetState
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.clipToBounds
import androidx.compose.ui.draw.shadow
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.asComposeRenderEffect
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalClipboardManager
import androidx.compose.ui.platform.LocalHapticFeedback
import androidx.compose.ui.platform.LocalTextToolbar
import androidx.compose.ui.text.font.Font
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.rememberTextMeasurer
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Constraints
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.padreader.core.database.BookmarkEntity
import com.padreader.core.database.HighlightEntity
import com.padreader.core.database.VocabEntity
import com.padreader.core.reflow.*
import com.padreader.core.renderer.*
import kotlinx.coroutines.launch
import java.io.File
import kotlin.math.abs
import kotlin.math.roundToInt

/**
 * Reader modelled on Apple Books, per Apple HIG:
 * deference (page first, floating translucent chrome), direct-manipulation
 * page turns with spring settling, grouped settings sheet with a font list,
 * themes and brightness, plus table of contents, bookmarks and in-book
 * search as sheets over the page.
 *
 * Fonts: MiSans is bundled (Xiaomi licence allows embedding with credit).
 * "Apple Sans 风格" uses Inter for Latin with system Chinese fallback —
 * Apple's SF Pro / PingFang licence forbids embedding in non-Apple apps, so
 * a real Apple font can be brought in through 自定义字体 import instead.
 */
@OptIn(ExperimentalMaterial3Api::class, ExperimentalLayoutApi::class)
@Composable
fun ReaderScreen(
    bookTitle: String,
    totalPages: Int,
    currentPage: Int,
    readingMode: ReadingMode,
    backgroundPreset: BackgroundPreset,
    pageTurnMode: PageTurnMode,
    typography: ReflowTypographyConfig,
    editableParagraphs: List<EditableParagraph>,
    bookmarks: List<BookmarkEntity>,
    isConverting: Boolean,
    convertProgressText: String,
    stylusEnabled: Boolean,
    customFontPath: String?,
    customFontName: String?,
    leftBitmap: Bitmap?,
    rightBitmap: Bitmap?,
    onPageChange: (Int) -> Unit,
    onModeChange: (ReadingMode) -> Unit,
    onBackgroundChange: (BackgroundPreset) -> Unit,
    onPageTurnModeChange: (PageTurnMode) -> Unit,
    onTypographyChange: (ReflowTypographyConfig) -> Unit,
    onStylusToggle: (Boolean) -> Unit,
    onConvertToEditablePdf: () -> Unit,
    onAddBookmark: () -> Unit,
    onDeleteBookmark: (BookmarkEntity) -> Unit,
    onImportFont: (Uri) -> Unit,
    onBack: () -> Unit,
    isReflowOnly: Boolean = false,
    highlights: List<HighlightEntity> = emptyList(),
    onAddHighlight: (String, Long, String) -> Unit = { _, _, _ -> },
    onDeleteHighlight: (HighlightEntity) -> Unit = {},
    onUpdateHighlightNote: (HighlightEntity, String) -> Unit = { _, _ -> },
    pageStrokes: List<InkStroke> = emptyList(),
    onStrokesChange: (List<InkStroke>) -> Unit = {},
    vocab: List<VocabEntity> = emptyList(),
    onLookupWord: (String, (String) -> Unit) -> Unit = { _, cb -> cb("") },
    onAddVocab: (String, String) -> Unit = { _, _ -> },
    onDeleteVocab: (VocabEntity) -> Unit = {},
    onExportBook: (String) -> Unit = {},
    keepScreenOn: Boolean = false,
    onKeepScreenOnChange: (Boolean) -> Unit = {},
    volumeKeysTurnPage: Boolean = false,
    onVolumeKeysChange: (Boolean) -> Unit = {},
    imageBaseDir: String? = null,
    isInPip: Boolean = false,
    onEnterPip: () -> Unit = {}
) {
    val configuration = LocalConfiguration.current
    val isLandscape = configuration.orientation == Configuration.ORIENTATION_LANDSCAPE
    var dualPageOverride by remember { mutableStateOf<Boolean?>(null) }
    // Freeform / floating windows: only spread or compare when the window
    // is wide enough; narrow windows fall back to a single clean page.
    val windowWidthDp = configuration.screenWidthDp
    val isDualPage = (dualPageOverride ?: isLandscape) && windowWidthDp >= 900 && !isInPip
    val effectiveMode = if (readingMode == ReadingMode.COMPARE && windowWidthDp < 900) {
        ReadingMode.EDITABLE_REFLOW
    } else readingMode
    var showChrome by remember { mutableStateOf(true) }
    var showAaSheet by remember { mutableStateOf(false) }
    var showTocSheet by remember { mutableStateOf(false) }
    var showSearchSheet by remember { mutableStateOf(false) }
    var showNotesSheet by remember { mutableStateOf(false) }
    var inkMode by remember { mutableStateOf(false) }
    var eraserMode by remember { mutableStateOf(false) }
    var inkColor by remember { mutableLongStateOf(InkColors.first()) }
    var showMoreMenu by remember { mutableStateOf(false) }
    var pendingNoteText by remember { mutableStateOf<String?>(null) }
    var noteInput by remember { mutableStateOf("") }
    var noteColor by remember { mutableLongStateOf(HighlightColors.first()) }
    var lookupWord by remember { mutableStateOf<String?>(null) }
    var lookupResult by remember { mutableStateOf("") }
    var showVocabSheet by remember { mutableStateOf(false) }
    var autoTurnSeconds by remember { mutableIntStateOf(0) }
    var showClockBattery by remember { mutableStateOf(false) }
    val selectionToolbar = remember { ReaderSelectionToolbar() }
    val clipboard = LocalClipboardManager.current
    val readerContext = LocalContext.current
    val ttsController = remember { TtsController(readerContext) }
    DisposableEffect(Unit) { onDispose { ttsController.shutdown() } }
    LaunchedEffect(keepScreenOn) {
        val window = activity?.window
        if (keepScreenOn) {
            window?.addFlags(android.view.WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON)
        } else {
            window?.clearFlags(android.view.WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON)
        }
    }
    val haptics = LocalHapticFeedback.current
    val activity = LocalContext.current as? Activity

    val darkChrome = backgroundPreset == BackgroundPreset.DARK_NIGHT ||
        backgroundPreset == BackgroundPreset.SOFT_GRAY ||
        backgroundPreset == BackgroundPreset.SEPIA_DARK
    val palette = applePalette(darkChrome)

    // Reading fonts. Bundled families are remembered once; a custom imported
    // font file (e.g. a user-supplied Apple font) loads from app storage.
    val miSansFamily = remember {
        FontFamily(
            Font(R.font.misans_light, FontWeight.Light),
            Font(R.font.misans_regular, FontWeight.Normal),
            Font(R.font.misans_medium, FontWeight.Medium),
            Font(R.font.misans_semibold, FontWeight.SemiBold),
            Font(R.font.misans_bold, FontWeight.Bold)
        )
    }
    val appleSansFamily = remember {
        FontFamily(
            Font(R.font.inter_light, FontWeight.Light),
            Font(R.font.inter_regular, FontWeight.Normal),
            Font(R.font.inter_medium, FontWeight.Medium),
            Font(R.font.inter_semibold, FontWeight.SemiBold),
            Font(R.font.inter_bold, FontWeight.Bold)
        )
    }
    val wenKaiFamily = remember {
        FontFamily(Font(R.font.lxgw_wenkai, FontWeight.Normal))
    }
    val notoSerifFamily = remember {
        FontFamily(Font(R.font.noto_serif_sc, FontWeight.Normal))
    }
    val customFamily = remember(customFontPath) {
        customFontPath?.let { path ->
            runCatching { FontFamily(Font(File(path))) }.getOrNull()
        }
    }
    fun fontFamilyOf(family: ReaderFontFamily): FontFamily = when (family) {
        ReaderFontFamily.MISANS -> miSansFamily
        ReaderFontFamily.APPLE_SANS -> appleSansFamily
        ReaderFontFamily.SYSTEM_SANS -> FontFamily.SansSerif
        ReaderFontFamily.SERIF -> FontFamily.Serif
        ReaderFontFamily.MONOSPACE -> FontFamily.Monospace
        ReaderFontFamily.LXGW_WENKAI -> wenKaiFamily
        ReaderFontFamily.NOTO_SERIF_SC -> notoSerifFamily
        ReaderFontFamily.CUSTOM -> customFamily ?: miSansFamily
    }
    val readingFont = fontFamilyOf(typography.fontFamily)

    val fontPicker = rememberLauncherForActivityResult(ActivityResultContracts.OpenDocument()) { uri ->
        if (uri != null) onImportFont(uri)
    }

    // Window brightness for reading (Apple Books brightness slider).
    var brightness by remember { mutableFloatStateOf(0.85f) }
    DisposableEffect(Unit) {
        onDispose {
            activity?.window?.let { window ->
                val attrs = window.attributes
                attrs.screenBrightness = -1f
                window.attributes = attrs
            }
        }
    }

    val scope = rememberCoroutineScope()
    val curlAnim = remember { Animatable(0f) }
    var curlIsForward by remember { mutableStateOf(true) }
    var slideOffsetX by remember { mutableFloatStateOf(0f) }
    // Paged reflow paginates the whole book into screen pages, independent
    // of the original PDF pages: subPage is the screen page, subPageCount
    // the total. Original PDF page is kept only for progress/bookmarks.
    var subPage by remember { mutableIntStateOf(0) }
    var subPageCount by remember { mutableIntStateOf(1) }
    var pageSources by remember { mutableStateOf<List<Int>>(emptyList()) }
    val density = LocalDensity.current
    val pagedReflow = effectiveMode != ReadingMode.ORIGINAL && !typography.continuousScroll
    LaunchedEffect(subPage, pageSources, pagedReflow) {
        if (pagedReflow) {
            pageSources.getOrNull(subPage)?.let { source ->
                if (source != currentPage) onPageChange(source)
            }
        }
    }

    val spread: SpreadPages = remember(currentPage, totalPages, isDualPage) {
        SpreadLayoutCalculator.getSpreadForPage(currentPage, totalPages, isDualPage)
    }

    fun turnTo(target: Int, forward: Boolean) {
        if (target == currentPage) {
            scope.launch { curlAnim.animateTo(0f, AppleMotion.settle) }
            return
        }
        haptics.performHapticFeedback(HapticFeedbackType.TextHandleMove)
        }
        }
        if (pageTurnMode == PageTurnMode.CURL_3D) {
            scope.launch {
                curlIsForward = forward
                if (curlAnim.value < 0.08f) curlAnim.snapTo(0.08f)
                curlAnim.animateTo(1f, AppleMotion.page)
                curlAnim.snapTo(0f)
                onPageChange(target)
            }
        } else {
            onPageChange(target)
        }
    }
    val pageStep = if (isDualPage) 2 else 1
    val goNextPage = {
        if (pagedReflow) {
            if (subPage + pageStep < subPageCount) {
                haptics.performHapticFeedback(HapticFeedbackType.TextHandleMove)
                subPage += pageStep
            }
        } else {
            turnTo(SpreadLayoutCalculator.nextSpreadStart(spread, totalPages, isDualPage), forward = true)
        }
    }
    val goPrevPage = {
        if (pagedReflow) {
            if (subPage > 0) {
                haptics.performHapticFeedback(HapticFeedbackType.TextHandleMove)
                subPage = (subPage - pageStep).coerceAtLeast(0)
            }
        } else {
            turnTo(SpreadLayoutCalculator.prevSpreadStart(spread, isDualPage), forward = false)
        }
    }
    val jumpToPage = { page: Int ->
        if (pagedReflow && pageSources.isNotEmpty()) {
            val index = pageSources.indexOfFirst { it >= page }
            if (index >= 0) subPage = if (isDualPage) index / 2 * 2 else index
        }
        onPageChange(page)
    }

    BoxWithConstraints(
        modifier = Modifier
            .fillMaxSize()
            .background(backgroundPreset.bgColor)
            .clipToBounds()
            .pointerInput(currentPage, totalPages, isDualPage, pageTurnMode, subPage, subPageCount, pagedReflow) {
                detectTapGestures { offset ->
                    val width = size.width.toFloat().coerceAtLeast(1f)
                    when {
                        offset.x < width * 0.28f -> goPrevPage()
                        offset.x > width * 0.72f -> goNextPage()
                        else -> showChrome = !showChrome
                    }
                }
            }
            .pointerInput(currentPage, totalPages, isDualPage, pageTurnMode, subPage, subPageCount, pagedReflow) {
                var totalDrag = 0f
                detectHorizontalDragGestures(
                    onDragStart = { totalDrag = 0f },
                    onHorizontalDrag = { change, dragAmount ->
                        change.consume()
                        totalDrag += dragAmount
                        val w = size.width.toFloat().coerceAtLeast(1f)
                        if (pageTurnMode == PageTurnMode.CURL_3D) {
                            curlIsForward = totalDrag < 0f
                            val p = (abs(totalDrag) / (w * 0.65f)).coerceIn(0f, 0.95f)
                            scope.launch { curlAnim.snapTo(p) }
                        } else if (pageTurnMode == PageTurnMode.SLIDE) {
                            slideOffsetX = totalDrag
                        }
                    },
                    onDragEnd = {
                        slideOffsetX = 0f
                        when {
                            totalDrag < -70f -> goNextPage()
                            totalDrag > 70f -> goPrevPage()
                            else -> scope.launch { curlAnim.animateTo(0f, AppleMotion.settle) }
                        }
                    },
                    onDragCancel = {
                        slideOffsetX = 0f
                        scope.launch { curlAnim.animateTo(0f, AppleMotion.settle) }
                    }
                )
            }
    ) {
        // Auto-paginate the whole book into screen pages that fit exactly,
        // regardless of the original PDF page boundaries. Overflow moves to
        // the next screen page; a page never scrolls inside itself.
        val pagination = remember(
            editableParagraphs, typography, maxWidth, maxHeight, isDualPage, pagedReflow
        ) {
            if (!pagedReflow || editableParagraphs.isEmpty()) {
                Pagination(emptyList(), emptyList())
            } else {
                val readableWidth = when {
                    maxWidth > 1100.dp -> 820.dp
                    maxWidth > 900.dp -> 760.dp
                    else -> AppleLayout.readableMaxWidth
                }
                val columnWidthDp = when {
                    effectiveMode == ReadingMode.COMPARE -> (maxWidth - 28.dp * 2 - 24.dp) / 2
                    isDualPage -> (maxWidth - 28.dp * 2 - 24.dp) / 2
                    else -> minOf(maxWidth, readableWidth)
                }
                val textWidthDp = (columnWidthDp.value - typography.horizontalMarginDp * 2)
                    .coerceAtLeast(1f)
                val textHeightDp = (
                    maxHeight.value -
                        (if (isDualPage) 40f else 0f) -
                        typography.verticalMarginDp * 2 - 32f
                    ).coerceAtLeast(1f)
                val blocks = buildDisplayBlocks(
                    editableParagraphs,
                    typography.bilingualInterleave,
                    typography.smartTypesetting
                )
                Pagination(
                    leftPages = paginateBlocksEstimated(
                        blocks, textWidthDp, textHeightDp, typography, density.fontScale
                    ),
                    rightPages = emptyList()
                )
            }
        }
        SideEffect {
            subPageCount = if (pagedReflow) maxOf(pagination.leftPages.size, 1) else 1
            pageSources = pagination.leftPages.map { page ->
                page.firstOrNull()?.pageIndex ?: currentPage
            }
        }
        LaunchedEffect(pagination) {
            if (pagedReflow && pagination.leftPages.isNotEmpty()) {
                val index = pagination.leftPages.indexOfFirst { page ->
                    page.any { it.pageIndex >= currentPage }
                }
                if (index >= 0) subPage = if (isDualPage) index / 2 * 2 else index
            }
        }
        val safeSubPage = subPage.coerceIn(0, (subPageCount - 1).coerceAtLeast(0))
        val chapterHeadings = remember(editableParagraphs) {
            editableParagraphs.filter { it.headingLevel > 0 }
        }
        fun chapterTitleFor(blocks: List<DisplayBlock>): String {
            val page = blocks.firstOrNull()?.pageIndex ?: currentPage
            return chapterHeadings.lastOrNull { it.pageIndex <= page }?.text?.trim()
                ?: bookTitle
        }

        CompositionLocalProvider(LocalTextToolbar provides selectionToolbar) {
        SelectionContainer {
        when (effectiveMode) {
            ReadingMode.ORIGINAL -> {
                val effectiveTextColor = if (typography.textColorArgb != 0L) {
                    Color(typography.textColorArgb)
                } else backgroundPreset.textColor
                val shaderMode = if (backgroundPreset.shaderMode == 0 && typography.textColorArgb != 0L) {
                    1
                } else backgroundPreset.shaderMode
                val colorEffect = remember(backgroundPreset, effectiveTextColor, shaderMode) {
                    PageColorShader.createRenderEffect(
                        mode = shaderMode,
                        bgColor = backgroundPreset.bgColor,
                        textColor = effectiveTextColor
                    ).asComposeRenderEffect()
                }
                Row(
                    modifier = Modifier
                        .fillMaxSize()
                        .offset { IntOffset(slideOffsetX.roundToInt(), 0) }
                        .padding(horizontal = 24.dp, vertical = 16.dp)
                        .graphicsLayer { renderEffect = colorEffect },
                    horizontalArrangement = Arrangement.spacedBy(16.dp, Alignment.CenterHorizontally),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    if (isDualPage) {
                        Box(Modifier.weight(1f).fillMaxHeight(), contentAlignment = Alignment.CenterEnd) {
                            leftBitmap?.let { Image(it.asImageBitmap(), null, contentScale = ContentScale.Fit, modifier = Modifier.fillMaxSize()) }
                        }
                        Box(Modifier.weight(1f).fillMaxHeight(), contentAlignment = Alignment.CenterStart) {
                            rightBitmap?.let { Image(it.asImageBitmap(), null, contentScale = ContentScale.Fit, modifier = Modifier.fillMaxSize()) }
                        }
                    } else {
                        leftBitmap?.let { Image(it.asImageBitmap(), null, contentScale = ContentScale.Fit, modifier = Modifier.fillMaxSize()) }
                    }
                }
            }
            ReadingMode.COMPARE -> {
                // Large-screen split: original page left, reflowed text right,
                // synced to the same source page.
                Row(
                    modifier = Modifier
                        .fillMaxSize()
                        .padding(horizontal = 28.dp, vertical = 20.dp),
                    horizontalArrangement = Arrangement.spacedBy(24.dp)
                ) {
                    Box(
                        modifier = Modifier.weight(1f).fillMaxHeight(),
                        contentAlignment = Alignment.Center
                    ) {
                        leftBitmap?.let {
                            Image(
                                it.asImageBitmap(), null,
                                contentScale = ContentScale.Fit,
                                modifier = Modifier.fillMaxSize()
                            )
                        }
                    }
                    Box(
                        modifier = Modifier.fillMaxHeight().width(0.5.dp)
                            .padding(vertical = 24.dp)
                            .background(backgroundPreset.textColor.copy(alpha = 0.12f))
                    )
                    if (editableParagraphs.isEmpty()) {
                        Box(
                            modifier = Modifier.weight(1f).fillMaxHeight(),
                            contentAlignment = Alignment.Center
                        ) {
                            Column(horizontalAlignment = Alignment.CenterHorizontally) {
                                Text("尚未生成可编辑重排", style = AppleType.title3, color = backgroundPreset.textColor)
                                Spacer(Modifier.height(16.dp))
                                PrimaryPillButton(
                                    label = if (isConverting) convertProgressText else "整书识别并重排",
                                    palette = palette,
                                    enabled = !isConverting,
                                    onClick = onConvertToEditablePdf
                                )
                            }
                        }
                    } else {
                        ReflowPageColumn(
                            pageIndex = safeSubPage,
                            blocks = pagination.leftPages.getOrElse(safeSubPage) { emptyList() },
                            typography = typography,
                            fontFamily = readingFont,
                            backgroundPreset = backgroundPreset,
                            scrollable = false,
                            highlights = highlights,
                            headerText = chapterTitleFor(
                                pagination.leftPages.getOrElse(safeSubPage) { emptyList() }
                            ),
                            imageBaseDir = imageBaseDir,
                            modifier = Modifier.weight(1f).fillMaxHeight()
                        )
                    }
                }
            }
            ReadingMode.EDITABLE_REFLOW -> {
                if (editableParagraphs.isEmpty()) {
                    Box(Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
                        Column(
                            horizontalAlignment = Alignment.CenterHorizontally,
                            modifier = Modifier.padding(horizontal = 40.dp)
                        ) {
                            Text("尚未生成可编辑重排", style = AppleType.title3, color = backgroundPreset.textColor)
                            Spacer(Modifier.height(8.dp))
                            Text(
                                "整书识别后，文字会按平板宽度重新排版，\n像电子书一样阅读，可换字体、主题和字号。",
                                style = AppleType.body,
                                color = backgroundPreset.textColor.copy(alpha = 0.6f),
                                textAlign = TextAlign.Center
                            )
                            Spacer(Modifier.height(24.dp))
                            PrimaryPillButton(
                                label = if (isConverting) convertProgressText else "整书识别并重排",
                                palette = palette,
                                enabled = !isConverting,
                                onClick = onConvertToEditablePdf
                            )
                        }
                    }
                } else if (isDualPage && !typography.continuousScroll) {
                    Row(
                        modifier = Modifier
                            .fillMaxSize()
                            .offset { IntOffset(slideOffsetX.roundToInt(), 0) }
                            .padding(horizontal = 28.dp, vertical = 20.dp),
                        horizontalArrangement = Arrangement.spacedBy(24.dp)
                    ) {
                        ReflowPageColumn(
                            pageIndex = safeSubPage,
                            blocks = pagination.leftPages.getOrElse(safeSubPage) { emptyList() },
                            typography = typography,
                            fontFamily = readingFont,
                            backgroundPreset = backgroundPreset,
                            scrollable = false,
                            highlights = highlights,
                            headerText = chapterTitleFor(pagination.leftPages.getOrElse(safeSubPage) { emptyList() }),
                            imageBaseDir = imageBaseDir,
                            modifier = Modifier.weight(1f).fillMaxHeight()
                        )
                        Box(
                            modifier = Modifier
                                .fillMaxHeight()
                                .width(0.5.dp)
                                .padding(vertical = 24.dp)
                                .background(backgroundPreset.textColor.copy(alpha = 0.12f))
                        )
                        ReflowPageColumn(
                            pageIndex = safeSubPage + 1,
                            blocks = pagination.leftPages.getOrElse(safeSubPage + 1) { emptyList() },
                            typography = typography,
                            fontFamily = readingFont,
                            backgroundPreset = backgroundPreset,
                            scrollable = false,
                            highlights = highlights,
                            headerText = chapterTitleFor(pagination.leftPages.getOrElse(safeSubPage) { emptyList() }),
                            imageBaseDir = imageBaseDir,
                            modifier = Modifier.weight(1f).fillMaxHeight()
                        )
                    }
                } else if (typography.continuousScroll) {
                    val blocks = remember(editableParagraphs, typography.bilingualInterleave) {
                        buildDisplayBlocks(editableParagraphs, typography.bilingualInterleave, typography.smartTypesetting)
                    }
                    Box(
                        modifier = Modifier.fillMaxSize().offset { IntOffset(slideOffsetX.roundToInt(), 0) },
                        contentAlignment = Alignment.TopCenter
                    ) {
                        ReflowPageColumn(
                            pageIndex = null,
                            blocks = blocks,
                            typography = typography,
                            fontFamily = readingFont,
                            backgroundPreset = backgroundPreset,
                            scrollable = true,
                            highlights = highlights,
                            headerText = chapterTitleFor(pagination.leftPages.getOrElse(safeSubPage) { emptyList() }),
                            imageBaseDir = imageBaseDir,
                            modifier = Modifier.widthIn(max = 820.dp).fillMaxSize()
                        )
                    }
                } else {
                    Box(
                        modifier = Modifier.fillMaxSize().offset { IntOffset(slideOffsetX.roundToInt(), 0) },
                        contentAlignment = Alignment.TopCenter
                    ) {
                        ReflowPageColumn(
                            pageIndex = safeSubPage,
                            blocks = pagination.leftPages.getOrElse(safeSubPage) { emptyList() },
                            typography = typography,
                            fontFamily = readingFont,
                            backgroundPreset = backgroundPreset,
                            scrollable = false,
                            highlights = highlights,
                            headerText = chapterTitleFor(pagination.leftPages.getOrElse(safeSubPage) { emptyList() }),
                            imageBaseDir = imageBaseDir,
                            modifier = Modifier.widthIn(max = 820.dp).fillMaxSize()
                        )
                    }
                }
            }
        }

        if (pageTurnMode == PageTurnMode.CURL_3D) {
            BookCurlOverlay(
                progress = curlAnim.value,
                isForward = curlIsForward,
                paperColor = backgroundPreset.bgColor
            )
        }

        if (readingMode == ReadingMode.ORIGINAL && (inkMode || pageStrokes.isNotEmpty())) {
            InkOverlay(
                strokes = pageStrokes,
                enabled = inkMode,
                eraserMode = eraserMode,
                inkColorArgb = inkColor,
                inkWidthDp = 2.2f,
                onStrokesChange = onStrokesChange,
                modifier = Modifier.fillMaxSize()
            )
        }
        if (showClockBattery) {
            ClockBatteryOverlay(
                palette = palette,
                modifier = Modifier.align(Alignment.TopEnd).padding(top = 10.dp, end = 16.dp)
            )
        }
        if (selectionToolbar.visible) {
            SelectionActionBar(
                palette = palette,
                onHighlight = { color ->
                    selectionToolbar.requestCopy()
                    val text = clipboard.getText()?.text?.trim().orEmpty()
                    if (text.isNotEmpty()) onAddHighlight(text, color, "")
                },
                onNote = {
                    selectionToolbar.requestCopy()
                    val text = clipboard.getText()?.text?.trim().orEmpty()
                    if (text.isNotEmpty()) { pendingNoteText = text; noteInput = "" }
                },
                onLookup = {
                    selectionToolbar.requestCopy()
                    val text = clipboard.getText()?.text?.trim().orEmpty()
                    if (text.isNotEmpty()) {
                        lookupWord = text.take(60)
                        lookupResult = "查询中..."
                        onLookupWord(text) { lookupResult = it }
                    }
                },
                onCopy = { selectionToolbar.requestCopy() },
                modifier = Modifier.align(Alignment.TopCenter).padding(top = 84.dp)
            )
        }
        if (isConverting) {
            Box(
                modifier = Modifier
                    .align(Alignment.Center)
                    .clip(AppleLayout.cardRadius)
                    .background(palette.chrome)
                    .border(0.5.dp, palette.separator, AppleLayout.cardRadius)
                    .padding(horizontal = 24.dp, vertical = 18.dp)
            ) {
                Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(14.dp)) {
                    CircularProgressIndicator(color = palette.tint, modifier = Modifier.size(22.dp), strokeWidth = 2.5.dp)
                    Text(convertProgressText, style = AppleType.callout, color = palette.label)
                }
            }
        }

        // Floating top chrome: back, title, contents, search, Aa, bookmark.
        AnimatedVisibility(
            visible = showChrome && !isInPip,
            modifier = Modifier.align(Alignment.TopCenter),
            enter = fadeIn(AppleMotion.chrome) + slideInVertically(AppleMotion.chromeOffset) { -it / 2 },
            exit = fadeOut(AppleMotion.chrome) + slideOutVertically(AppleMotion.chromeOffset) { -it / 2 }
        ) {
            Row(
                modifier = Modifier
                    .statusBarsPadding()
                    .padding(horizontal = 16.dp, vertical = 10.dp)
                    .widthIn(max = 820.dp)
                    .fillMaxWidth()
                    .clip(AppleLayout.chromeRadius)
                    .background(palette.chrome)
                    .border(0.5.dp, palette.separator, AppleLayout.chromeRadius)
                    .padding(horizontal = 8.dp, vertical = 6.dp),
                verticalAlignment = Alignment.CenterVertically
            ) {
                ChromeIconButton(Icons.AutoMirrored.Filled.ArrowBack, "返回书架", palette, onBack)
                Text(
                    bookTitle,
                    style = AppleType.headline,
                    color = palette.label,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                    textAlign = TextAlign.Center,
                    modifier = Modifier.weight(1f).padding(horizontal = 8.dp)
                )
                ChromeIconButton(Icons.AutoMirrored.Filled.List, "目录与书签", palette) { showTocSheet = true }
                ChromeIconButton(Icons.Default.FormatSize, "排版与阅读设置", palette) { showAaSheet = true }
                ChromeIconButton(Icons.Default.MoreVert, "更多", palette) { showMoreMenu = true }
            }
        }

        // Floating bottom chrome: scrubber, progress, segmented reading mode.
        AnimatedVisibility(
            visible = showChrome && !isInPip,
            modifier = Modifier.align(Alignment.BottomCenter),
            enter = fadeIn(AppleMotion.chrome) + slideInVertically(AppleMotion.chromeOffset) { it / 2 },
            exit = fadeOut(AppleMotion.chrome) + slideOutVertically(AppleMotion.chromeOffset) { it / 2 }
        ) {
            val percent = if (pagedReflow) {
                if (subPageCount > 0) ((safeSubPage + 1) * 100 / subPageCount) else 0
            } else if (totalPages > 0) ((currentPage + 1) * 100 / totalPages) else 0
            val remaining = if (pagedReflow) {
                (subPageCount - safeSubPage - 1).coerceAtLeast(0)
            } else (totalPages - currentPage - 1).coerceAtLeast(0)
            Column(
                modifier = Modifier
                    .navigationBarsPadding()
                    .padding(horizontal = 16.dp, vertical = 10.dp)
                    .widthIn(max = 820.dp)
                    .fillMaxWidth()
                    .clip(AppleLayout.chromeRadius)
                    .background(palette.chrome)
                    .border(0.5.dp, palette.separator, AppleLayout.chromeRadius)
                    .padding(horizontal = 16.dp, vertical = 12.dp),
                verticalArrangement = Arrangement.spacedBy(10.dp)
            ) {
                Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    ChromeIconButton(Icons.Default.ChevronLeft, "上一页", palette, goPrevPage)
                    Column(modifier = Modifier.weight(1f), horizontalAlignment = Alignment.CenterHorizontally) {
                        Text(
                            if (pagedReflow)
                                "第 ${safeSubPage + 1} / $subPageCount 页 · 已读 $percent% · 还剩 $remaining 页"
                            else
                                "第 ${currentPage + 1} / $totalPages 页 · 已读 $percent% · 还剩 $remaining 页",
                            style = AppleType.footnote,
                            color = palette.secondaryLabel
                        )
                        Slider(
                            value = if (pagedReflow) safeSubPage.toFloat() else currentPage.toFloat(),
                            onValueChange = { value ->
                                if (pagedReflow) {
                                    subPage = value.toInt().coerceIn(0, (subPageCount - 1).coerceAtLeast(0))
                                } else {
                                    jumpToPage(value.toInt().coerceIn(0, (totalPages - 1).coerceAtLeast(0)))
                                }
                            },
                            valueRange = 0f..(
                                if (pagedReflow) (subPageCount - 1).coerceAtLeast(1)
                                else (totalPages - 1).coerceAtLeast(1)
                                ).toFloat(),
                            colors = SliderDefaults.colors(
                                thumbColor = palette.card,
                                activeTrackColor = palette.tint,
                                inactiveTrackColor = palette.fill
                            ),
                            modifier = Modifier.fillMaxWidth().height(28.dp)
                        )
                    }
                    ChromeIconButton(Icons.Default.ChevronRight, "下一页", palette, goNextPage)
                }
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(12.dp)
                ) {
                    if (!isReflowOnly) AppleSegmentedControl(
                        options = ReadingMode.entries.map { it.label },
                        selectedIndex = ReadingMode.entries.indexOf(readingMode),
                        palette = palette,
                        modifier = Modifier.weight(1f),
                        onSelect = { onModeChange(ReadingMode.entries[it]) }
                    )
                    SecondaryPillButton(
                        label = if (isReflowOnly) "重新解析" else "全书重排",
                        icon = Icons.Default.Edit,
                        palette = palette,
                        enabled = !isConverting,
                        onClick = onConvertToEditablePdf
                    )
                }
            }
        }
    }

    // Auto page turn timer.
    LaunchedEffect(autoTurnSeconds, subPage, currentPage) {
        if (autoTurnSeconds > 0) {
            kotlinx.coroutines.delay(autoTurnSeconds * 1000L)
            goNextPage()
        }
    }

    if (inkMode) {
        Row(
            modifier = Modifier
                .align(Alignment.BottomCenter)
                .padding(bottom = 150.dp)
                .clip(AppleLayout.chromeRadius)
                .background(palette.chrome)
                .border(0.5.dp, palette.separator, AppleLayout.chromeRadius)
                .padding(horizontal = 14.dp, vertical = 10.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(12.dp)
        ) {
            InkColors.forEach { color ->
                Box(
                    modifier = Modifier
                        .size(28.dp)
                        .clip(CircleShape)
                        .background(Color(color))
                        .border(
                            if (!eraserMode && inkColor == color) 2.5.dp else 0.5.dp,
                            if (!eraserMode && inkColor == color) palette.tint else palette.separator,
                            CircleShape
                        )
                        .clickable { inkColor = color; eraserMode = false }
                )
            }
            Text(
                "橡皮", style = AppleType.subheadline,
                color = if (eraserMode) palette.tint else palette.label,
                modifier = Modifier.clickable { eraserMode = !eraserMode }.padding(6.dp)
            )
            Text(
                "撤销", style = AppleType.subheadline, color = palette.label,
                modifier = Modifier.clickable {
                    if (pageStrokes.isNotEmpty()) onStrokesChange(pageStrokes.dropLast(1))
                }.padding(6.dp)
            )
            Text(
                "清除本页", style = AppleType.subheadline, color = palette.label,
                modifier = Modifier.clickable { onStrokesChange(emptyList()) }.padding(6.dp)
            )
            Text(
                "完成", style = AppleType.subheadline, color = palette.tint,
                modifier = Modifier.clickable { inkMode = false }.padding(6.dp)
            )
        }
    }

    pendingNoteText?.let { selected ->
        AlertDialog(
            onDismissRequest = { pendingNoteText = null },
            title = { Text("写笔记", style = AppleType.headline, color = palette.label) },
            text = {
                Column(verticalArrangement = Arrangement.spacedBy(12.dp)) {
                    Text(selected, style = AppleType.body, color = palette.secondaryLabel, maxLines = 4, overflow = TextOverflow.Ellipsis)
                    Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                        HighlightColors.forEach { color ->
                            Box(
                                modifier = Modifier.size(28.dp).clip(CircleShape)
                                    .background(Color(color))
                                    .border(
                                        if (noteColor == color) 2.5.dp else 0.5.dp,
                                        if (noteColor == color) palette.tint else palette.separator,
                                        CircleShape
                                    )
                                    .clickable { noteColor = color }
                            )
                        }
                    }
                    OutlinedTextField(
                        value = noteInput,
                        onValueChange = { noteInput = it },
                        label = { Text("想法") },
                        modifier = Modifier.fillMaxWidth()
                    )
                }
            },
            confirmButton = {
                TextButton(onClick = {
                    onAddHighlight(selected, noteColor, noteInput.trim())
                    pendingNoteText = null
                }) { Text("保存") }
            },
            dismissButton = {
                TextButton(onClick = { pendingNoteText = null }) { Text("取消") }
            }
        )
    }

    lookupWord?.let { word ->
        AlertDialog(
            onDismissRequest = { lookupWord = null },
            title = { Text(word, style = AppleType.headline, color = palette.label) },
            text = {
                Text(
                    lookupResult.ifBlank { "没有查到释义，检查网络后重试。" },
                    style = AppleType.body, color = palette.label
                )
            },
            confirmButton = {
                TextButton(onClick = {
                    onAddVocab(word, lookupResult)
                    lookupWord = null
                }) { Text("加入生词本") }
            },
            dismissButton = {
                TextButton(onClick = { lookupWord = null }) { Text("关闭") }
            }
        )
    }

    if (showMoreMenu) {
        AlertDialog(
            onDismissRequest = { showMoreMenu = false },
            title = { Text("更多", style = AppleType.headline, color = palette.label) },
            text = {
                Column(modifier = Modifier.verticalScroll(rememberScrollState())) {
                    val items = listOf(
                        "小窗模式",
                        "书内搜索",
                        "添加书签",
                        "划线与笔记",
                        if (readingMode == ReadingMode.ORIGINAL) "手写批注" else "手写批注（原版模式）",
                        if (ttsController.isSpeaking) "停止听书" else "听书",
                        "生词本（${vocab.size}）",
                        "导出为 EPUB",
                        "导出为 TXT",
                        if (autoTurnSeconds == 0) "自动翻页：关" else "自动翻页：${autoTurnSeconds} 秒",
                        if (keepScreenOn) "屏幕常亮：开" else "屏幕常亮：关",
                        if (volumeKeysTurnPage) "音量键翻页：开" else "音量键翻页：关",
                        if (showClockBattery) "沉浸时钟电量：开" else "沉浸时钟电量：关"
                    )
                    items.forEach { label ->
                        Text(
                            label, style = AppleType.body, color = palette.tint,
                            modifier = Modifier.fillMaxWidth().clickable {
                                when {
                                    label == "小窗模式" -> { showMoreMenu = false; onEnterPip() }
                                    label == "书内搜索" -> { showMoreMenu = false; showSearchSheet = true }
                                    label == "添加书签" -> { showMoreMenu = false; onAddBookmark() }
                                    label == "划线与笔记" -> { showMoreMenu = false; showNotesSheet = true }
                                    label.startsWith("手写批注") -> {
                                        showMoreMenu = false
                                        if (readingMode == ReadingMode.ORIGINAL) inkMode = !inkMode
                                    }
                                    label == "听书" || label == "停止听书" -> {
                                        showMoreMenu = false
                                        if (ttsController.isSpeaking) {
                                            ttsController.stop()
                                        } else {
                                            val texts = editableParagraphs
                                                .filter { it.pageIndex >= currentPage }
                                                .take(120).map { it.text }
                                            if (texts.isNotEmpty()) ttsController.speak(texts)
                                        }
                                    }
                                    label.startsWith("生词本") -> { showMoreMenu = false; showVocabSheet = true }
                                    label == "导出为 EPUB" -> { showMoreMenu = false; onExportBook("EPUB") }
                                    label == "导出为 TXT" -> { showMoreMenu = false; onExportBook("TXT") }
                                    label.startsWith("自动翻页") -> {
                                        autoTurnSeconds = when (autoTurnSeconds) {
                                            0 -> 15; 15 -> 30; 30 -> 60; else -> 0
                                        }
                                    }
                                    label.startsWith("屏幕常亮") -> onKeepScreenOnChange(!keepScreenOn)
                                    label.startsWith("音量键翻页") -> onVolumeKeysChange(!volumeKeysTurnPage)
                                    label.startsWith("沉浸时钟") -> showClockBattery = !showClockBattery
                                }
                            }.padding(vertical = 13.dp)
                        )
                    }
                }
            },
            confirmButton = {
                TextButton(onClick = { showMoreMenu = false }) { Text("关闭") }
            }
        )
    }


    if (showNotesSheet) {
        val sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true)
        ModalBottomSheet(
            onDismissRequest = { showNotesSheet = false },
            sheetState = sheetState,
            shape = AppleLayout.sheetRadius,
            containerColor = palette.groupedBackground,
            dragHandle = { SheetGrabber(palette) }
        ) {
            Column(
                modifier = Modifier.fillMaxWidth().widthIn(max = 680.dp)
                    .align(Alignment.CenterHorizontally)
                    .padding(horizontal = 20.dp).padding(bottom = 24.dp),
                verticalArrangement = Arrangement.spacedBy(16.dp)
            ) {
                Text("划线与笔记", style = AppleType.title2, color = palette.label)
                if (highlights.isEmpty()) {
                    SheetEmptyText("长按选中文字，点颜色就能划线，点「笔记」写想法。", palette)
                } else {
                    LazyColumn(
                        modifier = Modifier.fillMaxWidth().heightIn(max = 560.dp)
                            .clip(AppleLayout.cardRadius)
                            .background(palette.card)
                            .border(0.5.dp, palette.separator, AppleLayout.cardRadius)
                    ) {
                        items(highlights, key = { it.id }) { highlight ->
                            Row(
                                modifier = Modifier.fillMaxWidth()
                                    .clickable(
                                        interactionSource = remember { MutableInteractionSource() },
                                        indication = null
                                    ) {
                                        jumpToPage(highlight.pageIndex)
                                        showNotesSheet = false
                                    }
                                    .padding(start = 16.dp, end = 8.dp, top = 12.dp, bottom = 12.dp),
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.spacedBy(12.dp)
                            ) {
                                Box(
                                    modifier = Modifier.width(4.dp).heightIn(min = 36.dp)
                                        .clip(RoundedCornerShape(2.dp))
                                        .background(Color(highlight.colorArgb))
                                )
                                Column(modifier = Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(4.dp)) {
                                    Text(highlight.selectedText, style = AppleType.body, color = palette.label, maxLines = 3, overflow = TextOverflow.Ellipsis)
                                    if (highlight.note.isNotBlank()) {
                                        Text(highlight.note, style = AppleType.footnote, color = palette.tint, maxLines = 2, overflow = TextOverflow.Ellipsis)
                                    }
                                    Text("第 ${highlight.pageIndex + 1} 页", style = AppleType.caption, color = palette.secondaryLabel)
                                }
                                ChromeIconButton(Icons.Default.Delete, "删除划线", palette) {
                                    onDeleteHighlight(highlight)
                                }
                            }
                            Hairline(palette)
                        }
                    }
                }
            }
        }
    }

    if (showVocabSheet) {
        val sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true)
        ModalBottomSheet(
            onDismissRequest = { showVocabSheet = false },
            sheetState = sheetState,
            shape = AppleLayout.sheetRadius,
            containerColor = palette.groupedBackground,
            dragHandle = { SheetGrabber(palette) }
        ) {
            Column(
                modifier = Modifier.fillMaxWidth().widthIn(max = 680.dp)
                    .align(Alignment.CenterHorizontally)
                    .padding(horizontal = 20.dp).padding(bottom = 24.dp),
                verticalArrangement = Arrangement.spacedBy(16.dp)
            ) {
                Text("生词本", style = AppleType.title2, color = palette.label)
                if (vocab.isEmpty()) {
                    SheetEmptyText("选中英文单词查词后，点「加入生词本」收藏。", palette)
                } else {
                    LazyColumn(
                        modifier = Modifier.fillMaxWidth().heightIn(max = 560.dp)
                            .clip(AppleLayout.cardRadius)
                            .background(palette.card)
                            .border(0.5.dp, palette.separator, AppleLayout.cardRadius)
                    ) {
                        items(vocab, key = { it.id }) { entry ->
                            Row(
                                modifier = Modifier.fillMaxWidth()
                                    .padding(start = 16.dp, end = 8.dp, top = 12.dp, bottom = 12.dp),
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.spacedBy(12.dp)
                            ) {
                                Column(modifier = Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(4.dp)) {
                                    Text(entry.word, style = AppleType.headline, color = palette.label)
                                    if (entry.definition.isNotBlank()) {
                                        Text(entry.definition, style = AppleType.footnote, color = palette.secondaryLabel, maxLines = 3, overflow = TextOverflow.Ellipsis)
                                    }
                                }
                                ChromeIconButton(Icons.Default.Delete, "删除生词", palette) {
                                    onDeleteVocab(entry)
                                }
                            }
                            Hairline(palette)
                        }
                    }
                }
            }
        }
    }


    if (showAaSheet) {
        val sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true)
        ModalBottomSheet(
            onDismissRequest = { showAaSheet = false },
            sheetState = sheetState,
            shape = AppleLayout.sheetRadius,
            containerColor = palette.groupedBackground,
            dragHandle = { SheetGrabber(palette) }
        ) {
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .widthIn(max = 680.dp)
                    .align(Alignment.CenterHorizontally)
                    .verticalScroll(rememberScrollState())
                    .padding(horizontal = 20.dp)
                    .padding(bottom = 32.dp),
                verticalArrangement = Arrangement.spacedBy(22.dp)
            ) {
                Text("排版与阅读", style = AppleType.title2, color = palette.label)
                if (readingMode == ReadingMode.ORIGINAL) {
                    Text(
                        "原版排版保留 PDF 原样：背景、文字颜色和亮度直接生效；字体、字号、边距和中英对照在「可编辑重排」模式生效。",
                        style = AppleType.footnote,
                        color = palette.secondaryLabel,
                        modifier = Modifier.padding(horizontal = 4.dp)
                    )
                }

                SettingsSection(title = "排版预设", palette = palette) {
                    Row(
                        modifier = Modifier.fillMaxWidth().padding(14.dp),
                        horizontalArrangement = Arrangement.spacedBy(10.dp)
                    ) {
                        val presets = listOf("小说", "双语学习", "教材", "大字护眼")
                        presets.forEach { name ->
                            Box(
                                modifier = Modifier.weight(1f)
                                    .clip(RoundedCornerShape(14.dp))
                                    .background(palette.fill)
                                    .clickable {
                                        when (name) {
                                            "小说" -> {
                                                onTypographyChange(
                                                    typography.copy(
                                                        fontFamily = ReaderFontFamily.LXGW_WENKAI,
                                                        fontSizeSp = 19f,
                                                        lineHeightMultiplier = 1.75f,
                                                        paragraphSpacingDp = 16f,
                                                        horizontalMarginDp = 48f,
                                                        bilingualInterleave = false
                                                    )
                                                )
                                                onBackgroundChange(BackgroundPreset.WARM_PAPER)
                                            }
                                            "双语学习" -> {
                                                onTypographyChange(
                                                    typography.copy(
                                                        fontFamily = ReaderFontFamily.MISANS,
                                                        fontSizeSp = 18f,
                                                        lineHeightMultiplier = 1.6f,
                                                        paragraphSpacingDp = 12f,
                                                        horizontalMarginDp = 44f,
                                                        bilingualInterleave = true
                                                    )
                                                )
                                                onBackgroundChange(BackgroundPreset.PURE_WHITE)
                                            }
                                            "教材" -> {
                                                onTypographyChange(
                                                    typography.copy(
                                                        fontFamily = ReaderFontFamily.MISANS,
                                                        fontSizeSp = 17f,
                                                        lineHeightMultiplier = 1.5f,
                                                        paragraphSpacingDp = 10f,
                                                        horizontalMarginDp = 36f,
                                                        bilingualInterleave = false
                                                    )
                                                )
                                                onBackgroundChange(BackgroundPreset.PURE_WHITE)
                                            }
                                            else -> {
                                                onTypographyChange(
                                                    typography.copy(
                                                        fontFamily = ReaderFontFamily.NOTO_SERIF_SC,
                                                        fontSizeSp = 23f,
                                                        lineHeightMultiplier = 1.85f,
                                                        paragraphSpacingDp = 18f,
                                                        horizontalMarginDp = 52f
                                                    )
                                                )
                                                onBackgroundChange(BackgroundPreset.EYE_GREEN)
                                            }
                                        }
                                    }
                                    .padding(vertical = 14.dp),
                                contentAlignment = Alignment.Center
                            ) {
                                Text(name, style = AppleType.subheadline, color = palette.tint)
                            }
                        }
                    }
                }

                SettingsSection(title = "字体", palette = palette) {
                    ReaderFontFamily.entries.forEachIndexed { index, family ->
                        if (index > 0) Hairline(palette)
                        val selected = typography.fontFamily == family
                        Row(
                            modifier = Modifier
                                .fillMaxWidth()
                                .heightIn(min = 56.dp)
                                .clickable(
                                    interactionSource = remember { MutableInteractionSource() },
                                    indication = null
                                ) {
                                    if (family == ReaderFontFamily.CUSTOM && customFamily == null) {
                                        fontPicker.launch(arrayOf("*/*"))
                                    } else {
                                        onTypographyChange(typography.copy(fontFamily = family))
                                    }
                                }
                                .padding(horizontal = 16.dp, vertical = 8.dp),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(12.dp)
                        ) {
                            Column(modifier = Modifier.weight(1f)) {
                                Text(
                                    if (family == ReaderFontFamily.CUSTOM && customFontName != null) customFontName else family.label,
                                    style = AppleType.body,
                                    color = palette.label,
                                    maxLines = 1,
                                    overflow = TextOverflow.Ellipsis
                                )
                                Text(
                                    when (family) {
                                        ReaderFontFamily.MISANS -> "小米 MiSans · 内置"
                                        ReaderFontFamily.APPLE_SANS -> "Inter 西文 + 系统中文，接近 SF / 苹方观感"
                                        ReaderFontFamily.CUSTOM ->
                                            if (customFamily == null) "点按导入 .ttf / .otf 字体文件（如你自己的苹果字体）"
                                            else "已导入的字体文件"
                                        else -> "系统字体"
                                    },
                                    style = AppleType.caption,
                                    color = palette.secondaryLabel
                                )
                            }
                            Text(
                                "永 Aa",
                                fontFamily = fontFamilyOf(family),
                                fontSize = 20.sp,
                                color = palette.label
                            )
                            if (selected) {
                                Icon(Icons.Default.Check, contentDescription = "已选", tint = palette.tint, modifier = Modifier.size(22.dp))
                            } else {
                                Spacer(Modifier.width(22.dp))
                            }
                        }
                    }
                    Hairline(palette)
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .heightIn(min = 52.dp)
                            .clickable(
                                interactionSource = remember { MutableInteractionSource() },
                                indication = null
                            ) { fontPicker.launch(arrayOf("*/*")) }
                            .padding(horizontal = 16.dp, vertical = 8.dp),
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Text("导入字体文件…", style = AppleType.body, color = palette.tint)
                    }
                }

                SettingsSection(title = "文字", palette = palette) {
                    SettingsRow(label = "字重", palette = palette) {
                        AppleSegmentedControl(
                            options = ReaderFontWeight.entries.map { it.label },
                            selectedIndex = ReaderFontWeight.entries.indexOf(typography.fontWeight),
                            palette = palette,
                            modifier = Modifier.width(340.dp),
                            onSelect = { onTypographyChange(typography.copy(fontWeight = ReaderFontWeight.entries[it])) }
                        )
                    }
                    Hairline(palette)
                    Column(
                        modifier = Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 12.dp),
                        verticalArrangement = Arrangement.spacedBy(10.dp)
                    ) {
                        Text("文字颜色", style = AppleType.body, color = palette.label)
                        FlowRow(
                            horizontalArrangement = Arrangement.spacedBy(14.dp),
                            verticalArrangement = Arrangement.spacedBy(12.dp)
                        ) {
                            val textColors = listOf(
                                0L to "跟随主题",
                                0xFF1A1A1AL to "墨黑",
                                0xFF4A4A4AL to "深灰",
                                0xFF5B4636L to "棕褐",
                                0xFF1F3A5FL to "藏蓝",
                                0xFF245C40L to "墨绿",
                                0xFF7A2E2EL to "暗红",
                                0xFFFFFFFFL to "纯白"
                            )
                            textColors.forEach { (argb, name) ->
                                val selected = typography.textColorArgb == argb
                                Column(
                                    horizontalAlignment = Alignment.CenterHorizontally,
                                    verticalArrangement = Arrangement.spacedBy(5.dp)
                                ) {
                                    Box(
                                        modifier = Modifier
                                            .size(44.dp)
                                            .clip(CircleShape)
                                            .background(if (argb == 0L) backgroundPreset.textColor else Color(argb))
                                            .border(
                                                width = if (selected) 2.5.dp else 0.5.dp,
                                                color = if (selected) palette.tint else palette.separator,
                                                shape = CircleShape
                                            )
                                            .clickable(
                                                interactionSource = remember { MutableInteractionSource() },
                                                indication = null
                                            ) { onTypographyChange(typography.copy(textColorArgb = argb)) },
                                        contentAlignment = Alignment.Center
                                    ) {
                                        if (selected) {
                                            Icon(
                                                Icons.Default.Check,
                                                contentDescription = "已选",
                                                tint = palette.tint,
                                                modifier = Modifier.size(20.dp)
                                            )
                                        }
                                    }
                                    Text(name, style = AppleType.caption, color = palette.secondaryLabel)
                                }
                            }
                        }
                    }
                    Hairline(palette)
                    Row(
                        modifier = Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 10.dp),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(12.dp)
                    ) {
                        StepperButton("A−", palette) {
                            onTypographyChange(typography.copy(fontSizeSp = (typography.fontSizeSp - 1f).coerceAtLeast(12f)))
                        }
                        Column(modifier = Modifier.weight(1f), horizontalAlignment = Alignment.CenterHorizontally) {
                            Text("${typography.fontSizeSp.toInt()}", style = AppleType.title3, color = palette.label)
                            Text("字号", style = AppleType.caption, color = palette.secondaryLabel)
                        }
                        StepperButton("A＋", palette) {
                            onTypographyChange(typography.copy(fontSizeSp = (typography.fontSizeSp + 1f).coerceAtMost(32f)))
                        }
                    }
                    Hairline(palette)
                    SliderRow(
                        label = "行距",
                        valueText = "%.1f×".format(typography.lineHeightMultiplier),
                        value = typography.lineHeightMultiplier,
                        range = 1.2f..2.2f,
                        palette = palette
                    ) { onTypographyChange(typography.copy(lineHeightMultiplier = it)) }
                    Hairline(palette)
                    SliderRow(
                        label = "段距",
                        valueText = "${typography.paragraphSpacingDp.toInt()}",
                        value = typography.paragraphSpacingDp,
                        range = 0f..32f,
                        palette = palette
                    ) { onTypographyChange(typography.copy(paragraphSpacingDp = it)) }
                    Hairline(palette)
                    SliderRow(
                        label = "页边距",
                        valueText = "${typography.horizontalMarginDp.toInt()}",
                        value = typography.horizontalMarginDp,
                        range = 12f..72f,
                        palette = palette
                    ) { onTypographyChange(typography.copy(horizontalMarginDp = it)) }
                    Hairline(palette)
                    SettingsRow(label = "两端对齐", palette = palette) {
                        AppleSwitch(
                            checked = typography.textAlign == ReaderTextAlign.JUSTIFY,
                            palette = palette
                        ) { checked ->
                            onTypographyChange(
                                typography.copy(
                                    textAlign = if (checked) ReaderTextAlign.JUSTIFY else ReaderTextAlign.LEFT
                                )
                            )
                        }
                    }
                    Hairline(palette)
                    SettingsRow(label = "连续滚动", palette = palette) {
                        AppleSwitch(checked = typography.continuousScroll, palette = palette) { checked ->
                            onTypographyChange(typography.copy(continuousScroll = checked))
                        }
                    }
                    Hairline(palette)
                    SettingsRow(label = "中英对照", palette = palette) {
                        AppleSwitch(checked = typography.bilingualInterleave, palette = palette) { checked ->
                            onTypographyChange(typography.copy(bilingualInterleave = checked))
                        }
                    }
                    Hairline(palette)
                    SettingsRow(label = "智能排版", palette = palette) {
                        AppleSwitch(checked = typography.smartTypesetting, palette = palette) { checked ->
                            onTypographyChange(typography.copy(smartTypesetting = checked))
                        }
                    }
                }

                SettingsSection(title = "页面", palette = palette) {
                    FlowRow(
                        modifier = Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 14.dp),
                        horizontalArrangement = Arrangement.spacedBy(16.dp),
                        verticalArrangement = Arrangement.spacedBy(14.dp)
                    ) {
                        BackgroundPreset.entries.filter { it != BackgroundPreset.CUSTOM }.forEach { preset ->
                            ThemeSwatch(
                                preset = preset,
                                selected = backgroundPreset == preset,
                                palette = palette,
                                onClick = { onBackgroundChange(preset) }
                            )
                        }
                    }
                    Hairline(palette)
                    SliderRow(
                        label = "亮度",
                        valueText = "${(brightness * 100).toInt()}%",
                        value = brightness,
                        range = 0.05f..1f,
                        palette = palette
                    ) { value ->
                        brightness = value
                        activity?.window?.let { window ->
                            val attrs = window.attributes
                            attrs.screenBrightness = value
                            window.attributes = attrs
                        }
                    }
                    Hairline(palette)
                    SettingsRow(label = "双页对开", palette = palette) {
                        AppleSwitch(checked = isDualPage, palette = palette) { dualPageOverride = it }
                    }
                }

                SettingsSection(title = "翻页", palette = palette) {
                    SettingsRow(label = "翻页方式", palette = palette) {
                        AppleSegmentedControl(
                            options = PageTurnMode.entries.map { it.label },
                            selectedIndex = PageTurnMode.entries.indexOf(pageTurnMode),
                            palette = palette,
                            modifier = Modifier.width(300.dp),
                            onSelect = { onPageTurnModeChange(PageTurnMode.entries[it]) }
                        )
                    }
                    Hairline(palette)
                    SettingsRow(label = "手写笔按键翻页", palette = palette) {
                        AppleSwitch(checked = stylusEnabled, palette = palette, onCheckedChange = onStylusToggle)
                    }
                }

                Text(
                    "MiSans 字体由小米提供；Inter、霞鹜文楷、思源宋体遵循 SIL Open Font License。苹果 SF Pro / 苹方因授权限制不内置，可通过「导入字体文件」使用你自己的字体。\n当前设备：" +
                                com.padreader.core.renderer.DeviceProfile.current().let {
                                    "${it.displayName} · ${it.brand.penLabel}已适配"
                                },
                    style = AppleType.caption,
                    color = palette.tertiaryLabel,
                    modifier = Modifier.padding(horizontal = 16.dp)
                )
            }
        }
    }

    if (showTocSheet) {
        var tocTab by remember { mutableIntStateOf(0) }
        val headings = remember(editableParagraphs) {
            editableParagraphs.filter { it.headingLevel > 0 }
        }
        val sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true)
        ModalBottomSheet(
            onDismissRequest = { showTocSheet = false },
            sheetState = sheetState,
            shape = AppleLayout.sheetRadius,
            containerColor = palette.groupedBackground,
            dragHandle = { SheetGrabber(palette) }
        ) {
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .widthIn(max = 680.dp)
                    .align(Alignment.CenterHorizontally)
                    .padding(horizontal = 20.dp)
                    .padding(bottom = 24.dp),
                verticalArrangement = Arrangement.spacedBy(16.dp)
            ) {
                Text("目录与书签", style = AppleType.title2, color = palette.label)
                AppleSegmentedControl(
                    options = listOf("目录", "书签"),
                    selectedIndex = tocTab,
                    palette = palette,
                    modifier = Modifier.fillMaxWidth(),
                    onSelect = { tocTab = it }
                )
                if (tocTab == 0) {
                    if (headings.isEmpty()) {
                        SheetEmptyText(
                            if (editableParagraphs.isEmpty()) "整书重排后，这里会按标题生成目录。"
                            else "这本书没有识别到标题。",
                            palette
                        )
                    } else {
                        LazyColumn(
                            modifier = Modifier.fillMaxWidth().heightIn(max = 520.dp)
                                .clip(AppleLayout.cardRadius)
                                .background(palette.card)
                                .border(0.5.dp, palette.separator, AppleLayout.cardRadius)
                        ) {
                            items(headings, key = { it.id }) { heading ->
                                Row(
                                    modifier = Modifier
                                        .fillMaxWidth()
                                        .heightIn(min = 52.dp)
                                        .clickable(
                                            interactionSource = remember { MutableInteractionSource() },
                                            indication = null
                                        ) {
                                            jumpToPage(heading.pageIndex)
                                            showTocSheet = false
                                        }
                                        .padding(horizontal = 16.dp, vertical = 10.dp),
                                    verticalAlignment = Alignment.CenterVertically,
                                    horizontalArrangement = Arrangement.spacedBy(12.dp)
                                ) {
                                    Text(
                                        heading.text.trim(),
                                        style = AppleType.body,
                                        color = if (heading.pageIndex == currentPage) palette.tint else palette.label,
                                        maxLines = 2,
                                        overflow = TextOverflow.Ellipsis,
                                        modifier = Modifier.weight(1f)
                                    )
                                    Text("${heading.pageIndex + 1}", style = AppleType.footnote, color = palette.secondaryLabel)
                                }
                                Hairline(palette)
                            }
                        }
                    }
                } else {
                    if (bookmarks.isEmpty()) {
                        SheetEmptyText("还没有书签。点右上角书签图标添加。", palette)
                    } else {
                        LazyColumn(
                            modifier = Modifier.fillMaxWidth().heightIn(max = 520.dp)
                                .clip(AppleLayout.cardRadius)
                                .background(palette.card)
                                .border(0.5.dp, palette.separator, AppleLayout.cardRadius)
                        ) {
                            items(bookmarks, key = { it.id }) { bookmark ->
                                Row(
                                    modifier = Modifier
                                        .fillMaxWidth()
                                        .heightIn(min = 52.dp)
                                        .clickable(
                                            interactionSource = remember { MutableInteractionSource() },
                                            indication = null
                                        ) {
                                            jumpToPage(bookmark.pageIndex)
                                            showTocSheet = false
                                        }
                                        .padding(start = 16.dp, end = 8.dp, top = 10.dp, bottom = 10.dp),
                                    verticalAlignment = Alignment.CenterVertically,
                                    horizontalArrangement = Arrangement.spacedBy(12.dp)
                                ) {
                                    Column(modifier = Modifier.weight(1f)) {
                                        Text(bookmark.label, style = AppleType.body, color = palette.label, maxLines = 1)
                                        Text("第 ${bookmark.pageIndex + 1} 页", style = AppleType.caption, color = palette.secondaryLabel)
                                    }
                                    ChromeIconButton(Icons.Default.Delete, "删除书签", palette) {
                                        onDeleteBookmark(bookmark)
                                    }
                                }
                                Hairline(palette)
                            }
                        }
                    }
                }
            }
        }
    }

    if (showSearchSheet) {
        var query by remember { mutableStateOf("") }
        val results = remember(query, editableParagraphs) {
            val q = query.trim()
            if (q.isEmpty()) emptyList()
            else editableParagraphs.filter { it.text.contains(q, ignoreCase = true) }.take(100)
        }
        val sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true)
        ModalBottomSheet(
            onDismissRequest = { showSearchSheet = false },
            sheetState = sheetState,
            shape = AppleLayout.sheetRadius,
            containerColor = palette.groupedBackground,
            dragHandle = { SheetGrabber(palette) }
        ) {
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .widthIn(max = 680.dp)
                    .align(Alignment.CenterHorizontally)
                    .padding(horizontal = 20.dp)
                    .padding(bottom = 24.dp),
                verticalArrangement = Arrangement.spacedBy(16.dp)
            ) {
                Text("书内搜索", style = AppleType.title2, color = palette.label)
                OutlinedTextField(
                    value = query,
                    onValueChange = { query = it },
                    placeholder = { Text("搜索全文", color = palette.tertiaryLabel) },
                    leadingIcon = { Icon(Icons.Default.Search, contentDescription = null, tint = palette.secondaryLabel) },
                    trailingIcon = {
                        if (query.isNotEmpty()) {
                            Icon(
                                Icons.Default.Close,
                                contentDescription = "清除",
                                tint = palette.secondaryLabel,
                                modifier = Modifier
                                    .size(22.dp)
                                    .clickable(
                                        interactionSource = remember { MutableInteractionSource() },
                                        indication = null
                                    ) { query = "" }
                            )
                        }
                    },
                    singleLine = true,
                    shape = RoundedCornerShape(12.dp),
                    colors = OutlinedTextFieldDefaults.colors(
                        focusedContainerColor = palette.fill,
                        unfocusedContainerColor = palette.fill,
                        focusedBorderColor = Color.Transparent,
                        unfocusedBorderColor = Color.Transparent,
                        focusedTextColor = palette.label,
                        unfocusedTextColor = palette.label,
                        cursorColor = palette.tint
                    ),
                    modifier = Modifier.fillMaxWidth()
                )
                when {
                    editableParagraphs.isEmpty() ->
                        SheetEmptyText("整书重排后才能搜索全文。", palette)
                    query.isBlank() ->
                        SheetEmptyText("输入关键词，搜索这本书的全部文字。", palette)
                    results.isEmpty() ->
                        SheetEmptyText("没有找到「${query.trim()}」。", palette)
                    else -> {
                        Text("找到 ${results.size} 处", style = AppleType.footnote, color = palette.secondaryLabel)
                        LazyColumn(
                            modifier = Modifier.fillMaxWidth().heightIn(max = 460.dp)
                                .clip(AppleLayout.cardRadius)
                                .background(palette.card)
                                .border(0.5.dp, palette.separator, AppleLayout.cardRadius)
                        ) {
                            items(results, key = { it.id }) { para ->
                                Row(
                                    modifier = Modifier
                                        .fillMaxWidth()
                                        .clickable(
                                            interactionSource = remember { MutableInteractionSource() },
                                            indication = null
                                        ) {
                                            jumpToPage(para.pageIndex)
                                            showSearchSheet = false
                                        }
                                        .padding(horizontal = 16.dp, vertical = 12.dp),
                                    horizontalArrangement = Arrangement.spacedBy(12.dp)
                                ) {
                                    Text(
                                        para.text.trim(),
                                        style = AppleType.callout,
                                        color = palette.label,
                                        maxLines = 3,
                                        overflow = TextOverflow.Ellipsis,
                                        modifier = Modifier.weight(1f)
                                    )
                                    Text("${para.pageIndex + 1}", style = AppleType.footnote, color = palette.secondaryLabel)
                                }
                                Hairline(palette)
                            }
                        }
                    }
                }
            }
        }
    }
}

@Composable
private fun SheetGrabber(palette: ApplePalette) {
    Box(
        modifier = Modifier
            .padding(top = 10.dp, bottom = 4.dp)
            .width(36.dp)
            .height(5.dp)
            .clip(RoundedCornerShape(2.5.dp))
            .background(palette.tertiaryLabel)
    )
}

@Composable
private fun SheetEmptyText(text: String, palette: ApplePalette) {
    Text(
        text,
        style = AppleType.body,
        color = palette.secondaryLabel,
        modifier = Modifier.padding(horizontal = 16.dp, vertical = 24.dp)
    )
}

@Composable
private fun ChromeIconButton(icon: ImageVector, description: String, palette: ApplePalette, onClick: () -> Unit) {
    val interaction = remember { MutableInteractionSource() }
    val pressed by interaction.collectIsPressedAsState()
    val scale by animateFloatAsState(
        targetValue = if (pressed) 0.9f else 1f,
        animationSpec = AppleMotion.press,
        label = "chromePress"
    )
    Box(
        modifier = Modifier
            .size(AppleLayout.minTouchTarget)
            .graphicsLayer { scaleX = scale; scaleY = scale }
            .clip(CircleShape)
            .background(if (pressed) palette.fill else Color.Transparent)
            .clickable(interactionSource = interaction, indication = null, onClick = onClick),
        contentAlignment = Alignment.Center
    ) {
        Icon(icon, contentDescription = description, tint = palette.tint, modifier = Modifier.size(24.dp))
    }
}

/** iOS segmented control: tertiary-fill track, raised selected segment. */
@Composable
private fun AppleSegmentedControl(
    options: List<String>,
    selectedIndex: Int,
    palette: ApplePalette,
    modifier: Modifier = Modifier,
    onSelect: (Int) -> Unit
) {
    Row(
        modifier = modifier
            .height(36.dp)
            .clip(RoundedCornerShape(10.dp))
            .background(palette.fill)
            .padding(2.dp),
        horizontalArrangement = Arrangement.spacedBy(2.dp)
    ) {
        options.forEachIndexed { index, label ->
            val selected = index == selectedIndex
            Box(
                modifier = Modifier
                    .weight(1f)
                    .fillMaxHeight() 2.dp else 0.dp, RoundedCornerShape(8.dp), clip = false)
                    .clip(RoundedCornerShape(8.dp))
                    .background(if (selected) palette.card else Color.Transparent)
                    .clickable(
                        interactionSource = remember { MutableInteractionSource() },
                        indication = null
                    ) { onSelect(index) },
                contentAlignment = Alignment.Center
            ) {
                Text(
                    label,
                    style = if (selected) AppleType.captionSemibold else AppleType.caption,
                    color = palette.label,
                    maxLines = 1
                )
            }
        }
    }
}

@Composable
private fun SettingsSection(title: String, palette: ApplePalette, content: @Composable ColumnScope.() -> Unit) {
    Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
        Text(
            title,
            style = AppleType.footnote,
            color = palette.secondaryLabel,
            modifier = Modifier.padding(start = 16.dp)
        )
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .clip(AppleLayout.cardRadius)
                .background(palette.card)
                .border(0.5.dp, palette.separator, AppleLayout.cardRadius),
            content = content
        )
    }
}

@Composable
private fun SettingsRow(label: String, palette: ApplePalette, trailing: @Composable () -> Unit) {
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .heightIn(min = 52.dp)
            .padding(horizontal = 16.dp, vertical = 8.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.SpaceBetween
    ) {
        Text(label, style = AppleType.body, color = palette.label)
        trailing()
    }
}

@Composable
private fun SliderRow(
    label: String,
    valueText: String,
    value: Float,
    range: ClosedFloatingPointRange<Float>,
    palette: ApplePalette,
    onValueChange: (Float) -> Unit
) {
    Row(
        modifier = Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 8.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(12.dp)
    ) {
        Text(label, style = AppleType.body, color = palette.label, modifier = Modifier.width(52.dp))
        Slider(
            value = value,
            onValueChange = onValueChange,
            valueRange = range,
            colors = SliderDefaults.colors(
                thumbColor = palette.card,
                activeTrackColor = palette.tint,
                inactiveTrackColor = palette.fill
            ),
            modifier = Modifier.weight(1f).height(28.dp)
        )
        Text(
            valueText,
            style = AppleType.footnote,
            color = palette.secondaryLabel,
            modifier = Modifier.width(40.dp),
            textAlign = TextAlign.End
        )
    }
}

@Composable
private fun AppleSwitch(checked: Boolean, palette: ApplePalette, onCheckedChange: (Boolean) -> Unit) {
    Switch(
        checked = checked,
        onCheckedChange = onCheckedChange,
        colors = SwitchDefaults.colors(
            checkedThumbColor = Color.White,
            checkedTrackColor = Color(0xFF34C759),
            uncheckedThumbColor = Color.White,
            uncheckedTrackColor = palette.fill
        )
    )
}

@Composable
private fun Hairline(palette: ApplePalette) {
    HorizontalDivider(
        color = palette.separator,
        thickness = 0.5.dp,
        modifier = Modifier.padding(start = 16.dp)
    )
}

@Composable
private fun StepperButton(label: String, palette: ApplePalette, onClick: () -> Unit) {
    val interaction = remember { MutableInteractionSource() }
    val pressed by interaction.collectIsPressedAsState()
    val scale by animateFloatAsState(
        targetValue = if (pressed) 0.94f else 1f,
        animationSpec = AppleMotion.press,
        label = "stepperPress"
    )
    Box(
        modifier = Modifier
            .size(width = 64.dp, height = AppleLayout.minTouchTarget)
            .graphicsLayer { scaleX = scale; scaleY = scale }
            .clip(RoundedCornerShape(12.dp))
            .background(palette.fill)
            .clickable(interactionSource = interaction, indication = null, onClick = onClick),
        contentAlignment = Alignment.Center
    ) {
        Text(label, style = AppleType.headline, color = palette.label)
    }
}

@Composable
private fun ThemeSwatch(preset: BackgroundPreset, selected: Boolean, palette: ApplePalette, onClick: () -> Unit) {
    Column(horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.spacedBy(6.dp)) {
        Box(
            modifier = Modifier
                .size(52.dp)
                .clip(CircleShape)
                .background(preset.bgColor)
                .border(
                    width = if (selected) 2.5.dp else 0.5.dp,
                    color = if (selected) palette.tint else palette.separator,
                    shape = CircleShape
                )
                .clickable(
                    interactionSource = remember { MutableInteractionSource() },
                    indication = null,
                    onClick = onClick
                ),
            contentAlignment = Alignment.Center
        ) {
            if (selected) {
                Icon(Icons.Default.Check, contentDescription = "已选", tint = palette.tint, modifier = Modifier.size(22.dp))
            } else {
                Text("Aa", style = AppleType.callout, color = preset.textColor)
            }
        }
        Text(preset.displayName, style = AppleType.caption, color = palette.secondaryLabel)
    }
}

@Composable
private fun PrimaryPillButton(label: String, palette: ApplePalette, enabled: Boolean, onClick: () -> Unit) {
    val interaction = remember { MutableInteractionSource() }
    val pressed by interaction.collectIsPressedAsState()
    val scale by animateFloatAsState(
        targetValue = if (pressed) 0.96f else 1f,
        animationSpec = AppleMotion.press,
        label = "primaryPress"
    )
    Box(
        modifier = Modifier
            .heightIn(min = 50.dp)
            .graphicsLayer { scaleX = scale; scaleY = scale }
            .clip(RoundedCornerShape(25.dp))
            .background(if (enabled) palette.tint else palette.fill)
            .clickable(interactionSource = interaction, indication = null, enabled = enabled, onClick = onClick)
            .padding(horizontal = 28.dp),
        contentAlignment = Alignment.Center
    ) {
        Text(label, style = AppleType.headline, color = if (enabled) Color.White else palette.secondaryLabel)
    }
}

@Composable
private fun SecondaryPillButton(
    label: String,
    icon: ImageVector,
    palette: ApplePalette,
    enabled: Boolean,
    onClick: () -> Unit
) {
    val interaction = remember { MutableInteractionSource() }
    val pressed by interaction.collectIsPressedAsState()
    val scale by animateFloatAsState(
        targetValue = if (pressed) 0.96f else 1f,
        animationSpec = AppleMotion.press,
        label = "secondaryPress"
    )
    Row(
        modifier = Modifier
            .height(36.dp)
            .graphicsLayer { scaleX = scale; scaleY = scale }
            .clip(RoundedCornerShape(18.dp))
            .background(palette.fill)
            .clickable(interactionSource = interaction, indication = null, enabled = enabled, onClick = onClick)
            .padding(horizontal = 14.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(5.dp)
    ) {
        Icon(
            icon,
            contentDescription = null,
            tint = if (enabled) palette.tint else palette.tertiaryLabel,
            modifier = Modifier.size(16.dp)
        )
        Text(
            label,
            style = AppleType.captionSemibold,
            color = if (enabled) palette.tint else palette.tertiaryLabel,
            maxLines = 1
        )
    }
}

@Composable
private fun ReflowPageColumn(
    pageIndex: Int?,
    blocks: List<DisplayBlock>,
    typography: ReflowTypographyConfig,
    fontFamily: FontFamily,
    backgroundPreset: BackgroundPreset,
    scrollable: Boolean,
    highlights: List<HighlightEntity> = emptyList(),
    headerText: String? = null,
    imageBaseDir: String? = null,
    modifier: Modifier = Modifier
) {
    val align = when (typography.textAlign) {
        ReaderTextAlign.LEFT -> TextAlign.Start
        ReaderTextAlign.JUSTIFY -> TextAlign.Justify
    }
    val bodyWeight = when (typography.fontWeight) {
        ReaderFontWeight.LIGHT -> FontWeight.Light
        ReaderFontWeight.NORMAL -> FontWeight.Normal
        ReaderFontWeight.MEDIUM -> FontWeight.Medium
        ReaderFontWeight.SEMIBOLD -> FontWeight.SemiBold
        ReaderFontWeight.BOLD -> FontWeight.Bold
    }
    val textColor = if (typography.textColorArgb != 0L) Color(typography.textColorArgb)
        else backgroundPreset.textColor

    @Composable
    fun BlockText(block: DisplayBlock) {
        val imageName = block.text.trim()
            .removePrefix("[[IMG:").removeSuffix("]]")
            .takeIf { block.text.trim().startsWith("[[IMG:") }
        if (imageName != null && imageBaseDir != null) {
            val bitmap = remember(imageName, imageBaseDir) {
                runCatching {
                    android.graphics.BitmapFactory.decodeFile(
                        java.io.File(imageBaseDir, imageName).absolutePath
                    )
                }.getOrNull()
            }
            if (bitmap != null) {
                Image(
                    bitmap = bitmap.asImageBitmap(),
                    contentDescription = null,
                    contentScale = ContentScale.Fit,
                    modifier = Modifier
                        .fillMaxWidth()
                        .heightIn(max = 520.dp)
                        .padding(vertical = 12.dp)
                        .clip(RoundedCornerShape(12.dp))
                )
                return
            }
        }
        val isHeading = block.headingLevel > 0
        val formatted = if (block.indent && !isHeading) "　　" + block.text.trimStart() else block.text
        Text(
            text = annotatedWithHighlights(formatted, highlights),
            color = if (block.isChineseSentence) textColor.copy(alpha = 0.74f) else textColor,
            fontFamily = fontFamily,
            fontWeight = if (isHeading) FontWeight.Bold else bodyWeight,
            textAlign = if (isHeading) TextAlign.Center else align,
            fontSize = when {
                isHeading -> (typography.fontSizeSp * 1.38f).sp
                block.isChineseSentence -> (typography.fontSizeSp * 0.96f).sp
                else -> typography.fontSizeSp.sp
            },
            lineHeight = (typography.fontSizeSp * typography.lineHeightMultiplier).sp,
            modifier = Modifier
                .fillMaxWidth()
                .padding(
                    start = if (block.isChineseSentence) 14.dp else 0.dp,
                    top = if (isHeading) 16.dp else 0.dp,
                    bottom = block.spacingAfterDp.dp
                )
        )
    }

    Column(modifier = modifier) {
        if (!headerText.isNullOrBlank() && !scrollable) {
            Text(
                text = headerText,
                color = textColor.copy(alpha = 0.45f),
                fontSize = 12.sp,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(horizontal = typography.horizontalMarginDp.dp)
                    .padding(top = 10.dp)
            )
        }
        if (scrollable) {
            LazyColumn(
                modifier = Modifier.weight(1f).fillMaxWidth(),
                contentPadding = PaddingValues(
                    horizontal = typography.horizontalMarginDp.dp,
                    vertical = typography.verticalMarginDp.dp
                )
            ) {
                items(blocks, key = { it.id }) { block -> BlockText(block) }
            }
        } else {
            // Paged mode: exactly one screen page, clipped, never scrolls.
            Column(
                modifier = Modifier
                    .weight(1f)
                    .fillMaxWidth()
                    .clipToBounds()
                    .padding(
                        horizontal = typography.horizontalMarginDp.dp,
                        vertical = typography.verticalMarginDp.dp
                    )
            ) {
                blocks.forEach { block -> BlockText(block) }
            }
        }
        if (pageIndex != null) {
            Text(
                text = "第 ${pageIndex + 1} 页",
                color = textColor.copy(alpha = 0.45f),
                fontSize = 12.sp,
                textAlign = TextAlign.Center,
                modifier = Modifier.fillMaxWidth().padding(bottom = 8.dp)
            )
        }
    }
}

/** One display unit: a paragraph, a heading, or one bilingual sentence. */
private data class DisplayBlock(
    val id: String,
    val text: String,
    val headingLevel: Int,
    val pageIndex: Int,
    val isChineseSentence: Boolean = false,
    val indent: Boolean = false,
    val spacingAfterDp: Float = 14f
)

private data class Pagination(
    val leftPages: List<List<DisplayBlock>>,
    val rightPages: List<List<DisplayBlock>>
)

/**
 * Turn extracted paragraphs into display blocks. With bilingual interleave
 * on, an English paragraph followed by its Chinese translation is paired
 * sentence by sentence: English sentence, Chinese sentence, and so on.
 */
private fun buildDisplayBlocks(
    paragraphs: List<EditableParagraph>,
    interleave: Boolean,
    smart: Boolean
): List<DisplayBlock> {
    fun cleaned(para: EditableParagraph): String =
        if (smart) SmartTypesetter.cleanText(para.text, para.headingLevel > 0) else para.text.trim()

    val blocks = mutableListOf<DisplayBlock>()
    var i = 0
    while (i < paragraphs.size) {
        val para = paragraphs[i]
        val next = paragraphs.getOrNull(i + 1)
        val paraText = cleaned(para)
        if (paraText.isBlank()) {
            i++
            continue
        }
        val canPair = interleave && next != null &&
            para.headingLevel == 0 && next.headingLevel == 0 &&
            !SmartTypesetter.isChineseDominant(paraText) &&
            SmartTypesetter.isChineseDominant(cleaned(next))
        if (canPair && next != null) {
            val english = splitEnglishSentences(paraText)
            val chinese = splitChineseSentences(cleaned(next))
            val pairs = maxOf(english.size, chinese.size)
            for (index in 0 until pairs) {
                if (index < english.size) {
                    blocks.add(
                        DisplayBlock(
                            id = "${para.id}_en$index",
                            text = english[index],
                            headingLevel = 0,
                            pageIndex = para.pageIndex,
                            spacingAfterDp = 5f
                        )
                    )
                }
                if (index < chinese.size) {
                    blocks.add(
                        DisplayBlock(
                            id = "${next.id}_zh$index",
                            text = chinese[index],
                            headingLevel = 0,
                            pageIndex = next.pageIndex,
                            isChineseSentence = true,
                            spacingAfterDp = 16f
                        )
                    )
                }
            }
            i += 2
        } else {
            blocks.add(
                DisplayBlock(
                    id = para.id,
                    text = paraText,
                    headingLevel = para.headingLevel,
                    pageIndex = para.pageIndex,
                    indent = SmartTypesetter.isChineseDominant(paraText),
                    spacingAfterDp = if (para.headingLevel > 0) 10f else 14f
                )
            )
            i++
        }
    }
    return blocks
}

private fun splitEnglishSentences(text: String): List<String> {
    // Protect abbreviations and initials from being treated as sentence ends.
    val protected = text
        .replace(Regex("(?i)\\b(Mr|Mrs|Ms|Dr|St|Prof|Sr|Jr|vs|etc)\\."), "$1\u0001")
        .replace(Regex("\\b([A-Z])\\.(?=[A-Z])"), "$1\u0001")
        .replace(Regex("(\\d)\\.(\\d)"), "$1\u0001$2")
    return protected
        .split(Regex("(?<=[.!?])\\s+(?=[\"“'‘(A-Z0-9])"))
        .map { it.replace('\u0001', '.').trim() }
        .filter { it.isNotEmpty() }
}

private fun splitChineseSentences(text: String): List<String> {
    val sentences = mutableListOf<String>()
    val current = StringBuilder()
    for (ch in text) {
        current.append(ch)
        if (ch in "。！？；…") {
            sentences.add(current.toString().trim())
            current.clear()
        }
    }
    if (current.isNotBlank()) sentences.add(current.toString().trim())
    // Closing quotes belong to the sentence before them.
    val merged = mutableListOf<String>()
    for (sentence in sentences) {
        if ((sentence == "”" || sentence == "’" || sentence == "」") && merged.isNotEmpty()) {
            merged[merged.lastIndex] = merged.last() + sentence
        } else {
            merged.add(sentence)
        }
    }
    return merged.filter { it.isNotEmpty() }
}

/**
 * Pack display blocks into screen pages for the whole book. Heights are
 * estimated from character widths (fast enough to re-paginate a full book
 * on every font change) with a safety margin so a page never overflows.
 * A block that does not fit moves to the next page; a long block splits
 * across pages with widow/orphan control (never one stranded line).
 */
private fun paginateBlocksEstimated(
    blocks: List<DisplayBlock>,
    textWidthDp: Float,
    textHeightDp: Float,
    typography: ReflowTypographyConfig,
    fontScale: Float
): List<List<DisplayBlock>> {
    if (blocks.isEmpty() || textHeightDp <= 0f) return listOf(emptyList())
    val capacity = textHeightDp * 0.94f
    val lineHeightDp = typography.fontSizeSp * typography.lineHeightMultiplier * fontScale

    fun charWidthEm(ch: Char): Float = when {
        ch == ' ' -> 0.28f
        SmartTypesetter.isCjk(ch) -> 1.0f
        ch in "，。！？；：、…—《》「」『』" -> 1.0f
        ch in "“”‘’" -> 0.55f
        ch.isUpperCase() -> 0.68f
        ch.isDigit() -> 0.56f
        ch in ".,:;!?'" -> 0.32f
        ch in "iljtfI.," -> 0.34f
        ch in "mwMW" -> 0.86f
        else -> 0.52f
    }

    fun estimatedHeight(block: DisplayBlock, text: String = block.text): Float {
        if (text.trim().startsWith("[[IMG:")) return 340f
        val fontSize = when {
            block.headingLevel > 0 -> typography.fontSizeSp * 1.38f
            block.isChineseSentence -> typography.fontSizeSp * 0.96f
            else -> typography.fontSizeSp
        } * fontScale
        val indentDp = (if (block.isChineseSentence) 14f else 0f) +
            if (block.indent && block.headingLevel == 0) fontSize * 2f else 0f
        val availableWidth = (textWidthDp - indentDp).coerceAtLeast(1f)
        val textWidth = text.sumOf { charWidthEm(it).toDouble() }.toFloat() * fontSize
        // Word wrap wastes a little of each line; headings are centred.
        val lines = kotlin.math.ceil(textWidth * 1.06f / availableWidth)
            .toInt().coerceAtLeast(1)
        val extra = block.spacingAfterDp + if (block.headingLevel > 0) 16f else 0f
        return lines * lineHeightDp + extra
    }

    val pages = mutableListOf<List<DisplayBlock>>()
    var current = mutableListOf<DisplayBlock>()
    var remaining = capacity

    fun newPage() {
        if (current.isNotEmpty()) pages.add(current)
        current = mutableListOf()
        remaining = capacity
    }

    for (block in blocks) {
        var rest = block
        while (true) {
            val height = estimatedHeight(rest)
            when {
                height <= remaining -> {
                    current.add(rest)
                    remaining -= height
                    break
                }
                remaining < lineHeightDp * 2.2f && current.isNotEmpty() -> newPage()
                height <= capacity && current.isNotEmpty() -> newPage()
                else -> {
                    var low = 1
                    var high = rest.text.length
                    var best = 1
                    while (low <= high) {
                        val mid = (low + high) / 2
                        if (estimatedHeight(rest, rest.text.substring(0, mid)) <= remaining) {
                            best = mid
                            low = mid + 1
                        } else {
                            high = mid - 1
                        }
                    }
                    val remainderText = rest.text.substring(best)
                    if (remainderText.isNotBlank() &&
                        estimatedHeight(rest, remainderText) < lineHeightDp * 1.6f &&
                        best > 40
                    ) {
                        var lo = 1
                        var hi = best
                        var adjusted = best
                        val target = remaining - lineHeightDp
                        while (lo <= hi) {
                            val mid = (lo + hi) / 2
                            if (estimatedHeight(rest, rest.text.substring(0, mid)) <= target) {
                                adjusted = mid
                                lo = mid + 1
                            } else {
                                hi = mid - 1
                            }
                        }
                        if (adjusted in 1 until best) best = adjusted
                    }
                    val windowStart = (best - 40).coerceAtLeast(1)
                    val breakAt = rest.text.substring(windowStart, best)
                        .lastIndexOfAny(charArrayOf(' ', '。', '，', '.', ','))
                    if (breakAt > 0) best = windowStart + breakAt + 1

                    val head = rest.copy(
                        id = rest.id + "_a",
                        text = rest.text.substring(0, best).trim(),
                        spacingAfterDp = 0f
                    )
                    if (head.text.isNotEmpty()) current.add(head)
                    val tailText = rest.text.substring(best).trim()
                    newPage()
                    if (tailText.isEmpty()) break
                    rest = rest.copy(id = rest.id + "_b", text = tailText, indent = false)
                }
            }
        }
    }
    if (current.isNotEmpty() || pages.isEmpty()) pages.add(current)
    return pages
}

@Composable
private fun SelectionActionBar(
    palette: ApplePalette,
    onHighlight: (Long) -> Unit,
    onNote: () -> Unit,
    onLookup: () -> Unit,
    onCopy: () -> Unit,
    modifier: Modifier = Modifier
) {
    Row(
        modifier = modifier
            .clip(AppleLayout.chromeRadius)
            .background(palette.chrome)
            .border(0.5.dp, palette.separator, AppleLayout.chromeRadius)
            .padding(horizontal = 14.dp, vertical = 10.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(12.dp)
    ) {
        HighlightColors.forEach { color ->
            Box(
                modifier = Modifier.size(26.dp).clip(CircleShape)
                    .background(Color(color))
                    .border(0.5.dp, palette.separator, CircleShape)
                    .clickable { onHighlight(color) }
            )
        }
        Text("笔记", style = AppleType.subheadline, color = palette.tint,
            modifier = Modifier.clickable { onNote() }.padding(6.dp))
        Text("查词", style = AppleType.subheadline, color = palette.tint,
            modifier = Modifier.clickable { onLookup() }.padding(6.dp))
        Text("复制", style = AppleType.subheadline, color = palette.label,
            modifier = Modifier.clickable { onCopy() }.padding(6.dp))
    }
}

@Composable
private fun ClockBatteryOverlay(palette: ApplePalette, modifier: Modifier = Modifier) {
    val context = LocalContext.current
    var text by remember { mutableStateOf("") }
    LaunchedEffect(Unit) {
        while (true) {
            val time = java.text.SimpleDateFormat("HH:mm", java.util.Locale.getDefault())
                .format(java.util.Date())
            val battery = runCatching {
                val manager = context.getSystemService(android.content.Context.BATTERY_SERVICE)
                    as android.os.BatteryManager
                manager.getIntProperty(android.os.BatteryManager.BATTERY_PROPERTY_CAPACITY)
            }.getOrDefault(-1)
            text = if (battery >= 0) "$time · $battery%" else time
            kotlinx.coroutines.delay(20_000)
        }
    }
    Text(
        text,
        style = AppleType.footnote,
        color = palette.secondaryLabel,
        modifier = modifier
            .clip(RoundedCornerShape(10.dp))
            .background(palette.chrome.copy(alpha = 0.85f))
            .padding(horizontal = 10.dp, vertical = 5.dp)
    )
}
