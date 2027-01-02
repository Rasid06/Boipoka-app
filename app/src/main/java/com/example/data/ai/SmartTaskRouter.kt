package com.example.data.ai

import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.TimeoutCancellationException
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.ensureActive

/**
 * What the AI call is for. Each task owns one free-tier priority chain (see [SmartTaskRouter.resolveFreePipeline]).
 *
 * - [SUMMARY]       Full Book Summary Engine. Firebase `gemini-helium` (with `gemini-4-hydrogen` fallback) first, BYOK Flash -> Flash-Lite after.
 * - [TRANSLATION]   Page / passage translation. BYOK Flash -> Flash-Lite first, Firebase helium (+ hydrogen fallback) after.
 * - [PDF_CONVERTER] Bangla PDF converter. Same chain as [TRANSLATION].
 * - [KEY_TEST]      "Test Key" button. BYOK Flash -> Flash-Lite ONLY (helium/hydrogen have 0 free quota on AI Studio).
 * - [GENERAL]       Every other feature (lookup, quiz, ask-your-book, recap...). Same chain as [TRANSLATION].
 */
enum class SmartTask { SUMMARY, TRANSLATION, PDF_CONVERTER, KEY_TEST, GENERAL }

enum class SmartProvider { FIREBASE_BUILT_IN, GOOGLE_AI_STUDIO_BYOK }

/** One concrete (provider, model) attempt. */
data class SmartRoute(
    val provider: SmartProvider,
    val modelId: String
) {
    val label: String
        get() = when (provider) {
            SmartProvider.FIREBASE_BUILT_IN -> "Built-in AI • $modelId"
            SmartProvider.GOOGLE_AI_STUDIO_BYOK -> "Gemini API (BYOK) • $modelId"
        }
}

/** Outcome of [SmartTaskRouter.executeFreeWithFallback]. */
data class FreePipelineResult<T>(
    val value: T,
    /** The route that finally produced [value]. */
    val route: SmartRoute,
    /** 0 = the first route answered; >0 = a fallback answered. */
    val attemptIndex: Int,
    /** Every route that failed before [route] succeeded, with its error. */
    val failures: List<Pair<SmartRoute, Throwable>>
)

/**
 * Centralised, 100% free-tier model router. Only two providers can ever appear in a plan:
 *  1. Firebase Built-in AI (free)                       -> `gemini-helium` (with `gemini-4-hydrogen` fallback inside SDK chain)
 *  2. The user's Google AI Studio key (BYOK, free tier) -> `gemini-3.8-flash` then `gemini-3.5-flash-lite`
 * No OpenRouter route and no paid model can be produced here.
 *
 * Pure Kotlin (no Android types) so the whole policy is unit-testable on the JVM.
 */
object SmartTaskRouter {

    private val FIREBASE_ROUTE = SmartRoute(SmartProvider.FIREBASE_BUILT_IN, AiModelConstants.FIREBASE_HELIUM)

    private val BYOK_ROUTES = listOf(
        SmartRoute(SmartProvider.GOOGLE_AI_STUDIO_BYOK, AiModelConstants.BYOK_FREE_FLASH),
        SmartRoute(SmartProvider.GOOGLE_AI_STUDIO_BYOK, AiModelConstants.BYOK_FREE_FLASH_LITE)
    )

    /**
     * @param hasByokGeminiKey the user saved a Google AI Studio key.
     * @param allowBuiltInFallback the "Smart Auto-Fallback (Built-in AI)" toggle. It only gates the
     *   BYOK -> Firebase hop. Firebase is never removed when it is the PRIMARY route (Summary, or no BYOK key),
     *   because then it is not a fallback.
     * @param firebaseAvailable Firebase AI Logic is initialised / App Check usable on this build.
     */
    fun resolveFreePipeline(
        task: SmartTask,
        hasByokGeminiKey: Boolean,
        allowBuiltInFallback: Boolean = true,
        firebaseAvailable: Boolean = true,
        preferLiteFirst: Boolean = false,
        preferredByokModelId: String? = null,
        preferBuiltInFirst: Boolean = false
    ): List<SmartRoute> {
        val byok = if (!hasByokGeminiKey) {
            emptyList()
        } else {
            val baseModels = if (preferLiteFirst) {
                listOf(AiModelConstants.BYOK_FREE_FLASH_LITE, AiModelConstants.BYOK_FREE_FLASH)
            } else {
                listOf(AiModelConstants.BYOK_FREE_FLASH, AiModelConstants.BYOK_FREE_FLASH_LITE)
            }
            val cleanPreferred = preferredByokModelId
                ?.trim()
                ?.substringAfterLast('/')
                ?.takeIf {
                    it.isNotEmpty() && !AiModelConstants.isFirebaseOnlyBuiltInModel(it)
                }
            val orderedModels = if (cleanPreferred != null &&
                (!preferLiteFirst || !cleanPreferred.equals(AiModelConstants.BYOK_FREE_FLASH, ignoreCase = true))
            ) {
                (listOf(cleanPreferred) + baseModels).distinctBy { it.lowercase() }
            } else {
                baseModels
            }
            orderedModels.map { SmartRoute(SmartProvider.GOOGLE_AI_STUDIO_BYOK, it) }
        }
        return when (task) {
            SmartTask.SUMMARY -> buildList {
                if (firebaseAvailable) add(FIREBASE_ROUTE)
                addAll(byok)
            }

            SmartTask.TRANSLATION, SmartTask.PDF_CONVERTER, SmartTask.GENERAL -> buildList {
                if (preferBuiltInFirst && firebaseAvailable) {
                    add(FIREBASE_ROUTE)
                    addAll(byok)
                } else {
                    addAll(byok)
                    val firebaseIsPrimary = byok.isEmpty()
                    if (firebaseAvailable && (firebaseIsPrimary || allowBuiltInFallback)) add(FIREBASE_ROUTE)
                }
            }

            // Never Firebase and never hydrogen: the key must be validated against a model it can actually use.
            SmartTask.KEY_TEST -> byok
        }
    }

    /**
     * Runs [attempt] on each route in order and returns the first success.
     *
     * Any non-cancellation failure (HTTP 429, quota, 5xx, 404, timeout, network, empty response...) is swallowed
     * and the next route is tried, so one bad model never blocks the user. If a BYOK route fails with an
     * invalid-key error (401/403, or 400 "api key"), the remaining BYOK models are skipped because they share
     * the key. If every route fails the LAST error is rethrown unchanged so callers can still classify it.
     *
     * @param isCoolingDown routes that just hit quota are moved to the back (stable order otherwise).
     */
    suspend fun <T> executeFreeWithFallback(
        pipeline: List<SmartRoute>,
        isCoolingDown: (SmartRoute) -> Boolean = { false },
        onRouteFailed: (SmartRoute, Throwable) -> Unit = { _, _ -> },
        attempt: suspend (SmartRoute) -> T
    ): FreePipelineResult<T> {
        if (pipeline.isEmpty()) {
            throw IllegalStateException(
                "No free-tier AI route is available (no BYOK key and Built-in AI is unavailable)."
            )
        }
        val ordered = pipeline.sortedBy { if (isCoolingDown(it)) 1 else 0 }
        val failures = mutableListOf<Pair<SmartRoute, Throwable>>()
        val skippedProviders = mutableSetOf<SmartProvider>()
        var lastError: Throwable? = null

        for ((index, route) in ordered.withIndex()) {
            if (route.provider in skippedProviders) continue
            try {
                val value = attempt(route)
                return FreePipelineResult(
                    value = value,
                    route = route,
                    attemptIndex = index,
                    failures = failures.toList()
                )
            } catch (e: TimeoutCancellationException) {
                // A per-model timeout is a model failure, not a user cancellation.
                currentCoroutineContext().ensureActive()
                lastError = e
                failures += route to e
                onRouteFailed(route, e)
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                lastError = e
                failures += route to e
                onRouteFailed(route, e)
                if (route.provider == SmartProvider.GOOGLE_AI_STUDIO_BYOK && isInvalidKeyError(e)) {
                    skippedProviders += route.provider
                }
            }
        }
        throw lastError ?: IllegalStateException("AI request failed on all free-tier routes.")
    }

    /** True when the saved Google key itself is rejected (so trying another model on the same key is pointless). */
    fun isInvalidKeyError(t: Throwable): Boolean {
        if (t !is ByokApiException) return false
        if (t.httpStatusCode == 401 || t.httpStatusCode == 403) return true
        return t.httpStatusCode == 400 && (t.message ?: "").lowercase().contains("api key")
    }

    /** True for HTTP 429 / quota / resource-exhausted style failures. */
    fun isRateLimitError(t: Throwable): Boolean {
        if (t is ByokApiException && t.httpStatusCode == 429) return true
        val msg = (t.message ?: "").lowercase()
        return msg.contains("429") || msg.contains("quota") || msg.contains("resource_exhausted") ||
            msg.contains("too many requests") || msg.contains("rate limit") || msg.contains("rate-limit")
    }
}

