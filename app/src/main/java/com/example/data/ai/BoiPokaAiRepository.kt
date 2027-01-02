package com.example.data.ai

import android.graphics.Bitmap
import android.util.Base64
import android.util.Log
import com.example.data.language.LanguageRegistry
import com.example.data.language.OnDeviceMlKitTranslator
import com.example.data.local.GlossaryEntity
import com.example.data.local.TranslationCacheDao
import com.example.data.local.TranslationCacheEntity
import com.example.data.quality.QualityEngine
import com.example.data.quality.QualityScoreResult
import com.example.data.quality.QualitySubscores
import com.google.firebase.Firebase
import com.google.firebase.FirebaseApp
import com.google.firebase.ai.GenerativeModel
import com.google.firebase.ai.ai
import com.google.firebase.ai.type.FinishReason
import com.google.firebase.ai.type.InlineDataPart
import com.google.firebase.ai.type.PublicPreviewAPI
import com.google.firebase.ai.type.QuotaExceededException
import com.google.firebase.ai.type.RequestTimeoutException
import com.google.firebase.ai.type.ResponseModality
import com.google.firebase.ai.type.ResponseStoppedException
import com.google.firebase.ai.type.Schema
import com.google.firebase.ai.type.ServerException
import com.google.firebase.ai.type.SpeechConfig
import com.google.firebase.ai.type.SpeechMetadata
import com.google.firebase.ai.type.TextPart
import com.google.firebase.ai.type.ThinkingLevel
import com.google.firebase.ai.type.UnknownException
import com.google.firebase.ai.type.Voice
import com.google.firebase.ai.type.content
import com.google.firebase.ai.type.generationConfig
import com.google.firebase.ai.type.thinkingConfig
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.TimeoutCancellationException
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.delay
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.flowOf
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import kotlinx.coroutines.withTimeout
import org.json.JSONArray
import org.json.JSONObject
import java.io.ByteArrayOutputStream
import java.io.File
import java.util.concurrent.ConcurrentHashMap

private const val TAG = "BoiPokaAiRepo"
internal const val MODEL_STANDARD = AiModelConstants.MODEL_GEMINI_STANDARD
internal const val MODEL_HYDROGEN_FALLBACK = AiModelConstants.FIREBASE_HYDROGEN_4
internal const val MODEL_FLASH = AiModelConstants.MODEL_GEMINI_FLASH
internal const val MODEL_LITE = AiModelConstants.MODEL_GEMINI_LITE
internal const val MODEL_TTS = AiModelConstants.MODEL_GEMINI_TTS
internal const val MODEL_TTS_LITE = AiModelConstants.MODEL_GEMINI_TTS_LITE
internal const val MODEL_TTS_PREVIEW_FALLBACK = AiModelConstants.MODEL_GEMINI_TTS_PREVIEW_FALLBACK
private const val PRIMARY_TIMEOUT_MS = 25_000L
private const val FALLBACK_TIMEOUT_MS = 35_000L
private const val AI_TIMEOUT_MS = 60_000L
private const val TTS_PRIMARY_TIMEOUT_MS = 20_000L
private const val TTS_FALLBACK_TIMEOUT_MS = 24_000L
private const val TTS_MIN_REQUEST_SPACING_MS = 2_000L
private const val TTS_POST_COOLDOWN_SPACING_MS = 3_500L
private const val TTS_SHORT_WAIT_THRESHOLD_MS = 4_500L
private const val TTS_TRANSIENT_RETRY_DELAY_MS = 1_200L
private const val MAX_ROOM_SNIPPET_CACHE_ENTRIES = 5000

private val TRANSIENT_HTTP_STATUS_REGEX = Regex("\\b(?:429|503|504)\\b")
private val NON_TRANSIENT_HTTP_STATUS_REGEX = Regex("\\b(?:400|401|403)\\b")
private val TRANSIENT_SERVER_ERROR_PHRASES = listOf(
    "unavailable",
    "overloaded",
    "high demand",
    "resource exhausted",
    "resource_exhausted",
    "quota",
    "rate limit",
    "rate-limit",
    "too many requests",
    "deadline exceeded"
)

data class AiPerfMetrics(
    val cacheHits: Int = 0,
    val cacheMisses: Int = 0,
    val totalAiCalls: Int = 0,
    val lastTranslationMs: Long = 0L,
    val lastQualityReviewMs: Long = 0L
)

data class SuggestedWord(
    val word: String,
    val partOfSpeech: String,
    val banglaMeaning: String,
    val literaryNote: String,
    val contextSentence: String,
    val pronunciation: String
)

data class PageTranslationResult(
    val englishExcerpt: String,
    val banglaTranslation: String,
    val literaryNotes: String,
    val suggestedWords: List<SuggestedWord>,
    val latencyMs: Long = 0L
)

data class PageSummaryResult(
    val headlineBangla: String,
    val mood: String,
    val summaryBangla: String,
    val keyPointsBangla: List<String>,
    val keyConcepts: List<String>,
    val englishTakeaway: String,
    val latencyMs: Long = 0L
)

data class LookupAiResult(
    val word: String,
    val partOfSpeech: String,
    val translatedText: String,
    val coreMeanings: List<String>,
    val literaryNote: String,
    val contextSentence: String,
    val pronunciation: String,
    val latencyMs: Long = 0L
)

data class TqcReviewResponse(
    val reviewedTranslation: String,
    val hasGenuineError: Boolean,
    val needsHumanReview: Boolean,
    val correctionType: String,
    val scoreResult: QualityScoreResult,
    val notes: List<String>,
    val latencyMs: Long = 0L
)

data class SynthesizedSpeechAudio(
    val bytes: ByteArray,
    val mimeType: String,
    val latencyMs: Long = 0L,
    val usedByok: Boolean = false
)

data class AskBookTurn(
    val isUser: Boolean,
    val text: String
)

data class AskBookResult(
    val answer: String,
    val referencedPages: List<Int>,
    val followUpSuggestions: List<String>,
    val latencyMs: Long = 0L
)

data class CharacterProfile(
    val name: String,
    val roleBangla: String,
    val descriptionBangla: String
)

data class StoryRecapResult(
    val upToPage: Int,
    val summaryBangla: String,
    val keyEventsBangla: List<String>,
    val characters: List<CharacterProfile>,
    val latencyMs: Long = 0L
)

data class BookScanResult(
    val extractedText: String,
    val banglaTranslation: String,
    val literaryNotes: String,
    val keyVocabulary: List<SuggestedWord>,
    val latencyMs: Long = 0L
)

data class QuizMcqItem(
    val question: String,
    val options: List<String>,
    val correctIndex: Int,
    val explanationBangla: String
)

data class QuizShortQaItem(
    val question: String,
    val modelAnswerBangla: String
)

data class PageQuizResult(
    val pageNumberOneBased: Int,
    val focusMode: String,
    val titleBangla: String,
    val mcqs: List<QuizMcqItem>,
    val shortQuestions: List<QuizShortQaItem>,
    val latencyMs: Long = 0L
)

data class AlignedAudiobookTranslation(
    val fullCleanTranslation: String,
    val alignedPairs: List<Pair<Int, String>>
)

data class BanglaVoicePersona(
    val id: String,
    val banglaName: String,
    val englishTitle: String,
    val styleHint: String,
    val sampleBangla: String
)

data class NarrationStylePreset(
    val id: String,
    val banglaLabel: String,
    val englishLabel: String,
    val stylePrompt: String
)

val NARRATION_STYLE_PRESETS: List<NarrationStylePreset> = listOf(
    NarrationStylePreset(
        id = "storyteller",
        banglaLabel = "গল্পকার",
        englishLabel = "Storyteller",
        stylePrompt = "warm, expressive literary audiobook storyteller with natural breathing pauses, gentle emotional nuance, and authentic conversational flow"
    ),
    NarrationStylePreset(
        id = "calm",
        banglaLabel = "শান্ত",
        englishLabel = "Calm Night",
        stylePrompt = "soft, soothing, unhurried calm voice with gentle warmth and relaxed bedtime audiobook cadence"
    ),
    NarrationStylePreset(
        id = "dramatic",
        banglaLabel = "আবেগপূর্ণ",
        englishLabel = "Dramatic",
        stylePrompt = "rich, cinematic, emotionally vivid literary narrator with expressive intonation for fiction and dialogue"
    ),
    NarrationStylePreset(
        id = "study",
        banglaLabel = "স্পষ্ট পাঠ",
        englishLabel = "Clear Study",
        stylePrompt = "crisp, clear, well-articulated educator voice at a steady comfortable pace with distinct pronunciation"
    )
)

val BANGLA_ACCENT_OPTIONS: List<Pair<String, String>> = listOf(
    "bn-BD" to "বাংলাদেশ (bn-BD)",
    "bn-IN" to "কলকাতা (bn-IN)",
    "auto" to "Auto"
)

val BANGLA_VOICE_PERSONAS: List<BanglaVoicePersona> = listOf(
    BanglaVoicePersona(
        id = "Sulafat",
        banglaName = "সোহিনী",
        englishTitle = "Studio Warm Audiobook Female",
        styleHint = "a warm, deeply expressive, velvet-smooth native Bengali female studio audiobook narrator",
        sampleBangla = "নমস্কার! আমি সোহিনী। স্টুডিও মানের উষ্ণ ও প্রাণবন্ত বাংলা কণ্ঠে আপনার প্রিয় বইয়ের গল্প শুনুন।"
    ),
    BanglaVoicePersona(
        id = "Vindemiatrix",
        banglaName = "তন্দ্রা",
        englishTitle = "Gentle Night-Read Female",
        styleHint = "a gentle, soothing, tender native Bengali female storyteller ideal for calm evening reading",
        sampleBangla = "রাতের নিস্তব্ধতায় শান্ত ও কোমল কণ্ঠে প্রতিটি অধ্যায় হয়ে উঠবে আরও আরামদায়ক।"
    ),
    BanglaVoicePersona(
        id = "Aoede",
        banglaName = "মীরা",
        englishTitle = "Soft Poetic Female",
        styleHint = "a soft, poetic, breezy native Bengali female storyteller with tender emotion and graceful pauses",
        sampleBangla = "সন্ধ্যার শান্ত আলোয় বইয়ের প্রতিটি পাতা যেন নতুন এক গল্পের জানালা খুলে দেয়।"
    ),
    BanglaVoicePersona(
        id = "Kore",
        banglaName = "অদিতি",
        englishTitle = "Clear Literary Female",
        styleHint = "a warm, clear, articulate natural native Bengali female narrator with crisp diction and balanced rhythm",
        sampleBangla = "নমস্কার! আমি অদিতি। স্পষ্ট ও স্বাভাবিক বাংলা উচ্চারণে আপনার প্রিয় বইয়ের অনুবাদ শুনুন।"
    ),
    BanglaVoicePersona(
        id = "Enceladus",
        banglaName = "আবির",
        englishTitle = "Intimate Deep Storyteller Male",
        styleHint = "an intimate, warm, human-sounding deep native Bengali male audiobook storyteller with rich vocal texture",
        sampleBangla = "হ্যালো, আমি আবির। গভীর ও আন্তরিক কণ্ঠে আপনার গল্প ও উপন্যাসের প্রতিটি মুহূর্ত জীবন্ত করে তুলতে প্রস্তুত।"
    ),
    BanglaVoicePersona(
        id = "Algieba",
        banglaName = "সৌম্য",
        englishTitle = "Smooth Studio Male",
        styleHint = "a velvety smooth, composed native Bengali male studio radio-drama narrator with balanced warmth",
        sampleBangla = "শুভ সন্ধ্যা, আমি সৌম্য। মসৃণ স্টুডিও কণ্ঠে সাহিত্য ও ইতিহাসের পাতা একসাথে ঘুরে আসি।"
    ),
    BanglaVoicePersona(
        id = "Charon",
        banglaName = "আরিয়ান",
        englishTitle = "Calm Deep Male",
        styleHint = "a deep, composed, resonant native Bengali male literary narrator with measured pacing and clear articulation",
        sampleBangla = "হ্যালো, আমি আরিয়ান। ধীরস্থির ও স্বাভাবিক বাংলা উচ্চারণে আপনার পাঠের সঙ্গী হতে প্রস্তুত।"
    ),
    BanglaVoicePersona(
        id = "Puck",
        banglaName = "রাহুল",
        englishTitle = "Conversational Male",
        styleHint = "a friendly, articulate, everyday native Bengali male speaker with lively natural conversational intonation",
        sampleBangla = "চলুন একসাথে নতুন শব্দ আর দারুণ সব গল্পের অর্থ সহজে বুঝে নিই!"
    )
)

data class BanglaPdfBatchPageInput(
    val pageZero: Int,
    val sourceText: String,
    val previousSourceTail: String = ""
)

internal class BatchParseFallbackException(message: String) : IllegalStateException(message)

class BoiPokaAiRepository(
    private val cacheDir: File? = null,
    private val translationCacheDao: TranslationCacheDao? = null,
    val byokStore: ByokProviderStore? = null
) {

    fun isCustomByokActive(): Boolean = byokStore?.currentConfig()?.isCustomProviderActive == true

    fun activeProviderBadge(): String = byokStore?.currentConfig()?.activeBadgeLabel ?: "Built-in AI"

    private val _perfMetrics = MutableStateFlow(AiPerfMetrics())
    val perfMetrics: StateFlow<AiPerfMetrics> = _perfMetrics.asStateFlow()

    // Visible status when quota/429 triggers Gemini -> OpenRouter -> Offline ML Kit fallback
    private val _providerFallbackStatus = MutableStateFlow<String?>(null)
    val providerFallbackStatus: StateFlow<String?> = _providerFallbackStatus.asStateFlow()

    fun clearProviderFallbackStatus() {
        _providerFallbackStatus.value = null
    }

    fun reportProviderFallbackStatus(message: String?) {
        _providerFallbackStatus.value = message
    }

    @Volatile
    private var offlineTranslator: OnDeviceMlKitTranslator? = null

    fun attachOfflineTranslator(translator: OnDeviceMlKitTranslator) {
        offlineTranslator = translator
    }

    // Timed cooldowns & 404 tracking for text models
    private val textModelCooldownUntilMs = ConcurrentHashMap<String, Long>()
    internal val unavailableTextModels = ConcurrentHashMap.newKeySet<String>()
    private val unavailableTtsModels = ConcurrentHashMap.newKeySet<String>()
    // Timed cooldowns for TTS models (prevents permanent session-long offline lock on transient RPM 429s)
    private val ttsModelCooldownUntilMs = ConcurrentHashMap<String, Long>()
    private val ttsConsecutiveFailures = ConcurrentHashMap<String, Int>()
    private val ttsNetworkMutex = Mutex()
    @Volatile
    private var lastTtsNetworkCallMs = 0L
    @Volatile
    private var ttsGentlePacingUntilMs = 0L
    private val lookupCacheLock = Any()
    @Volatile
    private var diskCacheLoaded = false
    private val lookupCacheFile: File? = cacheDir?.let { File(it, "boipoka_lookup_cache_v1.json") }
    private val lookupCache: LinkedHashMap<String, LookupAiResult> =
        object : LinkedHashMap<String, LookupAiResult>(128, 0.75f, true) {
            override fun removeEldestEntry(eldest: MutableMap.MutableEntry<String, LookupAiResult>?): Boolean {
                return size > 600
            }
        }

    private fun ensureDiskLookupCacheLoaded() {
        if (diskCacheLoaded) return
        synchronized(lookupCacheLock) {
            if (diskCacheLoaded) return
            diskCacheLoaded = true
            val file = lookupCacheFile ?: return
            if (!file.exists() || file.length() <= 2L) return
            try {
                val root = JSONArray(file.readText(Charsets.UTF_8))
                for (i in 0 until root.length()) {
                    val item = root.optJSONObject(i) ?: continue
                    val key = item.optString("k")
                    val translated = item.optString("t")
                    if (key.isBlank() || translated.isBlank()) continue
                    val meaningsArr = item.optJSONArray("m") ?: JSONArray()
                    val meanings = (0 until meaningsArr.length())
                        .mapNotNull { meaningsArr.optString(it).takeIf(String::isNotBlank) }
                    lookupCache[key] = LookupAiResult(
                        word = item.optString("w"),
                        partOfSpeech = item.optString("p"),
                        translatedText = translated,
                        coreMeanings = meanings,
                        literaryNote = item.optString("n"),
                        contextSentence = item.optString("c"),
                        pronunciation = item.optString("r"),
                        latencyMs = 1L
                    )
                }
            } catch (e: Exception) {
                Log.w(TAG, "Failed to load persistent lookup cache: ${e.message}")
            }
        }
    }

    fun observeCachedSnippetCount(): Flow<Int> =
        translationCacheDao?.observeCachedSnippetCount()
            ?: flowOf(synchronized(lookupCacheLock) { lookupCache.size })

    suspend fun clearSnippetCache() {
        synchronized(lookupCacheLock) {
            lookupCache.clear()
        }
        try {
            translationCacheDao?.clearAll()
        } catch (e: Exception) {
            Log.w(TAG, "Failed to clear Room snippet cache: ${e.message}")
        }
        val file = lookupCacheFile
        if (file != null && file.exists()) {
            withContext(Dispatchers.IO) {
                runCatching { file.delete() }
            }
        }
    }

    internal fun getCachedLookup(cacheKey: String): LookupAiResult? {
        if (translationCacheDao == null) {
            ensureDiskLookupCacheLoaded()
        }
        return synchronized(lookupCacheLock) { lookupCache[cacheKey] }
    }

    internal suspend fun getCachedLookupAsync(
        cacheKey: String,
        normalizedQuery: String = "",
        targetLanguage: String = "",
        profile: String = "",
        simplify: Boolean = false,
        allowCrossContextMatch: Boolean = false
    ): LookupAiResult? {
        getCachedLookup(cacheKey)?.let { memHit ->
            runCatching { translationCacheDao?.recordHit(cacheKey) }
            return memHit
        }

        val dao = translationCacheDao ?: return null
        val entity = try {
            dao.getByKey(cacheKey)
                ?: if (allowCrossContextMatch && normalizedQuery.isNotBlank() && targetLanguage.isNotBlank()) {
                    dao.findBestMatch(
                        normalizedQuery = normalizedQuery,
                        targetLanguage = targetLanguage,
                        profile = profile,
                        simplify = simplify
                    ) ?: if (!normalizedQuery.contains(' ')) {
                        com.example.data.language.OfflineDictionary
                            .generateEnglishLemmaCandidates(normalizedQuery)
                            .take(4)
                            .firstNotNullOfOrNull { lemma ->
                                dao.findBestMatch(
                                    normalizedQuery = lemma,
                                    targetLanguage = targetLanguage,
                                    profile = profile,
                                    simplify = simplify
                                )
                            }
                    } else {
                        null
                    }
                } else {
                    null
                }
        } catch (e: Exception) {
            Log.w(TAG, "Room snippet cache read failed: ${e.message}")
            null
        } ?: return null

        val result = entity.toLookupAiResult()
        synchronized(lookupCacheLock) {
            lookupCache[cacheKey] = result
        }
        runCatching { dao.recordHit(entity.cacheKey) }
        return result
    }

    internal suspend fun putCachedLookup(
        cacheKey: String,
        result: LookupAiResult,
        sourceLanguage: String = "auto",
        targetLanguage: String = "bn",
        profile: String = "literary",
        simplify: Boolean = false
    ) {
        val dao = translationCacheDao
        if (dao == null) {
            ensureDiskLookupCacheLoaded()
        }
        val normalized = result.word.trim().lowercase()
        val snapshotJson: String? = synchronized(lookupCacheLock) {
            lookupCache[cacheKey] = result.copy(latencyMs = 1L)
            if (dao != null || lookupCacheFile == null) {
                null
            } else {
                val arr = JSONArray()
                lookupCache.entries.forEach { (k, v) ->
                    arr.put(
                        JSONObject().apply {
                            put("k", k)
                            put("w", v.word)
                            put("p", v.partOfSpeech)
                            put("t", v.translatedText)
                            put("m", JSONArray(v.coreMeanings))
                            put("n", v.literaryNote)
                            put("c", v.contextSentence)
                            put("r", v.pronunciation)
                        }
                    )
                }
                arr.toString()
            }
        }

        if (dao != null) {
            try {
                val now = System.currentTimeMillis()
                dao.upsert(
                    TranslationCacheEntity(
                        cacheKey = cacheKey,
                        normalizedQuery = normalized.take(240),
                        queryText = result.word.take(240),
                        sourceLanguage = sourceLanguage,
                        targetLanguage = targetLanguage,
                        profile = profile,
                        simplify = simplify,
                        partOfSpeech = result.partOfSpeech,
                        translatedText = result.translatedText,
                        coreMeaningsJson = serializeKeyPoints(result.coreMeanings),
                        literaryNote = result.literaryNote,
                        contextSentence = result.contextSentence,
                        pronunciation = result.pronunciation,
                        hitCount = 1,
                        createdAtMillis = now,
                        lastAccessedAtMillis = now
                    )
                )
                if (dao.countCachedSnippets() > MAX_ROOM_SNIPPET_CACHE_ENTRIES) {
                    dao.evictOldest(200)
                }
            } catch (e: Exception) {
                Log.w(TAG, "Failed to persist snippet to Room cache: ${e.message}")
            }
            return
        }

        val targetFile = lookupCacheFile ?: return
        if (snapshotJson != null) {
            withContext(Dispatchers.IO) {
                try {
                    targetFile.parentFile?.mkdirs()
                    val tmpFile = File(targetFile.parentFile, "${targetFile.name}.tmp")
                    tmpFile.writeText(snapshotJson, Charsets.UTF_8)
                    if (!tmpFile.renameTo(targetFile)) {
                        targetFile.writeText(snapshotJson, Charsets.UTF_8)
                        tmpFile.delete()
                    }
                } catch (e: Exception) {
                    Log.w(TAG, "Failed to persist lookup cache: ${e.message}")
                }
            }
        }
    }

    private fun TranslationCacheEntity.toLookupAiResult(): LookupAiResult = LookupAiResult(
        word = queryText,
        partOfSpeech = partOfSpeech,
        translatedText = translatedText,
        coreMeanings = parseKeyPoints(coreMeaningsJson),
        literaryNote = literaryNote,
        contextSentence = contextSentence,
        pronunciation = pronunciation,
        latencyMs = 1L
    )

    fun recordCacheHit() {
        _perfMetrics.update { it.copy(cacheHits = it.cacheHits + 1) }
    }

    fun recordCacheMiss() {
        _perfMetrics.update { it.copy(cacheMisses = it.cacheMisses + 1) }
    }

    internal fun isQuotaError(t: Throwable): Boolean {
        if (t is QuotaExceededException) return true
        val msg = (t.message ?: t.localizedMessage ?: "").lowercase()
        return msg.contains("quota") ||
            msg.contains("resource_exhausted") ||
            msg.contains("rate-limit") ||
            msg.contains("rate limit") ||
            msg.contains("429") ||
            msg.contains("too many requests")
    }

    internal fun isDailyQuotaExhaustedError(t: Throwable): Boolean {
        val msg = (t.message ?: t.localizedMessage ?: "").lowercase()
        return msg.contains("per day") ||
            msg.contains("daily") ||
            msg.contains("requests_per_day") ||
            msg.contains("rpd") ||
            msg.contains("billing")
    }

    internal fun isModelUnavailableError(t: Throwable): Boolean {
        val msg = (t.message ?: t.localizedMessage ?: "").lowercase()
        return msg.contains("404") ||
            msg.contains("not found") ||
            msg.contains("not supported") ||
            msg.contains("unsupported") ||
            msg.contains("invalid model") ||
            msg.contains("does not exist") ||
            msg.contains("no longer available") ||
            msg.contains("shut down") ||
            msg.contains("deprecated")
    }

    internal fun recordTtsTransientCooldown(
        modelName: String,
        isQuota: Boolean,
        isDailyQuota: Boolean = false,
        nowMs: Long = System.currentTimeMillis()
    ): Long {
        val prevCount = ttsConsecutiveFailures[modelName] ?: 0
        val nextCount = (prevCount + 1).coerceAtMost(5)
        ttsConsecutiveFailures[modelName] = nextCount
        val cooldownMs = when {
            isDailyQuota -> 300_000L // 5 minutes for explicit daily quota
            isQuota -> when (nextCount) {
                1 -> 12_000L
                2 -> 24_000L
                3 -> 40_000L
                else -> 60_000L
            }
            else -> when (nextCount) {
                1 -> 6_000L
                else -> 12_000L
            }
        }
        ttsModelCooldownUntilMs[modelName] = nowMs + cooldownMs
        if (isQuota) {
            ttsGentlePacingUntilMs = maxOf(ttsGentlePacingUntilMs, nowMs + 120_000L)
        }
        return cooldownMs
    }

    internal fun clearTtsModelCooldown(modelName: String) {
        ttsModelCooldownUntilMs.remove(modelName)
        ttsConsecutiveFailures.remove(modelName)
    }

    internal fun isTtsModelOnCooldown(
        modelName: String,
        nowMs: Long = System.currentTimeMillis()
    ): Boolean {
        val until = ttsModelCooldownUntilMs[modelName] ?: return false
        if (nowMs >= until) {
            ttsModelCooldownUntilMs.remove(modelName)
            return false
        }
        return true
    }

    internal fun soonestTtsCooldownRemainingMs(
        candidateNames: List<String>,
        nowMs: Long = System.currentTimeMillis()
    ): Long {
        val eligible = candidateNames.filter { it !in unavailableTtsModels }
        if (eligible.isEmpty()) return Long.MAX_VALUE
        var soonest = Long.MAX_VALUE
        for (name in eligible) {
            val until = ttsModelCooldownUntilMs[name]
            if (until == null || nowMs >= until) {
                if (until != null) ttsModelCooldownUntilMs.remove(name)
                return 0L
            }
            val remaining = until - nowMs
            if (remaining < soonest) soonest = remaining
        }
        return soonest
    }

    fun isGeminiByokActiveForTts(): Boolean {
        val cfg = byokStore?.currentConfig() ?: return false
        return cfg.mode == AiProviderMode.GOOGLE_GEMINI && cfg.hasGeminiKey
    }

    fun hasSavedGeminiByokKey(): Boolean {
        return byokStore?.currentConfig()?.hasGeminiKey == true
    }

    fun getTtsCooldownRemainingMs(preferLiteModel: Boolean = false): Long {
        if (hasSavedGeminiByokKey()) return 0L
        val candidates = if (preferLiteModel) {
            listOf(MODEL_TTS_LITE, MODEL_TTS, MODEL_TTS_PREVIEW_FALLBACK)
        } else {
            listOf(MODEL_TTS, MODEL_TTS_LITE, MODEL_TTS_PREVIEW_FALLBACK)
        }.distinct()
        val rem = soonestTtsCooldownRemainingMs(candidates)
        return if (rem == Long.MAX_VALUE) -1L else rem
    }

    internal fun recordTextModelQuotaCooldown(
        modelName: String,
        isDailyQuota: Boolean = false,
        nowMs: Long = System.currentTimeMillis()
    ): Long {
        val cooldownMs = if (isDailyQuota) 180_000L else 45_000L
        textModelCooldownUntilMs[modelName] = nowMs + cooldownMs
        return cooldownMs
    }

    internal fun isTextModelOnCooldown(
        modelName: String,
        nowMs: Long = System.currentTimeMillis()
    ): Boolean {
        val until = textModelCooldownUntilMs[modelName] ?: return false
        if (nowMs >= until) {
            textModelCooldownUntilMs.remove(modelName)
            return false
        }
        return true
    }

    internal fun clearTextModelCooldown(modelName: String) {
        textModelCooldownUntilMs.remove(modelName)
    }

    internal fun isRetryableRateLimitOrTransient(t: Throwable): Boolean {
        if (t is BatchParseFallbackException || t is IllegalArgumentException) return false
        if (t is ByokApiException) {
            if (isDailyQuotaExhaustedError(t)) return false
            return t.httpStatusCode == 429 || t.httpStatusCode in listOf(500, 502, 503, 504)
        }
        if (isDailyQuotaExhaustedError(t)) return false
        if (isQuotaError(t)) return true
        if (t is TimeoutCancellationException || t is RequestTimeoutException) return true
        if (t is Exception && isTransientAiFailure(t)) return true
        val msg = listOfNotNull(t.message, t.localizedMessage, t.cause?.message, t.cause?.localizedMessage)
            .joinToString(" ")
            .lowercase()
        return msg.contains("timeout") ||
            msg.contains("timed out") ||
            msg.contains("temporarily unavailable") ||
            msg.contains("overloaded") ||
            msg.contains("connection reset") ||
            msg.contains("unexpected end of stream") ||
            msg.contains("eof") ||
            msg.contains("try again")
    }

    internal fun isTransientAiFailure(e: Exception): Boolean {
        if (e is RequestTimeoutException || e is QuotaExceededException) {
            return true
        }
        val combinedMessage = listOfNotNull(
            e.message,
            e.localizedMessage,
            e.cause?.message,
            e.cause?.localizedMessage
        ).joinToString(" ").lowercase()
        if ("app check" in combinedMessage || NON_TRANSIENT_HTTP_STATUS_REGEX.containsMatchIn(combinedMessage)) {
            return false
        }
        if (e is UnknownException) {
            // Firebase AI Logic wraps Ktor stream/EOF/socket/proxy transport glitches in UnknownException.
            // Treat as transient so the engine can retry unary/fallback models cleanly.
            return true
        }
        if (e is ServerException || isQuotaError(e)) {
            return TRANSIENT_HTTP_STATUS_REGEX.containsMatchIn(combinedMessage) ||
                TRANSIENT_SERVER_ERROR_PHRASES.any { phrase -> phrase in combinedMessage }
        }
        return false
    }

    internal fun isMaxTokensError(t: Throwable): Boolean {
        val chainMessages = generateSequence(t) { it.cause }
            .flatMap { listOfNotNull(it.message, it.localizedMessage).asSequence() }
            .joinToString(" ")
            .lowercase()
        val stopped = generateSequence(t) { it.cause }
            .filterIsInstance<ResponseStoppedException>()
            .firstOrNull()
        if (stopped != null) {
            val hitMaxTokensReason = runCatching {
                stopped.response.candidates.any { it.finishReason == FinishReason.MAX_TOKENS }
            }.getOrDefault(false)
            if (hitMaxTokensReason) return true
            return chainMessages.contains("max_tokens") ||
                chainMessages.contains("max tokens") ||
                chainMessages.isBlank()
        }
        return chainMessages.contains("reason: max_tokens") ||
            chainMessages.contains("max_tokens") ||
            chainMessages.contains("max tokens")
    }

    internal fun extractPartialTextFromResponseStopped(
        e: ResponseStoppedException,
        streamedBuffer: String
    ): String {
        val fromStream = streamedBuffer.trim()
        val fromResponse = runCatching { e.response.text.orEmpty().trim() }.getOrDefault("")
        return if (fromResponse.length > fromStream.length) fromResponse else fromStream
    }

    internal fun isSalvageablePartialOutput(text: String, expectsJson: Boolean): Boolean {
        val trimmed = text.trim()
        if (trimmed.isBlank()) return false
        if (!expectsJson) return trimmed.length >= 220
        val clean = extractCleanJsonObject(trimmed)
        return runCatching {
            JSONObject(clean)
            true
        }.getOrDefault(false)
    }

    internal fun formatFriendlyError(e: Exception, defaultMsg: String): Exception {
        if (isQuotaError(e)) {
            return Exception(
                "Gemini Free Tier daily quota reached. Please try again later, or tap \"Switch to Instant\" for instant translation."
            )
        }
        if (isFirebaseAppCheckOrInitError(e)) {
            return Exception(unconfiguredFirebaseAiMessage())
        }
        val raw = e.localizedMessage?.trim().orEmpty()
        return Exception(if (raw.isNotBlank() && raw.length <= 220) raw else defaultMsg)
    }

    internal fun buildLookupCacheKey(
        queryText: String,
        contextSentence: String,
        sourceLanguage: String,
        targetLanguage: String,
        profile: String,
        simplify: Boolean,
        glossaryMatches: List<GlossaryEntity> = emptyList()
    ): String {
        val normalizedQuery = queryText.trim().lowercase()
        val ctxHash = if (normalizedQuery.contains(' ')) 0 else contextSentence.trim().lowercase().hashCode()
        val glossarySig = if (glossaryMatches.isEmpty()) {
            ""
        } else {
            glossaryMatches
                .sortedBy { it.sourceTerm.lowercase() }
                .joinToString(",") { "${it.sourceTerm.lowercase()}=${it.targetTerm.lowercase()}" }
                .hashCode()
                .toString()
        }
        return "$normalizedQuery|$ctxHash|$sourceLanguage|$targetLanguage|$profile|$simplify|$glossarySig"
    }

    internal fun buildLiterarySystemInstruction(): String = """
        You are BoiPoka Studio v13's acclaimed published-book literary translator and bilingual lexicographer, specializing in English-to-Bangla (বাংলা) and 24-language literary translation.
        STRICT ACCURACY & BANGLA GRAMMAR RULES:
        1. Faithfully preserve exact meaning, subject-object roles, tense, voice, polarity (affirmative vs negative), numbers, dates, and named entities. Never omit, invert, or hallucinate any meaning.
        2. When translating into Bangla (বাংলা), ALWAYS use grammatically accurate Bengali case endings (বিভক্তি) and postpositions (অনুসর্গ: উদ্দেশে, প্রতি, জন্য, দ্বারা, থেকে, কাছে).
           - Example: "dedicated to X and to Y" MUST be translated as "X ও Y-এর উদ্দেশে উৎসর্গীকৃত" or "X ও Y-এর উদ্দেশে উৎসর্গ করা হলো" — NEVER drop "উদ্দেশে/প্রতি" (saying "নারীদের উৎসর্গ করা হলো" changes the meaning to sacrificing them!).
        3. Render fluid, natural, idiomatic published-book prose (like a master Bengali novelist) instead of stiff word-for-word literalism.
        4. Preserve poetic or culturally significant loanwords (e.g., "noor" -> "চোখের নূর" or "নয়নের আলো") with sensitivity and natural cadence.
        5. Always honor any Mandatory Document Glossary terms verbatim.
    """.trimIndent()

    private fun isFirebaseInitialized(): Boolean {
        if (!isBuiltInAiAvailable()) return false
        return try {
            FirebaseApp.getInstance()
            true
        } catch (_: Throwable) {
            false
        }
    }

    private fun isFirebaseAppCheckOrInitError(e: Throwable): Boolean {
        val msg = generateSequence(e) { it.cause }
            .mapNotNull { it.message }
            .joinToString(" ")
            .lowercase()
        return msg.contains("app check") ||
            msg.contains("appcheck") ||
            msg.contains("firebaseapp is not initialized") ||
            msg.contains("recaptcha") ||
            msg.contains("attestation")
    }

    private fun unconfiguredFirebaseAiMessage(): String =
        "এই Release APK-তে Built-in Firebase App Check অনুমোদিত নয়। Settings → AI থেকে আপনার ফ্রি Google Gemini বা OpenRouter API Key (BYOK) সেভ ও সিলেক্ট করুন—সব AI ফিচার সাথে সাথেই কাজ করবে।"

    private fun encodeBitmapToJpegBase64(bitmap: Bitmap, quality: Int = 82): String {
        val out = ByteArrayOutputStream()
        bitmap.compress(Bitmap.CompressFormat.JPEG, quality, out)
        return Base64.encodeToString(out.toByteArray(), Base64.NO_WRAP)
    }

    internal fun extractCleanJsonObject(raw: String): String {
        val trimmed = raw.trim()
        if (trimmed.startsWith("{") && trimmed.endsWith("}")) return trimmed
        val fenceStripped = trimmed
            .replace(Regex("^```(?:json|JSON)?\\s*"), "")
            .replace(Regex("\\s*```$"), "")
            .trim()
        if (fenceStripped.startsWith("{") && fenceStripped.endsWith("}")) return fenceStripped
        val start = fenceStripped.indexOf('{')
        val end = fenceStripped.lastIndexOf('}')
        return if (start >= 0 && end > start) {
            fenceStripped.substring(start, end + 1)
        } else {
            fenceStripped
        }
    }

    private suspend fun trySavedByokFallbackOrNull(
        systemInstruction: String,
        prompt: String,
        temperature: Float,
        maxOutputTokens: Int,
        expectJson: Boolean = false,
        imageBitmap: Bitmap? = null,
        disableThinking: Boolean = false
    ): String? {
        val store = byokStore ?: return null
        val cfg = store.currentConfig()
        val imageB64 = imageBitmap?.let { encodeBitmapToJpegBase64(it) }
        val geminiKey = store.getDecryptedGeminiKey().trim()
        if (geminiKey.isNotBlank()) {
            return ByokRestClient.generateWithGoogleGemini(
                apiKey = geminiKey,
                modelId = cfg.geminiModelId,
                systemInstruction = systemInstruction,
                prompt = prompt,
                temperature = temperature,
                maxOutputTokens = maxOutputTokens,
                disableThinking = disableThinking,
                expectJson = expectJson,
                imageJpegBase64 = imageB64
            )
        }
        val openRouterKey = store.getDecryptedOpenRouterKey().trim()
        if (openRouterKey.isNotBlank()) {
            return ByokRestClient.generateWithOpenRouter(
                apiKey = openRouterKey,
                modelId = cfg.openRouterModelId,
                systemInstruction = systemInstruction,
                prompt = prompt,
                temperature = temperature,
                maxOutputTokens = maxOutputTokens.coerceAtMost(8192),
                expectJson = expectJson,
                imageJpegBase64 = imageB64
            )
        }
        return null
    }

    private suspend fun trySavedByokFallbackOrThrow(
        systemInstruction: String,
        prompt: String,
        temperature: Float,
        maxOutputTokens: Int,
        expectJson: Boolean = false,
        imageBitmap: Bitmap? = null,
        disableThinking: Boolean = false
    ): String {
        return trySavedByokFallbackOrNull(
            systemInstruction = systemInstruction,
            prompt = prompt,
            temperature = temperature,
            maxOutputTokens = maxOutputTokens,
            expectJson = expectJson,
            imageBitmap = imageBitmap,
            disableThinking = disableThinking
        ) ?: throw IllegalStateException(unconfiguredFirebaseAiMessage())
    }

    /**
     * Quota fallback tier 2: when Built-in Gemini or Google Gemini BYOK hits HTTP 429 / quota limit,
     * transparently try OpenRouter's free model if the user has configured an OpenRouter key.
     */
    internal suspend fun tryOpenRouterQuotaFallbackOrNull(
        systemInstruction: String,
        prompt: String,
        temperature: Float,
        maxOutputTokens: Int,
        expectJson: Boolean = false,
        imageBitmap: Bitmap? = null
    ): String? {
        val store = byokStore ?: return null
        val cfg = store.currentConfig()
        val openRouterKey = store.getDecryptedOpenRouterKey().trim()
        if (openRouterKey.isBlank()) return null
        val modelId = cfg.openRouterModelId.ifBlank { AiModelConstants.DEFAULT_OPENROUTER_BYOK_MODEL }
        val imageB64 = imageBitmap?.let { encodeBitmapToJpegBase64(it) }
        return runCatching {
            val text = ByokRestClient.generateWithOpenRouter(
                apiKey = openRouterKey,
                modelId = modelId,
                systemInstruction = systemInstruction,
                prompt = prompt,
                temperature = temperature,
                maxOutputTokens = maxOutputTokens.coerceAtMost(8192),
                expectJson = expectJson,
                imageJpegBase64 = imageB64
            )
            _providerFallbackStatus.value = "Gemini কোটা পূর্ণ — স্বয়ংক্রিয়ভাবে OpenRouter ফ্রি মডেলে ($modelId) সুইচ করা হয়েছে।"
            text
        }.onFailure { err ->
            Log.w(TAG, "OpenRouter quota fallback failed: ${err.message}")
        }.getOrNull()
    }

    /**
     * Quota fallback tier 3: when Gemini and OpenRouter are both quota-limited, attempt offline
     * ML Kit translation for supported language pairs and report a clear Bangla status.
     */
    suspend fun tryOfflineMlKitTranslationFallback(
        sourceText: String,
        sourceLanguage: String,
        targetLanguage: String
    ): String? {
        val translator = offlineTranslator ?: return null
        if (sourceText.isBlank()) return null
        return runCatching {
            val translated = translator.translateIfDownloaded(
                text = sourceText,
                sourceLanguage = sourceLanguage,
                targetLanguage = targetLanguage
            )?.translatedText
            if (!translated.isNullOrBlank()) {
                _providerFallbackStatus.value = "অনলাইন AI কোটা পূর্ণ — অফলাইন ML Kit অনুবাদক ব্যবহার করা হচ্ছে।"
                translated
            } else {
                null
            }
        }.onFailure { err ->
            Log.w(TAG, "Offline ML Kit quota fallback failed: ${err.message}")
        }.getOrNull()
    }

    /**
     * Free-tier task routing (Summary / Translation / PDF Converter / General) via [SmartTaskRouter].
     *
     * Only Firebase Built-in AI (`gemini-helium` with `gemini-4-hydrogen` fallback) and the user's Google AI Studio key
     * (`gemini-3.8-flash` -> `gemini-3.5-flash-lite`) are ever called; no paid / OpenRouter model is used here.
     *  - SUMMARY:                 Firebase helium (+ hydrogen fallback) first, then BYOK Flash -> Flash-Lite.
     *  - TRANSLATION / PDF / GEN: BYOK Flash -> Flash-Lite first, then Firebase helium (+ hydrogen fallback) (only when the
     *                             "Smart Auto-Fallback (Built-in AI)" toggle is ON).
     * Any HTTP 429 / quota / network / model error moves silently on to the next route.
     *
     * @return the model text, or null when auto routing is OFF or no BYOK Google key is saved
     *   (the caller then keeps the legacy single-provider path, which is Built-in Firebase AI by default).
     */
    private fun isRouteCoolingDown(route: SmartRoute): Boolean {
        if (isTextModelOnCooldown(route.label)) return true
        if (route.provider == SmartProvider.GOOGLE_AI_STUDIO_BYOK &&
            ByokRestClient.isModelTemporarilySlow(route.modelId)
        ) {
            return true
        }
        return false
    }

    private fun recordRouteFailureCooldown(route: SmartRoute, e: Throwable) {
        if (isQuotaError(e) || DualApiOrchestrator.isModelTimeoutOrServerOverload(e)) {
            recordTextModelQuotaCooldown(route.label, isDailyQuotaExhaustedError(e))
            if (route.provider == SmartProvider.GOOGLE_AI_STUDIO_BYOK &&
                DualApiOrchestrator.isModelTimeoutOrServerOverload(e)
            ) {
                ByokRestClient.markModelTemporarilySlow(route.modelId)
            }
        }
    }

    private suspend fun runTaskRoutesOrNull(
        task: SmartTask,
        systemInstruction: String,
        prompt: String,
        temperature: Float,
        maxOutputTokens: Int,
        expectJson: Boolean = false,
        imageBitmap: Bitmap? = null,
        disableThinking: Boolean = false,
        preferLiteFirst: Boolean = false,
        perAttemptTimeoutMs: Long = 0L,
        builtInBlock: (suspend () -> String)? = null
    ): String? {
        val store = byokStore ?: return null
        val cfg = store.currentConfig()
        if (!cfg.autoTaskRouting) return null
        // Honor explicit OpenRouter selection instead of hijacking into Gemini/Firebase smart router
        if (cfg.mode == AiProviderMode.OPENROUTER && cfg.hasOpenRouterKey) return null
        val pool = currentGeminiKeyPoolOrNull() ?: return null

        val pipeline = SmartTaskRouter.resolveFreePipeline(
            task = task,
            hasByokGeminiKey = true,
            allowBuiltInFallback = cfg.autoFallbackToBuiltIn,
            firebaseAvailable = builtInBlock != null && isFirebaseInitialized(),
            preferLiteFirst = preferLiteFirst,
            preferredByokModelId = cfg.geminiModelId,
            preferBuiltInFirst = (cfg.mode == AiProviderMode.BUILT_IN)
        )
        if (pipeline.isEmpty()) return null

        val imageB64 = imageBitmap?.let { encodeBitmapToJpegBase64(it) }
        val result = try {
            SmartTaskRouter.executeFreeWithFallback(
                pipeline = pipeline,
                isCoolingDown = { isRouteCoolingDown(it) },
                onRouteFailed = { route, e ->
                    recordRouteFailureCooldown(route, e)
                    _providerFallbackStatus.value = "প্রধান মডেল ধীর বা ব্যস্ত — দ্রুত ফলব্যাক মডেলে সুইচ করা হচ্ছে..."
                    val status = (e as? ByokApiException)?.httpStatusCode
                    Log.w(TAG, "Free route ${task.name} via ${route.label} failed (HTTP ${status ?: "-"}): ${e.message}")
                }
            ) { route ->
                val text = when (route.provider) {
                    SmartProvider.GOOGLE_AI_STUDIO_BYOK -> pool.executeWithRotation(
                        rotateOnTimeoutOrServerError = false
                    ) { apiKey, _ ->
                        ByokRestClient.generateWithGoogleGemini(
                            apiKey = apiKey,
                            modelId = route.modelId,
                            systemInstruction = systemInstruction,
                            prompt = prompt,
                            temperature = temperature,
                            maxOutputTokens = maxOutputTokens,
                            disableThinking = disableThinking,
                            expectJson = expectJson,
                            imageJpegBase64 = imageB64,
                            timeoutMs = perAttemptTimeoutMs
                        )
                    }
                    SmartProvider.FIREBASE_BUILT_IN -> {
                        val block = builtInBlock ?: throw IllegalStateException("Built-in AI is not available.")
                        if (perAttemptTimeoutMs > 0L) {
                            withTimeout(perAttemptTimeoutMs + 4_000L) { block() }
                        } else {
                            block()
                        }
                    }
                }
                if (text.isBlank()) throw IllegalStateException("Empty response from ${route.label}")
                clearTextModelCooldown(route.label)
                if (route.provider == SmartProvider.GOOGLE_AI_STUDIO_BYOK) {
                    ByokRestClient.clearModelSlowMark(route.modelId)
                }
                text
            }
        } catch (ce: CancellationException) {
            throw ce
        } catch (e: Exception) {
            if (isQuotaError(e) || DualApiOrchestrator.isModelTimeoutOrServerOverload(e)) {
                tryOpenRouterQuotaFallbackOrNull(
                    systemInstruction = systemInstruction,
                    prompt = prompt,
                    temperature = temperature,
                    maxOutputTokens = maxOutputTokens,
                    expectJson = expectJson,
                    imageBitmap = imageBitmap
                )?.let { return it }
            }
            throw e
        }
        _providerFallbackStatus.value = if (result.failures.isEmpty()) {
            null
        } else {
            "প্রধান মডেল ব্যস্ত (কোটা/টাইমআউট) — স্বয়ংক্রিয়ভাবে ${result.route.label}-এ সুইচ করা হয়েছে।"
        }
        return result.value
    }

    /**
     * Live SSE Streaming provider router for Reader passage lookups, full-page translation, and audiobook TTS.
     * - Streams directly over OkHttp SSE on BYOK Google Gemini (using all up to 4 pooled keys) and OpenRouter.
     * - Fails fast on first-token stall without multiplying `4 keys × timeout`, switching immediately to Flash-Lite.
     * - Deduplicates partial output if a mid-stream retry/failover occurs by invoking [onStreamReset] before retrying.
     */
    private suspend fun runStreamingViaActiveProvider(
        systemInstruction: String,
        prompt: String,
        temperature: Float,
        maxOutputTokens: Int,
        disableThinking: Boolean = true,
        preferLiteFirst: Boolean = false,
        firstTokenTimeoutMs: Long = ByokRestClient.DEFAULT_FIRST_TOKEN_TIMEOUT_MS,
        totalStreamTimeoutMs: Long = ByokRestClient.DEFAULT_STREAM_TOTAL_TIMEOUT_MS,
        task: SmartTask = SmartTask.TRANSLATION,
        onStreamReset: suspend () -> Unit = {},
        onDelta: suspend (String) -> Unit,
        builtInStreamBlock: suspend (onDelta: suspend (String) -> Unit) -> String
    ): String {
        val store = byokStore
        val cfg = store?.currentConfig()

        // 1. Free-tier Smart Task Routing with multi-key Gemini rotation + live SSE
        if (store != null && cfg != null && cfg.autoTaskRouting &&
            !(cfg.mode == AiProviderMode.OPENROUTER && cfg.hasOpenRouterKey)
        ) {
            val pool = currentGeminiKeyPoolOrNull()
            if (pool != null) {
                val pipeline = SmartTaskRouter.resolveFreePipeline(
                    task = task,
                    hasByokGeminiKey = true,
                    allowBuiltInFallback = cfg.autoFallbackToBuiltIn,
                    firebaseAvailable = isFirebaseInitialized(),
                    preferLiteFirst = preferLiteFirst,
                    preferredByokModelId = cfg.geminiModelId,
                    preferBuiltInFirst = (cfg.mode == AiProviderMode.BUILT_IN)
                )
                if (pipeline.isNotEmpty()) {
                    var emittedBeforeAttempt = false
                    val result = try {
                        SmartTaskRouter.executeFreeWithFallback(
                            pipeline = pipeline,
                            isCoolingDown = { isRouteCoolingDown(it) },
                            onRouteFailed = { route, e ->
                                recordRouteFailureCooldown(route, e)
                                _providerFallbackStatus.value = "প্রধান মডেল ধীর বা ব্যস্ত — দ্রুত ফলব্যাক মডেলে সুইচ করা হচ্ছে..."
                                Log.w(TAG, "Streaming free route ${task.name} via ${route.label} failed: ${e.message}")
                            }
                        ) { route ->
                            if (emittedBeforeAttempt) {
                                onStreamReset()
                            }
                            var emittedThisAttempt = false
                            val guardedOnDelta: suspend (String) -> Unit = { delta ->
                                if (delta.isNotEmpty()) {
                                    emittedThisAttempt = true
                                    emittedBeforeAttempt = true
                                    onDelta(delta)
                                }
                            }
                            val text = when (route.provider) {
                                SmartProvider.GOOGLE_AI_STUDIO_BYOK -> pool.executeWithRotation(
                                    rotateOnTimeoutOrServerError = false
                                ) { apiKey, _ ->
                                    if (emittedThisAttempt) {
                                        onStreamReset()
                                        emittedThisAttempt = false
                                    }
                                    ByokRestClient.streamWithGoogleGemini(
                                        apiKey = apiKey,
                                        modelId = route.modelId,
                                        systemInstruction = systemInstruction,
                                        prompt = prompt,
                                        temperature = temperature,
                                        maxOutputTokens = maxOutputTokens,
                                        disableThinking = disableThinking,
                                        firstTokenTimeoutMs = firstTokenTimeoutMs,
                                        totalTimeoutMs = totalStreamTimeoutMs,
                                        onDelta = guardedOnDelta
                                    )
                                }
                                SmartProvider.FIREBASE_BUILT_IN -> withTimeout(totalStreamTimeoutMs) {
                                    builtInStreamBlock(guardedOnDelta)
                                }
                            }
                            if (text.isBlank()) throw IllegalStateException("Empty streamed response from ${route.label}")
                            clearTextModelCooldown(route.label)
                            if (route.provider == SmartProvider.GOOGLE_AI_STUDIO_BYOK) {
                                ByokRestClient.clearModelSlowMark(route.modelId)
                            }
                            text
                        }
                    } catch (ce: CancellationException) {
                        throw ce
                    } catch (e: Exception) {
                        val orKey = store.getDecryptedOpenRouterKey().trim()
                        if (orKey.isNotBlank() && (isQuotaError(e) || DualApiOrchestrator.isModelTimeoutOrServerOverload(e))) {
                            val modelId = cfg.openRouterModelId.ifBlank { AiModelConstants.DEFAULT_OPENROUTER_BYOK_MODEL }
                            val orResult = runCatching {
                                if (emittedBeforeAttempt) onStreamReset()
                                ByokRestClient.streamWithOpenRouter(
                                    apiKey = orKey,
                                    modelId = modelId,
                                    systemInstruction = systemInstruction,
                                    prompt = prompt,
                                    temperature = temperature,
                                    maxOutputTokens = maxOutputTokens.coerceAtMost(8192),
                                    lowReasoning = disableThinking,
                                    onDelta = onDelta
                                )
                            }.getOrNull()
                            if (!orResult.isNullOrBlank()) {
                                _providerFallbackStatus.value = "Gemini কোটা পূর্ণ — স্বয়ংক্রিয়ভাবে OpenRouter ($modelId)-এ সুইচ করা হয়েছে।"
                                return orResult
                            }
                        }
                        throw e
                    }
                    _providerFallbackStatus.value = if (result.failures.isEmpty()) {
                        null
                    } else {
                        "প্রধান মডেল ব্যস্ত (কোটা/টাইমআউট) — স্বয়ংক্রিয়ভাবে ${result.route.label}-এ সুইচ করা হয়েছে।"
                    }
                    return result.value
                }
            }
        }

        // 2. Explicit custom BYOK provider streaming (Gemini Key Pool with Model Ladder or OpenRouter SSE)
        if (store != null && cfg != null && cfg.isCustomProviderActive) {
            var emittedAny = false
            val guardedOnDelta: suspend (String) -> Unit = { delta ->
                if (delta.isNotEmpty()) {
                    emittedAny = true
                    onDelta(delta)
                }
            }
            val byokError: Exception = try {
                return when (cfg.mode) {
                    AiProviderMode.GOOGLE_GEMINI -> {
                        val pool = currentGeminiKeyPoolOrNull()
                            ?: throw IllegalStateException("Google Gemini BYOK key missing.")
                        val ladder = resolveGeminiFreeModelLadder(cfg.geminiModelId)
                        pool.executeWithModelLadder(models = ladder) { apiKey, _, modelId ->
                            if (emittedAny) {
                                onStreamReset()
                                emittedAny = false
                            }
                            ByokRestClient.streamWithGoogleGemini(
                                apiKey = apiKey,
                                modelId = modelId,
                                systemInstruction = systemInstruction,
                                prompt = prompt,
                                temperature = temperature,
                                maxOutputTokens = maxOutputTokens,
                                disableThinking = disableThinking,
                                firstTokenTimeoutMs = firstTokenTimeoutMs,
                                totalTimeoutMs = totalStreamTimeoutMs,
                                onDelta = guardedOnDelta
                            )
                        }
                    }
                    AiProviderMode.OPENROUTER -> {
                        val key = store.getDecryptedOpenRouterKey().trim()
                        if (key.isBlank()) throw IllegalStateException("OpenRouter BYOK key missing.")
                        ByokRestClient.streamWithOpenRouter(
                            apiKey = key,
                            modelId = cfg.openRouterModelId,
                            systemInstruction = systemInstruction,
                            prompt = prompt,
                            temperature = temperature,
                            maxOutputTokens = maxOutputTokens.coerceAtMost(8192),
                            lowReasoning = disableThinking,
                            onDelta = guardedOnDelta
                        )
                    }
                    AiProviderMode.BUILT_IN -> error("Unreachable")
                }
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                e
            }

            if (cfg.mode == AiProviderMode.GOOGLE_GEMINI && isQuotaError(byokError)) {
                val orKey = store.getDecryptedOpenRouterKey().trim()
                if (orKey.isNotBlank()) {
                    val modelId = cfg.openRouterModelId.ifBlank { AiModelConstants.DEFAULT_OPENROUTER_BYOK_MODEL }
                    val orResult = runCatching {
                        if (emittedAny) {
                            onStreamReset()
                            emittedAny = false
                        }
                        ByokRestClient.streamWithOpenRouter(
                            apiKey = orKey,
                            modelId = modelId,
                            systemInstruction = systemInstruction,
                            prompt = prompt,
                            temperature = temperature,
                            maxOutputTokens = maxOutputTokens.coerceAtMost(8192),
                            lowReasoning = disableThinking,
                            onDelta = guardedOnDelta
                        )
                    }.getOrNull()
                    if (!orResult.isNullOrBlank()) {
                        _providerFallbackStatus.value = "Gemini কোটা পূর্ণ — স্বয়ংক্রিয়ভাবে OpenRouter ($modelId)-এ সুইচ করা হয়েছে।"
                        return orResult
                    }
                }
            }

            val isPermanentByokError = (byokError is ByokApiException && byokError.httpStatusCode in listOf(401, 402, 403, 404)) ||
                !isRetryableRateLimitOrTransient(byokError)
            if (isPermanentByokError && cfg.autoFallbackToBuiltIn && isFirebaseInitialized()) {
                Log.w(TAG, "BYOK stream ${cfg.mode.id} failed; falling back to Built-in AI", byokError)
                if (emittedAny) onStreamReset()
                return builtInStreamBlock(onDelta)
            }
            throw byokError
        }

        // 3. Built-in Firebase AI streaming with BYOK fallback if uninitialized or App Check fails
        if (!isFirebaseInitialized()) {
            val pool = currentGeminiKeyPoolOrNull()
            if (pool != null) {
                return pool.executeWithRotation { apiKey, _ ->
                    ByokRestClient.streamWithGoogleGemini(
                        apiKey = apiKey,
                        modelId = cfg?.geminiModelId ?: ByokProviderStore.DEFAULT_GEMINI_BYOK_MODEL,
                        systemInstruction = systemInstruction,
                        prompt = prompt,
                        temperature = temperature,
                        maxOutputTokens = maxOutputTokens,
                        disableThinking = disableThinking,
                        onDelta = onDelta
                    )
                }
            }
            val orKey = store?.getDecryptedOpenRouterKey()?.trim().orEmpty()
            if (orKey.isNotBlank()) {
                return ByokRestClient.streamWithOpenRouter(
                    apiKey = orKey,
                    modelId = cfg?.openRouterModelId ?: ByokProviderStore.DEFAULT_OPENROUTER_BYOK_MODEL,
                    systemInstruction = systemInstruction,
                    prompt = prompt,
                    temperature = temperature,
                    maxOutputTokens = maxOutputTokens.coerceAtMost(8192),
                    lowReasoning = disableThinking,
                    onDelta = onDelta
                )
            }
            throw IllegalStateException(unconfiguredFirebaseAiMessage())
        }

        var emittedBuiltIn = false
        val guardedBuiltInDelta: suspend (String) -> Unit = { delta ->
            if (delta.isNotEmpty()) {
                emittedBuiltIn = true
                onDelta(delta)
            }
        }
        return try {
            val result = builtInStreamBlock(guardedBuiltInDelta)
            _providerFallbackStatus.value = null
            result
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            if (isQuotaError(e) || isFirebaseAppCheckOrInitError(e)) {
                val pool = currentGeminiKeyPoolOrNull()
                if (pool != null && isFirebaseAppCheckOrInitError(e)) {
                    if (emittedBuiltIn) onStreamReset()
                    return pool.executeWithRotation { apiKey, _ ->
                        ByokRestClient.streamWithGoogleGemini(
                            apiKey = apiKey,
                            modelId = cfg?.geminiModelId ?: ByokProviderStore.DEFAULT_GEMINI_BYOK_MODEL,
                            systemInstruction = systemInstruction,
                            prompt = prompt,
                            temperature = temperature,
                            maxOutputTokens = maxOutputTokens,
                            disableThinking = disableThinking,
                            onDelta = onDelta
                        )
                    }
                }
                val orKey = store?.getDecryptedOpenRouterKey()?.trim().orEmpty()
                if (orKey.isNotBlank()) {
                    val modelId = cfg?.openRouterModelId?.ifBlank { AiModelConstants.DEFAULT_OPENROUTER_BYOK_MODEL }
                        ?: AiModelConstants.DEFAULT_OPENROUTER_BYOK_MODEL
                    val fallbackText = runCatching {
                        if (emittedBuiltIn) onStreamReset()
                        ByokRestClient.streamWithOpenRouter(
                            apiKey = orKey,
                            modelId = modelId,
                            systemInstruction = systemInstruction,
                            prompt = prompt,
                            temperature = temperature,
                            maxOutputTokens = maxOutputTokens.coerceAtMost(8192),
                            lowReasoning = disableThinking,
                            onDelta = onDelta
                        )
                    }.getOrNull()
                    if (!fallbackText.isNullOrBlank()) {
                        _providerFallbackStatus.value = "Gemini কোটা পূর্ণ — স্বয়ংক্রিয়ভাবে OpenRouter ($modelId)-এ সুইচ করা হয়েছে।"
                        return fallbackText
                    }
                }
            }
            throw e
        }
    }

    /**
     * Universal AI provider router for all translation, lookup, summary, scanner, chat, recap, and quiz features.
     * - When BYOK (Google Gemini or OpenRouter) is active, routes directly to BYOK without touching Firebase App Check.
     * - When Built-in Firebase AI is active and hits uninitialized Firebase or invalid App Check on a sideloaded APK,
     *   automatically fails over to any saved BYOK key if present.
     */
    private suspend fun runViaActiveProvider(
        systemInstruction: String,
        prompt: String,
        temperature: Float,
        maxOutputTokens: Int,
        expectJson: Boolean = false,
        imageBitmap: Bitmap? = null,
        disableThinking: Boolean = false,
        preferLiteFirst: Boolean = false,
        perAttemptTimeoutMs: Long = 0L,
        task: SmartTask = SmartTask.GENERAL,
        builtInBlock: suspend () -> String
    ): String {
        runTaskRoutesOrNull(
            task = task,
            systemInstruction = systemInstruction,
            prompt = prompt,
            temperature = temperature,
            maxOutputTokens = maxOutputTokens,
            expectJson = expectJson,
            imageBitmap = imageBitmap,
            disableThinking = disableThinking,
            preferLiteFirst = preferLiteFirst,
            perAttemptTimeoutMs = perAttemptTimeoutMs,
            builtInBlock = builtInBlock
        )?.let { return it }

        val store = byokStore
        val cfg = store?.currentConfig()
        if (store != null && cfg != null && cfg.isCustomProviderActive) {
            val imageB64 = imageBitmap?.let { encodeBitmapToJpegBase64(it) }
            val byokError: Exception = try {
                return when (cfg.mode) {
                    AiProviderMode.GOOGLE_GEMINI -> {
                        val pool = currentGeminiKeyPoolOrNull()
                            ?: throw IllegalStateException("Google Gemini BYOK key missing.")
                        val ladder = resolveGeminiFreeModelLadder(cfg.geminiModelId)
                        pool.executeWithModelLadder(models = ladder) { apiKey, _, modelId ->
                            ByokRestClient.generateWithGoogleGemini(
                                apiKey = apiKey,
                                modelId = modelId,
                                systemInstruction = systemInstruction,
                                prompt = prompt,
                                temperature = temperature,
                                maxOutputTokens = maxOutputTokens,
                                disableThinking = disableThinking,
                                expectJson = expectJson,
                                imageJpegBase64 = imageB64,
                                timeoutMs = perAttemptTimeoutMs
                            )
                        }
                    }
                    AiProviderMode.OPENROUTER -> {
                        val key = store.getDecryptedOpenRouterKey().trim()
                        if (key.isBlank()) throw IllegalStateException("OpenRouter BYOK key missing.")
                        ByokRestClient.generateWithOpenRouter(
                            apiKey = key,
                            modelId = cfg.openRouterModelId,
                            systemInstruction = systemInstruction,
                            prompt = prompt,
                            temperature = temperature,
                            maxOutputTokens = maxOutputTokens.coerceAtMost(8192),
                            expectJson = expectJson,
                            imageJpegBase64 = imageB64
                        )
                    }
                    AiProviderMode.BUILT_IN -> error("Unreachable")
                }
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                e
            }

            if (cfg.mode == AiProviderMode.GOOGLE_GEMINI && isQuotaError(byokError)) {
                tryOpenRouterQuotaFallbackOrNull(
                    systemInstruction = systemInstruction,
                    prompt = prompt,
                    temperature = temperature,
                    maxOutputTokens = maxOutputTokens,
                    expectJson = expectJson,
                    imageBitmap = imageBitmap
                )?.let { return it }
            }

            val isPermanentByokError = (byokError is ByokApiException && byokError.httpStatusCode in listOf(401, 402, 403, 404)) ||
                !isRetryableRateLimitOrTransient(byokError)
            if (isPermanentByokError && cfg.autoFallbackToBuiltIn && isFirebaseInitialized()) {
                Log.w(TAG, "BYOK ${cfg.mode.id} failed; trying Built-in AI fallback", byokError)
                return try {
                    builtInBlock()
                } catch (builtInErr: CancellationException) {
                    throw builtInErr
                } catch (builtInErr: Exception) {
                    if (isFirebaseAppCheckOrInitError(builtInErr)) {
                        throw byokError
                    }
                    throw builtInErr
                }
            }
            throw byokError
        }

        if (!isFirebaseInitialized()) {
            return trySavedByokFallbackOrThrow(
                systemInstruction = systemInstruction,
                prompt = prompt,
                temperature = temperature,
                maxOutputTokens = maxOutputTokens,
                expectJson = expectJson,
                imageBitmap = imageBitmap,
                disableThinking = disableThinking
            )
        }

        return try {
            val result = builtInBlock()
            _providerFallbackStatus.value = null
            result
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            if (isQuotaError(e)) {
                tryOpenRouterQuotaFallbackOrNull(
                    systemInstruction = systemInstruction,
                    prompt = prompt,
                    temperature = temperature,
                    maxOutputTokens = maxOutputTokens,
                    expectJson = expectJson,
                    imageBitmap = imageBitmap
                )?.let { return it }
            }
            if (isFirebaseAppCheckOrInitError(e)) {
                val savedFallback = trySavedByokFallbackOrNull(
                    systemInstruction = systemInstruction,
                    prompt = prompt,
                    temperature = temperature,
                    maxOutputTokens = maxOutputTokens,
                    expectJson = expectJson,
                    imageBitmap = imageBitmap,
                    disableThinking = disableThinking
                )
                if (savedFallback != null) {
                    Log.w(TAG, "Built-in Firebase App Check failed; seamlessly succeeded via saved BYOK key.")
                    return savedFallback
                }
            }
            throw e
        }
    }

    private suspend fun <T> executeWithModelFallback(
        preferLite: Boolean,
        standardModel: GenerativeModel,
        liteModel: GenerativeModel,
        hydrogenFallbackModel: GenerativeModel? = null,
        primaryTimeoutMs: Long = PRIMARY_TIMEOUT_MS,
        fallbackTimeoutMs: Long = FALLBACK_TIMEOUT_MS,
        block: suspend (GenerativeModel) -> T
    ): T {
        val candidates = if (preferLite) {
            buildList {
                add(MODEL_LITE to liteModel)
                add(MODEL_STANDARD to standardModel)
                if (hydrogenFallbackModel != null) add(MODEL_HYDROGEN_FALLBACK to hydrogenFallbackModel)
            }
        } else {
            buildList {
                add(MODEL_STANDARD to standardModel)
                if (hydrogenFallbackModel != null) add(MODEL_HYDROGEN_FALLBACK to hydrogenFallbackModel)
                add(MODEL_LITE to liteModel)
            }
        }
        return executeWithModelChain(
            candidates = candidates,
            primaryTimeoutMs = primaryTimeoutMs,
            fallbackTimeoutMs = fallbackTimeoutMs,
            block = block
        )
    }

    internal suspend fun <T> executeWithModelChain(
        candidates: List<Pair<String, GenerativeModel>>,
        primaryTimeoutMs: Long = PRIMARY_TIMEOUT_MS,
        fallbackTimeoutMs: Long = FALLBACK_TIMEOUT_MS,
        block: suspend (GenerativeModel) -> T
    ): T {
        if (!isFirebaseInitialized()) {
            throw IllegalStateException(unconfiguredFirebaseAiMessage())
        }

        // Skip models previously flagged 404/unavailable when alternatives exist, and deprioritize cooldown models
        val nowMs = System.currentTimeMillis()
        val activePool = candidates.filter { (name, _) -> name !in unavailableTextModels }
            .ifEmpty { candidates }
        val prioritized = activePool.sortedBy { (name, _) -> if (isTextModelOnCooldown(name, nowMs)) 1 else 0 }
        var lastError: Exception? = null

        for ((index, pair) in prioritized.withIndex()) {
            val (modelName, model) = pair
            val attemptTimeoutMs = if (index == 0 && prioritized.size > 1) {
                primaryTimeoutMs
            } else {
                fallbackTimeoutMs
            }
            try {
                val result = withTimeout(attemptTimeoutMs) {
                    block(model)
                }
                clearTextModelCooldown(modelName)
                return result
            } catch (e: TimeoutCancellationException) {
                currentCoroutineContext().ensureActive()
                lastError = e
                if (index < prioritized.lastIndex) {
                    Log.w(TAG, "Model $modelName timed out after ${attemptTimeoutMs}ms; trying fallback model...", e)
                    continue
                }
                throw e
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                lastError = e
                if (isModelUnavailableError(e)) {
                    unavailableTextModels.add(modelName)
                    if (index < prioritized.lastIndex) {
                        Log.w(TAG, "Model $modelName returned 404/unavailable; automatically falling back to next candidate", e)
                        continue
                    }
                    throw e
                }
                if (isQuotaError(e)) {
                    recordTextModelQuotaCooldown(
                        modelName = modelName,
                        isDailyQuota = isDailyQuotaExhaustedError(e)
                    )
                }
                if (isTransientAiFailure(e) && index < prioritized.lastIndex) {
                    Log.w(TAG, "Model $modelName hit transient availability error; trying fallback model...", e)
                    continue
                }
                throw e
            }
        }
        throw lastError ?: IllegalStateException("AI request failed on all available models.")
    }

    private fun buildTranslationSchema(): Schema {
        val vocabItemSchema = Schema.obj(
            properties = mapOf(
                "word" to Schema.string(description = "Notable word or literary phrase from the page"),
                "partOfSpeech" to Schema.string(description = "Part of speech (noun, verb, adjective, idiom, etc.)"),
                "banglaMeaning" to Schema.string(description = "Contextual meaning in the requested target language"),
                "literaryNote" to Schema.string(description = "Short note on literary nuance or usage in the target language"),
                "contextSentence" to Schema.string(description = "Short sentence from the page illustrating the word"),
                "pronunciation" to Schema.string(description = "Simple phonetic pronunciation guide")
            )
        )
        return Schema.obj(
            properties = mapOf(
                "englishExcerpt" to Schema.string(description = "Clean extracted source text from the page"),
                "banglaTranslation" to Schema.string(description = "Complete, natural translation of the page in the requested target language"),
                "literaryNotes" to Schema.string(description = "Concise commentary explaining metaphors, idioms, or emotional tone in the target language"),
                "keyVocabulary" to Schema.array(
                    items = vocabItemSchema,
                    description = "4 to 6 notable difficult words or literary phrases from this page with target-language meanings"
                )
            )
        )
    }

    private fun buildSummarySchema(): Schema = Schema.obj(
        properties = mapOf(
            "headlineBangla" to Schema.string(description = "Evocative short headline for this single page in the target language"),
            "mood" to Schema.string(description = "1 to 3 word tone/mood tag for this page (e.g., Reflective, Melancholic, Urgent)"),
            "summaryBangla" to Schema.string(description = "Cohesive single-page summary in the target language matching the requested depth"),
            "keyPointsBangla" to Schema.array(
                items = Schema.string(),
                description = "3 to 5 concise bullet takeaways in the target language"
            ),
            "keyConcepts" to Schema.array(
                items = Schema.string(),
                description = "3 to 5 short key thematic concepts or terms from this page"
            ),
            "englishTakeaway" to Schema.string(description = "One concise anchor takeaway sentence in English")
        )
    )

    private fun buildTextOnlyTranslationSchema(): Schema {
        val vocabItemSchema = Schema.obj(
            properties = mapOf(
                "word" to Schema.string(description = "Notable word or literary phrase from the page"),
                "partOfSpeech" to Schema.string(description = "Part of speech (noun, verb, adjective, idiom, etc.)"),
                "banglaMeaning" to Schema.string(description = "Contextual meaning in the requested target language"),
                "literaryNote" to Schema.string(description = "Short note on literary nuance or usage in the target language"),
                "contextSentence" to Schema.string(description = "Short sentence from the page illustrating the word"),
                "pronunciation" to Schema.string(description = "Simple phonetic pronunciation guide")
            )
        )
        return Schema.obj(
            properties = mapOf(
                "banglaTranslation" to Schema.string(description = "Complete, natural translation of the page in the requested target language"),
                "literaryNotes" to Schema.string(description = "Concise commentary explaining metaphors, idioms, or emotional tone in the target language"),
                "keyVocabulary" to Schema.array(
                    items = vocabItemSchema,
                    description = "4 to 6 notable difficult words or literary phrases from this page with target-language meanings"
                )
            )
        )
    }

    private fun buildLookupSchema(): Schema = Schema.obj(
        properties = mapOf(
            "partOfSpeech" to Schema.string(description = "Part of speech (or 'passage' for multi-word text)"),
            "translatedText" to Schema.string(description = "Primary faithful translation in the target language"),
            "coreMeanings" to Schema.array(
                items = Schema.string(),
                description = "1 to 4 concise synonym/core meaning glosses in the target language"
            ),
            "literaryNote" to Schema.string(description = "One concise sentence on nuance, register, idiom, or usage in the target language"),
            "contextSentence" to Schema.string(description = "Short example sentence (only for single words; leave empty for passages)"),
            "pronunciation" to Schema.string(description = "Simple phonetic pronunciation guide (only for single words; empty for passages)")
        )
    )

    private fun buildTqcSchema(): Schema = Schema.obj(
        properties = mapOf(
            "meaningAccuracy" to Schema.integer(description = "0 to 100 meaning accuracy score, or -1 if insufficient context"),
            "contextualAccuracy" to Schema.integer(description = "0 to 100 contextual/tone accuracy score, or -1 if insufficient context"),
            "grammarFluency" to Schema.integer(description = "0 to 100 grammar and natural fluency score, or -1 if insufficient context"),
            "terminologyConsistency" to Schema.integer(description = "0 to 100 glossary/terminology consistency score, or -1 if insufficient context"),
            "completeness" to Schema.integer(description = "0 to 100 completeness score, or -1 if insufficient context"),
            "uncertain" to Schema.boolean(description = "True if context is insufficient for confident evaluation"),
            "hasGenuineError" to Schema.boolean(description = "True ONLY if there is a factual, meaning, omission, or terminology error"),
            "needsHumanReview" to Schema.boolean(description = "True if ambiguity or low confidence requires human verification"),
            "reviewedTranslation" to Schema.string(description = "Improved translation ONLY if genuinely better; otherwise repeat the initial translation"),
            "correctionType" to Schema.string(description = "One of: none, error, glossary, omission, style"),
            "notes" to Schema.array(
                items = Schema.string(),
                description = "1 to 3 short reviewer notes"
            )
        )
    )

    private val literarySystemContent by lazy {
        content { text(buildLiterarySystemInstruction()) }
    }

    private fun createTranslationModel(modelName: String, level: ThinkingLevel): GenerativeModel =
        Firebase.ai.generativeModel(
            modelName = modelName,
            generationConfig = generationConfig {
                responseMimeType = "application/json"
                responseSchema = buildTranslationSchema()
                maxOutputTokens = 8192
                thinkingConfig = thinkingConfig { thinkingLevel = level }
            },
            systemInstruction = literarySystemContent
        )

    private val translationModelStandard: GenerativeModel by lazy {
        createTranslationModel(MODEL_STANDARD, ThinkingLevel.LOW)
    }

    private val translationModelHydrogen: GenerativeModel by lazy {
        createTranslationModel(MODEL_HYDROGEN_FALLBACK, ThinkingLevel.LOW)
    }

    private val translationModelLite: GenerativeModel by lazy {
        createTranslationModel(MODEL_LITE, ThinkingLevel.MINIMAL)
    }

    private fun createTextTranslationModel(modelName: String, level: ThinkingLevel): GenerativeModel =
        Firebase.ai.generativeModel(
            modelName = modelName,
            generationConfig = generationConfig {
                responseMimeType = "application/json"
                responseSchema = buildTextOnlyTranslationSchema()
                maxOutputTokens = 8192
                thinkingConfig = thinkingConfig { thinkingLevel = level }
            },
            systemInstruction = literarySystemContent
        )

    private val textTranslationModelStandard: GenerativeModel by lazy {
        createTextTranslationModel(MODEL_STANDARD, ThinkingLevel.LOW)
    }

    private val textTranslationModelHydrogen: GenerativeModel by lazy {
        createTextTranslationModel(MODEL_HYDROGEN_FALLBACK, ThinkingLevel.LOW)
    }

    private val textTranslationModelLite: GenerativeModel by lazy {
        createTextTranslationModel(MODEL_LITE, ThinkingLevel.MINIMAL)
    }

    private fun createNotesVocabModel(modelName: String, level: ThinkingLevel): GenerativeModel =
        Firebase.ai.generativeModel(
            modelName = modelName,
            generationConfig = generationConfig {
                responseMimeType = "application/json"
                temperature = 0.2f
                maxOutputTokens = 1536
                thinkingConfig = thinkingConfig { thinkingLevel = level }
            },
            systemInstruction = content {
                text("You are BoiPoka Studio's vocabulary and literary note assistant. Return ONLY valid JSON with keys: literaryNotes (string), keyVocabulary (array of {word, partOfSpeech, banglaMeaning, literaryNote, contextSentence, pronunciation}).")
            }
        )

    private val notesVocabModelStandard: GenerativeModel by lazy {
        createNotesVocabModel(MODEL_STANDARD, ThinkingLevel.MINIMAL)
    }

    private val notesVocabModelHydrogen: GenerativeModel by lazy {
        createNotesVocabModel(MODEL_HYDROGEN_FALLBACK, ThinkingLevel.MINIMAL)
    }

    private val notesVocabModelLite: GenerativeModel by lazy {
        createNotesVocabModel(MODEL_LITE, ThinkingLevel.MINIMAL)
    }

    private fun createVisionOcrModel(modelName: String): GenerativeModel =
        Firebase.ai.generativeModel(
            modelName = modelName,
            generationConfig = generationConfig {
                temperature = 0.1f
                maxOutputTokens = 4096
            },
            systemInstruction = content {
                text("You are a high-accuracy book page OCR engine. Transcribe printed text faithfully with exact paragraph breaks and zero commentary.")
            }
        )

    private val visionOcrModelStandard: GenerativeModel by lazy {
        createVisionOcrModel(MODEL_STANDARD)
    }

    private val visionOcrModelHydrogen: GenerativeModel by lazy {
        createVisionOcrModel(MODEL_HYDROGEN_FALLBACK)
    }

    private val visionOcrModelLite: GenerativeModel by lazy {
        createVisionOcrModel(MODEL_LITE)
    }

    private val bookGradePdfSystemPromptText =
        "You are a master literary translator and book editor producing publication-grade translated editions of books across 24 world languages. " +
            "Translate faithfully, completely, and idiomatically into natural, rhythmic standard prose in the requested Target Language so it reads as if originally written by a master author in that language. " +
            "NEVER summarize, abridge, skip sentences, or add commentary. " +
            "Preserve paragraph breaks, dialogue quotation marks, chapter headings, lists, and factual accuracy. " +
            "Maintain consistent character names, appropriate register/honorifics (e.g., তুমি/আপনি/তুই in Bengali, formal/informal pronouns in other languages), and narrative continuity across pages. " +
            "Output ONLY the pure translated text in the requested Target Language with no markdown symbols (**, ##, ```) and no extra labels."

    private val bookGradePdfSystemInstruction = content {
        text(bookGradePdfSystemPromptText)
    }

    internal fun buildBookGradeSystemPrompt(
        sourceLanguage: String = "en",
        targetLanguage: String = "bn"
    ): String {
        val targetCanon = LanguageRegistry.canonicalize(targetLanguage)
        val sourceCanon = LanguageRegistry.canonicalize(sourceLanguage)
        val targetLabel = LanguageRegistry.displayName(targetCanon, includeNative = true)
        val sourceLabel = if (sourceCanon == LanguageRegistry.AUTO) {
            "the book's source language"
        } else {
            LanguageRegistry.displayName(sourceCanon, includeNative = true)
        }
        if (targetCanon == "bn") {
            return "You are a master Bengali literary translator and book editor producing publication-grade Bengali editions from $sourceLabel books. " +
                "Translate faithfully, completely, and idiomatically into natural, rhythmic standard Bengali (প্রমিত চলিত বাংলা) that reads as if originally written in Bengali. " +
                "NEVER summarize, abridge, skip sentences, or add commentary. " +
                "Preserve paragraph breaks, dialogue quotation marks (“...”), chapter headings, lists, and factual accuracy. " +
                "Maintain consistent character names, honorifics (তুমি/আপনি/তুই), and narrative continuity across pages. " +
                "Output ONLY the pure translated Bengali text with no markdown symbols (**, ##, ```) and no extra labels."
        }
        return "You are a master literary translator and book editor producing publication-grade $targetLabel editions from $sourceLabel books. " +
            "Translate faithfully, completely, and idiomatically into natural, rhythmic standard $targetLabel prose that reads as if originally written in $targetLabel. " +
            "NEVER summarize, abridge, skip sentences, or add commentary. " +
            "Preserve paragraph breaks, dialogue quotation marks, chapter headings, lists, and factual accuracy. " +
            "Maintain consistent character names, culturally appropriate pronouns/honorifics, and narrative continuity across pages. " +
            "Output ONLY the pure translated $targetLabel text with no markdown symbols (**, ##, ```) and no extra labels."
    }

    private suspend fun runBuiltInBookGradeProse(prompt: String, preferDeepStandardModel: Boolean): String =
        executeWithModelFallback(
            preferLite = !preferDeepStandardModel,
            standardModel = bookGradePdfModelStandard,
            liteModel = bookGradePdfModelLite,
            hydrogenFallbackModel = bookGradePdfModelHydrogen
        ) { model ->
            val buffer = StringBuilder()
            model.generateContentStream(prompt).collect { chunk ->
                buffer.append(chunk.text.orEmpty())
            }
            buffer.toString()
        }

    /**
     * Routes Book-Grade prose requests through the user's selected AI provider:
     * 1. Optional BYOK Google Gemini API Key (direct HTTPS with x-goog-api-key header)
     * 2. Optional BYOK OpenRouter API Key (direct HTTPS with Bearer token)
     * 3. Built-in Default Firebase AI Logic (`Firebase.ai`)
     *
     * If a BYOK provider hits a non-retryable auth/billing/model error (401/402/403/404) and
     * `autoFallbackToBuiltIn` is enabled, falls back seamlessly to Built-in Firebase AI Logic.
     */
    private suspend fun generateBookGradeProseViaActiveProvider(
        prompt: String,
        preferDeepStandardModel: Boolean,
        forceBuiltInFallback: Boolean = false,
        systemInstructionOverride: String = bookGradePdfSystemPromptText
    ): String {
        if (!forceBuiltInFallback) {
            runTaskRoutesOrNull(
                task = SmartTask.PDF_CONVERTER,
                systemInstruction = systemInstructionOverride,
                prompt = prompt,
                temperature = 0.28f,
                maxOutputTokens = 8192,
                builtInBlock = { runBuiltInBookGradeProse(prompt, preferDeepStandardModel) }
            )?.let { return it }
        }
        val store = byokStore
        val cfg = store?.currentConfig()
        if (!forceBuiltInFallback && store != null && cfg != null && cfg.isCustomProviderActive) {
            try {
                return when (cfg.mode) {
                    AiProviderMode.GOOGLE_GEMINI -> {
                        val key = store.getDecryptedGeminiKey()
                        if (key.isBlank()) throw IllegalStateException("Google Gemini BYOK key missing.")
                        ByokRestClient.generateWithGoogleGemini(
                            apiKey = key,
                            modelId = cfg.geminiModelId,
                            systemInstruction = systemInstructionOverride,
                            prompt = prompt,
                            temperature = 0.28f,
                            maxOutputTokens = 8192
                        )
                    }
                    AiProviderMode.OPENROUTER -> {
                        val key = store.getDecryptedOpenRouterKey()
                        if (key.isBlank()) throw IllegalStateException("OpenRouter BYOK key missing.")
                        ByokRestClient.generateWithOpenRouter(
                            apiKey = key,
                            modelId = cfg.openRouterModelId,
                            systemInstruction = systemInstructionOverride,
                            prompt = prompt,
                            temperature = 0.28f,
                            maxOutputTokens = 4096
                        )
                    }
                    AiProviderMode.BUILT_IN -> error("Unreachable")
                }
            } catch (e: CancellationException) {
                throw e
            } catch (e: ByokApiException) {
                val isPermanentByokError = e.httpStatusCode in listOf(401, 402, 403, 404)
                if (isPermanentByokError && cfg.autoFallbackToBuiltIn && isFirebaseInitialized()) {
                    Log.w(TAG, "BYOK ${cfg.mode.id} returned HTTP ${e.httpStatusCode}; falling back to Built-in AI")
                } else {
                    throw e
                }
            } catch (e: Exception) {
                if (!isRetryableRateLimitOrTransient(e) && cfg.autoFallbackToBuiltIn && isFirebaseInitialized()) {
                    Log.w(TAG, "BYOK ${cfg.mode.id} non-retryable error; falling back to Built-in AI", e)
                } else {
                    throw e
                }
            }
        }

        if (!isFirebaseInitialized()) {
            return trySavedByokFallbackOrThrow(
                systemInstruction = systemInstructionOverride,
                prompt = prompt,
                temperature = 0.28f,
                maxOutputTokens = 8192
            )
        }

        return try {
            runBuiltInBookGradeProse(prompt, preferDeepStandardModel)
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            if (isFirebaseAppCheckOrInitError(e)) {
                trySavedByokFallbackOrNull(
                    systemInstruction = systemInstructionOverride,
                    prompt = prompt,
                    temperature = 0.28f,
                    maxOutputTokens = 8192
                )?.let { return it }
            }
            throw e
        }
    }

    /**
     * Returns true when the currently active AI provider supports large 1M+ context windows
     * (Built-in Gemini or BYOK Google Gemini, or Gemini models on OpenRouter).
     */
    fun isActiveProviderLargeContext(): Boolean {
        val cfg = byokStore?.currentConfig() ?: return true
        return when {
            !cfg.isCustomProviderActive -> true
            cfg.mode == AiProviderMode.GOOGLE_GEMINI -> true
            cfg.mode == AiProviderMode.OPENROUTER -> cfg.openRouterModelId.contains("gemini", ignoreCase = true)
            else -> true
        }
    }

    /**
     * Safe maximum character size for a single-call Pass 1 full-book scan.
     * Built-in Firebase AI Logic uses a mobile streaming proxy where oversized UTF-8 payloads
     * (e.g. 300+ page Bengali books > 1MB UTF-8) can trigger Ktor stream EOF / UnknownException;
     * capping Built-in single-call at 55k chars ensures longer books automatically use the fast,
     * reliable 25-page Beat-Sheet Pass 1 synthesis pipeline.
     */
    fun recommendedSinglePassCharLimit(): Int {
        val cfg = byokStore?.currentConfig()
        return when {
            cfg == null || !cfg.isCustomProviderActive -> 55_000
            cfg.mode == AiProviderMode.GOOGLE_GEMINI -> 450_000
            cfg.mode == AiProviderMode.OPENROUTER -> if (cfg.openRouterModelId.contains("gemini", ignoreCase = true)) 120_000 else 36_000
            else -> 55_000
        }
    }

    fun recommendedSectionRawCharLimit(): Int {
        val cfg = byokStore?.currentConfig()
        return if (cfg != null && cfg.isCustomProviderActive && cfg.mode == AiProviderMode.GOOGLE_GEMINI) {
            32_000
        } else {
            18_000
        }
    }

    fun hasOpenRouterKeyForSummary(): Boolean = hasOpenRouterLaneAvailable()

    private val geminiPoolLock = Any()
    private var cachedGeminiPoolKeys: List<String> = emptyList()
    private var cachedGeminiPool: GeminiKeyPool? = null

    fun activeGeminiKeyCount(): Int = byokStore?.getDecryptedGeminiKeys()?.size ?: 0

    internal fun currentGeminiKeyPoolOrNull(): GeminiKeyPool? {
        val keys = byokStore?.getDecryptedGeminiKeys().orEmpty()
        return synchronized(geminiPoolLock) {
            if (keys.isEmpty()) {
                cachedGeminiPoolKeys = emptyList()
                cachedGeminiPool = null
                return@synchronized null
            }
            val existing = cachedGeminiPool
            if (existing != null && cachedGeminiPoolKeys == keys) {
                existing
            } else {
                GeminiKeyPool(keys).also {
                    cachedGeminiPoolKeys = keys
                    cachedGeminiPool = it
                }
            }
        }
    }

    fun hasGeminiLaneAvailable(): Boolean {
        val hasByokGem = activeGeminiKeyCount() > 0
        return hasByokGem || isFirebaseInitialized()
    }

    fun activeTtsKeyCount(): Int = activeGeminiKeyCount()

    internal fun resolveGeminiFreeModelLadder(primaryModelId: String): List<String> {
        val cleanPrimary = primaryModelId.trim().ifBlank { ByokProviderStore.DEFAULT_GEMINI_BYOK_MODEL }
        return listOf(
            cleanPrimary,
            AiModelConstants.BYOK_FREE_FLASH_LITE,
            AiModelConstants.BYOK_FREE_FLASH
        )
            .filter { !AiModelConstants.isFirebaseOnlyBuiltInModel(it) }
            .distinctBy { it.lowercase() }
            .ifEmpty { listOf(AiModelConstants.BYOK_FREE_FLASH, AiModelConstants.BYOK_FREE_FLASH_LITE) }
    }

    fun hasOpenRouterLaneAvailable(): Boolean {
        return byokStore?.currentConfig()?.hasOpenRouterKey == true &&
            byokStore.getDecryptedOpenRouterKey().isNotBlank()
    }

    fun isDualApiParallelActive(): Boolean = hasGeminiLaneAvailable() && hasOpenRouterLaneAvailable()

    fun activeOpenRouterTier(
        slugOverride: String? = null,
        syncedPricing: Map<String, com.example.data.summary.ModelPricing> = emptyMap()
    ): OpenRouterModelTier {
        val slug = slugOverride?.trim()?.takeIf { it.isNotBlank() }
            ?: byokStore?.currentConfig()?.openRouterModelId.orEmpty()
        return DualApiOrchestrator.classifyOpenRouterTier(slug, syncedPricing)
    }

    fun createDualOrchestrator(
        openRouterSlugOverride: String? = null,
        syncedPricing: Map<String, com.example.data.summary.ModelPricing> = emptyMap()
    ): DualApiOrchestrator? {
        val gemAvail = hasGeminiLaneAvailable()
        val orAvail = hasOpenRouterLaneAvailable()
        if (!gemAvail && !orAvail) return null
        val gemKeyCount = activeGeminiKeyCount()
        val gemConcurrency = if (gemKeyCount > 0) {
            (gemKeyCount * DualApiOrchestrator.DEFAULT_GEMINI_CONCURRENCY).coerceAtMost(8)
        } else {
            1
        }
        val tier = activeOpenRouterTier(openRouterSlugOverride, syncedPricing)
        val orConcurrency = DualApiOrchestrator.recommendedOpenRouterConcurrency(tier)
        return DualApiOrchestrator(
            geminiAvailable = gemAvail,
            openRouterAvailable = orAvail,
            geminiMaxConcurrency = gemConcurrency,
            openRouterMaxConcurrency = orConcurrency,
            perAttemptTimeoutMs = 45_000L
        )
    }

    /**
     * Executes a single text prompt on the explicitly assigned [DualProviderLane] (`GEMINI` or `OPENROUTER`).
     * Used by [DualApiOrchestrator] workers in both Full Book Summary and PDF Converter.
     */
    suspend fun executeOnDualLane(
        lane: DualProviderLane,
        systemInstruction: String,
        prompt: String,
        temperature: Float = 0.35f,
        maxOutputTokens: Int = 8192,
        disableThinking: Boolean = true,
        expectJson: Boolean = false,
        openRouterOptions: SummaryCallOptions? = null,
        preferLiteFirst: Boolean = false,
        allowBuiltInFallbackOverride: Boolean? = null
    ): String {
        val startMs = System.currentTimeMillis()
        val store = byokStore
        val cfg = store?.currentConfig()
        val output = when (lane) {
            DualProviderLane.OPENROUTER -> {
                val orKey = store?.getDecryptedOpenRouterKey().orEmpty()
                if (orKey.isBlank()) throw IllegalStateException("OpenRouter API key is not configured.")
                val targetModel = openRouterOptions?.modelSlug?.trim()?.takeIf { it.isNotBlank() }
                    ?: cfg?.openRouterModelId
                    ?: ByokProviderStore.DEFAULT_OPENROUTER_BYOK_MODEL
                ByokRestClient.generateWithOpenRouter(
                    apiKey = orKey,
                    modelId = targetModel,
                    systemInstruction = systemInstruction,
                    prompt = prompt,
                    temperature = temperature,
                    maxOutputTokens = maxOutputTokens.coerceAtMost(8192),
                    expectJson = expectJson,
                    cacheSystemPrefix = openRouterOptions?.cacheStaticPrefix ?: false,
                    lowReasoning = openRouterOptions?.fastThinking ?: disableThinking
                )
            }
            DualProviderLane.GEMINI -> {
                val pool = currentGeminiKeyPoolOrNull()
                val allowBuiltIn = allowBuiltInFallbackOverride ?: (cfg?.autoFallbackToBuiltIn ?: true)
                if (pool != null) {
                    val baseLadder = resolveGeminiFreeModelLadder(
                        cfg?.geminiModelId ?: ByokProviderStore.DEFAULT_GEMINI_BYOK_MODEL
                    )
                    val modelLadder = if (preferLiteFirst) {
                        (listOf(AiModelConstants.BYOK_FREE_FLASH_LITE) + baseLadder).distinctBy { it.lowercase() }
                    } else {
                        baseLadder
                    }
                    try {
                        pool.executeWithModelLadder(models = modelLadder) { apiKey, _, modelId ->
                            ByokRestClient.generateWithGoogleGemini(
                                apiKey = apiKey,
                                modelId = modelId,
                                systemInstruction = systemInstruction,
                                prompt = prompt,
                                temperature = temperature,
                                maxOutputTokens = maxOutputTokens,
                                disableThinking = disableThinking,
                                expectJson = expectJson
                            )
                        }
                    } catch (e: CancellationException) {
                        throw e
                    } catch (e: Exception) {
                        if (allowBuiltIn && isFirebaseInitialized() && DualApiOrchestrator.isRateLimitOrServerBusy(e)) {
                            runBuiltInSummaryModelCall(
                                systemInstruction = systemInstruction,
                                prompt = prompt,
                                preferDeepStandardModel = !disableThinking,
                                temperature = temperature,
                                maxOutputTokens = maxOutputTokens
                            )
                        } else {
                            throw e
                        }
                    }
                } else if (isFirebaseInitialized()) {
                    runBuiltInSummaryModelCall(
                        systemInstruction = systemInstruction,
                        prompt = prompt,
                        preferDeepStandardModel = !disableThinking,
                        temperature = temperature,
                        maxOutputTokens = maxOutputTokens
                    )
                } else {
                    throw IllegalStateException("Gemini provider lane is unavailable.")
                }
            }
        }
        val elapsed = (System.currentTimeMillis() - startMs).coerceAtLeast(1L)
        _perfMetrics.update {
            it.copy(
                totalAiCalls = it.totalAiCalls + 1,
                lastTranslationMs = elapsed
            )
        }
        return output
    }

    /**
     * Long-form AI call for the 2-Pass Full Book Summary Engine.
     * Supports explicit OpenRouter [options] (Free & Paid models with prompt caching) with instant
     * automatic failover to Gemini on 429 / timeout / 5xx, as well as the free-tier Gemini pipeline.
     */
    suspend fun generateFullBookSummaryCall(
        systemInstruction: String,
        prompt: String,
        preferDeepStandardModel: Boolean = true,
        temperature: Float = 0.45f,
        maxOutputTokens: Int = 8192,
        options: SummaryCallOptions? = null
    ): String {
        val startMs = System.currentTimeMillis()
        val store = byokStore
        val cfg = store?.currentConfig()

        // When explicit OpenRouter SummaryCallOptions are provided and an OpenRouter key is saved,
        // execute via OpenRouter first with automatic cross-provider failover to Gemini on 429/timeout/5xx.
        if (options != null && hasOpenRouterLaneAvailable()) {
            try {
                return executeOnDualLane(
                    lane = DualProviderLane.OPENROUTER,
                    systemInstruction = systemInstruction,
                    prompt = prompt,
                    temperature = temperature,
                    maxOutputTokens = maxOutputTokens,
                    disableThinking = options.fastThinking,
                    openRouterOptions = options
                )
            } catch (ce: CancellationException) {
                throw ce
            } catch (e: Exception) {
                if (hasGeminiLaneAvailable() &&
                    (DualApiOrchestrator.isRetryableOrFailoverEligible(e) || e is ByokApiException && e.httpStatusCode == 402)
                ) {
                    Log.w(TAG, "OpenRouter summary call (${options.modelSlug}) failed (${e.message}); failing over to Gemini")
                    reportProviderFallbackStatus("OpenRouter ব্যস্ত — স্বয়ংক্রিয়ভাবে Gemini-তে ফলব্যাক করা হয়েছে")
                    return executeOnDualLane(
                        lane = DualProviderLane.GEMINI,
                        systemInstruction = systemInstruction,
                        prompt = prompt,
                        temperature = temperature,
                        maxOutputTokens = maxOutputTokens,
                        disableThinking = !preferDeepStandardModel
                    )
                }
                throw e
            }
        }

        // Free-tier Summary pipeline: Firebase gemini-helium (+ gemini-4-hydrogen fallback) first, then BYOK Flash -> Flash-Lite.
        runTaskRoutesOrNull(
            task = SmartTask.SUMMARY,
            systemInstruction = systemInstruction,
            prompt = prompt,
            temperature = temperature,
            maxOutputTokens = maxOutputTokens,
            disableThinking = !preferDeepStandardModel,
            builtInBlock = {
                runBuiltInSummaryModelCall(systemInstruction, prompt, preferDeepStandardModel, temperature, maxOutputTokens)
            }
        )?.let { routed ->
            val routedElapsed = (System.currentTimeMillis() - startMs).coerceAtLeast(1L)
            _perfMetrics.update {
                it.copy(
                    totalAiCalls = it.totalAiCalls + 1,
                    lastTranslationMs = routedElapsed
                )
            }
            return routed
        }

        // Legacy path: reached only when auto-routing is OFF or there is no BYOK Gemini key.
        val output: String = if (store != null && cfg != null && cfg.isCustomProviderActive) {
            try {
                when (cfg.mode) {
                    AiProviderMode.GOOGLE_GEMINI -> {
                        val key = store.getDecryptedGeminiKey()
                        if (key.isBlank()) throw IllegalStateException("Google Gemini BYOK key missing.")
                        ByokRestClient.generateWithGoogleGemini(
                            apiKey = key,
                            modelId = cfg.geminiModelId,
                            systemInstruction = systemInstruction,
                            prompt = prompt,
                            temperature = temperature,
                            maxOutputTokens = maxOutputTokens,
                            disableThinking = !preferDeepStandardModel
                        )
                    }
                    AiProviderMode.OPENROUTER -> {
                        val key = store.getDecryptedOpenRouterKey()
                        if (key.isBlank()) throw IllegalStateException("OpenRouter BYOK key missing.")
                        ByokRestClient.generateWithOpenRouter(
                            apiKey = key,
                            modelId = cfg.openRouterModelId,
                            systemInstruction = systemInstruction,
                            prompt = prompt,
                            temperature = temperature,
                            maxOutputTokens = maxOutputTokens.coerceAtMost(8192)
                        )
                    }
                    AiProviderMode.BUILT_IN -> error("Unreachable")
                }
            } catch (e: CancellationException) {
                throw e
            } catch (e: ByokApiException) {
                if (cfg.mode == AiProviderMode.GOOGLE_GEMINI && isQuotaError(e)) {
                    tryOpenRouterQuotaFallbackOrNull(
                        systemInstruction = systemInstruction,
                        prompt = prompt,
                        temperature = temperature,
                        maxOutputTokens = maxOutputTokens
                    )?.let { return it }
                }
                val isPermanentByokError = e.httpStatusCode in listOf(401, 402, 403, 404)
                if (isPermanentByokError && cfg.autoFallbackToBuiltIn && isFirebaseInitialized()) {
                    Log.w(TAG, "Summary BYOK ${cfg.mode.id} HTTP ${e.httpStatusCode}; falling back to Built-in AI")
                    runBuiltInSummaryModelCall(systemInstruction, prompt, preferDeepStandardModel, temperature, maxOutputTokens)
                } else {
                    throw e
                }
            } catch (e: Exception) {
                if (cfg.mode == AiProviderMode.GOOGLE_GEMINI && isQuotaError(e)) {
                    tryOpenRouterQuotaFallbackOrNull(
                        systemInstruction = systemInstruction,
                        prompt = prompt,
                        temperature = temperature,
                        maxOutputTokens = maxOutputTokens
                    )?.let { return it }
                }
                if (!isRetryableRateLimitOrTransient(e) && cfg.autoFallbackToBuiltIn && isFirebaseInitialized()) {
                    Log.w(TAG, "Summary BYOK ${cfg.mode.id} non-retryable error; falling back to Built-in AI", e)
                    runBuiltInSummaryModelCall(systemInstruction, prompt, preferDeepStandardModel, temperature, maxOutputTokens)
                } else {
                    throw e
                }
            }
        } else if (!isFirebaseInitialized()) {
            trySavedByokFallbackOrThrow(
                systemInstruction = systemInstruction,
                prompt = prompt,
                temperature = temperature,
                maxOutputTokens = maxOutputTokens
            )
        } else {
            try {
                val res = runBuiltInSummaryModelCall(systemInstruction, prompt, preferDeepStandardModel, temperature, maxOutputTokens)
                _providerFallbackStatus.value = null
                res
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                if (isQuotaError(e)) {
                    tryOpenRouterQuotaFallbackOrNull(
                        systemInstruction = systemInstruction,
                        prompt = prompt,
                        temperature = temperature,
                        maxOutputTokens = maxOutputTokens
                    )?.let { return it }
                }
                if (isFirebaseAppCheckOrInitError(e)) {
                    trySavedByokFallbackOrNull(
                        systemInstruction = systemInstruction,
                        prompt = prompt,
                        temperature = temperature,
                        maxOutputTokens = maxOutputTokens
                    ) ?: throw e
                } else {
                    throw e
                }
            }
        }

        val elapsed = (System.currentTimeMillis() - startMs).coerceAtLeast(1L)
        _perfMetrics.update {
            it.copy(
                totalAiCalls = it.totalAiCalls + 1,
                lastTranslationMs = elapsed
            )
        }
        return output
    }

    internal fun computeMaxTokensEscalationPlan(initialBudget: Int): List<Int> {
        val step0 = initialBudget.coerceIn(1024, 16384)
        val step1 = (step0 * 2).coerceIn(8192, 16384)
        val step2 = 16384
        return listOf(step0, step1, step2)
    }

    private suspend fun runBuiltInSummaryModelCall(
        systemInstruction: String,
        prompt: String,
        preferDeepStandardModel: Boolean,
        temperature: Float,
        maxOutputTokens: Int
    ): String {
        if (!isFirebaseInitialized()) {
            return trySavedByokFallbackOrThrow(
                systemInstruction = systemInstruction,
                prompt = prompt,
                temperature = temperature,
                maxOutputTokens = maxOutputTokens
            )
        }
        val expectsJson = systemInstruction.contains("JSON", ignoreCase = true)
        val sysContent = systemInstruction.trim().takeIf { it.isNotBlank() }?.let { sys ->
            content { text(sys) }
        }

        suspend fun invokeWithBudget(
            budget: Int,
            forceLiteMinimal: Boolean,
            acceptPartialOnMaxTokens: Boolean
        ): String {
            val stdModel = Firebase.ai.generativeModel(
                modelName = MODEL_STANDARD,
                generationConfig = generationConfig {
                    this.temperature = temperature
                    this.maxOutputTokens = budget
                    thinkingConfig = thinkingConfig { thinkingLevel = ThinkingLevel.LOW }
                },
                systemInstruction = sysContent
            )
            val hydrogenModel = Firebase.ai.generativeModel(
                modelName = MODEL_HYDROGEN_FALLBACK,
                generationConfig = generationConfig {
                    this.temperature = temperature
                    this.maxOutputTokens = budget
                    thinkingConfig = thinkingConfig { thinkingLevel = ThinkingLevel.LOW }
                },
                systemInstruction = sysContent
            )
            val flashModel = Firebase.ai.generativeModel(
                modelName = MODEL_FLASH,
                generationConfig = generationConfig {
                    this.temperature = temperature
                    this.maxOutputTokens = budget
                    thinkingConfig = thinkingConfig { thinkingLevel = ThinkingLevel.LOW }
                },
                systemInstruction = sysContent
            )
            val liteModel = Firebase.ai.generativeModel(
                modelName = MODEL_LITE,
                generationConfig = generationConfig {
                    this.temperature = temperature
                    this.maxOutputTokens = budget
                    thinkingConfig = thinkingConfig { thinkingLevel = ThinkingLevel.MINIMAL }
                },
                systemInstruction = sysContent
            )
            val candidates = if (!preferDeepStandardModel || forceLiteMinimal) {
                // Non-deep calls (e.g. Pass 1 beat sheets) prioritize MINIMAL-thinking Lite first
                listOf(MODEL_LITE to liteModel, MODEL_FLASH to flashModel, MODEL_STANDARD to stdModel, MODEL_HYDROGEN_FALLBACK to hydrogenModel)
            } else {
                listOf(MODEL_STANDARD to stdModel, MODEL_HYDROGEN_FALLBACK to hydrogenModel, MODEL_FLASH to flashModel, MODEL_LITE to liteModel)
            }
            return executeWithModelChain(
                candidates = candidates,
                primaryTimeoutMs = 45_000L,
                fallbackTimeoutMs = 55_000L
            ) { model ->
                val buffer = StringBuilder()
                try {
                    model.generateContentStream(prompt).collect { chunk ->
                        buffer.append(chunk.text.orEmpty())
                    }
                    val streamed = buffer.toString()
                    if (streamed.isNotBlank()) return@executeWithModelChain streamed
                    // Fallback to unary call if stream yielded no text chunks
                    model.generateContent(prompt).text.orEmpty()
                } catch (e: CancellationException) {
                    throw e
                } catch (e: ResponseStoppedException) {
                    val partial = extractPartialTextFromResponseStopped(e, buffer.toString())
                    if (acceptPartialOnMaxTokens && isMaxTokensError(e) && isSalvageablePartialOutput(partial, expectsJson)) {
                        Log.w(TAG, "Stream hit MAX_TOKENS at budget=$budget after ${partial.length} chars; salvaging usable partial output")
                        return@executeWithModelChain partial
                    }
                    throw e
                } catch (e: UnknownException) {
                    // Known Firebase AI Logic Ktor SSE chunking/EOF glitch on long responses:
                    // cleanly retry once using unary generateContent() on the same model before failing over.
                    Log.w(TAG, "Stream hit UnknownException (cause=${e.cause?.javaClass?.simpleName}: ${e.cause?.message}); retrying unary generateContent()")
                    currentCoroutineContext().ensureActive()
                    try {
                        model.generateContent(prompt).text.orEmpty()
                    } catch (stopped: ResponseStoppedException) {
                        val partial = extractPartialTextFromResponseStopped(stopped, buffer.toString())
                        if (acceptPartialOnMaxTokens && isMaxTokensError(stopped) && isSalvageablePartialOutput(partial, expectsJson)) {
                            Log.w(TAG, "Unary retry hit MAX_TOKENS at budget=$budget; salvaging ${partial.length} chars")
                            return@executeWithModelChain partial
                        }
                        throw stopped
                    }
                }
            }
        }

        // Up to 2 automatic escalations of maxOutputTokens (cap 16384); final attempt forces MINIMAL-thinking Lite and salvages usable partial text
        val escalationBudgets = computeMaxTokensEscalationPlan(maxOutputTokens)
        var lastError: Exception? = null
        for ((escalationIdx, budget) in escalationBudgets.withIndex()) {
            val isLastAttempt = escalationIdx == escalationBudgets.lastIndex
            val forceLite = !preferDeepStandardModel || escalationIdx >= 2
            try {
                return invokeWithBudget(
                    budget = budget,
                    forceLiteMinimal = forceLite,
                    acceptPartialOnMaxTokens = isLastAttempt
                )
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                lastError = e
                if (!isMaxTokensError(e) || isLastAttempt) {
                    throw e
                }
                val nextBudget = escalationBudgets[escalationIdx + 1]
                Log.w(
                    TAG,
                    "Built-in summary hit MAX_TOKENS on step ${escalationIdx + 1}/3 (budget=$budget); escalating to budget=$nextBudget"
                )
                currentCoroutineContext().ensureActive()
            }
        }
        throw lastError ?: IllegalStateException("Built-in summary generation failed.")
    }

    private fun createBookGradePdfModel(modelName: String): GenerativeModel =
        Firebase.ai.generativeModel(
            modelName = modelName,
            generationConfig = generationConfig {
                temperature = 0.28f
                maxOutputTokens = 8192
                thinkingConfig = thinkingConfig { thinkingLevel = ThinkingLevel.MINIMAL }
            },
            systemInstruction = bookGradePdfSystemInstruction
        )

    private val bookGradePdfModelStandard: GenerativeModel by lazy {
        createBookGradePdfModel(MODEL_STANDARD)
    }

    private val bookGradePdfModelHydrogen: GenerativeModel by lazy {
        createBookGradePdfModel(MODEL_HYDROGEN_FALLBACK)
    }

    private val bookGradePdfModelLite: GenerativeModel by lazy {
        createBookGradePdfModel(MODEL_LITE)
    }

    private fun createSummaryModel(modelName: String, level: ThinkingLevel): GenerativeModel =
        Firebase.ai.generativeModel(
            modelName = modelName,
            generationConfig = generationConfig {
                responseMimeType = "application/json"
                responseSchema = buildSummarySchema()
                maxOutputTokens = 4096
                thinkingConfig = thinkingConfig { thinkingLevel = level }
            },
            systemInstruction = literarySystemContent
        )

    private val summaryModelStandard: GenerativeModel by lazy {
        createSummaryModel(MODEL_STANDARD, ThinkingLevel.LOW)
    }

    private val summaryModelHydrogen: GenerativeModel by lazy {
        createSummaryModel(MODEL_HYDROGEN_FALLBACK, ThinkingLevel.LOW)
    }

    private val summaryModelLite: GenerativeModel by lazy {
        createSummaryModel(MODEL_LITE, ThinkingLevel.MINIMAL)
    }

    private fun createLookupModel(modelName: String, level: ThinkingLevel): GenerativeModel =
        Firebase.ai.generativeModel(
            modelName = modelName,
            generationConfig = generationConfig {
                responseMimeType = "application/json"
                responseSchema = buildLookupSchema()
                maxOutputTokens = 4096
                thinkingConfig = thinkingConfig { thinkingLevel = level }
            },
            systemInstruction = literarySystemContent
        )

    private val lookupModelStandard: GenerativeModel by lazy {
        createLookupModel(MODEL_STANDARD, ThinkingLevel.LOW)
    }

    private val lookupModelHydrogen: GenerativeModel by lazy {
        createLookupModel(MODEL_HYDROGEN_FALLBACK, ThinkingLevel.LOW)
    }

    private val lookupModelLite: GenerativeModel by lazy {
        createLookupModel(MODEL_LITE, ThinkingLevel.MINIMAL)
    }

    private fun createPassageStreamModel(modelName: String): GenerativeModel =
        Firebase.ai.generativeModel(
            modelName = modelName,
            generationConfig = generationConfig {
                temperature = 0.25f
                thinkingConfig = thinkingConfig { thinkingLevel = ThinkingLevel.MINIMAL }
            },
            systemInstruction = literarySystemContent
        )

    private val passageStreamModelStandard: GenerativeModel by lazy {
        createPassageStreamModel(MODEL_STANDARD)
    }

    private val passageStreamModelHydrogen: GenerativeModel by lazy {
        createPassageStreamModel(MODEL_HYDROGEN_FALLBACK)
    }

    private val passageStreamModelLite: GenerativeModel by lazy {
        createPassageStreamModel(MODEL_LITE)
    }

    private fun createTqcModel(modelName: String, level: ThinkingLevel): GenerativeModel =
        Firebase.ai.generativeModel(
            modelName = modelName,
            generationConfig = generationConfig {
                responseMimeType = "application/json"
                responseSchema = buildTqcSchema()
                maxOutputTokens = 4096
                thinkingConfig = thinkingConfig { thinkingLevel = level }
            }
        )

    private val tqcModelStandard: GenerativeModel by lazy {
        createTqcModel(MODEL_STANDARD, ThinkingLevel.LOW)
    }

    private val tqcModelHydrogen: GenerativeModel by lazy {
        createTqcModel(MODEL_HYDROGEN_FALLBACK, ThinkingLevel.LOW)
    }

    private val tqcModelLite: GenerativeModel by lazy {
        createTqcModel(MODEL_LITE, ThinkingLevel.MINIMAL)
    }

    suspend fun translatePage(
        pageBitmap: Bitmap,
        bookTitle: String,
        pageNumber: Int,
        tone: String,
        sourceLanguage: String = "auto",
        targetLanguage: String = "bn",
        profile: String = "literary",
        aiSpeed: String = "balanced",
        previousPageContext: String = "",
        glossaryMatches: List<GlossaryEntity> = emptyList()
    ): Result<PageTranslationResult> {
        val startMs = System.currentTimeMillis()
        val scaledBitmap = scaleBitmapForAi(pageBitmap)
        val targetLabel = LanguageRegistry.displayName(targetLanguage, includeNative = true)
        val sourceLabel = if (sourceLanguage == LanguageRegistry.AUTO) {
            "Auto-detected source language"
        } else {
            LanguageRegistry.displayName(sourceLanguage, includeNative = true)
        }

        val toneDirective = when (tone) {
            "modern" -> "Modern Natural Prose (clear, contemporary, effortless reading flow)"
            "academic" -> "Academic Precise Register (terminology fidelity and analytical clarity)"
            else -> "Rich Literary Prose (preserve imagery, metaphors, emotional cadence, and literary beauty)"
        }
        val profileDirective = when (profile) {
            "high_accuracy" -> "High-Accuracy Profile: prioritize exact factual, numeric, and terminological faithfulness."
            "standard" -> "Standard Profile: balanced everyday clarity and faithful meaning."
            else -> "Literary Book Profile: book-grade natural literary style tailored for deep readers."
        }
        val glossarySection = buildGlossaryPromptBlock(glossaryMatches)
        val contextSection = if (previousPageContext.isNotBlank()) {
            "\nContext from previous page (maintain narrative continuity): $previousPageContext\n"
        } else {
            ""
        }

        val prompt = """
            You are BoiPoka Studio v13's master book-grade translator.
            Book: "$bookTitle", Page ${pageNumber + 1}.
            Source Language: $sourceLabel
            Target Language: $targetLabel (STRICTLY write the translation, literaryNotes, and keyVocabulary meanings in $targetLabel).
            Register: $toneDirective
            Profile: $profileDirective
            $glossarySection$contextSection
            Read the attached PDF page carefully (including scanned text if needed) and produce:
            1. Clean extracted source text from the page.
            2. A complete, faithful, context-aware translation in $targetLabel preserving paragraph breaks and numbers.
            3. Brief literary/cultural notes in $targetLabel highlighting idioms, imagery, or nuances.
            4. 4 to 6 notable difficult words or phrases from this page with accurate $targetLabel meanings, parts of speech, pronunciation, and short context sentences.
        """.trimIndent()

        val preferLite = aiSpeed == "fast"

        return try {
            val byokSystem = buildLiterarySystemInstruction() +
                "\nReturn ONLY valid JSON with keys: englishExcerpt (string), banglaTranslation (string), literaryNotes (string), keyVocabulary (array of {word, partOfSpeech, banglaMeaning, literaryNote, contextSentence, pronunciation})."
            val rawJson = runViaActiveProvider(
                task = SmartTask.TRANSLATION,
                systemInstruction = byokSystem,
                prompt = prompt,
                temperature = 0.25f,
                maxOutputTokens = 8192,
                expectJson = true,
                imageBitmap = scaledBitmap,
                disableThinking = preferLite
            ) {
                executeWithModelFallback(
                    preferLite = preferLite,
                    standardModel = translationModelStandard,
                    liteModel = translationModelLite,
                    hydrogenFallbackModel = translationModelHydrogen
                ) { model ->
                    val buffer = StringBuilder()
                    model.generateContentStream(
                        content {
                            image(scaledBitmap)
                            text(prompt)
                        }
                    ).collect { chunk ->
                        buffer.append(chunk.text.orEmpty())
                    }
                    buffer.toString()
                }
            }
            val elapsed = (System.currentTimeMillis() - startMs).coerceAtLeast(1L)
            if (rawJson.isBlank()) throw IllegalStateException("Gemini returned an empty translation response.")
            val json = JSONObject(extractCleanJsonObject(rawJson))
            val vocabArray = json.optJSONArray("keyVocabulary") ?: JSONArray()
            val words = buildList {
                for (i in 0 until vocabArray.length()) {
                    val item = vocabArray.optJSONObject(i) ?: continue
                    val word = item.optString("word").trim()
                    val meaning = item.optString("banglaMeaning").trim()
                    if (word.isNotBlank() && meaning.isNotBlank()) {
                        add(
                            SuggestedWord(
                                word = word.take(120),
                                partOfSpeech = item.optString("partOfSpeech").trim().take(40),
                                banglaMeaning = meaning.take(500),
                                literaryNote = item.optString("literaryNote").trim().take(1000),
                                contextSentence = item.optString("contextSentence").trim().take(1000),
                                pronunciation = item.optString("pronunciation").trim().take(120)
                            )
                        )
                    }
                }
            }

            _perfMetrics.update {
                it.copy(
                    totalAiCalls = it.totalAiCalls + 1,
                    lastTranslationMs = elapsed
                )
            }

            Result.success(
                PageTranslationResult(
                    englishExcerpt = json.optString("englishExcerpt").trim().take(8000),
                    banglaTranslation = json.optString("banglaTranslation").trim().take(12000),
                    literaryNotes = json.optString("literaryNotes").trim().take(3000),
                    suggestedWords = words,
                    latencyMs = elapsed
                )
            )
        } catch (e: TimeoutCancellationException) {
            Log.e(TAG, "Page translation timed out", e)
            Result.failure(Exception("Translation timed out after 60 seconds. Please check your connection and try again."))
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            Log.e(TAG, "Page translation failed", e)
            Result.failure(formatFriendlyError(e, "Failed to translate page. Please try again."))
        } finally {
            if (scaledBitmap !== pageBitmap && !scaledBitmap.isRecycled) {
                scaledBitmap.recycle()
            }
        }
    }

    suspend fun summarizePage(
        pageBitmap: Bitmap,
        bookTitle: String,
        pageNumber: Int,
        targetLanguage: String = "bn",
        depth: String = "concise",
        aiSpeed: String = "balanced"
    ): Result<PageSummaryResult> {
        val startMs = System.currentTimeMillis()
        val scaledBitmap = scaleBitmapForAi(pageBitmap)
        val targetLabel = LanguageRegistry.displayName(targetLanguage, includeNative = true)
        val depthDirective = if (depth == "detailed") {
            "DETAILED DEPTH: Provide a rich 6-8 sentence thorough analysis explaining plot/argument nuances, cause-effect, and subtext."
        } else {
            "CONCISE DEPTH: Provide a crisp 3-4 sentence focused summary capturing the core idea swiftly."
        }

        val prompt = """
            You are BoiPoka Studio v13's literary reading companion.
            Analyze ONLY this single PDF page (Book: "$bookTitle", Page ${pageNumber + 1}).
            Target Language: $targetLabel (STRICTLY write headlineBangla, summaryBangla, keyPointsBangla, and keyConcepts in $targetLabel).
            $depthDirective
            Produce:
            1. An evocative short headline in $targetLabel summarizing this page.
            2. A 1-3 word mood/tone label for this page.
            3. A cohesive summary in $targetLabel matching the requested depth.
            4. 3-5 concise bullet takeaways in $targetLabel.
            5. 3-5 key concepts or motifs from this page.
            6. One crisp English anchor takeaway sentence.
        """.trimIndent()

        val preferLite = aiSpeed == "fast"

        return try {
            val byokSystem = "You are BoiPoka Studio's literary reading companion. Return ONLY valid JSON with keys: headlineBangla (string), mood (string), summaryBangla (string), keyPointsBangla (array of strings), keyConcepts (array of strings), englishTakeaway (string)."
            val rawJson = runViaActiveProvider(
                systemInstruction = byokSystem,
                prompt = prompt,
                temperature = 0.3f,
                maxOutputTokens = 4096,
                expectJson = true,
                imageBitmap = scaledBitmap,
                disableThinking = preferLite
            ) {
                val response = executeWithModelFallback(
                    preferLite = preferLite,
                    standardModel = summaryModelStandard,
                    liteModel = summaryModelLite,
                    hydrogenFallbackModel = summaryModelHydrogen
                ) { model ->
                    model.generateContent(
                        content {
                            image(scaledBitmap)
                            text(prompt)
                        }
                    )
                }
                response.text.orEmpty()
            }
            val elapsed = (System.currentTimeMillis() - startMs).coerceAtLeast(1L)
            if (rawJson.isBlank()) throw IllegalStateException("Gemini returned an empty summary response.")
            val json = JSONObject(extractCleanJsonObject(rawJson))
            val pointsArray = json.optJSONArray("keyPointsBangla") ?: JSONArray()
            val points = (0 until pointsArray.length())
                .mapNotNull { pointsArray.optString(it).trim().takeIf(String::isNotBlank) }
                .take(10)
            val conceptsArray = json.optJSONArray("keyConcepts") ?: JSONArray()
            val concepts = (0 until conceptsArray.length())
                .mapNotNull { conceptsArray.optString(it).trim().takeIf(String::isNotBlank) }
                .take(8)

            _perfMetrics.update {
                it.copy(
                    totalAiCalls = it.totalAiCalls + 1,
                    lastTranslationMs = elapsed
                )
            }

            Result.success(
                PageSummaryResult(
                    headlineBangla = json.optString("headlineBangla").trim().take(300),
                    mood = json.optString("mood").trim().take(60),
                    summaryBangla = json.optString("summaryBangla").trim().take(4000),
                    keyPointsBangla = points,
                    keyConcepts = concepts,
                    englishTakeaway = json.optString("englishTakeaway").trim().take(500),
                    latencyMs = elapsed
                )
            )
        } catch (e: TimeoutCancellationException) {
            Log.e(TAG, "Page summarization timed out", e)
            Result.failure(Exception("Summarization timed out after 60 seconds. Please try again."))
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            Log.e(TAG, "Page summarization failed", e)
            Result.failure(formatFriendlyError(e, "Failed to summarize page. Please try again."))
        } finally {
            if (scaledBitmap !== pageBitmap && !scaledBitmap.isRecycled) {
                scaledBitmap.recycle()
            }
        }
    }

    /**
     * Text-First Fast Full-Page Translation (2-3x faster than image upload for digital PDFs).
     * Automatically skips echoing englishExcerpt since the app already extracted it cleanly.
     */
    suspend fun translatePageFromText(
        extractedText: String,
        bookTitle: String,
        pageNumber: Int,
        tone: String,
        sourceLanguage: String = "auto",
        targetLanguage: String = "bn",
        profile: String = "literary",
        aiSpeed: String = "balanced",
        previousPageContext: String = "",
        glossaryMatches: List<GlossaryEntity> = emptyList()
    ): Result<PageTranslationResult> {
        val cleanSource = extractedText.trim().take(7500)
        val startMs = System.currentTimeMillis()
        val targetLabel = LanguageRegistry.displayName(targetLanguage, includeNative = true)
        val sourceLabel = if (sourceLanguage == LanguageRegistry.AUTO) {
            "Auto-detected source language"
        } else {
            LanguageRegistry.displayName(sourceLanguage, includeNative = true)
        }
        val toneDirective = when (tone) {
            "modern" -> "Modern Natural Prose (clear, contemporary, effortless reading flow)"
            "academic" -> "Academic Precise Register (terminology fidelity and analytical clarity)"
            else -> "Rich Literary Prose (preserve imagery, metaphors, emotional cadence, and literary beauty)"
        }
        val profileDirective = when (profile) {
            "high_accuracy" -> "High-Accuracy Profile: prioritize exact factual, numeric, and terminological faithfulness."
            "standard" -> "Standard Profile: balanced everyday clarity and faithful meaning."
            else -> "Literary Book Profile: book-grade natural literary style tailored for deep readers."
        }
        val glossarySection = buildGlossaryPromptBlock(glossaryMatches)
        val contextSection = if (previousPageContext.isNotBlank()) {
            "\nPrevious page context (maintain narrative continuity): $previousPageContext\n"
        } else ""

        val prompt = """
            Book: "$bookTitle", Page ${pageNumber + 1}.
            Source: $sourceLabel -> Target: $targetLabel (write translation, literaryNotes, and keyVocabulary meanings STRICTLY in $targetLabel).
            Register: $toneDirective | $profileDirective
            $glossarySection$contextSection
            Page Text:
            "$cleanSource"
            
            Return JSON with:
            1. banglaTranslation: complete, faithful, natural translation preserving paragraph breaks and numbers.
            2. literaryNotes: 1-2 crisp sentences on notable imagery, idioms, or tone.
            3. keyVocabulary: 4-6 notable hard words/phrases with meanings, POS, pronunciation, and short context.
        """.trimIndent()

        val preferLite = aiSpeed != "deep"

        return try {
            val byokSystem = buildLiterarySystemInstruction() +
                "\nReturn ONLY valid JSON with keys: banglaTranslation (string), literaryNotes (string), keyVocabulary (array of {word, partOfSpeech, banglaMeaning, literaryNote, contextSentence, pronunciation})."
            val rawJson = runViaActiveProvider(
                task = SmartTask.TRANSLATION,
                systemInstruction = byokSystem,
                prompt = prompt,
                temperature = 0.25f,
                maxOutputTokens = 8192,
                expectJson = true,
                disableThinking = preferLite
            ) {
                executeWithModelFallback(
                    preferLite = preferLite,
                    standardModel = textTranslationModelStandard,
                    liteModel = textTranslationModelLite,
                    hydrogenFallbackModel = textTranslationModelHydrogen
                ) { model ->
                    val buffer = StringBuilder()
                    model.generateContentStream(prompt).collect { chunk ->
                        buffer.append(chunk.text.orEmpty())
                    }
                    buffer.toString()
                }
            }
            val elapsed = (System.currentTimeMillis() - startMs).coerceAtLeast(1L)
            if (rawJson.isBlank()) throw IllegalStateException("Gemini returned an empty translation response.")
            val json = JSONObject(extractCleanJsonObject(rawJson))
            val vocabArray = json.optJSONArray("keyVocabulary") ?: JSONArray()
            val words = buildList {
                for (i in 0 until vocabArray.length()) {
                    val item = vocabArray.optJSONObject(i) ?: continue
                    val word = item.optString("word").trim()
                    val meaning = item.optString("banglaMeaning").trim()
                    if (word.isNotBlank() && meaning.isNotBlank()) {
                        add(
                            SuggestedWord(
                                word = word.take(120),
                                partOfSpeech = item.optString("partOfSpeech").trim().take(40),
                                banglaMeaning = meaning.take(500),
                                literaryNote = item.optString("literaryNote").trim().take(1000),
                                contextSentence = item.optString("contextSentence").trim().take(1000),
                                pronunciation = item.optString("pronunciation").trim().take(120)
                            )
                        )
                    }
                }
            }

            _perfMetrics.update {
                it.copy(
                    totalAiCalls = it.totalAiCalls + 1,
                    lastTranslationMs = elapsed
                )
            }

            Result.success(
                PageTranslationResult(
                    englishExcerpt = cleanSource,
                    banglaTranslation = json.optString("banglaTranslation").trim().take(12000),
                    literaryNotes = json.optString("literaryNotes").trim().take(3000),
                    suggestedWords = words,
                    latencyMs = elapsed
                )
            )
        } catch (e: TimeoutCancellationException) {
            Log.e(TAG, "Text-first page translation timed out", e)
            Result.failure(Exception("Translation timed out after 60 seconds. Please check your connection and try again."))
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            Log.e(TAG, "Text-first page translation failed", e)
            Result.failure(formatFriendlyError(e, "Failed to translate page. Please try again."))
        }
    }

    /**
     * Stream-First Prose-Only Full-Page Translation (3x faster perceived speed, zero JSON overhead).
     * Emits clean literary target-language text progressively via [onStreamPartial] on BOTH
     * BYOK (Gemini Key Pool / OpenRouter SSE) and Built-in Firebase AI.
     * Call [extractPageNotesAndVocab] in the background afterwards for Hard Words & Literary Notes.
     */
    suspend fun translatePageFromTextStream(
        extractedText: String,
        bookTitle: String,
        pageNumber: Int,
        tone: String,
        sourceLanguage: String = "auto",
        targetLanguage: String = "bn",
        profile: String = "literary",
        aiSpeed: String = "balanced",
        previousPageContext: String = "",
        glossaryMatches: List<GlossaryEntity> = emptyList(),
        onStreamPartial: suspend (String) -> Unit = {}
    ): Result<PageTranslationResult> {
        val cleanSource = extractedText.trim().take(7500)
        if (cleanSource.isBlank()) {
            return Result.failure(IllegalArgumentException("Page text is empty."))
        }
        val startMs = System.currentTimeMillis()
        val sourceCanon = LanguageRegistry.canonicalize(sourceLanguage)
        val targetCanon = LanguageRegistry.canonicalize(targetLanguage)
        val targetLabel = LanguageRegistry.displayName(targetCanon, includeNative = true)
        val sourceLabel = if (sourceCanon == LanguageRegistry.AUTO) {
            "Auto-detected source language"
        } else {
            LanguageRegistry.displayName(sourceCanon, includeNative = true)
        }
        val toneDirective = buildBookPdfToneDirective(tone, targetCanon)
        val profileDirective = when (profile) {
            "high_accuracy" -> "Prioritize exact factual, numeric, and terminological faithfulness."
            "standard" -> "Balanced everyday clarity and faithful meaning."
            else -> "Publication-grade natural literary prose for deep readers."
        }
        val glossarySection = buildGlossaryPromptBlock(glossaryMatches)
        val contextSection = if (previousPageContext.isNotBlank()) {
            "\nPrevious page context (maintain narrative continuity): ${previousPageContext.takeLast(380)}\n"
        } else ""

        val prompt = """
            Book: "$bookTitle", Page ${pageNumber + 1}.
            Source: $sourceLabel -> Target: $targetLabel (STRICTLY write the entire translation in $targetLabel).
            Style: $toneDirective | $profileDirective
            $glossarySection$contextSection
            Output ONLY the complete, faithful, natural $targetLabel translation preserving paragraph breaks, headings, dialogue quotes, and numbers. No markdown (** or ##), no JSON, no notes, no headers.

            Source Text:
            $cleanSource
        """.trimIndent()

        val systemPrompt = buildBookGradeSystemPrompt(sourceCanon, targetCanon)
        val preferLite = aiSpeed != "deep"
        val preferLiteFirst = aiSpeed == "fast"

        return try {
            val streamBuf = StringBuilder()
            val rawText = withTimeout(34_000L) {
                runStreamingViaActiveProvider(
                    systemInstruction = systemPrompt,
                    prompt = prompt,
                    temperature = 0.25f,
                    maxOutputTokens = 8192,
                    disableThinking = preferLite,
                    preferLiteFirst = preferLiteFirst,
                    firstTokenTimeoutMs = 9_500L,
                    totalStreamTimeoutMs = 28_000L,
                    task = SmartTask.TRANSLATION,
                    onStreamReset = {
                        streamBuf.setLength(0)
                        onStreamPartial("")
                    },
                    onDelta = { delta ->
                        streamBuf.append(delta)
                        onStreamPartial(cleanBookGradeBanglaProse(streamBuf.toString()))
                    },
                    builtInStreamBlock = { onDelta ->
                        executeWithModelFallback(
                            preferLite = preferLite,
                            standardModel = bookGradePdfModelStandard,
                            liteModel = bookGradePdfModelLite,
                            hydrogenFallbackModel = bookGradePdfModelHydrogen,
                            primaryTimeoutMs = 15_000L,
                            fallbackTimeoutMs = 20_000L
                        ) { model ->
                            val localSb = StringBuilder()
                            model.generateContentStream(prompt).collect { chunk ->
                                val piece = chunk.text
                                if (!piece.isNullOrEmpty()) {
                                    localSb.append(piece)
                                    onDelta(piece)
                                }
                            }
                            localSb.toString()
                        }
                    }
                )
            }
            val cleaned = cleanBookGradeBanglaProse(rawText)
            if (cleaned.isBlank()) {
                throw IllegalStateException("AI returned an empty page translation.")
            }
            val elapsed = (System.currentTimeMillis() - startMs).coerceAtLeast(1L)
            _perfMetrics.update {
                it.copy(
                    totalAiCalls = it.totalAiCalls + 1,
                    lastTranslationMs = elapsed
                )
            }
            Result.success(
                PageTranslationResult(
                    englishExcerpt = cleanSource,
                    banglaTranslation = cleaned.take(12000),
                    literaryNotes = "",
                    suggestedWords = emptyList(),
                    latencyMs = elapsed
                )
            )
        } catch (e: TimeoutCancellationException) {
            currentCoroutineContext().ensureActive()
            Log.e(TAG, "Stream-first page translation timed out", e)
            Result.failure(Exception("পাতা অনুবাদে সার্ভারে বেশি সময় লাগছে (টাইমআউট)। অনুগ্রহ করে আবার চেষ্টা করুন।"))
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            Log.e(TAG, "Stream-first page translation failed", e)
            Result.failure(formatFriendlyError(e, "Failed to translate page. Please try again."))
        }
    }

    /**
     * Lightweight background call extracting Literary Notes and 4–5 Key Vocabulary items
     * after the main page translation has already streamed onto screen.
     */
    suspend fun extractPageNotesAndVocab(
        sourceText: String,
        translatedText: String,
        bookTitle: String,
        pageNumber: Int,
        targetLanguage: String = "bn"
    ): Result<Pair<String, List<SuggestedWord>>> {
        val cleanSource = sourceText.trim().take(3500)
        if (cleanSource.length < 25) return Result.success("" to emptyList())
        val targetLabel = LanguageRegistry.displayName(LanguageRegistry.canonicalize(targetLanguage), includeNative = true)
        val sys = "You are BoiPoka Studio's vocabulary and literary note assistant. Return ONLY valid JSON with keys: literaryNotes (string), keyVocabulary (array of {word, partOfSpeech, banglaMeaning, literaryNote, contextSentence, pronunciation})."
        val prompt = """
            Book: "$bookTitle", Page ${pageNumber + 1}.
            Target Language: $targetLabel (write literaryNotes and banglaMeaning strictly in $targetLabel).
            Source excerpt:
            "$cleanSource"
            Translation snippet:
            "${translatedText.trim().take(1200)}"
            Return JSON with:
            1. literaryNotes: 1–2 crisp sentences on notable imagery, idioms, or tone.
            2. keyVocabulary: 4–5 notable difficult words/phrases with meanings, POS, pronunciation, and short context sentence.
        """.trimIndent()

        return try {
            val rawJson = runViaActiveProvider(
                task = SmartTask.TRANSLATION,
                systemInstruction = sys,
                prompt = prompt,
                temperature = 0.2f,
                maxOutputTokens = 1536,
                expectJson = true,
                disableThinking = true
            ) {
                executeWithModelFallback(
                    preferLite = true,
                    standardModel = notesVocabModelStandard,
                    liteModel = notesVocabModelLite,
                    hydrogenFallbackModel = notesVocabModelHydrogen
                ) { model ->
                    model.generateContent(prompt).text.orEmpty()
                }
            }
            if (rawJson.isBlank()) return Result.success("" to emptyList())
            val json = JSONObject(extractCleanJsonObject(rawJson))
            val notes = json.optString("literaryNotes").trim().take(3000)
            val vocabArray = json.optJSONArray("keyVocabulary") ?: JSONArray()
            val words = buildList {
                for (i in 0 until vocabArray.length()) {
                    val item = vocabArray.optJSONObject(i) ?: continue
                    val word = item.optString("word").trim()
                    val meaning = item.optString("banglaMeaning").trim()
                    if (word.isNotBlank() && meaning.isNotBlank()) {
                        add(
                            SuggestedWord(
                                word = word.take(120),
                                partOfSpeech = item.optString("partOfSpeech").trim().take(40),
                                banglaMeaning = meaning.take(500),
                                literaryNote = item.optString("literaryNote").trim().take(1000),
                                contextSentence = item.optString("contextSentence").trim().take(1000),
                                pronunciation = item.optString("pronunciation").trim().take(120)
                            )
                        )
                    }
                }
            }
            Result.success(notes to words)
        } catch (ce: CancellationException) {
            throw ce
        } catch (e: Exception) {
            Log.w(TAG, "Background page notes/vocab extraction skipped: ${e.message}")
            Result.failure(e)
        }
    }

    /**
     * Dedicated Publisher-Grade Book Translation for 24-language PDF conversion (default: English -> Bangla).
     *
     * Uses Gemini 4 Hydrogen ([MODEL_STANDARD]) with automatic failover to [MODEL_LITE] (or optional BYOK),
     * injects matched Book + Global Glossary terms, carries rolling previous-page narrative
     * context for seamless pronoun/honorific continuity, and outputs pure clean book prose
     * with ZERO JSON/vocabulary token waste so even dense 600+ word pages translate in full.
     */
    suspend fun translatePageForBanglaBookPdf(
        extractedText: String,
        bookTitle: String,
        pageNumber: Int,
        tone: String = "literary",
        sourceLanguage: String = "en",
        targetLanguage: String = "bn",
        previousPageContext: String = "",
        glossaryMatches: List<GlossaryEntity> = emptyList(),
        preferDeepStandardModel: Boolean = true,
        forceBuiltInFallback: Boolean = false,
        onChunkProgress: (suspend (chunkIndexOneBased: Int, totalChunks: Int) -> Unit)? = null
    ): Result<String> {
        val cleanSource = extractedText.trim()
        if (cleanSource.isBlank()) {
            return Result.failure(IllegalArgumentException("Page text is empty."))
        }
        val startMs = System.currentTimeMillis()
        val sourceCanon = LanguageRegistry.canonicalize(sourceLanguage)
        val targetCanon = LanguageRegistry.canonicalize(targetLanguage)
        val sourceLabel = if (sourceCanon == LanguageRegistry.AUTO) {
            "Auto-detected source language"
        } else {
            LanguageRegistry.displayName(sourceCanon, includeNative = true)
        }
        val targetLabel = LanguageRegistry.displayName(targetCanon, includeNative = true)
        val toneDirective = buildBookPdfToneDirective(tone, targetCanon)
        val dynamicSystemPrompt = buildBookGradeSystemPrompt(sourceCanon, targetCanon)
        val glossarySection = buildGlossaryPromptBlock(glossaryMatches)
        val chunks = splitTextIntoBookChunks(cleanSource, BOOK_PDF_MAX_CHUNK_CHARS)

        return try {
            val translatedParts = ArrayList<String>(chunks.size)
            var rollingContext = previousPageContext.takeLast(420)

            for ((idx, chunkText) in chunks.withIndex()) {
                currentCoroutineContext().ensureActive()
                if (chunks.size > 1) {
                    onChunkProgress?.invoke(idx + 1, chunks.size)
                    if (idx > 0) {
                        delay(BOOK_PDF_SUBCHUNK_DELAY_MS)
                    }
                }
                val chunkLabel = if (chunks.size > 1) {
                    "Page ${pageNumber + 1} (Part ${idx + 1} of ${chunks.size})"
                } else {
                    "Page ${pageNumber + 1}"
                }
                val continuityHint = if (targetCanon == "bn") {
                    "character honorifics তুমি/আপনি, and pronoun continuity"
                } else {
                    "character register, honorifics, and pronoun continuity"
                }
                val continuitySection = if (rollingContext.isNotBlank()) {
                    "\nPrevious translated ending (strictly maintain narrative flow, $continuityHint):\n\"$rollingContext\"\n"
                } else ""

                val prompt = """
                    Book: "$bookTitle" — $chunkLabel
                    Source Language: $sourceLabel
                    Target Language: $targetLabel (STRICTLY write the ENTIRE translation in $targetLabel)
                    Style: $toneDirective
                    $glossarySection$continuitySection
                    Strict Book-Grade Requirements:
                    1. Translate EVERY sentence and paragraph below completely into publication-quality $targetLabel. Do NOT omit, skip, or summarize any sentence.
                    2. Keep natural $targetLabel sentence structure and idioms (avoid literal robotic source-language word order).
                    3. Preserve exact paragraph breaks (blank line between paragraphs), chapter/section titles on their own lines, dialogue quotes, lists, dates, and numbers.
                    4. Output ONLY the clean $targetLabel translation text—no markdown (** or ##), no page-number header, no translator notes.

                    Source Text:
                    $chunkText
                """.trimIndent()

                val rawText = generateBookGradeProseViaActiveProvider(
                    prompt = prompt,
                    preferDeepStandardModel = preferDeepStandardModel,
                    forceBuiltInFallback = forceBuiltInFallback,
                    systemInstructionOverride = dynamicSystemPrompt
                )
                val cleaned = cleanBookGradeBanglaProse(rawText)
                if (cleaned.isBlank()) {
                    throw IllegalStateException("AI returned an empty book-grade translation.")
                }
                translatedParts.add(cleaned)
                rollingContext = cleaned.takeLast(420)
            }

            val finalTranslation = translatedParts.joinToString("\n\n").trim()
            val elapsed = (System.currentTimeMillis() - startMs).coerceAtLeast(1L)
            _perfMetrics.update {
                it.copy(
                    totalAiCalls = it.totalAiCalls + chunks.size,
                    lastTranslationMs = elapsed
                )
            }
            Result.success(finalTranslation)
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            Log.e(TAG, "Book-grade PDF page translation ($sourceCanon->$targetCanon) failed on page ${pageNumber + 1}", e)
            Result.failure(e)
        }
    }

    /**
     * Translates a single PDF page on a designated [DualProviderLane] (`GEMINI` or `OPENROUTER`)
     * for parallel Dual-API PDF conversion, preserving shared literary Bengali system prompts,
     * sub-page paragraph chunking, and locked character/term glossaries.
     */
    suspend fun translatePageForBanglaBookPdfOnLane(
        lane: DualProviderLane,
        extractedText: String,
        bookTitle: String,
        pageNumber: Int,
        tone: String = "literary",
        sourceLanguage: String = "en",
        targetLanguage: String = "bn",
        previousPageContext: String = "",
        glossaryMatches: List<GlossaryEntity> = emptyList(),
        openRouterModelOverride: String? = null,
        previousSourceTail: String = "",
        repairHint: String = ""
    ): String {
        val cleanSource = extractedText.trim()
        require(cleanSource.isNotBlank()) { "Page text is empty." }
        val sourceCanon = LanguageRegistry.canonicalize(sourceLanguage)
        val targetCanon = LanguageRegistry.canonicalize(targetLanguage)
        val sourceLabel = if (sourceCanon == LanguageRegistry.AUTO) {
            "Auto-detected source language"
        } else {
            LanguageRegistry.displayName(sourceCanon, includeNative = true)
        }
        val targetLabel = LanguageRegistry.displayName(targetCanon, includeNative = true)
        val toneDirective = buildBookPdfToneDirective(tone, targetCanon)
        val dynamicSystemPrompt = buildBookGradeSystemPrompt(sourceCanon, targetCanon)
        val glossarySection = buildGlossaryPromptBlock(glossaryMatches)
        val chunks = splitTextIntoBookChunks(cleanSource, BOOK_PDF_MAX_CHUNK_CHARS)

        val translatedParts = ArrayList<String>(chunks.size)
        var rollingContext = previousPageContext.takeLast(420)
        val orOpts = openRouterModelOverride?.takeIf { it.isNotBlank() }?.let {
            SummaryCallOptions(modelSlug = it, cacheStaticPrefix = true, fastThinking = true)
        }

        for ((idx, chunkText) in chunks.withIndex()) {
            currentCoroutineContext().ensureActive()
            if (idx > 0) delay(250L)
            val chunkLabel = if (chunks.size > 1) {
                "Page ${pageNumber + 1} (Part ${idx + 1} of ${chunks.size})"
            } else {
                "Page ${pageNumber + 1}"
            }
            val continuityHint = if (targetCanon == "bn") {
                "character honorifics তুমি/আপনি, and pronoun continuity"
            } else {
                "character register, honorifics, and pronoun continuity"
            }
            val continuitySection = when {
                rollingContext.isNotBlank() ->
                    "\nPrevious translated ending (strictly maintain narrative flow, $continuityHint):\n\"$rollingContext\"\n"
                idx == 0 && previousSourceTail.isNotBlank() ->
                    "\nPrevious page ending (context ONLY for pronoun/tone continuity — do NOT re-translate):\n\"${previousSourceTail.take(220)}\"\n"
                else -> ""
            }
            val repairSection = if (repairHint.isNotBlank()) {
                "\nQUALITY REPAIR NOTE: $repairHint\n"
            } else ""

            val prompt = """
                Book: "$bookTitle" — $chunkLabel
                Source Language: $sourceLabel
                Target Language: $targetLabel (STRICTLY write the ENTIRE translation in $targetLabel)
                Style: $toneDirective
                $glossarySection$continuitySection$repairSection
                Strict Book-Grade Requirements:
                1. Translate EVERY sentence and paragraph below completely into publication-quality $targetLabel. Do NOT omit, skip, or summarize any sentence.
                2. Keep natural $targetLabel sentence structure and idioms (avoid literal robotic source-language word order).
                3. Preserve exact paragraph breaks (blank line between paragraphs), chapter/section titles on their own lines, dialogue quotes, lists, dates, and numbers.
                4. Output ONLY the clean $targetLabel translation text—no markdown (** or ##), no page-number header, no translator notes.

                Source Text:
                $chunkText
            """.trimIndent()

            val rawText = executeOnDualLane(
                lane = lane,
                systemInstruction = dynamicSystemPrompt,
                prompt = prompt,
                temperature = 0.28f,
                maxOutputTokens = 8192,
                disableThinking = true,
                openRouterOptions = orOpts
            )
            val cleaned = cleanBookGradeBanglaProse(rawText)
            if (cleaned.isBlank()) {
                throw IllegalStateException("Empty book-grade translation on lane ${lane.name} for page ${pageNumber + 1}.")
            }
            translatedParts.add(cleaned)
            rollingContext = cleaned.takeLast(420)
        }
        return translatedParts.joinToString("\n\n").trim()
    }

    /**
     * Multi-page smart batch translation on a designated [DualProviderLane] (`GEMINI` or `OPENROUTER`)
     * so parallel workers translate 2–3 short consecutive pages in ONE API call (2–3x faster + lower RPM).
     * Throws [BatchParseFallbackException] if any `<<<PAGE_N>>>` delimiter is missing or blank.
     */
    suspend fun translateBatchedPagesForBanglaBookPdfOnLane(
        lane: DualProviderLane,
        pages: List<BanglaPdfBatchPageInput>,
        bookTitle: String,
        tone: String = "literary",
        sourceLanguage: String = "en",
        targetLanguage: String = "bn",
        glossaryMatches: List<GlossaryEntity> = emptyList(),
        openRouterModelOverride: String? = null
    ): Map<Int, String> {
        require(pages.isNotEmpty()) { "Batch is empty." }
        val sourceCanon = LanguageRegistry.canonicalize(sourceLanguage)
        val targetCanon = LanguageRegistry.canonicalize(targetLanguage)
        val sourceLabel = if (sourceCanon == LanguageRegistry.AUTO) {
            "Auto-detected source language"
        } else {
            LanguageRegistry.displayName(sourceCanon, includeNative = true)
        }
        val targetLabel = LanguageRegistry.displayName(targetCanon, includeNative = true)
        val toneDirective = buildBookPdfToneDirective(tone, targetCanon)
        val dynamicSystemPrompt = buildBookGradeSystemPrompt(sourceCanon, targetCanon)
        val glossarySection = buildGlossaryPromptBlock(glossaryMatches)
        val orOpts = openRouterModelOverride?.takeIf { it.isNotBlank() }?.let {
            SummaryCallOptions(modelSlug = it, cacheStaticPrefix = true, fastThinking = true)
        }

        val pagesPayload = buildString {
            pages.forEach { item ->
                val pNum = item.pageZero + 1
                appendLine("<<<PAGE_$pNum>>>")
                appendLine(item.sourceText.trim())
                appendLine("<<<END_PAGE_$pNum>>>")
                appendLine()
            }
        }.trim()

        val pageRangeLabel = if (pages.size == 1) {
            "Page ${pages.first().pageZero + 1}"
        } else {
            "Pages ${pages.first().pageZero + 1}–${pages.last().pageZero + 1}"
        }

        val leadingTail = pages.firstOrNull()?.previousSourceTail.orEmpty().trim()
        val leadingContinuitySection = if (leadingTail.isNotBlank()) {
            "\nPrevious page ending (context ONLY for pronoun/tone continuity — do NOT re-translate):\n\"${leadingTail.take(220)}\"\n"
        } else ""

        val prompt = """
            Book: "$bookTitle" — $pageRangeLabel (Batched Book-Grade Translation)
            Source Language: $sourceLabel
            Target Language: $targetLabel (STRICTLY write ALL translated pages in $targetLabel)
            Style: $toneDirective
            $glossarySection$leadingContinuitySection
            Strict Book-Grade Multi-Page Requirements:
            1. Translate EVERY sentence and paragraph inside each <<<PAGE_N>>> ... <<<END_PAGE_N>>> block completely into publication-quality $targetLabel. Do NOT omit, merge, or summarize any page.
            2. Keep natural $targetLabel sentence structure and idioms with smooth continuity across consecutive pages.
            3. Preserve exact paragraph breaks, headings, dialogue quotes, lists, dates, and numbers.
            4. CRITICAL FORMAT: Wrap each translated page with the EXACT SAME markers:
               <<<PAGE_N>>>
               [pure $targetLabel translation of page N — no markdown ** or ##, no extra headers]
               <<<END_PAGE_N>>>
               Output ONLY the marked page blocks and nothing else.

            Source Pages:
            $pagesPayload
        """.trimIndent()

        val rawText = executeOnDualLane(
            lane = lane,
            systemInstruction = dynamicSystemPrompt,
            prompt = prompt,
            temperature = 0.28f,
            maxOutputTokens = 8192,
            disableThinking = true,
            openRouterOptions = orOpts
        )
        val expectedOneBased = pages.map { it.pageZero + 1 }
        val parsedOneBased = parseBatchedPagesResponse(rawText, expectedOneBased)
            ?: throw BatchParseFallbackException("Batch markers incomplete for $pageRangeLabel on ${lane.name}.")

        val cleanedByZero = LinkedHashMap<Int, String>(pages.size)
        for (item in pages) {
            val rawPage = parsedOneBased[item.pageZero + 1].orEmpty()
            val cleaned = cleanBookGradeBanglaProse(rawPage)
            if (cleaned.isBlank()) {
                throw BatchParseFallbackException("Empty cleaned translation in batch for page ${item.pageZero + 1}.")
            }
            cleanedByZero[item.pageZero] = cleaned
        }
        return cleanedByZero
    }

    /**
     * Strictly Gemini Multimodal Vision OCR fallback for scanned / image-based PDF pages
     * when on-device ML Kit OCR returns empty or low-confidence text (e.g. non-Latin scripts or degraded scans).
     * Never routes OCR to OpenRouter.
     */
    suspend fun ocrScannedPageWithGeminiVision(
        pageBitmap: Bitmap,
        sourceLanguage: String = "auto"
    ): String {
        if (pageBitmap.isRecycled || pageBitmap.width <= 0 || pageBitmap.height <= 0) return ""
        val scaled = scaleBitmapForAi(pageBitmap, maxDimension = 1280)
        val sourceHint = if (sourceLanguage == LanguageRegistry.AUTO || sourceLanguage.isBlank()) {
            "the original printed language"
        } else {
            LanguageRegistry.displayName(LanguageRegistry.canonicalize(sourceLanguage), includeNative = true)
        }
        val sys = "You are a high-accuracy book page OCR engine. Transcribe printed text faithfully with exact paragraph breaks and zero commentary."
        val prompt = """
            Carefully OCR and transcribe ALL readable text on this scanned book page in $sourceHint.
            - Preserve exact paragraph breaks and headings.
            - Ignore page margins, scan artifacts, watermarks, or dark borders.
            - If the page is genuinely blank or purely decorative artwork with no text, output ONLY: EMPTY_PAGE
            - Output ONLY the transcribed text (no markdown fences, no explanations).
        """.trimIndent()

        return try {
            val pool = currentGeminiKeyPoolOrNull()
            val cfg = byokStore?.currentConfig()
            val raw = if (pool != null) {
                val b64 = encodeBitmapToJpegBase64(scaled, quality = 82)
                try {
                    pool.executeWithRotation { apiKey, _ ->
                        ByokRestClient.generateWithGoogleGemini(
                            apiKey = apiKey,
                            modelId = cfg?.geminiModelId ?: ByokProviderStore.DEFAULT_GEMINI_BYOK_MODEL,
                            systemInstruction = sys,
                            prompt = prompt,
                            temperature = 0.1f,
                            maxOutputTokens = 4096,
                            disableThinking = true,
                            imageJpegBase64 = b64
                        )
                    }
                } catch (e: CancellationException) {
                    throw e
                } catch (e: Exception) {
                    if ((cfg?.autoFallbackToBuiltIn ?: true) && isFirebaseInitialized()) {
                        executeWithModelFallback(
                            preferLite = true,
                            standardModel = visionOcrModelStandard,
                            liteModel = visionOcrModelLite,
                            hydrogenFallbackModel = visionOcrModelHydrogen
                        ) { model ->
                            val buf = StringBuilder()
                            model.generateContentStream(
                                content {
                                    image(scaled)
                                    text("$sys\n\n$prompt")
                                }
                            ).collect { chunk -> buf.append(chunk.text.orEmpty()) }
                            buf.toString()
                        }
                    } else {
                        throw e
                    }
                }
            } else if (isFirebaseInitialized()) {
                executeWithModelFallback(
                    preferLite = true,
                    standardModel = visionOcrModelStandard,
                    liteModel = visionOcrModelLite,
                    hydrogenFallbackModel = visionOcrModelHydrogen
                ) { model ->
                    val buf = StringBuilder()
                    model.generateContentStream(
                        content {
                            image(scaled)
                            text("$sys\n\n$prompt")
                        }
                    ).collect { chunk -> buf.append(chunk.text.orEmpty()) }
                    buf.toString()
                }
            } else {
                ""
            }
            val cleaned = raw.trim()
            if (cleaned.equals("EMPTY_PAGE", ignoreCase = true)) "" else cleaned
        } catch (ce: CancellationException) {
            throw ce
        } catch (e: Exception) {
            Log.w(TAG, "Gemini Vision OCR fallback failed: ${e.message}")
            ""
        } finally {
            if (scaled !== pageBitmap && !scaled.isRecycled) {
                scaled.recycle()
            }
        }
    }

    /**
     * Extracts a lightweight locked Character & Key-Term Glossary from the opening pages of a book
     * before dispatching parallel PDF Converter workers so character names never drift across pages.
     */
    suspend fun extractQuickBookGlossary(
        openingPagesText: String,
        bookId: String,
        sourceLanguage: String = "en",
        targetLanguage: String = "bn"
    ): List<GlossaryEntity> {
        val sample = openingPagesText.trim().take(9_000)
        if (sample.length < 180 || !hasGeminiLaneAvailable()) return emptyList()
        val targetCanon = LanguageRegistry.canonicalize(targetLanguage)
        val targetLabel = LanguageRegistry.displayName(targetCanon, includeNative = true)
        val sys = "Extract canonical character names, place names, and recurring cultural terms for consistent book translation. Return ONLY valid JSON."
        val prompt = """
            Read the opening book excerpt below and extract up to 14 important character names, place names, or recurring terms with their single best, natural, canonical literary spelling in $targetLabel.
            Return ONLY JSON in this exact format:
            {"terms":[{"source":"Alexander","target":"আলেকজান্ডার"},{"source":"Athens","target":"এথেন্স"}]}

            Excerpt:
            $sample
        """.trimIndent()

        return try {
            val raw = kotlinx.coroutines.withTimeoutOrNull(9_000L) {
                executeOnDualLane(
                    lane = DualProviderLane.GEMINI,
                    systemInstruction = sys,
                    prompt = prompt,
                    temperature = 0.15f,
                    maxOutputTokens = 1024,
                    disableThinking = true,
                    expectJson = true,
                    preferLiteFirst = true,
                    allowBuiltInFallbackOverride = false
                )
            } ?: return emptyList()
            val json = JSONObject(extractCleanJsonObject(raw))
            val arr = json.optJSONArray("terms") ?: return emptyList()
            val out = mutableListOf<GlossaryEntity>()
            val seen = mutableSetOf<String>()
            for (i in 0 until arr.length()) {
                val item = arr.optJSONObject(i) ?: continue
                val src = item.optString("source").trim()
                val dst = item.optString("target").trim()
                if (src.length < 2 || dst.isEmpty() || !seen.add(src.lowercase())) continue
                val slug = src.lowercase()
                    .replace(Regex("[^\\p{L}\\p{N}]+"), "_")
                    .trim('_')
                    .take(20)
                    .ifBlank { Integer.toHexString(src.hashCode()) }
                val resolvedSrcLang = LanguageRegistry.canonicalize(sourceLanguage).let {
                    if (it == LanguageRegistry.AUTO) "en" else it
                }
                out.add(
                    GlossaryEntity(
                        id = "${bookId}_auto_${slug}_$i",
                        documentId = bookId,
                        sourceTerm = src,
                        targetTerm = dst,
                        sourceLanguage = resolvedSrcLang,
                        targetLanguage = targetCanon,
                        approved = true,
                        locked = true
                    )
                )
            }
            out
        } catch (ce: CancellationException) {
            throw ce
        } catch (e: Exception) {
            Log.w(TAG, "Quick glossary extraction skipped: ${e.message}")
            emptyList()
        }
    }

    /**
     * Multi-Page Smart Batching for short consecutive PDF pages (e.g. 2–3 short pages <= 3,800 chars):
     * Translates all pages in a single Book-Grade AI request with strict `<<<PAGE_N>>> ... <<<END_PAGE_N>>>`
     * delimiters so short-page books make 2–3× fewer API calls, run faster, and avoid 429 RPM bursts.
     * Returns [BatchParseFallbackException] if any page marker is missing so the caller can fall back cleanly.
     */
    suspend fun translateBatchedPagesForBanglaBookPdf(
        pages: List<BanglaPdfBatchPageInput>,
        bookTitle: String,
        tone: String = "literary",
        sourceLanguage: String = "en",
        targetLanguage: String = "bn",
        previousPageContext: String = "",
        glossaryMatches: List<GlossaryEntity> = emptyList(),
        preferDeepStandardModel: Boolean = true,
        forceBuiltInFallback: Boolean = false
    ): Result<Map<Int, String>> {
        if (pages.isEmpty()) {
            return Result.failure(IllegalArgumentException("Batch is empty."))
        }
        val startMs = System.currentTimeMillis()
        val sourceCanon = LanguageRegistry.canonicalize(sourceLanguage)
        val targetCanon = LanguageRegistry.canonicalize(targetLanguage)
        val sourceLabel = if (sourceCanon == LanguageRegistry.AUTO) {
            "Auto-detected source language"
        } else {
            LanguageRegistry.displayName(sourceCanon, includeNative = true)
        }
        val targetLabel = LanguageRegistry.displayName(targetCanon, includeNative = true)
        val toneDirective = buildBookPdfToneDirective(tone, targetCanon)
        val dynamicSystemPrompt = buildBookGradeSystemPrompt(sourceCanon, targetCanon)
        val glossarySection = buildGlossaryPromptBlock(glossaryMatches)
        val continuityHint = if (targetCanon == "bn") {
            "character honorifics তুমি/আপনি, and pronoun continuity"
        } else {
            "character register, honorifics, and pronoun continuity"
        }
        val continuitySection = if (previousPageContext.isNotBlank()) {
            "\nPrevious translated ending (strictly maintain narrative flow, $continuityHint):\n\"${previousPageContext.takeLast(420)}\"\n"
        } else ""

        val pagesPayload = buildString {
            pages.forEach { item ->
                val pNum = item.pageZero + 1
                appendLine("<<<PAGE_$pNum>>>")
                appendLine(item.sourceText.trim())
                appendLine("<<<END_PAGE_$pNum>>>")
                appendLine()
            }
        }.trim()

        val pageRangeLabel = if (pages.size == 1) {
            "Page ${pages.first().pageZero + 1}"
        } else {
            "Pages ${pages.first().pageZero + 1}–${pages.last().pageZero + 1}"
        }

        val prompt = """
            Book: "$bookTitle" — $pageRangeLabel (Batched Book-Grade Translation)
            Source Language: $sourceLabel
            Target Language: $targetLabel (STRICTLY write ALL translated pages in $targetLabel)
            Style: $toneDirective
            $glossarySection$continuitySection
            Strict Book-Grade Multi-Page Requirements:
            1. Translate EVERY sentence and paragraph inside each <<<PAGE_N>>> ... <<<END_PAGE_N>>> block completely into publication-quality $targetLabel. Do NOT omit, merge, or summarize any page.
            2. Keep natural $targetLabel sentence structure and idioms with smooth continuity across consecutive pages.
            3. Preserve exact paragraph breaks, headings, dialogue quotes, lists, dates, and numbers.
            4. CRITICAL FORMAT: Wrap each translated page with the EXACT SAME markers:
               <<<PAGE_N>>>
               [pure $targetLabel translation of page N — no markdown ** or ##, no extra headers]
               <<<END_PAGE_N>>>
               Output ONLY the marked page blocks and nothing else.

            Source Pages:
            $pagesPayload
        """.trimIndent()

        return try {
            val rawText = generateBookGradeProseViaActiveProvider(
                prompt = prompt,
                preferDeepStandardModel = preferDeepStandardModel,
                forceBuiltInFallback = forceBuiltInFallback,
                systemInstructionOverride = dynamicSystemPrompt
            )
            val expectedOneBased = pages.map { it.pageZero + 1 }
            val parsedOneBased = parseBatchedPagesResponse(rawText, expectedOneBased)
                ?: return Result.failure(
                    BatchParseFallbackException("Batch markers incomplete for $pageRangeLabel; falling back to per-page translation.")
                )

            val cleanedByZero = LinkedHashMap<Int, String>(pages.size)
            for (item in pages) {
                val rawPage = parsedOneBased[item.pageZero + 1].orEmpty()
                val cleaned = cleanBookGradeBanglaProse(rawPage)
                if (cleaned.isBlank()) {
                    return Result.failure(
                        BatchParseFallbackException("Empty cleaned translation in batch for page ${item.pageZero + 1}.")
                    )
                }
                cleanedByZero[item.pageZero] = cleaned
            }

            val elapsed = (System.currentTimeMillis() - startMs).coerceAtLeast(1L)
            _perfMetrics.update {
                it.copy(
                    totalAiCalls = it.totalAiCalls + 1,
                    lastTranslationMs = elapsed
                )
            }
            Result.success(cleanedByZero)
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            Log.w(TAG, "Book-grade batched PDF translation ($sourceCanon->$targetCanon) failed for $pageRangeLabel", e)
            Result.failure(e)
        }
    }

    internal fun buildBookPdfToneDirective(tone: String, targetLanguage: String = "bn"): String {
        val targetCanon = LanguageRegistry.canonicalize(targetLanguage)
        if (targetCanon == "bn") {
            return when (tone.lowercase()) {
                "modern" -> "আধুনিক ও সাবলীল প্রমিত চলিত বাংলা (Modern Natural Book Prose — clear, engaging, effortless readability for non-fiction & contemporary books)"
                "academic" -> "নির্ভুল ও বিশ্লেষণাত্মক একাডেমিক বাংলা (Academic Precise Register — preserve technical terminology, exact concepts, and scholarly precision)"
                else -> "সমৃদ্ধ সাহিত্যিক প্রমিত চলিত বাংলা (Rich Literary Book Prose — preserve metaphors, atmosphere, emotional cadence, dialogues, and literary beauty)"
            }
        }
        val targetName = LanguageRegistry.displayName(targetCanon, includeNative = true)
        return when (tone.lowercase()) {
            "modern" -> "Modern Natural $targetName Book Prose — clear, contemporary, engaging, effortless readability for non-fiction and modern books"
            "academic" -> "Academic Precise $targetName Register — preserve technical terminology, exact concepts, citations, and scholarly clarity"
            else -> "Rich Literary $targetName Book Prose — preserve metaphors, atmosphere, emotional cadence, dialogues, and published-book literary beauty"
        }
    }

    internal fun cleanBookGradeBanglaProse(raw: String): String {
        val stripped = raw
            .replace("\r\n", "\n")
            .trim()
            .replace(Regex("^```[a-zA-Z]*\\s*"), "")
            .replace(Regex("```\\s*$"), "")
            .trim()
            .replace(Regex("^(?:বাংলা অনুবাদ|অনুবাদ|Translated Text|Translation|[A-Za-z]+\\s+Translation)\\s*[:：\\-]\\s*", RegexOption.IGNORE_CASE), "")
            .replace(Regex("(?m)^#{1,6}\\s+"), "")
            .replace("**", "")
            .replace("__", "")
            .replace(Regex("\\*([^*\\n]+)\\*"), "$1")
            .replace(Regex("\n{3,}"), "\n\n")
            .trim()
        return stripped
    }

    /**
     * Ultra-Fast Audiobook Translation Stream:
     * Uses gemini-3.5-flash-lite (ThinkingLevel.MINIMAL) first, outputting ONLY clean spoken-ready
     * target-language prose (no JSON/vocabulary/commentary overhead) and emitting each completed
     * sentence immediately via [onSentenceReady] so audiobook narration starts in ~1 second instead
     * of waiting for the entire page to finish translating.
     */
    suspend fun translatePageForAudiobookStream(
        extractedText: String,
        bookTitle: String,
        pageNumber: Int,
        tone: String = "literary",
        sourceLanguage: String = "auto",
        targetLanguage: String = "bn",
        glossaryMatches: List<GlossaryEntity> = emptyList(),
        onSentenceReady: suspend (String) -> Unit = {}
    ): Result<String> {
        val cleanSource = extractedText.trim().take(7500)
        if (cleanSource.isBlank()) {
            return Result.failure(IllegalArgumentException("No text to translate for audiobook."))
        }
        val startMs = System.currentTimeMillis()
        val targetLabel = LanguageRegistry.displayName(targetLanguage, includeNative = true)
        val sourceLabel = if (sourceLanguage == LanguageRegistry.AUTO) {
            "Auto-detected source"
        } else {
            LanguageRegistry.displayName(sourceLanguage, includeNative = true)
        }
        val toneHint = when (tone) {
            "modern" -> "clear, natural modern spoken prose"
            "academic" -> "clear, precise spoken prose"
            else -> "warm, natural literary audiobook prose"
        }
        val glossarySection = buildGlossaryPromptBlock(glossaryMatches)
        val prompt = """
            Translate this book page from $sourceLabel into natural $targetLabel ($toneHint) ready to be read aloud as an audiobook.
            Book: "$bookTitle" (Page ${pageNumber + 1}).
            $glossarySection
            Rules: Output ONLY the faithful, complete $targetLabel translation. No headings, no notes, no JSON, no markdown, no extra labels. End sentences cleanly with proper punctuation (use '।' for Bangla).

            Text:
            $cleanSource
        """.trimIndent()

        return try {
            val emittedSentences = mutableListOf<String>()
            val fullBuffer = StringBuilder()
            val pending = StringBuilder()
            val fullTranslation = runStreamingViaActiveProvider(
                task = SmartTask.TRANSLATION,
                systemInstruction = buildLiterarySystemInstruction(),
                prompt = prompt,
                temperature = 0.25f,
                maxOutputTokens = 4096,
                disableThinking = true,
                onStreamReset = {
                    fullBuffer.setLength(0)
                    pending.setLength(0)
                },
                onDelta = { delta ->
                    fullBuffer.append(delta)
                    pending.append(delta)
                    val readyList = drainCompleteAudiobookSentences(pending)
                    for (sentence in readyList) {
                        emittedSentences.add(sentence)
                        onSentenceReady(sentence)
                    }
                },
                builtInStreamBlock = { onDelta ->
                    executeWithModelFallback(
                        preferLite = true,
                        standardModel = passageStreamModelStandard,
                        liteModel = passageStreamModelLite,
                        hydrogenFallbackModel = passageStreamModelHydrogen
                    ) { model ->
                        val localSb = StringBuilder()
                        model.generateContentStream(prompt).collect { chunk ->
                            val delta = chunk.text
                            if (!delta.isNullOrEmpty()) {
                                localSb.append(delta)
                                onDelta(delta)
                            }
                        }
                        localSb.toString().trim()
                    }
                }
            )
            val tail = pending.toString().trim()
            if (tail.isNotBlank()) {
                emittedSentences.add(tail)
                onSentenceReady(tail)
            }

            if (emittedSentences.isEmpty() && fullTranslation.isNotBlank()) {
                val pending = StringBuilder(fullTranslation)
                for (sentence in drainCompleteAudiobookSentences(pending)) {
                    emittedSentences.add(sentence)
                    onSentenceReady(sentence)
                }
                val tail = pending.toString().trim()
                if (tail.isNotBlank()) {
                    emittedSentences.add(tail)
                    onSentenceReady(tail)
                }
            }

            if (fullTranslation.isBlank()) {
                return Result.failure(IllegalStateException("Gemini returned an empty audiobook translation."))
            }
            val elapsed = (System.currentTimeMillis() - startMs).coerceAtLeast(1L)
            _perfMetrics.update {
                it.copy(
                    totalAiCalls = it.totalAiCalls + 1,
                    lastTranslationMs = elapsed
                )
            }
            Result.success(fullTranslation)
        } catch (e: TimeoutCancellationException) {
            Log.e(TAG, "Audiobook fast translation timed out", e)
            Result.failure(Exception("Audiobook translation timed out. Please try again."))
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            Log.e(TAG, "Audiobook fast translation failed", e)
            Result.failure(formatFriendlyError(e, "Failed to translate page for audiobook."))
        }
    }

    /**
     * Exact 1-to-1 PDF-Sentence-Aligned Streaming Audiobook Translation:
     * Sends numbered PDF sentences (`[pdfId] sentence`) to Gemini Flash-Lite (MINIMAL thinking)
     * and streams back `[pdfId] natural spoken Bangla` line-by-line so the highlighted PDF line
     * ALWAYS matches the exact sentence currently being spoken — with zero lag or index drift.
     */
    suspend fun translateAlignedSentencesForAudiobookStream(
        indexedSentences: List<Pair<Int, String>>,
        bookTitle: String,
        pageNumber: Int,
        tone: String = "literary",
        sourceLanguage: String = "auto",
        targetLanguage: String = "bn",
        glossaryMatches: List<GlossaryEntity> = emptyList(),
        onAlignedSentenceReady: suspend (pdfSentenceId: Int, translatedText: String) -> Unit = { _, _ -> }
    ): Result<AlignedAudiobookTranslation> {
        val cleanItems = indexedSentences
            .map { (id, text) -> id to text.replace(Regex("\\s+"), " ").trim() }
            .filter { it.second.isNotBlank() }
        if (cleanItems.isEmpty()) {
            return Result.failure(IllegalArgumentException("No readable sentences to translate for audiobook."))
        }

        val startMs = System.currentTimeMillis()
        val targetLabel = LanguageRegistry.displayName(targetLanguage, includeNative = true)
        val sourceLabel = if (sourceLanguage == LanguageRegistry.AUTO) {
            "Auto-detected source"
        } else {
            LanguageRegistry.displayName(sourceLanguage, includeNative = true)
        }
        val toneHint = when (tone) {
            "modern" -> "clear, natural modern spoken prose"
            "academic" -> "clear, precise spoken prose"
            else -> "warm, natural literary audiobook prose"
        }
        val glossarySection = buildGlossaryPromptBlock(glossaryMatches)
        val numberedInput = buildString {
            var totalChars = 0
            for ((id, text) in cleanItems) {
                val line = "[$id] $text\n"
                if (totalChars + line.length > 7600 && totalChars > 0) break
                append(line)
                totalChars += line.length
            }
        }.trimEnd()

        val orderedIds = cleanItems.map { it.first }
        val prompt = """
            Translate each numbered sentence from $sourceLabel into natural spoken $targetLabel ($toneHint) for an audiobook.
            Book: "$bookTitle" (Page ${pageNumber + 1}).
            $glossarySection
            STRICT ALIGNMENT RULES:
            - Output EXACTLY ONE line for each numbered input item, in the EXACT SAME ORDER.
            - Start EVERY output line with its EXACT matching tag [ID] followed by a space and the $targetLabel translation (example: [${orderedIds.first()}] বাংলা অনুবাদ।).
            - Never merge two [ID] lines into one, never split one [ID] across multiple lines, never skip an [ID], and never output headings, notes, JSON, or markdown.

            Sentences:
            $numberedInput
        """.trimIndent()

        return try {
            val alignedPairs = mutableListOf<Pair<Int, String>>()
            val pending = StringBuilder()
            val cursor = IntArray(1) { 0 }
            val rawOrClean = runStreamingViaActiveProvider(
                task = SmartTask.TRANSLATION,
                systemInstruction = buildLiterarySystemInstruction(),
                prompt = prompt,
                temperature = 0.2f,
                maxOutputTokens = 4096,
                disableThinking = true,
                onStreamReset = {
                    pending.setLength(0)
                },
                onDelta = { delta ->
                    pending.append(delta)
                    val ready = drainCompleteAlignedAudiobookLines(pending, orderedIds, cursor)
                    for ((pdfId, translatedLine) in ready) {
                        alignedPairs.add(pdfId to translatedLine)
                        onAlignedSentenceReady(pdfId, translatedLine)
                    }
                },
                builtInStreamBlock = { onDelta ->
                    executeWithModelFallback(
                        preferLite = true,
                        standardModel = passageStreamModelStandard,
                        liteModel = passageStreamModelLite,
                        hydrogenFallbackModel = passageStreamModelHydrogen
                    ) { model ->
                        val localSb = StringBuilder()
                        model.generateContentStream(prompt).collect { chunk ->
                            val delta = chunk.text
                            if (!delta.isNullOrEmpty()) {
                                localSb.append(delta)
                                onDelta(delta)
                            }
                        }
                        localSb.toString()
                    }
                }
            )
            val tail = pending.toString().trim()
            if (tail.isNotBlank()) {
                parseAlignedAudiobookLine(tail, orderedIds, cursor)?.let { (pdfId, translatedLine) ->
                    alignedPairs.add(pdfId to translatedLine)
                    onAlignedSentenceReady(pdfId, translatedLine)
                }
            }
            val fullClean = if (alignedPairs.isNotEmpty()) {
                alignedPairs.joinToString(" ") { it.second }.trim()
            } else if (rawOrClean.isNotBlank()) {
                val retryPending = StringBuilder(rawOrClean)
                val retryCursor = IntArray(1) { 0 }
                for ((pdfId, translatedLine) in drainCompleteAlignedAudiobookLines(retryPending, orderedIds, retryCursor)) {
                    alignedPairs.add(pdfId to translatedLine)
                    onAlignedSentenceReady(pdfId, translatedLine)
                }
                val retryTail = retryPending.toString().trim()
                if (retryTail.isNotBlank()) {
                    parseAlignedAudiobookLine(retryTail, orderedIds, retryCursor)?.let { (pdfId, translatedLine) ->
                        alignedPairs.add(pdfId to translatedLine)
                        onAlignedSentenceReady(pdfId, translatedLine)
                    }
                }
                alignedPairs.joinToString(" ") { it.second }.trim()
            } else {
                ""
            }

            if (fullClean.isBlank() || alignedPairs.isEmpty()) {
                return Result.failure(IllegalStateException("Gemini returned an empty aligned audiobook translation."))
            }
            val elapsed = (System.currentTimeMillis() - startMs).coerceAtLeast(1L)
            _perfMetrics.update {
                it.copy(
                    totalAiCalls = it.totalAiCalls + 1,
                    lastTranslationMs = elapsed
                )
            }
            Result.success(
                AlignedAudiobookTranslation(
                    fullCleanTranslation = fullClean,
                    alignedPairs = alignedPairs.toList()
                )
            )
        } catch (e: TimeoutCancellationException) {
            Log.e(TAG, "Aligned audiobook fast translation timed out", e)
            Result.failure(Exception("Audiobook translation timed out. Please try again."))
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            Log.e(TAG, "Aligned audiobook fast translation failed", e)
            Result.failure(formatFriendlyError(e, "Failed to translate page for audiobook."))
        }
    }

    /**
     * Text-First Fast Single-Page Summary (skips image upload when digital PDF text is readable).
     */
    suspend fun summarizePageFromText(
        extractedText: String,
        bookTitle: String,
        pageNumber: Int,
        targetLanguage: String = "bn",
        depth: String = "concise",
        aiSpeed: String = "balanced"
    ): Result<PageSummaryResult> {
        val cleanSource = extractedText.trim().take(7500)
        val startMs = System.currentTimeMillis()
        val targetLabel = LanguageRegistry.displayName(targetLanguage, includeNative = true)
        val depthDirective = if (depth == "detailed") {
            "DETAILED DEPTH: Provide a rich 6-8 sentence thorough analysis explaining plot/argument nuances, cause-effect, and subtext."
        } else {
            "CONCISE DEPTH: Provide a crisp 3-4 sentence focused summary capturing the core idea swiftly."
        }

        val prompt = """
            Analyze ONLY this single book page (Book: "$bookTitle", Page ${pageNumber + 1}).
            Target Language: $targetLabel (write headlineBangla, summaryBangla, keyPointsBangla, and keyConcepts STRICTLY in $targetLabel).
            $depthDirective
            
            Page Text:
            "$cleanSource"
        """.trimIndent()

        val preferLite = aiSpeed != "deep"

        return try {
            val byokSystem = "You are BoiPoka Studio's literary reading companion. Return ONLY valid JSON with keys: headlineBangla (string), mood (string), summaryBangla (string), keyPointsBangla (array of strings), keyConcepts (array of strings), englishTakeaway (string)."
            val rawJson = runViaActiveProvider(
                systemInstruction = byokSystem,
                prompt = prompt,
                temperature = 0.3f,
                maxOutputTokens = 4096,
                expectJson = true,
                disableThinking = preferLite
            ) {
                val response = executeWithModelFallback(
                    preferLite = preferLite,
                    standardModel = summaryModelStandard,
                    liteModel = summaryModelLite,
                    hydrogenFallbackModel = summaryModelHydrogen
                ) { model ->
                    model.generateContent(prompt)
                }
                response.text.orEmpty()
            }
            val elapsed = (System.currentTimeMillis() - startMs).coerceAtLeast(1L)
            if (rawJson.isBlank()) throw IllegalStateException("Gemini returned an empty summary response.")
            val json = JSONObject(extractCleanJsonObject(rawJson))
            val pointsArray = json.optJSONArray("keyPointsBangla") ?: JSONArray()
            val points = (0 until pointsArray.length())
                .mapNotNull { pointsArray.optString(it).trim().takeIf(String::isNotBlank) }
                .take(10)
            val conceptsArray = json.optJSONArray("keyConcepts") ?: JSONArray()
            val concepts = (0 until conceptsArray.length())
                .mapNotNull { conceptsArray.optString(it).trim().takeIf(String::isNotBlank) }
                .take(8)

            _perfMetrics.update {
                it.copy(
                    totalAiCalls = it.totalAiCalls + 1,
                    lastTranslationMs = elapsed
                )
            }

            Result.success(
                PageSummaryResult(
                    headlineBangla = json.optString("headlineBangla").trim().take(300),
                    mood = json.optString("mood").trim().take(60),
                    summaryBangla = json.optString("summaryBangla").trim().take(4000),
                    keyPointsBangla = points,
                    keyConcepts = concepts,
                    englishTakeaway = json.optString("englishTakeaway").trim().take(500),
                    latencyMs = elapsed
                )
            )
        } catch (e: TimeoutCancellationException) {
            Log.e(TAG, "Text-first summarization timed out", e)
            Result.failure(Exception("Summarization timed out after 60 seconds. Please try again."))
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            Log.e(TAG, "Text-first summarization failed", e)
            Result.failure(formatFriendlyError(e, "Failed to summarize page. Please try again."))
        }
    }

    internal fun buildLookupPrompt(
        queryText: String,
        contextSentence: String,
        bookTitle: String,
        sourceLanguage: String,
        targetLanguage: String,
        profile: String,
        simplify: Boolean,
        glossaryMatches: List<GlossaryEntity>
    ): String {
        val targetLabel = LanguageRegistry.displayName(targetLanguage, includeNative = true)
        val sourceLabel = if (sourceLanguage == LanguageRegistry.AUTO) {
            "Auto-detected source language"
        } else {
            LanguageRegistry.displayName(sourceLanguage, includeNative = true)
        }
        val isPassage = queryText.trim().contains(' ')
        val profileRule = when {
            simplify -> "SIMPLIFY MODE: Rewrite into crystal-clear, warm, natural everyday $targetLabel that is effortless to read without losing any meaning."
            profile == "high_accuracy" -> "HIGH-ACCURACY PROFILE: Preserve exact facts, terminology, names, numbers, and grammatical relations."
            profile == "standard" -> "STANDARD PROFILE: Natural, clear, accurate everyday $targetLabel."
            else -> "LITERARY BOOK PROFILE: Expressive, graceful, published-book $targetLabel prose capturing tone, idioms, and emotional cadence with flawless grammar."
        }
        val glossarySection = buildGlossaryPromptBlock(glossaryMatches)
        val contextBlock = if (contextSentence.isNotBlank() && !contextSentence.equals(queryText, ignoreCase = true)) {
            "Surrounding sentence context: \"$contextSentence\"\n"
        } else {
            ""
        }

        return if (isPassage) {
            """
                Task: Translate this literary passage/sentence from $sourceLabel into natural, grammatically flawless $targetLabel.
                Book: "$bookTitle"
                $profileRule
                $glossarySection$contextBlock
                Passage to translate:
                "$queryText"

                Requirements:
                - Verify every grammatical relationship, postposition (e.g., Bangla উদ্দেশে / প্রতি / জন্য), tense, subject, and object so the meaning is 100% accurate and natural.
                - Do NOT omit any phrase, name, or modifier; transliterate proper names naturally into $targetLabel script.
                - Set "partOfSpeech" to "passage".
                - Set "translatedText" to the polished, faithful $targetLabel translation.
                - Set "coreMeanings" to 1-3 key phrases/idioms from the passage with their $targetLabel sense (or empty if straightforward).
                - Set "literaryNote" to one crisp sentence in $targetLabel noting the emotional tone, cultural reference, or idiom (if notable).
                - Set "contextSentence" to the original passage.
            """.trimIndent()
        } else {
            """
                Task: Translate and explain the single word "$queryText" from $sourceLabel into natural $targetLabel for a reader of "$bookTitle".
                $profileRule
                $glossarySection$contextBlock
                Requirements:
                - Set "translatedText" to the EXACT contextual meaning in $targetLabel that fits the surrounding sentence above (if provided).
                - Set "coreMeanings" to 2-4 core dictionary meanings in $targetLabel.
                - Set "partOfSpeech" to the accurate English part of speech in this context (noun, verb, adjective, preposition, etc.).
                - Set "pronunciation" to a clear phonetic guide / IPA.
                - Set "literaryNote" to one concise sentence in $targetLabel explaining how this word works in this specific sentence or its literary register.
                - Set "contextSentence" to a short natural sentence in $sourceLabel illustrating the word.
            """.trimIndent()
        }
    }

    internal fun buildStreamingPassagePrompt(
        queryText: String,
        contextSentence: String,
        bookTitle: String,
        sourceLanguage: String,
        targetLanguage: String,
        profile: String,
        simplify: Boolean,
        glossaryMatches: List<GlossaryEntity>
    ): String {
        val targetLabel = LanguageRegistry.displayName(targetLanguage, includeNative = true)
        val sourceLabel = if (sourceLanguage == LanguageRegistry.AUTO) {
            "Auto-detected source language"
        } else {
            LanguageRegistry.displayName(sourceLanguage, includeNative = true)
        }
        val profileRule = when {
            simplify -> "SIMPLIFY MODE: Rewrite into crystal-clear, warm, natural everyday $targetLabel."
            profile == "high_accuracy" -> "HIGH-ACCURACY: Preserve exact facts, names, numbers, and grammar."
            profile == "standard" -> "STANDARD: Natural, clear, accurate everyday $targetLabel."
            else -> "LITERARY BOOK PROSE: Expressive, graceful, published-book $targetLabel prose with accurate grammar and postpositions."
        }
        val glossarySection = buildGlossaryPromptBlock(glossaryMatches)
        val contextBlock = if (contextSentence.isNotBlank() && !contextSentence.equals(queryText, ignoreCase = true)) {
            "Context: \"$contextSentence\"\n"
        } else ""

        return """
            Translate this passage from $sourceLabel into natural, grammatically flawless $targetLabel (Book: "$bookTitle").
            $profileRule
            $glossarySection$contextBlock
            Passage:
            "$queryText"
            
            Output format (STRICT — do NOT repeat the source English text, no markdown fences, no intro):
            1. Write ONLY the complete polished $targetLabel translation directly first.
            2. If there is a notable idiom, cultural term, or emotional nuance, append a new line with exact marker "$STREAM_NOTE_DELIMITER" followed by ONE short sentence in $targetLabel.
        """.trimIndent()
    }

    suspend fun lookupWordOrPassage(
        queryText: String,
        contextSentence: String,
        bookTitle: String,
        sourceLanguage: String = "auto",
        targetLanguage: String = "bn",
        profile: String = "literary",
        simplify: Boolean = false,
        aiSpeed: String = "balanced",
        glossaryMatches: List<GlossaryEntity> = emptyList(),
        forceRefresh: Boolean = false,
        onStreamPartial: ((String) -> Unit)? = null
    ): Result<LookupAiResult> {
        val startMs = System.currentTimeMillis()
        val normalizedQuery = queryText.trim().lowercase()
        val isPassage = normalizedQuery.contains(' ')
        val cacheKey = buildLookupCacheKey(
            queryText = queryText,
            contextSentence = contextSentence,
            sourceLanguage = sourceLanguage,
            targetLanguage = targetLanguage,
            profile = profile,
            simplify = simplify,
            glossaryMatches = glossaryMatches
        )
        if (!forceRefresh) {
            getCachedLookupAsync(
                cacheKey = cacheKey,
                normalizedQuery = normalizedQuery,
                targetLanguage = targetLanguage,
                profile = profile,
                simplify = simplify,
                allowCrossContextMatch = glossaryMatches.isEmpty() && (isPassage || contextSentence.isBlank())
            )?.let { cached ->
                recordCacheHit()
                return Result.success(cached.copy(latencyMs = 1L))
            }
        }

        // FAST LIVE STREAMING PATH for multi-word passages (0.5-0.9s time-to-first-word, strict 8.5s first-token & 26s total deadline!)
        if (isPassage && onStreamPartial != null) {
            val streamPrompt = buildStreamingPassagePrompt(
                queryText = queryText,
                contextSentence = contextSentence,
                bookTitle = bookTitle,
                sourceLanguage = sourceLanguage,
                targetLanguage = targetLanguage,
                profile = profile,
                simplify = simplify,
                glossaryMatches = glossaryMatches
            )
            val preferLite = aiSpeed != "deep"
            val preferLiteFirst = aiSpeed == "fast"
            return try {
                var streamedAny = false
                val streamSb = StringBuilder()
                val rawAccumulated = withTimeout(26_000L) {
                    runStreamingViaActiveProvider(
                        systemInstruction = buildLiterarySystemInstruction(),
                        prompt = streamPrompt,
                        temperature = 0.25f,
                        maxOutputTokens = 4096,
                        disableThinking = preferLite,
                        preferLiteFirst = preferLiteFirst,
                        firstTokenTimeoutMs = 8_500L,
                        totalStreamTimeoutMs = 22_000L,
                        task = SmartTask.TRANSLATION,
                        onStreamReset = {
                            streamSb.setLength(0)
                            onStreamPartial("")
                        },
                        onDelta = { piece ->
                            streamSb.append(piece)
                            val liveDisplay = extractStreamingTranslationDisplay(streamSb.toString())
                            if (liveDisplay.isNotBlank()) {
                                streamedAny = true
                                onStreamPartial(liveDisplay)
                            }
                        },
                        builtInStreamBlock = { onDelta ->
                            executeWithModelFallback(
                                preferLite = preferLite,
                                standardModel = passageStreamModelStandard,
                                liteModel = passageStreamModelLite,
                                hydrogenFallbackModel = passageStreamModelHydrogen,
                                primaryTimeoutMs = 12_000L,
                                fallbackTimeoutMs = 14_000L
                            ) { model ->
                                val sb = StringBuilder()
                                model.generateContentStream(streamPrompt).collect { chunk ->
                                    val piece = chunk.text
                                    if (!piece.isNullOrEmpty()) {
                                        sb.append(piece)
                                        onDelta(piece)
                                    }
                                }
                                sb.toString()
                            }
                        }
                    )
                }
                if (!streamedAny && rawAccumulated.isNotBlank()) {
                    val liveDisplay = extractStreamingTranslationDisplay(rawAccumulated)
                    if (liveDisplay.isNotBlank()) {
                        onStreamPartial(liveDisplay)
                    }
                }
                val elapsed = (System.currentTimeMillis() - startMs).coerceAtLeast(1L)
                val (finalTranslation, finalNote) = parseStreamingPassageResponse(rawAccumulated)
                if (finalTranslation.isBlank()) {
                    throw IllegalStateException("Gemini returned an empty translation response.")
                }

                _perfMetrics.update {
                    it.copy(
                        totalAiCalls = it.totalAiCalls + 1,
                        lastTranslationMs = elapsed
                    )
                }

                val lookupResult = LookupAiResult(
                    word = queryText.trim().take(240),
                    partOfSpeech = "passage",
                    translatedText = finalTranslation.take(3000),
                    coreMeanings = emptyList(),
                    literaryNote = finalNote.take(1200),
                    contextSentence = contextSentence.ifBlank { queryText }.take(1000),
                    pronunciation = "",
                    latencyMs = elapsed
                )
                putCachedLookup(
                    cacheKey = cacheKey,
                    result = lookupResult,
                    sourceLanguage = sourceLanguage,
                    targetLanguage = targetLanguage,
                    profile = profile,
                    simplify = simplify
                )
                Result.success(lookupResult)
            } catch (e: TimeoutCancellationException) {
                currentCoroutineContext().ensureActive()
                Log.e(TAG, "Streaming passage lookup timed out", e)
                Result.failure(
                    Exception("অনুবাদ সার্ভারে বেশি সময় লাগছে (টাইমআউট)। Retry চাপুন অথবা Switch to Instant ব্যবহার করুন।")
                )
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                Log.e(TAG, "Streaming passage lookup failed", e)
                Result.failure(formatFriendlyError(e, "অনুবাদ সম্পন্ন করা যায়নি। Retry চাপুন অথবা Switch to Instant ব্যবহার করুন।"))
            }
        }

        val prompt = buildLookupPrompt(
            queryText = queryText,
            contextSentence = contextSentence,
            bookTitle = bookTitle,
            sourceLanguage = sourceLanguage,
            targetLanguage = targetLanguage,
            profile = profile,
            simplify = simplify,
            glossaryMatches = glossaryMatches
        )

        // Single-word lookups & Fast mode route directly to ultra-fast Gemini Flash-Lite first!
        val preferLite = aiSpeed != "deep"
        val preferLiteFirst = !isPassage || aiSpeed == "fast"

        return try {
            val byokSystem = buildLiterarySystemInstruction() +
                "\nReturn ONLY valid JSON with keys: word (string), partOfSpeech (string), translatedText (string), coreMeanings (array of strings), literaryNote (string), contextSentence (string), pronunciation (string)."
            val rawJson = withTimeout(24_000L) {
                runViaActiveProvider(
                    systemInstruction = byokSystem,
                    prompt = prompt,
                    temperature = 0.2f,
                    maxOutputTokens = 2048,
                    expectJson = true,
                    disableThinking = preferLite,
                    preferLiteFirst = preferLiteFirst,
                    perAttemptTimeoutMs = 9_500L,
                    task = SmartTask.TRANSLATION
                ) {
                    val response = executeWithModelFallback(
                        preferLite = preferLite,
                        standardModel = lookupModelStandard,
                        liteModel = lookupModelLite,
                        hydrogenFallbackModel = lookupModelHydrogen,
                        primaryTimeoutMs = 11_000L,
                        fallbackTimeoutMs = 13_000L
                    ) { model ->
                        model.generateContent(prompt)
                    }
                    response.text.orEmpty()
                }
            }
            val elapsed = (System.currentTimeMillis() - startMs).coerceAtLeast(1L)
            if (rawJson.isBlank()) throw IllegalStateException("Gemini returned an empty lookup response.")
            val json = JSONObject(extractCleanJsonObject(rawJson))
            val meaningsArr = json.optJSONArray("coreMeanings") ?: JSONArray()
            val meanings = (0 until meaningsArr.length())
                .mapNotNull { meaningsArr.optString(it).trim().takeIf(String::isNotBlank) }
                .take(5)

            _perfMetrics.update {
                it.copy(
                    totalAiCalls = it.totalAiCalls + 1,
                    lastTranslationMs = elapsed
                )
            }

            val lookupResult = LookupAiResult(
                word = queryText.trim().take(240),
                partOfSpeech = json.optString("partOfSpeech").trim().ifBlank { if (isPassage) "passage" else "word" }.take(40),
                translatedText = json.optString("translatedText").trim().take(3000),
                coreMeanings = meanings,
                literaryNote = json.optString("literaryNote").trim().take(1200),
                contextSentence = json.optString("contextSentence").trim().ifBlank { contextSentence }.take(1000),
                pronunciation = json.optString("pronunciation").trim().take(120),
                latencyMs = elapsed
            )
            putCachedLookup(
                cacheKey = cacheKey,
                result = lookupResult,
                sourceLanguage = sourceLanguage,
                targetLanguage = targetLanguage,
                profile = profile,
                simplify = simplify
            )
            Result.success(lookupResult)
        } catch (e: TimeoutCancellationException) {
            currentCoroutineContext().ensureActive()
            Log.e(TAG, "Lookup timed out", e)
            Result.failure(
                Exception("অনুবাদ সার্ভারে বেশি সময় লাগছে (টাইমআউট)। Retry চাপুন অথবা Switch to Instant ব্যবহার করুন।")
            )
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            Log.e(TAG, "Lookup failed", e)
            Result.failure(formatFriendlyError(e, "অনুবাদ সম্পন্ন করা যায়নি। Retry চাপুন অথবা Switch to Instant ব্যবহার করুন।"))
        }
    }

    /**
     * 10-criteria Translation Quality Control (TQC) review pass.
     * Evaluates meaning, context, fluency, glossary adherence, and completeness without
     * inventing subscores when context is insufficient.
     */
    suspend fun reviewTranslationQuality(
        sourceText: String,
        initialTranslation: String,
        sourceLanguage: String,
        targetLanguage: String,
        profile: String,
        glossaryMatches: List<GlossaryEntity>
    ): Result<TqcReviewResponse> {
        val startMs = System.currentTimeMillis()
        val srcLabel = LanguageRegistry.displayName(sourceLanguage, includeNative = true)
        val tgtLabel = LanguageRegistry.displayName(targetLanguage, includeNative = true)
        val glossarySection = buildGlossaryPromptBlock(glossaryMatches)

        val prompt = """
            You are BoiPoka Studio v13's Translation Quality Control (TQC) Auditor.
            Audit the translation strictly across 10 criteria:
            1) Exact meaning accuracy, 2) Contextual/domain fit, 3) Natural target grammar & fluency,
            4) Glossary & terminology consistency, 5) Completeness (no omissions/hallucinations),
            6) Preservation of numbers, dates & named entities, 7) Tone/register fidelity ($profile),
            8) Idiom handling, 9) Script integrity ($tgtLabel), 10) Honest uncertainty signaling.
            
            Source ($srcLabel): "$sourceText"
            Initial Translation ($tgtLabel): "$initialTranslation"
            $glossarySection
            Rules:
            - Score each of the 5 dimensions 0..100, OR return -1 if context is insufficient (never guess).
            - Set hasGenuineError=true ONLY for real errors (meaning error, omission, wrong number, glossary breach). Do NOT mark minor stylistic preferences as errors.
            - Provide reviewedTranslation ONLY if genuinely improved; otherwise repeat the initial translation verbatim.
        """.trimIndent()

        return try {
            val byokSystem = "You are BoiPoka Studio's Translation Quality Control (TQC) Auditor. Return ONLY valid JSON with keys: meaningAccuracy (int -1..100), contextualAccuracy (int -1..100), grammarFluency (int -1..100), terminologyConsistency (int -1..100), completeness (int -1..100), uncertain (boolean), hasGenuineError (boolean), needsHumanReview (boolean), correctionType (string), reviewedTranslation (string), notes (array of strings)."
            val rawJson = runViaActiveProvider(
                systemInstruction = byokSystem,
                prompt = prompt,
                temperature = 0.1f,
                maxOutputTokens = 2048,
                expectJson = true,
                disableThinking = true
            ) {
                val response = executeWithModelFallback(
                    preferLite = true,
                    standardModel = tqcModelStandard,
                    liteModel = tqcModelLite,
                    hydrogenFallbackModel = tqcModelHydrogen
                ) { model ->
                    model.generateContent(prompt)
                }
                response.text.orEmpty()
            }
            val elapsed = (System.currentTimeMillis() - startMs).coerceAtLeast(1L)
            if (rawJson.isBlank()) throw IllegalStateException("Empty TQC review response.")
            val json = JSONObject(extractCleanJsonObject(rawJson))

            fun optScore(key: String): Int? {
                if (!json.has(key) || json.isNull(key)) return null
                val value = json.optInt(key, -1)
                return if (value in 0..100) value else null
            }

            val subscores = QualitySubscores(
                meaningAccuracy = optScore("meaningAccuracy"),
                contextualAccuracy = optScore("contextualAccuracy"),
                grammarFluency = optScore("grammarFluency"),
                terminologyConsistency = optScore("terminologyConsistency"),
                completeness = optScore("completeness")
            )
            val uncertain = json.optBoolean("uncertain", false)
            val reviewedText = json.optString("reviewedTranslation", initialTranslation).trim()
                .ifBlank { initialTranslation }
            val hasGenuineError = json.optBoolean("hasGenuineError", false)
            val needsHumanReview = json.optBoolean("needsHumanReview", false)
            val correctionType = json.optString("correctionType", "none").trim()
            val notesArr = json.optJSONArray("notes") ?: JSONArray()
            val aiNotes = (0 until notesArr.length())
                .mapNotNull { notesArr.optString(it).trim().takeIf(String::isNotBlank) }
                .take(4)

            val deterministicNotes = QualityEngine.runDeterministicChecks(
                sourceText = sourceText,
                translatedText = reviewedText,
                targetLanguage = targetLanguage,
                glossaryMatches = glossaryMatches
            )
            val scoreResult = QualityEngine.computeWeightedScore(
                subscores = subscores,
                insufficientContext = uncertain
            )

            _perfMetrics.update {
                it.copy(
                    totalAiCalls = it.totalAiCalls + 1,
                    lastQualityReviewMs = elapsed
                )
            }

            Result.success(
                TqcReviewResponse(
                    reviewedTranslation = reviewedText,
                    hasGenuineError = hasGenuineError || deterministicNotes.any { it.startsWith("[error]") },
                    needsHumanReview = needsHumanReview || scoreResult.uncertain || (scoreResult.score != null && scoreResult.score < 72),
                    correctionType = correctionType,
                    scoreResult = scoreResult,
                    notes = (deterministicNotes + aiNotes).distinct(),
                    latencyMs = elapsed
                )
            )
        } catch (e: TimeoutCancellationException) {
            Log.e(TAG, "TQC review timed out", e)
            Result.failure(Exception("Quality review timed out."))
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            Log.e(TAG, "TQC review failed", e)
            Result.failure(formatFriendlyError(e, "Quality review failed."))
        }
    }

    private fun buildGlossaryPromptBlock(glossaryMatches: List<GlossaryEntity>): String {
        if (glossaryMatches.isEmpty()) return ""
        val lines = glossaryMatches.take(15).joinToString("\n") { entry ->
            val lockTag = if (entry.locked) " [LOCKED — MUST USE EXACTLY]" else ""
            "- \"${entry.sourceTerm}\" => \"${entry.targetTerm}\"$lockTag"
        }
        return "\nMandatory Document Glossary Terms:\n$lines\n"
    }

    private fun scaleBitmapForAi(source: Bitmap, maxDimension: Int = 1024): Bitmap {
        val width = source.width
        val height = source.height
        if (width <= maxDimension && height <= maxDimension) return source
        val ratio = maxDimension.toFloat() / maxOf(width, height).toFloat()
        val newW = (width * ratio).toInt().coerceAtLeast(1)
        val newH = (height * ratio).toInt().coerceAtLeast(1)
        return Bitmap.createScaledBitmap(source, newW, newH, true)
    }

    private val ttsModelCache = ConcurrentHashMap<String, GenerativeModel>()

    internal fun cleanTextForNaturalSpeech(raw: String): String {
        return raw
            .replace(Regex("\\[Page\\s*\\d+]", RegexOption.IGNORE_CASE), "")
            .replace(Regex("\\*\\*([^*]+)\\*\\*"), "$1")
            .replace(Regex("__([^_]+)__"), "$1")
            .replace(Regex("[`*_#~]+"), " ")
            .replace("...", "… ")
            .replace("--", " — ")
            .replace(Regex("\\s+"), " ")
            .trim()
    }

    internal fun resolveTtsVoiceName(voicePersona: String): String {
        return BANGLA_VOICE_PERSONAS
            .firstOrNull { it.id.equals(voicePersona, ignoreCase = true) }
            ?.id ?: "Sulafat"
    }

    internal fun resolveTtsLanguageCode(languageCode: String, banglaAccent: String = "bn-BD"): String? {
        val canon = LanguageRegistry.canonicalize(languageCode)
        return when (canon) {
            "bn" -> when (banglaAccent) {
                "bn-BD" -> "bn-BD"
                "bn-IN" -> "bn-IN"
                else -> null
            }
            "en" -> "en-US"
            "hi" -> "hi-IN"
            "ur" -> "ur-PK"
            "ar" -> "ar-EG"
            "es" -> "es-US"
            "fr" -> "fr-FR"
            "de" -> "de-DE"
            "ja" -> "ja-JP"
            "ko" -> "ko-KR"
            "zh" -> "cmn-CN"
            else -> null
        }
    }

    internal fun buildTtsStyleDirective(
        voicePersona: String,
        narrationStyle: String,
        languageCode: String = "bn",
        textLength: Int = 100
    ): String {
        val persona = BANGLA_VOICE_PERSONAS
            .firstOrNull { it.id.equals(voicePersona, ignoreCase = true) }
            ?: BANGLA_VOICE_PERSONAS.first()
        val preset = NARRATION_STYLE_PRESETS
            .firstOrNull { it.id.equals(narrationStyle, ignoreCase = true) }
            ?: NARRATION_STYLE_PRESETS.first()
        val canon = LanguageRegistry.canonicalize(languageCode)
        if (canon == "bn") {
            return "${preset.stylePrompt}; ${persona.styleHint}"
        }
        val langName = LanguageRegistry.displayName(canon)
        if (textLength <= 48) {
            return "clear, natural, well-articulated native $langName pronunciation, spoken cleanly verbatim at a natural pace"
        }
        val adaptedHint = persona.styleHint.replace(Regex("native\\s+bengali", RegexOption.IGNORE_CASE), "native $langName")
        return "${preset.stylePrompt}; $adaptedHint"
    }

    @OptIn(PublicPreviewAPI::class)
    private fun getOrCreateTtsModel(
        modelName: String,
        voicePersona: String,
        bcp47LanguageCode: String?
    ): GenerativeModel {
        val voiceName = resolveTtsVoiceName(voicePersona)
        val langTag = if (modelName == MODEL_TTS_PREVIEW_FALLBACK) null else bcp47LanguageCode
        val cacheKey = "$modelName|$voiceName|${langTag.orEmpty()}"
        return ttsModelCache.getOrPut(cacheKey) {
            Firebase.ai.generativeModel(
                modelName = modelName,
                generationConfig = generationConfig {
                    responseModalities = listOf(ResponseModality.AUDIO)
                    speechConfig = if (langTag != null) {
                        SpeechConfig(voice = Voice(voiceName), languageCode = langTag)
                    } else {
                        SpeechConfig(voice = Voice(voiceName))
                    }
                }
            )
        }
    }

    internal fun buildHumanSpeechPrompt(
        text: String,
        languageCode: String,
        voicePersona: String
    ): String {
        val persona = BANGLA_VOICE_PERSONAS.firstOrNull { it.id.equals(voicePersona, ignoreCase = true) }
            ?: BANGLA_VOICE_PERSONAS.first()
        val isBangla = LanguageRegistry.canonicalize(languageCode) == "bn"
        val direction = if (isBangla) {
            "Narrate verbatim in natural Bengali as ${persona.styleHint}:"
        } else {
            val langName = LanguageRegistry.displayName(languageCode)
            "Narrate verbatim in natural $langName:"
        }
        return "$direction\n${text.trim()}"
    }

    @OptIn(PublicPreviewAPI::class)
    suspend fun synthesizeHumanSpeech(
        text: String,
        languageCode: String = "bn",
        voicePersona: String = "Sulafat",
        preferLiteModel: Boolean = false,
        narrationStyle: String = "storyteller",
        banglaAccent: String = "bn-BD"
    ): Result<SynthesizedSpeechAudio> {
        val cleaned = cleanTextForNaturalSpeech(text)
        if (cleaned.isBlank()) {
            return Result.failure(IllegalArgumentException("Text is empty."))
        }

        val byokCfg = byokStore?.currentConfig()
        val geminiTtsPool = currentGeminiKeyPoolOrNull()
        val preferGeminiByok = byokCfg?.mode == AiProviderMode.GOOGLE_GEMINI && geminiTtsPool != null
        val voiceName = resolveTtsVoiceName(voicePersona)
        val resolvedBcp47 = resolveTtsLanguageCode(languageCode, banglaAccent)
        val styleDirective = buildTtsStyleDirective(
            voicePersona = voicePersona,
            narrationStyle = narrationStyle,
            languageCode = languageCode,
            textLength = cleaned.length
        )

        val candidateNames = (if (preferLiteModel) {
            listOf(MODEL_TTS_LITE, MODEL_TTS, MODEL_TTS_PREVIEW_FALLBACK)
        } else {
            listOf(MODEL_TTS, MODEL_TTS_LITE, MODEL_TTS_PREVIEW_FALLBACK)
        }).distinct()

        return ttsNetworkMutex.withLock {
            suspend fun trySynthesizeViaGeminiByok(): Result<SynthesizedSpeechAudio> {
                val pool = geminiTtsPool
                    ?: return Result.failure(IllegalStateException("No saved Google Gemini BYOK key."))
                return try {
                    val audio = withTimeout(TTS_FALLBACK_TIMEOUT_MS + 10_000L) {
                        pool.executeWithRotation { apiKey, _ ->
                            ByokRestClient.synthesizeSpeechWithGoogleGemini(
                                apiKey = apiKey,
                                text = cleaned,
                                voiceName = voiceName,
                                languageCode = resolvedBcp47.orEmpty(),
                                styleDirective = styleDirective,
                                preferLiteModel = preferLiteModel
                            )
                        }
                    }
                    _perfMetrics.update { it.copy(totalAiCalls = it.totalAiCalls + 1) }
                    Result.success(audio.copy(usedByok = true))
                } catch (e: CancellationException) {
                    throw e
                } catch (e: Exception) {
                    Log.w(TAG, "Gemini BYOK TTS failed (voice=$voiceName): ${e.message}")
                    Result.failure(e)
                }
            }

            // Tier 1A: User's own Google Gemini BYOK key pool when GOOGLE_GEMINI provider is active
            if (preferGeminiByok) {
                val byokRes = trySynthesizeViaGeminiByok()
                if (byokRes.isSuccess) {
                    return@withLock byokRes
                }
                if (!byokCfg.autoFallbackToBuiltIn) {
                    return@withLock byokRes
                }
                Log.w(TAG, "Gemini BYOK TTS failed; falling back to Built-in Firebase TTS")
            }

            var nowMs = System.currentTimeMillis()
            val nonUnavailable = candidateNames.filter { it !in unavailableTtsModels }
            if (nonUnavailable.isEmpty()) {
                if (!preferGeminiByok && geminiTtsPool != null) {
                    val byokFallback = trySynthesizeViaGeminiByok()
                    if (byokFallback.isSuccess) return@withLock byokFallback
                }
                return@withLock Result.failure(Exception("All Gemini TTS models are unavailable in this region."))
            }

            var readyNames = nonUnavailable.filter { !isTtsModelOnCooldown(it, nowMs) }
            if (readyNames.isEmpty()) {
                val waitMs = soonestTtsCooldownRemainingMs(nonUnavailable, nowMs)
                if (waitMs in 1L..TTS_SHORT_WAIT_THRESHOLD_MS) {
                    delay(waitMs + 150L)
                    nowMs = System.currentTimeMillis()
                    readyNames = nonUnavailable.filter { !isTtsModelOnCooldown(it, nowMs) }
                }
            }

            if (readyNames.isEmpty()) {
                if (!preferGeminiByok && geminiTtsPool != null) {
                    Log.w(TAG, "Built-in Firebase TTS cooling down; falling back to saved Gemini BYOK key pool")
                    val byokFallback = trySynthesizeViaGeminiByok()
                    if (byokFallback.isSuccess) return@withLock byokFallback
                }
                val waitSecs = ((soonestTtsCooldownRemainingMs(nonUnavailable, nowMs).coerceAtLeast(1_000L)) + 999L) / 1_000L
                return@withLock Result.failure(
                    Exception("AI voice cooling down (${waitSecs}s) — auto-resuming shortly.")
                )
            }

            // Gentle inter-request pacing prevents burst 429 RPM throttling during continuous audiobooks
            val requiredSpacing = if (nowMs < ttsGentlePacingUntilMs) {
                TTS_POST_COOLDOWN_SPACING_MS
            } else {
                TTS_MIN_REQUEST_SPACING_MS
            }
            val elapsedSinceLast = nowMs - lastTtsNetworkCallMs
            if (lastTtsNetworkCallMs > 0L && elapsedSinceLast in 0L until requiredSpacing) {
                delay(requiredSpacing - elapsedSinceLast)
            }

            val startMs = System.currentTimeMillis()
            var lastError: Exception = IllegalStateException("Gemini TTS failed to synthesize audio.")

            for ((index, modelName) in readyNames.withIndex()) {
                val model = getOrCreateTtsModel(modelName, voicePersona, resolvedBcp47)
                val timeoutMs = if (index == 0) TTS_PRIMARY_TIMEOUT_MS else TTS_FALLBACK_TIMEOUT_MS
                val isLastCandidate = index == readyNames.lastIndex
                val maxAttempts = if (isLastCandidate) 2 else 1

                for (attempt in 1..maxAttempts) {
                    lastTtsNetworkCallMs = System.currentTimeMillis()
                    try {
                        val response = withTimeout(timeoutMs) {
                            if (modelName == MODEL_TTS_PREVIEW_FALLBACK) {
                                model.generateContent(cleaned)
                            } else {
                                val styledContent = content {
                                    part(
                                        TextPart(
                                            text = cleaned,
                                            speechMetadata = SpeechMetadata(style = styleDirective)
                                        )
                                    )
                                }
                                model.generateContent(styledContent)
                            }
                        }
                        val elapsed = (System.currentTimeMillis() - startMs).coerceAtLeast(1L)
                        val audioPart = response.candidates
                            .asSequence()
                            .flatMap { it.content.parts.asSequence() }
                            .filterIsInstance<InlineDataPart>()
                            .firstOrNull { it.inlineData.isNotEmpty() }

                        if (audioPart != null) {
                            clearTtsModelCooldown(modelName)
                            _perfMetrics.update { it.copy(totalAiCalls = it.totalAiCalls + 1) }
                            return@withLock Result.success(
                                SynthesizedSpeechAudio(
                                    bytes = audioPart.inlineData,
                                    mimeType = audioPart.mimeType,
                                    latencyMs = elapsed,
                                    usedByok = false
                                )
                            )
                        } else {
                            lastError = IllegalStateException("$modelName returned no audio data.")
                            Log.w(TAG, "$modelName returned no inline audio part for voice=$voicePersona (attempt=$attempt)")
                            if (attempt < maxAttempts) {
                                delay(TTS_TRANSIENT_RETRY_DELAY_MS)
                            }
                        }
                    } catch (e: TimeoutCancellationException) {
                        currentCoroutineContext().ensureActive()
                        Log.w(TAG, "$modelName timed out after ${timeoutMs}ms (attempt=$attempt)", e)
                        lastError = e
                        if (attempt < maxAttempts) {
                            delay(TTS_TRANSIENT_RETRY_DELAY_MS)
                        } else {
                            recordTtsTransientCooldown(modelName, isQuota = false)
                        }
                    } catch (e: CancellationException) {
                        throw e
                    } catch (e: Exception) {
                        val quotaErr = isQuotaError(e)
                        val dailyQuota = quotaErr && isDailyQuotaExhaustedError(e)
                        val unavailableErr = !quotaErr && isModelUnavailableError(e)
                        val transientErr = !quotaErr && !unavailableErr && isTransientAiFailure(e)

                        if (unavailableErr) {
                            unavailableTtsModels.add(modelName)
                            Log.w(TAG, "$modelName marked unavailable (404/unsupported): ${e.message}")
                            lastError = e
                            break
                        } else if (quotaErr) {
                            val cooldownMs = recordTtsTransientCooldown(
                                modelName = modelName,
                                isQuota = true,
                                isDailyQuota = dailyQuota
                            )
                            val secs = (cooldownMs + 999L) / 1_000L
                            Log.w(TAG, "$modelName hit rate limit; cooling down ${secs}s (daily=$dailyQuota): ${e.message}")
                            lastError = if (dailyQuota) {
                                e
                            } else {
                                Exception("AI voice cooling down (${secs}s) — auto-resuming shortly.")
                            }
                            break
                        } else if (transientErr && attempt < maxAttempts) {
                            Log.w(TAG, "$modelName transient error (retrying in ${TTS_TRANSIENT_RETRY_DELAY_MS}ms): ${e.message}")
                            lastError = e
                            delay(TTS_TRANSIENT_RETRY_DELAY_MS)
                        } else {
                            if (transientErr) {
                                recordTtsTransientCooldown(modelName, isQuota = false)
                            }
                            Log.w(TAG, "$modelName failed (voice=$voicePersona, lang=$resolvedBcp47): ${e.message}", e)
                            lastError = e
                            break
                        }
                    }
                }
            }

            // Tier 1B: Built-in Firebase TTS hit quota/unavailability -> fall back to saved Gemini BYOK key pool before dropping to Android Device TTS
            if (!preferGeminiByok && geminiTtsPool != null) {
                Log.w(TAG, "Built-in Firebase TTS failed (${lastError.message}); falling back to saved Gemini BYOK key pool")
                val byokFallback = trySynthesizeViaGeminiByok()
                if (byokFallback.isSuccess) {
                    return@withLock byokFallback
                }
            }
            Result.failure(lastError)
        }
    }

    private fun buildAskBookSchema(): Schema {
        return Schema.obj(
            properties = mapOf(
                "answer" to Schema.string(
                    description = "Clear, grounded answer in the reader's preferred language with inline [Page N] citations where relevant."
                ),
                "referencedPages" to Schema.array(
                    items = Schema.integer(description = "1-based page number cited in the answer"),
                    description = "List of 1-based page numbers referenced from the provided book excerpts"
                ),
                "followUpSuggestions" to Schema.array(
                    items = Schema.string(description = "Short natural follow-up question in the reader's language"),
                    description = "2 to 3 concise follow-up questions the reader might ask next"
                )
            )
        )
    }

    private fun createAskBookModel(modelName: String, level: ThinkingLevel): GenerativeModel =
        Firebase.ai.generativeModel(
            modelName = modelName,
            generationConfig = generationConfig {
                responseMimeType = "application/json"
                responseSchema = buildAskBookSchema()
                temperature = 0.25f
                maxOutputTokens = 4096
                thinkingConfig = thinkingConfig { thinkingLevel = level }
            },
            systemInstruction = content {
                text(
                    "You are BoiPoka Studio v13's 'Ask Your Book' literary reading companion. " +
                        "Answer questions strictly grounded in the provided book excerpts, cached translations, summaries, and reader notes. " +
                        "Always cite exact 1-based page numbers inline using [Page N] (for example, [Page 12]) whenever referencing a fact, quote, or scene, " +
                        "and list those same 1-based page numbers in referencedPages. " +
                        "If the provided excerpts do not contain enough information, honestly say so and suggest which pages to read next."
                )
            }
        )

    private val askBookModelStandard: GenerativeModel by lazy {
        createAskBookModel(MODEL_STANDARD, ThinkingLevel.LOW)
    }

    private val askBookModelHydrogen: GenerativeModel by lazy {
        createAskBookModel(MODEL_HYDROGEN_FALLBACK, ThinkingLevel.LOW)
    }

    private val askBookModelLite: GenerativeModel by lazy {
        Firebase.ai.generativeModel(
            modelName = MODEL_LITE,
            generationConfig = generationConfig {
                responseMimeType = "application/json"
                responseSchema = buildAskBookSchema()
                temperature = 0.25f
                maxOutputTokens = 4096
                thinkingConfig = thinkingConfig { thinkingLevel = ThinkingLevel.MINIMAL }
            },
            systemInstruction = content {
                text(
                    "You are BoiPoka Studio v13's 'Ask Your Book' literary reading companion. " +
                        "Answer strictly from the provided book excerpts and reader notes, citing exact 1-based page numbers inline as [Page N]."
                )
            }
        )
    }

    suspend fun askYourBook(
        bookTitle: String,
        question: String,
        currentPageNumber: Int,
        totalPages: Int,
        targetLanguage: String = "bn",
        pageContextSnippets: List<Pair<Int, String>>,
        highlightsAndNotes: List<String> = emptyList(),
        conversationHistory: List<AskBookTurn> = emptyList(),
        aiSpeed: String = "balanced"
    ): Result<AskBookResult> {
        val cleanQuestion = question.trim()
        if (cleanQuestion.isBlank()) {
            return Result.failure(IllegalArgumentException("Question cannot be empty."))
        }

        val startMs = System.currentTimeMillis()
        val tgtLabel = LanguageRegistry.displayName(targetLanguage, includeNative = true)

        val excerptsBlock = if (pageContextSnippets.isEmpty()) {
            "No extracted page text available yet; answer thoughtfully using the book title and current page context and let the reader know if more pages need to be viewed."
        } else {
            pageContextSnippets.take(10).joinToString("\n\n") { (pageOneBased, snippet) ->
                "--- [Page $pageOneBased] ---\n${snippet.trim().take(1200)}"
            }
        }

        val notesBlock = if (highlightsAndNotes.isEmpty()) {
            ""
        } else {
            "\nReader Highlights & Notes:\n" + highlightsAndNotes.take(12).joinToString("\n") { "- ${it.take(260)}" }
        }

        val historyBlock = if (conversationHistory.isEmpty()) {
            ""
        } else {
            "\nRecent Conversation:\n" + conversationHistory.takeLast(6).joinToString("\n") { turn ->
                val role = if (turn.isUser) "Reader" else "Companion"
                "$role: ${turn.text.take(400)}"
            }
        }

        val prompt = """
            Book: "$bookTitle"
            Current Page: Page $currentPageNumber of $totalPages
            Preferred Answer Language: $tgtLabel
            
            Book Context Excerpts:
            $excerptsBlock
            $notesBlock
            $historyBlock
            
            Reader Question: "$cleanQuestion"
            
            Instructions:
            - Respond warmly and accurately in $tgtLabel (unless the reader asks in another language).
            - Include inline clickable citations formatted strictly as [Page N] (ASCII digits inside brackets, e.g., [Page $currentPageNumber]) whenever citing a page.
            - Populate referencedPages with all cited 1-based page numbers (between 1 and $totalPages).
            - Provide 2-3 short, insightful follow-up questions in followUpSuggestions.
        """.trimIndent()

        return try {
            val byokSystem = "You are BoiPoka Studio's interactive Book Reading Companion. Return ONLY valid JSON with keys: answer (string with [Page N] citations), referencedPages (array of 1-based integers), followUpSuggestions (array of 2-3 short question strings)."
            val rawJson = runViaActiveProvider(
                systemInstruction = byokSystem,
                prompt = prompt,
                temperature = 0.25f,
                maxOutputTokens = 4096,
                expectJson = true,
                disableThinking = aiSpeed == "fast"
            ) {
                val response = executeWithModelFallback(
                    preferLite = aiSpeed == "fast",
                    standardModel = askBookModelStandard,
                    liteModel = askBookModelLite,
                    hydrogenFallbackModel = askBookModelHydrogen
                ) { model ->
                    model.generateContent(prompt)
                }
                response.text.orEmpty()
            }
            val elapsed = (System.currentTimeMillis() - startMs).coerceAtLeast(1L)
            if (rawJson.isBlank()) throw IllegalStateException("Empty Ask Your Book response.")
            val json = JSONObject(extractCleanJsonObject(rawJson))

            val answer = json.optString("answer").trim()
                .ifBlank { throw IllegalStateException("Empty answer from Gemini.") }

            val explicitPages = mutableListOf<Int>()
            val pagesArr = json.optJSONArray("referencedPages") ?: JSONArray()
            for (i in 0 until pagesArr.length()) {
                val p = pagesArr.optInt(i, -1)
                if (p in 1..totalPages.coerceAtLeast(1)) explicitPages.add(p)
            }

            val parsedPages = parsePageCitations(
                text = answer,
                explicitPages = explicitPages,
                maxPage = totalPages.coerceAtLeast(1)
            )

            val followUpsArr = json.optJSONArray("followUpSuggestions") ?: JSONArray()
            val followUps = (0 until followUpsArr.length())
                .mapNotNull { followUpsArr.optString(it).trim().takeIf(String::isNotBlank) }
                .take(3)

            _perfMetrics.update {
                it.copy(
                    totalAiCalls = it.totalAiCalls + 1,
                    lastTranslationMs = elapsed
                )
            }

            Result.success(
                AskBookResult(
                    answer = answer,
                    referencedPages = parsedPages,
                    followUpSuggestions = followUps,
                    latencyMs = elapsed
                )
            )
        } catch (e: TimeoutCancellationException) {
            Log.e(TAG, "Ask Your Book timed out", e)
            Result.failure(Exception("Ask Your Book timed out. Please try again."))
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            Log.e(TAG, "Ask Your Book failed", e)
            Result.failure(formatFriendlyError(e, "Could not answer right now. Please try again."))
        }
    }

    private fun buildStoryRecapSchema(): Schema {
        val characterSchema = Schema.obj(
            properties = mapOf(
                "name" to Schema.string(description = "Character or key figure name"),
                "roleBangla" to Schema.string(description = "Short 2-4 word role/relationship tag in the target language"),
                "descriptionBangla" to Schema.string(description = "1-2 concise sentences about who they are based ONLY on pages read so far")
            )
        )
        return Schema.obj(
            properties = mapOf(
                "summaryBangla" to Schema.string(description = "Spoiler-free cohesive recap of the story/arguments up to the reader's current page in the target language"),
                "keyEventsBangla" to Schema.array(
                    items = Schema.string(),
                    description = "3 to 6 chronological key events or ideas discovered up to this page in the target language"
                ),
                "characters" to Schema.array(
                    items = characterSchema,
                    description = "3 to 7 important characters, people, or core concepts introduced up to this page (strictly zero future spoilers)"
                )
            )
        )
    }

    private fun createStoryRecapModel(modelName: String, level: ThinkingLevel): GenerativeModel =
        Firebase.ai.generativeModel(
            modelName = modelName,
            generationConfig = generationConfig {
                responseMimeType = "application/json"
                responseSchema = buildStoryRecapSchema()
                temperature = 0.25f
                maxOutputTokens = 4096
                thinkingConfig = thinkingConfig { thinkingLevel = level }
            },
            systemInstruction = content {
                text(
                    "You are BoiPoka Studio's spoiler-free literary companion. " +
                        "Summarize ONLY the story events and characters strictly grounded in the pages provided up to the reader's current page. " +
                        "NEVER mention, hint at, or spoil any twist, ending, death, or event occurring after the reader's current page, even if you recognize the published book."
                )
            }
        )

    private val storyRecapModelStandard: GenerativeModel by lazy {
        createStoryRecapModel(MODEL_STANDARD, ThinkingLevel.LOW)
    }

    private val storyRecapModelHydrogen: GenerativeModel by lazy {
        createStoryRecapModel(MODEL_HYDROGEN_FALLBACK, ThinkingLevel.LOW)
    }

    private val storyRecapModelLite: GenerativeModel by lazy {
        Firebase.ai.generativeModel(
            modelName = MODEL_LITE,
            generationConfig = generationConfig {
                responseMimeType = "application/json"
                responseSchema = buildStoryRecapSchema()
                temperature = 0.25f
                maxOutputTokens = 4096
                thinkingConfig = thinkingConfig { thinkingLevel = ThinkingLevel.MINIMAL }
            },
            systemInstruction = content {
                text(
                    "You are BoiPoka Studio's spoiler-free literary companion. " +
                        "Summarize ONLY events and characters from the provided excerpts up to the reader's current page, with ZERO future spoilers."
                )
            }
        )
    }

    suspend fun generateSpoilerFreeRecap(
        bookTitle: String,
        upToPageOneBased: Int,
        pageExcerpts: List<Pair<Int, String>>,
        targetLanguage: String = "bn",
        aiSpeed: String = "balanced"
    ): Result<StoryRecapResult> {
        val startMs = System.currentTimeMillis()
        val tgtLabel = LanguageRegistry.displayName(targetLanguage, includeNative = true)
        val safeExcerpts = pageExcerpts
            .filter { (page, text) -> page in 1..upToPageOneBased && text.isNotBlank() }
            .sortedBy { it.first }
            .takeLast(14)

        val excerptsBlock = if (safeExcerpts.isEmpty()) {
            "Only page $upToPageOneBased has been opened so far with limited extracted text."
        } else {
            safeExcerpts.joinToString("\n\n") { (p, txt) ->
                "--- [Page $p] ---\n${txt.trim().take(900)}"
            }
        }

        val prompt = """
            Book: "$bookTitle"
            Reader's current progress: Page 1 through Page $upToPageOneBased (STRICT SPOILER BOUNDARY: DO NOT reveal anything after Page $upToPageOneBased).
            Output Language: $tgtLabel (write summaryBangla, keyEventsBangla, roleBangla, and descriptionBangla STRICTLY in natural, engaging $tgtLabel).

            Excerpts read so far (Pages <= $upToPageOneBased):
            $excerptsBlock

            Create a spoiler-free recap of the story so far and a clear character/concept guide based strictly on pages 1..$upToPageOneBased.
        """.trimIndent()

        val preferLite = aiSpeed == "fast"
        return try {
            val byokSystem = "You are BoiPoka Studio's spoiler-free literary companion. Summarize ONLY events up to the reader's current page with ZERO spoilers. Return ONLY valid JSON with keys: summaryBangla (string), keyEventsBangla (array of strings), characters (array of {name, roleBangla, descriptionBangla})."
            val rawJson = runViaActiveProvider(
                systemInstruction = byokSystem,
                prompt = prompt,
                temperature = 0.25f,
                maxOutputTokens = 4096,
                expectJson = true,
                disableThinking = preferLite
            ) {
                val response = executeWithModelFallback(
                    preferLite = preferLite,
                    standardModel = storyRecapModelStandard,
                    liteModel = storyRecapModelLite,
                    hydrogenFallbackModel = storyRecapModelHydrogen
                ) { model ->
                    model.generateContent(prompt)
                }
                response.text.orEmpty()
            }
            val elapsed = (System.currentTimeMillis() - startMs).coerceAtLeast(1L)
            if (rawJson.isBlank()) throw IllegalStateException("Gemini returned an empty recap response.")
            val json = JSONObject(extractCleanJsonObject(rawJson))

            val summary = json.optString("summaryBangla").trim()
                .ifBlank { throw IllegalStateException("Empty recap summary from Gemini.") }
            val eventsArr = json.optJSONArray("keyEventsBangla") ?: JSONArray()
            val events = (0 until eventsArr.length())
                .mapNotNull { eventsArr.optString(it).trim().takeIf(String::isNotBlank) }
                .take(8)
            val charsArr = json.optJSONArray("characters") ?: JSONArray()
            val characters = buildList {
                for (i in 0 until charsArr.length()) {
                    val obj = charsArr.optJSONObject(i) ?: continue
                    val name = obj.optString("name").trim()
                    if (name.isNotBlank()) {
                        add(
                            CharacterProfile(
                                name = name.take(100),
                                roleBangla = obj.optString("roleBangla").trim().take(80),
                                descriptionBangla = obj.optString("descriptionBangla").trim().take(500)
                            )
                        )
                    }
                }
            }.take(8)

            _perfMetrics.update {
                it.copy(
                    totalAiCalls = it.totalAiCalls + 1,
                    lastTranslationMs = elapsed
                )
            }

            Result.success(
                StoryRecapResult(
                    upToPage = upToPageOneBased,
                    summaryBangla = summary.take(4000),
                    keyEventsBangla = events,
                    characters = characters,
                    latencyMs = elapsed
                )
            )
        } catch (e: TimeoutCancellationException) {
            Log.e(TAG, "Spoiler-free recap timed out", e)
            Result.failure(Exception("Story recap timed out. Please try again."))
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            Log.e(TAG, "Spoiler-free recap failed", e)
            Result.failure(formatFriendlyError(e, "Could not generate story recap right now. Please try again."))
        }
    }

    /**
     * Printed Book / Note Camera Scanner (Multimodal Vision OCR + Bangla Translation + Vocabulary).
     */
    suspend fun scanPrintedPageBitmap(
        photoBitmap: Bitmap,
        targetLanguage: String = "bn",
        tone: String = "literary"
    ): Result<BookScanResult> {
        val startMs = System.currentTimeMillis()
        val scaled = scaleBitmapForAi(photoBitmap, maxDimension = 1280)
        val targetLabel = LanguageRegistry.displayName(targetLanguage, includeNative = true)
        val prompt = """
            You are BoiPoka Studio v13's Printed Book Camera Scanner & Literary Translator.
            Carefully OCR and read the printed book page, handwritten note, or study sheet in the attached photo.
            Ignore desk background, fingers, shadows, or skewed edges.
            Target Language: $targetLabel (write banglaTranslation, literaryNotes, and keyVocabulary meanings STRICTLY in natural $targetLabel).
            Tone: $tone.
            Return JSON with:
            1. englishExcerpt: clean OCR extracted text from the photo.
            2. banglaTranslation: faithful, fluid, complete translation in $targetLabel preserving paragraphs.
            3. literaryNotes: 1-2 crisp study or literary nuance notes in $targetLabel.
            4. keyVocabulary: 4 to 6 notable hard words or phrases with accurate $targetLabel meanings, part of speech, pronunciation, and short context sentence.
        """.trimIndent()

        return try {
            val byokSystem = buildLiterarySystemInstruction() +
                "\nReturn ONLY valid JSON with keys: englishExcerpt (string), banglaTranslation (string), literaryNotes (string), keyVocabulary (array of {word, partOfSpeech, banglaMeaning, literaryNote, contextSentence, pronunciation})."
            val rawJson = runViaActiveProvider(
                systemInstruction = byokSystem,
                prompt = prompt,
                temperature = 0.25f,
                maxOutputTokens = 8192,
                expectJson = true,
                imageBitmap = scaled,
                disableThinking = false
            ) {
                executeWithModelFallback(
                    preferLite = false,
                    standardModel = translationModelStandard,
                    liteModel = translationModelLite,
                    hydrogenFallbackModel = translationModelHydrogen
                ) { model ->
                    val buffer = StringBuilder()
                    model.generateContentStream(
                        content {
                            image(scaled)
                            text(prompt)
                        }
                    ).collect { chunk ->
                        buffer.append(chunk.text.orEmpty())
                    }
                    buffer.toString()
                }
            }
            val elapsed = (System.currentTimeMillis() - startMs).coerceAtLeast(1L)
            if (rawJson.isBlank()) throw IllegalStateException("Could not read text from the photo.")
            val json = JSONObject(extractCleanJsonObject(rawJson))
            val vocabArray = json.optJSONArray("keyVocabulary") ?: JSONArray()
            val words = buildList {
                for (i in 0 until vocabArray.length()) {
                    val item = vocabArray.optJSONObject(i) ?: continue
                    val word = item.optString("word").trim()
                    val meaning = item.optString("banglaMeaning").trim()
                    if (word.isNotBlank() && meaning.isNotBlank()) {
                        add(
                            SuggestedWord(
                                word = word.take(120),
                                partOfSpeech = item.optString("partOfSpeech").trim().take(40),
                                banglaMeaning = meaning.take(500),
                                literaryNote = item.optString("literaryNote").trim().take(800),
                                contextSentence = item.optString("contextSentence").trim().take(800),
                                pronunciation = item.optString("pronunciation").trim().take(120)
                            )
                        )
                    }
                }
            }
            _perfMetrics.update {
                it.copy(totalAiCalls = it.totalAiCalls + 1, lastTranslationMs = elapsed)
            }
            Result.success(
                BookScanResult(
                    extractedText = json.optString("englishExcerpt").trim().take(8000),
                    banglaTranslation = json.optString("banglaTranslation").trim().take(12000),
                    literaryNotes = json.optString("literaryNotes").trim().take(2500),
                    keyVocabulary = words,
                    latencyMs = elapsed
                )
            )
        } catch (e: TimeoutCancellationException) {
            Log.e(TAG, "Book photo scan timed out", e)
            Result.failure(Exception("Photo scan timed out. Please try again with a clearer photo."))
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            Log.e(TAG, "Book photo scan failed", e)
            Result.failure(formatFriendlyError(e, "Failed to scan and translate photo."))
        } finally {
            if (scaled !== photoBitmap && !scaled.isRecycled) {
                scaled.recycle()
            }
        }
    }

    private fun buildQuizSchema(): Schema {
        val mcqSchema = Schema.obj(
            properties = mapOf(
                "question" to Schema.string(description = "Clear multiple-choice question grounded in the excerpt"),
                "options" to Schema.array(
                    items = Schema.string(),
                    description = "Exactly 4 concise answer options"
                ),
                "correctIndex" to Schema.integer(description = "0-based index (0..3) of the single correct option"),
                "explanationBangla" to Schema.string(description = "1-2 sentence clear explanation in the target language")
            )
        )
        val shortQaSchema = Schema.obj(
            properties = mapOf(
                "question" to Schema.string(description = "Concise short-answer exam question"),
                "modelAnswerBangla" to Schema.string(description = "Crisp 2-3 sentence model answer in the target language")
            )
        )
        return Schema.obj(
            properties = mapOf(
                "titleBangla" to Schema.string(description = "Short quiz title in the target language"),
                "mcqs" to Schema.array(
                    items = mcqSchema,
                    description = "4 to 5 well-crafted multiple-choice questions"
                ),
                "shortQuestions" to Schema.array(
                    items = shortQaSchema,
                    description = "2 concise short-answer exam questions with model answers"
                )
            )
        )
    }

    private fun createQuizModel(modelName: String, level: ThinkingLevel): GenerativeModel =
        Firebase.ai.generativeModel(
            modelName = modelName,
            generationConfig = generationConfig {
                responseMimeType = "application/json"
                responseSchema = buildQuizSchema()
                temperature = 0.3f
                maxOutputTokens = 8192
                thinkingConfig = thinkingConfig { thinkingLevel = level }
            },
            systemInstruction = content {
                text(
                    "You are BoiPoka Studio's exam & reading comprehension quiz master. " +
                        "Generate accurate, strictly text-grounded MCQ and short-answer questions with clear explanations in the requested Target Language for students, IELTS, BCS, and deep readers."
                )
            }
        )

    private val quizModelStandard: GenerativeModel by lazy {
        createQuizModel(MODEL_STANDARD, ThinkingLevel.LOW)
    }

    private val quizModelHydrogen: GenerativeModel by lazy {
        createQuizModel(MODEL_HYDROGEN_FALLBACK, ThinkingLevel.LOW)
    }

    private val quizModelLite: GenerativeModel by lazy {
        Firebase.ai.generativeModel(
            modelName = MODEL_LITE,
            generationConfig = generationConfig {
                responseMimeType = "application/json"
                responseSchema = buildQuizSchema()
                temperature = 0.3f
                maxOutputTokens = 8192
                thinkingConfig = thinkingConfig { thinkingLevel = ThinkingLevel.MINIMAL }
            },
            systemInstruction = content {
                text(
                    "You are BoiPoka Studio's reading comprehension quiz generator. " +
                        "Generate accurate text-grounded MCQ and short-answer questions with clear explanations in the requested Target Language."
                )
            }
        )
    }

    suspend fun generatePageQuiz(
        bookTitle: String,
        pageNumberOneBased: Int,
        excerptText: String,
        focusMode: String = "comprehension", // "comprehension" | "exam" | "vocabulary"
        targetLanguage: String = "bn",
        aiSpeed: String = "balanced"
    ): Result<PageQuizResult> {
        val cleanText = excerptText.trim().take(7000)
        if (cleanText.length < 40) {
            return Result.failure(IllegalArgumentException("Not enough readable text on this page to build a quiz."))
        }
        val startMs = System.currentTimeMillis()
        val tgtLabel = LanguageRegistry.displayName(targetLanguage, includeNative = true)
        val focusInstruction = when (focusMode) {
            "exam" -> "EXAM PREP (IELTS / BCS / University): craft analytical inference, tone, main idea, and factual detail questions."
            "vocabulary" -> "VOCABULARY FOCUS: test contextual meanings, synonyms, idioms, and nuances of key words from the excerpt."
            else -> "READING COMPREHENSION: test plot, key facts, character motivation, and core takeaways clearly."
        }
        val prompt = """
            Book: "$bookTitle", Page $pageNumberOneBased.
            Focus: $focusInstruction
            Target Explanation Language: $tgtLabel (write titleBangla, explanationBangla, and modelAnswerBangla STRICTLY in natural $tgtLabel; write questions clearly in $tgtLabel or bilingual English+$tgtLabel when testing English vocabulary).

            Excerpt:
            "$cleanText"

            Create 4 to 5 MCQs (each with exactly 4 distinct options and valid correctIndex 0..3) plus 2 short exam Q&A items strictly grounded in the excerpt above.
        """.trimIndent()

        return try {
            val byokSystem = "You are BoiPoka Studio's reading comprehension quiz master. Return ONLY valid JSON with keys: titleBangla (string), mcqs (array of {question, options (4 strings), correctIndex (0..3), explanationBangla}), shortQuestions (array of {question, modelAnswerBangla})."
            val rawJson = runViaActiveProvider(
                systemInstruction = byokSystem,
                prompt = prompt,
                temperature = 0.3f,
                maxOutputTokens = 8192,
                expectJson = true,
                disableThinking = aiSpeed != "deep"
            ) {
                executeWithModelFallback(
                    preferLite = aiSpeed != "deep",
                    standardModel = quizModelStandard,
                    liteModel = quizModelLite,
                    hydrogenFallbackModel = quizModelHydrogen
                ) { model ->
                    val buffer = StringBuilder()
                    model.generateContentStream(prompt).collect { chunk ->
                        buffer.append(chunk.text.orEmpty())
                    }
                    buffer.toString()
                }
            }
            val elapsed = (System.currentTimeMillis() - startMs).coerceAtLeast(1L)
            if (rawJson.isBlank()) throw IllegalStateException("Gemini returned an empty quiz response.")
            val json = JSONObject(extractCleanJsonObject(rawJson))

            val mcqsArr = json.optJSONArray("mcqs") ?: JSONArray()
            val mcqs = buildList {
                for (i in 0 until mcqsArr.length()) {
                    val obj = mcqsArr.optJSONObject(i) ?: continue
                    val q = obj.optString("question").trim()
                    val optsArr = obj.optJSONArray("options") ?: continue
                    val opts = (0 until optsArr.length())
                        .mapNotNull { optsArr.optString(it).trim().takeIf(String::isNotBlank) }
                        .take(4)
                    if (q.isNotBlank() && opts.size >= 2) {
                        val rawCorrect = obj.optInt("correctIndex", -1)
                        if (rawCorrect !in 0..opts.lastIndex) continue
                        add(
                            QuizMcqItem(
                                question = q.take(500),
                                options = opts,
                                correctIndex = rawCorrect,
                                explanationBangla = obj.optString("explanationBangla").trim().take(700)
                            )
                        )
                    }
                }
            }.take(6)

            val shortArr = json.optJSONArray("shortQuestions") ?: JSONArray()
            val shorts = buildList {
                for (i in 0 until shortArr.length()) {
                    val obj = shortArr.optJSONObject(i) ?: continue
                    val q = obj.optString("question").trim()
                    val a = obj.optString("modelAnswerBangla").trim()
                    if (q.isNotBlank() && a.isNotBlank()) {
                        add(QuizShortQaItem(question = q.take(500), modelAnswerBangla = a.take(1000)))
                    }
                }
            }.take(3)

            if (mcqs.isEmpty()) throw IllegalStateException("Quiz had no valid questions.")

            _perfMetrics.update {
                it.copy(totalAiCalls = it.totalAiCalls + 1, lastTranslationMs = elapsed)
            }
            val defaultQuizTitle = if (LanguageRegistry.canonicalize(targetLanguage) == "bn") {
                "পৃষ্ঠা $pageNumberOneBased কুইজ"
            } else {
                "Page $pageNumberOneBased Quiz"
            }
            Result.success(
                PageQuizResult(
                    pageNumberOneBased = pageNumberOneBased,
                    focusMode = focusMode,
                    titleBangla = json.optString("titleBangla").trim().ifBlank { defaultQuizTitle },
                    mcqs = mcqs,
                    shortQuestions = shorts,
                    latencyMs = elapsed
                )
            )
        } catch (e: TimeoutCancellationException) {
            Log.e(TAG, "Page quiz generation timed out", e)
            Result.failure(Exception("Quiz generation timed out. Please try again."))
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            Log.e(TAG, "Page quiz generation failed", e)
            Result.failure(formatFriendlyError(e, "Could not generate quiz right now. Please try again."))
        }
    }

    companion object {
        const val STREAM_NOTE_DELIMITER = "---NOTE---"

        /**
         * Drains completed sentences from a streaming translation buffer whenever a sentence
         * terminator ('।', '.', '!', '?', or newline) followed by whitespace appears, leaving
         * any incomplete trailing fragment in [pending] for the next chunk.
         */
        internal fun drainCompleteAudiobookSentences(pending: StringBuilder): List<String> {
            val out = mutableListOf<String>()
            while (true) {
                val str = pending.toString()
                var splitAt = -1
                for (i in str.indices) {
                    val c = str[i]
                    val isEndPunct = c == '।' || c == '!' || c == '?' || c == '\n' ||
                        (c == '.' && i >= 3)
                    if (isEndPunct) {
                        val nextIdx = i + 1
                        if (c == '\n' || (nextIdx < str.length && str[nextIdx].isWhitespace())) {
                            // Group tiny fragments (< 18 chars) with the next sentence unless newline
                            if (c == '\n' || i >= 18) {
                                splitAt = nextIdx
                                break
                            }
                        }
                    }
                }
                if (splitAt <= 0) break
                val sentence = str.substring(0, splitAt).trim()
                pending.delete(0, splitAt)
                while (pending.isNotEmpty() && pending[0].isWhitespace()) {
                    pending.deleteCharAt(0)
                }
                if (sentence.isNotBlank()) {
                    out.add(sentence)
                }
            }
            return out
        }

        private val ALIGNED_TAG_REGEX = Regex("^\\s*(?:\\[(\\d+)]|(\\d+)[.):])\\s*(.+)$")
        private val STRAY_ID_TAG_REGEX = Regex("\\[\\d+]\\s*")

        /**
         * Drains newline-terminated `[ID] translated sentence` lines from a streaming buffer,
         * preserving exact 1-to-1 PDF sentence IDs without waiting for the entire page.
         */
        internal fun drainCompleteAlignedAudiobookLines(
            pending: StringBuilder,
            orderedPdfIds: List<Int>,
            fallbackCursor: IntArray
        ): List<Pair<Int, String>> {
            val out = mutableListOf<Pair<Int, String>>()
            while (true) {
                val nlIdx = pending.indexOf("\n")
                if (nlIdx < 0) break
                val rawLine = pending.substring(0, nlIdx).trim()
                pending.delete(0, nlIdx + 1)
                if (rawLine.isBlank()) continue
                parseAlignedAudiobookLine(rawLine, orderedPdfIds, fallbackCursor)?.let { out.add(it) }
            }
            return out
        }

        internal fun parseAlignedAudiobookLine(
            rawLine: String,
            orderedPdfIds: List<Int>,
            fallbackCursor: IntArray
        ): Pair<Int, String>? {
            if (orderedPdfIds.isEmpty()) return null
            val trimmed = rawLine.trim()
            if (trimmed.isBlank()) return null

            val match = ALIGNED_TAG_REGEX.matchEntire(trimmed)
            val parsedId = match?.groupValues?.getOrNull(1)?.toIntOrNull()
                ?: match?.groupValues?.getOrNull(2)?.toIntOrNull()
            val rawBody = match?.groupValues?.getOrNull(3) ?: trimmed
            val cleanText = rawBody
                .replace(STRAY_ID_TAG_REGEX, "")
                .replace(Regex("\\s+"), " ")
                .trim()
            if (cleanText.isBlank()) return null

            val matchedPos = if (parsedId != null) orderedPdfIds.indexOf(parsedId) else -1
            val resolvedId = if (matchedPos >= 0) {
                fallbackCursor[0] = (matchedPos + 1).coerceAtMost(orderedPdfIds.size)
                orderedPdfIds[matchedPos]
            } else {
                val idx = fallbackCursor[0].coerceIn(0, orderedPdfIds.lastIndex)
                fallbackCursor[0] = (idx + 1).coerceAtMost(orderedPdfIds.size)
                orderedPdfIds[idx]
            }
            return resolvedId to cleanText
        }

        /**
         * Determines whether text extracted from a PDF page is clean digital text suitable for
         * fast Text-First AI translation/summarization. Returns false for scanned/image PDFs or
         * garbled font encodings so the reader automatically falls back to Vision OCR.
         */
        fun isReadableExtractedPageText(extractedText: String): Boolean {
            val clean = extractedText.trim()
            if (clean.length < 80) return false
            val words = clean.split(Regex("\\s+")).filter { it.any(Char::isLetter) }
            if (words.size < 12) return false
            val replacementOrControl = clean.count { it == '\uFFFD' || (it.code < 32 && it != '\n' && it != '\r' && it != '\t') }
            val garbledRatio = replacementOrControl.toDouble() / clean.length.toDouble()
            return garbledRatio < 0.08
        }

        fun extractStreamingTranslationDisplay(rawBuffer: String): String {
            val trimmed = rawBuffer.trimStart()
            if (trimmed.isEmpty()) return ""
            val idx = trimmed.indexOf(STREAM_NOTE_DELIMITER)
            if (idx >= 0) {
                return trimmed.substring(0, idx).trim()
            }
            // Prevent a partial trailing "---NO" marker from flashing during streaming
            val partialMarkerIdx = trimmed.lastIndexOf("\n---")
            if (partialMarkerIdx >= 0 && trimmed.length - partialMarkerIdx <= STREAM_NOTE_DELIMITER.length + 2) {
                return trimmed.substring(0, partialMarkerIdx).trim()
            }
            return trimmed
        }

        fun parseStreamingPassageResponse(rawText: String): Pair<String, String> {
            val trimmed = rawText.trim()
            val idx = trimmed.indexOf(STREAM_NOTE_DELIMITER)
            return if (idx >= 0) {
                val translation = trimmed.substring(0, idx).trim()
                val note = trimmed.substring(idx + STREAM_NOTE_DELIMITER.length).trim()
                translation to note
            } else {
                trimmed to ""
            }
        }

        private val PAGE_CITATION_REGEX = Regex(
            pattern = "\\[(?:Page|Pages|Pg\\.?|P\\.?|পৃষ্ঠা|পাতা)\\s*([0-9০-৯]+)(?:\\s*[-–,]\\s*([0-9০-৯]+))?\\]",
            option = RegexOption.IGNORE_CASE
        )

        private fun normalizeDigitsToAscii(raw: String): String {
            val sb = StringBuilder(raw.length)
            for (ch in raw) {
                if (ch in '০'..'৯') {
                    sb.append(('0'.code + (ch.code - '০'.code)).toChar())
                } else {
                    sb.append(ch)
                }
            }
            return sb.toString()
        }

        fun parsePageCitations(
            text: String,
            explicitPages: List<Int> = emptyList(),
            maxPage: Int = Int.MAX_VALUE
        ): List<Int> {
            val safeMax = maxPage.coerceAtLeast(1)
            val result = linkedSetOf<Int>()
            explicitPages.forEach { p ->
                if (p in 1..safeMax) result.add(p)
            }
            PAGE_CITATION_REGEX.findAll(text).forEach { match ->
                val first = normalizeDigitsToAscii(match.groupValues[1]).toIntOrNull()
                if (first != null && first in 1..safeMax) result.add(first)
                val secondRaw = match.groupValues.getOrNull(2).orEmpty()
                val second = if (secondRaw.isNotBlank()) normalizeDigitsToAscii(secondRaw).toIntOrNull() else null
                if (second != null && second in 1..safeMax) result.add(second)
            }
            return result.sorted()
        }
        fun serializeSuggestedWords(words: List<SuggestedWord>): String {
            val arr = JSONArray()
            words.forEach { w ->
                arr.put(
                    JSONObject().apply {
                        put("word", w.word)
                        put("partOfSpeech", w.partOfSpeech)
                        put("banglaMeaning", w.banglaMeaning)
                        put("literaryNote", w.literaryNote)
                        put("contextSentence", w.contextSentence)
                        put("pronunciation", w.pronunciation)
                    }
                )
            }
            return arr.toString()
        }

        fun parseSuggestedWords(jsonStr: String): List<SuggestedWord> {
            if (jsonStr.isBlank()) return emptyList()
            return try {
                val arr = JSONArray(jsonStr)
                buildList {
                    for (i in 0 until arr.length()) {
                        val obj = arr.optJSONObject(i) ?: continue
                        val word = obj.optString("word")
                        if (word.isNotBlank()) {
                            add(
                                SuggestedWord(
                                    word = word,
                                    partOfSpeech = obj.optString("partOfSpeech"),
                                    banglaMeaning = obj.optString("banglaMeaning"),
                                    literaryNote = obj.optString("literaryNote"),
                                    contextSentence = obj.optString("contextSentence"),
                                    pronunciation = obj.optString("pronunciation")
                                )
                            )
                        }
                    }
                }
            } catch (_: Exception) {
                emptyList()
            }
        }

        fun serializeKeyPoints(points: List<String>): String {
            val arr = JSONArray()
            points.forEach { arr.put(it) }
            return arr.toString()
        }

        fun parseKeyPoints(jsonStr: String): List<String> {
            if (jsonStr.isBlank()) return emptyList()
            return try {
                val arr = JSONArray(jsonStr)
                (0 until arr.length()).mapNotNull { arr.optString(it).takeIf(String::isNotBlank) }
            } catch (_: Exception) {
                emptyList()
            }
        }

        const val BOOK_PDF_MAX_CHUNK_CHARS = 4_500
        const val BOOK_PDF_SUBCHUNK_DELAY_MS = 700L

        /**
         * Paragraph- and sentence-aware chunker for long/dense PDF pages.
         * Never truncates text — splits cleanly at paragraph boundaries, then sentence boundaries,
         * and finally word boundaries so 100% of every page is translated faithfully.
         */
        internal fun splitTextIntoBookChunks(
            text: String,
            maxChunkChars: Int = BOOK_PDF_MAX_CHUNK_CHARS
        ): List<String> {
            val normalized = text.replace("\r\n", "\n").trim()
            if (normalized.isEmpty()) return emptyList()
            val safeMax = maxChunkChars.coerceAtLeast(400)
            if (normalized.length <= safeMax) return listOf(normalized)

            val paragraphs = normalized
                .split(Regex("\n{2,}"))
                .map { it.trim() }
                .filter { it.isNotEmpty() }

            val chunks = mutableListOf<String>()
            val current = StringBuilder()

            fun flushCurrent() {
                val built = current.toString().trim()
                if (built.isNotEmpty()) {
                    chunks.add(built)
                }
                current.clear()
            }

            fun appendOversizedUnit(unit: String) {
                val sentences = unit.split(Regex("(?<=[.!?।])\\s+")).filter { it.isNotBlank() }
                val sentenceBuf = StringBuilder()
                for (sentence in sentences) {
                    if (sentence.length > safeMax) {
                        if (sentenceBuf.isNotEmpty()) {
                            chunks.add(sentenceBuf.toString().trim())
                            sentenceBuf.clear()
                        }
                        // Last-resort word-boundary split for giant run-on lines
                        val words = sentence.split(Regex("\\s+")).filter { it.isNotEmpty() }
                        val wordBuf = StringBuilder()
                        for (word in words) {
                            if (wordBuf.isNotEmpty() && wordBuf.length + 1 + word.length > safeMax) {
                                chunks.add(wordBuf.toString().trim())
                                wordBuf.clear()
                            }
                            if (word.length > safeMax) {
                                // Pathological token with no spaces
                                var offset = 0
                                while (offset < word.length) {
                                    val end = (offset + safeMax).coerceAtMost(word.length)
                                    chunks.add(word.substring(offset, end))
                                    offset = end
                                }
                            } else {
                                if (wordBuf.isNotEmpty()) wordBuf.append(' ')
                                wordBuf.append(word)
                            }
                        }
                        if (wordBuf.isNotEmpty()) {
                            chunks.add(wordBuf.toString().trim())
                        }
                    } else {
                        if (sentenceBuf.isNotEmpty() && sentenceBuf.length + 1 + sentence.length > safeMax) {
                            chunks.add(sentenceBuf.toString().trim())
                            sentenceBuf.clear()
                        }
                        if (sentenceBuf.isNotEmpty()) sentenceBuf.append(' ')
                        sentenceBuf.append(sentence)
                    }
                }
                if (sentenceBuf.isNotEmpty()) {
                    chunks.add(sentenceBuf.toString().trim())
                }
            }

            for (para in paragraphs) {
                if (para.length > safeMax) {
                    flushCurrent()
                    appendOversizedUnit(para)
                } else if (current.isEmpty()) {
                    current.append(para)
                } else if (current.length + 2 + para.length <= safeMax) {
                    current.append("\n\n").append(para)
                } else {
                    flushCurrent()
                    current.append(para)
                }
            }
            flushCurrent()
            return chunks.ifEmpty { listOf(normalized) }
        }

        /**
         * Strictly parses a multi-page batched Gemini response wrapped in
         * `<<<PAGE_N>>> ... <<<END_PAGE_N>>>` tags.
         * Returns `null` if ANY expected page is missing or blank so caller safely falls back to per-page mode.
         */
        internal fun parseBatchedPagesResponse(
            rawText: String,
            expectedPageNumbersOneBased: List<Int>
        ): Map<Int, String>? {
            if (rawText.isBlank() || expectedPageNumbersOneBased.isEmpty()) return null
            val cleaned = rawText
                .replace("\r\n", "\n")
                .trim()
                .replace(Regex("^```[a-zA-Z]*\\s*"), "")
                .replace(Regex("```\\s*$"), "")
                .trim()

            val result = LinkedHashMap<Int, String>(expectedPageNumbersOneBased.size)
            for (pageNum in expectedPageNumbersOneBased) {
                val pattern = Regex(
                    pattern = "<<<\\s*PAGE[_\\s-]*$pageNum\\s*>>>(.*?)<<<\\s*END[_\\s-]*PAGE[_\\s-]*$pageNum\\s*>>>",
                    options = setOf(RegexOption.DOT_MATCHES_ALL, RegexOption.IGNORE_CASE)
                )
                val match = pattern.find(cleaned) ?: return null
                val body = match.groupValues.getOrNull(1)?.trim().orEmpty()
                if (body.isBlank()) return null
                result[pageNum] = body
            }
            return if (result.size == expectedPageNumbersOneBased.size) result else null
        }
    }
}
