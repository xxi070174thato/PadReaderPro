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
    val isFavorite: Boolean = false
)

@Entity(tableName = "bookmarks")
data class BookmarkEntity(
    @PrimaryKey(autoGenerate = true) val id: Long = 0,
    val bookId: String,
    val pageIndex: Int,
    val reflowBlockId: String? = null,
    val label: String,
    val createdAt: Long = System.currentTimeMillis()
)

@Entity(tableName = "reflow_cache", primaryKeys = ["bookId", "pageIndex", "mode"])
data class ReflowCacheEntity(
    val bookId: String,
    val pageIndex: Int,
    val mode: String,
    val blocksJson: String,
    val confidence: Float,
    val updatedAt: Long = System.currentTimeMillis()
)
