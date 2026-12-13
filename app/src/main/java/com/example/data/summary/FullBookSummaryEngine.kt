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
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.delay
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import org.json.JSONArray
import org.json.JSONObject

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
            SummaryGenerationPhase.WRITING_SECTIONS,
            SummaryGenerationPhase.PAUSED,
            SummaryGenerationPhase.ERROR_PAUSED -> {
                val secFrac = if (totalSections > 0) completedSectionsCount.toFloat() / totalSections else 0f
                (0.32f + secFrac * 0.66f).coerceIn(0.32f, 0.98f)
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
        _state.value = FullBookSummaryUiState()
    }

    private suspend fun runSummaryPipeline(
        book: BookEntity,
        requestedTargetLanguage: String,
        depth: SummaryDepthPreset,
        summaryKey: String,
        forceRestart: Boolean
    ) {
        try {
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

            // 2. PASS 1 — Language-neutral Book DNA & Weighted Blueprint (reused across all 24 languages!)
            val cachedBp = storage.loadBlueprint(book.id)?.takeIf {
                it.totalPages == actualTotalPages && it.sections.isNotEmpty()
            }
            val blueprint: BookBlueprint = if (cachedBp != null) {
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
                val generatedBp = generateBookBlueprint(book, pagesText)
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

                // 1500ms rate-limit cooldown between sequential API calls
                if (idx > startIndex || cachedBp == null) {
                    delay(API_COOLDOWN_MS)
                }

                val sectionRawText = buildSectionPagesText(
                    pagesText = pagesText,
                    startPageOneBased = secSpec.startPage,
                    endPageOneBased = secSpec.endPage,
                    maxChars = aiRepository.recommendedSectionRawCharLimit()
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
                        // PdfBookSession.extractPageTextLayout automatically runs on-device ML Kit OCR fallback for scanned pages!
                        val layout = session.extractPageTextLayout(i)
                        val text = layout.words.joinToString(" ") { it.rawText }.trim()
                        out.add(text)
                        if ((i + 1) % 3 == 0 || i == total - 1) {
                            _state.update { it.copy(totalBookPages = total, extractProgressPages = i + 1) }
                        }
                    }
                } finally {
                    session.close()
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
        pagesText: List<String>
    ): BookBlueprint {
        val totalPages = pagesText.size
        val sampleText = pagesText.take(6).joinToString(" ").take(1500)
        val detectedSourceLang = LanguageDetector.detect(sampleText).language
            .takeIf { it !in setOf("und", "mixed", "auto") } ?: "en"

        val chunkSize = SummaryLanguageConfig.calculateChunkSizePages(totalPages)
        val combinedEstimateChars = pagesText.sumOf { it.length + 14 }
        val safeSinglePassLimit = minOf(LARGE_CONTEXT_CHAR_LIMIT, aiRepository.recommendedSinglePassCharLimit())
        val canTrySinglePass = aiRepository.isActiveProviderLargeContext() &&
            combinedEstimateChars <= safeSinglePassLimit

        val blueprintSystemPrompt = """
            You are an elite literary structural analyst. Output ONLY a single valid JSON object (no markdown fences, no commentary).
            All blueprint metadata MUST be written in concise English so it can be reused across 24 languages.
        """.trimIndent()

        if (canTrySinglePass) {
            val singlePassMaterial = buildString {
                pagesText.forEachIndexed { i, txt ->
                    val compact = txt.replace(Regex("\\s+"), " ").trim()
                    if (compact.isNotBlank()) {
                        append("[PAGE ").append(i + 1).append("] ").append(compact).append("\n")
                    }
                }
            }
            val singlePassPrompt = buildPass1BlueprintPrompt(
                bookTitle = book.title,
                author = book.author,
                totalPages = totalPages,
                suggestedChunkSize = chunkSize,
                detectedSourceLang = detectedSourceLang,
                bookContent = singlePassMaterial
            )
            try {
                val rawJson = callAiWithBackoff(
                    systemInstruction = blueprintSystemPrompt,
                    prompt = singlePassPrompt,
                    preferDeepStandardModel = true,
                    temperature = 0.25f,
                    maxOutputTokens = 4096
                )
                return parseAndNormalizeBlueprint(
                    rawJson = rawJson,
                    bookId = book.id,
                    bookTitle = book.title,
                    totalPages = totalPages,
                    fallbackSourceLang = detectedSourceLang,
                    fallbackChunkSize = chunkSize
                )
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                if (isAuthOrExhaustedQuotaError(e)) throw e
                Log.w(ENGINE_TAG, "Single-pass Pass 1 scan hit error (${e.javaClass.simpleName}: ${e.message}); falling back to 25-page beat-sheet synthesis")
            }
        }

        // Adaptive chunked Pass 1 mode: extract dense 120-word factual beat sheets per 25-page chunk first,
        // keeping every mobile network payload compact and immune to stream/proxy size timeouts.
        val beatBatchSize = 25
        val totalBatches = (totalPages + beatBatchSize - 1) / beatBatchSize
        val beatCharBudget = aiRepository.recommendedSectionRawCharLimit().coerceIn(14_000, 24_000)
        val beatSheets = mutableListOf<String>()
        for (batchIdx in 0 until totalBatches) {
            currentCoroutineContext().ensureActive()
            val startP = batchIdx * beatBatchSize + 1
            val endP = minOf(totalPages, (batchIdx + 1) * beatBatchSize)
            _state.update {
                it.copy(
                    statusBanner = "ধাপ ১/৩: বইয়ের বিট-শিট বিশ্লেষণ (${batchIdx + 1}/$totalBatches • পৃষ্ঠা $startP–$endP)..."
                )
            }
            val chunkBody = buildSectionPagesText(pagesText, startP, endP, maxChars = beatCharBudget)
            if (chunkBody.isBlank()) {
                beatSheets.add("[PAGES $startP-$endP BEAT SHEET]\n(Blank or visual-only pages)")
                continue
            }
            if (batchIdx > 0) delay(API_COOLDOWN_MS)
            val beat = callAiWithBackoff(
                systemInstruction = "You are a precision literary analyst. Extract dense, strictly factual 120-word English beat sheets preserving character names, emotional turning points, intimacy/romance/conflict/humor moments, clues, and twists with exact page numbers.",
                prompt = """
                    Book: "${book.title}" (Pages $startP to $endP of $totalPages).
                    Summarize the factual events, emotional peaks, key dialogues, clues, and turning points in ~120 concise English words citing exact [PAGE X] numbers:

                    $chunkBody
                """.trimIndent(),
                preferDeepStandardModel = false,
                temperature = 0.2f,
                maxOutputTokens = 650
            )
            beatSheets.add("[PAGES $startP-$endP BEAT SHEET]\n${beat.trim()}")
        }

        _state.update {
            it.copy(statusBanner = "ধাপ ১/৩: সম্পূর্ণ বইয়ের নীলনকশা (Book Blueprint) তৈরি হচ্ছে...")
        }
        val combinedBeats = beatSheets.joinToString("\n\n").take(48_000)
        val blueprintPrompt = buildPass1BlueprintPrompt(
            bookTitle = book.title,
            author = book.author,
            totalPages = totalPages,
            suggestedChunkSize = chunkSize,
            detectedSourceLang = detectedSourceLang,
            bookContent = combinedBeats
        )

        val rawJson = callAiWithBackoff(
            systemInstruction = blueprintSystemPrompt,
            prompt = blueprintPrompt,
            preferDeepStandardModel = true,
            temperature = 0.25f,
            maxOutputTokens = 4096
        )

        return parseAndNormalizeBlueprint(
            rawJson = rawJson,
            bookId = book.id,
            bookTitle = book.title,
            totalPages = totalPages,
            fallbackSourceLang = detectedSourceLang,
            fallbackChunkSize = chunkSize
        )
    }

    private suspend fun callAiWithBackoff(
        systemInstruction: String,
        prompt: String,
        preferDeepStandardModel: Boolean,
        temperature: Float,
        maxOutputTokens: Int
    ): String {
        var lastError: Exception? = null
        val maxRetries = RETRY_DELAYS_MS.size
        for (attempt in 0..maxRetries) {
            currentCoroutineContext().ensureActive()
            try {
                val res = aiRepository.generateFullBookSummaryCall(
                    systemInstruction = systemInstruction,
                    prompt = prompt,
                    preferDeepStandardModel = preferDeepStandardModel,
                    temperature = temperature,
                    maxOutputTokens = maxOutputTokens
                )
                _state.update { it.copy(retryBanner = null) }
                if (res.isBlank()) throw IllegalStateException("Empty AI response received.")
                return res
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                lastError = e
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
        private const val API_COOLDOWN_MS = 1_500L
        private const val LARGE_CONTEXT_CHAR_LIMIT = 460_000
        internal val RETRY_DELAYS_MS = longArrayOf(2_000L, 4_000L, 8_000L, 16_000L)

        internal fun buildSectionPagesText(
            pagesText: List<String>,
            startPageOneBased: Int,
            endPageOneBased: Int,
            maxChars: Int = 36_000
        ): String {
            if (pagesText.isEmpty()) return ""
            val startIdx = (startPageOneBased - 1).coerceIn(0, pagesText.lastIndex)
            val endIdx = (endPageOneBased - 1).coerceIn(startIdx, pagesText.lastIndex)
            val sb = StringBuilder()
            for (i in startIdx..endIdx) {
                val txt = pagesText[i].replace(Regex("\\s+"), " ").trim()
                if (txt.isBlank()) continue
                val line = "[PAGE ${i + 1}] $txt\n"
                if (sb.length + line.length > maxChars) {
                    val remaining = (maxChars - sb.length).coerceAtLeast(0)
                    if (remaining > 60) sb.append(line.take(remaining))
                    break
                }
                sb.append(line)
            }
            return sb.toString().trim()
        }

        internal fun findAntiSpoilerCluesForSection(
            twists: List<MajorTwistClue>,
            startPage: Int,
            endPage: Int
        ): List<MajorTwistClue> {
            return twists.filter { twist ->
                twist.clueToPreserve.isNotBlank() &&
                    twist.cluePages.any { page -> page in startPage..endPage }
            }
        }

        internal fun genreStyleDirective(genre: BookPrimaryGenre): String = when (genre) {
            BookPrimaryGenre.ROMANCE -> """
                GENRE STYLE (ROMANCE):
                Write tender, atmospheric, emotionally immersive narrative prose. Faithfully preserve slow-burn tension, stolen glances, emotional and physical intimacy (tastefully and faithfully without stripping away emotional weight), vulnerability, longing, heartbreak, and reunions.
            """.trimIndent()
            BookPrimaryGenre.LITERARY_DRAMA -> """
                GENRE STYLE (LITERARY DRAMA):
                Write cinematic, deeply human literary prose. Preserve psychological depth, betrayal, grief, quiet resilience, warm humor/comic relief for contrast, iconic dialogues, and layered character arcs.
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
            bookContent: String
        ): String = """
            Analyze this entire book and produce a single Language-Neutral BookBlueprint JSON in English.
            Book Title: "$bookTitle"
            Author: "$author"
            Total Pages: $totalPages
            Suggested Section Span: ~$suggestedChunkSize pages per section (align with natural chapter/scene shifts; cover page 1 to $totalPages with ZERO gaps and ZERO overlaps).
            Hint Detected Source Language: $detectedSourceLang

            Return ONLY valid JSON with this exact structure:
            {
              "sourceLanguage": "ISO-639-1 code e.g. en, bn, fr, ja, ar",
              "bookDNA": {
                "primaryGenre": "one of: romance | literary_drama | thriller_mystery | fantasy_scifi | biography_memoir | non_fiction",
                "emotionalPalette": ["4 to 6 vivid emotional/thematic threads e.g. slow-burn love, betrayal, heartbreak, warm humor, resilience"],
                "narrativeVoice": "short description of POV and tone",
                "pacingStyle": "short description of pacing rhythm"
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
                  "endPage": 20,
                  "importanceWeight": 4,
                  "tone": "atmospheric and tender",
                  "mustKeepMoments": ["specific pivotal scenes, dialogues, emotional/intimate/humorous beats or key case studies to zoom in on"]
                }
              ]
            }

            Rules for importanceWeight (1 to 5):
            - 5 = Climax, major plot twist, deep romance/intimacy peak, shattering betrayal, grief, or book-defining thesis breakthrough.
            - 4 = Strong turning point, key confrontation, memorable dialogue, or core case study.
            - 3 = Standard plot/idea progression.
            - 1-2 = Slow transition, filler exposition, or repetitive background.

            BOOK CONTENT:
            $bookContent
        """.trimIndent()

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
            return """
                You are BoiPoka Studio's master literary storyteller writing an unforgettable, full-book abridged edition in $langLabel.
                ${genreStyleDirective(genre)}

                NATIVE LITERARY TRANSCREATION:
                $culturalRule

                ZOOM-IN / ZOOM-OUT RULE:
                - ZOOM OUT: Rapidly condense repetitive daily routines, filler exposition, or long technical/political digressions.
                - ZOOM IN: Slow down and render vividly every single must-keep moment—love, intimacy, humor, betrayal, tragedy, iconic dialogues, and pivotal twists. NEVER flatten fiction into dry textbook bullet points.

                STRICT ANTI-SPOILER GUARD:
                - NEVER hint at, foreshadow overtly, explain, or spoil any future plot twists or outcomes from later pages.
                - If an anti-spoiler clue is provided for this section, weave the raw detail naturally into the scene WITHOUT explaining its future significance.

                LENGTH RULE:
                - $unitInstruction

                OUTPUT FORMAT (STRICT XML — NO EXTRA TEXT OUTSIDE THESE 3 TAGS):
                <title>Evocative chapter/section title in $langLabel</title>
                <story>Rich, immersive narrative prose in $langLabel with clear paragraph breaks (no markdown asterisks or hashes)</story>
                <memory>Concise 120-word internal continuity tracker IN ENGLISH recording active characters, emotional/relationship shifts, unresolved threads, and the exact scene moment where this section ends</memory>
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
            sectionRawText: String
        ): String {
            val langLabel = LanguageRegistry.displayName(targetLanguage, includeNative = true)
            val unitLabel = if (profile.unitType == SummaryUnitType.CHARACTERS) "characters" else "words"
            val memoryBlock = if (rollingMemory.isBlank()) {
                "This is the OPENING section of the book. Establish setting, voice, and characters organically."
            } else {
                "CONTINUITY MEMORY FROM PREVIOUS SECTION (continue seamlessly without re-introducing already-known backstory):\n$rollingMemory"
            }
            val mustKeepBlock = if (section.mustKeepMoments.isEmpty()) {
                "- Capture all key emotional, relational, humorous, and plot beats faithfully."
            } else {
                section.mustKeepMoments.joinToString("\n") { "- $it" }
            }
            val clueBlock = if (activeClues.isEmpty()) {
                "None for this section. Do NOT spoil any future events."
            } else {
                activeClues.joinToString("\n") { clue ->
                    "- Plant this detail naturally WITHOUT explaining or hinting at its future reveal: ${clue.clueToPreserve}"
                }
            }

            return """
                Book: "$bookTitle" by $author
                Section $sectionNumber of $totalSections (Original Pages ${section.startPage}–${section.endPage} of ${blueprint.totalPages})
                Target Language: $langLabel
                Target Length: ~$targetUnits $unitLabel (importanceWeight=${section.importanceWeight}/5)
                Emotional Palette: ${blueprint.bookDna.emotionalPalette.joinToString(", ").ifBlank { "nuanced human drama" }}
                Section Tone: ${section.tone}
                Narrative Voice: ${blueprint.bookDna.narrativeVoice.ifBlank { "engaging third-person literary" }}

                $memoryBlock

                MUST-KEEP MOMENTS (ZOOM IN):
                $mustKeepBlock

                ANTI-SPOILER CLUES TO PRESERVE NATURALLY (DO NOT EXPLAIN OR SPOIL):
                $clueBlock

                SOURCE PAGES (${section.startPage}–${section.endPage}):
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

        /**
         * Parses Pass 1 JSON into a validated [BookBlueprint] whose sections strictly cover
         * `1..totalPages` contiguously with ZERO gaps and ZERO overlaps.
         */
        internal fun parseAndNormalizeBlueprint(
            rawJson: String,
            bookId: String,
            bookTitle: String,
            totalPages: Int,
            fallbackSourceLang: String,
            fallbackChunkSize: Int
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
                    .take(8)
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
                sections = normalizedSections
            )
        }

        internal fun normalizeContiguousSections(
            rawSections: List<BlueprintSection>,
            totalPages: Int,
            fallbackChunkSize: Int
        ): List<BlueprintSection> {
            val safeTotal = totalPages.coerceAtLeast(1)
            val safeChunk = fallbackChunkSize.coerceIn(6, 25)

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
                result.add(
                    sec.copy(
                        sectionId = result.size + 1,
                        startPage = effectiveStart,
                        endPage = effectiveEnd
                    )
                )
                cursor = effectiveEnd + 1
            }

            // Cover any trailing pages cleanly with zero gaps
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
