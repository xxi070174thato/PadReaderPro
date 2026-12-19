package com.padreader.feature.library

import android.content.Context
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.graphics.Color as AndroidColor
import android.graphics.pdf.PdfRenderer
import android.net.Uri
import android.os.ParcelFileDescriptor
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.clickable
import androidx.compose.foundation.combinedClickable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.interaction.collectIsPressedAsState
import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.grid.GridCells
import androidx.compose.foundation.lazy.grid.GridItemSpan
import androidx.compose.foundation.lazy.grid.LazyVerticalGrid
import androidx.compose.foundation.lazy.grid.items
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Add
import androidx.compose.material.icons.filled.Check
import androidx.compose.material.icons.filled.ChevronRight
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.filled.Favorite
import androidx.compose.material.icons.filled.FavoriteBorder
import androidx.compose.material.icons.filled.GridView
import androidx.compose.material.icons.filled.MenuBook
import androidx.compose.material.icons.filled.Search
import androidx.compose.material.icons.filled.ViewList
import androidx.compose.material3.HorizontalDivider
import androidx.compose.foundation.layout.heightIn
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Icon
import androidx.compose.material3.TextButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.OutlinedTextFieldDefaults
import androidx.compose.material3.Text
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.shadow
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalHapticFeedback
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.padreader.core.database.BookEntity
import com.padreader.core.database.ReadingStatEntity
import com.padreader.core.renderer.AppleLayout
import com.padreader.core.renderer.AppleMotion
import com.padreader.core.renderer.ApplePalette
import com.padreader.core.renderer.AppleType
import com.padreader.core.renderer.applePalette
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import java.io.File
import java.io.FileOutputStream

private enum class LibraryFilter(val label: String) { ALL("全部"), FAVORITES("收藏"), READING("在读") }
private enum class LibrarySort(val label: String) { RECENT("最近阅读"), TITLE("书名"), PROGRESS("进度") }

/**
 * Library modelled on Apple Books, per Apple HIG: Large Title, search field,
 * collection filter (全部 / 收藏 / 在读), sort and grid/list toggle, a
 * "continue reading" card, then covers with progress and favourite hearts.
 */
@Composable
fun LibraryScreen(
    books: List<BookEntity>,
    onImportPdf: (Uri) -> Unit,
    onOpenBook: (BookEntity) -> Unit,
    onToggleFavorite: (BookEntity) -> Unit,
    onRenameBook: (BookEntity, String) -> Unit = { _, _ -> },
    onSetCustomCover: (BookEntity, Uri) -> Unit = { _, _ -> },
    onResetCover: (BookEntity) -> Unit = {},
    stats: List<ReadingStatEntity> = emptyList(),
    onBatchImport: (List<Uri>) -> Unit = {},
    onDeleteBook: (BookEntity) -> Unit = {},
    onSetCollection: (BookEntity, String) -> Unit = { _, _ -> },
    onBackupExport: () -> Unit = {},
    onBackupImport: (Uri) -> Unit = {},
    wifiAddress: String? = null,
    onStartWifi: () -> Unit = {},
    onStopWifi: () -> Unit = {},
) {
    val palette = applePalette(isSystemInDarkTheme())
    val haptics = LocalHapticFeedback.current
    val picker = rememberLauncherForActivityResult(ActivityResultContracts.OpenDocument()) { uri ->
        if (uri != null) onImportPdf(uri)
    }
    val importPdf = {
        haptics.performHapticFeedback(HapticFeedbackType.TextHandleMove)
        picker.launch(arrayOf("*/*"))
    }

    var menuBook by remember { mutableStateOf<BookEntity?>(null) }
    var renameBook by remember { mutableStateOf<BookEntity?>(null) }
    var renameText by remember { mutableStateOf("") }
    var coverBook by remember { mutableStateOf<BookEntity?>(null) }
    var coverRefresh by remember { mutableIntStateOf(0) }
    val coverPicker = rememberLauncherForActivityResult(ActivityResultContracts.GetContent()) { uri ->
        val book = coverBook
        if (uri != null && book != null) {
            onSetCustomCover(book, uri)
            coverRefresh++
        }
        coverBook = null
    }

    var showLibraryMenu by remember { mutableStateOf(false) }
    var showStats by remember { mutableStateOf(false) }
    var showWifi by remember { mutableStateOf(false) }
    var collectionBook by remember { mutableStateOf<BookEntity?>(null) }
    var collectionText by remember { mutableStateOf("") }
    var deleteBookTarget by remember { mutableStateOf<BookEntity?>(null) }
    var selectMode by remember { mutableStateOf(false) }
    var selectedIds by remember { mutableStateOf<Set<String>>(emptySet()) }
    var collectionFilter by remember { mutableStateOf<String?>(null) }
    val batchPicker = rememberLauncherForActivityResult(
        ActivityResultContracts.OpenMultipleDocuments()
    ) { uris -> if (uris.isNotEmpty()) onBatchImport(uris) }
    val backupPicker = rememberLauncherForActivityResult(
        ActivityResultContracts.OpenDocument()
    ) { uri -> if (uri != null) onBackupImport(uri) }

    var query by remember { mutableStateOf("") }
    var filter by remember { mutableStateOf(LibraryFilter.ALL) }
    var sort by remember { mutableStateOf(LibrarySort.RECENT) }
    var listMode by remember { mutableStateOf(false) }

    val visibleBooks = remember(books, query, filter, sort, collectionFilter) {
        val filtered = books.filter { book ->
            val matchesQuery = query.isBlank() || book.title.contains(query.trim(), ignoreCase = true)
            val matchesCollection = collectionFilter == null || book.collection == collectionFilter
            val matchesFilter = matchesCollection && when (filter) {
                LibraryFilter.ALL -> true
                LibraryFilter.FAVORITES -> book.isFavorite
                LibraryFilter.READING -> book.currentPage > 0 &&
                    book.totalPages > 0 && book.currentPage < book.totalPages - 1
            }
            matchesQuery && matchesFilter
        }
        when (sort) {
            LibrarySort.RECENT -> filtered.sortedByDescending { it.lastReadAt }
            LibrarySort.TITLE -> filtered.sortedBy { it.title.lowercase() }
            LibrarySort.PROGRESS -> filtered.sortedByDescending { progressOf(it) }
        }
    }
    val showContinue = books.isNotEmpty() && query.isBlank() && filter == LibraryFilter.ALL

    Column(
        modifier = Modifier
            .fillMaxSize()
            .background(palette.groupedBackground)
            .statusBarsPadding()
    ) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(start = AppleLayout.screenMargin, end = AppleLayout.screenMargin, top = 16.dp, bottom = 8.dp),
            verticalAlignment = Alignment.Bottom,
            horizontalArrangement = Arrangement.SpaceBetween
        ) {
            Column {
                Text("书架", style = AppleType.largeTitle, color = palette.label)
                Text(
                    if (books.isEmpty()) "还没有书" else "共 ${books.size} 本",
                    style = AppleType.subheadline,
                    color = palette.secondaryLabel
                )
            }
            Row(
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(10.dp)
            ) {
                Box(
                    modifier = Modifier
                        .size(AppleLayout.minTouchTarget)
                        .clip(CircleShape)
                        .background(palette.fill)
                        .clickable(
                            interactionSource = remember { MutableInteractionSource() },
                            indication = null
                        ) { showLibraryMenu = true },
                    contentAlignment = Alignment.Center
                ) {
                    Text("···", style = AppleType.headline, color = palette.tint)
                }
                ImportButton(palette = palette, onClick = importPdf)
            }
        }

        if (books.isEmpty()) {
            EmptyLibrary(palette = palette, onImport = importPdf, modifier = Modifier.weight(1f))
        } else {
            // Search field, iOS style: filled rounded rect, no outline.
            OutlinedTextField(
                value = query,
                onValueChange = { query = it },
                placeholder = { Text("搜索书名", color = palette.tertiaryLabel) },
                leadingIcon = { Icon(Icons.Default.Search, contentDescription = null, tint = palette.secondaryLabel) },
                trailingIcon = {
                    if (query.isNotEmpty()) {
                        Icon(
                            Icons.Default.Close,
                            contentDescription = "清除搜索",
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
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(horizontal = AppleLayout.screenMargin, vertical = 8.dp)
            )

            val collections = books.map { it.collection }.filter { it.isNotBlank() }.distinct()
            if (collections.isNotEmpty()) {
                Row(
                    modifier = Modifier.fillMaxWidth()
                        .padding(horizontal = AppleLayout.screenMargin, vertical = 4.dp),
                    horizontalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    (listOf<String?>(null) + collections).forEach { name ->
                        val selected = collectionFilter == name
                        Box(
                            modifier = Modifier.clip(RoundedCornerShape(16.dp))
                                .background(if (selected) palette.tint else palette.fill)
                                .clickable { collectionFilter = name }
                                .padding(horizontal = 14.dp, vertical = 7.dp)
                        ) {
                            Text(
                                name ?: "全部书单",
                                style = AppleType.captionSemibold,
                                color = if (selected) Color.White else palette.label
                            )
                        }
                    }
                }
            }
            if (selectMode) {
                Row(
                    modifier = Modifier.fillMaxWidth()
                        .padding(horizontal = AppleLayout.screenMargin, vertical = 6.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(16.dp)
                ) {
                    Text("已选 ${selectedIds.size} 本", style = AppleType.headline, color = palette.label)
                    Spacer(Modifier.weight(1f))
                    Text("删除", style = AppleType.body, color = Color(0xFFD32F2F),
                        modifier = Modifier.clickable {
                            books.filter { it.id in selectedIds }.forEach(onDeleteBook)
                            selectedIds = emptySet(); selectMode = false
                        }.padding(6.dp))
                    Text("完成", style = AppleType.body, color = palette.tint,
                        modifier = Modifier.clickable { selectMode = false; selectedIds = emptySet() }.padding(6.dp))
                }
            }
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(horizontal = AppleLayout.screenMargin, vertical = 4.dp),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(12.dp)
            ) {
                LibrarySegmentedControl(
                    options = LibraryFilter.entries.map { it.label },
                    selectedIndex = LibraryFilter.entries.indexOf(filter),
                    palette = palette,
                    modifier = Modifier.width(240.dp),
                    onSelect = { filter = LibraryFilter.entries[it] }
                )
                Spacer(Modifier.weight(1f))
                // Sort pill: tap cycles 最近阅读 -> 书名 -> 进度.
                Row(
                    modifier = Modifier
                        .height(36.dp)
                        .clip(RoundedCornerShape(18.dp))
                        .background(palette.fill)
                        .clickable(
                            interactionSource = remember { MutableInteractionSource() },
                            indication = null
                        ) {
                            sort = LibrarySort.entries[(LibrarySort.entries.indexOf(sort) + 1) % LibrarySort.entries.size]
                        }
                        .padding(horizontal = 14.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(4.dp)
                ) {
                    Text(sort.label, style = AppleType.captionSemibold, color = palette.tint)
                    Icon(
                        Icons.Default.ChevronRight,
                        contentDescription = "切换排序",
                        tint = palette.tint,
                        modifier = Modifier.size(16.dp)
                    )
                }
                Box(
                    modifier = Modifier
                        .size(AppleLayout.minTouchTarget)
                        .clip(CircleShape)
                        .clickable(
                            interactionSource = remember { MutableInteractionSource() },
                            indication = null
                        ) { listMode = !listMode },
                    contentAlignment = Alignment.Center
                ) {
                    Icon(
                        if (listMode) Icons.Default.GridView else Icons.Default.ViewList,
                        contentDescription = if (listMode) "网格视图" else "列表视图",
                        tint = palette.tint,
                        modifier = Modifier.size(24.dp)
                    )
                }
            }

            if (visibleBooks.isEmpty()) {
                Box(
                    modifier = Modifier.weight(1f).fillMaxWidth(),
                    contentAlignment = Alignment.Center
                ) {
                    Column(horizontalAlignment = Alignment.CenterHorizontally) {
                        Text("没有找到书", style = AppleType.title3, color = palette.label)
                        Spacer(Modifier.height(6.dp))
                        Text(
                            when {
                                query.isNotBlank() -> "没有书名包含「${query.trim()}」的书。"
                                filter == LibraryFilter.FAVORITES -> "点封面上的爱心，把书加入收藏。"
                                filter == LibraryFilter.READING -> "读到一半的书会出现在这里。"
                                else -> "导入一本书开始阅读，支持 PDF、EPUB、TXT、MOBI 等格式。"
                            },
                            style = AppleType.body,
                            color = palette.secondaryLabel
                        )
                    }
                }
            } else if (listMode) {
                LazyColumn(
                    contentPadding = PaddingValues(
                        start = AppleLayout.screenMargin, end = AppleLayout.screenMargin,
                        top = 12.dp, bottom = 32.dp
                    ),
                    verticalArrangement = Arrangement.spacedBy(12.dp),
                    modifier = Modifier.fillMaxSize()
                ) {
                    if (showContinue) {
                        item {
                            ContinueReadingCard(
                                book = books.first(),
                                palette = palette,
                                onToggleFavorite = onToggleFavorite,
                                coverRefresh = coverRefresh,
                                onLongClick = { menuBook = books.first() }
                            ) { onOpenBook(books.first()) }
                        }
                    }
                    items(visibleBooks, key = { it.id }) { book ->
                        BookListRow(
                            book = book,
                            palette = palette,
                            onToggleFavorite = onToggleFavorite,
                            coverRefresh = coverRefresh,
                            onLongClick = { menuBook = book }
                        ) {
                            if (selectMode) {
                                selectedIds = if (book.id in selectedIds) selectedIds - book.id else selectedIds + book.id
                            } else onOpenBook(book)
                        }
                    }
                }
            } else {
                LazyVerticalGrid(
                    columns = GridCells.Adaptive(minSize = 168.dp),
                    contentPadding = PaddingValues(
                        start = AppleLayout.screenMargin, end = AppleLayout.screenMargin,
                        top = 12.dp, bottom = 32.dp
                    ),
                    horizontalArrangement = Arrangement.spacedBy(28.dp),
                    verticalArrangement = Arrangement.spacedBy(32.dp),
                    modifier = Modifier.fillMaxSize()
                ) {
                    if (showContinue) {
                        item(span = { GridItemSpan(maxLineSpan) }) {
                            ContinueReadingCard(
                                book = books.first(),
                                palette = palette,
                                onToggleFavorite = onToggleFavorite,
                                coverRefresh = coverRefresh,
                                onLongClick = { menuBook = books.first() }
                            ) { onOpenBook(books.first()) }
                        }
                        item(span = { GridItemSpan(maxLineSpan) }) {
                            Text(
                                "全部书籍",
                                style = AppleType.title3,
                                color = palette.label,
                                modifier = Modifier.padding(top = 4.dp)
                            )
                        }
                    }
                    items(visibleBooks, key = { it.id }) { book ->
                        BookCard(
                            book = book,
                            palette = palette,
                            onToggleFavorite = onToggleFavorite,
                            coverRefresh = coverRefresh,
                            onLongClick = { menuBook = book }
                        ) {
                            if (selectMode) {
                                selectedIds = if (book.id in selectedIds) selectedIds - book.id else selectedIds + book.id
                            } else onOpenBook(book)
                        }
                    }
                }
            }
        }
    }

    // Long-press menu (HarmonyOS HIG parity): 52dp rows, hairline
    // separators, destructive delete in red separated at the bottom.
    menuBook?.let { book ->
        AlertDialog(
            onDismissRequest = { menuBook = null },
            title = { Text(book.title, style = AppleType.headline, color = palette.label, maxLines = 2, overflow = TextOverflow.Ellipsis) },
            text = {
                Column {
                    listOf("重命名", "更换封面", "恢复默认封面", "加入书单").forEachIndexed { index, label ->
                        if (index > 0) HorizontalDivider(color = palette.separator, thickness = 0.5.dp)
                        Text(
                            label,
                            style = AppleType.body,
                            color = palette.label,
                            modifier = Modifier
                                .fillMaxWidth()
                                .heightIn(min = 52.dp)
                                .clickable {
                                    menuBook = null
                                    when (label) {
                                        "重命名" -> { renameBook = book; renameText = book.title }
                                        "更换封面" -> { coverBook = book; coverPicker.launch("image/*") }
                                        "加入书单" -> { collectionBook = book; collectionText = book.collection }
                                        else -> { onResetCover(book); coverRefresh++ }
                                    }
                                }
                                .padding(vertical = 14.dp)
                        )
                    }
                    HorizontalDivider(color = palette.separator, thickness = 0.5.dp)
                    Spacer(Modifier.height(8.dp))
                    HorizontalDivider(color = palette.separator, thickness = 0.5.dp)
                    Text(
                        "删除书籍",
                        style = AppleType.body,
                        color = Color(0xFFD32F2F),
                        modifier = Modifier
                            .fillMaxWidth()
                            .heightIn(min = 52.dp)
                            .clickable {
                                menuBook = null
                                deleteBookTarget = book
                            }
                            .padding(vertical = 14.dp)
                    )
                }
            },
            confirmButton = {
                TextButton(onClick = { menuBook = null }) { Text("取消") }
            }
        )
    }
    renameBook?.let { book ->
        AlertDialog(
            onDismissRequest = { renameBook = null },
            title = { Text("重命名", style = AppleType.headline, color = palette.label) },
            text = {
                OutlinedTextField(
                    value = renameText,
                    onValueChange = { renameText = it },
                    singleLine = true,
                    label = { Text("书名") },
                    modifier = Modifier.fillMaxWidth()
                )
            },
            confirmButton = {
                TextButton(
                    onClick = {
                        val name = renameText.trim()
                        if (name.isNotEmpty()) onRenameBook(book, name)
                        renameBook = null
                    }
                ) { Text("保存") }
            },
            dismissButton = {
                TextButton(onClick = { renameBook = null }) { Text("取消") }
            }
        )
    }

    if (showLibraryMenu) {
        AlertDialog(
            onDismissRequest = { showLibraryMenu = false },
            title = { Text("书架", style = AppleType.headline, color = palette.label) },
            text = {
                Column {
                    listOf(
                        "阅读统计", "WiFi 传书", "批量导入", "多选管理",
                        "备份导出", "备份恢复"
                    ).forEach { label ->
                        Text(
                            label, style = AppleType.body, color = palette.tint,
                            modifier = Modifier.fillMaxWidth().clickable {
                                showLibraryMenu = false
                                when (label) {
                                    "阅读统计" -> showStats = true
                                    "WiFi 传书" -> { showWifi = true; onStartWifi() }
                                    "批量导入" -> batchPicker.launch(arrayOf("*/*"))
                                    "多选管理" -> { selectMode = true; selectedIds = emptySet() }
                                    "备份导出" -> onBackupExport()
                                    "备份恢复" -> backupPicker.launch(arrayOf("application/json", "*/*"))
                                }
                            }.padding(vertical = 13.dp)
                        )
                    }
                }
            },
            confirmButton = {
                TextButton(onClick = { showLibraryMenu = false }) { Text("关闭") }
            }
        )
    }

    if (showStats) {
        val today = java.text.SimpleDateFormat("yyyy-MM-dd", java.util.Locale.getDefault())
            .format(java.util.Date())
        val byDate = stats.groupBy { it.date }
            .mapValues { entry -> entry.value.sumOf { it.seconds } }
        val todaySeconds = byDate[today] ?: 0L
        val totalSeconds = byDate.values.sum()
        val last7 = (6 downTo 0).map { offset ->
            val cal = java.util.Calendar.getInstance()
            cal.add(java.util.Calendar.DAY_OF_YEAR, -offset)
            val key = java.text.SimpleDateFormat("yyyy-MM-dd", java.util.Locale.getDefault())
                .format(cal.time)
            key.takeLast(5) to (byDate[key] ?: 0L)
        }
        var streak = 0
        val cal = java.util.Calendar.getInstance()
        while (true) {
            val key = java.text.SimpleDateFormat("yyyy-MM-dd", java.util.Locale.getDefault())
                .format(cal.time)
            if ((byDate[key] ?: 0L) > 0) {
                streak++
                cal.add(java.util.Calendar.DAY_OF_YEAR, -1)
            } else break
        }
        val goalMinutes = 30
        AlertDialog(
            onDismissRequest = { showStats = false },
            title = { Text("阅读统计", style = AppleType.headline, color = palette.label) },
            text = {
                Column(verticalArrangement = Arrangement.spacedBy(14.dp)) {
                    Text(
                        "今日 ${todaySeconds / 60} 分钟 / 目标 $goalMinutes 分钟 · 连续阅读 $streak 天 · 累计 ${totalSeconds / 3600} 小时 ${(totalSeconds % 3600) / 60} 分钟",
                        style = AppleType.body, color = palette.label
                    )
                    ProgressBar(
                        progress = (todaySeconds / (goalMinutes * 60f)).coerceIn(0f, 1f),
                        palette = palette
                    )
                    val maxSeconds = last7.maxOfOrNull { it.second }?.coerceAtLeast(1L) ?: 1L
                    Row(
                        modifier = Modifier.fillMaxWidth().height(110.dp),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.Bottom
                    ) {
                        last7.forEach { (label, seconds) ->
                            Column(
                                horizontalAlignment = Alignment.CenterHorizontally,
                                verticalArrangement = Arrangement.spacedBy(6.dp)
                            ) {
                                Text("${seconds / 60}", style = AppleType.caption, color = palette.secondaryLabel)
                                Box(
                                    modifier = Modifier.width(26.dp)
                                        .height((70 * seconds / maxSeconds).toInt().coerceAtLeast(3).dp)
                                        .clip(RoundedCornerShape(6.dp))
                                        .background(palette.tint)
                                )
                                Text(label, style = AppleType.caption, color = palette.secondaryLabel)
                            }
                        }
                    }
                }
            },
            confirmButton = {
                TextButton(onClick = { showStats = false }) { Text("关闭") }
            }
        )
    }

    if (showWifi) {
        AlertDialog(
            onDismissRequest = { showWifi = false; onStopWifi() },
            title = { Text("WiFi 传书", style = AppleType.headline, color = palette.label) },
            text = {
                Text(
                    if (wifiAddress != null) {
                        "让电脑或手机连同一个 WiFi，浏览器打开：\n\n$wifiAddress\n\n选择书籍文件上传，就会出现在书架里。传完点关闭。"
                    } else "正在开启传书服务...",
                    style = AppleType.body, color = palette.label
                )
            },
            confirmButton = {
                TextButton(onClick = { showWifi = false; onStopWifi() }) { Text("关闭") }
            }
        )
    }


    collectionBook?.let { book ->
        AlertDialog(
            onDismissRequest = { collectionBook = null },
            title = { Text("加入书单", style = AppleType.headline, color = palette.label) },
            text = {
                OutlinedTextField(
                    value = collectionText,
                    onValueChange = { collectionText = it },
                    singleLine = true,
                    label = { Text("书单名，留空移出书单") },
                    modifier = Modifier.fillMaxWidth()
                )
            },
            confirmButton = {
                TextButton(onClick = {
                    onSetCollection(book, collectionText.trim())
                    collectionBook = null
                }) { Text("保存") }
            },
            dismissButton = {
                TextButton(onClick = { collectionBook = null }) { Text("取消") }
            }
        )
    }

    deleteBookTarget?.let { book ->
        AlertDialog(
            onDismissRequest = { deleteBookTarget = null },
            title = { Text("删除书籍", style = AppleType.headline, color = palette.label) },
            text = {
                Text(
                    "删除《${book.title}》？应用内的书籍副本、阅读进度、划线、笔记、书签和缓存会一起真删；外部原文件不受影响。",
                    style = AppleType.body, color = palette.label
                )
            },
            confirmButton = {
                TextButton(onClick = {
                    onDeleteBook(book)
                    deleteBookTarget = null
                }) { Text("删除") }
            },
            dismissButton = {
                TextButton(onClick = { deleteBookTarget = null }) { Text("取消") }
            }
        )
    }

}

@Composable
private fun LibrarySegmentedControl(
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
                    .fillMaxHeight()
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
private fun ImportButton(palette: ApplePalette, onClick: () -> Unit) {
    val interaction = remember { MutableInteractionSource() }
    val pressed by interaction.collectIsPressedAsState()
    val scale by animateFloatAsState(
        targetValue = if (pressed) 0.96f else 1f,
        animationSpec = AppleMotion.press,
        label = "importPress"
    )
    Row(
        modifier = Modifier
            .heightIn(min = AppleLayout.minTouchTarget)
            .graphicsLayer { scaleX = scale; scaleY = scale }
            .clip(RoundedCornerShape(22.dp))
            .background(palette.tint)
            .clickable(interactionSource = interaction, indication = null, onClick = onClick)
            .padding(horizontal = 18.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(6.dp)
    ) {
        Icon(Icons.Default.Add, contentDescription = null, tint = Color.White, modifier = Modifier.size(18.dp))
        Text("导入书籍", style = AppleType.headline, color = Color.White)
    }
}

@Composable
private fun EmptyLibrary(palette: ApplePalette, onImport: () -> Unit, modifier: Modifier = Modifier) {
    Box(modifier = modifier.fillMaxWidth(), contentAlignment = Alignment.Center) {
        Column(
            horizontalAlignment = Alignment.CenterHorizontally,
            modifier = Modifier.padding(horizontal = 40.dp)
        ) {
            Box(
                modifier = Modifier
                    .size(88.dp)
                    .clip(CircleShape)
                    .background(palette.fill),
                contentAlignment = Alignment.Center
            ) {
                Icon(
                    Icons.Default.MenuBook,
                    contentDescription = null,
                    tint = palette.secondaryLabel,
                    modifier = Modifier.size(40.dp)
                )
            }
            Spacer(Modifier.height(20.dp))
            Text("开始你的第一本书", style = AppleType.title2, color = palette.label)
            Spacer(Modifier.height(8.dp))
            Text(
                "导入 PDF、EPUB、TXT、MOBI、AZW3、FB2、DOCX、CBZ 等书籍，\n它会出现在这里，阅读进度会自动保存。",
                style = AppleType.body,
                color = palette.secondaryLabel
            )
            Spacer(Modifier.height(24.dp))
            ImportButton(palette = palette, onClick = onImport)
        }
    }
}

@Composable
private fun FavoriteButton(book: BookEntity, palette: ApplePalette, onToggleFavorite: (BookEntity) -> Unit) {
    Box(
        modifier = Modifier
            .size(AppleLayout.minTouchTarget)
            .clip(CircleShape)
            .clickable(
                interactionSource = remember { MutableInteractionSource() },
                indication = null
            ) { onToggleFavorite(book) },
        contentAlignment = Alignment.Center
    ) {
        Icon(
            if (book.isFavorite) Icons.Default.Favorite else Icons.Default.FavoriteBorder,
            contentDescription = if (book.isFavorite) "取消收藏" else "收藏",
            tint = if (book.isFavorite) Color(0xFFFF2D55) else palette.tertiaryLabel,
            modifier = Modifier.size(22.dp)
        )
    }
}

@Composable
@OptIn(ExperimentalFoundationApi::class)
private fun ContinueReadingCard(
    book: BookEntity,
    palette: ApplePalette,
    onToggleFavorite: (BookEntity) -> Unit,
    coverRefresh: Int = 0,
    onLongClick: () -> Unit = {},
    onClick: () -> Unit
) {
    val interaction = remember { MutableInteractionSource() }
    val pressed by interaction.collectIsPressedAsState()
    val scale by animateFloatAsState(
        targetValue = if (pressed) 0.985f else 1f,
        animationSpec = AppleMotion.press,
        label = "continuePress"
    )
    val progress = progressOf(book)
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .graphicsLayer { scaleX = scale; scaleY = scale }
            .clip(AppleLayout.cardRadius)
            .background(palette.card)
            .border(0.5.dp, palette.separator, AppleLayout.cardRadius)
            .combinedClickable(
                interactionSource = interaction,
                indication = null,
                onClick = onClick,
                onLongClick = onLongClick
            )
            .padding(20.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(20.dp)
    ) {
        BookCover(book = book, refreshKey = coverRefresh, modifier = Modifier.width(84.dp).height(118.dp))
        Column(modifier = Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(6.dp)) {
            Text("继续阅读", style = AppleType.captionSemibold, color = palette.tint)
            Text(book.title, style = AppleType.title3, color = palette.label, maxLines = 2, overflow = TextOverflow.Ellipsis)
            Text(
                "第 ${book.currentPage + 1} / ${book.totalPages} 页 · 已读 $progress%",
                style = AppleType.footnote,
                color = palette.secondaryLabel
            )
            Spacer(Modifier.height(4.dp))
            ProgressBar(progress = progress / 100f, palette = palette)
        }
        FavoriteButton(book = book, palette = palette, onToggleFavorite = onToggleFavorite)
    }
}

@Composable
@OptIn(ExperimentalFoundationApi::class)
private fun BookCard(
    book: BookEntity,
    palette: ApplePalette,
    onToggleFavorite: (BookEntity) -> Unit,
    coverRefresh: Int = 0,
    onLongClick: () -> Unit = {},
    onClick: () -> Unit
) {
    val interaction = remember { MutableInteractionSource() }
    val pressed by interaction.collectIsPressedAsState()
    val scale by animateFloatAsState(
        targetValue = if (pressed) 0.97f else 1f,
        animationSpec = AppleMotion.press,
        label = "bookPress"
    )
    val progress = progressOf(book)
    Column(
        modifier = Modifier
            .graphicsLayer { scaleX = scale; scaleY = scale }
            .combinedClickable(
                interactionSource = interaction,
                indication = null,
                onClick = onClick,
                onLongClick = onLongClick
            ),
        verticalArrangement = Arrangement.spacedBy(10.dp)
    ) {
        Box {
            BookCover(
                book = book,
                modifier = Modifier
                    .fillMaxWidth()
                    .aspectRatio(0.72f)
            )
            Box(modifier = Modifier.align(Alignment.TopEnd)) {
                FavoriteButton(book = book, palette = palette, onToggleFavorite = onToggleFavorite)
            }
            if (progress >= 100) {
                Row(
                    modifier = Modifier
                        .align(Alignment.BottomStart)
                        .padding(8.dp)
                        .clip(RoundedCornerShape(10.dp))
                        .background(Color.Black.copy(alpha = 0.55f))
                        .padding(horizontal = 8.dp, vertical = 3.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(3.dp)
                ) {
                    Icon(Icons.Default.Check, contentDescription = null, tint = Color.White, modifier = Modifier.size(12.dp))
                    Text("已读完", style = AppleType.caption, color = Color.White)
                }
            }
        }
        Column(verticalArrangement = Arrangement.spacedBy(3.dp)) {
            Text(
                book.title,
                style = AppleType.subheadline,
                color = palette.label,
                maxLines = 2,
                overflow = TextOverflow.Ellipsis
            )
            Text(
                "第 ${book.currentPage + 1} / ${book.totalPages} 页 · $progress%",
                style = AppleType.caption,
                color = palette.secondaryLabel
            )
            ProgressBar(progress = progress / 100f, palette = palette)
        }
    }
}

@Composable
@OptIn(ExperimentalFoundationApi::class)
private fun BookListRow(
    book: BookEntity,
    palette: ApplePalette,
    onToggleFavorite: (BookEntity) -> Unit,
    coverRefresh: Int = 0,
    onLongClick: () -> Unit = {},
    onClick: () -> Unit
) {
    val progress = progressOf(book)
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .clip(AppleLayout.cardRadius)
            .background(palette.card)
            .border(0.5.dp, palette.separator, AppleLayout.cardRadius)
            .combinedClickable(
                interactionSource = remember { MutableInteractionSource() },
                indication = null,
                onClick = onClick,
                onLongClick = onLongClick
            )
            .padding(16.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(16.dp)
    ) {
        BookCover(book = book, refreshKey = coverRefresh, modifier = Modifier.width(52.dp).height(72.dp))
        Column(modifier = Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(4.dp)) {
            Text(book.title, style = AppleType.headline, color = palette.label, maxLines = 2, overflow = TextOverflow.Ellipsis)
            Text(
                "第 ${book.currentPage + 1} / ${book.totalPages} 页 · 已读 $progress%",
                style = AppleType.footnote,
                color = palette.secondaryLabel
            )
            ProgressBar(progress = progress / 100f, palette = palette)
        }
        FavoriteButton(book = book, palette = palette, onToggleFavorite = onToggleFavorite)
        Icon(Icons.Default.ChevronRight, contentDescription = null, tint = palette.tertiaryLabel, modifier = Modifier.size(20.dp))
    }
}

/**
 * Book cover: the PDF's own first page, chosen smartly. If the first page is
 * nearly blank (a common front-matter pattern), the next pages are checked
 * and the first page with real cover content wins. The chosen page is cached
 * as an image so the shelf stays fast. Falls back to a generated cover while
 * loading or if the file cannot be opened.
 */
@Composable
private fun BookCover(book: BookEntity, refreshKey: Int = 0, modifier: Modifier = Modifier) {
    val context = LocalContext.current
    var cover by remember(book.id) { mutableStateOf<Bitmap?>(null) }
    LaunchedEffect(book.id, book.uriString, refreshKey) {
        cover = withContext(Dispatchers.IO) { loadBookCover(context, book) }
    }
    val bitmap = cover
    if (bitmap != null) {
        Image(
            bitmap = bitmap.asImageBitmap(),
            contentDescription = book.title,
            contentScale = ContentScale.Crop,
            modifier = modifier
                .clip(AppleLayout.coverRadius)
                .border(0.5.dp, Color.Black.copy(alpha = 0.08f), AppleLayout.coverRadius)
        )
        return
    }
    val palettes = listOf(
        listOf(Color(0xFF5E5CE6), Color(0xFFBF5AF2)),
        listOf(Color(0xFF0A84FF), Color(0xFF64D2FF)),
        listOf(Color(0xFF30D158), Color(0xFF66D4CF)),
        listOf(Color(0xFFFF9F0A), Color(0xFFFF375F)),
        listOf(Color(0xFFAC8E68), Color(0xFF8E8E93)),
        listOf(Color(0xFF1C1C1E), Color(0xFF48484A))
    )
    val colors = palettes[(book.title.hashCode() and Int.MAX_VALUE) % palettes.size]
    val initial = book.title.trim().firstOrNull()?.toString() ?: "书"
    Box(
        modifier = modifier
            .clip(AppleLayout.coverRadius)
            .background(Brush.linearGradient(colors))
            .border(0.5.dp, Color.Black.copy(alpha = 0.08f), AppleLayout.coverRadius)
            .padding(14.dp)
    ) {
        Text(
            initial,
            style = AppleType.title1,
            color = Color.White.copy(alpha = 0.92f),
            modifier = Modifier.align(Alignment.TopStart)
        )
        Icon(
            Icons.Default.MenuBook,
            contentDescription = null,
            tint = Color.White.copy(alpha = 0.75f),
            modifier = Modifier.size(22.dp).align(Alignment.BottomStart)
        )
    }
}

// Covers display at ~84x118dp; decode sampled and cache in memory so
// shelf scrolling never re-decodes full-size images.
private val coverMemoryCache = object : android.util.LruCache<String, Bitmap>(8 * 1024) {
    override fun sizeOf(key: String, value: Bitmap): Int = value.byteCount / 1024
}

private fun decodeSampled(file: File, maxDim: Int = 420): Bitmap? {
    val bounds = BitmapFactory.Options().apply { inJustDecodeBounds = true }
    BitmapFactory.decodeFile(file.absolutePath, bounds)
    if (bounds.outWidth <= 0 || bounds.outHeight <= 0) return null
    var sample = 1
    while (bounds.outWidth / (sample * 2) >= maxDim ||
        bounds.outHeight / (sample * 2) >= maxDim
    ) sample *= 2
    return BitmapFactory.decodeFile(
        file.absolutePath,
        BitmapFactory.Options().apply { inSampleSize = sample }
    )
}

private fun loadBookCover(context: Context, book: BookEntity): Bitmap? {
    val custom = File(context.filesDir, "custom_covers/${book.id}.jpg")
    val cacheDir = File(context.cacheDir, "book_covers").apply { mkdirs() }
    val cacheFile = File(cacheDir, "${book.id}.jpg")
    // Stamp the key with the source file so replacing/resetting a cover
    // can never be masked by the in-memory cache.
    val source = when {
        custom.exists() && custom.length() > 0 -> custom
        cacheFile.exists() && cacheFile.length() > 0 -> cacheFile
        else -> null
    }
    val cacheKey = if (source == null) book.id else
        "${book.id}:${source.absolutePath}:${source.lastModified()}:${source.length()}"
    coverMemoryCache.get(cacheKey)?.let { if (!it.isRecycled) return it }
    if (source != null) {
        decodeSampled(source)?.let {
            coverMemoryCache.put(cacheKey, it)
            return it
        }
    }
    if (book.format != "PDF") return null
    var descriptor: ParcelFileDescriptor? = null
    var renderer: PdfRenderer? = null
    return try {
        descriptor = context.contentResolver.openFileDescriptor(Uri.parse(book.uriString), "r")
            ?: return null
        renderer = PdfRenderer(descriptor)
        val candidates = minOf(renderer.pageCount, 4)
        var best: Bitmap? = null
        var bestScore = -1f
        for (index in 0 until candidates) {
            val bitmap = renderer.openPage(index).use { page ->
                val rendered = Bitmap.createBitmap(420, 594, Bitmap.Config.ARGB_8888)
                rendered.eraseColor(AndroidColor.WHITE)
                page.render(rendered, null, null, PdfRenderer.Page.RENDER_MODE_FOR_DISPLAY)
                rendered
            }
            val score = coverContentScore(bitmap)
            // First page with real content wins; blank front matter is skipped.
            if (index == 0 && score > 0.02f) {
                best = bitmap
                break
            }
            if (score > bestScore) {
                bestScore = score
                best = bitmap
            }
            if (score > 0.08f) break
        }
        best?.also { chosen ->
            coverMemoryCache.put(cacheKey, chosen)
            runCatching {
                FileOutputStream(cacheFile).use { out ->
                    chosen.compress(Bitmap.CompressFormat.JPEG, 88, out)
                }
            }
        }
    } catch (e: Exception) {
        null
    } finally {
        runCatching { renderer?.close() }
        runCatching { descriptor?.close() }
    }
}

/** Fraction of sampled pixels that are not near-white, capped for dense pages. */
private fun coverContentScore(bitmap: Bitmap): Float {
    var content = 0
    var total = 0
    var y = 0
    while (y < bitmap.height) {
        var x = 0
        while (x < bitmap.width) {
            val pixel = bitmap.getPixel(x, y)
            val r = AndroidColor.red(pixel)
            val g = AndroidColor.green(pixel)
            val b = AndroidColor.blue(pixel)
            if (r < 235 || g < 235 || b < 235) content++
            total++
            x += 7
        }
        y += 7
    }
    return if (total == 0) 0f else content.toFloat() / total
}

@Composable
private fun ProgressBar(progress: Float, palette: ApplePalette) {
    Box(
        modifier = Modifier
            .fillMaxWidth()
            .height(4.dp)
            .clip(RoundedCornerShape(2.dp))
            .background(palette.fill)
    ) {
        Box(
            modifier = Modifier
                .fillMaxWidth(progress.coerceIn(0f, 1f))
                .fillMaxHeight()
                .clip(RoundedCornerShape(2.dp))
                .background(palette.tint)
        )
    }
}

private fun progressOf(book: BookEntity): Int =
    if (book.totalPages > 0) ((book.currentPage + 1) * 100 / book.totalPages).coerceIn(0, 100) else 0
