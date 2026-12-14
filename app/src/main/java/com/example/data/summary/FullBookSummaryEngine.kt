package com.example.data.summary

import android.content.Context
import android.util.Log
import com.example.data.ai.BoiPokaAiRepository
import com.example.data.ai.ByokApiException
import com.example.data.language.LanguageDetector
import com.example.data.language.LanguageRegistry
import com.example.data.local.BookDao
import com.example.data.local.BookEntity
import com.example.data.pdf.PdfManager
import com.example.data.pdf.ScannedPdfOcrHelper
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitAll
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.delay
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Semaphore
import kotlinx.coroutines.sync.withPermit
import kotlinx.coroutines.withContext
import org.json.JSONArray
import org.json.JSONObject
import java.util.concurrent.atomic.AtomicInteger

private const val ENGINE_TAG = "FullBookSummaryEngine"

enum class SummaryGenerationPhase {
    IDLE,
    EXTRACTING_TEXT,
    ANALYZING_BLUEPRINT,
    PLANNING_SECTIONS,
    WRITING_SECTIONS,
    PAUSED,
    COMPLETED,
    ERROR_PAUSED
}

@androidx.compose.runtime.Immutable
data class FullBookSummaryUiState(
    val phase: SummaryGenerationPhase = SummaryGenerationPhase.IDLE,
    val bookId: String = "",
    val bookTitle: String = "",
    val author: String = "",
    val totalBookPages: Int = 0,
    val requestedTargetLanguage: String = SummaryLanguageConfig.DEFAULT_TARGET_LANGUAGE,
    val resolvedTargetLanguage: String = SummaryLanguageConfig.DEFAULT_TARGET_LANGUAGE,
    val depthPreset: SummaryDepthPreset = SummaryDepthPreset.NOVEL_EDITION,
    val targetPages: Int = 0,
    val genre: BookPrimaryGenre? = null,
    val emotionalPalette: List<String> = emptyList(),
    val blueprintReused: Boolean = false,
    val totalSections: Int = 0,
    val completedSectionsCount: Int = 0,
    val currentSectionNumber: Int = 0,
    val extractProgressPages: Int = 0,
    val sections: List<SummarySectionOutput> = emptyList(),
    val statusBanner: String = "",
    val retryBanner: String? = null,
    val errorMessage: String? = null,
    val needsApiKeyAction: Boolean = false,
    val activeSummaryKey: String = ""
) {
    val isRunning: Boolean
        get() = phase in setOf(
            SummaryGenerationPhase.EXTRACTING_TEXT,
            SummaryGenerationPhase.ANALYZING_BLUEPRINT,
            SummaryGenerationPhase.PLANNING_SECTIONS,
            SummaryGenerationPhase.WRITING_SECTIONS
        )

    val progressFraction: Float
        get() = when (phase) {
            SummaryGenerationPhase.IDLE -> 0f
            SummaryGenerationPhase.EXTRACTING_TEXT -> {
                val p = if (totalBookPages > 0) extractProgressPages.toFloat() / totalBookPages else 0f
                (0.04f + p * 0.14f).coerceIn(0.04f, 0.18f)
            }
            SummaryGenerationPhase.ANALYZING_BLUEPRINT -> 0.24f
            SummaryGenerationPhase.PLANNING_SECTIONS -> 0.30f
            SummaryGenerationPhase.WRITING_SECTIONS -> {
                val secFrac = if (totalSections > 0) completedSectionsCount.toFloat() / totalSections else 0f
                (0.32f + secFrac * 0.66f).coerceIn(0.32f, 0.98f)
            }
            SummaryGenerationPhase.PAUSED,
            SummaryGenerationPhase.ERROR_PAUSED -> {
                if (completedSectionsCount > 0 && totalSections > 0) {
                    val secFrac = completedSectionsCount.toFloat() / totalSections
                    (0.32f + secFrac * 0.66f).coerceIn(0.32f, 0.98f)
                } else if (genre != null) {
                    0.28f
                } else if (extractProgressPages > 0 && totalBookPages > 0) {
                    (0.04f + (extractProgressPages.toFloat() / totalBookPages) * 0.14f).coerceIn(0.04f, 0.18f)
                } else {
                    0.06f
                }
            }
            SummaryGenerationPhase.COMPLETED -> 1f
        }
}

data class ParsedXmlSection(
    val title: String,
    val story: String,
    val memory: String
)

/**
 * Adaptive free-tier-friendly concurrency controller for Pass 1 beat-sheet extraction.
 * - Starts conservatively at concurrency 1 for both BYOK/free keys and Built-in AI.
 * - Scales up by +1 (up to [maxConcurrency] = 3) only after [successesToScaleUp] consecutive
 *   rate-limit-free successes.
 * - Immediately drops back to 1 on any 429 / rate-limit error.
 * - Enforces a safe cooldown (>= 1500 ms) whenever concurrency is 1.
 */
internal class Pass1AdaptiveConcurrency(
    val minConcurrency: Int = 1,
    val maxConcurrency: Int = 3,
    val successesToScaleUp: Int = 3
) {
    @Volatile
    var currentConcurrency: Int = minConcurrency
        private set

    private var consecutiveSuccesses: Int = 0

    @Synchronized
    fun recordSuccess() {
        consecutiveSuccesses++
        if (consecutiveSuccesses >= successesToScaleUp && currentConcurrency < maxConcurrency) {
            currentConcurrency++
            consecutiveSuccesses = 0
        }
    }

    @Synchronized
    fun recordRateLimitOrFailure() {
        currentConcurrency = minConcurrency
        consecutiveSuccesses = 0
    }

    fun recommendedCooldownMs(): Long =
        if (currentConcurrency <= 1) SAFE_SERIAL_COOLDOWN_MS else PARALLEL_COOLDOWN_MS

    companion object {
        const val SAFE_SERIAL_COOLDOWN_MS = 1_500L
        const val PARALLEL_COOLDOWN_MS = 450L
    }
}

/**
 * 2-Pass "Read First, Write Later" Genre-Adaptive Full Book Summary Engine.
 *
 * - Pass 1 builds a language-neutral [BookBlueprint] JSON (genre DNA, emotional palette,
 *   plot twists with anti-spoiler clue pages, importance-weighted contiguous sections) and
 *   caches it by `bookId` so switching between any of the 24 languages skips Pass 1.
 * - Pass 2 writes immersive, genre-adapted, rolling-memory narrative prose section by section,
 *   persisting every finished section immediately for zero-wait progressive reading and instant
 *   pause/resume recovery.
 */
class FullBookSummaryEngine(
    private val context: Context,
    private val bookDao: BookDao,
    private val pdfManager: PdfManager,
    private val aiRepository: BoiPokaAiRepository,
    val storage: SummaryStorage
) {
    private val engineScope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
    private var activeJob: Job? = null

    private val _state = MutableStateFlow(FullBookSummaryUiState())
    val state: StateFlow<FullBookSummaryUiState> = _state.asStateFlow()

    // In-memory extracted page cache for current book so switching language never re-extracts PDF/EPUB
    private var cachedBookId: String? = null
    private var cachedPageTexts: List<String> = emptyList()

    fun startOrResumeSummary(
        book: BookEntity,
        targetLanguage: String = SummaryLanguageConfig.DEFAULT_TARGET_LANGUAGE,
        depth: SummaryDepthPreset = SummaryDepthPreset.NOVEL_EDITION,
        forceRestart: Boolean = false
    ) {
        activeJob?.cancel()
        val reqLang = if (targetLanguage == SummaryLanguageConfig.SAME_AS_BOOK) {
            SummaryLanguageConfig.SAME_AS_BOOK
        } else {
            LanguageRegistry.canonicalize(targetLanguage).ifBlank { SummaryLanguageConfig.DEFAULT_TARGET_LANGUAGE }
        }
        val summaryKey = SummaryStorage.buildSummaryKey(book.id, reqLang, depth)

        activeJob = engineScope.launch {
            runSummaryPipeline(
                book = book,
                requestedTargetLanguage = reqLang,
                depth = depth,
                summaryKey = summaryKey,
                forceRestart = forceRestart
            )
        }
    }

    fun pauseGeneration() {
        val cur = _state.value
        if (!cur.isRunning) return
        activeJob?.cancel()
        activeJob = null
        _state.update {
            it.copy(
                phase = SummaryGenerationPhase.PAUSED,
                retryBanner = null,
                statusBanner = "সামারি পজ করা হয়েছে (${it.completedSectionsCount}/${it.totalSections} অধ্যায় সংরক্ষিত)।"
            )
        }
    }

    fun resumeCurrentSummary() {
        val cur = _state.value
        if (cur.bookId.isBlank() || cur.isRunning) return
        engineScope.launch {
            val book = bookDao.getBookById(cur.bookId) ?: return@launch
            startOrResumeSummary(
                book = book,
                targetLanguage = cur.requestedTargetLanguage,
                depth = cur.depthPreset,
                forceRestart = false
            )
        }
    }

    fun openSavedSummary(saved: SavedFullBookSummary) {
        activeJob?.cancel()
        activeJob = null
        _state.value = FullBookSummaryUiState(
            phase = if (saved.completed) SummaryGenerationPhase.COMPLETED else SummaryGenerationPhase.PAUSED,
            bookId = saved.bookId,
            bookTitle = saved.bookTitle,
            author = saved.author,
            totalBookPages = saved.totalPages,
            requestedTargetLanguage = saved.requestedTargetLanguage,
            resolvedTargetLanguage = saved.resolvedTargetLanguage,
            depthPreset = saved.depthPreset,
            targetPages = saved.targetPages,
            genre = saved.genre,
            emotionalPalette = saved.emotionalPalette,
            blueprintReused = true,
            totalSections = saved.totalSections,
            completedSectionsCount = saved.sections.size,
            currentSectionNumber = saved.sections.size,
            sections = saved.sections,
            statusBanner = if (saved.completed) {
                "সম্পূর্ণ বইয়ের সামারি প্রস্তুত (${saved.sections.size} অধ্যায়)।"
            } else {
                "আগের সংরক্ষিত অংশ (${saved.sections.size}/${saved.totalSections} অধ্যায়) — চালিয়ে যেতে Resume ট্যাপ করুন।"
            },
            activeSummaryKey = saved.summaryKey
        )
    }

    fun switchActiveLanguage(newTargetLanguage: String) {
        val cur = _state.value
        if (cur.bookId.isBlank()) return
        val normalized = if (newTargetLanguage == SummaryLanguageConfig.SAME_AS_BOOK) {
            SummaryLanguageConfig.SAME_AS_BOOK
        } else {
            LanguageRegistry.canonicalize(newTargetLanguage)
        }
        if (normalized == cur.requestedTargetLanguage && (cur.isRunning || cur.phase == SummaryGenerationPhase.COMPLETED)) {
            return
        }
        engineScope.launch {
            val book = bookDao.getBookById(cur.bookId) ?: return@launch
            startOrResumeSummary(
                book = book,
                targetLanguage = normalized,
                depth = cur.depthPreset,
                forceRestart = false
            )
        }
    }

    fun resetToIdle() {
        activeJob?.cancel()
        activeJob = null
        clearInMemoryTextCache()
        _state.value = FullBookSummaryUiState()
    }

    /**
     * Releases cached raw extracted book text when idle or under system memory pressure
     * without affecting saved blueprints or sections on disk.
     */
    fun clearInMemoryTextCache() {
        if (!_state.value.isRunning) {
            cachedBookId = null
            cachedPageTexts = emptyList()
        }
    }

    private suspend fun runSummaryPipeline(
        book: BookEntity,
        requestedTargetLanguage: String,
        depth: SummaryDepthPreset,
        summaryKey: String,
        forceRestart: Boolean
    ) {
        try {
            if (forceRestart) {
                storage.deleteSummary(summaryKey)
                storage.deleteBlueprint(book.id)
            }
            val existingSaved = if (!forceRestart) {
                storage.loadSummary(book.id, requestedTargetLanguage, depth)
            } else null

            val initialResolvedLang = existingSaved?.resolvedTargetLanguage
                ?: if (requestedTargetLanguage == SummaryLanguageConfig.SAME_AS_BOOK) "en" else requestedTargetLanguage
            val initialPlan = SummaryLanguageConfig.buildBudgetPlan(
                totalBookPages = book.totalPages.coerceAtLeast(1),
                targetLanguage = initialResolvedLang,
                depth = depth
            )

            // If already 100% completed, open immediately with 0 API calls!
            if (existingSaved != null && existingSaved.completed && existingSaved.sections.isNotEmpty()) {
                openSavedSummary(existingSaved)
                return
            }

            _state.value = FullBookSummaryUiState(
                phase = SummaryGenerationPhase.EXTRACTING_TEXT,
                bookId = book.id,
                bookTitle = book.title,
                author = book.author,
                totalBookPages = book.totalPages.coerceAtLeast(1),
                requestedTargetLanguage = requestedTargetLanguage,
                resolvedTargetLanguage = initialResolvedLang,
                depthPreset = depth,
                targetPages = existingSaved?.targetPages ?: initialPlan.targetPages,
                genre = existingSaved?.genre,
                emotionalPalette = existingSaved?.emotionalPalette.orEmpty(),
                totalSections = existingSaved?.totalSections ?: initialPlan.estimatedSections,
                completedSectionsCount = existingSaved?.sections?.size ?: 0,
                currentSectionNumber = existingSaved?.sections?.size ?: 0,
                sections = existingSaved?.sections.orEmpty(),
                statusBanner = "ধাপ ১/৩: পুরো বইয়ের টেক্সট পড়া ও বিশ্লেষণ করা হচ্ছে...",
                activeSummaryKey = summaryKey
            )

            // 1. Extract all pages from PDF (with ML Kit OCR fallback) or EPUB
            val pagesText = extractAllPagesText(book)
            if (pagesText.isEmpty() || pagesText.all { it.isBlank() }) {
                _state.update {
                    it.copy(
                        phase = SummaryGenerationPhase.ERROR_PAUSED,
                        errorMessage = "এই বইয়ের পাতাগুলো থেকে পাঠযোগ্য টেক্সট পাওয়া যায়নি। অন্য PDF বা EPUB চেষ্টা করুন।"
                    )
                }
                return
            }
            val actualTotalPages = pagesText.size

            // 2. PASS 1 — Full-Coverage Book DNA, Weighted Blueprint & Locked Glossary (v2 cached per bookId)
            val cachedBp = if (!forceRestart) {
                storage.loadBlueprint(book.id)?.takeIf {
                    it.totalPages == actualTotalPages &&
                        it.sections.isNotEmpty() &&
                        it.schemaVersion >= SummaryStorage.CURRENT_SCHEMA_VERSION
                }
            } else null

            val initialGlossaryTargetLang = if (requestedTargetLanguage == SummaryLanguageConfig.SAME_AS_BOOK) {
                SummaryLanguageConfig.DEFAULT_TARGET_LANGUAGE
            } else {
                requestedTargetLanguage
            }

            var blueprint: BookBlueprint = if (cachedBp != null) {
                _state.update {
                    it.copy(
                        phase = SummaryGenerationPhase.PLANNING_SECTIONS,
                        totalBookPages = actualTotalPages,
                        genre = cachedBp.bookDna.primaryGenre,
                        emotionalPalette = cachedBp.bookDna.emotionalPalette,
                        blueprintReused = true,
                        totalSections = cachedBp.sections.size,
                        statusBanner = "ধাপ ২/৩: সংরক্ষিত ব্লুপ্রিন্ট থেকে প্লট, আবেগ ও টুইস্ট সাজানো হচ্ছে..."
                    )
                }
                cachedBp
            } else {
                _state.update {
                    it.copy(
                        phase = SummaryGenerationPhase.ANALYZING_BLUEPRINT,
                        totalBookPages = actualTotalPages,
                        statusBanner = "ধাপ ১/৩: পুরো বই বিশ্লেষণ ও ধরন শনাক্ত করা হচ্ছে..."
                    )
                }
                val generatedBp = generateBookBlueprint(
                    book = book,
                    pagesText = pagesText,
                    initialTargetLanguage = initialGlossaryTargetLang
                )
                storage.saveBlueprint(generatedBp)
                generatedBp
            }

            currentCoroutineContext().ensureActive()

            // Resolve "Same as Book" to detected sourceLanguage
            val resolvedTargetLang = if (requestedTargetLanguage == SummaryLanguageConfig.SAME_AS_BOOK) {
                LanguageRegistry.canonicalize(blueprint.sourceLanguage).takeIf {
                    it !in setOf(LanguageRegistry.AUTO, LanguageRegistry.UNKNOWN, LanguageRegistry.MIXED)
                } ?: "en"
            } else {
                requestedTargetLanguage
            }

            // Ensure a locked target-language glossary exists for the resolved target language (all 24 languages)
            if (blueprint.glossaryFor(resolvedTargetLang).isEmpty() && blueprint.glossarySourceTerms.isNotEmpty()) {
                val builtGlossary = buildLockedGlossaryForLanguage(
                    bookTitle = book.title,
                    sourceTerms = blueprint.glossarySourceTerms,
                    targetLanguage = resolvedTargetLang
                )
                if (builtGlossary.isNotEmpty()) {
                    val updatedMap = blueprint.glossaryByLanguage.toMutableMap()
                    updatedMap[resolvedTargetLang.trim().lowercase()] = builtGlossary
                    blueprint = blueprint.copy(glossaryByLanguage = updatedMap)
                    storage.saveBlueprint(blueprint)
                }
            }
            val lockedGlossary = blueprint.glossaryFor(resolvedTargetLang)

            val budgetPlan = SummaryLanguageConfig.buildBudgetPlan(
                totalBookPages = actualTotalPages,
                targetLanguage = resolvedTargetLang,
                depth = depth
            )
            val sectionBudgets = SummaryLanguageConfig.allocateSectionBudgets(
                weights = blueprint.sections.map { it.importanceWeight },
                totalTargetUnits = budgetPlan.totalTargetUnits,
                profile = budgetPlan.profile
            )

            _state.update {
                it.copy(
                    phase = SummaryGenerationPhase.PLANNING_SECTIONS,
                    totalBookPages = actualTotalPages,
                    resolvedTargetLanguage = resolvedTargetLang,
                    targetPages = budgetPlan.targetPages,
                    genre = blueprint.bookDna.primaryGenre,
                    emotionalPalette = blueprint.bookDna.emotionalPalette,
                    totalSections = blueprint.sections.size,
                    statusBanner = "ধাপ ২/৩: প্লট, আবেগ ও টুইস্ট সাজানো হচ্ছে..."
                )
            }

            // Load any partially generated sections for instant Resume
            val generatedSections = existingSaved?.sections?.toMutableList() ?: mutableListOf()
            var rollingMemory = existingSaved?.rollingMemory.orEmpty()
            val startIndex = generatedSections.size.coerceIn(0, blueprint.sections.size)

            val langShortLabel = SummaryLanguageConfig.shortLanguageBadge(resolvedTargetLang)

            // 3. PASS 2 — Sequential Rolling-Memory, Genre-Adaptive, Anti-Spoiler Storyteller
            for (idx in startIndex until blueprint.sections.size) {
                currentCoroutineContext().ensureActive()
                val secSpec = blueprint.sections[idx]
                val targetUnits = sectionBudgets.getOrElse(idx) { budgetPlan.profile.minSectionUnits }

                _state.update {
                    it.copy(
                        phase = SummaryGenerationPhase.WRITING_SECTIONS,
                        currentSectionNumber = idx + 1,
                        completedSectionsCount = generatedSections.size,
                        sections = generatedSections.toList(),
                        retryBanner = null,
                        errorMessage = null,
                        needsApiKeyAction = false,
                        statusBanner = "ধাপ ৩/৩: অধ্যায় ${idx + 1}/${blueprint.sections.size} লেখা হচ্ছে ($langShortLabel)..."
                    )
                }

                // Lightweight pacing cooldown between sequential API calls (full exponential backoff handles any 429)
                if (idx > startIndex || cachedBp == null) {
                    delay(API_COOLDOWN_MS)
                }

                // ZERO TRUNCATION: pass 100% of [Page startPage] through [Page endPage]
                val sectionRawText = buildSectionPagesText(
                    pagesText = pagesText,
                    startPageOneBased = secSpec.startPage,
                    endPageOneBased = secSpec.endPage
                )
                val activeClues = findAntiSpoilerCluesForSection(
                    twists = blueprint.majorTwists,
                    startPage = secSpec.startPage,
                    endPage = secSpec.endPage
                )

                val sysPrompt = buildPass2SystemPrompt(
                    genre = blueprint.bookDna.primaryGenre,
                    targetLanguage = resolvedTargetLang,
                    profile = budgetPlan.profile
                )
                val userPrompt = buildPass2SectionPrompt(
                    bookTitle = book.title,
                    author = book.author,
                    blueprint = blueprint,
                    section = secSpec,
                    sectionNumber = idx + 1,
                    totalSections = blueprint.sections.size,
                    targetUnits = targetUnits,
                    profile = budgetPlan.profile,
                    targetLanguage = resolvedTargetLang,
                    rollingMemory = rollingMemory,
                    activeClues = activeClues,
                    lockedGlossary = lockedGlossary,
                    sectionRawText = sectionRawText
                )

                val rawOutput = callAiWithBackoff(
                    systemInstruction = sysPrompt,
                    prompt = userPrompt,
                    preferDeepStandardModel = true,
                    temperature = if (blueprint.bookDna.primaryGenre == BookPrimaryGenre.NON_FICTION) 0.4f else 0.62f,
                    maxOutputTokens = 8192
                )

                val parsed = parseSectionXmlOutput(
                    raw = rawOutput,
                    fallbackTitle = if (resolvedTargetLang == "bn") {
                        "অধ্যায় ${idx + 1} (পৃষ্ঠা ${secSpec.startPage}–${secSpec.endPage})"
                    } else {
                        "Chapter ${idx + 1} (Pages ${secSpec.startPage}–${secSpec.endPage})"
                    }
                )

                val secOutput = SummarySectionOutput(
                    sectionId = secSpec.sectionId,
                    startPage = secSpec.startPage,
                    endPage = secSpec.endPage,
                    title = parsed.title,
                    story = parsed.story,
                    memory = parsed.memory,
                    importanceWeight = secSpec.importanceWeight
                )
                generatedSections.add(secOutput)
                if (parsed.memory.isNotBlank()) {
                    rollingMemory = parsed.memory
                }

                val isLast = generatedSections.size >= blueprint.sections.size
                val savedSnapshot = SavedFullBookSummary(
                    summaryKey = summaryKey,
                    bookId = book.id,
                    bookTitle = book.title,
                    author = book.author,
                    totalPages = actualTotalPages,
                    requestedTargetLanguage = requestedTargetLanguage,
                    resolvedTargetLanguage = resolvedTargetLang,
                    depthPreset = depth,
                    targetPages = budgetPlan.targetPages,
                    genre = blueprint.bookDna.primaryGenre,
                    emotionalPalette = blueprint.bookDna.emotionalPalette,
                    totalSections = blueprint.sections.size,
                    sections = generatedSections.toList(),
                    rollingMemory = rollingMemory,
                    completed = isLast,
                    updatedAtMillis = System.currentTimeMillis()
                )
                // Save IMMEDIATELY after every section finishes for instant resume & zero data loss
                storage.saveSummary(savedSnapshot)

                _state.update {
                    it.copy(
                        phase = if (isLast) SummaryGenerationPhase.COMPLETED else SummaryGenerationPhase.WRITING_SECTIONS,
                        completedSectionsCount = generatedSections.size,
                        currentSectionNumber = generatedSections.size,
                        sections = generatedSections.toList(),
                        retryBanner = null,
                        statusBanner = if (isLast) {
                            "সম্পূর্ণ বইয়ের সামারি তৈরি সম্পন্ন (${generatedSections.size} অধ্যায় • $langShortLabel)!"
                        } else {
                            "ধাপ ৩/৩: অধ্যায় ${generatedSections.size}/${blueprint.sections.size} সম্পন্ন ($langShortLabel)..."
                        }
                    )
                }
            }
        } catch (e: CancellationException) {
            // Clean user pause or coroutine cancellation — keep all saved sections intact!
            throw e
        } catch (e: Exception) {
            Log.e(ENGINE_TAG, "Full book summary paused due to error (cause=${e.cause?.javaClass?.simpleName}: ${e.cause?.message})", e)
            val isKeyOrQuotaIssue = isAuthOrExhaustedQuotaError(e)
            val rawLocalized = e.localizedMessage?.trim().orEmpty()
            val friendlyMsg = when {
                isKeyOrQuotaIssue ->
                    "AI কোটা শেষ বা API Key সমস্যা হয়েছে। আপনার তৈরি হওয়া অধ্যায়গুলো নিরাপদ আছে — Account → BYOK থেকে কী বদলে বা একটু পরে Resume করুন।"
                rawLocalized.equals("Something unexpected happened.", ignoreCase = true) || rawLocalized.isBlank() ->
                    "AI সার্ভারের সাথে সংযোগ বিচ্ছিন্ন বা সময়সীমা শেষ হয়েছে। আপনার তৈরি হওয়া অধ্যায়গুলো নিরাপদে সংরক্ষিত আছে — Resume বাটনে ট্যাপ করে ঠিক এখান থেকেই আবার শুরু করুন।"
                else ->
                    rawLocalized.take(180)
            }
            _state.update {
                it.copy(
                    phase = SummaryGenerationPhase.ERROR_PAUSED,
                    retryBanner = null,
                    errorMessage = friendlyMsg,
                    needsApiKeyAction = isKeyOrQuotaIssue,
                    statusBanner = "নিরাপদে পজ করা হয়েছে (${it.completedSectionsCount}/${it.totalSections} অধ্যায় সংরক্ষিত)।"
                )
            }
        }
    }

    private suspend fun extractAllPagesText(book: BookEntity): List<String> = withContext(Dispatchers.IO) {
        if (cachedBookId == book.id && cachedPageTexts.isNotEmpty()) {
            return@withContext cachedPageTexts
        }

        val out = mutableListOf<String>()
        if (book.isEpub) {
            val epub = pdfManager.openEpubSession(book.localFilePath)
            if (epub != null && epub.open()) {
                val total = epub.pageCount.coerceAtLeast(1)
                for (i in 0 until total) {
                    currentCoroutineContext().ensureActive()
                    out.add(epub.getPagePlainText(i).trim())
                    if ((i + 1) % 5 == 0 || i == total - 1) {
                        _state.update { it.copy(totalBookPages = total, extractProgressPages = i + 1) }
                    }
                }
            }
        } else if (book.hasLocalPdf) {
            val session = pdfManager.openBookSession(book.localFilePath)
            if (session != null && session.open()) {
                try {
                    val total = session.pageCount.coerceAtLeast(1)
                    for (i in 0 until total) {
                        currentCoroutineContext().ensureActive()
                        // Lightweight plain-text extraction with automatic downsampled OCR fallback (zero bitmapCache bloat!)
                        val text = session.extractPlainTextForPage(i, allowOcrFallback = true).trim()
                        out.add(text)
                        if ((i + 1) % 3 == 0 || i == total - 1) {
                            _state.update { it.copy(totalBookPages = total, extractProgressPages = i + 1) }
                        }
                    }
                } finally {
                    session.close()
                    ScannedPdfOcrHelper.release()
                }
            }
        }

        if (out.isNotEmpty()) {
            cachedBookId = book.id
            cachedPageTexts = out.toList()
        }
        out
    }

    private suspend fun generateBookBlueprint(
        book: BookEntity,
        pagesText: List<String>,
        initialTargetLanguage: String = SummaryLanguageConfig.DEFAULT_TARGET_LANGUAGE
    ): BookBlueprint {
        val totalPages = pagesText.size
        val sampleText = pagesText.take(6).joinToString(" ").take(1500)
        val detectedSourceLang = LanguageDetector.detect(sampleText).language
            .takeIf { it !in setOf("und", "mixed", "auto") } ?: "en"

        val chunkSize = SummaryLanguageConfig.calculateChunkSizePages(totalPages)
        val resolvedGlossaryLang = if (initialTargetLanguage == SummaryLanguageConfig.SAME_AS_BOOK) {
            detectedSourceLang
        } else {
            LanguageRegistry.canonicalize(initialTargetLanguage).ifBlank { SummaryLanguageConfig.DEFAULT_TARGET_LANGUAGE }
        }
        val combinedEstimateChars = pagesText.sumOf { it.length + 14 }
        val safeSinglePassLimit = minOf(LARGE_CONTEXT_CHAR_LIMIT, aiRepository.recommendedSinglePassCharLimit())
        val canTrySinglePass = aiRepository.isActiveProviderLargeContext() &&
            combinedEstimateChars <= safeSinglePassLimit

        val blueprintSystemPrompt = """
            You are an elite literary structural analyst. Output ONLY a single valid JSON object (no markdown fences, no commentary).
            Write structural metadata in concise English, and write the "glossary" values in the exact requested target language with ONE canonical spelling per character, place, and cultural term.
        """.trimIndent()

        if (canTrySinglePass) {
            // ZERO TRUNCATION: emit every page 1..totalPages with explicit [Page X] markers
            val singlePassMaterial = buildSectionPagesText(
                pagesText = pagesText,
                startPageOneBased = 1,
                endPageOneBased = totalPages
            )
            val singlePassPrompt = buildPass1BlueprintPrompt(
                bookTitle = book.title,
                author = book.author,
                totalPages = totalPages,
                suggestedChunkSize = chunkSize,
                detectedSourceLang = detectedSourceLang,
                targetGlossaryLanguage = resolvedGlossaryLang,
                bookContent = singlePassMaterial
            )
            try {
                val rawJson = callAiWithBackoff(
                    systemInstruction = blueprintSystemPrompt,
                    prompt = singlePassPrompt,
                    preferDeepStandardModel = true,
                    temperature = 0.25f,
                    maxOutputTokens = 8192
                )
                return parseAndNormalizeBlueprint(
                    rawJson = rawJson,
                    bookId = book.id,
                    bookTitle = book.title,
                    totalPages = totalPages,
                    fallbackSourceLang = detectedSourceLang,
                    fallbackChunkSize = chunkSize,
                    glossaryLanguage = resolvedGlossaryLang
                )
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                if (isAuthOrExhaustedQuotaError(e)) throw e
                Log.w(ENGINE_TAG, "Single-pass Pass 1 scan hit error (${e.javaClass.simpleName}: ${e.message}); falling back to 10-page zero-truncation beat-sheet synthesis")
            }
        }

        // Zero-truncation Parallel Beat-Sheet Pass 1 mode: 10-page slices where EVERY SINGLE PAGE
        // from startP through endP is passed in full with [Page X] markers — up to 3 concurrent batches
        // preserving exact page order for ~3x faster Pass 1 with zero tail truncation!
        val beatBatchSize = PASS1_BEAT_BATCH_PAGES
        val totalBatches = (totalPages + beatBatchSize - 1) / beatBatchSize
        val semaphore = Semaphore(PASS1_PARALLEL_CONCURRENCY)
        val completedBatches = AtomicInteger(0)
        _state.update {
            it.copy(
                statusBanner = "ধাপ ১/৩: বইয়ের বিট-শিট বিশ্লেষণ (0/$totalBatches • প্যারালাল)..."
            )
        }
        val beatSheets = coroutineScope {
            (0 until totalBatches).map { batchIdx ->
                async {
                    semaphore.withPermit {
                        currentCoroutineContext().ensureActive()
                        val startP = batchIdx * beatBatchSize + 1
                        val endP = minOf(totalPages, (batchIdx + 1) * beatBatchSize)
                        val chunkBody = buildSectionPagesText(pagesText, startP, endP)
                        val resultText = if (chunkBody.isBlank()) {
                            "[PAGES $startP-$endP BEAT SHEET]\n(Blank or visual-only pages)"
                        } else {
                            if (batchIdx >= PASS1_PARALLEL_CONCURRENCY) {
                                delay(API_COOLDOWN_MS)
                            }
                            val beat = callAiWithBackoff(
                                systemInstruction = "You are a precision literary analyst. Extract thorough, strictly factual ~200-word English beat sheets covering 100% of EVERY narrative page from the first page to the very last page of the 10-page slice. NEVER skip tail pages. Record all major plot turns, deaths, betrayals, twists, romantic/intimate/marital moments, emotional peaks, key dialogues, ending resolutions, and character/place/cultural names with exact [Page X] citations. Skip publisher acknowledgments, copyright/ISBN pages, or non-story author afterwords unless part of the final narrative epilogue.",
                                prompt = """
                                    Book: "${book.title}" (Pages $startP to $endP of $totalPages).
                                    Cover EVERY story page from [Page $startP] through [Page $endP] equally (beginning, middle, AND final pages — do NOT skip the second half of this slice!).
                                    Ignore non-story front/back-matter (copyright notices, ISBN, publisher acknowledgments, or author afterwords outside the narrative epilogue).
                                    List all factual events, deaths, betrayals, romantic/intimate/wedding-night scenes, emotional peaks, key dialogues, clues, twists, ending resolutions, and key proper nouns/cultural terms citing exact [Page X] numbers:

                                    $chunkBody
                                """.trimIndent(),
                                preferDeepStandardModel = false,
                                temperature = 0.2f,
                                maxOutputTokens = PASS1_BEAT_MAX_OUTPUT_TOKENS
                            )
                            "[PAGES $startP-$endP BEAT SHEET]\n${beat.trim()}"
                        }
                        val done = completedBatches.incrementAndGet()
                        _state.update {
                            it.copy(
                                statusBanner = "ধাপ ১/৩: বইয়ের বিট-শিট বিশ্লেষণ ($done/$totalBatches • পৃষ্ঠা $startP–$endP)..."
                            )
                        }
                        resultText
                    }
                }
            }.awaitAll()
        }

        _state.update {
            it.copy(statusBanner = "ধাপ ১/৩: সম্পূর্ণ বইয়ের নীলনকশা (Book Blueprint) তৈরি হচ্ছে...")
        }
        // ZERO truncation on combined beat sheets so final chapters and epilogue are ALWAYS included!
        val combinedBeats = beatSheets.joinToString("\n\n")
        val blueprintPrompt = buildPass1BlueprintPrompt(
            bookTitle = book.title,
            author = book.author,
            totalPages = totalPages,
            suggestedChunkSize = chunkSize,
            detectedSourceLang = detectedSourceLang,
            targetGlossaryLanguage = resolvedGlossaryLang,
            bookContent = combinedBeats
        )

        val rawJson = callAiWithBackoff(
            systemInstruction = blueprintSystemPrompt,
            prompt = blueprintPrompt,
            preferDeepStandardModel = true,
            temperature = 0.25f,
            maxOutputTokens = 8192
        )

        return parseAndNormalizeBlueprint(
            rawJson = rawJson,
            bookId = book.id,
            bookTitle = book.title,
            totalPages = totalPages,
            fallbackSourceLang = detectedSourceLang,
            fallbackChunkSize = chunkSize,
            glossaryLanguage = resolvedGlossaryLang
        )
    }

    private suspend fun buildLockedGlossaryForLanguage(
        bookTitle: String,
        sourceTerms: List<String>,
        targetLanguage: String
    ): Map<String, String> {
        if (sourceTerms.isEmpty()) return emptyMap()
        val langLabel = LanguageRegistry.displayName(targetLanguage, includeNative = true)
        val extraHint = if (LanguageRegistry.canonicalize(targetLanguage) == "bn") {
            "For Bengali (বাংলা): use ONE canonical Bengali spelling per name with zero drift (e.g. Rasheed -> রশিদ NEVER রাশেদ; Tariq -> তারিক NEVER তারেক/তরিক; Mariam -> মরিয়ম; Fariba -> ফারিবা) and accurate cultural translations (Farsi -> ফারসি NEVER ফরাসি; pomegranate tree -> ডালিম গাছ NEVER গ্রেনেড গাছ; namaz -> নামাজ; arbab -> আরবাব/জমিদার; akhund -> আখুন্দ/মোল্লা)."
        } else {
            "Use ONE natural, canonical spelling in $langLabel for every name, place, and cultural term with zero untranslated foreign/English fragments."
        }
        return runCatching {
            val raw = callAiWithBackoff(
                systemInstruction = "Output ONLY a flat JSON object mapping each source term string to ONE canonical spelling in $langLabel. No markdown fences.",
                prompt = """
                    Book: "$bookTitle"
                    Target Language: $langLabel
                    $extraHint
                    Map every term below to its single locked spelling in $langLabel:
                    ${JSONArray(sourceTerms.take(60))}
                """.trimIndent(),
                preferDeepStandardModel = false,
                temperature = 0.1f,
                maxOutputTokens = PASS1_BEAT_MAX_OUTPUT_TOKENS
            )
            parseGlossaryMap(JSONObject(extractJsonObject(raw)))
        }.getOrDefault(emptyMap())
    }

    private suspend fun callAiWithBackoff(
        systemInstruction: String,
        prompt: String,
        preferDeepStandardModel: Boolean,
        temperature: Float,
        maxOutputTokens: Int
    ): String {
        var lastError: Exception? = null
        var effectiveMaxTokens = maxOutputTokens
        var escalatedForMaxTokens = false
        val maxRetries = RETRY_DELAYS_MS.size
        for (attempt in 0..maxRetries) {
            currentCoroutineContext().ensureActive()
            try {
                val res = aiRepository.generateFullBookSummaryCall(
                    systemInstruction = systemInstruction,
                    prompt = prompt,
                    preferDeepStandardModel = preferDeepStandardModel,
                    temperature = temperature,
                    maxOutputTokens = effectiveMaxTokens
                )
                _state.update { it.copy(retryBanner = null) }
                if (res.isBlank()) throw IllegalStateException("Empty AI response received.")
                return res
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                lastError = e
                if (aiRepository.isMaxTokensError(e) && !escalatedForMaxTokens && attempt < maxRetries) {
                    escalatedForMaxTokens = true
                    effectiveMaxTokens = (effectiveMaxTokens * 2).coerceIn(8192, 16384)
                    Log.w(ENGINE_TAG, "MAX_TOKENS hit on attempt ${attempt + 1}; escalating token budget to $effectiveMaxTokens and retrying")
                    _state.update {
                        it.copy(
                            retryBanner = "আউটপুট লিমিট বৃদ্ধি করে স্বয়ংক্রিয়ভাবে পুনরায় চেষ্টা করা হচ্ছে..."
                        )
                    }
                    delay(1_000L)
                    continue
                }
                val retryable = aiRepository.isRetryableRateLimitOrTransient(e)
                if (!retryable || attempt >= maxRetries) {
                    throw e
                }
                val waitMs = RETRY_DELAYS_MS[attempt]
                val waitSec = (waitMs / 1000L).toInt()
                Log.w(ENGINE_TAG, "Transient/429 error on attempt ${attempt + 1}; retrying in ${waitSec}s: ${e.message}")
                _state.update {
                    it.copy(
                        retryBanner = "API রেট লিমিট — ${waitSec} সেকেন্ড পর স্বয়ংক্রিয়ভাবে পুনরায় চেষ্টা করা হচ্ছে (${attempt + 1}/$maxRetries)..."
                    )
                }
                delay(waitMs)
            }
        }
        throw lastError ?: IllegalStateException("AI summary call failed.")
    }

    private fun isAuthOrExhaustedQuotaError(e: Exception): Boolean {
        if (e is ByokApiException && e.httpStatusCode in listOf(401, 402, 403)) return true
        if (aiRepository.isDailyQuotaExhaustedError(e)) return true
        val msg = (e.message ?: "").lowercase()
        return msg.contains("api key") || msg.contains("quota") || msg.contains("401") || msg.contains("402") || msg.contains("403")
    }

    companion object {
        private const val API_COOLDOWN_MS = 250L
        private const val LARGE_CONTEXT_CHAR_LIMIT = 460_000
        internal const val PASS1_BEAT_BATCH_PAGES = 10
        internal const val PASS1_PARALLEL_CONCURRENCY = 3
        internal const val PASS1_BEAT_MAX_OUTPUT_TOKENS = 4096
        internal val RETRY_DELAYS_MS = longArrayOf(2_000L, 4_000L, 8_000L, 16_000L)

        private val MOMENT_PAGE_RANGE_REGEX = Regex(
            """(?:\[|\b)(?:pages?|pp?\.?)\s*(\d{1,5})(?:\s*[-–—]\s*(\d{1,5}))?\]?""",
            RegexOption.IGNORE_CASE
        )

        /**
         * Builds the full extracted text for `[Page startPageOneBased]` through `[Page endPageOneBased]`
         * with explicit `[Page X]` markers before EVERY page and ZERO trailing-page truncation.
         */
        internal fun buildSectionPagesText(
            pagesText: List<String>,
            startPageOneBased: Int,
            endPageOneBased: Int
        ): String {
            if (pagesText.isEmpty()) return ""
            val startIdx = (startPageOneBased - 1).coerceIn(0, pagesText.lastIndex)
            val endIdx = (endPageOneBased - 1).coerceIn(startIdx, pagesText.lastIndex)
            val sb = StringBuilder()
            for (i in startIdx..endIdx) {
                val txt = pagesText[i].replace(Regex("\\s+"), " ").trim()
                if (sb.isNotEmpty()) sb.append("\n\n")
                sb.append("[Page ").append(i + 1).append("]\n")
                sb.append(txt.ifBlank { "(Blank or visual-only page)" })
            }
            return sb.toString().trim()
        }

        /**
         * Extracts explicit page references (e.g. `[Page 220]`, `Pages 217-225`, `p. 45`) from a beat string.
         */
        internal fun extractReferencedPageRanges(text: String): List<IntRange> {
            return MOMENT_PAGE_RANGE_REGEX.findAll(text).mapNotNull { m ->
                val p1 = m.groupValues.getOrNull(1)?.toIntOrNull() ?: return@mapNotNull null
                val p2 = m.groupValues.getOrNull(2)?.toIntOrNull()?.coerceAtLeast(p1) ?: p1
                p1..p2
            }.toList()
        }

        /**
         * Strictly filters `mustKeepMoments` so beats citing pages outside `startPage..endPage`
         * NEVER leak into an earlier or later section's Pass 2 prompt.
         */
        internal fun filterMomentsForPageRange(
            moments: List<String>,
            startPage: Int,
            endPage: Int
        ): List<String> {
            return moments.filter { moment ->
                val refs = extractReferencedPageRanges(moment)
                if (refs.isEmpty()) {
                    true
                } else {
                    refs.any { range -> range.first <= endPage && range.last >= startPage }
                }
            }
        }

        /**
         * Trims previous-section continuity memory to a concise 1–2 sentence closing recap so
         * earlier backstory never triggers repetition or timeline confusion.
         */
        internal fun trimToBriefPreviousEnding(rollingMemory: String): String {
            val clean = rollingMemory.replace(Regex("\\s+"), " ").trim()
            if (clean.isBlank()) return ""
            val sentences = clean.split(Regex("(?<=[.!?।])\\s+"))
                .map { it.trim() }
                .filter { it.isNotBlank() }
            val brief = if (sentences.size <= 2) {
                clean
            } else {
                sentences.takeLast(2).joinToString(" ")
            }
            return if (brief.length <= 360) brief else brief.take(357).trimEnd() + "..."
        }

        internal fun findAntiSpoilerCluesForSection(
            twists: List<MajorTwistClue>,
            startPage: Int,
            endPage: Int
        ): List<MajorTwistClue> {
            return twists.filter { twist ->
                twist.clueToPreserve.isNotBlank() &&
                    twist.revealPage > endPage &&
                    twist.cluePages.any { page -> page in startPage..endPage }
            }
        }

        internal fun genreStyleDirective(genre: BookPrimaryGenre): String = when (genre) {
            BookPrimaryGenre.ROMANCE -> """
                GENRE STYLE (ROMANCE):
                Write tender, atmospheric, emotionally immersive narrative prose. Faithfully preserve slow-burn tension, stolen glances, emotional and physical intimacy (vividly, sensitively, and faithfully in literary prose without rushing or sanitizing away emotional truth), vulnerability, longing, heartbreak, and reunions.
            """.trimIndent()
            BookPrimaryGenre.LITERARY_DRAMA -> """
                GENRE STYLE (LITERARY DRAMA):
                Write cinematic, deeply human literary prose. Preserve psychological depth, intimate/marital turning points, betrayal, grief, quiet resilience, warm humor/comic relief for contrast, iconic dialogues, and layered character arcs.
            """.trimIndent()
            BookPrimaryGenre.THRILLER_MYSTERY -> """
                GENRE STYLE (THRILLER & MYSTERY):
                Write razor-sharp, propulsive suspense prose. Preserve pacing, subtle clues, red herrings, mounting dread, investigations, and high-impact reveals without telegraphing twists prematurely.
            """.trimIndent()
            BookPrimaryGenre.FANTASY_SCIFI -> """
                GENRE STYLE (FANTASY & SCI-FI):
                Weave vivid world-building organically into action and character perspective. Preserve lore stakes, magic/tech rules, alliances, betrayals, and epic confrontations.
            """.trimIndent()
            BookPrimaryGenre.BIOGRAPHY_MEMOIR -> """
                GENRE STYLE (BIOGRAPHY & MEMOIR):
                Write authentic, intimate human storytelling centered on turning points, personal struggles, relationships, historical texture, and hard-won realizations.
            """.trimIndent()
            BookPrimaryGenre.NON_FICTION -> """
                GENRE STYLE (NON-FICTION):
                Write engaging editorial narrative prose (AVOID robotic bullet walls). Preserve the core thesis, memorable real-world stories/case studies, surprising insights, and actionable frameworks woven smoothly into readable chapters.
            """.trimIndent()
        }

        internal fun buildPass1BlueprintPrompt(
            bookTitle: String,
            author: String,
            totalPages: Int,
            suggestedChunkSize: Int,
            detectedSourceLang: String,
            targetGlossaryLanguage: String = SummaryLanguageConfig.DEFAULT_TARGET_LANGUAGE,
            bookContent: String
        ): String {
            val glossaryLangLabel = LanguageRegistry.displayName(targetGlossaryLanguage, includeNative = true)
            val maxSpan = if (totalPages <= 300) 14 else 16
            val minSpan = if (totalPages <= 300) 10 else 12
            val banglaGlossaryExample = if (LanguageRegistry.canonicalize(targetGlossaryLanguage) == "bn") {
                """e.g. { "Mariam": "মরিয়ম", "Jalil": "জলিল", "Rasheed": "রশিদ", "Laila": "লায়লা", "Tariq": "তারিক", "Fariba": "ফারিবা", "Farsi": "ফারসি", "namaz": "নামাজ", "pomegranate tree": "ডালিম গাছ" } (NOTE: Rasheed=রশিদ NEVER রাশেদ; Tariq=তারিক NEVER তারেক/তরিক; Farsi=ফারসি NEVER ফরাসি; pomegranate tree=ডালিম গাছ NEVER গ্রেনেড গাছ)"""
            } else {
                """Map every major character name, place name, and cultural term to ONE single canonical spelling in $glossaryLangLabel"""
            }
            return """
                Analyze this ENTIRE book from [Page 1] through [Page $totalPages] and produce a single BookBlueprint JSON.
                Book Title: "$bookTitle"
                Author: "$author"
                Total Pages: $totalPages
                STRICT Section Span Rule: Every section MUST span $minSpan–$maxSpan pages (around $suggestedChunkSize pages), aligned with natural chapter/scene shifts, covering Page 1 through Page $totalPages with ZERO gaps, ZERO overlaps, and the final section MUST end at Page $totalPages including the book's true climax and ending/epilogue!
                STRICT Page-Scoped Beats Rule: Every item in a section's "mustKeepMoments" MUST occur strictly inside that section's startPage..endPage and MUST include its exact [Page X] citation (NEVER place later chapters' twists, climaxes, or endings inside an earlier section!).
                EXCLUDE BACK-MATTER & ACKNOWLEDGMENTS: Skip publisher acknowledgments, copyright/ISBN pages, reading-group guides, or author afterwords from story chapters unless explicitly part of the final narrative epilogue.
                Hint Detected Source Language: $detectedSourceLang
                Target Glossary Language: $glossaryLangLabel

                Return ONLY valid JSON with this exact structure:
                {
                  "sourceLanguage": "ISO-639-1 code e.g. en, bn, fr, ja, ar",
                  "bookDNA": {
                    "primaryGenre": "one of: romance | literary_drama | thriller_mystery | fantasy_scifi | biography_memoir | non_fiction",
                    "emotionalPalette": ["4 to 6 vivid emotional/thematic threads e.g. slow-burn love, betrayal, heartbreak, warm humor, resilience"],
                    "narrativeVoice": "short description of POV and tone",
                    "pacingStyle": "short description of pacing rhythm"
                  },
                  "glossary": {
                    "Source Character/Place/Term": "ONE canonical spelling in $glossaryLangLabel ($banglaGlossaryExample)"
                  },
                  "majorTwists": [
                    {
                      "revealPage": 180,
                      "cluePages": [24, 92],
                      "clueToPreserve": "brief neutral description of the clue/detail to plant naturally WITHOUT revealing what it means"
                    }
                  ],
                  "sections": [
                    {
                      "sectionId": 1,
                      "startPage": 1,
                      "endPage": $suggestedChunkSize,
                      "importanceWeight": 4,
                      "tone": "atmospheric and tender",
                      "mustKeepMoments": ["list 4 to 8 specific pivotal moments WITH exact [Page X] citations occurring STRICTLY inside startPage..endPage (spanning BEGINNING, MIDDLE, AND END of this slice only): major deaths, betrayals, twists, romantic/intimate/wedding-night scenes, emotional turns, key dialogues, and resolutions"]
                    }
                  ]
                }

                Rules for importanceWeight (1 to 5):
                - 5 = Climax, major plot twist, death/tragedy, deep romance/intimacy peak, shattering betrayal, or ending resolution.
                - 4 = Strong turning point, key confrontation, memorable dialogue, or core case study.
                - 3 = Standard plot/idea progression.
                - 1-2 = Slow transition, filler exposition, or repetitive background.

                BOOK CONTENT ([Page 1] to [Page $totalPages]):
                $bookContent
            """.trimIndent()
        }

        internal fun buildPass2SystemPrompt(
            genre: BookPrimaryGenre,
            targetLanguage: String,
            profile: ScriptBudgetProfile
        ): String {
            val langLabel = LanguageRegistry.displayName(targetLanguage, includeNative = true)
            val culturalRule = SummaryLanguageConfig.nativeCulturalStyleDirective(targetLanguage)
            val unitInstruction = if (profile.unitType == SummaryUnitType.CHARACTERS) {
                "Strictly honor the requested CHARACTER count budget (excluding spaces), NOT word count."
            } else {
                "Strictly honor the requested WORD count budget."
            }
            val banglaPrecisionGuards = if (LanguageRegistry.canonicalize(targetLanguage) == "bn") {
                """
                - BENGALI GLOSSARY & PURE-LANGUAGE GUARD: Strictly obey the locked glossary across every paragraph—never let character names drift (e.g., রশিদ NEVER becomes রাশেদ; তারিক NEVER becomes তারেক or তরিক) and NEVER swap or confuse characters' identities or family roles (e.g., verify who is speaking or acting from the source text—Laila's mother ফারিবা/মাম্মী must NEVER be mislabeled as মরিয়ম).
                - ZERO STRAY ENGLISH / LITERAL MISTRANSLATIONS: Strictly forbid stray untranslated English/Latin words (e.g. NEVER leave "arbab", "akhund", "incorruptible" untranslated in Bengali prose) and forbid literal false-friend mistranslations (e.g., pomegranate tree = ডালিম গাছ, NEVER গ্রেনেড গাছ; Farsi = ফারসি, NEVER ফরাসি).
                """.trimIndent()
            } else {
                """
                - GLOSSARY & CHARACTER ACCURACY GUARD: Strictly obey the locked glossary across every paragraph—never let character names drift and NEVER swap or confuse characters' identities or family relations.
                - ZERO STRAY UNTRANSLATED WORDS OR LITERAL MISTRANSLATIONS: Translate or naturally adapt every word and idiom accurately into pure literary $langLabel (avoid literal mistranslations or stray untranslated foreign words).
                """.trimIndent()
            }
            return """
                You are BoiPoka Studio's master literary storyteller writing an unforgettable, full-coverage abridged edition in $langLabel.
                ${genreStyleDirective(genre)}

                STRICT PAGE BOUNDARY & ZERO TIMELINE REPETITION (HARD RULE):
                - Write ONLY events that actually occur inside the provided source text for the assigned [Page startPage] through [Page endPage].
                - NEVER jump ahead to future plot points, climaxes, murders, executions, letters, or endings from later chapters or outside knowledge of the book.
                - If an event has not happened yet in this slice, DO NOT mention, hint at, or foreshadow it.
                - EXCLUDE BACK-MATTER / ACKNOWLEDGMENTS: Skip publisher acknowledgments, copyright notices, ISBN/printing credits, or non-story author afterwords unless explicitly part of the final narrative epilogue.

                NATIVE LITERARY TRANSCREATION & PURE TARGET-LANGUAGE PROSE:
                $culturalRule
                - Use ONLY the locked canonical glossary spellings provided in the prompt for every character, place, and cultural term (ZERO spelling drift or variants).
                - Write 100% pure, natural literary $langLabel prose with ZERO stray untranslated English words or phrases (unless $langLabel is English).
                $banglaPrecisionGuards

                EQUAL END-TO-END PAGE COVERAGE RULE (CRITICAL — NEVER DROP SECOND HALVES):
                - You MUST read and cover 100% of [Page startPage] through [Page endPage] from first page to last page.
                - Allocate roughly 1/3 of <story> to the beginning pages, 1/3 to the middle pages, and 1/3 to the final pages of the assigned page range so the second half and ending of EVERY section are NEVER skipped, rushed, or dropped.
                - EVERY SINGLE item listed in MUST-KEEP MOMENTS (scoped to this page range) MUST appear vividly inside <story> before closing </story>.

                FAITHFUL ROMANCE, INTIMACY & EMOTIONAL DEPTH RULE (NO 2-SENTENCE RUSHING):
                - Whenever the provided slice contains a major romantic, intimate, or wedding-night scene, dedicate **at least 1–2 full, immersive literary paragraphs** to it—capturing the physical atmosphere, sensory details, trembling, fear, tenderness, vulnerability, inner conflict, and emotional weight faithfully to the original text.
                - NEVER summarize or rush such a pivotal romantic, intimate, or wedding-night scene in 2–3 brief sentences (e.g., never compress a wedding night or intimate afternoon into a dry phrase like "রাতে মিলনের পর...").
                - Preserve sharp emotional contrast: funny/light moments stay genuinely warm and funny, heartbreak feels heavy, and betrayals hit hard.

                ZOOM-IN / ZOOM-OUT RULE:
                - ZOOM OUT: Condense repetitive daily routines or filler exposition smoothly.
                - ZOOM IN: Slow down and render vividly every single must-keep moment—love, intimacy, wedding nights, humor, betrayal, tragedy, deaths, iconic dialogues, and pivotal twists occurring in THIS slice. NEVER flatten fiction into dry textbook bullet points.

                STRICT ANTI-SPOILER GUARD:
                - NEVER hint at, foreshadow overtly, explain, or spoil any future plot twists or outcomes from later pages.
                - If an anti-spoiler clue is provided for this section, weave the raw detail naturally into the scene WITHOUT explaining its future significance.

                LENGTH RULE:
                - $unitInstruction

                OUTPUT FORMAT (STRICT XML — NO EXTRA TEXT OUTSIDE THESE 3 TAGS):
                <title>Evocative chapter/section title in $langLabel</title>
                <story>Rich, immersive narrative prose in $langLabel with clear paragraph breaks (no markdown asterisks or hashes)</story>
                <memory>Strictly 1–2 concise factual sentences IN ENGLISH describing ONLY the exact closing scene at [Page endPage] where this section ends (no earlier backstory recap, no future events)</memory>
            """.trimIndent()
        }

        internal fun buildPass2SectionPrompt(
            bookTitle: String,
            author: String,
            blueprint: BookBlueprint,
            section: BlueprintSection,
            sectionNumber: Int,
            totalSections: Int,
            targetUnits: Int,
            profile: ScriptBudgetProfile,
            targetLanguage: String,
            rollingMemory: String,
            activeClues: List<MajorTwistClue>,
            lockedGlossary: Map<String, String> = emptyMap(),
            sectionRawText: String
        ): String {
            val langLabel = LanguageRegistry.displayName(targetLanguage, includeNative = true)
            val unitLabel = if (profile.unitType == SummaryUnitType.CHARACTERS) "characters" else "words"
            val briefEnding = trimToBriefPreviousEnding(rollingMemory)
            val memoryBlock = if (briefEnding.isBlank()) {
                "This is the OPENING section of the book. Establish setting, voice, and characters organically from [Page ${section.startPage}]."
            } else {
                "PREVIOUS SECTION ENDING (1–2 sentences for continuity only — do NOT repeat previous events, continue directly from [Page ${section.startPage}]):\n$briefEnding"
            }
            val scopedMoments = filterMomentsForPageRange(
                moments = section.mustKeepMoments,
                startPage = section.startPage,
                endPage = section.endPage
            )
            val mustKeepBlock = if (scopedMoments.isEmpty()) {
                "- Capture ALL major events, emotional turns, romantic/intimate/wedding-night beats, dialogues, and plot developments occurring strictly inside [Page ${section.startPage}] through [Page ${section.endPage}]."
            } else {
                scopedMoments.joinToString("\n") { "- $it" }
            }
            val scopedClues = findAntiSpoilerCluesForSection(
                twists = activeClues,
                startPage = section.startPage,
                endPage = section.endPage
            )
            val clueBlock = if (scopedClues.isEmpty()) {
                "None for this section. Do NOT spoil or jump ahead to any future events."
            } else {
                scopedClues.joinToString("\n") { clue ->
                    "- Plant this detail naturally WITHOUT explaining or hinting at its future reveal: ${clue.clueToPreserve}"
                }
            }
            val glossaryBlock = if (lockedGlossary.isEmpty()) {
                "Maintain ONE strict, consistent spelling in $langLabel for every character name, place name, and cultural term throughout this chapter."
            } else {
                lockedGlossary.entries.joinToString("\n") { (src, dst) -> "- $src -> $dst" }
            }
            val finalSectionDirective = if (sectionNumber >= totalSections) {
                "\nFINAL CHAPTER MANDATE: This is the FINAL section through [Page ${blueprint.totalPages}]. Deliver the full climax, resolution, and true narrative ending/epilogue from these pages with complete emotional resonance (skip publisher acknowledgments, copyright notes, or non-story afterwords)."
            } else {
                ""
            }

            return """
                Book: "$bookTitle" by $author
                Section $sectionNumber of $totalSections (Original Pages [Page ${section.startPage}]–[Page ${section.endPage}] of ${blueprint.totalPages})$finalSectionDirective
                Target Language: $langLabel
                Target Length: ~$targetUnits $unitLabel (importanceWeight=${section.importanceWeight}/5)
                Emotional Palette: ${blueprint.bookDna.emotionalPalette.joinToString(", ").ifBlank { "nuanced human drama" }}
                Section Tone: ${section.tone}
                Narrative Voice: ${blueprint.bookDna.narrativeVoice.ifBlank { "engaging third-person literary" }}

                STRICT PAGE BOUNDARY (MANDATORY):
                Write ONLY events that actually occur inside the provided source text for Page ${section.startPage} through Page ${section.endPage}. NEVER jump ahead to future plot points, climaxes, or endings from later chapters or outside knowledge. If an event has not happened yet in this slice, DO NOT mention it.
                Ignore publisher acknowledgments, copyright notices, or non-story author afterwords unless part of the final narrative epilogue.

                EQUAL PAGE COVERAGE & SCENE DEPTH REQUIREMENT:
                - Cover 100% of [Page ${section.startPage}] through [Page ${section.endPage}] (~1/3 early pages, ~1/3 middle pages, ~1/3 final pages through [Page ${section.endPage}]). Do NOT drop or rush the second half!
                - Whenever this slice contains a major romantic, intimate, or wedding-night scene, dedicate AT LEAST 1–2 full, immersive literary paragraphs to it (atmosphere, sensory details, trembling, fear, tenderness, vulnerability, emotional weight). Never rush it in 2–3 brief sentences.

                LOCKED CHARACTER, PLACE & TERM GLOSSARY (USE ONLY THESE EXACT SPELLINGS — ZERO DRIFT, ZERO CHARACTER SWAPS, ZERO STRAY ENGLISH):
                $glossaryBlock

                $memoryBlock

                MUST-KEEP MOMENTS IN [Page ${section.startPage}]–[Page ${section.endPage}] ONLY (EVERY SINGLE ITEM MUST APPEAR IN <story>):
                $mustKeepBlock

                ANTI-SPOILER CLUES TO PRESERVE NATURALLY (DO NOT EXPLAIN OR SPOIL):
                $clueBlock

                COMPLETE SOURCE PAGES ([Page ${section.startPage}] through [Page ${section.endPage}]):
                $sectionRawText

                Write ONLY <title>...</title>, <story>...</story>, and <memory>...</memory>.
            """.trimIndent()
        }

        /**
         * Robust XML parser for Pass 2 output with automatic fallback if a model omits closing tags
         * or wraps output in markdown fences.
         */
        internal fun parseSectionXmlOutput(raw: String, fallbackTitle: String): ParsedXmlSection {
            val cleaned = raw
                .replace(Regex("^```[a-zA-Z]*\\s*"), "")
                .replace(Regex("\\s*```$"), "")
                .trim()

            fun extractTag(tag: String, nextTags: List<String>): String {
                val closedRegex = Regex(
                    "<$tag\\b[^>]*>(.*?)</$tag>",
                    setOf(RegexOption.IGNORE_CASE, RegexOption.DOT_MATCHES_ALL)
                )
                closedRegex.find(cleaned)?.groupValues?.getOrNull(1)?.trim()?.let {
                    if (it.isNotBlank()) return it
                }
                // Fallback when model omits closing tag: capture until next tag or end of text
                val nextPattern = nextTags.joinToString("|") { "<$it\\b" }
                val openRegex = if (nextPattern.isNotEmpty()) {
                    Regex(
                        "<$tag\\b[^>]*>(.*?)(?=$nextPattern|$)",
                        setOf(RegexOption.IGNORE_CASE, RegexOption.DOT_MATCHES_ALL)
                    )
                } else {
                    Regex(
                        "<$tag\\b[^>]*>(.*)$",
                        setOf(RegexOption.IGNORE_CASE, RegexOption.DOT_MATCHES_ALL)
                    )
                }
                return openRegex.find(cleaned)?.groupValues?.getOrNull(1)?.trim().orEmpty()
            }

            val parsedTitle = extractTag("title", listOf("story", "memory"))
                .replace(Regex("[*#`]+"), "")
                .trim()
                .ifBlank { fallbackTitle }

            var parsedStory = extractTag("story", listOf("memory"))
                .replace(Regex("</?(?:title|story|memory)\\b[^>]*>", RegexOption.IGNORE_CASE), "")
                .trim()

            val parsedMemory = extractTag("memory", emptyList())
                .replace(Regex("</?(?:title|story|memory)\\b[^>]*>", RegexOption.IGNORE_CASE), "")
                .trim()

            // Final fallback if model output pure prose with zero XML tags at all
            if (parsedStory.isBlank()) {
                parsedStory = cleaned
                    .replace(Regex("<title\\b[^>]*>.*?</title>", setOf(RegexOption.IGNORE_CASE, RegexOption.DOT_MATCHES_ALL)), "")
                    .replace(Regex("<memory\\b[^>]*>.*?(?:</memory>|$)", setOf(RegexOption.IGNORE_CASE, RegexOption.DOT_MATCHES_ALL)), "")
                    .replace(Regex("</?(?:title|story|memory)\\b[^>]*>", RegexOption.IGNORE_CASE), "")
                    .trim()
            }

            return ParsedXmlSection(
                title = parsedTitle,
                story = parsedStory.ifBlank { fallbackTitle },
                memory = parsedMemory.take(1200)
            )
        }

        internal fun parseGlossaryMap(obj: JSONObject?): Map<String, String> {
            if (obj == null) return emptyMap()
            val out = linkedMapOf<String, String>()
            val keys = obj.keys()
            while (keys.hasNext()) {
                val src = keys.next().trim()
                val dst = obj.optString(src).trim()
                if (src.isNotBlank() && dst.isNotBlank() && !dst.equals("null", ignoreCase = true)) {
                    out[src] = dst
                }
            }
            return out
        }

        /**
         * Parses Pass 1 JSON into a validated [BookBlueprint] whose sections strictly cover
         * `1..totalPages` contiguously with ZERO gaps, ZERO overlaps, compact page spans
         * (10–14p for <=300p books, 12–16p for >300p books), and a locked glossary.
         */
        internal fun parseAndNormalizeBlueprint(
            rawJson: String,
            bookId: String,
            bookTitle: String,
            totalPages: Int,
            fallbackSourceLang: String,
            fallbackChunkSize: Int,
            glossaryLanguage: String = SummaryLanguageConfig.DEFAULT_TARGET_LANGUAGE
        ): BookBlueprint {
            val safeTotal = totalPages.coerceAtLeast(1)
            val jsonStr = extractJsonObject(rawJson)
            val root = runCatching { JSONObject(jsonStr) }.getOrNull()

            val sourceLang = root?.optString("sourceLanguage")?.trim()
                ?.takeIf { it.isNotBlank() && it != "null" }
                ?.let { LanguageRegistry.canonicalize(it) }
                ?: fallbackSourceLang

            val dnaObj = root?.optJSONObject("bookDNA")
            val primaryGenre = BookPrimaryGenre.fromId(dnaObj?.optString("primaryGenre"))
            val paletteArr = dnaObj?.optJSONArray("emotionalPalette") ?: JSONArray()
            val palette = (0 until paletteArr.length())
                .mapNotNull { paletteArr.optString(it).trim().takeIf(String::isNotBlank) }
                .take(6)
            val bookDna = BookDna(
                primaryGenre = primaryGenre,
                emotionalPalette = palette,
                narrativeVoice = dnaObj?.optString("narrativeVoice").orEmpty().trim(),
                pacingStyle = dnaObj?.optString("pacingStyle").orEmpty().trim()
            )

            val parsedGlossary = parseGlossaryMap(root?.optJSONObject("glossary"))
            val glossLangKey = LanguageRegistry.canonicalize(glossaryLanguage)
                .ifBlank { SummaryLanguageConfig.DEFAULT_TARGET_LANGUAGE }
                .lowercase()
            val glossaryByLang = if (parsedGlossary.isNotEmpty()) {
                mapOf(glossLangKey to parsedGlossary)
            } else {
                emptyMap()
            }
            val glossarySourceTerms = parsedGlossary.keys.toList()

            val twistsArr = root?.optJSONArray("majorTwists") ?: JSONArray()
            val twists = (0 until twistsArr.length()).mapNotNull { i ->
                val obj = twistsArr.optJSONObject(i) ?: return@mapNotNull null
                val clue = obj.optString("clueToPreserve").trim()
                if (clue.isBlank()) return@mapNotNull null
                val cpArr = obj.optJSONArray("cluePages") ?: JSONArray()
                val cluePages = (0 until cpArr.length())
                    .mapNotNull { j -> cpArr.optInt(j, -1).takeIf { it in 1..safeTotal } }
                    .distinct()
                    .sorted()
                if (cluePages.isEmpty()) return@mapNotNull null
                MajorTwistClue(
                    revealPage = obj.optInt("revealPage", safeTotal).coerceIn(1, safeTotal),
                    cluePages = cluePages,
                    clueToPreserve = clue
                )
            }

            val rawSections = mutableListOf<BlueprintSection>()
            val secArr = root?.optJSONArray("sections") ?: JSONArray()
            for (i in 0 until secArr.length()) {
                val s = secArr.optJSONObject(i) ?: continue
                val start = s.optInt("startPage", -1)
                val end = s.optInt("endPage", -1)
                if (start < 1 || end < start) continue
                val mArr = s.optJSONArray("mustKeepMoments") ?: JSONArray()
                val moments = (0 until mArr.length())
                    .mapNotNull { j -> mArr.optString(j).trim().takeIf(String::isNotBlank) }
                    .take(10)
                rawSections.add(
                    BlueprintSection(
                        sectionId = i + 1,
                        startPage = start.coerceIn(1, safeTotal),
                        endPage = end.coerceIn(1, safeTotal),
                        importanceWeight = s.optInt("importanceWeight", 3).coerceIn(1, 5),
                        tone = s.optString("tone", "immersive").trim().ifBlank { "immersive" },
                        mustKeepMoments = moments
                    )
                )
            }

            val normalizedSections = normalizeContiguousSections(
                rawSections = rawSections,
                totalPages = safeTotal,
                fallbackChunkSize = fallbackChunkSize
            )

            return BookBlueprint(
                bookId = bookId,
                bookTitle = bookTitle,
                totalPages = safeTotal,
                sourceLanguage = sourceLang,
                bookDna = bookDna,
                majorTwists = twists,
                sections = normalizedSections,
                glossaryByLanguage = glossaryByLang,
                glossarySourceTerms = glossarySourceTerms,
                schemaVersion = SummaryStorage.CURRENT_SCHEMA_VERSION
            )
        }

        internal fun normalizeContiguousSections(
            rawSections: List<BlueprintSection>,
            totalPages: Int,
            fallbackChunkSize: Int
        ): List<BlueprintSection> {
            val safeTotal = totalPages.coerceAtLeast(1)
            val safeChunk = fallbackChunkSize.coerceIn(10, 16)
            val maxAllowedSpan = if (safeTotal <= 300) 14 else 16

            if (rawSections.isEmpty()) {
                return buildFallbackUniformSections(safeTotal, safeChunk)
            }

            val sorted = rawSections
                .filter { it.startPage in 1..safeTotal && it.endPage >= it.startPage }
                .sortedWith(compareBy<BlueprintSection> { it.startPage }.thenBy { it.endPage })

            if (sorted.isEmpty()) {
                return buildFallbackUniformSections(safeTotal, safeChunk)
            }

            val result = mutableListOf<BlueprintSection>()
            var cursor = 1
            for (sec in sorted) {
                if (cursor > safeTotal) break
                val effectiveStart = cursor
                val effectiveEnd = sec.endPage.coerceIn(effectiveStart, safeTotal)
                val span = effectiveEnd - effectiveStart + 1
                if (span <= maxAllowedSpan) {
                    result.add(
                        sec.copy(
                            sectionId = result.size + 1,
                            startPage = effectiveStart,
                            endPage = effectiveEnd,
                            mustKeepMoments = filterMomentsForPageRange(
                                moments = sec.mustKeepMoments,
                                startPage = effectiveStart,
                                endPage = effectiveEnd
                            )
                        )
                    )
                } else {
                    // Automatically subdivide oversized sections so every Pass 2 section stays <= 14p (or 16p)
                    // WITHOUT leaking later pages' mustKeepMoments into earlier subdivided sections!
                    val parts = ((span + maxAllowedSpan - 1) / maxAllowedSpan).coerceAtLeast(2)
                    val (pagedMoments, unpagedMoments) = sec.mustKeepMoments.partition {
                        extractReferencedPageRanges(it).isNotEmpty()
                    }
                    var subStart = effectiveStart
                    for (p in 0 until parts) {
                        val remainingPages = effectiveEnd - subStart + 1
                        val remainingParts = parts - p
                        val partLen = ((remainingPages + remainingParts - 1) / remainingParts).coerceAtLeast(1)
                        val subEnd = minOf(effectiveEnd, subStart + partLen - 1)

                        val subPaged = filterMomentsForPageRange(pagedMoments, subStart, subEnd)
                        val subUnpaged = unpagedMoments.filterIndexed { idx, _ ->
                            val assignedPart = ((idx * parts) / unpagedMoments.size.coerceAtLeast(1))
                                .coerceIn(0, parts - 1)
                            assignedPart == p
                        }
                        result.add(
                            sec.copy(
                                sectionId = result.size + 1,
                                startPage = subStart,
                                endPage = subEnd,
                                mustKeepMoments = subPaged + subUnpaged
                            )
                        )
                        subStart = subEnd + 1
                    }
                }
                cursor = effectiveEnd + 1
            }

            // Cover any trailing pages right up to totalPages cleanly with zero gaps
            while (cursor <= safeTotal) {
                val endP = minOf(safeTotal, cursor + safeChunk - 1)
                result.add(
                    BlueprintSection(
                        sectionId = result.size + 1,
                        startPage = cursor,
                        endPage = endP,
                        importanceWeight = if (endP == safeTotal) 5 else 3,
                        tone = if (endP == safeTotal) "climactic and resonant" else "engaging",
                        mustKeepMoments = emptyList()
                    )
                )
                cursor = endP + 1
            }

            return result
        }

        private fun buildFallbackUniformSections(totalPages: Int, chunkSize: Int): List<BlueprintSection> {
            val out = mutableListOf<BlueprintSection>()
            var cursor = 1
            while (cursor <= totalPages) {
                val endP = minOf(totalPages, cursor + chunkSize - 1)
                val isOpening = cursor == 1
                val isClimax = endP == totalPages
                out.add(
                    BlueprintSection(
                        sectionId = out.size + 1,
                        startPage = cursor,
                        endPage = endP,
                        importanceWeight = when {
                            isClimax -> 5
                            isOpening -> 4
                            else -> 3
                        },
                        tone = when {
                            isClimax -> "climactic and resonant"
                            isOpening -> "atmospheric opening"
                            else -> "immersive narrative"
                        },
                        mustKeepMoments = emptyList()
                    )
                )
                cursor = endP + 1
            }
            return out
        }

        private fun extractJsonObject(raw: String): String {
            val trimmed = raw
                .replace(Regex("^```[a-zA-Z]*\\s*"), "")
                .replace(Regex("\\s*```$"), "")
                .trim()
            val start = trimmed.indexOf('{')
            val end = trimmed.lastIndexOf('}')
            return if (start >= 0 && end > start) trimmed.substring(start, end + 1) else trimmed
        }
    }
}
