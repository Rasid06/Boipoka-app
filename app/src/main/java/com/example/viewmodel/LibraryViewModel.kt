package com.example.viewmodel

import android.content.Context
import android.graphics.Bitmap
import android.net.Uri
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.example.data.ai.AiPerfMetrics
import com.example.data.ai.AiProviderMode
import com.example.data.ai.BANGLA_VOICE_PERSONAS
import com.example.data.ai.BoiPokaAiRepository
import com.example.data.ai.ByokConfig
import com.example.data.ai.ByokRestClient
import com.example.data.ai.ByokTestResult
import com.example.data.ai.SuggestedWord
import com.example.data.audio.BanglaTtsManager
import com.example.data.audio.TtsPlaybackState
import com.example.ui.screens.BookScanUiState
import com.example.widget.BoiPokaHomeWidgetProvider
import com.example.data.cloud.CloudSyncRepository
import com.example.data.cloud.SyncSummary
import com.example.data.language.OfflineDictionary
import com.example.data.language.OfflineModelPackState
import com.example.data.language.OnDeviceMlKitTranslator
import com.example.data.local.BookChatDao
import com.example.data.local.BookDao
import com.example.data.local.BookEntity
import com.example.data.local.GlossaryDao
import com.example.data.local.LocalBackupManager
import com.example.data.local.PageAiCacheDao
import com.example.data.local.ReadingSessionDao
import com.example.data.local.ReadingSessionEntity
import com.example.data.local.UserPreferencesRepository
import com.example.data.local.UserStudyPreferences
import com.example.data.local.WordDao
import com.example.data.local.WordEntryEntity
import com.example.data.pdf.PdfManager
import com.example.data.pdf.StorageBreakdown
import com.google.firebase.Firebase
import com.google.firebase.auth.auth
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.flowOf
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.launch
import java.util.Calendar
import java.util.UUID

sealed interface SyncUiState {
    data object Idle : SyncUiState
    data object Syncing : SyncUiState
    data class Success(val summary: SyncSummary) : SyncUiState
    data class Error(val message: String) : SyncUiState
}

sealed interface QuickTranslateUiState {
    data object Idle : QuickTranslateUiState
    data class Loading(val query: String) : QuickTranslateUiState
    data class Success(
        val query: String,
        val banglaTranslation: String,
        val partOfSpeech: String,
        val literaryNote: String,
        val engineLabel: String,
        val saved: Boolean = false
    ) : QuickTranslateUiState
    data class Error(val query: String, val message: String) : QuickTranslateUiState
}

data class LibraryDashboardState(
    val books: List<BookEntity> = emptyList(),
    val totalWords: Int = 0,
    val dueFlashcards: Int = 0,
    val pendingSyncCount: Int = 0,
    val cachedPagesCount: Int = 0,
    val cachedSnippetsCount: Int = 0,
    val glossaryCount: Int = 0,
    val aiPerf: AiPerfMetrics = AiPerfMetrics(),
    val lastPdfRenderMs: Long = 0L,
    val recentReadingSessions: List<ReadingSessionEntity> = emptyList(),
    val totalReadingSeconds: Int = 0,
    val totalPagesRead: Int = 0,
    val storageBreakdown: StorageBreakdown = StorageBreakdown(),
    val wordOfTheDay: WordEntryEntity? = null,
    val preferences: UserStudyPreferences = UserStudyPreferences()
)

class LibraryViewModel(
    private val bookDao: BookDao,
    private val wordDao: WordDao,
    private val pageAiCacheDao: PageAiCacheDao,
    private val glossaryDao: GlossaryDao,
    private val pdfManager: PdfManager,
    private val aiRepository: BoiPokaAiRepository,
    private val ttsManager: BanglaTtsManager,
    private val preferencesRepository: UserPreferencesRepository,
    private val cloudSyncRepository: CloudSyncRepository,
    private val readingSessionDao: ReadingSessionDao? = null,
    private val onDeviceTranslator: OnDeviceMlKitTranslator? = null,
    private val bookChatDao: BookChatDao? = null,
    private val storyRecapDao: com.example.data.local.StoryRecapDao? = null
) : ViewModel() {

    val ttsState: StateFlow<TtsPlaybackState> = ttsManager.state
    val offlineModelState: StateFlow<OfflineModelPackState> =
        onDeviceTranslator?.state ?: MutableStateFlow(OfflineModelPackState()).asStateFlow()

    val byokConfig: StateFlow<ByokConfig> =
        aiRepository.byokStore?.config ?: MutableStateFlow(ByokConfig()).asStateFlow()

    private val _byokTesting = MutableStateFlow(false)
    val byokTesting: StateFlow<Boolean> = _byokTesting.asStateFlow()

    private val _byokTestResult = MutableStateFlow<ByokTestResult?>(null)
    val byokTestResult: StateFlow<ByokTestResult?> = _byokTestResult.asStateFlow()

    private val _byokLiveGeminiModels = MutableStateFlow<List<com.example.data.ai.ByokModelPreset>>(emptyList())
    val byokLiveGeminiModels: StateFlow<List<com.example.data.ai.ByokModelPreset>> = _byokLiveGeminiModels.asStateFlow()

    private val _byokLiveOpenRouterModels = MutableStateFlow<List<com.example.data.ai.ByokModelPreset>>(emptyList())
    val byokLiveOpenRouterModels: StateFlow<List<com.example.data.ai.ByokModelPreset>> = _byokLiveOpenRouterModels.asStateFlow()

    private val _byokFetchingModels = MutableStateFlow(false)
    val byokFetchingModels: StateFlow<Boolean> = _byokFetchingModels.asStateFlow()

    private val _byokModelsStatusMessage = MutableStateFlow<String?>(null)
    val byokModelsStatusMessage: StateFlow<String?> = _byokModelsStatusMessage.asStateFlow()

    private val _storageBreakdown = MutableStateFlow(StorageBreakdown())

    private val readingStatsFlow = combine(
        readingSessionDao?.observeRecentSessions(30) ?: flowOf(emptyList()),
        readingSessionDao?.observeTotalReadingSeconds() ?: flowOf(0),
        readingSessionDao?.observeTotalPagesRead() ?: flowOf(0),
        _storageBreakdown
    ) { sessions, totalSec, totalPages, storage ->
        ReadingAnalyticsTelemetry(sessions, totalSec, totalPages, storage)
    }

    private val storageStatsFlow = combine(
        pageAiCacheDao.observeTotalCacheCount(),
        aiRepository.observeCachedSnippetCount(),
        glossaryDao.observeGlossaryCount(),
        aiRepository.perfMetrics,
        pdfManager.lastRenderMs
    ) { cacheCount, snippetCacheCount, glossCount, perf, renderMs ->
        StorageTelemetry(cacheCount, snippetCacheCount, glossCount, perf, renderMs)
    }

    val dashboardState: StateFlow<LibraryDashboardState> = combine(
        bookDao.observeAllBooks(),
        wordDao.observeAllWords(),
        preferencesRepository.preferences,
        storageStatsFlow,
        readingStatsFlow
    ) { books, words, prefs, stats, readingStats ->
        val now = System.currentTimeMillis()
        val due = words.count { it.nextReviewAtMillis <= now }
        val pending = books.count { it.pendingSync } + words.count { it.pendingSync }
        val dayOfYear = Calendar.getInstance().get(Calendar.DAY_OF_YEAR)
        val wotd = if (words.isNotEmpty()) {
            words[BoiPokaHomeWidgetProvider.pickWordOfTheDayIndex(words.size, dayOfYear)]
        } else {
            null
        }
        LibraryDashboardState(
            books = books,
            totalWords = words.size,
            dueFlashcards = due,
            pendingSyncCount = pending,
            cachedPagesCount = stats.cacheCount,
            cachedSnippetsCount = stats.snippetCacheCount,
            glossaryCount = stats.glossaryCount,
            aiPerf = stats.perf,
            lastPdfRenderMs = stats.renderMs,
            recentReadingSessions = readingStats.recentSessions,
            totalReadingSeconds = readingStats.totalReadingSeconds,
            totalPagesRead = readingStats.totalPagesRead,
            storageBreakdown = readingStats.storageBreakdown,
            wordOfTheDay = wotd,
            preferences = prefs
        )
    }.stateIn(
        scope = viewModelScope,
        started = SharingStarted.WhileSubscribed(5000L),
        initialValue = LibraryDashboardState()
    )

    private data class StorageTelemetry(
        val cacheCount: Int,
        val snippetCacheCount: Int,
        val glossaryCount: Int,
        val perf: AiPerfMetrics,
        val renderMs: Long
    )

    private data class ReadingAnalyticsTelemetry(
        val recentSessions: List<ReadingSessionEntity>,
        val totalReadingSeconds: Int,
        val totalPagesRead: Int,
        val storageBreakdown: StorageBreakdown
    )

    private val _syncState = MutableStateFlow<SyncUiState>(SyncUiState.Idle)
    val syncState: StateFlow<SyncUiState> = _syncState.asStateFlow()

    private val _importingPdf = MutableStateFlow(false)
    val importingPdf: StateFlow<Boolean> = _importingPdf.asStateFlow()

    private val _statusMessage = MutableStateFlow<String?>(null)
    val statusMessage: StateFlow<String?> = _statusMessage.asStateFlow()

    private val _quickTranslateState = MutableStateFlow<QuickTranslateUiState>(QuickTranslateUiState.Idle)
    val quickTranslateState: StateFlow<QuickTranslateUiState> = _quickTranslateState.asStateFlow()

    private val _bookScanState = MutableStateFlow<BookScanUiState>(BookScanUiState.Idle)
    val bookScanState: StateFlow<BookScanUiState> = _bookScanState.asStateFlow()

    private val _scannedPreviewBitmap = MutableStateFlow<Bitmap?>(null)
    val scannedPreviewBitmap: StateFlow<Bitmap?> = _scannedPreviewBitmap.asStateFlow()

    private var quickTranslateJob: Job? = null
    private var bookScanJob: Job? = null
    private var autoSyncJob: Job? = null

    init {
        viewModelScope.launch {
            pdfManager.ensureStarterBookIfEmpty(bookDao, wordDao)
            pdfManager.ensureBundledLibraryBooks(bookDao)
            pdfManager.ensureBookCoverThumbnails(bookDao)
            refreshStorageStats()
            onDeviceTranslator?.refreshDownloadedModels()
        }
        // Debounced automatic background cloud sync when user is signed in and has pending edits
        viewModelScope.launch {
            dashboardState.collect { state ->
                if (state.pendingSyncCount > 0 && com.example.data.cloud.safeCurrentFirebaseUser() != null && _syncState.value !is SyncUiState.Syncing) {
                    autoSyncJob?.cancel()
                    autoSyncJob = viewModelScope.launch {
                        delay(6_000L)
                        if (com.example.data.cloud.safeCurrentFirebaseUser() != null &&
                            dashboardState.value.pendingSyncCount > 0 &&
                            _syncState.value !is SyncUiState.Syncing
                        ) {
                            syncWithCloud(silent = true)
                        }
                    }
                }
            }
        }
    }

    fun refreshOfflineTranslationPacks() {
        viewModelScope.launch {
            onDeviceTranslator?.refreshDownloadedModels()
        }
    }

    fun downloadOfflineLanguagePack(languageCode: String) {
        val translator = onDeviceTranslator ?: return
        viewModelScope.launch {
            val res = translator.downloadLanguagePack(languageCode, requireWifi = false)
            _statusMessage.value = res.fold(
                onSuccess = { "অফলাইন অনুবাদ প্যাক ডাউনলোড সম্পন্ন! এখন নেট ছাড়াই অনুবাদ হবে।" },
                onFailure = { it.localizedMessage ?: "অফলাইন প্যাক ডাউনলোড করা যায়নি। ইন্টারনেট চেক করুন।" }
            )
            refreshStorageStats()
        }
    }

    fun deleteOfflineLanguagePack(languageCode: String) {
        val translator = onDeviceTranslator ?: return
        viewModelScope.launch {
            val res = translator.deleteLanguagePack(languageCode)
            _statusMessage.value = res.fold(
                onSuccess = { "অফলাইন অনুবাদ প্যাক মুছে ফেলা হয়েছে।" },
                onFailure = { it.localizedMessage ?: "প্যাক মুছতে সমস্যা হয়েছে।" }
            )
            refreshStorageStats()
        }
    }

    fun refreshStorageStats() {
        viewModelScope.launch {
            val ttsBytes = ttsManager.getDiskAudioCacheBytes()
            _storageBreakdown.value = pdfManager.computeStorageBreakdown(ttsBytes)
        }
    }

    fun quickTranslate(rawQuery: String) {
        val cleaned = rawQuery.trim()
        if (cleaned.isBlank()) {
            _quickTranslateState.value = QuickTranslateUiState.Idle
            return
        }
        quickTranslateJob?.cancel()
        quickTranslateJob = viewModelScope.launch {
            _quickTranslateState.value = QuickTranslateUiState.Loading(cleaned)
            val prefs = dashboardState.value.preferences
            val targetLang = prefs.targetLanguage.ifBlank { "bn" }

            // 1. Check genuine 0ms local Offline Dictionary first in Instant/Basic mode
            if (prefs.translationMode == "basic") {
                val offline = OfflineDictionary.lookup(cleaned, "auto", targetLang)
                if (offline != null) {
                    aiRepository.recordCacheHit()
                    _quickTranslateState.value = QuickTranslateUiState.Success(
                        query = cleaned,
                        banglaTranslation = offline.translation,
                        partOfSpeech = offline.partOfSpeech,
                        literaryNote = offline.definition,
                        engineLabel = "Offline Dictionary"
                    )
                    return@launch
                }

                // Check user's saved offline Wordbook in Room
                val savedEntry = wordDao.findByWordAndTarget(cleaned, targetLang)
                if (savedEntry != null) {
                    aiRepository.recordCacheHit()
                    _quickTranslateState.value = QuickTranslateUiState.Success(
                        query = cleaned,
                        banglaTranslation = savedEntry.banglaMeaning,
                        partOfSpeech = savedEntry.partOfSpeech,
                        literaryNote = savedEntry.literaryNote,
                        engineLabel = "Saved Wordbook (Offline)",
                        saved = true
                    )
                    return@launch
                }

                // Check Google ML Kit On-Device neural pack (handles full sentences & paragraphs 100% offline!)
                val mlKitOffline = onDeviceTranslator?.translateIfDownloaded(
                    text = cleaned,
                    sourceLanguage = "auto",
                    targetLanguage = targetLang
                )
                if (mlKitOffline != null) {
                    aiRepository.recordCacheHit()
                    _quickTranslateState.value = QuickTranslateUiState.Success(
                        query = cleaned,
                        banglaTranslation = mlKitOffline.translatedText,
                        partOfSpeech = if (cleaned.contains(' ')) "passage" else "term",
                        literaryNote = "Translated 100% offline via Google ML Kit on-device neural pack (${mlKitOffline.latencyMs}ms).",
                        engineLabel = "ML Kit On-Device (Offline)"
                    )
                    return@launch
                }
            }

            // 2. Online Firebase AI Logic translation (Gemini 4 Hydrogen in Book-AI, or fast Lite in Basic mode)
            val effectiveSpeed = if (prefs.translationMode == "basic") "fast" else prefs.aiSpeed
            val aiRes = aiRepository.lookupWordOrPassage(
                queryText = cleaned,
                contextSentence = "",
                bookTitle = "BoiPoka Quick Studio",
                sourceLanguage = "auto",
                targetLanguage = targetLang,
                profile = prefs.translationProfile,
                aiSpeed = effectiveSpeed
            )
            aiRes.fold(
                onSuccess = { res ->
                    if (res.latencyMs > 2L) {
                        preferencesRepository.recordAiCallToday()
                    }
                    _quickTranslateState.value = QuickTranslateUiState.Success(
                        query = cleaned,
                        banglaTranslation = res.translatedText,
                        partOfSpeech = res.partOfSpeech,
                        literaryNote = res.literaryNote,
                        engineLabel = if (prefs.translationMode == "basic") "Fast AI (Online)" else "Book-Grade AI"
                    )
                },
                onFailure = {
                    // Hybrid automatic offline fallback: ML Kit On-Device -> Offline Dictionary -> Saved Wordbook
                    val mlKitFallback = onDeviceTranslator?.translateIfDownloaded(
                        text = cleaned,
                        sourceLanguage = "auto",
                        targetLanguage = targetLang
                    )
                    if (mlKitFallback != null) {
                        aiRepository.recordCacheHit()
                        _quickTranslateState.value = QuickTranslateUiState.Success(
                            query = cleaned,
                            banglaTranslation = mlKitFallback.translatedText,
                            partOfSpeech = if (cleaned.contains(' ')) "passage" else "term",
                            literaryNote = "Online AI unreachable — translated offline via Google ML Kit on-device pack (${mlKitFallback.latencyMs}ms).",
                            engineLabel = "ML Kit On-Device (Offline)"
                        )
                        return@launch
                    }
                    val offline = OfflineDictionary.lookup(cleaned, "auto", targetLang)
                    if (offline != null) {
                        aiRepository.recordCacheHit()
                        _quickTranslateState.value = QuickTranslateUiState.Success(
                            query = cleaned,
                            banglaTranslation = offline.translation,
                            partOfSpeech = offline.partOfSpeech,
                            literaryNote = offline.definition,
                            engineLabel = "Offline Dictionary"
                        )
                        return@launch
                    }
                    val savedEntry = wordDao.findByWordAndTarget(cleaned, targetLang)
                    if (savedEntry != null) {
                        aiRepository.recordCacheHit()
                        _quickTranslateState.value = QuickTranslateUiState.Success(
                            query = cleaned,
                            banglaTranslation = savedEntry.banglaMeaning,
                            partOfSpeech = savedEntry.partOfSpeech,
                            literaryNote = savedEntry.literaryNote,
                            engineLabel = "Saved Wordbook (Offline)",
                            saved = true
                        )
                        return@launch
                    }
                    _quickTranslateState.value = QuickTranslateUiState.Error(
                        query = cleaned,
                        message = "${OfflineDictionary.INTERNET_REQUIRED_MESSAGE} (অথবা Settings → AI & Translation থেকে ৩০ MB অফলাইন প্যাক ডাউনলোড করুন।)"
                    )
                }
            )
        }
    }

    fun clearQuickTranslate() {
        quickTranslateJob?.cancel()
        _quickTranslateState.value = QuickTranslateUiState.Idle
    }

    fun saveQuickTranslationToWordbook() {
        val current = _quickTranslateState.value as? QuickTranslateUiState.Success ?: return
        if (current.saved) return
        val targetLang = dashboardState.value.preferences.targetLanguage.ifBlank { "bn" }
        viewModelScope.launch {
            val now = System.currentTimeMillis()
            val duplicate = wordDao.findByWordAndTarget(current.query, targetLang)
            val entry = if (duplicate != null) {
                duplicate.copy(
                    banglaMeaning = current.banglaTranslation.take(500),
                    literaryNote = current.literaryNote.ifBlank { duplicate.literaryNote },
                    updatedAtMillis = now,
                    pendingSync = true
                )
            } else {
                WordEntryEntity(
                    id = "word_${UUID.randomUUID().toString().replace("-", "").take(16)}",
                    word = current.query.take(120),
                    partOfSpeech = current.partOfSpeech.ifBlank { "phrase" },
                    banglaMeaning = current.banglaTranslation.take(500),
                    literaryNote = current.literaryNote,
                    contextSentence = current.query.take(500),
                    bookTitle = "Quick Studio",
                    sourceLanguage = "auto",
                    targetLanguage = targetLang,
                    updatedAtMillis = now,
                    nextReviewAtMillis = now,
                    pendingSync = true
                )
            }
            wordDao.upsertWord(entry)
            _quickTranslateState.value = current.copy(saved = true)
            _statusMessage.value = "Saved \"${current.query.take(28)}\" to Wordbook"
        }
    }

    fun scanPrintedBookPhoto(photoBitmap: Bitmap) {
        bookScanJob?.cancel()
        _scannedPreviewBitmap.value = photoBitmap
        bookScanJob = viewModelScope.launch {
            _bookScanState.value = BookScanUiState.Scanning
            val prefs = dashboardState.value.preferences
            val targetLang = prefs.targetLanguage.ifBlank { "bn" }
            val tone = prefs.preferredTone.ifBlank { "literary" }
            val result = aiRepository.scanPrintedPageBitmap(
                photoBitmap = photoBitmap,
                targetLanguage = targetLang,
                tone = tone
            )
            result.fold(
                onSuccess = { scanResult ->
                    preferencesRepository.recordAiCallToday()
                    _bookScanState.value = BookScanUiState.Success(scanResult)
                },
                onFailure = { err ->
                    _bookScanState.value = BookScanUiState.Error(
                        err.localizedMessage ?: "ছবিটি স্ক্যান করা যায়নি। স্পষ্ট আলোতে আবার চেষ্টা করুন।"
                    )
                }
            )
        }
    }

    fun saveScannedWordToWordbook(suggested: SuggestedWord) {
        val cleanWord = suggested.word.trim()
        if (cleanWord.isBlank()) return
        val targetLang = dashboardState.value.preferences.targetLanguage.ifBlank { "bn" }
        viewModelScope.launch {
            val now = System.currentTimeMillis()
            val duplicate = wordDao.findByWordAndTarget(cleanWord, targetLang)
            val entry = if (duplicate != null) {
                duplicate.copy(
                    banglaMeaning = suggested.banglaMeaning.ifBlank { duplicate.banglaMeaning }.take(500),
                    literaryNote = suggested.literaryNote.ifBlank { duplicate.literaryNote },
                    updatedAtMillis = now,
                    pendingSync = true
                )
            } else {
                WordEntryEntity(
                    id = "word_${UUID.randomUUID().toString().replace("-", "").take(16)}",
                    word = cleanWord.take(120),
                    partOfSpeech = suggested.partOfSpeech.ifBlank { "word" },
                    banglaMeaning = suggested.banglaMeaning.take(500),
                    literaryNote = suggested.literaryNote,
                    contextSentence = suggested.contextSentence.take(500),
                    pronunciation = suggested.pronunciation,
                    bookTitle = "Printed Book Scan",
                    sourceLanguage = "auto",
                    targetLanguage = targetLang,
                    updatedAtMillis = now,
                    nextReviewAtMillis = now,
                    pendingSync = true
                )
            }
            wordDao.upsertWord(entry)
            _statusMessage.value = "Wordbook-এ সেভ হয়েছে: $cleanWord"
        }
    }

    fun clearBookScan() {
        bookScanJob?.cancel()
        _bookScanState.value = BookScanUiState.Idle
        _scannedPreviewBitmap.value = null
    }

    fun speakHumanBangla(text: String, tag: String) {
        ttsManager.speakBangla(text, tag)
    }

    fun speakSummaryReadAlong(sections: List<String>, startIndex: Int, langTag: String) {
        val cleaned = sections.map { it.trim() }.filter { it.isNotBlank() }
        if (cleaned.isEmpty()) return
        ttsManager.startReadAlong(
            sentences = cleaned,
            startIndex = startIndex.coerceIn(0, cleaned.lastIndex),
            langTag = langTag,
            tag = "full_summary_tts"
        )
    }

    fun previewVoicePersona(personaId: String) {
        val persona = BANGLA_VOICE_PERSONAS.firstOrNull { it.id == personaId } ?: BANGLA_VOICE_PERSONAS.first()
        val mode = dashboardState.value.preferences.banglaVoiceMode
        viewModelScope.launch {
            preferencesRepository.setBanglaVoicePersona(persona.id)
        }
        ttsManager.configureVoice(mode, persona.id)
        ttsManager.speakBangla(persona.sampleBangla, "voice_preview_${persona.id}")
    }

    fun stopAudio() {
        ttsManager.stop()
    }

    fun clearTtsError() {
        ttsManager.clearError()
    }

    fun importPdf(uri: Uri, onImported: (String) -> Unit = {}) {
        viewModelScope.launch {
            _importingPdf.value = true
            val result = pdfManager.importPdfFromUri(uri)
            result.fold(
                onSuccess = { book ->
                    val existing = bookDao.getBookById(book.id)
                    val merged = if (existing != null) {
                        existing.copy(
                            title = book.title,
                            localFilePath = book.localFilePath,
                            coverThumbnailPath = book.coverThumbnailPath.ifBlank { existing.coverThumbnailPath },
                            totalPages = book.totalPages,
                            lastOpenedAtMillis = System.currentTimeMillis(),
                            updatedAtMillis = System.currentTimeMillis(),
                            pendingSync = true
                        )
                    } else {
                        book
                    }
                    bookDao.upsertBook(merged)
                    _statusMessage.value = if (existing != null) {
                        "Re-opened \"${merged.title}\" with existing bookmarks & cache"
                    } else {
                        "Imported \"${merged.title}\" (${merged.totalPages} pages)"
                    }
                    refreshStorageStats()
                    onImported(merged.id)
                },
                onFailure = { error ->
                    _statusMessage.value = error.localizedMessage ?: "Failed to import PDF."
                }
            )
            _importingPdf.value = false
        }
    }

    fun importPastedText(title: String, rawText: String, onImported: (String) -> Unit = {}) {
        viewModelScope.launch {
            _importingPdf.value = true
            val result = pdfManager.importPastedTextAsBook(title = title, rawText = rawText)
            result.fold(
                onSuccess = { book ->
                    bookDao.upsertBook(book)
                    _statusMessage.value = "ইমপোর্ট হয়েছে: \"${book.title}\" (${book.totalPages} পাতা)"
                    refreshStorageStats()
                    onImported(book.id)
                },
                onFailure = { error ->
                    _statusMessage.value = error.localizedMessage ?: "টেক্সট ইমপোর্ট করা যায়নি।"
                }
            )
            _importingPdf.value = false
        }
    }

    fun importWebArticleUrl(url: String, onImported: (String) -> Unit = {}) {
        viewModelScope.launch {
            _importingPdf.value = true
            val result = pdfManager.importWebUrlAsBook(url)
            result.fold(
                onSuccess = { book ->
                    bookDao.upsertBook(book)
                    _statusMessage.value = "আর্টিকেল সেভ হয়েছে: \"${book.title}\" (${book.totalPages} পাতা)"
                    refreshStorageStats()
                    onImported(book.id)
                },
                onFailure = { error ->
                    _statusMessage.value = error.localizedMessage ?: "ওয়েব আর্টিকেল ইমপোর্ট করা যায়নি।"
                }
            )
            _importingPdf.value = false
        }
    }

    fun saveBatchScannedBook(title: String, pages: List<Bitmap>, onCreated: (String) -> Unit = {}) {
        if (pages.isEmpty()) return
        viewModelScope.launch {
            _importingPdf.value = true
            val result = pdfManager.createPdfBookFromScannedBitmaps(title = title, pages = pages)
            result.fold(
                onSuccess = { book ->
                    bookDao.upsertBook(book)
                    _statusMessage.value = "স্ক্যান বই তৈরি হয়েছে: \"${book.title}\" (${book.totalPages} পাতা)"
                    refreshStorageStats()
                    onCreated(book.id)
                },
                onFailure = { error ->
                    _statusMessage.value = error.localizedMessage ?: "স্ক্যান পিডিএফ তৈরি করা যায়নি।"
                }
            )
            _importingPdf.value = false
        }
    }

    fun exportLocalBackup(context: Context, uri: Uri) {
        viewModelScope.launch {
            val res = LocalBackupManager.exportBackupToUri(
                context = context,
                uri = uri,
                bookDao = bookDao,
                wordDao = wordDao,
                glossaryDao = glossaryDao,
                readingSessionDao = readingSessionDao,
                bookChatDao = bookChatDao
            )
            _statusMessage.value = res.fold(
                onSuccess = { s ->
                    "ব্যাকআপ সফল: ${s.booksCount} বই, ${s.wordsCount} শব্দ, ${s.glossaryCount} গ্লসারি সেভ হয়েছে।"
                },
                onFailure = { err ->
                    err.localizedMessage ?: "লোকাল ব্যাকআপ তৈরি করা যায়নি।"
                }
            )
        }
    }

    fun restoreLocalBackup(context: Context, uri: Uri) {
        viewModelScope.launch {
            val res = LocalBackupManager.restoreBackupFromUri(
                context = context,
                uri = uri,
                bookDao = bookDao,
                wordDao = wordDao,
                glossaryDao = glossaryDao,
                readingSessionDao = readingSessionDao,
                bookChatDao = bookChatDao
            )
            _statusMessage.value = res.fold(
                onSuccess = { s ->
                    "ব্যাকআপ রিস্টোর সফল: ${s.booksCount} বই, ${s.wordsCount} শব্দ ও ${s.chatMessagesCount} চ্যাট ফিরে এসেছে!"
                },
                onFailure = { err ->
                    err.localizedMessage ?: "ব্যাকআপ রিস্টোর করা যায়নি।"
                }
            )
            refreshStorageStats()
        }
    }

    fun deleteBook(book: BookEntity) {
        viewModelScope.launch {
            bookDao.deleteBookById(book.id)
            pageAiCacheDao.deleteCachesForBook(book.id)
            bookChatDao?.clearMessagesForBook(book.id)
            storyRecapDao?.deleteForBook(book.id)
            pdfManager.deleteLocalPdf(book.localFilePath, book.coverThumbnailPath)
            if (com.example.data.cloud.safeCurrentFirebaseUser() != null) {
                cloudSyncRepository.deleteCloudBook(book.id)
            }
            refreshStorageStats()
            _statusMessage.value = "Removed \"${book.title}\" from library."
        }
    }

    /**
     * Clears AI translation caches & audio/temp caches WITHOUT ever deleting
     * user books, bookmarks, highlights, personal notes, or Wordbook flashcards.
     */
    fun clearAiCache() {
        viewModelScope.launch {
            pageAiCacheDao.clearAllCaches()
            aiRepository.clearSnippetCache()
            ttsManager.clearDiskAudioCache()
            pdfManager.clearTemporaryCacheFiles()
            refreshStorageStats()
            _statusMessage.value = "Cleared AI translation & audio caches (books, bookmarks, notes & wordbook kept safe)."
        }
    }

    fun clearTemporaryAudioAndFileCache() {
        viewModelScope.launch {
            val freedAudio = ttsManager.clearDiskAudioCache()
            val freedTemp = pdfManager.clearTemporaryCacheFiles()
            refreshStorageStats()
            val totalKb = ((freedAudio + freedTemp) / 1024L).coerceAtLeast(0L)
            _statusMessage.value = "Cleared ${totalKb} KB temporary & audio cache."
        }
    }

    fun syncWithCloud(silent: Boolean = false) {
        if (com.example.data.cloud.safeCurrentFirebaseUser() == null) {
            if (!silent) {
                _syncState.value = SyncUiState.Error("Sign in with Google to sync your local study library to the cloud.")
            }
            return
        }
        viewModelScope.launch {
            _syncState.value = SyncUiState.Syncing
            val prefs = preferencesRepository.preferences.first()
            val result = cloudSyncRepository.syncAllWithLocalRoom(
                bookDao = bookDao,
                wordDao = wordDao,
                pageAiCacheDao = pageAiCacheDao,
                glossaryDao = glossaryDao,
                preferredTone = prefs.preferredTone,
                dailyGoal = prefs.dailyGoal
            )
            result.fold(
                onSuccess = { summary ->
                    preferencesRepository.setLastSyncedAt(summary.syncedAtMillis)
                    _syncState.value = SyncUiState.Success(summary)
                    if (!silent) {
                        _statusMessage.value =
                            "Synced ${summary.pushedBooks + summary.pulledBooks} books, " +
                            "${summary.pushedWords + summary.pulledWords} words, " +
                            "${summary.pushedNotes + summary.pulledNotes} notes."
                    }
                },
                onFailure = { err ->
                    val msg = err.localizedMessage ?: "Cloud sync failed."
                    _syncState.value = SyncUiState.Error(msg)
                    if (!silent) {
                        _statusMessage.value = msg
                    }
                }
            )
        }
    }

    fun deleteCloudAccountAndData(
        onComplete: (com.example.data.cloud.CloudDeletionSummary) -> Unit = {},
        onError: (String) -> Unit = {}
    ) {
        if (com.example.data.cloud.safeCurrentFirebaseUser() == null) {
            val msg = "No signed-in Google account found."
            _statusMessage.value = msg
            onError(msg)
            return
        }
        viewModelScope.launch {
            _syncState.value = SyncUiState.Syncing
            val result = cloudSyncRepository.deleteAllCloudDataAndAccount(deleteAuthAccount = true)
            result.fold(
                onSuccess = { summary ->
                    preferencesRepository.setLastSyncedAt(0L)
                    _syncState.value = SyncUiState.Idle
                    _statusMessage.value = if (summary.requiresRecentLoginForAuthDelete) {
                        "সব ক্লাউড ডেটা (${summary.deletedDocuments}টি রেকর্ড) স্থায়ীভাবে মুছে ফেলা হয়েছে। অ্যাকাউন্ট লগইন সম্পূর্ণ মুছতে একবার নতুন করে সাইন-ইন করে আবার Delete চাপুন।"
                    } else {
                        "আপনার অ্যাকাউন্ট ও সব ক্লাউড ডেটা (${summary.deletedDocuments}টি রেকর্ড) স্থায়ীভাবে মুছে ফেলা হয়েছে। ফোনের লোকাল বইগুলো নিরাপদ আছে।"
                    }
                    onComplete(summary)
                },
                onFailure = { err ->
                    val msg = err.localizedMessage ?: "অ্যাকাউন্ট ডিলিট করা যায়নি।"
                    _syncState.value = SyncUiState.Error(msg)
                    _statusMessage.value = msg
                    onError(msg)
                }
            )
        }
    }

    fun updateThemeMode(mode: String) {
        viewModelScope.launch { preferencesRepository.setThemeMode(mode) }
    }

    fun updateAccentColorPreset(preset: String) {
        viewModelScope.launch { preferencesRepository.setAccentColorPreset(preset) }
    }

    fun updateUiLanguage(language: String) {
        viewModelScope.launch { preferencesRepository.setUiLanguage(language) }
    }

    fun updateReduceAnimations(reduce: Boolean) {
        viewModelScope.launch { preferencesRepository.setReduceAnimations(reduce) }
    }

    fun toggleThemeLightDark() {
        val current = dashboardState.value.preferences.themeMode
        val next = when (current) {
            "light", "sepia" -> "amoled"
            else -> "light"
        }
        updateThemeMode(next)
    }

    fun updatePreferredTone(tone: String) {
        viewModelScope.launch { preferencesRepository.setPreferredTone(tone) }
    }

    fun updateSourceLanguage(langId: String) {
        viewModelScope.launch { preferencesRepository.setSourceLanguage(langId) }
    }

    fun updateTargetLanguage(langId: String) {
        viewModelScope.launch { preferencesRepository.setTargetLanguage(langId) }
    }

    fun updateSummaryDepth(depth: String) {
        viewModelScope.launch { preferencesRepository.setSummaryDepth(depth) }
    }

    fun updateSaveTranslationHistory(enabled: Boolean) {
        viewModelScope.launch { preferencesRepository.setSaveTranslationHistory(enabled) }
    }

    fun updateTtsSpeed(speed: Float) {
        ttsManager.setSpeechRate(speed)
        viewModelScope.launch { preferencesRepository.setTtsSpeed(speed) }
    }

    fun updateTtsPitch(pitch: Float) {
        ttsManager.setPitch(pitch)
        viewModelScope.launch { preferencesRepository.setTtsPitch(pitch) }
    }

    fun updateTtsVolume(volume: Float) {
        ttsManager.setVolume(volume)
        viewModelScope.launch { preferencesRepository.setTtsVolume(volume) }
    }

    fun updateTtsAudioQuality(quality: String) {
        ttsManager.setAudioQuality(quality)
        viewModelScope.launch { preferencesRepository.setTtsAudioQuality(quality) }
    }

    fun updateBackgroundAudioEnabled(enabled: Boolean) {
        viewModelScope.launch { preferencesRepository.setBackgroundAudioEnabled(enabled) }
    }

    fun updateBanglaVoiceMode(mode: String) {
        val persona = dashboardState.value.preferences.banglaVoicePersona
        ttsManager.configureVoice(mode, persona)
        viewModelScope.launch { preferencesRepository.setBanglaVoiceMode(mode) }
    }

    fun updateBanglaVoicePersona(persona: String) {
        val mode = dashboardState.value.preferences.banglaVoiceMode
        ttsManager.configureVoice(mode, persona)
        viewModelScope.launch { preferencesRepository.setBanglaVoicePersona(persona) }
    }

    fun updateTtsNarrationStyle(style: String) {
        ttsManager.setNarrationStyle(style)
        viewModelScope.launch { preferencesRepository.setTtsNarrationStyle(style) }
    }

    fun updateTtsBanglaAccent(accent: String) {
        ttsManager.setBanglaAccent(accent)
        viewModelScope.launch { preferencesRepository.setTtsBanglaAccent(accent) }
    }

    fun updateDailyGoal(goal: Int) {
        viewModelScope.launch { preferencesRepository.setDailyGoal(goal) }
    }

    fun updateTranslationMode(mode: String) {
        viewModelScope.launch { preferencesRepository.setTranslationMode(mode) }
    }

    fun updateTranslationProfile(profile: String) {
        viewModelScope.launch { preferencesRepository.setTranslationProfile(profile) }
    }

    fun updateAiSpeed(speed: String) {
        viewModelScope.launch { preferencesRepository.setAiSpeed(speed) }
    }

    fun updateEnableAsyncQc(enabled: Boolean) {
        viewModelScope.launch { preferencesRepository.setEnableAsyncQc(enabled) }
    }

    fun updateBnFontSize(sizeSp: Int) {
        viewModelScope.launch { preferencesRepository.setBnFontSize(sizeSp) }
    }

    fun updateBnLineHeightMultiplier(multiplier: Float) {
        viewModelScope.launch { preferencesRepository.setBnLineHeightMultiplier(multiplier) }
    }

    fun updateBnFontFamily(family: String) {
        viewModelScope.launch { preferencesRepository.setBnFontFamily(family) }
    }

    fun updateBnLetterSpacing(spacingSp: Float) {
        viewModelScope.launch { preferencesRepository.setBnLetterSpacing(spacingSp) }
    }

    fun updateBnParagraphSpacing(spacingDp: Int) {
        viewModelScope.launch { preferencesRepository.setBnParagraphSpacing(spacingDp) }
    }

    fun updateBnTextAlignment(alignment: String) {
        viewModelScope.launch { preferencesRepository.setBnTextAlignment(alignment) }
    }

    fun updateReadingWidthPercent(percent: Float) {
        viewModelScope.launch { preferencesRepository.setReadingWidthPercent(percent) }
    }

    fun updateReaderPaperMode(mode: String) {
        viewModelScope.launch { preferencesRepository.setReaderPaperMode(mode) }
    }

    fun updatePdfPageTurnMode(mode: String) {
        viewModelScope.launch { preferencesRepository.setPdfPageTurnMode(mode) }
    }

    fun updateBnAutoPlay(autoPlay: Boolean) {
        viewModelScope.launch { preferencesRepository.setBnAutoPlay(autoPlay) }
    }

    fun updateAutoPreTranslateNextPage(enabled: Boolean) {
        viewModelScope.launch { preferencesRepository.setAutoPreTranslateNextPage(enabled) }
    }

    fun updateVolumeKeyPageTurn(enabled: Boolean) {
        viewModelScope.launch { preferencesRepository.setVolumeKeyPageTurn(enabled) }
    }

    fun updateKeepScreenOn(enabled: Boolean) {
        viewModelScope.launch { preferencesRepository.setKeepScreenOn(enabled) }
    }

    fun updateNightDimmerLevel(level: Float) {
        viewModelScope.launch { preferencesRepository.setNightDimmerLevel(level) }
    }

    fun updateDailyReadingGoalMinutes(minutes: Int) {
        viewModelScope.launch { preferencesRepository.setDailyReadingGoalMinutes(minutes) }
    }

    fun updateDailyReminder(enabled: Boolean, hour: Int, minute: Int) {
        viewModelScope.launch { preferencesRepository.setDailyReminder(enabled, hour, minute) }
    }

    fun updateAutoScrollSpeed(speed: Float) {
        viewModelScope.launch { preferencesRepository.setAutoScrollSpeed(speed) }
    }

    fun updateDeveloperModeEnabled(enabled: Boolean) {
        viewModelScope.launch { preferencesRepository.setDeveloperModeEnabled(enabled) }
    }

    fun toggleBookFavorite(book: BookEntity) {
        viewModelScope.launch {
            val nextFav = !book.isFavorite
            bookDao.upsertBook(
                book.copy(
                    isFavorite = nextFav,
                    updatedAtMillis = System.currentTimeMillis(),
                    pendingSync = true
                )
            )
            _statusMessage.value = if (nextFav) "★ প্রিয় তালিকায় যোগ হয়েছে: ${book.title}" else "প্রিয় তালিকা থেকে সরানো হয়েছে"
        }
    }

    fun assignBookShelf(book: BookEntity, shelfName: String) {
        viewModelScope.launch {
            val cleaned = shelfName.trim().take(24)
            bookDao.upsertBook(
                book.copy(
                    shelfName = cleaned,
                    updatedAtMillis = System.currentTimeMillis(),
                    pendingSync = true
                )
            )
            _statusMessage.value = if (cleaned.isBlank()) {
                "শেলফ ট্যাগ সরানো হয়েছে"
            } else {
                "\"${book.title}\" → $cleaned শেলফে রাখা হয়েছে"
            }
        }
    }

    fun setByokProviderMode(mode: AiProviderMode) {
        aiRepository.byokStore?.setProviderMode(mode)
        _byokTestResult.value = null
        _byokModelsStatusMessage.value = null
    }

    fun saveByokGeminiKey(rawKey: String, activateImmediately: Boolean = true) {
        saveByokGeminiKeyAtSlot(0, rawKey, activateImmediately)
    }

    fun saveByokGeminiKeyAtSlot(slotIndex: Int, rawKey: String, activateImmediately: Boolean = true) {
        val store = aiRepository.byokStore ?: return
        val trimmed = rawKey.trim()
        if (trimmed.isEmpty()) return
        store.saveGeminiApiKeyAtSlot(slotIndex, trimmed)
        if (activateImmediately) {
            store.setProviderMode(AiProviderMode.GOOGLE_GEMINI)
        }
        _byokTestResult.value = null
        val count = store.currentConfig().geminiKeyCount
        _statusMessage.value = "✓ Gemini Key ${slotIndex + 1} ফোনে এনক্রিপ্টেড সেভ হয়েছে ($count/4 কী সক্রিয়)"
    }

    fun clearByokGeminiKey() {
        aiRepository.byokStore?.clearGeminiApiKey()
        _byokTestResult.value = null
        _statusMessage.value = "সব Google Gemini API Key মুছে ফেলা হয়েছে"
    }

    fun clearByokGeminiKeyAtSlot(slotIndex: Int) {
        val store = aiRepository.byokStore ?: return
        store.clearGeminiApiKeyAtSlot(slotIndex)
        _byokTestResult.value = null
        val remaining = store.currentConfig().geminiKeyCount
        _statusMessage.value = "Gemini Key ${slotIndex + 1} মুছে ফেলা হয়েছে ($remaining/4 কী সক্রিয়)"
    }

    fun setByokGeminiModel(modelId: String) {
        aiRepository.byokStore?.setGeminiModelId(modelId)
    }

    fun saveByokOpenRouterKey(rawKey: String, activateImmediately: Boolean = true) {
        val store = aiRepository.byokStore ?: return
        val trimmed = rawKey.trim()
        if (trimmed.isEmpty()) return
        store.saveOpenRouterApiKey(trimmed)
        if (activateImmediately) {
            store.setProviderMode(AiProviderMode.OPENROUTER)
        }
        _byokTestResult.value = null
        _statusMessage.value = "✓ OpenRouter API Key ফোনে এনক্রিপ্টেড সেভ হয়েছে"
    }

    fun clearByokOpenRouterKey() {
        aiRepository.byokStore?.clearOpenRouterApiKey()
        _byokTestResult.value = null
        _statusMessage.value = "OpenRouter API Key মুছে ফেলা হয়েছে"
    }

    fun setByokOpenRouterModel(modelId: String) {
        aiRepository.byokStore?.setOpenRouterModelId(modelId)
    }

    fun setByokAutoFallback(enabled: Boolean) {
        aiRepository.byokStore?.setAutoFallbackToBuiltIn(enabled)
    }

    fun setByokAutoTaskRouting(enabled: Boolean) {
        aiRepository.byokStore?.setAutoTaskRouting(enabled)
    }

    fun testByokConnection(mode: AiProviderMode, candidateKeyInput: String, modelId: String, slotIndex: Int = 0) {
        val store = aiRepository.byokStore ?: return
        if (_byokTesting.value) return
        val effectiveKey = candidateKeyInput.trim().ifEmpty {
            when (mode) {
                AiProviderMode.GOOGLE_GEMINI ->
                    store.getDecryptedGeminiKeyAtSlot(slotIndex).ifBlank { store.getDecryptedGeminiKey() }
                AiProviderMode.OPENROUTER -> store.getDecryptedOpenRouterKey()
                AiProviderMode.BUILT_IN -> ""
            }
        }
        viewModelScope.launch {
            _byokTesting.value = true
            _byokTestResult.value = null
            try {
                _byokTestResult.value = ByokRestClient.testConnection(
                    mode = mode,
                    apiKey = effectiveKey,
                    modelId = modelId
                )
            } finally {
                _byokTesting.value = false
            }
        }
    }

    fun refreshLiveByokModels(mode: AiProviderMode, candidateKeyInput: String) {
        val store = aiRepository.byokStore ?: return
        if (_byokFetchingModels.value) return
        val effectiveKey = candidateKeyInput.trim().ifEmpty {
            when (mode) {
                AiProviderMode.GOOGLE_GEMINI -> store.getDecryptedGeminiKey()
                AiProviderMode.OPENROUTER -> store.getDecryptedOpenRouterKey()
                AiProviderMode.BUILT_IN -> ""
            }
        }
        viewModelScope.launch {
            _byokFetchingModels.value = true
            _byokModelsStatusMessage.value = null
            try {
                val fetched = ByokRestClient.fetchAvailableModels(mode = mode, apiKey = effectiveKey)
                if (fetched.isNotEmpty()) {
                    when (mode) {
                        AiProviderMode.GOOGLE_GEMINI -> _byokLiveGeminiModels.value = fetched
                        AiProviderMode.OPENROUTER -> _byokLiveOpenRouterModels.value = fetched
                        AiProviderMode.BUILT_IN -> Unit
                    }
                    _byokModelsStatusMessage.value = "✓ ${fetched.size}টি সাপোর্টেড লাইভ মডেল পাওয়া গেছে"
                } else {
                    _byokModelsStatusMessage.value = "কোনো লাইভ মডেল পাওয়া যায়নি—ডিফল্ট প্রিসেট দেখানো হচ্ছে।"
                }
            } catch (e: Exception) {
                _byokModelsStatusMessage.value = "✗ ${e.message ?: "লাইভ মডেল লোড করা যায়নি।"}"
            } finally {
                _byokFetchingModels.value = false
            }
        }
    }

    fun clearByokTestResult() {
        _byokTestResult.value = null
    }

    fun resetSyncState() {
        _syncState.value = SyncUiState.Idle
    }

    fun clearStatusMessage() {
        _statusMessage.value = null
    }
}
