package com.example

import android.content.Context
import androidx.test.core.app.ApplicationProvider
import com.example.data.ai.AiModelConstants
import com.example.data.ai.BoiPokaAiRepository
import com.example.data.ai.evaluateBuiltInAiAvailability
import com.example.data.summary.Pass1AdaptiveConcurrency
import com.example.data.summary.SummaryStorage
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [36])
class Phase2AiReliabilityTest {

    @Test
    fun pass1AdaptiveConcurrency_startsAt1_scalesUpAfterSuccesses_dropsOn429() {
        val controller = Pass1AdaptiveConcurrency(minConcurrency = 1, maxConcurrency = 3, successesToScaleUp = 3)
        assertEquals(1, controller.currentConcurrency)
        assertTrue(controller.recommendedCooldownMs() >= 1_500L)

        controller.recordSuccess()
        controller.recordSuccess()
        assertEquals(1, controller.currentConcurrency)

        controller.recordSuccess()
        assertEquals(2, controller.currentConcurrency)

        repeat(3) { controller.recordSuccess() }
        assertEquals(3, controller.currentConcurrency)

        // Never exceeds maxConcurrency = 3
        repeat(5) { controller.recordSuccess() }
        assertEquals(3, controller.currentConcurrency)

        // Any 429 or failure drops immediately back to 1 with safe >= 1500ms cooldown
        controller.recordRateLimitOrFailure()
        assertEquals(1, controller.currentConcurrency)
        assertTrue(controller.recommendedCooldownMs() >= 1_500L)
    }

    @Test
    fun summaryStorage_persistsAndReloadsBeatSheetBatchesForResume() = runTest {
        val context = ApplicationProvider.getApplicationContext<Context>()
        val storage = SummaryStorage(context)
        val bookId = "phase2_beat_sheet_resume_test"
        storage.deleteBeatSheetBatches(bookId)

        storage.saveBeatSheetBatch(bookId, totalPages = 240, batchIndex = 0, content = "Batch 0 beats: Mariam in Herat.")
        storage.saveBeatSheetBatch(bookId, totalPages = 240, batchIndex = 2, content = "Batch 2 beats: Laila meets Tariq.")

        val reloaded = storage.loadBeatSheetBatches(bookId, totalPages = 240)
        assertEquals(2, reloaded.size)
        assertEquals("Batch 0 beats: Mariam in Herat.", reloaded[0])
        assertEquals("Batch 2 beats: Laila meets Tariq.", reloaded[2])
        assertFalse(reloaded.containsKey(1))

        // Different totalPages invalidates stale checkpoint cleanly
        val mismatched = storage.loadBeatSheetBatches(bookId, totalPages = 300)
        assertTrue(mismatched.isEmpty())

        storage.deleteBeatSheetBatches(bookId)
        assertTrue(storage.loadBeatSheetBatches(bookId, totalPages = 240).isEmpty())
    }

    @Test
    fun maxTokensHelpers_detectErrors_escalateUpTo16384_andSalvageUsableProse() {
        val repo = BoiPokaAiRepository()

        assertTrue(repo.isMaxTokensError(IllegalStateException("Content generation stopped. Reason: MAX_TOKENS")))
        assertTrue(repo.isMaxTokensError(RuntimeException("outer", IllegalStateException("finish_reason: MAX_TOKENS"))))
        assertFalse(repo.isMaxTokensError(IllegalStateException("HTTP 429 rate limit exceeded")))

        val planFrom4096 = repo.computeMaxTokensEscalationPlan(4096)
        assertEquals(listOf(4096, 8192, 16384), planFrom4096)

        val planFrom12000 = repo.computeMaxTokensEscalationPlan(12000)
        assertEquals(listOf(12000, 16384, 16384), planFrom12000)
        assertTrue(planFrom12000.all { it <= 16384 })

        val longProse = "মরিয়ম হেরাতের পাহাড়ি কুঁড়েঘর থেকে তাকিয়ে রইল। ".repeat(10)
        assertTrue(repo.isSalvageablePartialOutput(longProse, expectsJson = false))
        assertFalse(repo.isSalvageablePartialOutput("too short", expectsJson = false))
        assertTrue(repo.isSalvageablePartialOutput("""{"title":"test","items":[1,2,3]}""", expectsJson = true))
        assertFalse(repo.isSalvageablePartialOutput("""{"title":"truncated""", expectsJson = true))
    }

    @Test
    fun modelConstants_and404UnavailableDetection_areCentralized() {
        val repo = BoiPokaAiRepository()
        assertEquals("gemini-helium", AiModelConstants.MODEL_GEMINI_STANDARD)
        assertEquals("gemini-helium", AiModelConstants.FIREBASE_HELIUM)
        assertEquals("gemini-4-hydrogen", AiModelConstants.FIREBASE_HYDROGEN_4)
        assertEquals("gemini-3.8-flash", AiModelConstants.MODEL_GEMINI_FLASH)
        assertEquals("gemini-3.5-flash-lite", AiModelConstants.MODEL_GEMINI_LITE)
        assertEquals(
            listOf(
                AiModelConstants.FIREBASE_HELIUM,
                AiModelConstants.FIREBASE_HYDROGEN_4,
                AiModelConstants.BYOK_FREE_FLASH,
                AiModelConstants.BYOK_FREE_FLASH_LITE
            ),
            AiModelConstants.GEMINI_BUILT_IN_FALLBACK_CHAIN
        )
        assertTrue(AiModelConstants.GEMINI_BYOK_404_FALLBACK_MODELS.contains(AiModelConstants.MODEL_GEMINI_LITE))
        assertFalse(AiModelConstants.GEMINI_BYOK_404_FALLBACK_MODELS.contains(AiModelConstants.FIREBASE_HELIUM))
        assertFalse(AiModelConstants.GEMINI_BYOK_404_FALLBACK_MODELS.contains(AiModelConstants.FIREBASE_HYDROGEN_4))

        assertTrue(repo.isModelUnavailableError(RuntimeException("HTTP 404: models/gemini-helium is not found")))
        assertTrue(repo.isModelUnavailableError(RuntimeException("HTTP 404: models/gemini-4-hydrogen is not found")))
        assertTrue(repo.isModelUnavailableError(RuntimeException("NOT_FOUND: model does not exist")))
        assertFalse(repo.isModelUnavailableError(RuntimeException("HTTP 429: RESOURCE_EXHAUSTED")))
    }

    @Test
    fun builtInAiAvailability_detectsMissingFirebaseOrReleaseAppCheckSiteKey() {
        val missingFirebase = evaluateBuiltInAiAvailability(
            hasValidFirebaseConfig = false,
            isDebugBuild = true,
            hasRecaptchaSiteKey = false
        )
        assertFalse(missingFirebase.available)
        assertTrue(missingFirebase.missingFirebaseConfig)
        assertTrue(missingFirebase.reasonBangla.contains("Google Gemini API Key"))

        val missingReleaseSiteKey = evaluateBuiltInAiAvailability(
            hasValidFirebaseConfig = true,
            isDebugBuild = false,
            hasRecaptchaSiteKey = false
        )
        assertFalse(missingReleaseSiteKey.available)
        assertTrue(missingReleaseSiteKey.missingAppCheckSiteKey)
        assertTrue(missingReleaseSiteKey.reasonBangla.contains("App Check"))

        val readyDebug = evaluateBuiltInAiAvailability(
            hasValidFirebaseConfig = true,
            isDebugBuild = true,
            hasRecaptchaSiteKey = false
        )
        assertTrue(readyDebug.available)

        val readyRelease = evaluateBuiltInAiAvailability(
            hasValidFirebaseConfig = true,
            isDebugBuild = false,
            hasRecaptchaSiteKey = true
        )
        assertTrue(readyRelease.available)
    }
}
