package com.example

import android.content.Context
import android.graphics.Color
import android.graphics.Paint
import android.graphics.pdf.PdfDocument
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.hasTestTag
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.room.Room
import androidx.sqlite.db.SupportSQLiteDatabase
import androidx.sqlite.db.SupportSQLiteOpenHelper
import androidx.sqlite.db.framework.FrameworkSQLiteOpenHelperFactory
import androidx.test.core.app.ApplicationProvider
import com.example.data.audio.TtsPlaybackState
import com.example.data.local.BoiPokaDatabase
import com.example.data.local.GlossaryEntity
import com.example.data.local.PageAiCacheEntity
import com.example.data.pdf.PdfManager
import com.example.ui.screens.MiniatureBookCover
import com.example.ui.screens.PageAiStudioTab
import com.example.ui.theme.BoiPokaTheme
import com.example.ui.theme.HindSiliguriFontFamily
import com.example.ui.theme.NotoSerifBengaliFontFamily
import com.example.ui.theme.resolveBanglaBodyStyle
import com.example.ui.theme.resolveBanglaFontFamily
import com.example.viewmodel.AiTaskState
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import java.io.File

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [36])
class BoiPokaV11Phase2Test {

    @get:Rule
    val composeTestRule = createComposeRule()

    @Test
    fun `real Page-1 PDF cover thumbnail renders and caches locally with monogram fallback for corrupt PDFs`() {
        runBlocking {
            val context = ApplicationProvider.getApplicationContext<Context>()
            val pdfManager = PdfManager(context)

            // 1. Create a valid 1-page PDF on disk using PDFBox (works in both Android runtime and JVM Robolectric)
            val validPdfFile = File(context.cacheDir, "phase2_valid_book.pdf")
            com.tom_roush.pdfbox.pdmodel.PDDocument().use { doc ->
                val page = com.tom_roush.pdfbox.pdmodel.PDPage(com.tom_roush.pdfbox.pdmodel.common.PDRectangle.A5)
                doc.addPage(page)
                doc.save(validPdfFile)
            }

            val coverPath = pdfManager.renderAndCacheCoverThumbnail(
                bookId = "test_valid_book_v11",
                pdfFilePath = validPdfFile.absolutePath
            )
            assertTrue("Valid PDF must produce a non-empty cached cover thumbnail path", coverPath.isNotBlank())
            val coverFile = File(coverPath)
            assertTrue("Cached cover thumbnail file must exist and be non-empty", coverFile.exists() && coverFile.length() > 32L)

            // 2. Corrupt/empty PDF must gracefully fall back to empty cover path without throwing
            val corruptPdfFile = File(context.cacheDir, "phase2_corrupt_book.pdf").apply {
                writeBytes("not a pdf header".toByteArray())
            }
            val corruptCoverPath = pdfManager.renderAndCacheCoverThumbnail(
                bookId = "test_corrupt_book_v11",
                pdfFilePath = corruptPdfFile.absolutePath
            )
            assertEquals("Corrupt PDF must return empty cover path for monogram fallback", "", corruptCoverPath)

            var showRealCover by mutableStateOf(true)
            composeTestRule.setContent {
                BoiPokaTheme(themeMode = "dark") {
                    if (showRealCover) {
                        MiniatureBookCover(
                            title = "Gitanjali",
                            colorIndex = 0,
                            widthDp = 76,
                            heightDp = 108,
                            coverThumbnailPath = coverPath
                        )
                    } else {
                        MiniatureBookCover(
                            title = "Corrupt Sample",
                            colorIndex = 1,
                            widthDp = 76,
                            heightDp = 108,
                            coverThumbnailPath = corruptCoverPath
                        )
                    }
                }
            }

            // Wait for async Dispatchers.IO cover bitmap decode
            composeTestRule.waitUntil(timeoutMillis = 5_000) {
                composeTestRule.onAllNodes(hasTestTag("book_cover_thumbnail_image"))
                    .fetchSemanticsNodes().isNotEmpty()
            }
            composeTestRule.onNodeWithTag("book_cover_thumbnail_image").assertIsDisplayed()

            // Switch to corrupt/fallback book and verify monogram fallback renders cleanly
            showRealCover = false
            composeTestRule.waitForIdle()
            composeTestRule.onNodeWithTag("book_cover_monogram_fallback").assertIsDisplayed()
        }
    }

    @Test
    fun `Bangla typography controls toggle serif-sans font family, line-height multiplier, and font-size cleanly`() {
        assertEquals(HindSiliguriFontFamily, resolveBanglaFontFamily("sans"))
        assertEquals(NotoSerifBengaliFontFamily, resolveBanglaFontFamily("serif"))

        val style140 = resolveBanglaBodyStyle(fontSizeSp = 18, lineHeightMultiplier = 1.4f, fontFamilyKey = "sans")
        val style185 = resolveBanglaBodyStyle(fontSizeSp = 20, lineHeightMultiplier = 1.85f, fontFamilyKey = "serif")
        assertEquals(HindSiliguriFontFamily, style140.fontFamily)
        assertEquals(NotoSerifBengaliFontFamily, style185.fontFamily)
        assertTrue("Line height at 20sp x 1.85x must exceed 18sp x 1.4x", style185.lineHeight.value > style140.lineHeight.value)

        val cachedSample = PageAiCacheEntity(
            id = PageAiCacheEntity.buildId("book_1", 0, "literary", "bn", "default"),
            bookId = "book_1",
            pageNumber = 0,
            tone = "literary",
            targetLanguage = "bn",
            glossaryHash = "default",
            banglaTranslation = "জলিলের সেই সাহসটুকুও ছিল না যে সে নিজের পরিবারের সামনে দাঁড়িয়ে সত্য স্বীকার করবে।",
            summaryHeadline = "নানার অতীত স্মৃতি ও জলিলের নীরবতা",
            summaryBangla = "সমাজ ও পরিবারের চাপে মানুষের নৈতিক পরাজয়।",
            keyPointsJson = "[\"নানার অতীত স্মৃতি\",\"জলিলের নীরবতা\"]",
            englishTakeaway = "Moral cowardice under family pressure."
        )

        composeTestRule.setContent {
            var fontSize by remember { mutableIntStateOf(17) }
            var lineHeight by remember { mutableFloatStateOf(1.6f) }
            var fontFamily by remember { mutableStateOf("sans") }

            BoiPokaTheme(themeMode = "dark") {
                PageAiStudioTab(
                    currentPage = 0,
                    totalPages = 253,
                    selectedTone = "literary",
                    targetLanguage = "bn",
                    summaryDepth = "standard",
                    bnFontSize = fontSize,
                    bnLineHeightMultiplier = lineHeight,
                    bnFontFamily = fontFamily,
                    pageCache = cachedSample,
                    summaryCache = cachedSample,
                    translationState = AiTaskState.Idle,
                    summaryState = AiTaskState.Idle,
                    savedWordSet = emptySet(),
                    ttsState = TtsPlaybackState(),
                    onSelectTone = {},
                    onSelectSummaryDepth = {},
                    onAdjustFontSize = { delta -> fontSize = (fontSize + delta).coerceIn(13, 28) },
                    onToggleBnFontFamily = { fontFamily = if (fontFamily == "serif") "sans" else "serif" },
                    onCycleBnLineHeight = {
                        lineHeight = when {
                            lineHeight < 1.5f -> 1.6f
                            lineHeight < 1.75f -> 1.85f
                            else -> 1.4f
                        }
                    },
                    onTranslate = {},
                    onSummarize = {},
                    onSaveWord = { _ -> },
                    onSpeakTarget = { _, _ -> },
                    onSpeakSource = { _, _ -> },
                    onStopAudio = {},
                    onChangeSpeed = {},
                    onGoToPage = {},
                    onCopyNotice = {}
                )
            }
        }

        composeTestRule.waitForIdle()

        // Initial typography state: A+ (17sp), Sans • স্যান্স, 1.6x Line
        composeTestRule.onNodeWithText("A+ (17sp)").assertIsDisplayed()
        composeTestRule.onNodeWithText("Sans • স্যান্স").assertIsDisplayed()
        composeTestRule.onNodeWithText("1.6x Line").assertIsDisplayed()

        // Tap A+ -> A+ (18sp)
        composeTestRule.onNodeWithTag("reader_bn_font_increase").performClick()
        composeTestRule.waitForIdle()
        composeTestRule.onNodeWithText("A+ (18sp)").assertIsDisplayed()

        // Tap Sans/Serif chip -> Serif • সেরিফ
        composeTestRule.onNodeWithTag("reader_bn_font_family_toggle").performClick()
        composeTestRule.waitForIdle()
        composeTestRule.onNodeWithText("Serif • সেরিফ").assertIsDisplayed()

        // Tap line-height chip -> 1.85x Line
        composeTestRule.onNodeWithTag("reader_bn_line_height_toggle").performClick()
        composeTestRule.waitForIdle()
        composeTestRule.onNodeWithText("1.85x Line").assertIsDisplayed()
    }

    @Test
    fun `local translation cache is keyed by bookId pageNumber targetLang and glossaryHash and MIGRATION_2_3 is non-destructive`() {
        runBlocking {
        val context = ApplicationProvider.getApplicationContext<Context>()

        // 1. Verify deterministic glossary hash computation
        val emptyHash = PageAiCacheEntity.computeGlossaryHash("book_splendid", "bn", emptyList())
        assertEquals(PageAiCacheEntity.DEFAULT_GLOSSARY_HASH, emptyHash)

        val glossaryV1 = listOf(
            GlossaryEntity(
                id = "g1",
                documentId = "book_splendid",
                sourceTerm = "kolba",
                targetTerm = "কুঁড়েঘর",
                targetLanguage = "bn",
                approved = true,
                locked = true
            )
        )
        val glossaryV2 = listOf(
            GlossaryEntity(
                id = "g1",
                documentId = "book_splendid",
                sourceTerm = "kolba",
                targetTerm = "ছোট কুটির",
                targetLanguage = "bn",
                approved = true,
                locked = true
            )
        )
        val hashV1 = PageAiCacheEntity.computeGlossaryHash("book_splendid", "bn", glossaryV1)
        val hashV2 = PageAiCacheEntity.computeGlossaryHash("book_splendid", "bn", glossaryV2)
        assertNotEquals("Changing an approved glossary term must invalidate/change the glossaryHash", hashV1, hashV2)

        // 2. Verify non-destructive SQLite MIGRATION_2_3 preserves existing v2 books and page_ai_cache rows
        val sqliteDb = FrameworkSQLiteOpenHelperFactory().create(
            SupportSQLiteOpenHelper.Configuration.builder(context)
                .name(null) // in-memory SQLite DB
                .callback(object : SupportSQLiteOpenHelper.Callback(2) {
                    override fun onCreate(db: SupportSQLiteDatabase) {
                        db.execSQL(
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
                        db.execSQL(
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
                    }

                    override fun onUpgrade(
                        db: SupportSQLiteDatabase,
                        oldVersion: Int,
                        newVersion: Int
                    ) = Unit
                })
                .build()
        ).writableDatabase

        // Insert v2 rows before running MIGRATION_2_3
        sqliteDb.execSQL(
            "INSERT INTO books (id, title, author, localFilePath, totalPages, currentPage, bookmarkedPagesCsv, lastOpenedAtMillis, updatedAtMillis, pendingSync) " +
                "VALUES ('b_v2', 'A Thousand Splendid Suns', 'Khaled Hosseini', '/tmp/suns.pdf', 253, 9, '3,9', 1000, 2000, 1)"
        )
        sqliteDb.execSQL(
            "INSERT INTO page_ai_cache (id, bookId, pageNumber, sourceLanguage, targetLanguage, tone, englishExcerpt, banglaTranslation, literaryNotes, suggestedWordsJson, summaryHeadline, summaryBangla, summaryDepth, summaryMood, keyPointsJson, keyConceptsJson, englishTakeaway, updatedAtMillis, pendingSync) " +
                "VALUES ('b_v2_p9_bn_literary', 'b_v2', 9, 'en', 'bn', 'literary', 'Source text', 'সংরক্ষিত বাংলা অনুবাদ', '', '[]', '', '', 'concise', '', '[]', '[]', '', 2000, 1)"
        )

        // Execute MIGRATION_2_3
        BoiPokaDatabase.MIGRATION_2_3.migrate(sqliteDb)

        sqliteDb.query("SELECT id, title, bookmarkedPagesCsv, coverThumbnailPath FROM books WHERE id = 'b_v2'").use { cursor ->
            assertTrue("Existing v2 book must survive MIGRATION_2_3", cursor.moveToFirst())
            assertEquals("A Thousand Splendid Suns", cursor.getString(1))
            assertEquals("3,9", cursor.getString(2))
            assertEquals("", cursor.getString(3))
        }
        sqliteDb.query("SELECT id, banglaTranslation, glossaryHash FROM page_ai_cache WHERE id = 'b_v2_p9_bn_literary'").use { cursor ->
            assertTrue("Existing v2 page cache must survive MIGRATION_2_3", cursor.moveToFirst())
            assertEquals("সংরক্ষিত বাংলা অনুবাদ", cursor.getString(1))
            assertEquals("default", cursor.getString(2))
        }
        sqliteDb.close()

        // 3. Verify Room PageAiCacheDao lookup keyed by (bookId, pageNumber, targetLang, glossaryHash)
        val roomDb = Room.inMemoryDatabaseBuilder(context, BoiPokaDatabase::class.java)
            .allowMainThreadQueries()
            .build()
        val cacheDao = roomDb.pageAiCacheDao()

        val entryHash1 = PageAiCacheEntity(
            id = PageAiCacheEntity.buildId("book_splendid", 6, "literary", "bn", hashV1),
            bookId = "book_splendid",
            pageNumber = 6,
            tone = "literary",
            targetLanguage = "bn",
            glossaryHash = hashV1,
            englishExcerpt = "Nana had been one of the housekeepers.",
            banglaTranslation = "নানা ছিলেন কুঁড়েঘরের একজন পরিচারিকা।"
        )
        cacheDao.upsertCache(entryHash1)

        // Exact (bookId, pageNumber, targetLang, glossaryHash) hit returns immediately
        val hit = cacheDao.getPageCache(
            bookId = "book_splendid",
            pageNumber = 6,
            targetLanguage = "bn",
            tone = "literary",
            glossaryHash = hashV1
        )
        assertNotNull("Cache hit for matching (bookId, pageNumber, targetLang, glossaryHash) must succeed", hit)
        assertEquals("নানা ছিলেন কুঁড়েঘরের একজন পরিচারিকা।", hit?.banglaTranslation)

        // Cross-tone fallback with same (bookId, pageNumber, targetLang, glossaryHash) also hits without API call
        val crossToneHit = cacheDao.getPageCacheByGlossaryHash(
            bookId = "book_splendid",
            pageNumber = 6,
            targetLanguage = "bn",
            glossaryHash = hashV1
        )
        assertNotNull("Cross-tone cache lookup for same glossaryHash must hit", crossToneHit)

        // Different glossaryHash must miss so updated glossary rules re-translate cleanly
        val missOnNewGlossary = cacheDao.getPageCache(
            bookId = "book_splendid",
            pageNumber = 6,
            targetLanguage = "bn",
            tone = "literary",
            glossaryHash = hashV2
        )
        assertNull("Different glossaryHash must not return stale translation", missOnNewGlossary)

        roomDb.close()
        }
    }
}
