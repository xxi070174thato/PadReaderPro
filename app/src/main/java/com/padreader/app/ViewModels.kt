package com.padreader.app

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.padreader.core.database.BookEntity
import com.padreader.core.database.ReaderDao
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.stateIn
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

    fun saveProgress(bookId: String, page: Int, mode: String) {
        viewModelScope.launch { repository.updateProgress(bookId, page, mode) }
    }

    fun saveLocator(bookId: String, paragraphId: String, page: Int) {
        viewModelScope.launch { repository.updateLocator(bookId, paragraphId, page) }
    }
}
