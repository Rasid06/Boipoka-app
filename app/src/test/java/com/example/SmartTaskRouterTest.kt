package com.example

import com.example.data.ai.AiModelConstants
import com.example.data.ai.AiProviderMode
import com.example.data.ai.ByokApiException
import com.example.data.ai.ByokRestClient
import com.example.data.ai.SmartProvider
import com.example.data.ai.SmartTask
import com.example.data.ai.SmartTaskRouter
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Assert.fail
import org.junit.Test

class SmartTaskRouterTest {

    private val helium = "gemini-helium"
    private val hydrogen = "gemini-4-hydrogen"
    private val flash = "gemini-3.8-flash"
    private val lite = "gemini-3.5-flash-lite"

    private fun http429(model: String) =
        ByokApiException(429, AiProviderMode.GOOGLE_GEMINI, "HTTP 429 quota exceeded for $model")

    // ---------------------------------------------------------------- pipeline resolution

    @Test
    fun constantsMatchFreeTierModelIds() {
        assertEquals(helium, AiModelConstants.FIREBASE_HELIUM)
        assertEquals(hydrogen, AiModelConstants.FIREBASE_HYDROGEN_4)
        assertEquals(flash, AiModelConstants.BYOK_FREE_FLASH)
        assertEquals(lite, AiModelConstants.BYOK_FREE_FLASH_LITE)
        assertEquals(listOf(flash, lite), AiModelConstants.BYOK_FREE_PIPELINE_MODELS)
    }

    @Test
    fun summaryPipelineIsFirebaseHeliumThenByokFlashThenLite() {
        val p = SmartTaskRouter.resolveFreePipeline(SmartTask.SUMMARY, hasByokGeminiKey = true)
        assertEquals(listOf(helium, flash, lite), p.map { it.modelId })
        assertEquals(SmartProvider.FIREBASE_BUILT_IN, p.first().provider)
        assertTrue(p.drop(1).all { it.provider == SmartProvider.GOOGLE_AI_STUDIO_BYOK })
    }

    @Test
    fun summaryWithoutByokKeyIsFirebaseOnly() {
        val p = SmartTaskRouter.resolveFreePipeline(SmartTask.SUMMARY, hasByokGeminiKey = false)
        assertEquals(listOf(helium), p.map { it.modelId })
    }

    @Test
    fun translationAndPdfUseByokFlashFirstThenFirebaseHelium() {
        for (task in listOf(SmartTask.TRANSLATION, SmartTask.PDF_CONVERTER)) {
            val p = SmartTaskRouter.resolveFreePipeline(task, hasByokGeminiKey = true)
            assertEquals(listOf(flash, lite, helium), p.map { it.modelId })
            assertEquals(SmartProvider.FIREBASE_BUILT_IN, p.last().provider)
        }
    }

    @Test
    fun translationWithoutByokKeyUsesFirebaseEvenIfToggleOff() {
        val p = SmartTaskRouter.resolveFreePipeline(
            SmartTask.TRANSLATION, hasByokGeminiKey = false, allowBuiltInFallback = false
        )
        assertEquals(listOf(helium), p.map { it.modelId })
    }

    @Test
    fun autoFallbackToggleOffRemovesFirebaseHopAfterByok() {
        val p = SmartTaskRouter.resolveFreePipeline(
            SmartTask.TRANSLATION, hasByokGeminiKey = true, allowBuiltInFallback = false
        )
        assertEquals(listOf(flash, lite), p.map { it.modelId })
    }

    @Test
    fun keyTestNeverUsesHeliumHydrogenOrFirebase() {
        val p = SmartTaskRouter.resolveFreePipeline(SmartTask.KEY_TEST, hasByokGeminiKey = true)
        assertEquals(listOf(flash, lite), p.map { it.modelId })
        assertTrue(
            p.none {
                it.modelId == helium ||
                    it.modelId == hydrogen ||
                    it.provider == SmartProvider.FIREBASE_BUILT_IN
            }
        )
    }

    @Test
    fun noPaidOrOpenRouterModelEverAppears() {
        for (task in SmartTask.entries) {
            for (byok in listOf(true, false)) {
                SmartTaskRouter.resolveFreePipeline(task, byok).forEach {
                    assertTrue(it.modelId in setOf(helium, flash, lite))
                }
            }
        }
    }

    @Test
    fun rateLimitClassifier() {
        assertTrue(SmartTaskRouter.isRateLimitError(http429(flash)))
        assertTrue(SmartTaskRouter.isRateLimitError(RuntimeException("RESOURCE_EXHAUSTED")))
        assertFalse(SmartTaskRouter.isRateLimitError(RuntimeException("Model not found")))
    }

    // ---------------------------------------------------------------- execution / fallback

    @Test
    fun summaryDefaultsToFirebaseHydrogen_andFallsBackToByokFlashOnFailure() = runTest {
        val calls = mutableListOf<String>()
        val pipeline = SmartTaskRouter.resolveFreePipeline(SmartTask.SUMMARY, hasByokGeminiKey = true)
        val res = SmartTaskRouter.executeFreeWithFallback(pipeline) { route ->
            calls += route.modelId
            if (route.provider == SmartProvider.FIREBASE_BUILT_IN) throw RuntimeException("Firebase quota exceeded")
            "summary-from-${route.modelId}"
        }
        assertEquals(listOf(helium, flash), calls)
        assertEquals("summary-from-$flash", res.value)
        assertEquals(1, res.attemptIndex)
        assertEquals(1, res.failures.size)
    }

    @Test
    fun summaryStaysOnFirebaseWhenItSucceeds() = runTest {
        val calls = mutableListOf<String>()
        val pipeline = SmartTaskRouter.resolveFreePipeline(SmartTask.SUMMARY, hasByokGeminiKey = true)
        val res = SmartTaskRouter.executeFreeWithFallback(pipeline) { route ->
            calls += route.modelId
            "ok"
        }
        assertEquals(listOf(helium), calls)
        assertEquals(0, res.attemptIndex)
        assertTrue(res.failures.isEmpty())
    }

    @Test
    fun translationUsesByokFlashFirst_andFallsBackToFirebaseHeliumOnHttp429() = runTest {
        val calls = mutableListOf<String>()
        val pipeline = SmartTaskRouter.resolveFreePipeline(SmartTask.TRANSLATION, hasByokGeminiKey = true)
        val res = SmartTaskRouter.executeFreeWithFallback(pipeline) { route ->
            calls += route.modelId
            if (route.provider == SmartProvider.GOOGLE_AI_STUDIO_BYOK) throw http429(route.modelId)
            "translated-by-${route.modelId}"
        }
        assertEquals(listOf(flash, lite, helium), calls)
        assertEquals("translated-by-$helium", res.value)
        assertEquals(SmartProvider.FIREBASE_BUILT_IN, res.route.provider)
        assertEquals(2, res.failures.size)
    }

    @Test
    fun pdfConverterUsesFlashLiteWhenFlashIsRateLimited() = runTest {
        val pipeline = SmartTaskRouter.resolveFreePipeline(SmartTask.PDF_CONVERTER, hasByokGeminiKey = true)
        val res = SmartTaskRouter.executeFreeWithFallback(pipeline) { route ->
            if (route.modelId == flash) throw http429(flash)
            "pdf-${route.modelId}"
        }
        assertEquals("pdf-$lite", res.value)
    }

    @Test
    fun invalidKeySkipsRemainingByokModelsAndGoesToFirebase() = runTest {
        val calls = mutableListOf<String>()
        val pipeline = SmartTaskRouter.resolveFreePipeline(SmartTask.TRANSLATION, hasByokGeminiKey = true)
        val res = SmartTaskRouter.executeFreeWithFallback(pipeline) { route ->
            calls += route.modelId
            if (route.provider == SmartProvider.GOOGLE_AI_STUDIO_BYOK) {
                throw ByokApiException(403, AiProviderMode.GOOGLE_GEMINI, "API key invalid")
            }
            "fb"
        }
        assertEquals(listOf(flash, helium), calls)
        assertEquals("fb", res.value)
    }

    @Test
    fun allRoutesFailingRethrowsTheLastError() = runTest {
        val pipeline = SmartTaskRouter.resolveFreePipeline(SmartTask.TRANSLATION, hasByokGeminiKey = true)
        try {
            SmartTaskRouter.executeFreeWithFallback(pipeline) { route ->
                throw RuntimeException("boom-${route.modelId}")
            }
            fail("expected exception")
        } catch (e: RuntimeException) {
            assertEquals("boom-$helium", e.message)
        }
    }

    @Test
    fun cooldownRoutesAreTriedLast() = runTest {
        val calls = mutableListOf<String>()
        val pipeline = SmartTaskRouter.resolveFreePipeline(SmartTask.TRANSLATION, hasByokGeminiKey = true)
        SmartTaskRouter.executeFreeWithFallback(
            pipeline,
            isCoolingDown = { it.modelId == flash }
        ) { route ->
            calls += route.modelId
            "ok"
        }
        assertEquals(listOf(lite), calls)
    }

    // ---------------------------------------------------------------- Test Key

    @Test
    fun testKeyValidatesAgainstFlashNotHydrogen() = runTest {
        val calls = mutableListOf<String>()
        val result = ByokRestClient.testGoogleKeyOnFreeModels { model ->
            calls += model
            "OK"
        }
        assertTrue(result.success)
        assertEquals(listOf(flash), calls)
        assertFalse(calls.contains(helium))
        assertFalse(calls.contains(hydrogen))
        assertTrue(result.messageBangla.contains(flash))
    }

    @Test
    fun testKeyFallsBackToFlashLiteAndNeverTouchesHydrogen() = runTest {
        val calls = mutableListOf<String>()
        val result = ByokRestClient.testGoogleKeyOnFreeModels { model ->
            calls += model
            if (model == flash) throw http429(flash)
            "OK"
        }
        assertTrue(result.success)
        assertEquals(listOf(flash, lite), calls)
        assertTrue(result.messageBangla.contains(lite))
    }

    @Test
    fun testKeyReportsFailureClearlyWhenBothFreeModelsFail() = runTest {
        val calls = mutableListOf<String>()
        val result = ByokRestClient.testGoogleKeyOnFreeModels { model ->
            calls += model
            throw http429(model)
        }
        assertFalse(result.success)
        assertEquals(listOf(flash, lite), calls)
        assertTrue(result.messageBangla.contains("429"))
    }
}
