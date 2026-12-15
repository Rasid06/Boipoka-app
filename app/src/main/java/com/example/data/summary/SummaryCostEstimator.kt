package com.example.data.summary

import java.util.Locale
import kotlin.math.ceil
import kotlin.math.roundToInt

data class SummaryCostEstimate(
    val usd: Double,
    val bdt: Double,
    val minutes: Int,
    val pass1Usd: Double,
    val pass2Usd: Double,
    val inputTokens: Long,
    val outputTokens: Long,
    val sections: Int,
    val targetPages: Int
)

/**
 * Pre-run live cost & time estimator for the Full Book Summary launch dialog (v15.1).
 * Pure Kotlin math (no Android dependencies) so it is trivially unit-testable.
 */
object SummaryCostEstimator {

    // Rough, deliberately conservative token model for a typical printed page.
    internal const val TOKENS_PER_SOURCE_PAGE = 450.0
    internal const val TOKENS_PER_WORD_LATIN = 1.33
    internal const val TOKENS_PER_CJK_CHAR = 0.9
    internal const val NON_LATIN_SCRIPT_FACTOR = 1.4
    internal const val OUTPUT_TAG_OVERHEAD = 1.04

    // Pass 2 per-call prompt shape.
    internal const val STATIC_PREFIX_TOKENS = 2_600.0   // system rules + locked glossary + genre/tone rules
    internal const val DYNAMIC_OVERHEAD_TOKENS = 900.0  // moments, clues, framing around the source slice

    // Pass 1 shape.
    internal const val BEAT_BATCH_PAGES = 10
    internal const val BEAT_PROMPT_OVERHEAD_TOKENS = 600.0
    internal const val BEAT_OUTPUT_TOKENS = 350.0
    internal const val BLUEPRINT_TOKENS_PER_SECTION = 220.0
    internal const val BLUEPRINT_BASE_OUTPUT_TOKENS = 900.0
    internal const val GLOSSARY_CALL_INPUT_TOKENS = 1_200.0
    internal const val GLOSSARY_CALL_OUTPUT_TOKENS = 800.0

    /** Cached prefix tokens are billed at roughly 35% of the normal input price (50%–90% discount band). */
    internal const val CACHED_INPUT_PRICE_FACTOR = 0.35

    // Time model.
    internal const val OUTPUT_TOKENS_PER_SECOND = 60.0
    internal const val CALL_LATENCY_SECONDS = 10.0
    internal const val PASS1_CALL_SECONDS = 8.0
    internal const val BLUEPRINT_SECONDS = 20.0

    private val NON_LATIN_BASES = setOf(
        "bn", "hi", "ar", "fa", "ur", "ta", "te", "ml", "mr", "gu", "kn", "pa", "ne", "si",
        "th", "ru", "uk", "bg", "sr", "el", "he", "yi", "ka", "hy", "am", "my", "km", "lo"
    )

    /** ~1.4x output tokens for Bengali / non-Latin scripts, 1.0x for Latin scripts. */
    fun scriptFactorFor(targetLanguage: String): Double {
        val base = targetLanguage.trim().lowercase().substringBefore('-').substringBefore('_')
        return if (base in NON_LATIN_BASES) NON_LATIN_SCRIPT_FACTOR else 1.0
    }

    fun estimate(
        totalPages: Int,
        depth: SummaryDepthPreset,
        targetLanguage: String,
        pass2Pricing: ModelPricing,
        pass1Pricing: ModelPricing,
        fastPass1: Boolean,
        promptCaching: Boolean,
        bdtPerUsd: Double = SummaryEngineSettings.DEFAULT_BDT_PER_USD,
        pass2Parallelism: Int = 3,
        pass1Parallelism: Int = 3
    ): SummaryCostEstimate {
        val pages = totalPages.coerceAtLeast(1)
        val plan = SummaryLanguageConfig.buildBudgetPlan(pages, targetLanguage, depth)
        val sections = plan.estimatedSections.coerceAtLeast(1)
        val scriptFactor = scriptFactorFor(targetLanguage)

        // ---------- Pass 1 (glossary + beat-sheet extraction + blueprint) ----------
        val effectivePass1Pricing = pass1Pricing // caller already resolved Flash vs selected model
        val batches = ceil(pages / BEAT_BATCH_PAGES.toDouble()).toInt().coerceAtLeast(1)
        val pass1In = pages * TOKENS_PER_SOURCE_PAGE +
            batches * BEAT_PROMPT_OVERHEAD_TOKENS +
            batches * BEAT_OUTPUT_TOKENS + 1_500.0 +        // blueprint call reads the combined beat sheets
            GLOSSARY_CALL_INPUT_TOKENS
        val pass1Out = batches * BEAT_OUTPUT_TOKENS +
            (sections * BLUEPRINT_TOKENS_PER_SECTION + BLUEPRINT_BASE_OUTPUT_TOKENS) +
            GLOSSARY_CALL_OUTPUT_TOKENS
        val pass1Usd = cost(pass1In, pass1Out, effectivePass1Pricing)

        // ---------- Pass 2 (chapter storytelling) ----------
        val tokensPerUnit = if (plan.profile.unitType == SummaryUnitType.CHARACTERS) {
            TOKENS_PER_CJK_CHAR
        } else {
            TOKENS_PER_WORD_LATIN * scriptFactor
        }
        val pass2Out = plan.totalTargetUnits * tokensPerUnit * OUTPUT_TAG_OVERHEAD
        val sourceTokens = pages * TOKENS_PER_SOURCE_PAGE
        val prefixTotal = sections * STATIC_PREFIX_TOKENS
        val dynamicTotal = sections * DYNAMIC_OVERHEAD_TOKENS + sourceTokens

        val pass2InputUsd = if (promptCaching && sections > 1) {
            // Chapter 1 primes the cache at full price; chapters 2..N read the prefix from cache.
            val fullPricePrefix = STATIC_PREFIX_TOKENS
            val cachedPrefix = (sections - 1) * STATIC_PREFIX_TOKENS * CACHED_INPUT_PRICE_FACTOR
            (fullPricePrefix + cachedPrefix + dynamicTotal) / 1_000_000.0 * pass2Pricing.inputPerMillionUsd
        } else {
            (prefixTotal + dynamicTotal) / 1_000_000.0 * pass2Pricing.inputPerMillionUsd
        }
        val pass2OutUsd = pass2Out / 1_000_000.0 * pass2Pricing.outputPerMillionUsd
        val pass2Usd = pass2InputUsd + pass2OutUsd

        val totalUsd = pass1Usd + pass2Usd

        // ---------- Time ----------
        val p1Par = pass1Parallelism.coerceAtLeast(1)
        val p2Par = pass2Parallelism.coerceAtLeast(1)
        val pass1Seconds = ceil(batches / p1Par.toDouble()) * PASS1_CALL_SECONDS + BLUEPRINT_SECONDS
        val perSectionSeconds = CALL_LATENCY_SECONDS + (pass2Out / sections) / OUTPUT_TOKENS_PER_SECOND
        val pass2Seconds = perSectionSeconds + ceil((sections - 1).coerceAtLeast(0) / p2Par.toDouble()) * perSectionSeconds
        val minutes = ceil((pass1Seconds + pass2Seconds) / 60.0).toInt().coerceAtLeast(1)

        return SummaryCostEstimate(
            usd = totalUsd,
            bdt = totalUsd * bdtPerUsd,
            minutes = minutes,
            pass1Usd = pass1Usd,
            pass2Usd = pass2Usd,
            inputTokens = (pass1In + prefixTotal + dynamicTotal).toLong(),
            outputTokens = (pass1Out + pass2Out).toLong(),
            sections = sections,
            targetPages = plan.targetPages
        )
    }

    /** e.g. `Est. Cost: ~$0.48 (≈ ৳58) • Est. Time: ~4 min` */
    fun formatLine(e: SummaryCostEstimate): String {
        val usdText = if (e.usd < 0.01) "<$0.01" else String.format(Locale.US, "$%.2f", e.usd)
        val bdtText = "৳" + e.bdt.roundToInt()
        return "Est. Cost: ~$usdText (≈ $bdtText) • Est. Time: ~${e.minutes} min"
    }

    private fun cost(inTokens: Double, outTokens: Double, p: ModelPricing): Double =
        inTokens / 1_000_000.0 * p.inputPerMillionUsd + outTokens / 1_000_000.0 * p.outputPerMillionUsd
}
