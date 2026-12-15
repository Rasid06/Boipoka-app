package com.example

import com.example.data.ai.AiRoute
import com.example.data.ai.AiRouteProvider
import com.example.data.ai.AiTask
import com.example.data.ai.AiTaskRouter
import com.example.data.summary.SummaryModelCatalog
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class AiTaskRouterTest {

    @Test
    fun summaryDefaultIsSonnet55() {
        assertEquals("anthropic/claude-sonnet-5.5", SummaryModelCatalog.DEFAULT_SLUG)
        val plan = AiTaskRouter.plan(AiTask.SUMMARY, hasGeminiKey = false, hasOpenRouterKey = true)
        assertEquals(AiRoute(AiRouteProvider.OPENROUTER, "anthropic/claude-sonnet-5.5"), plan.first())
    }

    @Test
    fun summaryWithGoogleKeyOnlyUsesHydrogenThenFlash() {
        val plan = AiTaskRouter.plan(AiTask.SUMMARY, hasGeminiKey = true, hasOpenRouterKey = false)
        assertTrue(plan.all { it.provider == AiRouteProvider.GOOGLE_GEMINI_DIRECT })
        assertEquals(listOf("gemini-4-hydrogen", "gemini-3.8-flash"), plan.take(2).map { it.modelId })
    }

    @Test
    fun summaryWithBothKeysStartsWithSonnetAndFailsOverToGemini() {
        val plan = AiTaskRouter.plan(AiTask.SUMMARY, hasGeminiKey = true, hasOpenRouterKey = true)
        assertEquals("anthropic/claude-sonnet-5.5", plan.first().modelId)
        assertTrue(plan.any { it.provider == AiRouteProvider.GOOGLE_GEMINI_DIRECT })
        assertTrue(plan.size <= AiTaskRouter.MAX_ROUTES)
        assertEquals(plan.size, plan.toSet().size)
    }

    @Test
    fun userPickedSummarySlugWinsOverDefault() {
        val plan = AiTaskRouter.plan(
            AiTask.SUMMARY, hasGeminiKey = false, hasOpenRouterKey = true,
            preferredSummarySlug = "anthropic/claude-sonnet-4"
        )
        assertEquals("anthropic/claude-sonnet-4", plan.first().modelId)
    }

    @Test
    fun translationAndPdfUseHydrogenThenFlash38() {
        for (task in listOf(AiTask.TRANSLATION, AiTask.PDF_CONVERT)) {
            val g = AiTaskRouter.plan(task, hasGeminiKey = true, hasOpenRouterKey = false)
            assertEquals(listOf("gemini-4-hydrogen", "gemini-3.8-flash"), g.take(2).map { it.modelId })
            val o = AiTaskRouter.plan(task, hasGeminiKey = false, hasOpenRouterKey = true)
            assertEquals(listOf("google/gemini-4-hydrogen", "google/gemini-3.8-flash"), o.take(2).map { it.modelId })
            val both = AiTaskRouter.plan(task, hasGeminiKey = true, hasOpenRouterKey = true)
            assertEquals(AiRouteProvider.GOOGLE_GEMINI_DIRECT, both.first().provider)
            assertTrue(both.any { it.provider == AiRouteProvider.OPENROUTER })
        }
    }

    @Test
    fun noKeysMeansBuiltInPath() {
        AiTask.entries.forEach {
            assertTrue(AiTaskRouter.plan(it, hasGeminiKey = false, hasOpenRouterKey = false).isEmpty())
        }
    }

    @Test
    fun rerouteDecision() {
        listOf(400, 401, 402, 403, 404, 429, 500, 503).forEach {
            assertTrue(AiTaskRouter.shouldTryNextRoute(it, null))
        }
        assertTrue(AiTaskRouter.shouldTryNextRoute(null, "Quota exceeded"))
    }
}
