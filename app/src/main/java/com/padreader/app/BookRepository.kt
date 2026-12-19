package com.padreader.app

import com.padreader.core.database.ReaderDao
import com.padreader.core.database.BookEntity
import kotlinx.coroutines.flow.Flow
import java.io.File

/**
 * Repository boundary between UI and storage: the screens talk to this,
 * not to Room or the filesystem directly. Deleting a book also removes
 * every file the book owns so nothing is left behind.
 */
class BookRepository(
    private val dao: ReaderDao,
    private val filesDir: File
) {
    fun observeBooks(): Flow<List<BookEntity>> = dao.observeAllBooks()

    suspend fun updateProgress(bookId: String, page: Int, mode: String) {
        dao.updateProgressKeepLocator(bookId, page, mode)
    }

    suspend fun updateLocator(bookId: String, paragraphId: String, page: Int) {
        dao.updateLocator(bookId, paragraphId, 0, page)
    }

    suspend fun deleteBook(book: BookEntity) {
        dao.deleteBook(book.id)
        dao.deleteBookmarksOf(book.id)
        dao.deleteHighlightsOf(book.id)
        dao.deleteAnnotationsOf(book.id)
        dao.deleteReflowCache(book.id)
        File(filesDir, "book_images/${book.id}").deleteRecursively()
        File(filesDir, "editable_pdfs").listFiles()
            ?.filter { it.name.contains(book.id) }
            ?.forEach { it.delete() }
        File(filesDir, "custom_covers/${book.id}.jpg").delete()
        File(filesDir.parentFile, "cache/book_covers/${book.id}.jpg").delete()
        File(filesDir, "comic_pages/${book.id}").deleteRecursively()
        File(filesDir, "comics/${book.id}").deleteRecursively()
        File(filesDir, "imports").listFiles()
            ?.filter { it.name.startsWith(book.id + "_") }
            ?.forEach { it.delete() }
        // True delete: the in-app imported copy and editable PDF go too.
        // An external content:// original is the user's file outside the
        // app sandbox and is deliberately left alone.
        book.editablePdfPath?.let { File(it).delete() }
        if (book.uriString.startsWith("file://")) {
            val path = android.net.Uri.parse(book.uriString).path
            if (path != null) {
                val file = File(path)
                if (file.absolutePath.startsWith(filesDir.absolutePath)) file.delete()
            }
        }
    }
}
