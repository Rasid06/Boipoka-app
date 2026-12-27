package com.example

import androidx.room.Room
import androidx.test.core.app.ApplicationProvider
import com.example.data.ai.AiModelConstants
import com.example.data.ai.AiProviderMode
import com.example.data.ai.BoiPokaAiRepository
import com.example.data.ai.ByokApiException
import com.example.data.ai.GeminiKeyPool
import com.example.data.language.OfflineDictionary
import com.example.data.local.BoiPokaDatabase
import com.example.data.local.PageAiCacheEntity
import com.example.data.pdf.BanglaPdfConversionEngine
import com.example.data.pdf.PdfTranslationQualityGuard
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
class FreeOptimizationSuiteTest {

    @Test
    fun geminiKeyPool_executeWithModelLadder_rotatesKeysThenDropsToLiteOn429() = runTest {
        val pool = GeminiKeyPool(
            keys = listOf("key_slot_0", "key_slot_1"),
            keyCooldownMs = 10_000L
        )
        val attempts = mutableListOf<String>()
        val result = pool.executeWithModelLadder(
            models = listOf(AiModelConstants.BYOK_FREE_FLASH, AiModelConstants.BYOK_FREE_FLASH_LITE)
        ) { _, slot, modelId ->
            attempts.add("$slot:$modelId")
            if (modelId == AiModelConstants.BYOK_FREE_FLASH) {
                throw ByokApiException(429, AiProviderMode.GOOGLE_GEMINI, "Flash quota exhausted")
            }
            "OK:$slot:$modelId"
        }

        // Must exhaust Flash on BOTH keys before dropping to Flash-Lite
        assertTrue(attempts.indexOfFirst { it.endsWith(AiModelConstants.BYOK_FREE_FLASH_LITE) } == 2)
        assertEquals(2, attempts.count { it.endsWith(AiModelConstants.BYOK_FREE_FLASH) })
        assertTrue(result.endsWith(AiModelConstants.BYOK_FREE_FLASH_LITE))

        // Repository ladder helper must never include gemini-4-hydrogen (0 AI Studio free quota)
        val repo = BoiPokaAiRepository()
        val ladderFromHydrogen = repo.resolveGeminiFreeModelLadder(AiModelConstants.FIREBASE_HYDROGEN_4)
        assertFalse(ladderFromHydrogen.contains(AiModelConstants.FIREBASE_HYDROGEN_4))
        assertTrue(ladderFromHydrogen.contains(AiModelConstants.BYOK_FREE_FLASH))
        assertTrue(ladderFromHydrogen.contains(AiModelConstants.BYOK_FREE_FLASH_LITE))
    }

    @Test
    fun pdfTranslationQualityGuard_detectsTruncationLeakageAndRepetitionLoops() {
        val englishSource = "Mariam remembered the quiet afternoons in Herat when the sun slipped behind the hills and her mother told stories about the distant city of Kabul."
        val cleanBangla = "মরিয়ম হেরাতের সেই শান্ত বিকেলগুলোর কথা মনে করল, যখন সূর্য পাহাড়ের আড়ালে ডুবে যেত আর তার মা দূরের কাবুল শহরের গল্প শোনাতেন।"
        assertTrue(
            PdfTranslationQualityGuard.auditTranslatedPage(englishSource, cleanBangla, "bn").passed
        )

        // Truncated output
        val truncated = PdfTranslationQualityGuard.auditTranslatedPage(englishSource.repeat(2), "মরিয়ম মনে করল।", "bn")
        assertFalse(truncated.passed)
        assertEquals("truncated", truncated.reason)

        // Untranslated English leakage
        val leakage = PdfTranslationQualityGuard.auditTranslatedPage(
            englishSource,
            "Mariam remembered the quiet afternoons in Herat when the sun slipped behind the hills and her mother told stories.",
            "bn"
        )
        assertFalse(leakage.passed)
        assertEquals("untranslated_leakage", leakage.reason)

        // Repetition loop
        val repeatedSentence = "মরিয়ম সেই শান্ত বিকেলগুলোর কথা গভীরভাবে মনে করল।"
        val loopOut = List(4) { repeatedSentence }.joinToString(" ")
        val loopVerdict = PdfTranslationQualityGuard.auditTranslatedPage(englishSource, loopOut, "bn")
        assertFalse(loopVerdict.passed)
        assertEquals("repetition_loop", loopVerdict.reason)

        // Trailing source continuity helper
        val tail = PdfTranslationQualityGuard.extractTrailingSourceContext(
            "First long sentence about the garden and morning rain. Second sentence ends right here. Third final sentence closes the page cleanly.",
            maxChars = 75
        )
        assertTrue(tail.contains("closes the page cleanly."))
        assertTrue(tail.length <= 75)

        // Proper-noun scanner excludes stopwords and captures recurring names
        val names = PdfTranslationQualityGuard.extractFrequentProperNouns(
            text = "Later, Mariam met Rasheed near the bazaar. In the evening Rasheed spoke with Mariam while Tariq watched from across the square and Laila greeted Tariq warmly.",
            excludeLower = setOf("laila"),
            minOccurrences = 2
        )
        assertTrue(names.contains("Mariam"))
        assertTrue(names.contains("Rasheed"))
        assertTrue(names.contains("Tariq"))
        assertFalse(names.contains("Laila"))
    }

    @Test
    fun offlineDictionary_lemmatizationMatchesInflectedAndIrregularWords() {
        assertEquals("memory", OfflineDictionary.lookup("memories", "en", "bn")?.word)
        assertEquals("whisper", OfflineDictionary.lookup("whispering", "en", "bn")?.word)
        assertEquals("frowned", OfflineDictionary.lookup("frowned", "en", "bn")?.word)
        assertEquals("endure", OfflineDictionary.lookup("endured", "en", "bn")?.word)
        assertEquals("story", OfflineDictionary.lookup("stories", "en", "bn")?.word)

        val runningCandidates = OfflineDictionary.generateEnglishLemmaCandidates("running")
        assertTrue(runningCandidates.contains("run"))

        val stoppedCandidates = OfflineDictionary.generateEnglishLemmaCandidates("stopped")
        assertTrue(stoppedCandidates.contains("stop"))

        val wentCandidates = OfflineDictionary.generateEnglishLemmaCandidates("went")
        assertEquals("go", wentCandidates.first())

        val childrenCandidates = OfflineDictionary.generateEnglishLemmaCandidates("children")
        assertEquals("child", childrenCandidates.first())
    }

    @Test
    fun pageAiCacheDao_observeAnyToneSummaryForPage_returnsLatestSummaryAcrossTones() = runTest {
        val db = Room.inMemoryDatabaseBuilder(
            ApplicationProvider.getApplicationContext(),
            BoiPokaDatabase::class.java
        ).allowMainThreadQueries().build()
        try {
            val dao = db.pageAiCacheDao()
            dao.upsertCache(
                PageAiCacheEntity(
                    id = PageAiCacheEntity.buildId("book_1", 2, "literary", "bn"),
                    bookId = "book_1",
                    pageNumber = 2,
                    targetLanguage = "bn",
                    tone = "literary",
                    banglaTranslation = "শুধু অনুবাদ আছে",
                    summaryBangla = "",
                    updatedAtMillis = 2_000L
                )
            )
            dao.upsertCache(
                PageAiCacheEntity(
                    id = PageAiCacheEntity.buildId("book_1", 2, "modern", "bn"),
                    bookId = "book_1",
                    pageNumber = 2,
                    targetLanguage = "bn",
                    tone = "modern",
                    summaryBangla = "এটি আধুনিক সারাংশ।",
                    updatedAtMillis = 1_500L
                )
            )
            val result = dao.observeAnyToneSummaryForPage("book_1", 2, "bn").first()
            assertNotNull(result)
            assertEquals("modern", result?.tone)
            assertEquals("এটি আধুনিক সারাংশ।", result?.summaryBangla)
        } finally {
            db.close()
        }
    }

    @Test
    fun pdfConverter_resolveStreamingBatchLimits_usesFast2PageBatchesForMultiKey() {
        assertEquals(2 to 3_600, BanglaPdfConversionEngine.resolveStreamingBatchLimits(4))
        assertEquals(2 to 3_600, BanglaPdfConversionEngine.resolveStreamingBatchLimits(2))
        assertEquals(3 to 4_800, BanglaPdfConversionEngine.resolveStreamingBatchLimits(1))
    }
}
