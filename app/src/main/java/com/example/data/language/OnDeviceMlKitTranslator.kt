package com.example.data.language

import android.util.Log
import com.google.mlkit.common.model.DownloadConditions
import com.google.mlkit.common.model.RemoteModelManager
import com.google.mlkit.nl.translate.TranslateLanguage
import com.google.mlkit.nl.translate.TranslateRemoteModel
import com.google.mlkit.nl.translate.Translation
import com.google.mlkit.nl.translate.Translator
import com.google.mlkit.nl.translate.TranslatorOptions
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.suspendCancellableCoroutine
import kotlinx.coroutines.withContext
import java.util.concurrent.ConcurrentHashMap
import java.util.concurrent.atomic.AtomicInteger
import kotlin.coroutines.resume

private const val TAG = "OnDeviceMlKitTranslator"

data class OfflineModelPackState(
    val downloadedLanguages: Set<String> = emptySet(),
    val downloadingLanguage: String? = null,
    val statusMessage: String? = null,
    val lastError: String? = null,
    val isRefreshing: Boolean = false
) {
    val isBanglaEnglishReady: Boolean
        get() = "bn" in downloadedLanguages && "en" in downloadedLanguages
}

data class OnDeviceTranslationResult(
    val translatedText: String,
    val resolvedSourceLanguage: String,
    val targetLanguage: String,
    val latencyMs: Long
)

/**
 * BoiPoka Studio Hybrid On-Device Neural Translator powered by Google ML Kit Translation (~30 MB per language).
 *
 * Works 100% offline on Android 7.0+ (API 24+) devices with minimal RAM footprint, serving:
 *   1. Instant Offline-First mode (`translationMode == "basic"`) for full sentences, paragraphs & pages
 *   2. Automatic offline fallback whenever Gemini 4 Hydrogen cloud translation is unreachable or quota-limited
 */
class OnDeviceMlKitTranslator {

    private val _state = MutableStateFlow(OfflineModelPackState())
    val state: StateFlow<OfflineModelPackState> = _state.asStateFlow()

    private val translatorLock = Any()
    private val inUseCounts = ConcurrentHashMap<String, AtomicInteger>()
    // Bounded LRU pool (max 3 active native ML Kit Translator instances) to cap native RAM (~30-50 MB each)
    private val translatorCache = object : LinkedHashMap<String, Translator>(4, 0.75f, true) {
        override fun removeEldestEntry(eldest: MutableMap.MutableEntry<String, Translator>?): Boolean {
            if (size > MAX_ACTIVE_TRANSLATORS && eldest != null) {
                val active = inUseCounts[eldest.key]?.get() ?: 0
                if (active <= 0) {
                    runCatching { eldest.value.close() }
                    return true
                }
            }
            return false
        }
    }

    private fun safeModelManager(): RemoteModelManager? {
        return try {
            RemoteModelManager.getInstance()
        } catch (t: Throwable) {
            Log.w(TAG, "ML Kit RemoteModelManager unavailable in this environment: ${t.message}")
            null
        }
    }

    suspend fun refreshDownloadedModels(): Set<String> = withContext(Dispatchers.IO) {
        val manager = safeModelManager() ?: return@withContext _state.value.downloadedLanguages
        _state.update { it.copy(isRefreshing = true) }
        val result = suspendCancellableCoroutine<Set<String>> { cont ->
            try {
                manager.getDownloadedModels(TranslateRemoteModel::class.java)
                    .addOnSuccessListener { models ->
                        val codes = models.mapNotNull { it.language }.toSet()
                        if (cont.isActive) cont.resume(codes)
                    }
                    .addOnFailureListener { err ->
                        Log.w(TAG, "Failed to query downloaded ML Kit models: ${err.message}")
                        if (cont.isActive) cont.resume(_state.value.downloadedLanguages)
                    }
            } catch (t: Throwable) {
                Log.w(TAG, "ML Kit query exception: ${t.message}")
                if (cont.isActive) cont.resume(_state.value.downloadedLanguages)
            }
        }
        _state.update { it.copy(downloadedLanguages = result, isRefreshing = false) }
        result
    }

    suspend fun isPairReadyOffline(sourceLanguage: String, targetLanguage: String): Boolean {
        val src = toMlKitCode(sourceLanguage) ?: return false
        val tgt = toMlKitCode(targetLanguage) ?: return false
        if (src == tgt) return true
        val downloaded = _state.value.downloadedLanguages.ifEmpty { refreshDownloadedModels() }
        // ML Kit uses English as a pivot when translating between two non-English languages
        val needsEnglishPivot = src != TranslateLanguage.ENGLISH && tgt != TranslateLanguage.ENGLISH
        return src in downloaded && tgt in downloaded && (!needsEnglishPivot || TranslateLanguage.ENGLISH in downloaded)
    }

    suspend fun downloadLanguagePack(
        languageCode: String,
        requireWifi: Boolean = false
    ): Result<Unit> = withContext(Dispatchers.IO) {
        val mlCode = toMlKitCode(languageCode)
            ?: return@withContext Result.failure(IllegalArgumentException("Offline pack not supported for $languageCode."))
        val manager = safeModelManager()
            ?: return@withContext Result.failure(IllegalStateException("Google ML Kit is unavailable on this device."))

        _state.update {
            it.copy(
                downloadingLanguage = mlCode,
                lastError = null,
                statusMessage = "Downloading offline pack (${LanguageRegistry.displayName(mlCode)})…"
            )
        }

        val conditions = DownloadConditions.Builder().apply {
            if (requireWifi) requireWifi()
        }.build()

        // Ensure English pivot model is also present so EN <-> Target works out of the box
        val codesToDownload = buildList {
            if (mlCode != TranslateLanguage.ENGLISH && TranslateLanguage.ENGLISH !in _state.value.downloadedLanguages) {
                add(TranslateLanguage.ENGLISH)
            }
            add(mlCode)
        }.distinct()

        var completedNormally = false
        try {
            for (code in codesToDownload) {
                val model = TranslateRemoteModel.Builder(code).build()
                val downloadResult = suspendCancellableCoroutine<Result<Unit>> { cont ->
                    try {
                        manager.download(model, conditions)
                            .addOnSuccessListener {
                                if (cont.isActive) cont.resume(Result.success(Unit))
                            }
                            .addOnFailureListener { err ->
                                if (cont.isActive) cont.resume(Result.failure(err))
                            }
                            .addOnCanceledListener {
                                if (cont.isActive) cont.resume(Result.failure(IllegalStateException("Download cancelled.")))
                            }
                    } catch (t: Throwable) {
                        if (cont.isActive) cont.resume(Result.failure(t))
                    }
                }
                if (downloadResult.isFailure) {
                    val err = downloadResult.exceptionOrNull()
                    _state.update {
                        it.copy(
                            downloadingLanguage = null,
                            lastError = err?.localizedMessage ?: "Offline model download failed.",
                            statusMessage = null
                        )
                    }
                    completedNormally = true
                    return@withContext downloadResult
                }
            }

            val updated = refreshDownloadedModels()
            _state.update {
                it.copy(
                    downloadedLanguages = updated,
                    downloadingLanguage = null,
                    lastError = null,
                    statusMessage = "${LanguageRegistry.displayName(mlCode)} offline pack ready!"
                )
            }
            completedNormally = true
            Result.success(Unit)
        } finally {
            if (!completedNormally) {
                _state.update {
                    if (it.downloadingLanguage == mlCode) it.copy(downloadingLanguage = null) else it
                }
            }
        }
    }

    suspend fun deleteLanguagePack(languageCode: String): Result<Unit> = withContext(Dispatchers.IO) {
        val mlCode = toMlKitCode(languageCode)
            ?: return@withContext Result.failure(IllegalArgumentException("Unsupported language $languageCode"))
        val manager = safeModelManager()
            ?: return@withContext Result.failure(IllegalStateException("Google ML Kit is unavailable."))

        // Close any cached translators referencing this language under lock
        synchronized(translatorLock) {
            val keysToClose = translatorCache.keys.filter { it.startsWith("$mlCode|") || it.endsWith("|$mlCode") }
            keysToClose.forEach { key ->
                if ((inUseCounts[key]?.get() ?: 0) <= 0) {
                    translatorCache.remove(key)?.let { runCatching { it.close() } }
                }
            }
        }

        val model = TranslateRemoteModel.Builder(mlCode).build()
        val res = suspendCancellableCoroutine<Result<Unit>> { cont ->
            try {
                manager.deleteDownloadedModel(model)
                    .addOnSuccessListener {
                        if (cont.isActive) cont.resume(Result.success(Unit))
                    }
                    .addOnFailureListener { err ->
                        if (cont.isActive) cont.resume(Result.failure(err))
                    }
            } catch (t: Throwable) {
                if (cont.isActive) cont.resume(Result.failure(t))
            }
        }

        val updated = refreshDownloadedModels()
        _state.update {
            it.copy(
                downloadedLanguages = updated,
                lastError = res.exceptionOrNull()?.localizedMessage,
                statusMessage = if (res.isSuccess) "Removed ${LanguageRegistry.displayName(mlCode)} offline pack." else null
            )
        }
        res
    }

    /**
     * Translates a word, sentence, or multi-paragraph page 100% on-device using ML Kit
     * ONLY if the required offline language pack(s) are already downloaded locally.
     * Preserves paragraph breaks so full-page offline translations stay cleanly formatted.
     */
    suspend fun translateIfDownloaded(
        text: String,
        sourceLanguage: String = LanguageRegistry.AUTO,
        targetLanguage: String = "bn"
    ): OnDeviceTranslationResult? = withContext(Dispatchers.IO) {
        val cleaned = text.trim()
        if (cleaned.isBlank()) return@withContext null

        val resolvedSource = resolveSourceCode(cleaned, sourceLanguage, targetLanguage)
        val srcMl = toMlKitCode(resolvedSource) ?: return@withContext null
        val tgtMl = toMlKitCode(targetLanguage) ?: return@withContext null
        if (srcMl == tgtMl) {
            return@withContext OnDeviceTranslationResult(
                translatedText = cleaned,
                resolvedSourceLanguage = srcMl,
                targetLanguage = tgtMl,
                latencyMs = 1L
            )
        }

        if (!isPairReadyOffline(srcMl, tgtMl)) return@withContext null

        val pairKey = "$srcMl|$tgtMl"
        val startMs = System.currentTimeMillis()
        val translator = getOrCreateTranslator(srcMl, tgtMl) ?: return@withContext null
        val counter = inUseCounts.getOrPut(pairKey) { AtomicInteger(0) }
        counter.incrementAndGet()
        val translatedParagraphs = mutableListOf<String>()
        try {
            // Preserve paragraph structure for multi-paragraph passages / full pages
            val paragraphs = splitParagraphsForOfflineTranslation(cleaned)
            for (para in paragraphs) {
                val out = translateSingleBlock(translator, para) ?: return@withContext null
                translatedParagraphs.add(out)
            }
        } finally {
            counter.decrementAndGet()
        }

        val joined = translatedParagraphs.joinToString("\n\n").trim()
        if (joined.isBlank()) return@withContext null

        val elapsed = (System.currentTimeMillis() - startMs).coerceAtLeast(1L)
        OnDeviceTranslationResult(
            translatedText = joined,
            resolvedSourceLanguage = srcMl,
            targetLanguage = tgtMl,
            latencyMs = elapsed
        )
    }

    private fun getOrCreateTranslator(srcMl: String, tgtMl: String): Translator? {
        val key = "$srcMl|$tgtMl"
        return synchronized(translatorLock) {
            translatorCache[key]?.let { return@synchronized it }
            try {
                val options = TranslatorOptions.Builder()
                    .setSourceLanguage(srcMl)
                    .setTargetLanguage(tgtMl)
                    .build()
                val created = Translation.getClient(options)
                translatorCache[key] = created
                created
            } catch (t: Throwable) {
                Log.w(TAG, "Failed to create ML Kit translator $srcMl->$tgtMl: ${t.message}")
                null
            }
        }
    }

    private suspend fun translateSingleBlock(translator: Translator, block: String): String? {
        return suspendCancellableCoroutine { cont ->
            try {
                translator.translate(block)
                    .addOnSuccessListener { translated ->
                        if (cont.isActive) cont.resume(translated?.trim())
                    }
                    .addOnFailureListener { err ->
                        Log.w(TAG, "ML Kit on-device translate failed: ${err.message}")
                        if (cont.isActive) cont.resume(null)
                    }
            } catch (t: Throwable) {
                Log.w(TAG, "ML Kit translate exception: ${t.message}")
                if (cont.isActive) cont.resume(null)
            }
        }
    }

    /**
     * Releases all cached native ML Kit Translator instances except the most recently used one,
     * reducing native RAM under memory pressure while keeping instant lookup for the active language pair.
     */
    fun trimIdleTranslators(keepMostRecent: Int = 1) {
        synchronized(translatorLock) {
            val targetKeep = keepMostRecent.coerceAtLeast(0)
            val iterator = translatorCache.entries.iterator()
            while (translatorCache.size > targetKeep && iterator.hasNext()) {
                val entry = iterator.next()
                if ((inUseCounts[entry.key]?.get() ?: 0) <= 0) {
                    runCatching { entry.value.close() }
                    iterator.remove()
                }
            }
        }
    }

    internal fun activeCachedTranslatorCount(): Int = synchronized(translatorLock) { translatorCache.size }

    fun closeAll() {
        synchronized(translatorLock) {
            translatorCache.values.forEach { runCatching { it.close() } }
            translatorCache.clear()
        }
    }

    companion object {
        const val MAX_ACTIVE_TRANSLATORS = 3
        val POPULAR_OFFLINE_PACKS: List<Pair<String, String>> = listOf(
            "bn" to "বাংলা (EN ↔ BN)",
            "hi" to "हिन्दी (Hindi)",
            "ar" to "العربية (Arabic)",
            "ur" to "اردو (Urdu)",
            "es" to "Español (Spanish)",
            "fr" to "Français (French)"
        )

        internal fun resolveSourceCode(
            text: String,
            sourceLanguage: String,
            targetLanguage: String
        ): String {
            val canonSrc = LanguageRegistry.canonicalize(sourceLanguage)
            if (canonSrc !in setOf(LanguageRegistry.AUTO, "und", "mixed", "")) {
                return canonSrc
            }
            val detected = LanguageDetector.detect(text).language
            if (detected !in setOf(LanguageRegistry.AUTO, "und", "mixed", "")) {
                return detected
            }
            return if (LanguageRegistry.canonicalize(targetLanguage) == "en") "bn" else "en"
        }

        internal fun toMlKitCode(languageTag: String): String? {
            val canon = LanguageRegistry.canonicalize(languageTag)
            if (canon.isBlank() || canon in setOf(LanguageRegistry.AUTO, "und", "mixed")) return null
            val base = canon.substringBefore('-').lowercase()
            return when (base) {
                "en" -> TranslateLanguage.ENGLISH
                "bn" -> TranslateLanguage.BENGALI
                "hi" -> TranslateLanguage.HINDI
                "ur" -> TranslateLanguage.URDU
                "ar" -> TranslateLanguage.ARABIC
                "es" -> TranslateLanguage.SPANISH
                "fr" -> TranslateLanguage.FRENCH
                "de" -> TranslateLanguage.GERMAN
                "ja" -> TranslateLanguage.JAPANESE
                "ko" -> TranslateLanguage.KOREAN
                "zh" -> TranslateLanguage.CHINESE
                "pt" -> TranslateLanguage.PORTUGUESE
                "ru" -> TranslateLanguage.RUSSIAN
                "tr" -> TranslateLanguage.TURKISH
                "it" -> TranslateLanguage.ITALIAN
                "nl" -> TranslateLanguage.DUTCH
                "id" -> TranslateLanguage.INDONESIAN
                "vi" -> TranslateLanguage.VIETNAMESE
                "th" -> TranslateLanguage.THAI
                "fa" -> TranslateLanguage.PERSIAN
                "ta" -> TranslateLanguage.TAMIL
                "te" -> TranslateLanguage.TELUGU
                "mr" -> TranslateLanguage.MARATHI
                "gu" -> TranslateLanguage.GUJARATI
                else -> TranslateLanguage.fromLanguageTag(base)
            }
        }

        internal fun splitParagraphsForOfflineTranslation(text: String, maxBlockChars: Int = 900): List<String> {
            val rawParas = text.replace("\r\n", "\n")
                .split(Regex("\\n\\s*\\n+"))
                .map { it.replace(Regex("\\s+"), " ").trim() }
                .filter { it.isNotBlank() }
            if (rawParas.isEmpty()) return listOf(text.trim()).filter { it.isNotBlank() }

            val blocks = mutableListOf<String>()
            for (p in rawParas) {
                if (p.length <= maxBlockChars) {
                    blocks.add(p)
                } else {
                    val sentences = p.split(Regex("(?<=[।.!?])\\s+"))
                    val buf = StringBuilder()
                    for (s in sentences) {
                        if (buf.length + s.length + 1 <= maxBlockChars) {
                            if (buf.isNotEmpty()) buf.append(' ')
                            buf.append(s)
                        } else {
                            if (buf.isNotEmpty()) blocks.add(buf.toString())
                            buf.clear()
                            buf.append(s)
                        }
                    }
                    if (buf.isNotEmpty()) blocks.add(buf.toString())
                }
            }
            return blocks
        }
    }
}
