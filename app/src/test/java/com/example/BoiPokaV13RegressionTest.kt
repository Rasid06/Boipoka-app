package com.example

import android.content.Context
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.assertIsEnabled
import androidx.compose.ui.test.assertIsNotEnabled
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onAllNodesWithText
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performScrollTo
import androidx.compose.ui.test.performTextInput
import androidx.compose.ui.unit.dp
import androidx.room.Room
import androidx.test.core.app.ApplicationProvider
import com.example.data.ai.BoiPokaAiRepository
import com.example.data.ai.MODEL_LITE
import com.example.data.ai.MODEL_STANDARD
import com.example.data.ai.MODEL_TTS
import com.example.data.ai.MODEL_TTS_LITE
import com.example.data.audio.BanglaTtsManager
import com.example.data.language.OfflineDictionary
import com.example.data.language.OfflineModelPackState
import com.example.data.language.OnDeviceMlKitTranslator
import com.example.data.local.BoiPokaDatabase
import com.example.data.local.BookEntity
import com.example.data.local.GlossaryEntity
import com.example.data.local.PageAiCacheEntity
import com.example.data.local.TranslationCacheEntity
import com.example.data.local.UserPreferencesRepository
import com.example.data.local.WordEntryEntity
import com.example.data.pdf.PdfPageTextLayout
import com.example.data.pdf.PdfWordBox
import com.example.data.ai.PageQuizResult
import com.example.data.ai.QuizMcqItem
import com.example.data.ai.QuizShortQaItem
import com.example.data.audio.TtsPlaybackState
import com.example.ui.screens.BilingualSplitPane
import com.example.ui.screens.FeatureActionDock
import com.example.ui.screens.HandsFreeAudiobookOverlay
import com.example.ui.screens.ReaderQuizTab
import com.example.ui.screens.SettingsCategoryId
import com.example.ui.screens.SettingsSearchBar
import com.example.ui.screens.SettingsToggleRow
import com.example.ui.screens.SettingsV13Catalog
import com.example.ui.theme.BoiPokaTheme
import com.example.viewmodel.AiTaskState
import com.example.viewmodel.ReadAlongState
import com.example.viewmodel.ReaderViewModel
import com.example.widget.BoiPokaHomeWidgetProvider
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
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
class BoiPokaV13RegressionTest {

    @get:Rule
    val composeTestRule = createComposeRule()

    @Test
    fun `V14 app metadata matches required package, versionName 15_1_0 and versionCode 15`() {
        assertEquals("com.aistudio.boipoka.vxkrmq", BuildConfig.APPLICATION_ID)
        assertEquals("15.1.0", BuildConfig.VERSION_NAME)
        assertEquals(15, BuildConfig.VERSION_CODE)
    }

    @Test
    fun `Gemini text and TTS models match officially supported Firebase AI Logic endpoints`() {
        assertEquals("gemini-helium", MODEL_STANDARD)
        assertEquals("gemini-4-hydrogen", com.example.data.ai.MODEL_HYDROGEN_FALLBACK)
        assertEquals("gemini-3.5-flash-lite", MODEL_LITE)
        assertEquals("gemini-3.8-flash-tts", MODEL_TTS)
        assertEquals("gemini-3.8-flash-lite-tts", MODEL_TTS_LITE)
        assertEquals("gemini-3.1-flash-tts-preview", com.example.data.ai.MODEL_TTS_PREVIEW_FALLBACK)
        val repo = BoiPokaAiRepository()
        assertEquals("Aoede", repo.resolveTtsVoiceName("aoede"))
        assertEquals("Sulafat", repo.resolveTtsVoiceName("unknown_voice"))
        assertEquals(8, com.example.data.ai.BANGLA_VOICE_PERSONAS.size)
        assertEquals("bn-BD", repo.resolveTtsLanguageCode("bn", "bn-BD"))
        assertEquals("bn-IN", repo.resolveTtsLanguageCode("bn", "bn-IN"))
        assertNull(repo.resolveTtsLanguageCode("bn", "auto"))
        assertEquals("এটি একটি সুন্দর গল্প।", repo.cleanTextForNaturalSpeech("**এটি** একটি [Page 12] `সুন্দর` গল্প।"))
        val directive = repo.buildTtsStyleDirective("Sulafat", "dramatic")
        assertTrue(directive.contains("cinematic", ignoreCase = true))

        // Studio PCM mastering: click-free zero endpoints + loudness leveling + 110ms breath tail
        val sampleRate = 24000
        val rawSamples = 2400 // 100ms
        val rawPcm = ByteArray(rawSamples * 2)
        for (i in 0 until rawSamples) {
            val v = (2000 * kotlin.math.sin(2.0 * Math.PI * 220.0 * i / sampleRate)).toInt()
            rawPcm[i * 2] = (v and 0xFF).toByte()
            rawPcm[i * 2 + 1] = ((v shr 8) and 0xFF).toByte()
        }
        val mastered = BanglaTtsManager.masterAudiobookPcm(rawPcm, sampleRate = sampleRate, tailPauseMs = 110)
        assertEquals((rawSamples + 2640) * 2, mastered.size)
        // First sample must be faded to 0 (no start click)
        assertEquals(0, mastered[0].toInt())
        assertEquals(0, mastered[1].toInt())
        // Tail silence must be zero
        assertEquals(0, mastered[mastered.size - 1].toInt())
    }

    @Test
    fun `AI system prompts use BoiPoka Studio v13 and contain zero stale v9 references`() {
        val repo = BoiPokaAiRepository()
        val instruction = repo.buildLiterarySystemInstruction()
        assertTrue("Expected v13 system prompt", instruction.contains("BoiPoka Studio v13"))
        assertFalse("Stale v9 branding must be removed from prompts", instruction.contains("v9", ignoreCase = true))
    }

    @Test
    fun `Sentence Selection, Word Selection, and Paragraph Range Selection remain intact (V12 regression lock)`() {
        val words = listOf(
            PdfWordBox(0, "The", "The", 0.10f, 0.10f, 0.16f, 0.13f, sentenceIndex = 0),
            PdfWordBox(1, "monsoon", "monsoon", 0.17f, 0.10f, 0.30f, 0.13f, sentenceIndex = 0),
            PdfWordBox(2, "arrived.", "arrived", 0.31f, 0.10f, 0.44f, 0.13f, sentenceIndex = 0),
            PdfWordBox(3, "Lanterns", "Lanterns", 0.10f, 0.15f, 0.24f, 0.18f, sentenceIndex = 1),
            PdfWordBox(4, "glowed", "glowed", 0.25f, 0.15f, 0.36f, 0.18f, sentenceIndex = 1),
            PdfWordBox(5, "softly.", "softly", 0.37f, 0.15f, 0.48f, 0.18f, sentenceIndex = 1)
        )
        val layout = PdfPageTextLayout(
            pageIndex = 0,
            words = words,
            sentences = mapOf(
                0 to "The monsoon arrived.",
                1 to "Lanterns glowed softly."
            )
        )

        // Word selection hit-test
        val hit = layout.findWordAt(0.22f, 0.115f)
        assertNotNull(hit)
        assertEquals("monsoon", hit!!.cleanWord)

        // Sentence selection preservation
        assertEquals("The monsoon arrived.", layout.sentenceText(hit.sentenceIndex))
        assertEquals(3, layout.sentenceWords(0).size)
        assertEquals("Lanterns glowed softly.", layout.sentenceText(1))

        // Drag / paragraph range selection preservation
        val dragEnd = layout.findNearestWordForDrag(0.45f, 0.165f)
        assertNotNull(dragEnd)
        assertEquals(5, dragEnd!!.index)
        assertEquals("The monsoon arrived. Lanterns glowed softly.", layout.rangeText(0, 5))
    }

    @Test
    fun `OfflineDictionary resolves English and Bangla words locally and returns null cleanly when absent`() {
        val en1 = OfflineDictionary.lookup("ephemeral", "en", "bn")
        assertNotNull(en1)
        assertTrue(en1!!.translation.contains("ক্ষণস্থায়ী"))

        // Punctuation and capitalization tolerance
        val enPunct = OfflineDictionary.lookup("Ephemeral.", "auto", "bn")
        assertNotNull(enPunct)
        assertEquals("ephemeral", enPunct!!.word)

        // Plural inflection fallback
        val plural = OfflineDictionary.lookup("books", "en", "bn")
        assertNotNull(plural)
        assertEquals("book", plural!!.word)

        // Bangla to English offline hit
        val bn1 = OfflineDictionary.lookup("স্বাধীনতা", "bn", "en")
        assertNotNull(bn1)
        assertTrue(bn1!!.translation.contains("freedom"))

        // Unknown word must cleanly return null offline (no hidden web scraping)
        assertNull(OfflineDictionary.lookup("supercalifragilistic_unlisted", "en", "bn"))
        assertTrue(OfflineDictionary.INTERNET_REQUIRED_MESSAGE.contains("Internet Required"))
    }

    @Test
    fun `BanglaTtsManager clamps speed, pitch, volume, audioQuality and wraps PCM to valid WAV`() {
        val context = ApplicationProvider.getApplicationContext<Context>()
        val ttsManager = BanglaTtsManager(context)
        try {
            ttsManager.setSpeechRate(2.5f)
            assertEquals(1.6f, ttsManager.state.value.speechRate, 0.001f)

            ttsManager.setPitch(0.5f)
            assertEquals(0.75f, ttsManager.state.value.speechPitch, 0.001f)

            ttsManager.setVolume(0.1f)
            assertEquals(0.2f, ttsManager.state.value.volume, 0.001f)

            ttsManager.setAudioQuality("lite")
            assertEquals("lite", ttsManager.state.value.audioQuality)

            val pcm = ByteArray(100) { (it % 127).toByte() }
            val wav = BanglaTtsManager.wrapPcmAsWav(pcm, sampleRate = 24000)
            assertEquals(144, wav.size)
            assertEquals("RIFF", String(wav, 0, 4, Charsets.US_ASCII))
            assertEquals("WAVE", String(wav, 8, 4, Charsets.US_ASCII))

            // Disk cache clearing is safe even when empty
            assertTrue(ttsManager.clearDiskAudioCache() >= 0L)
        } finally {
            ttsManager.shutdown()
        }
    }

    @Test
    fun `Settings V13 catalog covers all 10 categories and offline Bangla and English search works accurately`() {
        // Verify all 10 categories A through J exist
        assertEquals(10, SettingsCategoryId.entries.size)

        // English search
        val themeMatches = SettingsV13Catalog.search("AMOLED", developerModeEnabled = false)
        assertTrue(themeMatches.any { it.categoryId == SettingsCategoryId.APPEARANCE })

        val tqcMatches = SettingsV13Catalog.search("TQC", developerModeEnabled = false)
        assertTrue(tqcMatches.any { it.categoryId == SettingsCategoryId.AI_TRANSLATION })

        // Bangla search
        val fontBnMatches = SettingsV13Catalog.search("ফন্ট", developerModeEnabled = false)
        assertTrue(fontBnMatches.any { it.categoryId == SettingsCategoryId.READING })

        val cacheBnMatches = SettingsV13Catalog.search("ক্যাশ", developerModeEnabled = false)
        assertTrue(cacheBnMatches.any { it.categoryId == SettingsCategoryId.PERFORMANCE_STORAGE })

        val voiceBnMatches = SettingsV13Catalog.search("কণ্ঠস্বর", developerModeEnabled = false)
        assertTrue(voiceBnMatches.any { it.categoryId == SettingsCategoryId.AUDIO_VOICE })

        // Developer-only diagnostics hidden when developerModeEnabled = false
        val hiddenToken = SettingsV13Catalog.search("token", developerModeEnabled = false)
        assertTrue(hiddenToken.isEmpty())

        // Exposed once developerModeEnabled = true
        val visibleToken = SettingsV13Catalog.search("token", developerModeEnabled = true)
        assertTrue(visibleToken.any { it.categoryId == SettingsCategoryId.ADVANCED_DEV })

        // No-match empty result
        assertTrue(SettingsV13Catalog.search("zzzz_not_existing_xyz", developerModeEnabled = true).isEmpty())

        // Human-readable byte formatting
        assertEquals("0 KB", SettingsV13Catalog.formatBytesHuman(0L))
        assertEquals("1.00 MB", SettingsV13Catalog.formatBytesHuman(1024L * 1024L))
    }

    @Test
    fun `Settings V13 search bar UI filters interactively and supports clearing query`() {
        composeTestRule.setContent {
            var query by remember { mutableStateOf("") }
            var devEnabled by remember { mutableStateOf(false) }
            BoiPokaTheme(themeMode = "amoled", accentColorPreset = "emerald") {
                androidx.compose.foundation.layout.Column {
                    SettingsSearchBar(query = query, onQueryChange = { query = it })
                    SettingsToggleRow(
                        title = "Enable Developer Mode",
                        subtitle = "Show Firebase diagnostics",
                        checked = devEnabled,
                        onCheckedChange = { devEnabled = it },
                        testTag = "pref_developer_mode_switch"
                    )
                }
            }
        }

        composeTestRule.onNodeWithTag("settings_search_input").assertIsDisplayed()
        composeTestRule.onNodeWithTag("settings_search_input").performTextInput("ফন্ট")
        composeTestRule.onNodeWithTag("settings_search_clear").assertIsDisplayed()
        composeTestRule.onNodeWithTag("settings_search_clear").performClick()

        composeTestRule.onNodeWithTag("pref_developer_mode_switch").assertIsDisplayed()
        composeTestRule.onNodeWithText("Enable Developer Mode").assertIsDisplayed()
    }

    @Test
    fun `V13 UserPreferencesRepository persists new appearance, typography, audio, and developer settings`() = runBlocking {
        val context = ApplicationProvider.getApplicationContext<Context>()
        val repo = UserPreferencesRepository(context)

        repo.setThemeMode("amoled")
        repo.setAccentColorPreset("amber")
        repo.setUiLanguage("bn")
        repo.setReduceAnimations(true)
        repo.setBnLetterSpacing(0.8f)
        repo.setBnParagraphSpacing(16)
        repo.setBnTextAlignment("justify")
        repo.setReadingWidthPercent(0.85f)
        repo.setTtsPitch(1.15f)
        repo.setTtsVolume(0.8f)
        repo.setTtsAudioQuality("lite")
        repo.setBackgroundAudioEnabled(false)
        repo.setSaveTranslationHistory(false)
        repo.setDeveloperModeEnabled(true)

        val saved = repo.preferences.first()
        assertEquals("amoled", saved.themeMode)
        assertEquals("amber", saved.accentColorPreset)
        assertEquals("bn", saved.uiLanguage)
        assertTrue(saved.reduceAnimations)
        assertEquals(0.8f, saved.bnLetterSpacing, 0.01f)
        assertEquals(16, saved.bnParagraphSpacing)
        assertEquals("justify", saved.bnTextAlignment)
        assertEquals(0.85f, saved.readingWidthPercent, 0.01f)
        assertEquals(1.15f, saved.ttsPitch, 0.01f)
        assertEquals(0.8f, saved.ttsVolume, 0.01f)
        assertEquals("lite", saved.ttsAudioQuality)
        assertFalse(saved.backgroundAudioEnabled)
        assertFalse(saved.saveTranslationHistory)
        assertTrue(saved.developerModeEnabled)
    }

    @Test
    fun `Clearing AI caches preserves user books, bookmarks, highlights, notes, wordbook, and glossary in Room v8`() = runBlocking {
        val context = ApplicationProvider.getApplicationContext<Context>()
        val db = Room.inMemoryDatabaseBuilder(context, BoiPokaDatabase::class.java)
            .allowMainThreadQueries()
            .build()
        try {
            val book = BookEntity(
                id = "v12_existing_book",
                title = "A Thousand Splendid Suns",
                author = "Khaled Hosseini",
                totalPages = 253,
                currentPage = 70,
                bookmarkedPagesCsv = "12,45,70",
                isFavorite = true,
                shelfName = "Fiction"
            )
            val word = WordEntryEntity(
                id = "w_highlight_1",
                bookId = book.id,
                bookTitle = book.title,
                word = "kolba",
                banglaMeaning = "ছোট্ট কুঁড়েঘর",
                highlightColor = "yellow",
                personalNote = "মরিয়মের শৈশবের ঘর"
            )
            val glossary = GlossaryEntity(
                id = "g_1",
                documentId = book.id,
                sourceTerm = "noor",
                targetTerm = "নূর",
                locked = true
            )
            val pageCache = PageAiCacheEntity(
                id = "cache_p70",
                bookId = book.id,
                pageNumber = 70,
                banglaTranslation = "অনুবাদ"
            )
            val snippetCache = TranslationCacheEntity(
                cacheKey = "k_1",
                normalizedQuery = "ephemeral",
                queryText = "ephemeral",
                sourceLanguage = "en",
                targetLanguage = "bn",
                profile = "literary",
                simplify = false,
                translatedText = "ক্ষণস্থায়ী"
            )

            db.bookDao().upsertBook(book)
            db.wordDao().upsertWord(word)
            db.glossaryDao().upsertGlossary(glossary)
            db.pageAiCacheDao().upsertCache(pageCache)
            db.translationCacheDao().upsert(snippetCache)

            // Clear AI caches (simulating Settings -> Clear Cache)
            db.pageAiCacheDao().clearAllCaches()
            db.translationCacheDao().clearAll()

            // Caches cleared
            assertEquals(0, db.pageAiCacheDao().getAllCachesOnce().size)
            assertNull(db.translationCacheDao().getByKey("k_1"))

            // User data 100% preserved
            val preservedBook = db.bookDao().getBookById(book.id)
            assertNotNull(preservedBook)
            assertEquals("12,45,70", preservedBook!!.bookmarkedPagesCsv)
            assertEquals(70, preservedBook.currentPage)
            assertEquals("Fiction", preservedBook.shelfName)

            val preservedWords = db.wordDao().getAllWordsOnce()
            assertEquals(1, preservedWords.size)
            assertEquals("মরিয়মের শৈশবের ঘর", preservedWords.first().personalNote)

            val preservedGlossary = db.glossaryDao().getAllGlossaryOnce()
            assertEquals(1, preservedGlossary.size)
            assertEquals("নূর", preservedGlossary.first().targetTerm)
        } finally {
            db.close()
        }
    }

    @Test
    fun v13_audiobookStreamingSentenceDrainer_emitsCompleteBanglaSentencesImmediately() {
        val pending = StringBuilder()
        // Chunk 1: partial sentence (should wait)
        pending.append("সন্ধ্যার শান্ত আলোয় বইয়ের প্রতিটি ")
        assertEquals(emptyList<String>(), BoiPokaAiRepository.drainCompleteAudiobookSentences(pending))

        // Chunk 2: finishes first Bengali sentence with '।' + starts second sentence
        pending.append("পাতা নতুন গল্পের জানালা খুলে দেয়। রাতের আকাশে ")
        val firstBatch = BoiPokaAiRepository.drainCompleteAudiobookSentences(pending)
        assertEquals(1, firstBatch.size)
        assertEquals("সন্ধ্যার শান্ত আলোয় বইয়ের প্রতিটি পাতা নতুন গল্পের জানালা খুলে দেয়।", firstBatch[0])
        assertEquals("রাতের আকাশে ", pending.toString())

        // Chunk 3: finishes second sentence with newline + third sentence
        pending.append("তারাগুলো ঝিকমিক করছিল।\nতৃতীয় বাক্যটি শুরু হলো")
        val secondBatch = BoiPokaAiRepository.drainCompleteAudiobookSentences(pending)
        assertEquals(1, secondBatch.size)
        assertEquals("রাতের আকাশে তারাগুলো ঝিকমিক করছিল।", secondBatch[0])
        assertEquals("তৃতীয় বাক্যটি শুরু হলো", pending.toString())
    }

    @Test
    fun v13_ttsModelUnavailableClassifier_detectsPermanent404VsTransient() {
        val repo = BoiPokaAiRepository()
        assertTrue(repo.isModelUnavailableError(Exception("HTTP 404 model not found")))
        assertTrue(repo.isModelUnavailableError(Exception("Model is deprecated and shut down")))
        assertFalse(repo.isModelUnavailableError(Exception("HTTP 503 service temporarily overloaded")))
        assertFalse(repo.isModelUnavailableError(Exception("Socket timeout")))
    }

    @Test
    fun v13_homeWidgetWordOfTheDayPicker_isDeterministicAndSafe() {
        assertEquals(0, BoiPokaHomeWidgetProvider.pickWordOfTheDayIndex(0, 120))
        assertEquals(2, BoiPokaHomeWidgetProvider.pickWordOfTheDayIndex(5, 12))
        assertEquals(0, BoiPokaHomeWidgetProvider.pickWordOfTheDayIndex(6, -1))
    }

    @Test
    fun v13_enrichedFeatureActionDock_displaysScannerTextWebVoiceFlashcardsAndWordbook() {
        var scannerClicked = false
        var textWebClicked = false
        composeTestRule.setContent {
            BoiPokaTheme(themeMode = "amoled", accentColorPreset = "emerald") {
                FeatureActionDock(
                    importing = false,
                    voicePersonaName = "নীরা",
                    voiceMode = "human_ai",
                    wordCount = 24,
                    dueCount = 5,
                    onImportClick = {},
                    onVoiceStudioClick = {},
                    onFlashcardsClick = {},
                    onWordbookClick = {},
                    onScannerClick = { scannerClicked = true },
                    onTextWebImportClick = { textWebClicked = true }
                )
            }
        }
        composeTestRule.onNodeWithTag("import_pdf_fab").assertIsDisplayed()
        composeTestRule.onNodeWithTag("feature_scanner_button").assertIsDisplayed().performClick()
        composeTestRule.onNodeWithTag("feature_text_web_import_button").assertIsDisplayed().performClick()
        composeTestRule.onNodeWithTag("home_voice_studio_chip").assertIsDisplayed()
        composeTestRule.onNodeWithTag("stats_due_cards_tile").assertIsDisplayed()
        composeTestRule.onNodeWithTag("home_wordbook_chip").assertIsDisplayed()
        assertTrue(scannerClicked)
        assertTrue(textWebClicked)
    }

    @Test
    fun v13_readerQuizTab_rendersMcqAndGradesAnswersInteractively() {
        val sampleQuiz = PageQuizResult(
            pageNumberOneBased = 4,
            focusMode = "comprehension",
            titleBangla = "পৃষ্ঠা ৪ কুইজ",
            mcqs = listOf(
                QuizMcqItem(
                    question = "গল্পের প্রধান চরিত্র কে?",
                    options = listOf("মরিয়ম", "রশিদ", "তারিক", "জলিল"),
                    correctIndex = 0,
                    explanationBangla = "এই অধ্যায়ে মরিয়ম মূল চরিত্র।"
                )
            ),
            shortQuestions = listOf(
                QuizShortQaItem(
                    question = "কেন গল্পটি গুরুত্বপূর্ণ?",
                    modelAnswerBangla = "এটি সাহস ও সহনশীলতার বার্তা দেয়।"
                )
            )
        )
        composeTestRule.setContent {
            BoiPokaTheme(themeMode = "amoled", accentColorPreset = "emerald") {
                ReaderQuizTab(
                    currentPage = 3,
                    bnFontSize = 16,
                    bnFontFamily = "sans",
                    quizState = AiTaskState.Idle,
                    quizResult = sampleQuiz,
                    onGenerateQuiz = {}
                )
            }
        }
        composeTestRule.onNodeWithTag("reader_quiz_tab").assertIsDisplayed()
        composeTestRule.onNodeWithTag("quiz_score_banner").assertIsDisplayed()
        composeTestRule.onNodeWithTag("quiz_mcq_0_opt_0").assertExists().performClick()
        composeTestRule.onNodeWithText("সঠিক: 1", substring = true).assertIsDisplayed()
        composeTestRule.onNodeWithText("ব্যাখ্যা: এই অধ্যায়ে মরিয়ম মূল চরিত্র।", substring = true).assertExists()
    }

    @Test
    fun v13_bilingualSplitPaneAndHandsFreeOverlay_renderAndRespondToActions() {
        var quoteTriggered = false
        var collapsed = false
        val sampleCache = PageAiCacheEntity(
            id = "split_p1",
            bookId = "b1",
            pageNumber = 0,
            englishExcerpt = "It was a bright cold day in April.",
            banglaTranslation = "এপ্রিলের এক উজ্জ্বল শীতল দিন ছিল।"
        )
        composeTestRule.setContent {
            BoiPokaTheme(themeMode = "amoled", accentColorPreset = "emerald") {
                androidx.compose.foundation.layout.Column {
                    androidx.compose.foundation.layout.Box(
                        modifier = androidx.compose.ui.Modifier.weight(1f)
                    ) {
                        BilingualSplitPane(
                            currentPage = 0,
                            totalPages = 10,
                            pageCache = sampleCache,
                            translationState = AiTaskState.Idle,
                            bnFontSize = 16,
                            bnLineHeightMultiplier = 1.6f,
                            bnFontFamily = "sans",
                            onTranslatePage = {},
                            onStartReadAlong = {},
                            onOpenQuiz = {},
                            onShareQuoteCard = { _, _ -> quoteTriggered = true },
                            onCloseSplitView = {}
                        )
                    }
                    androidx.compose.foundation.layout.Box(
                        modifier = androidx.compose.ui.Modifier.weight(1f)
                    ) {
                        HandsFreeAudiobookOverlay(
                            bookTitle = "Test Book",
                            readAlongState = ReadAlongState(
                                active = true,
                                pageIndex = 0,
                                sentences = listOf("এপ্রিলের এক উজ্জ্বল শীতল দিন ছিল।"),
                                activeSentenceIndex = 0
                            ),
                            ttsState = TtsPlaybackState(speaking = true, readAlongActive = true),
                            bnFontFamily = "sans",
                            onTogglePlayPause = {},
                            onPrevSentence = {},
                            onNextSentence = {},
                            onToggleAutoAdvance = {},
                            onCycleSleepTimer = {},
                            onCycleSpeed = {},
                            onStopAndClose = {},
                            onCollapse = { collapsed = true }
                        )
                    }
                }
            }
        }
        composeTestRule.onNodeWithTag("bilingual_split_pane").assertIsDisplayed()
        composeTestRule.onNodeWithTag("split_pane_quote_btn").performClick()
        composeTestRule.onNodeWithTag("hands_free_audiobook_overlay").assertIsDisplayed()
        composeTestRule.onNodeWithTag("hands_free_collapse_btn").performClick()
        assertTrue(quoteTriggered)
        assertTrue(collapsed)
    }

    @Test
    fun v13_filterNarrativePdfSentences_stripsRunningBookHeaderAndPageNumber() {
        val rawPage = listOf(
            0 to "A THOUSAND SPLENDID SUNS",
            1 to "look at him directly and never used coarse language around him.",
            2 to "Nana asked about his businesses.",
            3 to "When she told him that Nargis was expecting her third child, Jalil nodded.",
            4 to "\"Well. You must be happy,\" Nana said.",
            5 to "16"
        )
        val filtered = ReaderViewModel.filterNarrativePdfSentences(
            pdfGroupedSentences = rawPage,
            bookTitle = "A Thousand Splendid Suns"
        )
        assertEquals(listOf(1, 2, 3, 4), filtered.map { it.first })
    }

    @Test
    fun v13_alignedAudiobookStreamParser_mapsExactPdfIdsWithoutLeakingTags() {
        val orderedIds = listOf(1, 2, 3, 4)
        val cursor = IntArray(1) { 0 }
        val pending = StringBuilder()

        pending.append("[1] সে সরাসরি তার দিকে তাকাত না।\n[2] নানা তার ")
        val batch1 = BoiPokaAiRepository.drainCompleteAlignedAudiobookLines(pending, orderedIds, cursor)
        assertEquals(listOf(1 to "সে সরাসরি তার দিকে তাকাত না।"), batch1)

        pending.append("ব্যবসার খোঁজ নিল।\n[3] যখন সে বলল, জলিল মাথা নাড়ল।\n[4] নানা বলল, \"বেশ। আপনার তো আনন্দিত হওয়ারই কথা।\"\n")
        val batch2 = BoiPokaAiRepository.drainCompleteAlignedAudiobookLines(pending, orderedIds, cursor)
        assertEquals(3, batch2.size)
        assertEquals(2, batch2[0].first)
        assertEquals(3, batch2[1].first)
        assertEquals(4, batch2[2].first)
        assertFalse(batch2[2].second.contains("[4]"))
    }

    @Test
    fun v13_characterWeightFallbackAlignment_alignsNanaDialogueWithoutOneLineLag() {
        val narrativePdf = listOf(
            1 to "look at him directly and never used coarse language around him.",
            2 to "When she laughed she covered her mouth with a fist to hide the bad tooth.",
            3 to "Nana asked about his businesses. And his wives too.",
            4 to "When she told him that she had heard, through Bibi jo, that his youngest wife, Nargis, was expecting her third child, Jalil smiled courteously and nodded.",
            5 to "\"Well. You must be happy,\" Nana said. \"How many is that for you, now mashallah? Ten?\"",
            6 to "Jalil said yes, ten."
        )
        val cachedBangla = listOf(
            "সে সরাসরি তার দিকে তাকাত না এবং তার সামনে অশালীন ভাষা ব্যবহার করত না।",
            "হাসার সময় ভাঙা দাঁত লুকোতে সে মুঠো দিয়ে মুখ ঢেকে নিত।",
            "নানা তার ব্যবসা আর স্ত্রীদের খোঁজ নিল।",
            "যখন সে জানাল যে বিবি জোর মাধ্যমে শুনেছে তার কনিষ্ঠ স্ত্রী নার্গিস তৃতীয় সন্তানের মা হতে চলেছে, জলিল ভদ্রভাবে হেসে মাথা নাড়ল।",
            "নানা বললো, \"বেশ। আপনার তো আনন্দিত হওয়ারই কথা। এবার তা হলে আপনাদের সন্তানসংখ্যা কত হলো? দশ?\"",
            "জলিল হ্যাঁ বলল, দশ।"
        )
        val mapped = ReaderViewModel.mapBanglaSentencesToPdfIndicesByWeight(cachedBangla, narrativePdf)
        // Index 4 ("নানা বললো, বেশ...") MUST map to PDF sentence 5 (Nana dialogue), NOT sentence 4 (When she told him...)
        assertEquals(5, mapped[4])
        assertEquals(4, mapped[3])
    }

    @Test
    fun v13_onDeviceMlKitTranslator_resolvesLanguagesSplitsParagraphsAndTracksPackReadiness() {
        // ML Kit language code mapping
        assertEquals("en", OnDeviceMlKitTranslator.toMlKitCode("en"))
        assertEquals("bn", OnDeviceMlKitTranslator.toMlKitCode("bn-BD"))
        assertEquals("hi", OnDeviceMlKitTranslator.toMlKitCode("hi"))
        assertEquals("ar", OnDeviceMlKitTranslator.toMlKitCode("ar"))
        assertEquals("ur", OnDeviceMlKitTranslator.toMlKitCode("ur"))
        assertNull(OnDeviceMlKitTranslator.toMlKitCode("auto"))

        // Auto source detection for Bengali vs English text
        assertEquals("bn", OnDeviceMlKitTranslator.resolveSourceCode("বইপোকা স্টুডিও একটি আধুনিক পাঠ্য অ্যাপ।", "auto", "en"))
        assertEquals("en", OnDeviceMlKitTranslator.resolveSourceCode("Reading deepens empathy and focus.", "auto", "bn"))
        assertEquals("fr", OnDeviceMlKitTranslator.resolveSourceCode("Bonjour tout le monde", "fr", "bn"))

        // Paragraph-preserving chunking for offline full-page translation
        val multiPara = "First paragraph here.\n\nSecond paragraph with more words.\n\nThird paragraph."
        val paras = OnDeviceMlKitTranslator.splitParagraphsForOfflineTranslation(multiPara, maxBlockChars = 900)
        assertEquals(3, paras.size)
        assertEquals("First paragraph here.", paras[0])
        assertEquals("Third paragraph.", paras[2])

        // Oversized single paragraph splits cleanly along sentence boundaries
        val longPara = (1..12).joinToString(" ") { "This is sentence number $it in a long literary paragraph." }
        val splitBlocks = OnDeviceMlKitTranslator.splitParagraphsForOfflineTranslation(longPara, maxBlockChars = 140)
        assertTrue(splitBlocks.size >= 4)
        assertTrue(splitBlocks.all { it.length <= 140 })

        // Pack readiness state requires both EN pivot and BN
        assertFalse(OfflineModelPackState(downloadedLanguages = emptySet()).isBanglaEnglishReady)
        assertFalse(OfflineModelPackState(downloadedLanguages = setOf("en")).isBanglaEnglishReady)
        assertFalse(OfflineModelPackState(downloadedLanguages = setOf("bn")).isBanglaEnglishReady)
        assertTrue(OfflineModelPackState(downloadedLanguages = setOf("en", "bn")).isBanglaEnglishReady)

        // Settings catalog surfaces Offline ML Kit pack manager via English and Bangla queries
        assertTrue(SettingsV13Catalog.search("mlkit", developerModeEnabled = false).any { it.id == "offline_mlkit_packs" })
        assertTrue(SettingsV13Catalog.search("অফলাইন", developerModeEnabled = false).any { it.id == "offline_mlkit_packs" })
    }

    @Test
    fun v14_uiLocalizationAndTypographyConfig_applyAllSixPreviouslyUnwiredSettings() {
        val bnStrings = com.example.ui.theme.BoiPokaUiStrings.forLanguageMode("bn")
        val enStrings = com.example.ui.theme.BoiPokaUiStrings.forLanguageMode("en")
        assertEquals("লাইব্রেরি", bnStrings.navLibrary)
        assertEquals("Library", enStrings.navLibrary)

        val prefs = com.example.data.local.UserStudyPreferences(
            bnLetterSpacing = 0.9f,
            bnParagraphSpacing = 18,
            bnTextAlignment = "justify",
            readingWidthPercent = 0.85f
        )
        val cfg = com.example.ui.theme.BanglaReadingTypographyConfig.fromPreferences(prefs)
        assertEquals(0.9f, cfg.letterSpacingSp, 0.01f)
        assertEquals(18, cfg.paragraphSpacingDp)
        assertEquals(androidx.compose.ui.text.style.TextAlign.Justify, cfg.textAlign)
        assertEquals(0.85f, cfg.clampedWidthFraction, 0.01f)
    }

    @Test
    fun v14_articleAndTextImporter_extractsHtmlAndCreatesReadableEpubWithRichBlocks() = runBlocking {
        val context = ApplicationProvider.getApplicationContext<Context>()
        val html = """
            <html><head><title>Monsoon Essay — Daily Star</title></head>
            <body>
              <nav>Menu Home About</nav>
              <article>
                <h1>The Monsoon Over Padma</h1>
                <p>By late afternoon, slate-blue clouds gathered over the wide river.</p>
                <blockquote>Rivers remember far more than cities ever care to write down.</blockquote>
              </article>
            </body></html>
        """.trimIndent()

        val (title, paragraphs) = com.example.data.pdf.ArticleAndTextImporter.extractReadableArticleFromHtml(html)
        assertEquals("Monsoon Essay — Daily Star", title)
        assertTrue(paragraphs.any { it.contains("slate-blue clouds") })
        assertFalse(paragraphs.any { it.contains("Menu Home About") })

        val outDir = java.io.File(context.cacheDir, "v14_test_books").apply { mkdirs() }
        val res = com.example.data.pdf.ArticleAndTextImporter.createEpubBookFile(
            booksDir = outDir,
            title = title,
            author = "Test Author",
            paragraphs = paragraphs
        )
        assertTrue(res.isSuccess)
        val imported = res.getOrThrow()
        assertTrue(imported.epubFile.exists())
        val session = com.example.data.pdf.EpubBookSession(imported.epubFile)
        assertTrue(session.open())
        val blocks = session.getPage(0)?.blocks.orEmpty()
        assertTrue(blocks.any { it is com.example.data.pdf.EpubContentBlock.Heading })
        assertTrue(blocks.any { it is com.example.data.pdf.EpubContentBlock.Paragraph })
        imported.epubFile.delete()
        Unit
    }

    @Test
    fun v14_localBackupAndRoomV9BookChat_roundTripAllStudyDataCleanly() = runBlocking {
        val context = ApplicationProvider.getApplicationContext<Context>()
        val db1 = Room.inMemoryDatabaseBuilder(context, BoiPokaDatabase::class.java)
            .allowMainThreadQueries()
            .build()
        val db2 = Room.inMemoryDatabaseBuilder(context, BoiPokaDatabase::class.java)
            .allowMainThreadQueries()
            .build()
        try {
            db1.bookDao().upsertBook(
                BookEntity(
                    id = "b_v14",
                    title = "Gitanjali",
                    author = "Tagore",
                    totalPages = 100,
                    currentPage = 24,
                    shelfName = "Poetry",
                    isFavorite = true
                )
            )
            db1.wordDao().upsertWord(
                WordEntryEntity(
                    id = "w_v14",
                    bookId = "b_v14",
                    bookTitle = "Gitanjali",
                    word = "serene",
                    banglaMeaning = "শান্ত, সমাহিত",
                    highlightColor = "mint",
                    personalNote = "Favorite poetic adjective",
                    startWordIndex = 10,
                    endWordIndex = 11
                )
            )
            db1.bookChatDao().upsertMessage(
                com.example.data.local.BookChatMessageEntity(
                    id = "chat_1",
                    bookId = "b_v14",
                    isUser = true,
                    text = "এই অধ্যায়ের মূল ভাব কী?",
                    citedPagesCsv = "25"
                )
            )

            val json = com.example.data.local.LocalBackupManager.serializeBackupJson(
                books = db1.bookDao().getAllBooksOnce(),
                words = db1.wordDao().getAllWordsOnce(),
                glossary = db1.glossaryDao().getAllGlossaryOnce(),
                sessions = db1.readingSessionDao().getAllSessionsOnce(),
                chats = db1.bookChatDao().getAllMessagesOnce()
            )

            val restored = com.example.data.local.LocalBackupManager.restoreBackupFromJson(
                jsonText = json,
                bookDao = db2.bookDao(),
                wordDao = db2.wordDao(),
                glossaryDao = db2.glossaryDao(),
                readingSessionDao = db2.readingSessionDao(),
                bookChatDao = db2.bookChatDao()
            )
            assertTrue(restored.isSuccess)
            val restoredBook = db2.bookDao().getBookById("b_v14")
            assertNotNull(restoredBook)
            assertEquals("Poetry", restoredBook!!.shelfName)
            assertTrue(restoredBook.isFavorite)

            val restoredWord = db2.wordDao().getAllWordsOnce().first()
            assertEquals("mint", restoredWord.highlightColor)
            assertEquals("Favorite poetic adjective", restoredWord.personalNote)
            assertEquals(10, restoredWord.startWordIndex)

            val restoredChats = db2.bookChatDao().getMessagesForBookOnce("b_v14")
            assertEquals(1, restoredChats.size)
            assertEquals("এই অধ্যায়ের মূল ভাব কী?", restoredChats.first().text)
            assertEquals(listOf(25), restoredChats.first().citedPagesList())
        } finally {
            db1.close()
            db2.close()
        }
    }

    @Test
    fun v14_ankiDeckExporterAndSpellingNormalizer_roundTripVocabulary() {
        val sample = listOf(
            WordEntryEntity(
                id = "w1",
                word = "ephemeral",
                banglaMeaning = "ক্ষণস্থায়ী",
                pronunciation = "ih-FEM-er-uhl",
                contextSentence = "Fame is ephemeral.",
                bookTitle = "Sample Book",
                starred = true
            )
        )
        val tsv = com.example.data.local.AnkiDeckExporter.toAnkiTsv(sample)
        assertTrue(tsv.contains("#separator:tab"))
        assertTrue(tsv.contains("ephemeral\tক্ষণস্থায়ী"))

        val parsed = com.example.data.local.AnkiDeckExporter.parseTsvOrCsv(tsv)
        assertEquals(1, parsed.size)
        assertEquals("ephemeral", parsed.first().word)
        assertEquals("ক্ষণস্থায়ী", parsed.first().banglaMeaning)
        assertEquals("ih-FEM-er-uhl", parsed.first().pronunciation)

        assertEquals("ephemeral", com.example.ui.screens.normalizeSpelling("  Ephemeral! "))
        assertTrue(com.example.data.pdf.ScannedPdfOcrHelper.endsSentence("অবশেষে বৃষ্টি নামল।"))
        assertFalse(com.example.data.pdf.ScannedPdfOcrHelper.endsSentence("running"))
    }

    @Test
    fun v14_ttsTransientRpmCooldown_escalatesAndAutoRecoversWithoutPermanentBan() {
        val repo = BoiPokaAiRepository()
        val model = com.example.data.ai.MODEL_TTS_PREVIEW_FALLBACK
        val t0 = 1_000_000L

        assertFalse(repo.isTtsModelOnCooldown(model, nowMs = t0))
        assertEquals(0L, repo.soonestTtsCooldownRemainingMs(listOf(model), nowMs = t0))

        // 1st RPM 429 triggers 12s temporary cooldown (never permanent session ban)
        val cd1 = repo.recordTtsTransientCooldown(model, isQuota = true, isDailyQuota = false, nowMs = t0)
        assertEquals(12_000L, cd1)
        assertTrue(repo.isTtsModelOnCooldown(model, nowMs = t0 + 5_000L))
        assertEquals(7_000L, repo.soonestTtsCooldownRemainingMs(listOf(model), nowMs = t0 + 5_000L))

        // Auto-recovers cleanly as soon as cooldown expires
        assertFalse(repo.isTtsModelOnCooldown(model, nowMs = t0 + 12_000L))
        assertEquals(0L, repo.soonestTtsCooldownRemainingMs(listOf(model), nowMs = t0 + 12_000L))

        // Repeated RPM 429 escalates smoothly (24s -> 40s -> 60s), then success resets counter
        val cd2 = repo.recordTtsTransientCooldown(model, isQuota = true, isDailyQuota = false, nowMs = t0 + 13_000L)
        assertEquals(24_000L, cd2)
        repo.clearTtsModelCooldown(model)
        assertFalse(repo.isTtsModelOnCooldown(model, nowMs = t0 + 13_500L))
        val cdAfterReset = repo.recordTtsTransientCooldown(model, isQuota = true, isDailyQuota = false, nowMs = t0 + 14_000L)
        assertEquals(12_000L, cdAfterReset)
    }

    @Test
    fun v14_ttsQuotaClassifierAndFallbackNotice_distinguishRpmCooldownFromDailyQuota() {
        val repo = BoiPokaAiRepository()
        assertFalse(repo.isDailyQuotaExhaustedError(Exception("HTTP 429 RESOURCE_EXHAUSTED rate limit exceeded")))
        assertTrue(repo.isDailyQuotaExhaustedError(Exception("HTTP 429 requests per day quota exceeded")))
        assertTrue(repo.isDailyQuotaExhaustedError(Exception("Daily quota limit reached")))
        assertFalse(repo.isModelUnavailableError(Exception("HTTP 429 RESOURCE_EXHAUSTED")))
        assertTrue(repo.isModelUnavailableError(Exception("Invalid model name")))

        val tts = BanglaTtsManager(androidx.test.core.app.ApplicationProvider.getApplicationContext(), repo)
        try {
            val rpmNotice = tts.buildAiFallbackNotice("AI voice cooling down (12s) — auto-resuming shortly.")
            assertTrue(rpmNotice.contains("cooling down", ignoreCase = true))
            assertTrue(rpmNotice.contains("auto-resum", ignoreCase = true))
            val dailyNotice = tts.buildAiFallbackNotice("HTTP 429 requests per day quota exceeded")
            assertTrue(dailyNotice.contains("daily quota", ignoreCase = true))
        } finally {
            tts.shutdown()
        }
    }

    @Test
    fun v14_banglaPdfConverter_clamps500PageRangeAndGeneratesMultiBatchPdf() = kotlinx.coroutines.runBlocking {
        // 1. 500-page range clamping rules
        assertEquals(
            1 to 500,
            com.example.data.pdf.BanglaPdfConversionEngine.clampPageRange(1, 720, 720)
        )
        assertEquals(
            251 to 700,
            com.example.data.pdf.BanglaPdfConversionEngine.clampPageRange(251, 700, 700)
        )
        assertEquals(
            201 to 700,
            com.example.data.pdf.BanglaPdfConversionEngine.clampPageRange(201, 900, 900)
        )
        assertEquals(
            10 to 10,
            com.example.data.pdf.BanglaPdfConversionEngine.clampPageRange(10, 5, 100)
        )

        // 2. Bangla script detector
        assertTrue(com.example.data.pdf.BanglaPdfConversionEngine.isMostlyBanglaText("পদ্মার তীরে সন্ধ্যার নরম আলোয় বই পড়ার আনন্দই আলাদা।"))
        assertFalse(com.example.data.pdf.BanglaPdfConversionEngine.isMostlyBanglaText("By late afternoon, slate-blue clouds gathered along the eastern bend of the river."))

        // 3. Multi-batch (> 20 pages) low-memory Bangla PDF generation (Clean + Bilingual)
        val ctx = androidx.test.core.app.ApplicationProvider.getApplicationContext<android.content.Context>()
        val samplePages = (1..25).map { idx ->
            com.example.data.pdf.ConvertedPageContent(
                sourcePageNumberOneBased = idx,
                sourceText = "Chapter $idx: The monsoon wind swept across the quiet river bank.",
                banglaText = "অধ্যায় $idx: বর্ষার শীতল হাওয়া শান্ত নদীর তীর জুড়ে বয়ে গেল।",
                engineBadge = "Offline"
            )
        }
        var maxBatchSeen = 0
        val cleanRes = com.example.data.pdf.BanglaPdfGenerator.generateBanglaBookPdf(
            context = ctx,
            bookTitle = "Monsoon Tales",
            author = "Test Author",
            pages = samplePages,
            layoutMode = com.example.data.pdf.BanglaPdfLayoutMode.CLEAN_BANGLA,
            startPageOneBased = 1,
            endPageOneBased = 25,
            engineSummaryLabel = "ML Kit On-Device Offline",
            onBuildProgress = { done, _ -> if (done > maxBatchSeen) maxBatchSeen = done }
        )
        try {
            assertTrue("Generated Bangla PDF must exist", cleanRes.outputFile.exists())
            assertTrue("Generated Bangla PDF must be non-empty", cleanRes.fileSizeBytes > 100L)
            assertEquals(25, cleanRes.sourcePagesIncluded)
            assertTrue("Must execute multi-batch pipeline for 25 pages", maxBatchSeen >= 2)
            val header = cleanRes.outputFile.inputStream().use {
                val buf = ByteArray(16)
                val n = it.read(buf)
                String(buf, 0, n.coerceAtLeast(0), Charsets.ISO_8859_1)
            }
            assertTrue("Output file must be a valid %PDF-", header.contains("%PDF-"))
        } finally {
            cleanRes.outputFile.delete()
        }
    }

    @Test
    fun v14_featureActionDock_displaysBanglaPdfConverterButtonAndHandlesClick() {
        var converterClicked = false
        composeTestRule.setContent {
            BoiPokaTheme(themeMode = "amoled", accentColorPreset = "emerald") {
                FeatureActionDock(
                    importing = false,
                    voicePersonaName = "মীরা",
                    voiceMode = "human_ai",
                    wordCount = 12,
                    dueCount = 3,
                    onImportClick = {},
                    onVoiceStudioClick = {},
                    onFlashcardsClick = {},
                    onWordbookClick = {},
                    onBanglaPdfConverterClick = { converterClicked = true }
                )
            }
        }
        composeTestRule.onNodeWithTag("feature_bangla_pdf_converter_button")
            .assertIsDisplayed()
            .performClick()
        assertTrue(converterClicked)
    }

    @Test
    fun v14_bookGradeBanglaPdfPipeline_cleansProseEnforcesGlossaryFiltersCacheAndDetectsHeadings() {
        val repo = BoiPokaAiRepository()

        // 1. Clean prose post-processing strips markdown fences, bold markers, headings, and chatty prefixes
        val messyModelOutput = """
            ```markdown
            বাংলা অনুবাদ:
            ## অধ্যায় ১: **পদ্মার তীরে**

            বর্ষার সন্ধ্যায় *নদীর ধারে* মৃদু হাওয়া বইছিল।
            ```
        """.trimIndent()
        val cleaned = repo.cleanBookGradeBanglaProse(messyModelOutput)
        assertFalse(cleaned.contains("```"))
        assertFalse(cleaned.contains("**"))
        assertFalse(cleaned.contains("##"))
        assertFalse(cleaned.startsWith("বাংলা অনুবাদ"))
        assertTrue(cleaned.contains("অধ্যায় ১: পদ্মার তীরে"))
        assertTrue(cleaned.contains("বর্ষার সন্ধ্যায় নদীর ধারে মৃদু হাওয়া বইছিল।"))

        // 2. Book-Grade cache discriminator rejects ML Kit offline cache so Gemini 4 upgrades it
        val offlineEntry = PageAiCacheEntity(
            id = "offline_p1",
            bookId = "b1",
            pageNumber = 0,
            banglaTranslation = "অফলাইন অনুবাদ।",
            literaryNotes = "ML Kit On-Device Offline translation"
        )
        val bookGradeEntry = PageAiCacheEntity(
            id = "ai_p1",
            bookId = "b1",
            pageNumber = 0,
            banglaTranslation = "প্রকাশনা-মানের সাহিত্যিক বাংলা অনুবাদ।",
            literaryNotes = "Gemini 4 Book-Grade AI (literary)"
        )
        assertFalse(com.example.data.pdf.BanglaPdfConversionEngine.isBookGradeCacheEntry(offlineEntry))
        assertTrue(com.example.data.pdf.BanglaPdfConversionEngine.isBookGradeCacheEntry(bookGradeEntry))

        // 3. Glossary matching prioritizes locked terms and matches case-insensitively on source page
        val glossary = listOf(
            GlossaryEntity(id = "g1", documentId = "b1", sourceTerm = "kolba", targetTerm = "কলবা", locked = false),
            GlossaryEntity(id = "g2", documentId = "b1", sourceTerm = "Mariam", targetTerm = "মরিয়ম", locked = true),
            GlossaryEntity(id = "g3", documentId = "b1", sourceTerm = "Herat", targetTerm = "হেরাত", locked = false),
            GlossaryEntity(id = "g4", documentId = "b1", sourceTerm = "Kabul", targetTerm = "কাবুল", locked = true)
        )
        val matched = com.example.data.pdf.BanglaPdfConversionEngine.matchGlossaryForPage(
            pageText = "Inside the small kolba near Herat, mariam waited by the window.",
            glossary = glossary
        )
        assertEquals(listOf("Mariam", "kolba", "Herat"), matched.map { it.sourceTerm })
        assertFalse(matched.any { it.sourceTerm == "Kabul" })

        // 4. Book-grade PDF typesetter heading detection
        assertTrue(com.example.data.pdf.BanglaPdfGenerator.isChapterOrSectionHeading("অধ্যায় ১: পদ্মার তীরে"))
        assertTrue(com.example.data.pdf.BanglaPdfGenerator.isChapterOrSectionHeading("Chapter 2: The Quiet River"))
        assertTrue(com.example.data.pdf.BanglaPdfGenerator.isChapterOrSectionHeading("ভূমিকা"))
        assertFalse(com.example.data.pdf.BanglaPdfGenerator.isChapterOrSectionHeading("বর্ষার সন্ধ্যায় নদীর ধারে মৃদু হাওয়া বইছিল।"))
        assertFalse(com.example.data.pdf.BanglaPdfGenerator.isChapterOrSectionHeading("42"))
    }

    @Test
    fun v14_publishReadiness_webImporterHostSafetyBoundedReadAndAccountDeletionCatalog() {
        // 1. Private / loopback / metadata hosts must be rejected by Web Article Importer
        assertFalse(com.example.data.pdf.ArticleAndTextImporter.isSafePublicWebHost("localhost"))
        assertFalse(com.example.data.pdf.ArticleAndTextImporter.isSafePublicWebHost("127.0.0.1"))
        assertFalse(com.example.data.pdf.ArticleAndTextImporter.isSafePublicWebHost("169.254.169.254"))
        assertFalse(com.example.data.pdf.ArticleAndTextImporter.isSafePublicWebHost("10.0.0.5"))
        assertFalse(com.example.data.pdf.ArticleAndTextImporter.isSafePublicWebHost("192.168.1.1"))
        assertFalse(com.example.data.pdf.ArticleAndTextImporter.isSafePublicWebHost("172.16.0.1"))
        assertFalse(com.example.data.pdf.ArticleAndTextImporter.isSafePublicWebHost("[::1]"))
        assertTrue(com.example.data.pdf.ArticleAndTextImporter.isSafePublicWebHost("en.wikipedia.org"))
        assertTrue(com.example.data.pdf.ArticleAndTextImporter.isSafePublicWebHost("www.thedailystar.net"))

        // 2. Bounded response reader strictly caps payload size
        val oversized = "A".repeat(1200).byteInputStream()
        val capped = com.example.data.pdf.ArticleAndTextImporter.readUtf8Bounded(oversized, maxBytes = 256)
        assertEquals(256, capped.length)

        // 3. Google Play Account Deletion setting is discoverable in English and Bangla
        assertTrue(SettingsV13Catalog.search("delete account", developerModeEnabled = false).any { it.id == "account_delete" })
        assertTrue(SettingsV13Catalog.search("অ্যাকাউন্ট মুছুন", developerModeEnabled = false).any { it.id == "account_delete" })
    }

    @Test
    fun v14_banglaPdfConverter_liveProgressPercentEtaAndActiveBannerRenderCorrectly() {
        val preparing = com.example.data.pdf.BanglaPdfConversionState(
            phase = com.example.data.pdf.BanglaConversionPhase.PREPARING_MODEL,
            totalPagesInJob = 100
        )
        assertEquals(4, preparing.progressPercent)

        val translatingHalf = com.example.data.pdf.BanglaPdfConversionState(
            phase = com.example.data.pdf.BanglaConversionPhase.TRANSLATING,
            bookTitle = "Atomic Habits",
            totalPagesInJob = 100,
            completedPages = 50,
            statusDetail = "পাতা 50/100 • Gemini 4 Book-Grade AI"
        )
        assertEquals(47, translatingHalf.progressPercent)

        val building = com.example.data.pdf.BanglaPdfConversionState(
            phase = com.example.data.pdf.BanglaConversionPhase.BUILDING_PDF,
            buildBatchDone = 3,
            buildBatchTotal = 5
        )
        assertTrue(building.progressPercent in 90..99)

        assertEquals(60L, com.example.ui.screens.estimateRemainingSeconds(elapsedSec = 60L, completedPages = 50, totalPages = 100))
        assertEquals("1:05", com.example.ui.screens.formatDurationMinSec(65L))
        assertEquals("1:01:05", com.example.ui.screens.formatDurationMinSec(3665L))

        var bannerClicked = false
        composeTestRule.setContent {
            BoiPokaTheme(themeMode = "amoled", accentColorPreset = "emerald") {
                com.example.ui.screens.ActiveBanglaConversionBanner(
                    state = translatingHalf,
                    onClick = { bannerClicked = true },
                    onPause = {}
                )
            }
        }
        composeTestRule.onNodeWithTag("active_bangla_conversion_banner")
            .assertIsDisplayed()
            .performClick()
        assertTrue(bannerClicked)
        composeTestRule.onNodeWithText("47%").assertIsDisplayed()
    }

    @Test
    fun v14_banglaPdfConverter_chunkingBatchingAnd429AutoRetryLogicAreSound() {
        // 1. Sub-page paragraph-aware chunking never truncates long dense pages
        val longPage = (1..12).joinToString("\n\n") { idx ->
            "Paragraph $idx: " + "This is a rich literary English sentence with nuanced details. ".repeat(14)
        }
        assertTrue(longPage.length > 9_000)
        val chunks = BoiPokaAiRepository.splitTextIntoBookChunks(longPage, maxChunkChars = 3_000)
        assertTrue(chunks.size >= 4)
        assertTrue(chunks.all { it.length <= 3_000 })
        assertTrue(chunks.first().startsWith("Paragraph 1:"))
        assertTrue(chunks.last().contains("Paragraph 12:"))

        // 2. Multi-page smart batching parser extracts all pages strictly and rejects partial output
        val validBatchResponse = """
            <<<PAGE_5>>>
            পঞ্চম পাতার বিশুদ্ধ বাংলা অনুবাদ এখানে আছে।
            <<<END_PAGE_5>>>

            <<<PAGE_6>>>
            ষষ্ঠ পাতার সাহিত্যিক বাংলা অনুবাদ এখানে রয়েছে।
            <<<END_PAGE_6>>>
        """.trimIndent()
        val parsed = BoiPokaAiRepository.parseBatchedPagesResponse(validBatchResponse, listOf(5, 6))
        assertNotNull(parsed)
        assertEquals(2, parsed!!.size)
        assertTrue(parsed[5]!!.contains("পঞ্চম পাতার"))
        assertTrue(parsed[6]!!.contains("ষষ্ঠ পাতার"))

        val brokenBatchResponse = "<<<PAGE_5>>>শুধু পঞ্চম পাতা আছে<<<END_PAGE_5>>>"
        assertNull(BoiPokaAiRepository.parseBatchedPagesResponse(brokenBatchResponse, listOf(5, 6)))

        // 3. 429 Exponential Backoff schedule escalates cleanly
        assertEquals(4, com.example.data.pdf.BanglaPdfConversionEngine.computeRateLimitBackoffSeconds(1))
        assertEquals(9, com.example.data.pdf.BanglaPdfConversionEngine.computeRateLimitBackoffSeconds(2))
        assertEquals(18, com.example.data.pdf.BanglaPdfConversionEngine.computeRateLimitBackoffSeconds(3))
        assertEquals(32, com.example.data.pdf.BanglaPdfConversionEngine.computeRateLimitBackoffSeconds(4))

        // 4. Timed text-model quota cooldown recovers automatically after expiry (no permanent session lock!)
        val aiRepo = BoiPokaAiRepository()
        val t0 = 1_000_000L
        val cooldownMs = aiRepo.recordTextModelQuotaCooldown("gemini-3.5-flash", isDailyQuota = false, nowMs = t0)
        assertEquals(45_000L, cooldownMs)
        assertTrue(aiRepo.isTextModelOnCooldown("gemini-3.5-flash", nowMs = t0 + 10_000L))
        assertFalse(aiRepo.isTextModelOnCooldown("gemini-3.5-flash", nowMs = t0 + 46_000L))

        // 5. Retry classification distinguishes transient 429 from daily quota / parse fallback
        assertTrue(aiRepo.isRetryableRateLimitOrTransient(RuntimeException("HTTP 429 Too Many Requests")))
        assertTrue(aiRepo.isRetryableRateLimitOrTransient(RuntimeException("503 service temporarily unavailable")))
        assertFalse(aiRepo.isRetryableRateLimitOrTransient(RuntimeException("429 quota exceeded per day RPD")))
        assertFalse(aiRepo.isRetryableRateLimitOrTransient(com.example.data.ai.BatchParseFallbackException("missing tag")))
    }

    @Test
    fun v14_byokProviderStoreRestClientAndSettingsUiAreSecureAndInteractive() {
        // 1. Key masking & model ID sanitization (blocks path traversal)
        assertEquals("AIza••••••9xQp", com.example.data.ai.ByokProviderStore.maskApiKey("AIzaSyDummyTestKey12349xQp"))
        assertEquals("••••••", com.example.data.ai.ByokProviderStore.maskApiKey("short"))
        assertEquals(
            "gemini-3.8-flash",
            com.example.data.ai.ByokProviderStore.sanitizeModelId("../../etc/passwd", com.example.data.ai.ByokProviderStore.DEFAULT_GEMINI_BYOK_MODEL)
        )
        assertEquals(
            "deepseek/deepseek-chat-v3-0324:free",
            com.example.data.ai.ByokProviderStore.sanitizeModelId("deepseek/deepseek-chat-v3-0324:free", "openrouter/free")
        )

        // 2. Gemini & OpenRouter JSON response parsers
        val geminiJson = """{"candidates":[{"content":{"parts":[{"text":"এটি একটি সুন্দর বাংলা অনুবাদ।"}]}}]}"""
        assertEquals("এটি একটি সুন্দর বাংলা অনুবাদ।", com.example.data.ai.ByokRestClient.parseGeminiGenerateContentResponse(geminiJson))

        val openRouterJson = """{"choices":[{"message":{"content":"ওপেনরাউটার থেকে প্রাপ্ত বাংলা অনুবাদ।"}}]}"""
        assertEquals("ওপেনরাউটার থেকে প্রাপ্ত বাংলা অনুবাদ।", com.example.data.ai.ByokRestClient.parseOpenRouterChatResponse(openRouterJson))

        // 3. ByokApiException retry classification (429/503 retryable, 401/403/404 non-retryable -> triggers Built-in fallback)
        val aiRepo = BoiPokaAiRepository()
        assertTrue(aiRepo.isRetryableRateLimitOrTransient(com.example.data.ai.ByokApiException(429, com.example.data.ai.AiProviderMode.GOOGLE_GEMINI, "429")))
        assertTrue(aiRepo.isRetryableRateLimitOrTransient(com.example.data.ai.ByokApiException(503, com.example.data.ai.AiProviderMode.OPENROUTER, "503")))
        assertFalse(aiRepo.isRetryableRateLimitOrTransient(com.example.data.ai.ByokApiException(401, com.example.data.ai.AiProviderMode.GOOGLE_GEMINI, "Invalid key")))
        assertFalse(aiRepo.isRetryableRateLimitOrTransient(com.example.data.ai.ByokApiException(402, com.example.data.ai.AiProviderMode.OPENROUTER, "No credits")))

        // 4. Settings Search finds BYOK in English and Bangla
        assertTrue(SettingsV13Catalog.search("byok", developerModeEnabled = false).any { it.id == "byok_api_keys" })
        assertTrue(SettingsV13Catalog.search("openrouter", developerModeEnabled = false).any { it.id == "byok_api_keys" })

        // 5. ByokProviderConfigPanel renders all 3 modes and responds to mode switch
        var selectedMode = com.example.data.ai.AiProviderMode.BUILT_IN
        composeTestRule.setContent {
            BoiPokaTheme(themeMode = "amoled", accentColorPreset = "emerald") {
                com.example.ui.components.ByokProviderConfigPanel(
                    config = com.example.data.ai.ByokConfig(mode = com.example.data.ai.AiProviderMode.GOOGLE_GEMINI),
                    testing = false,
                    testResult = null,
                    onSelectMode = { selectedMode = it },
                    onSaveGeminiKey = {},
                    onClearGeminiKey = {},
                    onSelectGeminiModel = {},
                    onSaveOpenRouterKey = {},
                    onClearOpenRouterKey = {},
                    onSelectOpenRouterModel = {},
                    onToggleAutoFallback = {},
                    onTestConnection = { _, _, _ -> }
                )
            }
        }
        composeTestRule.onNodeWithTag("byok_provider_panel").assertIsDisplayed()
        composeTestRule.onNodeWithTag("byok_mode_openrouter").performClick()
        assertEquals(com.example.data.ai.AiProviderMode.OPENROUTER, selectedMode)
        composeTestRule.onNodeWithTag("byok_api_key_input").assertExists()
        composeTestRule.onNodeWithTag("byok_test_key_button").assertExists()
    }

    @Test
    fun v14_pdfConverter_supportsAll24LanguagesWithEnglishToBanglaDefault() {
        runBlocking {
        // 1. Registry exposes all 24 languages with RTL flags for Arabic & Persian
        assertEquals(24, com.example.data.language.LanguageRegistry.languages.size)
        assertTrue(com.example.data.language.LanguageRegistry.isRtl("ar"))
        assertTrue(com.example.data.language.LanguageRegistry.isRtl("fa"))
        assertFalse(com.example.data.language.LanguageRegistry.isRtl("bn"))

        // 2. Default config & state strictly default to English -> Bangla
        val dummyBook = BookEntity(
            id = "book_24lang_test",
            title = "Atomic Habits",
            author = "James Clear",
            localFilePath = "/tmp/atomic.pdf",
            totalPages = 120
        )
        val defaultCfg = com.example.data.pdf.BanglaPdfConversionConfig(book = dummyBook)
        assertEquals("en", defaultCfg.sourceLanguage)
        assertEquals("bn", defaultCfg.targetLanguage)
        val defaultState = com.example.data.pdf.BanglaPdfConversionState()
        assertEquals("en", defaultState.sourceLanguage)
        assertEquals("bn", defaultState.targetLanguage)

        // 3. Book-Grade prompts & tone directives adapt cleanly across all 24 languages
        val aiRepo = BoiPokaAiRepository()
        assertTrue(aiRepo.buildBookGradeSystemPrompt("en", "bn").contains("প্রমিত চলিত বাংলা"))
        assertTrue(aiRepo.buildBookGradeSystemPrompt("en", "ar").contains("Arabic"))
        assertTrue(aiRepo.buildBookGradeSystemPrompt("bn", "ja").contains("Japanese"))
        assertTrue(aiRepo.buildBookPdfToneDirective("literary", "bn").contains("সাহিত্যিক"))
        assertTrue(aiRepo.buildBookPdfToneDirective("academic", "es").contains("Spanish"))

        // 4. Offline pair capability & converted library title formatting
        assertTrue(com.example.data.pdf.BanglaPdfConversionEngine.isOfflineSupportedForPair("en", "bn"))
        assertTrue(com.example.data.pdf.BanglaPdfConversionEngine.isOfflineSupportedForPair("bn", "en"))
        assertTrue(com.example.data.pdf.BanglaPdfConversionEngine.isOfflineSupportedForPair("en", "ar"))
        assertFalse(com.example.data.pdf.BanglaPdfConversionEngine.isOfflineSupportedForPair("en", "qu"))
        assertFalse(com.example.data.pdf.BanglaPdfConversionEngine.isOfflineSupportedForPair("en", "zgh"))

        assertEquals(
            "Atomic Habits (বাংলা)",
            com.example.data.pdf.BanglaPdfConversionEngine.buildConvertedLibraryTitle(
                "Atomic Habits", "en", "bn", com.example.data.pdf.BanglaPdfLayoutMode.CLEAN_BANGLA
            )
        )
        assertEquals(
            "Atomic Habits (Arabic)",
            com.example.data.pdf.BanglaPdfConversionEngine.buildConvertedLibraryTitle(
                "Atomic Habits", "en", "ar", com.example.data.pdf.BanglaPdfLayoutMode.CLEAN_BANGLA
            )
        )
        assertEquals(
            "Atomic Habits (EN+JA)",
            com.example.data.pdf.BanglaPdfConversionEngine.buildConvertedLibraryTitle(
                "Atomic Habits", "en", "ja", com.example.data.pdf.BanglaPdfLayoutMode.BILINGUAL
            )
        )

        // 5. Generator produces valid PDF file tagged with target language for RTL Arabic & Japanese
        val context = androidx.test.core.app.ApplicationProvider.getApplicationContext<android.content.Context>()
        val arabicResult = com.example.data.pdf.BanglaPdfGenerator.generateBanglaBookPdf(
            context = context,
            bookTitle = "Atomic Habits",
            author = "James Clear",
            pages = listOf(
                com.example.data.pdf.ConvertedPageContent(
                    sourcePageNumberOneBased = 1,
                    sourceText = "Small habits make a big difference.",
                    banglaText = "العادات الصغيرة تصنع فرقاً كبيراً.",
                    engineBadge = "Book-Grade AI"
                )
            ),
            layoutMode = com.example.data.pdf.BanglaPdfLayoutMode.BILINGUAL,
            startPageOneBased = 1,
            endPageOneBased = 1,
            engineSummaryLabel = "Book-Grade AI",
            sourceLanguage = "en",
            targetLanguage = "ar"
        )
        assertTrue(arabicResult.outputFile.exists())
        assertTrue(arabicResult.outputFile.name.contains("_ar_bilingual_"))
        arabicResult.outputFile.delete()

        // 6. ConverterLanguagePairCard shows EN -> BN by default, supports Swap & 24-language quick select
        var swapped = false
        var quickSelected = ""
        composeTestRule.setContent {
            BoiPokaTheme(themeMode = "amoled", accentColorPreset = "emerald") {
                com.example.ui.components.ConverterLanguagePairCard(
                    sourceLanguage = "en",
                    targetLanguage = "bn",
                    onOpenSourcePicker = {},
                    onOpenTargetPicker = {},
                    onSwapLanguages = { swapped = true },
                    onQuickSelectTarget = { quickSelected = it }
                )
            }
        }
        composeTestRule.onNodeWithTag("converter_language_pair_card").assertIsDisplayed()
        composeTestRule.onNodeWithText("EN → BN").assertIsDisplayed()
        composeTestRule.onNodeWithTag("converter_swap_languages_button").performClick()
        assertTrue(swapped)
        composeTestRule.onNodeWithTag("converter_quick_target_ar").performClick()
        assertEquals("ar", quickSelected)
        composeTestRule.onNodeWithTag("converter_all_24_languages_button").assertExists()
        }
    }

    @Test
    fun v14_bugFixes_byokThinkingFilterOpenRouterNullAutoEnOfflineAndToneCachePriority() {
        // 1. Gemini 2.5 response parser skips thought:true parts & handles malformed HTML safely
        val geminiThinkingJson = """
            {
              "candidates": [{
                "content": {
                  "parts": [
                    {"text": "Internal chain of thought reasoning...", "thought": true},
                    {"text": "ছোট অভ্যাস বড় পরিবর্তন আনে।"}
                  ]
                }
              }]
            }
        """.trimIndent()
        assertEquals(
            "ছোট অভ্যাস বড় পরিবর্তন আনে।",
            com.example.data.ai.ByokRestClient.parseGeminiGenerateContentResponse(geminiThinkingJson)
        )
        assertEquals(
            "",
            com.example.data.ai.ByokRestClient.parseGeminiGenerateContentResponse("<html>502 Bad Gateway</html>")
        )

        // 2. OpenRouter response parser handles JSON null content cleanly without returning literal "null"
        val openRouterNullJson = """{"choices":[{"message":{"role":"assistant","content":null}}]}"""
        assertEquals(
            "",
            com.example.data.ai.ByokRestClient.parseOpenRouterChatResponse(openRouterNullJson)
        )
        val openRouterArrayJson = """{"choices":[{"message":{"role":"assistant","content":[{"type":"text","text":"Hello "},{"type":"text","text":"World"}]}}]}"""
        assertEquals(
            "Hello World",
            com.example.data.ai.ByokRestClient.parseOpenRouterChatResponse(openRouterArrayJson)
        )
        assertEquals(
            "",
            com.example.data.ai.ByokRestClient.parseOpenRouterChatResponse("not-valid-json")
        )

        // 3. Auto -> English and same-language pairs are rejected from offline ML Kit to avoid no-op untranslated output
        assertFalse(com.example.data.pdf.BanglaPdfConversionEngine.isOfflineSupportedForPair("auto", "en"))
        assertFalse(com.example.data.pdf.BanglaPdfConversionEngine.isOfflineSupportedForPair("en", "en"))
        assertTrue(com.example.data.pdf.BanglaPdfConversionEngine.isOfflineSupportedForPair("auto", "bn"))
        assertEquals("bn", com.example.data.pdf.BanglaPdfConversionEngine.effectiveMlKitSource("auto", "en"))
        assertEquals("en", com.example.data.pdf.BanglaPdfConversionEngine.effectiveMlKitSource("auto", "bn"))

        // 4. selectBestCachedPages guarantees Book-Grade AI & matching tone beat Offline cache in associateBy
        val offlineEntry = PageAiCacheEntity(
            id = "offline_p0",
            bookId = "b1",
            pageNumber = 0,
            sourceLanguage = "en",
            targetLanguage = "bn",
            tone = "literary",
            banglaTranslation = "অফলাইন অনুবাদ",
            literaryNotes = "Converted via ML Kit Offline",
            updatedAtMillis = 2_000L
        )
        val bookGradeLiterary = PageAiCacheEntity(
            id = "ai_lit_p0",
            bookId = "b1",
            pageNumber = 0,
            sourceLanguage = "en",
            targetLanguage = "bn",
            tone = "literary",
            banglaTranslation = "সাহিত্যিক অনুবাদ",
            literaryNotes = "Converted via Gemini 4 Book-Grade AI",
            updatedAtMillis = 1_000L
        )
        val bookGradeAcademic = PageAiCacheEntity(
            id = "ai_acad_p0",
            bookId = "b1",
            pageNumber = 0,
            sourceLanguage = "en",
            targetLanguage = "bn",
            tone = "academic",
            banglaTranslation = "একাডেমিক অনুবাদ",
            literaryNotes = "Converted via Gemini 4 Book-Grade AI",
            updatedAtMillis = 1_500L
        )

        val hybridSelected = com.example.data.pdf.BanglaPdfConversionEngine.selectBestCachedPages(
            caches = listOf(bookGradeLiterary, offlineEntry, bookGradeAcademic),
            targetCanon = "bn",
            desiredTone = "literary",
            requireBookGradeAndTone = false
        )
        assertEquals("সাহিত্যিক অনুবাদ", hybridSelected[0]?.banglaTranslation)

        val strictAcademic = com.example.data.pdf.BanglaPdfConversionEngine.selectBestCachedPages(
            caches = listOf(bookGradeLiterary, offlineEntry),
            targetCanon = "bn",
            desiredTone = "academic",
            requireBookGradeAndTone = true
        )
        assertTrue(strictAcademic.isEmpty())

        // 5. Corrupt encrypted BYOK ciphertext in SharedPreferences self-heals cleanly to BUILT_IN
        val ctx = ApplicationProvider.getApplicationContext<Context>()
        val rawPrefs = ctx.getSharedPreferences("boipoka_byok_vault_v1", Context.MODE_PRIVATE)
        rawPrefs.edit()
            .putString("provider_mode", com.example.data.ai.AiProviderMode.GOOGLE_GEMINI.id)
            .putString("gemini_key_enc", "corrupt_iv:corrupt_ciphertext")
            .putString("gemini_key_masked", "AIza••••••1234")
            .commit()
        val store = com.example.data.ai.ByokProviderStore(ctx)
        assertEquals(com.example.data.ai.AiProviderMode.BUILT_IN, store.currentConfig().mode)
        assertFalse(store.currentConfig().hasGeminiKey)
        assertFalse(store.currentConfig().isCustomProviderActive)
    }

    @Test
    fun v14_bugFixesPass2_wordEditBackupWavEpubAndImporterSafety() {
        runBlocking {
            val ctx = ApplicationProvider.getApplicationContext<Context>()
            val db = androidx.room.Room.inMemoryDatabaseBuilder(ctx, com.example.data.local.BoiPokaDatabase::class.java)
                .allowMainThreadQueries()
                .build()
            try {
                // 1. WordDao.getWordById + LocalBackupManager preserve newer local reviews, clamp currentPage, and keep non-blank titles
                val localBook = BookEntity(
                    id = "bk_backup_1",
                    title = "Pather Panchali",
                    author = "Bibhutibhushan",
                    totalPages = 50,
                    currentPage = 10,
                    updatedAtMillis = 1_000L
                )
                db.bookDao().upsertBook(localBook)
                val localWord = WordEntryEntity(
                    id = "w_srs_1",
                    bookId = "bk_backup_1",
                    bookTitle = "Pather Panchali",
                    word = "ephemeral",
                    banglaMeaning = "ক্ষণস্থায়ী",
                    highlightColor = "emerald",
                    personalNote = "Exam favorite",
                    startWordIndex = 12,
                    endWordIndex = 14,
                    masteryLevel = 4,
                    reviewCount = 9,
                    easeFactor = 2.8,
                    starred = true,
                    updatedAtMillis = 5_000L
                )
                db.wordDao().upsertWord(localWord)
                assertEquals("Exam favorite", db.wordDao().getWordById("w_srs_1")?.personalNote)

                val backupJson = """
                    {
                      "app": "BoiPokaStudio",
                      "version": 14,
                      "books": [
                        {"id": "bk_backup_1", "title": "", "author": "null", "totalPages": 50, "currentPage": 999, "updatedAtMillis": 2000},
                        {"id": "bk_backup_2", "title": "New Book", "totalPages": 10, "currentPage": 99, "updatedAtMillis": 2000}
                      ],
                      "words": [
                        {"id": "w_srs_1", "word": "ephemeral", "banglaMeaning": "পুরনো মানে", "masteryLevel": 0, "reviewCount": 0, "updatedAtMillis": 1000}
                      ],
                      "readingSessions": [
                        {"dateKey": "2026-12-13", "epochDay": 20800, "readingSeconds": -50, "pagesRead": -3, "updatedAtMillis": 2000}
                      ]
                    }
                """.trimIndent()
                val restoreRes = com.example.data.local.LocalBackupManager.restoreBackupFromJson(
                    jsonText = backupJson,
                    bookDao = db.bookDao(),
                    wordDao = db.wordDao(),
                    glossaryDao = db.glossaryDao(),
                    readingSessionDao = db.readingSessionDao(),
                    bookChatDao = db.bookChatDao()
                )
                assertTrue(restoreRes.isSuccess)
                val restoredBk1 = db.bookDao().getBookById("bk_backup_1")!!
                assertEquals("Pather Panchali", restoredBk1.title)
                assertEquals("Bibhutibhushan", restoredBk1.author)
                assertEquals(49, restoredBk1.currentPage)
                val restoredBk2 = db.bookDao().getBookById("bk_backup_2")!!
                assertEquals(9, restoredBk2.currentPage)
                // Older backup word MUST NOT wipe newer local SRS review progress & highlight
                val keptWord = db.wordDao().getWordById("w_srs_1")!!
                assertEquals(4, keptWord.masteryLevel)
                assertEquals("ক্ষণস্থায়ী", keptWord.banglaMeaning)
                assertEquals("Exam favorite", keptWord.personalNote)
                val session = db.readingSessionDao().getByDateKey("2026-12-13")!!
                assertEquals(0, session.readingSeconds)
                assertEquals(0, session.pagesRead)

                // 2. AudiobookWavExporter.extractWavPcmPayload skips JUNK/LIST metadata chunks before "data"
                val pcmPayload = byteArrayOf(0x11, 0x22, 0x33, 0x44, 0x55, 0x66)
                val wavOut = java.io.ByteArrayOutputStream()
                fun writeAscii(s: String) = wavOut.write(s.toByteArray(Charsets.US_ASCII))
                fun writeIntLE(v: Int) {
                    wavOut.write(v and 0xFF); wavOut.write((v shr 8) and 0xFF)
                    wavOut.write((v shr 16) and 0xFF); wavOut.write((v shr 24) and 0xFF)
                }
                writeAscii("RIFF"); writeIntLE(64); writeAscii("WAVE")
                writeAscii("fmt "); writeIntLE(16); wavOut.write(ByteArray(16))
                writeAscii("JUNK"); writeIntLE(6); wavOut.write(ByteArray(6) { 0x7F })
                writeAscii("data"); writeIntLE(pcmPayload.size); wavOut.write(pcmPayload)
                val extractedPcm = com.example.data.audio.AudiobookWavExporter.extractWavPcmPayload(wavOut.toByteArray())
                assertTrue(pcmPayload.contentEquals(extractedPcm))

                // 3. EpubContentBlock.ImageBlock structural equality + URL-encoded chapter filename parsing
                val imgA = com.example.data.pdf.EpubContentBlock.ImageBlock(byteArrayOf(1, 2, 3), "cover")
                val imgB = com.example.data.pdf.EpubContentBlock.ImageBlock(byteArrayOf(1, 2, 3), "cover")
                assertEquals(imgA, imgB)
                assertEquals(imgA.hashCode(), imgB.hashCode())

                val encodedEpubFile = java.io.File(ctx.cacheDir, "url_encoded_test.epub")
                java.util.zip.ZipOutputStream(encodedEpubFile.outputStream()).use { z ->
                    fun putEntry(name: String, body: String) {
                        z.putNextEntry(java.util.zip.ZipEntry(name))
                        z.write(body.toByteArray(Charsets.UTF_8))
                        z.closeEntry()
                    }
                    putEntry("META-INF/container.xml", """<container><rootfiles><rootfile full-path="OEBPS/content.opf"/></rootfiles></container>""")
                    putEntry(
                        "OEBPS/content.opf",
                        """<package><metadata><dc:title>Encoded EPUB</dc:title></metadata><manifest><item id="c1" href="Chapter%201.xhtml"/></manifest><spine><itemref idref="c1"/></spine></package>"""
                    )
                    putEntry("OEBPS/Chapter 1.xhtml", """<html><body><h1>First Chapter</h1><p>Hello URL encoded EPUB world.</p></body></html>""")
                }
                val epubSess = com.example.data.pdf.EpubBookSession(encodedEpubFile)
                assertTrue(epubSess.open())
                assertTrue(epubSess.getPagePlainText(0).contains("Hello URL encoded EPUB world."))
                encodedEpubFile.delete()

                // 4. ArticleAndTextImporter decodes numeric & typographic HTML entities and blocks IPv6 ULA
                val html = "<html><head><title>Reader&rsquo;s Digest</title></head><body><article><p>It&#8217;s a &ldquo;great&rdquo; day&#x2026; &amp; bright.</p></article></body></html>"
                val (_, paragraphs) = com.example.data.pdf.ArticleAndTextImporter.extractReadableArticleFromHtml(html, "https://example.com")
                assertTrue(paragraphs.any { it.contains("It’s a “great” day… & bright.") })
                assertFalse(com.example.data.pdf.ArticleAndTextImporter.isPublicInetAddress(java.net.InetAddress.getByName("fd12:3456:789a::1")))
                assertTrue(com.example.data.pdf.ArticleAndTextImporter.isPublicInetAddress(java.net.InetAddress.getByName("93.184.216.34")))
            } finally {
                db.close()
            }
        }
    }

    @Test
    fun v14_fullBookSummaryEngine_scalingFormulaScriptProfilesAndBudgetAllocation() {
        // Book-wise capped target page formula (strictly <= 15 pages for ANY book size & depth)
        assertEquals(8, com.example.data.summary.SummaryLanguageConfig.calculateTargetPages(100, com.example.data.summary.SummaryDepthPreset.NOVEL_EDITION))
        assertEquals(12, com.example.data.summary.SummaryLanguageConfig.calculateTargetPages(250, com.example.data.summary.SummaryDepthPreset.NOVEL_EDITION))
        assertEquals(14, com.example.data.summary.SummaryLanguageConfig.calculateTargetPages(500, com.example.data.summary.SummaryDepthPreset.NOVEL_EDITION))
        assertEquals(14, com.example.data.summary.SummaryLanguageConfig.calculateTargetPages(800, com.example.data.summary.SummaryDepthPreset.NOVEL_EDITION))

        // Hard book-wise ceiling <= 15 pages across all presets and book lengths
        assertEquals(3, com.example.data.summary.SummaryLanguageConfig.calculateTargetPages(10, com.example.data.summary.SummaryDepthPreset.QUICK))
        assertEquals(15, com.example.data.summary.SummaryLanguageConfig.calculateTargetPages(2000, com.example.data.summary.SummaryDepthPreset.DEEP))
        for (pages in listOf(1, 25, 100, 250, 500, 1000, 2500)) {
            for (preset in com.example.data.summary.SummaryDepthPreset.entries) {
                val tp = com.example.data.summary.SummaryLanguageConfig.calculateTargetPages(pages, preset)
                assertTrue("Expected <= 15 pages for ${pages}p/$preset, got $tp", tp <= com.example.data.summary.SummaryLanguageConfig.MAX_SUMMARY_PAGES)
            }
        }
        assertEquals(12, com.example.data.summary.SummaryLanguageConfig.calculateChunkSizePages(150))
        assertEquals(12, com.example.data.summary.SummaryLanguageConfig.calculateChunkSizePages(253))
        assertEquals(12, com.example.data.summary.SummaryLanguageConfig.calculateChunkSizePages(300))
        assertEquals(14, com.example.data.summary.SummaryLanguageConfig.calculateChunkSizePages(500))
        assertEquals(16, com.example.data.summary.SummaryLanguageConfig.calculateChunkSizePages(700))

        // Script-aware density profiles
        val latin = com.example.data.summary.SummaryLanguageConfig.scriptProfileFor("en")
        assertEquals(350, latin.unitsPerPage)
        assertEquals(com.example.data.summary.SummaryUnitType.WORDS, latin.unitType)
        assertFalse(latin.isRtl)

        val bengali = com.example.data.summary.SummaryLanguageConfig.scriptProfileFor("bn")
        assertEquals(300, bengali.unitsPerPage)
        assertEquals(com.example.data.summary.SummaryUnitType.WORDS, bengali.unitType)
        assertEquals(1.85f, bengali.recommendedLineHeightMultiplier, 0.01f)
        assertFalse(bengali.isRtl)

        val arabic = com.example.data.summary.SummaryLanguageConfig.scriptProfileFor("ar")
        assertEquals(290, arabic.unitsPerPage)
        assertTrue(arabic.isRtl)

        val korean = com.example.data.summary.SummaryLanguageConfig.scriptProfileFor("ko")
        assertEquals(260, korean.unitsPerPage)
        assertEquals(com.example.data.summary.SummaryUnitType.WORDS, korean.unitType)

        val japanese = com.example.data.summary.SummaryLanguageConfig.scriptProfileFor("ja")
        assertEquals(620, japanese.unitsPerPage)
        assertEquals(com.example.data.summary.SummaryUnitType.CHARACTERS, japanese.unitType)

        // Importance-weighted allocation stays clamped and rewards high-weight sections
        val budgets = com.example.data.summary.SummaryLanguageConfig.allocateSectionBudgets(
            weights = listOf(1, 3, 5, 5),
            totalTargetUnits = 3000,
            profile = bengali
        )
        assertEquals(4, budgets.size)
        assertTrue(budgets.all { it in bengali.minSectionUnits..bengali.maxSectionUnits })
        assertTrue(budgets[2] > budgets[0])
    }

    @Test
    fun v14_fullBookSummaryEngine_blueprintNormalizationAntiSpoilerXmlAndStorage() {
        runBlocking {
            val rawBlueprint = """
                ```json
                {
                  "sourceLanguage": "en",
                  "bookDNA": {
                    "primaryGenre": "literary_drama",
                    "emotionalPalette": ["resilience", "heartbreak", "betrayal", "warm humor"],
                    "narrativeVoice": "intimate third-person",
                    "pacingStyle": "sweeping multi-decade"
                  },
                  "majorTwists": [
                    {
                      "revealPage": 95,
                      "cluePages": [14, 62],
                      "clueToPreserve": "The locked brass box hidden under the floorboards."
                    },
                    {
                      "revealPage": 100,
                      "cluePages": [88],
                      "clueToPreserve": "A forged signature on the harbor ledger."
                    }
                  ],
                  "sections": [
                    { "sectionId": 1, "startPage": 1, "endPage": 25, "importanceWeight": 4, "tone": "tender", "mustKeepMoments": ["First meeting at the station"] },
                    { "sectionId": 2, "startPage": 30, "endPage": 70, "importanceWeight": 5, "tone": "tense", "mustKeepMoments": ["The argument in the rain"] }
                  ]
                }
                ```
            """.trimIndent()

            val bp = com.example.data.summary.FullBookSummaryEngine.parseAndNormalizeBlueprint(
                rawJson = rawBlueprint,
                bookId = "bk_test_summary",
                bookTitle = "The Harbor Letters",
                totalPages = 100,
                fallbackSourceLang = "en",
                fallbackChunkSize = 12
            )
            assertEquals(com.example.data.summary.BookPrimaryGenre.LITERARY_DRAMA, bp.bookDna.primaryGenre)
            assertEquals(1, bp.sections.first().startPage)
            assertEquals(100, bp.sections.last().endPage)
            // Verify zero gaps & zero overlaps across entire 1..100 span
            for (i in 1 until bp.sections.size) {
                assertEquals(bp.sections[i - 1].endPage + 1, bp.sections[i].startPage)
            }

            // Anti-spoiler guard: section 1 (1..25) gets ONLY clue on page 14, NOT page 88!
            val sec1Clues = com.example.data.summary.FullBookSummaryEngine.findAntiSpoilerCluesForSection(
                twists = bp.majorTwists,
                startPage = 1,
                endPage = 25
            )
            assertEquals(1, sec1Clues.size)
            assertTrue(sec1Clues.first().clueToPreserve.contains("brass box"))

            // XML parser handles normal tags AND missing closing tags gracefully
            val parsedClosed = com.example.data.summary.FullBookSummaryEngine.parseSectionXmlOutput(
                raw = "<title>বর্ষার বিকেল</title><story>নদীর ধারে তখন মেঘ জমেছিল।</story><memory>Mariam met Tariq.</memory>",
                fallbackTitle = "Fallback"
            )
            assertEquals("বর্ষার বিকেল", parsedClosed.title)
            assertEquals("নদীর ধারে তখন মেঘ জমেছিল।", parsedClosed.story)
            assertEquals("Mariam met Tariq.", parsedClosed.memory)

            val parsedUnclosed = com.example.data.summary.FullBookSummaryEngine.parseSectionXmlOutput(
                raw = "<title>অধ্যায় ২\n<story>তখন গভীর রাত নেমেছে।\n<memory>They boarded the train.",
                fallbackTitle = "Fallback"
            )
            assertEquals("অধ্যায় ২", parsedUnclosed.title)
            assertEquals("তখন গভীর রাত নেমেছে।", parsedUnclosed.story)
            assertEquals("They boarded the train.", parsedUnclosed.memory)

            // Crash-safe storage round-trip for Pass 1 blueprint & Pass 2 progressive summary
            val ctx = androidx.test.core.app.ApplicationProvider.getApplicationContext<android.content.Context>()
            val storage = com.example.data.summary.SummaryStorage(ctx)
            storage.saveBlueprint(bp)
            val loadedBp = storage.loadBlueprint("bk_test_summary")
            assertNotNull(loadedBp)
            assertEquals(bp.sections.size, loadedBp!!.sections.size)
            assertEquals(bp.bookDna.primaryGenre, loadedBp.bookDna.primaryGenre)

            val summaryKey = com.example.data.summary.SummaryStorage.buildSummaryKey(
                "bk_test_summary",
                "bn",
                com.example.data.summary.SummaryDepthPreset.NOVEL_EDITION
            )
            val saved = com.example.data.summary.SavedFullBookSummary(
                summaryKey = summaryKey,
                bookId = "bk_test_summary",
                bookTitle = "The Harbor Letters",
                author = "A. Writer",
                totalPages = 100,
                requestedTargetLanguage = "bn",
                resolvedTargetLanguage = "bn",
                depthPreset = com.example.data.summary.SummaryDepthPreset.NOVEL_EDITION,
                targetPages = 16,
                genre = com.example.data.summary.BookPrimaryGenre.LITERARY_DRAMA,
                emotionalPalette = bp.bookDna.emotionalPalette,
                totalSections = bp.sections.size,
                sections = listOf(
                    com.example.data.summary.SummarySectionOutput(
                        sectionId = 1,
                        startPage = 1,
                        endPage = 25,
                        title = "বর্ষার বিকেল",
                        story = "নদীর ধারে তখন মেঘ জমেছিল।",
                        memory = "Mariam met Tariq."
                    )
                ),
                rollingMemory = "Mariam met Tariq.",
                completed = false
            )
            storage.saveSummary(saved)
            val loadedSummary = storage.loadSummary("bk_test_summary", "bn", com.example.data.summary.SummaryDepthPreset.NOVEL_EDITION)
            assertNotNull(loadedSummary)
            assertEquals(1, loadedSummary!!.sections.size)
            assertEquals("বর্ষার বিকেল", loadedSummary.sections.first().title)

            // Export HTML preserves RTL for Arabic and LTR for Bengali
            val bnUiState = com.example.data.summary.FullBookSummaryUiState(
                bookId = saved.bookId,
                bookTitle = saved.bookTitle,
                author = saved.author,
                totalBookPages = saved.totalPages,
                requestedTargetLanguage = "bn",
                resolvedTargetLanguage = "bn",
                depthPreset = saved.depthPreset,
                targetPages = saved.targetPages,
                genre = saved.genre,
                emotionalPalette = saved.emotionalPalette,
                totalSections = saved.totalSections,
                sections = saved.sections
            )
            val bnHtml = com.example.data.summary.SummaryExporter.buildPrintableHtml(bnUiState)
            assertTrue(bnHtml.contains("""dir="ltr""""))
            val arHtml = com.example.data.summary.SummaryExporter.buildPrintableHtml(
                bnUiState.copy(requestedTargetLanguage = "ar", resolvedTargetLanguage = "ar")
            )
            assertTrue(arHtml.contains("""dir="rtl""""))
        }
    }

    @Test
    fun v14_homeActionDockAndSummaryReader_renderFullBookSummaryEngineProperly() {
        var summaryClicked = false
        composeTestRule.setContent {
            BoiPokaTheme(themeMode = "amoled", accentColorPreset = "emerald") {
                FeatureActionDock(
                    importing = false,
                    voicePersonaName = "সোহিনী",
                    voiceMode = "human_ai",
                    wordCount = 7,
                    dueCount = 7,
                    onImportClick = {},
                    onVoiceStudioClick = {},
                    onFlashcardsClick = {},
                    onWordbookClick = {},
                    onFullBookSummaryClick = { summaryClicked = true }
                )
            }
        }
        composeTestRule.onNodeWithTag("feature_bangla_pdf_converter_button").assertIsDisplayed()
        composeTestRule.onNodeWithTag("feature_full_book_summary_button").assertIsDisplayed().performClick()
        composeTestRule.onNodeWithText("ফুল বুক সামারি ইঞ্জিন").assertIsDisplayed()
        composeTestRule.onNodeWithText("24 ভাষা").assertIsDisplayed()
        assertTrue(summaryClicked)
    }

    @Test
    fun v14_fullBookSummaryEngine_unknownExceptionTransientFailoverAndSafePayloadLimits() {
        val repo = BoiPokaAiRepository()
        // Built-in Firebase AI Logic must keep single-pass Pass 1 compact so 300+ page books use Beat-Sheet synthesis
        assertTrue(repo.recommendedSinglePassCharLimit() in 40_000..60_000)
        assertTrue(repo.recommendedSectionRawCharLimit() in 14_000..22_000)

        // Ktor EOF / stream UnknownException must be retryable, while App Check / 403 must NOT be treated as transient
        val ctor = com.google.firebase.ai.type.UnknownException::class.java
            .getDeclaredConstructor(String::class.java, Throwable::class.java)
            .apply { isAccessible = true }
        val streamGlitch = ctor.newInstance(
            "Something unexpected happened.",
            java.io.EOFException("Unexpected end of stream")
        )
        assertTrue(repo.isTransientAiFailure(streamGlitch))
        assertTrue(repo.isRetryableRateLimitOrTransient(streamGlitch))

        val appCheckFailure = ctor.newInstance(
            "HTTP 403 App Check token invalid",
            null
        )
        assertFalse(repo.isTransientAiFailure(appCheckFailure))
    }

    @Test
    fun v14_perfOptimization_downsampledBitmapsAndTrimCachesStayBounded() {
        val ctx = androidx.test.core.app.ApplicationProvider.getApplicationContext<android.content.Context>()
        val bigBmp = android.graphics.Bitmap.createBitmap(1600, 2400, android.graphics.Bitmap.Config.ARGB_8888)
        val tmpCover = java.io.File(ctx.cacheDir, "perf_test_cover.jpg")
        try {
            val baos = java.io.ByteArrayOutputStream()
            bigBmp.compress(android.graphics.Bitmap.CompressFormat.JPEG, 85, baos)
            val jpegBytes = baos.toByteArray()
            tmpCover.writeBytes(jpegBytes)

            val coverDecoded = com.example.ui.screens.decodeDownsampledCoverBitmap(
                filePath = tmpCover.absolutePath,
                maxDimensionPx = 420
            )
            assertNotNull(coverDecoded)
            // 2400px image downsampled for 420px cover must be <= 840px (inSampleSize >= 4)
            assertTrue(coverDecoded!!.height <= 840)

            val epubDecoded = com.example.ui.screens.decodeDownsampledEpubImage(
                bytes = jpegBytes,
                maxDimensionPx = 1080
            )
            assertNotNull(epubDecoded)
            assertTrue(epubDecoded!!.height <= 1400)

            com.example.ui.screens.trimCoverBitmapCache()
            com.example.ui.screens.trimEpubInlineImageCache()
            com.example.data.pdf.ScannedPdfOcrHelper.release()

            assertEquals(3, com.example.data.language.OnDeviceMlKitTranslator.MAX_ACTIVE_TRANSLATORS)
            val translator = com.example.data.language.OnDeviceMlKitTranslator()
            translator.trimIdleTranslators(keepMostRecent = 0)
            assertEquals(0, translator.activeCachedTranslatorCount())
        } finally {
            bigBmp.recycle()
            tmpCover.delete()
        }
    }

    @Test
    fun v14_perfOptimization_roomDatabaseV10IndicesAndMigration9To10WorkCleanly() = kotlinx.coroutines.runBlocking {
        val ctx = androidx.test.core.app.ApplicationProvider.getApplicationContext<android.content.Context>()
        val db = androidx.room.Room.inMemoryDatabaseBuilder(ctx, BoiPokaDatabase::class.java)
            .allowMainThreadQueries()
            .build()
        try {
            // Verify MIGRATION_9_10 is idempotent on an already-indexed v10 SQLite database
            BoiPokaDatabase.MIGRATION_9_10.migrate(db.openHelper.writableDatabase)

            val cache = PageAiCacheEntity(
                id = PageAiCacheEntity.buildId("b_perf", 0, "literary", "bn"),
                bookId = "b_perf",
                pageNumber = 0,
                banglaTranslation = "দ্রুত ইনডেক্সড অনুবাদ"
            )
            db.pageAiCacheDao().upsertCache(cache)
            val fetched = db.pageAiCacheDao().getPageCache("b_perf", 0, "bn", "literary")
            assertEquals("দ্রুত ইনডেক্সড অনুবাদ", fetched?.banglaTranslation)

            val word = WordEntryEntity(
                id = "w_perf_1",
                bookId = "b_perf",
                word = "velocity",
                banglaMeaning = "গতিবেগ",
                pageNumber = 0,
                highlightColor = "emerald",
                nextReviewAtMillis = 1000L
            )
            db.wordDao().upsertWord(word)
            val fetchedWord = db.wordDao().getWordById("w_perf_1")
            assertEquals("velocity", fetchedWord?.word)
        } finally {
            db.close()
        }
    }

    @Test
    fun v14_uiFixes_summaryPausedProgressBannerActionsAndBottomBarInsets() {
        val pausedPass1State = com.example.data.summary.FullBookSummaryUiState(
            phase = com.example.data.summary.SummaryGenerationPhase.PAUSED,
            bookTitle = "A Thousand Splendid Suns",
            totalBookPages = 253,
            extractProgressPages = 25,
            totalSections = 13,
            completedSectionsCount = 0,
            genre = null,
            statusBanner = "সামারি পজ করা হয়েছে (0/13 অধ্যায় সংরক্ষিত)।"
        )
        // Must NOT falsely jump to 32% when paused at 0/13 chapters during Pass 1
        assertTrue(pausedPass1State.progressFraction in 0.05f..0.22f)

        var resumed = false
        var dismissed = false
        var opened = false
        composeTestRule.setContent {
            BoiPokaTheme(themeMode = "amoled", accentColorPreset = "emerald") {
                androidx.compose.foundation.layout.Column {
                    com.example.ui.components.ActiveFullBookSummaryBanner(
                        state = pausedPass1State,
                        onClick = { opened = true },
                        onPause = {},
                        onResume = { resumed = true },
                        onDismiss = { dismissed = true }
                    )
                }
            }
        }

        composeTestRule.onNodeWithTag("active_full_book_summary_banner").assertIsDisplayed()
        composeTestRule.onNodeWithTag("active_summary_banner_resume").assertIsDisplayed().performClick()
        composeTestRule.onNodeWithTag("active_summary_banner_dismiss").assertIsDisplayed().performClick()
        assertTrue(resumed)
        assertTrue(dismissed)
        assertFalse(opened)
    }

    @Test
    fun v14_uiPolish_fullBookSummaryReaderHeaderSpinnerDedupeAndButtonState() {
        val liveBanner = "ধাপ ১/৩: বইয়ের বিট-শিট বিশ্লেষণ (5/11 • পৃষ্ঠা 101–125)..."
        val stateHolder = mutableStateOf(
            com.example.data.summary.FullBookSummaryUiState(
                phase = com.example.data.summary.SummaryGenerationPhase.ANALYZING_BLUEPRINT,
                bookTitle = "A Thousand Splendid Suns",
                totalBookPages = 253,
                totalSections = 13,
                completedSectionsCount = 0,
                sections = emptyList(),
                statusBanner = liveBanner
            )
        )

        composeTestRule.setContent {
            BoiPokaTheme(themeMode = "amoled", accentColorPreset = "emerald") {
                com.example.ui.components.FullBookSummaryReaderView(
                    state = stateHolder.value,
                    ttsState = com.example.data.audio.TtsPlaybackState(),
                    voicePersonaName = "সোহিনী",
                    savingToBookshelf = false,
                    exportingFormat = null,
                    topInset = 24.dp,
                    bottomInset = 24.dp,
                    onBackToSetup = {},
                    onCloseModal = {},
                    onPause = {},
                    onResume = {},
                    onSwitchLanguage = {},
                    onListenAll = {},
                    onStopAudio = {},
                    onSaveToBookshelf = {},
                    onExportFormat = {},
                    onOpenByokSettings = {}
                )
            }
        }

        // 1. Redundant close (×) button removed; back button & title visible
        composeTestRule.onNodeWithTag("summary_reader_close_button").assertDoesNotExist()
        composeTestRule.onNodeWithTag("summary_reader_back_button").assertIsDisplayed()
        composeTestRule.onNodeWithText("A Thousand Splendid Suns").assertIsDisplayed()

        // 2. Live status appears ONCE (top bar only), center card has distinct heading + spinner
        assertEquals(1, composeTestRule.onAllNodesWithText(liveBanner).fetchSemanticsNodes().size)
        composeTestRule.onNodeWithTag("summary_center_loading_spinner").assertIsDisplayed()
        composeTestRule.onNodeWithText("পুরো বই বিশ্লেষণ ও সাজানো হচ্ছে").assertIsDisplayed()

        // 3. Bottom action buttons are disabled while 0 chapters are ready
        composeTestRule.onNodeWithTag("summary_listen_tts_button").assertIsNotEnabled()
        composeTestRule.onNodeWithTag("summary_save_bookshelf_button").assertIsNotEnabled()
        composeTestRule.onNodeWithTag("summary_export_button").assertIsNotEnabled()

        // 4. Once Chapter 1 completes, all 3 bottom buttons become enabled automatically
        stateHolder.value = stateHolder.value.copy(
            phase = com.example.data.summary.SummaryGenerationPhase.WRITING_SECTIONS,
            completedSectionsCount = 1,
            sections = listOf(
                com.example.data.summary.SummarySectionOutput(
                    sectionId = 1,
                    title = "প্রথম অধ্যায়: হারামি",
                    startPage = 1,
                    endPage = 24,
                    story = "হেরাতের প্রান্তে মরিয়মের শৈশব ছিল শান্ত কিন্তু বেদনাদায়ক।",
                    memory = "মরিয়ম ও জালিলের সম্পর্ক স্থাপিত হয়েছে।"
                )
            )
        )
        composeTestRule.waitForIdle()
        composeTestRule.onNodeWithTag("summary_listen_tts_button").assertIsEnabled()
        composeTestRule.onNodeWithTag("summary_save_bookshelf_button").assertIsEnabled()
        composeTestRule.onNodeWithTag("summary_export_button").assertIsEnabled()
    }

    @Test
    fun v14_v2FullCoverageEngine_zeroTruncationGlossaryPdfLabelsAndCacheVersioning() = runBlocking {
        // 1. Zero trailing-page truncation: 20 heavy pages (~70,000 chars total) must ALL appear with [Page X] markers
        val heavyPages = (1..20).map { p ->
            "Page $p prose body " + "literary narrative sentence ".repeat(120) + "UNIQUE_END_MARKER_PAGE_$p"
        }
        val combined = com.example.data.summary.FullBookSummaryEngine.buildSectionPagesText(
            pagesText = heavyPages,
            startPageOneBased = 1,
            endPageOneBased = 20
        )
        assertTrue(combined.contains("[Page 1]"))
        assertTrue(combined.contains("[Page 10]"))
        assertTrue(combined.contains("[Page 20]"))
        assertTrue(combined.contains("UNIQUE_END_MARKER_PAGE_20"))
        assertTrue(combined.length > 55_000)

        // 2. Oversized Pass 1 sections for a 253-page book are subdivided cleanly to <= 14p each through page 253 + locked glossary
        val rawBlueprintJson = """
            {
              "sourceLanguage": "en",
              "bookDNA": {
                "primaryGenre": "literary_drama",
                "emotionalPalette": ["devotion", "heartbreak", "endurance", "hope"],
                "narrativeVoice": "intimate third-person",
                "pacingStyle": "multi-decade emotional arc"
              },
              "glossary": {
                "Mariam": "মরিয়ম",
                "Jalil": "জলিল",
                "Rasheed": "রশিদ",
                "Laila": "লায়লা",
                "Tariq": "তারিক",
                "Farsi": "ফারসি"
              },
              "majorTwists": [],
              "sections": [
                { "sectionId": 1, "startPage": 1, "endPage": 42, "importanceWeight": 5, "tone": "poignant", "mustKeepMoments": ["Nana's tragedy", "Wedding night"] },
                { "sectionId": 2, "startPage": 43, "endPage": 180, "importanceWeight": 4, "tone": "dramatic", "mustKeepMoments": ["Laila & Tariq afternoon", "Rocket strike"] },
                { "sectionId": 3, "startPage": 181, "endPage": 253, "importanceWeight": 5, "tone": "climactic", "mustKeepMoments": ["Mariam's sacrifice", "Jalil's letter in Kabul"] }
              ]
            }
        """.trimIndent()

        val bp = com.example.data.summary.FullBookSummaryEngine.parseAndNormalizeBlueprint(
            rawJson = rawBlueprintJson,
            bookId = "bk_atss_253",
            bookTitle = "A Thousand Splendid Suns",
            totalPages = 253,
            fallbackSourceLang = "en",
            fallbackChunkSize = 12,
            glossaryLanguage = "bn"
        )
        assertEquals(1, bp.sections.first().startPage)
        assertEquals(253, bp.sections.last().endPage)
        assertTrue(bp.sections.all { (it.endPage - it.startPage + 1) <= 14 })
        for (i in 1 until bp.sections.size) {
            assertEquals(bp.sections[i - 1].endPage + 1, bp.sections[i].startPage)
        }
        val bnGlossary = bp.glossaryFor("bn")
        assertEquals("মরিয়ম", bnGlossary["Mariam"])
        assertEquals("ফারসি", bnGlossary["Farsi"])

        // 3. Pass 2 system & section prompts enforce equal 1/3 coverage, intimacy depth, final chapter mandate & locked glossary
        val bnProfile = com.example.data.summary.SummaryLanguageConfig.scriptProfileFor("bn")
        val sysPrompt = com.example.data.summary.FullBookSummaryEngine.buildPass2SystemPrompt(
            genre = bp.bookDna.primaryGenre,
            targetLanguage = "bn",
            profile = bnProfile
        )
        assertTrue(sysPrompt.contains("1/3"))
        assertTrue(sysPrompt.contains("FAITHFUL ROMANCE, INTIMACY & EMOTIONAL DEPTH"))
        assertTrue(sysPrompt.contains("ফারসি"))

        val finalSectionPrompt = com.example.data.summary.FullBookSummaryEngine.buildPass2SectionPrompt(
            bookTitle = bp.bookTitle,
            author = "Khaled Hosseini",
            blueprint = bp,
            section = bp.sections.last(),
            sectionNumber = bp.sections.size,
            totalSections = bp.sections.size,
            targetUnits = 550,
            profile = bnProfile,
            targetLanguage = "bn",
            rollingMemory = "Laila returns to Kabul.",
            activeClues = emptyList(),
            lockedGlossary = bnGlossary,
            sectionRawText = "[Page 253]\nKabul epilogue."
        )
        assertTrue(finalSectionPrompt.contains("Mariam -> মরিয়ম"))
        assertTrue(finalSectionPrompt.contains("Farsi -> ফারসি"))
        assertTrue(finalSectionPrompt.contains("FINAL CHAPTER MANDATE"))
        assertTrue(finalSectionPrompt.contains("[Page 253]"))

        // 4. Summary PDF labels use অধ্যায় X / মোট পাতা / মূল বই (NEVER অনুদিত পাতা or মূল পাতা)
        val coverMeta = com.example.data.pdf.BanglaPdfGenerator.formatSummaryCoverMeta(
            author = "Khaled Hosseini",
            summaryMetadata = com.example.data.pdf.SummaryPdfMetadata(
                totalChapters = 22,
                originalBookPages = 253,
                editionLabel = "Novel Edition"
            ),
            totalRenderedPdfPages = 31,
            targetLanguage = "bn",
            engineSummaryLabel = "BoiPoka Full Book Summary Engine",
            dateLabel = "14 Dec 2026"
        )
        assertTrue(coverMeta.contains("অধ্যায়: মোট 22 অধ্যায়"))
        assertTrue(coverMeta.contains("মোট পাতা: 31 পাতা"))
        assertTrue(coverMeta.contains("মূল বই: 253 পৃষ্ঠা"))
        assertFalse(coverMeta.contains("অনূদিত পাতা"))

        assertEquals("অধ্যায় 3", com.example.data.pdf.BanglaPdfGenerator.formatSummaryPageMarker(3, isContinuation = false, isBanglaTarget = true))
        assertEquals("অধ্যায় 3 (চলমান)", com.example.data.pdf.BanglaPdfGenerator.formatSummaryPageMarker(3, isContinuation = true, isBanglaTarget = true))
        assertEquals("অধ্যায় 3  •  পাতা 7", com.example.data.pdf.BanglaPdfGenerator.formatSummaryPageFooter(3, 7, isBanglaTarget = true))

        // 5. v4 Cache Versioning invalidates legacy v1, v2 & v3 cached blueprints & summaries automatically
        val ctx = androidx.test.core.app.ApplicationProvider.getApplicationContext<android.content.Context>()
        val storage = com.example.data.summary.SummaryStorage(ctx)
        assertEquals(4, com.example.data.summary.SummaryStorage.CURRENT_SCHEMA_VERSION)
        assertTrue(com.example.data.summary.SummaryStorage.buildSummaryKey("bk_atss_253", "bn", com.example.data.summary.SummaryDepthPreset.NOVEL_EDITION).endsWith("::v4"))

        // Plant legacy v1 & v2 blueprint files directly on disk and confirm loadBlueprint / hasBlueprint reject & clean them
        val legacyDir = java.io.File(ctx.filesDir, "full_book_summary_store/fullBookBlueprints").apply { mkdirs() }
        val v1KeyHash = java.security.MessageDigest.getInstance("SHA-256")
            .digest("bk_legacy_v1".toByteArray(Charsets.UTF_8))
            .take(16).joinToString("") { "%02x".format(it) }
        val legacyBpFile = java.io.File(legacyDir, "bp_$v1KeyHash.json")
        val legacyV2BpFile = java.io.File(legacyDir, "bp_v2_$v1KeyHash.json")
        val legacyV3BpFile = java.io.File(legacyDir, "bp_v3_$v1KeyHash.json")
        legacyBpFile.writeText("""{"bookId":"bk_legacy_v1","totalPages":253,"sections":[]}""", Charsets.UTF_8)
        legacyV2BpFile.writeText("""{"schemaVersion":2,"bookId":"bk_legacy_v1","totalPages":253,"sections":[]}""", Charsets.UTF_8)
        legacyV3BpFile.writeText("""{"schemaVersion":3,"bookId":"bk_legacy_v1","totalPages":253,"sections":[]}""", Charsets.UTF_8)
        assertFalse(storage.hasBlueprint("bk_legacy_v1"))
        assertNull(storage.loadBlueprint("bk_legacy_v1"))
        assertFalse(legacyBpFile.exists())
        assertFalse(legacyV2BpFile.exists())
        assertFalse(legacyV3BpFile.exists())

        // Plant a legacy v2 summary JSON inside fullBookSummaries and confirm listAllSummaries ignores & deletes it
        val sumDir = java.io.File(ctx.filesDir, "full_book_summary_store/fullBookSummaries").apply { mkdirs() }
        val legacySumFile = java.io.File(sumDir, "sum_legacy_v2_test.json")
        legacySumFile.writeText("""{"schemaVersion":2,"summaryKey":"bk_legacy_v1::bn::novel::v2","bookId":"bk_legacy_v1","bookTitle":"Old V2","totalPages":253,"sections":[]}""", Charsets.UTF_8)
        assertTrue(storage.listAllSummaries().none { it.bookId == "bk_legacy_v1" })
        assertFalse(legacySumFile.exists())

        // Verify v3 blueprint with locked glossary round-trips cleanly
        storage.saveBlueprint(bp)
        val reloaded = storage.loadBlueprint("bk_atss_253")
        assertNotNull(reloaded)
        assertEquals(4, reloaded!!.schemaVersion)
        assertEquals("মরিয়ম", reloaded.glossaryFor("bn")["Mariam"])
        assertEquals("ফারসি", reloaded.glossaryFor("bn")["Farsi"])
    }

    @Test
    fun v14_1_fullBookSummaryEngine_pass1TenPageBatchesAndMaxTokensDetection() {
        assertEquals(10, com.example.data.summary.FullBookSummaryEngine.PASS1_BEAT_BATCH_PAGES)
        assertEquals(3, com.example.data.summary.FullBookSummaryEngine.PASS1_PARALLEL_CONCURRENCY)
        assertTrue(com.example.data.summary.FullBookSummaryEngine.PASS1_BEAT_MAX_OUTPUT_TOKENS >= 4096)

        val repo = BoiPokaAiRepository()
        assertTrue(repo.isMaxTokensError(IllegalStateException("Content generation stopped. Reason: MAX_TOKENS")))
        assertTrue(repo.isMaxTokensError(RuntimeException("Finish reason: max_tokens")))
        assertFalse(repo.isMaxTokensError(IllegalStateException("HTTP 429 Too Many Requests")))
        assertFalse(repo.isMaxTokensError(IllegalStateException("Connection timed out")))
    }

    @Test
    fun v14_1_1_strictPageBoundaryIsolation_intimacyAndGlossaryRules_andSubdivisionSafety() {
        // 1. Subdividing an oversized late-book block (Pages 165..253) must NEVER leak pages 217..253 climaxes into earlier sections!
        val rawOversized = listOf(
            com.example.data.summary.BlueprintSection(
                sectionId = 1,
                startPage = 1,
                endPage = 164,
                importanceWeight = 4,
                tone = "dramatic",
                mustKeepMoments = listOf("[Page 38] Mariam's wedding night", "[Page 124] Laila & Tariq afternoon")
            ),
            com.example.data.summary.BlueprintSection(
                sectionId = 2,
                startPage = 165,
                endPage = 253,
                importanceWeight = 5,
                tone = "climactic",
                mustKeepMoments = listOf(
                    "[Page 170] Taliban decree closes women's hospital",
                    "[Page 192] Zalmai is born in harsh conditions",
                    "[Page 225] Rasheed's murder in the courtyard",
                    "[Page 241] Mariam's execution in Ghazi Stadium",
                    "[Page 250] Jalil's letter and Laila's return to Kabul"
                )
            )
        )
        val normalized = com.example.data.summary.FullBookSummaryEngine.normalizeContiguousSections(
            rawSections = rawOversized,
            totalPages = 253,
            fallbackChunkSize = 12
        )
        val earlyLateSection = normalized.first { it.startPage >= 165 && it.endPage <= 185 }
        assertTrue(earlyLateSection.mustKeepMoments.any { it.contains("Taliban decree") })
        assertFalse(earlyLateSection.mustKeepMoments.any { it.contains("Rasheed's murder") })
        assertFalse(earlyLateSection.mustKeepMoments.any { it.contains("Mariam's execution") })
        assertFalse(earlyLateSection.mustKeepMoments.any { it.contains("Jalil's letter") })

        val finalSection = normalized.last()
        assertEquals(253, finalSection.endPage)
        assertTrue(finalSection.mustKeepMoments.any { it.contains("Jalil's letter") })

        // 2. Pass 2 prompt strictly isolates section-scoped beats & excludes future twists + trims previous ending to 1-2 sentences
        val futureTwists = listOf(
            com.example.data.summary.MajorTwistClue(
                revealPage = 241,
                cluePages = listOf(225),
                clueToPreserve = "FUTURE_CLUE_SHOVEL_IN_SHED"
            ),
            com.example.data.summary.MajorTwistClue(
                revealPage = 250,
                cluePages = listOf(170),
                clueToPreserve = "IN_RANGE_CLUE_JALIL_VISIT"
            ),
            com.example.data.summary.MajorTwistClue(
                revealPage = 175,
                cluePages = listOf(170),
                clueToPreserve = "ALREADY_REVEALED_CLUE_SHOULD_NOT_SHOW"
            )
        )
        val bp = com.example.data.summary.BookBlueprint(
            bookId = "bk_atss_v3",
            bookTitle = "A Thousand Splendid Suns",
            totalPages = 253,
            sourceLanguage = "en",
            bookDna = com.example.data.summary.BookDna(
                primaryGenre = com.example.data.summary.BookPrimaryGenre.LITERARY_DRAMA,
                emotionalPalette = listOf("endurance", "heartbreak"),
                narrativeVoice = "third-person",
                pacingStyle = "measured"
            ),
            majorTwists = futureTwists,
            sections = normalized
        )
        // Intentionally mix a future-page moment into the section to verify Pass 2 double-filters it out
        val contaminatedSection = earlyLateSection.copy(
            mustKeepMoments = earlyLateSection.mustKeepMoments + "[Page 241] FUTURE_SPOILER_MARIAM_EXECUTION"
        )
        val bnProfile = com.example.data.summary.SummaryLanguageConfig.scriptProfileFor("bn")
        val prompt = com.example.data.summary.FullBookSummaryEngine.buildPass2SectionPrompt(
            bookTitle = bp.bookTitle,
            author = "Khaled Hosseini",
            blueprint = bp,
            section = contaminatedSection,
            sectionNumber = 15,
            totalSections = normalized.size,
            targetUnits = 450,
            profile = bnProfile,
            targetLanguage = "bn",
            rollingMemory = "Old sentence one. Old sentence two. Laila puts Aziza to sleep. Mariam watches the snow fall outside the window.",
            activeClues = futureTwists,
            lockedGlossary = mapOf("Rasheed" to "রশিদ", "Tariq" to "তারিক", "Fariba" to "ফারিবা"),
            sectionRawText = "[Page ${earlyLateSection.startPage}]\nStory slice text."
        )
        assertTrue(prompt.contains("Taliban decree"))
        assertFalse(prompt.contains("FUTURE_SPOILER_MARIAM_EXECUTION"))
        assertFalse(prompt.contains("FUTURE_CLUE_SHOVEL_IN_SHED"))
        assertFalse(prompt.contains("ALREADY_REVEALED_CLUE_SHOULD_NOT_SHOW"))
        assertTrue(prompt.contains("IN_RANGE_CLUE_JALIL_VISIT"))
        assertTrue(prompt.contains("STRICT PAGE BOUNDARY"))
        assertTrue(prompt.contains("AT LEAST 1–2 full, immersive literary paragraphs"))
        assertTrue(prompt.contains("PREVIOUS SECTION ENDING"))
        assertFalse(prompt.contains("Old sentence one."))
        assertTrue(prompt.contains("Mariam watches the snow fall outside the window."))

        // 3. System prompt enforces strict page boundary, intimacy depth, back-matter exclusion & Bengali glossary/pure-language rules
        val sysPrompt = com.example.data.summary.FullBookSummaryEngine.buildPass2SystemPrompt(
            genre = com.example.data.summary.BookPrimaryGenre.LITERARY_DRAMA,
            targetLanguage = "bn",
            profile = bnProfile
        )
        assertTrue(sysPrompt.contains("STRICT PAGE BOUNDARY"))
        assertTrue(sysPrompt.contains("EXCLUDE BACK-MATTER / ACKNOWLEDGMENTS"))
        assertTrue(sysPrompt.contains("at least 1–2 full, immersive literary paragraphs"))
        assertTrue(sysPrompt.contains("রশিদ"))
        assertTrue(sysPrompt.contains("তারিক"))
        assertTrue(sysPrompt.contains("ডালিম গাছ"))
        assertTrue(sysPrompt.contains("ফারিবা"))
    }

    @Test
    fun v14_2_byokActivePresetsLiveDiscovery404FallbackAndByokNeuralTts() {
        // 1. Active Gemini & OpenRouter presets + transparent migration of retired model IDs
        assertEquals("gemini-3.8-flash", com.example.data.ai.ByokProviderStore.DEFAULT_GEMINI_BYOK_MODEL)
        assertEquals(
            listOf("gemini-3.8-flash", "gemini-3.5-flash-lite"),
            com.example.data.ai.ByokProviderStore.GEMINI_MODEL_PRESETS.map { it.id }
        )
        assertEquals("openrouter/free", com.example.data.ai.ByokProviderStore.OPENROUTER_FREE_MODEL_PRESETS.first().id)
        assertEquals("Always Works", com.example.data.ai.ByokProviderStore.OPENROUTER_FREE_MODEL_PRESETS.first().badge)
        assertTrue(
            com.example.data.ai.ByokProviderStore.OPENROUTER_FREE_MODEL_PRESETS.none {
                it.id.equals("google/gemini-2.0-flash-exp:free", ignoreCase = true)
            }
        )

        // Direct migration mapping checks
        assertEquals(
            "gemini-3.5-flash-lite",
            com.example.data.ai.ByokProviderStore.migrateRetiredModelId("gemini-2.5-flash-lite", com.example.data.ai.AiProviderMode.GOOGLE_GEMINI)
        )
        assertEquals(
            "gemini-3.8-flash",
            com.example.data.ai.ByokProviderStore.migrateRetiredModelId("gemini-2.5-flash", com.example.data.ai.AiProviderMode.GOOGLE_GEMINI)
        )
        assertEquals(
            "gemini-3.8-flash",
            com.example.data.ai.ByokProviderStore.migrateRetiredModelId("gemini-2.0-flash", com.example.data.ai.AiProviderMode.GOOGLE_GEMINI)
        )
        assertEquals(
            "gemini-3.8-flash",
            com.example.data.ai.ByokProviderStore.migrateRetiredModelId("gemini-1.5-pro", com.example.data.ai.AiProviderMode.GOOGLE_GEMINI)
        )
        assertEquals(
            "gemini-3.8-flash",
            com.example.data.ai.ByokProviderStore.migrateRetiredModelId("gemini-4-argon", com.example.data.ai.AiProviderMode.GOOGLE_GEMINI)
        )
        assertEquals(
            "openrouter/free",
            com.example.data.ai.ByokProviderStore.migrateRetiredModelId("google/gemini-2.0-flash-exp:free", com.example.data.ai.AiProviderMode.OPENROUTER)
        )

        // SharedPreferences automatic migration on ByokProviderStore load
        val ctx = androidx.test.core.app.ApplicationProvider.getApplicationContext<android.content.Context>()
        val rawPrefs = ctx.getSharedPreferences("boipoka_byok_vault_v1", android.content.Context.MODE_PRIVATE)
        rawPrefs.edit()
            .putString("gemini_model_id", "gemini-2.5-flash-lite")
            .putString("openrouter_model_id", "google/gemini-2.0-flash-exp:free")
            .commit()
        val store = com.example.data.ai.ByokProviderStore(ctx)
        assertEquals("gemini-3.5-flash-lite", store.currentConfig().geminiModelId)
        assertEquals("openrouter/free", store.currentConfig().openRouterModelId)
        assertEquals("gemini-3.5-flash-lite", rawPrefs.getString("gemini_model_id", null))
        assertEquals("openrouter/free", rawPrefs.getString("openrouter_model_id", null))

        // 2. Live model list JSON parsing (Google Gemini & OpenRouter)
        val geminiModelsJson = """
            {
              "models": [
                {"name": "models/text-embedding-004", "displayName": "Text Embedding", "supportedGenerationMethods": ["embedContent"]},
                {"name": "models/gemini-embedding-001", "displayName": "Gemini Embedding", "supportedGenerationMethods": ["generateContent"]},
                {"name": "models/imagen-3.0-generate-002", "displayName": "Imagen 3", "supportedGenerationMethods": ["generateContent"]},
                {"name": "models/aqa", "displayName": "AQA", "supportedGenerationMethods": ["generateContent"]},
                {"name": "models/gemini-3.8-flash-tts", "displayName": "Gemini 3.8 TTS", "supportedGenerationMethods": ["generateContent"]},
                {"name": "models/gemini-3.5-flash-lite", "displayName": "Gemini 3.5 Flash-Lite", "supportedGenerationMethods": ["generateContent"]},
                {"name": "models/gemini-3.8-flash", "displayName": "Gemini 3.8 Flash", "supportedGenerationMethods": ["generateContent"]},
                {"name": "models/gemini-4-hydrogen", "displayName": "Gemini 4 Hydrogen", "supportedGenerationMethods": ["generateContent"]}
              ]
            }
        """.trimIndent()
        val parsedGeminiModels = com.example.data.ai.ByokRestClient.parseGeminiModelsList(geminiModelsJson)
        // gemini-4-hydrogen is filtered out of the BYOK list (0 AI Studio free quota -> served via Firebase only)
        assertEquals(
            listOf("gemini-3.8-flash", "gemini-3.5-flash-lite"),
            parsedGeminiModels.map { it.id }
        )

        val openRouterModelsJson = """
            {
              "data": [
                {"id": "openai/gpt-4o", "name": "OpenAI: GPT-4o", "pricing": {"prompt": "0.000005", "completion": "0.000015"}},
                {"id": "meta-llama/llama-3.3-70b-instruct:free", "name": "Meta: Llama 3.3 70B (free)", "pricing": {"prompt": "0", "completion": "0"}},
                {"id": "deepseek/deepseek-r1:free", "name": "DeepSeek: R1 (free)", "pricing": {"prompt": "0", "completion": "0"}}
              ]
            }
        """.trimIndent()
        val parsedOrModels = com.example.data.ai.ByokRestClient.parseOpenRouterFreeModelsList(openRouterModelsJson)
        assertEquals("openrouter/free", parsedOrModels.first().id)
        assertTrue(parsedOrModels.any { it.id == "deepseek/deepseek-r1:free" })
        assertTrue(parsedOrModels.any { it.id == "meta-llama/llama-3.3-70b-instruct:free" })
        assertTrue(parsedOrModels.none { it.id == "openai/gpt-4o" })

        // 3. Gemini 404 model auto-fallback & HTTP 400 thinkingConfig retry
        val calledUrls = mutableListOf<String>()
        val fallbackReply = com.example.data.ai.ByokRestClient.generateWithGoogleGeminiInternal(
            apiKey = "AIzaTestKeyForUnitTest1234",
            modelId = "gemini-3.9-custom-retired",
            systemInstruction = "Translate concisely.",
            prompt = "Hello",
            disableThinking = true,
            postExecutor = { url, headers, _, _ ->
                assertEquals("AIzaTestKeyForUnitTest1234", headers["x-goog-api-key"])
                calledUrls.add(url.toString())
                when {
                    url.toString().contains("gemini-3.9-custom-retired") ->
                        404 to """{"error":{"message":"Model not found"}}"""
                    url.toString().contains("gemini-3.8-flash") ->
                        200 to """{"candidates":[{"content":{"parts":[{"text":"নমস্কার"}]}}]}"""
                    else -> 500 to "{}"
                }
            }
        )
        assertEquals("নমস্কার", fallbackReply)
        assertEquals(2, calledUrls.size)
        assertTrue(calledUrls[0].contains("gemini-3.9-custom-retired"))
        assertTrue(calledUrls[1].contains("gemini-3.8-flash"))

        // 4. BYOK Google Gemini Neural Audio TTS base64 parsing & 4 MB response cap
        val samplePcm = byteArrayOf(0x01, 0x02, 0x03, 0x04, 0x05, 0x06, 0x07, 0x08)
        val sampleB64 = android.util.Base64.encodeToString(samplePcm, android.util.Base64.NO_WRAP)
        val audioResponseJson = """
            {
              "candidates": [
                {
                  "content": {
                    "parts": [
                      {
                        "inlineData": {
                          "mimeType": "audio/L16;codec=pcm;rate=24000",
                          "data": "$sampleB64"
                        }
                      }
                    ]
                  }
                }
              ]
            }
        """.trimIndent()
        val parsedAudio = com.example.data.ai.ByokRestClient.parseGeminiAudioResponse(audioResponseJson)
        assertNotNull(parsedAudio)
        assertTrue(samplePcm.contentEquals(parsedAudio!!.first))
        assertEquals("audio/L16;codec=pcm;rate=24000", parsedAudio.second)

        var capturedAudioMaxBytes = 0
        var capturedPayload = ""
        val synthesized = com.example.data.ai.ByokRestClient.synthesizeSpeechWithGoogleGeminiInternal(
            apiKey = "AIzaTestKeyForUnitTest1234",
            text = "সোনার বাংলা",
            voiceName = "Sulafat",
            languageCode = "bn-BD",
            styleDirective = "Warm storyteller",
            preferLiteModel = false,
            postExecutor = { url, _, body, maxBytes ->
                capturedAudioMaxBytes = maxBytes
                capturedPayload = body
                assertTrue(url.toString().contains("gemini-3.8-flash-tts"))
                200 to audioResponseJson
            }
        )
        assertEquals(4 * 1024 * 1024, capturedAudioMaxBytes)
        assertTrue(capturedPayload.contains("AUDIO"))
        assertTrue(capturedPayload.contains("Sulafat"))
        assertTrue(synthesized.usedByok)
        assertTrue(samplePcm.contentEquals(synthesized.bytes))

        // 5. BanglaTtsManager voice badge shows Gemini BYOK • সোহিনী when BYOK is used
        val ttsManager = com.example.data.audio.BanglaTtsManager(ctx)
        assertEquals(
            "Gemini BYOK • সোহিনী",
            ttsManager.resolveAiEngineBadgeLabel(
                personaBanglaName = "সোহিনী",
                languageCode = "bn",
                preferLiteModel = false,
                usedByok = true
            )
        )
        ttsManager.shutdown()

        // 6. Refresh Live Models button renders & triggers callback in ByokProviderConfigPanel
        var refreshedMode: com.example.data.ai.AiProviderMode? = null
        composeTestRule.setContent {
            BoiPokaTheme(themeMode = "amoled", accentColorPreset = "emerald") {
                androidx.compose.foundation.layout.Column(
                    modifier = Modifier.verticalScroll(rememberScrollState())
                ) {
                    com.example.ui.components.ByokProviderConfigPanel(
                        config = com.example.data.ai.ByokConfig(mode = com.example.data.ai.AiProviderMode.GOOGLE_GEMINI),
                        testing = false,
                        testResult = null,
                        onSelectMode = {},
                        onSaveGeminiKey = {},
                        onClearGeminiKey = {},
                        onSelectGeminiModel = {},
                        onSaveOpenRouterKey = {},
                        onClearOpenRouterKey = {},
                        onSelectOpenRouterModel = {},
                        onToggleAutoFallback = {},
                        onTestConnection = { _, _, _ -> },
                        onRefreshLiveModels = { mode, _ -> refreshedMode = mode }
                    )
                }
            }
        }
        composeTestRule.onNodeWithTag("byok_refresh_live_models_button")
            .performScrollTo()
            .assertIsDisplayed()
            .performClick()
        assertEquals(com.example.data.ai.AiProviderMode.GOOGLE_GEMINI, refreshedMode)
    }

    @Test
    fun v14_1_firebaseAbsentReleaseLaunchSafetyTest() {
        val ctx = ApplicationProvider.getApplicationContext<Context>()
        // Simulate an open-source GitHub Release APK built without google-services.json
        com.google.firebase.FirebaseApp.clearInstancesForTest()

        assertNull(com.example.data.cloud.safeFirebaseAuthOrNull())
        assertNull(com.example.data.cloud.safeCurrentFirebaseUser())

        val firstAuthState = runBlocking {
            com.example.data.cloud.safeAuthStateFlow().first()
        }
        assertNull(firstAuthState)

        // AppContainer and CloudSyncRepository must construct cleanly without crashing
        val cloudRepo = com.example.data.cloud.CloudSyncRepository(ctx)
        val deleteRes = runBlocking { cloudRepo.deleteCloudBook("book_1") }
        assertTrue(deleteRes.isFailure)

        val container = com.example.viewmodel.AppContainer(ctx)
        assertNotNull(container.cloudSyncRepository)

        // configureAppCheck and attemptAutoSignIn must not throw when Firebase is uninitialized
        com.example.data.ai.configureAppCheck(ctx, null)
        com.google.firebase.FirebaseApp.clearInstancesForTest()
        var unauthenticatedCalled = false
        val scope = kotlinx.coroutines.CoroutineScope(kotlinx.coroutines.Dispatchers.Unconfined)
        com.example.data.cloud.attemptAutoSignIn(
            context = ctx,
            credentialManager = androidx.credentials.CredentialManager.create(ctx),
            onAuthSuccess = { org.junit.Assert.fail("Should not succeed without Firebase") },
            onUnauthenticated = { unauthenticatedCalled = true },
            scope = scope
        )
        assertTrue(unauthenticatedCalled)
    }
}





