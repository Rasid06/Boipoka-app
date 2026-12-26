package com.example

import com.example.data.ai.AiProviderMode
import com.example.data.ai.ByokApiException
import com.example.data.ai.ByokProviderStore
import com.example.data.ai.ByokRestClient
import com.example.data.ai.DualApiOrchestrator
import com.example.data.ai.DualIndexedTask
import com.example.data.ai.DualProviderLane
import com.example.data.ai.DualRoutingPolicy
import com.example.data.ai.GeminiKeyPool
import com.example.data.ai.OpenRouterModelTier
import com.example.data.pdf.BanglaPdfConversionEngine
import com.example.data.summary.FullBookSummaryEngine
import com.example.data.summary.ModelPricing
import androidx.test.core.app.ApplicationProvider
import android.content.Context
import kotlinx.coroutines.delay
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import java.net.SocketTimeoutException
import java.util.Collections
import java.util.concurrent.atomic.AtomicInteger

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [36])
class DualApiOrchestratorTest {

    @Test
    fun strictOrderPreservation_andDualLaneConcurrencyCaps_areEnforcedSimultaneously() = runBlocking {
        val orchestrator = DualApiOrchestrator(
            geminiAvailable = true,
            openRouterAvailable = true,
            geminiMaxConcurrency = 2,
            openRouterMaxConcurrency = 3,
            delayFn = {}
        )

        val gemInFlight = AtomicInteger(0)
        val orInFlight = AtomicInteger(0)
        val gemPeak = AtomicInteger(0)
        val orPeak = AtomicInteger(0)
        val lanesUsed = Collections.synchronizedSet(mutableSetOf<DualProviderLane>())

        // Shuffle input order AND make earlier indices finish SLOWER so completions arrive out-of-order
        val tasks = (0 until 12).shuffled().map { idx -> DualIndexedTask(index = idx, payload = "chunk_$idx") }

        val ordered = orchestrator.executeOrderedBatch(
            tasks = tasks,
            policy = DualRoutingPolicy.SPLIT_BOTH
        ) { lane, task ->
            lanesUsed.add(lane)
            val counter = if (lane == DualProviderLane.GEMINI) gemInFlight else orInFlight
            val peak = if (lane == DualProviderLane.GEMINI) gemPeak else orPeak
            val now = counter.incrementAndGet()
            peak.updateAndGet { maxOf(it, now) }
            try {
                // Reverse delay: index 0 takes longest, index 11 finishes quickest
                delay(((12 - task.index) * 8).toLong())
                "OUT_${task.index}"
            } finally {
                counter.decrementAndGet()
            }
        }

        assertEquals((0 until 12).map { "OUT_$it" }, ordered)
        assertTrue("Both Gemini and OpenRouter lanes should participate: $lanesUsed", lanesUsed.size == 2)
        assertTrue("Gemini peak concurrency (${gemPeak.get()}) exceeded cap 2", gemPeak.get() in 1..2)
        assertTrue("OpenRouter peak concurrency (${orPeak.get()}) exceeded cap 3", orPeak.get() in 1..3)
    }

    @Test
    fun crossProviderFailover_on429TimeoutAndCreditExhaustion_recoversWithoutDataLoss() = runBlocking {
        var fakeClock = 1_000L
        val orchestrator = DualApiOrchestrator(
            geminiAvailable = true,
            openRouterAvailable = true,
            geminiMaxConcurrency = 2,
            openRouterMaxConcurrency = 2,
            clockMs = { fakeClock },
            delayFn = { ms -> fakeClock += ms }
        )

        val fallbackEvents = Collections.synchronizedList(mutableListOf<Triple<Int, DualProviderLane, DualProviderLane>>())
        val tasks = (0 until 6).map { DualIndexedTask(it, "page_$it") }

        val results = orchestrator.executeOrderedBatch(
            tasks = tasks,
            policy = DualRoutingPolicy.SPLIT_BOTH,
            onFallbackTriggered = { idx, from, to, _ ->
                fallbackEvents.add(Triple(idx, from, to))
            }
        ) { lane, task ->
            when {
                // OpenRouter hits 429 on index 1 -> must immediately fail over to Gemini
                lane == DualProviderLane.OPENROUTER && task.index == 1 ->
                    throw ByokApiException(429, AiProviderMode.OPENROUTER, "HTTP 429 Too Many Requests")
                // Gemini times out on index 2 -> must immediately fail over to OpenRouter
                lane == DualProviderLane.GEMINI && task.index == 2 ->
                    throw SocketTimeoutException("Read timed out")
                // OpenRouter runs out of paid credits (402) on index 4 -> lane disabled, rescued by Gemini
                lane == DualProviderLane.OPENROUTER && task.index == 4 ->
                    throw ByokApiException(402, AiProviderMode.OPENROUTER, "Insufficient credits")
                else -> "OK_${task.index}_${lane.name}"
            }
        }

        assertEquals(6, results.size)
        assertEquals("OK_1_GEMINI", results[1])
        assertEquals("OK_2_OPENROUTER", results[2])
        assertEquals("OK_4_GEMINI", results[4])
        assertTrue(fallbackEvents.isNotEmpty())
    }

    @Test
    fun singleApiGracefulDegradation_worksCleanlyWithOnlyGeminiOrOnlyOpenRouter() = runBlocking {
        val tasks = (0 until 5).map { DualIndexedTask(it, "p_$it") }

        // 1. Gemini-only mode (no OpenRouter key)
        val geminiOnly = DualApiOrchestrator(
            geminiAvailable = true,
            openRouterAvailable = false,
            geminiMaxConcurrency = 2,
            delayFn = {}
        )
        assertFalse(geminiOnly.isDualActive)
        val gemOut = geminiOnly.executeOrderedBatch(tasks, policy = DualRoutingPolicy.SPLIT_BOTH) { lane, t ->
            assertEquals(DualProviderLane.GEMINI, lane)
            "G_${t.index}"
        }
        assertEquals(listOf("G_0", "G_1", "G_2", "G_3", "G_4"), gemOut)

        // 2. OpenRouter-only mode (no Gemini key & Built-in offline)
        val openRouterOnly = DualApiOrchestrator(
            geminiAvailable = false,
            openRouterAvailable = true,
            openRouterMaxConcurrency = 2,
            delayFn = {}
        )
        assertFalse(openRouterOnly.isDualActive)
        val orOut = openRouterOnly.executeOrderedBatch(tasks, policy = DualRoutingPolicy.SPLIT_BOTH) { lane, t ->
            assertEquals(DualProviderLane.OPENROUTER, lane)
            "OR_${t.index}"
        }
        assertEquals(listOf("OR_0", "OR_1", "OR_2", "OR_3", "OR_4"), orOut)
    }

    @Test
    fun freeVsPaidOpenRouterTierRouting_andCatalogDiscovery_supportBothFreeAndPaidModels() {
        val pricing = mapOf(
            "custom/zero-cost-model" to ModelPricing(0.0, 0.0),
            "anthropic/claude-sonnet-5.5" to ModelPricing(2.0, 10.0)
        )
        assertEquals(OpenRouterModelTier.FREE, DualApiOrchestrator.classifyOpenRouterTier("openrouter/free", pricing))
        assertEquals(OpenRouterModelTier.FREE, DualApiOrchestrator.classifyOpenRouterTier("deepseek/deepseek-chat-v3-0324:free", pricing))
        assertEquals(OpenRouterModelTier.FREE, DualApiOrchestrator.classifyOpenRouterTier("custom/zero-cost-model", pricing))
        assertEquals(OpenRouterModelTier.PAID, DualApiOrchestrator.classifyOpenRouterTier("anthropic/claude-sonnet-5.5", pricing))
        assertEquals(OpenRouterModelTier.PAID, DualApiOrchestrator.classifyOpenRouterTier("google/gemini-2.5-flash", pricing))

        // Stage 2 Summary Quality Guard: FREE OpenRouter -> GEMINI_ONLY for literary Bengali; PAID OpenRouter -> SPLIT_BOTH / OPENROUTER_PRIMARY
        assertEquals(
            DualRoutingPolicy.GEMINI_ONLY,
            FullBookSummaryEngine.resolveStage2DualPolicy(
                openRouterAvailable = true,
                geminiAvailable = true,
                hasByokGeminiKey = true,
                openRouterTier = OpenRouterModelTier.FREE
            )
        )
        assertEquals(
            DualRoutingPolicy.SPLIT_BOTH,
            FullBookSummaryEngine.resolveStage2DualPolicy(
                openRouterAvailable = true,
                geminiAvailable = true,
                hasByokGeminiKey = true,
                openRouterTier = OpenRouterModelTier.PAID
            )
        )
        assertEquals(
            DualRoutingPolicy.OPENROUTER_PRIMARY_WITH_FALLBACK,
            FullBookSummaryEngine.resolveStage2DualPolicy(
                openRouterAvailable = true,
                geminiAvailable = true,
                hasByokGeminiKey = false,
                openRouterTier = OpenRouterModelTier.PAID
            )
        )

        // OpenRouter live catalog parser lists BOTH Free and Paid models
        val sampleModelsJson = """
            {
              "data": [
                {"id": "deepseek/deepseek-chat-v3-0324:free", "name": "DeepSeek: V3 (free)", "pricing": {"prompt": "0", "completion": "0"}},
                {"id": "anthropic/claude-sonnet-4", "name": "Anthropic: Claude Sonnet 4", "pricing": {"prompt": "0.000003", "completion": "0.000015"}},
                {"id": "google/gemini-2.5-flash", "name": "Google: Gemini 2.5 Flash", "pricing": {"prompt": "0.0000003", "completion": "0.0000025"}}
              ]
            }
        """.trimIndent()
        val catalog = ByokRestClient.parseOpenRouterAllModelsList(sampleModelsJson)
        assertTrue("Expected free models in catalog", catalog.any { !it.isPaid && it.id == "openrouter/free" })
        assertTrue("Expected DeepSeek free in catalog", catalog.any { !it.isPaid && it.id.endsWith(":free") })
        assertTrue("Expected Paid Claude Sonnet in catalog", catalog.any { it.isPaid && it.id == "anthropic/claude-sonnet-4" })
        assertTrue("Expected Paid Gemini Flash in catalog", catalog.any { it.isPaid && it.id == "google/gemini-2.5-flash" })
    }

    @Test
    fun checkpointCacheResume_skipsAlreadyProcessedChunksAndPreservesFullOrderedOutput() = runBlocking {
        val orchestrator = DualApiOrchestrator(
            geminiAvailable = true,
            openRouterAvailable = true,
            delayFn = {}
        )
        val executedIndices = Collections.synchronizedSet(mutableSetOf<Int>())
        val tasks = (0 until 8).map { DualIndexedTask(it, "chunk_$it") }
        val preCached = mapOf(
            0 to "CACHED_0",
            2 to "CACHED_2",
            5 to "CACHED_5",
            7 to "CACHED_7"
        )

        val out = orchestrator.executeOrderedBatch(
            tasks = tasks,
            cachedResults = preCached
        ) { _, task ->
            executedIndices.add(task.index)
            "FRESH_${task.index}"
        }

        assertEquals(setOf(1, 3, 4, 6), executedIndices)
        assertEquals(
            listOf("CACHED_0", "FRESH_1", "CACHED_2", "FRESH_3", "FRESH_4", "CACHED_5", "FRESH_6", "CACHED_7"),
            out
        )
    }

    @Test
    fun byokProviderStore_storesFourGeminiKeysAcrossSlots_deduplicatesAndClearsIndependently() {
        val ctx = ApplicationProvider.getApplicationContext<Context>()
        val store = ByokProviderStore(ctx)
        store.clearAllKeysAndReset()

        store.saveGeminiApiKeyAtSlot(0, "AIzaKeyOne00001111")
        store.saveGeminiApiKeyAtSlot(1, "AIzaKeyTwo00002222")
        store.saveGeminiApiKeyAtSlot(2, "AIzaKeyThree003333")
        store.saveGeminiApiKeyAtSlot(3, "AIzaKeyFour0004444")

        val cfg = store.currentConfig()
        assertTrue(cfg.hasGeminiKey)
        assertEquals(4, cfg.geminiKeyCount)
        assertEquals(4, store.getDecryptedGeminiKeys().size)
        assertEquals("4× Gemini Turbo", cfg.activeBadgeLabel)

        // Duplicate key in slot 2 is deduplicated in getDecryptedGeminiKeys()
        store.saveGeminiApiKeyAtSlot(2, "AIzaKeyOne00001111")
        assertEquals(3, store.getDecryptedGeminiKeys().size)

        // Clearing slot 1 preserves remaining keys
        store.clearGeminiApiKeyAtSlot(1)
        val remaining = store.getDecryptedGeminiKeys()
        assertEquals(listOf("AIzaKeyOne00001111", "AIzaKeyFour0004444"), remaining)

        store.clearAllKeysAndReset()
    }

    @Test
    fun geminiKeyPool_rotatesAcrossFourKeys_coolsDown429KeyAndDisables401Key() = runBlocking {
        var nowMs = 10_000L
        val pool = GeminiKeyPool(
            keys = listOf("K1", "K2", "K3", "K4"),
            keyCooldownMs = 15_000L,
            clockMs = { nowMs }
        )
        assertEquals(4, pool.size)

        val picked = (0 until 4).map {
            pool.executeWithRotation { apiKey, _ -> apiKey }
        }
        assertEquals(setOf("K1", "K2", "K3", "K4"), picked.toSet())

        // Key K1 (slot 0) hits 429 -> cooled down; K2 (slot 1) returns 401 -> disabled; call succeeds on K3/K4
        val rotatedEvents = mutableListOf<Pair<Int, Int>>()
        val winner = pool.executeWithRotation(
            onKeyRotated = { from, to, _ -> rotatedEvents.add(from to to) }
        ) { apiKey, _ ->
            when (apiKey) {
                "K1" -> throw ByokApiException(429, AiProviderMode.GOOGLE_GEMINI, "HTTP 429 quota")
                "K2" -> throw ByokApiException(401, AiProviderMode.GOOGLE_GEMINI, "HTTP 401 invalid api key")
                else -> "OK_$apiKey"
            }
        }
        assertTrue(winner == "OK_K3" || winner == "OK_K4")
        assertTrue(pool.isSlotCoolingDown(0))
        assertTrue(pool.isSlotDisabled(1))
        assertTrue(rotatedEvents.isNotEmpty())

        // Next call while K1 is cooling down & K2 is disabled must go straight to K3 or K4
        val nextKey = pool.executeWithRotation { apiKey, _ -> apiKey }
        assertTrue(nextKey == "K3" || nextKey == "K4")

        // After cooldown expires, K1 becomes eligible again (while K2 stays disabled)
        nowMs += 20_000L
        assertFalse(pool.isSlotCoolingDown(0))
        assertTrue(pool.isSlotDisabled(1))
    }

    @Test
    fun pdfConverter_parallelSmartBatching_andMultiKeyPolicyRouting() {
        val pending = listOf(
            DualIndexedTask(0, "Short page zero content here."),
            DualIndexedTask(1, "Short page one content here."),
            DualIndexedTask(2, "Short page two content here."),
            DualIndexedTask(3, "Short page three content here."),
            DualIndexedTask(5, "A".repeat(2_100)), // typical novel page <= 2,600
            DualIndexedTask(6, "B".repeat(2_100)), // combined 4,200 <= 6,500
            DualIndexedTask(7, "C".repeat(2_100)), // combined 6,300 <= 6,500
            DualIndexedTask(8, "D".repeat(3_000))  // dense page > 2,600 -> standalone
        )
        val units = BanglaPdfConversionEngine.groupPendingPagesIntoParallelUnits(pending)
        assertEquals(3, units.size)
        assertEquals(listOf(0, 1, 2, 3), units[0].map { it.pageZero })
        assertEquals(listOf(5, 6, 7), units[1].map { it.pageZero })
        assertEquals(listOf(8), units[2].map { it.pageZero })

        // Routing policy: 4 Gemini keys + OpenRouter FREE -> GEMINI_PRIMARY_WITH_FALLBACK (avoids :free bottleneck)
        assertEquals(
            DualRoutingPolicy.GEMINI_PRIMARY_WITH_FALLBACK,
            BanglaPdfConversionEngine.resolvePdfParallelPolicy(
                geminiKeyCount = 4,
                openRouterAvailable = true,
                openRouterTier = OpenRouterModelTier.FREE,
                targetCanon = "bn"
            )
        )
        // 4 Gemini keys + OpenRouter PAID -> SPLIT_BOTH (all lanes run together)
        assertEquals(
            DualRoutingPolicy.SPLIT_BOTH,
            BanglaPdfConversionEngine.resolvePdfParallelPolicy(
                geminiKeyCount = 4,
                openRouterAvailable = true,
                openRouterTier = OpenRouterModelTier.PAID,
                targetCanon = "bn"
            )
        )
        // 4 Gemini keys only -> GEMINI_ONLY
        assertEquals(
            DualRoutingPolicy.GEMINI_ONLY,
            BanglaPdfConversionEngine.resolvePdfParallelPolicy(
                geminiKeyCount = 4,
                openRouterAvailable = false,
                openRouterTier = OpenRouterModelTier.FREE,
                targetCanon = "bn"
            )
        )
    }
}
