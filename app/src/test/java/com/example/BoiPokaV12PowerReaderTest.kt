package com.example

import android.content.Context
import android.content.Intent
import android.net.Uri
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performScrollTo
import androidx.room.Room
import androidx.test.core.app.ApplicationProvider
import androidx.compose.foundation.lazy.rememberLazyListState
import com.example.data.ai.CharacterProfile
import com.example.data.ai.StoryRecapResult
import com.example.data.local.BoiPokaDatabase
import com.example.data.local.BookEntity
import com.example.data.local.ReadingReminderScheduler
import com.example.data.local.ReadingSessionEntity
import com.example.data.local.StoryRecapEntity
import com.example.data.local.WordEntryEntity
import com.example.data.pdf.EpubBookSession
import com.example.data.pdf.EpubPage
import com.example.data.pdf.PdfBookSession
import com.example.data.pdf.PdfSearchMatch
import com.example.data.pdf.PdfTocEntry
import com.example.data.pdf.QuoteCardGenerator
import com.example.data.pdf.QuoteCardTheme
import com.example.ui.screens.AutoScrollFloatingCapsule
import com.example.ui.screens.EpubReflowReaderView
import com.example.ui.screens.HighlightsNotebookSheet
import com.example.ui.screens.InBookSearchAndBookmarksSheet
import com.example.ui.screens.QuoteCardShareSheet
import com.example.ui.screens.ReaderComfortControlsSheet
import com.example.ui.screens.ReadingInsightsCard
import com.example.ui.screens.StoryRecapTab
import com.example.ui.screens.buildNotebookMarkdown
import com.example.ui.theme.BoiPokaTheme
import com.example.viewmodel.AiTaskState
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [36])
class BoiPokaV12PowerReaderTest {

    @get:Rule
    val composeTestRule = createComposeRule()

    @Test
    fun pdfSearchHelper_countsCaseInsensitiveMatchesAndExtractsSnippet() {
        val samplePage = """
            In the clearing, Jalil and two of his sons built the small kolba where Mariam would live.
            Mariam listened closely whenever Nana spoke of Herat and MARIAM remembered every word.
        """.trimIndent()

        val match = PdfBookSession.buildSearchMatchForText(
            pageIndex = 8,
            pageText = samplePage,
            query = "mariam"
        )
        assertNotNull("Expected a match for case-insensitive query", match)
        assertEquals(8, match?.pageIndex)
        assertEquals(3, match?.matchCount)
        assertTrue(
            "Snippet should include matched term context",
            match?.snippet?.contains("Mariam", ignoreCase = true) == true
        )

        val missing = PdfBookSession.buildSearchMatchForText(
            pageIndex = 8,
            pageText = samplePage,
            query = "nonexistent_character_xyz"
        )
        assertNull("Unmatched term should return null", missing)
    }

    @Test
    fun readingSessionAndStoryRecapDaos_persistOfflineInRoomV7() {
        val context = ApplicationProvider.getApplicationContext<Context>()
        val db = Room.inMemoryDatabaseBuilder(context, BoiPokaDatabase::class.java)
            .allowMainThreadQueries()
            .build()
        try {
            val sessionDao = db.readingSessionDao()
            val recapDao = db.storyRecapDao()
            val (todayKey, todayEpoch) = ReadingSessionEntity.todayKeyAndEpoch()
            val (yesterdayKey, yesterdayEpoch) = ReadingSessionEntity.daysAgoKeyAndEpoch(1)

            assertEquals(7, ReadingSessionEntity.lastNDaysMetadata(7).size)

            runBlocking {
                sessionDao.upsert(
                    ReadingSessionEntity(
                        dateKey = yesterdayKey,
                        epochDay = yesterdayEpoch,
                        readingSeconds = 900,
                        pagesRead = 12
                    )
                )
                sessionDao.upsert(
                    ReadingSessionEntity(
                        dateKey = todayKey,
                        epochDay = todayEpoch,
                        readingSeconds = 600,
                        pagesRead = 8
                    )
                )

                val recent = sessionDao.observeRecentSessions(limit = 7).first()
                assertEquals(2, recent.size)
                assertEquals(todayKey, recent.first().dateKey)
                assertEquals(1500, sessionDao.observeTotalReadingSeconds().first())
                assertEquals(20, sessionDao.observeTotalPagesRead().first())

                val sampleRecap = StoryRecapResult(
                    upToPage = 12,
                    summaryBangla = "মরিয়ম ও তার মা হেরাতের বাইরে কলবায় থাকে।",
                    keyEventsBangla = listOf("ঘটনা ১", "ঘটনা ২"),
                    characters = listOf(CharacterProfile("Mariam", "প্রধান চরিত্র", "কৌতূহলী কিশোরী"))
                )
                recapDao.upsert(StoryRecapEntity.fromResult("book-1", sampleRecap))
                val restored = recapDao.getForBook("book-1")?.toStoryRecapResult()
                assertNotNull(restored)
                assertEquals(12, restored?.upToPage)
                assertEquals(2, restored?.keyEventsBangla?.size)
                assertEquals("Mariam", restored?.characters?.firstOrNull()?.name)
            }
        } finally {
            db.close()
        }
    }

    @Test
    fun inBookSearchBookmarksAndTocSheet_navigatesAcrossAllThreeSegments() {
        var jumpedPage = -1
        var removedBookmark = -1
        val matches = listOf(
            PdfSearchMatch(
                pageIndex = 8,
                matchCount = 2,
                snippet = "…built the small kolba where Mariam would live the first fifteen years…"
            )
        )
        val toc = listOf(
            PdfTocEntry(title = "Part One: Mariam", pageIndex = 2, level = 0),
            PdfTocEntry(title = "Chapter 1", pageIndex = 3, level = 1)
        )

        composeTestRule.setContent {
            BoiPokaTheme {
                InBookSearchAndBookmarksSheet(
                    bookTitle = "A Thousand Splendid Suns",
                    searchQuery = "Mariam",
                    searchMatches = matches,
                    isSearching = false,
                    searchProgress = 253 to 253,
                    bookmarkedPages = listOf(8, 21),
                    tocEntries = toc,
                    currentPage = 8,
                    onQueryChange = {},
                    onClearSearch = {},
                    onJumpToPage = { jumpedPage = it },
                    onRemoveBookmark = { removedBookmark = it }
                )
            }
        }
        composeTestRule.waitForIdle()

        composeTestRule.onNodeWithTag("in_book_search_sheet").assertIsDisplayed()
        composeTestRule.onNodeWithTag("search_match_page_8").assertIsDisplayed().performClick()
        assertEquals(8, jumpedPage)

        // Bookmarks tab
        composeTestRule.onNodeWithTag("search_sheet_tab_bookmarks").performClick()
        composeTestRule.waitForIdle()
        composeTestRule.onNodeWithTag("bookmark_item_page_21").assertIsDisplayed()
        composeTestRule.onNodeWithTag("bookmark_remove_page_21").performClick()
        assertEquals(21, removedBookmark)

        // Embedded PDF Table of Contents tab
        composeTestRule.onNodeWithTag("search_sheet_tab_toc").performClick()
        composeTestRule.waitForIdle()
        composeTestRule.onNodeWithTag("toc_item_0").assertIsDisplayed().performClick()
        assertEquals(2, jumpedPage)
    }

    @Test
    fun storyRecapTab_displaysSpoilerFreeSummaryAndCharacterProfiles() {
        var recapTriggered = false
        val sampleRecap = StoryRecapResult(
            upToPage = 9,
            summaryBangla = "হেরাতের বাইরের ছোট্ট কলবায় মরিয়ম ও তার মা নানা একাকী জীবন কাটাচ্ছে। জলিল মাঝে মাঝে দেখা করতে আসে।",
            keyEventsBangla = listOf(
                "নানা ও মরিয়ম হেরাত শহরের বাইরে কলবায় বসবাস শুরু করে।",
                "মরিয়ম প্রতি বৃহস্পতিবার বাবা জলিলের আসার অপেক্ষায় থাকে।"
            ),
            characters = listOf(
                CharacterProfile(
                    name = "Mariam",
                    roleBangla = "প্রধান চরিত্র",
                    descriptionBangla = "সংবেদনশীল ও কৌতূহলী কিশোরী, যে বাবার ভালোবাসার অপেক্ষায় থাকে।"
                )
            ),
            latencyMs = 1120L
        )

        composeTestRule.setContent {
            BoiPokaTheme {
                StoryRecapTab(
                    currentPage = 8,
                    bnFontSize = 18,
                    bnFontFamily = "noto_serif",
                    recapState = AiTaskState.Idle,
                    storyRecap = sampleRecap,
                    onGenerateRecap = { recapTriggered = true }
                )
            }
        }
        composeTestRule.waitForIdle()

        composeTestRule.onNodeWithTag("story_recap_tab").assertIsDisplayed()
        composeTestRule.onNodeWithTag("story_recap_summary_card").assertIsDisplayed()
        composeTestRule.onNodeWithText("এখন পর্যন্ত গল্প (পৃষ্ঠা ১–9)", substring = true).assertIsDisplayed()
        composeTestRule.onNodeWithTag("story_recap_characters_card").performScrollTo().assertIsDisplayed()
        composeTestRule.onNodeWithText("Mariam", substring = true).assertIsDisplayed()
        composeTestRule.onNodeWithTag("generate_story_recap_button").performScrollTo().performClick()
        assertTrue("Generate recap callback should fire on tap", recapTriggered)
    }

    @Test
    fun comfortControlsSheet_rendersDimmerAndPowerToggles() {
        var selectedPaper = "paper"
        var volumeEnabled = false
        var keepOn = false
        var autoPreTranslate = true

        composeTestRule.setContent {
            BoiPokaTheme {
                ReaderComfortControlsSheet(
                    paperMode = selectedPaper,
                    nightDimmerLevel = 0.25f,
                    volumeKeyPageTurn = volumeEnabled,
                    keepScreenOn = keepOn,
                    autoPreTranslateNextPage = autoPreTranslate,
                    onSelectPaperMode = { selectedPaper = it },
                    onChangeNightDimmer = {},
                    onToggleVolumeKeyPageTurn = { volumeEnabled = it },
                    onToggleKeepScreenOn = { keepOn = it },
                    onToggleAutoPreTranslate = { autoPreTranslate = it }
                )
            }
        }
        composeTestRule.waitForIdle()

        composeTestRule.onNodeWithTag("reader_comfort_sheet").assertIsDisplayed()
        composeTestRule.onNodeWithTag("comfort_night_dimmer_slider").assertIsDisplayed()
        composeTestRule.onNodeWithTag("comfort_paper_sepia").performClick()
        assertEquals("sepia", selectedPaper)
        composeTestRule.onNodeWithTag("comfort_volume_key_switch").performScrollTo().performClick()
        assertTrue(volumeEnabled)
        composeTestRule.onNodeWithTag("comfort_keep_screen_on_switch").performScrollTo().performClick()
        assertTrue(keepOn)
        composeTestRule.onNodeWithTag("comfort_auto_pretranslate_switch").performScrollTo().performClick()
        assertEquals(false, autoPreTranslate)
    }

    @Test
    fun readingInsightsCard_rendersDailyGoalRingAndWeeklyChart() {
        var selectedGoal = 15
        val (todayKey, todayEpoch) = ReadingSessionEntity.todayKeyAndEpoch()
        val (yesterdayKey, yesterdayEpoch) = ReadingSessionEntity.daysAgoKeyAndEpoch(1)
        val sessions = listOf(
            ReadingSessionEntity(
                dateKey = todayKey,
                epochDay = todayEpoch,
                readingSeconds = 1260,
                pagesRead = 14
            ),
            ReadingSessionEntity(
                dateKey = yesterdayKey,
                epochDay = yesterdayEpoch,
                readingSeconds = 1800,
                pagesRead = 18
            )
        )
        val activeBook = BookEntity(
            id = "book-1",
            title = "A Thousand Splendid Suns",
            totalPages = 253,
            currentPage = 9
        )

        composeTestRule.setContent {
            BoiPokaTheme {
                ReadingInsightsCard(
                    recentSessions = sessions,
                    totalReadingSeconds = 3060,
                    totalPagesRead = 32,
                    activeBook = activeBook,
                    studyStreakDays = 4,
                    dailyReadingGoalMinutes = selectedGoal,
                    onSelectDailyReadingGoal = { selectedGoal = it }
                )
            }
        }
        composeTestRule.waitForIdle()

        composeTestRule.onNodeWithTag("reading_insights_card").assertIsDisplayed()
        composeTestRule.onNodeWithTag("daily_reading_goal_card").assertIsDisplayed()
        composeTestRule.onNodeWithTag("daily_goal_chip_30").performClick()
        assertEquals(30, selectedGoal)
        composeTestRule.onNodeWithTag("reading_weekly_chart").assertIsDisplayed()
    }

    @Test
    fun quoteCardGeneratorAndShareSheet_renderCardAndExtractExternalPdfIntent() {
        val context = ApplicationProvider.getApplicationContext<Context>()
        val bitmap = QuoteCardGenerator.renderQuoteBitmap(
            context = context,
            sourceQuote = "Learn this now and learn it well, my daughter.",
            banglaTranslation = "এখনই এটা ভালো করে শিখে নাও, মা আমার।",
            bookTitle = "A Thousand Splendid Suns",
            pageNumber = 9,
            theme = QuoteCardTheme.EMERALD
        )
        assertEquals(1080, bitmap.width)
        assertEquals(1350, bitmap.height)
        bitmap.recycle()

        // Verify Open With PDF intent parsing for both ACTION_VIEW and ACTION_SEND
        val sampleUri = Uri.parse("content://com.whatsapp.provider.media/item/novel.pdf")
        val viewIntent = Intent(Intent.ACTION_VIEW).setDataAndType(sampleUri, "application/pdf")
        assertEquals(sampleUri, MainActivity.extractExternalPdfUri(viewIntent))

        val sendIntent = Intent(Intent.ACTION_SEND).apply {
            type = "application/pdf"
            putExtra(Intent.EXTRA_STREAM, sampleUri)
        }
        assertEquals(sampleUri, MainActivity.extractExternalPdfUri(sendIntent))

        // Verify QuoteCardShareSheet renders preview & theme chips
        composeTestRule.setContent {
            BoiPokaTheme {
                QuoteCardShareSheet(
                    sourceQuote = "Learn this now and learn it well, my daughter.",
                    banglaTranslation = "এখনই এটা ভালো করে শিখে নাও, মা আমার।",
                    bookTitle = "A Thousand Splendid Suns",
                    pageNumber = 9,
                    onShared = {}
                )
            }
        }
        composeTestRule.waitForIdle()

        composeTestRule.onNodeWithTag("quote_card_share_sheet").assertIsDisplayed()
        composeTestRule.onNodeWithTag("quote_card_preview").assertIsDisplayed()
        composeTestRule.onNodeWithTag("quote_theme_emerald").performClick()
        composeTestRule.onNodeWithTag("quote_card_share_button").assertIsDisplayed()
    }

    @Test
    fun epubHtmlParser_libraryShelvesAndReminderFormatter_workReliably() {
        val sampleHtml = """
            <html><head><title>Chapter One</title><style>body{color:black}</style></head>
            <body>
                <h1>Chapter One</h1>
                <p>Mariam &amp; Nana lived in a small kolba outside Herat.</p>
                <p>She waited every Thursday for Jalil&#39;s visit.</p>
            </body></html>
        """.trimIndent()
        val paragraphs = EpubBookSession.htmlToParagraphs(sampleHtml)
        assertTrue("Expected at least 2 extracted paragraphs", paragraphs.size >= 2)
        assertTrue(paragraphs.any { it.contains("Mariam & Nana") })
        assertTrue(paragraphs.any { it.contains("Jalil's visit") })

        // Verify BookEntity V12 shelves, favorites, completion & EPUB flags in Room v8
        val context = ApplicationProvider.getApplicationContext<Context>()
        val db = Room.inMemoryDatabaseBuilder(context, BoiPokaDatabase::class.java)
            .allowMainThreadQueries()
            .build()
        try {
            val epubBook = BookEntity(
                id = "epub-1",
                title = "The Kite Runner",
                localFilePath = "/tmp/kite_runner.epub",
                totalPages = 120,
                currentPage = 119,
                shelfName = "উপন্যাস",
                isFavorite = true
            )
            assertTrue(epubBook.isEpub)
            assertTrue(epubBook.isCompleted)
            runBlocking {
                db.bookDao().upsertBook(epubBook)
                val loaded = db.bookDao().getBookById("epub-1")
                assertNotNull(loaded)
                assertEquals("উপন্যাস", loaded?.shelfName)
                assertEquals(true, loaded?.isFavorite)
            }
        } finally {
            db.close()
        }

        // Verify 12-hour reminder time formatter
        assertEquals("9:00 PM", ReadingReminderScheduler.formatTime12Hour(21, 0))
        assertEquals("8:30 AM", ReadingReminderScheduler.formatTime12Hour(8, 30))
        assertEquals("12:00 AM", ReadingReminderScheduler.formatTime12Hour(0, 0))
    }

    @Test
    fun highlightsNotebookSheet_filtersNotesExportsMarkdownAndJumpsToPage() {
        var jumpedPage = -1

        val entries = listOf(
            WordEntryEntity(
                id = "w1",
                bookId = "book-1",
                bookTitle = "A Thousand Splendid Suns",
                word = "Learn this now and learn it well",
                banglaMeaning = "এখনই এটা ভালো করে শিখে নাও",
                pageNumber = 4,
                highlightColor = "green",
                personalNote = "গুরুত্বপূর্ণ উপদেশ"
            ),
            WordEntryEntity(
                id = "w2",
                bookId = "book-1",
                bookTitle = "A Thousand Splendid Suns",
                word = "kolba",
                banglaMeaning = "ছোট্ট কুড়েঘর",
                pageNumber = 1,
                highlightColor = "yellow",
                personalNote = ""
            )
        )

        val md = buildNotebookMarkdown("A Thousand Splendid Suns", entries)
        assertTrue(md.contains("BoiPoka Studio v13 Highlights & Notes"))
        assertTrue(md.contains("গুরুত্বপূর্ণ উপদেশ"))

        composeTestRule.setContent {
            BoiPokaTheme {
                HighlightsNotebookSheet(
                    bookTitle = "A Thousand Splendid Suns",
                    entries = entries,
                    onJumpToPage = { jumpedPage = it },
                    onSharedNotice = {}
                )
            }
        }
        composeTestRule.waitForIdle()

        composeTestRule.onNodeWithTag("highlights_notebook_sheet").assertIsDisplayed()
        composeTestRule.onNodeWithTag("notebook_filter_notes").performClick()
        composeTestRule.waitForIdle()
        composeTestRule.onNodeWithTag("notebook_entry_w1").assertIsDisplayed().performClick()
        assertEquals(4, jumpedPage)
    }

    @Test
    fun autoScrollFloatingCapsule_triggersPlayPauseSpeedAndCloseCallbacks() {
        var toggledAutoScroll = false
        var cycledSpeed = false
        var closedAutoScroll = false

        composeTestRule.setContent {
            BoiPokaTheme {
                AutoScrollFloatingCapsule(
                    isRunning = true,
                    speed = 1.5f,
                    onToggleRunning = { toggledAutoScroll = true },
                    onCycleSpeed = { cycledSpeed = true },
                    onClose = { closedAutoScroll = true }
                )
            }
        }
        composeTestRule.waitForIdle()

        composeTestRule.onNodeWithTag("auto_scroll_capsule").assertIsDisplayed()
        composeTestRule.onNodeWithText("1.5x").assertIsDisplayed()
        composeTestRule.onNodeWithTag("auto_scroll_play_pause").performClick()
        composeTestRule.onNodeWithTag("auto_scroll_speed_chip").performClick()
        composeTestRule.onNodeWithTag("auto_scroll_close").performClick()
        assertTrue(toggledAutoScroll && cycledSpeed && closedAutoScroll)
    }

    @Test
    fun epubReflowReaderView_rendersParagraphsAndTriggersTapToTranslate() {
        var tappedParagraph = ""
        val samplePages = listOf(
            EpubPage(
                pageIndex = 0,
                chapterTitle = "Chapter 1",
                paragraphs = listOf("It was the spring of 1974 when Mariam turned fifteen."),
                plainText = "It was the spring of 1974 when Mariam turned fifteen."
            )
        )

        composeTestRule.setContent {
            BoiPokaTheme {
                val listState = rememberLazyListState()
                EpubReflowReaderView(
                    pages = samplePages,
                    lazyListState = listState,
                    paperMode = "sepia",
                    fontSizeSp = 17,
                    onVisiblePageChanged = {},
                    onTapParagraphToTranslate = { _, para -> tappedParagraph = para },
                    onBlankTapToggleChrome = {}
                )
            }
        }
        composeTestRule.waitForIdle()

        composeTestRule.onNodeWithTag("epub_reflow_reader").assertIsDisplayed()
        composeTestRule.onNodeWithTag("epub_para_0_0").assertIsDisplayed().performClick()
        assertEquals("It was the spring of 1974 when Mariam turned fifteen.", tappedParagraph)
    }
}
