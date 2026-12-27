package com.example.data.local

import android.content.Context
import androidx.room.Database
import androidx.room.Room
import androidx.room.RoomDatabase
import androidx.room.migration.Migration
import androidx.sqlite.db.SupportSQLiteDatabase

@Database(
    entities = [
        BookEntity::class,
        WordEntryEntity::class,
        PageAiCacheEntity::class,
        GlossaryEntity::class,
        TranslationCacheEntity::class,
        ReadingSessionEntity::class,
        StoryRecapEntity::class,
        BookChatMessageEntity::class
    ],
    version = 10,
    exportSchema = true
)
abstract class BoiPokaDatabase : RoomDatabase() {
    abstract fun bookDao(): BookDao
    abstract fun wordDao(): WordDao
    abstract fun pageAiCacheDao(): PageAiCacheDao
    abstract fun glossaryDao(): GlossaryDao
    abstract fun translationCacheDao(): TranslationCacheDao
    abstract fun readingSessionDao(): ReadingSessionDao
    abstract fun storyRecapDao(): StoryRecapDao
    abstract fun bookChatDao(): BookChatDao

    companion object {
        @Volatile
        private var instance: BoiPokaDatabase? = null

        val MIGRATION_1_2 = object : Migration(1, 2) {
            override fun migrate(db: SupportSQLiteDatabase) {
                db.execSQL(
                    """
                    CREATE TABLE IF NOT EXISTS `glossary_entries` (
                        `id` TEXT NOT NULL,
                        `documentId` TEXT NOT NULL,
                        `sourceTerm` TEXT NOT NULL,
                        `targetTerm` TEXT NOT NULL,
                        `sourceLanguage` TEXT NOT NULL,
                        `targetLanguage` TEXT NOT NULL,
                        `notes` TEXT NOT NULL,
                        `approved` INTEGER NOT NULL,
                        `locked` INTEGER NOT NULL,
                        `updatedAtMillis` INTEGER NOT NULL,
                        `pendingSync` INTEGER NOT NULL,
                        PRIMARY KEY(`id`)
                    )
                    """.trimIndent()
                )
            }
        }

        val MIGRATION_2_3 = object : Migration(2, 3) {
            override fun migrate(db: SupportSQLiteDatabase) {
                addColumnIfMissing(db, "books", "coverThumbnailPath", "TEXT NOT NULL DEFAULT ''")
                addColumnIfMissing(db, "page_ai_cache", "glossaryHash", "TEXT NOT NULL DEFAULT 'default'")
            }
        }

        val MIGRATION_3_4 = object : Migration(3, 4) {
            override fun migrate(db: SupportSQLiteDatabase) {
                db.execSQL(
                    "ALTER TABLE wordbook_entries ADD COLUMN highlightColor TEXT NOT NULL DEFAULT ''"
                )
                db.execSQL(
                    "ALTER TABLE wordbook_entries ADD COLUMN personalNote TEXT NOT NULL DEFAULT ''"
                )
                db.execSQL(
                    "ALTER TABLE wordbook_entries ADD COLUMN startWordIndex INTEGER NOT NULL DEFAULT -1"
                )
                db.execSQL(
                    "ALTER TABLE wordbook_entries ADD COLUMN endWordIndex INTEGER NOT NULL DEFAULT -1"
                )
            }
        }

        val MIGRATION_4_5 = object : Migration(4, 5) {
            override fun migrate(db: SupportSQLiteDatabase) {
                db.execSQL(
                    """
                    CREATE TABLE IF NOT EXISTS `translation_snippet_cache` (
                        `cacheKey` TEXT NOT NULL,
                        `normalizedQuery` TEXT NOT NULL,
                        `queryText` TEXT NOT NULL,
                        `sourceLanguage` TEXT NOT NULL,
                        `targetLanguage` TEXT NOT NULL,
                        `profile` TEXT NOT NULL,
                        `simplify` INTEGER NOT NULL,
                        `partOfSpeech` TEXT NOT NULL,
                        `translatedText` TEXT NOT NULL,
                        `coreMeaningsJson` TEXT NOT NULL,
                        `literaryNote` TEXT NOT NULL,
                        `contextSentence` TEXT NOT NULL,
                        `pronunciation` TEXT NOT NULL,
                        `hitCount` INTEGER NOT NULL,
                        `createdAtMillis` INTEGER NOT NULL,
                        `lastAccessedAtMillis` INTEGER NOT NULL,
                        PRIMARY KEY(`cacheKey`)
                    )
                    """.trimIndent()
                )
                db.execSQL(
                    "CREATE INDEX IF NOT EXISTS `index_translation_snippet_cache_normalizedQuery_targetLanguage` " +
                        "ON `translation_snippet_cache` (`normalizedQuery`, `targetLanguage`)"
                )
                db.execSQL(
                    "CREATE INDEX IF NOT EXISTS `index_translation_snippet_cache_lastAccessedAtMillis` " +
                        "ON `translation_snippet_cache` (`lastAccessedAtMillis`)"
                )
            }
        }

        val MIGRATION_5_6 = object : Migration(5, 6) {
            override fun migrate(db: SupportSQLiteDatabase) {
                db.execSQL(
                    """
                    CREATE TABLE IF NOT EXISTS `reading_sessions` (
                        `dateKey` TEXT NOT NULL,
                        `epochDay` INTEGER NOT NULL,
                        `readingSeconds` INTEGER NOT NULL,
                        `pagesRead` INTEGER NOT NULL,
                        `updatedAtMillis` INTEGER NOT NULL,
                        PRIMARY KEY(`dateKey`)
                    )
                    """.trimIndent()
                )
            }
        }

        val MIGRATION_6_7 = object : Migration(6, 7) {
            override fun migrate(db: SupportSQLiteDatabase) {
                db.execSQL(
                    """
                    CREATE TABLE IF NOT EXISTS `story_recaps` (
                        `bookId` TEXT NOT NULL,
                        `upToPage` INTEGER NOT NULL,
                        `summaryBangla` TEXT NOT NULL,
                        `keyEventsJson` TEXT NOT NULL,
                        `charactersJson` TEXT NOT NULL,
                        `updatedAtMillis` INTEGER NOT NULL,
                        PRIMARY KEY(`bookId`)
                    )
                    """.trimIndent()
                )
            }
        }

        val MIGRATION_7_8 = object : Migration(7, 8) {
            override fun migrate(db: SupportSQLiteDatabase) {
                db.execSQL("ALTER TABLE books ADD COLUMN shelfName TEXT NOT NULL DEFAULT ''")
                db.execSQL("ALTER TABLE books ADD COLUMN isFavorite INTEGER NOT NULL DEFAULT 0")
            }
        }

        val MIGRATION_8_9 = object : Migration(8, 9) {
            override fun migrate(db: SupportSQLiteDatabase) {
                db.execSQL(
                    """
                    CREATE TABLE IF NOT EXISTS `book_chat_messages` (
                        `id` TEXT NOT NULL,
                        `bookId` TEXT NOT NULL,
                        `isUser` INTEGER NOT NULL,
                        `text` TEXT NOT NULL,
                        `citedPagesCsv` TEXT NOT NULL,
                        `createdAtMillis` INTEGER NOT NULL,
                        PRIMARY KEY(`id`)
                    )
                    """.trimIndent()
                )
                db.execSQL(
                    "CREATE INDEX IF NOT EXISTS `index_book_chat_messages_bookId_createdAtMillis` " +
                        "ON `book_chat_messages` (`bookId`, `createdAtMillis`)"
                )
            }
        }

        val MIGRATION_9_10 = object : Migration(9, 10) {
            override fun migrate(db: SupportSQLiteDatabase) {
                db.execSQL(
                    "CREATE INDEX IF NOT EXISTS `index_page_ai_cache_bookId_pageNumber_targetLanguage_tone_glossaryHash` " +
                        "ON `page_ai_cache` (`bookId`, `pageNumber`, `targetLanguage`, `tone`, `glossaryHash`)"
                )
                db.execSQL(
                    "CREATE INDEX IF NOT EXISTS `index_page_ai_cache_bookId_pageNumber` " +
                        "ON `page_ai_cache` (`bookId`, `pageNumber`)"
                )
                db.execSQL(
                    "CREATE INDEX IF NOT EXISTS `index_wordbook_entries_bookId_pageNumber` " +
                        "ON `wordbook_entries` (`bookId`, `pageNumber`)"
                )
                db.execSQL(
                    "CREATE INDEX IF NOT EXISTS `index_wordbook_entries_nextReviewAtMillis` " +
                        "ON `wordbook_entries` (`nextReviewAtMillis`)"
                )
            }
        }

        private fun addColumnIfMissing(
            db: SupportSQLiteDatabase,
            table: String,
            column: String,
            definition: String
        ) {
            var exists = false
            db.query("PRAGMA table_info(`$table`)").use { cursor ->
                val nameIdx = cursor.getColumnIndex("name")
                while (cursor.moveToNext()) {
                    if (nameIdx >= 0 && cursor.getString(nameIdx).equals(column, ignoreCase = true)) {
                        exists = true
                        break
                    }
                }
            }
            if (!exists) {
                db.execSQL("ALTER TABLE `$table` ADD COLUMN `$column` $definition")
            }
        }

        val ALL_MIGRATIONS: Array<Migration> = arrayOf(
            MIGRATION_1_2,
            MIGRATION_2_3,
            MIGRATION_3_4,
            MIGRATION_4_5,
            MIGRATION_5_6,
            MIGRATION_6_7,
            MIGRATION_7_8,
            MIGRATION_8_9,
            MIGRATION_9_10
        )

        fun getInstance(context: Context): BoiPokaDatabase {
            return instance ?: synchronized(this) {
                instance ?: Room.databaseBuilder(
                    context.applicationContext,
                    BoiPokaDatabase::class.java,
                    "boipoka_studio_v9.db"
                )
                    .setJournalMode(RoomDatabase.JournalMode.WRITE_AHEAD_LOGGING)
                    .addMigrations(*ALL_MIGRATIONS)
                    .fallbackToDestructiveMigrationOnDowngrade(dropAllTables = true)
                    .build()
                    .also { instance = it }
            }
        }
    }
}
