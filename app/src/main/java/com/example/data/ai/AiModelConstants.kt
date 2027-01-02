package com.example.data.ai

/**
 * Centralized AI model identifiers and fallback chains for BoiPoka Studio.
 * All Firebase AI Logic, BYOK Google Gemini, BYOK OpenRouter, and TTS paths
 * reference these constants instead of hardcoding model strings.
 */
object AiModelConstants {
    // ---- 100% Free-Tier model set (see SmartTaskRouter) -------------------------------------------------
    /** Firebase Built-in AI primary model (free, stable refresh of gemini-4-hydrogen). NOT usable on a user's Google AI Studio key. */
    const val FIREBASE_HELIUM = "gemini-helium"

    /** Firebase Built-in AI fallback model (free). NOT usable on a user's Google AI Studio key: 0 free-tier quota there. */
    const val FIREBASE_HYDROGEN_4 = "gemini-4-hydrogen"

    /** Built-in Firebase-only models that must never be sent to a user's Google AI Studio BYOK free-tier key. */
    val FIREBASE_ONLY_BUILT_IN_MODELS: Set<String> = setOf(
        FIREBASE_HELIUM,
        FIREBASE_HYDROGEN_4
    )

    fun isFirebaseOnlyBuiltInModel(modelId: String): Boolean =
        modelId.trim().substringAfterLast('/').lowercase() in FIREBASE_ONLY_BUILT_IN_MODELS

    /** Google AI Studio BYOK free-tier primary model. */
    const val BYOK_FREE_FLASH = "gemini-3.8-flash"

    /** Google AI Studio BYOK free-tier secondary model. */
    const val BYOK_FREE_FLASH_LITE = "gemini-3.5-flash-lite"

    // Legacy aliases kept so existing call sites / tests keep compiling. Always prefer the names above.
    const val MODEL_GEMINI_STANDARD = FIREBASE_HELIUM
    const val MODEL_GEMINI_FLASH = BYOK_FREE_FLASH
    const val MODEL_GEMINI_LITE = BYOK_FREE_FLASH_LITE

    // Supported Gemini neural TTS models
    const val MODEL_GEMINI_TTS = "gemini-3.8-flash-tts"
    const val MODEL_GEMINI_TTS_LITE = "gemini-3.8-flash-lite-tts"
    const val MODEL_GEMINI_TTS_PREVIEW_FALLBACK = "gemini-3.1-flash-tts-preview"

    // Default BYOK models
    const val DEFAULT_GEMINI_BYOK_MODEL = MODEL_GEMINI_FLASH
    const val DEFAULT_OPENROUTER_BYOK_MODEL = "openrouter/free"
    const val MODEL_OPENROUTER_DEEPSEEK_FREE = "deepseek/deepseek-chat-v3-0324:free"
    const val MODEL_OPENROUTER_LLAMA_FREE = "meta-llama/llama-3.3-70b-instruct:free"

    // Ordered fallback chain used INSIDE Firebase Built-in AI (helium first, hydrogen immediate fallback).
    val GEMINI_BUILT_IN_FALLBACK_CHAIN: List<String> = listOf(
        FIREBASE_HELIUM,
        FIREBASE_HYDROGEN_4,
        BYOK_FREE_FLASH,
        BYOK_FREE_FLASH_LITE
    )

    /** The only models ever sent to a user's Google AI Studio key (free tier), in priority order. */
    val BYOK_FREE_PIPELINE_MODELS: List<String> = listOf(
        BYOK_FREE_FLASH,
        BYOK_FREE_FLASH_LITE
    )

    /**
     * Models tried (in order) when the selected BYOK model returns 404 / model-not-found.
     * Deliberately excludes Firebase-only models (gemini-helium, gemini-4-hydrogen): no free-tier quota on AI Studio.
     */
    val GEMINI_BYOK_404_FALLBACK_MODELS: List<String> = BYOK_FREE_PIPELINE_MODELS

    val GEMINI_TTS_FALLBACK_CHAIN: List<String> = listOf(
        MODEL_GEMINI_TTS,
        MODEL_GEMINI_TTS_LITE,
        MODEL_GEMINI_TTS_PREVIEW_FALLBACK
    )
}
