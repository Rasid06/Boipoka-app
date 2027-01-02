package com.example

import androidx.room.Room
import androidx.test.core.app.ApplicationProvider
import com.example.data.ai.AiModelConstants
import com.example.data.ai.AiProviderMode
import com.example.data.ai.BoiPokaAiRepository
import com.example.data.ai.ByokApiException
import com.example.data.ai.ByokRestClient
import com.example.data.ai.GeminiKeyPool
import com.example.data.ai.SmartTask
import com.example.data.ai.SmartTaskRouter
import com.example.data.language.OfflineDictionary
import com.example.data.local.BoiPokaDatabase
import com.example.data.local.PageAiCacheEntity
import com.example.data.pdf.BanglaPdfConversionEngine
import com.example.data.pdf.PdfBookSession
import com.example.data.pdf.PdfTranslationQualityGuard
import java.net.SocketTimeoutException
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

        // Repository ladder helper must never include Firebase-only models (gemini-helium / gemini-4-hydrogen)
        val repo = BoiPokaAiRepository()
        val ladderFromHelium = repo.resolveGeminiFreeModelLadder(AiModelConstants.FIREBASE_HELIUM)
        assertFalse(ladderFromHelium.contains(AiModelConstants.FIREBASE_HELIUM))
        assertFalse(ladderFromHelium.contains(AiModelConstants.FIREBASE_HYDROGEN_4))
        val ladderFromHydrogen = repo.resolveGeminiFreeModelLadder(AiModelConstants.FIREBASE_HYDROGEN_4)
        assertFalse(ladderFromHydrogen.contains(AiModelConstants.FIREBASE_HELIUM))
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

    @Test
    fun geminiKeyPool_timeoutSkips4KeyMultiplication_while429StillRotatesAllKeys() = runTest {
        val pool = GeminiKeyPool(keys = listOf("k0", "k1", "k2", "k3"))

        // 1. With rotateOnTimeoutOrServerError = false, a SocketTimeoutException fails fast after 1 attempt
        var timeoutCalls = 0
        try {
            pool.executeWithRotation(rotateOnTimeoutOrServerError = false) { _, _ ->
                timeoutCalls += 1
                throw SocketTimeoutException("Model hung")
            }
        } catch (_: SocketTimeoutException) {
            // expected
        }
        assertEquals(1, timeoutCalls)

        // 2. HTTP 429 still rotates across all 4 keys to utilize remaining key quotas
        var rateLimitCalls = 0
        val ok = pool.executeWithRotation(rotateOnTimeoutOrServerError = false) { _, slot ->
            rateLimitCalls += 1
            if (rateLimitCalls < 4) {
                throw ByokApiException(429, AiProviderMode.GOOGLE_GEMINI, "Quota hit on $slot")
            }
            "recovered_on_4th_key"
        }
        assertEquals(4, rateLimitCalls)
        assertEquals("recovered_on_4th_key", ok)

        // 3. In executeWithModelLadder, a model timeout on Flash jumps IMMEDIATELY to Flash-Lite on attempt #2
        val ladderPool = GeminiKeyPool(keys = listOf("k0", "k1", "k2", "k3"))
        val ladderCalls = mutableListOf<String>()
        val ladderRes = ladderPool.executeWithModelLadder(
            models = listOf(AiModelConstants.BYOK_FREE_FLASH, AiModelConstants.BYOK_FREE_FLASH_LITE)
        ) { _, _, modelId ->
            ladderCalls += modelId
            if (modelId == AiModelConstants.BYOK_FREE_FLASH) {
                throw SocketTimeoutException("Flash stalled")
            }
            "fast_lite_ok"
        }
        assertEquals(
            listOf(AiModelConstants.BYOK_FREE_FLASH, AiModelConstants.BYOK_FREE_FLASH_LITE),
            ladderCalls
        )
        assertEquals("fast_lite_ok", ladderRes)
    }

    @Test
    fun smartTaskRouter_respectsPreferLiteCustomModel_andSlowModelMemory() = runTest {
        ByokRestClient.clearAllSlowModelMarksForTest()
        try {
            val fastPipeline = SmartTaskRouter.resolveFreePipeline(
                task = SmartTask.TRANSLATION,
                hasByokGeminiKey = true,
                preferLiteFirst = true
            )
            assertEquals(AiModelConstants.BYOK_FREE_FLASH_LITE, fastPipeline.first().modelId)

            val customPipeline = SmartTaskRouter.resolveFreePipeline(
                task = SmartTask.TRANSLATION,
                hasByokGeminiKey = true,
                preferredByokModelId = "gemini-3.5-flash"
            )
            assertEquals("gemini-3.5-flash", customPipeline.first().modelId)
            assertTrue(customPipeline.any { it.modelId == AiModelConstants.BYOK_FREE_FLASH_LITE })

            // Test Key marks slow/timed-out primary model so the next lookup/test skips it in 0ms
            val firstProbeCalls = mutableListOf<String>()
            val firstRes = ByokRestClient.testGoogleKeyOnFreeModels { modelId ->
                firstProbeCalls += modelId
                if (modelId == AiModelConstants.BYOK_FREE_FLASH) {
                    throw SocketTimeoutException("35s stall")
                }
                "OK"
            }
            assertTrue(firstRes.success)
            assertEquals(
                listOf(AiModelConstants.BYOK_FREE_FLASH, AiModelConstants.BYOK_FREE_FLASH_LITE),
                firstProbeCalls
            )
            assertTrue(ByokRestClient.isModelTemporarilySlow(AiModelConstants.BYOK_FREE_FLASH))

            // Reader pipeline consults isModelTemporarilySlow and skips stalled Flash in 0ms
            val readerCalls = mutableListOf<String>()
            val readerPipeline = SmartTaskRouter.resolveFreePipeline(
                task = SmartTask.TRANSLATION,
                hasByokGeminiKey = true,
                allowBuiltInFallback = false
            )
            val readerRes = SmartTaskRouter.executeFreeWithFallback(
                pipeline = readerPipeline,
                isCoolingDown = { ByokRestClient.isModelTemporarilySlow(it.modelId) }
            ) { route ->
                readerCalls += route.modelId
                "translated_fast"
            }
            assertEquals("translated_fast", readerRes.value)
            assertEquals(listOf(AiModelConstants.BYOK_FREE_FLASH_LITE), readerCalls)
        } finally {
            ByokRestClient.clearAllSlowModelMarksForTest()
        }
    }

    @Test
    fun pdfBookSession_mergeDropCapTokens_fixesMariamWithoutMergingArticles() {
        assertEquals(
            "Mariam was five years old",
            PdfBookSession.normalizeLeadingDropCapText("M ariam was five years old")
        )
        assertEquals(
            "A book and I remember",
            PdfBookSession.normalizeLeadingDropCapText("A book and I remember")
        )

        val dropCapMariam = listOf(
            PdfBookSession.RawWordToken("M", left = 0.10f, top = 0.18f, right = 0.15f, bottom = 0.24f),
            PdfBookSession.RawWordToken("ariam", left = 0.155f, top = 0.185f, right = 0.23f, bottom = 0.205f),
            PdfBookSession.RawWordToken("was", left = 0.25f, top = 0.185f, right = 0.29f, bottom = 0.205f)
        )
        assertEquals(listOf("Mariam", "was"), PdfBookSession.mergeDropCapTokens(dropCapMariam).map { it.text })

        val tallDropCapAfter = listOf(
            PdfBookSession.RawWordToken("A", left = 0.10f, top = 0.18f, right = 0.145f, bottom = 0.24f),
            PdfBookSession.RawWordToken("fter", left = 0.15f, top = 0.185f, right = 0.20f, bottom = 0.205f)
        )
        assertEquals(listOf("After"), PdfBookSession.mergeDropCapTokens(tallDropCapAfter).map { it.text })

        val normalArticleAndPronoun = listOf(
            PdfBookSession.RawWordToken("A", left = 0.10f, top = 0.185f, right = 0.115f, bottom = 0.205f),
            PdfBookSession.RawWordToken("thousand", left = 0.125f, top = 0.185f, right = 0.22f, bottom = 0.205f),
            PdfBookSession.RawWordToken("I", left = 0.24f, top = 0.185f, right = 0.25f, bottom = 0.205f),
            PdfBookSession.RawWordToken("remember", left = 0.26f, top = 0.185f, right = 0.36f, bottom = 0.205f)
        )
        assertEquals(
            listOf("A", "thousand", "I", "remember"),
            PdfBookSession.mergeDropCapTokens(normalArticleAndPronoun).map { it.text }
        )
    }
}
