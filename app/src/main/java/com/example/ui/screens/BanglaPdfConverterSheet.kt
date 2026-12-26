package com.example.ui.screens

import android.Manifest
import android.content.pm.PackageManager
import android.os.Build
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.MenuBook
import androidx.compose.material.icons.filled.AutoAwesome
import androidx.compose.material.icons.filled.Bolt
import androidx.compose.material.icons.filled.CheckCircle
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.filled.FileDownload
import androidx.compose.material.icons.filled.FolderOpen
import androidx.compose.material.icons.filled.OfflineBolt
import androidx.compose.material.icons.filled.Pause
import androidx.compose.material.icons.filled.PictureAsPdf
import androidx.compose.material.icons.filled.PlayArrow
import androidx.compose.material.icons.filled.Refresh
import androidx.compose.material.icons.filled.Share
import androidx.compose.material3.Button
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FilledTonalButton
import androidx.compose.material3.FilterChip
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.RadioButton
import androidx.compose.material3.Surface
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.minimumInteractiveComponentSize
import androidx.compose.material3.rememberModalBottomSheetState
import java.util.Locale
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.core.content.ContextCompat
import com.example.data.language.LanguageRegistry
import com.example.data.local.BookEntity
import com.example.data.pdf.BanglaConversionPhase
import com.example.data.pdf.BanglaConvertEngine
import com.example.data.pdf.BanglaPdfConversionConfig
import com.example.data.pdf.BanglaPdfConversionEngine
import com.example.data.pdf.BanglaPdfConversionState
import com.example.data.pdf.BanglaPdfLayoutMode
import com.example.ui.components.ConverterLanguagePairCard
import com.example.ui.components.ConverterLanguagePickerDialog
import com.example.ui.theme.BanglaCaptionStyle
import com.example.ui.theme.MasteryAmber
import com.example.ui.theme.MasteryEmerald
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch

@OptIn(ExperimentalMaterial3Api::class, ExperimentalLayoutApi::class)
@Composable
fun BanglaPdfConverterSheet(
    converter: BanglaPdfConversionEngine,
    conversionState: BanglaPdfConversionState,
    availableBooks: List<BookEntity>,
    initialBook: BookEntity? = null,
    offlinePackReady: Boolean = false,
    preferredTone: String = "literary",
    importingNewPdf: Boolean = false,
    onPickNewPdfClick: (() -> Unit)? = null,
    onOpenConvertedBook: (String) -> Unit = {},
    onNotice: (String) -> Unit = {},
    onDismiss: () -> Unit
) {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    val sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true)
    val scrollState = rememberScrollState()
    val byokStore = remember(context) {
        com.example.viewmodel.AppContainer.getInstance(context).byokProviderStore
    }
    val byokConfig by byokStore.config.collectAsStateWithLifecycle()
    var showByokQuickDialog by remember { mutableStateOf(false) }

    var selectedBookId by remember {
        mutableStateOf(
            initialBook?.id
                ?: conversionState.bookId.takeIf { it.isNotBlank() }
                ?: availableBooks.firstOrNull()?.id.orEmpty()
        )
    }

    // Snap selection whenever user imports a new PDF or opens the sheet for a specific book
    LaunchedEffect(initialBook?.id, availableBooks.size) {
        val explicitId = initialBook?.id
        if (!explicitId.isNullOrBlank()) {
            selectedBookId = explicitId
        } else if (selectedBookId.isBlank() || availableBooks.none { it.id == selectedBookId }) {
            selectedBookId = availableBooks.firstOrNull()?.id.orEmpty()
        }
    }

    val selectedBook = remember(selectedBookId, availableBooks, initialBook) {
        availableBooks.firstOrNull { it.id == selectedBookId }
            ?: initialBook?.takeIf { it.id == selectedBookId }
            ?: availableBooks.firstOrNull()
    }

    val totalBookPages = (selectedBook?.totalPages ?: 1).coerceAtLeast(1)
    var startPageText by remember(selectedBook?.id) { mutableStateOf("1") }
    var endPageText by remember(selectedBook?.id, totalBookPages) {
        mutableStateOf(minOf(totalBookPages, BanglaPdfConversionEngine.MAX_PAGES_PER_JOB).toString())
    }

    val parsedRange = remember(startPageText, endPageText, totalBookPages) {
        val rawStart = startPageText.toIntOrNull() ?: 1
        val rawEnd = endPageText.toIntOrNull()
            ?: minOf(totalBookPages, BanglaPdfConversionEngine.MAX_PAGES_PER_JOB)
        BanglaPdfConversionEngine.clampPageRange(rawStart, rawEnd, totalBookPages)
    }
    val selectedPageCount = (parsedRange.second - parsedRange.first + 1).coerceAtLeast(1)

    var selectedLayout by remember { mutableStateOf(BanglaPdfLayoutMode.CLEAN_BANGLA) }
    // Default language pair is strictly English (en) -> Bangla (bn); users can pick any of the 24 languages.
    var selectedSourceLang by remember { mutableStateOf("en") }
    var selectedTargetLang by remember { mutableStateOf("bn") }
    var languagePickerMode by remember { mutableStateOf<String?>(null) } // "source" | "target" | null
    // Default to SMART_HYBRID so page 1 begins translating with Gemini 4 Book-Grade AI IMMEDIATELY
    // (no 30MB upfront wait!), and NEVER reset user's engine choice when page range changes.
    var selectedEngine by remember { mutableStateOf(BanglaConvertEngine.SMART_HYBRID) }
    var selectedTone by remember(preferredTone) {
        mutableStateOf(preferredTone.ifBlank { "literary" })
    }
    var autoFallbackOffline by remember { mutableStateOf(true) }
    var autoAddToLibrary by remember { mutableStateOf(true) }
    var cachedInRangeCount by remember { mutableStateOf(0) }
    var activeGlossaryCount by remember { mutableStateOf(0) }
    var savingToDownloads by remember { mutableStateOf(false) }

    val pairSupportsOffline = remember(selectedSourceLang, selectedTargetLang) {
        BanglaPdfConversionEngine.isOfflineSupportedForPair(selectedSourceLang, selectedTargetLang)
    }
    var pairOfflinePackReady by remember(selectedSourceLang, selectedTargetLang, offlinePackReady) {
        mutableStateOf(
            if (selectedSourceLang == "en" && selectedTargetLang == "bn") offlinePackReady else false
        )
    }

    LaunchedEffect(selectedSourceLang, selectedTargetLang, offlinePackReady) {
        if (!pairSupportsOffline) {
            pairOfflinePackReady = false
            if (selectedEngine == BanglaConvertEngine.OFFLINE_FAST) {
                selectedEngine = BanglaConvertEngine.SMART_HYBRID
            }
        } else {
            pairOfflinePackReady = converter.isPairReadyOffline(selectedSourceLang, selectedTargetLang)
        }
    }

    val sourceShortName = remember(selectedSourceLang) {
        if (selectedSourceLang == LanguageRegistry.AUTO) {
            "Auto"
        } else if (LanguageRegistry.canonicalize(selectedSourceLang) == "bn") {
            "বাংলা"
        } else {
            LanguageRegistry.displayName(selectedSourceLang, includeNative = false)
        }
    }
    val targetShortName = remember(selectedTargetLang) {
        if (LanguageRegistry.canonicalize(selectedTargetLang) == "bn") {
            "বাংলা"
        } else {
            LanguageRegistry.displayName(selectedTargetLang, includeNative = false)
        }
    }
    val targetPdfBadge = remember(selectedTargetLang) {
        BanglaPdfConversionEngine.targetLanguagePdfBadge(selectedTargetLang)
    }
    val sourcePillCode = remember(selectedSourceLang) {
        LanguageRegistry.compactCode(selectedSourceLang)
    }
    val targetPillCode = remember(selectedTargetLang) {
        LanguageRegistry.compactCode(selectedTargetLang)
    }

    LaunchedEffect(
        selectedBook?.id,
        parsedRange.first,
        parsedRange.second,
        selectedEngine,
        selectedTone,
        selectedTargetLang,
        conversionState.phase
    ) {
        val book = selectedBook
        if (book != null) {
            cachedInRangeCount = converter.countCachedBanglaPagesInRange(
                bookId = book.id,
                startPageOneBased = parsedRange.first,
                endPageOneBased = parsedRange.second,
                requireBookGradeAi = selectedEngine == BanglaConvertEngine.GEMINI_LITERARY,
                targetLanguage = selectedTargetLang,
                tone = selectedTone
            )
            activeGlossaryCount = converter.countBookGlossaryTerms(book.id, targetLanguage = selectedTargetLang)
        } else {
            cachedInRangeCount = 0
            activeGlossaryCount = 0
        }
    }

    // Automatically scroll to the live progress dashboard whenever conversion starts or finishes
    LaunchedEffect(conversionState.phase) {
        if (conversionState.phase != BanglaConversionPhase.IDLE) {
            scrollState.animateScrollTo(0)
        }
    }

    val launchConversionNow: (BanglaConvertEngine) -> Unit = { engineToUse ->
        val book = selectedBook
        if (book != null) {
            converter.startConversion(
                BanglaPdfConversionConfig(
                    book = book,
                    startPageOneBased = parsedRange.first,
                    endPageOneBased = parsedRange.second,
                    engine = engineToUse,
                    layoutMode = selectedLayout,
                    tone = selectedTone.ifBlank { "literary" },
                    sourceLanguage = selectedSourceLang,
                    targetLanguage = selectedTargetLang,
                    autoFallbackToOfflineOnQuota = autoFallbackOffline && pairSupportsOffline,
                    autoAddToLibrary = autoAddToLibrary
                )
            )
        }
    }

    val notificationPermissionLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.RequestPermission()
    ) { /* non-blocking: conversion already started */ }

    fun triggerStartConversion() {
        if (selectedBook == null) {
            if (onPickNewPdfClick != null) {
                onPickNewPdfClick()
            } else {
                onNotice("প্রথমে একটি PDF বা EPUB বই বাছাই করুন।")
            }
            return
        }
        // Start conversion IMMEDIATELY so progress shows on the very first tap without waiting on dialogs
        launchConversionNow(selectedEngine)
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
            val granted = ContextCompat.checkSelfPermission(
                context,
                Manifest.permission.POST_NOTIFICATIONS
            ) == PackageManager.PERMISSION_GRANTED
            if (!granted) {
                runCatching { notificationPermissionLauncher.launch(Manifest.permission.POST_NOTIFICATIONS) }
            }
        }
    }

    val showConfigForm = !conversionState.isActive && conversionState.phase != BanglaConversionPhase.COMPLETED

    ModalBottomSheet(
        onDismissRequest = onDismiss,
        sheetState = sheetState,
        containerColor = MaterialTheme.colorScheme.surface,
        modifier = Modifier.testTag("bangla_pdf_converter_sheet")
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .fillMaxHeight(0.90f)
                .navigationBarsPadding()
        ) {
            // Fixed Top Header
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(horizontal = 20.dp)
                    .padding(bottom = 10.dp),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.SpaceBetween
            ) {
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(10.dp),
                    modifier = Modifier.weight(1f)
                ) {
                    Surface(
                        color = MaterialTheme.colorScheme.primaryContainer,
                        shape = RoundedCornerShape(12.dp)
                    ) {
                        Icon(
                            imageVector = Icons.Default.PictureAsPdf,
                            contentDescription = null,
                            tint = MaterialTheme.colorScheme.primary,
                            modifier = Modifier
                                .padding(10.dp)
                                .size(22.dp)
                        )
                    }
                    Column(
                        modifier = Modifier.weight(1f),
                        verticalArrangement = Arrangement.spacedBy(3.dp)
                    ) {
                        Text(
                            text = "AI PDF Converter",
                            style = MaterialTheme.typography.titleMedium.copy(fontWeight = FontWeight.Bold),
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis
                        )
                        Row(
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(6.dp)
                        ) {
                            Surface(
                                color = MasteryEmerald.copy(alpha = 0.16f),
                                shape = RoundedCornerShape(50),
                                border = BorderStroke(1.dp, MasteryEmerald.copy(alpha = 0.4f))
                            ) {
                                Text(
                                    text = "24 Langs • 500p",
                                    style = MaterialTheme.typography.labelSmall.copy(fontWeight = FontWeight.SemiBold),
                                    color = MasteryEmerald,
                                    maxLines = 1,
                                    softWrap = false,
                                    modifier = Modifier.padding(horizontal = 8.dp, vertical = 2.dp)
                                )
                            }
                            Text(
                                text = "$sourceShortName → $targetShortName PDF",
                                style = BanglaCaptionStyle,
                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis,
                                modifier = Modifier.weight(1f, fill = false)
                            )
                        }
                    }
                }
                IconButton(
                    onClick = onDismiss,
                    modifier = Modifier.testTag("bangla_converter_close_button")
                ) {
                    Icon(Icons.Default.Close, contentDescription = "Close")
                }
            }

            HorizontalDivider(color = MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.4f))

            // Scrollable Body
            Column(
                modifier = Modifier
                    .weight(1f)
                    .fillMaxWidth()
                    .verticalScroll(scrollState)
                    .padding(horizontal = 20.dp, vertical = 14.dp),
                verticalArrangement = Arrangement.spacedBy(14.dp)
            ) {
                // LIVE PROGRESS / PAUSED / COMPLETED / FAILED DASHBOARD
                if (conversionState.phase != BanglaConversionPhase.IDLE) {
                    ConversionStatusCard(
                        state = conversionState,
                        savingToDownloads = savingToDownloads,
                        activeByokBadge = byokConfig.activeBadgeLabel,
                        onOpenByokSetup = { showByokQuickDialog = true },
                        onPause = { converter.pauseOrCancelConversion() },
                        onResume = { converter.resumeLastConversion() },
                        onResumeWithGeminiAi = {
                            val book = availableBooks.firstOrNull { it.id == conversionState.bookId }
                                ?: initialBook?.takeIf { it.id == conversionState.bookId }
                                ?: selectedBook
                            if (book != null) {
                                selectedEngine = BanglaConvertEngine.SMART_HYBRID
                                converter.startConversion(
                                    BanglaPdfConversionConfig(
                                        book = book,
                                        startPageOneBased = conversionState.startPageOneBased,
                                        endPageOneBased = conversionState.endPageOneBased,
                                        engine = BanglaConvertEngine.SMART_HYBRID,
                                        layoutMode = conversionState.layoutMode,
                                        tone = selectedTone.ifBlank { "literary" },
                                        sourceLanguage = conversionState.sourceLanguage,
                                        targetLanguage = conversionState.targetLanguage,
                                        autoFallbackToOfflineOnQuota = autoFallbackOffline &&
                                            BanglaPdfConversionEngine.isOfflineSupportedForPair(
                                                conversionState.sourceLanguage,
                                                conversionState.targetLanguage
                                            ),
                                        autoAddToLibrary = autoAddToLibrary
                                    )
                                )
                            }
                        },
                        onResumeOffline = {
                            val book = availableBooks.firstOrNull { it.id == conversionState.bookId }
                                ?: initialBook?.takeIf { it.id == conversionState.bookId }
                                ?: selectedBook
                            if (book != null) {
                                selectedEngine = BanglaConvertEngine.OFFLINE_FAST
                                converter.startConversion(
                                    BanglaPdfConversionConfig(
                                        book = book,
                                        startPageOneBased = conversionState.startPageOneBased,
                                        endPageOneBased = conversionState.endPageOneBased,
                                        engine = BanglaConvertEngine.OFFLINE_FAST,
                                        layoutMode = conversionState.layoutMode,
                                        tone = selectedTone.ifBlank { "literary" },
                                        sourceLanguage = conversionState.sourceLanguage,
                                        targetLanguage = conversionState.targetLanguage,
                                        autoFallbackToOfflineOnQuota = true,
                                        autoAddToLibrary = autoAddToLibrary
                                    )
                                )
                            }
                        },
                        onOpenInReader = {
                            scope.launch {
                                val res = converter.addLastOutputToLibrary()
                                res.fold(
                                    onSuccess = { book ->
                                        onDismiss()
                                        onOpenConvertedBook(book.id)
                                    },
                                    onFailure = { err ->
                                        onNotice(err.localizedMessage ?: "বইটি খুলতে সমস্যা হয়েছে।")
                                    }
                                )
                            }
                        },
                        onSaveToDownloads = {
                            savingToDownloads = true
                            scope.launch {
                                val res = converter.saveLastOutputToDownloads()
                                savingToDownloads = false
                                res.fold(
                                    onSuccess = { path -> onNotice("Downloads ফোল্ডারে সেভ হয়েছে: $path") },
                                    onFailure = { err -> onNotice(err.localizedMessage ?: "Downloads-এ সেভ করা যায়নি।") }
                                )
                            }
                        },
                        onSharePdf = {
                            val ok = converter.shareLastOutputPdf()
                            if (!ok) onNotice("PDF শেয়ার করা যায়নি।")
                        },
                        onStartNew = { converter.resetStateIfIdle() }
                    )
                }

                // CONFIGURATION FORM
                if (showConfigForm) {
                    // 1. Source Book Selection
                    Surface(
                        color = MaterialTheme.colorScheme.surfaceContainerLow,
                        shape = RoundedCornerShape(16.dp),
                        border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.6f)),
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
                                    text = "১. বই নির্বাচন করুন",
                                    style = MaterialTheme.typography.titleSmall.copy(fontWeight = FontWeight.SemiBold)
                                )
                                if (onPickNewPdfClick != null) {
                                    FilledTonalButton(
                                        onClick = onPickNewPdfClick,
                                        enabled = !importingNewPdf,
                                        contentPadding = PaddingValues(horizontal = 12.dp, vertical = 4.dp),
                                        modifier = Modifier.testTag("converter_pick_new_pdf_button")
                                    ) {
                                        if (importingNewPdf) {
                                            CircularProgressIndicator(
                                                modifier = Modifier.size(14.dp),
                                                strokeWidth = 2.dp
                                            )
                                            Spacer(Modifier.width(6.dp))
                                            Text("ইমপোর্ট হচ্ছে...", maxLines = 1, softWrap = false)
                                        } else {
                                            Icon(Icons.Default.FolderOpen, contentDescription = null, modifier = Modifier.size(16.dp))
                                            Spacer(Modifier.width(5.dp))
                                            Text("নতুন PDF", maxLines = 1, softWrap = false)
                                        }
                                    }
                                }
                            }

                            if (selectedBook != null) {
                                Text(
                                    text = "${selectedBook.title} (${selectedBook.totalPages} পাতা)",
                                    style = MaterialTheme.typography.bodyMedium.copy(fontWeight = FontWeight.SemiBold),
                                    color = MaterialTheme.colorScheme.primary,
                                    maxLines = 2,
                                    overflow = TextOverflow.Ellipsis,
                                    modifier = Modifier.testTag("converter_selected_book_title")
                                )
                            } else {
                                Text(
                                    text = "লাইব্রেরিতে কোনো বই নেই। নিচের বাটন থেকে আপনার ফোনের ইংরেজি PDF বাছাই করুন।",
                                    style = MaterialTheme.typography.bodySmall,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant
                                )
                            }

                            if (availableBooks.size > 1 && initialBook == null) {
                                Row(
                                    modifier = Modifier
                                        .fillMaxWidth()
                                        .horizontalScroll(rememberScrollState()),
                                    horizontalArrangement = Arrangement.spacedBy(8.dp)
                                ) {
                                    availableBooks.take(12).forEach { book ->
                                        FilterChip(
                                            selected = book.id == selectedBook?.id,
                                            onClick = { selectedBookId = book.id },
                                            label = {
                                                Text(
                                                    text = book.title.take(22),
                                                    maxLines = 1,
                                                    softWrap = false,
                                                    overflow = TextOverflow.Ellipsis
                                                )
                                            }
                                        )
                                    }
                                }
                            }
                        }
                    }

                    // 2. 24-Language Pair Selector (Default: English -> Bangla)
                    ConverterLanguagePairCard(
                        sourceLanguage = selectedSourceLang,
                        targetLanguage = selectedTargetLang,
                        onOpenSourcePicker = { languagePickerMode = "source" },
                        onOpenTargetPicker = { languagePickerMode = "target" },
                        onSwapLanguages = {
                            if (selectedSourceLang == LanguageRegistry.AUTO) {
                                val prevTarget = selectedTargetLang
                                selectedSourceLang = prevTarget
                                selectedTargetLang = if (LanguageRegistry.isSameLanguage(prevTarget, "en")) "bn" else "en"
                            } else {
                                val prevSource = selectedSourceLang
                                selectedSourceLang = selectedTargetLang
                                selectedTargetLang = prevSource
                            }
                        },
                        onQuickSelectTarget = { nextTarget ->
                            if (selectedSourceLang != LanguageRegistry.AUTO &&
                                LanguageRegistry.isSameLanguage(selectedSourceLang, nextTarget)
                            ) {
                                selectedSourceLang = selectedTargetLang
                            }
                            selectedTargetLang = nextTarget
                        }
                    )

                    // 3. Page Range Selector (up to 500 pages)
                    Surface(
                        color = MaterialTheme.colorScheme.surfaceContainerLow,
                        shape = RoundedCornerShape(16.dp),
                        border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.6f)),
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
                                    text = "৩. পেজ রেঞ্জ (সর্বোচ্চ ৫০০ পাতা)",
                                    style = MaterialTheme.typography.titleSmall.copy(fontWeight = FontWeight.SemiBold)
                                )
                                Text(
                                    text = "$selectedPageCount পাতা",
                                    style = MaterialTheme.typography.labelMedium.copy(fontWeight = FontWeight.Bold),
                                    color = MaterialTheme.colorScheme.primary,
                                    maxLines = 1,
                                    softWrap = false
                                )
                            }

                            Row(
                                modifier = Modifier.fillMaxWidth(),
                                horizontalArrangement = Arrangement.spacedBy(10.dp)
                            ) {
                                OutlinedTextField(
                                    value = startPageText,
                                    onValueChange = { startPageText = it.filter(Char::isDigit).take(4) },
                                    label = { Text("শুরু (Start)", maxLines = 1) },
                                    singleLine = true,
                                    keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number),
                                    modifier = Modifier
                                        .weight(1f)
                                        .testTag("converter_start_page_input")
                                )
                                OutlinedTextField(
                                    value = endPageText,
                                    onValueChange = { endPageText = it.filter(Char::isDigit).take(4) },
                                    label = { Text("শেষ (End)", maxLines = 1) },
                                    singleLine = true,
                                    keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number),
                                    modifier = Modifier
                                        .weight(1f)
                                        .testTag("converter_end_page_input")
                                )
                            }

                            FlowRow(
                                horizontalArrangement = Arrangement.spacedBy(8.dp),
                                verticalArrangement = Arrangement.spacedBy(6.dp)
                            ) {
                                val maxAll = minOf(totalBookPages, BanglaPdfConversionEngine.MAX_PAGES_PER_JOB)
                                FilterChip(
                                    selected = parsedRange.first == 1 && parsedRange.second == maxAll,
                                    onClick = {
                                        startPageText = "1"
                                        endPageText = maxAll.toString()
                                    },
                                    label = { Text("সব (1–$maxAll)", maxLines = 1, softWrap = false) }
                                )
                                if (totalBookPages > 10) {
                                    FilterChip(
                                        selected = parsedRange.first == 1 && parsedRange.second == 10,
                                        onClick = {
                                            startPageText = "1"
                                            endPageText = "10"
                                        },
                                        label = { Text("1–10 (দ্রুত টেস্ট)", maxLines = 1, softWrap = false) }
                                    )
                                }
                                if (totalBookPages > 25) {
                                    FilterChip(
                                        selected = parsedRange.first == 1 && parsedRange.second == 25,
                                        onClick = {
                                            startPageText = "1"
                                            endPageText = "25"
                                        },
                                        label = { Text("1–25", maxLines = 1, softWrap = false) }
                                    )
                                }
                                if (totalBookPages > 100) {
                                    FilterChip(
                                        selected = parsedRange.first == 1 && parsedRange.second == 100,
                                        onClick = {
                                            startPageText = "1"
                                            endPageText = "100"
                                        },
                                        label = { Text("1–100", maxLines = 1, softWrap = false) }
                                    )
                                }
                                if (totalBookPages > 250) {
                                    FilterChip(
                                        selected = parsedRange.first == 1 && parsedRange.second == 250,
                                        onClick = {
                                            startPageText = "1"
                                            endPageText = "250"
                                        },
                                        label = { Text("1–250", maxLines = 1, softWrap = false) }
                                    )
                                }
                            }

                            if (cachedInRangeCount > 0) {
                                Surface(
                                    color = MasteryEmerald.copy(alpha = 0.14f),
                                    shape = RoundedCornerShape(10.dp),
                                    border = BorderStroke(1.dp, MasteryEmerald.copy(alpha = 0.35f))
                                ) {
                                    Text(
                                        text = if (selectedEngine == BanglaConvertEngine.GEMINI_LITERARY) {
                                            "✓ $cachedInRangeCount/$selectedPageCount পাতা Book-Grade AI ক্যাশে আছে — বাকি পাতাগুলো Book-Grade AI-এ আপগ্রেড হবে!"
                                        } else {
                                            "✓ $cachedInRangeCount/$selectedPageCount পাতা আগেই অনুবাদ করা আছে — বাকি পাতা থেকেই রিজিউম হবে!"
                                        },
                                        style = BanglaCaptionStyle.copy(fontWeight = FontWeight.Medium),
                                        color = MasteryEmerald,
                                        modifier = Modifier.padding(horizontal = 10.dp, vertical = 6.dp)
                                    )
                                }
                            }
                        }
                    }

                    // 4. Output PDF Format Selector
                    Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                        Text(
                            text = "৪. PDF ফরম্যাট বাছাই করুন",
                            style = MaterialTheme.typography.titleSmall.copy(fontWeight = FontWeight.SemiBold)
                        )
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.spacedBy(8.dp)
                        ) {
                            BanglaPdfLayoutMode.entries.forEach { mode ->
                                val selected = selectedLayout == mode
                                Surface(
                                    onClick = { selectedLayout = mode },
                                    shape = RoundedCornerShape(14.dp),
                                    color = if (selected) {
                                        MaterialTheme.colorScheme.primaryContainer.copy(alpha = 0.72f)
                                    } else {
                                        MaterialTheme.colorScheme.surfaceContainerLow
                                    },
                                    border = BorderStroke(
                                        width = if (selected) 1.5.dp else 1.dp,
                                        color = if (selected) MaterialTheme.colorScheme.primary
                                        else MaterialTheme.colorScheme.outlineVariant
                                    ),
                                    modifier = Modifier
                                        .weight(1f)
                                        .testTag("converter_layout_${mode.id}")
                                ) {
                                    Column(
                                        modifier = Modifier.padding(12.dp),
                                        verticalArrangement = Arrangement.spacedBy(4.dp)
                                    ) {
                                        Text(
                                            text = if (mode == BanglaPdfLayoutMode.CLEAN_BANGLA) {
                                                if (LanguageRegistry.canonicalize(selectedTargetLang) == "bn") "Clean Bangla" else "Clean $targetShortName"
                                            } else {
                                                "Bilingual $sourcePillCode+$targetPillCode"
                                            },
                                            style = MaterialTheme.typography.labelLarge.copy(fontWeight = FontWeight.Bold),
                                            color = if (selected) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.onSurface,
                                            maxLines = 1,
                                            softWrap = false,
                                            overflow = TextOverflow.Ellipsis
                                        )
                                        Text(
                                            text = if (mode == BanglaPdfLayoutMode.CLEAN_BANGLA) {
                                                "ছোট ফাইল • ঝকঝকে $targetShortName বই"
                                            } else {
                                                "$sourceShortName + $targetShortName একসাথে"
                                            },
                                            style = BanglaCaptionStyle,
                                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                                            maxLines = 2
                                        )
                                    }
                                }
                            }
                        }
                    }

                    // 5. Translation Engine Selector + Optional BYOK Shortcut
                    Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.SpaceBetween,
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            Text(
                                text = "৫. অনুবাদ ইঞ্জিন",
                                style = MaterialTheme.typography.titleSmall.copy(fontWeight = FontWeight.SemiBold)
                            )
                            Surface(
                                onClick = { showByokQuickDialog = true },
                                shape = RoundedCornerShape(999.dp),
                                color = if (byokConfig.isCustomProviderActive) {
                                    MasteryEmerald.copy(alpha = 0.16f)
                                } else {
                                    MaterialTheme.colorScheme.secondaryContainer.copy(alpha = 0.7f)
                                },
                                border = BorderStroke(
                                    1.dp,
                                    if (byokConfig.isCustomProviderActive) MasteryEmerald.copy(alpha = 0.45f)
                                    else MaterialTheme.colorScheme.outlineVariant
                                ),
                                modifier = Modifier.testTag("converter_byok_shortcut_chip")
                            ) {
                                Text(
                                    text = "🔑 ${byokConfig.activeBadgeLabel} • বদলান",
                                    style = MaterialTheme.typography.labelSmall.copy(fontWeight = FontWeight.Bold),
                                    color = if (byokConfig.isCustomProviderActive) MasteryEmerald else MaterialTheme.colorScheme.onSecondaryContainer,
                                    maxLines = 1,
                                    softWrap = false,
                                    modifier = Modifier.padding(horizontal = 10.dp, vertical = 5.dp)
                                )
                            }
                        }
                        val orderedEngines = listOf(
                            BanglaConvertEngine.SMART_HYBRID,
                            BanglaConvertEngine.GEMINI_LITERARY,
                            BanglaConvertEngine.OFFLINE_FAST
                        )
                        orderedEngines.forEach { engine ->
                            val selected = selectedEngine == engine
                            val engineEnabled = engine != BanglaConvertEngine.OFFLINE_FAST || pairSupportsOffline
                            Surface(
                                onClick = {
                                    if (engineEnabled) {
                                        selectedEngine = engine
                                    } else {
                                        onNotice("এই ভাষা জোড়ায় অফলাইন প্যাক নেই — Book-Grade AI ব্যবহার করুন।")
                                    }
                                },
                                shape = RoundedCornerShape(14.dp),
                                color = when {
                                    selected -> MaterialTheme.colorScheme.primaryContainer.copy(alpha = 0.45f)
                                    !engineEnabled -> MaterialTheme.colorScheme.surfaceContainerLow.copy(alpha = 0.55f)
                                    else -> MaterialTheme.colorScheme.surfaceContainerLow
                                },
                                border = BorderStroke(
                                    width = if (selected) 1.5.dp else 1.dp,
                                    color = if (selected) MaterialTheme.colorScheme.primary
                                    else MaterialTheme.colorScheme.outlineVariant.copy(alpha = if (engineEnabled) 0.7f else 0.35f)
                                ),
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .testTag("converter_engine_${engine.id}")
                            ) {
                                Row(
                                    modifier = Modifier
                                        .fillMaxWidth()
                                        .padding(horizontal = 10.dp, vertical = 10.dp),
                                    verticalAlignment = Alignment.CenterVertically,
                                    horizontalArrangement = Arrangement.spacedBy(8.dp)
                                ) {
                                    RadioButton(
                                        selected = selected,
                                        enabled = engineEnabled,
                                        onClick = {
                                            if (engineEnabled) selectedEngine = engine
                                        }
                                    )
                                    Column(
                                        modifier = Modifier.weight(1f),
                                        verticalArrangement = Arrangement.spacedBy(4.dp)
                                    ) {
                                        Row(
                                            verticalAlignment = Alignment.CenterVertically,
                                            horizontalArrangement = Arrangement.spacedBy(6.dp),
                                            modifier = Modifier.fillMaxWidth()
                                        ) {
                                            Icon(
                                                imageVector = when (engine) {
                                                    BanglaConvertEngine.OFFLINE_FAST -> Icons.Default.OfflineBolt
                                                    BanglaConvertEngine.SMART_HYBRID -> Icons.Default.Bolt
                                                    BanglaConvertEngine.GEMINI_LITERARY -> Icons.Default.AutoAwesome
                                                },
                                                contentDescription = null,
                                                tint = MaterialTheme.colorScheme.primary,
                                                modifier = Modifier.size(16.dp)
                                            )
                                            Text(
                                                text = engine.titleBangla,
                                                style = MaterialTheme.typography.labelLarge.copy(fontWeight = FontWeight.SemiBold),
                                                maxLines = 2,
                                                overflow = TextOverflow.Ellipsis,
                                                modifier = Modifier.weight(1f)
                                            )
                                        }
                                        Surface(
                                            color = MaterialTheme.colorScheme.primary.copy(alpha = 0.14f),
                                            shape = RoundedCornerShape(50)
                                        ) {
                                            Text(
                                                text = engine.badge,
                                                style = MaterialTheme.typography.labelSmall.copy(fontWeight = FontWeight.SemiBold),
                                                color = MaterialTheme.colorScheme.primary,
                                                maxLines = 1,
                                                softWrap = false,
                                                modifier = Modifier.padding(horizontal = 8.dp, vertical = 2.dp)
                                            )
                                        }
                                        Text(
                                            text = engine.subtitleBangla,
                                            style = BanglaCaptionStyle,
                                            color = MaterialTheme.colorScheme.onSurfaceVariant
                                        )
                                        if (engine == BanglaConvertEngine.OFFLINE_FAST) {
                                            Text(
                                                text = when {
                                                    !pairSupportsOffline ->
                                                        "⚠ $targetShortName অফলাইন প্যাক নেই — Book-Grade AI ব্যবহার করুন"
                                                    pairOfflinePackReady ->
                                                        "✓ অফলাইন $targetShortName প্যাক ডাউনলোড করা আছে"
                                                    else ->
                                                        "শুরু করলে ~৩০ MB $targetShortName প্যাক একবার অটো ডাউনলোড হবে"
                                                },
                                                style = BanglaCaptionStyle,
                                                color = if (pairSupportsOffline && pairOfflinePackReady) MasteryEmerald else MasteryAmber
                                            )
                                        }
                                    }
                                }
                            }
                        }

                        if (selectedEngine != BanglaConvertEngine.OFFLINE_FAST) {
                            Column(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .padding(top = 4.dp),
                                verticalArrangement = Arrangement.spacedBy(6.dp)
                            ) {
                                Text(
                                    text = "অনুবাদের ধরন (Book-Grade Tone)",
                                    style = MaterialTheme.typography.labelMedium.copy(fontWeight = FontWeight.SemiBold),
                                    color = MaterialTheme.colorScheme.onSurfaceVariant
                                )
                                Row(
                                    modifier = Modifier.fillMaxWidth(),
                                    horizontalArrangement = Arrangement.spacedBy(8.dp)
                                ) {
                                    val tones = listOf(
                                        Triple("literary", "সাহিত্যিক", "converter_tone_literary"),
                                        Triple("modern", "আধুনিক", "converter_tone_modern"),
                                        Triple("academic", "একাডেমিক", "converter_tone_academic")
                                    )
                                    tones.forEach { (toneId, toneLabel, tag) ->
                                        FilterChip(
                                            selected = selectedTone.equals(toneId, ignoreCase = true),
                                            onClick = { selectedTone = toneId },
                                            label = {
                                                Text(
                                                    text = toneLabel,
                                                    maxLines = 1,
                                                    softWrap = false,
                                                    overflow = TextOverflow.Ellipsis
                                                )
                                            },
                                            modifier = Modifier
                                                .weight(1f)
                                                .testTag(tag)
                                        )
                                    }
                                }
                                if (activeGlossaryCount > 0) {
                                    Surface(
                                        color = MasteryEmerald.copy(alpha = 0.14f),
                                        shape = RoundedCornerShape(10.dp),
                                        border = BorderStroke(1.dp, MasteryEmerald.copy(alpha = 0.35f)),
                                        modifier = Modifier
                                            .fillMaxWidth()
                                            .testTag("converter_active_glossary_badge")
                                    ) {
                                        Text(
                                            text = "✓ ${activeGlossaryCount}টি Glossary টার্ম সক্রিয় (পুরো বইয়ে চরিত্র ও পরিভাষা এক থাকবে)",
                                            style = BanglaCaptionStyle.copy(fontWeight = FontWeight.Medium),
                                            color = MasteryEmerald,
                                            modifier = Modifier.padding(horizontal = 10.dp, vertical = 6.dp)
                                        )
                                    }
                                }
                            }
                        }

                        if (selectedEngine == BanglaConvertEngine.SMART_HYBRID) {
                            Row(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .padding(horizontal = 4.dp),
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.SpaceBetween
                            ) {
                                Text(
                                    text = "AI লিমিট শেষ হলে অফলাইনে বাকি পেজ শেষ করুন",
                                    style = BanglaCaptionStyle,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                                    modifier = Modifier.weight(1f)
                                )
                                Switch(
                                    checked = autoFallbackOffline,
                                    onCheckedChange = { autoFallbackOffline = it }
                                )
                            }
                        }

                        Row(
                            modifier = Modifier
                                .fillMaxWidth()
                                .padding(horizontal = 4.dp),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.SpaceBetween
                        ) {
                            Text(
                                text = "তৈরি হলেই BoiPoka লাইব্রেরিতে অটো যোগ করুন",
                                style = BanglaCaptionStyle,
                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                                modifier = Modifier.weight(1f)
                            )
                            Switch(
                                checked = autoAddToLibrary,
                                onCheckedChange = { autoAddToLibrary = it }
                            )
                        }
                    }
                }
            }

            // STICKY PINNED PRIMARY CTA FOOTER (Always visible without scrolling!)
            if (showConfigForm) {
                Surface(
                    color = MaterialTheme.colorScheme.surface,
                    tonalElevation = 3.dp,
                    shadowElevation = 6.dp,
                    modifier = Modifier.fillMaxWidth()
                ) {
                    Column(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(horizontal = 20.dp, vertical = 12.dp)
                    ) {
                        Button(
                            onClick = { triggerStartConversion() },
                            enabled = !importingNewPdf && (selectedBook != null || onPickNewPdfClick != null),
                            shape = RoundedCornerShape(14.dp),
                            contentPadding = PaddingValues(vertical = 14.dp, horizontal = 16.dp),
                            modifier = Modifier
                                .fillMaxWidth()
                                .testTag("converter_start_button")
                        ) {
                            Icon(
                                imageVector = if (selectedBook == null) Icons.Default.FolderOpen else Icons.Default.PictureAsPdf,
                                contentDescription = null,
                                modifier = Modifier.size(20.dp)
                            )
                            Spacer(Modifier.width(8.dp))
                            Text(
                                text = when {
                                    importingNewPdf -> "PDF লোড হচ্ছে..."
                                    selectedBook == null -> "ফোন থেকে PDF বাছাই করুন"
                                    cachedInRangeCount in 1 until selectedPageCount ->
                                        "রিজিউম করে $targetPdfBadge বানান ($selectedPageCount পাতা)"
                                    else ->
                                        "$targetPdfBadge তৈরি শুরু করুন ($selectedPageCount পাতা)"
                                },
                                style = MaterialTheme.typography.titleSmall.copy(fontWeight = FontWeight.Bold),
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis
                            )
                        }
                    }
                }
            }
        }
    }

    if (showByokQuickDialog) {
        com.example.ui.components.ByokQuickSetupDialog(
            store = byokStore,
            onDismiss = { showByokQuickDialog = false },
            onNotice = onNotice
        )
    }

    if (languagePickerMode != null) {
        val isPickingSource = languagePickerMode == "source"
        ConverterLanguagePickerDialog(
            title = if (isPickingSource) "মূল ভাষা বাছাই (Source)" else "টার্গেট ভাষা বাছাই (২৪টি ভাষা)",
            selectedCode = if (isPickingSource) selectedSourceLang else selectedTargetLang,
            allowAutoDetect = isPickingSource,
            onSelect = { pickedCode ->
                if (isPickingSource) {
                    if (pickedCode != LanguageRegistry.AUTO &&
                        LanguageRegistry.isSameLanguage(pickedCode, selectedTargetLang)
                    ) {
                        selectedTargetLang = if (selectedSourceLang == LanguageRegistry.AUTO) {
                            if (LanguageRegistry.isSameLanguage(pickedCode, "bn")) "en" else "bn"
                        } else {
                            selectedSourceLang
                        }
                    }
                    selectedSourceLang = pickedCode
                } else {
                    if (selectedSourceLang != LanguageRegistry.AUTO &&
                        LanguageRegistry.isSameLanguage(selectedSourceLang, pickedCode)
                    ) {
                        selectedSourceLang = selectedTargetLang
                    }
                    selectedTargetLang = pickedCode
                }
            },
            onDismiss = { languagePickerMode = null }
        )
    }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun ConversionStatusCard(
    state: BanglaPdfConversionState,
    savingToDownloads: Boolean,
    activeByokBadge: String = "Built-in AI",
    onOpenByokSetup: () -> Unit = {},
    onPause: () -> Unit,
    onResume: () -> Unit,
    onResumeWithGeminiAi: () -> Unit,
    onResumeOffline: () -> Unit,
    onOpenInReader: () -> Unit,
    onSaveToDownloads: () -> Unit,
    onSharePdf: () -> Unit,
    onStartNew: () -> Unit
) {
    val borderColor = when (state.phase) {
        BanglaConversionPhase.COMPLETED -> MasteryEmerald
        BanglaConversionPhase.PAUSED -> MasteryAmber
        BanglaConversionPhase.FAILED -> MaterialTheme.colorScheme.error
        else -> MaterialTheme.colorScheme.primary
    }

    // Live 1-second timer for Elapsed Time & ETA display
    var nowMs by remember { mutableLongStateOf(System.currentTimeMillis()) }
    LaunchedEffect(state.isActive) {
        while (state.isActive) {
            nowMs = System.currentTimeMillis()
            delay(1_000L)
        }
    }
    val elapsedSec = if (state.startedAtMillis > 0L) {
        ((nowMs - state.startedAtMillis) / 1000L).coerceAtLeast(0L)
    } else 0L
    val etaSec = estimateRemainingSeconds(
        elapsedSec = elapsedSec,
        completedPages = state.completedPages,
        totalPages = state.totalPagesInJob
    )
    val animatedProgress by animateFloatAsState(
        targetValue = state.progressFraction,
        label = "pdf_convert_progress"
    )

    Surface(
        color = MaterialTheme.colorScheme.surfaceContainerLow,
        shape = RoundedCornerShape(18.dp),
        border = BorderStroke(1.3.dp, borderColor.copy(alpha = 0.6f)),
        modifier = Modifier
            .fillMaxWidth()
            .testTag("converter_status_card")
    ) {
        Column(
            modifier = Modifier.padding(16.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp)
        ) {
            // Top Status Row + Big Percentage Badge
            Row(
                modifier = Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.SpaceBetween
            ) {
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(10.dp),
                    modifier = Modifier.weight(1f)
                ) {
                    if (state.isActive) {
                        CircularProgressIndicator(
                            modifier = Modifier.size(22.dp),
                            strokeWidth = 2.6.dp,
                            color = borderColor
                        )
                    } else {
                        Icon(
                            imageVector = when (state.phase) {
                                BanglaConversionPhase.COMPLETED -> Icons.Default.CheckCircle
                                BanglaConversionPhase.PAUSED -> Icons.Default.Pause
                                else -> Icons.Default.PictureAsPdf
                            },
                            contentDescription = null,
                            tint = borderColor,
                            modifier = Modifier.size(24.dp)
                        )
                    }
                    Column {
                        val statePdfLabel = BanglaPdfConversionEngine.targetLanguagePdfBadge(state.targetLanguage)
                        val statePairLabel = "${LanguageRegistry.compactCode(state.sourceLanguage)} → ${LanguageRegistry.compactCode(state.targetLanguage)}"
                        Text(
                            text = when (state.phase) {
                                BanglaConversionPhase.PREPARING_MODEL -> "ইঞ্জিন প্রস্তুত হচ্ছে..."
                                BanglaConversionPhase.TRANSLATING -> "অনুবাদ চলছে • পাতা ${state.completedPages}/${state.totalPagesInJob}"
                                BanglaConversionPhase.BUILDING_PDF -> "$statePdfLabel তৈরি হচ্ছে..."
                                BanglaConversionPhase.PAUSED -> "বিরতিতে আছে (${state.completedPages}/${state.totalPagesInJob})"
                                BanglaConversionPhase.COMPLETED -> "নতুন $statePdfLabel প্রস্তুত!"
                                BanglaConversionPhase.FAILED -> "কনভার্ট থেমে গেছে"
                                BanglaConversionPhase.IDLE -> ""
                            },
                            style = MaterialTheme.typography.titleSmall.copy(fontWeight = FontWeight.Bold),
                            color = borderColor,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis
                        )
                        if (state.bookTitle.isNotBlank()) {
                            Text(
                                text = "${state.bookTitle}  •  $statePairLabel",
                                style = BanglaCaptionStyle,
                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis
                            )
                        }
                    }
                }
                Surface(
                    color = borderColor.copy(alpha = 0.16f),
                    shape = RoundedCornerShape(10.dp),
                    border = BorderStroke(1.dp, borderColor.copy(alpha = 0.4f))
                ) {
                    Text(
                        text = if (state.phase == BanglaConversionPhase.COMPLETED) "100%" else "${state.progressPercent}%",
                        style = MaterialTheme.typography.titleSmall.copy(fontWeight = FontWeight.ExtraBold),
                        color = borderColor,
                        maxLines = 1,
                        softWrap = false,
                        modifier = Modifier
                            .padding(horizontal = 10.dp, vertical = 4.dp)
                            .testTag("converter_progress_percent")
                    )
                }
            }

            // 3-Step Visual Progress Stepper
            if (state.isActive || state.phase == BanglaConversionPhase.COMPLETED) {
                ConversionPhaseStepper(phase = state.phase)
            }

            // Crisp Thick Progress Bar
            if (state.isActive || state.phase == BanglaConversionPhase.PAUSED) {
                Column(verticalArrangement = Arrangement.spacedBy(5.dp)) {
                    if (state.phase == BanglaConversionPhase.PREPARING_MODEL) {
                        LinearProgressIndicator(
                            modifier = Modifier
                                .fillMaxWidth()
                                .height(10.dp)
                                .clip(RoundedCornerShape(999.dp))
                                .testTag("converter_linear_progress"),
                            color = borderColor,
                            trackColor = borderColor.copy(alpha = 0.16f)
                        )
                    } else {
                        LinearProgressIndicator(
                            progress = { animatedProgress },
                            modifier = Modifier
                                .fillMaxWidth()
                                .height(10.dp)
                                .clip(RoundedCornerShape(999.dp))
                                .testTag("converter_linear_progress"),
                            color = borderColor,
                            trackColor = borderColor.copy(alpha = 0.16f)
                        )
                    }
                    if (state.isActive && elapsedSec > 0L) {
                        val timeLine = buildString {
                            append("সময় চলেছে: ${formatDurationMinSec(elapsedSec)}")
                            if (etaSec != null && etaSec > 0L) {
                                append("  •  আনুমানিক বাকি: ~${formatDurationMinSec(etaSec)}")
                            }
                        }
                        Text(
                            text = timeLine,
                            style = MaterialTheme.typography.labelSmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                    }
                }
            }

            // Live 429 Rate-Limit Auto-Retry Countdown Pill
            if (state.isRateLimitRetrying && state.retryCountdownSeconds > 0) {
                Surface(
                    color = MasteryAmber.copy(alpha = 0.16f),
                    shape = RoundedCornerShape(12.dp),
                    border = BorderStroke(1.dp, MasteryAmber.copy(alpha = 0.45f)),
                    modifier = Modifier
                        .fillMaxWidth()
                        .testTag("converter_rate_limit_retry_pill")
                ) {
                    Row(
                        modifier = Modifier.padding(horizontal = 12.dp, vertical = 8.dp),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(8.dp)
                    ) {
                        CircularProgressIndicator(
                            modifier = Modifier.size(15.dp),
                            strokeWidth = 2.dp,
                            color = MasteryAmber
                        )
                        Text(
                            text = "429 অটো-রিট্রাই • ${state.retryCountdownSeconds}s পর আবার চেষ্টা (${state.retryAttempt}/${state.retryMaxAttempts})",
                            style = MaterialTheme.typography.labelMedium.copy(fontWeight = FontWeight.SemiBold),
                            color = MasteryAmber
                        )
                    }
                }
            }

            Text(
                text = state.statusDetail.ifBlank { state.errorMessage.orEmpty() },
                style = BanglaCaptionStyle,
                color = if (state.phase == BanglaConversionPhase.FAILED) {
                    MaterialTheme.colorScheme.error
                } else {
                    MaterialTheme.colorScheme.onSurfaceVariant
                }
            )

            // Live Bangla Translation Stream Preview (reassures user real Bengali prose is generating!)
            if (state.isActive && state.lastTranslatedPreview.isNotBlank()) {
                Surface(
                    color = MaterialTheme.colorScheme.surface,
                    shape = RoundedCornerShape(12.dp),
                    border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.5f)),
                    modifier = Modifier.fillMaxWidth()
                ) {
                    Column(
                        modifier = Modifier.padding(10.dp),
                        verticalArrangement = Arrangement.spacedBy(3.dp)
                    ) {
                        Text(
                            text = "সর্বশেষ অনূদিত অংশ (পাতা ${state.currentPageOneBased}):",
                            style = MaterialTheme.typography.labelSmall.copy(fontWeight = FontWeight.SemiBold),
                            color = MaterialTheme.colorScheme.primary
                        )
                        Text(
                            text = state.lastTranslatedPreview,
                            style = BanglaCaptionStyle,
                            color = MaterialTheme.colorScheme.onSurface,
                            maxLines = 3,
                            overflow = TextOverflow.Ellipsis
                        )
                    }
                }
            }

            // Breakdown Stat Chips
            FlowRow(
                horizontalArrangement = Arrangement.spacedBy(6.dp),
                verticalArrangement = Arrangement.spacedBy(6.dp)
            ) {
                if (state.isDualTurboActive) {
                    ConverterStatChip(
                        state.activeProviderBadge.ifBlank { "⚡ Dual Turbo" },
                        MasteryEmerald
                    )
                } else if (state.activeProviderBadge.isNotBlank()) {
                    ConverterStatChip(state.activeProviderBadge, MaterialTheme.colorScheme.primary)
                }
                if (state.reusedCachedPages > 0) {
                    ConverterStatChip("Cached: ${state.reusedCachedPages}", MasteryEmerald)
                }
                if (state.aiTranslatedPages > 0) {
                    ConverterStatChip("AI: ${state.aiTranslatedPages}", MaterialTheme.colorScheme.primary)
                }
                if (state.offlineTranslatedPages > 0) {
                    ConverterStatChip("Offline: ${state.offlineTranslatedPages}", MaterialTheme.colorScheme.tertiary)
                }
                if (state.ocrExtractedPages > 0) {
                    ConverterStatChip("OCR: ${state.ocrExtractedPages}", MasteryAmber)
                }
                if (state.batchedApiCallsSaved > 0) {
                    ConverterStatChip("Smart Batch: -${state.batchedApiCallsSaved} কল", MasteryEmerald)
                }
                if (state.chunkedLongPages > 0) {
                    ConverterStatChip("Chunked: ${state.chunkedLongPages}", MaterialTheme.colorScheme.secondary)
                }
                if (state.totalRetryRecoveries > 0) {
                    ConverterStatChip("429 Auto-Retry: ${state.totalRetryRecoveries}", MasteryAmber)
                }
                if (state.phase == BanglaConversionPhase.COMPLETED) {
                    val sizeKb = (state.outputFileSizeBytes / 1024L).coerceAtLeast(1L)
                    val sizeLabel = if (sizeKb >= 1024L) {
                        String.format(Locale.US, "%.1f MB", sizeKb / 1024f)
                    } else {
                        "$sizeKb KB"
                    }
                    ConverterStatChip("${state.outputRenderedPages} পাতা • $sizeLabel", MasteryEmerald)
                }
            }

            if (state.savedDownloadsPath.isNotBlank()) {
                Text(
                    text = "✓ সেভ হয়েছে: ${state.savedDownloadsPath}",
                    style = BanglaCaptionStyle,
                    color = MasteryEmerald
                )
            }

            // Action Buttons per Phase
            when (state.phase) {
                BanglaConversionPhase.PREPARING_MODEL,
                BanglaConversionPhase.TRANSLATING,
                BanglaConversionPhase.BUILDING_PDF -> {
                    OutlinedButton(
                        onClick = onPause,
                        shape = RoundedCornerShape(12.dp),
                        modifier = Modifier
                            .fillMaxWidth()
                            .testTag("converter_pause_button")
                    ) {
                        Icon(Icons.Default.Pause, contentDescription = null, modifier = Modifier.size(18.dp))
                        Spacer(Modifier.width(6.dp))
                        Text("বিরতি দিন (Pause & Save)", maxLines = 1, softWrap = false)
                    }
                }
                BanglaConversionPhase.PAUSED,
                BanglaConversionPhase.FAILED -> {
                    Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.spacedBy(8.dp)
                        ) {
                            Button(
                                onClick = onResume,
                                shape = RoundedCornerShape(12.dp),
                                modifier = Modifier
                                    .weight(1f)
                                    .testTag("converter_resume_button")
                            ) {
                                Icon(Icons.Default.PlayArrow, contentDescription = null, modifier = Modifier.size(18.dp))
                                Spacer(Modifier.width(4.dp))
                                Text("রিজিউম", maxLines = 1, softWrap = false)
                            }
                            if (state.engine == BanglaConvertEngine.OFFLINE_FAST) {
                                FilledTonalButton(
                                    onClick = onResumeWithGeminiAi,
                                    shape = RoundedCornerShape(12.dp),
                                    modifier = Modifier.weight(1f)
                                ) {
                                    Icon(Icons.Default.AutoAwesome, contentDescription = null, modifier = Modifier.size(18.dp))
                                    Spacer(Modifier.width(4.dp))
                                    Text("Gemini AI", maxLines = 1, softWrap = false)
                                }
                            } else if (BanglaPdfConversionEngine.isOfflineSupportedForPair(state.sourceLanguage, state.targetLanguage)) {
                                FilledTonalButton(
                                    onClick = onResumeOffline,
                                    shape = RoundedCornerShape(12.dp),
                                    modifier = Modifier.weight(1f)
                                ) {
                                    Icon(Icons.Default.OfflineBolt, contentDescription = null, modifier = Modifier.size(18.dp))
                                    Spacer(Modifier.width(4.dp))
                                    Text("অফলাইনে শেষ", maxLines = 1, softWrap = false)
                                }
                            }
                        }
                        OutlinedButton(
                            onClick = onOpenByokSetup,
                            shape = RoundedCornerShape(12.dp),
                            modifier = Modifier
                                .fillMaxWidth()
                                .testTag("converter_paused_byok_button")
                        ) {
                            Text(
                                text = "🔑 নিজের ফ্রি API Key বসান ($activeByokBadge)",
                                maxLines = 1,
                                softWrap = false,
                                overflow = TextOverflow.Ellipsis
                            )
                        }
                    }
                }
                BanglaConversionPhase.COMPLETED -> {
                    val completedPdfLabel = BanglaPdfConversionEngine.targetLanguagePdfBadge(state.targetLanguage)
                    Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                        Button(
                            onClick = onOpenInReader,
                            shape = RoundedCornerShape(12.dp),
                            modifier = Modifier
                                .fillMaxWidth()
                                .testTag("converter_open_book_button")
                        ) {
                            Icon(Icons.AutoMirrored.Filled.MenuBook, contentDescription = null, modifier = Modifier.size(18.dp))
                            Spacer(Modifier.width(8.dp))
                            Text("BoiPoka-তে $completedPdfLabel পড়ুন", maxLines = 1, softWrap = false)
                        }
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.spacedBy(8.dp)
                        ) {
                            FilledTonalButton(
                                onClick = onSaveToDownloads,
                                enabled = !savingToDownloads,
                                shape = RoundedCornerShape(12.dp),
                                modifier = Modifier
                                    .weight(1f)
                                    .testTag("converter_save_downloads_button")
                            ) {
                                Icon(Icons.Default.FileDownload, contentDescription = null, modifier = Modifier.size(18.dp))
                                Spacer(Modifier.width(4.dp))
                                Text(
                                    if (savingToDownloads) "সেভ হচ্ছে..." else "Downloads",
                                    maxLines = 1,
                                    softWrap = false
                                )
                            }
                            OutlinedButton(
                                onClick = onSharePdf,
                                shape = RoundedCornerShape(12.dp),
                                modifier = Modifier
                                    .weight(1f)
                                    .testTag("converter_share_pdf_button")
                            ) {
                                Icon(Icons.Default.Share, contentDescription = null, modifier = Modifier.size(18.dp))
                                Spacer(Modifier.width(4.dp))
                                Text("Share PDF", maxLines = 1, softWrap = false)
                            }
                        }
                        TextButton(
                            onClick = onStartNew,
                            modifier = Modifier.align(Alignment.End)
                        ) {
                            Icon(Icons.Default.Refresh, contentDescription = null, modifier = Modifier.size(16.dp))
                            Spacer(Modifier.width(4.dp))
                            Text("আরেকটি PDF কনভার্ট করুন", maxLines = 1, softWrap = false)
                        }
                    }
                }
                BanglaConversionPhase.IDLE -> Unit
            }
        }
    }
}

@Composable
private fun ConversionPhaseStepper(phase: BanglaConversionPhase) {
    val activeStep = when (phase) {
        BanglaConversionPhase.PREPARING_MODEL -> 0
        BanglaConversionPhase.TRANSLATING -> 1
        BanglaConversionPhase.BUILDING_PDF -> 2
        BanglaConversionPhase.COMPLETED -> 3
        else -> 0
    }
    val steps = listOf("১. প্রস্তুতি", "২. অনুবাদ", "৩. PDF তৈরি")
    Row(
        modifier = Modifier.fillMaxWidth(),
        horizontalArrangement = Arrangement.spacedBy(6.dp)
    ) {
        steps.forEachIndexed { idx, label ->
            val done = idx < activeStep
            val current = idx == activeStep
            val bg = when {
                done -> MasteryEmerald.copy(alpha = 0.16f)
                current -> MaterialTheme.colorScheme.primaryContainer.copy(alpha = 0.8f)
                else -> MaterialTheme.colorScheme.surface
            }
            val fg = when {
                done -> MasteryEmerald
                current -> MaterialTheme.colorScheme.primary
                else -> MaterialTheme.colorScheme.onSurfaceVariant
            }
            Surface(
                color = bg,
                shape = RoundedCornerShape(8.dp),
                border = BorderStroke(1.dp, fg.copy(alpha = if (done || current) 0.45f else 0.2f)),
                modifier = Modifier.weight(1f)
            ) {
                Box(
                    contentAlignment = Alignment.Center,
                    modifier = Modifier.padding(vertical = 5.dp, horizontal = 4.dp)
                ) {
                    Text(
                        text = if (done) "✓ $label" else label,
                        style = MaterialTheme.typography.labelSmall.copy(
                            fontWeight = if (done || current) FontWeight.Bold else FontWeight.Medium
                        ),
                        color = fg,
                        maxLines = 1,
                        softWrap = false,
                        overflow = TextOverflow.Ellipsis
                    )
                }
            }
        }
    }
}

@Composable
private fun ConverterStatChip(
    label: String,
    color: Color
) {
    Surface(
        color = color.copy(alpha = 0.14f),
        shape = RoundedCornerShape(50),
        border = BorderStroke(1.dp, color.copy(alpha = 0.32f))
    ) {
        Text(
            text = label,
            style = MaterialTheme.typography.labelSmall.copy(fontWeight = FontWeight.SemiBold),
            color = color,
            maxLines = 1,
            softWrap = false,
            modifier = Modifier.padding(horizontal = 9.dp, vertical = 3.dp)
        )
    }
}

internal fun estimateRemainingSeconds(
    elapsedSec: Long,
    completedPages: Int,
    totalPages: Int
): Long? {
    if (completedPages <= 0 || totalPages <= completedPages || elapsedSec <= 0L) return null
    val remainingPages = totalPages - completedPages
    val secPerPage = elapsedSec.toDouble() / completedPages.toDouble()
    return (remainingPages * secPerPage).toLong().coerceAtLeast(1L)
}

internal fun formatDurationMinSec(totalSec: Long): String {
    val safe = totalSec.coerceAtLeast(0L)
    val mins = safe / 60L
    val secs = safe % 60L
    return if (mins >= 60L) {
        val hrs = mins / 60L
        val remMin = mins % 60L
        String.format(Locale.US, "%d:%02d:%02d", hrs, remMin, secs)
    } else {
        String.format(Locale.US, "%d:%02d", mins, secs)
    }
}

/**
 * Sticky live progress banner rendered on both LibraryScreen and ReaderScreen whenever a
 * Bangla PDF conversion is actively running, paused, failed, or freshly completed.
 */
@Composable
fun ActiveBanglaConversionBanner(
    state: BanglaPdfConversionState,
    onClick: () -> Unit,
    onPause: (() -> Unit)? = null,
    modifier: Modifier = Modifier
) {
    if (state.phase == BanglaConversionPhase.IDLE) return
    val accent = when (state.phase) {
        BanglaConversionPhase.COMPLETED -> MasteryEmerald
        BanglaConversionPhase.PAUSED -> MasteryAmber
        BanglaConversionPhase.FAILED -> MaterialTheme.colorScheme.error
        else -> MaterialTheme.colorScheme.primary
    }
    val animatedProgress by animateFloatAsState(
        targetValue = state.progressFraction,
        label = "banner_convert_progress"
    )
    Surface(
        onClick = onClick,
        shape = RoundedCornerShape(14.dp),
        color = MaterialTheme.colorScheme.surfaceContainerHigh,
        border = BorderStroke(1.2.dp, accent.copy(alpha = 0.6f)),
        shadowElevation = 3.dp,
        modifier = modifier
            .fillMaxWidth()
            .testTag("active_bangla_conversion_banner")
    ) {
        Column(
            modifier = Modifier.padding(horizontal = 12.dp, vertical = 10.dp),
            verticalArrangement = Arrangement.spacedBy(6.dp)
        ) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.SpaceBetween
            ) {
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                    modifier = Modifier.weight(1f)
                ) {
                    if (state.isActive) {
                        CircularProgressIndicator(
                            modifier = Modifier.size(16.dp),
                            strokeWidth = 2.dp,
                            color = accent
                        )
                    } else {
                        Icon(
                            imageVector = if (state.phase == BanglaConversionPhase.COMPLETED) {
                                Icons.Default.CheckCircle
                            } else {
                                Icons.Default.PictureAsPdf
                            },
                            contentDescription = null,
                            tint = accent,
                            modifier = Modifier.size(18.dp)
                        )
                    }
                    val bannerPdfLabel = BanglaPdfConversionEngine.targetLanguagePdfBadge(state.targetLanguage)
                    Text(
                        text = when (state.phase) {
                            BanglaConversionPhase.COMPLETED -> "${state.bookTitle.take(18)} • $bannerPdfLabel রেডি!"
                            BanglaConversionPhase.BUILDING_PDF -> "${state.bookTitle.take(18)} • $bannerPdfLabel তৈরি হচ্ছে"
                            else -> "${state.bookTitle.take(18)} • পাতা ${state.completedPages}/${state.totalPagesInJob}"
                        },
                        style = MaterialTheme.typography.labelLarge.copy(fontWeight = FontWeight.SemiBold),
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis
                    )
                }
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(4.dp)
                ) {
                    Text(
                        text = when {
                            state.isRateLimitRetrying && state.retryCountdownSeconds > 0 -> "রিট্রাই ${state.retryCountdownSeconds}s"
                            state.phase == BanglaConversionPhase.COMPLETED -> "খুলুন ✓"
                            state.phase == BanglaConversionPhase.PAUSED -> "বিরতি"
                            state.phase == BanglaConversionPhase.FAILED -> "ত্রুটি"
                            else -> "${state.progressPercent}%"
                        },
                        style = MaterialTheme.typography.labelMedium.copy(fontWeight = FontWeight.ExtraBold),
                        color = if (state.isRateLimitRetrying) MasteryAmber else accent,
                        maxLines = 1,
                        softWrap = false
                    )
                    if (state.isActive && onPause != null) {
                        IconButton(
                            onClick = onPause,
                            modifier = Modifier
                                .minimumInteractiveComponentSize()
                                .size(36.dp)
                        ) {
                            Icon(
                                imageVector = Icons.Default.Pause,
                                contentDescription = "Pause conversion",
                                tint = accent,
                                modifier = Modifier.size(18.dp)
                            )
                        }
                    }
                }
            }
            if (state.isActive) {
                if (state.phase == BanglaConversionPhase.PREPARING_MODEL) {
                    LinearProgressIndicator(
                        modifier = Modifier
                            .fillMaxWidth()
                            .height(6.dp)
                            .clip(RoundedCornerShape(999.dp)),
                        color = accent,
                        trackColor = accent.copy(alpha = 0.16f)
                    )
                } else {
                    LinearProgressIndicator(
                        progress = { animatedProgress },
                        modifier = Modifier
                            .fillMaxWidth()
                            .height(6.dp)
                            .clip(RoundedCornerShape(999.dp)),
                        color = accent,
                        trackColor = accent.copy(alpha = 0.16f)
                    )
                }
            }
            Text(
                text = state.statusDetail,
                style = BanglaCaptionStyle,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis
            )
        }
    }
}
