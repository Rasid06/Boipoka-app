package com.example.viewmodel

import android.graphics.Bitmap
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.example.data.ai.AiPerfMetrics
import com.example.data.ai.AskBookTurn
import com.example.data.ai.BoiPokaAiRepository
import com.example.data.ai.PageQuizResult
import com.example.data.ai.StoryRecapResult
import com.example.data.ai.SuggestedWord
import com.example.data.audio.AudiobookSleepTimer
import com.example.data.audio.BanglaTtsManager
import com.example.data.audio.ReadAlongAudioBridge
import com.example.data.audio.ReadAlongAudioService
import com.example.data.audio.TtsPlaybackState
import com.example.data.cloud.CloudSyncRepository
import com.example.data.language.LanguageDetectionResult
import com.example.data.language.LanguageDetector
import com.example.data.language.LanguageRegistry
import com.example.data.language.OfflineDictionary
import com.example.data.language.OnDeviceMlKitTranslator
import com.example.data.local.BookDao
import com.example.data.local.BookEntity
import com.example.data.local.GlossaryDao
import com.example.data.local.GlossaryEntity
import com.example.data.local.PageAiCacheDao
import com.example.data.local.PageAiCacheEntity
import com.example.data.local.ReadingSessionDao
import com.example.data.local.ReadingSessionEntity
import com.example.data.local.UserPreferencesRepository
import com.example.data.local.UserStudyPreferences
import com.example.data.local.WordDao
import com.example.data.local.WordEntryEntity
import com.example.data.pdf.PdfBookSession
import com.example.data.pdf.PdfManager
import com.example.data.pdf.PdfSearchMatch
import com.example.data.quality.QcRecord
import com.example.data.quality.QualityEngine
import com.google.firebase.Firebase
import com.google.firebase.auth.auth
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.flatMapLatest
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.launch
import org.json.JSONArray
import org.json.JSONObject
import java.util.UUID

sealed interface AiTaskState {
    data object Idle : AiTaskState
    data object Loading : AiTaskState
    data class Error(val message: String) : AiTaskState
}

data class LookupCardItem(
    val id: String,
    val queryText: String,
    val sourceLanguage: String,
    val targetLanguage: String,
    val translatedText: String,
    val coreMeanings: List<String> = emptyList(),
    val partOfSpeech: String = "",
    val pronunciation: String = "",
    val literaryNote: String = "",
    val contextSentence: String = "",
    val engineLabel: String = "Book-Grade AI",
    val latencyMs: Long = 0L,
    val sameLanguageNotice: Boolean = false,
    val qcRecord: QcRecord? = null
)

data class ActivePdfSelection(
    val pageIndex: Int,
    val startWordIndex: Int,
    val endWordIndex: Int,
    val selectedText: String,
    val contextSentence: String,
    val sentenceIndex: Int,
    val isSingleWord: Boolean
)

data class ReadAlongState(
    val active: Boolean = false,
    val paused: Boolean = false,
    val preparingTranslation: Boolean = false,
    val statusHint: String = "",
    val pageIndex: Int = 0,
    val sentences: List<String> = emptyList(),
    val activeSentenceIndex: Int = 0,
    val pdfSentenceIndices: List<Int> = emptyList(),
    val languageTag: String = "bn",
    val autoAdvancePages: Boolean = true,
    val sleepTimer: AudiobookSleepTimer = AudiobookSleepTimer.OFF,
    val sleepRemainingSeconds: Int = 0
) {
    val activeSentenceText: String
        get() = sentences.getOrNull(activeSentenceIndex).orEmpty()

    val activePdfSentenceIndex: Int?
        get() = if (!active) null else pdfSentenceIndices.getOrNull(activeSentenceIndex)
}

data class BookChatMessage(
    val id: String,
    val isUser: Boolean,
    val text: String,
    val referencedPages: List<Int> = emptyList(),
    val followUpSuggestions: List<String> = emptyList(),
    val timestampMillis: Long = System.currentTimeMillis()
)

@OptIn(ExperimentalCoroutinesApi::class)
class ReaderViewModel(
    private val bookId: String,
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
    private val storyRecapDao: com.example.data.local.StoryRecapDao? = null,
    private val onDeviceTranslator: OnDeviceMlKitTranslator? = null,
    private val bookChatDao: com.example.data.local.BookChatDao? = null,
    private val appContext: android.content.Context? = null
) : ViewModel() {

    private var ownsReadAlongService = false

    val book: StateFlow<BookEntity?> = bookDao.observeBookById(bookId)
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5000L), null)

    val savedWordsForBook: StateFlow<List<WordEntryEntity>> = wordDao.observeWordsForBook(bookId)
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5000L), emptyList())

    val allBookPageCaches: StateFlow<List<PageAiCacheEntity>> = pageAiCacheDao.observeCachesForBook(bookId)
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5000L), emptyList())

    val glossaryTerms: StateFlow<List<GlossaryEntity>> = glossaryDao.observeGlossaryForBook(bookId)
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5000L), emptyList())

    val preferences: StateFlow<UserStudyPreferences> = preferencesRepository.preferences
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5000L), UserStudyPreferences())

    val ttsState: StateFlow<TtsPlaybackState> = ttsManager.state
    val aiPerfMetrics: StateFlow<AiPerfMetrics> = aiRepository.perfMetrics
    val providerFallbackStatus: StateFlow<String?> = aiRepository.providerFallbackStatus

    fun dismissProviderFallbackStatus() {
        aiRepository.clearProviderFallbackStatus()
    }

    fun clearTtsError() {
        ttsManager.clearError()
    }

    private val _currentPage = MutableStateFlow(0)
    val currentPage: StateFlow<Int> = _currentPage.asStateFlow()

    private val _selectedTone = MutableStateFlow("literary")
    val selectedTone: StateFlow<String> = _selectedTone.asStateFlow()

    private val _readerPaperMode = MutableStateFlow("night")
    val readerPaperMode: StateFlow<String> = _readerPaperMode.asStateFlow()

    private val _sourceLanguage = MutableStateFlow(LanguageRegistry.AUTO)
    val sourceLanguage: StateFlow<String> = _sourceLanguage.asStateFlow()

    private val _sourceVariant = MutableStateFlow("")
    val sourceVariant: StateFlow<String> = _sourceVariant.asStateFlow()

    private val _targetLanguage = MutableStateFlow("bn")
    val targetLanguage: StateFlow<String> = _targetLanguage.asStateFlow()

    private val _targetVariant = MutableStateFlow("")
    val targetVariant: StateFlow<String> = _targetVariant.asStateFlow()

    private val _detectedLanguage = MutableStateFlow<LanguageDetectionResult?>(null)
    val detectedLanguage: StateFlow<LanguageDetectionResult?> = _detectedLanguage.asStateFlow()

    private val _translationMode = MutableStateFlow("book-ai")
    val translationMode: StateFlow<String> = _translationMode.asStateFlow()

    private val _translationProfile = MutableStateFlow("literary")
    val translationProfile: StateFlow<String> = _translationProfile.asStateFlow()

    private val _aiSpeed = MutableStateFlow("balanced")
    val aiSpeed: StateFlow<String> = _aiSpeed.asStateFlow()

    private val _summaryDepth = MutableStateFlow("concise")
    val summaryDepth: StateFlow<String> = _summaryDepth.asStateFlow()

    private val _bnFontSize = MutableStateFlow(16)
    val bnFontSize: StateFlow<Int> = _bnFontSize.asStateFlow()

    private val _bnLineHeightMultiplier = MutableStateFlow(1.6f)
    val bnLineHeightMultiplier: StateFlow<Float> = _bnLineHeightMultiplier.asStateFlow()

    private val _bnFontFamily = MutableStateFlow("sans")
    val bnFontFamily: StateFlow<String> = _bnFontFamily.asStateFlow()

    private val _enableAsyncQc = MutableStateFlow(false)
    val enableAsyncQc: StateFlow<Boolean> = _enableAsyncQc.asStateFlow()

    private var lookupJob: Job? = null
    private var lookupRequestSeq: Long = 0L
    private var pageTranslateJob: Job? = null
    private var pageNotesJob: Job? = null
    private var summaryJob: Job? = null
    private var recapJob: Job? = null
    private var askBookJob: Job? = null
    private var persistPageJob: Job? = null
    private var sleepTimerJob: Job? = null
    private var prefetchJob: Job? = null
    private var readAlongPrepJob: Job? = null
    private var audiobookPrefetchJob: Job? = null
    private var searchJob: Job? = null
    private var pendingPersistPage: Pair<Int, Long>? = null
    private val visitedPagesThisSession = mutableSetOf<Int>()
    private val alignedAudiobookCache = LinkedHashMap<String, List<Pair<Int, String>>>()

    private val _isPrefetchingNextPage = MutableStateFlow(false)
    val isPrefetchingNextPage: StateFlow<Boolean> = _isPrefetchingNextPage.asStateFlow()

    private val _bookSearchQuery = MutableStateFlow("")
    val bookSearchQuery: StateFlow<String> = _bookSearchQuery.asStateFlow()

    private val _bookSearchMatches = MutableStateFlow<List<PdfSearchMatch>>(emptyList())
    val bookSearchMatches: StateFlow<List<PdfSearchMatch>> = _bookSearchMatches.asStateFlow()

    private val _isSearchingBook = MutableStateFlow(false)
    val isSearchingBook: StateFlow<Boolean> = _isSearchingBook.asStateFlow()

    private val _bookSearchProgress = MutableStateFlow(0 to 0)
    val bookSearchProgress: StateFlow<Pair<Int, Int>> = _bookSearchProgress.asStateFlow()

    private val _storyRecap = MutableStateFlow<StoryRecapResult?>(null)
    val storyRecap: StateFlow<StoryRecapResult?> = _storyRecap.asStateFlow()

    private val _recapState = MutableStateFlow<AiTaskState>(AiTaskState.Idle)
    val recapState: StateFlow<AiTaskState> = _recapState.asStateFlow()

    private val _pageQuizResult = MutableStateFlow<PageQuizResult?>(null)
    val pageQuizResult: StateFlow<PageQuizResult?> = _pageQuizResult.asStateFlow()

    private val _quizState = MutableStateFlow<AiTaskState>(AiTaskState.Idle)
    val quizState: StateFlow<AiTaskState> = _quizState.asStateFlow()

    private var quizJob: Job? = null

    private val _tocEntries = MutableStateFlow<List<com.example.data.pdf.PdfTocEntry>>(emptyList())
    val tocEntries: StateFlow<List<com.example.data.pdf.PdfTocEntry>> = _tocEntries.asStateFlow()

    private val _pageBitmap = MutableStateFlow<Bitmap?>(null)
    val pageBitmap: StateFlow<Bitmap?> = _pageBitmap.asStateFlow()

    private val _pdfSession = MutableStateFlow<PdfBookSession?>(null)
    val pdfSession: StateFlow<PdfBookSession?> = _pdfSession.asStateFlow()

    private val _epubSession = MutableStateFlow<com.example.data.pdf.EpubBookSession?>(null)
    val epubSession: StateFlow<com.example.data.pdf.EpubBookSession?> = _epubSession.asStateFlow()

    private val _activePdfSelection = MutableStateFlow<ActivePdfSelection?>(null)
    val activePdfSelection: StateFlow<ActivePdfSelection?> = _activePdfSelection.asStateFlow()

    private val _showFloatingLookup = MutableStateFlow(false)
    val showFloatingLookup: StateFlow<Boolean> = _showFloatingLookup.asStateFlow()

    private val _scrollToPageEvent = MutableStateFlow<Pair<Int, Long>?>(null)
    val scrollToPageEvent: StateFlow<Pair<Int, Long>?> = _scrollToPageEvent.asStateFlow()

    private val _renderingPage = MutableStateFlow(true)
    val renderingPage: StateFlow<Boolean> = _renderingPage.asStateFlow()

    private val _translationState = MutableStateFlow<AiTaskState>(AiTaskState.Idle)
    val translationState: StateFlow<AiTaskState> = _translationState.asStateFlow()

    private val _summaryState = MutableStateFlow<AiTaskState>(AiTaskState.Idle)
    val summaryState: StateFlow<AiTaskState> = _summaryState.asStateFlow()

    private val _lookupState = MutableStateFlow<AiTaskState>(AiTaskState.Idle)
    val lookupState: StateFlow<AiTaskState> = _lookupState.asStateFlow()

    private val _streamingLookupText = MutableStateFlow("")
    val streamingLookupText: StateFlow<String> = _streamingLookupText.asStateFlow()

    private val _streamingPageTranslation = MutableStateFlow("")
    val streamingPageTranslation: StateFlow<String> = _streamingPageTranslation.asStateFlow()

    private val _activeLookup = MutableStateFlow<LookupCardItem?>(null)
    val activeLookup: StateFlow<LookupCardItem?> = _activeLookup.asStateFlow()

    private val _recentLookups = MutableStateFlow<List<LookupCardItem>>(emptyList())
    val recentLookups: StateFlow<List<LookupCardItem>> = _recentLookups.asStateFlow()

    private val _qcReviewing = MutableStateFlow(false)
    val qcReviewing: StateFlow<Boolean> = _qcReviewing.asStateFlow()

    private val _readAlongState = MutableStateFlow(ReadAlongState())
    val readAlongState: StateFlow<ReadAlongState> = _readAlongState.asStateFlow()

    private val _exportingAudiobookWav = MutableStateFlow(false)
    val exportingAudiobookWav: StateFlow<Boolean> = _exportingAudiobookWav.asStateFlow()

    private val _askBookMessages = MutableStateFlow<List<BookChatMessage>>(emptyList())
    val askBookMessages: StateFlow<List<BookChatMessage>> = _askBookMessages.asStateFlow()

    private val _askBookState = MutableStateFlow<AiTaskState>(AiTaskState.Idle)
    val askBookState: StateFlow<AiTaskState> = _askBookState.asStateFlow()

    private val _toastMessage = MutableStateFlow<String?>(null)
    val toastMessage: StateFlow<String?> = _toastMessage.asStateFlow()

    val effectiveTargetTag: String
        get() = LanguageRegistry.resolveSelectionTag(_targetLanguage.value, _targetVariant.value)

    val effectiveSourceTag: String
        get() = LanguageRegistry.resolveSelectionTag(_sourceLanguage.value, _sourceVariant.value)

    private data class PageCacheLookupKey(
        val page: Int,
        val tone: String,
        val resolvedTarget: String,
        val glossaryHash: String
    )

    val pageCache: StateFlow<PageAiCacheEntity?> = combine(
        _currentPage,
        _selectedTone,
        _targetLanguage,
        _targetVariant,
        glossaryTerms
    ) { page, tone, tgtLang, tgtVar, glossary ->
        val resolvedTarget = LanguageRegistry.resolveSelectionTag(tgtLang, tgtVar)
        val gHash = PageAiCacheEntity.computeGlossaryHash(bookId, resolvedTarget, glossary)
        PageCacheLookupKey(page, tone, resolvedTarget, gHash)
    }.flatMapLatest { key ->
        pageAiCacheDao.observePageCache(bookId, key.page, key.resolvedTarget, key.tone, key.glossaryHash)
    }.stateIn(viewModelScope, SharingStarted.WhileSubscribed(5000L), null)

    val anyTonePageSummaryCache: StateFlow<PageAiCacheEntity?> = combine(
        _currentPage,
        _targetLanguage,
        _targetVariant,
        glossaryTerms
    ) { page, tgtLang, tgtVar, glossary ->
        val resolvedTarget = LanguageRegistry.resolveSelectionTag(tgtLang, tgtVar)
        val gHash = PageAiCacheEntity.computeGlossaryHash(bookId, resolvedTarget, glossary)
        Triple(page, resolvedTarget, gHash)
    }.flatMapLatest { (page, resolvedTarget, gHash) ->
        pageAiCacheDao.observeAnyToneSummaryForPage(bookId, page, resolvedTarget, gHash)
    }.stateIn(viewModelScope, SharingStarted.WhileSubscribed(5000L), null)

    init {
        if (appContext != null) {
            val safeAppContext = appContext.applicationContext
            viewModelScope.launch {
                combine(
                    _readAlongState,
                    _currentPage,
                    book,
                    preferences
                ) { ra, page, bk, prefs ->
                    Triple(ra, page to bk?.title, prefs.backgroundAudioEnabled)
                }.collect { (ra, pageTitle, bgEnabled) ->
                    val (page, bkTitle) = pageTitle
                    if (ra.active && bgEnabled) {
                        ReadAlongAudioBridge.ownerToken = this@ReaderViewModel
                        ReadAlongAudioBridge.onPlayOnly = { resumeReadAlongIfPaused() }
                        ReadAlongAudioBridge.onPauseOnly = { pauseReadAlongIfPlaying() }
                        ReadAlongAudioBridge.onTogglePlayPause = { toggleReadAlongPauseResume() }
                        ReadAlongAudioBridge.onPrevSentence = { skipReadAlongSentence(-1) }
                        ReadAlongAudioBridge.onNextSentence = { skipReadAlongSentence(1) }
                        ReadAlongAudioBridge.onStop = { stopReadAlong() }
                        ownsReadAlongService = true
                        val activeText = ra.sentences
                            .getOrNull(ra.activeSentenceIndex)
                            .orEmpty()
                            .ifBlank { "বাংলা অডিওবুক চলছে..." }
                        ReadAlongAudioService.startOrUpdate(
                            context = safeAppContext,
                            bookTitle = bkTitle ?: "BoiPoka Audiobook",
                            subtitle = "Page ${page + 1} • ${activeText.take(64)}",
                            isPaused = ra.paused
                        )
                    } else if (ownsReadAlongService) {
                        ownsReadAlongService = false
                        if (ReadAlongAudioBridge.ownerToken === this@ReaderViewModel) {
                            ReadAlongAudioBridge.ownerToken = null
                            ReadAlongAudioBridge.onPlayOnly = null
                            ReadAlongAudioBridge.onPauseOnly = null
                            ReadAlongAudioBridge.onTogglePlayPause = null
                            ReadAlongAudioBridge.onPrevSentence = null
                            ReadAlongAudioBridge.onNextSentence = null
                            ReadAlongAudioBridge.onStop = null
                        }
                        ReadAlongAudioService.stop(safeAppContext)
                    }
                }
            }
        }
        viewModelScope.launch {
            val prefs = preferencesRepository.preferences.first()
            _selectedTone.value = prefs.preferredTone
            _readerPaperMode.value = prefs.readerPaperMode
            _sourceLanguage.value = prefs.sourceLanguage
            _sourceVariant.value = prefs.sourceVariant
            _targetLanguage.value = prefs.targetLanguage
            _targetVariant.value = prefs.targetVariant
            _translationMode.value = prefs.translationMode
            _translationProfile.value = prefs.translationProfile
            _aiSpeed.value = prefs.aiSpeed
            _summaryDepth.value = prefs.summaryDepth
            _bnFontSize.value = prefs.bnFontSize
            _bnLineHeightMultiplier.value = prefs.bnLineHeightMultiplier
            _bnFontFamily.value = prefs.bnFontFamily
            _enableAsyncQc.value = prefs.enableAsyncQc
            ttsManager.setSpeechRate(prefs.ttsSpeed)

            val loadedBook = bookDao.getBookById(bookId)
            if (loadedBook != null) {
                val safePage = loadedBook.currentPage.coerceIn(0, (loadedBook.totalPages - 1).coerceAtLeast(0))
                _currentPage.value = safePage
                val coverPath = if (loadedBook.hasLocalPdf && !loadedBook.hasCoverThumbnail) {
                    pdfManager.renderAndCacheCoverThumbnail(loadedBook.id, loadedBook.localFilePath)
                } else {
                    loadedBook.coverThumbnailPath
                }
                val openedBook = loadedBook.copy(
                    coverThumbnailPath = coverPath,
                    lastOpenedAtMillis = System.currentTimeMillis(),
                    updatedAtMillis = System.currentTimeMillis(),
                    pendingSync = true
                )
                bookDao.upsertBook(openedBook)
                // Load offline cached Story & Character Recap immediately (0ms)
                storyRecapDao?.getForBook(bookId)?.let { cachedRecap ->
                    _storyRecap.value = cachedRecap.toStoryRecapResult()
                }
                // Load persisted Room v9 Ask-Your-Book chat history for this book
                bookChatDao?.getMessagesForBookOnce(bookId)?.takeIf { it.isNotEmpty() }?.let { saved ->
                    _askBookMessages.value = saved.map { entity ->
                        BookChatMessage(
                            id = entity.id,
                            isUser = entity.isUser,
                            text = entity.text,
                            referencedPages = entity.citedPagesList(),
                            timestampMillis = entity.createdAtMillis
                        )
                    }
                }
                if (openedBook.isEpub) {
                    val epub = pdfManager.openEpubSession(openedBook.localFilePath)
                    if (epub != null && epub.open()) {
                        _epubSession.value = epub
                        _tocEntries.value = epub.tocEntries
                        if (epub.pageCount > 0 && epub.pageCount != openedBook.totalPages) {
                            bookDao.upsertBook(openedBook.copy(totalPages = epub.pageCount))
                        }
                        _scrollToPageEvent.value = safePage.coerceAtMost((epub.pageCount - 1).coerceAtLeast(0)) to System.nanoTime()
                    }
                    _renderingPage.value = false
                } else if (loadedBook.hasLocalPdf) {
                    val session = pdfManager.openBookSession(loadedBook.localFilePath)
                    if (session != null && session.open()) {
                        _pdfSession.value = session
                        _scrollToPageEvent.value = safePage to System.nanoTime()
                        _renderingPage.value = false
                        // Pre-warm initial page bitmap for instant display
                        val firstBmp = session.renderPage(safePage, targetWidthPx = 1200) { ms ->
                            pdfManager.recordRenderTime(ms)
                        }
                        _pageBitmap.value = firstBmp
                        // Extract embedded PDF Table of Contents asynchronously in background
                        viewModelScope.launch {
                            _tocEntries.value = session.extractTableOfContents()
                        }
                    } else {
                        session?.close()
                        renderCurrentPage(loadedBook, safePage)
                    }
                } else {
                    _renderingPage.value = false
                }
            } else {
                _renderingPage.value = false
            }
        }
    }

    fun goToPage(pageIndex: Int, stopReadAlongOnJump: Boolean = true) {
        val currentBook = book.value ?: return
        val clamped = pageIndex.coerceIn(0, (currentBook.totalPages - 1).coerceAtLeast(0))
        _scrollToPageEvent.value = clamped to System.nanoTime()
        if (clamped == _currentPage.value) return

        if (stopReadAlongOnJump) {
            stopReadAlong()
        }
        _currentPage.value = clamped
        pageTranslateJob?.cancel()
        _streamingPageTranslation.value = ""
        _translationState.value = AiTaskState.Idle
        _summaryState.value = AiTaskState.Idle
        recordPageReadIfNew(clamped)

        viewModelScope.launch {
            bookDao.updateReadingProgress(currentBook.id, clamped, System.currentTimeMillis())
            if (_pdfSession.value == null && _epubSession.value == null) {
                _pageBitmap.value = null
                renderCurrentPage(currentBook, clamped)
            }
            if (preferences.value.autoPreTranslateNextPage) {
                val targetTag = effectiveTargetTag
                val tone = _selectedTone.value
                val glossaryHash = PageAiCacheEntity.computeGlossaryHash(bookId, targetTag, glossaryTerms.value)
                val cachedCur = pageAiCacheDao.getPageCache(bookId, clamped, targetTag, tone, glossaryHash)
                if (cachedCur != null && cachedCur.banglaTranslation.isNotBlank()) {
                    scheduleNextPagePreTranslate(clamped + 1)
                }
            }
        }
    }

    fun onVisiblePageChanged(pageIndex: Int) {
        val currentBook = book.value ?: return
        val clamped = pageIndex.coerceIn(0, (currentBook.totalPages - 1).coerceAtLeast(0))
        if (clamped == _currentPage.value) return
        _currentPage.value = clamped
        pageTranslateJob?.cancel()
        _streamingPageTranslation.value = ""
        _translationState.value = AiTaskState.Idle
        _summaryState.value = AiTaskState.Idle
        recordPageReadIfNew(clamped)
        val now = System.currentTimeMillis()
        pendingPersistPage = clamped to now
        persistPageJob?.cancel()
        persistPageJob = viewModelScope.launch {
            delay(350L)
            bookDao.updateReadingProgress(bookId, clamped, now)
            if (pendingPersistPage?.first == clamped) {
                pendingPersistPage = null
            }
            if (preferences.value.autoPreTranslateNextPage) {
                val targetTag = effectiveTargetTag
                val tone = _selectedTone.value
                val glossaryHash = PageAiCacheEntity.computeGlossaryHash(bookId, targetTag, glossaryTerms.value)
                val cachedCur = pageAiCacheDao.getPageCache(bookId, clamped, targetTag, tone, glossaryHash)
                if (cachedCur != null && cachedCur.banglaTranslation.isNotBlank()) {
                    scheduleNextPagePreTranslate(clamped + 1)
                }
            }
        }
    }

    fun onPdfSelectionCommitted(selection: ActivePdfSelection) {
        _activePdfSelection.value = selection
        _showFloatingLookup.value = true
        lookupText(selection.selectedText, selection.contextSentence)
    }

    fun expandSelectionToSentence() {
        val sel = _activePdfSelection.value ?: return
        val session = _pdfSession.value ?: return
        viewModelScope.launch {
            val layout = session.extractPageTextLayout(sel.pageIndex)
            val sentenceWords = layout.sentenceWords(sel.sentenceIndex)
            val fullSentence = layout.sentenceText(sel.sentenceIndex).ifBlank { sel.contextSentence }
            if (sentenceWords.isNotEmpty() && fullSentence.isNotBlank()) {
                val expanded = ActivePdfSelection(
                    pageIndex = sel.pageIndex,
                    startWordIndex = sentenceWords.first().index,
                    endWordIndex = sentenceWords.last().index,
                    selectedText = fullSentence,
                    contextSentence = fullSentence,
                    sentenceIndex = sel.sentenceIndex,
                    isSingleWord = false
                )
                _activePdfSelection.value = expanded
                _showFloatingLookup.value = true
                lookupText(fullSentence, fullSentence)
            }
        }
    }

    fun dismissFloatingLookup() {
        lookupRequestSeq += 1
        lookupJob?.cancel()
        _streamingLookupText.value = ""
        _lookupState.value = AiTaskState.Idle
        _showFloatingLookup.value = false
        _activePdfSelection.value = null
    }

    fun toggleTranslationModeAndRefresh() {
        toggleTranslationMode()
        val sel = _activePdfSelection.value
        val active = _activeLookup.value
        val query = sel?.selectedText?.takeIf { it.isNotBlank() } ?: active?.queryText ?: return
        val ctx = sel?.contextSentence?.takeIf { it.isNotBlank() } ?: active?.contextSentence.orEmpty()
        if (_showFloatingLookup.value) {
            lookupText(query, ctx)
        }
    }

    fun setSourceLanguage(langId: String, variant: String = "") {
        _sourceLanguage.value = langId
        _sourceVariant.value = variant
        viewModelScope.launch { preferencesRepository.setSourceLanguage(langId, variant) }
    }

    fun setTargetLanguage(langId: String, variant: String = "") {
        _targetLanguage.value = langId
        _targetVariant.value = variant
        pageTranslateJob?.cancel()
        _streamingPageTranslation.value = ""
        _translationState.value = AiTaskState.Idle
        _summaryState.value = AiTaskState.Idle
        viewModelScope.launch { preferencesRepository.setTargetLanguage(langId, variant) }
    }

    fun swapLanguages() {
        val src = _sourceLanguage.value
        val srcVar = _sourceVariant.value
        val tgt = _targetLanguage.value
        val tgtVar = _targetVariant.value
        val newTarget = if (src == LanguageRegistry.AUTO) {
            _detectedLanguage.value?.language?.takeIf { it !in setOf("und", "mixed", "auto") } ?: "en"
        } else {
            src
        }
        setSourceLanguage(tgt, tgtVar)
        setTargetLanguage(newTarget, if (src == LanguageRegistry.AUTO) "" else srcVar)
        _toastMessage.value = "Swapped to ${LanguageRegistry.shortPillCode(effectiveSourceTag)} → ${LanguageRegistry.shortPillCode(effectiveTargetTag)}"
    }

    fun reDetectLanguageFromCurrentPage() {
        val sample = pageCache.value?.englishExcerpt?.takeIf { it.isNotBlank() }
            ?: _activeLookup.value?.queryText
            ?: book.value?.title.orEmpty()
        val det = LanguageDetector.detect(sample)
        _detectedLanguage.value = det
        _toastMessage.value = if (det.uncertain) {
            "Language detection uncertain — please confirm source language."
        } else {
            "Detected ${LanguageRegistry.displayName(det.language, includeNative = true)} (${(det.confidence * 100).toInt()}%)"
        }
    }

    fun toggleTranslationMode() {
        val next = if (_translationMode.value == "book-ai") "basic" else "book-ai"
        _translationMode.value = next
        viewModelScope.launch { preferencesRepository.setTranslationMode(next) }
        _toastMessage.value = if (next == "book-ai") "Switched to Book-Grade AI Engine" else "Switched to Instant Offline Dictionary"
    }

    fun selectTranslationProfile(profile: String) {
        _translationProfile.value = profile
        viewModelScope.launch { preferencesRepository.setTranslationProfile(profile) }
    }

    fun selectTone(tone: String) {
        if (tone == _selectedTone.value) return
        _selectedTone.value = tone
        pageTranslateJob?.cancel()
        _streamingPageTranslation.value = ""
        _translationState.value = AiTaskState.Idle
        viewModelScope.launch { preferencesRepository.setPreferredTone(tone) }
    }

    fun selectSummaryDepth(depth: String) {
        if (depth == _summaryDepth.value) return
        _summaryDepth.value = depth
        viewModelScope.launch { preferencesRepository.setSummaryDepth(depth) }
    }

    fun adjustFontSize(delta: Int) {
        val next = (_bnFontSize.value + delta).coerceIn(13, 24)
        _bnFontSize.value = next
        viewModelScope.launch { preferencesRepository.setBnFontSize(next) }
    }

    fun selectBnFontFamily(family: String) {
        val normalized = if (family.equals("serif", ignoreCase = true)) "serif" else "sans"
        _bnFontFamily.value = normalized
        viewModelScope.launch { preferencesRepository.setBnFontFamily(normalized) }
    }

    fun toggleBnFontFamily() {
        val next = if (_bnFontFamily.value.equals("serif", ignoreCase = true)) "sans" else "serif"
        selectBnFontFamily(next)
    }

    fun selectBnLineHeightMultiplier(multiplier: Float) {
        val clamped = multiplier.coerceIn(1.35f, 2.0f)
        _bnLineHeightMultiplier.value = clamped
        viewModelScope.launch { preferencesRepository.setBnLineHeightMultiplier(clamped) }
    }

    fun cycleBnLineHeight() {
        val current = _bnLineHeightMultiplier.value
        val next = when {
            current < 1.5f -> 1.6f
            current < 1.75f -> 1.85f
            else -> 1.4f
        }
        selectBnLineHeightMultiplier(next)
    }

    fun setEnableAsyncQc(enabled: Boolean) {
        _enableAsyncQc.value = enabled
        viewModelScope.launch { preferencesRepository.setEnableAsyncQc(enabled) }
    }

    fun setReaderPaperMode(mode: String) {
        val normalized = when (mode) {
            "sepia", "night", "paper" -> mode
            else -> "paper"
        }
        _readerPaperMode.value = normalized
        viewModelScope.launch { preferencesRepository.setReaderPaperMode(normalized) }
    }

    fun cycleReaderPaperMode() {
        val next = when (_readerPaperMode.value) {
            "paper" -> "sepia"
            "sepia" -> "night"
            else -> "paper"
        }
        setReaderPaperMode(next)
    }

    fun setPdfPageTurnMode(mode: String) {
        val normalized = if (mode in setOf("scroll", "flip")) mode else "scroll"
        viewModelScope.launch { preferencesRepository.setPdfPageTurnMode(normalized) }
    }

    fun toggleBookmark() {
        val currentBook = book.value ?: return
        val page = _currentPage.value
        val existing = currentBook.bookmarkedPageList().toMutableSet()
        val added = if (existing.contains(page)) {
            existing.remove(page)
            false
        } else {
            existing.add(page)
            true
        }
        viewModelScope.launch {
            bookDao.upsertBook(
                currentBook.copy(
                    bookmarkedPagesCsv = existing.sorted().joinToString(","),
                    updatedAtMillis = System.currentTimeMillis(),
                    pendingSync = true
                )
            )
            _toastMessage.value = if (added) "Bookmarked page ${page + 1}" else "Removed bookmark from page ${page + 1}"
        }
    }

    fun translateCurrentPage(forceRegenerate: Boolean = false) {
        val currentBook = book.value ?: return
        val page = _currentPage.value
        val tone = _selectedTone.value
        val targetTag = effectiveTargetTag
        val sourceTag = effectiveSourceTag
        val glossaryHash = PageAiCacheEntity.computeGlossaryHash(bookId, targetTag, glossaryTerms.value)

        pageTranslateJob?.cancel()
        pageTranslateJob = viewModelScope.launch {
            if (!forceRegenerate) {
                val existing = pageAiCacheDao.getPageCache(bookId, page, targetTag, tone, glossaryHash)
                if (existing != null && existing.banglaTranslation.isNotBlank()) {
                    aiRepository.recordCacheHit()
                    _translationState.value = AiTaskState.Idle
                    return@launch
                }
            }

            aiRepository.recordCacheMiss()
            _streamingPageTranslation.value = ""
            _translationState.value = AiTaskState.Loading

            val prevContext = if (page > 0) {
                pageAiCacheDao.getAnyToneCacheForPage(bookId, page - 1)?.summaryBangla.orEmpty()
            } else ""

            val activeGlossary = glossaryTerms.value.filter {
                it.approved && LanguageRegistry.canonicalize(it.targetLanguage) == LanguageRegistry.canonicalize(targetTag)
            }

            // Text-First Fast Path (2-3x faster on digital PDFs & EPUBs); automatic Vision OCR fallback for scanned PDFs!
            val extractedPageText = _epubSession.value?.getPagePlainText(page)?.trim()
                ?.takeIf { it.isNotBlank() }
                ?: _pdfSession.value?.extractPageTextLayout(page)
                    ?.words
                    ?.joinToString(" ") { it.rawText }
                    ?.trim()
                    .orEmpty()

            // Offline-First Mode: if extracted text is readable and Google ML Kit offline pack is installed, translate 100% on-device!
            if (_translationMode.value == "basic" && BoiPokaAiRepository.isReadableExtractedPageText(extractedPageText)) {
                val mlKitPage = onDeviceTranslator?.translateIfDownloaded(
                    text = extractedPageText,
                    sourceLanguage = sourceTag,
                    targetLanguage = targetTag
                )
                if (mlKitPage != null) {
                    _detectedLanguage.value = LanguageDetector.detect(extractedPageText)
                    val existing = pageAiCacheDao.getPageCache(bookId, page, targetTag, tone, glossaryHash)
                    val cacheId = PageAiCacheEntity.buildId(bookId, page, tone, targetTag, glossaryHash)
                    val updated = (existing ?: PageAiCacheEntity(
                        id = cacheId,
                        bookId = bookId,
                        pageNumber = page,
                        sourceLanguage = mlKitPage.resolvedSourceLanguage,
                        targetLanguage = targetTag,
                        tone = tone,
                        glossaryHash = glossaryHash
                    )).copy(
                        sourceLanguage = mlKitPage.resolvedSourceLanguage,
                        targetLanguage = targetTag,
                        glossaryHash = glossaryHash,
                        englishExcerpt = extractedPageText,
                        banglaTranslation = mlKitPage.translatedText,
                        literaryNotes = "Translated 100% offline via Google ML Kit On-Device pack (${mlKitPage.latencyMs}ms). Switch to Book-Grade AI online for literary polish.",
                        updatedAtMillis = System.currentTimeMillis(),
                        pendingSync = true
                    )
                    pageAiCacheDao.upsertCache(updated)
                    aiRepository.recordCacheHit()
                    _streamingPageTranslation.value = ""
                    _translationState.value = AiTaskState.Idle
                    if (preferences.value.bnAutoPlay && mlKitPage.translatedText.isNotBlank()) {
                        ttsManager.speakForLanguage(mlKitPage.translatedText, targetTag, "page_tr_${page}")
                    }
                    return@launch
                }
            }

            val isDigitalTextPath = BoiPokaAiRepository.isReadableExtractedPageText(extractedPageText)
            val result = if (isDigitalTextPath) {
                aiRepository.translatePageFromTextStream(
                    extractedText = extractedPageText,
                    bookTitle = currentBook.title,
                    pageNumber = page,
                    tone = tone,
                    sourceLanguage = sourceTag,
                    targetLanguage = targetTag,
                    profile = _translationProfile.value,
                    aiSpeed = _aiSpeed.value,
                    previousPageContext = prevContext,
                    glossaryMatches = activeGlossary,
                    onStreamPartial = { liveText ->
                        if (_currentPage.value == page) {
                            _streamingPageTranslation.value = liveText
                        }
                    }
                )
            } else {
                val bitmap = _pdfSession.value?.renderPage(page, targetWidthPx = 1200) { ms ->
                    pdfManager.recordRenderTime(ms)
                } ?: _pageBitmap.value

                if (bitmap == null) {
                    _streamingPageTranslation.value = ""
                    _translationState.value = AiTaskState.Error(
                        if (!currentBook.hasLocalPdf) "This book's PDF file is stored on another device. Re-import the PDF locally to translate new pages."
                        else "Page image is still loading. Please try again in a moment."
                    )
                    return@launch
                }
                _pageBitmap.value = bitmap

                aiRepository.translatePage(
                    pageBitmap = bitmap,
                    bookTitle = currentBook.title,
                    pageNumber = page,
                    tone = tone,
                    sourceLanguage = sourceTag,
                    targetLanguage = targetTag,
                    profile = _translationProfile.value,
                    aiSpeed = _aiSpeed.value,
                    previousPageContext = prevContext,
                    glossaryMatches = activeGlossary
                )
            }

            result.fold(
                onSuccess = { translated ->
                    _streamingPageTranslation.value = ""
                    if (translated.englishExcerpt.isNotBlank()) {
                        _detectedLanguage.value = LanguageDetector.detect(translated.englishExcerpt)
                    }
                    val existing = pageAiCacheDao.getPageCache(bookId, page, targetTag, tone, glossaryHash)
                    val cacheId = PageAiCacheEntity.buildId(bookId, page, tone, targetTag, glossaryHash)
                    val updated = (existing ?: PageAiCacheEntity(
                        id = cacheId,
                        bookId = bookId,
                        pageNumber = page,
                        sourceLanguage = sourceTag,
                        targetLanguage = targetTag,
                        tone = tone,
                        glossaryHash = glossaryHash
                    )).copy(
                        sourceLanguage = _detectedLanguage.value?.language?.takeIf { it != "und" } ?: sourceTag,
                        targetLanguage = targetTag,
                        glossaryHash = glossaryHash,
                        englishExcerpt = translated.englishExcerpt,
                        banglaTranslation = translated.banglaTranslation,
                        literaryNotes = translated.literaryNotes.ifBlank { existing?.literaryNotes.orEmpty() },
                        suggestedWordsJson = if (translated.suggestedWords.isNotEmpty()) {
                            BoiPokaAiRepository.serializeSuggestedWords(translated.suggestedWords)
                        } else {
                            existing?.suggestedWordsJson.orEmpty()
                        },
                        updatedAtMillis = System.currentTimeMillis(),
                        pendingSync = true
                    )
                    pageAiCacheDao.upsertCache(updated)
                    preferencesRepository.recordAiCallToday()
                    _translationState.value = AiTaskState.Idle
                    if (preferences.value.bnAutoPlay && translated.banglaTranslation.isNotBlank()) {
                        ttsManager.speakForLanguage(translated.banglaTranslation, targetTag, "page_tr_${page}")
                    }
                    if (isDigitalTextPath && translated.literaryNotes.isBlank() && translated.suggestedWords.isEmpty()) {
                        pageNotesJob?.cancel()
                        pageNotesJob = viewModelScope.launch {
                            aiRepository.extractPageNotesAndVocab(
                                sourceText = extractedPageText,
                                translatedText = translated.banglaTranslation,
                                bookTitle = currentBook.title,
                                pageNumber = page,
                                targetLanguage = targetTag
                            ).onSuccess { (notes, words) ->
                                if (notes.isNotBlank() || words.isNotEmpty()) {
                                    val latest = pageAiCacheDao.getPageCache(bookId, page, targetTag, tone, glossaryHash)
                                    if (latest != null) {
                                        pageAiCacheDao.upsertCache(
                                            latest.copy(
                                                literaryNotes = notes.ifBlank { latest.literaryNotes },
                                                suggestedWordsJson = if (words.isNotEmpty()) {
                                                    BoiPokaAiRepository.serializeSuggestedWords(words)
                                                } else {
                                                    latest.suggestedWordsJson
                                                },
                                                updatedAtMillis = System.currentTimeMillis(),
                                                pendingSync = true
                                            )
                                        )
                                    }
                                }
                            }
                        }
                    }
                    if (preferences.value.autoPreTranslateNextPage) {
                        scheduleNextPagePreTranslate(page + 1)
                    }
                },
                onFailure = { error ->
                    _streamingPageTranslation.value = ""
                    // Hybrid automatic offline fallback for full-page translation when offline/quota-limited
                    if (BoiPokaAiRepository.isReadableExtractedPageText(extractedPageText)) {
                        val mlKitFallback = onDeviceTranslator?.translateIfDownloaded(
                            text = extractedPageText,
                            sourceLanguage = sourceTag,
                            targetLanguage = targetTag
                        )
                        if (mlKitFallback != null) {
                            _detectedLanguage.value = LanguageDetector.detect(extractedPageText)
                            val existing = pageAiCacheDao.getPageCache(bookId, page, targetTag, tone, glossaryHash)
                            val cacheId = PageAiCacheEntity.buildId(bookId, page, tone, targetTag, glossaryHash)
                            val updated = (existing ?: PageAiCacheEntity(
                                id = cacheId,
                                bookId = bookId,
                                pageNumber = page,
                                sourceLanguage = mlKitFallback.resolvedSourceLanguage,
                                targetLanguage = targetTag,
                                tone = tone,
                                glossaryHash = glossaryHash
                            )).copy(
                                sourceLanguage = mlKitFallback.resolvedSourceLanguage,
                                targetLanguage = targetTag,
                                glossaryHash = glossaryHash,
                                englishExcerpt = extractedPageText,
                                banglaTranslation = mlKitFallback.translatedText,
                                literaryNotes = "Online AI unavailable — translated offline via Google ML Kit On-Device pack (${mlKitFallback.latencyMs}ms).",
                                updatedAtMillis = System.currentTimeMillis(),
                                pendingSync = true
                            )
                            pageAiCacheDao.upsertCache(updated)
                            aiRepository.recordCacheHit()
                            aiRepository.reportProviderFallbackStatus(
                                "অনলাইন AI কোটা পূর্ণ বা অফলাইন — Google ML Kit অফলাইন অনুবাদক ব্যবহার করা হচ্ছে।"
                            )
                            _translationState.value = AiTaskState.Idle
                            if (preferences.value.bnAutoPlay && mlKitFallback.translatedText.isNotBlank()) {
                                ttsManager.speakForLanguage(mlKitFallback.translatedText, targetTag, "page_tr_${page}")
                            }
                            return@launch
                        }
                    }
                    _translationState.value = AiTaskState.Error(
                        error.localizedMessage ?: "Failed to translate page."
                    )
                }
            )
        }
    }

    fun summarizeCurrentPage(forceRegenerate: Boolean = false) {
        val currentBook = book.value ?: return
        val page = _currentPage.value
        val tone = _selectedTone.value
        val targetTag = effectiveTargetTag
        val depth = _summaryDepth.value
        val glossaryHash = PageAiCacheEntity.computeGlossaryHash(bookId, targetTag, glossaryTerms.value)

        summaryJob?.cancel()
        summaryJob = viewModelScope.launch {
            if (!forceRegenerate) {
                val existing = anyTonePageSummaryCache.value
                if (existing != null && existing.summaryBangla.isNotBlank() && existing.summaryDepth == depth) {
                    aiRepository.recordCacheHit()
                    _summaryState.value = AiTaskState.Idle
                    return@launch
                }
            }

            aiRepository.recordCacheMiss()
            _summaryState.value = AiTaskState.Loading

            // Text-First Fast Path (supports both EPUB and digital PDFs; automatic Vision OCR fallback for scanned PDFs)
            val extractedPageText = _epubSession.value?.getPagePlainText(page)?.trim()
                ?.takeIf { it.isNotBlank() }
                ?: _pdfSession.value?.extractPageTextLayout(page)
                    ?.words
                    ?.joinToString(" ") { it.rawText }
                    ?.trim()
                    .orEmpty()

            val result = if (BoiPokaAiRepository.isReadableExtractedPageText(extractedPageText)) {
                aiRepository.summarizePageFromText(
                    extractedText = extractedPageText,
                    bookTitle = currentBook.title,
                    pageNumber = page,
                    targetLanguage = targetTag,
                    depth = depth,
                    aiSpeed = _aiSpeed.value
                )
            } else {
                val bitmap = _pdfSession.value?.renderPage(page, targetWidthPx = 1200) { ms ->
                    pdfManager.recordRenderTime(ms)
                } ?: _pageBitmap.value

                if (bitmap == null) {
                    _summaryState.value = AiTaskState.Error(
                        if (!currentBook.hasLocalBookFile) "Book file not stored on this device. Re-import the PDF/EPUB locally to summarize new pages."
                        else "Page content is still loading. Please wait a moment."
                    )
                    return@launch
                }
                _pageBitmap.value = bitmap

                aiRepository.summarizePage(
                    pageBitmap = bitmap,
                    bookTitle = currentBook.title,
                    pageNumber = page,
                    targetLanguage = targetTag,
                    depth = depth,
                    aiSpeed = _aiSpeed.value
                )
            }
            result.fold(
                onSuccess = { summary ->
                    val existing = pageAiCacheDao.getPageCache(bookId, page, targetTag, tone, glossaryHash)
                    val cacheId = PageAiCacheEntity.buildId(bookId, page, tone, targetTag, glossaryHash)
                    val updated = (existing ?: PageAiCacheEntity(
                        id = cacheId,
                        bookId = bookId,
                        pageNumber = page,
                        sourceLanguage = effectiveSourceTag,
                        targetLanguage = targetTag,
                        tone = tone,
                        glossaryHash = glossaryHash
                    )).copy(
                        glossaryHash = glossaryHash,
                        summaryHeadline = summary.headlineBangla,
                        summaryBangla = summary.summaryBangla,
                        summaryDepth = depth,
                        summaryMood = summary.mood,
                        keyPointsJson = BoiPokaAiRepository.serializeKeyPoints(summary.keyPointsBangla),
                        keyConceptsJson = BoiPokaAiRepository.serializeKeyPoints(summary.keyConcepts),
                        englishTakeaway = summary.englishTakeaway,
                        updatedAtMillis = System.currentTimeMillis(),
                        pendingSync = true
                    )
                    pageAiCacheDao.upsertCache(updated)
                    preferencesRepository.recordAiCallToday()
                    _summaryState.value = AiTaskState.Idle
                },
                onFailure = { error ->
                    _summaryState.value = AiTaskState.Error(
                        error.localizedMessage ?: "Failed to summarize page."
                    )
                }
            )
        }
    }

    /**
     * Full BoiPoka Studio v13 lookup pipeline for a word, phrase, or passage:
     * 1) Auto-detects language (11 scripts + 24 languages)
     * 2) Same-language short-circuit
     * 3) Genuine offline dictionary & saved wordbook first, then Book-Grade / Fast Firebase AI Logic
     * 4) Optional background TQC review pass (max 1 auto pass)
     */
    fun lookupText(
        queryText: String,
        contextSnippet: String = "",
        simplify: Boolean = false,
        forceRefresh: Boolean = false
    ) {
        val trimmed = PdfBookSession.normalizeLeadingDropCapText(queryText.trim())
        if (trimmed.isBlank()) return
        val normalizedContext = PdfBookSession.normalizeLeadingDropCapText(contextSnippet.trim())

        // Cancel any previous in-flight lookup and advance sequence token so stale callbacks are ignored
        val reqId = ++lookupRequestSeq
        lookupJob?.cancel()
        _activeLookup.value = null
        _streamingLookupText.value = ""

        val title = book.value?.title ?: "Personal Reading"
        val targetTag = effectiveTargetTag

        val detected = LanguageDetector.detect(trimmed)
        _detectedLanguage.value = detected

        val resolvedSource = if (_sourceLanguage.value == LanguageRegistry.AUTO) {
            detected.language.takeIf { it !in setOf("und", "mixed", "auto") } ?: "en"
        } else {
            effectiveSourceTag
        }

        // Same-language short-circuit
        if (LanguageRegistry.isSameLanguage(resolvedSource, targetTag)) {
            val item = LookupCardItem(
                id = UUID.randomUUID().toString(),
                queryText = trimmed,
                sourceLanguage = resolvedSource,
                targetLanguage = targetTag,
                translatedText = trimmed,
                literaryNote = "Source and target languages are both ${LanguageRegistry.displayName(targetTag)} — no translation needed.",
                engineLabel = "Same Language",
                sameLanguageNotice = true
            )
            _activeLookup.value = item
            prependHistory(item)
            _lookupState.value = AiTaskState.Idle
            return
        }

        // Instant / Offline-First Mode: 0ms Offline Dictionary & Saved Wordbook first, then Fast Firebase AI Logic
        if (_translationMode.value == "basic" && !simplify) {
            val offline = OfflineDictionary.lookup(trimmed, resolvedSource, targetTag)
            if (offline != null) {
                aiRepository.recordCacheHit()
                val item = LookupCardItem(
                    id = UUID.randomUUID().toString(),
                    queryText = trimmed,
                    sourceLanguage = resolvedSource,
                    targetLanguage = targetTag,
                    translatedText = offline.translation,
                    coreMeanings = offline.translation.split(",").map { it.trim() }.filter { it.isNotBlank() },
                    partOfSpeech = offline.partOfSpeech,
                    pronunciation = "",
                    literaryNote = offline.definition,
                    contextSentence = contextSnippet.trim(),
                    engineLabel = "Offline Dictionary",
                    latencyMs = 1L
                )
                _activeLookup.value = item
                prependHistory(item)
                _lookupState.value = AiTaskState.Idle
                if (preferences.value.bnAutoPlay) {
                    ttsManager.speakForLanguage(item.translatedText, targetTag, "lk_${item.id}")
                }
                return
            }

            lookupJob = viewModelScope.launch {
                _lookupState.value = AiTaskState.Loading
                val savedWord = wordDao.findByWordAndTarget(trimmed, targetTag)
                if (savedWord != null) {
                    aiRepository.recordCacheHit()
                    val item = LookupCardItem(
                        id = UUID.randomUUID().toString(),
                        queryText = trimmed,
                        sourceLanguage = resolvedSource,
                        targetLanguage = targetTag,
                        translatedText = savedWord.banglaMeaning,
                        coreMeanings = savedWord.banglaMeaning.split(",").map { it.trim() }.filter { it.isNotBlank() },
                        partOfSpeech = savedWord.partOfSpeech,
                        pronunciation = savedWord.pronunciation,
                        literaryNote = savedWord.literaryNote.ifBlank { "Loaded offline from your saved Wordbook." },
                        contextSentence = contextSnippet.trim().ifBlank { savedWord.contextSentence },
                        engineLabel = "Saved Wordbook (Offline)",
                        latencyMs = 1L
                    )
                    _activeLookup.value = item
                    prependHistory(item)
                    _lookupState.value = AiTaskState.Idle
                    if (preferences.value.bnAutoPlay) {
                        ttsManager.speakForLanguage(item.translatedText, targetTag, "lk_${item.id}")
                    }
                    return@launch
                }

                // Try Google ML Kit On-Device Neural Translation (full sentences & paragraphs 100% offline!)
                val mlKitOffline = onDeviceTranslator?.translateIfDownloaded(
                    text = trimmed,
                    sourceLanguage = resolvedSource,
                    targetLanguage = targetTag
                )
                if (mlKitOffline != null) {
                    aiRepository.recordCacheHit()
                    val item = LookupCardItem(
                        id = UUID.randomUUID().toString(),
                        queryText = trimmed,
                        sourceLanguage = mlKitOffline.resolvedSourceLanguage,
                        targetLanguage = targetTag,
                        translatedText = mlKitOffline.translatedText,
                        coreMeanings = listOf(mlKitOffline.translatedText),
                        partOfSpeech = if (trimmed.contains(' ')) "passage" else "term",
                        pronunciation = "",
                        literaryNote = "Translated 100% offline via Google ML Kit on-device pack (${mlKitOffline.latencyMs}ms). Switch to Book-Grade AI for deep literary nuance.",
                        contextSentence = contextSnippet.trim(),
                        engineLabel = "ML Kit On-Device (Offline)",
                        latencyMs = mlKitOffline.latencyMs
                    )
                    _activeLookup.value = item
                    prependHistory(item)
                    _lookupState.value = AiTaskState.Idle
                    if (preferences.value.bnAutoPlay && item.translatedText.isNotBlank()) {
                        ttsManager.speakForLanguage(item.translatedText, targetTag, "lk_${item.id}")
                    }
                    return@launch
                }

                val fastResult = aiRepository.lookupWordOrPassage(
                    queryText = trimmed,
                    contextSentence = normalizedContext,
                    bookTitle = title,
                    sourceLanguage = resolvedSource,
                    targetLanguage = targetTag,
                    profile = _translationProfile.value,
                    simplify = false,
                    aiSpeed = "fast",
                    forceRefresh = forceRefresh,
                    onStreamPartial = { liveText ->
                        if (lookupRequestSeq == reqId) {
                            _streamingLookupText.value = liveText
                        }
                    }
                )
                if (lookupRequestSeq != reqId) return@launch
                _streamingLookupText.value = ""
                fastResult.fold(
                    onSuccess = { res ->
                        val item = LookupCardItem(
                            id = UUID.randomUUID().toString(),
                            queryText = trimmed,
                            sourceLanguage = resolvedSource,
                            targetLanguage = targetTag,
                            translatedText = res.translatedText,
                            coreMeanings = res.coreMeanings,
                            partOfSpeech = res.partOfSpeech,
                            pronunciation = res.pronunciation,
                            literaryNote = res.literaryNote.ifBlank {
                                "Fast AI online translation. Switch to Book-Grade AI for deep literary nuance."
                            },
                            contextSentence = normalizedContext,
                            engineLabel = "Fast AI (Online)",
                            latencyMs = res.latencyMs
                        )
                        _activeLookup.value = item
                        prependHistory(item)
                        _lookupState.value = AiTaskState.Idle
                        if (res.latencyMs > 2L) {
                            preferencesRepository.recordAiCallToday()
                        }
                        if (preferences.value.bnAutoPlay) {
                            ttsManager.speakForLanguage(item.translatedText, targetTag, "lk_${item.id}")
                        }
                    },
                    onFailure = { err ->
                        val detail = err.localizedMessage?.takeIf { it.isNotBlank() }
                            ?: OfflineDictionary.INTERNET_REQUIRED_MESSAGE
                        _lookupState.value = AiTaskState.Error(
                            "$detail (অফলাইনে দ্রুত অনুবাদের জন্য Settings → AI & Translation থেকে ৩০ MB প্যাক ডাউনলোড করুন।)"
                        )
                    }
                )
            }
            return
        }

        lookupJob = viewModelScope.launch {
            _lookupState.value = AiTaskState.Loading
            val matchingGlossary = QualityEngine.findMatchingGlossary(
                sourceText = trimmed,
                sourceLanguage = resolvedSource,
                targetLanguage = targetTag,
                documentId = bookId,
                entries = glossaryTerms.value
            )

            val result = aiRepository.lookupWordOrPassage(
                queryText = trimmed,
                contextSentence = normalizedContext,
                bookTitle = title,
                sourceLanguage = resolvedSource,
                targetLanguage = targetTag,
                profile = _translationProfile.value,
                simplify = simplify,
                aiSpeed = _aiSpeed.value,
                glossaryMatches = matchingGlossary,
                forceRefresh = forceRefresh,
                onStreamPartial = { liveText ->
                    if (lookupRequestSeq == reqId) {
                        _streamingLookupText.value = liveText
                    }
                }
            )
            if (lookupRequestSeq != reqId) return@launch

            result.fold(
                onSuccess = { res ->
                    _streamingLookupText.value = ""
                    val runAutoQc = _enableAsyncQc.value && !simplify && trimmed.contains(' ')
                    val qcInit = QcRecord(
                        sourceText = trimmed,
                        initialTranslation = res.translatedText,
                        sourceLanguage = resolvedSource,
                        targetLanguage = targetTag,
                        reviewStatus = if (runAutoQc) "pending" else "disabled"
                    )
                    val item = LookupCardItem(
                        id = UUID.randomUUID().toString(),
                        queryText = trimmed,
                        sourceLanguage = resolvedSource,
                        targetLanguage = targetTag,
                        translatedText = res.translatedText,
                        coreMeanings = res.coreMeanings,
                        partOfSpeech = res.partOfSpeech,
                        pronunciation = res.pronunciation,
                        literaryNote = res.literaryNote,
                        contextSentence = res.contextSentence,
                        engineLabel = if (simplify) "Book-Grade AI • Simplified" else "Book-Grade AI",
                        latencyMs = res.latencyMs,
                        qcRecord = qcInit
                    )
                    _activeLookup.value = item
                    prependHistory(item)
                    _lookupState.value = AiTaskState.Idle
                    if (res.latencyMs > 2L) {
                        preferencesRepository.recordAiCallToday()
                    }

                    if (preferences.value.bnAutoPlay && res.translatedText.isNotBlank()) {
                        ttsManager.speakForLanguage(res.translatedText, targetTag, "lk_${item.id}")
                    }

                    if (runAutoQc) {
                        runQcReviewInternal(item, matchingGlossary, isManualRetry = false)
                    }
                },
                onFailure = { err ->
                    _streamingLookupText.value = ""
                    // Hybrid automatic offline fallback: ML Kit On-Device -> Offline Dictionary
                    val mlKitFallback = onDeviceTranslator?.translateIfDownloaded(
                        text = trimmed,
                        sourceLanguage = resolvedSource,
                        targetLanguage = targetTag
                    )
                    if (mlKitFallback != null) {
                        aiRepository.recordCacheHit()
                        val item = LookupCardItem(
                            id = UUID.randomUUID().toString(),
                            queryText = trimmed,
                            sourceLanguage = mlKitFallback.resolvedSourceLanguage,
                            targetLanguage = targetTag,
                            translatedText = mlKitFallback.translatedText,
                            coreMeanings = listOf(mlKitFallback.translatedText),
                            partOfSpeech = if (trimmed.contains(' ')) "passage" else "term",
                            pronunciation = "",
                            literaryNote = "Online AI unreachable — translated offline via Google ML Kit On-Device pack (${mlKitFallback.latencyMs}ms).",
                            contextSentence = contextSnippet.trim(),
                            engineLabel = "ML Kit On-Device (Offline)",
                            latencyMs = mlKitFallback.latencyMs
                        )
                        _activeLookup.value = item
                        prependHistory(item)
                        aiRepository.reportProviderFallbackStatus(
                            "অনলাইন AI কোটা পূর্ণ বা অফলাইন — Google ML Kit অফলাইন অনুবাদক ব্যবহার করা হচ্ছে।"
                        )
                        _lookupState.value = AiTaskState.Idle
                        if (preferences.value.bnAutoPlay && item.translatedText.isNotBlank()) {
                            ttsManager.speakForLanguage(item.translatedText, targetTag, "lk_${item.id}")
                        }
                        return@launch
                    }
                    val offlineDict = OfflineDictionary.lookup(trimmed, resolvedSource, targetTag)
                    if (offlineDict != null) {
                        aiRepository.recordCacheHit()
                        val item = LookupCardItem(
                            id = UUID.randomUUID().toString(),
                            queryText = trimmed,
                            sourceLanguage = resolvedSource,
                            targetLanguage = targetTag,
                            translatedText = offlineDict.translation,
                            coreMeanings = offlineDict.translation.split(",").map { it.trim() }.filter { it.isNotBlank() },
                            partOfSpeech = offlineDict.partOfSpeech,
                            pronunciation = "",
                            literaryNote = "${offlineDict.definition} (Offline Dictionary fallback)",
                            contextSentence = contextSnippet.trim(),
                            engineLabel = "Offline Dictionary",
                            latencyMs = 1L
                        )
                        _activeLookup.value = item
                        prependHistory(item)
                        _lookupState.value = AiTaskState.Idle
                        return@launch
                    }
                    _lookupState.value = AiTaskState.Error(err.localizedMessage ?: "Lookup failed.")
                }
            )
        }
    }

    fun simplifyActiveLookup() {
        val sel = _activePdfSelection.value
        val active = _activeLookup.value
        val query = sel?.selectedText?.takeIf { it.isNotBlank() } ?: active?.queryText ?: return
        val ctx = sel?.contextSentence?.takeIf { it.isNotBlank() } ?: active?.contextSentence.orEmpty()
        lookupText(query, ctx, simplify = true, forceRefresh = true)
    }

    fun retranslateActiveLookup() {
        val sel = _activePdfSelection.value
        val active = _activeLookup.value
        val query = sel?.selectedText?.takeIf { it.isNotBlank() } ?: active?.queryText ?: return
        val ctx = sel?.contextSentence?.takeIf { it.isNotBlank() } ?: active?.contextSentence.orEmpty()
        lookupText(query, ctx, simplify = false, forceRefresh = true)
    }

    fun selectHistoryItem(item: LookupCardItem) {
        _activeLookup.value = item
        _lookupState.value = AiTaskState.Idle
    }

    fun clearLookupResult() {
        _activeLookup.value = null
        _lookupState.value = AiTaskState.Idle
    }

    // --- Translation Quality Control (TQC) Actions ---

    fun retryQcReview() {
        val active = _activeLookup.value ?: return
        val record = active.qcRecord ?: return
        if (record.locked || record.approved) {
            _toastMessage.value = "Unlock or unapprove this translation before re-running QC."
            return
        }
        viewModelScope.launch {
            val matchingGlossary = QualityEngine.findMatchingGlossary(
                sourceText = active.queryText,
                sourceLanguage = active.sourceLanguage,
                targetLanguage = active.targetLanguage,
                documentId = bookId,
                entries = glossaryTerms.value
            )
            runQcReviewInternal(active, matchingGlossary, isManualRetry = true)
        }
    }

    private suspend fun runQcReviewInternal(
        item: LookupCardItem,
        glossaryMatches: List<GlossaryEntity>,
        isManualRetry: Boolean
    ) {
        val record = item.qcRecord ?: return
        if (record.locked || record.approved) return
        if (!isManualRetry && record.autoPassesCompleted >= 1) return

        _qcReviewing.value = true
        val reviewRes = aiRepository.reviewTranslationQuality(
            sourceText = item.queryText,
            initialTranslation = record.initialTranslation,
            sourceLanguage = item.sourceLanguage,
            targetLanguage = item.targetLanguage,
            profile = _translationProfile.value,
            glossaryMatches = glossaryMatches
        )
        reviewRes.onSuccess { res ->
            val updatedQc = QualityEngine.applyReview(
                record = record,
                reviewedTranslation = res.reviewedTranslation,
                hasGenuineError = res.hasGenuineError,
                needsHumanReview = res.needsHumanReview,
                correctionType = res.correctionType,
                scoreResult = res.scoreResult,
                notes = res.notes,
                isManualRetry = isManualRetry
            )
            updateActiveQcRecord(item.id, updatedQc)
        }
        _qcReviewing.value = false
    }

    fun acceptQcCorrection() {
        val active = _activeLookup.value ?: return
        val qc = active.qcRecord ?: return
        if (qc.reviewedTranslation.isBlank()) return
        val updated = qc.copy(activeVariant = "reviewed", reviewStatus = "verified")
        updateActiveQcRecord(active.id, updated)
        _toastMessage.value = "Accepted QC reviewed translation."
    }

    fun rejectQcCorrection() {
        val active = _activeLookup.value ?: return
        val qc = active.qcRecord ?: return
        val updated = qc.copy(activeVariant = "initial", reviewStatus = "rejected")
        updateActiveQcRecord(active.id, updated)
        _toastMessage.value = "Kept initial translation."
    }

    fun useQcVariant(variant: String) {
        val active = _activeLookup.value ?: return
        val qc = active.qcRecord ?: return
        updateActiveQcRecord(active.id, qc.copy(activeVariant = variant))
    }

    fun saveManualQcEdit(manualText: String) {
        val active = _activeLookup.value ?: return
        val qc = active.qcRecord ?: return
        val clean = manualText.trim()
        if (clean.isBlank()) return
        val updated = qc.copy(
            manualTranslation = clean,
            activeVariant = "manual",
            approved = true,
            reviewStatus = "verified"
        )
        updateActiveQcRecord(active.id, updated)
        _toastMessage.value = "Saved & approved manual edit."
    }

    fun toggleQcApprove() {
        val active = _activeLookup.value ?: return
        val qc = active.qcRecord ?: return
        val nextApproved = !qc.approved
        updateActiveQcRecord(active.id, qc.copy(approved = nextApproved))
        _toastMessage.value = if (nextApproved) "Marked translation as Human-Approved." else "Approval removed."
    }

    fun toggleQcLock() {
        val active = _activeLookup.value ?: return
        val qc = active.qcRecord ?: return
        val nextLocked = !qc.locked
        updateActiveQcRecord(active.id, qc.copy(locked = nextLocked))
        _toastMessage.value = if (nextLocked) "Locked translation against auto-overwrites." else "Unlocked translation."
    }

    private fun updateActiveQcRecord(itemId: String, updatedQc: QcRecord) {
        val display = updatedQc.displayTranslation()
        _activeLookup.value?.let { cur ->
            if (cur.id == itemId) {
                _activeLookup.value = cur.copy(translatedText = display, qcRecord = updatedQc)
            }
        }
        _recentLookups.value = _recentLookups.value.map { hist ->
            if (hist.id == itemId) hist.copy(translatedText = display, qcRecord = updatedQc) else hist
        }
    }

    // --- Document Glossary Actions ---

    fun addGlossaryTerm(
        sourceTerm: String,
        targetTerm: String,
        notes: String = "",
        isGlobal: Boolean = false,
        locked: Boolean = true
    ) {
        val src = sourceTerm.trim()
        val tgt = targetTerm.trim()
        if (src.isBlank() || tgt.isBlank()) return
        val srcLang = if (_sourceLanguage.value == LanguageRegistry.AUTO) {
            _detectedLanguage.value?.language?.takeIf { it !in setOf("und", "mixed") } ?: "en"
        } else {
            effectiveSourceTag
        }
        val tgtLang = effectiveTargetTag

        viewModelScope.launch {
            val entity = GlossaryEntity(
                id = "gloss_${UUID.randomUUID().toString().replace("-", "").take(16)}",
                documentId = if (isGlobal) "global" else bookId,
                sourceTerm = src.take(120),
                targetTerm = tgt.take(240),
                sourceLanguage = srcLang,
                targetLanguage = tgtLang,
                notes = notes.trim().take(500),
                approved = true,
                locked = locked,
                updatedAtMillis = System.currentTimeMillis(),
                pendingSync = true
            )
            glossaryDao.upsertGlossary(entity)
            _toastMessage.value = "Added glossary rule: $src → $tgt"
        }
    }

    fun toggleGlossaryApprove(entry: GlossaryEntity) {
        viewModelScope.launch {
            glossaryDao.upsertGlossary(
                entry.copy(
                    approved = !entry.approved,
                    updatedAtMillis = System.currentTimeMillis(),
                    pendingSync = true
                )
            )
        }
    }

    fun toggleGlossaryLock(entry: GlossaryEntity) {
        viewModelScope.launch {
            glossaryDao.upsertGlossary(
                entry.copy(
                    locked = !entry.locked,
                    updatedAtMillis = System.currentTimeMillis(),
                    pendingSync = true
                )
            )
        }
    }

    fun deleteGlossaryTerm(entry: GlossaryEntity) {
        viewModelScope.launch {
            glossaryDao.deleteGlossaryById(entry.id)
            if (com.example.data.cloud.safeCurrentFirebaseUser() != null) {
                cloudSyncRepository.deleteCloudGlossary(entry.id)
            }
            _toastMessage.value = "Removed glossary term \"${entry.sourceTerm}\"."
        }
    }

    fun exportGlossaryJson(): String {
        val arr = JSONArray()
        glossaryTerms.value.forEach { g ->
            arr.put(
                JSONObject().apply {
                    put("documentId", g.documentId)
                    put("sourceTerm", g.sourceTerm)
                    put("targetTerm", g.targetTerm)
                    put("sourceLanguage", g.sourceLanguage)
                    put("targetLanguage", g.targetLanguage)
                    put("notes", g.notes)
                    put("approved", g.approved)
                    put("locked", g.locked)
                }
            )
        }
        return arr.toString(2)
    }

    // --- Wordbook, Multi-Color Highlight & Personal Note Save ---

    fun saveSuggestedWord(
        suggested: SuggestedWord,
        highlightColor: String = "",
        personalNote: String = "",
        startWordIndex: Int = -1,
        endWordIndex: Int = -1,
        pageIndexOverride: Int? = null
    ) {
        val currentBook = book.value
        val tgtLang = effectiveTargetTag
        val srcLang = if (_sourceLanguage.value == LanguageRegistry.AUTO) {
            _detectedLanguage.value?.language?.takeIf { it !in setOf("und", "mixed") } ?: "en"
        } else {
            effectiveSourceTag
        }
        val cleanWord = suggested.word.trim().take(120)
        if (cleanWord.isBlank()) return

        viewModelScope.launch {
            val duplicate = wordDao.findByWordAndTarget(cleanWord, tgtLang)
            val now = System.currentTimeMillis()
            val resolvedMeaning = suggested.banglaMeaning.ifBlank {
                duplicate?.banglaMeaning?.takeIf { it.isNotBlank() } ?: cleanWord
            }.take(500)
            val resolvedHighlight = highlightColor.ifBlank { duplicate?.highlightColor.orEmpty() }
            val resolvedPersonalNote = personalNote.ifBlank { duplicate?.personalNote.orEmpty() }.take(1000)
            val resolvedPage = pageIndexOverride ?: _currentPage.value
            val resolvedStartIdx = if (startWordIndex >= 0) startWordIndex else (duplicate?.startWordIndex ?: -1)
            val resolvedEndIdx = if (endWordIndex >= 0) endWordIndex else (duplicate?.endWordIndex ?: -1)

            val entry = if (duplicate != null) {
                duplicate.copy(
                    banglaMeaning = resolvedMeaning,
                    literaryNote = suggested.literaryNote.ifBlank { duplicate.literaryNote },
                    contextSentence = suggested.contextSentence.ifBlank { duplicate.contextSentence },
                    pronunciation = suggested.pronunciation.ifBlank { duplicate.pronunciation },
                    pageNumber = resolvedPage,
                    sourceLanguage = srcLang,
                    targetLanguage = tgtLang,
                    highlightColor = resolvedHighlight,
                    personalNote = resolvedPersonalNote,
                    startWordIndex = resolvedStartIdx,
                    endWordIndex = resolvedEndIdx,
                    updatedAtMillis = now,
                    pendingSync = true
                )
            } else {
                WordEntryEntity(
                    id = "word_${UUID.randomUUID().toString().replace("-", "").take(16)}",
                    bookId = bookId,
                    bookTitle = currentBook?.title ?: "Personal Reading",
                    word = cleanWord,
                    partOfSpeech = suggested.partOfSpeech,
                    banglaMeaning = resolvedMeaning,
                    literaryNote = suggested.literaryNote,
                    contextSentence = suggested.contextSentence,
                    pronunciation = suggested.pronunciation,
                    pageNumber = resolvedPage,
                    sourceLanguage = srcLang,
                    targetLanguage = tgtLang,
                    masteryLevel = 0,
                    reviewCount = 0,
                    easeFactor = 2.5,
                    nextReviewAtMillis = now,
                    starred = false,
                    updatedAtMillis = now,
                    pendingSync = true,
                    highlightColor = resolvedHighlight,
                    personalNote = resolvedPersonalNote,
                    startWordIndex = resolvedStartIdx,
                    endWordIndex = resolvedEndIdx
                )
            }
            wordDao.upsertWord(entry)
            _toastMessage.value = "Saved \"$cleanWord\" (${LanguageRegistry.shortPillCode(srcLang)} → ${LanguageRegistry.shortPillCode(tgtLang)})"
        }
    }

    fun saveActiveLookupToWordbook() {
        val sel = _activePdfSelection.value
        val item = _activeLookup.value
        val wordText = (sel?.selectedText?.takeIf { it.isNotBlank() } ?: item?.queryText).orEmpty().trim()
        if (wordText.isBlank()) return
        val existingEntry = savedWordsForBook.value.firstOrNull {
            it.word.equals(wordText, ignoreCase = true)
        }
        saveSuggestedWord(
            suggested = SuggestedWord(
                word = wordText.take(120),
                partOfSpeech = item?.partOfSpeech.orEmpty(),
                banglaMeaning = item?.translatedText?.take(500).orEmpty(),
                literaryNote = item?.literaryNote.orEmpty(),
                contextSentence = (sel?.contextSentence?.takeIf { it.isNotBlank() } ?: item?.contextSentence).orEmpty(),
                pronunciation = item?.pronunciation.orEmpty()
            ),
            highlightColor = existingEntry?.highlightColor.orEmpty(),
            personalNote = existingEntry?.personalNote.orEmpty(),
            startWordIndex = sel?.startWordIndex ?: -1,
            endWordIndex = sel?.endWordIndex ?: -1,
            pageIndexOverride = sel?.pageIndex ?: _currentPage.value
        )
    }

    fun saveHighlightForActiveSelection(colorKey: String) {
        val sel = _activePdfSelection.value
        val item = _activeLookup.value
        val wordText = (sel?.selectedText?.takeIf { it.isNotBlank() } ?: item?.queryText).orEmpty().trim()
        if (wordText.isBlank()) return
        val existingEntry = savedWordsForBook.value.firstOrNull {
            it.word.equals(wordText, ignoreCase = true)
        }
        val normalizedColor = colorKey.trim().lowercase()
        saveSuggestedWord(
            suggested = SuggestedWord(
                word = wordText.take(120),
                partOfSpeech = item?.partOfSpeech ?: existingEntry?.partOfSpeech.orEmpty(),
                banglaMeaning = (item?.translatedText?.takeIf { it.isNotBlank() } ?: existingEntry?.banglaMeaning ?: wordText).take(500),
                literaryNote = item?.literaryNote ?: existingEntry?.literaryNote.orEmpty(),
                contextSentence = (sel?.contextSentence?.takeIf { it.isNotBlank() } ?: item?.contextSentence ?: existingEntry?.contextSentence).orEmpty(),
                pronunciation = item?.pronunciation ?: existingEntry?.pronunciation.orEmpty()
            ),
            highlightColor = normalizedColor,
            personalNote = existingEntry?.personalNote.orEmpty(),
            startWordIndex = sel?.startWordIndex ?: existingEntry?.startWordIndex ?: -1,
            endWordIndex = sel?.endWordIndex ?: existingEntry?.endWordIndex ?: -1,
            pageIndexOverride = sel?.pageIndex ?: _currentPage.value
        )
        _toastMessage.value = "Applied ${normalizedColor.replaceFirstChar { it.uppercase() }} highlight"
    }

    fun savePersonalNoteForActiveSelection(noteText: String, colorKey: String = "") {
        val sel = _activePdfSelection.value
        val item = _activeLookup.value
        val wordText = (sel?.selectedText?.takeIf { it.isNotBlank() } ?: item?.queryText).orEmpty().trim()
        if (wordText.isBlank()) return
        val existingEntry = savedWordsForBook.value.firstOrNull {
            it.word.equals(wordText, ignoreCase = true)
        }
        val resolvedColor = colorKey.ifBlank { existingEntry?.highlightColor ?: "amber" }
        saveSuggestedWord(
            suggested = SuggestedWord(
                word = wordText.take(120),
                partOfSpeech = item?.partOfSpeech ?: existingEntry?.partOfSpeech.orEmpty(),
                banglaMeaning = (item?.translatedText?.takeIf { it.isNotBlank() } ?: existingEntry?.banglaMeaning ?: wordText).take(500),
                literaryNote = item?.literaryNote ?: existingEntry?.literaryNote.orEmpty(),
                contextSentence = (sel?.contextSentence?.takeIf { it.isNotBlank() } ?: item?.contextSentence ?: existingEntry?.contextSentence).orEmpty(),
                pronunciation = item?.pronunciation ?: existingEntry?.pronunciation.orEmpty()
            ),
            highlightColor = resolvedColor,
            personalNote = noteText.trim(),
            startWordIndex = sel?.startWordIndex ?: existingEntry?.startWordIndex ?: -1,
            endWordIndex = sel?.endWordIndex ?: existingEntry?.endWordIndex ?: -1,
            pageIndexOverride = sel?.pageIndex ?: _currentPage.value
        )
        _toastMessage.value = "Saved personal note to Wordbook"
    }

    // --- Multilingual TTS ---

    fun speakTarget(text: String, tag: String, langTag: String = effectiveTargetTag) {
        ttsManager.speakForLanguage(text, langTag, tag)
    }

    fun speakSource(text: String, tag: String, langTag: String = effectiveSourceTag) {
        val actual = if (langTag == LanguageRegistry.AUTO) {
            _detectedLanguage.value?.language ?: "en"
        } else {
            langTag
        }
        ttsManager.speakForLanguage(text, actual, tag)
    }

    fun stopAudio() {
        stopReadAlong()
    }

    fun setSpeechRate(rate: Float) {
        ttsManager.setSpeechRate(rate)
        viewModelScope.launch { preferencesRepository.setTtsSpeed(rate) }
    }

    fun cycleSpeechRate() {
        val current = ttsState.value.speechRate
        val next = when {
            current < 0.90f -> 0.94f
            current < 0.98f -> 1.0f
            current < 1.15f -> 1.25f
            current < 1.40f -> 1.5f
            else -> 0.85f
        }
        setSpeechRate(next)
    }

    // --- Phase 4: Read-Along Neural Bangla Audiobook Mode (Exact 1-to-1 Aligned Streaming) ---

    private fun buildAlignCacheKey(pageIndex: Int, targetTag: String, tone: String): String =
        "$bookId:$pageIndex:${LanguageRegistry.canonicalize(targetTag)}:$tone"

    private fun putAlignedCache(key: String, pairs: List<Pair<Int, String>>) {
        if (pairs.isEmpty()) return
        synchronized(alignedAudiobookCache) {
            alignedAudiobookCache[key] = pairs
            while (alignedAudiobookCache.size > 40) {
                val eldest = alignedAudiobookCache.entries.firstOrNull()?.key ?: break
                alignedAudiobookCache.remove(eldest)
            }
        }
    }

    private fun getAlignedCache(key: String): List<Pair<Int, String>>? =
        synchronized(alignedAudiobookCache) { alignedAudiobookCache[key] }

    private suspend fun extractOrderedPdfSentences(pageIndex: Int): List<Pair<Int, String>> {
        val extractedLayout = _pdfSession.value?.extractPageTextLayout(pageIndex) ?: return emptyList()
        if (extractedLayout.words.isEmpty()) return emptyList()
        return extractedLayout.words
            .groupBy { it.sentenceIndex }
            .toSortedMap()
            .mapNotNull { (sIdx, words) ->
                val text = words.joinToString(" ") { it.rawText }.trim()
                if (text.isNotBlank()) sIdx to text else null
            }
    }

    fun startPageReadAlong(pageOverride: Int? = null) {
        val targetPage = pageOverride ?: _currentPage.value
        val currentTone = _selectedTone.value
        val targetTag = effectiveTargetTag
        val sourceTag = effectiveSourceTag
        val glossaryHash = PageAiCacheEntity.computeGlossaryHash(bookId, targetTag, glossaryTerms.value)
        val currentBookTitle = book.value?.title ?: "Personal Reading"
        val alignKey = buildAlignCacheKey(targetPage, targetTag, currentTone)

        readAlongPrepJob?.cancel()
        readAlongPrepJob = viewModelScope.launch {
            val epubPlainText = _epubSession.value?.getPagePlainText(targetPage)?.trim().orEmpty()
            val rawPdfSentences = extractOrderedPdfSentences(targetPage)
            val narrativePdfSentences = filterNarrativePdfSentences(rawPdfSentences, currentBookTitle)

            // 0. Exact 1-to-1 Aligned Cache Hit (0ms, guaranteed exact PDF line highlight!)
            val exactAligned = getAlignedCache(alignKey)
            if (!exactAligned.isNullOrEmpty()) {
                startCachedReadAlongSession(
                    targetPage = targetPage,
                    sentences = exactAligned.map { it.second },
                    pdfSentenceIndices = exactAligned.map { it.first },
                    langToSpeak = targetTag
                )
                if (_readAlongState.value.autoAdvancePages) {
                    scheduleAudiobookNextPagePrefetch(targetPage + 1)
                }
                return@launch
            }

            val cached = pageAiCacheDao.getPageCache(bookId, targetPage, targetTag, currentTone, glossaryHash)
                ?: pageAiCacheDao.getAnyToneCacheForPage(bookId, targetPage)
            val cachedTargetMatches = cached != null &&
                cached.banglaTranslation.isNotBlank() &&
                LanguageRegistry.canonicalize(cached.targetLanguage) == LanguageRegistry.canonicalize(targetTag)
            val translatedText = if (cachedTargetMatches) cached.banglaTranslation.trim() else ""

            val rawPageText = when {
                narrativePdfSentences.isNotEmpty() -> narrativePdfSentences.joinToString(" ") { it.second }
                epubPlainText.isNotBlank() -> epubPlainText
                else -> ""
            }

            // 1. Pre-existing Room cache path (e.g., page already translated via Page AI):
            // Strips running header/page-number sentences and aligns by cumulative character weight!
            if (translatedText.isNotBlank()) {
                val sentences = BanglaTtsManager.splitIntoReadAlongSentences(translatedText)
                if (sentences.isEmpty()) {
                    _toastMessage.value = "Nothing to read aloud on page ${targetPage + 1}."
                    return@launch
                }
                val pdfIndices = mapBanglaSentencesToPdfIndicesByWeight(sentences, narrativePdfSentences)
                startCachedReadAlongSession(
                    targetPage = targetPage,
                    sentences = sentences,
                    pdfSentenceIndices = pdfIndices,
                    langToSpeak = targetTag
                )
                if (_readAlongState.value.autoAdvancePages) {
                    scheduleAudiobookNextPagePrefetch(targetPage + 1)
                }
                return@launch
            }

            if (rawPageText.isBlank()) {
                _toastMessage.value = "No readable text found on page ${targetPage + 1}. Translate the page first to listen in Bangla."
                return@launch
            }

            val detectedLang = LanguageDetector.detect(rawPageText.take(600)).language
                .takeIf { it !in setOf("und", "mixed", "auto") } ?: "en"
            val canonDetected = LanguageRegistry.canonicalize(detectedLang)
            val canonTarget = LanguageRegistry.canonicalize(targetTag)

            // 2. Same-language instant path (e.g., already Bengali book + Bengali target)
            if (canonDetected == canonTarget) {
                val sentences = if (narrativePdfSentences.isNotEmpty()) {
                    narrativePdfSentences.map { it.second }
                } else {
                    BanglaTtsManager.splitIntoReadAlongSentences(epubPlainText)
                }
                val pdfIndices = if (narrativePdfSentences.isNotEmpty()) {
                    narrativePdfSentences.map { it.first }
                } else {
                    emptyList()
                }
                startCachedReadAlongSession(
                    targetPage = targetPage,
                    sentences = sentences,
                    pdfSentenceIndices = pdfIndices,
                    langToSpeak = canonTarget
                )
                return@launch
            }

            // 3. Fast Streaming Bangla Audiobook Translation Path:
            // Starts speaking Sentence 1 in ~1s via gemini-3.5-flash-lite (MINIMAL thinking)
            // with EXACT 1-to-1 `[pdfId]` sentence alignment so highlight NEVER drifts!
            val existing = _readAlongState.value
            val statusLabel = if (canonTarget == "bn") {
                "দ্রুত বাংলা অনুবাদ ও ভয়েস তৈরি হচ্ছে..."
            } else {
                "Fast audiobook translation starting..."
            }
            _readAlongState.value = existing.copy(
                active = true,
                paused = false,
                preparingTranslation = true,
                statusHint = statusLabel,
                pageIndex = targetPage,
                sentences = emptyList(),
                activeSentenceIndex = 0,
                pdfSentenceIndices = emptyList(),
                languageTag = targetTag
            )

            val activeGlossary = glossaryTerms.value.filter {
                it.approved && LanguageRegistry.canonicalize(it.targetLanguage) == canonTarget
            }
            val streamedSentences = mutableListOf<String>()
            val streamedPdfIds = mutableListOf<Int>()
            var startedPlayback = false

            val emitStreamedSentence: suspend (Int?, String) -> Unit = { exactPdfId, sentence ->
                if (_readAlongState.value.active && _readAlongState.value.pageIndex == targetPage) {
                    streamedSentences.add(sentence)
                    if (exactPdfId != null) {
                        streamedPdfIds.add(exactPdfId)
                    }
                    val snapshot = streamedSentences.toList()
                    val pdfIndices = if (exactPdfId != null) {
                        streamedPdfIds.toList()
                    } else {
                        mapBanglaSentencesToPdfIndicesByWeight(snapshot, narrativePdfSentences)
                    }
                    if (!startedPlayback) {
                        startedPlayback = true
                        _readAlongState.value = _readAlongState.value.copy(
                            active = true,
                            paused = false,
                            preparingTranslation = false,
                            statusHint = "",
                            pageIndex = targetPage,
                            sentences = snapshot,
                            activeSentenceIndex = 0,
                            pdfSentenceIndices = pdfIndices,
                            languageTag = targetTag
                        )
                        ttsManager.startLiveReadAlong(
                            firstSentence = sentence,
                            langTag = targetTag,
                            tag = "read_along_p_$targetPage",
                            onSentenceChanged = { idx ->
                                _readAlongState.value = _readAlongState.value.copy(
                                    active = true,
                                    paused = false,
                                    preparingTranslation = false,
                                    statusHint = "",
                                    activeSentenceIndex = idx
                                )
                            },
                            onAllSentencesCompleted = {
                                handleReadAlongPageFinished(targetPage)
                            }
                        )
                        startPendingSleepTimerIfNeeded()
                    } else {
                        _readAlongState.value = _readAlongState.value.copy(
                            sentences = snapshot,
                            pdfSentenceIndices = pdfIndices
                        )
                        ttsManager.appendLiveReadAlongSentence(sentence)
                    }
                }
            }

            val fullTranslationResult: Result<String> = if (narrativePdfSentences.isNotEmpty()) {
                aiRepository.translateAlignedSentencesForAudiobookStream(
                    indexedSentences = narrativePdfSentences,
                    bookTitle = currentBookTitle,
                    pageNumber = targetPage,
                    tone = currentTone,
                    sourceLanguage = sourceTag,
                    targetLanguage = targetTag,
                    glossaryMatches = activeGlossary,
                    onAlignedSentenceReady = { pdfId, sentence ->
                        emitStreamedSentence(pdfId, sentence)
                    }
                ).map { aligned ->
                    putAlignedCache(alignKey, aligned.alignedPairs)
                    aligned.fullCleanTranslation
                }
            } else {
                aiRepository.translatePageForAudiobookStream(
                    extractedText = rawPageText,
                    bookTitle = currentBookTitle,
                    pageNumber = targetPage,
                    tone = currentTone,
                    sourceLanguage = sourceTag,
                    targetLanguage = targetTag,
                    glossaryMatches = activeGlossary,
                    onSentenceReady = { sentence ->
                        emitStreamedSentence(null, sentence)
                    }
                )
            }

            if (startedPlayback) {
                ttsManager.markLiveReadAlongComplete()
            }

            fullTranslationResult.fold(
                onSuccess = { fullTranslation ->
                    // Persist clean Bangla translation to Room so revisiting or Split-View is 0ms cached
                    val curExisting = pageAiCacheDao.getPageCache(bookId, targetPage, targetTag, currentTone, glossaryHash)
                    val cacheId = PageAiCacheEntity.buildId(bookId, targetPage, currentTone, targetTag, glossaryHash)
                    val updated = (curExisting ?: PageAiCacheEntity(
                        id = cacheId,
                        bookId = bookId,
                        pageNumber = targetPage,
                        sourceLanguage = detectedLang,
                        targetLanguage = targetTag,
                        tone = currentTone,
                        glossaryHash = glossaryHash
                    )).copy(
                        sourceLanguage = detectedLang,
                        targetLanguage = targetTag,
                        glossaryHash = glossaryHash,
                        englishExcerpt = rawPageText.take(8000),
                        banglaTranslation = fullTranslation.take(12000),
                        updatedAtMillis = System.currentTimeMillis(),
                        pendingSync = true
                    )
                    pageAiCacheDao.upsertCache(updated)
                    preferencesRepository.recordAiCallToday()

                    // Edge case: short page without newline/punctuation until end
                    if (!startedPlayback && _readAlongState.value.active && _readAlongState.value.pageIndex == targetPage) {
                        val exactPairs = getAlignedCache(alignKey)
                        if (!exactPairs.isNullOrEmpty()) {
                            startCachedReadAlongSession(
                                targetPage = targetPage,
                                sentences = exactPairs.map { it.second },
                                pdfSentenceIndices = exactPairs.map { it.first },
                                langToSpeak = targetTag
                            )
                        } else {
                            val fallbackSentences = BanglaTtsManager.splitIntoReadAlongSentences(fullTranslation)
                            if (fallbackSentences.isNotEmpty()) {
                                startCachedReadAlongSession(
                                    targetPage = targetPage,
                                    sentences = fallbackSentences,
                                    pdfSentenceIndices = mapBanglaSentencesToPdfIndicesByWeight(fallbackSentences, narrativePdfSentences),
                                    langToSpeak = targetTag
                                )
                            }
                        }
                    }

                    // Silently pre-translate Page N+1 with exact sentence alignment while Page N is playing!
                    if (_readAlongState.value.active && _readAlongState.value.autoAdvancePages) {
                        scheduleAudiobookNextPagePrefetch(targetPage + 1)
                    }
                },
                onFailure = { err ->
                    if (!startedPlayback && _readAlongState.value.active) {
                        // Graceful offline/error fallback: speak original source text instead of stalling
                        val fallbackSentences = if (narrativePdfSentences.isNotEmpty()) {
                            narrativePdfSentences.map { it.second }
                        } else {
                            BanglaTtsManager.splitIntoReadAlongSentences(epubPlainText)
                        }
                        if (fallbackSentences.isNotEmpty()) {
                            _toastMessage.value = "অনুবাদ পাওয়া যায়নি (${err.localizedMessage ?: "offline"}) — মূল টেক্সট পড়া হচ্ছে।"
                            startCachedReadAlongSession(
                                targetPage = targetPage,
                                sentences = fallbackSentences,
                                pdfSentenceIndices = if (narrativePdfSentences.isNotEmpty()) narrativePdfSentences.map { it.first } else emptyList(),
                                langToSpeak = detectedLang
                            )
                        } else {
                            stopReadAlong()
                            _toastMessage.value = err.localizedMessage ?: "Audiobook translation failed."
                        }
                    }
                }
            )
        }
    }

    private fun startCachedReadAlongSession(
        targetPage: Int,
        sentences: List<String>,
        pdfSentenceIndices: List<Int>,
        langToSpeak: String
    ) {
        val existing = _readAlongState.value
        _readAlongState.value = existing.copy(
            active = true,
            paused = false,
            preparingTranslation = false,
            statusHint = "",
            pageIndex = targetPage,
            sentences = sentences,
            activeSentenceIndex = 0,
            pdfSentenceIndices = pdfSentenceIndices,
            languageTag = langToSpeak
        )

        ttsManager.startReadAlong(
            sentences = sentences,
            startIndex = 0,
            langTag = langToSpeak,
            tag = "read_along_p_$targetPage",
            onSentenceChanged = { idx ->
                _readAlongState.value = _readAlongState.value.copy(
                    active = true,
                    paused = false,
                    preparingTranslation = false,
                    statusHint = "",
                    activeSentenceIndex = idx
                )
            },
            onAllSentencesCompleted = {
                handleReadAlongPageFinished(targetPage)
            }
        )
        startPendingSleepTimerIfNeeded()
    }

    /**
     * Silently pre-translates Page N+1 using exact sentence-ID-aligned audiobook streaming while
     * Page N is playing so Auto-Next flips to Page N+1 with 0ms wait AND exact 1-to-1 highlights.
     */
    private fun scheduleAudiobookNextPagePrefetch(nextPageIndex: Int) {
        val currentBook = book.value ?: return
        val total = (_pdfSession.value?.pageCount ?: _epubSession.value?.pageCount ?: currentBook.totalPages).coerceAtLeast(1)
        if (nextPageIndex !in 0 until total) return
        val prefs = preferences.value
        if (prefs.dailyAiCallsUsed >= prefs.dailyAiLimit) return

        val tone = _selectedTone.value
        val targetTag = effectiveTargetTag
        val sourceTag = effectiveSourceTag
        val glossaryHash = PageAiCacheEntity.computeGlossaryHash(bookId, targetTag, glossaryTerms.value)
        val nextAlignKey = buildAlignCacheKey(nextPageIndex, targetTag, tone)

        audiobookPrefetchJob?.cancel()
        audiobookPrefetchJob = viewModelScope.launch {
            if (!getAlignedCache(nextAlignKey).isNullOrEmpty()) return@launch
            val existing = pageAiCacheDao.getPageCache(bookId, nextPageIndex, targetTag, tone, glossaryHash)
            val narrativePdfSentences = filterNarrativePdfSentences(
                extractOrderedPdfSentences(nextPageIndex),
                currentBook.title
            )
            if (existing != null && existing.banglaTranslation.isNotBlank() && narrativePdfSentences.isEmpty()) {
                return@launch
            }

            val epubText = _epubSession.value?.getPagePlainText(nextPageIndex)?.trim().orEmpty()
            val extractedText = when {
                narrativePdfSentences.isNotEmpty() -> narrativePdfSentences.joinToString(" ") { it.second }
                epubText.isNotBlank() -> epubText
                else -> ""
            }
            if (extractedText.isBlank()) return@launch
            if (existing != null && existing.banglaTranslation.isNotBlank()) return@launch

            val detectedLang = LanguageDetector.detect(extractedText.take(600)).language
                .takeIf { it !in setOf("und", "mixed", "auto") } ?: "en"
            if (LanguageRegistry.canonicalize(detectedLang) == LanguageRegistry.canonicalize(targetTag)) return@launch

            val activeGlossary = glossaryTerms.value.filter {
                it.approved && LanguageRegistry.canonicalize(it.targetLanguage) == LanguageRegistry.canonicalize(targetTag)
            }
            val result: Result<String> = if (narrativePdfSentences.isNotEmpty()) {
                aiRepository.translateAlignedSentencesForAudiobookStream(
                    indexedSentences = narrativePdfSentences,
                    bookTitle = currentBook.title,
                    pageNumber = nextPageIndex,
                    tone = tone,
                    sourceLanguage = sourceTag,
                    targetLanguage = targetTag,
                    glossaryMatches = activeGlossary
                ).map { aligned ->
                    putAlignedCache(nextAlignKey, aligned.alignedPairs)
                    aligned.fullCleanTranslation
                }
            } else {
                aiRepository.translatePageForAudiobookStream(
                    extractedText = extractedText,
                    bookTitle = currentBook.title,
                    pageNumber = nextPageIndex,
                    tone = tone,
                    sourceLanguage = sourceTag,
                    targetLanguage = targetTag,
                    glossaryMatches = activeGlossary
                )
            }
            result.onSuccess { fullTranslation ->
                val curExisting = pageAiCacheDao.getPageCache(bookId, nextPageIndex, targetTag, tone, glossaryHash)
                val cacheId = PageAiCacheEntity.buildId(bookId, nextPageIndex, tone, targetTag, glossaryHash)
                val updated = (curExisting ?: PageAiCacheEntity(
                    id = cacheId,
                    bookId = bookId,
                    pageNumber = nextPageIndex,
                    sourceLanguage = detectedLang,
                    targetLanguage = targetTag,
                    tone = tone,
                    glossaryHash = glossaryHash
                )).copy(
                    sourceLanguage = detectedLang,
                    targetLanguage = targetTag,
                    glossaryHash = glossaryHash,
                    englishExcerpt = extractedText.take(8000),
                    banglaTranslation = fullTranslation.take(12000),
                    updatedAtMillis = System.currentTimeMillis(),
                    pendingSync = true
                )
                pageAiCacheDao.upsertCache(updated)
                preferencesRepository.recordAiCallToday()
            }
        }
    }

    private fun handleReadAlongPageFinished(finishedPage: Int) {
        val state = _readAlongState.value
        if (!state.active) return

        if (state.sleepTimer == AudiobookSleepTimer.END_OF_PAGE) {
            stopReadAlong()
            _toastMessage.value = "Sleep timer paused audiobook at the end of Page ${finishedPage + 1}."
            return
        }

        val totalPages = (_pdfSession.value?.pageCount ?: _epubSession.value?.pageCount ?: book.value?.totalPages ?: 1).coerceAtLeast(1)
        if (state.autoAdvancePages && finishedPage + 1 < totalPages) {
            val nextPage = finishedPage + 1
            goToPage(nextPage, stopReadAlongOnJump = false)
            startPageReadAlong(pageOverride = nextPage)
        } else {
            stopReadAlong()
        }
    }

    fun toggleReadAlongPauseResume() {
        val state = _readAlongState.value
        if (!state.active) {
            startPageReadAlong()
            return
        }
        if (state.preparingTranslation) return
        if (state.paused) {
            _readAlongState.value = state.copy(paused = false)
            ttsManager.resumeReadAlong()
        } else {
            _readAlongState.value = state.copy(paused = true)
            ttsManager.pauseReadAlong()
        }
    }

    fun resumeReadAlongIfPaused() {
        val state = _readAlongState.value
        if (state.active && state.paused && !state.preparingTranslation) {
            _readAlongState.value = state.copy(paused = false)
            ttsManager.resumeReadAlong()
        }
    }

    fun pauseReadAlongIfPlaying() {
        val state = _readAlongState.value
        if (state.active && !state.paused && !state.preparingTranslation) {
            _readAlongState.value = state.copy(paused = true)
            ttsManager.pauseReadAlong()
        }
    }

    fun skipReadAlongSentence(delta: Int) {
        val state = _readAlongState.value
        if (!state.active || state.sentences.isEmpty()) return
        val next = (state.activeSentenceIndex + delta).coerceIn(0, state.sentences.lastIndex)
        seekReadAlongSentence(next)
    }

    fun seekReadAlongSentence(targetIndex: Int) {
        val state = _readAlongState.value
        if (!state.active || state.sentences.isEmpty()) return
        val safe = targetIndex.coerceIn(0, state.sentences.lastIndex)
        _readAlongState.value = state.copy(activeSentenceIndex = safe)
        ttsManager.seekReadAlongSentence(safe)
    }

    fun exportActivePageAudiobookWav(context: android.content.Context) {
        if (_exportingAudiobookWav.value) return
        val state = _readAlongState.value
        val activeSentences = state.sentences.filter { it.isNotBlank() }.ifEmpty {
            com.example.data.audio.BanglaTtsManager.splitIntoReadAlongSentences(
                pageCache.value?.banglaTranslation.orEmpty()
            )
        }
        if (activeSentences.isEmpty()) {
            _toastMessage.value = "অডিও সেভ করার জন্য আগে এই পাতাটি অনুবাদ করুন।"
            return
        }
        val title = book.value?.title ?: "BoiPoka_Audiobook"
        val pageNum = _currentPage.value + 1
        val prefs = preferences.value
        viewModelScope.launch {
            _exportingAudiobookWav.value = true
            _toastMessage.value = "স্টুডিও অডিওবুক WAV তৈরি হচ্ছে..."
            try {
                val res = com.example.data.audio.AudiobookWavExporter.exportPageToWav(
                    context = context,
                    aiRepository = aiRepository,
                    bookTitle = title,
                    pageNumberOneBased = pageNum,
                    sentences = activeSentences,
                    languageTag = effectiveTargetTag,
                    voicePersona = prefs.banglaVoicePersona,
                    useLiteQuality = prefs.ttsAudioQuality == "lite",
                    narrationStyle = prefs.ttsNarrationStyle,
                    banglaAccent = prefs.ttsBanglaAccent
                )
                res.fold(
                    onSuccess = { exportResult ->
                        _toastMessage.value = "অডিওবুক সেভ সম্পন্ন (${exportResult.file.length() / 1024} KB, ${exportResult.durationSeconds}s)!"
                        com.example.data.audio.AudiobookWavExporter.launchShareIntent(
                            context = context,
                            file = exportResult.file,
                            bookTitle = title,
                            pageNumberOneBased = pageNum,
                            languageTag = effectiveTargetTag
                        )
                    },
                    onFailure = { err ->
                        _toastMessage.value = err.localizedMessage ?: "অডিওবুক WAV তৈরি করা যায়নি।"
                    }
                )
            } finally {
                _exportingAudiobookWav.value = false
            }
        }
    }

    fun stopReadAlong() {
        readAlongPrepJob?.cancel()
        readAlongPrepJob = null
        audiobookPrefetchJob?.cancel()
        audiobookPrefetchJob = null
        sleepTimerJob?.cancel()
        sleepTimerJob = null
        ttsManager.stop()
        _readAlongState.value = _readAlongState.value.copy(
            active = false,
            paused = false,
            preparingTranslation = false,
            statusHint = "",
            activeSentenceIndex = 0,
            sleepRemainingSeconds = 0
        )
    }

    fun toggleAutoAdvancePages() {
        val next = !_readAlongState.value.autoAdvancePages
        _readAlongState.value = _readAlongState.value.copy(autoAdvancePages = next)
        _toastMessage.value = if (next) "Audiobook Auto-Advance Pages ON" else "Audiobook Auto-Advance Pages OFF"
    }

    fun selectSleepTimer(timer: AudiobookSleepTimer) {
        sleepTimerJob?.cancel()
        sleepTimerJob = null
        val seconds = if (timer.durationSeconds > 0) timer.durationSeconds else 0
        _readAlongState.value = _readAlongState.value.copy(
            sleepTimer = timer,
            sleepRemainingSeconds = seconds
        )
        if (seconds > 0 && _readAlongState.value.active) {
            launchSleepTimerCountdown(seconds)
        }
    }

    private fun startPendingSleepTimerIfNeeded() {
        val state = _readAlongState.value
        val targetSeconds = state.sleepRemainingSeconds.takeIf { it > 0 } ?: state.sleepTimer.durationSeconds
        if (targetSeconds > 0 && sleepTimerJob?.isActive != true) {
            launchSleepTimerCountdown(targetSeconds)
        }
    }

    private fun launchSleepTimerCountdown(seconds: Int) {
        sleepTimerJob?.cancel()
        sleepTimerJob = viewModelScope.launch {
            var remaining = seconds
            while (remaining > 0 && (_readAlongState.value.active || _readAlongState.value.preparingTranslation)) {
                delay(1_000L)
                if (_readAlongState.value.active && !_readAlongState.value.paused && !_readAlongState.value.preparingTranslation) {
                    remaining -= 1
                    _readAlongState.value = _readAlongState.value.copy(sleepRemainingSeconds = remaining)
                }
            }
            if (remaining <= 0 && _readAlongState.value.active) {
                stopReadAlong()
                _toastMessage.value = "Sleep timer ended. Audiobook paused."
            }
        }
    }

    fun cycleSleepTimer() {
        selectSleepTimer(_readAlongState.value.sleepTimer.next())
    }

    // --- Phase 5: "Ask Your Book" AI Companion ---

    fun askYourBook(question: String) {
        val clean = question.trim()
        if (clean.isBlank()) return
        val currentBook = book.value
        val title = currentBook?.title ?: "Personal Reading"
        val curPageIndex = _currentPage.value
        val totalPages = (_pdfSession.value?.pageCount ?: _epubSession.value?.pageCount ?: currentBook?.totalPages ?: 1).coerceAtLeast(1)

        val userMsg = BookChatMessage(
            id = UUID.randomUUID().toString(),
            isUser = true,
            text = clean
        )
        val historyTurns = _askBookMessages.value.takeLast(6).map {
            AskBookTurn(isUser = it.isUser, text = it.text)
        }
        _askBookMessages.value = _askBookMessages.value + userMsg
        _askBookState.value = AiTaskState.Loading

        askBookJob?.cancel()
        askBookJob = viewModelScope.launch {
            bookChatDao?.upsertMessage(
                com.example.data.local.BookChatMessageEntity(
                    id = userMsg.id,
                    bookId = bookId,
                    isUser = true,
                    text = userMsg.text,
                    citedPagesCsv = (curPageIndex + 1).toString(),
                    createdAtMillis = userMsg.timestampMillis
                )
            )
            val snippetsMap = linkedMapOf<Int, String>()

            // 1) Extract current page and immediate neighbors directly from PDF or EPUB text layer
            val session = _pdfSession.value
            val epub = _epubSession.value
            if (session != null || epub != null) {
                val candidatePages = listOf(curPageIndex, curPageIndex - 1, curPageIndex + 1, curPageIndex - 2, curPageIndex + 2)
                    .filter { it in 0 until totalPages }
                    .distinct()
                for (pIdx in candidatePages) {
                    val rawText = epub?.getPagePlainText(pIdx)?.trim()
                        ?: session?.extractPageTextLayout(pIdx)?.words?.joinToString(" ") { it.rawText }?.trim().orEmpty()
                    if (rawText.isNotBlank()) {
                        snippetsMap[pIdx + 1] = rawText
                    }
                }
            }

            // 2) Enrich with any locally cached AI translations/summaries across the book
            allBookPageCaches.value
                .sortedBy { kotlin.math.abs(it.pageNumber - curPageIndex) }
                .take(8)
                .forEach { cache ->
                    val pageNum = cache.pageNumber + 1
                    val parts = buildList {
                        if (cache.englishExcerpt.isNotBlank()) add(cache.englishExcerpt)
                        if (cache.banglaTranslation.isNotBlank()) add("Translation: ${cache.banglaTranslation}")
                        if (cache.summaryBangla.isNotBlank()) add("Summary: ${cache.summaryBangla}")
                    }.joinToString("\n")
                    if (parts.isNotBlank()) {
                        val existing = snippetsMap[pageNum].orEmpty()
                        snippetsMap[pageNum] = if (existing.isBlank()) parts else "$existing\n$parts"
                    }
                }

            val highlightsAndNotes = savedWordsForBook.value
                .filter { it.hasHighlight || it.hasPersonalNote || it.banglaMeaning.isNotBlank() }
                .take(12)
                .map { w ->
                    val noteSuffix = if (w.personalNote.isNotBlank()) " | Note: ${w.personalNote}" else ""
                    "[Page ${w.pageNumber + 1}] ${w.word} — ${w.banglaMeaning}$noteSuffix"
                }

            val result = aiRepository.askYourBook(
                bookTitle = title,
                question = clean,
                currentPageNumber = curPageIndex + 1,
                totalPages = totalPages,
                targetLanguage = effectiveTargetTag,
                pageContextSnippets = snippetsMap.entries.map { it.key to it.value },
                highlightsAndNotes = highlightsAndNotes,
                conversationHistory = historyTurns,
                aiSpeed = _aiSpeed.value
            )

            result.fold(
                onSuccess = { res ->
                    preferencesRepository.recordAiCallToday()
                    val aiMsg = BookChatMessage(
                        id = UUID.randomUUID().toString(),
                        isUser = false,
                        text = res.answer,
                        referencedPages = res.referencedPages,
                        followUpSuggestions = res.followUpSuggestions
                    )
                    _askBookMessages.value = _askBookMessages.value + aiMsg
                    _askBookState.value = AiTaskState.Idle
                    bookChatDao?.upsertMessage(
                        com.example.data.local.BookChatMessageEntity(
                            id = aiMsg.id,
                            bookId = bookId,
                            isUser = false,
                            text = aiMsg.text,
                            citedPagesCsv = aiMsg.referencedPages.joinToString(","),
                            createdAtMillis = aiMsg.timestampMillis
                        )
                    )
                },
                onFailure = { err ->
                    _askBookState.value = AiTaskState.Error(err.localizedMessage ?: "Ask Your Book failed.")
                }
            )
        }
    }

    fun clearAskBookChat() {
        _askBookMessages.value = emptyList()
        _askBookState.value = AiTaskState.Idle
        viewModelScope.launch {
            bookChatDao?.clearMessagesForBook(bookId)
        }
    }

    // ==================== Power-Reader Features (v12) ====================

    /**
     * Feature 1: Silently pre-translates Page N+1 (and N+2 when multi-key/dual AI is active)
     * into Room using the fast prose-only stream endpoint so flipping pages shows Bangla in 0ms.
     */
    private fun scheduleNextPagePreTranslate(nextPageIndex: Int) {
        val currentBook = book.value ?: return
        val total = (_pdfSession.value?.pageCount ?: _epubSession.value?.pageCount ?: currentBook.totalPages).coerceAtLeast(1)
        if (nextPageIndex !in 0 until total) return
        val prefs = preferences.value
        if (!prefs.autoPreTranslateNextPage || prefs.dailyAiCallsUsed >= prefs.dailyAiLimit) return

        val tone = _selectedTone.value
        val targetTag = effectiveTargetTag
        val sourceTag = effectiveSourceTag
        val glossaryHash = PageAiCacheEntity.computeGlossaryHash(bookId, targetTag, glossaryTerms.value)
        val lookaheadCount = if (aiRepository.activeGeminiKeyCount() >= 2 || aiRepository.isDualApiParallelActive()) 2 else 1

        prefetchJob?.cancel()
        prefetchJob = viewModelScope.launch {
            _isPrefetchingNextPage.value = true
            try {
                for (offset in 0 until lookaheadCount) {
                    val targetPage = nextPageIndex + offset
                    if (targetPage !in 0 until total) break
                    val existing = pageAiCacheDao.getPageCache(bookId, targetPage, targetTag, tone, glossaryHash)
                    if (existing != null && existing.banglaTranslation.isNotBlank()) continue

                    val prevSummary = pageAiCacheDao.getAnyToneCacheForPage(bookId, targetPage - 1)?.summaryBangla.orEmpty()
                    val activeGlossary = glossaryTerms.value.filter {
                        it.approved && LanguageRegistry.canonicalize(it.targetLanguage) == LanguageRegistry.canonicalize(targetTag)
                    }
                    val extractedText = _epubSession.value?.getPagePlainText(targetPage)?.trim()
                        ?.takeIf { it.isNotBlank() }
                        ?: _pdfSession.value?.extractPageTextLayout(targetPage)
                            ?.words
                            ?.joinToString(" ") { it.rawText }
                            ?.trim()
                            .orEmpty()

                    val result = if (BoiPokaAiRepository.isReadableExtractedPageText(extractedText)) {
                        aiRepository.translatePageFromTextStream(
                            extractedText = extractedText,
                            bookTitle = currentBook.title,
                            pageNumber = targetPage,
                            tone = tone,
                            sourceLanguage = sourceTag,
                            targetLanguage = targetTag,
                            profile = _translationProfile.value,
                            aiSpeed = _aiSpeed.value,
                            previousPageContext = prevSummary,
                            glossaryMatches = activeGlossary
                        )
                    } else {
                        val bmp = _pdfSession.value?.renderPage(targetPage, targetWidthPx = 1100) ?: continue
                        aiRepository.translatePage(
                            pageBitmap = bmp,
                            bookTitle = currentBook.title,
                            pageNumber = targetPage,
                            tone = tone,
                            sourceLanguage = sourceTag,
                            targetLanguage = targetTag,
                            profile = _translationProfile.value,
                            aiSpeed = _aiSpeed.value,
                            previousPageContext = prevSummary,
                            glossaryMatches = activeGlossary
                        )
                    }

                    result.onSuccess { translated ->
                        val curExisting = pageAiCacheDao.getPageCache(bookId, targetPage, targetTag, tone, glossaryHash)
                        val cacheId = PageAiCacheEntity.buildId(bookId, targetPage, tone, targetTag, glossaryHash)
                        val updated = (curExisting ?: PageAiCacheEntity(
                            id = cacheId,
                            bookId = bookId,
                            pageNumber = targetPage,
                            sourceLanguage = sourceTag,
                            targetLanguage = targetTag,
                            tone = tone,
                            glossaryHash = glossaryHash
                        )).copy(
                            targetLanguage = targetTag,
                            glossaryHash = glossaryHash,
                            englishExcerpt = translated.englishExcerpt,
                            banglaTranslation = translated.banglaTranslation,
                            literaryNotes = translated.literaryNotes.ifBlank { curExisting?.literaryNotes.orEmpty() },
                            suggestedWordsJson = if (translated.suggestedWords.isNotEmpty()) {
                                BoiPokaAiRepository.serializeSuggestedWords(translated.suggestedWords)
                            } else {
                                curExisting?.suggestedWordsJson.orEmpty()
                            },
                            updatedAtMillis = System.currentTimeMillis(),
                            pendingSync = true
                        )
                        pageAiCacheDao.upsertCache(updated)
                        preferencesRepository.recordAiCallToday()
                    }
                }
            } finally {
                _isPrefetchingNextPage.value = false
            }
        }
    }

    /**
     * Feature 2: Fast cancellable in-book full-text PDF search + bookmark removal.
     */
    fun searchInBook(query: String) {
        _bookSearchQuery.value = query
        searchJob?.cancel()
        val trimmed = query.trim()
        if (trimmed.length < 2) {
            _bookSearchMatches.value = emptyList()
            _isSearchingBook.value = false
            _bookSearchProgress.value = 0 to 0
            return
        }
        val pdfSess = _pdfSession.value
        val epubSess = _epubSession.value
        if (pdfSess == null && epubSess == null) return
        searchJob = viewModelScope.launch {
            delay(160L)
            _isSearchingBook.value = true
            val totalPagesForSearch = pdfSess?.pageCount ?: epubSess?.pageCount ?: 0
            _bookSearchProgress.value = 0 to totalPagesForSearch
            try {
                val results = if (pdfSess != null) {
                    pdfSess.searchInBook(trimmed) { scanned, total ->
                        _bookSearchProgress.value = scanned to total
                    }
                } else {
                    epubSess?.searchInBook(trimmed) { scanned, total ->
                        _bookSearchProgress.value = scanned to total
                    } ?: emptyList()
                }
                _bookSearchMatches.value = results
            } finally {
                _isSearchingBook.value = false
            }
        }
    }

    fun clearBookSearch() {
        searchJob?.cancel()
        _bookSearchQuery.value = ""
        _bookSearchMatches.value = emptyList()
        _isSearchingBook.value = false
        _bookSearchProgress.value = 0 to 0
    }

    fun removeBookmark(pageIndex: Int) {
        val currentBook = book.value ?: return
        val updatedSet = currentBook.bookmarkedPageList().toMutableSet()
        if (!updatedSet.remove(pageIndex)) return
        val csv = updatedSet.sorted().joinToString(",")
        viewModelScope.launch {
            bookDao.upsertBook(
                currentBook.copy(
                    bookmarkedPagesCsv = csv,
                    updatedAtMillis = System.currentTimeMillis(),
                    pendingSync = true
                )
            )
            _toastMessage.value = "Removed bookmark on Page ${pageIndex + 1}"
        }
    }

    /**
     * Feature 3: Spoiler-Free Story & Character Recap strictly bounded to Pages 1..(currentPage+1).
     */
    fun generateSpoilerFreeRecap() {
        val currentBook = book.value ?: return
        val curPageIndex = _currentPage.value
        val upToOneBased = curPageIndex + 1

        recapJob?.cancel()
        recapJob = viewModelScope.launch {
            _recapState.value = AiTaskState.Loading
            val excerptsMap = linkedMapOf<Int, String>()

            // 1. Gather cached summaries/translations strictly up to currentPage
            allBookPageCaches.value
                .filter { it.pageNumber <= curPageIndex }
                .sortedBy { it.pageNumber }
                .forEach { cache ->
                    val pageNum = cache.pageNumber + 1
                    val snippet = listOf(
                        cache.summaryBangla.take(450),
                        cache.englishExcerpt.take(500)
                    ).filter { it.isNotBlank() }.joinToString("\n")
                    if (snippet.isNotBlank()) {
                        excerptsMap[pageNum] = snippet
                    }
                }

            // 2. Supplement with PDF or EPUB text strictly from pages <= currentPage (evenly sampled if long)
            val session = _pdfSession.value
            val epub = _epubSession.value
            if (session != null || epub != null) {
                val candidatePages = if (curPageIndex <= 10) {
                    (0..curPageIndex).toList()
                } else {
                    val step = ((curPageIndex + 1) / 10).coerceAtLeast(1)
                    buildSet {
                        add(0)
                        var p = step
                        while (p < curPageIndex) {
                            add(p)
                            p += step
                        }
                        add((curPageIndex - 1).coerceAtLeast(0))
                        add(curPageIndex)
                    }.toList().sorted()
                }
                for (pIdx in candidatePages) {
                    val pageNum = pIdx + 1
                    if (!excerptsMap.containsKey(pageNum)) {
                        val txt = epub?.getPagePlainText(pIdx)?.trim()
                            ?: session?.extractPageTextLayout(pIdx)
                                ?.words
                                ?.joinToString(" ") { it.rawText }
                                ?.trim()
                                .orEmpty()
                        if (txt.isNotBlank()) {
                            excerptsMap[pageNum] = txt.take(750)
                        }
                    }
                }
            }

            val result = aiRepository.generateSpoilerFreeRecap(
                bookTitle = currentBook.title,
                upToPageOneBased = upToOneBased,
                pageExcerpts = excerptsMap.entries.map { it.key to it.value },
                targetLanguage = effectiveTargetTag,
                aiSpeed = _aiSpeed.value
            )

            result.fold(
                onSuccess = { recap ->
                    preferencesRepository.recordAiCallToday()
                    _storyRecap.value = recap
                    _recapState.value = AiTaskState.Idle
                    storyRecapDao?.upsert(com.example.data.local.StoryRecapEntity.fromResult(bookId, recap))
                },
                onFailure = { err ->
                    _recapState.value = AiTaskState.Error(
                        err.localizedMessage ?: "Could not generate story recap."
                    )
                }
            )
        }
    }

    /**
     * AI Chapter / Page Quiz & Exam Prep generator (Comprehension, IELTS/BCS Exam, or Vocabulary).
     */
    fun generateCurrentPageQuiz(focusMode: String = "comprehension") {
        val currentBook = book.value ?: return
        val curPageIndex = _currentPage.value
        quizJob?.cancel()
        quizJob = viewModelScope.launch {
            _quizState.value = AiTaskState.Loading
            val sb = StringBuilder()

            // Gather text from current page first, then supplement with previous/next page if brief
            val pageCandidates = listOf(curPageIndex, (curPageIndex - 1).coerceAtLeast(0), curPageIndex + 1)
                .distinct()
                .filter { it >= 0 }

            val session = _pdfSession.value
            val epub = _epubSession.value
            for (pIdx in pageCandidates) {
                if (sb.length >= 4200) break
                val extracted = epub?.getPagePlainText(pIdx)?.trim()
                    ?: session?.extractPageTextLayout(pIdx)
                        ?.words
                        ?.joinToString(" ") { it.rawText }
                        ?.trim()
                        .orEmpty()
                if (extracted.isNotBlank()) {
                    sb.append("[Page ${pIdx + 1}] ").append(extracted.take(2600)).append("\n\n")
                } else {
                    val cached = pageAiCacheDao.getAnyToneCacheForPage(bookId, pIdx)
                    val fallbackText = cached?.englishExcerpt?.takeIf { it.isNotBlank() }
                        ?: cached?.banglaTranslation.orEmpty()
                    if (fallbackText.isNotBlank()) {
                        sb.append("[Page ${pIdx + 1}] ").append(fallbackText.take(2400)).append("\n\n")
                    }
                }
            }

            val combined = sb.toString().trim()
            if (combined.length < 40) {
                _quizState.value = AiTaskState.Error(
                    "এই পাতায় পর্যাপ্ত টেক্সট পাওয়া যায়নি। আগে পৃষ্ঠাটি অনুবাদ করে তারপর কুইজ তৈরি করুন।"
                )
                return@launch
            }

            val result = aiRepository.generatePageQuiz(
                bookTitle = currentBook.title,
                pageNumberOneBased = curPageIndex + 1,
                excerptText = combined,
                focusMode = focusMode,
                targetLanguage = effectiveTargetTag,
                aiSpeed = _aiSpeed.value
            )
            result.fold(
                onSuccess = { quiz ->
                    preferencesRepository.recordAiCallToday()
                    _pageQuizResult.value = quiz
                    _quizState.value = AiTaskState.Idle
                },
                onFailure = { err ->
                    _quizState.value = AiTaskState.Error(
                        err.localizedMessage ?: "কুইজ তৈরি করা যায়নি। ইন্টারনেট সংযোগ চেক করে আবার চেষ্টা করুন।"
                    )
                }
            )
        }
    }

    /**
     * Feature 4: Record daily reading minutes & unique pages read into local Room analytics.
     */
    fun recordReadingHeartbeat(secondsDelta: Int = 15) {
        val dao = readingSessionDao ?: return
        if (secondsDelta <= 0) return
        viewModelScope.launch {
            val (dateKey, epochDay) = ReadingSessionEntity.todayKeyAndEpoch()
            val existing = dao.getByDateKey(dateKey)
            val updated = (existing ?: ReadingSessionEntity(dateKey = dateKey, epochDay = epochDay)).copy(
                readingSeconds = (existing?.readingSeconds ?: 0) + secondsDelta,
                updatedAtMillis = System.currentTimeMillis()
            )
            dao.upsert(updated)
        }
    }

    private fun recordPageReadIfNew(pageIndex: Int) {
        val dao = readingSessionDao ?: return
        if (!visitedPagesThisSession.add(pageIndex)) return
        viewModelScope.launch {
            val (dateKey, epochDay) = ReadingSessionEntity.todayKeyAndEpoch()
            val existing = dao.getByDateKey(dateKey)
            val updated = (existing ?: ReadingSessionEntity(dateKey = dateKey, epochDay = epochDay)).copy(
                pagesRead = (existing?.pagesRead ?: 0) + 1,
                updatedAtMillis = System.currentTimeMillis()
            )
            dao.upsert(updated)
        }
    }

    /**
     * Feature 5: One-hand reader comfort toggles (pre-translate, volume keys, keep screen on, night dimmer).
     */
    fun setAutoPreTranslateNextPage(enabled: Boolean) {
        viewModelScope.launch { preferencesRepository.setAutoPreTranslateNextPage(enabled) }
    }

    fun setVolumeKeyPageTurn(enabled: Boolean) {
        viewModelScope.launch { preferencesRepository.setVolumeKeyPageTurn(enabled) }
    }

    fun setKeepScreenOn(enabled: Boolean) {
        viewModelScope.launch { preferencesRepository.setKeepScreenOn(enabled) }
    }

    fun setNightDimmerLevel(level: Float) {
        viewModelScope.launch { preferencesRepository.setNightDimmerLevel(level) }
    }

    fun setAutoScrollSpeed(speed: Float) {
        viewModelScope.launch { preferencesRepository.setAutoScrollSpeed(speed) }
    }

    fun lookupEpubParagraph(pageIndex: Int, paragraph: String) {
        val clean = paragraph.replace(Regex("\\s+"), " ").trim()
        if (clean.isBlank()) return
        val snippet = clean.take(420)
        _activePdfSelection.value = ActivePdfSelection(
            pageIndex = pageIndex,
            startWordIndex = 0,
            endWordIndex = snippet.split(" ").size.coerceAtLeast(1) - 1,
            selectedText = snippet,
            contextSentence = snippet,
            sentenceIndex = 0,
            isSingleWord = !snippet.contains(' ')
        )
        _showFloatingLookup.value = true
        lookupText(snippet, snippet)
    }

    fun clearToast() {
        _toastMessage.value = null
    }

    private fun prependHistory(item: LookupCardItem) {
        if (!preferences.value.saveTranslationHistory) return
        _recentLookups.value = (listOf(item) + _recentLookups.value.filterNot {
            it.queryText.equals(item.queryText, ignoreCase = true) && it.targetLanguage == item.targetLanguage
        }).take(20)
    }

    private suspend fun renderCurrentPage(bookEntity: BookEntity, pageIndex: Int) {
        _renderingPage.value = true
        val bitmap = if (bookEntity.hasLocalPdf) {
            pdfManager.renderPageBitmap(bookEntity.localFilePath, pageIndex, targetWidthPx = 1440)
        } else {
            null
        }
        _pageBitmap.value = bitmap
        _renderingPage.value = false
    }

    override fun onCleared() {
        super.onCleared()
        lookupJob?.cancel()
        pageTranslateJob?.cancel()
        pageNotesJob?.cancel()
        summaryJob?.cancel()
        recapJob?.cancel()
        askBookJob?.cancel()
        readAlongPrepJob?.cancel()
        audiobookPrefetchJob?.cancel()
        persistPageJob?.cancel()
        sleepTimerJob?.cancel()
        prefetchJob?.cancel()
        searchJob?.cancel()
        quizJob?.cancel()
        val dirtyPage = pendingPersistPage
        pendingPersistPage = null
        if (dirtyPage != null) {
            persistCleanupScope.launch {
                runCatching { bookDao.updateReadingProgress(bookId, dirtyPage.first, dirtyPage.second) }
            }
        }
        ttsManager.stop()
        if (ownsReadAlongService || ReadAlongAudioBridge.ownerToken === this) {
            ownsReadAlongService = false
            if (ReadAlongAudioBridge.ownerToken === this) {
                ReadAlongAudioBridge.ownerToken = null
                ReadAlongAudioBridge.onPlayOnly = null
                ReadAlongAudioBridge.onPauseOnly = null
                ReadAlongAudioBridge.onTogglePlayPause = null
                ReadAlongAudioBridge.onPrevSentence = null
                ReadAlongAudioBridge.onNextSentence = null
                ReadAlongAudioBridge.onStop = null
            }
            appContext?.applicationContext?.let { ReadAlongAudioService.stop(it) }
        }
        _pdfSession.value?.close()
        _pdfSession.value = null
        _epubSession.value = null
    }

    companion object {
        private val persistCleanupScope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
        private val PAGE_NUMBER_ONLY_REGEX = Regex("^[-–—•\\s]*\\d{1,4}(\\s*/\\s*\\d{1,4})?[-–—•\\s]*$")
        private val NON_ALNUM_REGEX = Regex("[^\\p{L}\\p{N}]")

        /**
         * Strips non-narrative running page headers (e.g. "A THOUSAND SPLENDID SUNS" at the top
         * of every page) and standalone page numbers (e.g. "16") so Read-Along highlights never
         * shift behind by 1 line compared to the spoken Bangla translation.
         */
        internal fun filterNarrativePdfSentences(
            pdfGroupedSentences: List<Pair<Int, String>>,
            bookTitle: String
        ): List<Pair<Int, String>> {
            if (pdfGroupedSentences.size <= 1) return pdfGroupedSentences
            val normalizedTitle = bookTitle.lowercase().replace(NON_ALNUM_REGEX, "")
            val filtered = pdfGroupedSentences.filterIndexed { pos, (_, raw) ->
                val text = raw.trim()
                val isEdge = pos <= 1 || pos >= pdfGroupedSentences.size - 2
                if (!isEdge) return@filterIndexed true

                if (PAGE_NUMBER_ONLY_REGEX.matches(text)) return@filterIndexed false

                val normText = text.lowercase().replace(NON_ALNUM_REGEX, "")
                val matchesBookHeader = normalizedTitle.length >= 4 && normText.length >= 4 &&
                    text.length <= 72 &&
                    (normText == normalizedTitle ||
                        (text.none { it.isLowerCase() } && (normalizedTitle.contains(normText) || normText.contains(normalizedTitle))))
                !matchesBookHeader
            }
            return filtered.ifEmpty { pdfGroupedSentences }
        }

        /**
         * Character-weight midpoint alignment fallback for pre-cached plain-text translations.
         * Matches each Bangla sentence's cumulative text position against the PDF narrative
         * sentences' cumulative text span so short/long sentences stay aligned accurately.
         */
        internal fun mapBanglaSentencesToPdfIndicesByWeight(
            banglaSentences: List<String>,
            pdfGroupedSentences: List<Pair<Int, String>>
        ): List<Int> {
            if (pdfGroupedSentences.isEmpty() || banglaSentences.isEmpty()) return emptyList()
            if (banglaSentences.size == pdfGroupedSentences.size) {
                return pdfGroupedSentences.map { it.first }
            }

            val pdfWeights = pdfGroupedSentences.map { it.second.length.coerceAtLeast(8).toDouble() }
            val pdfTotal = pdfWeights.sum().coerceAtLeast(1.0)
            val pdfEnds = DoubleArray(pdfGroupedSentences.size)
            var pdfAcc = 0.0
            for (i in pdfWeights.indices) {
                pdfAcc += pdfWeights[i]
                pdfEnds[i] = pdfAcc / pdfTotal
            }

            val bnWeights = banglaSentences.map { it.length.coerceAtLeast(8).toDouble() }
            val bnTotal = bnWeights.sum().coerceAtLeast(1.0)
            var bnAcc = 0.0
            return bnWeights.map { w ->
                val midRatio = ((bnAcc + w * 0.5) / bnTotal).coerceIn(0.0, 0.9999)
                bnAcc += w
                var matchIdx = pdfEnds.indexOfFirst { midRatio <= it }
                if (matchIdx < 0) matchIdx = pdfGroupedSentences.lastIndex
                pdfGroupedSentences[matchIdx].first
            }
        }
    }
}
