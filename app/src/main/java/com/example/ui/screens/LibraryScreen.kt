package com.example.ui.screens

import android.net.Uri
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.expandVertically
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.shrinkVertically
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.interaction.collectIsPressedAsState
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.MenuBook
import androidx.compose.material.icons.automirrored.filled.ViewList
import androidx.compose.material.icons.automirrored.filled.VolumeUp
import androidx.compose.material.icons.filled.Add
import androidx.compose.material.icons.filled.AutoAwesome
import androidx.compose.material.icons.filled.Bookmark
import androidx.compose.material.icons.filled.BookmarkAdded
import androidx.compose.material.icons.filled.BookmarkBorder
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.filled.CloudDone
import androidx.compose.material.icons.filled.CloudOff
import androidx.compose.material.icons.filled.DarkMode
import androidx.compose.material.icons.filled.DeleteOutline
import androidx.compose.material.icons.filled.DocumentScanner
import androidx.compose.material.icons.filled.FolderOpen
import androidx.compose.material.icons.filled.GraphicEq
import androidx.compose.material.icons.filled.LightMode
import androidx.compose.material.icons.filled.LocalFireDepartment
import androidx.compose.material.icons.filled.MoreVert
import androidx.compose.material.icons.filled.PictureAsPdf
import androidx.compose.material.icons.filled.PlayArrow
import androidx.compose.material.icons.filled.Search
import androidx.compose.material.icons.filled.Star
import androidx.compose.material.icons.filled.StarBorder
import androidx.compose.material.icons.filled.Stop
import androidx.compose.material.icons.filled.Style
import androidx.compose.material.icons.filled.Translate
import androidx.compose.material.icons.filled.GridView
import androidx.compose.material.icons.filled.Widgets
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.FilterChip
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Scaffold
import androidx.compose.material3.SnackbarHost
import androidx.compose.material3.SnackbarHostState
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.LocalSoftwareKeyboardController
import androidx.compose.ui.platform.testTag
import android.graphics.BitmapFactory
import android.util.LruCache
import androidx.compose.foundation.Image
import androidx.compose.runtime.produceState
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.SpanStyle
import androidx.compose.ui.text.buildAnnotatedString
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.text.withStyle
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.ui.platform.LocalContext
import com.example.R
import com.example.data.ai.BANGLA_VOICE_PERSONAS
import com.example.data.audio.TtsPlaybackState
import com.example.data.local.BookEntity
import com.example.data.local.WordEntryEntity
import com.example.data.summary.SummaryGenerationPhase
import com.example.ui.components.ActiveFullBookSummaryBanner
import com.example.ui.theme.BanglaCaptionStyle
import com.example.ui.theme.BanglaHeadlineStyle
import com.example.ui.theme.BoiPokaBrandTitleStyle
import com.example.ui.theme.SoraFontFamily
import com.example.viewmodel.LibraryViewModel
import com.example.viewmodel.QuickTranslateUiState
import com.example.viewmodel.SyncUiState
import com.example.widget.BoiPokaHomeWidgetProvider
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.io.File

// Memory-bounded cover bitmap cache (1/12th JVM max heap, clamped 4–16 MB) to prevent OOM on large libraries
private val CoverBitmapCache = object : LruCache<String, ImageBitmap>(
    minOf((Runtime.getRuntime().maxMemory() / 1024L / 12L).toInt(), 16 * 1024).coerceAtLeast(4 * 1024)
) {
    override fun sizeOf(key: String, value: ImageBitmap): Int {
        // RGB_565 uses 2 bytes/px; ARGB_8888 uses 4 bytes/px — use conservative 4 bytes/px upper bound in KB
        return ((value.width.toLong() * value.height.toLong() * 4L) / 1024L).toInt().coerceAtLeast(1)
    }
}

private val BookCoverPalettes = listOf(
    listOf(Color(0xFF10312C), Color(0xFF0A1A1D)),
    listOf(Color(0xFF16263A), Color(0xFF0D1623)),
    listOf(Color(0xFF231F36), Color(0xFF131120)),
    listOf(Color(0xFF2B2419), Color(0xFF17130E))
)

internal fun trimCoverBitmapCache() {
    CoverBitmapCache.evictAll()
}

internal fun decodeDownsampledCoverBitmap(filePath: String, maxDimensionPx: Int = 420): ImageBitmap? {
    val file = File(filePath)
    if (!file.exists() || file.length() <= 32L) return null
    val bounds = BitmapFactory.Options().apply { inJustDecodeBounds = true }
    BitmapFactory.decodeFile(file.absolutePath, bounds)
    if (bounds.outWidth <= 0 || bounds.outHeight <= 0) return null

    var sampleSize = 1
    val maxSide = maxOf(bounds.outWidth, bounds.outHeight)
    while (maxSide / (sampleSize * 2) >= maxDimensionPx) {
        sampleSize *= 2
    }

    val decodeOpts = BitmapFactory.Options().apply {
        inSampleSize = sampleSize
        inPreferredConfig = android.graphics.Bitmap.Config.RGB_565
    }
    return BitmapFactory.decodeFile(file.absolutePath, decodeOpts)?.asImageBitmap()
}

@Composable
fun LibraryScreen(
    viewModel: LibraryViewModel,
    isSignedIn: Boolean,
    userDisplayName: String?,
    onOpenBook: (String) -> Unit,
    onNavigateWordbook: () -> Unit,
    onNavigateFlashcards: () -> Unit,
    onNavigateSync: () -> Unit,
    modifier: Modifier = Modifier
) {
    val dashboard by viewModel.dashboardState.collectAsStateWithLifecycle()
    val syncState by viewModel.syncState.collectAsStateWithLifecycle()
    val importing by viewModel.importingPdf.collectAsStateWithLifecycle()
    val statusMessage by viewModel.statusMessage.collectAsStateWithLifecycle()
    val quickTranslateState by viewModel.quickTranslateState.collectAsStateWithLifecycle()
    val bookScanState by viewModel.bookScanState.collectAsStateWithLifecycle()
    val scannedPreviewBitmap by viewModel.scannedPreviewBitmap.collectAsStateWithLifecycle()
    val ttsState by viewModel.ttsState.collectAsStateWithLifecycle()

    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    val snackbarHostState = remember { SnackbarHostState() }
    val keyboard = LocalSoftwareKeyboardController.current

    var searchQuery by remember { mutableStateOf("") }
    var activeFilter by remember { mutableStateOf("all") } // "all" | "reading" | "completed" | "favorites" | "bookmarked" | "shelf:<name>"
    var bookToDelete by remember { mutableStateOf<BookEntity?>(null) }
    var bookForShelf by remember { mutableStateOf<BookEntity?>(null) }
    var showVoiceStudioSheet by remember { mutableStateOf(false) }
    var showScannerSheet by remember { mutableStateOf(false) }
    var showTextWebImportSheet by remember { mutableStateOf(false) }
    var showBanglaConverterSheet by remember { mutableStateOf(false) }
    var converterTargetBookId by remember { mutableStateOf<String?>(null) }
    var showFullBookSummaryModal by remember { mutableStateOf(false) }
    var summaryTargetBookId by remember { mutableStateOf<String?>(null) }

    val banglaConverter = remember(context) {
        com.example.viewmodel.AppContainer.getInstance(context).banglaPdfConverter
    }
    val conversionState by banglaConverter.state.collectAsStateWithLifecycle()
    val fullBookSummaryEngine = remember(context) {
        com.example.viewmodel.AppContainer.getInstance(context).fullBookSummaryEngine
    }
    val summaryState by fullBookSummaryEngine.state.collectAsStateWithLifecycle()
    val offlineModelState by viewModel.offlineModelState.collectAsStateWithLifecycle()

    val pdfPickerLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.OpenDocument()
    ) { uri: Uri? ->
        if (uri != null) {
            viewModel.importPdf(uri) { newBookId ->
                onOpenBook(newBookId)
            }
        }
    }

    val converterPdfPickerLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.OpenDocument()
    ) { uri: Uri? ->
        if (uri != null) {
            viewModel.importPdf(uri) { newBookId ->
                converterTargetBookId = newBookId
                showBanglaConverterSheet = true
            }
        }
    }

    val summaryBookPickerLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.OpenDocument()
    ) { uri: Uri? ->
        if (uri != null) {
            viewModel.importPdf(uri) { newBookId ->
                summaryTargetBookId = newBookId
                showFullBookSummaryModal = true
            }
        }
    }

    LaunchedEffect(statusMessage) {
        statusMessage?.let { msg ->
            snackbarHostState.showSnackbar(msg)
            viewModel.clearStatusMessage()
        }
    }

    LaunchedEffect(ttsState.errorMessage) {
        ttsState.errorMessage?.let { errMsg ->
            snackbarHostState.showSnackbar(errMsg)
            viewModel.clearTtsError()
        }
    }

    LaunchedEffect(dashboard.books.firstOrNull()?.currentPage, dashboard.totalWords) {
        BoiPokaHomeWidgetProvider.requestRefresh(context)
    }

    val handlePinWidget: () -> Unit = {
        val pinned = BoiPokaHomeWidgetProvider.requestPinWidget(context)
        scope.launch {
            snackbarHostState.showSnackbar(
                if (pinned) {
                    "হোম স্ক্রিন উইজেট যোগ করার অনুরোধ পাঠানো হয়েছে!"
                } else {
                    "ফোনের হোম স্ক্রিনে লং-প্রেস করে Widgets থেকে BoiPoka Studio উইজেট যোগ করুন।"
                }
            )
        }
    }

    val customShelves = remember(dashboard.books) {
        dashboard.books.map { it.shelfName.trim() }
            .filter { it.isNotBlank() }
            .distinct()
            .sorted()
    }

    val filteredBooks = remember(dashboard.books, searchQuery, activeFilter) {
        dashboard.books.filter { book ->
            val matchesFilter = when {
                activeFilter == "reading" -> !book.isCompleted && (book.currentPage > 0 || book.totalPages > 0)
                activeFilter == "completed" -> book.isCompleted
                activeFilter == "favorites" -> book.isFavorite
                activeFilter == "bookmarked" -> book.bookmarkedPageList().isNotEmpty()
                activeFilter.startsWith("shelf:") -> book.shelfName.equals(activeFilter.removePrefix("shelf:"), ignoreCase = true)
                else -> true
            }
            val matchesSearch = searchQuery.isBlank() ||
                book.title.contains(searchQuery.trim(), ignoreCase = true) ||
                book.author.contains(searchQuery.trim(), ignoreCase = true) ||
                book.shelfName.contains(searchQuery.trim(), ignoreCase = true)
            matchesFilter && matchesSearch
        }
    }

    val activePersona = remember(dashboard.preferences.banglaVoicePersona) {
        BANGLA_VOICE_PERSONAS.firstOrNull {
            it.id.equals(dashboard.preferences.banglaVoicePersona, ignoreCase = true)
        } ?: BANGLA_VOICE_PERSONAS.first()
    }
    var bookshelfGridMode by remember { mutableStateOf(false) }

    Scaffold(
        modifier = modifier.fillMaxSize(),
        contentWindowInsets = WindowInsets(0, 0, 0, 0),
        snackbarHost = { SnackbarHost(snackbarHostState) },
        containerColor = MaterialTheme.colorScheme.background
    ) { innerPadding ->
        Column(
            modifier = Modifier
                .fillMaxSize()
                .padding(innerPadding),
            horizontalAlignment = Alignment.CenterHorizontally
        ) {
            LazyColumn(
                modifier = Modifier
                    .weight(1f)
                    .fillMaxWidth()
                    .widthIn(max = 760.dp),
                contentPadding = PaddingValues(start = 16.dp, end = 16.dp, top = 8.dp, bottom = 32.dp),
                verticalArrangement = Arrangement.spacedBy(10.dp)
            ) {
                // 1. Clean Minimalist Editorial Top Bar (always anchored cleanly at the top)
                item(key = "home_editorial_header") {
                    CleanEditorialHeader(
                        isSignedIn = isSignedIn,
                        userDisplayName = userDisplayName,
                        syncState = syncState,
                        pendingCount = dashboard.pendingSyncCount,
                        isDarkTheme = dashboard.preferences.themeMode !in setOf("light", "sepia"),
                        onToggleTheme = viewModel::toggleThemeLightDark,
                        onSyncClick = {
                            if (isSignedIn) viewModel.syncWithCloud() else onNavigateSync()
                        }
                    )
                }

                // Live Bangla PDF Conversion Banner (cleanly below brand header, never overlapping top edge)
                if (conversionState.phase != com.example.data.pdf.BanglaConversionPhase.IDLE) {
                    item(key = "active_bangla_conversion_banner") {
                        ActiveBanglaConversionBanner(
                            state = conversionState,
                            onClick = { showBanglaConverterSheet = true },
                            onPause = { banglaConverter.pauseOrCancelConversion() }
                        )
                    }
                }

                // Live Full Book Summary Banner (cleanly below brand header with Resume + Dismiss actions)
                if (summaryState.phase != SummaryGenerationPhase.IDLE && summaryState.phase != SummaryGenerationPhase.COMPLETED) {
                    item(key = "active_full_book_summary_banner") {
                        ActiveFullBookSummaryBanner(
                            state = summaryState,
                            onClick = { showFullBookSummaryModal = true },
                            onPause = { fullBookSummaryEngine.pauseGeneration() },
                            onResume = {
                                fullBookSummaryEngine.resumeCurrentSummary()
                                showFullBookSummaryModal = true
                            },
                            onDismiss = { fullBookSummaryEngine.resetToIdle() }
                        )
                    }
                }

                // 2. Unified Smart Search & Instant Bangla Translator + Human Voice Bar
                item {
                    Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                        QuickSearchAndTranslateBar(
                            query = searchQuery,
                            onQueryChange = {
                                searchQuery = it
                                if (it.isBlank()) viewModel.clearQuickTranslate()
                            },
                            onTranslate = {
                                keyboard?.hide()
                                viewModel.quickTranslate(searchQuery)
                            },
                            onClear = {
                                searchQuery = ""
                                viewModel.clearQuickTranslate()
                            }
                        )

                        AnimatedVisibility(
                            visible = quickTranslateState !is QuickTranslateUiState.Idle,
                            enter = fadeIn() + expandVertically(),
                            exit = fadeOut() + shrinkVertically()
                        ) {
                            QuickTranslateResultCard(
                                state = quickTranslateState,
                                ttsState = ttsState,
                                activeVoiceName = activePersona.banglaName,
                                onSpeakBangla = { text -> viewModel.speakHumanBangla(text, "home_quick_bn") },
                                onStopAudio = viewModel::stopAudio,
                                onSaveWord = viewModel::saveQuickTranslationToWordbook,
                                onDismiss = viewModel::clearQuickTranslate
                            )
                        }
                    }
                }

                // (Live Bangla PDF conversion banner is pinned above the LazyColumn so it stays visible while scrolling)

                // 3. Enriched Feature Action Dock (Import, Book Scanner, Bangla PDF Converter, Text/Web, Voice Studio, Flashcards, Wordbook)
                item {
                    FeatureActionDock(
                        importing = importing,
                        voicePersonaName = activePersona.banglaName,
                        voiceMode = dashboard.preferences.banglaVoiceMode,
                        wordCount = dashboard.totalWords,
                        dueCount = dashboard.dueFlashcards,
                        onImportClick = {
                            pdfPickerLauncher.launch(
                                arrayOf("application/pdf", "application/epub+zip", "text/plain", "text/markdown")
                            )
                        },
                        onScannerClick = { showScannerSheet = true },
                        onBanglaPdfConverterClick = {
                            converterTargetBookId = null
                            showBanglaConverterSheet = true
                        },
                        onFullBookSummaryClick = {
                            summaryTargetBookId = null
                            showFullBookSummaryModal = true
                        },
                        onTextWebImportClick = { showTextWebImportSheet = true },
                        onVoiceStudioClick = { showVoiceStudioSheet = true },
                        onWidgetPinClick = handlePinWidget,
                        onFlashcardsClick = onNavigateFlashcards,
                        onWordbookClick = onNavigateWordbook
                    )
                }

                // 4. Hero "Continue Reading" Editorial Spotlight (BoiPoka v13 Elevated)
                val latestBook = dashboard.books.firstOrNull()
                if (latestBook != null && searchQuery.isBlank()) {
                    item {
                        ContinueReadingEditorialCard(
                            book = latestBook,
                            onOpen = { onOpenBook(latestBook.id) }
                        )
                    }
                }

                // 5. Bookshelf Section Header + V12 Shelves & Status Filter Bar
                item {
                    Column(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(top = 2.dp),
                        verticalArrangement = Arrangement.spacedBy(10.dp)
                    ) {
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.SpaceBetween,
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            Column(verticalArrangement = Arrangement.spacedBy(1.dp)) {
                                Text(
                                    text = "Bookshelf",
                                    style = MaterialTheme.typography.titleLarge,
                                    fontWeight = FontWeight.SemiBold,
                                    color = MaterialTheme.colorScheme.onBackground
                                )
                                Text(
                                    text = "${filteredBooks.size} ${if (filteredBooks.size == 1) "book" else "books"} • PDF ও EPUB লাইব্রেরি",
                                    style = BanglaCaptionStyle,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant
                                )
                            }
                            Row(
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.spacedBy(6.dp)
                            ) {
                                if (activeFilter != "all") {
                                    TextButton(onClick = { activeFilter = "all" }) {
                                        Text("সব দেখুন", style = MaterialTheme.typography.labelMedium)
                                    }
                                }
                                Surface(
                                    shape = RoundedCornerShape(12.dp),
                                    color = MaterialTheme.colorScheme.surfaceContainerLow,
                                    border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant)
                                ) {
                                    Row(
                                        modifier = Modifier.padding(2.dp),
                                        verticalAlignment = Alignment.CenterVertically
                                    ) {
                                        Surface(
                                            onClick = { bookshelfGridMode = false },
                                            shape = RoundedCornerShape(10.dp),
                                            color = if (!bookshelfGridMode) MaterialTheme.colorScheme.primaryContainer else Color.Transparent,
                                            modifier = Modifier
                                                .size(32.dp)
                                                .testTag("bookshelf_view_list")
                                        ) {
                                            Box(contentAlignment = Alignment.Center) {
                                                Icon(
                                                    imageVector = Icons.AutoMirrored.Filled.ViewList,
                                                    contentDescription = "List view",
                                                    tint = if (!bookshelfGridMode) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.onSurfaceVariant,
                                                    modifier = Modifier.size(17.dp)
                                                )
                                            }
                                        }
                                        Surface(
                                            onClick = { bookshelfGridMode = true },
                                            shape = RoundedCornerShape(10.dp),
                                            color = if (bookshelfGridMode) MaterialTheme.colorScheme.primaryContainer else Color.Transparent,
                                            modifier = Modifier
                                                .size(32.dp)
                                                .testTag("bookshelf_view_grid")
                                        ) {
                                            Box(contentAlignment = Alignment.Center) {
                                                Icon(
                                                    imageVector = Icons.Default.GridView,
                                                    contentDescription = "Cover grid view",
                                                    tint = if (bookshelfGridMode) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.onSurfaceVariant,
                                                    modifier = Modifier.size(17.dp)
                                                )
                                            }
                                        }
                                    }
                                }
                            }
                        }

                        Row(
                            modifier = Modifier
                                .fillMaxWidth()
                                .horizontalScroll(rememberScrollState())
                                .testTag("library_shelf_filter_bar"),
                            horizontalArrangement = Arrangement.spacedBy(6.dp)
                        ) {
                            BookshelfFilterPill(
                                label = "সব",
                                selected = activeFilter == "all",
                                onClick = { activeFilter = "all" },
                                testTag = "filter_pill_all"
                            )
                            BookshelfFilterPill(
                                label = "পড়ছি",
                                selected = activeFilter == "reading",
                                onClick = { activeFilter = "reading" },
                                testTag = "filter_pill_reading"
                            )
                            BookshelfFilterPill(
                                label = "পড়া শেষ",
                                selected = activeFilter == "completed",
                                onClick = { activeFilter = "completed" },
                                testTag = "filter_pill_completed"
                            )
                            BookshelfFilterPill(
                                label = "প্রিয় ★",
                                selected = activeFilter == "favorites",
                                onClick = { activeFilter = "favorites" },
                                testTag = "filter_pill_favorites"
                            )
                            BookshelfFilterPill(
                                label = "বুকমার্ক",
                                selected = activeFilter == "bookmarked",
                                onClick = { activeFilter = "bookmarked" },
                                testTag = "filter_pill_bookmarked"
                            )
                            customShelves.forEach { shelf ->
                                BookshelfFilterPill(
                                    label = shelf,
                                    selected = activeFilter == "shelf:$shelf",
                                    onClick = { activeFilter = "shelf:$shelf" },
                                    testTag = "filter_pill_shelf_$shelf"
                                )
                            }
                        }
                    }
                }

                // 6. Clean Bookshelf Items (completely unobstructed!)
                if (filteredBooks.isEmpty()) {
                    item {
                        EmptyBookshelfCard(
                            hasSearchQuery = searchQuery.isNotBlank(),
                            onTranslateQuery = {
                                keyboard?.hide()
                                viewModel.quickTranslate(searchQuery)
                            },
                            onImportClick = {
                                pdfPickerLauncher.launch(arrayOf("application/pdf", "application/epub+zip"))
                            }
                        )
                    }
                } else if (bookshelfGridMode) {
                    val rows = filteredBooks.chunked(2)
                    itemsIndexed(rows, key = { rowIdx, pair -> "grid_row_${rowIdx}_${pair.first().id}" }) { rowIdx, pair ->
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.spacedBy(10.dp)
                        ) {
                            pair.forEachIndexed { colIdx, book ->
                                BookGridCard(
                                    book = book,
                                    colorIndex = rowIdx * 2 + colIdx,
                                    onClick = { onOpenBook(book.id) },
                                    onToggleFavorite = { viewModel.toggleBookFavorite(book) },
                                    onAssignShelfClick = { bookForShelf = book },
                                    onDeleteClick = { bookToDelete = book },
                                    modifier = Modifier.weight(1f)
                                )
                            }
                            if (pair.size == 1) {
                                Spacer(modifier = Modifier.weight(1f))
                            }
                        }
                    }
                } else {
                    itemsIndexed(filteredBooks, key = { _, b -> b.id }) { index, book ->
                        BookListCard(
                            book = book,
                            colorIndex = index,
                            onClick = { onOpenBook(book.id) },
                            onToggleFavorite = { viewModel.toggleBookFavorite(book) },
                            onAssignShelfClick = { bookForShelf = book },
                            onDeleteClick = { bookToDelete = book }
                        )
                    }
                }

                // 7. Daily Reading Pulse + Word of the Day ("আজকের শব্দ") below Bookshelf so books stay above the fold
                if (searchQuery.isBlank()) {
                    item {
                        WordOfTheDayAndReadingPulseCard(
                            wordOfTheDay = dashboard.wordOfTheDay,
                            totalReadingSeconds = dashboard.totalReadingSeconds,
                            activeReadingDays = dashboard.recentReadingSessions.count { it.readingSeconds >= 30 || it.pagesRead > 0 },
                            totalPagesRead = dashboard.totalPagesRead,
                            ttsState = ttsState,
                            onSpeakWord = { text -> viewModel.speakHumanBangla(text, "wotd_home") },
                            onStopAudio = viewModel::stopAudio,
                            onOpenWordbook = onNavigateWordbook,
                            onPinWidget = handlePinWidget
                        )
                    }
                }
            }
        }
    }

    if (showVoiceStudioSheet) {
        BanglaVoiceStudioSheet(
            voiceMode = dashboard.preferences.banglaVoiceMode,
            voicePersona = dashboard.preferences.banglaVoicePersona,
            speechRate = dashboard.preferences.ttsSpeed,
            ttsState = ttsState,
            onSelectVoiceMode = viewModel::updateBanglaVoiceMode,
            onPreviewPersona = viewModel::previewVoicePersona,
            onSelectPersona = viewModel::updateBanglaVoicePersona,
            onStopAudio = viewModel::stopAudio,
            onSpeechRateChange = viewModel::updateTtsSpeed,
            onDismiss = { showVoiceStudioSheet = false },
            narrationStyle = dashboard.preferences.ttsNarrationStyle,
            banglaAccent = dashboard.preferences.ttsBanglaAccent,
            onSelectNarrationStyle = viewModel::updateTtsNarrationStyle,
            onSelectBanglaAccent = viewModel::updateTtsBanglaAccent
        )
    }

    if (showTextWebImportSheet) {
        TextAndWebImportSheet(
            importing = importing,
            onImportPastedText = { title, rawText ->
                viewModel.importPastedText(title, rawText) { newBookId ->
                    showTextWebImportSheet = false
                    onOpenBook(newBookId)
                }
            },
            onImportWebUrl = { url ->
                viewModel.importWebArticleUrl(url) { newBookId ->
                    showTextWebImportSheet = false
                    onOpenBook(newBookId)
                }
            },
            onPickTextFile = {
                showTextWebImportSheet = false
                pdfPickerLauncher.launch(arrayOf("text/plain", "text/markdown"))
            },
            onDismiss = { showTextWebImportSheet = false }
        )
    }

    if (showScannerSheet) {
        BookScannerSheet(
            scanState = bookScanState,
            previewBitmap = scannedPreviewBitmap,
            ttsState = ttsState,
            onBitmapCaptured = viewModel::scanPrintedBookPhoto,
            onSpeakBangla = { text -> viewModel.speakHumanBangla(text, "scanner_bn") },
            onStopAudio = viewModel::stopAudio,
            onSaveWord = viewModel::saveScannedWordToWordbook,
            onClearResult = viewModel::clearBookScan,
            onSaveBatchAsPdf = { title, pages ->
                viewModel.saveBatchScannedBook(title, pages) { newBookId ->
                    showScannerSheet = false
                    onOpenBook(newBookId)
                }
            },
            onDismiss = { showScannerSheet = false }
        )
    }

    if (showBanglaConverterSheet) {
        val targetBook = converterTargetBookId?.let { id ->
            dashboard.books.firstOrNull { it.id == id }
        }
        BanglaPdfConverterSheet(
            converter = banglaConverter,
            conversionState = conversionState,
            availableBooks = dashboard.books,
            initialBook = targetBook,
            offlinePackReady = offlineModelState.isBanglaEnglishReady,
            preferredTone = dashboard.preferences.preferredTone,
            importingNewPdf = importing,
            onPickNewPdfClick = {
                converterPdfPickerLauncher.launch(arrayOf("application/pdf", "application/epub+zip"))
            },
            onOpenConvertedBook = { newBookId ->
                showBanglaConverterSheet = false
                onOpenBook(newBookId)
            },
            onNotice = { msg ->
                scope.launch { snackbarHostState.showSnackbar(msg) }
            },
            onDismiss = { showBanglaConverterSheet = false }
        )
    }

    if (showFullBookSummaryModal) {
        FullBookSummaryModal(
            engine = fullBookSummaryEngine,
            summaryState = summaryState,
            availableBooks = dashboard.books,
            initialSelectedBookId = summaryTargetBookId,
            importingNewBook = importing,
            ttsState = ttsState,
            voicePersonaName = activePersona.banglaName,
            onPickNewBookClick = {
                summaryBookPickerLauncher.launch(arrayOf("application/pdf", "application/epub+zip"))
            },
            onListenSummarySections = { sections, startIndex, langTag ->
                viewModel.speakSummaryReadAlong(sections, startIndex, langTag)
            },
            onStopAudio = viewModel::stopAudio,
            onOpenSavedBookshelfBook = { savedBookId ->
                showFullBookSummaryModal = false
                onOpenBook(savedBookId)
            },
            onOpenByokSettings = {
                showFullBookSummaryModal = false
                onNavigateSync()
            },
            onNotice = { msg ->
                scope.launch { snackbarHostState.showSnackbar(msg) }
            },
            onDismiss = { showFullBookSummaryModal = false }
        )
    }

    val pendingDelete = bookToDelete
    if (pendingDelete != null) {
        AlertDialog(
            onDismissRequest = { bookToDelete = null },
            title = { Text("Remove Book?") },
            text = {
                Text("Remove \"${pendingDelete.title}\" and its cached page translations from this device? Saved words in your Wordbook will remain.")
            },
            confirmButton = {
                TextButton(
                    onClick = {
                        viewModel.deleteBook(pendingDelete)
                        bookToDelete = null
                    },
                    modifier = Modifier.testTag("confirm_delete_book_button")
                ) {
                    Text("Remove", color = MaterialTheme.colorScheme.error)
                }
            },
            dismissButton = {
                TextButton(onClick = { bookToDelete = null }) {
                    Text("Cancel")
                }
            }
        )
    }

    val pendingShelfBook = bookForShelf
    if (pendingShelfBook != null) {
        ShelfAssignmentDialog(
            book = pendingShelfBook,
            existingShelves = customShelves,
            onSaveShelf = { shelfName ->
                viewModel.assignBookShelf(pendingShelfBook, shelfName)
                bookForShelf = null
            },
            onDismiss = { bookForShelf = null }
        )
    }
}

@Composable
internal fun CleanEditorialHeader(
    isSignedIn: Boolean,
    userDisplayName: String?,
    syncState: SyncUiState,
    pendingCount: Int,
    isDarkTheme: Boolean,
    onToggleTheme: () -> Unit,
    onSyncClick: () -> Unit
) {
    Column(
        modifier = Modifier.fillMaxWidth(),
        verticalArrangement = Arrangement.spacedBy(4.dp)
    ) {
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.spacedBy(8.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            Row(
                modifier = Modifier.weight(1f),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                Image(
                    painter = painterResource(id = R.drawable.ic_boipoka_logo),
                    contentDescription = "BoiPoka Studio logo",
                    modifier = Modifier
                        .size(34.dp)
                        .clip(RoundedCornerShape(10.dp))
                        .testTag("home_brand_logo")
                )
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(6.dp)
                ) {
                    Text(
                        text = buildAnnotatedString {
                            withStyle(
                                SpanStyle(
                                    color = MaterialTheme.colorScheme.onBackground,
                                    fontWeight = FontWeight.Bold
                                )
                            ) {
                                append("Boi")
                            }
                            withStyle(
                                SpanStyle(
                                    color = MaterialTheme.colorScheme.primary,
                                    fontWeight = FontWeight.SemiBold
                                )
                            ) {
                                append("Poka")
                            }
                        },
                        style = BoiPokaBrandTitleStyle.copy(fontSize = 21.sp),
                        maxLines = 1,
                        softWrap = false
                    )
                    Box(
                        modifier = Modifier
                            .clip(RoundedCornerShape(7.dp))
                            .background(
                                Brush.linearGradient(
                                    listOf(
                                        MaterialTheme.colorScheme.primary,
                                        MaterialTheme.colorScheme.tertiary
                                    )
                                )
                            )
                            .testTag("brand_version_pill")
                    ) {
                        Text(
                            text = "v14",
                            style = MaterialTheme.typography.labelSmall.copy(
                                fontFamily = SoraFontFamily,
                                fontSize = 11.sp,
                                letterSpacing = 0.2.sp
                            ),
                            fontWeight = FontWeight.ExtraBold,
                            color = MaterialTheme.colorScheme.onPrimary,
                            maxLines = 1,
                            softWrap = false,
                            modifier = Modifier.padding(horizontal = 6.dp, vertical = 2.dp)
                        )
                    }
                }
            }

            Row(
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(6.dp)
            ) {
                Surface(
                    onClick = onSyncClick,
                    shape = RoundedCornerShape(999.dp),
                    color = MaterialTheme.colorScheme.surfaceContainerLow,
                    border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant),
                    modifier = Modifier.testTag("hero_sync_badge")
                ) {
                    Row(
                        modifier = Modifier.padding(horizontal = 10.dp, vertical = 6.dp),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(4.dp)
                    ) {
                        when {
                            syncState is SyncUiState.Syncing -> {
                                CircularProgressIndicator(
                                    modifier = Modifier.size(13.dp),
                                    strokeWidth = 2.dp,
                                    color = MaterialTheme.colorScheme.primary
                                )
                            }
                            isSignedIn -> {
                                Icon(
                                    Icons.Default.CloudDone,
                                    contentDescription = stringResource(R.string.cloud_synced_badge),
                                    tint = MaterialTheme.colorScheme.primary,
                                    modifier = Modifier.size(14.dp)
                                )
                            }
                            else -> {
                                Icon(
                                    Icons.Default.CloudOff,
                                    contentDescription = stringResource(R.string.guest_mode_badge),
                                    tint = MaterialTheme.colorScheme.onSurfaceVariant,
                                    modifier = Modifier.size(14.dp)
                                )
                            }
                        }
                        Text(
                            text = when {
                                syncState is SyncUiState.Syncing -> "Sync"
                                isSignedIn && pendingCount > 0 -> "$pendingCount"
                                isSignedIn -> "Synced"
                                else -> "Local"
                            },
                            style = MaterialTheme.typography.labelSmall.copy(fontWeight = FontWeight.SemiBold),
                            color = MaterialTheme.colorScheme.onSurface,
                            maxLines = 1,
                            softWrap = false
                        )
                    }
                }

                Surface(
                    onClick = onToggleTheme,
                    shape = CircleShape,
                    color = MaterialTheme.colorScheme.surfaceContainerLow,
                    border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant),
                    modifier = Modifier
                        .size(38.dp)
                        .testTag("home_theme_toggle_button")
                ) {
                    Box(contentAlignment = Alignment.Center) {
                        Icon(
                            imageVector = if (isDarkTheme) Icons.Default.LightMode else Icons.Default.DarkMode,
                            contentDescription = "Toggle light or dark theme",
                            tint = MaterialTheme.colorScheme.onSurfaceVariant,
                            modifier = Modifier.size(18.dp)
                        )
                    }
                }
            }
        }

        // Full-width greeting subtitle aligned cleanly with the header left edge
        Text(
            text = if (isSignedIn && !userDisplayName.isNullOrBlank()) {
                "স্বাগতম, ${userDisplayName.substringBefore(' ')} • বইপোকা স্টুডিও"
            } else {
                "বইপোকা স্টুডিও • PDF, EPUB ও অডিওবুক"
            },
            style = BanglaCaptionStyle,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
            maxLines = 1,
            softWrap = false,
            overflow = TextOverflow.Ellipsis,
            modifier = Modifier.padding(start = 2.dp)
        )
    }
}

@Composable
private fun QuickSearchAndTranslateBar(
    query: String,
    onQueryChange: (String) -> Unit,
    onTranslate: () -> Unit,
    onClear: () -> Unit
) {
    Surface(
        shape = RoundedCornerShape(18.dp),
        color = MaterialTheme.colorScheme.surfaceContainerLow,
        border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant),
        modifier = Modifier.fillMaxWidth()
    ) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(start = 14.dp, end = 8.dp, top = 6.dp, bottom = 6.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(10.dp)
        ) {
            Icon(
                imageVector = Icons.Default.Search,
                contentDescription = null,
                tint = MaterialTheme.colorScheme.onSurfaceVariant,
                modifier = Modifier.size(20.dp)
            )
            Box(
                modifier = Modifier
                    .weight(1f)
                    .padding(vertical = 8.dp),
                contentAlignment = Alignment.CenterStart
            ) {
                if (query.isEmpty()) {
                    Text(
                        text = "Search books or translate any English text...",
                        style = MaterialTheme.typography.bodyMedium,
                        color = MaterialTheme.colorScheme.onSurfaceVariant.copy(alpha = 0.78f),
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis
                    )
                }
                BasicTextField(
                    value = query,
                    onValueChange = onQueryChange,
                    singleLine = true,
                    textStyle = MaterialTheme.typography.bodyMedium.copy(
                        color = MaterialTheme.colorScheme.onSurface
                    ),
                    cursorBrush = SolidColor(MaterialTheme.colorScheme.primary),
                    keyboardOptions = KeyboardOptions(imeAction = ImeAction.Search),
                    keyboardActions = KeyboardActions(onSearch = { onTranslate() }),
                    modifier = Modifier
                        .fillMaxWidth()
                        .testTag("home_quick_search_input")
                )
            }

            if (query.isNotBlank()) {
                IconButton(
                    onClick = onClear,
                    modifier = Modifier.size(34.dp)
                ) {
                    Icon(
                        Icons.Default.Close,
                        contentDescription = "Clear search",
                        tint = MaterialTheme.colorScheme.onSurfaceVariant,
                        modifier = Modifier.size(18.dp)
                    )
                }
                Surface(
                    onClick = onTranslate,
                    shape = RoundedCornerShape(12.dp),
                    color = MaterialTheme.colorScheme.primary,
                    modifier = Modifier.testTag("home_quick_translate_button")
                ) {
                    Row(
                        modifier = Modifier.padding(horizontal = 12.dp, vertical = 8.dp),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(5.dp)
                    ) {
                        Icon(
                            Icons.Default.AutoAwesome,
                            contentDescription = null,
                            tint = MaterialTheme.colorScheme.onPrimary,
                            modifier = Modifier.size(15.dp)
                        )
                        Text(
                            text = "অনুবাদ",
                            style = MaterialTheme.typography.labelMedium,
                            fontWeight = FontWeight.SemiBold,
                            color = MaterialTheme.colorScheme.onPrimary
                        )
                    }
                }
            }
        }
    }
}

@Composable
private fun QuickTranslateResultCard(
    state: QuickTranslateUiState,
    ttsState: TtsPlaybackState,
    activeVoiceName: String,
    onSpeakBangla: (String) -> Unit,
    onStopAudio: () -> Unit,
    onSaveWord: () -> Unit,
    onDismiss: () -> Unit
) {
    Surface(
        shape = RoundedCornerShape(20.dp),
        color = MaterialTheme.colorScheme.surfaceContainer,
        border = BorderStroke(1.dp, MaterialTheme.colorScheme.primary.copy(alpha = 0.35f)),
        modifier = Modifier
            .fillMaxWidth()
            .testTag("home_quick_translate_card")
    ) {
        when (state) {
            is QuickTranslateUiState.Loading -> {
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(16.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(12.dp)
                ) {
                    CircularProgressIndicator(
                        modifier = Modifier.size(20.dp),
                        strokeWidth = 2.dp,
                        color = MaterialTheme.colorScheme.primary
                    )
                    Text(
                        text = "Translating \"${state.query.take(36)}\" into literary Bangla...",
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                }
            }

            is QuickTranslateUiState.Error -> {
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(14.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.SpaceBetween
                ) {
                    Text(
                        text = state.message,
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.error,
                        modifier = Modifier.weight(1f)
                    )
                    IconButton(onClick = onDismiss) {
                        Icon(Icons.Default.Close, contentDescription = "Close")
                    }
                }
            }

            is QuickTranslateUiState.Success -> {
                val isPlaying = ttsState.speaking && ttsState.activeTag == "home_quick_bn"
                val isLoadingVoice = ttsState.loading && ttsState.activeTag == "home_quick_bn"

                Column(
                    modifier = Modifier.padding(16.dp),
                    verticalArrangement = Arrangement.spacedBy(10.dp)
                ) {
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Surface(
                            color = MaterialTheme.colorScheme.primaryContainer,
                            shape = RoundedCornerShape(999.dp)
                        ) {
                            Text(
                                text = "${state.engineLabel} • ${state.partOfSpeech}",
                                style = MaterialTheme.typography.labelSmall,
                                color = MaterialTheme.colorScheme.primary,
                                modifier = Modifier.padding(horizontal = 9.dp, vertical = 3.dp)
                            )
                        }
                        IconButton(
                            onClick = onDismiss,
                            modifier = Modifier.size(28.dp)
                        ) {
                            Icon(
                                Icons.Default.Close,
                                contentDescription = "Close translation",
                                tint = MaterialTheme.colorScheme.onSurfaceVariant,
                                modifier = Modifier.size(16.dp)
                            )
                        }
                    }

                    Text(
                        text = state.banglaTranslation,
                        style = BanglaHeadlineStyle,
                        color = MaterialTheme.colorScheme.onSurface
                    )

                    if (state.literaryNote.isNotBlank()) {
                        Text(
                            text = state.literaryNote,
                            style = BanglaCaptionStyle,
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                    }

                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.spacedBy(10.dp),
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Surface(
                            onClick = {
                                if (isPlaying || isLoadingVoice) onStopAudio()
                                else onSpeakBangla(state.banglaTranslation)
                            },
                            shape = RoundedCornerShape(12.dp),
                            color = if (isPlaying) MaterialTheme.colorScheme.primary
                            else MaterialTheme.colorScheme.primaryContainer,
                            modifier = Modifier.testTag("home_quick_speak_button")
                        ) {
                            Row(
                                modifier = Modifier.padding(horizontal = 12.dp, vertical = 8.dp),
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.spacedBy(6.dp)
                            ) {
                                when {
                                    isLoadingVoice -> CircularProgressIndicator(
                                        modifier = Modifier.size(15.dp),
                                        strokeWidth = 2.dp,
                                        color = MaterialTheme.colorScheme.primary
                                    )
                                    isPlaying -> Icon(
                                        Icons.Default.Stop,
                                        contentDescription = "Stop",
                                        tint = MaterialTheme.colorScheme.onPrimary,
                                        modifier = Modifier.size(16.dp)
                                    )
                                    else -> Icon(
                                        Icons.AutoMirrored.Filled.VolumeUp,
                                        contentDescription = "Listen in human Bangla voice",
                                        tint = MaterialTheme.colorScheme.primary,
                                        modifier = Modifier.size(16.dp)
                                    )
                                }
                                Text(
                                    text = when {
                                        isLoadingVoice -> "কণ্ঠ তৈরি হচ্ছে..."
                                        isPlaying -> "থামান"
                                        else -> "শুনুন ($activeVoiceName)"
                                    },
                                    style = MaterialTheme.typography.labelMedium,
                                    fontWeight = FontWeight.SemiBold,
                                    color = if (isPlaying) MaterialTheme.colorScheme.onPrimary
                                    else MaterialTheme.colorScheme.onPrimaryContainer
                                )
                            }
                        }

                        Surface(
                            onClick = onSaveWord,
                            shape = RoundedCornerShape(12.dp),
                            color = MaterialTheme.colorScheme.surfaceContainerHigh,
                            border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant)
                        ) {
                            Row(
                                modifier = Modifier.padding(horizontal = 12.dp, vertical = 8.dp),
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.spacedBy(5.dp)
                            ) {
                                Icon(
                                    imageVector = if (state.saved) Icons.Default.BookmarkAdded else Icons.Default.BookmarkBorder,
                                    contentDescription = null,
                                    tint = if (state.saved) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.onSurfaceVariant,
                                    modifier = Modifier.size(16.dp)
                                )
                                Text(
                                    text = if (state.saved) "Saved" else "Save",
                                    style = MaterialTheme.typography.labelMedium,
                                    color = MaterialTheme.colorScheme.onSurface
                                )
                            }
                        }
                    }
                }
            }

            QuickTranslateUiState.Idle -> Unit
        }
    }
}

@Composable
internal fun FeatureActionDock(
    importing: Boolean,
    voicePersonaName: String,
    voiceMode: String,
    wordCount: Int,
    dueCount: Int,
    onImportClick: () -> Unit,
    onVoiceStudioClick: () -> Unit,
    onFlashcardsClick: () -> Unit,
    onWordbookClick: () -> Unit,
    onScannerClick: () -> Unit = {},
    onBanglaPdfConverterClick: () -> Unit = {},
    onFullBookSummaryClick: () -> Unit = {},
    onWidgetPinClick: () -> Unit = {},
    onTextWebImportClick: () -> Unit = {}
) {
    val summaryInteractionSource = remember { MutableInteractionSource() }
    val summaryPressed by summaryInteractionSource.collectIsPressedAsState()
    val summaryPressScale by animateFloatAsState(
        targetValue = if (summaryPressed) 0.96f else 1f,
        label = "full_book_summary_press_scale"
    )

    // Unified Editorial Studio Dock: cohesive card framing with crisp hierarchy & 360dp geometry safety
    Surface(
        shape = RoundedCornerShape(20.dp),
        color = MaterialTheme.colorScheme.surfaceContainerLow,
        border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.72f)),
        modifier = Modifier.fillMaxWidth()
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .padding(8.dp),
            verticalArrangement = Arrangement.spacedBy(7.dp)
        ) {
            // Row 1: Primary Import CTA + Book Scanner
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(6.dp),
                verticalAlignment = Alignment.CenterVertically
            ) {
                Surface(
                    onClick = onImportClick,
                    shape = RoundedCornerShape(13.dp),
                    color = MaterialTheme.colorScheme.primary,
                    modifier = Modifier
                        .weight(1f)
                        .heightIn(min = 42.dp)
                        .testTag("import_pdf_fab")
                ) {
                    Row(
                        modifier = Modifier.padding(horizontal = 10.dp, vertical = 9.dp),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(6.dp)
                    ) {
                        if (importing) {
                            CircularProgressIndicator(
                                modifier = Modifier.size(15.dp),
                                strokeWidth = 2.dp,
                                color = MaterialTheme.colorScheme.onPrimary
                            )
                        } else {
                            Icon(
                                Icons.Default.Add,
                                contentDescription = null,
                                tint = MaterialTheme.colorScheme.onPrimary,
                                modifier = Modifier.size(16.dp)
                            )
                        }
                        Text(
                            text = if (importing) "Importing..." else "Import PDF / EPUB",
                            style = MaterialTheme.typography.labelMedium,
                            fontWeight = FontWeight.SemiBold,
                            color = MaterialTheme.colorScheme.onPrimary,
                            maxLines = 1,
                            softWrap = false,
                            overflow = TextOverflow.Ellipsis
                        )
                    }
                }

                Surface(
                    onClick = onScannerClick,
                    shape = RoundedCornerShape(13.dp),
                    color = MaterialTheme.colorScheme.surfaceContainer,
                    border = BorderStroke(1.dp, MaterialTheme.colorScheme.primary.copy(alpha = 0.30f)),
                    modifier = Modifier
                        .weight(1f)
                        .heightIn(min = 42.dp)
                        .testTag("feature_scanner_button")
                ) {
                    Row(
                        modifier = Modifier.padding(horizontal = 10.dp, vertical = 9.dp),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(6.dp)
                    ) {
                        Icon(
                            imageVector = Icons.Default.DocumentScanner,
                            contentDescription = null,
                            tint = MaterialTheme.colorScheme.primary,
                            modifier = Modifier.size(16.dp)
                        )
                        Text(
                            text = "বই স্ক্যানার",
                            style = MaterialTheme.typography.labelMedium,
                            fontWeight = FontWeight.SemiBold,
                            color = MaterialTheme.colorScheme.onSurface,
                            maxLines = 1,
                            softWrap = false,
                            overflow = TextOverflow.Ellipsis
                        )
                    }
                }
            }

            // Row 2: Signature AI Studio Pair (AI PDF Converter + Full Book Summary Engine)
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(6.dp),
                verticalAlignment = Alignment.CenterVertically
            ) {
                Surface(
                    onClick = onBanglaPdfConverterClick,
                    shape = RoundedCornerShape(13.dp),
                    color = MaterialTheme.colorScheme.primaryContainer.copy(alpha = 0.42f),
                    border = BorderStroke(1.dp, MaterialTheme.colorScheme.primary.copy(alpha = 0.26f)),
                    modifier = Modifier
                        .weight(1f)
                        .heightIn(min = 52.dp)
                        .testTag("feature_bangla_pdf_converter_button")
                ) {
                    Column(
                        modifier = Modifier.padding(horizontal = 10.dp, vertical = 7.dp),
                        verticalArrangement = Arrangement.spacedBy(4.dp)
                    ) {
                        Row(
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(5.dp)
                        ) {
                            Icon(
                                imageVector = Icons.Default.PictureAsPdf,
                                contentDescription = null,
                                tint = MaterialTheme.colorScheme.primary,
                                modifier = Modifier.size(15.dp)
                            )
                            Text(
                                text = "AI PDF কনভার্টার",
                                style = MaterialTheme.typography.labelSmall.copy(fontWeight = FontWeight.Bold),
                                color = MaterialTheme.colorScheme.onSurface,
                                maxLines = 1,
                                softWrap = false,
                                overflow = TextOverflow.Ellipsis
                            )
                        }
                        Row(horizontalArrangement = Arrangement.spacedBy(4.dp)) {
                            Surface(
                                color = MaterialTheme.colorScheme.primary.copy(alpha = 0.15f),
                                shape = RoundedCornerShape(50)
                            ) {
                                Text(
                                    text = "২৪ ভাষা • 500p",
                                    style = MaterialTheme.typography.labelSmall.copy(fontSize = 10.sp),
                                    fontWeight = FontWeight.Bold,
                                    color = MaterialTheme.colorScheme.primary,
                                    maxLines = 1,
                                    softWrap = false,
                                    modifier = Modifier.padding(horizontal = 6.dp, vertical = 1.dp)
                                )
                            }
                        }
                    }
                }

                Surface(
                    onClick = onFullBookSummaryClick,
                    interactionSource = summaryInteractionSource,
                    shape = RoundedCornerShape(13.dp),
                    color = MaterialTheme.colorScheme.primaryContainer.copy(alpha = 0.42f),
                    border = BorderStroke(1.dp, MaterialTheme.colorScheme.primary.copy(alpha = 0.26f)),
                    modifier = Modifier
                        .weight(1f)
                        .heightIn(min = 52.dp)
                        .graphicsLayer {
                            scaleX = summaryPressScale
                            scaleY = summaryPressScale
                        }
                        .testTag("feature_full_book_summary_button")
                ) {
                    Column(
                        modifier = Modifier.padding(horizontal = 10.dp, vertical = 7.dp),
                        verticalArrangement = Arrangement.spacedBy(4.dp)
                    ) {
                        Row(
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(5.dp)
                        ) {
                            Icon(
                                imageVector = Icons.Default.AutoAwesome,
                                contentDescription = null,
                                tint = MaterialTheme.colorScheme.primary,
                                modifier = Modifier.size(15.dp)
                            )
                            Text(
                                text = "ফুল বুক সামারি ইঞ্জিন",
                                style = MaterialTheme.typography.labelSmall.copy(fontWeight = FontWeight.Bold),
                                color = MaterialTheme.colorScheme.onSurface,
                                maxLines = 1,
                                softWrap = false,
                                overflow = TextOverflow.Ellipsis
                            )
                        }
                        Row(horizontalArrangement = Arrangement.spacedBy(4.dp)) {
                            Surface(
                                color = MaterialTheme.colorScheme.primary.copy(alpha = 0.15f),
                                shape = RoundedCornerShape(50)
                            ) {
                                Text(
                                    text = "24 ভাষা",
                                    style = MaterialTheme.typography.labelSmall.copy(fontSize = 10.sp),
                                    fontWeight = FontWeight.Bold,
                                    color = MaterialTheme.colorScheme.primary,
                                    maxLines = 1,
                                    softWrap = false,
                                    modifier = Modifier.padding(horizontal = 6.dp, vertical = 1.dp)
                                )
                            }
                            Surface(
                                color = MaterialTheme.colorScheme.tertiaryContainer.copy(alpha = 0.72f),
                                shape = RoundedCornerShape(50)
                            ) {
                                Text(
                                    text = "≤15p",
                                    style = MaterialTheme.typography.labelSmall.copy(fontSize = 10.sp),
                                    fontWeight = FontWeight.Bold,
                                    color = MaterialTheme.colorScheme.tertiary,
                                    maxLines = 1,
                                    softWrap = false,
                                    modifier = Modifier.padding(horizontal = 5.dp, vertical = 1.dp)
                                )
                            }
                        }
                    }
                }
            }

            // Row 3: Cohesive 4-Shortcut Utility Strip
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(5.dp),
                verticalAlignment = Alignment.CenterVertically
            ) {
                CompactToolTile(
                    icon = Icons.Default.FolderOpen,
                    label = "Text/Web",
                    containerColor = MaterialTheme.colorScheme.surfaceContainer,
                    contentColor = MaterialTheme.colorScheme.primary,
                    borderColor = MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.65f),
                    onClick = onTextWebImportClick,
                    testTag = "feature_text_web_import_button",
                    modifier = Modifier.weight(1f)
                )
                CompactToolTile(
                    icon = Icons.Default.GraphicEq,
                    label = if (voiceMode == "human_ai") voicePersonaName else "Voice",
                    containerColor = MaterialTheme.colorScheme.surfaceContainer,
                    contentColor = MaterialTheme.colorScheme.tertiary,
                    borderColor = MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.65f),
                    onClick = onVoiceStudioClick,
                    testTag = "home_voice_studio_chip",
                    modifier = Modifier.weight(1f)
                )
                CompactToolTile(
                    icon = Icons.Default.Style,
                    label = if (dueCount > 0) "$dueCount Due" else "Cards",
                    containerColor = MaterialTheme.colorScheme.surfaceContainer,
                    contentColor = MaterialTheme.colorScheme.primary,
                    borderColor = MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.65f),
                    onClick = onFlashcardsClick,
                    testTag = "stats_due_cards_tile",
                    modifier = Modifier.weight(1f)
                )
                CompactToolTile(
                    icon = Icons.Default.Translate,
                    label = if (wordCount > 0) "$wordCount Words" else "Words",
                    containerColor = MaterialTheme.colorScheme.surfaceContainer,
                    contentColor = MaterialTheme.colorScheme.onSurfaceVariant,
                    borderColor = MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.65f),
                    onClick = onWordbookClick,
                    testTag = "home_wordbook_chip",
                    modifier = Modifier.weight(1f)
                )
            }
        }
    }
}

@Composable
private fun WordOfTheDayAndReadingPulseCard(
    wordOfTheDay: WordEntryEntity?,
    totalReadingSeconds: Int,
    activeReadingDays: Int,
    totalPagesRead: Int,
    ttsState: TtsPlaybackState,
    onSpeakWord: (String) -> Unit,
    onStopAudio: () -> Unit,
    onOpenWordbook: () -> Unit,
    onPinWidget: () -> Unit
) {
    val wotdWord = wordOfTheDay?.word?.ifBlank { "Serendipity" } ?: "Serendipity"
    val wotdMeaning = wordOfTheDay?.banglaMeaning?.ifBlank { "অপ্রত্যাশিত সৌভাগ্যজনক আবিষ্কার" }
        ?: "অপ্রত্যাশিত সৌভাগ্যজনক আবিষ্কার"
    val isPlaying = ttsState.speaking && ttsState.activeTag == "wotd_home"
    val totalMinutes = (totalReadingSeconds / 60).coerceAtLeast(0)

    Surface(
        shape = RoundedCornerShape(22.dp),
        color = MaterialTheme.colorScheme.surfaceContainerLow,
        border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.72f)),
        modifier = Modifier
            .fillMaxWidth()
            .testTag("daily_pulse_wotd_card")
    ) {
        Box(
            modifier = Modifier
                .fillMaxWidth()
                .background(
                    Brush.linearGradient(
                        listOf(
                            MaterialTheme.colorScheme.tertiaryContainer.copy(alpha = 0.22f),
                            MaterialTheme.colorScheme.surfaceContainerLow,
                            MaterialTheme.colorScheme.primaryContainer.copy(alpha = 0.16f)
                        )
                    )
                )
        ) {
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(horizontal = 12.dp, vertical = 10.dp),
                verticalArrangement = Arrangement.spacedBy(6.dp)
            ) {
                // Header Row: Word of the Day + Reading Streak Pill
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Row(
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(5.dp)
                    ) {
                        Icon(
                            imageVector = Icons.Default.AutoAwesome,
                            contentDescription = null,
                            tint = MaterialTheme.colorScheme.primary,
                            modifier = Modifier.size(14.dp)
                        )
                        Text(
                            text = "আজকের শব্দ",
                            style = MaterialTheme.typography.labelSmall.copy(letterSpacing = 0.5.sp),
                            fontWeight = FontWeight.Bold,
                            color = MaterialTheme.colorScheme.primary,
                            maxLines = 1,
                            softWrap = false
                        )
                    }

                    Surface(
                        color = MaterialTheme.colorScheme.surfaceContainerHigh,
                        shape = RoundedCornerShape(999.dp)
                    ) {
                        Row(
                            modifier = Modifier.padding(horizontal = 8.dp, vertical = 3.dp),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(4.dp)
                        ) {
                            Icon(
                                imageVector = Icons.Default.LocalFireDepartment,
                                contentDescription = null,
                                tint = Color(0xFFF59E0B),
                                modifier = Modifier.size(13.dp)
                            )
                            Text(
                                text = if (activeReadingDays > 0) {
                                    "$activeReadingDays দিন • ${totalMinutes}মি"
                                } else {
                                    "$totalPagesRead পাতা পাঠ"
                                },
                                style = MaterialTheme.typography.labelSmall,
                                fontWeight = FontWeight.SemiBold,
                                color = MaterialTheme.colorScheme.onSurface,
                                maxLines = 1,
                                softWrap = false
                            )
                        }
                    }
                }

                // Word & Bangla meaning row
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Column(
                        modifier = Modifier
                            .weight(1f)
                            .clickable(onClick = onOpenWordbook),
                        verticalArrangement = Arrangement.spacedBy(1.dp)
                    ) {
                        Text(
                            text = wotdWord,
                            style = MaterialTheme.typography.titleSmall,
                            fontWeight = FontWeight.Bold,
                            color = MaterialTheme.colorScheme.onSurface,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis
                        )
                        Text(
                            text = wotdMeaning,
                            style = BanglaCaptionStyle.copy(fontSize = 13.sp),
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis
                        )
                    }

                    Row(
                        horizontalArrangement = Arrangement.spacedBy(6.dp),
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Surface(
                            onClick = {
                                if (isPlaying) onStopAudio() else onSpeakWord("$wotdWord। $wotdMeaning")
                            },
                            shape = CircleShape,
                            color = if (isPlaying) MaterialTheme.colorScheme.primary
                            else MaterialTheme.colorScheme.primaryContainer,
                            modifier = Modifier.size(34.dp)
                        ) {
                            Box(contentAlignment = Alignment.Center) {
                                Icon(
                                    imageVector = if (isPlaying) Icons.Default.Stop else Icons.AutoMirrored.Filled.VolumeUp,
                                    contentDescription = "Listen Word of the Day",
                                    tint = if (isPlaying) MaterialTheme.colorScheme.onPrimary
                                    else MaterialTheme.colorScheme.primary,
                                    modifier = Modifier.size(16.dp)
                                )
                            }
                        }

                        Surface(
                            onClick = onPinWidget,
                            shape = RoundedCornerShape(9.dp),
                            color = MaterialTheme.colorScheme.surfaceContainerHigh,
                            border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant)
                        ) {
                            Row(
                                modifier = Modifier.padding(horizontal = 8.dp, vertical = 6.dp),
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.spacedBy(4.dp)
                            ) {
                                Icon(
                                    imageVector = Icons.Default.Widgets,
                                    contentDescription = "Add Home Widget",
                                    tint = MaterialTheme.colorScheme.primary,
                                    modifier = Modifier.size(13.dp)
                                )
                                Text(
                                    text = "উইজেট",
                                    style = MaterialTheme.typography.labelSmall,
                                    fontWeight = FontWeight.SemiBold,
                                    color = MaterialTheme.colorScheme.onSurface,
                                    maxLines = 1,
                                    softWrap = false
                                )
                            }
                        }
                    }
                }
            }
        }
    }
}

@Composable
private fun CompactToolTile(
    icon: ImageVector,
    label: String,
    containerColor: Color,
    contentColor: Color,
    borderColor: Color,
    onClick: () -> Unit,
    testTag: String,
    modifier: Modifier = Modifier,
    loading: Boolean = false,
    interactionSource: MutableInteractionSource? = null
) {
    val labelColor = if (containerColor == MaterialTheme.colorScheme.primary) {
        MaterialTheme.colorScheme.onPrimary
    } else {
        MaterialTheme.colorScheme.onSurface
    }
    Surface(
        onClick = onClick,
        interactionSource = interactionSource ?: remember { MutableInteractionSource() },
        shape = RoundedCornerShape(12.dp),
        color = containerColor,
        border = BorderStroke(1.dp, borderColor),
        modifier = modifier
            .heightIn(min = 52.dp)
            .testTag(testTag)
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 4.dp, vertical = 7.dp),
            horizontalAlignment = Alignment.CenterHorizontally,
            verticalArrangement = Arrangement.spacedBy(4.dp, Alignment.CenterVertically)
        ) {
            if (loading) {
                CircularProgressIndicator(
                    modifier = Modifier.size(17.dp),
                    strokeWidth = 2.dp,
                    color = contentColor
                )
            } else {
                Icon(
                    imageVector = icon,
                    contentDescription = label,
                    tint = contentColor,
                    modifier = Modifier.size(18.dp)
                )
            }
            Text(
                text = label,
                style = MaterialTheme.typography.labelSmall.copy(fontWeight = FontWeight.SemiBold),
                color = labelColor,
                textAlign = TextAlign.Center,
                maxLines = 1,
                softWrap = false,
                overflow = TextOverflow.Ellipsis
            )
        }
    }
}

@Composable
private fun ContinueReadingEditorialCard(
    book: BookEntity,
    onOpen: () -> Unit
) {
    val pct = (book.progressFraction * 100).toInt()
    Card(
        onClick = onOpen,
        shape = RoundedCornerShape(20.dp),
        border = BorderStroke(1.dp, MaterialTheme.colorScheme.primary.copy(alpha = 0.28f)),
        colors = CardDefaults.cardColors(
            containerColor = MaterialTheme.colorScheme.surfaceContainerLow
        ),
        elevation = CardDefaults.cardElevation(defaultElevation = 2.dp),
        modifier = Modifier
            .fillMaxWidth()
            .testTag("continue_reading_card")
    ) {
        Box(
            modifier = Modifier
                .fillMaxWidth()
                .background(
                    Brush.linearGradient(
                        listOf(
                            MaterialTheme.colorScheme.primaryContainer.copy(alpha = 0.24f),
                            MaterialTheme.colorScheme.surfaceContainerLow
                        )
                    )
                )
        ) {
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(12.dp),
                horizontalArrangement = Arrangement.spacedBy(12.dp),
                verticalAlignment = Alignment.CenterVertically
            ) {
                // Realistic miniature editorial book cover tile (real Page-1 PDF cover with monogram fallback)
                MiniatureBookCover(
                    title = book.title,
                    colorIndex = 0,
                    widthDp = 62,
                    heightDp = 90,
                    coverThumbnailPath = book.coverThumbnailPath,
                    formatLabel = if (book.isEpub) "EPUB" else "PDF"
                )

                Column(
                    modifier = Modifier.weight(1f),
                    verticalArrangement = Arrangement.spacedBy(6.dp)
                ) {
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Row(
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(6.dp)
                        ) {
                            Text(
                                text = "CONTINUE READING",
                                style = MaterialTheme.typography.labelSmall.copy(letterSpacing = 1.1.sp),
                                fontWeight = FontWeight.Bold,
                                color = MaterialTheme.colorScheme.primary
                            )
                            if (book.isEpub) {
                                Surface(
                                    color = MaterialTheme.colorScheme.tertiaryContainer,
                                    shape = RoundedCornerShape(6.dp)
                                ) {
                                    Text(
                                        text = "EPUB",
                                        style = MaterialTheme.typography.labelSmall.copy(fontSize = 9.sp),
                                        fontWeight = FontWeight.Bold,
                                        color = MaterialTheme.colorScheme.onTertiaryContainer,
                                        modifier = Modifier.padding(horizontal = 5.dp, vertical = 1.dp)
                                    )
                                }
                            }
                        }
                        Row(
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(4.dp)
                        ) {
                            if (book.isFavorite) {
                                Icon(
                                    Icons.Default.Star,
                                    contentDescription = "Favorite book",
                                    tint = Color(0xFFF59E0B),
                                    modifier = Modifier.size(15.dp)
                                )
                            }
                            Text(
                                text = "$pct%",
                                style = MaterialTheme.typography.labelMedium,
                                fontWeight = FontWeight.Bold,
                                color = MaterialTheme.colorScheme.primary
                            )
                        }
                    }

                    Text(
                        text = book.title,
                        style = MaterialTheme.typography.titleLarge,
                        fontWeight = FontWeight.SemiBold,
                        color = MaterialTheme.colorScheme.onSurface,
                        maxLines = 2,
                        overflow = TextOverflow.Ellipsis
                    )

                    Row(
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(6.dp)
                    ) {
                        Text(
                            text = book.author.ifBlank { if (book.isEpub) "EPUB Book" else "PDF Book" },
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis,
                            modifier = Modifier.weight(1f, fill = false)
                        )
                        if (book.shelfName.isNotBlank()) {
                            Surface(
                                color = MaterialTheme.colorScheme.secondaryContainer,
                                shape = RoundedCornerShape(6.dp)
                            ) {
                                Text(
                                    text = book.shelfName,
                                    style = MaterialTheme.typography.labelSmall,
                                    color = MaterialTheme.colorScheme.onSecondaryContainer,
                                    modifier = Modifier.padding(horizontal = 6.dp, vertical = 1.dp)
                                )
                            }
                        }
                    }

                LinearProgressIndicator(
                    progress = { book.progressFraction.coerceIn(0.02f, 1f) },
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(top = 2.dp)
                        .height(5.dp),
                    strokeCap = StrokeCap.Round,
                    color = MaterialTheme.colorScheme.primary,
                    trackColor = MaterialTheme.colorScheme.surfaceContainerHigh,
                    gapSize = 0.dp,
                    drawStopIndicator = {}
                )

                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(top = 4.dp),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Text(
                        text = "Page ${book.currentPage + 1} of ${book.totalPages}",
                        style = MaterialTheme.typography.labelMedium,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )

                    Button(
                        onClick = onOpen,
                        shape = RoundedCornerShape(999.dp),
                        contentPadding = PaddingValues(horizontal = 16.dp, vertical = 6.dp),
                        colors = ButtonDefaults.buttonColors(
                            containerColor = MaterialTheme.colorScheme.primary,
                            contentColor = MaterialTheme.colorScheme.onPrimary
                        ),
                        modifier = Modifier
                            .height(36.dp)
                            .testTag("resume_reading_button")
                    ) {
                        Icon(
                            Icons.Default.PlayArrow,
                            contentDescription = null,
                            modifier = Modifier.size(16.dp)
                        )
                        Spacer(Modifier.width(4.dp))
                        Text(
                            text = "Resume",
                            style = MaterialTheme.typography.labelMedium,
                            fontWeight = FontWeight.SemiBold
                        )
                    }
                }
            }
            }
        }
    }
}

@Composable
internal fun MiniatureBookCover(
    title: String,
    colorIndex: Int,
    widthDp: Int,
    heightDp: Int,
    coverThumbnailPath: String = "",
    formatLabel: String = "PDF"
) {
    val cachedInitial = remember(coverThumbnailPath) {
        if (coverThumbnailPath.isNotBlank()) CoverBitmapCache.get(coverThumbnailPath) else null
    }
    val coverBitmap by produceState<ImageBitmap?>(initialValue = cachedInitial, coverThumbnailPath) {
        if (coverThumbnailPath.isBlank()) {
            value = null
            return@produceState
        }
        val cached = CoverBitmapCache.get(coverThumbnailPath)
        if (cached != null) {
            value = cached
            return@produceState
        }
        val loaded = withContext(Dispatchers.IO) {
            runCatching {
                decodeDownsampledCoverBitmap(coverThumbnailPath, maxDimensionPx = 420)
            }.getOrNull()
        }
        if (loaded != null) {
            CoverBitmapCache.put(coverThumbnailPath, loaded)
        }
        value = loaded
    }

    val gradient = BookCoverPalettes[colorIndex % BookCoverPalettes.size]
    val accent = when (colorIndex % 4) {
        0 -> Color(0xFF34D399)
        1 -> Color(0xFF60A5FA)
        2 -> Color(0xFFA78BFA)
        else -> Color(0xFFF0B95B)
    }

    Box(
        modifier = Modifier
            .width(widthDp.dp)
            .height(heightDp.dp)
            .clip(RoundedCornerShape(11.dp))
            .background(Brush.linearGradient(gradient))
    ) {
        val bitmapToDraw = coverBitmap
        if (bitmapToDraw != null) {
            Image(
                bitmap = bitmapToDraw,
                contentDescription = "$title cover thumbnail",
                contentScale = ContentScale.Crop,
                modifier = Modifier
                    .fillMaxSize()
                    .testTag("book_cover_thumbnail_image")
            )
            // Subtle book-spine crease on left edge for depth
            Box(
                modifier = Modifier
                    .fillMaxHeight()
                    .width(4.dp)
                    .background(accent.copy(alpha = 0.72f))
            )
        } else {
            // Graceful monogram fallback for corrupt/empty/cloud-only PDFs
            Box(
                modifier = Modifier
                    .fillMaxHeight()
                    .width(5.dp)
                    .background(accent.copy(alpha = 0.55f))
            )
            Box(
                modifier = Modifier
                    .fillMaxSize()
                    .padding(start = 10.dp, end = 6.dp, top = 8.dp, bottom = 8.dp)
                    .testTag("book_cover_monogram_fallback")
            ) {
                Text(
                    text = title.take(1).uppercase(),
                    style = (if (widthDp >= 64) MaterialTheme.typography.headlineMedium else MaterialTheme.typography.titleLarge).copy(
                        fontFamily = SoraFontFamily,
                        letterSpacing = (-0.5).sp
                    ),
                    fontWeight = FontWeight.Bold,
                    color = Color.White.copy(alpha = 0.94f),
                    modifier = Modifier.align(Alignment.Center)
                )
                Text(
                    text = formatLabel,
                    style = MaterialTheme.typography.labelSmall.copy(fontSize = 8.sp, letterSpacing = 0.8.sp),
                    fontWeight = FontWeight.Bold,
                    color = accent.copy(alpha = 0.9f),
                    modifier = Modifier.align(Alignment.BottomEnd)
                )
            }
        }
    }
}

@Composable
private fun BookshelfFilterPill(
    label: String,
    selected: Boolean,
    onClick: () -> Unit,
    testTag: String = ""
) {
    Surface(
        onClick = onClick,
        shape = RoundedCornerShape(999.dp),
        color = if (selected) MaterialTheme.colorScheme.primaryContainer
        else MaterialTheme.colorScheme.surfaceContainerLow,
        border = BorderStroke(
            width = 1.dp,
            color = if (selected) MaterialTheme.colorScheme.primary.copy(alpha = 0.5f)
            else MaterialTheme.colorScheme.outlineVariant
        ),
        modifier = if (testTag.isNotBlank()) Modifier.testTag(testTag) else Modifier
    ) {
        Text(
            text = label,
            style = MaterialTheme.typography.labelMedium,
            fontWeight = if (selected) FontWeight.SemiBold else FontWeight.Medium,
            color = if (selected) MaterialTheme.colorScheme.primary
            else MaterialTheme.colorScheme.onSurfaceVariant,
            modifier = Modifier.padding(horizontal = 12.dp, vertical = 6.dp)
        )
    }
}

@Composable
private fun BookListCard(
    book: BookEntity,
    colorIndex: Int,
    onClick: () -> Unit,
    onToggleFavorite: () -> Unit,
    onAssignShelfClick: () -> Unit,
    onDeleteClick: () -> Unit
) {
    Card(
        onClick = onClick,
        shape = RoundedCornerShape(20.dp),
        border = BorderStroke(
            width = 1.dp,
            color = if (book.isFavorite) Color(0xFFF59E0B).copy(alpha = 0.45f)
            else MaterialTheme.colorScheme.outlineVariant
        ),
        colors = CardDefaults.cardColors(
            containerColor = MaterialTheme.colorScheme.surfaceContainerLow
        ),
        elevation = CardDefaults.cardElevation(defaultElevation = 0.dp),
        modifier = Modifier
            .fillMaxWidth()
            .testTag("book_card_${book.id}")
    ) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(start = 14.dp, end = 6.dp, top = 12.dp, bottom = 12.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(12.dp)
        ) {
            MiniatureBookCover(
                title = book.title,
                colorIndex = colorIndex,
                widthDp = 46,
                heightDp = 64,
                coverThumbnailPath = book.coverThumbnailPath,
                formatLabel = if (book.isEpub) "EPUB" else "PDF"
            )

            Column(
                modifier = Modifier.weight(1f),
                verticalArrangement = Arrangement.spacedBy(5.dp)
            ) {
                Row(
                    verticalAlignment = Alignment.Top,
                    horizontalArrangement = Arrangement.spacedBy(6.dp)
                ) {
                    Text(
                        text = book.title,
                        style = MaterialTheme.typography.titleMedium,
                        fontWeight = FontWeight.SemiBold,
                        color = MaterialTheme.colorScheme.onSurface,
                        maxLines = 2,
                        overflow = TextOverflow.Ellipsis,
                        modifier = Modifier.weight(1f, fill = false)
                    )
                    if (book.isFavorite) {
                        Icon(
                            imageVector = Icons.Default.Star,
                            contentDescription = "Favorite book",
                            tint = Color(0xFFF59E0B),
                            modifier = Modifier
                                .padding(top = 2.dp)
                                .size(15.dp)
                        )
                    }
                    if (book.isEpub) {
                        Surface(
                            color = MaterialTheme.colorScheme.tertiaryContainer,
                            shape = RoundedCornerShape(5.dp),
                            modifier = Modifier.padding(top = 2.dp)
                        ) {
                            Text(
                                text = "EPUB",
                                style = MaterialTheme.typography.labelSmall.copy(fontSize = 9.sp),
                                fontWeight = FontWeight.Bold,
                                color = MaterialTheme.colorScheme.onTertiaryContainer,
                                modifier = Modifier.padding(horizontal = 5.dp, vertical = 1.dp)
                            )
                        }
                    }
                }

                Row(
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Text(
                        text = "Page ${book.currentPage + 1}/${book.totalPages}",
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.primary
                    )
                    if (book.isCompleted) {
                        Text(
                            text = "✓ শেষ",
                            style = MaterialTheme.typography.labelSmall,
                            fontWeight = FontWeight.SemiBold,
                            color = MaterialTheme.colorScheme.tertiary
                        )
                    }
                    if (book.shelfName.isNotBlank()) {
                        Surface(
                            color = MaterialTheme.colorScheme.secondaryContainer,
                            shape = RoundedCornerShape(6.dp)
                        ) {
                            Text(
                                text = book.shelfName,
                                style = MaterialTheme.typography.labelSmall,
                                color = MaterialTheme.colorScheme.onSecondaryContainer,
                                modifier = Modifier.padding(horizontal = 6.dp, vertical = 1.dp)
                            )
                        }
                    }
                    val bookmarkCount = book.bookmarkedPageList().size
                    if (bookmarkCount > 0) {
                        Row(
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(2.dp)
                        ) {
                            Icon(
                                Icons.Default.Bookmark,
                                contentDescription = null,
                                tint = MaterialTheme.colorScheme.tertiary,
                                modifier = Modifier.size(13.dp)
                            )
                            Text(
                                text = "$bookmarkCount",
                                style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.tertiary
                            )
                        }
                    }
                    if (!book.hasLocalBookFile) {
                        Text(
                            text = "• Cloud",
                            style = MaterialTheme.typography.labelSmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                    }
                }

                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                    modifier = Modifier.fillMaxWidth()
                ) {
                    LinearProgressIndicator(
                        progress = { book.progressFraction.coerceIn(0.01f, 1f) },
                        modifier = Modifier
                            .weight(1f)
                            .height(4.dp),
                        strokeCap = StrokeCap.Round,
                        color = MaterialTheme.colorScheme.primary,
                        trackColor = MaterialTheme.colorScheme.surfaceContainerHigh,
                        gapSize = 0.dp,
                        drawStopIndicator = {}
                    )
                    Text(
                        text = "${(book.progressFraction * 100).toInt()}%",
                        style = MaterialTheme.typography.labelSmall,
                        fontWeight = FontWeight.SemiBold,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                }
            }

            var showBookMenu by remember(book.id) { mutableStateOf(false) }
            Box {
                IconButton(
                    onClick = { showBookMenu = true },
                    modifier = Modifier.testTag("book_more_menu_${book.id}")
                ) {
                    Icon(
                        imageVector = Icons.Default.MoreVert,
                        contentDescription = "Book actions",
                        tint = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                }
                DropdownMenu(
                    expanded = showBookMenu,
                    onDismissRequest = { showBookMenu = false }
                ) {
                    DropdownMenuItem(
                        text = {
                            Text(if (book.isFavorite) "প্রিয় থেকে সরান" else "প্রিয়তে যোগ করুন")
                        },
                        leadingIcon = {
                            Icon(
                                imageVector = if (book.isFavorite) Icons.Default.Star else Icons.Default.StarBorder,
                                contentDescription = null,
                                tint = if (book.isFavorite) Color(0xFFF59E0B) else MaterialTheme.colorScheme.onSurfaceVariant
                            )
                        },
                        onClick = {
                            showBookMenu = false
                            onToggleFavorite()
                        },
                        modifier = Modifier.testTag("book_fav_${book.id}")
                    )
                    DropdownMenuItem(
                        text = {
                            Text(if (book.shelfName.isNotBlank()) "ফোল্ডার বদলান (${book.shelfName})" else "ফোল্ডারে রাখুন")
                        },
                        leadingIcon = {
                            Icon(
                                imageVector = Icons.Default.FolderOpen,
                                contentDescription = null,
                                tint = if (book.shelfName.isNotBlank()) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.onSurfaceVariant
                            )
                        },
                        onClick = {
                            showBookMenu = false
                            onAssignShelfClick()
                        },
                        modifier = Modifier.testTag("book_shelf_${book.id}")
                    )
                    HorizontalDivider()
                    DropdownMenuItem(
                        text = {
                            Text(
                                text = "বই মুছে ফেলুন",
                                color = MaterialTheme.colorScheme.error
                            )
                        },
                        leadingIcon = {
                            Icon(
                                imageVector = Icons.Default.DeleteOutline,
                                contentDescription = stringResource(R.string.cd_delete_item),
                                tint = MaterialTheme.colorScheme.error
                            )
                        },
                        onClick = {
                            showBookMenu = false
                            onDeleteClick()
                        },
                        modifier = Modifier.testTag("delete_book_${book.id}")
                    )
                }
            }
        }
    }
}

@Composable
private fun BookGridCard(
    book: BookEntity,
    colorIndex: Int,
    onClick: () -> Unit,
    onToggleFavorite: () -> Unit,
    onAssignShelfClick: () -> Unit,
    onDeleteClick: () -> Unit,
    modifier: Modifier = Modifier
) {
    val pct = (book.progressFraction * 100).toInt()
    var showBookMenu by remember(book.id) { mutableStateOf(false) }
    Card(
        onClick = onClick,
        shape = RoundedCornerShape(18.dp),
        border = BorderStroke(
            width = 1.dp,
            color = if (book.isFavorite) Color(0xFFF59E0B).copy(alpha = 0.45f)
            else MaterialTheme.colorScheme.outlineVariant
        ),
        colors = CardDefaults.cardColors(
            containerColor = MaterialTheme.colorScheme.surfaceContainerLow
        ),
        elevation = CardDefaults.cardElevation(defaultElevation = 0.dp),
        modifier = modifier.testTag("book_card_${book.id}")
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .padding(11.dp),
            verticalArrangement = Arrangement.spacedBy(8.dp)
        ) {
            Box(modifier = Modifier.fillMaxWidth()) {
                Box(modifier = Modifier.align(Alignment.Center)) {
                    MiniatureBookCover(
                        title = book.title,
                        colorIndex = colorIndex,
                        widthDp = 86,
                        heightDp = 122,
                        coverThumbnailPath = book.coverThumbnailPath,
                        formatLabel = if (book.isEpub) "EPUB" else "PDF"
                    )
                }
                Box(modifier = Modifier.align(Alignment.TopEnd)) {
                    IconButton(
                        onClick = { showBookMenu = true },
                        modifier = Modifier
                            .size(28.dp)
                            .testTag("book_more_menu_${book.id}")
                    ) {
                        Icon(
                            imageVector = Icons.Default.MoreVert,
                            contentDescription = "Book actions",
                            tint = MaterialTheme.colorScheme.onSurfaceVariant,
                            modifier = Modifier.size(16.dp)
                        )
                    }
                    DropdownMenu(
                        expanded = showBookMenu,
                        onDismissRequest = { showBookMenu = false }
                    ) {
                        DropdownMenuItem(
                            text = { Text(if (book.isFavorite) "প্রিয় থেকে সরান" else "প্রিয়তে যোগ করুন") },
                            leadingIcon = {
                                Icon(
                                    imageVector = if (book.isFavorite) Icons.Default.Star else Icons.Default.StarBorder,
                                    contentDescription = null,
                                    tint = if (book.isFavorite) Color(0xFFF59E0B) else MaterialTheme.colorScheme.onSurfaceVariant
                                )
                            },
                            onClick = {
                                showBookMenu = false
                                onToggleFavorite()
                            }
                        )
                        DropdownMenuItem(
                            text = { Text(if (book.shelfName.isNotBlank()) "ফোল্ডার বদলান (${book.shelfName})" else "ফোল্ডারে রাখুন") },
                            leadingIcon = { Icon(Icons.Default.FolderOpen, contentDescription = null) },
                            onClick = {
                                showBookMenu = false
                                onAssignShelfClick()
                            }
                        )
                        HorizontalDivider()
                        DropdownMenuItem(
                            text = { Text("বই মুছে ফেলুন", color = MaterialTheme.colorScheme.error) },
                            leadingIcon = {
                                Icon(
                                    Icons.Default.DeleteOutline,
                                    contentDescription = stringResource(R.string.cd_delete_item),
                                    tint = MaterialTheme.colorScheme.error
                                )
                            },
                            onClick = {
                                showBookMenu = false
                                onDeleteClick()
                            }
                        )
                    }
                }
            }

            Text(
                text = book.title,
                style = MaterialTheme.typography.titleSmall,
                fontWeight = FontWeight.SemiBold,
                color = MaterialTheme.colorScheme.onSurface,
                maxLines = 2,
                overflow = TextOverflow.Ellipsis
            )

            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                Text(
                    text = "p.${book.currentPage + 1}/${book.totalPages}",
                    style = MaterialTheme.typography.labelSmall,
                    color = MaterialTheme.colorScheme.primary
                )
                Text(
                    text = "$pct%",
                    style = MaterialTheme.typography.labelSmall,
                    fontWeight = FontWeight.Bold,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
            }

            LinearProgressIndicator(
                progress = { book.progressFraction.coerceIn(0.01f, 1f) },
                modifier = Modifier
                    .fillMaxWidth()
                    .height(3.5.dp),
                strokeCap = StrokeCap.Round,
                color = MaterialTheme.colorScheme.primary,
                trackColor = MaterialTheme.colorScheme.surfaceContainerHigh,
                gapSize = 0.dp,
                drawStopIndicator = {}
            )
        }
    }
}

@Composable
private fun ShelfAssignmentDialog(
    book: BookEntity,
    existingShelves: List<String>,
    onSaveShelf: (String) -> Unit,
    onDismiss: () -> Unit
) {
    val presetShelves = remember(existingShelves) {
        (listOf("উপন্যাস", "নন-ফিকশন", "ইসলামিক", "পড়াশোনা", "গল্প") + existingShelves).distinct()
    }
    var shelfInput by remember(book.id) { mutableStateOf(book.shelfName) }

    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text("শেলফ / কালেকশন বেছে নিন") },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                Text(
                    text = "\"${book.title}\" কোন শেলফে রাখবেন?",
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    maxLines = 2,
                    overflow = TextOverflow.Ellipsis
                )
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .horizontalScroll(rememberScrollState()),
                    horizontalArrangement = Arrangement.spacedBy(6.dp)
                ) {
                    presetShelves.forEach { preset ->
                        FilterChip(
                            selected = shelfInput.equals(preset, ignoreCase = true),
                            onClick = { shelfInput = preset },
                            label = { Text(preset) }
                        )
                    }
                }
                OutlinedTextField(
                    value = shelfInput,
                    onValueChange = { shelfInput = it.take(24) },
                    label = { Text("কাস্টম শেলফের নাম") },
                    placeholder = { Text("যেমন: প্রিয় উপন্যাস") },
                    singleLine = true,
                    modifier = Modifier
                        .fillMaxWidth()
                        .testTag("shelf_name_input")
                )
            }
        },
        confirmButton = {
            Button(
                onClick = { onSaveShelf(shelfInput.trim()) },
                modifier = Modifier.testTag("shelf_save_button")
            ) {
                Text("সেভ করুন")
            }
        },
        dismissButton = {
            Row(horizontalArrangement = Arrangement.spacedBy(4.dp)) {
                if (book.shelfName.isNotBlank()) {
                    TextButton(onClick = { onSaveShelf("") }) {
                        Text("সরান", color = MaterialTheme.colorScheme.error)
                    }
                }
                TextButton(onClick = onDismiss) {
                    Text("বাতিল")
                }
            }
        }
    )
}

@Composable
private fun EmptyBookshelfCard(
    hasSearchQuery: Boolean,
    onTranslateQuery: () -> Unit,
    onImportClick: () -> Unit
) {
    Surface(
        shape = RoundedCornerShape(22.dp),
        border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant),
        color = MaterialTheme.colorScheme.surfaceContainerLow,
        modifier = Modifier.fillMaxWidth()
    ) {
        Column(
            modifier = Modifier.padding(28.dp),
            horizontalAlignment = Alignment.CenterHorizontally,
            verticalArrangement = Arrangement.spacedBy(10.dp)
        ) {
            Box(
                modifier = Modifier
                    .size(52.dp)
                    .clip(CircleShape)
                    .background(MaterialTheme.colorScheme.primaryContainer),
                contentAlignment = Alignment.Center
            ) {
                Icon(
                    imageVector = if (hasSearchQuery) Icons.Default.Translate else Icons.AutoMirrored.Filled.MenuBook,
                    contentDescription = null,
                    tint = MaterialTheme.colorScheme.primary,
                    modifier = Modifier.size(26.dp)
                )
            }
            Text(
                text = if (hasSearchQuery) "No Matching Books" else "Your Bookshelf is Ready",
                style = MaterialTheme.typography.titleLarge,
                fontWeight = FontWeight.SemiBold
            )
            Text(
                text = if (hasSearchQuery) {
                    "Tap Translate above to get an instant literary Bangla translation with human Bengali voice."
                } else {
                    "Import any PDF book to read offline with literary Bangla translation, human Bengali narration, and flashcards."
                },
                style = MaterialTheme.typography.bodyMedium,
                color = MaterialTheme.colorScheme.onSurfaceVariant
            )
            Button(
                onClick = if (hasSearchQuery) onTranslateQuery else onImportClick,
                shape = RoundedCornerShape(999.dp),
                modifier = Modifier.testTag("empty_import_pdf_chip")
            ) {
                Icon(
                    if (hasSearchQuery) Icons.Default.AutoAwesome else Icons.Default.Add,
                    contentDescription = null,
                    modifier = Modifier.size(18.dp)
                )
                Spacer(Modifier.width(6.dp))
                Text(if (hasSearchQuery) "Translate to Bangla" else stringResource(R.string.import_pdf))
            }
        }
    }
}
