package com.example.data.ai

/**
 * Per-call routing options for Full Book Summary requests (v15.1).
 *
 * When supplied AND an OpenRouter key is saved, the call is routed through OpenRouter with the
 * exact [modelSlug] selected in Account → Summary Engine Model (or the per-run quick override).
 *
 * @param cacheStaticPrefix marks the static system prefix (instructions + locked glossary + genre/tone
 *   rules) with `cache_control: { type: "ephemeral" }` so Claude / Gemini on OpenRouter can serve
 *   repeated Pass 2 chapters from the provider's prompt cache.
 * @param fastThinking minimizes hidden reasoning tokens (Fast Summary Mode).
 */
data class SummaryCallOptions(
    val modelSlug: String,
    val cacheStaticPrefix: Boolean = false,
    val fastThinking: Boolean = true
)
