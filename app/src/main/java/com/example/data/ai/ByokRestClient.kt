package com.example.data.ai

import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import org.json.JSONArray
import org.json.JSONObject
import java.io.BufferedInputStream
import java.io.ByteArrayOutputStream
import java.io.InputStream
import java.net.HttpURLConnection
import java.net.URL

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
 * - Bounded response body reads (512 KB cap) + explicit connect/read timeouts.
 */
object ByokRestClient {

    private const val GEMINI_API_BASE = "https://generativelanguage.googleapis.com/v1beta/models/"
    private const val OPENROUTER_API_URL = "https://openrouter.ai/api/v1/chat/completions"
    private const val CONNECT_TIMEOUT_MS = 15_000
    private const val READ_TIMEOUT_MS = 50_000
    private const val MAX_RESPONSE_BYTES = 512 * 1024

    suspend fun generateWithGoogleGemini(
        apiKey: String,
        modelId: String,
        systemInstruction: String,
        prompt: String,
        temperature: Float = 0.28f,
        maxOutputTokens: Int = 8192,
        disableThinking: Boolean = false
    ): String = withContext(Dispatchers.IO) {
        val cleanKey = apiKey.trim()
        require(cleanKey.isNotEmpty()) { "Google Gemini API key is empty." }
        val safeModel = ByokProviderStore.sanitizeModelId(modelId, ByokProviderStore.DEFAULT_GEMINI_BYOK_MODEL)
            .substringAfterLast('/') // Gemini REST expects bare model name like gemini-2.5-flash

        val endpoint = URL("$GEMINI_API_BASE$safeModel:generateContent")
        val payload = JSONObject().apply {
            if (systemInstruction.isNotBlank()) {
                put(
                    "systemInstruction",
                    JSONObject().put(
                        "parts",
                        JSONArray().put(JSONObject().put("text", systemInstruction))
                    )
                )
            }
            put(
                "contents",
                JSONArray().put(
                    JSONObject().apply {
                        put("role", "user")
                        put("parts", JSONArray().put(JSONObject().put("text", prompt)))
                    }
                )
            )
            put(
                "generationConfig",
                JSONObject().apply {
                    put("temperature", temperature.toDouble())
                    put("maxOutputTokens", maxOutputTokens)
                    if (disableThinking && safeModel.startsWith("gemini-2.5", ignoreCase = true)) {
                        put("thinkingConfig", JSONObject().put("thinkingBudget", 0))
                    }
                }
            )
        }

        val (status, body) = executePostJson(
            url = endpoint,
            headers = mapOf("x-goog-api-key" to cleanKey),
            jsonBody = payload.toString()
        )
        if (status !in 200..299) {
            val detail = extractApiErrorMessage(body)
            throw ByokApiException(
                httpStatusCode = status,
                provider = AiProviderMode.GOOGLE_GEMINI,
                message = formatHttpError(AiProviderMode.GOOGLE_GEMINI, status, detail)
            )
        }

        val text = parseGeminiGenerateContentResponse(body)
        if (text.isBlank()) {
            throw ByokApiException(
                httpStatusCode = 200,
                provider = AiProviderMode.GOOGLE_GEMINI,
                message = "Gemini API returned an empty response."
            )
        }
        text
    }

    suspend fun generateWithOpenRouter(
        apiKey: String,
        modelId: String,
        systemInstruction: String,
        prompt: String,
        temperature: Float = 0.28f,
        maxOutputTokens: Int = 4096
    ): String = withContext(Dispatchers.IO) {
        val cleanKey = apiKey.trim()
        require(cleanKey.isNotEmpty()) { "OpenRouter API key is empty." }
        val safeModel = ByokProviderStore.sanitizeModelId(modelId, ByokProviderStore.DEFAULT_OPENROUTER_BYOK_MODEL)

        val messages = JSONArray().apply {
            if (systemInstruction.isNotBlank()) {
                put(
                    JSONObject().apply {
                        put("role", "system")
                        put("content", systemInstruction)
                    }
                )
            }
            put(
                JSONObject().apply {
                    put("role", "user")
                    put("content", prompt)
                }
            )
        }
        val payload = JSONObject().apply {
            put("model", safeModel)
            put("messages", messages)
            put("temperature", temperature.toDouble())
            put("max_tokens", maxOutputTokens)
        }

        val (status, body) = executePostJson(
            url = URL(OPENROUTER_API_URL),
            headers = mapOf(
                "Authorization" to "Bearer $cleanKey",
                "HTTP-Referer" to "https://github.com/boipoka-studio",
                "X-Title" to "BoiPoka Studio"
            ),
            jsonBody = payload.toString()
        )
        if (status !in 200..299) {
            val detail = extractApiErrorMessage(body)
            throw ByokApiException(
                httpStatusCode = status,
                provider = AiProviderMode.OPENROUTER,
                message = formatHttpError(AiProviderMode.OPENROUTER, status, detail)
            )
        }

        val text = parseOpenRouterChatResponse(body)
        if (text.isBlank()) {
            throw ByokApiException(
                httpStatusCode = 200,
                provider = AiProviderMode.OPENROUTER,
                message = "OpenRouter returned an empty response."
            )
        }
        text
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
        val start = System.currentTimeMillis()
        return try {
            val reply = when (mode) {
                AiProviderMode.GOOGLE_GEMINI -> generateWithGoogleGemini(
                    apiKey = trimmed,
                    modelId = modelId,
                    systemInstruction = "Reply concisely.",
                    prompt = "Reply with only: OK",
                    temperature = 0f,
                    maxOutputTokens = 128,
                    disableThinking = true
                )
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

    private fun executePostJson(
        url: URL,
        headers: Map<String, String>,
        jsonBody: String
    ): Pair<Int, String> {
        val conn = (url.openConnection() as HttpURLConnection).apply {
            requestMethod = "POST"
            connectTimeout = CONNECT_TIMEOUT_MS
            readTimeout = READ_TIMEOUT_MS
            doInput = true
            doOutput = true
            useCaches = false
            setRequestProperty("Content-Type", "application/json; charset=utf-8")
            setRequestProperty("Accept", "application/json")
            headers.forEach { (k, v) -> setRequestProperty(k, v) }
        }
        return try {
            val bodyBytes = jsonBody.toByteArray(Charsets.UTF_8)
            conn.setFixedLengthStreamingMode(bodyBytes.size)
            conn.outputStream.use { out ->
                out.write(bodyBytes)
                out.flush()
            }
            val status = conn.responseCode
            val stream = if (status in 200..299) conn.inputStream else conn.errorStream
            val text = if (stream != null) readBoundedUtf8(stream, MAX_RESPONSE_BYTES) else ""
            status to text
        } finally {
            conn.disconnect()
        }
    }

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

    internal fun parseGeminiGenerateContentResponse(jsonStr: String): String {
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
            val answer = answerBuilder.toString().trim()
            if (answer.isNotEmpty()) answer else fallbackBuilder.toString().trim()
        }.getOrDefault("")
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
            404 -> "HTTP 404: নির্বাচিত $name মডেলটি পাওয়া যায়নি। অন্য মডেল বাছাই করুন।"
            429 -> "HTTP 429 Too Many Requests ($name rate limit): ${cleanDetail.ifBlank { "Please retry shortly." }}"
            500, 502, 503, 504 -> "HTTP $status: $name সার্ভার সাময়িকভাবে ব্যস্ত। ${cleanDetail.ifBlank { "" }}".trim()
            else -> "HTTP $status ($name): ${cleanDetail.ifBlank { "Request failed" }}"
        }
    }
}
