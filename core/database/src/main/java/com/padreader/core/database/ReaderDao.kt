package com.padreader.core.database

import androidx.room.Dao
import androidx.room.Insert
import androidx.room.OnConflictStrategy
import androidx.room.Query
import kotlinx.coroutines.flow.Flow

@Dao
interface ReaderDao {
    @Query("SELECT * FROM books ORDER BY lastReadAt DESC")
    fun observeAllBooks(): Flow<List<BookEntity>>

    @Query("SELECT * FROM books WHERE id = :bookId")
    suspend fun getBook(bookId: String): BookEntity?

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun upsertBook(book: BookEntity)

    @Query("UPDATE books SET currentPage = :page, reflowBlockId = :blockId, readingMode = :mode, lastReadAt = :ts WHERE id = :bookId")
    suspend fun updateProgress(bookId: String, page: Int, blockId: String?, mode: String, ts: Long = System.currentTimeMillis())

    @Query("UPDATE books SET editablePdfPath = :path WHERE id = :bookId")
    suspend fun updateEditablePdfPath(bookId: String, path: String)

    @Query("UPDATE books SET isFavorite = :favorite WHERE id = :bookId")
    suspend fun updateFavorite(bookId: String, favorite: Boolean)

    @Query("SELECT * FROM bookmarks WHERE bookId = :bookId ORDER BY pageIndex ASC")
    fun observeBookmarks(bookId: String): Flow<List<BookmarkEntity>>

    @Insert
    suspend fun insertBookmark(bookmark: BookmarkEntity)

    @Query("DELETE FROM bookmarks WHERE id = :id")
    suspend fun deleteBookmark(id: Long)

    @Query("SELECT * FROM reflow_cache WHERE bookId = :bookId AND mode = :mode ORDER BY pageIndex ASC")
    suspend fun getAllReflowCache(bookId: String, mode: String): List<ReflowCacheEntity>

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun saveReflowCacheBatch(caches: List<ReflowCacheEntity>)
}
