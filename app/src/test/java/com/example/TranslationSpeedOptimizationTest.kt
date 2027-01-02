package com.example

import androidx.test.core.app.ApplicationProvider
import com.example.data.ai.AiProviderMode
import com.example.data.ai.ByokApiException
import com.example.data.ai.ByokProviderStore
import com.example.data.ai.ByokRestClient
import com.example.data.ai.DualApiOrchestrator
import com.example.data.ai.DualIndexedTask
import com.example.data.ai.DualProviderLane
import com.example.data.ai.DualRoutingPolicy
import kotlinx.coroutines.channels.Channel
import kotlinx.coroutines.launch
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import java.util.concurrent.atomic.AtomicInteger

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [36])
class TranslationSpeedOptimizationTest {

    @Test
    fun resolveGeminiThinkingSpec_andPayloadSerialization() {
        val spec25 = ByokRestClient.resolveGeminiThinkingSpec("gemini-2.5-flash", disableThinking = true)
        assertEquals(0, spec25?.budget)
        assertNull(spec25?.level)

        val spec38 = ByokRestClient.resolveGeminiThinkingSpec("gemini-3.8-flash", disableThinking = true)
        assertEquals("MINIMAL", spec38?.level)
        assertNull(spec38?.budget)

        val specHelium = ByokRestClient.resolveGeminiThinkingSpec("gemini-helium", disableThinking = true)
        assertEquals("MINIMAL", specHelium?.level)

        val spec4 = ByokRestClient.resolveGeminiThinkingSpec("gemini-4-hydrogen", disableThinking = true)
        assertEquals("MINIMAL", spec4?.level)

        val specLite = ByokRestClient.resolveGeminiThinkingSpec("gemini-3.5-flash-lite", disableThinking = true)
        assertEquals("MINIMAL", specLite?.level)

        assertNull(ByokRestClient.resolveGeminiThinkingSpec("gemini-3.8-flash", disableThinking = false))
        assertNull(ByokRestClient.resolveGeminiThinkingSpec("gemini-2.5-flash", disableThinking = false))

        val payload25 = ByokRestClient.buildGeminiGeneratePayload(
            systemInstruction = "Translate faithfully",
            prompt = "Hello",
            temperature = 0.25f,
            maxOutputTokens = 2048,
            thinkingSpec = spec25
        )
        val tc25 = payload25.getJSONObject("generationConfig").getJSONObject("thinkingConfig")
        assertEquals(0, tc25.getInt("thinkingBudget"))
        assertFalse(tc25.has("thinkingLevel"))

        val payload38 = ByokRestClient.buildGeminiGeneratePayload(
            systemInstruction = "Translate faithfully",
            prompt = "Hello",
            temperature = 0.25f,
            maxOutputTokens = 2048,
            thinkingSpec = spec38
        )
        val tc38 = payload38.getJSONObject("generationConfig").getJSONObject("thinkingConfig")
        assertEquals("MINIMAL", tc38.getString("thinkingLevel"))
        assertFalse(tc38.has("thinkingBudget"))
    }

    @Test
    fun parseSseDataLines_geminiAndOpenRouter_preserveSpacesAndHandleDone() {
        val gemLine1 = """data: {"candidates":[{"content":{"parts":[{"text":"আমি "}]}}]}"""
        val gemLine2 = """data: {"candidates":[{"content":{"parts":[{"text":"ভালো আছি।"}]}}]}"""
        val gemThought = """data: {"candidates":[{"content":{"parts":[{"text":"thinking...","thought":true},{"text":"উত্তর"}]}}]}"""
        val gemThoughtOnly = """data: {"candidates":[{"content":{"parts":[{"text":"Internal reasoning...","thought":true}]}}]}"""
        assertEquals("আমি ", ByokRestClient.parseGeminiSseDataLine(gemLine1))
        assertEquals("ভালো আছি।", ByokRestClient.parseGeminiSseDataLine(gemLine2))
        assertEquals("উত্তর", ByokRestClient.parseGeminiSseDataLine(gemThought))
        assertNull(ByokRestClient.parseGeminiSseDataLine(gemThoughtOnly))
        assertNull(ByokRestClient.parseGeminiSseDataLine("data: [DONE]"))
        assertNull(ByokRestClient.parseGeminiSseDataLine(""))
        assertNull(ByokRestClient.parseGeminiSseDataLine("data: {malformed"))

        val orLine1 = """data: {"choices":[{"delta":{"content":"সাহিত্যিক "}}]}"""
        val orLine2 = """data: {"choices":[{"delta":{"content":"বাংলা"}}]}"""
        val orFallbackMsg = """data: {"choices":[{"message":{"content":"পূর্ণ বাক্য"}}]}"""
        assertEquals("সাহিত্যিক ", ByokRestClient.parseOpenRouterSseDataLine(orLine1))
        assertEquals("বাংলা", ByokRestClient.parseOpenRouterSseDataLine(orLine2))
        assertEquals("পূর্ণ বাক্য", ByokRestClient.parseOpenRouterSseDataLine(orFallbackMsg))
        assertNull(ByokRestClient.parseOpenRouterSseDataLine("data: [DONE]"))
        assertNull(ByokRestClient.parseOpenRouterSseDataLine("event: ping"))
        assertNull(ByokRestClient.parseOpenRouterSseDataLine("data: {broken json"))

        val orPayload = ByokRestClient.buildOpenRouterRequestPayload(
            modelId = "google/gemini-2.5-flash",
            systemInstruction = "System",
            prompt = "Hello",
            temperature = 0.25f,
            maxOutputTokens = 2048,
            stream = true
        )
        assertTrue(orPayload.getBoolean("stream"))
    }

    @Test
    fun dualApiOrchestrator_executeStreamingChannel_processesAndFailsOverOn429() = runTest {
        val orchestrator = DualApiOrchestrator(
            geminiAvailable = true,
            openRouterAvailable = true,
            geminiMaxConcurrency = 2,
            openRouterMaxConcurrency = 2,
            initialBackoffMs = 1L,
            laneCooldownMs = 50L,
            perAttemptTimeoutMs = 5_000L,
            delayFn = { }
        )

        val channel = Channel<DualIndexedTask<String>>(capacity = 4)
        val fallbackCount = AtomicInteger(0)
        val completedOrder = mutableListOf<Int>()

        val producer = launch {
            for (i in 0 until 6) {
                channel.send(DualIndexedTask(i, "page_$i"))
            }
            channel.close()
        }

        val results = orchestrator.executeStreamingChannel(
            channel = channel,
            expectedTotalCount = 6,
            policy = DualRoutingPolicy.SPLIT_BOTH,
            allowCrossProviderFallback = true,
            onFallbackTriggered = { _, _, _, _ -> fallbackCount.incrementAndGet() },
            onItemCompleted = { completedOrder.add(it.index) }
        ) { lane, task ->
            // Simulate HTTP 429 on OpenRouter for task 1 so it must fail over to Gemini
            if (lane == DualProviderLane.OPENROUTER && task.index == 1) {
                throw ByokApiException(429, AiProviderMode.OPENROUTER, "Rate limited")
            }
            "${lane.shortBadge}:${task.payload}"
        }
        producer.join()

        assertEquals(6, results.size)
        assertEquals(6, completedOrder.size)
        assertTrue(results.keys.containsAll((0 until 6).toList()))
        assertTrue(results[1]!!.startsWith("Gemini:"))
        assertTrue(fallbackCount.get() >= 1)
    }

    @Test(expected = ByokApiException::class)
    fun dualApiOrchestrator_executeStreamingChannel_cancelsProducerAndRethrowsFatalError() = runTest {
        val orchestrator = DualApiOrchestrator(
            geminiAvailable = true,
            openRouterAvailable = false,
            geminiMaxConcurrency = 1,
            initialBackoffMs = 1L,
            delayFn = { }
        )
        val channel = Channel<DualIndexedTask<String>>(capacity = 2)
        val producer = launch {
            for (i in 0 until 5) {
                channel.send(DualIndexedTask(i, "page_$i"))
            }
            channel.close()
        }
        try {
            orchestrator.executeStreamingChannel(
                channel = channel,
                expectedTotalCount = 5,
                policy = DualRoutingPolicy.GEMINI_ONLY,
                allowCrossProviderFallback = false
            ) { _, task ->
                throw ByokApiException(401, AiProviderMode.GOOGLE_GEMINI, "Invalid API key")
            }
        } finally {
            producer.cancel()
        }
    }

    @Test
    fun byokProviderStore_allowsSelectingGoogleGeminiModeWithNoSavedKey_andSupports4Slots() {
        val store = ByokProviderStore(ApplicationProvider.getApplicationContext())
        store.clearAllKeysAndReset()

        // Selecting Google Gemini with 0 keys saved must stay on GOOGLE_GEMINI so the user can enter keys
        store.setProviderMode(AiProviderMode.GOOGLE_GEMINI)
        val initial = store.currentConfig()
        assertEquals(AiProviderMode.GOOGLE_GEMINI, initial.mode)
        assertFalse(initial.hasGeminiKey)
        assertFalse(initial.isCustomProviderActive)

        // Save 4 distinct keys across slots 0..3
        for (slot in 0 until ByokProviderStore.MAX_GEMINI_KEYS) {
            store.saveGeminiApiKeyAtSlot(slot, "AIzaSyTestKeySlot${slot}123456")
        }
        val populated = store.currentConfig()
        assertEquals(4, populated.geminiKeyCount)
        assertTrue(populated.hasGeminiKey)
        assertTrue(populated.isCustomProviderActive)
        assertEquals(4, store.getDecryptedGeminiKeys().size)

        // Clearing all keys resets mode to BUILT_IN, and re-selecting GOOGLE_GEMINI still works cleanly
        store.clearGeminiApiKey()
        assertEquals(AiProviderMode.BUILT_IN, store.currentConfig().mode)
        store.setProviderMode(AiProviderMode.GOOGLE_GEMINI)
        assertEquals(AiProviderMode.GOOGLE_GEMINI, store.currentConfig().mode)
        assertFalse(store.currentConfig().hasGeminiKey)
    }
}
