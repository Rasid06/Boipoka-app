package com.example.ui.screens

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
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
import androidx.compose.material.icons.filled.AutoAwesome
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.filled.FormatQuote
import androidx.compose.material.icons.filled.Headphones
import androidx.compose.material.icons.filled.Quiz
import androidx.compose.material.icons.filled.Translate
import androidx.compose.material3.Button
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.example.data.local.PageAiCacheEntity
import com.example.ui.theme.LocalBanglaReadingConfig
import com.example.ui.theme.resolveBanglaFontFamily
import com.example.viewmodel.AiTaskState

/**
 * Side-by-Side / Split-View Bilingual Reader Pane.
 * Displays synchronized Bangla (or selected target language) translation right alongside
 * or below the active PDF/EPUB page on both phones and tablets.
 */
@Composable
fun BilingualSplitPane(
    currentPage: Int,
    totalPages: Int,
    pageCache: PageAiCacheEntity?,
    translationState: AiTaskState,
    streamingPageTranslation: String = "",
    bnFontSize: Int,
    bnLineHeightMultiplier: Float,
    bnFontFamily: String,
    onTranslatePage: () -> Unit,
    onStartReadAlong: () -> Unit,
    onOpenQuiz: () -> Unit,
    onShareQuoteCard: (sourceQuote: String, banglaQuote: String) -> Unit,
    onCloseSplitView: () -> Unit,
    modifier: Modifier = Modifier
) {
    val resolvedFont = resolveBanglaFontFamily(bnFontFamily)
    val translated = pageCache?.banglaTranslation?.trim().orEmpty()
    val sourceExcerpt = pageCache?.englishExcerpt?.trim().orEmpty()

    Surface(
        color = MaterialTheme.colorScheme.surface,
        tonalElevation = 3.dp,
        modifier = modifier
            .fillMaxSize()
            .testTag("bilingual_split_pane")
    ) {
        Column(modifier = Modifier.fillMaxSize()) {
            // Compact Enriched Bilingual Header Strip
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .background(
                        Brush.horizontalGradient(
                            listOf(
                                MaterialTheme.colorScheme.primaryContainer.copy(alpha = 0.45f),
                                MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.5f)
                            )
                        )
                    )
                    .padding(horizontal = 12.dp, vertical = 6.dp),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(6.dp)
            ) {
                Icon(
                    imageVector = Icons.Default.Translate,
                    contentDescription = null,
                    tint = MaterialTheme.colorScheme.primary,
                    modifier = Modifier.size(16.dp)
                )
                Text(
                    text = "পাশাপাশি বাংলা • পাতা ${currentPage + 1}/$totalPages",
                    style = MaterialTheme.typography.labelMedium.copy(
                        fontFamily = resolvedFont,
                        fontWeight = FontWeight.Bold
                    ),
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                    modifier = Modifier.weight(1f)
                )

                // Listen pill
                Surface(
                    color = MaterialTheme.colorScheme.primaryContainer,
                    shape = RoundedCornerShape(50),
                    modifier = Modifier
                        .clickable { onStartReadAlong() }
                        .testTag("split_pane_listen_btn")
                ) {
                    Row(
                        modifier = Modifier.padding(horizontal = 8.dp, vertical = 4.dp),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(4.dp)
                    ) {
                        Icon(
                            imageVector = Icons.Default.Headphones,
                            contentDescription = "Listen Bangla audiobook",
                            tint = MaterialTheme.colorScheme.onPrimaryContainer,
                            modifier = Modifier.size(13.dp)
                        )
                        Text(
                            text = "শুনুন",
                            style = MaterialTheme.typography.labelSmall,
                            color = MaterialTheme.colorScheme.onPrimaryContainer,
                            fontWeight = FontWeight.SemiBold
                        )
                    }
                }

                // Quiz shortcut pill
                Surface(
                    color = MaterialTheme.colorScheme.secondaryContainer,
                    shape = RoundedCornerShape(50),
                    modifier = Modifier
                        .clickable { onOpenQuiz() }
                        .testTag("split_pane_quiz_btn")
                ) {
                    Row(
                        modifier = Modifier.padding(horizontal = 8.dp, vertical = 4.dp),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(4.dp)
                    ) {
                        Icon(
                            imageVector = Icons.Default.Quiz,
                            contentDescription = "Open page quiz",
                            tint = MaterialTheme.colorScheme.onSecondaryContainer,
                            modifier = Modifier.size(13.dp)
                        )
                        Text(
                            text = "কুইজ",
                            style = MaterialTheme.typography.labelSmall,
                            color = MaterialTheme.colorScheme.onSecondaryContainer,
                            fontWeight = FontWeight.SemiBold
                        )
                    }
                }

                if (translated.isNotBlank()) {
                    IconButton(
                        onClick = {
                            val src = sourceExcerpt.ifBlank { "Page ${currentPage + 1}" }.take(260)
                            onShareQuoteCard(src, translated.take(280))
                        },
                        modifier = Modifier
                            .size(30.dp)
                            .testTag("split_pane_quote_btn")
                    ) {
                        Icon(
                            imageVector = Icons.Default.FormatQuote,
                            contentDescription = "Create Quote Card",
                            tint = MaterialTheme.colorScheme.primary,
                            modifier = Modifier.size(17.dp)
                        )
                    }
                }

                IconButton(
                    onClick = onCloseSplitView,
                    modifier = Modifier
                        .size(30.dp)
                        .testTag("split_pane_close_btn")
                ) {
                    Icon(
                        imageVector = Icons.Default.Close,
                        contentDescription = "Close bilingual split view",
                        modifier = Modifier.size(17.dp)
                    )
                }
            }
            HorizontalDivider(thickness = 0.8.dp, color = MaterialTheme.colorScheme.outlineVariant)

            // Translation body
            Box(
                modifier = Modifier
                    .weight(1f)
                    .fillMaxWidth()
            ) {
                when {
                    translationState is AiTaskState.Loading && streamingPageTranslation.isNotBlank() -> {
                        val readingConfig = LocalBanglaReadingConfig.current
                        val paragraphs = streamingPageTranslation
                            .replace("\r\n", "\n")
                            .split(Regex("\\n\\s*\\n+"))
                            .map { it.trim() }
                            .filter { it.isNotBlank() }
                        val bodyStyle = readingConfig.toBodyTextStyle(
                            overrideFontSizeSp = bnFontSize,
                            overrideLineHeightMultiplier = bnLineHeightMultiplier,
                            overrideFontFamilyKey = bnFontFamily
                        )
                        Column(
                            modifier = Modifier
                                .fillMaxSize()
                                .verticalScroll(rememberScrollState())
                                .padding(horizontal = 16.dp, vertical = 12.dp),
                            horizontalAlignment = Alignment.CenterHorizontally,
                            verticalArrangement = Arrangement.spacedBy(readingConfig.paragraphSpacing)
                        ) {
                            Row(
                                modifier = Modifier.fillMaxWidth(readingConfig.clampedWidthFraction),
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.spacedBy(8.dp)
                            ) {
                                CircularProgressIndicator(modifier = Modifier.size(14.dp), strokeWidth = 2.dp)
                                Text(
                                    text = "লাইভ অনুবাদ আসছে...",
                                    style = MaterialTheme.typography.labelSmall.copy(fontFamily = resolvedFont),
                                    color = MaterialTheme.colorScheme.primary
                                )
                            }
                            Column(
                                modifier = Modifier
                                    .fillMaxWidth(readingConfig.clampedWidthFraction)
                                    .testTag("split_pane_bangla_streaming_text"),
                                verticalArrangement = Arrangement.spacedBy(readingConfig.paragraphSpacing)
                            ) {
                                (if (paragraphs.isNotEmpty()) paragraphs else listOf(streamingPageTranslation)).forEach { para ->
                                    Text(
                                        text = para,
                                        style = bodyStyle,
                                        color = MaterialTheme.colorScheme.onSurface
                                    )
                                }
                            }
                            Spacer(Modifier.height(16.dp))
                        }
                    }

                    translationState is AiTaskState.Loading -> {
                        Column(
                            modifier = Modifier
                                .align(Alignment.Center)
                                .padding(20.dp),
                            horizontalAlignment = Alignment.CenterHorizontally,
                            verticalArrangement = Arrangement.spacedBy(10.dp)
                        ) {
                            CircularProgressIndicator(modifier = Modifier.size(28.dp), strokeWidth = 2.5.dp)
                            Text(
                                text = "পাতা ${currentPage + 1} বাংলায় অনুবাদ হচ্ছে...",
                                style = MaterialTheme.typography.bodyMedium.copy(fontFamily = resolvedFont),
                                color = MaterialTheme.colorScheme.onSurfaceVariant
                            )
                        }
                    }

                    translated.isNotBlank() -> {
                        val readingConfig = LocalBanglaReadingConfig.current
                        val paragraphs = translated
                            .replace("\r\n", "\n")
                            .split(Regex("\\n\\s*\\n+"))
                            .map { it.trim() }
                            .filter { it.isNotBlank() }
                        val bodyStyle = readingConfig.toBodyTextStyle(
                            overrideFontSizeSp = bnFontSize,
                            overrideLineHeightMultiplier = bnLineHeightMultiplier,
                            overrideFontFamilyKey = bnFontFamily
                        )
                        Column(
                            modifier = Modifier
                                .fillMaxSize()
                                .verticalScroll(rememberScrollState())
                                .padding(horizontal = 16.dp, vertical = 12.dp),
                            horizontalAlignment = Alignment.CenterHorizontally,
                            verticalArrangement = Arrangement.spacedBy(readingConfig.paragraphSpacing)
                        ) {
                            Column(
                                modifier = Modifier
                                    .fillMaxWidth(readingConfig.clampedWidthFraction)
                                    .testTag("split_pane_bangla_text"),
                                verticalArrangement = Arrangement.spacedBy(readingConfig.paragraphSpacing)
                            ) {
                                (if (paragraphs.isNotEmpty()) paragraphs else listOf(translated)).forEach { para ->
                                    Text(
                                        text = para,
                                        style = bodyStyle,
                                        color = MaterialTheme.colorScheme.onSurface
                                    )
                                }
                            }
                            val notes = pageCache?.literaryNotes?.trim().orEmpty()
                            if (notes.isNotBlank()) {
                                Surface(
                                    color = MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.55f),
                                    shape = RoundedCornerShape(12.dp),
                                    border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.5f)),
                                    modifier = Modifier.fillMaxWidth()
                                ) {
                                    Text(
                                        text = "সাহিত্য নোট: $notes",
                                        style = MaterialTheme.typography.bodySmall.copy(
                                            fontFamily = resolvedFont,
                                            lineHeight = 20.sp
                                        ),
                                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                                        modifier = Modifier.padding(10.dp)
                                    )
                                }
                            }
                            Spacer(Modifier.height(16.dp))
                        }
                    }

                    else -> {
                        Column(
                            modifier = Modifier
                                .align(Alignment.Center)
                                .padding(20.dp),
                            horizontalAlignment = Alignment.CenterHorizontally,
                            verticalArrangement = Arrangement.spacedBy(10.dp)
                        ) {
                            if (translationState is AiTaskState.Error) {
                                Text(
                                    text = translationState.message,
                                    style = MaterialTheme.typography.bodySmall,
                                    color = MaterialTheme.colorScheme.error
                                )
                            } else {
                                Text(
                                    text = "পাতা ${currentPage + 1}-এর বাংলা অনুবাদ পাশাপাশি দেখতে নিচের বাটনে ট্যাপ করুন।",
                                    style = MaterialTheme.typography.bodyMedium.copy(fontFamily = resolvedFont),
                                    color = MaterialTheme.colorScheme.onSurfaceVariant
                                )
                            }
                            Button(
                                onClick = onTranslatePage,
                                shape = RoundedCornerShape(12.dp),
                                modifier = Modifier.testTag("split_pane_translate_btn")
                            ) {
                                Icon(Icons.Default.AutoAwesome, contentDescription = null, modifier = Modifier.size(16.dp))
                                Spacer(Modifier.width(6.dp))
                                Text("পাতা ${currentPage + 1} অনুবাদ করুন", fontWeight = FontWeight.SemiBold)
                            }
                        }
                    }
                }
            }
        }
    }
}
