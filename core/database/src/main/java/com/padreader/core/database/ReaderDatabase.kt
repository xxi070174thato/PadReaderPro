package com.padreader.core.database

import android.content.Context
import androidx.room.Database
import androidx.room.Room
import androidx.room.RoomDatabase
import androidx.room.migration.Migration
import androidx.sqlite.db.SupportSQLiteDatabase

@Database(
    entities = [BookEntity::class, BookmarkEntity::class, ReflowCacheEntity::class, HighlightEntity::class, AnnotationEntity::class, VocabEntity::class, ReadingStatEntity::class],
    version = 4,
    exportSchema = true
)
abstract class ReaderDatabase : RoomDatabase() {
    abstract fun readerDao(): ReaderDao

    companion object {
        private val MIGRATION_2_3 = object : Migration(2, 3) {
            override fun migrate(db: SupportSQLiteDatabase) {
                db.execSQL(
                    "CREATE TABLE IF NOT EXISTS highlights (" +
                        "id INTEGER PRIMARY KEY AUTOINCREMENT NOT NULL, " +
                        "bookId TEXT NOT NULL, pageIndex INTEGER NOT NULL, " +
                        "selectedText TEXT NOT NULL, colorArgb INTEGER NOT NULL, " +
                        "note TEXT NOT NULL, createdAt INTEGER NOT NULL)"
                )
                db.execSQL("ALTER TABLE books ADD COLUMN collection TEXT NOT NULL DEFAULT ''")
                db.execSQL(
                    "CREATE TABLE IF NOT EXISTS vocab (" +
                        "id INTEGER PRIMARY KEY AUTOINCREMENT NOT NULL, word TEXT NOT NULL, " +
                        "phonetic TEXT NOT NULL, definition TEXT NOT NULL, translation TEXT NOT NULL, " +
                        "bookTitle TEXT NOT NULL, createdAt INTEGER NOT NULL)"
                )
                db.execSQL(
                    "CREATE TABLE IF NOT EXISTS reading_stats (" +
                        "date TEXT NOT NULL, bookId TEXT NOT NULL, seconds INTEGER NOT NULL, " +
                        "PRIMARY KEY(date, bookId))"
                )
                db.execSQL(
                    "CREATE TABLE IF NOT EXISTS annotations (" +
                        "bookId TEXT NOT NULL, pageIndex INTEGER NOT NULL, " +
                        "strokesJson TEXT NOT NULL, updatedAt INTEGER NOT NULL, " +
                        "PRIMARY KEY(bookId, pageIndex))"
                )
            }
        }

        private val MIGRATION_3_4 = object : Migration(3, 4) {
            override fun migrate(db: SupportSQLiteDatabase) {
                db.execSQL("ALTER TABLE books ADD COLUMN contentHash TEXT NOT NULL DEFAULT ''")
                db.execSQL("ALTER TABLE books ADD COLUMN locatorParagraphId TEXT")
                db.execSQL("ALTER TABLE books ADD COLUMN locatorOffset INTEGER NOT NULL DEFAULT 0")
                db.execSQL(
                    "CREATE TABLE IF NOT EXISTS reflow_cache_new (" +
                        "bookId TEXT NOT NULL, pageIndex INTEGER NOT NULL, " +
                        "chunkIndex INTEGER NOT NULL DEFAULT 0, mode TEXT NOT NULL, " +
                        "blocksJson TEXT NOT NULL, confidence REAL NOT NULL, " +
                        "updatedAt INTEGER NOT NULL, " +
                        "PRIMARY KEY(bookId, pageIndex, chunkIndex, mode))"
                )
                db.execSQL(
                    "INSERT OR REPLACE INTO reflow_cache_new " +
                        "(bookId, pageIndex, chunkIndex, mode, blocksJson, confidence, updatedAt) " +
                        "SELECT bookId, pageIndex, 0, mode, blocksJson, confidence, updatedAt " +
                        "FROM reflow_cache"
                )
                db.execSQL("DROP TABLE reflow_cache")
                db.execSQL("ALTER TABLE reflow_cache_new RENAME TO reflow_cache")
                db.execSQL("CREATE INDEX IF NOT EXISTS index_bookmarks_bookId ON bookmarks(bookId)")
                db.execSQL("CREATE INDEX IF NOT EXISTS index_highlights_bookId ON highlights(bookId)")
                db.execSQL("CREATE INDEX IF NOT EXISTS index_annotations_bookId ON annotations(bookId)")
            }
        }

        private val MIGRATION_1_2 = object : Migration(1, 2) {
            override fun migrate(db: SupportSQLiteDatabase) {
                db.execSQL("ALTER TABLE books ADD COLUMN format TEXT NOT NULL DEFAULT 'PDF'")
            }
        }

        @Volatile private var INSTANCE: ReaderDatabase? = null

        fun getInstance(context: Context): ReaderDatabase =
            INSTANCE ?: synchronized(this) {
                INSTANCE ?: Room.databaseBuilder(
                    context.applicationContext,
                    ReaderDatabase::class.java,
                    "pad_reader_pro.db"
                ).addMigrations(MIGRATION_1_2, MIGRATION_2_3, MIGRATION_3_4).build().also { INSTANCE = it }
            }
    }
}
