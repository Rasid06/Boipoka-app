package com.example

import android.content.Context
import android.database.sqlite.SQLiteDatabase
import androidx.room.Room
import androidx.test.core.app.ApplicationProvider
import com.example.data.local.BoiPokaDatabase
import com.example.data.local.GlossaryEntity
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [36])
class BoiPokaDatabaseMigrationTest {

    @Test
    fun migration_1_to_10_preservesBooksWordbookAndCacheWithoutWipe() = runTest {
        val context = ApplicationProvider.getApplicationContext<Context>()
        val dbName = "boipoka_migration_v1_to_v10_test.db"
        context.deleteDatabase(dbName)

        // Seed a realistic version-1 SQLite schema containing user books, words, and page cache
        val dbFile = context.getDatabasePath(dbName)
        dbFile.parentFile?.mkdirs()
        SQLiteDatabase.openOrCreateDatabase(dbFile, null).use { sqlite ->
            sqlite.execSQL(
                """
                CREATE TABLE IF NOT EXISTS `books` (
                    `id` TEXT NOT NULL,
                    `title` TEXT NOT NULL,
                    `author` TEXT NOT NULL,
                    `localFilePath` TEXT NOT NULL,
                    `totalPages` INTEGER NOT NULL,
                    `currentPage` INTEGER NOT NULL,
                    `bookmarkedPagesCsv` TEXT NOT NULL,
                    `lastOpenedAtMillis` INTEGER NOT NULL,
                    `updatedAtMillis` INTEGER NOT NULL,
                    `pendingSync` INTEGER NOT NULL,
                    PRIMARY KEY(`id`)
                )
                """.trimIndent()
            )
            sqlite.execSQL(
                """
                CREATE TABLE IF NOT EXISTS `wordbook_entries` (
                    `id` TEXT NOT NULL,
                    `bookId` TEXT NOT NULL,
                    `bookTitle` TEXT NOT NULL,
                    `word` TEXT NOT NULL,
                    `partOfSpeech` TEXT NOT NULL,
                    `banglaMeaning` TEXT NOT NULL,
                    `literaryNote` TEXT NOT NULL,
                    `contextSentence` TEXT NOT NULL,
                    `pronunciation` TEXT NOT NULL,
                    `pageNumber` INTEGER NOT NULL,
                    `sourceLanguage` TEXT NOT NULL,
                    `targetLanguage` TEXT NOT NULL,
                    `masteryLevel` INTEGER NOT NULL,
                    `reviewCount` INTEGER NOT NULL,
                    `easeFactor` REAL NOT NULL,
                    `nextReviewAtMillis` INTEGER NOT NULL,
                    `starred` INTEGER NOT NULL,
                    `updatedAtMillis` INTEGER NOT NULL,
                    `pendingSync` INTEGER NOT NULL,
                    PRIMARY KEY(`id`)
                )
                """.trimIndent()
            )
            sqlite.execSQL(
                """
                CREATE TABLE IF NOT EXISTS `page_ai_cache` (
                    `id` TEXT NOT NULL,
                    `bookId` TEXT NOT NULL,
                    `pageNumber` INTEGER NOT NULL,
                    `sourceLanguage` TEXT NOT NULL,
                    `targetLanguage` TEXT NOT NULL,
                    `tone` TEXT NOT NULL,
                    `englishExcerpt` TEXT NOT NULL,
                    `banglaTranslation` TEXT NOT NULL,
                    `literaryNotes` TEXT NOT NULL,
                    `suggestedWordsJson` TEXT NOT NULL,
                    `summaryHeadline` TEXT NOT NULL,
                    `summaryBangla` TEXT NOT NULL,
                    `summaryDepth` TEXT NOT NULL,
                    `summaryMood` TEXT NOT NULL,
                    `keyPointsJson` TEXT NOT NULL,
                    `keyConceptsJson` TEXT NOT NULL,
                    `englishTakeaway` TEXT NOT NULL,
                    `updatedAtMillis` INTEGER NOT NULL,
                    `pendingSync` INTEGER NOT NULL,
                    PRIMARY KEY(`id`)
                )
                """.trimIndent()
            )
            sqlite.execSQL(
                """
                INSERT INTO `books` VALUES (
                    'book-legacy-1', 'A Thousand Splendid Suns', 'Khaled Hosseini', '/books/suns.pdf',
                    253, 42, '10,42', 1700000000000, 1700000000000, 0
                )
                """.trimIndent()
            )
            sqlite.execSQL(
                """
                INSERT INTO `wordbook_entries` VALUES (
                    'word-legacy-1', 'book-legacy-1', 'A Thousand Splendid Suns', 'resilient',
                    'adj', 'সহনশীল', 'সাহিত্যিক অর্থ', 'She was resilient.', 'ri-zil-yuhnt',
                    42, 'en', 'bn', 2, 4, 2.5, 1700005000000, 1, 1700000000000, 0
                )
                """.trimIndent()
            )
            sqlite.execSQL(
                """
                INSERT INTO `page_ai_cache` VALUES (
                    'book-legacy-1_p42_bn_literary', 'book-legacy-1', 42, 'en', 'bn', 'literary',
                    'Excerpt', 'অনুবাদ', 'টীকা', '[]', 'শিরোনাম', 'সারাংশ', 'concise', 'warm',
                    '[]', '[]', 'Takeaway', 1700000000000, 0
                )
                """.trimIndent()
            )
            sqlite.version = 1
        }

        // Open with ALL_MIGRATIONS and NO destructive upgrade fallback
        val migratedDb = Room.databaseBuilder(context, BoiPokaDatabase::class.java, dbName)
            .addMigrations(*BoiPokaDatabase.ALL_MIGRATIONS)
            .fallbackToDestructiveMigrationOnDowngrade(dropAllTables = true)
            .allowMainThreadQueries()
            .build()

        try {
            val books = migratedDb.bookDao().observeAllBooks().first()
            assertEquals(1, books.size)
            assertEquals("A Thousand Splendid Suns", books.first().title)
            assertEquals(42, books.first().currentPage)
            assertEquals("", books.first().shelfName)
            assertFalse(books.first().isFavorite)

            val words = migratedDb.wordDao().observeAllWords().first()
            assertEquals(1, words.size)
            assertEquals("resilient", words.first().word)
            assertEquals("সহনশীল", words.first().banglaMeaning)
            assertEquals("", words.first().highlightColor)
            assertEquals(-1, words.first().startWordIndex)

            val cached = migratedDb.pageAiCacheDao().getPageCache(
                bookId = "book-legacy-1",
                pageNumber = 42,
                targetLanguage = "bn",
                tone = "literary",
                glossaryHash = "default"
            )
            assertNotNull(cached)
            assertEquals("অনুবাদ", cached?.banglaTranslation)

            // Verify newly migrated tables accept inserts cleanly
            migratedDb.glossaryDao().upsertGlossary(
                GlossaryEntity(
                    id = "g-1",
                    documentId = "book-legacy-1",
                    sourceTerm = "Mariam",
                    targetTerm = "মরিয়ম"
                )
            )
            assertEquals(1, migratedDb.glossaryDao().getAllGlossaryOnce().size)
        } finally {
            migratedDb.close()
            context.deleteDatabase(dbName)
        }
    }

    @Test
    fun allMigrations_coverEveryVersionFrom1To10Contiguously() {
        val migrations = BoiPokaDatabase.ALL_MIGRATIONS
        assertEquals(9, migrations.size)
        for (v in 1..9) {
            assertTrue(
                "Missing migration $v -> ${v + 1}",
                migrations.any { it.startVersion == v && it.endVersion == v + 1 }
            )
        }
    }
}
