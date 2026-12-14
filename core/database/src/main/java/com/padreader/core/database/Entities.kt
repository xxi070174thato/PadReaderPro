package com.padreader.core.database

import androidx.room.Entity
import androidx.room.PrimaryKey

@Entity(tableName = "books")
data class BookEntity(
    @PrimaryKey val id: String,
    val title: String,
    val uriString: String,
    val editablePdfPath: String? = null,
    val fileSizeBytes: Long,
    val totalPages: Int,
    val currentPage: Int = 0,
    val reflowBlockId: String? = null,
    val readingMode: String = "ORIGINAL",
    val lastReadAt: Long = System.currentTimeMillis(),
    val isFavorite: Boolean = false,
    val format: String = "PDF",
    val collection: String = "",
    val contentHash: String = "",
    val locatorParagraphId: String? = null,
    val locatorOffset: Int = 0
)

@Entity(tableName = "bookmarks", indices = [androidx.room.Index("bookId")])
data class BookmarkEntity(
    @PrimaryKey(autoGenerate = true) val id: Long = 0,
    val bookId: String,
    val pageIndex: Int,
    val reflowBlockId: String? = null,
    val label: String,
    val createdAt: Long = System.currentTimeMillis()
)

@Entity(tableName = "reflow_cache", primaryKeys = ["bookId", "pageIndex", "chunkIndex", "mode"])
data class ReflowCacheEntity(
    val bookId: String,
    val pageIndex: Int,
    val chunkIndex: Int = 0,
    val mode: String,
    val blocksJson: String,
    val confidence: Float,
    val updatedAt: Long = System.currentTimeMillis()
)

@Entity(tableName = "highlights", indices = [androidx.room.Index("bookId")])
data class HighlightEntity(
    @PrimaryKey(autoGenerate = true) val id: Long = 0,
    val bookId: String,
    val pageIndex: Int,
    val selectedText: String,
    val colorArgb: Long,
    val note: String = "",
    val createdAt: Long = System.currentTimeMillis()
)

@Entity(tableName = "annotations", primaryKeys = ["bookId", "pageIndex"])
data class AnnotationEntity(
    val bookId: String,
    val pageIndex: Int,
    val strokesJson: String,
    val updatedAt: Long = System.currentTimeMillis()
)

@Entity(tableName = "vocab")
data class VocabEntity(
    @PrimaryKey(autoGenerate = true) val id: Long = 0,
    val word: String,
    val phonetic: String = "",
    val definition: String = "",
    val translation: String = "",
    val bookTitle: String = "",
    val createdAt: Long = System.currentTimeMillis()
)

@Entity(tableName = "reading_stats", primaryKeys = ["date", "bookId"])
data class ReadingStatEntity(
    val date: String,
    val bookId: String,
    val seconds: Long = 0
)
