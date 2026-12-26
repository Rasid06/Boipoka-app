package com.example.ui.screens

import androidx.compose.animation.AnimatedVisibility
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.KeyboardArrowLeft
import androidx.compose.material.icons.automirrored.filled.KeyboardArrowRight
import androidx.compose.material.icons.automirrored.filled.VolumeUp
import androidx.compose.material.icons.filled.Add
import androidx.compose.material.icons.filled.AutoAwesome
import androidx.compose.material.icons.filled.Bookmark
import androidx.compose.material.icons.filled.BookmarkAdd
import androidx.compose.material.icons.filled.Check
import androidx.compose.material.icons.filled.CheckCircle
import androidx.compose.material.icons.filled.ContentCopy
import androidx.compose.material.icons.filled.DeleteOutline
import androidx.compose.material.icons.filled.FormatQuote
import androidx.compose.material.icons.filled.Lock
import androidx.compose.material.icons.filled.LockOpen
import androidx.compose.material.icons.filled.OfflinePin
import androidx.compose.material.icons.filled.Refresh
import androidx.compose.material.icons.filled.Search
import androidx.compose.material.icons.filled.Stop
import androidx.compose.material.icons.filled.Summarize
import androidx.compose.material.icons.filled.Translate
import androidx.compose.material.icons.filled.VerifiedUser
import androidx.compose.material3.AssistChip
import androidx.compose.material3.Button
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.FilledTonalButton
import androidx.compose.material3.FilterChip
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Surface
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalClipboardManager
import androidx.compose.ui.platform.LocalLayoutDirection
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.text.font.FontStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.LayoutDirection
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.example.data.ai.BoiPokaAiRepository
import com.example.data.ai.SuggestedWord
import com.example.data.audio.TtsPlaybackState
import com.example.data.language.LanguageRegistry
import com.example.data.local.GlossaryEntity
import com.example.data.local.PageAiCacheEntity
import com.example.data.quality.QUALITY_DISCLAIMER
import com.example.data.quality.QcRecord
import com.example.ui.theme.BanglaCaptionStyle
import com.example.ui.theme.BanglaHeadlineStyle
import com.example.ui.theme.BanglaLiteraryBodyStyle
import com.example.ui.theme.MasteryAmber
import com.example.ui.theme.MasteryEmerald
import com.example.viewmodel.AiTaskState
import com.example.viewmodel.LookupCardItem

/**
 * Tab 0: Word & Passage Lookup (খুঁজুন) with Dual Engine, Simplify, RTL, Audio, Save & History.
 */
@OptIn(ExperimentalLayoutApi::class)
@Composable
fun LookupStudioTab(
    translationMode: String,
    targetLanguage: String,
    bnFontSize: Int,
    bnLineHeightMultiplier: Float = 1.6f,
    bnFontFamily: String = "sans",
    lookupState: AiTaskState,
    activeLookup: LookupCardItem?,
    recentLookups: List<LookupCardItem>,
    savedWordSet: Set<String>,
    onLookup: (String, String) -> Unit,
    onSimplify: () -> Unit,
    onToggleEngine: () -> Unit,
    onSelectHistory: (LookupCardItem) -> Unit,
    onSaveActive: () -> Unit,
    onSpeakSource: (String, String) -> Unit,
    onSpeakTarget: (String, String) -> Unit,
    onCopyNotice: (String) -> Unit
) {
    val clipboard = LocalClipboardManager.current
    val resolvedBanglaFont = com.example.ui.theme.resolveBanglaFontFamily(bnFontFamily)
    val readingConfig = com.example.ui.theme.LocalBanglaReadingConfig.current
    val resolvedBodyStyle = readingConfig.toBodyTextStyle(
        overrideFontSizeSp = bnFontSize,
        overrideLineHeightMultiplier = bnLineHeightMultiplier,
        overrideFontFamilyKey = bnFontFamily
    )
    var query by remember { mutableStateOf("") }
    var contextSnippet by remember { mutableStateOf("") }
    var showContextField by remember { mutableStateOf(false) }

    Column(
        modifier = Modifier
            .fillMaxSize()
            .verticalScroll(rememberScrollState())
            .padding(14.dp),
        verticalArrangement = Arrangement.spacedBy(10.dp)
    ) {
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.spacedBy(8.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            OutlinedTextField(
                value = query,
                onValueChange = { query = it },
                placeholder = { Text("Word or passage in any of 24 languages...") },
                singleLine = false,
                maxLines = 3,
                shape = RoundedCornerShape(14.dp),
                modifier = Modifier
                    .weight(1f)
                    .testTag("studio_lookup_input")
            )
            FilledTonalButton(
                onClick = { onLookup(query, contextSnippet) },
                enabled = query.isNotBlank() && lookupState !is AiTaskState.Loading,
                contentPadding = PaddingValues(horizontal = 14.dp, vertical = 14.dp),
                modifier = Modifier.testTag("studio_lookup_submit_button")
            ) {
                Icon(Icons.Default.Search, contentDescription = "Translate query", modifier = Modifier.size(20.dp))
            }
        }

        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalAlignment = Alignment.CenterVertically
        ) {
            AssistChip(
                onClick = onToggleEngine,
                label = {
                    Text(
                        if (translationMode == "book-ai") "Engine: Book-Grade AI"
                        else "Engine: Instant Offline Dict"
                    )
                },
                leadingIcon = {
                    Icon(
                        if (translationMode == "book-ai") Icons.Default.AutoAwesome else Icons.Default.OfflinePin,
                        contentDescription = null,
                        modifier = Modifier.size(16.dp)
                    )
                },
                modifier = Modifier.testTag("lookup_engine_toggle_chip")
            )
            TextButton(onClick = { showContextField = !showContextField }) {
                Text(if (showContextField) "Hide Context" else "+ Context")
            }
        }

        AnimatedVisibility(visible = showContextField) {
            OutlinedTextField(
                value = contextSnippet,
                onValueChange = { contextSnippet = it },
                label = { Text("Surrounding sentence (optional)") },
                maxLines = 2,
                shape = RoundedCornerShape(12.dp),
                modifier = Modifier.fillMaxWidth()
            )
        }

        when (lookupState) {
            is AiTaskState.Loading -> AiLoadingBanner("Translating in ${LanguageRegistry.displayName(targetLanguage)}...")
            is AiTaskState.Error -> AiErrorCard(
                message = lookupState.message,
                onRetry = {
                    if (translationMode == "basic") onToggleEngine()
                    onLookup(query, contextSnippet)
                }
            )
            AiTaskState.Idle -> Unit
        }

        if (activeLookup != null) {
            val isRtl = LanguageRegistry.isRtl(activeLookup.targetLanguage)
            val isSaved = activeLookup.queryText.lowercase() in savedWordSet

            Card(
                shape = RoundedCornerShape(18.dp),
                colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surfaceContainerLow),
                modifier = Modifier
                    .fillMaxWidth()
                    .testTag("active_lookup_card")
            ) {
                Column(
                    modifier = Modifier.padding(14.dp),
                    verticalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Column(modifier = Modifier.weight(1f)) {
                            Text(
                                text = activeLookup.queryText,
                                style = MaterialTheme.typography.titleMedium,
                                color = MaterialTheme.colorScheme.primary
                            )
                            Text(
                                text = "${LanguageRegistry.shortPillCode(activeLookup.sourceLanguage)} → ${LanguageRegistry.shortPillCode(activeLookup.targetLanguage)} • ${activeLookup.engineLabel}" +
                                    if (activeLookup.latencyMs > 0) " (${activeLookup.latencyMs}ms)" else "",
                                style = MaterialTheme.typography.labelSmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant
                            )
                        }
                        Row {
                            IconButton(onClick = { onSpeakSource(activeLookup.queryText, activeLookup.sourceLanguage) }) {
                                Icon(Icons.AutoMirrored.Filled.VolumeUp, contentDescription = "Listen source", modifier = Modifier.size(19.dp))
                            }
                            IconButton(onClick = {
                                clipboard.setText(AnnotatedString(activeLookup.translatedText))
                                onCopyNotice("Copied translation")
                            }) {
                                Icon(Icons.Default.ContentCopy, contentDescription = "Copy translation", modifier = Modifier.size(18.dp))
                            }
                        }
                    }

                    // QC status pill if reviewed
                    activeLookup.qcRecord?.let { qc ->
                        val scoreTxt = qc.scoreResult?.score?.let { "QC $it/100" } ?: "QC: ${qc.reviewStatus}"
                        Surface(
                            color = if (qc.approved) MasteryEmerald.copy(alpha = 0.16f)
                            else MaterialTheme.colorScheme.secondaryContainer.copy(alpha = 0.7f),
                            shape = RoundedCornerShape(8.dp)
                        ) {
                            Text(
                                text = buildString {
                                    append(scoreTxt)
                                    if (qc.approved) append(" • Approved")
                                    if (qc.locked) append(" • Locked")
                                },
                                style = MaterialTheme.typography.labelSmall,
                                color = if (qc.approved) MasteryEmerald else MaterialTheme.colorScheme.onSecondaryContainer,
                                modifier = Modifier.padding(horizontal = 8.dp, vertical = 3.dp)
                            )
                        }
                    }

                    CompositionLocalProvider(
                        LocalLayoutDirection provides if (isRtl) LayoutDirection.Rtl else LayoutDirection.Ltr
                    ) {
                        Text(
                            text = activeLookup.translatedText,
                            style = resolvedBodyStyle,
                            color = MaterialTheme.colorScheme.onSurface,
                            modifier = Modifier.fillMaxWidth()
                        )
                    }

                    if (activeLookup.coreMeanings.isNotEmpty()) {
                        FlowRow(
                            horizontalArrangement = Arrangement.spacedBy(6.dp),
                            verticalArrangement = Arrangement.spacedBy(4.dp)
                        ) {
                            activeLookup.coreMeanings.forEach { m ->
                                Surface(
                                    color = MaterialTheme.colorScheme.primaryContainer.copy(alpha = 0.6f),
                                    shape = RoundedCornerShape(8.dp)
                                ) {
                                    Text(
                                        text = m,
                                        style = BanglaCaptionStyle.copy(fontFamily = resolvedBanglaFont),
                                        modifier = Modifier.padding(horizontal = 8.dp, vertical = 3.dp)
                                    )
                                }
                            }
                        }
                    }

                    if (activeLookup.literaryNote.isNotBlank()) {
                        Text(
                            text = activeLookup.literaryNote,
                            style = BanglaCaptionStyle.copy(fontFamily = resolvedBanglaFont),
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                    }

                    FlowRow(
                        horizontalArrangement = Arrangement.spacedBy(8.dp),
                        verticalArrangement = Arrangement.spacedBy(6.dp)
                    ) {
                        FilledTonalButton(
                            onClick = { onSpeakTarget(activeLookup.translatedText, activeLookup.targetLanguage) },
                            contentPadding = PaddingValues(horizontal = 12.dp, vertical = 6.dp)
                        ) {
                            Icon(Icons.AutoMirrored.Filled.VolumeUp, contentDescription = null, modifier = Modifier.size(16.dp))
                            Spacer(Modifier.width(4.dp))
                            Text("Listen")
                        }
                        OutlinedButton(
                            onClick = onSimplify,
                            contentPadding = PaddingValues(horizontal = 12.dp, vertical = 6.dp),
                            modifier = Modifier.testTag("simplify_lookup_button")
                        ) {
                            Text("আরও সহজ (Simplify)")
                        }
                        FilledTonalButton(
                            onClick = onSaveActive,
                            contentPadding = PaddingValues(horizontal = 12.dp, vertical = 6.dp),
                            modifier = Modifier.testTag("save_active_lookup_button")
                        ) {
                            if (isSaved) {
                                Icon(Icons.Default.Check, contentDescription = null, modifier = Modifier.size(16.dp))
                                Spacer(Modifier.width(4.dp))
                                Text("Saved")
                            } else {
                                Text("Save Word")
                            }
                        }
                    }
                }
            }
        }

        if (recentLookups.isNotEmpty()) {
            Text(
                text = "Recent Lookups (${recentLookups.size})",
                style = MaterialTheme.typography.labelLarge,
                color = MaterialTheme.colorScheme.onSurfaceVariant
            )
            recentLookups.take(8).forEach { hist ->
                Surface(
                    color = MaterialTheme.colorScheme.surfaceContainerLowest,
                    shape = RoundedCornerShape(12.dp),
                    modifier = Modifier
                        .fillMaxWidth()
                        .clickable { onSelectHistory(hist) }
                ) {
                    Row(
                        modifier = Modifier.padding(horizontal = 12.dp, vertical = 8.dp),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Column(modifier = Modifier.weight(1f)) {
                            Text(hist.queryText, style = MaterialTheme.typography.bodyMedium, maxLines = 1)
                            Text(
                                text = hist.translatedText,
                                style = BanglaCaptionStyle,
                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                                maxLines = 1
                            )
                        }
                        Text(
                            text = "${hist.sourceLanguage.uppercase()}→${hist.targetLanguage.uppercase()}",
                            style = MaterialTheme.typography.labelSmall,
                            color = MaterialTheme.colorScheme.primary
                        )
                    }
                }
            }
        }
    }
}

/**
 * Tab 1: Page AI Studio (পৃষ্ঠা AI) with 3 modes:
 * 0 = Full Page Translate (পুরো পৃষ্ঠা)
 * 1 = Key/Hard Words (কঠিন শব্দ)
 * 2 = Single-Page Summary (একক সারাংশ) with Concise/Detailed depth, Mood, Key Concepts, Prev/Next navigation.
 */
@OptIn(ExperimentalLayoutApi::class)
@Composable
fun PageAiStudioTab(
    currentPage: Int,
    totalPages: Int,
    selectedTone: String,
    targetLanguage: String,
    summaryDepth: String,
    bnFontSize: Int,
    bnLineHeightMultiplier: Float = 1.6f,
    bnFontFamily: String = "sans",
    pageCache: PageAiCacheEntity?,
    summaryCache: PageAiCacheEntity?,
    translationState: AiTaskState,
    streamingPageTranslation: String = "",
    summaryState: AiTaskState,
    savedWordSet: Set<String>,
    ttsState: TtsPlaybackState,
    onSelectTone: (String) -> Unit,
    onSelectSummaryDepth: (String) -> Unit,
    onAdjustFontSize: (Int) -> Unit,
    onToggleBnFontFamily: () -> Unit = {},
    onCycleBnLineHeight: () -> Unit = {},
    onTranslate: (Boolean) -> Unit,
    onSummarize: (Boolean) -> Unit,
    onSaveWord: (SuggestedWord) -> Unit,
    onSpeakTarget: (String, String) -> Unit,
    onSpeakSource: (String, String) -> Unit,
    onStopAudio: () -> Unit,
    onChangeSpeed: (Float) -> Unit,
    onGoToPage: (Int) -> Unit,
    onCopyNotice: (String) -> Unit,
    activeReadAlongSentenceText: String = "",
    onStartReadAlong: () -> Unit = {},
    onShareQuoteCard: (sourceQuote: String, banglaQuote: String) -> Unit = { _, _ -> }
) {
    var mode by remember { mutableIntStateOf(0) } // 0=Full Page, 1=Hard Words, 2=Summary
    val clipboard = LocalClipboardManager.current
    val isRtl = LanguageRegistry.isRtl(targetLanguage)
    var showSourceText by remember { mutableStateOf(false) }
    val resolvedBanglaFont = com.example.ui.theme.resolveBanglaFontFamily(bnFontFamily)
    val readingConfig = com.example.ui.theme.LocalBanglaReadingConfig.current
    val resolvedBodyStyle = readingConfig.toBodyTextStyle(
        overrideFontSizeSp = bnFontSize,
        overrideLineHeightMultiplier = bnLineHeightMultiplier,
        overrideFontFamilyKey = bnFontFamily
    )

    Column(
        modifier = Modifier
            .fillMaxSize()
            .verticalScroll(rememberScrollState())
            .padding(14.dp),
        verticalArrangement = Arrangement.spacedBy(10.dp)
    ) {
        // 3 Page AI Mode chips
        FlowRow(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.spacedBy(6.dp),
            verticalArrangement = Arrangement.spacedBy(4.dp)
        ) {
            FilterChip(
                selected = mode == 0,
                onClick = { mode = 0 },
                label = { Text("পুরো পৃষ্ঠা", style = BanglaCaptionStyle, maxLines = 1, softWrap = false) },
                modifier = Modifier.testTag("page_ai_mode_translate")
            )
            FilterChip(
                selected = mode == 1,
                onClick = { mode = 1 },
                label = { Text("কঠিন শব্দ", style = BanglaCaptionStyle, maxLines = 1, softWrap = false) },
                modifier = Modifier.testTag("page_ai_mode_words")
            )
            FilterChip(
                selected = mode == 2,
                onClick = { mode = 2 },
                label = { Text("সারাংশ", style = BanglaCaptionStyle, maxLines = 1, softWrap = false) },
                modifier = Modifier.testTag("page_ai_mode_summary")
            )
        }

        // Bangla Typography Controls Bar (Font Size A-/A+, Sans/Serif toggle, Line Height 1.4x/1.6x/1.85x)
        FlowRow(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.spacedBy(6.dp),
            verticalArrangement = Arrangement.spacedBy(4.dp)
        ) {
            AssistChip(
                onClick = { onAdjustFontSize(-1) },
                label = { Text("A-", maxLines = 1, softWrap = false) },
                modifier = Modifier.testTag("reader_bn_font_decrease")
            )
            AssistChip(
                onClick = { onAdjustFontSize(1) },
                label = { Text("A+ (${bnFontSize}sp)", maxLines = 1, softWrap = false) },
                modifier = Modifier.testTag("reader_bn_font_increase")
            )
            FilterChip(
                selected = bnFontFamily.equals("serif", ignoreCase = true),
                onClick = onToggleBnFontFamily,
                label = {
                    Text(
                        text = if (bnFontFamily.equals("serif", ignoreCase = true)) "Serif • সেরিফ" else "Sans • স্যান্স",
                        style = BanglaCaptionStyle.copy(fontFamily = resolvedBanglaFont),
                        maxLines = 1,
                        softWrap = false
                    )
                },
                modifier = Modifier.testTag("reader_bn_font_family_toggle")
            )
            AssistChip(
                onClick = onCycleBnLineHeight,
                label = {
                    val lhText = when {
                        bnLineHeightMultiplier < 1.5f -> "1.4x Line"
                        bnLineHeightMultiplier < 1.75f -> "1.6x Line"
                        else -> "1.85x Line"
                    }
                    Text(lhText, maxLines = 1, softWrap = false)
                },
                modifier = Modifier.testTag("reader_bn_line_height_toggle")
            )
        }

        when (mode) {
            0 -> {
                // Tone register chips
                Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                    listOf("literary" to "সাহিত্যিক", "modern" to "আধুনিক", "academic" to "একাডেমিক")
                        .forEach { (key, label) ->
                            FilterChip(
                                selected = selectedTone == key,
                                onClick = { onSelectTone(key) },
                                label = { Text(label, style = BanglaCaptionStyle) },
                                modifier = Modifier.testTag("tone_chip_$key")
                            )
                        }
                }

                val hasTranslation = !pageCache?.banglaTranslation.isNullOrBlank()
                when {
                    translationState is AiTaskState.Loading && streamingPageTranslation.isNotBlank() -> {
                        val liveParagraphs = streamingPageTranslation
                            .replace("\r\n", "\n")
                            .split(Regex("\\n\\s*\\n+"))
                            .map { it.trim() }
                            .filter { it.isNotBlank() }
                        AiLoadingBanner("লাইভ অনুবাদ আসছে...")
                        Column(
                            modifier = Modifier
                                .fillMaxWidth()
                                .testTag("page_ai_streaming_translation"),
                            verticalArrangement = Arrangement.spacedBy(readingConfig.paragraphSpacing)
                        ) {
                            (if (liveParagraphs.isNotEmpty()) liveParagraphs else listOf(streamingPageTranslation)).forEach { para ->
                                Text(
                                    text = para,
                                    style = resolvedBodyStyle,
                                    color = MaterialTheme.colorScheme.onSurface
                                )
                            }
                        }
                    }
                    translationState is AiTaskState.Loading -> AiLoadingBanner("Crafting ${LanguageRegistry.displayName(targetLanguage)} translation...")
                    translationState is AiTaskState.Error -> AiErrorCard(translationState.message) { onTranslate(true) }
                    !hasTranslation -> {
                        Surface(
                            color = MaterialTheme.colorScheme.surfaceContainerLow,
                            shape = RoundedCornerShape(16.dp),
                            modifier = Modifier.fillMaxWidth()
                        ) {
                            Column(
                                modifier = Modifier.padding(16.dp),
                                verticalArrangement = Arrangement.spacedBy(8.dp)
                            ) {
                                Text(
                                    text = "Full-Page Literary Translation (${LanguageRegistry.displayName(targetLanguage)})",
                                    style = MaterialTheme.typography.titleSmall
                                )
                                Text(
                                    text = "Translates text and scanned PDFs with narrative continuity and glossary adherence. Cached offline in Room.",
                                    style = MaterialTheme.typography.bodySmall,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant
                                )
                                Button(
                                    onClick = { onTranslate(false) },
                                    modifier = Modifier
                                        .fillMaxWidth()
                                        .testTag("translate_page_button")
                                ) {
                                    Icon(Icons.Default.Translate, contentDescription = null, modifier = Modifier.size(18.dp))
                                    Spacer(Modifier.width(6.dp))
                                    Text("Translate Page ${currentPage + 1}")
                                }
                            }
                        }
                    }
                    else -> {
                        val cache = pageCache
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.SpaceBetween,
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(4.dp)) {
                                Icon(Icons.Default.OfflinePin, contentDescription = null, tint = MaterialTheme.colorScheme.primary, modifier = Modifier.size(16.dp))
                                Text("Cached Offline", style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.primary)
                            }
                            Row(verticalAlignment = Alignment.CenterVertically) {
                                IconButton(
                                    onClick = {
                                        val src = cache.englishExcerpt.trim().take(260)
                                        val bn = cache.banglaTranslation.trim().take(300)
                                        onShareQuoteCard(src.ifBlank { bn }, bn)
                                    },
                                    modifier = Modifier.testTag("page_ai_quote_card_button")
                                ) {
                                    Icon(
                                        Icons.Default.FormatQuote,
                                        contentDescription = "Create quote card",
                                        tint = MaterialTheme.colorScheme.primary,
                                        modifier = Modifier.size(19.dp)
                                    )
                                }
                                IconButton(onClick = {
                                    clipboard.setText(AnnotatedString(cache.banglaTranslation))
                                    onCopyNotice("Copied page translation")
                                }) {
                                    Icon(Icons.Default.ContentCopy, contentDescription = "Copy page translation", modifier = Modifier.size(18.dp))
                                }
                                TextButton(onClick = { onTranslate(true) }) {
                                    Icon(Icons.Default.Refresh, contentDescription = null, modifier = Modifier.size(16.dp))
                                    Spacer(Modifier.width(4.dp))
                                    Text("Refresh")
                                }
                            }
                        }

                        MultilingualAudioControlBar(
                            ttsState = ttsState,
                            targetLanguage = targetLanguage,
                            onPlay = { onStartReadAlong() },
                            onStop = onStopAudio,
                            onChangeSpeed = onChangeSpeed
                        )

                        CompositionLocalProvider(
                            LocalLayoutDirection provides if (isRtl) LayoutDirection.Rtl else LayoutDirection.Ltr
                        ) {
                            val highlightBg = MaterialTheme.colorScheme.secondaryContainer.copy(alpha = 0.85f)
                            val highlightFg = MaterialTheme.colorScheme.onSecondaryContainer
                            val annotatedTranslation = remember(cache.banglaTranslation, activeReadAlongSentenceText, highlightBg, highlightFg) {
                                val full = cache.banglaTranslation
                                val needle = activeReadAlongSentenceText.trim()
                                val startIdx = if (needle.isNotBlank()) full.indexOf(needle) else -1
                                if (startIdx >= 0) {
                                    androidx.compose.ui.text.buildAnnotatedString {
                                        append(full)
                                        addStyle(
                                            style = androidx.compose.ui.text.SpanStyle(
                                                background = highlightBg,
                                                color = highlightFg,
                                                fontWeight = androidx.compose.ui.text.font.FontWeight.SemiBold
                                            ),
                                            start = startIdx,
                                            end = (startIdx + needle.length).coerceAtMost(full.length)
                                        )
                                    }
                                } else {
                                    AnnotatedString(full)
                                }
                            }
                            Text(
                                text = annotatedTranslation,
                                style = resolvedBodyStyle,
                                color = MaterialTheme.colorScheme.onSurface,
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .testTag("page_ai_translated_body_text")
                            )
                        }

                        if (cache.literaryNotes.isNotBlank()) {
                            Surface(
                                color = MaterialTheme.colorScheme.tertiaryContainer.copy(alpha = 0.55f),
                                shape = RoundedCornerShape(14.dp),
                                modifier = Modifier.fillMaxWidth()
                            ) {
                                Column(modifier = Modifier.padding(12.dp), verticalArrangement = Arrangement.spacedBy(4.dp)) {
                                    Text("সাহিত্যিক টীকা • Literary Notes", style = MaterialTheme.typography.labelLarge)
                                    Text(cache.literaryNotes, style = BanglaCaptionStyle.copy(fontFamily = resolvedBanglaFont))
                                }
                            }
                        }

                        if (cache.englishExcerpt.isNotBlank()) {
                            TextButton(onClick = { showSourceText = !showSourceText }) {
                                Text(if (showSourceText) "Hide Extracted Source Text" else "Show Extracted Source Text")
                            }
                            AnimatedVisibility(visible = showSourceText) {
                                Surface(
                                    color = MaterialTheme.colorScheme.surfaceContainerLow,
                                    shape = RoundedCornerShape(12.dp),
                                    modifier = Modifier.fillMaxWidth()
                                ) {
                                    Text(
                                        text = cache.englishExcerpt,
                                        style = MaterialTheme.typography.bodySmall,
                                        modifier = Modifier.padding(12.dp)
                                    )
                                }
                            }
                        }
                    }
                }
            }

            1 -> {
                val suggestedWords = remember(pageCache?.suggestedWordsJson) {
                    BoiPokaAiRepository.parseSuggestedWords(pageCache?.suggestedWordsJson.orEmpty())
                }
                if (suggestedWords.isEmpty()) {
                    Surface(
                        color = MaterialTheme.colorScheme.surfaceContainerLow,
                        shape = RoundedCornerShape(16.dp),
                        modifier = Modifier.fillMaxWidth()
                    ) {
                        Column(modifier = Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                            Text("Extract Key & Difficult Words", style = MaterialTheme.typography.titleSmall)
                            Text(
                                text = "Translate this page to extract 4–6 notable words with contextual ${LanguageRegistry.displayName(targetLanguage)} meanings ready to save to your Wordbook.",
                                style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant
                            )
                            Button(onClick = {
                                mode = 0
                                onTranslate(false)
                            }) {
                                Text("Analyze Page ${currentPage + 1}")
                            }
                        }
                    }
                } else {
                    suggestedWords.forEach { item ->
                        val isSaved = item.word.lowercase() in savedWordSet
                        Card(
                            shape = RoundedCornerShape(14.dp),
                            colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surfaceContainerLow),
                            modifier = Modifier.fillMaxWidth()
                        ) {
                            Column(modifier = Modifier.padding(12.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                                Row(
                                    modifier = Modifier.fillMaxWidth(),
                                    horizontalArrangement = Arrangement.SpaceBetween,
                                    verticalAlignment = Alignment.CenterVertically
                                ) {
                                    Column(modifier = Modifier.weight(1f)) {
                                        Text("${item.word} ${if (item.partOfSpeech.isNotBlank()) "(${item.partOfSpeech})" else ""}", style = MaterialTheme.typography.titleMedium, color = MaterialTheme.colorScheme.primary)
                                        if (item.pronunciation.isNotBlank()) {
                                            Text("/${item.pronunciation}/", style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                                        }
                                    }
                                    Row(verticalAlignment = Alignment.CenterVertically) {
                                        IconButton(onClick = { onSpeakSource(item.word, "kw_src_${item.word}") }) {
                                            Icon(Icons.AutoMirrored.Filled.VolumeUp, contentDescription = "Listen word", modifier = Modifier.size(18.dp))
                                        }
                                        FilledTonalButton(
                                            onClick = { onSaveWord(item) },
                                            contentPadding = PaddingValues(horizontal = 10.dp, vertical = 4.dp)
                                        ) {
                                            Text(if (isSaved) "Saved" else "Save")
                                        }
                                    }
                                }
                                Text(item.banglaMeaning, style = resolvedBodyStyle)
                                if (item.literaryNote.isNotBlank()) {
                                    Text(item.literaryNote, style = BanglaCaptionStyle.copy(fontFamily = resolvedBanglaFont), color = MaterialTheme.colorScheme.onSurfaceVariant)
                                }
                            }
                        }
                    }
                }
            }

            2 -> {
                // Single-Page Summary with Concise / Detailed toggle + Prev/Next page buttons
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                        FilterChip(
                            selected = summaryDepth == "concise",
                            onClick = { onSelectSummaryDepth("concise") },
                            label = { Text("সংক্ষিপ্ত", style = BanglaCaptionStyle) },
                            modifier = Modifier.testTag("summary_depth_concise")
                        )
                        FilterChip(
                            selected = summaryDepth == "detailed",
                            onClick = { onSelectSummaryDepth("detailed") },
                            label = { Text("বিস্তারিত", style = BanglaCaptionStyle) },
                            modifier = Modifier.testTag("summary_depth_detailed")
                        )
                    }
                    Row {
                        IconButton(
                            onClick = { onGoToPage(currentPage - 1) },
                            enabled = currentPage > 0
                        ) {
                            Icon(Icons.AutoMirrored.Filled.KeyboardArrowLeft, contentDescription = "Previous page summary")
                        }
                        IconButton(
                            onClick = { onGoToPage(currentPage + 1) },
                            enabled = currentPage < totalPages - 1
                        ) {
                            Icon(Icons.AutoMirrored.Filled.KeyboardArrowRight, contentDescription = "Next page summary")
                        }
                    }
                }

                val cachedSummary = summaryCache
                val hasSummary = cachedSummary != null && cachedSummary.summaryBangla.isNotBlank()
                when {
                    summaryState is AiTaskState.Loading -> AiLoadingBanner("Generating $summaryDepth page summary...")
                    summaryState is AiTaskState.Error -> AiErrorCard(summaryState.message) { onSummarize(true) }
                    !hasSummary || cachedSummary.summaryDepth != summaryDepth -> {
                        Surface(
                            color = MaterialTheme.colorScheme.surfaceContainerLow,
                            shape = RoundedCornerShape(16.dp),
                            modifier = Modifier.fillMaxWidth()
                        ) {
                            Column(modifier = Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                                Text("Single-Page Insight (${summaryDepth.replaceFirstChar { it.uppercase() }})", style = MaterialTheme.typography.titleSmall)
                                Text(
                                    text = "Distill Page ${currentPage + 1} into a headline, mood tag, key concepts, and takeaways in ${LanguageRegistry.displayName(targetLanguage)}.",
                                    style = MaterialTheme.typography.bodySmall,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant
                                )
                                Button(
                                    onClick = { onSummarize(true) },
                                    modifier = Modifier
                                        .fillMaxWidth()
                                        .testTag("summarize_page_button")
                                ) {
                                    Icon(Icons.Default.Summarize, contentDescription = null, modifier = Modifier.size(18.dp))
                                    Spacer(Modifier.width(6.dp))
                                    Text("Summarize Page ${currentPage + 1}")
                                }
                            }
                        }
                    }
                    else -> {
                        val cache = cachedSummary
                        val keyPoints = remember(cache.keyPointsJson) { BoiPokaAiRepository.parseKeyPoints(cache.keyPointsJson) }
                        val concepts = remember(cache.keyConceptsJson) { BoiPokaAiRepository.parseKeyPoints(cache.keyConceptsJson) }

                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.SpaceBetween,
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            if (cache.summaryMood.isNotBlank()) {
                                Surface(color = MaterialTheme.colorScheme.secondaryContainer, shape = RoundedCornerShape(50)) {
                                    Text(
                                        text = "Mood: ${cache.summaryMood}",
                                        style = MaterialTheme.typography.labelSmall,
                                        color = MaterialTheme.colorScheme.onSecondaryContainer,
                                        modifier = Modifier.padding(horizontal = 10.dp, vertical = 4.dp)
                                    )
                                }
                            } else {
                                Spacer(Modifier.width(1.dp))
                            }
                            Row {
                                IconButton(onClick = {
                                    clipboard.setText(AnnotatedString("${cache.summaryHeadline}\n\n${cache.summaryBangla}"))
                                    onCopyNotice("Copied page summary")
                                }) {
                                    Icon(Icons.Default.ContentCopy, contentDescription = "Copy summary", modifier = Modifier.size(18.dp))
                                }
                                TextButton(onClick = { onSummarize(true) }) {
                                    Icon(Icons.Default.Refresh, contentDescription = null, modifier = Modifier.size(16.dp))
                                    Spacer(Modifier.width(4.dp))
                                    Text("Refresh")
                                }
                            }
                        }

                        MultilingualAudioControlBar(
                            ttsState = ttsState,
                            targetLanguage = targetLanguage,
                            onPlay = { onSpeakTarget("${cache.summaryHeadline}. ${cache.summaryBangla}", "page_sum_$currentPage") },
                            onStop = onStopAudio,
                            onChangeSpeed = onChangeSpeed
                        )

                        if (cache.summaryHeadline.isNotBlank()) {
                            Text(
                                text = cache.summaryHeadline,
                                style = BanglaHeadlineStyle.copy(fontFamily = resolvedBanglaFont),
                                color = MaterialTheme.colorScheme.primary
                            )
                        }

                        CompositionLocalProvider(
                            LocalLayoutDirection provides if (isRtl) LayoutDirection.Rtl else LayoutDirection.Ltr
                        ) {
                            Text(
                                text = cache.summaryBangla,
                                style = resolvedBodyStyle,
                                modifier = Modifier.fillMaxWidth()
                            )
                        }

                        if (concepts.isNotEmpty()) {
                            FlowRow(horizontalArrangement = Arrangement.spacedBy(6.dp), verticalArrangement = Arrangement.spacedBy(4.dp)) {
                                concepts.forEach { concept ->
                                    Surface(color = MaterialTheme.colorScheme.primaryContainer.copy(alpha = 0.55f), shape = RoundedCornerShape(8.dp)) {
                                        Text(concept, style = MaterialTheme.typography.labelSmall, modifier = Modifier.padding(horizontal = 8.dp, vertical = 4.dp))
                                    }
                                }
                            }
                        }

                        if (keyPoints.isNotEmpty()) {
                            Surface(
                                color = MaterialTheme.colorScheme.surfaceContainerLow,
                                shape = RoundedCornerShape(14.dp),
                                modifier = Modifier.fillMaxWidth()
                            ) {
                                Column(modifier = Modifier.padding(12.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                                    Text("মূল দিকসমূহ • Key Takeaways", style = MaterialTheme.typography.labelLarge, color = MaterialTheme.colorScheme.primary)
                                    keyPoints.forEach { pt ->
                                        Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                                            Text("•", color = MaterialTheme.colorScheme.secondary, fontWeight = FontWeight.Bold)
                                            Text(pt, style = BanglaCaptionStyle.copy(fontFamily = resolvedBanglaFont))
                                        }
                                    }
                                }
                            }
                        }

                        if (cache.englishTakeaway.isNotBlank()) {
                            Text(
                                text = "English Gist: ${cache.englishTakeaway}",
                                style = MaterialTheme.typography.bodySmall,
                                fontStyle = FontStyle.Italic,
                                color = MaterialTheme.colorScheme.onSurfaceVariant
                            )
                        }
                    }
                }
            }
        }
    }
}

/**
 * Tab 2: Translation Quality Control (TQC) & Document Glossary (মান যাচাই ও গ্লসারি).
 */
@OptIn(ExperimentalLayoutApi::class)
@Composable
fun QcGlossaryStudioTab(
    enableAsyncQc: Boolean,
    translationProfile: String,
    qcReviewing: Boolean,
    activeQc: QcRecord?,
    glossaryTerms: List<GlossaryEntity>,
    onToggleAsyncQc: (Boolean) -> Unit,
    onSelectProfile: (String) -> Unit,
    onAcceptQc: () -> Unit,
    onRejectQc: () -> Unit,
    onUseVariant: (String) -> Unit,
    onSaveManualEdit: (String) -> Unit,
    onToggleApprove: () -> Unit,
    onToggleLock: () -> Unit,
    onRetryQc: () -> Unit,
    onAddGlossary: (String, String, String, Boolean, Boolean) -> Unit,
    onToggleGlossaryApprove: (GlossaryEntity) -> Unit,
    onToggleGlossaryLock: (GlossaryEntity) -> Unit,
    onDeleteGlossary: (GlossaryEntity) -> Unit,
    onExportGlossaryJson: () -> String,
    onCopyNotice: (String) -> Unit
) {
    val clipboard = LocalClipboardManager.current
    var manualDraft by remember(activeQc?.sourceText) { mutableStateOf(activeQc?.displayTranslation().orEmpty()) }
    var srcTerm by remember { mutableStateOf("") }
    var tgtTerm by remember { mutableStateOf("") }
    var termNotes by remember { mutableStateOf("") }
    var isGlobal by remember { mutableStateOf(false) }

    Column(
        modifier = Modifier
            .fillMaxSize()
            .verticalScroll(rememberScrollState())
            .padding(14.dp),
        verticalArrangement = Arrangement.spacedBy(12.dp)
    ) {
        // Auto-QC & Profile controls
        Surface(
            color = MaterialTheme.colorScheme.surfaceContainerLow,
            shape = RoundedCornerShape(16.dp),
            modifier = Modifier.fillMaxWidth()
        ) {
            Column(modifier = Modifier.padding(12.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Column(modifier = Modifier.weight(1f)) {
                        Text("Background Quality Auditor (TQC)", style = MaterialTheme.typography.titleSmall)
                        Text("10-criteria review (max 1 auto pass)", style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                    }
                    Switch(
                        checked = enableAsyncQc,
                        onCheckedChange = onToggleAsyncQc,
                        modifier = Modifier.testTag("tqc_auto_switch")
                    )
                }
                Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                    listOf("literary" to "Literary", "high_accuracy" to "High Accuracy", "standard" to "Standard")
                        .forEach { (key, label) ->
                            FilterChip(
                                selected = translationProfile == key,
                                onClick = { onSelectProfile(key) },
                                label = { Text(label, style = MaterialTheme.typography.labelSmall) },
                                modifier = Modifier.testTag("profile_chip_$key")
                            )
                        }
                }
            }
        }

        // Active TQC Audit Card
        Card(
            shape = RoundedCornerShape(16.dp),
            colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surfaceContainerLow),
            modifier = Modifier.fillMaxWidth()
        ) {
            Column(modifier = Modifier.padding(14.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                        Icon(Icons.Default.VerifiedUser, contentDescription = null, tint = MaterialTheme.colorScheme.primary, modifier = Modifier.size(18.dp))
                        Text("Translation Quality Control", style = MaterialTheme.typography.titleSmall)
                    }
                    if (qcReviewing) {
                        CircularProgressIndicator(modifier = Modifier.size(16.dp), strokeWidth = 2.dp)
                    }
                }

                if (activeQc == null) {
                    Text(
                        text = "Look up any word or passage in the খুঁজুন (Lookup) tab to run an evidence-based quality audit here.",
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                } else {
                    val scoreRes = activeQc.scoreResult
                    if (scoreRes != null) {
                        val scoreDisplay = scoreRes.score?.let { "$it / 100 • ${scoreRes.label}" } ?: scoreRes.label
                        Text(
                            text = scoreDisplay,
                            style = MaterialTheme.typography.titleMedium,
                            color = when {
                                scoreRes.score == null -> MaterialTheme.colorScheme.onSurfaceVariant
                                scoreRes.score >= 88 -> MasteryEmerald
                                scoreRes.score >= 72 -> MasteryAmber
                                else -> MaterialTheme.colorScheme.error
                            }
                        )
                        Text(
                            text = QUALITY_DISCLAIMER,
                            style = MaterialTheme.typography.labelSmall,
                            fontStyle = FontStyle.Italic,
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                        val b = scoreRes.breakdown
                        listOf(
                            "Meaning (35%)" to b.meaningAccuracy,
                            "Context (25%)" to b.contextualAccuracy,
                            "Fluency (20%)" to b.grammarFluency,
                            "Terminology (10%)" to b.terminologyConsistency,
                            "Completeness (10%)" to b.completeness
                        ).forEach { (label, value) ->
                            Row(
                                modifier = Modifier.fillMaxWidth(),
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.spacedBy(8.dp)
                            ) {
                                Text(label, style = MaterialTheme.typography.labelSmall, modifier = Modifier.width(116.dp))
                                LinearProgressIndicator(
                                    progress = { (value ?: 0) / 100f },
                                    modifier = Modifier.weight(1f)
                                )
                                Text(value?.toString() ?: "—", style = MaterialTheme.typography.labelSmall, modifier = Modifier.width(28.dp))
                            }
                        }
                    }

                    if (activeQc.reviewedTranslation.isNotBlank()) {
                        Surface(
                            color = MaterialTheme.colorScheme.surface,
                            shape = RoundedCornerShape(12.dp),
                            modifier = Modifier.fillMaxWidth()
                        ) {
                            Column(modifier = Modifier.padding(10.dp), verticalArrangement = Arrangement.spacedBy(4.dp)) {
                                Text("Initial: ${activeQc.initialTranslation}", style = BanglaCaptionStyle)
                                Text("Reviewed: ${activeQc.reviewedTranslation}", style = BanglaCaptionStyle, color = MaterialTheme.colorScheme.primary)
                                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                                    FilledTonalButton(onClick = onAcceptQc, contentPadding = PaddingValues(horizontal = 10.dp, vertical = 4.dp)) {
                                        Text("Accept")
                                    }
                                    OutlinedButton(onClick = onRejectQc, contentPadding = PaddingValues(horizontal = 10.dp, vertical = 4.dp)) {
                                        Text("Keep Initial")
                                    }
                                }
                            }
                        }
                    }

                    if (activeQc.notes.isNotEmpty()) {
                        activeQc.notes.forEach { note ->
                            Text("• $note", style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                        }
                    }

                    // Manual edit + Approve / Lock / Re-review controls
                    OutlinedTextField(
                        value = manualDraft,
                        onValueChange = { manualDraft = it },
                        label = { Text("Manual Override (Human Edit)") },
                        maxLines = 3,
                        shape = RoundedCornerShape(12.dp),
                        modifier = Modifier.fillMaxWidth()
                    )

                    FlowRow(horizontalArrangement = Arrangement.spacedBy(6.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                        FilledTonalButton(
                            onClick = { onSaveManualEdit(manualDraft) },
                            contentPadding = PaddingValues(horizontal = 10.dp, vertical = 6.dp)
                        ) { Text("Save Edit") }
                        OutlinedButton(
                            onClick = onToggleApprove,
                            contentPadding = PaddingValues(horizontal = 10.dp, vertical = 6.dp)
                        ) {
                            Icon(Icons.Default.CheckCircle, contentDescription = null, modifier = Modifier.size(16.dp))
                            Spacer(Modifier.width(4.dp))
                            Text(if (activeQc.approved) "Approved" else "Approve")
                        }
                        OutlinedButton(
                            onClick = onToggleLock,
                            contentPadding = PaddingValues(horizontal = 10.dp, vertical = 6.dp)
                        ) {
                            Icon(if (activeQc.locked) Icons.Default.Lock else Icons.Default.LockOpen, contentDescription = null, modifier = Modifier.size(16.dp))
                            Spacer(Modifier.width(4.dp))
                            Text(if (activeQc.locked) "Locked" else "Lock")
                        }
                        TextButton(onClick = onRetryQc, enabled = !qcReviewing && !activeQc.locked) {
                            Text("Re-review")
                        }
                    }
                    if (activeQc.manualTranslation.isNotBlank()) {
                        Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                            listOf("initial" to "Initial", "reviewed" to "Reviewed", "manual" to "Manual").forEach { (v, l) ->
                                FilterChip(
                                    selected = activeQc.activeVariant == v,
                                    onClick = { onUseVariant(v) },
                                    label = { Text(l, style = MaterialTheme.typography.labelSmall) }
                                )
                            }
                        }
                    }
                }
            }
        }

        HorizontalDivider()

        // Document Glossary Manager
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalAlignment = Alignment.CenterVertically
        ) {
            Text("Document Glossary (${glossaryTerms.size})", style = MaterialTheme.typography.titleSmall)
            if (glossaryTerms.isNotEmpty()) {
                TextButton(onClick = {
                    clipboard.setText(AnnotatedString(onExportGlossaryJson()))
                    onCopyNotice("Copied Glossary JSON")
                }) {
                    Icon(Icons.Default.ContentCopy, contentDescription = null, modifier = Modifier.size(16.dp))
                    Spacer(Modifier.width(4.dp))
                    Text("Copy JSON")
                }
            }
        }

        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            OutlinedTextField(
                value = srcTerm,
                onValueChange = { srcTerm = it },
                label = { Text("Source term") },
                singleLine = true,
                modifier = Modifier
                    .weight(1f)
                    .testTag("glossary_source_input")
            )
            OutlinedTextField(
                value = tgtTerm,
                onValueChange = { tgtTerm = it },
                label = { Text("Target term") },
                singleLine = true,
                modifier = Modifier
                    .weight(1f)
                    .testTag("glossary_target_input")
            )
        }
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalAlignment = Alignment.CenterVertically
        ) {
            FilterChip(
                selected = isGlobal,
                onClick = { isGlobal = !isGlobal },
                label = { Text(if (isGlobal) "Scope: Global" else "Scope: This Book") }
            )
            Button(
                onClick = {
                    onAddGlossary(srcTerm, tgtTerm, termNotes, isGlobal, true)
                    srcTerm = ""
                    tgtTerm = ""
                    termNotes = ""
                },
                enabled = srcTerm.isNotBlank() && tgtTerm.isNotBlank(),
                modifier = Modifier.testTag("add_glossary_term_button")
            ) {
                Icon(Icons.Default.Add, contentDescription = null, modifier = Modifier.size(16.dp))
                Spacer(Modifier.width(4.dp))
                Text("Add Rule")
            }
        }

        glossaryTerms.forEach { term ->
            Surface(
                color = MaterialTheme.colorScheme.surfaceContainerLowest,
                shape = RoundedCornerShape(12.dp),
                modifier = Modifier.fillMaxWidth()
            ) {
                Row(
                    modifier = Modifier.padding(horizontal = 12.dp, vertical = 8.dp),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Column(modifier = Modifier.weight(1f)) {
                        Text("${term.sourceTerm} → ${term.targetTerm}", style = MaterialTheme.typography.bodyMedium)
                        Text(
                            text = "${term.sourceLanguage.uppercase()}→${term.targetLanguage.uppercase()} • ${if (term.documentId == "global") "Global" else "This Book"}",
                            style = MaterialTheme.typography.labelSmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                    }
                    Row {
                        IconButton(onClick = { onToggleGlossaryApprove(term) }) {
                            Icon(
                                Icons.Default.CheckCircle,
                                contentDescription = "Toggle glossary approval",
                                tint = if (term.approved) MasteryEmerald else MaterialTheme.colorScheme.outline,
                                modifier = Modifier.size(18.dp)
                            )
                        }
                        IconButton(onClick = { onToggleGlossaryLock(term) }) {
                            Icon(
                                if (term.locked) Icons.Default.Lock else Icons.Default.LockOpen,
                                contentDescription = "Toggle glossary lock",
                                tint = if (term.locked) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.outline,
                                modifier = Modifier.size(18.dp)
                            )
                        }
                        IconButton(onClick = { onDeleteGlossary(term) }) {
                            Icon(Icons.Default.DeleteOutline, contentDescription = "Delete glossary term", modifier = Modifier.size(18.dp))
                        }
                    }
                }
            }
        }
    }
}

/**
 * Tab 3: Bookmarks Manager (বুকমার্ক).
 */
@Composable
fun BookmarksStudioTab(
    currentPage: Int,
    bookmarkedPages: List<Int>,
    onToggleCurrentBookmark: () -> Unit,
    onJumpToPage: (Int) -> Unit
) {
    val isCurrentBookmarked = currentPage in bookmarkedPages
    Column(
        modifier = Modifier
            .fillMaxSize()
            .verticalScroll(rememberScrollState())
            .padding(14.dp),
        verticalArrangement = Arrangement.spacedBy(10.dp)
    ) {
        FilledTonalButton(
            onClick = onToggleCurrentBookmark,
            modifier = Modifier.fillMaxWidth()
        ) {
            Icon(
                if (isCurrentBookmarked) Icons.Default.Bookmark else Icons.Default.BookmarkAdd,
                contentDescription = null,
                modifier = Modifier.size(18.dp)
            )
            Spacer(Modifier.width(6.dp))
            Text(if (isCurrentBookmarked) "Remove Bookmark on Page ${currentPage + 1}" else "Bookmark Page ${currentPage + 1}")
        }

        if (bookmarkedPages.isEmpty()) {
            Text(
                text = "No bookmarked pages in this book yet. Bookmark key passages to jump back instantly.",
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant
            )
        } else {
            bookmarkedPages.forEach { pageIdx ->
                Surface(
                    color = if (pageIdx == currentPage) MaterialTheme.colorScheme.primaryContainer.copy(alpha = 0.65f)
                    else MaterialTheme.colorScheme.surfaceContainerLow,
                    shape = RoundedCornerShape(14.dp),
                    modifier = Modifier
                        .fillMaxWidth()
                        .clickable { onJumpToPage(pageIdx) }
                ) {
                    Row(
                        modifier = Modifier.padding(horizontal = 14.dp, vertical = 12.dp),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                            Icon(Icons.Default.Bookmark, contentDescription = null, tint = MaterialTheme.colorScheme.secondary, modifier = Modifier.size(18.dp))
                            Text("Page ${pageIdx + 1}", style = MaterialTheme.typography.titleSmall)
                        }
                        Text(
                            text = if (pageIdx == currentPage) "Current" else "Jump →",
                            style = MaterialTheme.typography.labelMedium,
                            color = MaterialTheme.colorScheme.primary
                        )
                    }
                }
            }
        }
    }
}

@Composable
fun MultilingualAudioControlBar(
    ttsState: TtsPlaybackState,
    targetLanguage: String,
    onPlay: () -> Unit,
    onStop: () -> Unit,
    onChangeSpeed: (Float) -> Unit
) {
    Surface(
        color = MaterialTheme.colorScheme.primaryContainer.copy(alpha = 0.45f),
        shape = RoundedCornerShape(14.dp),
        modifier = Modifier.fillMaxWidth()
    ) {
        Column(modifier = Modifier.padding(10.dp), verticalArrangement = Arrangement.spacedBy(4.dp)) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.SpaceBetween
            ) {
                FilledTonalButton(
                    onClick = if (ttsState.speaking) onStop else onPlay,
                    contentPadding = PaddingValues(horizontal = 12.dp, vertical = 6.dp),
                    modifier = Modifier.testTag("tts_play_stop_button")
                ) {
                    Icon(
                        imageVector = if (ttsState.speaking) Icons.Default.Stop else Icons.AutoMirrored.Filled.VolumeUp,
                        contentDescription = null,
                        modifier = Modifier.size(18.dp)
                    )
                    Spacer(Modifier.width(6.dp))
                    Text(
                        if (ttsState.speaking) "Stop (${ttsState.currentChunk}/${ttsState.totalChunks.coerceAtLeast(1)})"
                        else "Listen (${LanguageRegistry.shortPillCode(targetLanguage)})"
                    )
                }

                Row(horizontalArrangement = Arrangement.spacedBy(4.dp)) {
                    listOf(0.85f to "0.85x", 1.0f to "1.0x", 1.25f to "1.25x").forEach { (rate, label) ->
                        val active = kotlin.math.abs(ttsState.speechRate - rate) < 0.08f
                        AssistChip(
                            onClick = { onChangeSpeed(rate) },
                            label = { Text(label, fontWeight = if (active) FontWeight.Bold else FontWeight.Normal) }
                        )
                    }
                }
            }
            ttsState.statusNotice?.let { notice ->
                Text(
                    text = notice,
                    style = MaterialTheme.typography.labelSmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
            }
        }
    }
}

@Composable
fun AiLoadingBanner(label: String) {
    Surface(
        color = MaterialTheme.colorScheme.primaryContainer.copy(alpha = 0.4f),
        shape = RoundedCornerShape(14.dp),
        modifier = Modifier.fillMaxWidth()
    ) {
        Row(
            modifier = Modifier.padding(16.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(12.dp)
        ) {
            CircularProgressIndicator(modifier = Modifier.size(20.dp), strokeWidth = 2.5.dp)
            Text(label, style = MaterialTheme.typography.bodyMedium)
        }
    }
}

@Composable
fun AiErrorCard(message: String, onRetry: () -> Unit) {
    Surface(
        color = MaterialTheme.colorScheme.errorContainer.copy(alpha = 0.65f),
        shape = RoundedCornerShape(14.dp),
        modifier = Modifier.fillMaxWidth()
    ) {
        Column(modifier = Modifier.padding(14.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
            Text(
                text = message,
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onErrorContainer
            )
            OutlinedButton(onClick = onRetry) {
                Text("Try Again")
            }
        }
    }
}
