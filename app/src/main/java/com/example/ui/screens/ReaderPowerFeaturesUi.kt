package com.example.ui.screens

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.MenuBook
import androidx.compose.material.icons.filled.AutoAwesome
import androidx.compose.material.icons.filled.Bookmark
import androidx.compose.material.icons.filled.BrightnessLow
import androidx.compose.material.icons.filled.Clear
import androidx.compose.material.icons.filled.DeleteOutline
import androidx.compose.material.icons.filled.FlashOn
import androidx.compose.material.icons.filled.Groups
import androidx.compose.material.icons.filled.Insights
import androidx.compose.material.icons.filled.ScreenLockPortrait
import androidx.compose.material.icons.filled.Search
import androidx.compose.material.icons.automirrored.filled.VolumeUp
import androidx.compose.material.icons.filled.Shield
import androidx.compose.material.icons.filled.SlowMotionVideo
import androidx.compose.material.icons.filled.Tune
import androidx.compose.material3.Button
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.FilterChip
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Slider
import androidx.compose.material3.Surface
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.foundation.horizontalScroll
import androidx.compose.material.icons.automirrored.filled.FormatListBulleted
import androidx.compose.material.icons.filled.CheckCircle
import androidx.compose.material.icons.filled.Share
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontStyle
import com.example.data.ai.StoryRecapResult
import com.example.data.local.BookEntity
import com.example.data.local.ReadingSessionEntity
import com.example.data.pdf.PdfSearchMatch
import com.example.data.pdf.PdfTocEntry
import com.example.data.pdf.QuoteCardGenerator
import com.example.data.pdf.QuoteCardTheme
import com.example.ui.theme.BanglaCaptionStyle
import com.example.ui.theme.resolveBanglaFontFamily
import com.example.viewmodel.AiTaskState
import kotlinx.coroutines.launch

/**
 * Feature 2: In-Book Full-Text Search & Bookmarks Sheet.
 */
@Composable
fun InBookSearchAndBookmarksSheet(
    bookTitle: String,
    searchQuery: String,
    searchMatches: List<PdfSearchMatch>,
    isSearching: Boolean,
    searchProgress: Pair<Int, Int>,
    bookmarkedPages: List<Int>,
    tocEntries: List<PdfTocEntry> = emptyList(),
    currentPage: Int,
    onQueryChange: (String) -> Unit,
    onClearSearch: () -> Unit,
    onJumpToPage: (Int) -> Unit,
    onRemoveBookmark: (Int) -> Unit,
    modifier: Modifier = Modifier
) {
    var activeSegment by remember { mutableIntStateOf(0) } // 0=Search, 1=Bookmarks, 2=TOC

    Column(
        modifier = modifier
            .fillMaxWidth()
            .heightIn(min = 380.dp, max = 560.dp)
            .padding(horizontal = 16.dp, vertical = 8.dp)
            .testTag("in_book_search_sheet"),
        verticalArrangement = Arrangement.spacedBy(12.dp)
    ) {
        Column(verticalArrangement = Arrangement.spacedBy(2.dp)) {
            Text(
                text = "বইয়ে খুঁজুন, বুকমার্ক ও অধ্যায়",
                style = MaterialTheme.typography.titleLarge.copy(fontWeight = FontWeight.Bold)
            )
            Text(
                text = bookTitle,
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis
            )
        }

        Row(
            modifier = Modifier
                .fillMaxWidth()
                .horizontalScroll(rememberScrollState()),
            horizontalArrangement = Arrangement.spacedBy(8.dp)
        ) {
            FilterChip(
                selected = activeSegment == 0,
                onClick = { activeSegment = 0 },
                leadingIcon = { Icon(Icons.Default.Search, contentDescription = null, modifier = Modifier.size(16.dp)) },
                label = { Text("বইয়ে সার্চ (${searchMatches.size})") },
                modifier = Modifier.testTag("search_sheet_tab_search")
            )
            FilterChip(
                selected = activeSegment == 1,
                onClick = { activeSegment = 1 },
                leadingIcon = { Icon(Icons.Default.Bookmark, contentDescription = null, modifier = Modifier.size(16.dp)) },
                label = { Text("বুকমার্ক (${bookmarkedPages.size})") },
                modifier = Modifier.testTag("search_sheet_tab_bookmarks")
            )
            FilterChip(
                selected = activeSegment == 2,
                onClick = { activeSegment = 2 },
                leadingIcon = {
                    Icon(
                        Icons.AutoMirrored.Filled.FormatListBulleted,
                        contentDescription = null,
                        modifier = Modifier.size(16.dp)
                    )
                },
                label = { Text("অধ্যায় (${tocEntries.size})") },
                modifier = Modifier.testTag("search_sheet_tab_toc")
            )
        }

        if (activeSegment == 0) {
            OutlinedTextField(
                value = searchQuery,
                onValueChange = onQueryChange,
                placeholder = { Text("শব্দ বা চরিত্রের নাম লিখুন (যেমন Mariam, Jalil)...") },
                leadingIcon = { Icon(Icons.Default.Search, contentDescription = null) },
                trailingIcon = {
                    if (searchQuery.isNotEmpty()) {
                        IconButton(
                            onClick = onClearSearch,
                            modifier = Modifier.testTag("in_book_search_clear")
                        ) {
                            Icon(Icons.Default.Clear, contentDescription = "Clear search")
                        }
                    }
                },
                singleLine = true,
                shape = RoundedCornerShape(14.dp),
                modifier = Modifier
                    .fillMaxWidth()
                    .testTag("in_book_search_input")
            )

            if (isSearching) {
                val (scanned, total) = searchProgress
                Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
                    if (total > 0) {
                        LinearProgressIndicator(
                            progress = { (scanned.toFloat() / total.toFloat()).coerceIn(0f, 1f) },
                            modifier = Modifier.fillMaxWidth()
                        )
                        Text(
                            text = "পৃষ্ঠা স্ক্যান হচ্ছে: $scanned / $total...",
                            style = MaterialTheme.typography.labelSmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                    } else {
                        LinearProgressIndicator(modifier = Modifier.fillMaxWidth())
                    }
                }
            }

            if (searchQuery.trim().length < 2) {
                Surface(
                    color = MaterialTheme.colorScheme.surfaceContainerLow,
                    shape = RoundedCornerShape(14.dp),
                    modifier = Modifier.fillMaxWidth()
                ) {
                    Text(
                        text = "পুরো PDF জুড়ে যেকোনো ইংরেজি বা বাংলা শব্দ, চরিত্র বা বাক্যাংশ খুঁজতে কমপক্ষে ২টি অক্ষর লিখুন।",
                        style = BanglaCaptionStyle,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                        modifier = Modifier.padding(14.dp)
                    )
                }
            } else if (!isSearching && searchMatches.isEmpty()) {
                Surface(
                    color = MaterialTheme.colorScheme.surfaceContainerLow,
                    shape = RoundedCornerShape(14.dp),
                    modifier = Modifier.fillMaxWidth()
                ) {
                    Text(
                        text = "\"$searchQuery\" — কোনো পৃষ্ঠায় পাওয়া যায়নি। (স্ক্যান করা ইমেজ PDF হলে টেক্সট সার্চ কাজ নাও করতে পারে।)",
                        style = BanglaCaptionStyle,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                        modifier = Modifier.padding(14.dp)
                    )
                }
            } else {
                LazyColumn(
                    modifier = Modifier
                        .fillMaxWidth()
                        .weight(1f, fill = false),
                    verticalArrangement = Arrangement.spacedBy(8.dp),
                    contentPadding = PaddingValues(bottom = 16.dp)
                ) {
                    items(searchMatches, key = { it.pageIndex }) { match ->
                        Card(
                            shape = RoundedCornerShape(14.dp),
                            colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surfaceContainerLow),
                            modifier = Modifier
                                .fillMaxWidth()
                                .clickable { onJumpToPage(match.pageIndex) }
                                .testTag("search_match_page_${match.pageIndex}")
                        ) {
                            Column(
                                modifier = Modifier.padding(12.dp),
                                verticalArrangement = Arrangement.spacedBy(4.dp)
                            ) {
                                Row(
                                    modifier = Modifier.fillMaxWidth(),
                                    horizontalArrangement = Arrangement.SpaceBetween,
                                    verticalAlignment = Alignment.CenterVertically
                                ) {
                                    Text(
                                        text = "Page ${match.pageIndex + 1}",
                                        style = MaterialTheme.typography.titleSmall.copy(fontWeight = FontWeight.Bold),
                                        color = MaterialTheme.colorScheme.primary
                                    )
                                    Surface(
                                        color = MaterialTheme.colorScheme.secondaryContainer,
                                        shape = RoundedCornerShape(50)
                                    ) {
                                        Text(
                                            text = "${match.matchCount} match${if (match.matchCount > 1) "es" else ""}",
                                            style = MaterialTheme.typography.labelSmall,
                                            color = MaterialTheme.colorScheme.onSecondaryContainer,
                                            modifier = Modifier.padding(horizontal = 8.dp, vertical = 2.dp)
                                        )
                                    }
                                }
                                Text(
                                    text = match.snippet,
                                    style = MaterialTheme.typography.bodySmall,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                                    maxLines = 3,
                                    overflow = TextOverflow.Ellipsis
                                )
                            }
                        }
                    }
                }
            }
        } else if (activeSegment == 1) {
            if (bookmarkedPages.isEmpty()) {
                Surface(
                    color = MaterialTheme.colorScheme.surfaceContainerLow,
                    shape = RoundedCornerShape(14.dp),
                    modifier = Modifier.fillMaxWidth()
                ) {
                    Text(
                        text = "এখনো কোনো পৃষ্ঠা বুকমার্ক করা হয়নি। পড়ার সময় উপরের বুকমার্ক আইকনে ট্যাপ করে প্রিয় পাতা সেভ করুন।",
                        style = BanglaCaptionStyle,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                        modifier = Modifier.padding(14.dp)
                    )
                }
            } else {
                LazyColumn(
                    modifier = Modifier
                        .fillMaxWidth()
                        .weight(1f, fill = false),
                    verticalArrangement = Arrangement.spacedBy(8.dp),
                    contentPadding = PaddingValues(bottom = 16.dp)
                ) {
                    items(bookmarkedPages, key = { it }) { pageIdx ->
                        val isCurrent = pageIdx == currentPage
                        Card(
                            shape = RoundedCornerShape(14.dp),
                            colors = CardDefaults.cardColors(
                                containerColor = if (isCurrent) {
                                    MaterialTheme.colorScheme.primaryContainer.copy(alpha = 0.55f)
                                } else {
                                    MaterialTheme.colorScheme.surfaceContainerLow
                                }
                            ),
                            modifier = Modifier
                                .fillMaxWidth()
                                .clickable { onJumpToPage(pageIdx) }
                                .testTag("bookmark_item_page_$pageIdx")
                        ) {
                            Row(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .padding(horizontal = 14.dp, vertical = 10.dp),
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.SpaceBetween
                            ) {
                                Row(
                                    verticalAlignment = Alignment.CenterVertically,
                                    horizontalArrangement = Arrangement.spacedBy(10.dp)
                                ) {
                                    Icon(
                                        Icons.Default.Bookmark,
                                        contentDescription = null,
                                        tint = MaterialTheme.colorScheme.secondary,
                                        modifier = Modifier.size(20.dp)
                                    )
                                    Column {
                                        Text(
                                            text = "Page ${pageIdx + 1}",
                                            style = MaterialTheme.typography.titleSmall.copy(fontWeight = FontWeight.SemiBold)
                                        )
                                        if (isCurrent) {
                                            Text(
                                                text = "বর্তমান পৃষ্ঠা",
                                                style = BanglaCaptionStyle,
                                                color = MaterialTheme.colorScheme.primary
                                            )
                                        }
                                    }
                                }
                                IconButton(
                                    onClick = { onRemoveBookmark(pageIdx) },
                                    modifier = Modifier.testTag("bookmark_remove_page_$pageIdx")
                                ) {
                                    Icon(
                                        Icons.Default.DeleteOutline,
                                        contentDescription = "Remove bookmark on page ${pageIdx + 1}",
                                        tint = MaterialTheme.colorScheme.onSurfaceVariant
                                    )
                                }
                            }
                        }
                    }
                }
            }
        } else {
            // Segment 2: Embedded PDF Table of Contents (Chapters / Outline)
            if (tocEntries.isEmpty()) {
                Surface(
                    color = MaterialTheme.colorScheme.surfaceContainerLow,
                    shape = RoundedCornerShape(14.dp),
                    modifier = Modifier.fillMaxWidth()
                ) {
                    Text(
                        text = "এই PDF ফাইলে কোনো এমবেডেড সূচিপত্র (Table of Contents) নেই। সার্চ বা পেজ জাম্প ব্যবহার করে যেকোনো অধ্যায়ে যেতে পারবেন।",
                        style = BanglaCaptionStyle,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                        modifier = Modifier.padding(14.dp)
                    )
                }
            } else {
                LazyColumn(
                    modifier = Modifier
                        .fillMaxWidth()
                        .weight(1f, fill = false),
                    verticalArrangement = Arrangement.spacedBy(6.dp),
                    contentPadding = PaddingValues(bottom = 16.dp)
                ) {
                    items(tocEntries.indices.toList(), key = { idx -> "${idx}_${tocEntries[idx].pageIndex}" }) { idx ->
                        val entry = tocEntries[idx]
                        val isCurrent = entry.pageIndex == currentPage
                        Card(
                            shape = RoundedCornerShape(12.dp),
                            colors = CardDefaults.cardColors(
                                containerColor = if (isCurrent) {
                                    MaterialTheme.colorScheme.primaryContainer.copy(alpha = 0.55f)
                                } else {
                                    MaterialTheme.colorScheme.surfaceContainerLow
                                }
                            ),
                            modifier = Modifier
                                .fillMaxWidth()
                                .padding(start = (entry.level * 14).dp)
                                .clickable { onJumpToPage(entry.pageIndex) }
                                .testTag("toc_item_$idx")
                        ) {
                            Row(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .padding(horizontal = 14.dp, vertical = 11.dp),
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.SpaceBetween
                            ) {
                                Text(
                                    text = entry.title,
                                    style = if (entry.level == 0) {
                                        MaterialTheme.typography.titleSmall.copy(fontWeight = FontWeight.SemiBold)
                                    } else {
                                        MaterialTheme.typography.bodySmall
                                    },
                                    maxLines = 2,
                                    overflow = TextOverflow.Ellipsis,
                                    modifier = Modifier.weight(1f)
                                )
                                Spacer(Modifier.width(10.dp))
                                Surface(
                                    color = MaterialTheme.colorScheme.secondaryContainer,
                                    shape = RoundedCornerShape(50)
                                ) {
                                    Text(
                                        text = "P.${entry.pageIndex + 1}",
                                        style = MaterialTheme.typography.labelSmall,
                                        color = MaterialTheme.colorScheme.onSecondaryContainer,
                                        modifier = Modifier.padding(horizontal = 8.dp, vertical = 3.dp)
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

/**
 * Feature 3: Spoiler-Free Story & Character Recap Tab (strictly Pages 1..(currentPage+1)).
 */
@Composable
fun StoryRecapTab(
    currentPage: Int,
    bnFontSize: Int,
    bnFontFamily: String,
    recapState: AiTaskState,
    storyRecap: StoryRecapResult?,
    onGenerateRecap: () -> Unit,
    modifier: Modifier = Modifier
) {
    val resolvedFont = resolveBanglaFontFamily(bnFontFamily)
    val upToPage = currentPage + 1

    Column(
        modifier = modifier
            .fillMaxSize()
            .verticalScroll(rememberScrollState())
            .padding(16.dp)
            .testTag("story_recap_tab"),
        verticalArrangement = Arrangement.spacedBy(14.dp)
    ) {
        // Spoiler-Free Shield Banner
        Surface(
            color = MaterialTheme.colorScheme.secondaryContainer.copy(alpha = 0.7f),
            shape = RoundedCornerShape(16.dp),
            border = BorderStroke(1.dp, MaterialTheme.colorScheme.secondary.copy(alpha = 0.35f)),
            modifier = Modifier.fillMaxWidth()
        ) {
            Row(
                modifier = Modifier.padding(14.dp),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(12.dp)
            ) {
                Icon(
                    Icons.Default.Shield,
                    contentDescription = null,
                    tint = MaterialTheme.colorScheme.secondary,
                    modifier = Modifier.size(24.dp)
                )
                Column(modifier = Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(2.dp)) {
                    Text(
                        text = "স্পয়লার-ফ্রি গল্প ও চরিত্র রিক্যাপ",
                        style = MaterialTheme.typography.titleSmall.copy(
                            fontFamily = resolvedFont,
                            fontWeight = FontWeight.Bold
                        ),
                        color = MaterialTheme.colorScheme.onSecondaryContainer
                    )
                    Text(
                        text = "শুধু পৃষ্ঠা ১ থেকে $upToPage পর্যন্ত ঘটনা ও চরিত্র দেখাবে — পরের কোনো টুইস্ট ফাঁস হবে না।",
                        style = BanglaCaptionStyle.copy(fontFamily = resolvedFont),
                        color = MaterialTheme.colorScheme.onSecondaryContainer.copy(alpha = 0.85f)
                    )
                }
            }
        }

        Button(
            onClick = onGenerateRecap,
            enabled = recapState !is AiTaskState.Loading,
            contentPadding = PaddingValues(vertical = 12.dp),
            modifier = Modifier
                .fillMaxWidth()
                .testTag("generate_story_recap_button")
        ) {
            if (recapState is AiTaskState.Loading) {
                CircularProgressIndicator(
                    modifier = Modifier.size(18.dp),
                    strokeWidth = 2.dp,
                    color = MaterialTheme.colorScheme.onPrimary
                )
                Spacer(Modifier.width(8.dp))
                Text("পৃষ্ঠা ১–$upToPage বিশ্লেষণ হচ্ছে...")
            } else {
                Icon(Icons.Default.AutoAwesome, contentDescription = null, modifier = Modifier.size(18.dp))
                Spacer(Modifier.width(8.dp))
                Text(
                    if (storyRecap == null) "পৃষ্ঠা ১–$upToPage রিক্যাপ তৈরি করুন"
                    else "পৃষ্ঠা ১–$upToPage আপডেট রিক্যাপ"
                )
            }
        }

        if (recapState is AiTaskState.Error) {
            Surface(
                color = MaterialTheme.colorScheme.errorContainer,
                shape = RoundedCornerShape(14.dp),
                modifier = Modifier.fillMaxWidth()
            ) {
                Text(
                    text = recapState.message,
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onErrorContainer,
                    modifier = Modifier.padding(12.dp)
                )
            }
        }

        storyRecap?.let { recap ->
            Card(
                shape = RoundedCornerShape(18.dp),
                colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surfaceContainerLow),
                modifier = Modifier
                    .fillMaxWidth()
                    .testTag("story_recap_summary_card")
            ) {
                Column(
                    modifier = Modifier.padding(16.dp),
                    verticalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    Row(
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(6.dp)
                    ) {
                        Icon(
                            Icons.AutoMirrored.Filled.MenuBook,
                            contentDescription = null,
                            tint = MaterialTheme.colorScheme.primary,
                            modifier = Modifier.size(18.dp)
                        )
                        Text(
                            text = "এখন পর্যন্ত গল্প (পৃষ্ঠা ১–${recap.upToPage})",
                            style = MaterialTheme.typography.titleMedium.copy(
                                fontFamily = resolvedFont,
                                fontWeight = FontWeight.Bold
                            )
                        )
                    }
                    Text(
                        text = recap.summaryBangla,
                        style = MaterialTheme.typography.bodyMedium.copy(
                            fontFamily = resolvedFont,
                            fontSize = bnFontSize.coerceIn(14, 20).sp,
                            lineHeight = (bnFontSize.coerceIn(14, 20) * 1.6f).sp
                        ),
                        color = MaterialTheme.colorScheme.onSurface
                    )
                }
            }

            if (recap.keyEventsBangla.isNotEmpty()) {
                Card(
                    shape = RoundedCornerShape(18.dp),
                    colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surfaceContainerLow),
                    modifier = Modifier.fillMaxWidth()
                ) {
                    Column(
                        modifier = Modifier.padding(16.dp),
                        verticalArrangement = Arrangement.spacedBy(8.dp)
                    ) {
                        Text(
                            text = "মূল ঘটনাবলি",
                            style = MaterialTheme.typography.titleMedium.copy(
                                fontFamily = resolvedFont,
                                fontWeight = FontWeight.Bold
                            )
                        )
                        recap.keyEventsBangla.forEachIndexed { idx, event ->
                            Row(
                                horizontalArrangement = Arrangement.spacedBy(8.dp),
                                verticalAlignment = Alignment.Top
                            ) {
                                Surface(
                                    color = MaterialTheme.colorScheme.primaryContainer,
                                    shape = CircleShape,
                                    modifier = Modifier.size(22.dp)
                                ) {
                                    Box(contentAlignment = Alignment.Center) {
                                        Text(
                                            text = "${idx + 1}",
                                            style = MaterialTheme.typography.labelSmall.copy(fontWeight = FontWeight.Bold),
                                            color = MaterialTheme.colorScheme.onPrimaryContainer
                                        )
                                    }
                                }
                                Text(
                                    text = event,
                                    style = MaterialTheme.typography.bodyMedium.copy(fontFamily = resolvedFont),
                                    modifier = Modifier.weight(1f)
                                )
                            }
                        }
                    }
                }
            }

            if (recap.characters.isNotEmpty()) {
                Card(
                    shape = RoundedCornerShape(18.dp),
                    colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surfaceContainerLow),
                    modifier = Modifier
                        .fillMaxWidth()
                        .testTag("story_recap_characters_card")
                ) {
                    Column(
                        modifier = Modifier.padding(16.dp),
                        verticalArrangement = Arrangement.spacedBy(10.dp)
                    ) {
                        Row(
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(6.dp)
                        ) {
                            Icon(
                                Icons.Default.Groups,
                                contentDescription = null,
                                tint = MaterialTheme.colorScheme.primary,
                                modifier = Modifier.size(20.dp)
                            )
                            Text(
                                text = "চরিত্র ও মূল ধারণা (${recap.characters.size})",
                                style = MaterialTheme.typography.titleMedium.copy(
                                    fontFamily = resolvedFont,
                                    fontWeight = FontWeight.Bold
                                )
                            )
                        }
                        recap.characters.forEachIndexed { i, character ->
                            if (i > 0) HorizontalDivider(color = MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.5f))
                            Column(verticalArrangement = Arrangement.spacedBy(3.dp)) {
                                Row(
                                    verticalAlignment = Alignment.CenterVertically,
                                    horizontalArrangement = Arrangement.spacedBy(8.dp)
                                ) {
                                    Text(
                                        text = character.name,
                                        style = MaterialTheme.typography.titleSmall.copy(fontWeight = FontWeight.Bold),
                                        color = MaterialTheme.colorScheme.primary
                                    )
                                    if (character.roleBangla.isNotBlank()) {
                                        Surface(
                                            color = MaterialTheme.colorScheme.tertiaryContainer,
                                            shape = RoundedCornerShape(50)
                                        ) {
                                            Text(
                                                text = character.roleBangla,
                                                style = MaterialTheme.typography.labelSmall.copy(fontFamily = resolvedFont),
                                                color = MaterialTheme.colorScheme.onTertiaryContainer,
                                                modifier = Modifier.padding(horizontal = 8.dp, vertical = 2.dp)
                                            )
                                        }
                                    }
                                }
                                if (character.descriptionBangla.isNotBlank()) {
                                    Text(
                                        text = character.descriptionBangla,
                                        style = MaterialTheme.typography.bodySmall.copy(fontFamily = resolvedFont),
                                        color = MaterialTheme.colorScheme.onSurfaceVariant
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

/**
 * Feature 5 + Feature 1 Controls: Reader Comfort & Power Controls Sheet.
 */
@Composable
fun ReaderComfortControlsSheet(
    paperMode: String,
    nightDimmerLevel: Float,
    volumeKeyPageTurn: Boolean,
    keepScreenOn: Boolean,
    autoPreTranslateNextPage: Boolean,
    onSelectPaperMode: (String) -> Unit,
    onChangeNightDimmer: (Float) -> Unit,
    onToggleVolumeKeyPageTurn: (Boolean) -> Unit,
    onToggleKeepScreenOn: (Boolean) -> Unit,
    onToggleAutoPreTranslate: (Boolean) -> Unit,
    autoScrollEnabled: Boolean = false,
    onToggleAutoScroll: ((Boolean) -> Unit)? = null,
    pdfPageTurnMode: String = "scroll",
    onSelectPdfPageTurnMode: ((String) -> Unit)? = null,
    modifier: Modifier = Modifier
) {
    Column(
        modifier = modifier
            .fillMaxWidth()
            .verticalScroll(rememberScrollState())
            .padding(horizontal = 20.dp, vertical = 10.dp)
            .testTag("reader_comfort_sheet"),
        verticalArrangement = Arrangement.spacedBy(16.dp)
    ) {
        Row(
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(8.dp)
        ) {
            Icon(Icons.Default.Tune, contentDescription = null, tint = MaterialTheme.colorScheme.primary)
            Text(
                text = "রিডিং কমফোর্ট ও স্পিড কন্ট্রোল",
                style = MaterialTheme.typography.titleLarge.copy(fontWeight = FontWeight.Bold)
            )
        }

        // Paper mode chips
        Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
            Text("পৃষ্ঠার রঙ (Paper Mode)", style = MaterialTheme.typography.labelLarge)
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                listOf("paper" to "Paper", "sepia" to "Sepia", "night" to "Night").forEach { (key, label) ->
                    FilterChip(
                        selected = paperMode == key,
                        onClick = { onSelectPaperMode(key) },
                        label = { Text(label) },
                        modifier = Modifier.testTag("comfort_paper_$key")
                    )
                }
            }
        }

        // PDF Page Turn & Flip Animation Mode chips
        if (onSelectPdfPageTurnMode != null) {
            Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                Text("PDF পাতা উল্টানোর অ্যানিমেশন (Page Mode)", style = MaterialTheme.typography.labelLarge)
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    listOf(
                        "scroll" to "স্ক্রল (Scroll)",
                        "flip" to "পাতা উল্টানো (Page Flip)"
                    ).forEach { (key, label) ->
                        FilterChip(
                            selected = pdfPageTurnMode == key,
                            onClick = { onSelectPdfPageTurnMode(key) },
                            label = { Text(label) },
                            modifier = Modifier.testTag("comfort_page_mode_$key")
                        )
                    }
                }
            }
        }

        // Warm Night Dimmer / Eye-Shield Slider
        Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(6.dp)
                ) {
                    Icon(Icons.Default.BrightnessLow, contentDescription = null, tint = MaterialTheme.colorScheme.primary, modifier = Modifier.size(18.dp))
                    Text("নাইট ডিমার ও আই-শিল্ড", style = MaterialTheme.typography.labelLarge)
                }
                Text(
                    text = "${(nightDimmerLevel * 100).toInt()}%",
                    style = MaterialTheme.typography.labelLarge,
                    color = MaterialTheme.colorScheme.primary
                )
            }
            Slider(
                value = nightDimmerLevel,
                onValueChange = onChangeNightDimmer,
                valueRange = 0f..0.65f,
                modifier = Modifier.testTag("comfort_night_dimmer_slider")
            )
            Text(
                text = "রাতে ফোনের সর্বনিম্ন ব্রাইটনেসের চেয়েও নরম এবং আরামে পড়ার জন্য স্লাইডার বাড়ান।",
                style = BanglaCaptionStyle,
                color = MaterialTheme.colorScheme.onSurfaceVariant
            )
        }

        HorizontalDivider()

        // Volume Key Page Turn
        ComfortToggleRow(
            icon = Icons.AutoMirrored.Filled.VolumeUp,
            title = "ভলিউম বাটনে পাতা উল্টানো",
            subtitle = "এক হাতে পড়তে Volume Down = পরের পাতা, Volume Up = আগের পাতা (অডিওবুক চললে স্বাভাবিক ভলিউম কাজ করবে)।",
            checked = volumeKeyPageTurn,
            onCheckedChange = onToggleVolumeKeyPageTurn,
            switchTag = "comfort_volume_key_switch"
        )

        // Keep Screen On
        ComfortToggleRow(
            icon = Icons.Default.ScreenLockPortrait,
            title = "পড়ার সময় স্ক্রিন চালু রাখা",
            subtitle = "Keep Screen On — লম্বা পাতা পড়ার মাঝে স্ক্রিন অটো বন্ধ হবে না।",
            checked = keepScreenOn,
            onCheckedChange = onToggleKeepScreenOn,
            switchTag = "comfort_keep_screen_on_switch"
        )

        // Auto Pre-Translate Next Page
        ComfortToggleRow(
            icon = Icons.Default.FlashOn,
            title = "অটো পরের পাতা প্রি-লোড (০ সেকেন্ড)",
            subtitle = "বর্তমান পাতা অনুবাদ হলেই ব্যাকগ্রাউন্ডে পরের পাতা Room ক্যাশে রেডি করে রাখবে।",
            checked = autoPreTranslateNextPage,
            onCheckedChange = onToggleAutoPreTranslate,
            switchTag = "comfort_auto_pretranslate_switch"
        )

        if (onToggleAutoScroll != null) {
            ComfortToggleRow(
                icon = Icons.Default.SlowMotionVideo,
                title = "হ্যান্ডস-ফ্রি অটো-স্ক্রল মোড",
                subtitle = "হাত না লাগিয়েই আরামে বই পড়ার জন্য মসৃণভাবে পাতা নিচে স্ক্রল হবে (যেকোনো সময় স্পিড/পজ বদলানো যাবে)।",
                checked = autoScrollEnabled,
                onCheckedChange = onToggleAutoScroll,
                switchTag = "comfort_auto_scroll_switch"
            )
        }

        Spacer(Modifier.height(14.dp))
    }
}

@Composable
private fun ComfortToggleRow(
    icon: androidx.compose.ui.graphics.vector.ImageVector,
    title: String,
    subtitle: String,
    checked: Boolean,
    onCheckedChange: (Boolean) -> Unit,
    switchTag: String
) {
    Row(
        modifier = Modifier.fillMaxWidth(),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(12.dp)
    ) {
        Icon(icon, contentDescription = null, tint = MaterialTheme.colorScheme.primary, modifier = Modifier.size(22.dp))
        Column(modifier = Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(2.dp)) {
            Text(title, style = MaterialTheme.typography.titleSmall.copy(fontWeight = FontWeight.SemiBold))
            Text(subtitle, style = BanglaCaptionStyle, color = MaterialTheme.colorScheme.onSurfaceVariant)
        }
        Switch(
            checked = checked,
            onCheckedChange = onCheckedChange,
            modifier = Modifier.testTag(switchTag)
        )
    }
}

/**
 * Feature 4: Reading Insights & 7-Day Weekly Bar Chart Card (rendered in Profile & Sync).
 */
@OptIn(ExperimentalLayoutApi::class)
@Composable
fun ReadingInsightsCard(
    recentSessions: List<ReadingSessionEntity>,
    totalReadingSeconds: Int,
    totalPagesRead: Int,
    activeBook: BookEntity?,
    studyStreakDays: Int,
    dailyReadingGoalMinutes: Int = 15,
    onSelectDailyReadingGoal: ((Int) -> Unit)? = null,
    modifier: Modifier = Modifier
) {
    val last7Meta = remember { ReadingSessionEntity.lastNDaysMetadata(7) }
    val todayKey = remember(last7Meta) { last7Meta.lastOrNull()?.first ?: ReadingSessionEntity.todayKeyAndEpoch().first }
    val sessionByDay = remember(recentSessions) { recentSessions.associateBy { it.dateKey } }
    val last7Days = remember(last7Meta, sessionByDay) {
        last7Meta.map { (dateKey, dayLabel) ->
            val session = sessionByDay[dateKey]
            Triple(dayLabel, (session?.readingSeconds ?: 0) / 60f, session?.pagesRead ?: 0)
        }
    }
    val todaySession = sessionByDay[todayKey]
    val todayMinutes = ((todaySession?.readingSeconds ?: 0) / 60).coerceAtLeast(
        if ((todaySession?.readingSeconds ?: 0) > 0) 1 else 0
    )
    val todayPages = todaySession?.pagesRead ?: 0
    val goalTarget = dailyReadingGoalMinutes.coerceIn(5, 120)
    val goalProgress = (todayMinutes.toFloat() / goalTarget.toFloat()).coerceIn(0f, 1f)
    val goalReached = todayMinutes >= goalTarget
    val totalMinutes = totalReadingSeconds / 60
    val totalHoursLabel = if (totalMinutes >= 60) {
        "${totalMinutes / 60}h ${totalMinutes % 60}m"
    } else {
        "${totalMinutes}m"
    }

    // Estimated time remaining for active book based on reader's pace (defaults to 1.8 min/page if new)
    val minsPerPage = if (totalPagesRead >= 3 && totalReadingSeconds >= 60) {
        (totalReadingSeconds / 60f / totalPagesRead.toFloat()).coerceIn(0.6f, 6.0f)
    } else {
        1.8f
    }
    val etaLabel = activeBook?.let { book ->
        val remainingPages = (book.totalPages - (book.currentPage + 1)).coerceAtLeast(0)
        if (remainingPages == 0) {
            "সম্পূর্ণ পড়া শেষ!"
        } else {
            val estMins = (remainingPages * minsPerPage).toInt().coerceAtLeast(1)
            if (estMins >= 60) "~${estMins / 60} ঘন্টা ${estMins % 60} মিনিট বাকি ($remainingPages পাতা)"
            else "~$estMins মিনিট বাকি ($remainingPages পাতা)"
        }
    }

    val primaryColor = MaterialTheme.colorScheme.primary
    val trackColor = MaterialTheme.colorScheme.surfaceContainerHighest
    val maxDayMinutes = (last7Days.maxOfOrNull { it.second } ?: 1f).coerceAtLeast(5f)

    Card(
        shape = RoundedCornerShape(22.dp),
        colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surfaceContainerLow),
        modifier = modifier
            .fillMaxWidth()
            .testTag("reading_insights_card")
    ) {
        Column(
            modifier = Modifier.padding(20.dp),
            verticalArrangement = Arrangement.spacedBy(14.dp)
        ) {
            Row(
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                Icon(Icons.Default.Insights, contentDescription = null, tint = primaryColor)
                Column(modifier = Modifier.weight(1f)) {
                    Text(
                        "Reading Insights & Weekly Chart",
                        style = MaterialTheme.typography.titleMedium.copy(fontWeight = FontWeight.SemiBold)
                    )
                    Text(
                        text = "দৈনিক পড়ার সময়, পাতা ও সাপ্তাহিক অভ্যাস",
                        style = BanglaCaptionStyle,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                }
            }

            // Daily Reading Goal Ring + Target Chips
            Surface(
                color = MaterialTheme.colorScheme.surface,
                shape = RoundedCornerShape(16.dp),
                modifier = Modifier
                    .fillMaxWidth()
                    .testTag("daily_reading_goal_card")
            ) {
                Column(
                    modifier = Modifier.padding(14.dp),
                    verticalArrangement = Arrangement.spacedBy(10.dp)
                ) {
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(14.dp)
                    ) {
                        Box(
                            modifier = Modifier.size(64.dp),
                            contentAlignment = Alignment.Center
                        ) {
                            Canvas(modifier = Modifier.fillMaxSize()) {
                                val strokePx = 7.dp.toPx()
                                drawArc(
                                    color = trackColor,
                                    startAngle = -90f,
                                    sweepAngle = 360f,
                                    useCenter = false,
                                    style = Stroke(width = strokePx, cap = StrokeCap.Round)
                                )
                                if (goalProgress > 0f) {
                                    drawArc(
                                        color = primaryColor,
                                        startAngle = -90f,
                                        sweepAngle = 360f * goalProgress,
                                        useCenter = false,
                                        style = Stroke(width = strokePx, cap = StrokeCap.Round)
                                    )
                                }
                            }
                            Text(
                                text = "${(goalProgress * 100).toInt()}%",
                                style = MaterialTheme.typography.labelMedium.copy(fontWeight = FontWeight.Bold),
                                color = primaryColor
                            )
                        }
                        Column(modifier = Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(2.dp)) {
                            Row(
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.spacedBy(6.dp)
                            ) {
                                Text(
                                    text = "দৈনিক পড়ার লক্ষ্য",
                                    style = MaterialTheme.typography.titleSmall.copy(fontWeight = FontWeight.Bold)
                                )
                                if (goalReached) {
                                    Icon(
                                        Icons.Default.CheckCircle,
                                        contentDescription = "Goal reached",
                                        tint = primaryColor,
                                        modifier = Modifier.size(16.dp)
                                    )
                                }
                            }
                            Text(
                                text = if (goalReached) {
                                    "অভিনন্দন! আজকের $goalTarget মিনিটের লক্ষ্য পূরণ হয়েছে ($todayMinutes মি.)।"
                                } else {
                                    "আজ পড়া হয়েছে $todayMinutes / $goalTarget মিনিট • আর ${(goalTarget - todayMinutes).coerceAtLeast(1)} মি. বাকি"
                                },
                                style = BanglaCaptionStyle,
                                color = MaterialTheme.colorScheme.onSurfaceVariant
                            )
                        }
                    }

                    if (onSelectDailyReadingGoal != null) {
                        FlowRow(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.spacedBy(8.dp),
                            verticalArrangement = Arrangement.spacedBy(4.dp)
                        ) {
                            listOf(10, 15, 30, 45, 60).forEach { mins ->
                                FilterChip(
                                    selected = goalTarget == mins,
                                    onClick = { onSelectDailyReadingGoal(mins) },
                                    label = {
                                        Text(
                                            text = "${mins}m",
                                            maxLines = 1,
                                            softWrap = false
                                        )
                                    },
                                    modifier = Modifier.testTag("daily_goal_chip_$mins")
                                )
                            }
                        }
                    }
                }
            }

            // 3 compact KPI tiles
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(6.dp)
            ) {
                InsightMiniTile(
                    label = "আজ পড়া",
                    value = "${todayMinutes}m • $todayPages পাতা",
                    modifier = Modifier.weight(1f)
                )
                InsightMiniTile(
                    label = "মোট সময়",
                    value = "$totalHoursLabel • $totalPagesRead পাতা",
                    modifier = Modifier.weight(1f)
                )
                InsightMiniTile(
                    label = "স্ট্রিক",
                    value = "$studyStreakDays দিন",
                    modifier = Modifier.weight(0.78f)
                )
            }

            // 7-day bar chart
            Surface(
                color = MaterialTheme.colorScheme.surface,
                shape = RoundedCornerShape(16.dp),
                modifier = Modifier
                    .fillMaxWidth()
                    .testTag("reading_weekly_chart")
            ) {
                Column(
                    modifier = Modifier.padding(14.dp),
                    verticalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    Text(
                        text = "গত ৭ দিনের পড়ার সময় (মিনিট)",
                        style = MaterialTheme.typography.labelMedium,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                    Canvas(
                        modifier = Modifier
                            .fillMaxWidth()
                            .height(84.dp)
                    ) {
                        val count = last7Days.size.coerceAtLeast(1)
                        val slotWidth = size.width / count
                        val barWidth = (slotWidth * 0.48f).coerceIn(10f, 36f)
                        last7Days.forEachIndexed { index, (_, mins, _) ->
                            val left = index * slotWidth + (slotWidth - barWidth) / 2f
                            // Background track
                            drawRoundRect(
                                color = trackColor,
                                topLeft = Offset(left, 4f),
                                size = Size(barWidth, size.height - 8f),
                                cornerRadius = CornerRadius(10f, 10f)
                            )
                            val frac = (mins / maxDayMinutes).coerceIn(0f, 1f)
                            val barHeight = ((size.height - 8f) * frac).coerceAtLeast(if (mins > 0f) 10f else 0f)
                            if (barHeight > 0f) {
                                drawRoundRect(
                                    color = primaryColor,
                                    topLeft = Offset(left, size.height - 4f - barHeight),
                                    size = Size(barWidth, barHeight),
                                    cornerRadius = CornerRadius(10f, 10f)
                                )
                            }
                        }
                    }
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.SpaceAround
                    ) {
                        last7Days.forEach { (dayLabel, mins, _) ->
                            Column(horizontalAlignment = Alignment.CenterHorizontally) {
                                Text(
                                    text = "${mins.toInt()}m",
                                    style = MaterialTheme.typography.labelSmall,
                                    color = MaterialTheme.colorScheme.primary
                                )
                                Text(
                                    text = dayLabel,
                                    style = MaterialTheme.typography.labelSmall,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant
                                )
                            }
                        }
                    }
                }
            }

            if (activeBook != null && etaLabel != null) {
                Surface(
                    color = MaterialTheme.colorScheme.primaryContainer.copy(alpha = 0.45f),
                    shape = RoundedCornerShape(12.dp),
                    modifier = Modifier.fillMaxWidth()
                ) {
                    Column(
                        modifier = Modifier.padding(12.dp),
                        verticalArrangement = Arrangement.spacedBy(2.dp)
                    ) {
                        Text(
                            text = "চলমান বই: ${activeBook.title}",
                            style = MaterialTheme.typography.labelMedium.copy(fontWeight = FontWeight.SemiBold),
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis
                        )
                        Text(
                            text = "আনুমানিক সময়: $etaLabel",
                            style = BanglaCaptionStyle,
                            color = MaterialTheme.colorScheme.primary
                        )
                    }
                }
            }
        }
    }
}

@Composable
private fun InsightMiniTile(
    label: String,
    value: String,
    modifier: Modifier = Modifier
) {
    Surface(
        color = MaterialTheme.colorScheme.surface,
        shape = RoundedCornerShape(14.dp),
        modifier = modifier
    ) {
        Column(
            modifier = Modifier.padding(horizontal = 8.dp, vertical = 9.dp),
            verticalArrangement = Arrangement.spacedBy(3.dp)
        ) {
            Text(
                text = label,
                style = MaterialTheme.typography.labelSmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis
            )
            Text(
                text = value,
                style = MaterialTheme.typography.labelMedium.copy(fontWeight = FontWeight.Bold),
                color = MaterialTheme.colorScheme.onSurface,
                maxLines = 2,
                overflow = TextOverflow.Ellipsis
            )
        }
    }
}

/**
 * Bangla-English Literary Quote Card Preview & Share Sheet (WhatsApp / Facebook / Instagram).
 */
@Composable
fun QuoteCardShareSheet(
    sourceQuote: String,
    banglaTranslation: String,
    bookTitle: String,
    pageNumber: Int,
    onShared: (String) -> Unit,
    modifier: Modifier = Modifier
) {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    var selectedTheme by remember { mutableStateOf(QuoteCardTheme.PARCHMENT) }
    var isExporting by remember { mutableStateOf(false) }

    val cardFillColor = Color(selectedTheme.cardFill)
    val borderColor = Color(selectedTheme.borderColor)
    val accentColor = Color(selectedTheme.accentColor)
    val sourceColor = Color(selectedTheme.sourceTextColor)
    val banglaColor = Color(selectedTheme.banglaTextColor)
    val metaColor = Color(selectedTheme.metaTextColor)

    Column(
        modifier = modifier
            .fillMaxWidth()
            .verticalScroll(rememberScrollState())
            .padding(horizontal = 20.dp, vertical = 10.dp)
            .testTag("quote_card_share_sheet"),
        verticalArrangement = Arrangement.spacedBy(14.dp)
    ) {
        Row(
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(8.dp)
        ) {
            Icon(Icons.Default.Share, contentDescription = null, tint = MaterialTheme.colorScheme.primary)
            Text(
                text = "লিটারারি কোট কার্ড শেয়ার",
                style = MaterialTheme.typography.titleLarge.copy(fontWeight = FontWeight.Bold)
            )
        }

        // Theme selector chips
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.spacedBy(8.dp)
        ) {
            QuoteCardTheme.entries.forEach { theme ->
                FilterChip(
                    selected = selectedTheme == theme,
                    onClick = { selectedTheme = theme },
                    label = { Text(theme.labelBangla) },
                    modifier = Modifier.testTag("quote_theme_${theme.id}")
                )
            }
        }

        // Live literary card preview
        Surface(
            color = cardFillColor,
            shape = RoundedCornerShape(20.dp),
            border = BorderStroke(1.5.dp, borderColor),
            shadowElevation = 6.dp,
            modifier = Modifier
                .fillMaxWidth()
                .testTag("quote_card_preview")
        ) {
            Column(
                modifier = Modifier.padding(20.dp),
                verticalArrangement = Arrangement.spacedBy(10.dp)
            ) {
                Text(
                    text = "“",
                    style = MaterialTheme.typography.displaySmall.copy(fontWeight = FontWeight.Bold),
                    color = accentColor
                )
                Text(
                    text = sourceQuote.trim().take(280),
                    style = MaterialTheme.typography.bodyMedium.copy(fontStyle = FontStyle.Italic),
                    color = sourceColor
                )
                Box(
                    modifier = Modifier
                        .width(52.dp)
                        .height(3.dp)
                        .clip(CircleShape)
                        .background(accentColor)
                )
                Text(
                    text = banglaTranslation.trim().take(340),
                    style = MaterialTheme.typography.bodyLarge.copy(
                        fontFamily = resolveBanglaFontFamily("serif"),
                        fontWeight = FontWeight.Medium
                    ),
                    color = banglaColor
                )
                HorizontalDivider(color = borderColor.copy(alpha = 0.45f))
                Column(verticalArrangement = Arrangement.spacedBy(1.dp)) {
                    Text(
                        text = bookTitle.ifBlank { "BoiPoka Literary Note" },
                        style = MaterialTheme.typography.labelLarge.copy(fontWeight = FontWeight.Bold),
                        color = sourceColor,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis
                    )
                    Text(
                        text = "Page $pageNumber • BoiPoka Studio",
                        style = MaterialTheme.typography.labelSmall,
                        color = metaColor
                    )
                }
            }
        }

        Button(
            onClick = {
                if (isExporting) return@Button
                isExporting = true
                scope.launch {
                    try {
                        val file = QuoteCardGenerator.saveQuoteCardPng(
                            context = context,
                            sourceQuote = sourceQuote,
                            banglaTranslation = banglaTranslation,
                            bookTitle = bookTitle,
                            pageNumber = pageNumber,
                            theme = selectedTheme
                        )
                        QuoteCardGenerator.shareQuoteCardFile(context, file, bookTitle)
                        onShared("কোট কার্ড শেয়ারের জন্য তৈরি হয়েছে!")
                    } catch (e: Exception) {
                        onShared("কোট কার্ড তৈরি করা যায়নি: ${e.localizedMessage ?: "error"}")
                    } finally {
                        isExporting = false
                    }
                }
            },
            enabled = !isExporting && sourceQuote.isNotBlank() && banglaTranslation.isNotBlank(),
            contentPadding = PaddingValues(vertical = 13.dp),
            modifier = Modifier
                .fillMaxWidth()
                .testTag("quote_card_share_button")
        ) {
            if (isExporting) {
                CircularProgressIndicator(
                    modifier = Modifier.size(18.dp),
                    strokeWidth = 2.dp,
                    color = MaterialTheme.colorScheme.onPrimary
                )
                Spacer(Modifier.width(8.dp))
                Text("কার্ড তৈরি হচ্ছে...")
            } else {
                Icon(Icons.Default.Share, contentDescription = null, modifier = Modifier.size(18.dp))
                Spacer(Modifier.width(8.dp))
                Text("ইমেজ শেয়ার করুন (WhatsApp / Facebook)")
            }
        }

        Spacer(Modifier.height(14.dp))
    }
}

