package com.example.data.pdf

import android.content.Context
import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.pdf.PdfRenderer
import android.os.ParcelFileDescriptor
import android.util.Log
import com.example.data.ai.BanglaPdfBatchPageInput
import com.example.data.ai.BatchParseFallbackException
import com.example.data.ai.BoiPokaAiRepository
import com.example.data.ai.DualApiOrchestrator
import com.example.data.ai.DualIndexedTask
import com.example.data.ai.DualProviderLane
import com.example.data.ai.DualRoutingPolicy
import com.example.data.ai.OpenRouterModelTier
import com.example.data.language.LanguageRegistry
import com.example.data.language.OnDeviceMlKitTranslator
import com.example.data.local.BookDao
import com.example.data.local.BookEntity
import com.example.data.local.GlossaryDao
import com.example.data.local.GlossaryEntity
import com.example.data.local.PageAiCacheDao
import com.example.data.local.PageAiCacheEntity
import com.tom_roush.pdfbox.android.PDFBoxResourceLoader
import com.tom_roush.pdfbox.io.MemoryUsageSetting
import com.tom_roush.pdfbox.pdmodel.PDDocument
import com.tom_roush.pdfbox.text.PDFTextStripper
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.channels.Channel
import kotlinx.coroutines.channels.ClosedSendChannelException
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.delay
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import kotlinx.coroutines.withTimeoutOrNull
import java.io.File
import java.util.concurrent.atomic.AtomicLong

private const val TAG = "BanglaPdfConverter"

enum class BanglaConvertEngine(
    val id: String,
    val titleBangla: String,
    val subtitleBangla: String,
    val badge: String
) {
    OFFLINE_FAST(
        id = "offline_fast",
        titleBangla = "Fast Offline (Unlimited)",
        subtitleBangla = "৫০০ পেজ পর্যন্ত সম্পূর্ণ ফ্রি ও অফলাইন • কোনো লিমিট নেই",
        badge = "500p Best"
    ),
    SMART_HYBRID(
        id = "smart_hybrid",
        titleBangla = "Smart Hybrid (Book-Grade + Offline)",
        subtitleBangla = "Gemini 4 Book-Grade অনুবাদ + Glossary; কোটা শেষ হলে অফলাইনে শেষ করবে",
        badge = "Best Balance"
    ),
    GEMINI_LITERARY(
        id = "gemini_literary",
        titleBangla = "Gemini 4 Book-Grade AI",
        subtitleBangla = "প্রকাশনা-মানের সাহিত্যিক বাংলা + Glossary + পাতার ধারাবাহিকতা",
        badge = "Book-Grade"
    )
}

enum class BanglaConversionPhase {
    IDLE,
    PREPARING_MODEL,
    TRANSLATING,
    BUILDING_PDF,
    PAUSED,
    COMPLETED,
    FAILED
}

data class BanglaPdfConversionConfig(
    val book: BookEntity,
    val startPageOneBased: Int = 1,
    val endPageOneBased: Int = book.totalPages.coerceIn(1, BanglaPdfConversionEngine.MAX_PAGES_PER_JOB),
    val engine: BanglaConvertEngine = BanglaConvertEngine.OFFLINE_FAST,
    val layoutMode: BanglaPdfLayoutMode = BanglaPdfLayoutMode.CLEAN_BANGLA,
    val tone: String = "literary",
    val sourceLanguage: String = "en",
    val targetLanguage: String = "bn",
    val autoFallbackToOfflineOnQuota: Boolean = true,
    val autoAddToLibrary: Boolean = true
)

@androidx.compose.runtime.Immutable
data class BanglaPdfConversionState(
    val phase: BanglaConversionPhase = BanglaConversionPhase.IDLE,
    val bookId: String = "",
    val bookTitle: String = "",
    val sourceLanguage: String = "en",
    val targetLanguage: String = "bn",
    val startPageOneBased: Int = 1,
    val endPageOneBased: Int = 1,
    val totalPagesInJob: Int = 0,
    val completedPages: Int = 0,
    val currentPageOneBased: Int = 0,
    val reusedCachedPages: Int = 0,
    val aiTranslatedPages: Int = 0,
    val offlineTranslatedPages: Int = 0,
    val ocrExtractedPages: Int = 0,
    val buildBatchDone: Int = 0,
    val buildBatchTotal: Int = 0,
    val engine: BanglaConvertEngine = BanglaConvertEngine.OFFLINE_FAST,
    val layoutMode: BanglaPdfLayoutMode = BanglaPdfLayoutMode.CLEAN_BANGLA,
    val statusDetail: String = "",
    val errorMessage: String? = null,
    val outputFilePath: String = "",
    val outputRenderedPages: Int = 0,
    val outputFileSizeBytes: Long = 0L,
    val importedLibraryBookId: String = "",
    val savedDownloadsPath: String = "",
    val startedAtMillis: Long = 0L,
    val lastTranslatedPreview: String = "",
    val isRateLimitRetrying: Boolean = false,
    val retryAttempt: Int = 0,
    val retryMaxAttempts: Int = 0,
    val retryCountdownSeconds: Int = 0,
    val totalRetryRecoveries: Int = 0,
    val batchedApiCallsSaved: Int = 0,
    val chunkedLongPages: Int = 0,
    val isDualTurboActive: Boolean = false,
    val activeProviderBadge: String = ""
) {
    val isActive: Boolean
        get() = phase == BanglaConversionPhase.PREPARING_MODEL ||
            phase == BanglaConversionPhase.TRANSLATING ||
            phase == BanglaConversionPhase.BUILDING_PDF

    val progressFraction: Float
        get() = when (phase) {
            BanglaConversionPhase.COMPLETED -> 1f
            BanglaConversionPhase.PREPARING_MODEL -> 0.04f
            BanglaConversionPhase.BUILDING_PDF -> {
                val buildFrac = if (buildBatchTotal > 0) buildBatchDone.toFloat() / buildBatchTotal else 0.5f
                (0.90f + buildFrac * 0.09f).coerceIn(0.90f, 0.99f)
            }
            BanglaConversionPhase.TRANSLATING -> {
                if (totalPagesInJob > 0) {
                    val base = (completedPages.toFloat() / totalPagesInJob.toFloat()) * 0.86f
                    (0.04f + base).coerceIn(0.04f, 0.90f)
                } else 0.04f
            }
            BanglaConversionPhase.PAUSED -> {
                if (totalPagesInJob > 0) (completedPages.toFloat() / totalPagesInJob).coerceIn(0f, 1f) else 0f
            }
            else -> 0f
        }

    val progressPercent: Int
        get() = (progressFraction * 100f).toInt().coerceIn(0, 100)
}

/**
 * 500-Page Resilient English-to-Bangla PDF Conversion Engine.
 *
 * Features:
 * - Supports up to 500 pages per conversion job with low-memory streaming PDF extraction + batched PDF build.
 * - True per-page Room Checkpoint & Resume (`PageAiCacheDao`) — if paused, killed, or quota-limited at page 240,
 *   restarting resumes instantly from page 241 without re-translating any page!
 * - Automatic ML Kit OCR fallback for scanned / image-only PDF pages.
 * - Foreground `dataSync` service notification so large conversions complete cleanly with screen off.
 */
class BanglaPdfConversionEngine(
    context: Context,
    private val bookDao: BookDao,
    private val pageAiCacheDao: PageAiCacheDao,
    private val pdfManager: PdfManager,
    private val aiRepository: BoiPokaAiRepository,
    private val onDeviceTranslator: OnDeviceMlKitTranslator,
    private val glossaryDao: GlossaryDao? = null
) {
    private val appContext = context.applicationContext
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)

    private val _state = MutableStateFlow(BanglaPdfConversionState())
    val state: StateFlow<BanglaPdfConversionState> = _state.asStateFlow()

    private var activeJob: Job? = null
    private val activeRunId = AtomicLong(0L)
    @Volatile
    private var lastConfig: BanglaPdfConversionConfig? = null
    @Volatile
    private var pausedByServiceTimeout: Boolean = false

    init {
        runCatching { PDFBoxResourceLoader.init(appContext) }
            .onFailure { t -> Log.w(TAG, "PDFBoxResourceLoader.init failed: ${t.message}", t) }
        BanglaPdfConversionBridge.onCancelRequested = {
            pauseOrCancelConversion()
        }
        BanglaPdfConversionBridge.onTimeoutRequested = {
            pauseForServiceTimeout()
        }
    }

    suspend fun countBookGlossaryTerms(
        bookId: String,
        targetLanguage: String = "bn"
    ): Int = withContext(Dispatchers.IO) {
        if (bookId.isBlank() || glossaryDao == null) return@withContext 0
        val targetCanon = LanguageRegistry.canonicalize(targetLanguage)
        runCatching {
            glossaryDao.getAllGlossaryOnce().count {
                it.approved &&
                    (it.documentId == bookId || it.documentId == "global") &&
                    LanguageRegistry.canonicalize(it.targetLanguage) == targetCanon &&
                    it.sourceTerm.isNotBlank() &&
                    it.targetTerm.isNotBlank()
            }
        }.getOrDefault(0)
    }

    suspend fun countCachedBanglaPagesInRange(
        bookId: String,
        startPageOneBased: Int,
        endPageOneBased: Int,
        requireBookGradeAi: Boolean = false,
        targetLanguage: String = "bn",
        tone: String? = null
    ): Int = withContext(Dispatchers.IO) {
        if (bookId.isBlank()) return@withContext 0
        val targetCanon = LanguageRegistry.canonicalize(targetLanguage)
        val normalizedTone = tone?.trim()?.takeIf { it.isNotBlank() }
        val startZero = (startPageOneBased - 1).coerceAtLeast(0)
        val endZero = (endPageOneBased - 1).coerceAtLeast(startZero)
        val caches = pageAiCacheDao.getCacheMetaInRange(bookId, startZero, endZero)
        caches.asSequence()
            .filter {
                LanguageRegistry.canonicalize(it.targetLanguage) == targetCanon &&
                    (!requireBookGradeAi || isBookGradeCacheNotes(it.literaryNotes)) &&
                    (!requireBookGradeAi || normalizedTone == null || it.tone.equals(normalizedTone, ignoreCase = true))
            }
            .map { it.pageNumber }
            .distinct()
            .count()
    }

    suspend fun isPairReadyOffline(
        sourceLanguage: String = "en",
        targetLanguage: String = "bn"
    ): Boolean = withContext(Dispatchers.IO) {
        if (!isOfflineSupportedForPair(sourceLanguage, targetLanguage)) return@withContext false
        val tgt = LanguageRegistry.canonicalize(targetLanguage)
        val src = effectiveMlKitSource(sourceLanguage, tgt)
        runCatching {
            withTimeoutOrNull(4_000L) { onDeviceTranslator.isPairReadyOffline(src, tgt) } ?: false
        }.getOrDefault(false)
    }

    fun startConversion(rawConfig: BanglaPdfConversionConfig) {
        if (_state.value.isActive) return
        val clampedRange = clampPageRange(
            requestedStart = rawConfig.startPageOneBased,
            requestedEnd = rawConfig.endPageOneBased,
            bookTotalPages = rawConfig.book.totalPages
        )
        val sourceCanon = LanguageRegistry.canonicalize(rawConfig.sourceLanguage)
        val targetCanon = LanguageRegistry.canonicalize(rawConfig.targetLanguage)
        val config = rawConfig.copy(
            startPageOneBased = clampedRange.first,
            endPageOneBased = clampedRange.second,
            sourceLanguage = sourceCanon,
            targetLanguage = targetCanon
        )
        lastConfig = config
        val totalJobPages = (config.endPageOneBased - config.startPageOneBased + 1).coerceAtLeast(1)
        val targetPdfLabel = targetLanguagePdfBadge(targetCanon)

        pausedByServiceTimeout = false
        val myRunId = activeRunId.incrementAndGet()
        activeJob?.cancel()
        val nowMs = System.currentTimeMillis()
        activeJob = scope.launch {
            _state.value = BanglaPdfConversionState(
                phase = BanglaConversionPhase.PREPARING_MODEL,
                bookId = config.book.id,
                bookTitle = config.book.title,
                sourceLanguage = sourceCanon,
                targetLanguage = targetCanon,
                startPageOneBased = config.startPageOneBased,
                endPageOneBased = config.endPageOneBased,
                totalPagesInJob = totalJobPages,
                currentPageOneBased = config.startPageOneBased,
                engine = config.engine,
                layoutMode = config.layoutMode,
                startedAtMillis = nowMs,
                lastTranslatedPreview = "",
                statusDetail = "PDF ফাইল ও অনুবাদ ইঞ্জিন প্রস্তুত হচ্ছে..."
            )
            BanglaPdfConversionService.startOrUpdate(
                context = appContext,
                title = "${config.book.title.take(26)} → $targetPdfLabel",
                detail = "অনুবাদ ইঞ্জিন প্রস্তুত হচ্ছে...",
                progress = 0,
                max = totalJobPages,
                indeterminate = true
            )

            try {
                runConversionPipeline(config, totalJobPages)
            } catch (_: CancellationException) {
                if (!pausedByServiceTimeout && activeRunId.get() == myRunId) {
                    val cur = _state.value
                    _state.update {
                        it.copy(
                            phase = BanglaConversionPhase.PAUSED,
                            isRateLimitRetrying = false,
                            retryCountdownSeconds = 0,
                            statusDetail = "বিরতি দেওয়া হয়েছে (${cur.completedPages}/${cur.totalPagesInJob} পাতা সেভ আছে — যেকোনো সময় রিজিউম করা যাবে)"
                        )
                    }
                    BanglaPdfConversionService.stop(appContext)
                }
            } catch (t: Throwable) {
                if (activeRunId.get() == myRunId) {
                    Log.e(TAG, "PDF conversion ($sourceCanon->$targetCanon) failed", t)
                    _state.update {
                        it.copy(
                            phase = BanglaConversionPhase.FAILED,
                            isRateLimitRetrying = false,
                            retryCountdownSeconds = 0,
                            errorMessage = t.localizedMessage ?: "$targetPdfLabel তৈরি করতে সমস্যা হয়েছে। আবার চেষ্টা করুন।",
                            statusDetail = "সমস্যা হয়েছে (আগে অনূদিত পাতাগুলো সেভ আছে)"
                        )
                    }
                    BanglaPdfConversionService.stop(appContext)
                }
            }
        }
    }

    fun resumeLastConversion() {
        val cfg = lastConfig ?: return
        startConversion(cfg)
    }

    fun pauseOrCancelConversion() {
        pausedByServiceTimeout = false
        activeJob?.cancel()
        activeJob = null
        BanglaPdfConversionService.stop(appContext)
    }

    /**
     * Invoked from [BanglaPdfConversionService.onTimeout] when Android's `dataSync` FGS
     * runtime limit is reached. All translated pages are already persisted in `pageAiCacheDao`;
     * cancels the running coroutine cleanly and leaves state resumable.
     */
    fun pauseForServiceTimeout() {
        pausedByServiceTimeout = true
        activeJob?.cancel()
        activeJob = null
        _state.update { current ->
            current.copy(
                phase = BanglaConversionPhase.PAUSED,
                isRateLimitRetrying = false,
                retryCountdownSeconds = 0,
                statusDetail = "ব্যাকগ্রাউন্ড সময়সীমা শেষ — সম্পন্ন হওয়া ${current.completedPages} পাতা সংরক্ষিত আছে। Resume চাপলেই বাকি অংশ শুরু হবে।",
                errorMessage = null
            )
        }
    }

    fun resetStateIfIdle() {
        if (!_state.value.isActive) {
            _state.value = BanglaPdfConversionState()
        }
    }

    suspend fun saveLastOutputToDownloads(): Result<String> {
        val st = _state.value
        if (st.outputFilePath.isBlank()) {
            return Result.failure(IllegalStateException("কোনো তৈরি করা PDF পাওয়া যায়নি।"))
        }
        val res = BanglaPdfGenerator.savePdfToPublicDownloads(
            context = appContext,
            sourceFile = File(st.outputFilePath),
            desiredTitle = st.bookTitle,
            targetLanguage = st.targetLanguage
        )
        res.onSuccess { savedPath ->
            _state.update { it.copy(savedDownloadsPath = savedPath) }
        }
        return res
    }

    fun shareLastOutputPdf(): Boolean {
        val st = _state.value
        if (st.outputFilePath.isBlank()) return false
        return BanglaPdfGenerator.sharePdfFile(
            context = appContext,
            pdfFile = File(st.outputFilePath),
            title = st.bookTitle,
            targetLanguage = st.targetLanguage
        )
    }

    suspend fun addLastOutputToLibrary(): Result<BookEntity> {
        val st = _state.value
        if (st.outputFilePath.isBlank()) {
            return Result.failure(IllegalStateException("কোনো তৈরি করা PDF পাওয়া যায়নি।"))
        }
        val existingId = st.importedLibraryBookId
        if (existingId.isNotBlank()) {
            bookDao.getBookById(existingId)?.let { return Result.success(it) }
        }
        val file = File(st.outputFilePath)
        val targetCanon = LanguageRegistry.canonicalize(st.targetLanguage)
        val sourceCanon = LanguageRegistry.canonicalize(st.sourceLanguage)
        val newTitle = buildConvertedLibraryTitle(
            originalTitle = st.bookTitle,
            sourceLanguage = sourceCanon,
            targetLanguage = targetCanon,
            layoutMode = st.layoutMode
        )
        val targetBadge = targetLanguagePdfBadge(targetCanon)
        val shelfName = if (targetCanon == "bn") "Bangla PDF" else "Translated PDF"
        val res = pdfManager.importGeneratedPdfIntoLibrary(
            sourcePdfFile = file,
            title = newTitle,
            author = "BoiPoka $targetBadge • ${st.sourcePagesLabel()}",
            shelfName = shelfName
        )
        res.onSuccess { book ->
            bookDao.upsertBook(book)
            _state.update { it.copy(importedLibraryBookId = book.id) }
        }
        return res
    }

    private fun BanglaPdfConversionState.sourcePagesLabel(): String =
        "p.$startPageOneBased–$endPageOneBased"

    private suspend fun runConversionPipeline(
        config: BanglaPdfConversionConfig,
        totalJobPages: Int
    ) {
        val sourceFile = File(config.book.localFilePath)
        if (!sourceFile.exists()) {
            throw IllegalStateException("বইটির লোকাল ফাইল পাওয়া যায়নি।")
        }

        val sourceCanon = LanguageRegistry.canonicalize(config.sourceLanguage)
        val targetCanon = LanguageRegistry.canonicalize(config.targetLanguage)
        val mlKitSource = effectiveMlKitSource(sourceCanon, targetCanon)
        val targetShortName = if (targetCanon == "bn") {
            "বাংলা"
        } else {
            LanguageRegistry.displayName(targetCanon, includeNative = false)
        }
        val targetPdfLabel = targetLanguagePdfBadge(targetCanon)
        val offlineSupported = isOfflineSupportedForPair(sourceCanon, targetCanon)

        // Step 1: Only download the ML Kit pack upfront when Fast Offline mode is explicitly selected.
        // In Smart Hybrid mode, start Gemini 4 Book-Grade AI IMMEDIATELY on page 1 without blocking!
        var offlineReady = if (offlineSupported) {
            runCatching {
                withTimeoutOrNull(4_000L) {
                    onDeviceTranslator.isPairReadyOffline(mlKitSource, targetCanon)
                } ?: false
            }.getOrDefault(false)
        } else {
            false
        }

        if (config.engine == BanglaConvertEngine.OFFLINE_FAST && !offlineSupported) {
            throw IllegalStateException(
                "$targetShortName ভাষার জন্য এই ভাষা জোড়ায় অফলাইন ML Kit সাপোর্ট নেই। মূল ভাষা নির্দিষ্ট করুন অথবা 'Gemini AI' বাটনে ট্যাপ করে ২৪ ভাষার Book-Grade AI ব্যবহার করুন।"
            )
        }

        if (!offlineReady && config.engine == BanglaConvertEngine.OFFLINE_FAST) {
            _state.update {
                it.copy(
                    phase = BanglaConversionPhase.PREPARING_MODEL,
                    statusDetail = "অফলাইন $targetShortName অনুবাদ প্যাক (~৩০ MB) ডাউনলোড হচ্ছে..."
                )
            }
            BanglaPdfConversionService.startOrUpdate(
                context = appContext,
                title = "${config.book.title.take(26)} → $targetPdfLabel",
                detail = "অফলাইন $targetShortName প্যাক ডাউনলোড হচ্ছে...",
                progress = 0,
                max = totalJobPages,
                indeterminate = true
            )
            if (mlKitSource != "en") {
                withTimeoutOrNull(45_000L) {
                    onDeviceTranslator.downloadLanguagePack(mlKitSource, requireWifi = false)
                }
            }
            val dl = if (targetCanon != "en") {
                withTimeoutOrNull(45_000L) {
                    onDeviceTranslator.downloadLanguagePack(targetCanon, requireWifi = false)
                }
            } else {
                Result.success(Unit)
            }
            offlineReady = (dl?.isSuccess == true) &&
                (withTimeoutOrNull(4_000L) { onDeviceTranslator.isPairReadyOffline(mlKitSource, targetCanon) } ?: false)
            if (!offlineReady) {
                throw IllegalStateException(
                    "অফলাইন $targetShortName প্যাক ডাউনলোড হতে বেশি সময় লাগছে বা ইন্টারনেট নেই। নিচের 'Gemini AI' বাটনে ট্যাপ করে সাথে সাথে কনভার্ট শুরু করতে পারবেন।"
                )
            }
        }

        // Step 2: Load existing Room per-page translation checkpoints for this target language (0ms resume!)
        // In strict Book-Grade AI mode, require both Book-Grade quality AND matching tone so switching tones
        // produces a fresh translation instead of returning a different tone's cached page.
        val requireBookGradeCache = config.engine == BanglaConvertEngine.GEMINI_LITERARY
        val desiredTone = config.tone.ifBlank { "literary" }
        val existingCaches = selectBestCachedPages(
            caches = pageAiCacheDao.getCachesForBook(config.book.id),
            targetCanon = targetCanon,
            desiredTone = desiredTone,
            requireBookGradeAndTone = requireBookGradeCache
        )

        // Load approved Book + Global Glossary terms for this target language
        val activeGlossary: List<GlossaryEntity> = runCatching {
            glossaryDao?.getAllGlossaryOnce()?.filter {
                it.approved &&
                    (it.documentId == config.book.id || it.documentId == "global") &&
                    LanguageRegistry.canonicalize(it.targetLanguage) == targetCanon &&
                    it.sourceTerm.isNotBlank() &&
                    it.targetTerm.isNotBlank()
            }.orEmpty()
        }.getOrDefault(emptyList())
        val glossaryHash = PageAiCacheEntity.computeGlossaryHash(config.book.id, targetCanon, activeGlossary)

        val isEpub = config.book.localFilePath.endsWith(".epub", ignoreCase = true)
        var epubSession: EpubBookSession? = null
        var pdDocument: PDDocument? = null
        var pdfPfd: ParcelFileDescriptor? = null
        var pdfRenderer: PdfRenderer? = null
        var pdfRendererFailed = false
        var textStripper: PDFTextStripper? = null

        val convertedPages = ArrayList<ConvertedPageContent>(totalJobPages)
        var reusedCached = 0
        var aiTranslated = 0
        var offlineTranslated = 0
        var ocrPages = 0
        var switchedHybridToOffline = false
        var previousBanglaTail = ""
        var totalRetryRecoveries = 0
        var batchedApiCallsSaved = 0
        var chunkedLongPages = 0
        var aiRequestsMade = 0
        var currentPacingDelayMs = BASE_INTER_REQUEST_DELAY_MS
        var cleanStreakSince429 = 0
        val gemKeyCount = aiRepository.activeGeminiKeyCount()
        val hasByokGemKey = gemKeyCount > 0
        val hasOrKey = aiRepository.hasOpenRouterLaneAvailable()
        val orTier = aiRepository.activeOpenRouterTier()
        val dualTurboReady = config.engine != BanglaConvertEngine.OFFLINE_FAST &&
            aiRepository.isDualApiParallelActive()
        val useParallelWorkerQueue = config.engine != BanglaConvertEngine.OFFLINE_FAST &&
            (dualTurboReady || hasByokGemKey || hasOrKey)
        val effectiveGemWorkers = if (gemKeyCount > 0) (gemKeyCount * DualApiOrchestrator.DEFAULT_GEMINI_CONCURRENCY).coerceAtMost(8) else 1
        val providerBadge = when {
            config.engine == BanglaConvertEngine.OFFLINE_FAST -> "Offline ML Kit"
            gemKeyCount >= 2 && hasOrKey && orTier == OpenRouterModelTier.PAID ->
                "⚡ ${gemKeyCount}× Gemini + OR Paid"
            gemKeyCount >= 2 ->
                "⚡ ${gemKeyCount}× Gemini Turbo ($effectiveGemWorkers ওয়ার্কার)"
            dualTurboReady && orTier == OpenRouterModelTier.FREE && targetCanon == "bn" ->
                "⚡ Gemini Turbo (OR Free ফলব্যাক)"
            dualTurboReady -> "⚡ Dual Turbo • Gemini + OpenRouter"
            hasOrKey -> "OpenRouter (${orTier.name})"
            hasByokGemKey -> "Gemini BYOK Parallel ($effectiveGemWorkers ওয়ার্কার)"
            else -> aiRepository.activeProviderBadge()
        }

        _state.update {
            it.copy(
                phase = BanglaConversionPhase.TRANSLATING,
                isRateLimitRetrying = false,
                retryAttempt = 0,
                retryMaxAttempts = 0,
                retryCountdownSeconds = 0,
                isDualTurboActive = dualTurboReady || gemKeyCount >= 2,
                activeProviderBadge = providerBadge,
                statusDetail = "পাতা ${config.startPageOneBased} থেকে অনুবাদ শুরু হচ্ছে..."
            )
        }

        try {
            if (isEpub) {
                epubSession = EpubBookSession(sourceFile).also { it.open() }
            } else {
                // CRITICAL: PDFBoxResourceLoader.init() MUST run before touching PDFTextStripper
                // or PDDocument, otherwise LegacyPDFStreamEngine.<clinit> fails with ExceptionInInitializerError.
                runCatching { PDFBoxResourceLoader.init(appContext) }
                textStripper = runCatching { PDFTextStripper() }.getOrNull()
                pdDocument = runCatching {
                    PDDocument.load(sourceFile, MemoryUsageSetting.setupTempFileOnly())
                }.getOrNull()
            }

            val startZero = (config.startPageOneBased - 1).coerceAtLeast(0)
            val endZero = (config.endPageOneBased - 1).coerceAtLeast(startZero)

            if (useParallelWorkerQueue) {
                val resultsByPageZero = java.util.concurrent.ConcurrentHashMap<Int, ConvertedPageContent>()
                val sourceByPageZero = java.util.concurrent.ConcurrentHashMap<Int, String>()
                val unitMetaByIndex = java.util.concurrent.ConcurrentHashMap<Int, List<BanglaPdfBatchPageInput>>()
                val allowVisionOcr = aiRepository.hasGeminiLaneAvailable()
                val ocrCounter = java.util.concurrent.atomic.AtomicInteger(0)
                val cachedCounter = java.util.concurrent.atomic.AtomicInteger(0)
                val chunkedCounter = java.util.concurrent.atomic.AtomicInteger(0)

                // Thread-safe helper invoked strictly on the single extraction thread/coroutine
                // so PDDocument, PDFTextStripper, and PdfRenderer are never accessed concurrently.
                suspend fun extractAndClassifyPage(pZero: Int): DualIndexedTask<String>? {
                    kotlin.coroutines.coroutineContext.ensureActive()
                    val pOne = pZero + 1
                    val cached = existingCaches[pZero]
                    if (cached != null && cached.banglaTranslation.isNotBlank()) {
                        cachedCounter.incrementAndGet()
                        val effectiveSrc = if (config.layoutMode == BanglaPdfLayoutMode.BILINGUAL) {
                            extractSinglePageText(isEpub, epubSession, pdDocument, textStripper, pZero)
                                .ifBlank { cached.englishExcerpt }
                        } else {
                            cached.englishExcerpt
                        }
                        resultsByPageZero[pZero] = ConvertedPageContent(
                            sourcePageNumberOneBased = pOne,
                            sourceText = effectiveSrc,
                            banglaText = cached.banglaTranslation.trim(),
                            engineBadge = if (isBookGradeCacheEntry(cached)) "Book-Grade" else "Offline"
                        )
                        return null
                    }

                    var srcText = extractSinglePageText(isEpub, epubSession, pdDocument, textStripper, pZero)
                    if (!isEpub && srcText.length < 15) {
                        if (pdfRenderer == null && !pdfRendererFailed) {
                            var tempFd: ParcelFileDescriptor? = null
                            try {
                                tempFd = ParcelFileDescriptor.open(sourceFile, ParcelFileDescriptor.MODE_READ_ONLY)
                                val r = PdfRenderer(tempFd)
                                pdfPfd = tempFd
                                pdfRenderer = r
                            } catch (t: Throwable) {
                                runCatching { tempFd?.close() }
                                pdfRendererFailed = true
                                Log.w(TAG, "PdfRenderer unavailable for OCR fallback: ${t.message}")
                            }
                        }
                        val ocrText = extractScannedPageOcrText(
                            renderer = pdfRenderer,
                            pageZero = pZero,
                            allowGeminiVisionFallback = allowVisionOcr,
                            sourceLanguage = sourceCanon
                        )
                        if (ocrText.isNotBlank()) {
                            srcText = ocrText
                            ocrCounter.incrementAndGet()
                        }
                    }

                    if (srcText.isBlank()) {
                        resultsByPageZero[pZero] = ConvertedPageContent(
                            sourcePageNumberOneBased = pOne,
                            sourceText = "",
                            banglaText = "(এই পাতায় কোনো লেখা নেই — সম্ভবত শুধু ছবি বা ফাঁকা পাতা)",
                            engineBadge = "Blank"
                        )
                        return null
                    }

                    if (targetCanon == "bn" && isMostlyBanglaText(srcText)) {
                        savePageCheckpoint(config, pZero, srcText, srcText, "Original Bangla", glossaryHash)
                        resultsByPageZero[pZero] = ConvertedPageContent(
                            sourcePageNumberOneBased = pOne,
                            sourceText = srcText,
                            banglaText = srcText,
                            engineBadge = "Original বাংলা"
                        )
                        return null
                    }

                    if (srcText.length > BoiPokaAiRepository.BOOK_PDF_MAX_CHUNK_CHARS) {
                        chunkedCounter.incrementAndGet()
                    }
                    sourceByPageZero[pZero] = srcText
                    return DualIndexedTask(index = pZero, payload = srcText)
                }

                // Fast Opening Prime: extract only until up to 2 uncached AI pages are ready so
                // glossary lock runs immediately and Page 1 begins translating in <1 second!
                val primedAiPages = ArrayList<DualIndexedTask<String>>(2)
                var cursorZero = startZero
                while (cursorZero <= endZero && primedAiPages.size < 2) {
                    val pOne = cursorZero + 1
                    if (cursorZero == startZero) {
                        _state.update {
                            it.copy(statusDetail = "পাতা $pOne/${config.endPageOneBased} পড়া হচ্ছে...")
                        }
                    }
                    extractAndClassifyPage(cursorZero)?.let { pendingTask ->
                        primedAiPages.add(pendingTask)
                    }
                    cursorZero += 1
                }

                var effectiveGlossary = activeGlossary
                var effectiveGlossaryHash = glossaryHash
                if (primedAiPages.size >= 2 && effectiveGlossary.isEmpty()) {
                    _state.update {
                        it.copy(statusDetail = "চরিত্র ও নামের বানান ঠিক রাখতে গ্লসারি লক তৈরি হচ্ছে...")
                    }
                    val openingSample = primedAiPages.joinToString("\n\n") { it.payload }
                    val autoTerms = withTimeoutOrNull(10_000L) {
                        aiRepository.extractQuickBookGlossary(
                            openingPagesText = openingSample,
                            bookId = config.book.id,
                            sourceLanguage = sourceCanon,
                            targetLanguage = targetCanon
                        )
                    }.orEmpty()
                    if (autoTerms.isNotEmpty()) {
                        effectiveGlossary = autoTerms
                        effectiveGlossaryHash = PageAiCacheEntity.computeGlossaryHash(config.book.id, targetCanon, effectiveGlossary)
                        runCatching { autoTerms.forEach { term -> glossaryDao?.upsertGlossary(term) } }
                    }
                }

                if (resultsByPageZero.isNotEmpty()) {
                    updateTranslatingProgress(
                        config = config,
                        completed = resultsByPageZero.size,
                        total = totalJobPages,
                        currentPageOneBased = config.startPageOneBased,
                        reusedCached = cachedCounter.get(),
                        aiTranslated = aiTranslated,
                        offlineTranslated = offlineTranslated,
                        ocrPages = ocrCounter.get(),
                        totalRetryRecoveries = totalRetryRecoveries,
                        batchedApiCallsSaved = batchedApiCallsSaved,
                        chunkedLongPages = chunkedCounter.get(),
                        detail = "${resultsByPageZero.size}/$totalJobPages পাতা ক্যাশ থেকে রেডি • স্ট্রিমিং প্যারালাল অনুবাদ শুরু হচ্ছে..."
                    )
                } else {
                    _state.update {
                        it.copy(
                            statusDetail = "⚡ প্যারালাল অনুবাদ শুরু হয়েছে ($providerBadge) • পাতা ${config.startPageOneBased} অনুবাদ হচ্ছে..."
                        )
                    }
                }

                // Streaming Producer–Consumer Pipeline: extract pages cursorZero..endZero concurrently
                // while parallel Gemini/OpenRouter workers start translating Page 1 immediately.
                val effectiveGlossaryRef = java.util.concurrent.atomic.AtomicReference(effectiveGlossary)
                val effectiveGlossaryHashRef = java.util.concurrent.atomic.AtomicReference(effectiveGlossaryHash)
                val hasWorkRemaining = primedAiPages.isNotEmpty() || cursorZero <= endZero
                if (hasWorkRemaining) {
                    val orchestrator = aiRepository.createDualOrchestrator()
                        ?: throw IllegalStateException("No AI provider lane available for conversion.")
                    val aiCounter = java.util.concurrent.atomic.AtomicInteger(0)
                    val recoveryCounter = java.util.concurrent.atomic.AtomicInteger(0)
                    val batchedSavedCounter = java.util.concurrent.atomic.AtomicInteger(0)
                    val unitSeq = java.util.concurrent.atomic.AtomicInteger(0)
                    val lastExtractedZero = java.util.concurrent.atomic.AtomicInteger(cursorZero - 1)
                    val policy = resolvePdfParallelPolicy(
                        geminiKeyCount = gemKeyCount,
                        openRouterAvailable = hasOrKey,
                        openRouterTier = orTier,
                        targetCanon = targetCanon
                    )

                    val unitChannel = Channel<DualIndexedTask<List<BanglaPdfBatchPageInput>>>(capacity = 16)

                    try {
                        coroutineScope {
                            val (maxBatchPages, maxBatchChars) = resolveStreamingBatchLimits(gemKeyCount)
                            val producerScope = this
                            val producerJob = launch(Dispatchers.IO) {
                                val batchBuffer = mutableListOf<BanglaPdfBatchPageInput>()
                                var batchChars = 0
                                var lastSourceTail = ""
                                var extractedAiCount = 0
                                var sentFirstKickoffUnit = false
                                var midBookGlossaryRefreshed = false
                                val rollingProperNouns = java.util.concurrent.ConcurrentHashMap<String, Int>()
                                val recentSampleForGlossary = StringBuilder()

                                suspend fun flushBatch() {
                                    if (batchBuffer.isEmpty()) return
                                    val unitIdx = unitSeq.getAndIncrement()
                                    val snapshot = batchBuffer.toList()
                                    batchBuffer.clear()
                                    batchChars = 0
                                    unitMetaByIndex[unitIdx] = snapshot
                                    unitChannel.send(DualIndexedTask(index = unitIdx, payload = snapshot))
                                }

                                suspend fun enqueuePendingPage(task: DualIndexedTask<String>) {
                                    extractedAiCount += 1
                                    val currentGlossary = effectiveGlossaryRef.get()
                                    val pageInput = BanglaPdfBatchPageInput(
                                        pageZero = task.index,
                                        sourceText = task.payload,
                                        previousSourceTail = lastSourceTail
                                    )
                                    lastSourceTail = PdfTranslationQualityGuard.extractTrailingSourceContext(task.payload)

                                    // Non-blocking mid-book rolling proper-noun scan so page extraction never stalls
                                    if (!midBookGlossaryRefreshed && extractedAiCount >= 4) {
                                        if (recentSampleForGlossary.length < 3_500) {
                                            recentSampleForGlossary.append(task.payload.take(1_200)).append("\n\n")
                                        }
                                        val existingLower = currentGlossary.map { it.sourceTerm.lowercase() }.toSet()
                                        PdfTranslationQualityGuard.extractFrequentProperNouns(
                                            text = task.payload,
                                            excludeLower = existingLower,
                                            minOccurrences = 1,
                                            maxNames = 10
                                        ).forEach { name ->
                                            rollingProperNouns[name] = (rollingProperNouns[name] ?: 0) + 1
                                        }
                                        val recurringNew = rollingProperNouns.entries.count { it.value >= 2 }
                                        if (extractedAiCount >= 8 && recurringNew >= 5 && recentSampleForGlossary.length >= 600) {
                                            midBookGlossaryRefreshed = true
                                            val sampleSnapshot = recentSampleForGlossary.toString()
                                            producerScope.launch(Dispatchers.IO) {
                                                val extraTerms = runCatching {
                                                    withTimeoutOrNull(8_000L) {
                                                        aiRepository.extractQuickBookGlossary(
                                                            openingPagesText = sampleSnapshot,
                                                            bookId = config.book.id,
                                                            sourceLanguage = sourceCanon,
                                                            targetLanguage = targetCanon
                                                        )
                                                    }.orEmpty()
                                                }.getOrDefault(emptyList())
                                                if (extraTerms.isNotEmpty()) {
                                                    val latest = effectiveGlossaryRef.get()
                                                    val merged = (latest + extraTerms)
                                                        .distinctBy { it.sourceTerm.trim().lowercase() }
                                                    effectiveGlossaryRef.set(merged)
                                                    val mergedHash = PageAiCacheEntity.computeGlossaryHash(
                                                        config.book.id,
                                                        targetCanon,
                                                        merged
                                                    )
                                                    effectiveGlossaryHashRef.set(mergedHash)
                                                    runCatching { extraTerms.forEach { term -> glossaryDao?.upsertGlossary(term) } }
                                                }
                                            }
                                        }
                                    }

                                    // Fast Kick-Off: dispatch the very first page solo so UI advances to 1/N in seconds
                                    if (!sentFirstKickoffUnit) {
                                        sentFirstKickoffUnit = true
                                        flushBatch()
                                        val unitIdx = unitSeq.getAndIncrement()
                                        val singleUnit = listOf(pageInput)
                                        unitMetaByIndex[unitIdx] = singleUnit
                                        unitChannel.send(DualIndexedTask(index = unitIdx, payload = singleUnit))
                                        return
                                    }

                                    val len = task.payload.length
                                    if (len !in 15..SHORT_PAGE_BATCH_MAX_CHARS) {
                                        flushBatch()
                                        val unitIdx = unitSeq.getAndIncrement()
                                        val singleUnit = listOf(pageInput)
                                        unitMetaByIndex[unitIdx] = singleUnit
                                        unitChannel.send(DualIndexedTask(index = unitIdx, payload = singleUnit))
                                        return
                                    }
                                    val canAppend = batchBuffer.isEmpty() || (
                                        batchBuffer.size < maxBatchPages &&
                                            task.index == batchBuffer.last().pageZero + 1 &&
                                            batchChars + len <= maxBatchChars
                                        )
                                    if (!canAppend) {
                                        flushBatch()
                                    }
                                    batchBuffer.add(pageInput)
                                    batchChars += len
                                    if (batchBuffer.size >= maxBatchPages ||
                                        batchChars >= maxBatchChars
                                    ) {
                                        flushBatch()
                                    }
                                }

                                try {
                                    for (primed in primedAiPages) {
                                        enqueuePendingPage(primed)
                                    }
                                    var nextP = cursorZero
                                    while (nextP <= endZero) {
                                        kotlin.coroutines.coroutineContext.ensureActive()
                                        val pending = extractAndClassifyPage(nextP)
                                        lastExtractedZero.set(nextP)
                                        if (pending != null) {
                                            enqueuePendingPage(pending)
                                        } else {
                                            // Cached/blank/original-Bangla page completed inline
                                            flushBatch()
                                        }
                                        nextP += 1
                                    }
                                    flushBatch()
                                } catch (_: ClosedSendChannelException) {
                                    // Consumer cancelled channel due to fatal error
                                } finally {
                                    unitChannel.close()
                                }
                            }

                            try {
                                orchestrator.executeStreamingChannel(
                                    channel = unitChannel,
                                    expectedTotalCount = totalJobPages,
                                    initialCompletedCount = resultsByPageZero.size,
                                    policy = policy,
                                    allowCrossProviderFallback = true,
                                    onFallbackTriggered = { uIdx, fromLane, toLane, _ ->
                                        val recoveries = recoveryCounter.incrementAndGet()
                                        val firstP = unitMetaByIndex[uIdx]?.firstOrNull()?.pageZero?.plus(1) ?: (uIdx + 1)
                                        _state.update {
                                            it.copy(
                                                totalRetryRecoveries = recoveries,
                                                statusDetail = "পাতা $firstP: ${fromLane.shortBadge} ব্যস্ত → ${toLane.shortBadge}-এ অটো-সুইচ"
                                            )
                                        }
                                    },
                                    onItemCompleted = { completion ->
                                        val unitPages = unitMetaByIndex[completion.index].orEmpty()
                                        val (translatedMap, usedBatchSuccess) = completion.value
                                        val laneBadge = completion.lane.shortBadge
                                        val modelTag = if (completion.lane == DualProviderLane.GEMINI && gemKeyCount >= 2) {
                                            "Book-Grade • ${gemKeyCount}× Gemini"
                                        } else {
                                            "Book-Grade • $laneBadge"
                                        }
                                        if (usedBatchSuccess && unitPages.size > 1) {
                                            batchedSavedCounter.addAndGet(unitPages.size - 1)
                                        }
                                        var lastTranslated = ""
                                        var lastPageOne = config.startPageOneBased
                                        for (pageInput in unitPages.sortedBy { it.pageZero }) {
                                            val pZero = pageInput.pageZero
                                            val pOne = pZero + 1
                                            val translatedText = translatedMap[pZero] ?: continue
                                            val srcText = sourceByPageZero[pZero] ?: pageInput.sourceText
                                            savePageCheckpoint(
                                                config = config,
                                                pageZero = pZero,
                                                sourceText = srcText,
                                                banglaText = translatedText,
                                                modelLabel = modelTag,
                                                glossaryHash = effectiveGlossaryHashRef.get()
                                            )
                                            resultsByPageZero[pZero] = ConvertedPageContent(
                                                sourcePageNumberOneBased = pOne,
                                                sourceText = srcText,
                                                banglaText = translatedText,
                                                engineBadge = modelTag
                                            )
                                            aiCounter.incrementAndGet()
                                            lastTranslated = translatedText
                                            lastPageOne = pOne
                                        }
                                        val aiDone = aiCounter.get()
                                        val totalDoneNow = resultsByPageZero.size.coerceAtMost(totalJobPages)
                                        val batchNote = if (usedBatchSuccess && unitPages.size > 1) " • স্মার্ট ব্যাচ (${unitPages.size}p)" else ""
                                        updateTranslatingProgress(
                                            config = config,
                                            completed = totalDoneNow,
                                            total = totalJobPages,
                                            currentPageOneBased = lastPageOne,
                                            reusedCached = cachedCounter.get(),
                                            aiTranslated = aiDone,
                                            offlineTranslated = offlineTranslated,
                                            ocrPages = ocrCounter.get(),
                                            totalRetryRecoveries = recoveryCounter.get(),
                                            batchedApiCallsSaved = batchedSavedCounter.get(),
                                            chunkedLongPages = chunkedCounter.get(),
                                            detail = "পাতা $lastPageOne/${config.endPageOneBased} ($totalDoneNow/$totalJobPages) • $modelTag$batchNote",
                                            previewSnippet = lastTranslated
                                        )
                                    }
                                ) { lane, task ->
                                    val unitPages = task.payload
                                    if (aiCounter.get() == 0) {
                                        _state.update {
                                            it.copy(
                                                statusDetail = "পাতা ${unitPages.first().pageZero + 1} অনুবাদ হচ্ছে ($providerBadge)..."
                                            )
                                        }
                                    }
                                    val activeGlossarySnapshot = effectiveGlossaryRef.get()
                                    val combinedText = unitPages.joinToString("\n\n") { it.sourceText }
                                    val matchedTerms = matchGlossaryForPage(combinedText, activeGlossarySnapshot)
                                    val rawResultPair: Pair<Map<Int, String>, Boolean> = if (unitPages.size > 1) {
                                        try {
                                            val batchedMap = aiRepository.translateBatchedPagesForBanglaBookPdfOnLane(
                                                lane = lane,
                                                pages = unitPages,
                                                bookTitle = config.book.title,
                                                tone = desiredTone,
                                                sourceLanguage = sourceCanon,
                                                targetLanguage = targetCanon,
                                                glossaryMatches = matchedTerms
                                            )
                                            // Quality guard for OpenRouter FREE models on Bengali target
                                            if (lane == DualProviderLane.OPENROUTER &&
                                                targetCanon == "bn" &&
                                                orTier == OpenRouterModelTier.FREE &&
                                                aiRepository.hasGeminiLaneAvailable() &&
                                                batchedMap.values.any { !isMostlyBanglaText(it) }
                                            ) {
                                                throw IllegalStateException("OpenRouter free model batch output failed Bengali script check; failing over to Gemini.")
                                            }
                                            batchedMap to true
                                        } catch (batchEx: BatchParseFallbackException) {
                                            // Delimiter mismatch -> gracefully fall back to per-page translation inside this worker
                                            val fallbackMap = LinkedHashMap<Int, String>(unitPages.size)
                                            for (single in unitPages) {
                                                val singleTerms = matchGlossaryForPage(single.sourceText, activeGlossarySnapshot)
                                                val t = aiRepository.translatePageForBanglaBookPdfOnLane(
                                                    lane = lane,
                                                    extractedText = single.sourceText,
                                                    bookTitle = config.book.title,
                                                    pageNumber = single.pageZero,
                                                    tone = desiredTone,
                                                    sourceLanguage = sourceCanon,
                                                    targetLanguage = targetCanon,
                                                    previousPageContext = "",
                                                    glossaryMatches = singleTerms,
                                                    previousSourceTail = single.previousSourceTail
                                                )
                                                fallbackMap[single.pageZero] = t
                                            }
                                            fallbackMap to false
                                        }
                                    } else {
                                        val single = unitPages.first()
                                        val translated = aiRepository.translatePageForBanglaBookPdfOnLane(
                                            lane = lane,
                                            extractedText = single.sourceText,
                                            bookTitle = config.book.title,
                                            pageNumber = single.pageZero,
                                            tone = desiredTone,
                                            sourceLanguage = sourceCanon,
                                            targetLanguage = targetCanon,
                                            previousPageContext = "",
                                            glossaryMatches = matchedTerms,
                                            previousSourceTail = single.previousSourceTail
                                        )
                                        if (lane == DualProviderLane.OPENROUTER &&
                                            targetCanon == "bn" &&
                                            orTier == OpenRouterModelTier.FREE &&
                                            aiRepository.hasGeminiLaneAvailable() &&
                                            !isMostlyBanglaText(translated)
                                        ) {
                                            throw IllegalStateException("OpenRouter free model output failed Bengali script quality check; failing over to Gemini.")
                                        }
                                        mapOf(single.pageZero to translated) to false
                                    }

                                    // Zero-cost local quality audit (<1 ms); auto-repairs ONLY the rare broken page (0 overhead on clean pages)
                                    val auditedMap = LinkedHashMap<Int, String>(rawResultPair.first)
                                    for (single in unitPages) {
                                        val candidate = auditedMap[single.pageZero] ?: continue
                                        val verdict = PdfTranslationQualityGuard.auditTranslatedPage(
                                            sourceText = single.sourceText,
                                            translatedText = candidate,
                                            targetCanon = targetCanon
                                        )
                                        if (!verdict.passed) {
                                            val repairLane = if (targetCanon == "bn" && aiRepository.hasGeminiLaneAvailable()) {
                                                DualProviderLane.GEMINI
                                            } else {
                                                lane
                                            }
                                            val repaired = runCatching {
                                                val singleTerms = matchGlossaryForPage(single.sourceText, activeGlossarySnapshot)
                                                aiRepository.translatePageForBanglaBookPdfOnLane(
                                                    lane = repairLane,
                                                    extractedText = single.sourceText,
                                                    bookTitle = config.book.title,
                                                    pageNumber = single.pageZero,
                                                    tone = desiredTone,
                                                    sourceLanguage = sourceCanon,
                                                    targetLanguage = targetCanon,
                                                    previousPageContext = "",
                                                    glossaryMatches = singleTerms,
                                                    previousSourceTail = single.previousSourceTail,
                                                    repairHint = "Previous output failed quality check (${verdict.reason}). Translate EVERY sentence faithfully into complete, natural $targetShortName without omitting text, leaving English untranslated, or repeating lines."
                                                )
                                            }.getOrNull()
                                            if (!repaired.isNullOrBlank()) {
                                                val repairedVerdict = PdfTranslationQualityGuard.auditTranslatedPage(
                                                    sourceText = single.sourceText,
                                                    translatedText = repaired,
                                                    targetCanon = targetCanon
                                                )
                                                val shouldUseRepair = repairedVerdict.passed ||
                                                    (verdict.reason == "truncated" && repaired.length > candidate.length)
                                                if (shouldUseRepair) {
                                                    auditedMap[single.pageZero] = repaired
                                                    recoveryCounter.incrementAndGet()
                                                }
                                            }
                                        }
                                    }
                                    auditedMap to rawResultPair.second
                                }
                                producerJob.join()
                            } catch (t: Throwable) {
                                producerJob.cancel()
                                producerJob.join()
                                throw t
                            }
                        }
                        reusedCached = cachedCounter.get()
                        ocrPages = ocrCounter.get()
                        chunkedLongPages = chunkedCounter.get()
                        aiTranslated = aiCounter.get()
                        totalRetryRecoveries = recoveryCounter.get()
                        batchedApiCallsSaved = batchedSavedCounter.get()
                    } catch (ce: CancellationException) {
                        throw ce
                    } catch (e: Exception) {
                        reusedCached = cachedCounter.get()
                        ocrPages = ocrCounter.get()
                        chunkedLongPages = chunkedCounter.get()
                        aiTranslated = aiCounter.get()
                        totalRetryRecoveries = recoveryCounter.get()
                        batchedApiCallsSaved = batchedSavedCounter.get()
                        val canOfflineFinish = offlineSupported && (
                            config.engine == BanglaConvertEngine.SMART_HYBRID ||
                                (config.engine != BanglaConvertEngine.GEMINI_LITERARY && config.autoFallbackToOfflineOnQuota)
                        )
                        if (!canOfflineFinish) throw e

                        // Ensure any not-yet-extracted pages are extracted cleanly before offline rescue
                        val resumeExtractFrom = (lastExtractedZero.get() + 1).coerceAtLeast(startZero)
                        for (pZero in resumeExtractFrom..endZero) {
                            if (!resultsByPageZero.containsKey(pZero) && !sourceByPageZero.containsKey(pZero)) {
                                extractAndClassifyPage(pZero)
                            }
                        }
                        reusedCached = cachedCounter.get()
                        ocrPages = ocrCounter.get()
                        chunkedLongPages = chunkedCounter.get()

                        val stillMissing = (startZero..endZero).filter { !resultsByPageZero.containsKey(it) }
                        if (!offlineReady) {
                            withTimeoutOrNull(35_000L) {
                                if (mlKitSource != "en") onDeviceTranslator.downloadLanguagePack(mlKitSource, requireWifi = false)
                                if (targetCanon != "en") onDeviceTranslator.downloadLanguagePack(targetCanon, requireWifi = false)
                            }
                            offlineReady = withTimeoutOrNull(4_000L) {
                                onDeviceTranslator.isPairReadyOffline(mlKitSource, targetCanon)
                            } ?: false
                        }
                        if (!offlineReady) throw e

                        for (pZero in stillMissing) {
                            kotlin.coroutines.coroutineContext.ensureActive()
                            val pOne = pZero + 1
                            val srcPayload = sourceByPageZero[pZero].orEmpty()
                            if (srcPayload.isBlank()) {
                                resultsByPageZero[pZero] = ConvertedPageContent(
                                    sourcePageNumberOneBased = pOne,
                                    sourceText = "",
                                    banglaText = "(এই পাতায় কোনো লেখা নেই — সম্ভবত শুধু ছবি বা ফাঁকা পাতা)",
                                    engineBadge = "Blank"
                                )
                                continue
                            }
                            val mlRes = onDeviceTranslator.translateIfDownloaded(
                                text = srcPayload,
                                sourceLanguage = sourceCanon,
                                targetLanguage = targetCanon
                            )
                            val offText = mlRes?.translatedText?.trim()?.takeIf { it.isNotBlank() } ?: throw e
                            offlineTranslated += 1
                            savePageCheckpoint(config, pZero, srcPayload, offText, "ML Kit Offline Fallback", effectiveGlossaryHash)
                            resultsByPageZero[pZero] = ConvertedPageContent(
                                sourcePageNumberOneBased = pOne,
                                sourceText = srcPayload,
                                banglaText = offText,
                                engineBadge = "Offline"
                            )
                            updateTranslatingProgress(
                                config = config,
                                completed = resultsByPageZero.size.coerceAtMost(totalJobPages),
                                total = totalJobPages,
                                currentPageOneBased = pOne,
                                reusedCached = reusedCached,
                                aiTranslated = aiTranslated,
                                offlineTranslated = offlineTranslated,
                                ocrPages = ocrPages,
                                totalRetryRecoveries = totalRetryRecoveries,
                                batchedApiCallsSaved = batchedApiCallsSaved,
                                chunkedLongPages = chunkedLongPages,
                                detail = "পাতা $pOne/${config.endPageOneBased} • Smart Hybrid (অফলাইনে সম্পন্ন)",
                                previewSnippet = offText
                            )
                        }
                    }
                } else {
                    reusedCached = cachedCounter.get()
                    ocrPages = ocrCounter.get()
                    chunkedLongPages = chunkedCounter.get()
                }

                // Phase D: Strict ascending index reassembly (startZero .. endZero)
                for (pZero in startZero..endZero) {
                    convertedPages.add(
                        resultsByPageZero[pZero]
                            ?: throw IllegalStateException("Missing converted page at index $pZero")
                    )
                }
            } else {
            var pageZero = startZero
            while (pageZero <= endZero) {
                kotlin.coroutines.coroutineContext.ensureActive()
                val pageOneBased = pageZero + 1
                val doneBefore = pageZero - startZero

                // Check Room checkpoint first (true 0ms resume — skip PDFBox text extraction in CLEAN_BANGLA mode!)
                val cached = existingCaches[pageZero]
                if (cached != null && cached.banglaTranslation.isNotBlank()) {
                    reusedCached += 1
                    val effectiveSrc = if (config.layoutMode == BanglaPdfLayoutMode.BILINGUAL) {
                        extractSinglePageText(
                            isEpub = isEpub,
                            epubSession = epubSession,
                            pdDocument = pdDocument,
                            textStripper = textStripper,
                            pageZero = pageZero
                        ).ifBlank { cached.englishExcerpt }
                    } else {
                        cached.englishExcerpt
                    }
                    convertedPages.add(
                        ConvertedPageContent(
                            sourcePageNumberOneBased = pageOneBased,
                            sourceText = effectiveSrc,
                            banglaText = cached.banglaTranslation.trim(),
                            engineBadge = if (isBookGradeCacheEntry(cached)) "Book-Grade" else "Offline"
                        )
                    )
                    previousBanglaTail = cached.banglaTranslation.takeLast(420)
                    updateTranslatingProgress(
                        config = config,
                        completed = doneBefore + 1,
                        total = totalJobPages,
                        currentPageOneBased = pageOneBased,
                        reusedCached = reusedCached,
                        aiTranslated = aiTranslated,
                        offlineTranslated = offlineTranslated,
                        ocrPages = ocrPages,
                        totalRetryRecoveries = totalRetryRecoveries,
                        batchedApiCallsSaved = batchedApiCallsSaved,
                        chunkedLongPages = chunkedLongPages,
                        detail = "পাতা $pageOneBased/${config.endPageOneBased} • ক্যাশ থেকে নেওয়া হয়েছে (0ms)",
                        previewSnippet = cached.banglaTranslation
                    )
                    pageZero += 1
                    continue
                }

                // Extract source text for uncached pages
                var sourceText = extractSinglePageText(
                    isEpub = isEpub,
                    epubSession = epubSession,
                    pdDocument = pdDocument,
                    textStripper = textStripper,
                    pageZero = pageZero
                )

                // If digital text is missing (scanned PDF), run on-device ML Kit OCR on that page!
                if (!isEpub && sourceText.length < 15) {
                    if (pdfRenderer == null && !pdfRendererFailed) {
                        var tempFd: ParcelFileDescriptor? = null
                        try {
                            tempFd = ParcelFileDescriptor.open(sourceFile, ParcelFileDescriptor.MODE_READ_ONLY)
                            val r = PdfRenderer(tempFd)
                            pdfPfd = tempFd
                            pdfRenderer = r
                        } catch (t: Throwable) {
                            runCatching { tempFd?.close() }
                            pdfRendererFailed = true
                            Log.w(TAG, "PdfRenderer unavailable for OCR fallback: ${t.message}")
                        }
                    }
                    val ocrText = extractScannedPageOcrText(
                        renderer = pdfRenderer,
                        pageZero = pageZero,
                        allowGeminiVisionFallback = config.engine != BanglaConvertEngine.OFFLINE_FAST && aiRepository.hasGeminiLaneAvailable(),
                        sourceLanguage = sourceCanon
                    )
                    if (ocrText.isNotBlank()) {
                        sourceText = ocrText
                        ocrPages += 1
                    }
                }

                // Handle truly blank/illustration-only pages gracefully
                if (sourceText.isBlank()) {
                    convertedPages.add(
                        ConvertedPageContent(
                            sourcePageNumberOneBased = pageOneBased,
                            sourceText = "",
                            banglaText = "(এই পাতায় কোনো লেখা নেই — সম্ভবত শুধু ছবি বা ফাঁকা পাতা)",
                            engineBadge = "Blank"
                        )
                    )
                    updateTranslatingProgress(
                        config = config,
                        completed = doneBefore + 1,
                        total = totalJobPages,
                        currentPageOneBased = pageOneBased,
                        reusedCached = reusedCached,
                        aiTranslated = aiTranslated,
                        offlineTranslated = offlineTranslated,
                        ocrPages = ocrPages,
                        totalRetryRecoveries = totalRetryRecoveries,
                        batchedApiCallsSaved = batchedApiCallsSaved,
                        chunkedLongPages = chunkedLongPages,
                        detail = "পাতা $pageOneBased/${config.endPageOneBased} • লেখা নেই (স্কিপ করা হয়েছে)"
                    )
                    pageZero += 1
                    continue
                }

                // Only skip already-Bangla pages when target language is ALSO Bangla!
                // (When converting Bangla -> English/Arabic/Hindi etc., we MUST translate the Bangla text.)
                if (targetCanon == "bn" && isMostlyBanglaText(sourceText)) {
                    convertedPages.add(
                        ConvertedPageContent(
                            sourcePageNumberOneBased = pageOneBased,
                            sourceText = sourceText,
                            banglaText = sourceText,
                            engineBadge = "Original বাংলা"
                        )
                    )
                    savePageCheckpoint(config, pageZero, sourceText, sourceText, "Original Bangla", glossaryHash)
                    updateTranslatingProgress(
                        config = config,
                        completed = doneBefore + 1,
                        total = totalJobPages,
                        currentPageOneBased = pageOneBased,
                        reusedCached = reusedCached,
                        aiTranslated = aiTranslated,
                        offlineTranslated = offlineTranslated,
                        ocrPages = ocrPages,
                        totalRetryRecoveries = totalRetryRecoveries,
                        batchedApiCallsSaved = batchedApiCallsSaved,
                        chunkedLongPages = chunkedLongPages,
                        detail = "পাতা $pageOneBased/${config.endPageOneBased} • মূল বাংলা টেক্সট রাখা হয়েছে"
                    )
                    pageZero += 1
                    continue
                }

                val useGeminiNow = when (config.engine) {
                    BanglaConvertEngine.OFFLINE_FAST -> false
                    BanglaConvertEngine.GEMINI_LITERARY -> true
                    BanglaConvertEngine.SMART_HYBRID -> !switchedHybridToOffline
                }

                // Multi-Page Smart Batching: group up to 3 consecutive short uncached digital pages
                // (total <= 3,800 chars) into ONE Book-Grade AI request to cut API calls & 429s!
                if (useGeminiNow && sourceText.length in 15..SHORT_PAGE_BATCH_MAX_CHARS && pageZero < endZero) {
                    val batchInputs = mutableListOf(BanglaPdfBatchPageInput(pageZero, sourceText))
                    var combinedChars = sourceText.length
                    var peek = pageZero + 1
                    while (peek <= endZero && batchInputs.size < MAX_PAGES_PER_SMART_BATCH) {
                        val peekCache = existingCaches[peek]
                        if (peekCache != null && peekCache.banglaTranslation.isNotBlank()) break
                        val peekText = extractSinglePageText(
                            isEpub = isEpub,
                            epubSession = epubSession,
                            pdDocument = pdDocument,
                            textStripper = textStripper,
                            pageZero = peek
                        )
                        if (peekText.length !in 15..SHORT_PAGE_BATCH_MAX_CHARS) break
                        if (targetCanon == "bn" && isMostlyBanglaText(peekText)) break
                        if (combinedChars + peekText.length > SMART_BATCH_COMBINED_MAX_CHARS) break
                        batchInputs.add(BanglaPdfBatchPageInput(peek, peekText))
                        combinedChars += peekText.length
                        peek += 1
                    }

                    if (batchInputs.size >= 2) {
                        val batchStartOne = batchInputs.first().pageZero + 1
                        val batchEndOne = batchInputs.last().pageZero + 1
                        val batchLabel = "পাতা $batchStartOne–$batchEndOne"
                        updateTranslatingProgress(
                            config = config,
                            completed = doneBefore,
                            total = totalJobPages,
                            currentPageOneBased = pageOneBased,
                            reusedCached = reusedCached,
                            aiTranslated = aiTranslated,
                            offlineTranslated = offlineTranslated,
                            ocrPages = ocrPages,
                            totalRetryRecoveries = totalRetryRecoveries,
                            batchedApiCallsSaved = batchedApiCallsSaved,
                            chunkedLongPages = chunkedLongPages,
                            detail = "$batchLabel (${batchInputs.size} পাতা স্মার্ট ব্যাচ) • $targetShortName অনুবাদ করছে..."
                        )
                        if (aiRequestsMade > 0) {
                            delay(currentPacingDelayMs)
                        }
                        val combinedSource = batchInputs.joinToString("\n\n") { it.sourceText }
                        val batchGlossaryMatches = matchGlossaryForPage(combinedSource, activeGlossary)
                        val batchOutcome = executeGeminiWith429AutoRetry(
                            config = config,
                            pageLabel = batchLabel,
                            completedSoFar = doneBefore,
                            totalJobPages = totalJobPages
                        ) {
                            aiRepository.translateBatchedPagesForBanglaBookPdf(
                                pages = batchInputs,
                                bookTitle = config.book.title,
                                tone = config.tone,
                                sourceLanguage = sourceCanon,
                                targetLanguage = targetCanon,
                                previousPageContext = previousBanglaTail,
                                glossaryMatches = batchGlossaryMatches,
                                preferDeepStandardModel = true
                            )
                        }
                        aiRequestsMade += 1
                        if (batchOutcome.retriesUsed > 0 && batchOutcome.result.isSuccess) {
                            totalRetryRecoveries += 1
                            currentPacingDelayMs = (currentPacingDelayMs + PACING_BACKOFF_STEP_MS)
                                .coerceAtMost(MAX_INTER_REQUEST_DELAY_MS)
                            cleanStreakSince429 = 0
                        } else if (batchOutcome.result.isSuccess) {
                            cleanStreakSince429 += 1
                            if (cleanStreakSince429 >= 5 && currentPacingDelayMs > BASE_INTER_REQUEST_DELAY_MS) {
                                currentPacingDelayMs = (currentPacingDelayMs - 250L)
                                    .coerceAtLeast(BASE_INTER_REQUEST_DELAY_MS)
                                cleanStreakSince429 = 0
                            }
                        }

                        if (batchOutcome.result.isSuccess) {
                            val translatedMap = batchOutcome.result.getOrThrow()
                            batchedApiCallsSaved += (batchInputs.size - 1)
                            var lastSnippet = ""
                            batchInputs.forEach { item ->
                                val bn = translatedMap[item.pageZero].orEmpty().trim()
                                val itemOneBased = item.pageZero + 1
                                savePageCheckpoint(
                                    config = config,
                                    pageZero = item.pageZero,
                                    sourceText = item.sourceText,
                                    banglaText = bn,
                                    modelLabel = "Gemini 4 Book-Grade AI (Batched)",
                                    glossaryHash = glossaryHash
                                )
                                convertedPages.add(
                                    ConvertedPageContent(
                                        sourcePageNumberOneBased = itemOneBased,
                                        sourceText = item.sourceText,
                                        banglaText = bn,
                                        engineBadge = "Book-Grade AI"
                                    )
                                )
                                aiTranslated += 1
                                previousBanglaTail = bn.takeLast(420)
                                lastSnippet = bn
                            }
                            updateTranslatingProgress(
                                config = config,
                                completed = (pageZero + batchInputs.size) - startZero,
                                total = totalJobPages,
                                currentPageOneBased = batchEndOne,
                                reusedCached = reusedCached,
                                aiTranslated = aiTranslated,
                                offlineTranslated = offlineTranslated,
                                ocrPages = ocrPages,
                                totalRetryRecoveries = totalRetryRecoveries,
                                batchedApiCallsSaved = batchedApiCallsSaved,
                                chunkedLongPages = chunkedLongPages,
                                detail = "$batchLabel/${config.endPageOneBased} • Smart Batch সম্পন্ন (${batchInputs.size} পাতা ১ কলে)",
                                previewSnippet = lastSnippet
                            )
                            pageZero += batchInputs.size
                            continue
                        } else {
                            val batchErr = batchOutcome.result.exceptionOrNull()
                            if (batchErr is BatchParseFallbackException) {
                                Log.i(TAG, "Smart batch parse fallback on $batchLabel; translating page-by-page")
                                // Fall through seamlessly to single-page translation below!
                            } else {
                                // Non-parse failure after all 429 retries exhausted — let single-page fallback handle offline/pause
                                Log.w(TAG, "Smart batch failed on $batchLabel after retries: ${batchErr?.message}")
                            }
                        }
                    }
                }

                var translatedBangla = ""
                var usedModelLabel = ""

                if (useGeminiNow) {
                    val estimatedChunks = BoiPokaAiRepository.splitTextIntoBookChunks(sourceText).size
                    updateTranslatingProgress(
                        config = config,
                        completed = doneBefore,
                        total = totalJobPages,
                        currentPageOneBased = pageOneBased,
                        reusedCached = reusedCached,
                        aiTranslated = aiTranslated,
                        offlineTranslated = offlineTranslated,
                        ocrPages = ocrPages,
                        totalRetryRecoveries = totalRetryRecoveries,
                        batchedApiCallsSaved = batchedApiCallsSaved,
                        chunkedLongPages = chunkedLongPages,
                        detail = if (estimatedChunks > 1) {
                            "পাতা $pageOneBased/${config.endPageOneBased} • বড় পাতা ($estimatedChunks অংশে ভাগ করে) অনুবাদ হচ্ছে..."
                        } else {
                            "পাতা $pageOneBased/${config.endPageOneBased} • Gemini 4 Book-Grade অনুবাদ করছে..."
                        }
                    )
                    // Adaptive sequential queue pacing so 500-page conversions stay smoothly under RPM limits
                    if (aiRequestsMade > 0) {
                        delay(currentPacingDelayMs)
                    }
                    val pageGlossaryMatches = matchGlossaryForPage(sourceText, activeGlossary)
                    val retryOutcome = executeGeminiWith429AutoRetry(
                        config = config,
                        pageLabel = "পাতা $pageOneBased",
                        completedSoFar = doneBefore,
                        totalJobPages = totalJobPages
                    ) {
                        aiRepository.translatePageForBanglaBookPdf(
                            extractedText = sourceText,
                            bookTitle = config.book.title,
                            pageNumber = pageZero,
                            tone = config.tone,
                            sourceLanguage = sourceCanon,
                            targetLanguage = targetCanon,
                            previousPageContext = previousBanglaTail,
                            glossaryMatches = pageGlossaryMatches,
                            preferDeepStandardModel = true,
                            onChunkProgress = { chunkIdx, totalChunks ->
                                _state.update {
                                    it.copy(
                                        isRateLimitRetrying = false,
                                        retryCountdownSeconds = 0,
                                        statusDetail = "পাতা $pageOneBased/${config.endPageOneBased} • অংশ $chunkIdx/$totalChunks (বড় পাতা চাংকিং) অনুবাদ হচ্ছে..."
                                    )
                                }
                            }
                        )
                    }
                    aiRequestsMade += 1
                    var aiRes = retryOutcome.result
                    var usedBuiltInFallback = false
                    val byokCfg = aiRepository.byokStore?.currentConfig()
                    if (aiRes.isFailure && byokCfg != null && byokCfg.isCustomProviderActive && byokCfg.autoFallbackToBuiltIn) {
                        updateTranslatingProgress(
                            config = config,
                            completed = doneBefore,
                            total = totalJobPages,
                            currentPageOneBased = pageOneBased,
                            reusedCached = reusedCached,
                            aiTranslated = aiTranslated,
                            offlineTranslated = offlineTranslated,
                            ocrPages = ocrPages,
                            totalRetryRecoveries = totalRetryRecoveries,
                            batchedApiCallsSaved = batchedApiCallsSaved,
                            chunkedLongPages = chunkedLongPages,
                            detail = "পাতা $pageOneBased • ${byokCfg.activeBadgeLabel} ব্যস্ত, Built-in AI-এ অটো-ফলব্যাক হচ্ছে..."
                        )
                        val fallbackRes = aiRepository.translatePageForBanglaBookPdf(
                            extractedText = sourceText,
                            bookTitle = config.book.title,
                            pageNumber = pageZero,
                            tone = config.tone,
                            sourceLanguage = sourceCanon,
                            targetLanguage = targetCanon,
                            previousPageContext = previousBanglaTail,
                            glossaryMatches = pageGlossaryMatches,
                            preferDeepStandardModel = true,
                            forceBuiltInFallback = true
                        )
                        if (fallbackRes.isSuccess) {
                            aiRes = fallbackRes
                            usedBuiltInFallback = true
                        }
                    }

                    if (aiRes.isSuccess) {
                        translatedBangla = aiRes.getOrThrow().trim()
                        val providerLabel = if (usedBuiltInFallback) {
                            "Built-in AI (Fallback)"
                        } else if (aiRepository.isCustomByokActive()) {
                            aiRepository.activeProviderBadge()
                        } else {
                            "Gemini 4 Book-Grade AI"
                        }
                        usedModelLabel = if (estimatedChunks > 1) {
                            chunkedLongPages += 1
                            "$providerLabel ($estimatedChunks চাংক)"
                        } else {
                            providerLabel
                        }
                        aiTranslated += 1
                        if (retryOutcome.retriesUsed > 0) {
                            totalRetryRecoveries += 1
                            currentPacingDelayMs = (currentPacingDelayMs + PACING_BACKOFF_STEP_MS)
                                .coerceAtMost(MAX_INTER_REQUEST_DELAY_MS)
                            cleanStreakSince429 = 0
                        } else {
                            cleanStreakSince429 += 1
                            if (cleanStreakSince429 >= 5 && currentPacingDelayMs > BASE_INTER_REQUEST_DELAY_MS) {
                                currentPacingDelayMs = (currentPacingDelayMs - 250L)
                                    .coerceAtLeast(BASE_INTER_REQUEST_DELAY_MS)
                                cleanStreakSince429 = 0
                            }
                        }
                    } else {
                        val err = aiRes.exceptionOrNull()
                        val allowOfflineFallback = offlineSupported &&
                            config.engine == BanglaConvertEngine.SMART_HYBRID &&
                            config.autoFallbackToOfflineOnQuota
                        if (allowOfflineFallback && !offlineReady) {
                            offlineReady = withTimeoutOrNull(4_000L) {
                                onDeviceTranslator.isPairReadyOffline(mlKitSource, targetCanon)
                            } ?: false
                            if (!offlineReady) {
                                updateTranslatingProgress(
                                    config = config,
                                    completed = doneBefore,
                                    total = totalJobPages,
                                    currentPageOneBased = pageOneBased,
                                    reusedCached = reusedCached,
                                    aiTranslated = aiTranslated,
                                    offlineTranslated = offlineTranslated,
                                    ocrPages = ocrPages,
                                    totalRetryRecoveries = totalRetryRecoveries,
                                    batchedApiCallsSaved = batchedApiCallsSaved,
                                    chunkedLongPages = chunkedLongPages,
                                    detail = "পাতা $pageOneBased • AI ব্যস্ত, অফলাইন $targetShortName প্যাক প্রস্তুত হচ্ছে..."
                                )
                                if (mlKitSource != "en") {
                                    withTimeoutOrNull(25_000L) {
                                        onDeviceTranslator.downloadLanguagePack(mlKitSource, requireWifi = false)
                                    }
                                }
                                val dl = if (targetCanon != "en") {
                                    withTimeoutOrNull(25_000L) {
                                        onDeviceTranslator.downloadLanguagePack(targetCanon, requireWifi = false)
                                    }
                                } else {
                                    Result.success(Unit)
                                }
                                offlineReady = (dl?.isSuccess == true) &&
                                    (withTimeoutOrNull(4_000L) {
                                        onDeviceTranslator.isPairReadyOffline(mlKitSource, targetCanon)
                                    } ?: false)
                            }
                        }
                        if (allowOfflineFallback && offlineReady) {
                            switchedHybridToOffline = true
                            val mlRes = onDeviceTranslator.translateIfDownloaded(
                                text = sourceText,
                                sourceLanguage = sourceCanon,
                                targetLanguage = targetCanon
                            )
                            if (mlRes != null && mlRes.translatedText.isNotBlank()) {
                                translatedBangla = mlRes.translatedText.trim()
                                usedModelLabel = "ML Kit Offline"
                                offlineTranslated += 1
                            }
                        }
                        if (translatedBangla.isBlank()) {
                            // Clean Checkpoint Pause! All previous pages are safely persisted in Room.
                            val reason = if (err != null && aiRepository.isQuotaError(err)) {
                                "Gemini AI লিমিট পূর্ণ হয়েছে ($MAX_429_RETRY_ATTEMPTS বার অটো-রিট্রাইয়ের পরও) — পাতা $pageOneBased-এ বিরতি দেওয়া হলো। আগে অনূদিত $doneBefore পাতা সেভ আছে; পরে রিজিউম করতে পারবেন অথবা নিজের ফ্রি API Key বসিয়ে বাকিটা শেষ করতে পারবেন।"
                            } else {
                                err?.localizedMessage ?: "ইন্টারনেট বা AI সংযোগে সমস্যা — পাতা $pageOneBased-এ বিরতি দেওয়া হয়েছে।"
                            }
                            _state.update {
                                it.copy(
                                    phase = BanglaConversionPhase.PAUSED,
                                    isRateLimitRetrying = false,
                                    retryCountdownSeconds = 0,
                                    completedPages = doneBefore,
                                    currentPageOneBased = pageOneBased,
                                    reusedCachedPages = reusedCached,
                                    aiTranslatedPages = aiTranslated,
                                    offlineTranslatedPages = offlineTranslated,
                                    ocrExtractedPages = ocrPages,
                                    totalRetryRecoveries = totalRetryRecoveries,
                                    batchedApiCallsSaved = batchedApiCallsSaved,
                                    chunkedLongPages = chunkedLongPages,
                                    statusDetail = reason
                                )
                            }
                            BanglaPdfConversionService.stop(appContext)
                            return
                        }
                    }
                } else {
                    val mlRes = onDeviceTranslator.translateIfDownloaded(
                        text = sourceText,
                        sourceLanguage = sourceCanon,
                        targetLanguage = targetCanon
                    )
                    if (mlRes != null && mlRes.translatedText.isNotBlank()) {
                        translatedBangla = mlRes.translatedText.trim()
                        usedModelLabel = "ML Kit Offline"
                        offlineTranslated += 1
                    } else {
                        throw IllegalStateException(
                            "পাতা $pageOneBased অফলাইনে অনুবাদ করা যায়নি। Settings থেকে $targetShortName অফলাইন প্যাক ডাউনলোড আছে কিনা দেখুন।"
                        )
                    }
                }

                // Immediately checkpoint translated page to Room for instant Resume!
                savePageCheckpoint(config, pageZero, sourceText, translatedBangla, usedModelLabel, glossaryHash)
                previousBanglaTail = translatedBangla.takeLast(420)

                val isOfflineUsed = usedModelLabel.contains("Offline", ignoreCase = true) ||
                    usedModelLabel.contains("ML Kit", ignoreCase = true)
                convertedPages.add(
                    ConvertedPageContent(
                        sourcePageNumberOneBased = pageOneBased,
                        sourceText = sourceText,
                        banglaText = translatedBangla,
                        engineBadge = if (isOfflineUsed) "Offline" else "Book-Grade AI"
                    )
                )

                updateTranslatingProgress(
                    config = config,
                    completed = doneBefore + 1,
                    total = totalJobPages,
                    currentPageOneBased = pageOneBased,
                    reusedCached = reusedCached,
                    aiTranslated = aiTranslated,
                    offlineTranslated = offlineTranslated,
                    ocrPages = ocrPages,
                    totalRetryRecoveries = totalRetryRecoveries,
                    batchedApiCallsSaved = batchedApiCallsSaved,
                    chunkedLongPages = chunkedLongPages,
                    detail = if (switchedHybridToOffline) {
                        "পাতা $pageOneBased/${config.endPageOneBased} • Smart Hybrid (অফলাইনে চলছে)"
                    } else {
                        "পাতা $pageOneBased/${config.endPageOneBased} • $usedModelLabel"
                    },
                    previewSnippet = translatedBangla
                )
                pageZero += 1
            }
            }
        } finally {
            runCatching { pdDocument?.close() }
            runCatching { pdfRenderer?.close() }
            runCatching { pdfPfd?.close() }
            runCatching { ScannedPdfOcrHelper.release() }
        }

        // Step 3: Build the low-memory batched PDF
        val totalBatches = ((convertedPages.size + BanglaPdfGenerator.BATCH_SOURCE_PAGES - 1) / BanglaPdfGenerator.BATCH_SOURCE_PAGES).coerceAtLeast(1)
        _state.update {
            it.copy(
                phase = BanglaConversionPhase.BUILDING_PDF,
                isRateLimitRetrying = false,
                retryCountdownSeconds = 0,
                completedPages = totalJobPages,
                totalRetryRecoveries = totalRetryRecoveries,
                batchedApiCallsSaved = batchedApiCallsSaved,
                chunkedLongPages = chunkedLongPages,
                buildBatchDone = 0,
                buildBatchTotal = totalBatches,
                statusDetail = "ঝকঝকে $targetPdfLabel ফাইল তৈরি হচ্ছে..."
            )
        }
        BanglaPdfConversionService.startOrUpdate(
            context = appContext,
            title = "${config.book.title.take(26)} → $targetPdfLabel",
            detail = "PDF পেজগুলো সাজানো হচ্ছে...",
            progress = totalJobPages,
            max = totalJobPages,
            indeterminate = true
        )

        val engineSummary = buildString {
            when {
                aiTranslated > 0 && offlineTranslated > 0 -> append("Smart Hybrid (Book-Grade AI $aiTranslated + Offline $offlineTranslated)")
                aiTranslated > 0 -> append("${aiRepository.activeProviderBadge()} Book-Grade (${config.tone.replaceFirstChar { it.uppercase() }})")
                offlineTranslated > 0 -> append("ML Kit On-Device Offline")
                else -> append("BoiPoka Book-Grade $targetShortName")
            }
        }

        val generated = BanglaPdfGenerator.generateBanglaBookPdf(
            context = appContext,
            bookTitle = config.book.title,
            author = config.book.author,
            pages = convertedPages,
            layoutMode = config.layoutMode,
            startPageOneBased = config.startPageOneBased,
            endPageOneBased = config.endPageOneBased,
            engineSummaryLabel = engineSummary,
            sourceLanguage = sourceCanon,
            targetLanguage = targetCanon,
            onBuildProgress = { done, total ->
                _state.update {
                    it.copy(
                        buildBatchDone = done,
                        buildBatchTotal = total,
                        statusDetail = "$targetPdfLabel তৈরি হচ্ছে (ব্যাচ $done/$total)..."
                    )
                }
            }
        )

        // Step 4: Optionally auto-add newly created PDF directly into BoiPoka Library
        var importedBookId = ""
        if (config.autoAddToLibrary) {
            val newTitle = buildConvertedLibraryTitle(
                originalTitle = config.book.title,
                sourceLanguage = sourceCanon,
                targetLanguage = targetCanon,
                layoutMode = config.layoutMode
            )
            val shelfName = if (targetCanon == "bn") "Bangla PDF" else "Translated PDF"
            val addRes = pdfManager.importGeneratedPdfIntoLibrary(
                sourcePdfFile = generated.outputFile,
                title = newTitle,
                author = "BoiPoka $targetPdfLabel • p.${config.startPageOneBased}–${config.endPageOneBased}",
                shelfName = shelfName
            )
            addRes.onSuccess { book ->
                bookDao.upsertBook(book)
                importedBookId = book.id
            }
        }

        _state.update {
            it.copy(
                phase = BanglaConversionPhase.COMPLETED,
                isRateLimitRetrying = false,
                retryCountdownSeconds = 0,
                completedPages = totalJobPages,
                reusedCachedPages = reusedCached,
                aiTranslatedPages = aiTranslated,
                offlineTranslatedPages = offlineTranslated,
                ocrExtractedPages = ocrPages,
                totalRetryRecoveries = totalRetryRecoveries,
                batchedApiCallsSaved = batchedApiCallsSaved,
                chunkedLongPages = chunkedLongPages,
                outputFilePath = generated.outputFile.absolutePath,
                outputRenderedPages = generated.totalRenderedPages,
                outputFileSizeBytes = generated.fileSizeBytes,
                importedLibraryBookId = importedBookId,
                statusDetail = "সম্পন্ন! ${generated.totalRenderedPages} পাতার নতুন $targetPdfLabel তৈরি হয়েছে।"
            )
        }
        BanglaPdfConversionService.stop(appContext)
    }

    private data class RetryOutcome<T>(
        val result: Result<T>,
        val retriesUsed: Int
    )

    /**
     * 429 / Transient Rate-Limit Exponential Backoff Auto-Retry with 1-second live countdown.
     * - Automatically retries transient 429/503/timeout errors up to [MAX_429_RETRY_ATTEMPTS] times
     *   with escalating backoff (4s → 9s → 18s → 32s).
     * - Stays instantly responsive to Pause/Cancel via `ensureActive()` on every 1-second tick.
     * - Never retries daily quota exhaustion or batch delimiter parse fallbacks.
     */
    private suspend fun <T> executeGeminiWith429AutoRetry(
        config: BanglaPdfConversionConfig,
        pageLabel: String,
        completedSoFar: Int,
        totalJobPages: Int,
        block: suspend () -> Result<T>
    ): RetryOutcome<T> {
        var attempt = 0
        var lastResult: Result<T>
        while (true) {
            kotlin.coroutines.coroutineContext.ensureActive()
            lastResult = block()
            if (lastResult.isSuccess) {
                if (attempt > 0) {
                    _state.update {
                        it.copy(
                            isRateLimitRetrying = false,
                            retryAttempt = 0,
                            retryMaxAttempts = 0,
                            retryCountdownSeconds = 0
                        )
                    }
                }
                return RetryOutcome(lastResult, retriesUsed = attempt)
            }

            val err = lastResult.exceptionOrNull()
            val canRetry = err != null &&
                attempt < MAX_429_RETRY_ATTEMPTS &&
                aiRepository.isRetryableRateLimitOrTransient(err)

            if (!canRetry) {
                _state.update {
                    it.copy(
                        isRateLimitRetrying = false,
                        retryAttempt = 0,
                        retryMaxAttempts = 0,
                        retryCountdownSeconds = 0
                    )
                }
                return RetryOutcome(lastResult, retriesUsed = attempt)
            }

            attempt += 1
            val waitSeconds = computeRateLimitBackoffSeconds(attempt)
            val is429 = aiRepository.isQuotaError(err)
            val causeLabel = if (is429) "Gemini 429 রেট-লিমিট" else "সার্ভার ব্যস্ত"
            Log.w(TAG, "$causeLabel on $pageLabel; auto-retrying in ${waitSeconds}s (attempt $attempt/$MAX_429_RETRY_ATTEMPTS)")

            for (secLeft in waitSeconds downTo 1) {
                kotlin.coroutines.coroutineContext.ensureActive()
                val statusMsg = "$causeLabel ($pageLabel) — ${secLeft} সেকেন্ড পর অটো-রিট্রাই (চেষ্টা $attempt/$MAX_429_RETRY_ATTEMPTS)..."
                _state.update {
                    it.copy(
                        isRateLimitRetrying = true,
                        retryAttempt = attempt,
                        retryMaxAttempts = MAX_429_RETRY_ATTEMPTS,
                        retryCountdownSeconds = secLeft,
                        statusDetail = statusMsg
                    )
                }
                if (secLeft == waitSeconds || secLeft % 3 == 0 || secLeft == 1) {
                    val targetPdfLabel = targetLanguagePdfBadge(config.targetLanguage)
                    BanglaPdfConversionService.startOrUpdate(
                        context = appContext,
                        title = "${config.book.title.take(22)} → $targetPdfLabel",
                        detail = "অটো-রিট্রাই ${secLeft}s ($attempt/$MAX_429_RETRY_ATTEMPTS) • পাতা $completedSoFar/$totalJobPages",
                        progress = completedSoFar,
                        max = totalJobPages,
                        indeterminate = false
                    )
                }
                delay(1_000L)
            }

            _state.update {
                it.copy(
                    isRateLimitRetrying = false,
                    retryCountdownSeconds = 0,
                    statusDetail = "$pageLabel • অটো-রিট্রাই চলছে (চেষ্টা $attempt/$MAX_429_RETRY_ATTEMPTS)..."
                )
            }
        }
    }

    private fun updateTranslatingProgress(
        config: BanglaPdfConversionConfig,
        completed: Int,
        total: Int,
        currentPageOneBased: Int,
        reusedCached: Int,
        aiTranslated: Int,
        offlineTranslated: Int,
        ocrPages: Int,
        totalRetryRecoveries: Int = 0,
        batchedApiCallsSaved: Int = 0,
        chunkedLongPages: Int = 0,
        detail: String,
        previewSnippet: String? = null
    ) {
        val cleanedPreview = previewSnippet
            ?.replace(MULTI_WHITESPACE_REGEX, " ")
            ?.trim()
            ?.take(145)
        _state.update {
            it.copy(
                phase = BanglaConversionPhase.TRANSLATING,
                isRateLimitRetrying = false,
                retryAttempt = 0,
                retryMaxAttempts = 0,
                retryCountdownSeconds = 0,
                completedPages = completed,
                currentPageOneBased = currentPageOneBased,
                reusedCachedPages = reusedCached,
                aiTranslatedPages = aiTranslated,
                offlineTranslatedPages = offlineTranslated,
                ocrExtractedPages = ocrPages,
                totalRetryRecoveries = totalRetryRecoveries,
                batchedApiCallsSaved = batchedApiCallsSaved,
                chunkedLongPages = chunkedLongPages,
                statusDetail = detail,
                lastTranslatedPreview = if (!cleanedPreview.isNullOrBlank()) cleanedPreview else it.lastTranslatedPreview
            )
        }
        // Throttle notification updates slightly for huge 500-page runs (every page for <= 30p, every 2 pages for larger)
        if (total <= 30 || completed == 1 || completed == total || completed % 2 == 0) {
            val pct = if (total > 0) ((completed * 100) / total).coerceIn(0, 100) else 0
            val targetPdfLabel = targetLanguagePdfBadge(config.targetLanguage)
            BanglaPdfConversionService.startOrUpdate(
                context = appContext,
                title = "${config.book.title.take(24)} → $targetPdfLabel",
                detail = "পাতা $completed/$total ($pct%) • ${config.engine.badge}",
                progress = completed,
                max = total,
                indeterminate = false
            )
        }
    }

    private suspend fun savePageCheckpoint(
        config: BanglaPdfConversionConfig,
        pageZero: Int,
        sourceText: String,
        banglaText: String,
        modelLabel: String,
        glossaryHash: String = PageAiCacheEntity.DEFAULT_GLOSSARY_HASH
    ) {
        val toneKey = config.tone.ifBlank { "literary" }
        val sourceCanon = LanguageRegistry.canonicalize(config.sourceLanguage)
        val targetCanon = LanguageRegistry.canonicalize(config.targetLanguage)
        val cacheId = PageAiCacheEntity.buildId(
            bookId = config.book.id,
            pageNumber = pageZero,
            tone = toneKey,
            targetLanguage = targetCanon,
            glossaryHash = glossaryHash
        )
        pageAiCacheDao.upsertCache(
            PageAiCacheEntity(
                id = cacheId,
                bookId = config.book.id,
                pageNumber = pageZero,
                sourceLanguage = sourceCanon,
                targetLanguage = targetCanon,
                tone = toneKey,
                glossaryHash = glossaryHash,
                englishExcerpt = sourceText.take(4000),
                banglaTranslation = banglaText,
                literaryNotes = "Converted via $modelLabel",
                updatedAtMillis = System.currentTimeMillis(),
                pendingSync = true
            )
        )
    }

    private fun extractSinglePageText(
        isEpub: Boolean,
        epubSession: EpubBookSession?,
        pdDocument: PDDocument?,
        textStripper: PDFTextStripper?,
        pageZero: Int
    ): String {
        if (isEpub) {
            return epubSession?.getPagePlainText(pageZero)?.trim().orEmpty()
        }
        val doc = pdDocument ?: return ""
        val stripper = textStripper ?: return ""
        if (pageZero !in 0 until doc.numberOfPages) return ""
        return try {
            stripper.startPage = pageZero + 1
            stripper.endPage = pageZero + 1
            stripper.getText(doc)
                .replace("\r\n", "\n")
                .replace(HORIZONTAL_SPACE_REGEX, " ")
                .replace(EXCESS_NEWLINES_REGEX, "\n\n")
                .trim()
        } catch (t: Throwable) {
            Log.w(TAG, "PDFTextStripper failed on page ${pageZero + 1}; falling back to OCR", t)
            ""
        }
    }

    private suspend fun extractScannedPageOcrText(
        renderer: PdfRenderer?,
        pageZero: Int,
        allowGeminiVisionFallback: Boolean = false,
        sourceLanguage: String = "auto"
    ): String {
        val r = renderer ?: return ""
        if (pageZero !in 0 until r.pageCount) return ""
        var bitmap: Bitmap? = null
        var page: PdfRenderer.Page? = null
        return try {
            page = r.openPage(pageZero)
            val targetW = 1100
            val scale = targetW.toFloat() / page.width.coerceAtLeast(1).toFloat()
            val w = (page.width * scale).toInt().coerceIn(480, 1400)
            val h = (page.height * scale).toInt().coerceIn(480, 2000)
            bitmap = Bitmap.createBitmap(w, h, Bitmap.Config.ARGB_8888)
            val canvas = Canvas(bitmap)
            canvas.drawColor(Color.WHITE)
            page.render(bitmap, null, null, PdfRenderer.Page.RENDER_MODE_FOR_DISPLAY)
            val mlKitText = ScannedPdfOcrHelper.extractPlainTextFromBitmap(bitmap, pageZero)
            if (mlKitText.trim().length >= 24 || !allowGeminiVisionFallback) {
                mlKitText
            } else {
                // Route scanned OCR fallback STRICTLY to Gemini Multimodal Vision when ML Kit returns empty/weak text
                val geminiVisionText = aiRepository.ocrScannedPageWithGeminiVision(
                    pageBitmap = bitmap,
                    sourceLanguage = sourceLanguage
                )
                if (geminiVisionText.length > mlKitText.trim().length) geminiVisionText else mlKitText
            }
        } catch (ce: CancellationException) {
            throw ce
        } catch (t: Throwable) {
            Log.w(TAG, "OCR fallback skipped on page ${pageZero + 1}: ${t.message}")
            ""
        } finally {
            runCatching { page?.close() }
            runCatching { bitmap?.recycle() }
        }
    }

    companion object {
        private val MULTI_WHITESPACE_REGEX = Regex("\\s+")
        private val HORIZONTAL_SPACE_REGEX = Regex("[ \t]+")
        private val EXCESS_NEWLINES_REGEX = Regex("\n{3,}")
        const val MAX_PAGES_PER_JOB = 500
        const val MAX_429_RETRY_ATTEMPTS = 4
        const val BASE_INTER_REQUEST_DELAY_MS = 1_150L
        const val PACING_BACKOFF_STEP_MS = 700L
        const val MAX_INTER_REQUEST_DELAY_MS = 3_200L
        const val MAX_PAGES_PER_SMART_BATCH = 4
        const val SHORT_PAGE_BATCH_MAX_CHARS = 2_600
        const val SMART_BATCH_COMBINED_MAX_CHARS = 6_500

        /**
         * Adaptive batch limits for streaming parallel PDF conversion:
         * - Multi-key pools (2–4 keys, 4–8 workers) use compact 2-page / 3,600-char batches
         *   so every worker returns fast with zero socket timeouts while translating 8–16 pages concurrently.
         * - Single-key / single-lane mode uses larger 3-page / 4,800-char batches to reduce RPM calls.
         */
        internal fun resolveStreamingBatchLimits(geminiKeyCount: Int): Pair<Int, Int> =
            if (geminiKeyCount >= 2) {
                2 to 3_600
            } else {
                3 to 4_800
            }

        /**
         * Groups consecutive short pending PDF pages (up to [MAX_PAGES_PER_SMART_BATCH] = 3 pages,
         * combined <= [SMART_BATCH_COMBINED_MAX_CHARS]) so each parallel worker sends 2–3× fewer
         * API requests for dramatically faster conversion and lower RPM pressure.
         */
        internal fun groupPendingPagesIntoParallelUnits(
            pendingPages: List<DualIndexedTask<String>>
        ): List<List<BanglaPdfBatchPageInput>> {
            if (pendingPages.isEmpty()) return emptyList()
            val sorted = pendingPages.sortedBy { it.index }
            val units = mutableListOf<List<BanglaPdfBatchPageInput>>()
            var i = 0
            while (i < sorted.size) {
                val first = sorted[i]
                if (first.payload.length !in 15..SHORT_PAGE_BATCH_MAX_CHARS) {
                    units.add(listOf(BanglaPdfBatchPageInput(first.index, first.payload)))
                    i += 1
                    continue
                }
                val batch = mutableListOf(BanglaPdfBatchPageInput(first.index, first.payload))
                var totalChars = first.payload.length
                var j = i + 1
                while (j < sorted.size && batch.size < MAX_PAGES_PER_SMART_BATCH) {
                    val prev = sorted[j - 1]
                    val next = sorted[j]
                    val isConsecutive = next.index == prev.index + 1
                    val fitsChars = next.payload.length in 15..SHORT_PAGE_BATCH_MAX_CHARS &&
                        totalChars + next.payload.length <= SMART_BATCH_COMBINED_MAX_CHARS
                    if (!isConsecutive || !fitsChars) break
                    batch.add(BanglaPdfBatchPageInput(next.index, next.payload))
                    totalChars += next.payload.length
                    j += 1
                }
                units.add(batch)
                i = j
            }
            return units
        }

        /**
         * Picks the fastest high-quality routing policy for parallel PDF conversion:
         * - Multiple Gemini keys (2–4) + OpenRouter FREE -> `GEMINI_PRIMARY_WITH_FALLBACK` so slow/weak `:free`
         *   models never bottleneck fast parallel Gemini keys (OR remains instant 429 failover!).
         * - OpenRouter PAID -> `SPLIT_BOTH` so Gemini pool AND Paid OpenRouter run simultaneously!
         * - Bengali target with OpenRouter FREE -> `GEMINI_PRIMARY_WITH_FALLBACK` for reliable Bengali prose.
         */
        internal fun resolvePdfParallelPolicy(
            geminiKeyCount: Int,
            openRouterAvailable: Boolean,
            openRouterTier: OpenRouterModelTier,
            targetCanon: String
        ): DualRoutingPolicy = when {
            !openRouterAvailable -> DualRoutingPolicy.GEMINI_ONLY
            openRouterTier == OpenRouterModelTier.PAID -> DualRoutingPolicy.SPLIT_BOTH
            geminiKeyCount >= 2 || targetCanon == "bn" -> DualRoutingPolicy.GEMINI_PRIMARY_WITH_FALLBACK
            else -> DualRoutingPolicy.SPLIT_BOTH
        }

        /**
         * Exponential backoff schedule for transient 429 / 503 rate limits:
         * Attempt 1 → 4s, Attempt 2 → 9s, Attempt 3 → 18s, Attempt 4 → 32s.
         */
        internal fun computeRateLimitBackoffSeconds(attemptOneBased: Int): Int = when (attemptOneBased) {
            1 -> 4
            2 -> 9
            3 -> 18
            else -> 32
        }

        /**
         * Clamps user-entered 1-based start/end pages within the book bounds AND enforces
         * the 500-page maximum per single conversion job cleanly.
         */
        internal fun clampPageRange(
            requestedStart: Int,
            requestedEnd: Int,
            bookTotalPages: Int
        ): Pair<Int, Int> {
            val safeTotal = bookTotalPages.coerceAtLeast(1)
            val start = requestedStart.coerceIn(1, safeTotal)
            val rawEnd = requestedEnd.coerceIn(start, safeTotal)
            val maxEnd = (start + MAX_PAGES_PER_JOB - 1).coerceAtMost(safeTotal)
            return start to rawEnd.coerceAtMost(maxEnd)
        }

        internal fun isBookGradeCacheNotes(literaryNotes: String): Boolean {
            val note = literaryNotes.lowercase()
            return !note.contains("ml kit") && !note.contains("offline")
        }

        internal fun isBookGradeCacheEntry(entry: PageAiCacheEntity): Boolean =
            isBookGradeCacheNotes(entry.literaryNotes)

        internal fun matchGlossaryForPage(
            pageText: String,
            glossary: List<GlossaryEntity>,
            maxTerms: Int = 16
        ): List<GlossaryEntity> {
            if (glossary.isEmpty() || pageText.isBlank()) return emptyList()
            val lowerPage = pageText.lowercase()
            return glossary
                .filter { entry -> lowerPage.contains(entry.sourceTerm.trim().lowercase()) }
                .sortedByDescending { if (it.locked) 1 else 0 }
                .take(maxTerms)
        }

        internal fun selectBestCachedPages(
            caches: List<PageAiCacheEntity>,
            targetCanon: String,
            desiredTone: String,
            requireBookGradeAndTone: Boolean
        ): Map<Int, PageAiCacheEntity> {
            val cleanTone = desiredTone.ifBlank { "literary" }
            return caches
                .asSequence()
                .filter {
                    it.banglaTranslation.isNotBlank() &&
                        LanguageRegistry.canonicalize(it.targetLanguage) == targetCanon &&
                        (!requireBookGradeAndTone || (isBookGradeCacheEntry(it) && it.tone.equals(cleanTone, ignoreCase = true)))
                }
                // associateBy keeps the LAST entry per key, so sort ascending by quality/tone priority
                // (lowest priority first, highest priority last -> wins in associateBy).
                .sortedWith(
                    compareBy<PageAiCacheEntity>(
                        { if (isBookGradeCacheEntry(it)) 1 else 0 },
                        { if (it.tone.equals(cleanTone, ignoreCase = true)) 1 else 0 },
                        { it.updatedAtMillis }
                    )
                )
                .associateBy { it.pageNumber }
        }

        internal fun isOfflineSupportedForPair(
            sourceLanguage: String,
            targetLanguage: String
        ): Boolean {
            val targetCanon = LanguageRegistry.canonicalize(targetLanguage)
            val sourceCanon = LanguageRegistry.canonicalize(sourceLanguage)
            if (sourceCanon == targetCanon) return false
            // Auto-detect to English cannot pre-download an unknown source language pack in ML Kit;
            // require explicit source language for Offline mode (Book-Grade AI handles Auto -> English).
            if (sourceCanon == LanguageRegistry.AUTO && targetCanon == "en") return false
            val targetOk = OnDeviceMlKitTranslator.toMlKitCode(targetCanon) != null
            val sourceOk = sourceCanon == LanguageRegistry.AUTO ||
                OnDeviceMlKitTranslator.toMlKitCode(sourceCanon) != null
            return targetOk && sourceOk
        }

        internal fun effectiveMlKitSource(
            sourceLanguage: String,
            targetLanguage: String = "bn"
        ): String {
            val canon = LanguageRegistry.canonicalize(sourceLanguage)
            if (canon != LanguageRegistry.AUTO) return canon
            return if (LanguageRegistry.canonicalize(targetLanguage) == "en") "bn" else "en"
        }

        internal fun targetLanguagePdfBadge(targetLanguage: String): String {
            val canon = LanguageRegistry.canonicalize(targetLanguage)
            return if (canon == "bn") {
                "বাংলা PDF"
            } else {
                "${LanguageRegistry.displayName(canon, includeNative = false)} PDF"
            }
        }

        internal fun buildConvertedLibraryTitle(
            originalTitle: String,
            sourceLanguage: String,
            targetLanguage: String,
            layoutMode: BanglaPdfLayoutMode
        ): String {
            val sourceCanon = LanguageRegistry.canonicalize(sourceLanguage)
            val targetCanon = LanguageRegistry.canonicalize(targetLanguage)
            val cleanedBase = originalTitle
                .removeSuffix(" (বাংলা)")
                .removeSuffix(" (EN+বাংলা)")
                .trim()
            val suffix = when {
                targetCanon == "bn" && layoutMode == BanglaPdfLayoutMode.BILINGUAL -> {
                    val srcPill = if (sourceCanon == LanguageRegistry.AUTO) "ORIG" else LanguageRegistry.compactCode(sourceCanon)
                    "($srcPill+বাংলা)"
                }
                targetCanon == "bn" -> "(বাংলা)"
                layoutMode == BanglaPdfLayoutMode.BILINGUAL -> {
                    val srcPill = if (sourceCanon == LanguageRegistry.AUTO) "ORIG" else LanguageRegistry.compactCode(sourceCanon)
                    val tgtPill = LanguageRegistry.compactCode(targetCanon)
                    "($srcPill+$tgtPill)"
                }
                else -> "(${LanguageRegistry.displayName(targetCanon, includeNative = false)})"
            }
            return "$cleanedBase $suffix".take(180)
        }

        internal fun isMostlyBanglaText(text: String): Boolean {
            var banglaChars = 0
            var letterChars = 0
            for (ch in text) {
                if (ch.isLetter()) {
                    letterChars += 1
                    if (ch in '\u0980'..'\u09FF') {
                        banglaChars += 1
                    }
                }
            }
            return letterChars >= 10 && (banglaChars.toFloat() / letterChars.toFloat()) >= 0.65f
        }
    }
}
