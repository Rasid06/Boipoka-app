package com.example.ui.screens

import android.app.Activity
import android.content.Context
import android.content.ContextWrapper
import android.view.WindowManager
import androidx.activity.compose.BackHandler
import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.core.FastOutSlowInEasing
import androidx.compose.animation.core.tween
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.scaleIn
import androidx.compose.animation.scaleOut
import androidx.compose.animation.slideInVertically
import androidx.compose.animation.slideOutVertically
import androidx.compose.animation.togetherWith
import androidx.compose.ui.graphics.TransformOrigin
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.pager.rememberPagerState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.automirrored.filled.MenuBook
import androidx.compose.material.icons.filled.AutoAwesome
import androidx.compose.material.icons.filled.Bookmark
import androidx.compose.material.icons.filled.BookmarkBorder
import androidx.compose.material.icons.filled.EditNote
import androidx.compose.material.icons.filled.Forum
import androidx.compose.material.icons.filled.Groups
import androidx.compose.material.icons.filled.Headphones
import androidx.compose.material.icons.filled.Language
import androidx.compose.material.icons.filled.MoreVert
import androidx.compose.material.icons.filled.PictureAsPdf
import androidx.compose.material.icons.filled.Quiz
import androidx.compose.material.icons.filled.Search
import androidx.compose.material.icons.filled.Splitscreen
import androidx.compose.material.icons.filled.Tune
import androidx.compose.material.icons.filled.VerifiedUser
import androidx.compose.material.icons.filled.ZoomIn
import androidx.compose.material.icons.filled.ZoomOut
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Scaffold
import androidx.compose.material3.ScrollableTabRow
import androidx.compose.material3.SnackbarHost
import androidx.compose.material3.SnackbarHostState
import androidx.compose.material3.Surface
import androidx.compose.material3.Tab
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.TopAppBar
import androidx.compose.material3.TopAppBarDefaults
import androidx.compose.material3.VerticalDivider
import androidx.compose.material3.rememberModalBottomSheetState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.runtime.withFrameNanos
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.example.R
import com.example.ReaderHardwareKeyBridge
import com.example.data.audio.ReadAlongAudioBridge
import com.example.data.audio.ReadAlongAudioService
import com.example.data.language.LanguageRegistry
import com.example.viewmodel.ReaderViewModel
import kotlinx.coroutines.delay
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import kotlin.math.abs

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun ReaderScreen(
    viewModel: ReaderViewModel,
    onBack: () -> Unit,
    onOpenConvertedBook: (String) -> Unit = {},
    modifier: Modifier = Modifier
) {
    val book by viewModel.book.collectAsStateWithLifecycle()
    val currentPage by viewModel.currentPage.collectAsStateWithLifecycle()
    val selectedTone by viewModel.selectedTone.collectAsStateWithLifecycle()
    val paperMode by viewModel.readerPaperMode.collectAsStateWithLifecycle()
    val sourceLanguage by viewModel.sourceLanguage.collectAsStateWithLifecycle()
    val sourceVariant by viewModel.sourceVariant.collectAsStateWithLifecycle()
    val targetLanguage by viewModel.targetLanguage.collectAsStateWithLifecycle()
    val targetVariant by viewModel.targetVariant.collectAsStateWithLifecycle()
    val detectedLanguage by viewModel.detectedLanguage.collectAsStateWithLifecycle()
    val translationMode by viewModel.translationMode.collectAsStateWithLifecycle()
    val translationProfile by viewModel.translationProfile.collectAsStateWithLifecycle()
    val summaryDepth by viewModel.summaryDepth.collectAsStateWithLifecycle()
    val bnFontSize by viewModel.bnFontSize.collectAsStateWithLifecycle()
    val bnLineHeightMultiplier by viewModel.bnLineHeightMultiplier.collectAsStateWithLifecycle()
    val bnFontFamily by viewModel.bnFontFamily.collectAsStateWithLifecycle()
    val enableAsyncQc by viewModel.enableAsyncQc.collectAsStateWithLifecycle()
    val pdfSession by viewModel.pdfSession.collectAsStateWithLifecycle()
    val epubSession by viewModel.epubSession.collectAsStateWithLifecycle()
    val activePdfSelection by viewModel.activePdfSelection.collectAsStateWithLifecycle()
    val showFloatingLookup by viewModel.showFloatingLookup.collectAsStateWithLifecycle()
    val scrollToPageEvent by viewModel.scrollToPageEvent.collectAsStateWithLifecycle()
    val pageCache by viewModel.pageCache.collectAsStateWithLifecycle()
    val summaryCache by viewModel.anyTonePageSummaryCache.collectAsStateWithLifecycle()
    val translationState by viewModel.translationState.collectAsStateWithLifecycle()
    val summaryState by viewModel.summaryState.collectAsStateWithLifecycle()
    val lookupState by viewModel.lookupState.collectAsStateWithLifecycle()
    val streamingLookupText by viewModel.streamingLookupText.collectAsStateWithLifecycle()
    val streamingPageTranslation by viewModel.streamingPageTranslation.collectAsStateWithLifecycle()
    val activeLookup by viewModel.activeLookup.collectAsStateWithLifecycle()
    val recentLookups by viewModel.recentLookups.collectAsStateWithLifecycle()
    val qcReviewing by viewModel.qcReviewing.collectAsStateWithLifecycle()
    val glossaryTerms by viewModel.glossaryTerms.collectAsStateWithLifecycle()
    val savedWords by viewModel.savedWordsForBook.collectAsStateWithLifecycle()
    val allBookPageCaches by viewModel.allBookPageCaches.collectAsStateWithLifecycle()
    val ttsState by viewModel.ttsState.collectAsStateWithLifecycle()
    val readAlongState by viewModel.readAlongState.collectAsStateWithLifecycle()
    val askBookMessages by viewModel.askBookMessages.collectAsStateWithLifecycle()
    val askBookState by viewModel.askBookState.collectAsStateWithLifecycle()
    val preferences by viewModel.preferences.collectAsStateWithLifecycle()
    val aiPerfMetrics by viewModel.aiPerfMetrics.collectAsStateWithLifecycle()
    val toastMessage by viewModel.toastMessage.collectAsStateWithLifecycle()
    val isPrefetchingNextPage by viewModel.isPrefetchingNextPage.collectAsStateWithLifecycle()
    val bookSearchQuery by viewModel.bookSearchQuery.collectAsStateWithLifecycle()
    val bookSearchMatches by viewModel.bookSearchMatches.collectAsStateWithLifecycle()
    val isSearchingBook by viewModel.isSearchingBook.collectAsStateWithLifecycle()
    val bookSearchProgress by viewModel.bookSearchProgress.collectAsStateWithLifecycle()
    val storyRecap by viewModel.storyRecap.collectAsStateWithLifecycle()
    val recapState by viewModel.recapState.collectAsStateWithLifecycle()
    val pageQuizResult by viewModel.pageQuizResult.collectAsStateWithLifecycle()
    val quizState by viewModel.quizState.collectAsStateWithLifecycle()
    val tocEntries by viewModel.tocEntries.collectAsStateWithLifecycle()

    val context = LocalContext.current
    val snackbarHostState = remember { SnackbarHostState() }
    val scope = rememberCoroutineScope()
    val lazyListState = rememberLazyListState()

    var studioTab by remember { mutableIntStateOf(1) } // 0=Lookup, 1=Page AI, 2=QC, 3=Bookmarks, 4=Export, 5=Ask Book, 6=Story Recap, 7=Quiz
    var showStudioSheet by remember { mutableStateOf(false) }
    var showSearchSheet by remember { mutableStateOf(false) }
    var showNotebookSheet by remember { mutableStateOf(false) }
    var showComfortSheet by remember { mutableStateOf(false) }
    var splitBilingualMode by remember { mutableStateOf(false) }
    var showHandsFreeAudiobook by remember { mutableStateOf(false) }
    var autoScrollEnabled by remember { mutableStateOf(false) }
    var autoScrollPaused by remember { mutableStateOf(false) }
    var quoteCardPayload by remember { mutableStateOf<Pair<String, String>?>(null) }
    var showLanguagePicker by remember { mutableStateOf(false) }
    var showJumpDialog by remember { mutableStateOf(false) }
    var showExportStudioDialog by remember { mutableStateOf(false) }
    var showBanglaConverterSheet by remember { mutableStateOf(false) }
    var showTopChrome by remember { mutableStateOf(true) }
    var showMoreMenu by remember { mutableStateOf(false) }
    var showBottomToolsPopover by remember { mutableStateOf(false) }
    var tapTranslateEnabled by remember { mutableStateOf(true) }
    var zoomScale by remember { mutableFloatStateOf(1f) }

    val appContainer = remember(context) { com.example.viewmodel.AppContainer.getInstance(context) }
    val banglaConverter = remember(appContainer) { appContainer.banglaPdfConverter }
    val conversionState by banglaConverter.state.collectAsStateWithLifecycle()
    val offlinePackState by appContainer.onDeviceTranslator.state.collectAsStateWithLifecycle()

    val savedWordSet = remember(savedWords) { savedWords.map { it.word.lowercase() }.toSet() }
    val activeQueryKey = (activePdfSelection?.selectedText?.takeIf { it.isNotBlank() } ?: activeLookup?.queryText).orEmpty().trim()
    val activeSavedEntry = remember(savedWords, activeQueryKey) {
        if (activeQueryKey.isBlank()) null
        else savedWords.firstOrNull { it.word.equals(activeQueryKey, ignoreCase = true) }
    }
    val bookmarkedPages = book?.bookmarkedPageList().orEmpty()
    val isBookmarked = currentPage in bookmarkedPages
    val totalPages = (pdfSession?.pageCount ?: epubSession?.pageCount ?: book?.totalPages ?: 1).coerceAtLeast(1)
    val pdfPageTurnMode = preferences.pdfPageTurnMode
    val isPdfPageFlipMode = epubSession == null && pdfPageTurnMode == "flip"
    val pagerState = rememberPagerState(
        initialPage = currentPage.coerceIn(0, (totalPages - 1).coerceAtLeast(0)),
        pageCount = { totalPages.coerceAtLeast(1) }
    )

    // Keep Scroll and Page Flip positions seamlessly aligned whenever the user switches mode live
    LaunchedEffect(isPdfPageFlipMode) {
        val targetIdx = currentPage.coerceIn(0, (totalPages - 1).coerceAtLeast(0))
        if (isPdfPageFlipMode) {
            if (pagerState.currentPage != targetIdx) {
                pagerState.scrollToPage(targetIdx)
            }
        } else if (pdfSession != null || epubSession != null) {
            if (lazyListState.firstVisibleItemIndex != targetIdx) {
                lazyListState.scrollToItem(targetIdx)
            }
        }
    }
    val resolvedTarget = LanguageRegistry.resolveSelectionTag(targetLanguage, targetVariant)
    val resolvedSource = LanguageRegistry.resolveSelectionTag(sourceLanguage, sourceVariant)

    // Feature 4: Reading Session Timer (records 15s heartbeats into local Room ReadingSessionEntity)
    LaunchedEffect(Unit) {
        while (true) {
            delay(15_000L)
            viewModel.recordReadingHeartbeat(15)
        }
    }

    // Feature 5A: Keep Screen On while reading
    DisposableEffect(context, preferences.keepScreenOn) {
        val window = context.findActivity()?.window
        if (preferences.keepScreenOn) {
            window?.addFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON)
        } else {
            window?.clearFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON)
        }
        onDispose {
            window?.clearFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON)
        }
    }

    // Feature 5B: One-Hand Volume-Key Page Turn (yields automatically when Read-Along audio is active)
    DisposableEffect(preferences.volumeKeyPageTurn, readAlongState.active, totalPages) {
        if (preferences.volumeKeyPageTurn && !readAlongState.active) {
            ReaderHardwareKeyBridge.onVolumeKeyPageTurn = { delta ->
                val targetPage = (viewModel.currentPage.value + delta).coerceIn(0, (totalPages - 1).coerceAtLeast(0))
                if (targetPage != viewModel.currentPage.value) {
                    viewModel.goToPage(targetPage)
                }
                true
            }
        } else {
            ReaderHardwareKeyBridge.onVolumeKeyPageTurn = null
        }
        onDispose {
            ReaderHardwareKeyBridge.onVolumeKeyPageTurn = null
        }
    }

    // V14: Background Audiobook, MediaSession Bluetooth & Lock-Screen Controls Bridge
    val exportingAudiobookWav by viewModel.exportingAudiobookWav.collectAsStateWithLifecycle()
    var audioServiceStarted by remember { mutableStateOf(false) }
    DisposableEffect(context) {
        ReadAlongAudioBridge.onTogglePlayPause = { viewModel.toggleReadAlongPauseResume() }
        ReadAlongAudioBridge.onPauseOnly = { viewModel.pauseReadAlongIfPlaying() }
        ReadAlongAudioBridge.onPrevSentence = { viewModel.skipReadAlongSentence(-1) }
        ReadAlongAudioBridge.onNextSentence = { viewModel.skipReadAlongSentence(1) }
        ReadAlongAudioBridge.onStop = { viewModel.stopReadAlong() }
        onDispose {
            ReadAlongAudioBridge.onTogglePlayPause = null
            ReadAlongAudioBridge.onPauseOnly = null
            ReadAlongAudioBridge.onPrevSentence = null
            ReadAlongAudioBridge.onNextSentence = null
            ReadAlongAudioBridge.onStop = null
            if (audioServiceStarted) {
                ReadAlongAudioService.stop(context)
                audioServiceStarted = false
            }
        }
    }

    LaunchedEffect(
        readAlongState.active,
        readAlongState.paused,
        readAlongState.activeSentenceIndex,
        currentPage,
        book?.title,
        preferences.backgroundAudioEnabled
    ) {
        if (readAlongState.active && preferences.backgroundAudioEnabled) {
            val activeText = readAlongState.sentences
                .getOrNull(readAlongState.activeSentenceIndex)
                .orEmpty()
                .ifBlank { "বাংলা অডিওবুক চলছে..." }
            audioServiceStarted = true
            ReadAlongAudioService.startOrUpdate(
                context = context,
                bookTitle = book?.title ?: "BoiPoka Audiobook",
                subtitle = "Page ${currentPage + 1} • ${activeText.take(64)}",
                isPaused = readAlongState.paused
            )
        } else if (audioServiceStarted) {
            audioServiceStarted = false
            ReadAlongAudioService.stop(context)
        }
    }

    // V12: Hands-Free Smooth Auto-Scroll Mode (auto-pauses cleanly whenever lookup card is open)
    LaunchedEffect(autoScrollEnabled, autoScrollPaused, preferences.autoScrollSpeed, showFloatingLookup) {
        if (!autoScrollEnabled || autoScrollPaused || showFloatingLookup) return@LaunchedEffect
        var lastFrameNs = 0L
        while (isActive) {
            withFrameNanos { frameNs ->
                if (lastFrameNs != 0L) {
                    val dtSec = ((frameNs - lastFrameNs) / 1_000_000_000f).coerceIn(0f, 0.1f)
                    val pxPerSec = 52f * preferences.autoScrollSpeed.coerceIn(0.4f, 3.0f)
                    val consumed = lazyListState.dispatchRawDelta(pxPerSec * dtSec)
                    if (consumed == 0f && !lazyListState.canScrollForward) {
                        autoScrollPaused = true
                    }
                }
                lastFrameNs = frameNs
            }
        }
    }

    // Scroll LazyColumn or animate Page-Flip Pager whenever goToPage() or initial resume fires
    LaunchedEffect(scrollToPageEvent, pdfSession, epubSession, isPdfPageFlipMode) {
        val target = scrollToPageEvent?.first ?: return@LaunchedEffect
        if (pdfSession == null && epubSession == null) return@LaunchedEffect
        val clamped = target.coerceIn(0, (totalPages - 1).coerceAtLeast(0))
        if (isPdfPageFlipMode) {
            if (pagerState.currentPage != clamped) {
                if (abs(pagerState.currentPage - clamped) <= 2 && !preferences.reduceAnimations) {
                    pagerState.animateScrollToPage(
                        page = clamped,
                        animationSpec = tween(durationMillis = 460, easing = FastOutSlowInEasing)
                    )
                } else {
                    pagerState.scrollToPage(clamped)
                }
            }
        } else {
            if (abs(lazyListState.firstVisibleItemIndex - clamped) <= 3) {
                lazyListState.animateScrollToItem(clamped)
            } else {
                lazyListState.scrollToItem(clamped)
            }
        }
    }

    val providerFallbackStatus by viewModel.providerFallbackStatus.collectAsStateWithLifecycle()

    LaunchedEffect(toastMessage) {
        toastMessage?.let { msg ->
            snackbarHostState.showSnackbar(msg)
            viewModel.clearToast()
        }
    }

    LaunchedEffect(providerFallbackStatus) {
        providerFallbackStatus?.let { msg ->
            snackbarHostState.showSnackbar(msg)
            viewModel.dismissProviderFallbackStatus()
        }
    }

    LaunchedEffect(ttsState.errorMessage) {
        ttsState.errorMessage?.let { errMsg ->
            snackbarHostState.showSnackbar(errMsg)
            viewModel.clearTtsError()
        }
    }

    // Auto-close Hands-Free overlay if audiobook stops
    LaunchedEffect(readAlongState.active) {
        if (!readAlongState.active) showHandsFreeAudiobook = false
    }

    // Handle Back button cleanly: dismiss floating menu/lookup first, then bottom tools popover, then split view, then exit Zen Mode
    BackHandler(enabled = showMoreMenu || showFloatingLookup || showBottomToolsPopover || splitBilingualMode || !showTopChrome) {
        when {
            showMoreMenu -> showMoreMenu = false
            showFloatingLookup -> viewModel.dismissFloatingLookup()
            showBottomToolsPopover -> showBottomToolsPopover = false
            splitBilingualMode -> splitBilingualMode = false
            !showTopChrome -> showTopChrome = true
        }
    }

    val showCopyNotice: (String) -> Unit = { msg ->
        scope.launch { snackbarHostState.showSnackbar(msg) }
    }

    Scaffold(
        modifier = modifier.fillMaxSize(),
        contentWindowInsets = WindowInsets(0, 0, 0, 0),
        snackbarHost = { SnackbarHost(snackbarHostState) }
    ) { innerPadding ->
        BoxWithConstraints(
            modifier = Modifier
                .fillMaxSize()
                .padding(innerPadding)
        ) {
            val isDesktopSplit = maxWidth >= 840.dp
            val isLandscapeSplit = maxWidth >= 600.dp && !isDesktopSplit

            Row(modifier = Modifier.fillMaxSize()) {
                // LEFT / MAIN: Continuous Full-Width Interactive PDF/EPUB Reader (or Split-View Bilingual Mode!)
                val mainContainerModifier = Modifier
                    .weight(if (isDesktopSplit) 0.64f else 1f)
                    .fillMaxHeight()

                val readerCanvasPane: @Composable (Modifier) -> Unit = { paneModifier ->
                    Box(modifier = paneModifier) {
                    val activeEpub = epubSession
                    if (activeEpub != null) {
                        EpubReflowReaderView(
                            pages = activeEpub.pages,
                            lazyListState = lazyListState,
                            paperMode = paperMode,
                            fontSizeSp = bnFontSize,
                            onVisiblePageChanged = viewModel::onVisiblePageChanged,
                            onTapParagraphToTranslate = { pageIdx, para ->
                                showBottomToolsPopover = false
                                viewModel.lookupEpubParagraph(pageIdx, para)
                            },
                            onBlankTapToggleChrome = {
                                when {
                                    showFloatingLookup -> viewModel.dismissFloatingLookup()
                                    showBottomToolsPopover -> showBottomToolsPopover = false
                                    else -> showTopChrome = !showTopChrome
                                }
                            },
                            modifier = Modifier.fillMaxSize()
                        )
                    } else if (isPdfPageFlipMode) {
                        PageFlipPdfCanvas(
                            session = pdfSession,
                            totalPages = totalPages,
                            pagerState = pagerState,
                            zoomScale = zoomScale,
                            paperMode = paperMode,
                            tapTranslateEnabled = tapTranslateEnabled,
                            activeSelection = activePdfSelection,
                            savedWordsForBook = savedWords,
                            activeReadAlongPageIndex = if (readAlongState.active) readAlongState.pageIndex else null,
                            activeReadAlongSentenceIndex = readAlongState.activePdfSentenceIndex,
                            onZoomChange = { zoomScale = it },
                            onVisiblePageChanged = viewModel::onVisiblePageChanged,
                            onSelectionCommitted = {
                                showBottomToolsPopover = false
                                viewModel.onPdfSelectionCommitted(it)
                            },
                            onEmptyAreaTapped = {
                                when {
                                    showFloatingLookup -> viewModel.dismissFloatingLookup()
                                    showBottomToolsPopover -> showBottomToolsPopover = false
                                    else -> showTopChrome = !showTopChrome
                                }
                            },
                            onRenderTimeMs = { /* tracked inside session/manager */ },
                            modifier = Modifier.fillMaxSize()
                        )
                    } else {
                        ContinuousPdfCanvas(
                            session = pdfSession,
                            totalPages = totalPages,
                            listState = lazyListState,
                            zoomScale = zoomScale,
                            paperMode = paperMode,
                            tapTranslateEnabled = tapTranslateEnabled,
                            activeSelection = activePdfSelection,
                            savedWordsForBook = savedWords,
                            activeReadAlongPageIndex = if (readAlongState.active) readAlongState.pageIndex else null,
                            activeReadAlongSentenceIndex = readAlongState.activePdfSentenceIndex,
                            onZoomChange = { zoomScale = it },
                            onVisiblePageChanged = viewModel::onVisiblePageChanged,
                            onSelectionCommitted = {
                                showBottomToolsPopover = false
                                viewModel.onPdfSelectionCommitted(it)
                            },
                            onEmptyAreaTapped = {
                                when {
                                    showFloatingLookup -> viewModel.dismissFloatingLookup()
                                    showBottomToolsPopover -> showBottomToolsPopover = false
                                    else -> showTopChrome = !showTopChrome
                                }
                            },
                            onRenderTimeMs = { /* tracked inside session/manager */ },
                            modifier = Modifier.fillMaxSize()
                        )
                    }

                    // Jump-free Overlay TopAppBar (zero duplicate status bar insets; slides smoothly in Zen Mode without shifting PDF!)
                    androidx.compose.animation.AnimatedVisibility(
                        visible = showTopChrome,
                        enter = slideInVertically { -it },
                        exit = slideOutVertically { -it },
                        modifier = Modifier.align(Alignment.TopCenter)
                    ) {
                        Column {
                            TopAppBar(
                                windowInsets = WindowInsets(0, 0, 0, 0),
                                title = {
                                    Column(
                                        modifier = Modifier.fillMaxWidth(),
                                        verticalArrangement = Arrangement.spacedBy(1.dp)
                                    ) {
                                        Text(
                                            text = book?.title ?: "Reader",
                                            style = MaterialTheme.typography.titleSmall,
                                            maxLines = 1,
                                            softWrap = false,
                                            overflow = TextOverflow.Ellipsis,
                                            modifier = Modifier.testTag("reader_top_title")
                                        )
                                        Text(
                                            text = buildString {
                                                append("Page ${currentPage + 1}/$totalPages • ${paperMode.replaceFirstChar { it.uppercase() }}")
                                                if (isPrefetchingNextPage) append(" • পরের পাতা রেডি...")
                                            },
                                            style = MaterialTheme.typography.labelSmall,
                                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                                            maxLines = 1,
                                            softWrap = false,
                                            overflow = TextOverflow.Ellipsis,
                                            modifier = Modifier.testTag("reader_top_subtitle")
                                        )
                                    }
                                },
                                navigationIcon = {
                                    IconButton(
                                        onClick = onBack,
                                        modifier = Modifier.testTag("reader_back_button")
                                    ) {
                                        Icon(
                                            Icons.AutoMirrored.Filled.ArrowBack,
                                            contentDescription = stringResource(R.string.cd_back)
                                        )
                                    }
                                },
                                actions = {
                                    // 1. Compact translation language toggle pill (e.g., BN or EN→BN)
                                    val srcShort = resolvedSource.substringBefore('-').uppercase()
                                    val tgtShort = resolvedTarget.substringBefore('-').uppercase()
                                    val langPillText = if (srcShort == "AUTO") tgtShort else "$srcShort→$tgtShort"
                                    Surface(
                                        color = MaterialTheme.colorScheme.primaryContainer,
                                        shape = RoundedCornerShape(50),
                                        modifier = Modifier
                                            .clickable { showLanguagePicker = true }
                                            .testTag("reader_language_pill")
                                    ) {
                                        Row(
                                            modifier = Modifier.padding(horizontal = 9.dp, vertical = 5.dp),
                                            verticalAlignment = Alignment.CenterVertically,
                                            horizontalArrangement = Arrangement.spacedBy(4.dp)
                                        ) {
                                            Icon(
                                                Icons.Default.Language,
                                                contentDescription = "Select languages",
                                                tint = MaterialTheme.colorScheme.onPrimaryContainer,
                                                modifier = Modifier.size(14.dp)
                                            )
                                            Text(
                                                text = langPillText,
                                                style = MaterialTheme.typography.labelSmall,
                                                color = MaterialTheme.colorScheme.onPrimaryContainer,
                                                maxLines = 1,
                                                softWrap = false
                                            )
                                        }
                                    }

                                    // 2. Search inside book
                                    IconButton(
                                        onClick = { showSearchSheet = true },
                                        modifier = Modifier
                                            .size(40.dp)
                                            .testTag("reader_search_button")
                                    ) {
                                        Icon(
                                            Icons.Default.Search,
                                            contentDescription = "Search inside book & bookmarks",
                                            modifier = Modifier.size(21.dp)
                                        )
                                    }

                                    // 3. Bookmark toggle
                                    IconButton(
                                        onClick = { viewModel.toggleBookmark() },
                                        modifier = Modifier
                                            .size(40.dp)
                                            .testTag("reader_bookmark_button")
                                    ) {
                                        Icon(
                                            imageVector = if (isBookmarked) Icons.Default.Bookmark else Icons.Default.BookmarkBorder,
                                            contentDescription = stringResource(R.string.cd_bookmark),
                                            tint = if (isBookmarked) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.onSurface,
                                            modifier = Modifier.size(21.dp)
                                        )
                                    }

                                    // 4. Clean overflow menu trigger (renders as a true overlay in root BoxWithConstraints — zero page reflow!)
                                    IconButton(
                                        onClick = { showMoreMenu = !showMoreMenu },
                                        modifier = Modifier
                                            .size(40.dp)
                                            .testTag("reader_more_menu_button")
                                    ) {
                                        Icon(
                                            imageVector = Icons.Default.MoreVert,
                                            contentDescription = "More reader options",
                                            modifier = Modifier.size(21.dp)
                                        )
                                    }
                                },
                                colors = TopAppBarDefaults.topAppBarColors(
                                    containerColor = MaterialTheme.colorScheme.surface.copy(alpha = 0.97f)
                                ),
                                modifier = Modifier.testTag("reader_top_app_bar")
                            )
                            HorizontalDivider(
                                thickness = 0.6.dp,
                                color = MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.55f)
                            )
                        }
                    }

                    // Live floating progress banner while a Bangla PDF conversion runs in background
                    if (conversionState.phase != com.example.data.pdf.BanglaConversionPhase.IDLE) {
                        Box(
                            modifier = Modifier
                                .align(Alignment.TopCenter)
                                .fillMaxWidth()
                                .padding(
                                    start = 12.dp,
                                    end = 12.dp,
                                    top = if (showTopChrome) 64.dp else 12.dp
                                )
                        ) {
                            ActiveBanglaConversionBanner(
                                state = conversionState,
                                onClick = { showBanglaConverterSheet = true },
                                onPause = { banglaConverter.pauseOrCancelConversion() }
                            )
                        }
                    }

                    // Pure distraction-free Zen Mode: tap any blank page area to reveal Top/Bottom bars (page numbers already appear cleanly at bottom-right of each page)

                    // Floating BoiPoka v12 Translation Popover Card
                    FloatingLookupPopoverCard(
                        visible = showFloatingLookup,
                        selection = activePdfSelection,
                        lookupState = lookupState,
                        activeLookup = activeLookup,
                        streamingLookupText = streamingLookupText,
                        loadingStatusHint = viewModel.providerFallbackStatus.collectAsStateWithLifecycle().value.orEmpty(),
                        translationMode = translationMode,
                        bnFontSize = bnFontSize,
                        bnLineHeightMultiplier = bnLineHeightMultiplier,
                        bnFontFamily = bnFontFamily,
                        qcReviewing = qcReviewing,
                        savedWordSet = savedWordSet,
                        ttsState = ttsState,
                        activeHighlightColor = activeSavedEntry?.highlightColor.orEmpty(),
                        activePersonalNote = activeSavedEntry?.personalNote.orEmpty(),
                        onExpandToSentence = viewModel::expandSelectionToSentence,
                        onSpeakSource = { txt, lang -> viewModel.speakSource(txt, "pop_src", lang) },
                        onSpeakTarget = { txt, lang -> viewModel.speakTarget(txt, "pop_tgt", lang) },
                        onSaveWord = viewModel::saveActiveLookupToWordbook,
                        onSelectHighlight = viewModel::saveHighlightForActiveSelection,
                        onSavePersonalNote = viewModel::savePersonalNoteForActiveSelection,
                        onSimplify = viewModel::simplifyActiveLookup,
                        onRetranslate = viewModel::retranslateActiveLookup,
                        onToggleEngine = viewModel::toggleTranslationModeAndRefresh,
                        onDismiss = viewModel::dismissFloatingLookup,
                        onCopyNotice = showCopyNotice,
                        onShareQuoteCard = { src, bn ->
                            quoteCardPayload = src to bn
                        },
                        modifier = Modifier
                            .align(Alignment.BottomCenter)
                            .padding(
                                start = 12.dp,
                                end = 12.dp,
                                bottom = when {
                                    readAlongState.active && showTopChrome -> 244.dp
                                    readAlongState.active -> 192.dp
                                    showTopChrome -> 84.dp
                                    else -> 24.dp
                                }
                            )
                    )

                    // Phase 4 + V14: Docked Read-Along Neural Bangla Audiobook Mini Player Strip
                    ReadAlongMiniPlayerStrip(
                        readAlongState = readAlongState,
                        ttsState = ttsState,
                        bnFontFamily = bnFontFamily,
                        onTogglePlayPause = viewModel::toggleReadAlongPauseResume,
                        onPrevSentence = { viewModel.skipReadAlongSentence(-1) },
                        onNextSentence = { viewModel.skipReadAlongSentence(1) },
                        onStop = viewModel::stopReadAlong,
                        onToggleAutoAdvance = viewModel::toggleAutoAdvancePages,
                        onCycleSleepTimer = viewModel::cycleSleepTimer,
                        onCycleSpeed = viewModel::cycleSpeechRate,
                        onOpenHandsFree = { showHandsFreeAudiobook = true },
                        onSeekSentence = viewModel::seekReadAlongSentence,
                        onExportAudio = { viewModel.exportActivePageAudiobookWav(context) },
                        exportingAudio = exportingAudiobookWav,
                        modifier = Modifier
                            .align(Alignment.BottomCenter)
                            .padding(
                                start = 12.dp,
                                end = 12.dp,
                                bottom = if (showTopChrome) 68.dp else 14.dp
                            )
                    )

                    // V12: Compact Hands-Free Auto-Scroll Floating Capsule
                    if (autoScrollEnabled) {
                        AutoScrollFloatingCapsule(
                            isRunning = !autoScrollPaused && !showFloatingLookup,
                            speed = preferences.autoScrollSpeed,
                            onToggleRunning = { autoScrollPaused = !autoScrollPaused },
                            onCycleSpeed = {
                                val speeds = listOf(0.7f, 1.0f, 1.5f, 2.0f)
                                val next = speeds.firstOrNull { it > preferences.autoScrollSpeed + 0.05f } ?: speeds.first()
                                viewModel.setAutoScrollSpeed(next)
                            },
                            onClose = {
                                autoScrollEnabled = false
                                autoScrollPaused = false
                            },
                            modifier = Modifier
                                .align(Alignment.BottomEnd)
                                .padding(
                                    end = 12.dp,
                                    bottom = when {
                                        readAlongState.active && showTopChrome -> 244.dp
                                        readAlongState.active -> 192.dp
                                        showTopChrome -> 76.dp
                                        else -> 18.dp
                                    }
                                )
                        )
                    }

                    // Floating BoiPoka v12 Bottom Capsule Toolbar (synchronized with Zen Mode!)
                    androidx.compose.animation.AnimatedVisibility(
                        visible = showTopChrome,
                        enter = slideInVertically { it },
                        exit = slideOutVertically { it },
                        modifier = Modifier.align(Alignment.BottomCenter)
                    ) {
                        FloatingReaderBottomBar(
                            currentPage = currentPage,
                            totalPages = totalPages,
                            zoomScale = zoomScale,
                            tapTranslateEnabled = tapTranslateEnabled,
                            showToolsPopover = showBottomToolsPopover,
                            onToggleToolsPopover = { showBottomToolsPopover = !showBottomToolsPopover },
                            onDismissToolsPopover = { showBottomToolsPopover = false },
                            isReadAlongActive = readAlongState.active,
                            onStartReadAlong = {
                                showBottomToolsPopover = false
                                viewModel.dismissFloatingLookup()
                                if (readAlongState.active) {
                                    viewModel.toggleReadAlongPauseResume()
                                } else {
                                    viewModel.startPageReadAlong()
                                }
                            },
                            onOpenAskBook = {
                                showBottomToolsPopover = false
                                studioTab = 5
                                viewModel.dismissFloatingLookup()
                                if (!isDesktopSplit) showStudioSheet = true
                            },
                            onPrevPage = { viewModel.goToPage(currentPage - 1) },
                            onNextPage = { viewModel.goToPage(currentPage + 1) },
                            onOpenJumpDialog = { showJumpDialog = true },
                            onZoomOut = { zoomScale = (zoomScale - 0.25f).coerceAtLeast(1f) },
                            onZoomIn = { zoomScale = (zoomScale + 0.25f).coerceAtMost(3.0f) },
                            onFitWidth = { zoomScale = 1f },
                            onToggleTapMode = {
                                tapTranslateEnabled = !tapTranslateEnabled
                                scope.launch {
                                    snackbarHostState.showSnackbar(
                                        if (tapTranslateEnabled) "Tap-to-Translate ON (tap word, double-tap sentence, or long-press & drag)"
                                        else "Tap-to-Translate OFF (long-press & drag still translates passages)"
                                    )
                                }
                            },
                            onPageTranslate = {
                                showBottomToolsPopover = false
                                studioTab = 1
                                viewModel.dismissFloatingLookup()
                                if (!isDesktopSplit) showStudioSheet = true
                                viewModel.translateCurrentPage()
                            },
                            onPageSummary = {
                                showBottomToolsPopover = false
                                studioTab = 1
                                viewModel.dismissFloatingLookup()
                                if (!isDesktopSplit) showStudioSheet = true
                                viewModel.summarizeCurrentPage()
                            },
                            onOpenStudio = {
                                showBottomToolsPopover = false
                                viewModel.dismissFloatingLookup()
                                if (!isDesktopSplit) showStudioSheet = true
                            }
                        )
                    }
                    }
                }

                // Render single canvas or active Bilingual Split-View (Portrait top/bottom or Landscape side-by-side)
                if (splitBilingualMode && !isDesktopSplit) {
                    val bilingualPane: @Composable (Modifier) -> Unit = { paneMod ->
                        BilingualSplitPane(
                            currentPage = currentPage,
                            totalPages = totalPages,
                            pageCache = pageCache,
                            translationState = translationState,
                            streamingPageTranslation = streamingPageTranslation,
                            bnFontSize = bnFontSize,
                            bnLineHeightMultiplier = bnLineHeightMultiplier,
                            bnFontFamily = bnFontFamily,
                            onTranslatePage = { viewModel.translateCurrentPage(false) },
                            onStartReadAlong = { viewModel.startPageReadAlong(currentPage) },
                            onOpenQuiz = {
                                studioTab = 7
                                showStudioSheet = true
                            },
                            onShareQuoteCard = { src, bn -> quoteCardPayload = src to bn },
                            onCloseSplitView = { splitBilingualMode = false },
                            modifier = paneMod
                        )
                    }
                    if (isLandscapeSplit) {
                        Row(modifier = mainContainerModifier) {
                            readerCanvasPane(Modifier.weight(0.55f).fillMaxHeight())
                            VerticalDivider()
                            bilingualPane(Modifier.weight(0.45f).fillMaxHeight())
                        }
                    } else {
                        Column(modifier = mainContainerModifier) {
                            readerCanvasPane(Modifier.weight(0.54f).fillMaxWidth())
                            HorizontalDivider(thickness = 1.dp, color = MaterialTheme.colorScheme.outlineVariant)
                            bilingualPane(Modifier.weight(0.46f).fillMaxWidth())
                        }
                    }
                } else {
                    readerCanvasPane(mainContainerModifier)
                }

                // RIGHT SIDEBAR (Tablet / Wide Screen — matches BoiPoka Web Desktop SS #3)
                if (isDesktopSplit) {
                    VerticalDivider()
                    Surface(
                        color = MaterialTheme.colorScheme.surface,
                        modifier = Modifier
                            .weight(0.36f)
                            .fillMaxHeight()
                    ) {
                        ReaderStudioPanelContent(
                            studioTab = studioTab,
                            onSelectTab = { studioTab = it },
                            currentPage = currentPage,
                            totalPages = totalPages,
                            selectedTone = selectedTone,
                            resolvedTarget = resolvedTarget,
                            translationMode = translationMode,
                            translationProfile = translationProfile,
                            summaryDepth = summaryDepth,
                            bnFontSize = bnFontSize,
                            bnLineHeightMultiplier = bnLineHeightMultiplier,
                            bnFontFamily = bnFontFamily,
                            enableAsyncQc = enableAsyncQc,
                            pageCache = pageCache,
                            summaryCache = summaryCache,
                            translationState = translationState,
                            streamingPageTranslation = streamingPageTranslation,
                            summaryState = summaryState,
                            lookupState = lookupState,
                            activeLookup = activeLookup,
                            recentLookups = recentLookups,
                            qcReviewing = qcReviewing,
                            glossaryTerms = glossaryTerms,
                            savedWordSet = savedWordSet,
                            bookmarkedPages = bookmarkedPages,
                            ttsState = ttsState,
                            askBookMessages = askBookMessages,
                            askBookState = askBookState,
                            dailyAiCallsUsed = preferences.dailyAiCallsUsed,
                            dailyAiLimit = preferences.dailyAiLimit,
                            sessionCacheHits = aiPerfMetrics.cacheHits,
                            storyRecap = storyRecap,
                            recapState = recapState,
                            pageQuizResult = pageQuizResult,
                            quizState = quizState,
                            viewModel = viewModel,
                            onCopyNotice = showCopyNotice,
                            onShareQuoteCard = { src, bn -> quoteCardPayload = src to bn },
                            onJumpFromBookmark = { page -> viewModel.goToPage(page) }
                        )
                    }
                }
            }

            // Full-Screen AMOLED Hands-Free / Driving & Bedtime Audiobook Overlay
            if (showHandsFreeAudiobook && readAlongState.active) {
                HandsFreeAudiobookOverlay(
                    bookTitle = book?.title ?: "BoiPoka Audiobook",
                    readAlongState = readAlongState,
                    ttsState = ttsState,
                    bnFontFamily = bnFontFamily,
                    onTogglePlayPause = viewModel::toggleReadAlongPauseResume,
                    onPrevSentence = { viewModel.skipReadAlongSentence(-1) },
                    onNextSentence = { viewModel.skipReadAlongSentence(1) },
                    onToggleAutoAdvance = viewModel::toggleAutoAdvancePages,
                    onCycleSleepTimer = viewModel::cycleSleepTimer,
                    onCycleSpeed = viewModel::cycleSpeechRate,
                    onStopAndClose = {
                        showHandsFreeAudiobook = false
                        viewModel.stopReadAlong()
                    },
                    onCollapse = { showHandsFreeAudiobook = false },
                    onSeekSentence = viewModel::seekReadAlongSentence,
                    onExportAudio = { viewModel.exportActivePageAudiobookWav(context) },
                    exportingAudio = exportingAudiobookWav
                )
            }

            // True Floating Reader More Menu Overlay (inside root BoxWithConstraints so page text NEVER reflows!)
            AnimatedVisibility(
                visible = showMoreMenu,
                enter = fadeIn(tween(160)) + scaleIn(
                    initialScale = 0.94f,
                    transformOrigin = TransformOrigin(0.95f, 0.05f),
                    animationSpec = tween(180, easing = FastOutSlowInEasing)
                ),
                exit = fadeOut(tween(120)) + scaleOut(
                    targetScale = 0.95f,
                    transformOrigin = TransformOrigin(0.95f, 0.05f),
                    animationSpec = tween(120)
                ),
                modifier = Modifier.fillMaxSize()
            ) {
                Box(modifier = Modifier.fillMaxSize()) {
                    // Dim scrim to dismiss menu without interacting with underlying page
                    Box(
                        modifier = Modifier
                            .fillMaxSize()
                            .background(Color.Black.copy(alpha = 0.38f))
                            .clickable(
                                interactionSource = remember { MutableInteractionSource() },
                                indication = null
                            ) { showMoreMenu = false }
                    )
                    Surface(
                        shape = RoundedCornerShape(18.dp),
                        color = MaterialTheme.colorScheme.surfaceContainerHigh,
                        border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.7f)),
                        shadowElevation = 10.dp,
                        modifier = Modifier
                            .align(Alignment.TopEnd)
                            .padding(top = 58.dp, end = 12.dp)
                            .widthIn(min = 240.dp, max = 290.dp)
                            .testTag("reader_more_dropdown")
                    ) {
                        Column(modifier = Modifier.padding(vertical = 6.dp)) {
                            if (!isDesktopSplit) {
                                DropdownMenuItem(
                                    text = {
                                        Text(
                                            if (splitBilingualMode) "Close Split Bilingual View"
                                            else "Split Bilingual View",
                                            maxLines = 1,
                                            overflow = TextOverflow.Ellipsis
                                        )
                                    },
                                    leadingIcon = {
                                        Icon(
                                            Icons.Default.Splitscreen,
                                            contentDescription = null,
                                            tint = if (splitBilingualMode) MaterialTheme.colorScheme.primary
                                            else MaterialTheme.colorScheme.onSurfaceVariant
                                        )
                                    },
                                    onClick = {
                                        showMoreMenu = false
                                        splitBilingualMode = !splitBilingualMode
                                        if (splitBilingualMode && pageCache?.banglaTranslation.isNullOrBlank()) {
                                            viewModel.translateCurrentPage(false)
                                        }
                                    },
                                    modifier = Modifier.testTag("reader_split_view_button")
                                )
                            }
                            if (epubSession == null) {
                                DropdownMenuItem(
                                    text = {
                                        Text(
                                            if (isPdfPageFlipMode) "Page Mode: ফ্লিপ → স্ক্রল"
                                            else "Page Mode: স্ক্রল → পেজ ফ্লিপ",
                                            maxLines = 1,
                                            overflow = TextOverflow.Ellipsis
                                        )
                                    },
                                    leadingIcon = {
                                        Icon(
                                            Icons.AutoMirrored.Filled.MenuBook,
                                            contentDescription = null,
                                            tint = if (isPdfPageFlipMode) MaterialTheme.colorScheme.primary
                                            else MaterialTheme.colorScheme.onSurfaceVariant
                                        )
                                    },
                                    onClick = {
                                        showMoreMenu = false
                                        val nextMode = if (isPdfPageFlipMode) "scroll" else "flip"
                                        if (nextMode == "flip") autoScrollEnabled = false
                                        viewModel.setPdfPageTurnMode(nextMode)
                                    },
                                    modifier = Modifier.testTag("reader_page_turn_mode_button")
                                )
                            }
                            DropdownMenuItem(
                                text = {
                                    Text(
                                        "Font, Theme & Comfort",
                                        maxLines = 1,
                                        overflow = TextOverflow.Ellipsis
                                    )
                                },
                                leadingIcon = {
                                    Icon(
                                        Icons.Default.Tune,
                                        contentDescription = null,
                                        tint = MaterialTheme.colorScheme.onSurfaceVariant
                                    )
                                },
                                onClick = {
                                    showMoreMenu = false
                                    showComfortSheet = true
                                },
                                modifier = Modifier.testTag("reader_theme_button")
                            )
                            DropdownMenuItem(
                                text = {
                                    Text(
                                        "Highlights & Notes",
                                        maxLines = 1,
                                        overflow = TextOverflow.Ellipsis
                                    )
                                },
                                leadingIcon = {
                                    Icon(
                                        Icons.Default.EditNote,
                                        contentDescription = null,
                                        tint = MaterialTheme.colorScheme.onSurfaceVariant
                                    )
                                },
                                onClick = {
                                    showMoreMenu = false
                                    showNotebookSheet = true
                                },
                                modifier = Modifier.testTag("reader_notebook_button")
                            )
                            DropdownMenuItem(
                                text = {
                                    Text(
                                        if (readAlongState.active) "Pause / Resume Audiobook"
                                        else "Read-Along Audiobook",
                                        maxLines = 1,
                                        overflow = TextOverflow.Ellipsis
                                    )
                                },
                                leadingIcon = {
                                    Icon(
                                        Icons.Default.Headphones,
                                        contentDescription = null,
                                        tint = if (readAlongState.active) MaterialTheme.colorScheme.primary
                                        else MaterialTheme.colorScheme.onSurfaceVariant
                                    )
                                },
                                onClick = {
                                    showMoreMenu = false
                                    viewModel.dismissFloatingLookup()
                                    if (readAlongState.active) {
                                        viewModel.toggleReadAlongPauseResume()
                                    } else {
                                        viewModel.startPageReadAlong()
                                    }
                                },
                                modifier = Modifier.testTag("reader_menu_audiobook_button")
                            )
                            DropdownMenuItem(
                                text = {
                                    Text(
                                        "AI PDF Converter (২৪ ভাষা / বাংলা)",
                                        maxLines = 1,
                                        overflow = TextOverflow.Ellipsis
                                    )
                                },
                                leadingIcon = {
                                    Icon(
                                        Icons.Default.PictureAsPdf,
                                        contentDescription = null,
                                        tint = MaterialTheme.colorScheme.primary
                                    )
                                },
                                onClick = {
                                    showMoreMenu = false
                                    showBanglaConverterSheet = true
                                },
                                modifier = Modifier.testTag("reader_menu_bangla_pdf_converter_button")
                            )
                            if (epubSession == null) {
                                HorizontalDivider(
                                    modifier = Modifier.padding(vertical = 4.dp),
                                    color = MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.5f)
                                )
                                Row(
                                    modifier = Modifier
                                        .fillMaxWidth()
                                        .padding(horizontal = 12.dp, vertical = 4.dp),
                                    verticalAlignment = Alignment.CenterVertically,
                                    horizontalArrangement = Arrangement.SpaceBetween
                                ) {
                                    Row(
                                        verticalAlignment = Alignment.CenterVertically,
                                        horizontalArrangement = Arrangement.spacedBy(4.dp)
                                    ) {
                                        IconButton(
                                            onClick = { zoomScale = (zoomScale - 0.25f).coerceAtLeast(1f) },
                                            modifier = Modifier
                                                .size(38.dp)
                                                .testTag("pdf_zoom_out_button")
                                        ) {
                                            Icon(
                                                Icons.Default.ZoomOut,
                                                contentDescription = "Zoom out",
                                                modifier = Modifier.size(18.dp)
                                            )
                                        }
                                        Text(
                                            text = "${(zoomScale * 100).toInt()}%",
                                            style = MaterialTheme.typography.labelMedium,
                                            maxLines = 1,
                                            softWrap = false
                                        )
                                        IconButton(
                                            onClick = { zoomScale = (zoomScale + 0.25f).coerceAtMost(3.0f) },
                                            modifier = Modifier
                                                .size(38.dp)
                                                .testTag("pdf_zoom_in_button")
                                        ) {
                                            Icon(
                                                Icons.Default.ZoomIn,
                                                contentDescription = "Zoom in",
                                                modifier = Modifier.size(18.dp)
                                            )
                                        }
                                    }
                                    TextButton(
                                        onClick = {
                                            zoomScale = 1f
                                            showMoreMenu = false
                                        },
                                        modifier = Modifier.testTag("pdf_fit_button")
                                    ) {
                                        Text("Fit", maxLines = 1, softWrap = false)
                                    }
                                }
                            }
                        }
                    }
                }
            }

            // Feature 5C: Non-touch-blocking Warm Night Dimmer / Eye-Shield Overlay
            if (preferences.nightDimmerLevel > 0.01f) {
                Box(
                    modifier = Modifier
                        .fillMaxSize()
                        .background(Color(0xFF1A0F05).copy(alpha = preferences.nightDimmerLevel.coerceIn(0f, 0.65f)))
                        .testTag("reader_night_dimmer_overlay")
                )
            }
        }
    }

    // Mobile Studio ModalBottomSheet (keeps full PDF unobstructed while reading!)
    if (showStudioSheet) {
        val sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true)
        ModalBottomSheet(
            onDismissRequest = { showStudioSheet = false },
            sheetState = sheetState,
            containerColor = MaterialTheme.colorScheme.surface,
            modifier = Modifier.testTag("reader_studio_bottom_sheet")
        ) {
            Box(
                modifier = Modifier
                    .fillMaxWidth()
                    .heightIn(min = 380.dp, max = 560.dp)
                    .navigationBarsPadding()
                    .imePadding()
            ) {
                ReaderStudioPanelContent(
                    studioTab = studioTab,
                    onSelectTab = { studioTab = it },
                    currentPage = currentPage,
                    totalPages = totalPages,
                    selectedTone = selectedTone,
                    resolvedTarget = resolvedTarget,
                    translationMode = translationMode,
                    translationProfile = translationProfile,
                    summaryDepth = summaryDepth,
                    bnFontSize = bnFontSize,
                    bnLineHeightMultiplier = bnLineHeightMultiplier,
                    bnFontFamily = bnFontFamily,
                    enableAsyncQc = enableAsyncQc,
                    pageCache = pageCache,
                    summaryCache = summaryCache,
                    translationState = translationState,
                    streamingPageTranslation = streamingPageTranslation,
                    summaryState = summaryState,
                    lookupState = lookupState,
                    activeLookup = activeLookup,
                    recentLookups = recentLookups,
                    qcReviewing = qcReviewing,
                    glossaryTerms = glossaryTerms,
                    savedWordSet = savedWordSet,
                    bookmarkedPages = bookmarkedPages,
                    ttsState = ttsState,
                    askBookMessages = askBookMessages,
                    askBookState = askBookState,
                    dailyAiCallsUsed = preferences.dailyAiCallsUsed,
                    dailyAiLimit = preferences.dailyAiLimit,
                    sessionCacheHits = aiPerfMetrics.cacheHits,
                    storyRecap = storyRecap,
                    recapState = recapState,
                    pageQuizResult = pageQuizResult,
                    quizState = quizState,
                    viewModel = viewModel,
                    onCopyNotice = showCopyNotice,
                    onShareQuoteCard = { src, bn ->
                        showStudioSheet = false
                        quoteCardPayload = src to bn
                    },
                    onJumpFromBookmark = { page ->
                        showStudioSheet = false
                        viewModel.goToPage(page)
                    }
                )
            }
        }
    }

    // Feature 2: In-Book Full-Text Search & Bookmarks Sheet
    if (showSearchSheet) {
        val searchSheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true)
        ModalBottomSheet(
            onDismissRequest = { showSearchSheet = false },
            sheetState = searchSheetState,
            containerColor = MaterialTheme.colorScheme.surface
        ) {
            Box(
                modifier = Modifier
                    .fillMaxWidth()
                    .navigationBarsPadding()
                    .imePadding()
            ) {
                InBookSearchAndBookmarksSheet(
                    bookTitle = book?.title ?: "Current Book",
                    searchQuery = bookSearchQuery,
                    searchMatches = bookSearchMatches,
                    isSearching = isSearchingBook,
                    searchProgress = bookSearchProgress,
                    bookmarkedPages = bookmarkedPages,
                    tocEntries = tocEntries,
                    currentPage = currentPage,
                    onQueryChange = viewModel::searchInBook,
                    onClearSearch = viewModel::clearBookSearch,
                    onJumpToPage = { targetPage ->
                        showSearchSheet = false
                        viewModel.goToPage(targetPage)
                    },
                    onRemoveBookmark = viewModel::removeBookmark
                )
            }
        }
    }

    // Bangla-English Literary Quote Card Share Sheet
    quoteCardPayload?.let { (srcQuote, bnQuote) ->
        val quoteSheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true)
        ModalBottomSheet(
            onDismissRequest = { quoteCardPayload = null },
            sheetState = quoteSheetState,
            containerColor = MaterialTheme.colorScheme.surface
        ) {
            Box(
                modifier = Modifier
                    .fillMaxWidth()
                    .navigationBarsPadding()
            ) {
                QuoteCardShareSheet(
                    sourceQuote = srcQuote,
                    banglaTranslation = bnQuote,
                    bookTitle = book?.title ?: "BoiPoka Studio",
                    pageNumber = currentPage + 1,
                    onShared = { msg ->
                        quoteCardPayload = null
                        showCopyNotice(msg)
                    }
                )
            }
        }
    }

    // V12: All-Highlights & Personal Notes Notebook Sheet
    if (showNotebookSheet) {
        val notebookSheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true)
        ModalBottomSheet(
            onDismissRequest = { showNotebookSheet = false },
            sheetState = notebookSheetState,
            containerColor = MaterialTheme.colorScheme.surface
        ) {
            Box(
                modifier = Modifier
                    .fillMaxWidth()
                    .navigationBarsPadding()
            ) {
                HighlightsNotebookSheet(
                    bookTitle = book?.title ?: "Current Book",
                    entries = savedWords,
                    onJumpToPage = { targetPage ->
                        showNotebookSheet = false
                        viewModel.goToPage(targetPage)
                    },
                    onSharedNotice = showCopyNotice
                )
            }
        }
    }

    // Feature 5 + Feature 1: Reader Comfort & Speed Controls Sheet
    if (showComfortSheet) {
        val comfortSheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true)
        ModalBottomSheet(
            onDismissRequest = { showComfortSheet = false },
            sheetState = comfortSheetState,
            containerColor = MaterialTheme.colorScheme.surface
        ) {
            Box(
                modifier = Modifier
                    .fillMaxWidth()
                    .navigationBarsPadding()
            ) {
                ReaderComfortControlsSheet(
                    paperMode = paperMode,
                    nightDimmerLevel = preferences.nightDimmerLevel,
                    volumeKeyPageTurn = preferences.volumeKeyPageTurn,
                    keepScreenOn = preferences.keepScreenOn,
                    autoPreTranslateNextPage = preferences.autoPreTranslateNextPage,
                    onSelectPaperMode = viewModel::setReaderPaperMode,
                    onChangeNightDimmer = viewModel::setNightDimmerLevel,
                    onToggleVolumeKeyPageTurn = viewModel::setVolumeKeyPageTurn,
                    onToggleKeepScreenOn = viewModel::setKeepScreenOn,
                    onToggleAutoPreTranslate = viewModel::setAutoPreTranslateNextPage,
                    autoScrollEnabled = autoScrollEnabled,
                    onToggleAutoScroll = if (isPdfPageFlipMode) null else { enabled ->
                        autoScrollEnabled = enabled
                        autoScrollPaused = false
                        if (enabled) showComfortSheet = false
                    },
                    pdfPageTurnMode = pdfPageTurnMode,
                    onSelectPdfPageTurnMode = if (epubSession == null) { mode ->
                        if (mode == "flip") autoScrollEnabled = false
                        viewModel.setPdfPageTurnMode(mode)
                    } else null
                )
            }
        }
    }

    // Quick "Jump to Page" Dialog (for 253-page books!)
    if (showJumpDialog) {
        var pageInput by remember { mutableStateOf((currentPage + 1).toString()) }
        AlertDialog(
            onDismissRequest = { showJumpDialog = false },
            title = { Text("Jump to Page") },
            text = {
                Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    Text(
                        text = "Enter a page number between 1 and $totalPages.",
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                    OutlinedTextField(
                        value = pageInput,
                        onValueChange = { value ->
                            pageInput = value.filter { it.isDigit() }.take(5)
                        },
                        label = { Text("Page Number") },
                        singleLine = true,
                        keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number),
                        modifier = Modifier
                            .fillMaxWidth()
                            .testTag("jump_page_input")
                    )
                }
            },
            confirmButton = {
                Button(
                    onClick = {
                        val parsed = pageInput.toIntOrNull()
                        if (parsed != null) {
                            viewModel.goToPage((parsed - 1).coerceIn(0, totalPages - 1))
                        }
                        showJumpDialog = false
                    },
                    modifier = Modifier.testTag("jump_page_confirm")
                ) {
                    Text("Go")
                }
            },
            dismissButton = {
                TextButton(onClick = { showJumpDialog = false }) {
                    Text("Cancel")
                }
            }
        )
    }

    if (showLanguagePicker) {
        LanguagePickerDialog(
            sourceLanguage = sourceLanguage,
            sourceVariant = sourceVariant,
            targetLanguage = targetLanguage,
            targetVariant = targetVariant,
            detectedLanguage = detectedLanguage,
            onSelectSource = viewModel::setSourceLanguage,
            onSelectTarget = viewModel::setTargetLanguage,
            onSwapLanguages = viewModel::swapLanguages,
            onReDetect = viewModel::reDetectLanguageFromCurrentPage,
            onDismiss = { showLanguagePicker = false }
        )
    }

    if (showExportStudioDialog) {
        BilingualExportStudioDialog(
            title = book?.title ?: "BoiPoka Reader Study Pack",
            words = savedWords,
            pageCaches = allBookPageCaches,
            onNotice = showCopyNotice,
            onDismiss = { showExportStudioDialog = false }
        )
    }

    if (showBanglaConverterSheet) {
        val currentBook = book
        BanglaPdfConverterSheet(
            converter = banglaConverter,
            conversionState = conversionState,
            availableBooks = listOfNotNull(currentBook),
            initialBook = currentBook,
            offlinePackReady = offlinePackState.isBanglaEnglishReady,
            preferredTone = selectedTone,
            onOpenConvertedBook = { newBookId ->
                showBanglaConverterSheet = false
                onOpenConvertedBook(newBookId)
            },
            onNotice = showCopyNotice,
            onDismiss = { showBanglaConverterSheet = false }
        )
    }
}

@Composable
private fun ReaderStudioPanelContent(
    studioTab: Int,
    onSelectTab: (Int) -> Unit,
    currentPage: Int,
    totalPages: Int,
    selectedTone: String,
    resolvedTarget: String,
    translationMode: String,
    translationProfile: String,
    summaryDepth: String,
    bnFontSize: Int,
    bnLineHeightMultiplier: Float,
    bnFontFamily: String,
    enableAsyncQc: Boolean,
    pageCache: com.example.data.local.PageAiCacheEntity?,
    summaryCache: com.example.data.local.PageAiCacheEntity?,
    translationState: com.example.viewmodel.AiTaskState,
    streamingPageTranslation: String = "",
    summaryState: com.example.viewmodel.AiTaskState,
    lookupState: com.example.viewmodel.AiTaskState,
    activeLookup: com.example.viewmodel.LookupCardItem?,
    recentLookups: List<com.example.viewmodel.LookupCardItem>,
    qcReviewing: Boolean,
    glossaryTerms: List<com.example.data.local.GlossaryEntity>,
    savedWordSet: Set<String>,
    bookmarkedPages: List<Int>,
    ttsState: com.example.data.audio.TtsPlaybackState,
    askBookMessages: List<com.example.viewmodel.BookChatMessage>,
    askBookState: com.example.viewmodel.AiTaskState,
    dailyAiCallsUsed: Int,
    dailyAiLimit: Int,
    sessionCacheHits: Int,
    storyRecap: com.example.data.ai.StoryRecapResult?,
    recapState: com.example.viewmodel.AiTaskState,
    pageQuizResult: com.example.data.ai.PageQuizResult?,
    quizState: com.example.viewmodel.AiTaskState,
    viewModel: ReaderViewModel,
    onCopyNotice: (String) -> Unit,
    onShareQuoteCard: (String, String) -> Unit,
    onJumpFromBookmark: (Int) -> Unit
) {
    Column(modifier = Modifier.fillMaxSize()) {
        ScrollableTabRow(
            selectedTabIndex = studioTab,
            edgePadding = 8.dp,
            containerColor = MaterialTheme.colorScheme.surface
        ) {
            Tab(
                selected = studioTab == 0,
                onClick = { onSelectTab(0) },
                text = { Text("খুঁজুন") },
                icon = { Icon(Icons.Default.Search, contentDescription = null, modifier = Modifier.size(16.dp)) },
                modifier = Modifier.testTag("studio_tab_lookup")
            )
            Tab(
                selected = studioTab == 1,
                onClick = { onSelectTab(1) },
                text = { Text("পৃষ্ঠা AI") },
                icon = { Icon(Icons.Default.AutoAwesome, contentDescription = null, modifier = Modifier.size(16.dp)) },
                modifier = Modifier.testTag("studio_tab_page_ai")
            )
            Tab(
                selected = studioTab == 2,
                onClick = { onSelectTab(2) },
                text = { Text("মান যাচাই") },
                icon = { Icon(Icons.Default.VerifiedUser, contentDescription = null, modifier = Modifier.size(16.dp)) },
                modifier = Modifier.testTag("studio_tab_qc_glossary")
            )
            Tab(
                selected = studioTab == 3,
                onClick = { onSelectTab(3) },
                text = { Text("বুকমার্ক (${bookmarkedPages.size})") },
                icon = { Icon(Icons.Default.Bookmark, contentDescription = null, modifier = Modifier.size(16.dp)) },
                modifier = Modifier.testTag("studio_tab_bookmarks")
            )
            Tab(
                selected = studioTab == 4,
                onClick = { onSelectTab(4) },
                text = { Text("এক্সপোর্ট") },
                icon = { Icon(Icons.Default.PictureAsPdf, contentDescription = null, modifier = Modifier.size(16.dp)) },
                modifier = Modifier.testTag("studio_tab_export")
            )
            Tab(
                selected = studioTab == 5,
                onClick = { onSelectTab(5) },
                text = { Text("বইকে জিজ্ঞাসা") },
                icon = { Icon(Icons.Default.Forum, contentDescription = null, modifier = Modifier.size(16.dp)) },
                modifier = Modifier.testTag("studio_tab_ask_book")
            )
            Tab(
                selected = studioTab == 6,
                onClick = { onSelectTab(6) },
                text = { Text("গল্প ও চরিত্র") },
                icon = { Icon(Icons.Default.Groups, contentDescription = null, modifier = Modifier.size(16.dp)) },
                modifier = Modifier.testTag("studio_tab_recap")
            )
            Tab(
                selected = studioTab == 7,
                onClick = { onSelectTab(7) },
                text = { Text("কুইজ") },
                icon = { Icon(Icons.Default.Quiz, contentDescription = null, modifier = Modifier.size(16.dp)) },
                modifier = Modifier.testTag("studio_tab_quiz")
            )
        }
        HorizontalDivider()

        AnimatedContent(
            targetState = studioTab,
            transitionSpec = {
                fadeIn(tween(170)) togetherWith fadeOut(tween(120))
            },
            label = "reader_studio_tab_transition"
        ) { activeTab ->
        when (activeTab) {
            0 -> LookupStudioTab(
                translationMode = translationMode,
                targetLanguage = resolvedTarget,
                bnFontSize = bnFontSize,
                bnLineHeightMultiplier = bnLineHeightMultiplier,
                bnFontFamily = bnFontFamily,
                lookupState = lookupState,
                activeLookup = activeLookup,
                recentLookups = recentLookups,
                savedWordSet = savedWordSet,
                onLookup = { q, ctx -> viewModel.lookupText(q, ctx) },
                onSimplify = viewModel::simplifyActiveLookup,
                onToggleEngine = viewModel::toggleTranslationMode,
                onSelectHistory = viewModel::selectHistoryItem,
                onSaveActive = viewModel::saveActiveLookupToWordbook,
                onSpeakSource = { txt, lang -> viewModel.speakSource(txt, "lk_src", lang) },
                onSpeakTarget = { txt, lang -> viewModel.speakTarget(txt, "lk_tgt", lang) },
                onCopyNotice = onCopyNotice
            )
            1 -> PageAiStudioTab(
                currentPage = currentPage,
                totalPages = totalPages,
                selectedTone = selectedTone,
                targetLanguage = resolvedTarget,
                summaryDepth = summaryDepth,
                bnFontSize = bnFontSize,
                bnLineHeightMultiplier = bnLineHeightMultiplier,
                bnFontFamily = bnFontFamily,
                pageCache = pageCache,
                summaryCache = summaryCache,
                translationState = translationState,
                streamingPageTranslation = streamingPageTranslation,
                summaryState = summaryState,
                savedWordSet = savedWordSet,
                ttsState = ttsState,
                onSelectTone = viewModel::selectTone,
                onSelectSummaryDepth = viewModel::selectSummaryDepth,
                onAdjustFontSize = viewModel::adjustFontSize,
                onToggleBnFontFamily = viewModel::toggleBnFontFamily,
                onCycleBnLineHeight = viewModel::cycleBnLineHeight,
                onTranslate = viewModel::translateCurrentPage,
                onSummarize = viewModel::summarizeCurrentPage,
                onSaveWord = { viewModel.saveSuggestedWord(it) },
                onSpeakTarget = { txt, tag -> viewModel.speakTarget(txt, tag) },
                onSpeakSource = { txt, tag -> viewModel.speakSource(txt, tag) },
                onStopAudio = viewModel::stopAudio,
                onChangeSpeed = viewModel::setSpeechRate,
                onGoToPage = viewModel::goToPage,
                onCopyNotice = onCopyNotice,
                activeReadAlongSentenceText = if (ttsState.readAlongActive) ttsState.activeSentenceText else "",
                onStartReadAlong = { viewModel.startPageReadAlong(currentPage) },
                onShareQuoteCard = onShareQuoteCard
            )
            2 -> QcGlossaryStudioTab(
                enableAsyncQc = enableAsyncQc,
                translationProfile = translationProfile,
                qcReviewing = qcReviewing,
                activeQc = activeLookup?.qcRecord,
                glossaryTerms = glossaryTerms,
                onToggleAsyncQc = viewModel::setEnableAsyncQc,
                onSelectProfile = viewModel::selectTranslationProfile,
                onAcceptQc = viewModel::acceptQcCorrection,
                onRejectQc = viewModel::rejectQcCorrection,
                onUseVariant = viewModel::useQcVariant,
                onSaveManualEdit = viewModel::saveManualQcEdit,
                onToggleApprove = viewModel::toggleQcApprove,
                onToggleLock = viewModel::toggleQcLock,
                onRetryQc = viewModel::retryQcReview,
                onAddGlossary = viewModel::addGlossaryTerm,
                onToggleGlossaryApprove = viewModel::toggleGlossaryApprove,
                onToggleGlossaryLock = viewModel::toggleGlossaryLock,
                onDeleteGlossary = viewModel::deleteGlossaryTerm,
                onExportGlossaryJson = viewModel::exportGlossaryJson,
                onCopyNotice = onCopyNotice
            )
            3 -> BookmarksStudioTab(
                currentPage = currentPage,
                bookmarkedPages = bookmarkedPages,
                onToggleCurrentBookmark = viewModel::toggleBookmark,
                onJumpToPage = onJumpFromBookmark
            )
            4 -> {
                val bookEntity by viewModel.book.collectAsStateWithLifecycle()
                val wordsForBook by viewModel.savedWordsForBook.collectAsStateWithLifecycle()
                val cachesForBook by viewModel.allBookPageCaches.collectAsStateWithLifecycle()
                BilingualExportStudioContent(
                    title = bookEntity?.title ?: "BoiPoka Reader Study Pack",
                    words = wordsForBook,
                    pageCaches = cachesForBook,
                    onNotice = onCopyNotice
                )
            }
            5 -> {
                val bookEntity by viewModel.book.collectAsStateWithLifecycle()
                AskYourBookTab(
                    bookTitle = bookEntity?.title ?: "Current Book",
                    currentPage = currentPage,
                    totalPages = totalPages,
                    messages = askBookMessages,
                    askBookState = askBookState,
                    dailyAiCallsUsed = dailyAiCallsUsed,
                    dailyAiLimit = dailyAiLimit,
                    sessionCacheHits = sessionCacheHits,
                    bnFontSize = bnFontSize,
                    bnLineHeightMultiplier = bnLineHeightMultiplier,
                    bnFontFamily = bnFontFamily,
                    onAskQuestion = viewModel::askYourBook,
                    onJumpToPage = onJumpFromBookmark,
                    onSpeakAnswer = { txt, tag -> viewModel.speakTarget(txt, tag) },
                    onClearChat = viewModel::clearAskBookChat
                )
            }
            6 -> {
                StoryRecapTab(
                    currentPage = currentPage,
                    bnFontSize = bnFontSize,
                    bnFontFamily = bnFontFamily,
                    recapState = recapState,
                    storyRecap = storyRecap,
                    onGenerateRecap = viewModel::generateSpoilerFreeRecap
                )
            }
            7 -> {
                ReaderQuizTab(
                    currentPage = currentPage,
                    bnFontSize = bnFontSize,
                    bnFontFamily = bnFontFamily,
                    quizState = quizState,
                    quizResult = pageQuizResult,
                    onGenerateQuiz = viewModel::generateCurrentPageQuiz
                )
            }
        }
        }
    }
}

private tailrec fun Context.findActivity(): Activity? = when (this) {
    is Activity -> this
    is ContextWrapper -> baseContext.findActivity()
    else -> null
}
