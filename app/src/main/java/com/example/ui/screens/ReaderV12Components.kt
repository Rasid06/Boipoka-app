package com.example.ui.screens

import android.content.Intent
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyListState
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.filled.EditNote
import androidx.compose.material.icons.filled.Pause
import androidx.compose.material.icons.filled.PlayArrow
import androidx.compose.material.icons.filled.Share
import androidx.compose.material.icons.filled.SlowMotionVideo
import androidx.compose.material3.Button
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.FilterChip
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.runtime.snapshotFlow
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.util.LruCache
import androidx.compose.runtime.produceState
import androidx.compose.ui.graphics.ImageBitmap
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import androidx.compose.foundation.Image
import androidx.compose.foundation.layout.heightIn
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.example.data.local.WordEntryEntity
import com.example.data.pdf.EpubContentBlock
import com.example.data.pdf.EpubPage
import com.example.ui.theme.BanglaCaptionStyle
import com.example.ui.theme.LocalBanglaReadingConfig
import com.example.ui.theme.resolveBanglaFontFamily
import kotlinx.coroutines.flow.distinctUntilChanged
import java.util.Locale

// Memory-bounded KB cache (max 8 MB) for decoded EPUB inline chapter illustrations
private val EpubInlineImageCache = object : LruCache<String, ImageBitmap>(
    minOf((Runtime.getRuntime().maxMemory() / 1024L / 20L).toInt(), 8 * 1024).coerceAtLeast(2 * 1024)
) {
    override fun sizeOf(key: String, value: ImageBitmap): Int {
        return ((value.width.toLong() * value.height.toLong() * 4L) / 1024L).toInt().coerceAtLeast(1)
    }
}

internal fun trimEpubInlineImageCache() {
    EpubInlineImageCache.evictAll()
}

internal fun decodeDownsampledEpubImage(bytes: ByteArray, maxDimensionPx: Int = 1080): ImageBitmap? {
    if (bytes.isEmpty()) return null
    val bounds = BitmapFactory.Options().apply { inJustDecodeBounds = true }
    BitmapFactory.decodeByteArray(bytes, 0, bytes.size, bounds)
    if (bounds.outWidth <= 0 || bounds.outHeight <= 0) return null

    var sampleSize = 1
    val maxSide = maxOf(bounds.outWidth, bounds.outHeight)
    while (maxSide / (sampleSize * 2) >= maxDimensionPx) {
        sampleSize *= 2
    }
    val decodeOpts = BitmapFactory.Options().apply {
        inSampleSize = sampleSize
        inPreferredConfig = Bitmap.Config.RGB_565
    }
    return BitmapFactory.decodeByteArray(bytes, 0, bytes.size, decodeOpts)?.asImageBitmap()
}

/**
 * Native Reflowable EPUB Reader Canvas with Paper / Sepia / Night themes,
 * adjustable typography, and one-tap paragraph translation into BoiPoka's Floating Popover.
 */
@Composable
fun EpubReflowReaderView(
    pages: List<EpubPage>,
    lazyListState: LazyListState,
    paperMode: String,
    fontSizeSp: Int,
    onVisiblePageChanged: (Int) -> Unit,
    onTapParagraphToTranslate: (pageIndex: Int, paragraph: String) -> Unit,
    onBlankTapToggleChrome: () -> Unit,
    modifier: Modifier = Modifier
) {
    val bgColor = when (paperMode) {
        "sepia" -> Color(0xFFF4ECD8)
        "night" -> Color(0xFF101318)
        else -> Color(0xFFFCFBF7)
    }
    val textColor = when (paperMode) {
        "sepia" -> Color(0xFF332619)
        "night" -> Color(0xFFE5E7EB)
        else -> Color(0xFF1A1C1E)
    }
    val mutedColor = when (paperMode) {
        "sepia" -> Color(0xFF7B6751)
        "night" -> Color(0xFF94A3B8)
        else -> Color(0xFF64748B)
    }

    LaunchedEffect(lazyListState, pages.size) {
        snapshotFlow { lazyListState.firstVisibleItemIndex }
            .distinctUntilChanged()
            .collect { idx ->
                if (idx in pages.indices) {
                    onVisiblePageChanged(idx)
                }
            }
    }

    val readingConfig = LocalBanglaReadingConfig.current

    LazyColumn(
        state = lazyListState,
        modifier = modifier
            .fillMaxSize()
            .background(bgColor)
            .testTag("epub_reflow_reader"),
        horizontalAlignment = Alignment.CenterHorizontally,
        contentPadding = PaddingValues(start = 18.dp, end = 18.dp, top = 20.dp, bottom = 110.dp),
        verticalArrangement = Arrangement.spacedBy(20.dp)
    ) {
        items(pages, key = { it.pageIndex }) { page ->
            Column(
                modifier = Modifier
                    .fillMaxWidth(readingConfig.clampedWidthFraction)
                    .clickable { onBlankTapToggleChrome() },
                verticalArrangement = Arrangement.spacedBy(readingConfig.paragraphSpacing)
            ) {
                Text(
                    text = page.chapterTitle,
                    style = MaterialTheme.typography.labelLarge.copy(
                        fontWeight = FontWeight.Bold,
                        letterSpacing = 0.4.sp
                    ),
                    color = MaterialTheme.colorScheme.primary
                )

                val blocksToRender = page.blocks.ifEmpty {
                    page.paragraphs.map { EpubContentBlock.Paragraph(it) }
                }
                var paraCounter = 0

                blocksToRender.forEachIndexed { bIdx, block ->
                    when (block) {
                        is EpubContentBlock.Heading -> {
                            Text(
                                text = block.text,
                                style = MaterialTheme.typography.titleMedium.copy(
                                    fontSize = (fontSizeSp.coerceIn(14, 24) + if (block.level <= 1) 4 else 2).sp,
                                    fontWeight = FontWeight.Bold,
                                    letterSpacing = readingConfig.letterSpacingSp.sp
                                ),
                                color = textColor,
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .clip(RoundedCornerShape(8.dp))
                                    .clickable { onTapParagraphToTranslate(page.pageIndex, block.text) }
                                    .padding(top = 6.dp, bottom = 2.dp)
                            )
                        }

                        is EpubContentBlock.ImageBlock -> {
                            val imageCacheKey = "${page.pageIndex}_${bIdx}_${block.imageBytes.size}"
                            val cachedImage = remember(imageCacheKey) {
                                EpubInlineImageCache.get(imageCacheKey)
                            }
                            val decodedImage by produceState<ImageBitmap?>(
                                initialValue = cachedImage,
                                key1 = imageCacheKey
                            ) {
                                if (value != null) return@produceState
                                val loaded = withContext(Dispatchers.Default) {
                                    runCatching {
                                        decodeDownsampledEpubImage(block.imageBytes, maxDimensionPx = 1080)
                                    }.getOrNull()
                                }
                                if (loaded != null) {
                                    EpubInlineImageCache.put(imageCacheKey, loaded)
                                }
                                value = loaded
                            }
                            if (decodedImage != null) {
                                Surface(
                                    shape = RoundedCornerShape(12.dp),
                                    color = mutedColor.copy(alpha = 0.08f),
                                    modifier = Modifier.fillMaxWidth()
                                ) {
                                    Column(
                                        modifier = Modifier.padding(8.dp),
                                        horizontalAlignment = Alignment.CenterHorizontally,
                                        verticalArrangement = Arrangement.spacedBy(4.dp)
                                    ) {
                                        Image(
                                            bitmap = decodedImage!!,
                                            contentDescription = block.altText.ifBlank { "Chapter illustration" },
                                            contentScale = ContentScale.Fit,
                                            modifier = Modifier
                                                .fillMaxWidth()
                                                .heightIn(max = 320.dp)
                                                .clip(RoundedCornerShape(8.dp))
                                        )
                                        if (block.altText.isNotBlank()) {
                                            Text(
                                                text = block.altText,
                                                style = MaterialTheme.typography.labelSmall,
                                                color = mutedColor
                                            )
                                        }
                                    }
                                }
                            }
                        }

                        is EpubContentBlock.Paragraph -> {
                            val pIdx = paraCounter++
                            val baseStyle = readingConfig.toBodyTextStyle(
                                overrideFontSizeSp = fontSizeSp.coerceIn(14, 24),
                                overrideLineHeightMultiplier = readingConfig.lineHeightMultiplier.coerceAtLeast(1.45f)
                            ).copy(
                                fontStyle = if (block.isItalic || block.isQuote) FontStyle.Italic else FontStyle.Normal,
                                fontWeight = if (block.isBold) FontWeight.SemiBold else FontWeight.Normal
                            )
                            if (block.isQuote) {
                                Surface(
                                    color = mutedColor.copy(alpha = 0.12f),
                                    shape = RoundedCornerShape(10.dp),
                                    modifier = Modifier
                                        .fillMaxWidth()
                                        .clickable { onTapParagraphToTranslate(page.pageIndex, block.plainText) }
                                        .testTag("epub_para_${page.pageIndex}_$pIdx")
                                ) {
                                    Text(
                                        text = block.plainText,
                                        style = baseStyle,
                                        color = textColor.copy(alpha = 0.92f),
                                        modifier = Modifier.padding(horizontal = 12.dp, vertical = 8.dp)
                                    )
                                }
                            } else {
                                Text(
                                    text = block.plainText,
                                    style = baseStyle,
                                    color = textColor,
                                    modifier = Modifier
                                        .fillMaxWidth()
                                        .clip(RoundedCornerShape(8.dp))
                                        .clickable {
                                            onTapParagraphToTranslate(page.pageIndex, block.plainText)
                                        }
                                        .padding(vertical = 3.dp)
                                        .testTag("epub_para_${page.pageIndex}_$pIdx")
                                )
                            }
                        }
                    }
                }

                HorizontalDivider(color = mutedColor.copy(alpha = 0.22f))
            }
        }
    }
}

/**
 * All-Highlights & Personal Notes Notebook Sheet for the current book.
 * Filter by highlight color or notes, jump straight to page, or share full Markdown notebook.
 */
@Composable
fun HighlightsNotebookSheet(
    bookTitle: String,
    entries: List<WordEntryEntity>,
    onJumpToPage: (Int) -> Unit,
    onSharedNotice: (String) -> Unit,
    modifier: Modifier = Modifier
) {
    val context = LocalContext.current
    var selectedFilter by remember { mutableStateOf("all") } // "all" | "notes" | "yellow" | "green" | "blue" | "pink"

    val notebookItems = remember(entries, selectedFilter) {
        entries.filter { entry ->
            val hasAnnotation = entry.highlightColor.isNotBlank() || entry.personalNote.isNotBlank()
            if (!hasAnnotation) return@filter false
            when (selectedFilter) {
                "notes" -> entry.personalNote.isNotBlank()
                "all" -> true
                else -> entry.highlightColor.equals(selectedFilter, ignoreCase = true)
            }
        }.sortedBy { it.pageNumber }
    }

    Column(
        modifier = modifier
            .fillMaxWidth()
            .heightIn(min = 380.dp, max = 560.dp)
            .padding(horizontal = 16.dp, vertical = 8.dp)
            .testTag("highlights_notebook_sheet"),
        verticalArrangement = Arrangement.spacedBy(12.dp)
    ) {
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalAlignment = Alignment.CenterVertically
        ) {
            Column(modifier = Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(2.dp)) {
                Text(
                    text = "হাইলাইট ও নোটবুক (${notebookItems.size})",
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

            if (notebookItems.isNotEmpty()) {
                Button(
                    onClick = {
                        val markdown = buildNotebookMarkdown(bookTitle, notebookItems)
                        val shareIntent = Intent(Intent.ACTION_SEND).apply {
                            type = "text/plain"
                            putExtra(Intent.EXTRA_SUBJECT, "$bookTitle — BoiPoka Highlights")
                            putExtra(Intent.EXTRA_TEXT, markdown)
                        }
                        context.startActivity(
                            Intent.createChooser(shareIntent, "নোটবুক শেয়ার করুন")
                                .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
                        )
                        onSharedNotice("হাইলাইট নোটবুক শেয়ারের জন্য প্রস্তুত!")
                    },
                    contentPadding = PaddingValues(horizontal = 12.dp, vertical = 6.dp),
                    modifier = Modifier.testTag("notebook_share_button")
                ) {
                    Icon(Icons.Default.Share, contentDescription = null, modifier = Modifier.size(16.dp))
                    Spacer(Modifier.width(5.dp))
                    Text("শেয়ার")
                }
            }
        }

        // Color & Notes filter bar
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .horizontalScroll(rememberScrollState()),
            horizontalArrangement = Arrangement.spacedBy(6.dp)
        ) {
            val filters = listOf(
                "all" to "সব",
                "notes" to "নোটস",
                "green" to "সবুজ",
                "yellow" to "হলুদ",
                "blue" to "নীল",
                "pink" to "গোলাপি"
            )
            filters.forEach { (key, label) ->
                FilterChip(
                    selected = selectedFilter == key,
                    onClick = { selectedFilter = key },
                    label = { Text(label) },
                    modifier = Modifier.testTag("notebook_filter_$key")
                )
            }
        }

        if (notebookItems.isEmpty()) {
            Surface(
                color = MaterialTheme.colorScheme.surfaceContainerLow,
                shape = RoundedCornerShape(16.dp),
                modifier = Modifier.fillMaxWidth()
            ) {
                Column(
                    modifier = Modifier.padding(18.dp),
                    verticalArrangement = Arrangement.spacedBy(6.dp)
                ) {
                    Icon(
                        Icons.Default.EditNote,
                        contentDescription = null,
                        tint = MaterialTheme.colorScheme.primary,
                        modifier = Modifier.size(28.dp)
                    )
                    Text(
                        text = "এখনো কোনো হাইলাইট বা নোট পাওয়া যায়নি",
                        style = MaterialTheme.typography.titleSmall.copy(fontWeight = FontWeight.SemiBold)
                    )
                    Text(
                        text = "বই পড়ার সময় যেকোনো লাইন সিলেক্ট করে রঙিন হাইলাইট বা Note সেভ করলে সব এখানে গুছিয়ে দেখা যাবে।",
                        style = BanglaCaptionStyle,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                }
            }
        } else {
            LazyColumn(
                modifier = Modifier
                    .fillMaxWidth()
                    .weight(1f, fill = false),
                verticalArrangement = Arrangement.spacedBy(8.dp),
                contentPadding = PaddingValues(bottom = 16.dp)
            ) {
                items(notebookItems, key = { it.id }) { item ->
                    val dotColor = highlightSwatchColor(item.highlightColor)
                    Card(
                        shape = RoundedCornerShape(14.dp),
                        colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surfaceContainerLow),
                        modifier = Modifier
                            .fillMaxWidth()
                            .clickable { onJumpToPage(item.pageNumber) }
                            .testTag("notebook_entry_${item.id}")
                    ) {
                        Column(
                            modifier = Modifier.padding(13.dp),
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
                                    Box(
                                        modifier = Modifier
                                            .size(10.dp)
                                            .clip(CircleShape)
                                            .background(dotColor)
                                    )
                                    Text(
                                        text = "Page ${item.pageNumber + 1}",
                                        style = MaterialTheme.typography.labelMedium.copy(fontWeight = FontWeight.Bold),
                                        color = MaterialTheme.colorScheme.primary
                                    )
                                }
                                if (item.highlightColor.isNotBlank()) {
                                    Text(
                                        text = item.highlightColor.uppercase(Locale.US),
                                        style = MaterialTheme.typography.labelSmall,
                                        color = MaterialTheme.colorScheme.onSurfaceVariant
                                    )
                                }
                            }
                            Text(
                                text = "“${item.word}”",
                                style = MaterialTheme.typography.bodyMedium.copy(fontWeight = FontWeight.SemiBold),
                                maxLines = 3,
                                overflow = TextOverflow.Ellipsis
                            )
                            if (item.banglaMeaning.isNotBlank()) {
                                Text(
                                    text = item.banglaMeaning,
                                    style = MaterialTheme.typography.bodySmall.copy(
                                        fontFamily = resolveBanglaFontFamily("serif")
                                    ),
                                    color = MaterialTheme.colorScheme.primary,
                                    maxLines = 3,
                                    overflow = TextOverflow.Ellipsis
                                )
                            }
                            if (item.personalNote.isNotBlank()) {
                                Surface(
                                    color = MaterialTheme.colorScheme.secondaryContainer.copy(alpha = 0.5f),
                                    shape = RoundedCornerShape(10.dp),
                                    modifier = Modifier.fillMaxWidth()
                                ) {
                                    Text(
                                        text = "নোট: ${item.personalNote}",
                                        style = BanglaCaptionStyle,
                                        color = MaterialTheme.colorScheme.onSecondaryContainer,
                                        modifier = Modifier.padding(horizontal = 10.dp, vertical = 6.dp)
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

private fun highlightSwatchColor(colorKey: String): Color = when (colorKey.lowercase(Locale.US)) {
    "green" -> Color(0xFF22C55E)
    "yellow" -> Color(0xFFF59E0B)
    "blue" -> Color(0xFF3B82F6)
    "pink" -> Color(0xFFEC4899)
    else -> Color(0xFF94A3B8)
}

internal fun buildNotebookMarkdown(bookTitle: String, items: List<WordEntryEntity>): String = buildString {
    appendLine("# $bookTitle — BoiPoka Studio v13 Highlights & Notes")
    appendLine()
    items.forEach { entry ->
        appendLine("## Page ${entry.pageNumber + 1}")
        appendLine("> ${entry.word}")
        if (entry.banglaMeaning.isNotBlank()) {
            appendLine("- **বাংলা:** ${entry.banglaMeaning}")
        }
        if (entry.personalNote.isNotBlank()) {
            appendLine("- **নোট:** ${entry.personalNote}")
        }
        appendLine()
    }
}

/**
 * Compact floating capsule for Hands-Free Smooth Auto-Scroll Mode.
 */
@Composable
fun AutoScrollFloatingCapsule(
    isRunning: Boolean,
    speed: Float,
    onToggleRunning: () -> Unit,
    onCycleSpeed: () -> Unit,
    onClose: () -> Unit,
    modifier: Modifier = Modifier
) {
    Surface(
        color = MaterialTheme.colorScheme.surfaceContainerHigh.copy(alpha = 0.95f),
        shape = RoundedCornerShape(999.dp),
        border = BorderStroke(1.dp, MaterialTheme.colorScheme.primary.copy(alpha = 0.45f)),
        shadowElevation = 8.dp,
        modifier = modifier.testTag("auto_scroll_capsule")
    ) {
        Row(
            modifier = Modifier.padding(horizontal = 10.dp, vertical = 4.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(4.dp)
        ) {
            Icon(
                Icons.Default.SlowMotionVideo,
                contentDescription = null,
                tint = MaterialTheme.colorScheme.primary,
                modifier = Modifier.size(18.dp)
            )
            IconButton(
                onClick = onToggleRunning,
                modifier = Modifier
                    .size(36.dp)
                    .testTag("auto_scroll_play_pause")
            ) {
                Icon(
                    imageVector = if (isRunning) Icons.Default.Pause else Icons.Default.PlayArrow,
                    contentDescription = if (isRunning) "Pause Auto-Scroll" else "Resume Auto-Scroll",
                    tint = MaterialTheme.colorScheme.primary
                )
            }
            Surface(
                color = MaterialTheme.colorScheme.primaryContainer,
                shape = RoundedCornerShape(50),
                modifier = Modifier
                    .clickable { onCycleSpeed() }
                    .testTag("auto_scroll_speed_chip")
            ) {
                Text(
                    text = "${String.format(Locale.US, "%.1f", speed)}x",
                    style = MaterialTheme.typography.labelMedium.copy(fontWeight = FontWeight.Bold),
                    color = MaterialTheme.colorScheme.onPrimaryContainer,
                    modifier = Modifier.padding(horizontal = 10.dp, vertical = 4.dp)
                )
            }
            IconButton(
                onClick = onClose,
                modifier = Modifier
                    .size(34.dp)
                    .testTag("auto_scroll_close")
            ) {
                Icon(
                    Icons.Default.Close,
                    contentDescription = "Close Auto-Scroll",
                    modifier = Modifier.size(16.dp)
                )
            }
        }
    }
}
