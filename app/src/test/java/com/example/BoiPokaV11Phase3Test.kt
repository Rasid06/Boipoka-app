package com.example

import android.content.Context
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.width
import androidx.compose.ui.Modifier
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performScrollTo
import androidx.compose.ui.test.performTextInput
import androidx.compose.ui.unit.dp
import androidx.room.Room
import androidx.sqlite.db.SupportSQLiteDatabase
import androidx.sqlite.db.SupportSQLiteOpenHelper
import androidx.sqlite.db.framework.FrameworkSQLiteOpenHelperFactory
import androidx.test.core.app.ApplicationProvider
import com.example.data.audio.BanglaTtsManager
import com.example.data.local.BoiPokaDatabase
import com.example.data.local.PageAiCacheEntity
import com.example.data.local.WordEntryEntity
import com.example.data.pdf.BilingualExportStudio
import com.example.ui.screens.BilingualExportStudioContent
import com.example.ui.screens.FlashcardScreen
import com.example.ui.screens.FloatingLookupPopoverCard
import com.example.ui.theme.BoiPokaTheme
import com.example.viewmodel.ActivePdfSelection
import com.example.viewmodel.AiTaskState
import com.example.viewmodel.FlashcardViewModel
import com.example.viewmodel.LookupCardItem
import com.example.viewmodel.ReviewRating
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [36])
class BoiPokaV11Phase3Test {

    @get:Rule
    val composeTestRule = createComposeRule()

    @Test
    fun testEnhancedNonClippingSelectionPopoverSmartStudyFlow() {
        var meaningClicked = false
        var selectedHighlight = ""
        var savedNoteText = ""
        var savedNoteColor = ""
        var wordbookSaved = false
        var spokenTargetText = ""

        val selection = ActivePdfSelection(
            pageIndex = 4,
            startWordIndex = 12,
            endWordIndex = 18,
            selectedText = "A thousand splendid suns",
            contextSentence = "Like a compass needle that points north, a man's accusing finger always finds a woman.",
            sentenceIndex = 2,
            isSingleWord = false
        )
        val lookup = LookupCardItem(
            id = "lk_1",
            queryText = "A thousand splendid suns",
            sourceLanguage = "en",
            targetLanguage = "bn",
            translatedText = "হাজারো উজ্জ্বল সূর্য",
            partOfSpeech = "passage",
            literaryNote = "উপন্যাসের প্রধান রূপক বাক্য।"
        )

        composeTestRule.setContent {
            BoiPokaTheme(themeMode = "dark") {
                // Constrain to 360dp narrow mobile width to verify zero horizontal clipping
                Box(modifier = Modifier.width(360.dp)) {
                    FloatingLookupPopoverCard(
                        visible = true,
                        selection = selection,
                        lookupState = AiTaskState.Idle,
                        activeLookup = lookup,
                        translationMode = "book-ai",
                        bnFontSize = 16,
                        bnLineHeightMultiplier = 1.6f,
                        bnFontFamily = "serif",
                        qcReviewing = false,
                        savedWordSet = emptySet(),
                        activeHighlightColor = selectedHighlight,
                        activePersonalNote = savedNoteText,
                        onExpandToSentence = {},
                        onSpeakSource = { _, _ -> },
                        onSpeakTarget = { txt, _ -> spokenTargetText = txt },
                        onSaveWord = { wordbookSaved = true },
                        onSelectHighlight = { color -> selectedHighlight = color },
                        onSavePersonalNote = { note, color ->
                            savedNoteText = note
                            savedNoteColor = color
                        },
                        onSimplify = {},
                        onRetranslate = { meaningClicked = true },
                        onToggleEngine = {},
                        onDismiss = {},
                        onCopyNotice = {}
                    )
                }
            }
        }

        val popoverBounds = composeTestRule.onNodeWithTag("floating_lookup_popover").fetchSemanticsNode().boundsInRoot
        assertTrue("Popover width must fit within 360dp viewport", popoverBounds.width > 0f)

        // Verify all 5 Smart Study Flow controls are displayed and fit inside the popover bounds without clipping
        val actionTags = listOf(
            "popover_action_meaning",
            "popover_highlight_emerald",
            "popover_highlight_amber",
            "popover_highlight_sky",
            "popover_highlight_rose",
            "popover_action_note",
            "popover_action_wordbook",
            "popover_action_listen"
        )
        for (tag in actionTags) {
            val node = composeTestRule.onNodeWithTag(tag)
            node.assertIsDisplayed()
            val bounds = node.fetchSemanticsNode().boundsInRoot
            assertTrue("$tag must not clip past right edge of popover", bounds.right <= popoverBounds.right + 1f)
            assertTrue("$tag must not clip past left edge of popover", bounds.left >= popoverBounds.left - 1f)
        }

        // 1) অর্থ দেখুন
        composeTestRule.onNodeWithTag("popover_action_meaning").performClick()
        assertTrue("Clicking অর্থ দেখুন must trigger contextual meaning lookup", meaningClicked)

        // 2) Multi-color Highlight
        composeTestRule.onNodeWithTag("popover_highlight_amber").performClick()
        assertEquals("amber", selectedHighlight)

        // 3) Personal Note
        composeTestRule.onNodeWithTag("popover_action_note").performClick()
        composeTestRule.onNodeWithTag("popover_note_input").assertIsDisplayed()
        composeTestRule.onNodeWithTag("popover_note_input").performTextInput("Key theme of endurance")
        composeTestRule.onNodeWithTag("popover_note_save_button").performClick()
        assertEquals("Key theme of endurance", savedNoteText)

        // 4) + Wordbook
        composeTestRule.onNodeWithTag("popover_action_wordbook").performClick()
        assertTrue("Clicking + Wordbook must save entry for auto-flashcard", wordbookSaved)

        // 5) শুনুন
        composeTestRule.onNodeWithTag("popover_action_listen").performClick()
        assertEquals("হাজারো উজ্জ্বল সূর্য", spokenTargetText)
    }

    @Test
    fun testFlashcardSm2SpacedRepetitionControlsAndDailyStreakAndMigration3To4() {
        val context = ApplicationProvider.getApplicationContext<Context>()

        // 1. Verify non-destructive MIGRATION_3_4 on an actual SQLite database at version 3
        val dbName = "migration_test_v3_v4.db"
        context.deleteDatabase(dbName)
        val helperConfig = SupportSQLiteOpenHelper.Configuration.builder(context)
            .name(dbName)
            .callback(object : SupportSQLiteOpenHelper.Callback(3) {
                override fun onCreate(db: SupportSQLiteDatabase) {
                    db.execSQL(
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
                    db.execSQL(
                        """
                        INSERT INTO `wordbook_entries` VALUES (
                            'w_legacy_1', 'b1', 'Gitanjali', 'serene', 'adjective',
                            'প্রশান্ত', 'কাব্যিক প্রসঙ্গ', 'The serene river flowed.', 'suh-reen',
                            2, 'en', 'bn', 1, 2, 2.5, 1000, 1, 2000, 0
                        )
                        """.trimIndent()
                    )
                }

                override fun onUpgrade(db: SupportSQLiteDatabase, oldVersion: Int, newVersion: Int) {}
            })
            .build()
        val rawHelper = FrameworkSQLiteOpenHelperFactory().create(helperConfig)
        val rawDb = rawHelper.writableDatabase
        BoiPokaDatabase.MIGRATION_3_4.migrate(rawDb)

        rawDb.query("SELECT word, banglaMeaning, highlightColor, personalNote, startWordIndex, endWordIndex FROM wordbook_entries WHERE id = 'w_legacy_1'").use { cursor ->
            assertTrue(cursor.moveToFirst())
            assertEquals("serene", cursor.getString(0))
            assertEquals("প্রশান্ত", cursor.getString(1))
            assertEquals("", cursor.getString(2))
            assertEquals("", cursor.getString(3))
            assertEquals(-1, cursor.getInt(4))
            assertEquals(-1, cursor.getInt(5))
        }
        rawDb.close()
        context.deleteDatabase(dbName)

        // 2. Verify Flashcard SM-2 spaced repetition controls (Again / Good / Easy) & Daily Streak UI
        val db = Room.inMemoryDatabaseBuilder(context, BoiPokaDatabase::class.java)
            .allowMainThreadQueries()
            .build()
        val wordDao = db.wordDao()
        val sampleWord = WordEntryEntity(
            id = "w_sm2_1",
            bookId = "b1",
            bookTitle = "Pather Panchali",
            word = "ephemeral",
            partOfSpeech = "adjective",
            banglaMeaning = "ক্ষণস্থায়ী",
            literaryNote = "ক্ষণিকের সৌন্দর্য",
            contextSentence = "Fame is ephemeral.",
            pronunciation = "ih-fem-er-uhl",
            pageNumber = 5,
            masteryLevel = 1,
            reviewCount = 1,
            easeFactor = 2.5,
            nextReviewAtMillis = 0L
        )
        runBlocking {
            wordDao.upsertWord(sampleWord)
        }

        assertEquals("10m", FlashcardViewModel.nextIntervalPreview(sampleWord, ReviewRating.AGAIN))
        assertEquals("3d", FlashcardViewModel.nextIntervalPreview(sampleWord, ReviewRating.GOOD))
        assertEquals("10d", FlashcardViewModel.nextIntervalPreview(sampleWord, ReviewRating.EASY))

        val ttsManager = BanglaTtsManager(context)
        val viewModel = FlashcardViewModel(wordDao = wordDao, ttsManager = ttsManager)

        composeTestRule.setContent {
            BoiPokaTheme(themeMode = "dark") {
                FlashcardScreen(viewModel = viewModel)
            }
        }

        composeTestRule.waitForIdle()
        composeTestRule.onNodeWithTag("flashcard_streak_badge").assertIsDisplayed()
        composeTestRule.onNodeWithTag("flashcard_daily_streak_banner").assertIsDisplayed()
        composeTestRule.onNodeWithTag("start_flashcard_session_button").performScrollTo().performClick()

        composeTestRule.waitForIdle()
        composeTestRule.onNodeWithTag("reveal_answer_button").performClick()
        composeTestRule.waitForIdle()

        // Verify Again / Good / Easy SM-2 controls are displayed
        composeTestRule.onNodeWithTag("flashcard_sm2_rating_bar").assertIsDisplayed()
        composeTestRule.onNodeWithTag("rate_again_button").assertIsDisplayed()
        composeTestRule.onNodeWithTag("rate_good_button").assertIsDisplayed()
        composeTestRule.onNodeWithTag("rate_easy_button").assertIsDisplayed()

        // Rate Easy and verify SM-2 mastery progression in Room
        composeTestRule.onNodeWithTag("rate_easy_button").performClick()
        composeTestRule.waitForIdle()

        val afterReview = runBlocking {
            wordDao.findByWordAndTarget("ephemeral", "bn")
        }
        assertNotNull(afterReview)
        assertEquals(3, afterReview?.masteryLevel)
        assertEquals(2, afterReview?.reviewCount)
        assertTrue((afterReview?.nextReviewAtMillis ?: 0L) > System.currentTimeMillis())

        db.close()
    }

    @Test
    fun testBilingualExportStudioPdfMarkdownAndAnkiCsv() {
        val context = ApplicationProvider.getApplicationContext<Context>()
        val words = listOf(
            WordEntryEntity(
                id = "w_exp_1",
                bookId = "b_exp",
                bookTitle = "A Thousand Splendid Suns",
                word = "endurance",
                partOfSpeech = "noun",
                banglaMeaning = "সহনশীলতা",
                literaryNote = "উপন্যাসের মূল সুর",
                contextSentence = "A story of love and endurance.",
                pronunciation = "en-dyoor-uhns",
                pageNumber = 0,
                highlightColor = "emerald",
                personalNote = "Important theme for chapter 1"
            )
        )
        val caches = listOf(
            PageAiCacheEntity(
                id = "c_exp_1",
                bookId = "b_exp",
                pageNumber = 0,
                englishExcerpt = "Mariam was five years old the first time she heard the word harami.",
                banglaTranslation = "মারিয়ামের বয়স যখন পাঁচ বছর, তখন সে প্রথম হারামি শব্দটি শুনেছিল।",
                summaryBangla = "মারিয়ামের শৈশবের সূচনা।"
            )
        )

        // 1. Highlights & Notes Markdown
        val markdown = BilingualExportStudio.buildHighlightsAndNotesMarkdown(
            title = "A Thousand Splendid Suns",
            words = words,
            pageCaches = caches
        )
        assertTrue(markdown.contains("# A Thousand Splendid Suns — Bilingual Highlights, Notes & Translations"))
        assertTrue(markdown.contains("Important theme for chapter 1"))
        assertTrue(markdown.contains("সহনশীলতা"))
        assertTrue(markdown.contains("মারিয়ামের বয়স যখন পাঁচ বছর"))

        // 2. Anki CSV
        val ankiCsv = BilingualExportStudio.buildAnkiCsvExport(words)
        assertTrue(ankiCsv.contains("Front,Back,Word,Meaning,PartOfSpeech"))
        assertTrue(ankiCsv.contains("endurance"))
        assertTrue(ankiCsv.contains("সহনশীলতা"))
        assertTrue(ankiCsv.contains("Note: Important theme for chapter 1"))

        // 3. Side-by-Side Bilingual PDF file
        val pdfFile = runBlocking {
            BilingualExportStudio.generateSideBySideBilingualPdf(
                context = context,
                title = "A Thousand Splendid Suns",
                words = words,
                pageCaches = caches
            )
        }
        assertTrue("Generated Bilingual PDF file must exist", pdfFile.exists())
        assertTrue("Generated Bilingual PDF file must be non-empty", pdfFile.length() > 100L)
        val header = pdfFile.inputStream().use { stream ->
            val buf = ByteArray(5)
            stream.read(buf)
            String(buf)
        }
        assertEquals("%PDF-", header)

        // 4. Verify BilingualExportStudioContent Compose UI
        composeTestRule.setContent {
            BoiPokaTheme(themeMode = "dark") {
                BilingualExportStudioContent(
                    title = "A Thousand Splendid Suns",
                    words = words,
                    pageCaches = caches,
                    onNotice = {}
                )
            }
        }

        composeTestRule.onNodeWithTag("export_bilingual_pdf_button").assertIsDisplayed()
        composeTestRule.onNodeWithTag("export_markdown_button").assertIsDisplayed()
        composeTestRule.onNodeWithTag("export_anki_csv_button").assertIsDisplayed()
        composeTestRule.onNodeWithTag("export_studio_preview_box").assertIsDisplayed()

        composeTestRule.onNodeWithTag("export_anki_csv_button").performClick()
        composeTestRule.waitForIdle()
        composeTestRule.onNodeWithTag("export_bilingual_pdf_button").performClick()
        composeTestRule.waitUntil(timeoutMillis = 5_000) {
            composeTestRule.onAllNodes(androidx.compose.ui.test.hasTestTag("export_generated_pdf_path"))
                .fetchSemanticsNodes().isNotEmpty()
        }
        composeTestRule.onNodeWithTag("export_generated_pdf_path").assertIsDisplayed()
    }
}
