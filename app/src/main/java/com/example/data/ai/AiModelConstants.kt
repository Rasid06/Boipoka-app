package com.example.data.ai

/**
 * Centralized AI model identifiers and fallback chains for BoiPoka Studio.
 * All Firebase AI Logic, BYOK Google Gemini, BYOK OpenRouter, and TTS paths
 * reference these constants instead of hardcoding model strings.
 */
object AiModelConstants {
    // Supported Gemini general-purpose models (Firebase AI Logic & Google Gemini API)
    const val MODEL_GEMINI_STANDARD = "gemini-4-hydrogen"
    const val MODEL_GEMINI_FLASH = "gemini-3.8-flash"
    const val MODEL_GEMINI_LITE = "gemini-3.5-flash-lite"

    // Supported Gemini neural TTS models
    const val MODEL_GEMINI_TTS = "gemini-3.8-flash-tts"
    const val MODEL_GEMINI_TTS_LITE = "gemini-3.8-flash-lite-tts"
    const val MODEL_GEMINI_TTS_PREVIEW_FALLBACK = "gemini-3.1-flash-tts-preview"

    // Default BYOK models
    const val DEFAULT_GEMINI_BYOK_MODEL = MODEL_GEMINI_FLASH
    const val DEFAULT_OPENROUTER_BYOK_MODEL = "openrouter/free"
    const val MODEL_OPENROUTER_DEEPSEEK_FREE = "deepseek/deepseek-chat-v3-0324:free"
    const val MODEL_OPENROUTER_LLAMA_FREE = "meta-llama/llama-3.3-70b-instruct:free"

    // Task-based routing (see AiTaskRouter): best Summary Engine model on OpenRouter
    const val MODEL_OPENROUTER_SONNET_55 = AiTaskRouter.OR_CLAUDE_SONNET_55

    // Ordered fallback chains when a model returns 404 / model-not-found or hits quota/timeout
    val GEMINI_BUILT_IN_FALLBACK_CHAIN: List<String> = listOf(
        MODEL_GEMINI_STANDARD,
        MODEL_GEMINI_FLASH,
        MODEL_GEMINI_LITE
    )

    val GEMINI_BYOK_404_FALLBACK_MODELS: List<String> = listOf(
        MODEL_GEMINI_FLASH,
        MODEL_GEMINI_STANDARD,
        MODEL_GEMINI_LITE
    )

    val GEMINI_TTS_FALLBACK_CHAIN: List<String> = listOf(
        MODEL_GEMINI_TTS,
        MODEL_GEMINI_TTS_LITE,
        MODEL_GEMINI_TTS_PREVIEW_FALLBACK
    )
}
