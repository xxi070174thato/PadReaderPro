package com.padreader.app

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.padreader.core.database.BookEntity
import com.padreader.core.database.ReaderDao
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch

/**
 * Library state holder: book list survives configuration changes and
 * import/delete actions run in viewModelScope instead of composition.
 */
class LibraryViewModel(
    private val dao: ReaderDao,
    private val repository: BookRepository
) : ViewModel() {

    val books: StateFlow<List<BookEntity>> = dao.observeAllBooks()
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), emptyList())

    fun toggleFavorite(book: BookEntity) {
        viewModelScope.launch { dao.updateFavorite(book.id, !book.isFavorite) }
    }

    fun rename(book: BookEntity, name: String) {
        viewModelScope.launch { dao.updateTitle(book.id, name) }
    }

    fun setCollection(book: BookEntity, name: String) {
        viewModelScope.launch { dao.updateCollection(book.id, name) }
    }

    fun delete(book: BookEntity, onDone: () -> Unit = {}) {
        viewModelScope.launch {
            repository.deleteBook(book)
            onDone()
        }
    }
}

/**
 * Reader state holder for progress/locator persistence.
 */
class ReaderViewModel(
    private val repository: BookRepository
) : ViewModel() {

    private var progressJob: Job? = null
    private var locatorJob: Job? = null

    // Rapid page turns used to write Room (and re-emit the book Flow) on
    // every turn. Debounce: only the settled position is persisted.
    fun saveProgress(bookId: String, page: Int, mode: String) {
        progressJob?.cancel()
        progressJob = viewModelScope.launch {
            delay(450)
            repository.updateProgress(bookId, page, mode)
        }
    }

    fun saveLocator(bookId: String, paragraphId: String, page: Int) {
        locatorJob?.cancel()
        locatorJob = viewModelScope.launch {
            delay(700)
            repository.updateLocator(bookId, paragraphId, page)
        }
    }
}
