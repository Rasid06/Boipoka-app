package com.example.data.ai

import com.example.data.summary.ModelPricing
import android.util.Base64
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.delay
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.launch
import kotlinx.coroutines.suspendCancellableCoroutine
import kotlinx.coroutines.withContext
import kotlinx.coroutines.withTimeout
import okhttp3.Call
import okhttp3.Callback
import okhttp3.ConnectionPool
import okhttp3.Dispatcher as OkHttpDispatcher
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.RequestBody.Companion.toRequestBody
import okhttp3.Response
import org.json.JSONArray
import org.json.JSONObject
import java.io.BufferedInputStream
import java.io.BufferedReader
import java.io.ByteArrayOutputStream
import java.io.IOException
import java.io.InputStream
import java.io.InputStreamReader
import java.net.SocketTimeoutException
import java.net.URL
import java.util.concurrent.ConcurrentHashMap
import java.util.concurrent.TimeUnit
import java.util.concurrent.atomic.AtomicBoolean
import kotlin.coroutines.resume
import kotlin.coroutines.resumeWithException

data class ByokTestResult(
    val success: Boolean,
    val latencyMs: Long,
    val messageBangla: String
)

class ByokApiException(
    val httpStatusCode: Int,
    val provider: AiProviderMode,
    message: String
) : Exception(message)

/**
 * Lightweight, zero-dependency HTTPS REST client for optional user-supplied BYOK keys
 * (Google Gemini API and OpenRouter API).
 *
 * Security safeguards:
 * - Hardcoded fixed HTTPS endpoints only (no user-controllable base URL / zero SSRF risk).
 * - API keys sent strictly in HTTP headers (`x-goog-api-key` / `Authorization: Bearer`), NEVER in URLs or logs.
 * - Strict model ID sanitization prevents path traversal on the Gemini model path.
 * - Bounded response body reads (512 KB text, 2 MB model catalog, 4 MB neural audio) + explicit timeouts.
 */
object ByokRestClient {

    private const val GEMINI_API_BASE = "https://generativelanguage.googleapis.com/v1beta/models/"
    private const val GEMINI_MODELS_LIST_URL = "https://generativelanguage.googleapis.com/v1beta/models"
    private const val OPENROUTER_API_URL = "https://openrouter.ai/api/v1/chat/completions"
    private const val OPENROUTER_MODELS_LIST_URL = "https://openrouter.ai/api/v1/models"
    private const val CONNECT_TIMEOUT_MS = 10_000
    private const val READ_TIMEOUT_MS = 90_000
    private const val WRITE_TIMEOUT_MS = 20_000
    internal const val DEFAULT_FIRST_TOKEN_TIMEOUT_MS = 11_000L
    internal const val DEFAULT_STREAM_TOTAL_TIMEOUT_MS = 32_000L
    internal const val KEY_TEST_PROBE_TIMEOUT_MS = 8_500L
    private const val SLOW_MODEL_COOLDOWN_MS = 75_000L
    private const val MAX_RESPONSE_BYTES = 512 * 1024
    private const val MAX_MODELS_RESPONSE_BYTES = 2 * 1024 * 1024
    internal const val MAX_AUDIO_RESPONSE_BYTES = 4 * 1024 * 1024
    private val JSON_MEDIA_TYPE = "application/json; charset=utf-8".toMediaType()
    private val modelsRejectingThinkingConfig = ConcurrentHashMap.newKeySet<String>()
    private val slowModelsCooldownUntilMs = ConcurrentHashMap<String, Long>()

    /** Records that [modelId] just timed out or returned 5xx/overload so subsequent calls skip it immediately. */
    internal fun markModelTemporarilySlow(
        modelId: String,
        cooldownMs: Long = SLOW_MODEL_COOLDOWN_MS,
        nowMs: Long = System.currentTimeMillis()
    ) {
        val clean = modelId.trim().substringAfterLast('/').lowercase()
        if (clean.isNotEmpty()) {
            slowModelsCooldownUntilMs[clean] = nowMs + cooldownMs
        }
    }

    internal fun clearModelSlowMark(modelId: String) {
        val clean = modelId.trim().substringAfterLast('/').lowercase()
        if (clean.isNotEmpty()) {
            slowModelsCooldownUntilMs.remove(clean)
        }
    }

    internal fun isModelTemporarilySlow(
        modelId: String,
        nowMs: Long = System.currentTimeMillis()
    ): Boolean {
        val clean = modelId.trim().substringAfterLast('/').lowercase()
        if (clean.isEmpty()) return false
        val until = slowModelsCooldownUntilMs[clean] ?: return false
        if (nowMs >= until) {
            slowModelsCooldownUntilMs.remove(clean)
            return false
        }
        return true
    }

    internal fun clearAllSlowModelMarksForTest() {
        slowModelsCooldownUntilMs.clear()
    }

    private val okHttpClient: OkHttpClient by lazy {
        val dispatcher = OkHttpDispatcher().apply {
            maxRequests = 64
            maxRequestsPerHost = 16
        }
        OkHttpClient.Builder()
            .dispatcher(dispatcher)
            .connectionPool(ConnectionPool(16, 5, TimeUnit.MINUTES))
            .connectTimeout(CONNECT_TIMEOUT_MS.toLong(), TimeUnit.MILLISECONDS)
            .readTimeout(READ_TIMEOUT_MS.toLong(), TimeUnit.MILLISECONDS)
            .writeTimeout(WRITE_TIMEOUT_MS.toLong(), TimeUnit.MILLISECONDS)
            .followRedirects(false)
            .followSslRedirects(false)
            .retryOnConnectionFailure(true)
            .build()
    }

    internal data class GeminiThinkingSpec(
        val level: String? = null,
        val budget: Int? = null
    )

    internal val GEMINI_404_FALLBACK_MODELS = AiModelConstants.GEMINI_BYOK_404_FALLBACK_MODELS

    internal val GEMINI_BYOK_TTS_MODELS = AiModelConstants.GEMINI_TTS_FALLBACK_CHAIN

    suspend fun generateWithGoogleGemini(
        apiKey: String,
        modelId: String,
        systemInstruction: String,
        prompt: String,
        temperature: Float = 0.28f,
        maxOutputTokens: Int = 8192,
        disableThinking: Boolean = false,
        expectJson: Boolean = false,
        imageJpegBase64: String? = null,
        timeoutMs: Long = 0L
    ): String = withContext(Dispatchers.IO) {
        val cleanKey = apiKey.trim()
        require(cleanKey.isNotEmpty()) { "Google Gemini API key is empty." }
        val migrated = ByokProviderStore.migrateRetiredModelId(modelId, AiProviderMode.GOOGLE_GEMINI)
        val primaryModel = ByokProviderStore.sanitizeModelId(migrated, ByokProviderStore.DEFAULT_GEMINI_BYOK_MODEL)
            .substringAfterLast('/')

        val modelsToTry = buildList {
            add(primaryModel)
            GEMINI_404_FALLBACK_MODELS.forEach { fallback ->
                if (!fallback.equals(primaryModel, ignoreCase = true)) {
                    add(fallback)
                }
            }
        }

        val headers = mapOf("x-goog-api-key" to cleanKey)
        var lastException: ByokApiException? = null

        suspend fun postWithOptionalTimeout(endpoint: URL, payloadStr: String): Pair<Int, String> {
            return if (timeoutMs > 0L) {
                try {
                    withTimeout(timeoutMs) {
                        executePostJsonCancellable(endpoint, headers, payloadStr, MAX_RESPONSE_BYTES)
                    }
                } catch (te: kotlinx.coroutines.TimeoutCancellationException) {
                    currentCoroutineContext().ensureActive()
                    throw SocketTimeoutException("Gemini request timed out after ${timeoutMs}ms")
                }
            } else {
                executePostJsonCancellable(endpoint, headers, payloadStr, MAX_RESPONSE_BYTES)
            }
        }

        for ((index, candidateModel) in modelsToTry.withIndex()) {
            currentCoroutineContext().ensureActive()
            val modelLower = candidateModel.lowercase()
            val endpoint = URL("$GEMINI_API_BASE$candidateModel:generateContent")
            val thinkingSpec = if (modelLower in modelsRejectingThinkingConfig) {
                null
            } else {
                resolveGeminiThinkingSpec(candidateModel, disableThinking)
            }
            val includeThinkingInitially = thinkingSpec != null

            var payload = buildGeminiGeneratePayload(
                systemInstruction = systemInstruction,
                prompt = prompt,
                temperature = temperature,
                maxOutputTokens = maxOutputTokens,
                thinkingSpec = thinkingSpec,
                expectJson = expectJson,
                imageJpegBase64 = imageJpegBase64
            )
            var (status, body) = try {
                postWithOptionalTimeout(endpoint, payload.toString())
            } catch (e: SocketTimeoutException) {
                markModelTemporarilySlow(candidateModel)
                throw e
            }

            // If a model rejects thinkingConfig or responseMimeType with HTTP 400 (and not an invalid-key error), retry cleanly.
            val errLower = body.lowercase()
            val isInvalidKeyError = errLower.contains("api_key_invalid") ||
                errLower.contains("api key not valid") ||
                errLower.contains("invalid api key")
            val mentionsThinking = errLower.contains("thinking")
            if (status == 400 && !isInvalidKeyError && (includeThinkingInitially || expectJson)) {
                payload = buildGeminiGeneratePayload(
                    systemInstruction = systemInstruction,
                    prompt = prompt,
                    temperature = temperature,
                    maxOutputTokens = maxOutputTokens,
                    thinkingSpec = null,
                    expectJson = false,
                    imageJpegBase64 = imageJpegBase64
                )
                val retryRes = try {
                    postWithOptionalTimeout(endpoint, payload.toString())
                } catch (e: SocketTimeoutException) {
                    markModelTemporarilySlow(candidateModel)
                    throw e
                }
                status = retryRes.first
                body = retryRes.second
                if (includeThinkingInitially && (mentionsThinking || status in 200..299)) {
                    modelsRejectingThinkingConfig.add(modelLower)
                }
            }

            if (status in 200..299) {
                clearModelSlowMark(candidateModel)
                val text = parseGeminiGenerateContentResponse(body)
                if (text.isBlank()) {
                    throw ByokApiException(
                        httpStatusCode = 200,
                        provider = AiProviderMode.GOOGLE_GEMINI,
                        message = "Gemini API returned an empty response."
                    )
                }
                return@withContext text
            }

            if (status in listOf(408, 500, 502, 503, 504)) {
                markModelTemporarilySlow(candidateModel)
            }

            val detail = extractApiErrorMessage(body)
            val apiError = ByokApiException(
                httpStatusCode = status,
                provider = AiProviderMode.GOOGLE_GEMINI,
                message = formatHttpError(AiProviderMode.GOOGLE_GEMINI, status, detail)
            )
            lastException = apiError

            if (status == 404 && index < modelsToTry.lastIndex) {
                markModelTemporarilySlow(candidateModel)
                continue
            }
            throw apiError
        }

        throw lastException ?: ByokApiException(
            httpStatusCode = 404,
            provider = AiProviderMode.GOOGLE_GEMINI,
            message = formatHttpError(AiProviderMode.GOOGLE_GEMINI, 404, "")
        )
    }

    internal fun generateWithGoogleGeminiInternal(
        apiKey: String,
        modelId: String,
        systemInstruction: String,
        prompt: String,
        temperature: Float = 0.28f,
        maxOutputTokens: Int = 8192,
        disableThinking: Boolean = false,
        expectJson: Boolean = false,
        imageJpegBase64: String? = null,
        postExecutor: (URL, Map<String, String>, String, Int) -> Pair<Int, String>
    ): String {
        val cleanKey = apiKey.trim()
        require(cleanKey.isNotEmpty()) { "Google Gemini API key is empty." }
        val migrated = ByokProviderStore.migrateRetiredModelId(modelId, AiProviderMode.GOOGLE_GEMINI)
        val primaryModel = ByokProviderStore.sanitizeModelId(migrated, ByokProviderStore.DEFAULT_GEMINI_BYOK_MODEL)
            .substringAfterLast('/')

        val modelsToTry = buildList {
            add(primaryModel)
            GEMINI_404_FALLBACK_MODELS.forEach { fallback ->
                if (!fallback.equals(primaryModel, ignoreCase = true)) {
                    add(fallback)
                }
            }
        }

        val headers = mapOf("x-goog-api-key" to cleanKey)
        var lastException: ByokApiException? = null

        for ((index, candidateModel) in modelsToTry.withIndex()) {
            val endpoint = URL("$GEMINI_API_BASE$candidateModel:generateContent")
            val thinkingSpec = resolveGeminiThinkingSpec(candidateModel, disableThinking)
            val includeThinkingInitially = thinkingSpec != null

            var payload = buildGeminiGeneratePayload(
                systemInstruction = systemInstruction,
                prompt = prompt,
                temperature = temperature,
                maxOutputTokens = maxOutputTokens,
                thinkingSpec = thinkingSpec,
                expectJson = expectJson,
                imageJpegBase64 = imageJpegBase64
            )
            var (status, body) = postExecutor(endpoint, headers, payload.toString(), MAX_RESPONSE_BYTES)

            // If a model rejects thinkingConfig or responseMimeType with HTTP 400, retry cleanly without them.
            if (status == 400 && (includeThinkingInitially || expectJson)) {
                payload = buildGeminiGeneratePayload(
                    systemInstruction = systemInstruction,
                    prompt = prompt,
                    temperature = temperature,
                    maxOutputTokens = maxOutputTokens,
                    thinkingSpec = null,
                    expectJson = false,
                    imageJpegBase64 = imageJpegBase64
                )
                val retryRes = postExecutor(endpoint, headers, payload.toString(), MAX_RESPONSE_BYTES)
                status = retryRes.first
                body = retryRes.second
            }

            if (status in 200..299) {
                val text = parseGeminiGenerateContentResponse(body)
                if (text.isBlank()) {
                    throw ByokApiException(
                        httpStatusCode = 200,
                        provider = AiProviderMode.GOOGLE_GEMINI,
                        message = "Gemini API returned an empty response."
                    )
                }
                return text
            }

            val detail = extractApiErrorMessage(body)
            val apiError = ByokApiException(
                httpStatusCode = status,
                provider = AiProviderMode.GOOGLE_GEMINI,
                message = formatHttpError(AiProviderMode.GOOGLE_GEMINI, status, detail)
            )
            lastException = apiError

            // Auto-fallback across active Gemini models ONLY when the selected model is 404 (deprecated/retired)
            if (status == 404 && index < modelsToTry.lastIndex) {
                continue
            }
            throw apiError
        }

        throw lastException ?: ByokApiException(
            httpStatusCode = 404,
            provider = AiProviderMode.GOOGLE_GEMINI,
            message = formatHttpError(AiProviderMode.GOOGLE_GEMINI, 404, "")
        )
    }

    suspend fun streamWithGoogleGemini(
        apiKey: String,
        modelId: String,
        systemInstruction: String,
        prompt: String,
        temperature: Float = 0.28f,
        maxOutputTokens: Int = 8192,
        disableThinking: Boolean = true,
        firstTokenTimeoutMs: Long = DEFAULT_FIRST_TOKEN_TIMEOUT_MS,
        totalTimeoutMs: Long = DEFAULT_STREAM_TOTAL_TIMEOUT_MS,
        onDelta: suspend (String) -> Unit
    ): String = withContext(Dispatchers.IO) {
        val cleanKey = apiKey.trim()
        require(cleanKey.isNotEmpty()) { "Google Gemini API key is empty." }
        val migrated = ByokProviderStore.migrateRetiredModelId(modelId, AiProviderMode.GOOGLE_GEMINI)
        val primaryModel = ByokProviderStore.sanitizeModelId(migrated, ByokProviderStore.DEFAULT_GEMINI_BYOK_MODEL)
            .substringAfterLast('/')

        val modelsToTry = buildList {
            add(primaryModel)
            GEMINI_404_FALLBACK_MODELS.forEach { fallback ->
                if (!fallback.equals(primaryModel, ignoreCase = true)) {
                    add(fallback)
                }
            }
        }

        val headers = mapOf(
            "x-goog-api-key" to cleanKey,
            "Accept" to "text/event-stream"
        )
        var lastException: ByokApiException? = null

        for ((index, candidateModel) in modelsToTry.withIndex()) {
            currentCoroutineContext().ensureActive()
            val modelLower = candidateModel.lowercase()
            val endpoint = URL("$GEMINI_API_BASE$candidateModel:streamGenerateContent?alt=sse")
            val thinkingSpec = if (modelLower in modelsRejectingThinkingConfig) {
                null
            } else {
                resolveGeminiThinkingSpec(candidateModel, disableThinking)
            }
            val includeThinkingInitially = thinkingSpec != null

            var payload = buildGeminiGeneratePayload(
                systemInstruction = systemInstruction,
                prompt = prompt,
                temperature = temperature,
                maxOutputTokens = maxOutputTokens,
                thinkingSpec = thinkingSpec,
                expectJson = false
            )

            var result = try {
                executeSseStreamRequest(
                    url = endpoint,
                    headers = headers,
                    jsonBody = payload.toString(),
                    lineParser = ::parseGeminiSseDataLine,
                    firstTokenTimeoutMs = firstTokenTimeoutMs,
                    totalTimeoutMs = totalTimeoutMs,
                    onDelta = onDelta
                )
            } catch (e: SocketTimeoutException) {
                markModelTemporarilySlow(candidateModel)
                throw e
            }

            // Retry cleanly without thinkingConfig if the model rejects it with HTTP 400 (and not an invalid-key error).
            val streamErrLower = result.errorBody.lowercase()
            val isInvalidKeyStreamError = streamErrLower.contains("api_key_invalid") ||
                streamErrLower.contains("api key not valid") ||
                streamErrLower.contains("invalid api key")
            val streamMentionsThinking = streamErrLower.contains("thinking")
            if (result.statusCode == 400 && !isInvalidKeyStreamError && includeThinkingInitially && result.text.isEmpty()) {
                payload = buildGeminiGeneratePayload(
                    systemInstruction = systemInstruction,
                    prompt = prompt,
                    temperature = temperature,
                    maxOutputTokens = maxOutputTokens,
                    thinkingSpec = null,
                    expectJson = false
                )
                result = try {
                    executeSseStreamRequest(
                        url = endpoint,
                        headers = headers,
                        jsonBody = payload.toString(),
                        lineParser = ::parseGeminiSseDataLine,
                        firstTokenTimeoutMs = firstTokenTimeoutMs,
                        totalTimeoutMs = totalTimeoutMs,
                        onDelta = onDelta
                    )
                } catch (e: SocketTimeoutException) {
                    markModelTemporarilySlow(candidateModel)
                    throw e
                }
                if (streamMentionsThinking || result.statusCode in 200..299) {
                    modelsRejectingThinkingConfig.add(modelLower)
                }
            }

            if (result.statusCode in 200..299) {
                clearModelSlowMark(candidateModel)
                val text = result.text.trim()
                if (text.isBlank()) {
                    throw ByokApiException(
                        httpStatusCode = 200,
                        provider = AiProviderMode.GOOGLE_GEMINI,
                        message = "Gemini API returned an empty streamed response."
                    )
                }
                return@withContext text
            }

            if (result.statusCode in listOf(408, 500, 502, 503, 504)) {
                markModelTemporarilySlow(candidateModel)
            }

            val detail = extractApiErrorMessage(result.errorBody)
            val apiError = ByokApiException(
                httpStatusCode = result.statusCode,
                provider = AiProviderMode.GOOGLE_GEMINI,
                message = formatHttpError(AiProviderMode.GOOGLE_GEMINI, result.statusCode, detail)
            )
            lastException = apiError
            if (result.statusCode == 404 && index < modelsToTry.lastIndex) {
                markModelTemporarilySlow(candidateModel)
                continue
            }
            throw apiError
        }

        throw lastException ?: ByokApiException(
            httpStatusCode = 404,
            provider = AiProviderMode.GOOGLE_GEMINI,
            message = formatHttpError(AiProviderMode.GOOGLE_GEMINI, 404, "")
        )
    }

    internal fun resolveGeminiThinkingSpec(modelId: String, disableThinking: Boolean): GeminiThinkingSpec? {
        if (!disableThinking) return null
        val lower = modelId.lowercase()
        return when {
            lower.contains("2.5") -> GeminiThinkingSpec(budget = 0)
            lower.contains("3.5-flash-lite") || lower.startsWith("gemini-3.8") || lower.startsWith("gemini-4") || lower.startsWith("gemini-helium") ->
                GeminiThinkingSpec(level = "MINIMAL")
            else -> null
        }
    }

    internal fun buildGeminiGeneratePayload(
        systemInstruction: String,
        prompt: String,
        temperature: Float,
        maxOutputTokens: Int,
        thinkingSpec: GeminiThinkingSpec?,
        expectJson: Boolean = false,
        imageJpegBase64: String? = null
    ): JSONObject = JSONObject().apply {
        if (systemInstruction.isNotBlank()) {
            put(
                "systemInstruction",
                JSONObject().put(
                    "parts",
                    JSONArray().put(JSONObject().put("text", systemInstruction))
                )
            )
        }
        val userParts = JSONArray().apply {
            if (!imageJpegBase64.isNullOrBlank()) {
                put(
                    JSONObject().put(
                        "inlineData",
                        JSONObject().apply {
                            put("mimeType", "image/jpeg")
                            put("data", imageJpegBase64)
                        }
                    )
                )
            }
            put(JSONObject().put("text", prompt))
        }
        put(
            "contents",
            JSONArray().put(
                JSONObject().apply {
                    put("role", "user")
                    put("parts", userParts)
                }
            )
        )
        put(
            "generationConfig",
            JSONObject().apply {
                put("temperature", temperature.toDouble())
                put("maxOutputTokens", maxOutputTokens)
                if (expectJson) {
                    put("responseMimeType", "application/json")
                }
                if (thinkingSpec != null) {
                    val thinkingJson = JSONObject()
                    if (thinkingSpec.budget != null) {
                        thinkingJson.put("thinkingBudget", thinkingSpec.budget)
                    } else if (!thinkingSpec.level.isNullOrBlank()) {
                        thinkingJson.put("thinkingLevel", thinkingSpec.level)
                    }
                    if (thinkingJson.length() > 0) {
                        put("thinkingConfig", thinkingJson)
                    }
                }
            }
        )
    }

    suspend fun generateWithOpenRouter(
        apiKey: String,
        modelId: String,
        systemInstruction: String,
        prompt: String,
        temperature: Float = 0.28f,
        maxOutputTokens: Int = 4096,
        expectJson: Boolean = false,
        imageJpegBase64: String? = null,
        cacheSystemPrefix: Boolean = false,
        lowReasoning: Boolean = false
    ): String = withContext(Dispatchers.IO) {
        val cleanKey = apiKey.trim()
        require(cleanKey.isNotEmpty()) { "OpenRouter API key is empty." }
        val migrated = ByokProviderStore.migrateRetiredModelId(modelId, AiProviderMode.OPENROUTER)
        val safeModel = ByokProviderStore.sanitizeModelId(migrated, ByokProviderStore.DEFAULT_OPENROUTER_BYOK_MODEL)

        // If a specific `:free` model slug was retired (404), fall back across reliable free router models automatically.
        val isFreeSlug = safeModel.equals("openrouter/free", ignoreCase = true) || safeModel.endsWith(":free", ignoreCase = true)
        val modelsToTry = if (isFreeSlug) {
            listOf(
                safeModel,
                "openrouter/free",
                AiModelConstants.MODEL_OPENROUTER_DEEPSEEK_FREE,
                AiModelConstants.MODEL_OPENROUTER_LLAMA_FREE
            ).distinctBy { it.lowercase() }
        } else {
            listOf(safeModel)
        }

        var lastError: ByokApiException? = null
        for ((attemptIdx, candidateSlug) in modelsToTry.withIndex()) {
            val payload = buildOpenRouterRequestPayload(
                modelId = candidateSlug,
                systemInstruction = systemInstruction,
                prompt = prompt,
                temperature = temperature,
                maxOutputTokens = maxOutputTokens,
                expectJson = expectJson,
                imageJpegBase64 = imageJpegBase64,
                cacheSystemPrefix = cacheSystemPrefix,
                lowReasoning = lowReasoning
            )

            val (status, body) = executePostJsonCancellable(
                url = URL(OPENROUTER_API_URL),
                headers = mapOf(
                    "Authorization" to "Bearer $cleanKey",
                    "HTTP-Referer" to "https://github.com/boipoka-studio",
                    "X-Title" to "BoiPoka Studio"
                ),
                jsonBody = payload.toString(),
                maxResponseBytes = MAX_RESPONSE_BYTES
            )
            if (status in 200..299) {
                val text = parseOpenRouterChatResponse(body)
                if (text.isBlank()) {
                    throw ByokApiException(
                        httpStatusCode = 200,
                        provider = AiProviderMode.OPENROUTER,
                        message = "OpenRouter returned an empty response."
                    )
                }
                return@withContext text
            }

            val detail = extractApiErrorMessage(body)
            val err = ByokApiException(
                httpStatusCode = status,
                provider = AiProviderMode.OPENROUTER,
                message = formatHttpError(AiProviderMode.OPENROUTER, status, detail)
            )
            lastError = err
            if (status == 404 && attemptIdx < modelsToTry.lastIndex) {
                continue
            }
            throw err
        }
        throw lastError ?: ByokApiException(404, AiProviderMode.OPENROUTER, "OpenRouter model unavailable.")
    }

    suspend fun streamWithOpenRouter(
        apiKey: String,
        modelId: String,
        systemInstruction: String,
        prompt: String,
        temperature: Float = 0.28f,
        maxOutputTokens: Int = 4096,
        cacheSystemPrefix: Boolean = false,
        lowReasoning: Boolean = true,
        onDelta: suspend (String) -> Unit
    ): String = withContext(Dispatchers.IO) {
        val cleanKey = apiKey.trim()
        require(cleanKey.isNotEmpty()) { "OpenRouter API key is empty." }
        val migrated = ByokProviderStore.migrateRetiredModelId(modelId, AiProviderMode.OPENROUTER)
        val safeModel = ByokProviderStore.sanitizeModelId(migrated, ByokProviderStore.DEFAULT_OPENROUTER_BYOK_MODEL)

        val isFreeSlug = safeModel.equals("openrouter/free", ignoreCase = true) || safeModel.endsWith(":free", ignoreCase = true)
        val modelsToTry = if (isFreeSlug) {
            listOf(
                safeModel,
                "openrouter/free",
                AiModelConstants.MODEL_OPENROUTER_DEEPSEEK_FREE,
                AiModelConstants.MODEL_OPENROUTER_LLAMA_FREE
            ).distinctBy { it.lowercase() }
        } else {
            listOf(safeModel)
        }

        val headers = mapOf(
            "Authorization" to "Bearer $cleanKey",
            "HTTP-Referer" to "https://github.com/boipoka-studio",
            "X-Title" to "BoiPoka Studio",
            "Accept" to "text/event-stream"
        )
        var lastError: ByokApiException? = null
        for ((attemptIdx, candidateSlug) in modelsToTry.withIndex()) {
            currentCoroutineContext().ensureActive()
            val payload = buildOpenRouterRequestPayload(
                modelId = candidateSlug,
                systemInstruction = systemInstruction,
                prompt = prompt,
                temperature = temperature,
                maxOutputTokens = maxOutputTokens,
                expectJson = false,
                cacheSystemPrefix = cacheSystemPrefix,
                lowReasoning = lowReasoning,
                stream = true
            )
            val result = executeSseStreamRequest(
                url = URL(OPENROUTER_API_URL),
                headers = headers,
                jsonBody = payload.toString(),
                lineParser = ::parseOpenRouterSseDataLine,
                onDelta = onDelta
            )
            if (result.statusCode in 200..299) {
                val text = result.text.trim()
                if (text.isBlank()) {
                    throw ByokApiException(
                        httpStatusCode = 200,
                        provider = AiProviderMode.OPENROUTER,
                        message = "OpenRouter returned an empty streamed response."
                    )
                }
                return@withContext text
            }
            val detail = extractApiErrorMessage(result.errorBody)
            val err = ByokApiException(
                httpStatusCode = result.statusCode,
                provider = AiProviderMode.OPENROUTER,
                message = formatHttpError(AiProviderMode.OPENROUTER, result.statusCode, detail)
            )
            lastError = err
            if (result.statusCode == 404 && attemptIdx < modelsToTry.lastIndex) {
                continue
            }
            throw err
        }
        throw lastError ?: ByokApiException(404, AiProviderMode.OPENROUTER, "OpenRouter model unavailable.")
    }

    /**
     * Builds the OpenRouter chat-completions request body.
     *
     * - [cacheSystemPrefix]: the system message is sent as a content-block array whose text block carries
     *   `cache_control: { "type": "ephemeral" }` (OpenRouter prompt caching for Claude & Gemini).
     * - [lowReasoning] (Fast Summary Mode): minimizes hidden reasoning tokens with
     *   `reasoning: { effort: "low", exclude: true }`. Anthropic models only think when reasoning is
     *   explicitly requested, so the field is intentionally omitted for Anthropic-prefixed slugs.
     */
    internal fun buildOpenRouterRequestPayload(
        modelId: String,
        systemInstruction: String,
        prompt: String,
        temperature: Float,
        maxOutputTokens: Int,
        expectJson: Boolean = false,
        imageJpegBase64: String? = null,
        cacheSystemPrefix: Boolean = false,
        lowReasoning: Boolean = false,
        stream: Boolean = false
    ): JSONObject {
        val effectiveSystem = if (expectJson) {
            listOf(
                systemInstruction.trim(),
                "STRICT OUTPUT RULE: Return ONLY a single valid JSON object matching the exact requested field names, with no markdown code fences and no extra commentary."
            ).filter { it.isNotBlank() }.joinToString("\n\n")
        } else {
            systemInstruction
        }

        val messages = JSONArray().apply {
            if (effectiveSystem.isNotBlank()) {
                put(
                    JSONObject().apply {
                        put("role", "system")
                        if (cacheSystemPrefix) {
                            put(
                                "content",
                                JSONArray().put(
                                    JSONObject().apply {
                                        put("type", "text")
                                        put("text", effectiveSystem)
                                        put("cache_control", JSONObject().put("type", "ephemeral"))
                                    }
                                )
                            )
                        } else {
                            put("content", effectiveSystem)
                        }
                    }
                )
            }
            put(
                JSONObject().apply {
                    put("role", "user")
                    if (!imageJpegBase64.isNullOrBlank()) {
                        put(
                            "content",
                            JSONArray().apply {
                                put(
                                    JSONObject().apply {
                                        put("type", "image_url")
                                        put(
                                            "image_url",
                                            JSONObject().put("url", "data:image/jpeg;base64,$imageJpegBase64")
                                        )
                                    }
                                )
                                put(
                                    JSONObject().apply {
                                        put("type", "text")
                                        put("text", prompt)
                                    }
                                )
                            }
                        )
                    } else {
                        put("content", prompt)
                    }
                }
            )
        }
        return JSONObject().apply {
            put("model", modelId)
            put("messages", messages)
            put("temperature", temperature.toDouble())
            put("max_tokens", maxOutputTokens)
            if (stream) {
                put("stream", true)
            }
            if (lowReasoning && !modelId.trim().lowercase().startsWith("anthropic/")) {
                put(
                    "reasoning",
                    JSONObject().apply {
                        put("effort", "low")
                        put("exclude", true)
                    }
                )
            }
        }
    }

    /** Parses `GET /api/v1/models` into slug -> USD per 1M tokens (input/output). */
    internal fun parseOpenRouterPricing(body: String): Map<String, ModelPricing> {
        val out = linkedMapOf<String, ModelPricing>()
        val data = JSONObject(body).optJSONArray("data") ?: return out
        for (i in 0 until data.length()) {
            val m = data.optJSONObject(i) ?: continue
            val id = m.optString("id").trim()
            val pricing = m.optJSONObject("pricing") ?: continue
            val prompt = pricing.optString("prompt").toDoubleOrNull() ?: continue
            val completion = pricing.optString("completion").toDoubleOrNull() ?: continue
            if (id.isBlank() || prompt < 0.0 || completion < 0.0) continue
            out[id] = ModelPricing(prompt * 1_000_000.0, completion * 1_000_000.0)
        }
        return out
    }

    /** Live slug + per-token pricing from OpenRouter (public endpoint, no key required). */
    suspend fun fetchOpenRouterModelPricing(): Map<String, ModelPricing> = withContext(Dispatchers.IO) {
        val (status, body) = executeGetJson(
            url = URL(OPENROUTER_MODELS_LIST_URL),
            headers = mapOf(
                "HTTP-Referer" to "https://github.com/boipoka-studio",
                "X-Title" to "BoiPoka Studio"
            ),
            maxResponseBytes = MAX_MODELS_RESPONSE_BYTES
        )
        if (status !in 200..299) {
            throw ByokApiException(
                httpStatusCode = status,
                provider = AiProviderMode.OPENROUTER,
                message = formatHttpError(AiProviderMode.OPENROUTER, status, extractApiErrorMessage(body))
            )
        }
        parseOpenRouterPricing(body)
    }

    /**
     * Fetches currently supported live models directly from Google Gemini or OpenRouter
     * so BYOK presets never go stale when providers retire older models.
     */
    suspend fun fetchAvailableModels(
        mode: AiProviderMode,
        apiKey: String
    ): List<ByokModelPreset> = withContext(Dispatchers.IO) {
        val cleanKey = apiKey.trim()
        when (mode) {
            AiProviderMode.GOOGLE_GEMINI -> {
                if (cleanKey.isEmpty()) {
                    throw ByokApiException(
                        httpStatusCode = 401,
                        provider = AiProviderMode.GOOGLE_GEMINI,
                        message = "লাইভ Gemini মডেল দেখতে আগে একটি বৈধ Gemini API Key লিখুন বা সেভ করুন।"
                    )
                }
                val (status, body) = executeGetJson(
                    url = URL(GEMINI_MODELS_LIST_URL),
                    headers = mapOf("x-goog-api-key" to cleanKey),
                    maxResponseBytes = MAX_MODELS_RESPONSE_BYTES
                )
                if (status !in 200..299) {
                    val detail = extractApiErrorMessage(body)
                    throw ByokApiException(
                        httpStatusCode = status,
                        provider = AiProviderMode.GOOGLE_GEMINI,
                        message = formatHttpError(AiProviderMode.GOOGLE_GEMINI, status, detail)
                    )
                }
                parseGeminiModelsList(body)
            }
            AiProviderMode.OPENROUTER -> {
                val headers = buildMap {
                    if (cleanKey.isNotEmpty()) {
                        put("Authorization", "Bearer $cleanKey")
                    }
                    put("HTTP-Referer", "https://github.com/boipoka-studio")
                    put("X-Title", "BoiPoka Studio")
                }
                val (status, body) = executeGetJson(
                    url = URL(OPENROUTER_MODELS_LIST_URL),
                    headers = headers,
                    maxResponseBytes = MAX_MODELS_RESPONSE_BYTES
                )
                if (status !in 200..299) {
                    val detail = extractApiErrorMessage(body)
                    throw ByokApiException(
                        httpStatusCode = status,
                        provider = AiProviderMode.OPENROUTER,
                        message = formatHttpError(AiProviderMode.OPENROUTER, status, detail)
                    )
                }
                parseOpenRouterAllModelsList(body)
            }
            AiProviderMode.BUILT_IN -> emptyList()
        }
    }

    /**
     * Synthesizes human-grade neural speech via the user's own Google Gemini API key
     * using `responseModalities: ["AUDIO"]` and `speechConfig.voiceConfig.prebuiltVoiceConfig`
     * with a 4 MB response cap so 24 kHz PCM base64 audio payloads are never truncated.
     */
    suspend fun synthesizeSpeechWithGoogleGemini(
        apiKey: String,
        text: String,
        voiceName: String = "Sulafat",
        languageCode: String = "bn-BD",
        styleDirective: String = "",
        preferLiteModel: Boolean = false
    ): SynthesizedSpeechAudio = withContext(Dispatchers.IO) {
        val cleanKey = apiKey.trim()
        require(cleanKey.isNotEmpty()) { "Google Gemini API key is empty." }
        val cleanText = text.trim()
        require(cleanText.isNotEmpty()) { "Speech text is empty." }

        val candidateModels = (if (preferLiteModel) {
            listOf(MODEL_TTS_LITE, MODEL_TTS, MODEL_TTS_PREVIEW_FALLBACK)
        } else {
            listOf(MODEL_TTS, MODEL_TTS_LITE, MODEL_TTS_PREVIEW_FALLBACK)
        }).distinct()

        val headers = mapOf("x-goog-api-key" to cleanKey)
        val startMs = System.currentTimeMillis()
        var lastError: Exception = ByokApiException(
            httpStatusCode = 500,
            provider = AiProviderMode.GOOGLE_GEMINI,
            message = "Gemini BYOK TTS failed to synthesize audio."
        )

        for (modelName in candidateModels) {
            currentCoroutineContext().ensureActive()
            val endpoint = URL("$GEMINI_API_BASE$modelName:generateContent")
            val payload = buildGeminiTtsPayload(modelName, cleanText, voiceName, languageCode, styleDirective)
            val (status, body) = executePostJson(endpoint, headers, payload.toString(), MAX_AUDIO_RESPONSE_BYTES)
            val resolved = handleGeminiTtsResponse(modelName, status, body, startMs)
            if (resolved.first != null) return@withContext resolved.first!!
            val err = resolved.second!!
            lastError = err
            if (status in listOf(401, 403)) throw err
            if (status == 429 && modelName == candidateModels.last()) throw err
        }
        throw lastError
    }

    private fun buildGeminiTtsPayload(
        modelName: String,
        cleanText: String,
        voiceName: String,
        languageCode: String,
        styleDirective: String
    ): JSONObject {
        val userPart = JSONObject().apply {
            put("text", cleanText)
            if (styleDirective.isNotBlank() && modelName != MODEL_TTS_PREVIEW_FALLBACK) {
                put("speechMetadata", JSONObject().put("style", styleDirective))
            }
        }
        val speechConfigObj = JSONObject().apply {
            if (languageCode.isNotBlank() && modelName != MODEL_TTS_PREVIEW_FALLBACK) {
                put("languageCode", languageCode)
            }
            put(
                "voiceConfig",
                JSONObject().put(
                    "prebuiltVoiceConfig",
                    JSONObject().put("voiceName", voiceName)
                )
            )
        }
        return JSONObject().apply {
            put(
                "contents",
                JSONArray().put(
                    JSONObject().apply {
                        put("role", "user")
                        put("parts", JSONArray().put(userPart))
                    }
                )
            )
            put(
                "generationConfig",
                JSONObject().apply {
                    put("responseModalities", JSONArray().put("AUDIO"))
                    put("speechConfig", speechConfigObj)
                }
            )
        }
    }

    private fun handleGeminiTtsResponse(
        modelName: String,
        status: Int,
        body: String,
        startMs: Long
    ): Pair<SynthesizedSpeechAudio?, ByokApiException?> {
        if (status in 200..299) {
            val parsed = parseGeminiAudioResponse(body)
            if (parsed != null && parsed.first.isNotEmpty()) {
                val elapsed = (System.currentTimeMillis() - startMs).coerceAtLeast(1L)
                return SynthesizedSpeechAudio(
                    bytes = parsed.first,
                    mimeType = parsed.second,
                    latencyMs = elapsed,
                    usedByok = true
                ) to null
            }
            return null to ByokApiException(
                httpStatusCode = 200,
                provider = AiProviderMode.GOOGLE_GEMINI,
                message = "$modelName returned no audio inlineData."
            )
        }
        val detail = extractApiErrorMessage(body)
        return null to ByokApiException(
            httpStatusCode = status,
            provider = AiProviderMode.GOOGLE_GEMINI,
            message = formatHttpError(AiProviderMode.GOOGLE_GEMINI, status, detail)
        )
    }

    internal fun synthesizeSpeechWithGoogleGeminiInternal(
        apiKey: String,
        text: String,
        voiceName: String = "Sulafat",
        languageCode: String = "bn-BD",
        styleDirective: String = "",
        preferLiteModel: Boolean = false,
        postExecutor: (URL, Map<String, String>, String, Int) -> Pair<Int, String>
    ): SynthesizedSpeechAudio {
        val cleanKey = apiKey.trim()
        require(cleanKey.isNotEmpty()) { "Google Gemini API key is empty." }
        val cleanText = text.trim()
        require(cleanText.isNotEmpty()) { "Speech text is empty." }

        val candidateModels = (if (preferLiteModel) {
            listOf(MODEL_TTS_LITE, MODEL_TTS, MODEL_TTS_PREVIEW_FALLBACK)
        } else {
            listOf(MODEL_TTS, MODEL_TTS_LITE, MODEL_TTS_PREVIEW_FALLBACK)
        }).distinct()

        val headers = mapOf("x-goog-api-key" to cleanKey)
        val startMs = System.currentTimeMillis()
        var lastError: Exception = ByokApiException(
            httpStatusCode = 500,
            provider = AiProviderMode.GOOGLE_GEMINI,
            message = "Gemini BYOK TTS failed to synthesize audio."
        )

        for (modelName in candidateModels) {
            val endpoint = URL("$GEMINI_API_BASE$modelName:generateContent")
            val payload = buildGeminiTtsPayload(modelName, cleanText, voiceName, languageCode, styleDirective)
            val (status, body) = postExecutor(endpoint, headers, payload.toString(), MAX_AUDIO_RESPONSE_BYTES)
            val resolved = handleGeminiTtsResponse(modelName, status, body, startMs)
            if (resolved.first != null) return resolved.first!!
            val apiError = resolved.second!!
            lastError = apiError
            // Invalid key / forbidden: abort immediately without trying other TTS models
            if (status == 401 || status == 403) {
                throw apiError
            }
        }

        throw lastError
    }

    suspend fun testConnection(
        mode: AiProviderMode,
        apiKey: String,
        modelId: String
    ): ByokTestResult {
        val trimmed = apiKey.trim()
        if (trimmed.isEmpty()) {
            return ByokTestResult(
                success = false,
                latencyMs = 0L,
                messageBangla = "আগে একটি বৈধ API Key লিখুন।"
            )
        }
        if (mode == AiProviderMode.GOOGLE_GEMINI) {
            // Fast 8.5s per-model probe so a congested primary model fails over to Flash-Lite in <9s instead of 38s!
            return testGoogleKeyOnFreeModels { testModel ->
                generateWithGoogleGemini(
                    apiKey = trimmed,
                    modelId = testModel,
                    systemInstruction = "Reply concisely.",
                    prompt = "Reply with only: OK",
                    temperature = 0f,
                    maxOutputTokens = 64,
                    disableThinking = true,
                    timeoutMs = KEY_TEST_PROBE_TIMEOUT_MS
                )
            }
        }
        val start = System.currentTimeMillis()
        return try {
            val reply = when (mode) {
                AiProviderMode.GOOGLE_GEMINI -> error("Handled above")
                AiProviderMode.OPENROUTER -> generateWithOpenRouter(
                    apiKey = trimmed,
                    modelId = modelId,
                    systemInstruction = "Reply concisely.",
                    prompt = "Reply with only: OK",
                    temperature = 0f,
                    maxOutputTokens = 128
                )
                AiProviderMode.BUILT_IN -> "OK"
            }
            val elapsed = (System.currentTimeMillis() - start).coerceAtLeast(1L)
            ByokTestResult(
                success = reply.isNotBlank(),
                latencyMs = elapsed,
                messageBangla = "✓ সংযোগ সফল! (${elapsed}ms • মডেল কাজ করছে)"
            )
        } catch (e: Exception) {
            val elapsed = (System.currentTimeMillis() - start).coerceAtLeast(1L)
            ByokTestResult(
                success = false,
                latencyMs = elapsed,
                messageBangla = "✗ ${e.message ?: "সংযোগ ব্যর্থ হয়েছে। কী ও ইন্টারনেট যাচাই করুন।"}"
            )
        }
    }

    /**
     * Validates a Google AI Studio key on the free-tier models only (`gemini-3.8-flash`, then
     * `gemini-3.5-flash-lite`) via [SmartTaskRouter]'s KEY_TEST pipeline. [generate] performs one tiny call
     * for the given model id and returns the reply text. The first working model makes the test succeed.
     */
    internal suspend fun testGoogleKeyOnFreeModels(generate: suspend (modelId: String) -> String): ByokTestResult {
        val start = System.currentTimeMillis()
        val pipeline = SmartTaskRouter.resolveFreePipeline(
            task = SmartTask.KEY_TEST,
            hasByokGeminiKey = true,
            allowBuiltInFallback = false,
            firebaseAvailable = false
        )
        return try {
            val result = SmartTaskRouter.executeFreeWithFallback(
                pipeline = pipeline,
                onRouteFailed = { route, err ->
                    if (DualApiOrchestrator.isModelTimeoutOrServerOverload(err)) {
                        markModelTemporarilySlow(route.modelId)
                    }
                }
            ) { route ->
                val reply = generate(route.modelId)
                if (reply.isBlank()) throw IllegalStateException("Empty response from ${route.modelId}")
                clearModelSlowMark(route.modelId)
                reply
            }
            val elapsed = (System.currentTimeMillis() - start).coerceAtLeast(1L)
            val usedLite = result.route.modelId == AiModelConstants.BYOK_FREE_FLASH_LITE
            ByokTestResult(
                success = true,
                latencyMs = elapsed,
                messageBangla = if (usedLite) {
                    "✓ কী সঠিক! ${AiModelConstants.BYOK_FREE_FLASH_LITE} (ফ্রি টিয়ার) কাজ করছে (${elapsed}ms)। " +
                        "${AiModelConstants.BYOK_FREE_FLASH} এখন ব্যস্ত থাকলেও স্বয়ংক্রিয় ফলব্যাক চলবে।"
                } else {
                    "✓ কী সঠিক! ${AiModelConstants.BYOK_FREE_FLASH} (ফ্রি টিয়ার) কাজ করছে (${elapsed}ms)।"
                }
            )
        } catch (e: Exception) {
            val elapsed = (System.currentTimeMillis() - start).coerceAtLeast(1L)
            val msg = if (SmartTaskRouter.isRateLimitError(e)) {
                "✗ কী সঠিক, কিন্তু ফ্রি টিয়ারের রিকোয়েস্ট লিমিট এখন শেষ (HTTP 429)। কিছুক্ষণ পর আবার চেষ্টা করুন—" +
                    "অ্যাপ অটোমেটিক Built-in AI-তে ফলব্যাক করবে।"
            } else {
                "✗ ${e.message ?: "সংযোগ ব্যর্থ হয়েছে। কী ও ইন্টারনেট যাচাই করুন।"}"
            }
            ByokTestResult(success = false, latencyMs = elapsed, messageBangla = msg)
        }
    }

    private data class SseStreamResult(
        val statusCode: Int,
        val text: String,
        val errorBody: String = ""
    )

    private suspend fun awaitOkHttpResponse(call: Call): Response = suspendCancellableCoroutine { cont ->
        cont.invokeOnCancellation {
            call.cancel()
        }
        call.enqueue(object : Callback {
            override fun onFailure(call: Call, e: IOException) {
                if (cont.isActive) {
                    cont.resumeWithException(e)
                }
            }

            override fun onResponse(call: Call, response: Response) {
                if (cont.isActive) {
                    cont.resume(response)
                } else {
                    response.close()
                }
            }
        })
    }

    private suspend fun executeSseStreamRequest(
        url: URL,
        headers: Map<String, String>,
        jsonBody: String,
        lineParser: (String) -> String?,
        firstTokenTimeoutMs: Long = DEFAULT_FIRST_TOKEN_TIMEOUT_MS,
        totalTimeoutMs: Long = DEFAULT_STREAM_TOTAL_TIMEOUT_MS,
        onDelta: suspend (String) -> Unit
    ): SseStreamResult = coroutineScope {
        val reqBuilder = Request.Builder()
            .url(url)
            .header("Accept", "text/event-stream")
            .post(jsonBody.toRequestBody(JSON_MEDIA_TYPE))
        headers.forEach { (k, v) -> reqBuilder.header(k, v) }

        val call = okHttpClient.newCall(reqBuilder.build())
        val firstTokenReceived = AtomicBoolean(false)
        val timedOutFirstToken = AtomicBoolean(false)
        val timedOutTotal = AtomicBoolean(false)

        val firstTokenWatchdog = if (firstTokenTimeoutMs > 0L) {
            launch {
                delay(firstTokenTimeoutMs)
                if (!firstTokenReceived.get()) {
                    timedOutFirstToken.set(true)
                    call.cancel()
                }
            }
        } else null

        val totalWatchdog = if (totalTimeoutMs > 0L) {
            launch {
                delay(totalTimeoutMs)
                timedOutTotal.set(true)
                call.cancel()
            }
        } else null

        val cancelHandle = currentCoroutineContext()[Job]?.invokeOnCompletion { cause ->
            if (cause is CancellationException) {
                call.cancel()
            }
        }
        try {
            awaitOkHttpResponse(call).use { response ->
                val status = response.code
                val body = response.body
                if (status !in 200..299 || body == null) {
                    firstTokenWatchdog?.cancel()
                    val errText = body?.byteStream()?.let { readBoundedUtf8(it, MAX_RESPONSE_BYTES) }.orEmpty()
                    return@coroutineScope SseStreamResult(statusCode = status, text = "", errorBody = errText)
                }
                val acc = StringBuilder()
                var totalCharsRead = 0
                BufferedReader(InputStreamReader(body.byteStream(), Charsets.UTF_8)).use { reader ->
                    while (true) {
                        currentCoroutineContext().ensureActive()
                        val line = reader.readLine() ?: break
                        totalCharsRead += line.length + 1
                        if (totalCharsRead > MAX_RESPONSE_BYTES * 2) {
                            return@coroutineScope SseStreamResult(
                                statusCode = 502,
                                text = "",
                                errorBody = "SSE stream exceeded safety size limit."
                            )
                        }
                        val trimmed = line.trim()
                        if (trimmed.isEmpty() || !trimmed.startsWith("data:")) continue
                        val payload = trimmed.removePrefix("data:").trim()
                        if (payload == "[DONE]") break
                        if (payload.startsWith("{") && payload.contains("\"error\"")) {
                            val hasTopLevelError = runCatching {
                                val obj = JSONObject(payload)
                                obj.has("error") && !obj.isNull("error")
                            }.getOrDefault(false)
                            if (hasTopLevelError) {
                                firstTokenWatchdog?.cancel()
                                return@coroutineScope SseStreamResult(
                                    statusCode = 502,
                                    text = "",
                                    errorBody = payload
                                )
                            }
                        }
                        val delta = lineParser(trimmed)
                        if (!delta.isNullOrEmpty()) {
                            if (firstTokenReceived.compareAndSet(false, true)) {
                                firstTokenWatchdog?.cancel()
                            }
                            if (acc.length + delta.length > MAX_RESPONSE_BYTES) {
                                return@coroutineScope SseStreamResult(
                                    statusCode = 502,
                                    text = "",
                                    errorBody = "SSE accumulated response exceeded safety limit."
                                )
                            }
                            acc.append(delta)
                            onDelta(delta)
                        }
                    }
                }
                return@coroutineScope SseStreamResult(statusCode = status, text = acc.toString())
            }
        } catch (e: IOException) {
            currentCoroutineContext().ensureActive()
            when {
                timedOutFirstToken.get() ->
                    throw SocketTimeoutException("SSE stream timed out waiting for first token (${firstTokenTimeoutMs}ms)")
                timedOutTotal.get() ->
                    throw SocketTimeoutException("SSE stream exceeded total deadline (${totalTimeoutMs}ms)")
                else -> throw e
            }
        } finally {
            firstTokenWatchdog?.cancel()
            totalWatchdog?.cancel()
            cancelHandle?.dispose()
        }
    }

    private suspend fun executePostJsonCancellable(
        url: URL,
        headers: Map<String, String>,
        jsonBody: String,
        maxResponseBytes: Int = MAX_RESPONSE_BYTES
    ): Pair<Int, String> = suspendCancellableCoroutine { cont ->
        val reqBuilder = Request.Builder()
            .url(url)
            .header("Accept", "application/json")
            .post(jsonBody.toRequestBody(JSON_MEDIA_TYPE))
        headers.forEach { (k, v) -> reqBuilder.header(k, v) }

        val call = okHttpClient.newCall(reqBuilder.build())
        cont.invokeOnCancellation {
            call.cancel()
        }
        call.enqueue(object : Callback {
            override fun onFailure(call: Call, e: IOException) {
                if (cont.isActive) {
                    cont.resumeWithException(e)
                }
            }

            override fun onResponse(call: Call, response: Response) {
                try {
                    response.use { res ->
                        val status = res.code
                        val text = res.body?.byteStream()?.let { readBoundedUtf8(it, maxResponseBytes) }.orEmpty()
                        if (cont.isActive) {
                            cont.resume(status to text)
                        }
                    }
                } catch (t: Throwable) {
                    if (cont.isActive) {
                        cont.resumeWithException(t)
                    }
                }
            }
        })
    }

    private suspend fun executeGetJson(
        url: URL,
        headers: Map<String, String>,
        maxResponseBytes: Int = MAX_RESPONSE_BYTES
    ): Pair<Int, String> = suspendCancellableCoroutine { cont ->
        val reqBuilder = Request.Builder()
            .url(url)
            .header("Accept", "application/json")
            .get()
        headers.forEach { (k, v) -> reqBuilder.header(k, v) }
        val call = okHttpClient.newCall(reqBuilder.build())
        cont.invokeOnCancellation {
            call.cancel()
        }
        call.enqueue(object : Callback {
            override fun onFailure(call: Call, e: IOException) {
                if (cont.isActive) {
                    cont.resumeWithException(e)
                }
            }

            override fun onResponse(call: Call, response: Response) {
                try {
                    response.use { res ->
                        val status = res.code
                        val text = res.body?.byteStream()?.let { readBoundedUtf8(it, maxResponseBytes) }.orEmpty()
                        if (cont.isActive) {
                            cont.resume(status to text)
                        }
                    }
                } catch (t: Throwable) {
                    if (cont.isActive) {
                        cont.resumeWithException(t)
                    }
                }
            }
        })
    }

    private suspend fun executePostJson(
        url: URL,
        headers: Map<String, String>,
        jsonBody: String,
        maxResponseBytes: Int = MAX_RESPONSE_BYTES
    ): Pair<Int, String> = executePostJsonCancellable(url, headers, jsonBody, maxResponseBytes)

    private fun readBoundedUtf8(stream: InputStream, maxBytes: Int): String {
        BufferedInputStream(stream).use { input ->
            val out = ByteArrayOutputStream()
            val buf = ByteArray(8192)
            var remaining = maxBytes
            while (remaining > 0) {
                val read = input.read(buf, 0, minOf(buf.size, remaining))
                if (read <= 0) break
                out.write(buf, 0, read)
                remaining -= read
            }
            return out.toString(Charsets.UTF_8.name())
        }
    }

    internal fun parseGeminiModelsList(jsonStr: String): List<ByokModelPreset> {
        if (jsonStr.isBlank()) return emptyList()
        return runCatching {
            val root = JSONObject(jsonStr)
            val arr = root.optJSONArray("models") ?: return@runCatching emptyList()
            val parsed = mutableListOf<ByokModelPreset>()
            val seen = mutableSetOf<String>()

            for (i in 0 until arr.length()) {
                val obj = arr.optJSONObject(i) ?: continue
                val methods = obj.optJSONArray("supportedGenerationMethods") ?: continue
                var supportsGenerateContent = false
                for (m in 0 until methods.length()) {
                    if (methods.optString(m).equals("generateContent", ignoreCase = true)) {
                        supportsGenerateContent = true
                        break
                    }
                }
                if (!supportsGenerateContent) continue

                val rawName = obj.optString("name", "").trim()
                val cleanId = rawName.removePrefix("models/").trim()
                val safeId = ByokProviderStore.sanitizeModelId(cleanId, "")
                if (safeId.isEmpty()) continue

                val lower = safeId.lowercase()
                if (!lower.startsWith("gemini")) continue
                // Firebase-only models (helium/hydrogen) have 0 AI Studio free-tier quota (served free via Firebase Built-in AI only).
                if (AiModelConstants.isFirebaseOnlyBuiltInModel(lower)) continue
                val excluded = lower.contains("embedding") ||
                    lower.contains("imagen") ||
                    lower.contains("aqa") ||
                    lower.contains("tts") ||
                    lower.contains("image") ||
                    lower.contains("veo") ||
                    lower.contains("lyria") ||
                    lower.contains("audio") ||
                    lower.contains("robotics") ||
                    lower.contains("computer-use")
                if (excluded) continue
                if (!seen.add(lower)) continue

                val displayName = obj.optString("displayName", "").trim().ifBlank {
                    formatModelDisplayName(safeId)
                }
                val badge = when {
                    lower == AiModelConstants.MODEL_GEMINI_STANDARD -> "Book-Grade"
                    lower == AiModelConstants.MODEL_GEMINI_FLASH -> "Free Tier"
                    lower.contains("lite") -> "Ultra Fast"
                    lower.startsWith("gemini-4") -> "Gen 4"
                    lower.startsWith("gemini-3.8") || lower.startsWith("gemini-3.5") -> "Live"
                    else -> "Live"
                }
                parsed.add(ByokModelPreset(id = safeId, label = displayName, badge = badge))
            }

            parsed.sortedWith(
                compareBy<ByokModelPreset> { geminiModelSortRank(it.id) }
                    .thenBy { it.id.lowercase() }
            ).take(12)
        }.getOrDefault(emptyList())
    }

    private fun geminiModelSortRank(modelId: String): Int {
        val lower = modelId.lowercase()
        return when {
            lower == AiModelConstants.MODEL_GEMINI_STANDARD -> 0
            lower == AiModelConstants.MODEL_GEMINI_FLASH -> 1
            lower == AiModelConstants.MODEL_GEMINI_LITE -> 2
            lower.startsWith("gemini-4") -> 3
            lower.startsWith("gemini-3.8") -> 4
            lower.startsWith("gemini-3.5") -> 5
            lower.startsWith("gemini-3") -> 6
            else -> 10
        }
    }

    internal fun parseOpenRouterFreeModelsList(jsonStr: String): List<ByokModelPreset> {
        val result = mutableListOf(
            ByokModelPreset("openrouter/free", "Auto Free Router", "Always Works")
        )
        if (jsonStr.isBlank()) return result
        return runCatching {
            val root = JSONObject(jsonStr)
            val arr = root.optJSONArray("data") ?: return@runCatching result
            val seen = mutableSetOf("openrouter/free")
            val discovered = mutableListOf<ByokModelPreset>()

            for (i in 0 until arr.length()) {
                val obj = arr.optJSONObject(i) ?: continue
                val rawId = obj.optString("id", "").trim()
                val safeId = ByokProviderStore.sanitizeModelId(rawId, "")
                if (safeId.isEmpty()) continue
                val lower = safeId.lowercase()
                if (lower == "openrouter/free") continue

                val pricing = obj.optJSONObject("pricing")
                val promptZero = isZeroPrice(pricing?.optString("prompt"))
                val completionZero = isZeroPrice(pricing?.optString("completion"))
                val isFree = (promptZero && completionZero) || lower.endsWith(":free")
                if (!isFree) continue

                val excluded = lower.contains("embedding") ||
                    lower.contains("whisper") ||
                    lower.contains("tts") ||
                    lower.contains("dall-e") ||
                    lower.contains("image-gen")
                if (excluded) continue
                if (!seen.add(lower)) continue

                val rawLabel = obj.optString("name", "").trim()
                    .substringAfter(": ")
                    .replace(" (free)", "", ignoreCase = true)
                    .trim()
                    .ifBlank { formatModelDisplayName(safeId.substringAfterLast('/').removeSuffix(":free")) }
                discovered.add(
                    ByokModelPreset(
                        id = safeId,
                        label = rawLabel.take(32),
                        badge = "Free"
                    )
                )
            }

            val prioritized = discovered.sortedWith(
                compareBy<ByokModelPreset> { openRouterFreeSortRank(it.id) }
                    .thenBy { it.label.lowercase() }
            ).take(11)

            result.addAll(prioritized)
            result
        }.getOrDefault(result)
    }

    /**
     * Parses BOTH Free (`:free` / $0) AND Paid models from OpenRouter `/api/v1/models`
     * so users can choose either zero-cost `:free` models or high-speed Paid literary models
     * (Claude Sonnet, Gemini Pro/Flash, GPT, DeepSeek Paid, Qwen Paid) right inside BoiPoka.
     */
    internal fun parseOpenRouterAllModelsList(jsonStr: String): List<ByokModelPreset> {
        val freeList = parseOpenRouterFreeModelsList(jsonStr)
        if (jsonStr.isBlank()) return freeList + ByokProviderStore.OPENROUTER_PAID_MODEL_PRESETS
        return runCatching {
            val root = JSONObject(jsonStr)
            val arr = root.optJSONArray("data") ?: return@runCatching (freeList + ByokProviderStore.OPENROUTER_PAID_MODEL_PRESETS)
            val seen = freeList.map { it.id.lowercase() }.toMutableSet()
            val paidDiscovered = mutableListOf<ByokModelPreset>()

            for (i in 0 until arr.length()) {
                val obj = arr.optJSONObject(i) ?: continue
                val rawId = obj.optString("id", "").trim()
                val safeId = ByokProviderStore.sanitizeModelId(rawId, "")
                if (safeId.isEmpty()) continue
                val lower = safeId.lowercase()
                if (lower in seen) continue

                val excluded = lower.contains("embedding") ||
                    lower.contains("whisper") ||
                    lower.contains("tts") ||
                    lower.contains("dall-e") ||
                    lower.contains("image-gen") ||
                    lower.contains("moderation")
                if (excluded) continue

                val pricing = obj.optJSONObject("pricing")
                val promptPerTok = pricing?.optString("prompt")?.toDoubleOrNull() ?: continue
                val compPerTok = pricing.optString("completion").toDoubleOrNull() ?: continue
                val isFree = (promptPerTok == 0.0 && compPerTok == 0.0) || lower.endsWith(":free")
                if (isFree) continue

                val topProvider = lower.startsWith("anthropic/claude") ||
                    lower.startsWith("google/gemini") ||
                    lower.startsWith("openai/gpt") ||
                    lower.startsWith("deepseek/deepseek") ||
                    lower.startsWith("qwen/qwen")
                if (!topProvider) continue
                if (!seen.add(lower)) continue

                val inPerM = promptPerTok * 1_000_000.0
                val outPerM = compPerTok * 1_000_000.0
                val priceTag = String.format(java.util.Locale.US, "Paid $%.2f/$%.2f", inPerM, outPerM)
                val rawLabel = obj.optString("name", "").trim()
                    .substringAfter(": ")
                    .trim()
                    .ifBlank { formatModelDisplayName(safeId.substringAfterLast('/')) }

                paidDiscovered.add(
                    ByokModelPreset(
                        id = safeId,
                        label = rawLabel.take(32),
                        badge = priceTag,
                        isPaid = true
                    )
                )
            }

            val prioritizedPaid = paidDiscovered.sortedWith(
                compareBy<ByokModelPreset> { openRouterPaidSortRank(it.id) }
                    .thenBy { it.label.lowercase() }
            ).take(14)

            if (prioritizedPaid.isEmpty()) {
                freeList + ByokProviderStore.OPENROUTER_PAID_MODEL_PRESETS
            } else {
                freeList + prioritizedPaid
            }
        }.getOrDefault(freeList + ByokProviderStore.OPENROUTER_PAID_MODEL_PRESETS)
    }

    private fun openRouterPaidSortRank(modelId: String): Int {
        val lower = modelId.lowercase()
        return when {
            lower.startsWith("anthropic/claude-sonnet") -> 0
            lower.startsWith("google/gemini-2.5-flash") || lower.startsWith("google/gemini-3") || lower.startsWith("google/gemini-4") -> 1
            lower.startsWith("anthropic/claude") -> 2
            lower.startsWith("google/gemini") -> 3
            lower.startsWith("deepseek/") -> 4
            lower.startsWith("openai/gpt-4") || lower.startsWith("openai/gpt-5") -> 5
            lower.startsWith("qwen/") -> 6
            else -> 9
        }
    }

    private fun isZeroPrice(raw: String?): Boolean {
        val trimmed = raw?.trim().orEmpty()
        if (trimmed.isEmpty()) return false
        val parsed = trimmed.toDoubleOrNull() ?: return false
        return parsed == 0.0
    }

    private fun openRouterFreeSortRank(modelId: String): Int {
        val lower = modelId.lowercase()
        return when {
            lower.startsWith("google/gemini") -> 0
            lower.startsWith("deepseek/") -> 1
            lower.startsWith("meta-llama/") -> 2
            lower.startsWith("qwen/") -> 3
            lower.startsWith("mistralai/") -> 4
            else -> 8
        }
    }

    private fun formatModelDisplayName(modelId: String): String {
        return modelId
            .split('-', '_')
            .filter { it.isNotBlank() }
            .joinToString(" ") { part ->
                part.replaceFirstChar { ch -> if (ch.isLowerCase()) ch.titlecase() else ch.toString() }
            }
            .ifBlank { modelId }
    }

    internal fun parseGeminiGenerateContentResponse(
        jsonStr: String,
        preserveWhitespace: Boolean = false,
        allowThoughtFallback: Boolean = false
    ): String {
        if (jsonStr.isBlank()) return ""
        return runCatching {
            val root = JSONObject(jsonStr)
            val candidates = root.optJSONArray("candidates") ?: return@runCatching ""
            if (candidates.length() == 0) return@runCatching ""
            val content = candidates.optJSONObject(0)?.optJSONObject("content") ?: return@runCatching ""
            val parts = content.optJSONArray("parts") ?: return@runCatching ""
            val answerBuilder = StringBuilder()
            val fallbackBuilder = StringBuilder()
            for (i in 0 until parts.length()) {
                val part = parts.optJSONObject(i) ?: continue
                val piece = part.optString("text", "")
                if (piece.isEmpty()) continue
                fallbackBuilder.append(piece)
                if (!part.optBoolean("thought", false)) {
                    answerBuilder.append(piece)
                }
            }
            val answer = if (preserveWhitespace) answerBuilder.toString() else answerBuilder.toString().trim()
            if (answer.isNotEmpty()) {
                answer
            } else if (allowThoughtFallback) {
                if (preserveWhitespace) fallbackBuilder.toString() else fallbackBuilder.toString().trim()
            } else {
                ""
            }
        }.getOrDefault("")
    }

    internal fun parseGeminiSseDataLine(line: String): String? {
        val trimmed = line.trim()
        if (!trimmed.startsWith("data:")) return null
        val payload = trimmed.removePrefix("data:").trim()
        if (payload.isEmpty() || payload == "[DONE]") return null
        return parseGeminiGenerateContentResponse(
            payload,
            preserveWhitespace = true,
            allowThoughtFallback = false
        ).takeIf { it.isNotEmpty() }
    }

    internal fun parseOpenRouterSseDataLine(line: String): String? {
        val trimmed = line.trim()
        if (!trimmed.startsWith("data:")) return null
        val payload = trimmed.removePrefix("data:").trim()
        if (payload.isEmpty() || payload == "[DONE]") return null
        return runCatching {
            val root = JSONObject(payload)
            val choices = root.optJSONArray("choices") ?: return@runCatching null
            if (choices.length() == 0) return@runCatching null
            val first = choices.optJSONObject(0) ?: return@runCatching null
            val deltaObj = first.optJSONObject("delta")
            val deltaRaw = deltaObj?.opt("content")
            val deltaText = when (deltaRaw) {
                is String -> deltaRaw
                is JSONArray -> buildString {
                    for (i in 0 until deltaRaw.length()) {
                        val item = deltaRaw.opt(i)
                        when (item) {
                            is String -> append(item)
                            is JSONObject -> {
                                val t = item.optString("text", "")
                                if (t.isNotEmpty()) append(t)
                            }
                        }
                    }
                }
                JSONObject.NULL, null -> ""
                else -> ""
            }
            if (deltaText.isNotEmpty()) return@runCatching deltaText
            val msgRaw = first.optJSONObject("message")?.opt("content")
            if (msgRaw is String && msgRaw.isNotEmpty()) msgRaw else null
        }.getOrNull()
    }

    /**
     * Parses base64 `inlineData` audio bytes + mimeType from a Gemini `responseModalities: ["AUDIO"]`
     * response JSON.
     */
    internal fun parseGeminiAudioResponse(jsonStr: String): Pair<ByteArray, String>? {
        if (jsonStr.isBlank()) return null
        return runCatching {
            val root = JSONObject(jsonStr)
            val candidates = root.optJSONArray("candidates") ?: return@runCatching null
            for (c in 0 until candidates.length()) {
                val content = candidates.optJSONObject(c)?.optJSONObject("content") ?: continue
                val parts = content.optJSONArray("parts") ?: continue
                for (p in 0 until parts.length()) {
                    val part = parts.optJSONObject(p) ?: continue
                    val inlineObj = part.optJSONObject("inlineData")
                        ?: part.optJSONObject("inline_data")
                        ?: continue
                    val base64Data = inlineObj.optString("data", "").trim()
                    if (base64Data.isEmpty()) continue
                    val mimeType = inlineObj.optString("mimeType", "")
                        .ifBlank { inlineObj.optString("mime_type", "") }
                        .ifBlank { "audio/L16;codec=pcm;rate=24000" }
                    val decoded = Base64.decode(base64Data, Base64.DEFAULT)
                    if (decoded.isNotEmpty()) {
                        return@runCatching decoded to mimeType
                    }
                }
            }
            null
        }.getOrNull()
    }

    internal fun parseOpenRouterChatResponse(jsonStr: String): String {
        if (jsonStr.isBlank()) return ""
        return runCatching {
            val root = JSONObject(jsonStr)
            val choices = root.optJSONArray("choices") ?: return@runCatching ""
            if (choices.length() == 0) return@runCatching ""
            val msg = choices.optJSONObject(0)?.optJSONObject("message") ?: return@runCatching ""
            val rawContent = msg.opt("content") ?: return@runCatching ""
            if (rawContent === JSONObject.NULL) return@runCatching ""
            when (rawContent) {
                is String -> rawContent.trim()
                is JSONArray -> buildString {
                    for (i in 0 until rawContent.length()) {
                        val item = rawContent.opt(i)
                        if (item is String) {
                            append(item)
                        } else if (item is JSONObject) {
                            val txt = item.optString("text", "")
                            if (txt.isNotEmpty()) append(txt)
                        }
                    }
                }.trim()
                else -> rawContent.toString().trim().takeUnless { it.equals("null", ignoreCase = true) }.orEmpty()
            }
        }.getOrDefault("")
    }

    internal fun extractApiErrorMessage(jsonBody: String): String {
        if (jsonBody.isBlank()) return ""
        return runCatching {
            val root = JSONObject(jsonBody)
            val errObj = root.optJSONObject("error")
            val msg = errObj?.optString("message").orEmpty().ifBlank {
                root.optString("message").orEmpty()
            }
            msg.trim().take(200)
        }.getOrDefault("")
    }

    private fun formatHttpError(provider: AiProviderMode, status: Int, detail: String): String {
        val name = if (provider == AiProviderMode.GOOGLE_GEMINI) "Google Gemini" else "OpenRouter"
        val cleanDetail = detail.take(140)
        return when (status) {
            401, 403 -> "HTTP $status: $name API Key সঠিক নয় বা অনুমতি নেই। ${cleanDetail.ifBlank { "" }}".trim()
            402 -> "HTTP 402: $name অ্যাকাউন্টে ক্রেডিট নেই (ফ্রি :free মডেল বাছাই করুন)।"
            404 -> "HTTP 404: নির্বাচিত $name মডেলটি পাওয়া যায়নি। লাইভ মডেল রিফ্রেশ করে অন্য মডেল বাছাই করুন।"
            429 -> "HTTP 429 Too Many Requests ($name rate limit): ${cleanDetail.ifBlank { "Please retry shortly." }}"
            500, 502, 503, 504 -> "HTTP $status: $name সার্ভার সাময়িকভাবে ব্যস্ত। ${cleanDetail.ifBlank { "" }}".trim()
            else -> "HTTP $status ($name): ${cleanDetail.ifBlank { "Request failed" }}"
        }
    }
}
