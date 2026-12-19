package com.padreader.core.database

import androidx.room.Dao
import androidx.room.Insert
import androidx.room.OnConflictStrategy
import androidx.room.Query
import androidx.room.Transaction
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

    @Query("UPDATE books SET currentPage = :page, readingMode = :mode, lastReadAt = :ts WHERE id = :bookId")
    suspend fun updateProgressKeepLocator(bookId: String, page: Int, mode: String, ts: Long = System.currentTimeMillis())

    @Query("UPDATE books SET locatorParagraphId = :paragraphId, locatorOffset = :offset, reflowBlockId = :paragraphId, currentPage = :page, lastReadAt = :ts WHERE id = :bookId")
    suspend fun updateLocator(bookId: String, paragraphId: String, offset: Int, page: Int, ts: Long = System.currentTimeMillis())

    @Query("UPDATE books SET editablePdfPath = :path WHERE id = :bookId")
    suspend fun updateEditablePdfPath(bookId: String, path: String)

    @Query("UPDATE books SET isFavorite = :favorite WHERE id = :bookId")
    suspend fun updateFavorite(bookId: String, favorite: Boolean)

    @Query("UPDATE books SET title = :title WHERE id = :bookId")
    suspend fun updateTitle(bookId: String, title: String)

    @Query("UPDATE books SET collection = :collection WHERE id = :bookId")
    suspend fun updateCollection(bookId: String, collection: String)

    @Query("DELETE FROM books WHERE id = :bookId")
    suspend fun deleteBook(bookId: String)

    @Query("DELETE FROM reflow_cache WHERE bookId = :bookId")
    suspend fun deleteReflowCache(bookId: String)

    @Query("DELETE FROM bookmarks WHERE bookId = :bookId")
    suspend fun deleteBookmarksOf(bookId: String)

    @Query("DELETE FROM highlights WHERE bookId = :bookId")
    suspend fun deleteHighlightsOf(bookId: String)

    @Query("DELETE FROM annotations WHERE bookId = :bookId")
    suspend fun deleteAnnotationsOf(bookId: String)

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

    @Query("DELETE FROM reflow_cache WHERE bookId = :bookId AND mode = :mode")
    suspend fun deleteReflowCacheMode(bookId: String, mode: String)

    /**
     * Replace a book's whole reflow cache atomically. Plain REPLACE left
     * stale page/chunk rows behind when a re-parse produced fewer
     * paragraphs, mixing old and new text (ghost paragraphs, disorder).
     */
    @Transaction
    suspend fun replaceReflowCache(bookId: String, mode: String, caches: List<ReflowCacheEntity>) {
        deleteReflowCacheMode(bookId, mode)
        saveReflowCacheBatch(caches)
    }

    @Query("SELECT * FROM highlights WHERE bookId = :bookId ORDER BY pageIndex ASC, createdAt ASC")
    fun observeHighlights(bookId: String): Flow<List<HighlightEntity>>

    @Insert
    suspend fun insertHighlight(highlight: HighlightEntity)

    @Query("DELETE FROM highlights WHERE id = :id")
    suspend fun deleteHighlight(id: Long)

    @Query("UPDATE highlights SET note = :note WHERE id = :id")
    suspend fun updateHighlightNote(id: Long, note: String)

    @Query("SELECT * FROM annotations WHERE bookId = :bookId AND pageIndex = :pageIndex")
    fun observeAnnotation(bookId: String, pageIndex: Int): Flow<AnnotationEntity?>

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun saveAnnotation(annotation: AnnotationEntity)

    @Query("SELECT * FROM vocab ORDER BY createdAt DESC")
    fun observeVocab(): Flow<List<VocabEntity>>

    @Query("SELECT * FROM highlights")
    suspend fun getAllHighlights(): List<HighlightEntity>

    @Query("SELECT * FROM vocab")
    suspend fun getAllVocab(): List<VocabEntity>

    @Insert
    suspend fun insertVocab(vocab: VocabEntity)

    @Query("DELETE FROM vocab WHERE id = :id")
    suspend fun deleteVocab(id: Long)

    @Query("SELECT * FROM reading_stats ORDER BY date DESC")
    fun observeStats(): Flow<List<ReadingStatEntity>>

    @Query("INSERT INTO reading_stats(date, bookId, seconds) VALUES(:date, :bookId, :seconds) " +
        "ON CONFLICT(date, bookId) DO UPDATE SET seconds = seconds + :seconds")
    suspend fun addReadingSeconds(date: String, bookId: String, seconds: Long)

    @Query("SELECT * FROM highlights ORDER BY createdAt ASC")
    suspend fun allHighlights(): List<HighlightEntity>

    @Query("SELECT * FROM vocab ORDER BY createdAt ASC")
    suspend fun allVocab(): List<VocabEntity>

    @Query("SELECT * FROM bookmarks")
    suspend fun allBookmarks(): List<BookmarkEntity>

    @Query("SELECT * FROM annotations")
    suspend fun allAnnotations(): List<AnnotationEntity>

    @Query("SELECT * FROM reading_stats")
    suspend fun allStats(): List<ReadingStatEntity>
}
