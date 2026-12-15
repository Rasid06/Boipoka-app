package com.example.data.ai

/**
 * What the AI call is for. Each task has its own preferred model chain.
 *
 * - [SUMMARY]     Full Book Summary Engine. Best quality model first (Claude Sonnet 5.5 on OpenRouter).
 * - [TRANSLATION] Page / passage translation. Gemini 4 Hydrogen first, Gemini 3.8 Flash as backup.
 * - [PDF_CONVERT] Bangla PDF converter (book-grade translation). Gemini 4 Hydrogen first.
 * - [GENERAL]     Everything else (lookup, quiz, ask-your-book, recap...). Fast model first.
 */
enum class AiTask { SUMMARY, TRANSLATION, PDF_CONVERT, GENERAL }

enum class AiRouteProvider { GOOGLE_GEMINI_DIRECT, OPENROUTER }

/** One concrete (provider, model) attempt. */
data class AiRoute(
    val provider: AiRouteProvider,
    val modelId: String
) {
    val label: String
        get() = when (provider) {
            AiRouteProvider.GOOGLE_GEMINI_DIRECT -> "Gemini API • $modelId"
            AiRouteProvider.OPENROUTER -> "OpenRouter • $modelId"
        }
}

/**
 * Decides, per task, which models to try and in which order, based only on which keys the user saved.
 *
 * Key combinations:
 * - OpenRouter key only  -> Summary: Sonnet 5.5. Translation / PDF: google/gemini-4-hydrogen -> google/gemini-3.8-flash.
 * - Google key only      -> Summary / Translation / PDF: gemini-4-hydrogen -> gemini-3.8-flash -> gemini-3.5-flash-lite.
 * - Both keys (combined) -> best model of each task first; if it fails (quota, 404, 5xx, timeout) the chain moves
 *                           on to the next model AND to the other provider, so one bad model/key never stops a job.
 * - No key               -> empty plan; the caller uses the built-in Firebase AI chain.
 *
 * The plan has no duplicates and is never longer than [MAX_ROUTES].
 */
object AiTaskRouter {

    const val MAX_ROUTES = 6

    /** OpenRouter slugs (same Gemini models, OpenRouter-prefixed). */
    const val OR_GEMINI_HYDROGEN = "google/gemini-4-hydrogen"
    const val OR_GEMINI_FLASH = "google/gemini-3.8-flash"
    const val OR_GEMINI_LITE = "google/gemini-3.5-flash-lite"

    /** Best summary model. Slug verified on OpenRouter: https://openrouter.ai/anthropic/claude-sonnet-5.5 */
    const val OR_CLAUDE_SONNET_55 = "anthropic/claude-sonnet-5.5"

    /**
     * @param preferredSummarySlug exact OpenRouter slug picked in Summary Engine settings / per-run override.
     *   Used only for [AiTask.SUMMARY] and only when an OpenRouter key exists. Null/blank = Sonnet 5.5.
     * @param preferFast for [AiTask.SUMMARY] Pass 1 style calls that should hit the fast Gemini model first
     *   when no OpenRouter key is available.
     */
    fun plan(
        task: AiTask,
        hasGeminiKey: Boolean,
        hasOpenRouterKey: Boolean,
        preferredSummarySlug: String? = null,
        preferFast: Boolean = false
    ): List<AiRoute> {
        if (!hasGeminiKey && !hasOpenRouterKey) return emptyList()

        val out = LinkedHashSet<AiRoute>()
        fun gem(id: String) {
            if (hasGeminiKey) out.add(AiRoute(AiRouteProvider.GOOGLE_GEMINI_DIRECT, id))
        }
        fun or(id: String) {
            if (hasOpenRouterKey) out.add(AiRoute(AiRouteProvider.OPENROUTER, id))
        }

        when (task) {
            AiTask.SUMMARY -> {
                val picked = preferredSummarySlug?.trim().orEmpty().ifBlank { OR_CLAUDE_SONNET_55 }
                // 1) The best model the user's OpenRouter key can reach.
                or(picked)
                // 2) Same-quality Gemini via the user's own Google key (free quota, no OpenRouter credit).
                if (preferFast) {
                    gem(AiModelConstants.MODEL_GEMINI_FLASH)
                    gem(AiModelConstants.MODEL_GEMINI_STANDARD)
                } else {
                    gem(AiModelConstants.MODEL_GEMINI_STANDARD)
                    gem(AiModelConstants.MODEL_GEMINI_FLASH)
                }
                // 3) Gemini through OpenRouter if the Google key is missing / exhausted.
                or(OR_GEMINI_HYDROGEN)
                or(OR_GEMINI_FLASH)
                gem(AiModelConstants.MODEL_GEMINI_LITE)
            }

            AiTask.TRANSLATION, AiTask.PDF_CONVERT -> {
                // Google key first: free quota, lowest latency. OpenRouter is the safety net.
                gem(AiModelConstants.MODEL_GEMINI_STANDARD)
                gem(AiModelConstants.MODEL_GEMINI_FLASH)
                or(OR_GEMINI_HYDROGEN)
                or(OR_GEMINI_FLASH)
                gem(AiModelConstants.MODEL_GEMINI_LITE)
                or(OR_GEMINI_LITE)
            }

            AiTask.GENERAL -> {
                gem(AiModelConstants.MODEL_GEMINI_FLASH)
                gem(AiModelConstants.MODEL_GEMINI_STANDARD)
                or(OR_GEMINI_FLASH)
                or(OR_GEMINI_HYDROGEN)
                gem(AiModelConstants.MODEL_GEMINI_LITE)
                or(OR_GEMINI_LITE)
            }
        }
        return out.take(MAX_ROUTES)
    }

    /**
     * True when the failure means "this model/provider will not work right now" so the next route should be
     * tried immediately (bad key, no credit, model removed, quota, overload, timeout, payload too large for this
     * model's context). Local problems (cancellation, parse errors) are not worth rerouting.
     */
    fun shouldTryNextRoute(httpStatus: Int?, message: String?): Boolean {
        if (httpStatus != null) {
            return httpStatus in listOf(400, 401, 402, 403, 404, 408, 409, 413, 422, 429) || httpStatus >= 500
        }
        val m = (message ?: "").lowercase()
        return m.contains("quota") || m.contains("429") || m.contains("timeout") ||
            m.contains("timed out") || m.contains("not found") || m.contains("unavailable") ||
            m.contains("overloaded") || m.contains("empty response") || m.contains("api key") ||
            m.contains("eof") || m.contains("connection") || m.contains("resource_exhausted")
    }
}
