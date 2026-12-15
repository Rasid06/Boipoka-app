package com.example.ui.screens

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.asPaddingValues
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.mandatorySystemGestures
import androidx.compose.foundation.layout.navigationBars
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBars
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.MenuBook
import androidx.compose.material.icons.filled.AutoAwesome
import androidx.compose.material.icons.filled.CheckCircle
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.filled.PlayArrow
import androidx.compose.material.icons.filled.Refresh
import androidx.compose.material.icons.filled.Translate
import androidx.compose.material.icons.filled.UploadFile
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.FilterChip
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.minimumInteractiveComponentSize
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import com.example.data.audio.TtsPlaybackState
import com.example.data.language.LanguageRegistry
import com.example.data.local.BookEntity
import com.example.data.summary.FullBookSummaryEngine
import com.example.data.summary.FullBookSummaryUiState
import com.example.data.summary.SavedFullBookSummary
import com.example.data.summary.SummaryDepthPreset
import com.example.ui.components.SummaryModelQuickPills
import kotlinx.coroutines.flow.MutableStateFlow
import com.example.data.summary.SummaryEngineSettings
import com.example.data.summary.SummaryCostEstimator
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.example.data.summary.SummaryExportFormat
import com.example.data.summary.SummaryExporter
import com.example.data.summary.SummaryGenerationPhase
import com.example.data.summary.SummaryLanguageConfig
import com.example.ui.components.FullBookSummaryReaderView
import com.example.ui.components.SummaryLanguagePickerDialog
import com.example.ui.theme.BanglaCaptionStyle
import com.example.ui.theme.MasteryEmerald
import kotlinx.coroutines.launch

private val QUICK_SUMMARY_LANG_CODES = listOf("bn", "en", "hi", "ar", "es", "fr", "ja", "zh-Hans")

@Composable
fun FullBookSummaryModal(
    engine: FullBookSummaryEngine,
    summaryState: FullBookSummaryUiState,
    availableBooks: List<BookEntity>,
    initialSelectedBookId: String?,
    importingNewBook: Boolean,
    ttsState: TtsPlaybackState,
    voicePersonaName: String,
    onPickNewBookClick: () -> Unit,
    onListenSummarySections: (sentences: List<String>, startIndex: Int, langTag: String) -> Unit,
    onStopAudio: () -> Unit,
    onOpenSavedBookshelfBook: (String) -> Unit,
    onOpenByokSettings: () -> Unit,
    onNotice: (String) -> Unit,
    onDismiss: () -> Unit
) {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()

    val readableBooks = remember(availableBooks) {
        availableBooks.filter { it.hasLocalPdf || it.isEpub }
    }

    var selectedBookId by remember(initialSelectedBookId, readableBooks) {
        mutableStateOf(
            initialSelectedBookId
                ?: summaryState.bookId.takeIf { it.isNotBlank() }
                ?: readableBooks.firstOrNull()?.id
                ?: ""
        )
    }
    var selectedTab by remember { mutableIntStateOf(0) } // 0 = Bookshelf, 1 = Upload New PDF/EPUB
    var targetLanguage by remember {
        mutableStateOf(
            summaryState.requestedTargetLanguage.ifBlank { SummaryLanguageConfig.DEFAULT_TARGET_LANGUAGE }
        )
    }
    var depthPreset by remember { mutableStateOf(summaryState.depthPreset) }

    // v15.1 Summary Engine: per-run quick model override + live cost estimate inputs
    var quickModelSlug by remember { mutableStateOf<String?>(null) }
    val fallbackEngineSettings = remember { MutableStateFlow(SummaryEngineSettings()) }
    val engineSettings by (engine.enginePrefs?.settings ?: fallbackEngineSettings).collectAsStateWithLifecycle()
    val activeModelSlug = quickModelSlug ?: engineSettings.effectiveModelSlug()
    var routingAvailable by remember { mutableStateOf(false) }
    LaunchedEffect(selectedBookId, depthPreset) {
        routingAvailable = kotlinx.coroutines.withContext(kotlinx.coroutines.Dispatchers.IO) {
            engine.isOpenRouterRoutingAvailable()
        }
    }
    var showLanguageDialog by remember { mutableStateOf(false) }
    var showAllBooks by remember { mutableStateOf(false) }

    // Switch into Reader automatically if generation is already running or completed/paused with sections
    var inReaderMode by remember {
        mutableStateOf(
            summaryState.isRunning ||
                summaryState.sections.isNotEmpty() ||
                summaryState.phase == SummaryGenerationPhase.COMPLETED
        )
    }

    var savedSummaries by remember { mutableStateOf<List<SavedFullBookSummary>>(emptyList()) }
    var existingMatchingSummary by remember { mutableStateOf<SavedFullBookSummary?>(null) }
    var hasCachedBlueprint by remember { mutableStateOf(false) }
    var savingToBookshelf by remember { mutableStateOf(false) }
    var exportingFormat by remember { mutableStateOf<SummaryExportFormat?>(null) }

    LaunchedEffect(initialSelectedBookId) {
        if (!initialSelectedBookId.isNullOrBlank()) {
            selectedBookId = initialSelectedBookId
            selectedTab = 0
        }
    }

    LaunchedEffect(selectedBookId, targetLanguage, depthPreset, summaryState.completedSectionsCount) {
        savedSummaries = engine.storage.listAllSummaries()
        if (selectedBookId.isNotBlank()) {
            existingMatchingSummary = engine.storage.loadSummary(selectedBookId, targetLanguage, depthPreset)
            hasCachedBlueprint = engine.storage.hasBlueprint(selectedBookId)
        } else {
            existingMatchingSummary = null
            hasCachedBlueprint = false
        }
    }

    val selectedBook = remember(selectedBookId, readableBooks) {
        readableBooks.firstOrNull { it.id == selectedBookId } ?: readableBooks.firstOrNull()
    }

    // Capture real host Activity system bar + gesture pill insets BEFORE creating the Dialog window,
    // because Android 15/16 & Samsung One UI Dialog windows can report 0dp or compressed navigationBars insets.
    val hostStatusTop = WindowInsets.statusBars.asPaddingValues().calculateTopPadding()
    val hostNavBottom = maxOf(
        WindowInsets.navigationBars.asPaddingValues().calculateBottomPadding(),
        WindowInsets.mandatorySystemGestures.asPaddingValues().calculateBottomPadding()
    )

    Dialog(
        onDismissRequest = onDismiss,
        properties = DialogProperties(
            usePlatformDefaultWidth = false,
            decorFitsSystemWindows = false
        )
    ) {
        val safeTopInset = maxOf(
            WindowInsets.statusBars.asPaddingValues().calculateTopPadding(),
            hostStatusTop
        )
        val safeBottomInset = maxOf(
            WindowInsets.navigationBars.asPaddingValues().calculateBottomPadding(),
            WindowInsets.mandatorySystemGestures.asPaddingValues().calculateBottomPadding(),
            hostNavBottom
        )

        Surface(
            color = MaterialTheme.colorScheme.background,
            modifier = Modifier
                .fillMaxSize()
                .testTag("full_book_summary_modal")
        ) {
            if (inReaderMode) {
                FullBookSummaryReaderView(
                    state = summaryState,
                    ttsState = ttsState,
                    voicePersonaName = voicePersonaName,
                    savingToBookshelf = savingToBookshelf,
                    exportingFormat = exportingFormat,
                    topInset = safeTopInset,
                    bottomInset = safeBottomInset,
                    onBackToSetup = { inReaderMode = false },
                    onCloseModal = onDismiss,
                    onPause = { engine.pauseGeneration() },
                    onResume = { engine.resumeCurrentSummary() },
                    onSwitchLanguage = { newLang ->
                        targetLanguage = newLang
                        engine.switchActiveLanguage(newLang)
                    },
                    onListenAll = { startIdx ->
                        val sectionTexts = summaryState.sections.map { "${it.title}। ${it.story}" }
                        if (sectionTexts.isNotEmpty()) {
                            onListenSummarySections(
                                sectionTexts,
                                startIdx.coerceIn(0, sectionTexts.lastIndex),
                                summaryState.resolvedTargetLanguage
                            )
                        }
                    },
                    onStopAudio = onStopAudio,
                    onSaveToBookshelf = {
                        if (!savingToBookshelf) {
                            scope.launch {
                                savingToBookshelf = true
                                val dao = com.example.viewmodel.AppContainer.getInstance(context).bookDao
                                val res = SummaryExporter.saveSummaryToBookshelf(context, dao, summaryState)
                                savingToBookshelf = false
                                res.fold(
                                    onSuccess = { savedBook ->
                                        onNotice("লাইব্রেরিতে সেভ হয়েছে: \"${savedBook.title}\"")
                                        onDismiss()
                                        onOpenSavedBookshelfBook(savedBook.id)
                                    },
                                    onFailure = { err ->
                                        onNotice(err.localizedMessage ?: "লাইব্রেরিতে সেভ করা যায়নি।")
                                    }
                                )
                            }
                        }
                    },
                    onExportFormat = { fmt ->
                        if (exportingFormat == null) {
                            scope.launch {
                                exportingFormat = fmt
                                val res = SummaryExporter.exportSummaryFile(context, summaryState, fmt)
                                exportingFormat = null
                                res.fold(
                                    onSuccess = { file ->
                                        onNotice("এক্সপোর্ট তৈরি হয়েছে: ${file.name}")
                                        SummaryExporter.shareExportedFile(context, file, fmt, summaryState.bookTitle)
                                    },
                                    onFailure = { err ->
                                        onNotice(err.localizedMessage ?: "এক্সপোর্ট করা যায়নি।")
                                    }
                                )
                            }
                        }
                    },
                    onOpenByokSettings = {
                        onDismiss()
                        onOpenByokSettings()
                    }
                )
            } else {
                // SETUP SCREEN (Mobile-First)
                Column(
                    modifier = Modifier
                        .fillMaxSize()
                        .background(MaterialTheme.colorScheme.background)
                        .padding(top = safeTopInset)
                ) {
                    // Top Bar
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(horizontal = 12.dp, vertical = 8.dp),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.SpaceBetween
                    ) {
                        Row(
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(8.dp),
                            modifier = Modifier.weight(1f)
                        ) {
                            Surface(
                                color = MaterialTheme.colorScheme.primary.copy(alpha = 0.16f),
                                shape = RoundedCornerShape(10.dp)
                            ) {
                                Icon(
                                    imageVector = Icons.Default.AutoAwesome,
                                    contentDescription = null,
                                    tint = MaterialTheme.colorScheme.primary,
                                    modifier = Modifier
                                        .padding(7.dp)
                                        .size(20.dp)
                                )
                            }
                            Column(modifier = Modifier.weight(1f)) {
                                Text(
                                    text = "ফুল বুক সামারি ইঞ্জিন",
                                    style = MaterialTheme.typography.titleMedium.copy(fontWeight = FontWeight.Bold),
                                    maxLines = 1,
                                    overflow = TextOverflow.Ellipsis
                                )
                                Text(
                                    text = "২৪ ভাষা • জেনরা-অ্যাডাপটিভ ২-পাস গল্পকার",
                                    style = BanglaCaptionStyle,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                                    maxLines = 1,
                                    overflow = TextOverflow.Ellipsis
                                )
                            }
                        }
                        IconButton(
                            onClick = onDismiss,
                            modifier = Modifier
                                .minimumInteractiveComponentSize()
                                .testTag("summary_setup_close_button")
                        ) {
                            Icon(Icons.Default.Close, contentDescription = "Close summary engine")
                        }
                    }

                    HorizontalDivider(color = MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.5f))

                    LazyColumn(
                        modifier = Modifier
                            .weight(1f)
                            .fillMaxWidth(),
                        contentPadding = PaddingValues(
                            start = 16.dp,
                            end = 16.dp,
                            top = 12.dp,
                            bottom = safeBottomInset + 36.dp
                        ),
                        verticalArrangement = Arrangement.spacedBy(12.dp)
                    ) {
                        // Active or Saved Summary Quick Resume Card
                        if (summaryState.isRunning || summaryState.sections.isNotEmpty()) {
                            item(key = "active_return_card") {
                                Surface(
                                    onClick = { inReaderMode = true },
                                    shape = RoundedCornerShape(14.dp),
                                    color = MaterialTheme.colorScheme.primaryContainer.copy(alpha = 0.65f),
                                    border = BorderStroke(1.dp, MaterialTheme.colorScheme.primary.copy(alpha = 0.45f)),
                                    modifier = Modifier.fillMaxWidth()
                                ) {
                                    Row(
                                        modifier = Modifier.padding(12.dp),
                                        verticalAlignment = Alignment.CenterVertically,
                                        horizontalArrangement = Arrangement.SpaceBetween
                                    ) {
                                        Column(modifier = Modifier.weight(1f)) {
                                            Text(
                                                text = "চলমান সামারিতে ফিরুন: ${summaryState.bookTitle}",
                                                style = MaterialTheme.typography.labelLarge.copy(fontWeight = FontWeight.Bold),
                                                maxLines = 1,
                                                overflow = TextOverflow.Ellipsis
                                            )
                                            Text(
                                                text = "${summaryState.completedSectionsCount}/${summaryState.totalSections} অধ্যায় প্রস্তুত • পড়ুন",
                                                style = BanglaCaptionStyle,
                                                color = MaterialTheme.colorScheme.onPrimaryContainer
                                            )
                                        }
                                        Icon(
                                            imageVector = Icons.Default.PlayArrow,
                                            contentDescription = "Open active summary",
                                            tint = MaterialTheme.colorScheme.primary
                                        )
                                    }
                                }
                            }
                        }

                        // Source Tabs: Select from Bookshelf (Default) vs Upload New PDF / EPUB
                        item(key = "source_tabs") {
                            Row(
                                modifier = Modifier.fillMaxWidth(),
                                horizontalArrangement = Arrangement.spacedBy(8.dp)
                            ) {
                                Surface(
                                    onClick = { selectedTab = 0 },
                                    shape = RoundedCornerShape(12.dp),
                                    color = if (selectedTab == 0) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.surfaceContainerHigh,
                                    modifier = Modifier
                                        .weight(1f)
                                        .heightIn(min = 44.dp)
                                        .testTag("summary_tab_bookshelf")
                                ) {
                                    Box(contentAlignment = Alignment.Center, modifier = Modifier.padding(horizontal = 10.dp, vertical = 10.dp)) {
                                        Text(
                                            text = "বইয়ের তাক (${readableBooks.size})",
                                            style = MaterialTheme.typography.labelMedium.copy(fontWeight = FontWeight.SemiBold),
                                            color = if (selectedTab == 0) MaterialTheme.colorScheme.onPrimary else MaterialTheme.colorScheme.onSurface,
                                            maxLines = 1,
                                            softWrap = false
                                        )
                                    }
                                }
                                Surface(
                                    onClick = { selectedTab = 1 },
                                    shape = RoundedCornerShape(12.dp),
                                    color = if (selectedTab == 1) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.surfaceContainerHigh,
                                    modifier = Modifier
                                        .weight(1f)
                                        .heightIn(min = 44.dp)
                                        .testTag("summary_tab_upload_new")
                                ) {
                                    Box(contentAlignment = Alignment.Center, modifier = Modifier.padding(horizontal = 10.dp, vertical = 10.dp)) {
                                        Text(
                                            text = "নতুন PDF / EPUB",
                                            style = MaterialTheme.typography.labelMedium.copy(fontWeight = FontWeight.SemiBold),
                                            color = if (selectedTab == 1) MaterialTheme.colorScheme.onPrimary else MaterialTheme.colorScheme.onSurface,
                                            maxLines = 1,
                                            softWrap = false
                                        )
                                    }
                                }
                            }
                        }

                        if (selectedTab == 0) {
                            if (readableBooks.isEmpty()) {
                                item(key = "empty_shelf_hint") {
                                    Surface(
                                        color = MaterialTheme.colorScheme.surfaceContainerLow,
                                        shape = RoundedCornerShape(14.dp),
                                        modifier = Modifier.fillMaxWidth()
                                    ) {
                                        Column(
                                            modifier = Modifier.padding(16.dp),
                                            verticalArrangement = Arrangement.spacedBy(8.dp)
                                        ) {
                                            Text("লাইব্রেরিতে কোনো PDF বা EPUB বই নেই।", style = MaterialTheme.typography.bodyMedium)
                                            Button(onClick = onPickNewBookClick) {
                                                Text("ফোন থেকে PDF / EPUB বাছাই করুন")
                                            }
                                        }
                                    }
                                }
                            } else {
                                val displayedBooks = if (showAllBooks) readableBooks.take(24) else readableBooks.take(3)
                                items(displayedBooks, key = { it.id }) { book ->
                                    val isSelected = selectedBook?.id == book.id
                                    val savedForBook = savedSummaries.firstOrNull { it.bookId == book.id }
                                    Surface(
                                        onClick = { selectedBookId = book.id },
                                        shape = RoundedCornerShape(14.dp),
                                        color = if (isSelected) {
                                            MaterialTheme.colorScheme.primaryContainer.copy(alpha = 0.5f)
                                        } else {
                                            MaterialTheme.colorScheme.surfaceContainerLow
                                        },
                                        border = BorderStroke(
                                            width = if (isSelected) 1.5.dp else 1.dp,
                                            color = if (isSelected) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.5f)
                                        ),
                                        modifier = Modifier
                                            .fillMaxWidth()
                                            .testTag("summary_book_item_${book.id}")
                                    ) {
                                        Row(
                                            modifier = Modifier.padding(horizontal = 12.dp, vertical = 9.dp),
                                            verticalAlignment = Alignment.CenterVertically,
                                            horizontalArrangement = Arrangement.spacedBy(10.dp)
                                        ) {
                                            Icon(
                                                imageVector = Icons.AutoMirrored.Filled.MenuBook,
                                                contentDescription = null,
                                                tint = if (isSelected) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.onSurfaceVariant,
                                                modifier = Modifier.size(20.dp)
                                            )
                                            Column(modifier = Modifier.weight(1f)) {
                                                Text(
                                                    text = book.title,
                                                    style = MaterialTheme.typography.bodyMedium.copy(fontWeight = FontWeight.SemiBold),
                                                    maxLines = 1,
                                                    overflow = TextOverflow.Ellipsis
                                                )
                                                Row(
                                                    verticalAlignment = Alignment.CenterVertically,
                                                    horizontalArrangement = Arrangement.spacedBy(6.dp)
                                                ) {
                                                    Text(
                                                        text = "${book.totalPages} পৃষ্ঠা • ${if (book.isEpub) "EPUB" else "PDF"}",
                                                        style = BanglaCaptionStyle,
                                                        color = MaterialTheme.colorScheme.onSurfaceVariant
                                                    )
                                                    if (savedForBook != null) {
                                                        Surface(
                                                            color = MasteryEmerald.copy(alpha = 0.16f),
                                                            shape = RoundedCornerShape(999.dp)
                                                        ) {
                                                            Text(
                                                                text = if (savedForBook.completed) "সেভড" else "${savedForBook.sections.size}/${savedForBook.totalSections}",
                                                                style = MaterialTheme.typography.labelSmall,
                                                                color = MasteryEmerald,
                                                                modifier = Modifier.padding(horizontal = 6.dp, vertical = 1.dp)
                                                            )
                                                        }
                                                    }
                                                }
                                            }
                                            if (isSelected) {
                                                Icon(
                                                    imageVector = Icons.Default.CheckCircle,
                                                    contentDescription = "Selected book",
                                                    tint = MaterialTheme.colorScheme.primary,
                                                    modifier = Modifier.size(20.dp)
                                                )
                                            }
                                        }
                                    }
                                }
                                if (readableBooks.size > 3) {
                                    item(key = "toggle_more_books") {
                                        Surface(
                                            onClick = { showAllBooks = !showAllBooks },
                                            shape = RoundedCornerShape(10.dp),
                                            color = MaterialTheme.colorScheme.surfaceContainerHigh,
                                            modifier = Modifier
                                                .fillMaxWidth()
                                                .testTag("summary_toggle_more_books_button")
                                        ) {
                                            Box(
                                                contentAlignment = Alignment.Center,
                                                modifier = Modifier.padding(vertical = 8.dp)
                                            ) {
                                                Text(
                                                    text = if (showAllBooks) {
                                                        "কম বই দেখান ▲"
                                                    } else {
                                                        "আরও ${readableBooks.size - 3}টি বই দেখুন ▾"
                                                    },
                                                    style = MaterialTheme.typography.labelMedium.copy(fontWeight = FontWeight.SemiBold),
                                                    color = MaterialTheme.colorScheme.primary
                                                )
                                            }
                                        }
                                    }
                                }
                            }
                        } else {
                            // Upload New PDF / EPUB Tab
                            item(key = "upload_new_panel") {
                                Surface(
                                    onClick = onPickNewBookClick,
                                    enabled = !importingNewBook,
                                    shape = RoundedCornerShape(16.dp),
                                    color = MaterialTheme.colorScheme.surfaceContainerLow,
                                    border = BorderStroke(1.dp, MaterialTheme.colorScheme.primary.copy(alpha = 0.45f)),
                                    modifier = Modifier
                                        .fillMaxWidth()
                                        .testTag("summary_upload_new_book_button")
                                ) {
                                    Column(
                                        modifier = Modifier.padding(20.dp),
                                        horizontalAlignment = Alignment.CenterHorizontally,
                                        verticalArrangement = Arrangement.spacedBy(8.dp)
                                    ) {
                                        if (importingNewBook) {
                                            CircularProgressIndicator(modifier = Modifier.size(28.dp), strokeWidth = 2.5.dp)
                                        } else {
                                            Icon(
                                                imageVector = Icons.Default.UploadFile,
                                                contentDescription = null,
                                                tint = MaterialTheme.colorScheme.primary,
                                                modifier = Modifier.size(32.dp)
                                            )
                                        }
                                        Text(
                                            text = if (importingNewBook) "বই ইমপোর্ট হচ্ছে..." else "ফোন থেকে PDF বা EPUB বাছাই করুন",
                                            style = MaterialTheme.typography.titleSmall.copy(fontWeight = FontWeight.SemiBold)
                                        )
                                        Text(
                                            text = "স্ক্যান করা PDF হলে BoiPoka স্বয়ংক্রিয়ভাবে অফলাইন OCR দিয়ে টেক্সট পড়ে নেবে।",
                                            style = BanglaCaptionStyle,
                                            color = MaterialTheme.colorScheme.onSurfaceVariant
                                        )
                                    }
                                }
                            }
                        }

                        // Target Language Selector (All 24 App Languages + Same as Book, Default = Bengali)
                        item(key = "target_lang_card") {
                            Surface(
                                color = MaterialTheme.colorScheme.surfaceContainerLow,
                                shape = RoundedCornerShape(16.dp),
                                border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.55f)),
                                modifier = Modifier.fillMaxWidth()
                            ) {
                                Column(
                                    modifier = Modifier.padding(14.dp),
                                    verticalArrangement = Arrangement.spacedBy(10.dp)
                                ) {
                                    Row(
                                        modifier = Modifier.fillMaxWidth(),
                                        verticalAlignment = Alignment.CenterVertically,
                                        horizontalArrangement = Arrangement.SpaceBetween
                                    ) {
                                        Row(
                                            verticalAlignment = Alignment.CenterVertically,
                                            horizontalArrangement = Arrangement.spacedBy(6.dp)
                                        ) {
                                            Icon(
                                                imageVector = Icons.Default.Translate,
                                                contentDescription = null,
                                                tint = MaterialTheme.colorScheme.primary,
                                                modifier = Modifier.size(18.dp)
                                            )
                                            Text(
                                                text = "সামারির ভাষা (২৪ ভাষা)",
                                                style = MaterialTheme.typography.titleSmall.copy(fontWeight = FontWeight.SemiBold)
                                            )
                                        }
                                        Surface(
                                            onClick = { showLanguageDialog = true },
                                            shape = RoundedCornerShape(999.dp),
                                            color = MaterialTheme.colorScheme.primary.copy(alpha = 0.16f),
                                            modifier = Modifier.testTag("summary_open_all_24_langs_button")
                                        ) {
                                            Text(
                                                text = "${SummaryLanguageConfig.shortLanguageBadge(targetLanguage)} ▾",
                                                style = MaterialTheme.typography.labelSmall.copy(fontWeight = FontWeight.Bold),
                                                color = MaterialTheme.colorScheme.primary,
                                                modifier = Modifier.padding(horizontal = 10.dp, vertical = 4.dp)
                                            )
                                        }
                                    }

                                    Row(
                                        modifier = Modifier
                                            .fillMaxWidth()
                                            .horizontalScroll(rememberScrollState()),
                                        horizontalArrangement = Arrangement.spacedBy(6.dp)
                                    ) {
                                        QUICK_SUMMARY_LANG_CODES.forEach { code ->
                                            val entry = LanguageRegistry.getEntry(code) ?: return@forEach
                                            val isSelected = targetLanguage != SummaryLanguageConfig.SAME_AS_BOOK &&
                                                LanguageRegistry.isSameLanguage(targetLanguage, entry.canonicalTag)
                                            FilterChip(
                                                selected = isSelected,
                                                onClick = { targetLanguage = entry.canonicalTag },
                                                label = {
                                                    Text(
                                                        text = if (entry.id == "bn") "বাংলা" else entry.nativeName.take(10),
                                                        maxLines = 1,
                                                        softWrap = false
                                                    )
                                                },
                                                modifier = Modifier.testTag("summary_quick_lang_${entry.canonicalTag}")
                                            )
                                        }
                                        FilterChip(
                                            selected = targetLanguage == SummaryLanguageConfig.SAME_AS_BOOK,
                                            onClick = { targetLanguage = SummaryLanguageConfig.SAME_AS_BOOK },
                                            label = { Text("বইয়ের মূল ভাষা", maxLines = 1, softWrap = false) },
                                            modifier = Modifier.testTag("summary_quick_lang_same")
                                        )
                                        FilterChip(
                                            selected = false,
                                            onClick = { showLanguageDialog = true },
                                            label = { Text("সব ২৪ ভাষা ▾", maxLines = 1, softWrap = false) }
                                        )
                                    }
                                }
                            }
                        }

                        // Depth Preset Segmented Control (Quick 0.55x | Novel Edition 1.0x Default | Deep 1.35x)
                        item(key = "depth_preset_card") {
                            Surface(
                                color = MaterialTheme.colorScheme.surfaceContainerLow,
                                shape = RoundedCornerShape(16.dp),
                                border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.55f)),
                                modifier = Modifier.fillMaxWidth()
                            ) {
                                Column(
                                    modifier = Modifier.padding(14.dp),
                                    verticalArrangement = Arrangement.spacedBy(10.dp)
                                ) {
                                    Row(
                                        modifier = Modifier.fillMaxWidth(),
                                        horizontalArrangement = Arrangement.SpaceBetween,
                                        verticalAlignment = Alignment.CenterVertically
                                    ) {
                                        Text(
                                            text = "সামারির গভীরতা (Depth Preset)",
                                            style = MaterialTheme.typography.titleSmall.copy(fontWeight = FontWeight.SemiBold)
                                        )
                                        Surface(
                                            color = MaterialTheme.colorScheme.primaryContainer,
                                            shape = RoundedCornerShape(999.dp)
                                        ) {
                                            Text(
                                                text = "Max ${SummaryLanguageConfig.MAX_SUMMARY_PAGES} Pages",
                                                style = MaterialTheme.typography.labelSmall.copy(fontWeight = FontWeight.Bold),
                                                color = MaterialTheme.colorScheme.onPrimaryContainer,
                                                modifier = Modifier.padding(horizontal = 9.dp, vertical = 3.dp)
                                            )
                                        }
                                    }
                                    Row(
                                        modifier = Modifier.fillMaxWidth(),
                                        horizontalArrangement = Arrangement.spacedBy(6.dp)
                                    ) {
                                        SummaryDepthPreset.entries.forEach { preset ->
                                            val selected = depthPreset == preset
                                            Surface(
                                                onClick = { depthPreset = preset },
                                                shape = RoundedCornerShape(12.dp),
                                                color = if (selected) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.surfaceContainerHigh,
                                                border = BorderStroke(
                                                    1.dp,
                                                    if (selected) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.5f)
                                                ),
                                                modifier = Modifier
                                                    .weight(1f)
                                                    .heightIn(min = 50.dp)
                                                    .testTag("summary_depth_${preset.id}")
                                            ) {
                                                Column(
                                                    modifier = Modifier.padding(horizontal = 6.dp, vertical = 8.dp),
                                                    horizontalAlignment = Alignment.CenterHorizontally,
                                                    verticalArrangement = Arrangement.Center
                                                ) {
                                                    Text(
                                                        text = preset.labelEn,
                                                        style = MaterialTheme.typography.labelMedium.copy(fontWeight = FontWeight.Bold),
                                                        color = if (selected) MaterialTheme.colorScheme.onPrimary else MaterialTheme.colorScheme.onSurface,
                                                        maxLines = 1,
                                                        overflow = TextOverflow.Ellipsis
                                                    )
                                                    Text(
                                                        text = "${preset.multiplier}x",
                                                        style = MaterialTheme.typography.labelSmall,
                                                        color = if (selected) {
                                                            MaterialTheme.colorScheme.onPrimary.copy(alpha = 0.85f)
                                                        } else {
                                                            MaterialTheme.colorScheme.onSurfaceVariant
                                                        }
                                                    )
                                                }
                                            }
                                        }
                                    }
                                }
                            }
                        }

                        // v15.1 quick model switcher (needs an OpenRouter key) or a hint to add one
                        item(key = "summary_model_quick_switcher") {
                            if (routingAvailable) {
                                SummaryModelQuickPills(
                                    settings = engineSettings,
                                    activeSlug = activeModelSlug,
                                    onSelect = { quickModelSlug = it }
                                )
                            } else {
                                Surface(
                                    onClick = onOpenByokSettings,
                                    color = MaterialTheme.colorScheme.surfaceContainerLow,
                                    shape = RoundedCornerShape(14.dp),
                                    border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.55f)),
                                    modifier = Modifier.fillMaxWidth()
                                ) {
                                    Text(
                                        text = "মডেল বাছাই ও লাইভ খরচ অনুমান পেতে Account → AI Settings-এ OpenRouter Key সেভ করুন।",
                                        style = BanglaCaptionStyle,
                                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                                        modifier = Modifier.padding(12.dp)
                                    )
                                }
                            }
                        }

                        // Live Estimate Preview Card
                        if (selectedBook != null) {
                            item(key = "live_estimate_preview") {
                                val estimateLine = remember(selectedBook.totalPages, targetLanguage, depthPreset) {
                                    SummaryLanguageConfig.formatEstimatePreview(
                                        totalBookPages = selectedBook.totalPages,
                                        targetLanguage = targetLanguage,
                                        depth = depthPreset
                                    )
                                }
                                val plan = remember(selectedBook.totalPages, targetLanguage, depthPreset) {
                                    SummaryLanguageConfig.buildBudgetPlan(
                                        totalBookPages = selectedBook.totalPages,
                                        targetLanguage = targetLanguage,
                                        depth = depthPreset
                                    )
                                }
                                val costLine = remember(
                                    selectedBook.totalPages, targetLanguage, depthPreset, activeModelSlug, engineSettings, routingAvailable
                                ) {
                                    if (!routingAvailable) {
                                        null
                                    } else {
                                        SummaryCostEstimator.formatLine(
                                            SummaryCostEstimator.estimate(
                                                totalPages = selectedBook.totalPages,
                                                depth = depthPreset,
                                                targetLanguage = targetLanguage,
                                                pass2Pricing = engineSettings.pricingFor(activeModelSlug),
                                                pass1Pricing = engineSettings.pricingFor(engineSettings.pass1ModelSlug(activeModelSlug)),
                                                fastPass1 = engineSettings.fastPass1Enabled,
                                                promptCaching = true,
                                                bdtPerUsd = engineSettings.bdtPerUsd
                                            )
                                        )
                                    }
                                }
                                Surface(
                                    color = MaterialTheme.colorScheme.secondaryContainer.copy(alpha = 0.5f),
                                    shape = RoundedCornerShape(14.dp),
                                    border = BorderStroke(1.dp, MaterialTheme.colorScheme.primary.copy(alpha = 0.35f)),
                                    modifier = Modifier
                                        .fillMaxWidth()
                                        .testTag("summary_live_estimate_card")
                                ) {
                                    Column(
                                        modifier = Modifier.padding(14.dp),
                                        verticalArrangement = Arrangement.spacedBy(4.dp)
                                    ) {
                                        Text(
                                            text = estimateLine,
                                            style = MaterialTheme.typography.bodyMedium.copy(
                                                fontWeight = FontWeight.SemiBold,
                                                lineHeight = 22.sp
                                            ),
                                            color = MaterialTheme.colorScheme.onSurface
                                        )
                                        Text(
                                            text = "~${plan.estimatedSections} অধ্যায় • ~${plan.estimatedReadMinutes} মিনিট পাঠ • ${
                                                if (hasCachedBlueprint) "Pass 1 ব্লুপ্রিন্ট ক্যাশড (দ্রুত শুরু হবে)" else "২-পাস অ্যান্টি-স্পয়লার ইঞ্জিন"
                                            }",
                                            style = BanglaCaptionStyle,
                                            color = MaterialTheme.colorScheme.onSurfaceVariant
                                        )
                                        if (costLine != null) {
                                            Text(
                                                text = costLine,
                                                style = MaterialTheme.typography.bodyMedium.copy(fontWeight = FontWeight.Bold),
                                                color = MaterialTheme.colorScheme.primary,
                                                modifier = Modifier.testTag("summary_cost_estimate_badge")
                                            )
                                        }
                                    }
                                }
                            }
                        }
                        // Primary CTA directly below Live Estimate Preview (always in comfortable reach, never stuck behind nav bar!)
                        item(key = "primary_start_cta") {
                            val existing = existingMatchingSummary
                            val ctaLabel = when {
                                selectedBook == null -> "আগে একটি বই বাছাই করুন"
                                existing != null && existing.completed -> "সংরক্ষিত সামারি পড়ুন (${existing.sections.size} অধ্যায়)"
                                existing != null && existing.sections.isNotEmpty() -> "অসমাপ্ত সামারি চালিয়ে যান (${existing.sections.size}/${existing.totalSections})"
                                else -> "ফুল বুক সামারি শুরু করুন"
                            }
                            Column(
                                modifier = Modifier.fillMaxWidth(),
                                verticalArrangement = Arrangement.spacedBy(8.dp)
                            ) {
                                Button(
                                    onClick = {
                                        val bk = selectedBook ?: return@Button
                                        if (existing != null && existing.completed) {
                                            engine.openSavedSummary(existing)
                                        } else {
                                            engine.startOrResumeSummary(
                                                book = bk,
                                                targetLanguage = targetLanguage,
                                                depth = depthPreset,
                                                forceRestart = false,
                                                modelOverrideSlug = quickModelSlug
                                            )
                                        }
                                        inReaderMode = true
                                    },
                                    enabled = selectedBook != null && !importingNewBook,
                                    shape = RoundedCornerShape(14.dp),
                                    colors = ButtonDefaults.buttonColors(
                                        containerColor = MaterialTheme.colorScheme.primary,
                                        contentColor = MaterialTheme.colorScheme.onPrimary
                                    ),
                                    modifier = Modifier
                                        .fillMaxWidth()
                                        .padding(top = 4.dp)
                                        .heightIn(min = 52.dp)
                                        .testTag("summary_start_generate_button")
                                ) {
                                    Icon(
                                        imageVector = Icons.Default.AutoAwesome,
                                        contentDescription = null,
                                        modifier = Modifier.size(18.dp)
                                    )
                                    Spacer(Modifier.width(8.dp))
                                    Text(
                                        text = ctaLabel,
                                        style = MaterialTheme.typography.titleSmall.copy(fontWeight = FontWeight.Bold),
                                        maxLines = 1,
                                        overflow = TextOverflow.Ellipsis
                                    )
                                }

                                if (selectedBook != null && (existing != null || hasCachedBlueprint)) {
                                    OutlinedButton(
                                        onClick = {
                                            val bk = selectedBook
                                            engine.startOrResumeSummary(
                                                book = bk,
                                                targetLanguage = targetLanguage,
                                                depth = depthPreset,
                                                forceRestart = true,
                                                modelOverrideSlug = quickModelSlug
                                            )
                                            inReaderMode = true
                                        },
                                        enabled = !importingNewBook,
                                        shape = RoundedCornerShape(14.dp),
                                        border = BorderStroke(1.dp, MaterialTheme.colorScheme.primary.copy(alpha = 0.55f)),
                                        modifier = Modifier
                                            .fillMaxWidth()
                                            .heightIn(min = 48.dp)
                                            .testTag("summary_regenerate_button")
                                    ) {
                                        Icon(
                                            imageVector = Icons.Default.Refresh,
                                            contentDescription = "Regenerate summary from scratch",
                                            modifier = Modifier.size(18.dp)
                                        )
                                        Spacer(Modifier.width(8.dp))
                                        Text(
                                            text = "পুনরায় তৈরি করুন (Regenerate)",
                                            style = MaterialTheme.typography.labelLarge.copy(fontWeight = FontWeight.SemiBold),
                                            maxLines = 1,
                                            overflow = TextOverflow.Ellipsis
                                        )
                                    }
                                }
                            }
                        }
                    }
                }
            }
        }
    }

    if (showLanguageDialog) {
        SummaryLanguagePickerDialog(
            selectedLanguageCode = targetLanguage,
            onSelect = { code ->
                targetLanguage = code
                showLanguageDialog = false
            },
            onDismiss = { showLanguageDialog = false }
        )
    }
}
