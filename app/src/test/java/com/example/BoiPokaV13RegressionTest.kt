package com.example

import android.content.Context
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performTextInput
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
    fun `V14 app metadata matches required package, versionName 14_0_0 and versionCode 14`() {
        assertEquals("com.aistudio.boipoka.vxkrmq", BuildConfig.APPLICATION_ID)
        assertEquals("14.0.0", BuildConfig.VERSION_NAME)
        assertEquals(14, BuildConfig.VERSION_CODE)
    }

    @Test
    fun `Gemini text and TTS models match officially supported Firebase AI Logic endpoints`() {
        assertEquals("gemini-4-hydrogen", MODEL_STANDARD)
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
            "gemini-2.5-flash",
            com.example.data.ai.ByokProviderStore.sanitizeModelId("../../etc/passwd", "gemini-2.5-flash")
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
}




