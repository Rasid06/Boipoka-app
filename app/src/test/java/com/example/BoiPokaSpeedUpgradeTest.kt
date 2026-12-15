package com.example

import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.assertTextContains
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onNodeWithTag
import androidx.room.Room
import androidx.test.core.app.ApplicationProvider
import com.example.data.ai.BoiPokaAiRepository
import com.example.data.ai.LookupAiResult
import com.example.data.ai.MODEL_LITE
import com.example.data.ai.MODEL_STANDARD
import com.example.data.local.BoiPokaDatabase
import com.example.ui.screens.FloatingLookupPopoverCard
import com.example.ui.theme.BoiPokaTheme
import com.example.viewmodel.ActivePdfSelection
import com.example.viewmodel.AiTaskState
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import java.io.File
import java.nio.file.Files

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [36])
class BoiPokaSpeedUpgradeTest {

    @get:Rule
    val composeTestRule = createComposeRule()

    @Test
    fun flagshipModels_useGemini4HydrogenAndFlashLite() {
        assertEquals("gemini-4-hydrogen", MODEL_STANDARD)
        assertEquals("gemini-3.5-flash-lite", MODEL_LITE)
    }

    @Test
    fun roomTranslationSnippetCache_servesRepeatLookupsInstantlyWithoutCallingGeminiApi() {
        val context = ApplicationProvider.getApplicationContext<android.content.Context>()
        val db = Room.inMemoryDatabaseBuilder(context, BoiPokaDatabase::class.java)
            .allowMainThreadQueries()
            .build()
        try {
            val dao = db.translationCacheDao()
            val snippet = "They raised it with sun dried bricks and plastered it with mud."
            val expectedBangla = "তারা রোদে শুকানো ইট দিয়ে ঘরটি তুলেছিল এবং কাদামাটি দিয়ে লেপে দিয়েছিল।"

            runBlocking {
                val repoSession1 = BoiPokaAiRepository(translationCacheDao = dao)
                val cacheKey = repoSession1.buildLookupCacheKey(
                    queryText = snippet,
                    contextSentence = snippet,
                    sourceLanguage = "en",
                    targetLanguage = "bn",
                    profile = "literary",
                    simplify = false
                )
                repoSession1.putCachedLookup(
                    cacheKey = cacheKey,
                    result = LookupAiResult(
                        word = snippet,
                        partOfSpeech = "passage",
                        translatedText = expectedBangla,
                        coreMeanings = emptyList(),
                        literaryNote = "গ্রামীণ আফগান বাড়ি তৈরির সহজ বিবরণ।",
                        contextSentence = snippet,
                        pronunciation = "",
                        latencyMs = 940L
                    ),
                    sourceLanguage = "en",
                    targetLanguage = "bn",
                    profile = "literary",
                    simplify = false
                )
                assertEquals(1, dao.countCachedSnippets())
                assertEquals(1, repoSession1.observeCachedSnippetCount().first())

                // Simulate full app restart with brand-new repository (empty L1 memory) backed by same Room DB
                val repoSession2 = BoiPokaAiRepository(translationCacheDao = dao)
                val repeatLookup = repoSession2.lookupWordOrPassage(
                    queryText = snippet,
                    contextSentence = "Different surrounding sentence from another page.",
                    bookTitle = "A Thousand Splendid Suns",
                    sourceLanguage = "en",
                    targetLanguage = "bn",
                    profile = "literary",
                    simplify = false
                )

                assertTrue("Repeat snippet lookup must succeed straight from Room cache", repeatLookup.isSuccess)
                val cachedResult = repeatLookup.getOrThrow()
                assertEquals(expectedBangla, cachedResult.translatedText)
                assertEquals(1L, cachedResult.latencyMs)
                assertEquals(0, repoSession2.perfMetrics.value.totalAiCalls)
                assertEquals(1, repoSession2.perfMetrics.value.cacheHits)

                val storedEntity = dao.getByKey(cacheKey)
                assertNotNull(storedEntity)
                assertEquals(2, storedEntity?.hitCount)

                // Clearing cache removes all Room snippet entries
                repoSession2.clearSnippetCache()
                assertEquals(0, dao.countCachedSnippets())
            }
        } finally {
            db.close()
        }
    }

    @Test
    fun textFirstGate_detectsReadableDigitalPdfVsScannedOrGarbledPdf() {
        val cleanDigitalPage = """
            When that happened, Nana said, the collective gasp of Jalil's family sucked the air out of Herat.
            His in-laws swore blood would flow. The wives demanded that he throw her out immediately.
        """.trimIndent()
        assertTrue(
            "Clean digital PDF text should take the fast Text-First path",
            BoiPokaAiRepository.isReadableExtractedPageText(cleanDigitalPage)
        )

        assertFalse(
            "Empty scanned page should automatically fall back to Vision OCR",
            BoiPokaAiRepository.isReadableExtractedPageText("")
        )
        assertFalse(
            "Very short watermark/page-number text should automatically fall back to Vision OCR",
            BoiPokaAiRepository.isReadableExtractedPageText("Page 12")
        )
        val garbledFontText = "When \uFFFD\uFFFD\uFFFD\uFFFD\uFFFD\uFFFD\uFFFD\uFFFD\uFFFD\uFFFD\uFFFD\uFFFD happened \uFFFD\uFFFD\uFFFD\uFFFD\uFFFD\uFFFD\uFFFD\uFFFD\uFFFD\uFFFD text extraction fails in custom legacy PDF font tables."
        assertFalse(
            "Garbled font extraction should automatically fall back to Vision OCR",
            BoiPokaAiRepository.isReadableExtractedPageText(garbledFontText)
        )
    }

    @Test
    fun streamingPassageHelpers_stripPartialDelimiterAndParseFinalNote() {
        val partialChunk = "যখন সেই ঘটনা ঘটল, নানা বললেন, জলিলের পরিবারের সম্মিলিত দীর্ঘশ্বাস\n---NO"
        assertEquals(
            "যখন সেই ঘটনা ঘটল, নানা বললেন, জলিলের পরিবারের সম্মিলিত দীর্ঘশ্বাস",
            BoiPokaAiRepository.extractStreamingTranslationDisplay(partialChunk)
        )

        val fullStream = """
            যখন সেই ঘটনা ঘটল, নানা বললেন, জলিলের পরিবারের সম্মিলিত দীর্ঘশ্বাস যেন হেরাতের বাতাস শুষে নিল।
            ---NOTE---
            এখানে সামাজিক লজ্জা ও পারিবারিক ক্ষোভের তীব্র আবহ ফুটে উঠেছে।
        """.trimIndent()

        assertEquals(
            "যখন সেই ঘটনা ঘটল, নানা বললেন, জলিলের পরিবারের সম্মিলিত দীর্ঘশ্বাস যেন হেরাতের বাতাস শুষে নিল।",
            BoiPokaAiRepository.extractStreamingTranslationDisplay(fullStream)
        )

        val (translation, note) = BoiPokaAiRepository.parseStreamingPassageResponse(fullStream)
        assertEquals(
            "যখন সেই ঘটনা ঘটল, নানা বললেন, জলিলের পরিবারের সম্মিলিত দীর্ঘশ্বাস যেন হেরাতের বাতাস শুষে নিল।",
            translation
        )
        assertEquals(
            "এখানে সামাজিক লজ্জা ও পারিবারিক ক্ষোভের তীব্র আবহ ফুটে উঠেছে।",
            note
        )
    }

    @Test
    fun persistentDiskLookupCache_survivesRepositoryRestartAcrossSessions() {
        val tempDir = Files.createTempDirectory("boipoka_cache_test").toFile()
        try {
            val cacheKey = "en|bn|literary|false|balanced|g:|disowned|nana's own father disowned her"
            val sampleResult = LookupAiResult(
                word = "disowned",
                partOfSpeech = "verb",
                translatedText = "ত্যাজ্য করলেন",
                coreMeanings = listOf("ত্যাজ্য করা", "অস্বীকার করা"),
                literaryNote = "পারিবারিক সম্পর্ক ছিন্ন করার গভীর বেদনা প্রকাশ করে।",
                contextSentence = "Nana's own father disowned her.",
                pronunciation = "/dɪsˈoʊnd/",
                latencyMs = 820L
            )

            runBlocking {
                val repoSession1 = BoiPokaAiRepository(cacheDir = tempDir)
                repoSession1.putCachedLookup(cacheKey, sampleResult)
            }

            val persistedFile = File(tempDir, "boipoka_lookup_cache_v1.json")
            assertTrue("Persistent lookup cache JSON should be written to disk", persistedFile.exists())

            // Simulate full app restart with a fresh repository instance pointing at the same cacheDir
            val repoSession2 = BoiPokaAiRepository(cacheDir = tempDir)
            val restored = repoSession2.getCachedLookup(cacheKey)
            assertNotNull("Cached lookup should reload from disk after restart", restored)
            assertEquals("ত্যাজ্য করলেন", restored?.translatedText)
            assertEquals("verb", restored?.partOfSpeech)
            assertEquals(listOf("ত্যাজ্য করা", "অস্বীকার করা"), restored?.coreMeanings)
            assertEquals(1L, restored?.latencyMs)
        } finally {
            tempDir.deleteRecursively()
        }
    }

    @Test
    fun floatingLookupPopoverCard_displaysLiveStreamingBanglaDuringLoading() {
        val liveStreamText = "যখন সেই ঘটনা ঘটল, নানা বললেন, জলিলের পরিবারের সম্মিলিত দীর্ঘশ্বাস..."
        val selection = ActivePdfSelection(
            pageIndex = 6,
            startWordIndex = 0,
            endWordIndex = 12,
            selectedText = "When that happened, Nana said, the collective gasp of Jalil's family",
            contextSentence = "When that happened, Nana said, the collective gasp of Jalil's family sucked the air out of Herat.",
            sentenceIndex = 1,
            isSingleWord = false
        )

        composeTestRule.setContent {
            BoiPokaTheme {
                FloatingLookupPopoverCard(
                    visible = true,
                    selection = selection,
                    lookupState = AiTaskState.Loading,
                    activeLookup = null,
                    streamingLookupText = liveStreamText,
                    translationMode = "book-ai",
                    bnFontSize = 18,
                    qcReviewing = false,
                    savedWordSet = emptySet(),
                    onExpandToSentence = {},
                    onSpeakSource = { _, _ -> },
                    onSpeakTarget = { _, _ -> },
                    onSaveWord = {},
                    onSimplify = {},
                    onRetranslate = {},
                    onToggleEngine = {},
                    onDismiss = {},
                    onCopyNotice = {}
                )
            }
        }

        composeTestRule.onNodeWithTag("popover_streaming_translation_card").assertIsDisplayed()
        composeTestRule.onNodeWithTag("popover_streaming_translation_text")
            .assertIsDisplayed()
            .assertTextContains("যখন সেই ঘটনা ঘটল", substring = true)
    }
}
