package com.example.ui.screens

import android.content.Intent
import android.graphics.Bitmap
import android.net.Uri
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.core.Spring
import androidx.compose.animation.core.spring
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.slideInVertically
import androidx.compose.animation.slideOutVertically
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.gestures.awaitFirstDown
import androidx.compose.foundation.gestures.calculateZoom
import androidx.compose.foundation.gestures.detectDragGesturesAfterLongPress
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyListState
import androidx.compose.foundation.pager.HorizontalPager
import androidx.compose.foundation.pager.PagerState
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.selection.SelectionContainer
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.KeyboardArrowLeft
import androidx.compose.material.icons.automirrored.filled.KeyboardArrowRight
import androidx.compose.material.icons.automirrored.filled.MenuBook
import androidx.compose.material.icons.automirrored.filled.VolumeUp
import androidx.compose.material.icons.filled.AutoAwesome
import androidx.compose.material.icons.filled.Bookmark
import androidx.compose.material.icons.filled.BookmarkBorder
import androidx.compose.material.icons.filled.Check
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.filled.ContentCopy
import androidx.compose.material.icons.filled.Description
import androidx.compose.material.icons.filled.EditNote
import androidx.compose.material.icons.filled.Forum
import androidx.compose.material.icons.filled.Headphones
import androidx.compose.material.icons.filled.Lightbulb
import androidx.compose.material.icons.filled.Share
import androidx.compose.material.icons.filled.Refresh
import androidx.compose.material.icons.filled.TouchApp
import androidx.compose.material.icons.filled.Tune
import androidx.compose.material.icons.filled.ZoomIn
import androidx.compose.material.icons.filled.ZoomOut
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.derivedStateOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.runtime.snapshotFlow
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.drawWithContent
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.ColorFilter
import androidx.compose.ui.graphics.ColorMatrix
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.graphics.drawscope.clipRect
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.zIndex
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.layout.onSizeChanged
import androidx.compose.ui.platform.LocalClipboardManager
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalHapticFeedback
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.IntSize
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.example.BuildConfig
import com.example.data.ai.getAppCheckDebugToken
import com.example.data.ai.getFirebaseAppCheckConsoleUrl
import com.example.data.local.WordEntryEntity
import com.example.data.pdf.PdfBookSession
import com.example.data.pdf.PdfPageTextLayout
import com.example.data.pdf.PdfWordBox
import com.example.ui.theme.HindSiliguriFontFamily
import com.example.ui.theme.LocalReduceAnimations
import com.example.ui.theme.ReaderNightCanvas
import com.example.ui.theme.ReaderSepiaCanvas
import com.example.viewmodel.ActivePdfSelection
import com.example.viewmodel.AiTaskState
import com.example.viewmodel.LookupCardItem
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlin.math.PI
import kotlin.math.abs
import kotlin.math.sin

private val PopoverSurfaceObsidian = Color(0xF710161E)
private val PopoverBorderObsidian = Color(0xFF243242)
private val PopoverEmeraldTop = Color(0xFF0E2924)
private val PopoverEmeraldBottom = Color(0xFF0A1B19)
private val PopoverEmeraldBorder = Color(0xFF1F6354)
private val PopoverEmeraldAccent = Color(0xFF34D399)
private val PopoverAmberNote = Color(0xFFF5C16C)
private val FloatingBarBg = Color(0xF210161E)
private val FloatingBarBorder = Color(0xFF263445)

fun resolveHighlightColorPalette(colorKey: String): Pair<Color, Color> = when (colorKey.lowercase()) {
    "amber" -> Color(0xFFF59E0B).copy(alpha = 0.28f) to Color(0xFFFBBF24).copy(alpha = 0.92f)
    "sky" -> Color(0xFF0EA5E9).copy(alpha = 0.28f) to Color(0xFF38BDF8).copy(alpha = 0.92f)
    "rose" -> Color(0xFFF43F5E).copy(alpha = 0.28f) to Color(0xFFFB7185).copy(alpha = 0.92f)
    else -> Color(0xFF10B981).copy(alpha = 0.28f) to Color(0xFF34D399).copy(alpha = 0.90f)
}

private fun resolvePdfCanvasBg(paperMode: String): Color = when (paperMode) {
    "sepia" -> ReaderSepiaCanvas
    "night" -> ReaderNightCanvas
    else -> Color(0xFFE7E2D8)
}

@Composable
private fun rememberPdfColorFilter(paperMode: String): ColorFilter? = remember(paperMode) {
    when (paperMode) {
        "sepia" -> ColorFilter.colorMatrix(
            ColorMatrix(
                floatArrayOf(
                    0.95f, 0f, 0f, 0f, 0f,
                    0f, 0.90f, 0f, 0f, 0f,
                    0f, 0f, 0.80f, 0f, 0f,
                    0f, 0f, 0f, 1f, 0f
                )
            )
        )
        "night" -> ColorFilter.colorMatrix(
            ColorMatrix(
                floatArrayOf(
                    -0.84f, 0f, 0f, 0f, 232f,
                    0f, -0.83f, 0f, 0f, 234f,
                    0f, 0f, -0.82f, 0f, 236f,
                    0f, 0f, 0f, 1f, 0f
                )
            )
        )
        else -> null
    }
}

@Composable
fun ContinuousPdfCanvas(
    session: PdfBookSession?,
    totalPages: Int,
    listState: LazyListState,
    zoomScale: Float,
    paperMode: String,
    tapTranslateEnabled: Boolean,
    activeSelection: ActivePdfSelection?,
    onZoomChange: (Float) -> Unit,
    onVisiblePageChanged: (Int) -> Unit,
    onSelectionCommitted: (ActivePdfSelection) -> Unit,
    onEmptyAreaTapped: () -> Unit,
    onRenderTimeMs: (Long) -> Unit,
    modifier: Modifier = Modifier,
    savedWordsForBook: List<WordEntryEntity> = emptyList(),
    activeReadAlongPageIndex: Int? = null,
    activeReadAlongSentenceIndex: Int? = null
) {
    val canvasBg = resolvePdfCanvasBg(paperMode)
    val colorFilter = rememberPdfColorFilter(paperMode)

    LaunchedEffect(listState) {
        snapshotFlow {
            val layoutInfo = listState.layoutInfo
            val visible = layoutInfo.visibleItemsInfo
            if (visible.isEmpty()) {
                listState.firstVisibleItemIndex
            } else {
                val viewportCenter = (layoutInfo.viewportStartOffset + layoutInfo.viewportEndOffset) / 2
                visible.minByOrNull { item ->
                    val itemCenter = item.offset + item.size / 2
                    abs(itemCenter - viewportCenter)
                }?.index ?: listState.firstVisibleItemIndex
            }
        }
            .distinctUntilChanged()
            .collect { pageIdx ->
                session?.prefetchAdjacentPages(pageIdx)
                onVisiblePageChanged(pageIdx)
            }
    }

    val horizontalScrollState = rememberScrollState()
    val latestZoom by rememberUpdatedState(zoomScale)
    val density = LocalDensity.current

    BoxWithConstraints(
        modifier = modifier
            .fillMaxSize()
            .background(canvasBg)
            // Two-finger-only pinch zoom so 1-finger vertical touch scrolling NEVER gets blocked
            .pointerInput(Unit) {
                awaitEachGesture {
                    awaitFirstDown(requireUnconsumed = false)
                    var currentZoom = latestZoom
                    do {
                        val event = awaitPointerEvent()
                        val pressedCount = event.changes.count { it.pressed }
                        if (pressedCount >= 2) {
                            val zoomChange = event.calculateZoom()
                            if (abs(zoomChange - 1f) > 0.005f) {
                                currentZoom = (currentZoom * zoomChange).coerceIn(1f, 3.0f)
                                onZoomChange(currentZoom)
                                event.changes.forEach { it.consume() }
                            }
                        }
                    } while (event.changes.any { it.pressed })
                }
            }
    ) {
        val viewportWidth = maxWidth
        val viewportWidthPx = with(density) { viewportWidth.toPx() }
        val targetPageWidth = viewportWidth * zoomScale.coerceIn(1f, 3.0f)

        // Automatically center the zoomed page horizontally so margins don't push text off-screen!
        LaunchedEffect(zoomScale, viewportWidthPx) {
            if (zoomScale <= 1.02f) {
                horizontalScrollState.scrollTo(0)
            } else {
                val extraPx = ((zoomScale - 1f) * viewportWidthPx).coerceAtLeast(0f)
                horizontalScrollState.scrollTo((extraPx / 2f).toInt())
            }
        }

        if (session == null || totalPages <= 0) {
            Box(modifier = Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
                Column(
                    modifier = Modifier.padding(28.dp),
                    horizontalAlignment = Alignment.CenterHorizontally,
                    verticalArrangement = Arrangement.spacedBy(10.dp)
                ) {
                    CircularProgressIndicator(
                        color = PopoverEmeraldAccent,
                        strokeWidth = 2.5.dp,
                        modifier = Modifier.size(30.dp)
                    )
                    Text(
                        text = "Opening your book...",
                        style = MaterialTheme.typography.titleMedium
                    )
                    Text(
                        text = "Tap any word, double-tap a sentence, or long-press & drag to translate.",
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                }
            }
        } else {
            val hScrollModifier = if (zoomScale > 1.02f) {
                Modifier.horizontalScroll(horizontalScrollState)
            } else {
                Modifier
            }

            val highlightsByPage = remember(savedWordsForBook) {
                savedWordsForBook.filter { it.hasHighlight }.groupBy { it.pageNumber }
            }

            Box(
                modifier = Modifier
                    .fillMaxSize()
                    .then(hScrollModifier)
            ) {
                LazyColumn(
                    state = listState,
                    modifier = Modifier
                        .width(targetPageWidth)
                        .fillMaxSize()
                        .testTag("pdf_continuous_list"),
                    contentPadding = PaddingValues(top = 64.dp, bottom = 112.dp),
                    verticalArrangement = Arrangement.spacedBy(if (paperMode == "night") 4.dp else 10.dp)
                ) {
                    items(
                        count = totalPages,
                        key = { pageIndex -> pageIndex }
                    ) { pageIndex ->
                        PdfInteractivePageItem(
                            session = session,
                            pageIndex = pageIndex,
                            totalPages = totalPages,
                            colorFilter = colorFilter,
                            paperMode = paperMode,
                            tapTranslateEnabled = tapTranslateEnabled,
                            activeSelection = activeSelection?.takeIf { it.pageIndex == pageIndex },
                            savedHighlightsForPage = highlightsByPage[pageIndex].orEmpty(),
                            activeReadAlongSentenceIndex = if (activeReadAlongPageIndex == pageIndex) activeReadAlongSentenceIndex else null,
                            onSelectionCommitted = onSelectionCommitted,
                            onEmptyAreaTapped = onEmptyAreaTapped,
                            onRenderTimeMs = onRenderTimeMs,
                            zoomScale = zoomScale,
                            modifier = Modifier.fillMaxWidth()
                        )
                    }
                }
            }
        }
    }
}

/**
 * Realistic Book Page-Flip / Page-Curl PDF Reader Mode.
 *
 * Uses [HorizontalPager] with counter-translated stacked pages and a dynamic paper-curl
 * cylinder shader/clip (`drawWithContent`) that renders:
 * - The lifting top leaf clipped along the moving curl line,
 * - A 3D folded back-of-page paper flap with specular ridge & crease shadow matched to Paper/Sepia/Night stock,
 * - A soft cast shadow swept across the revealed page underneath, and
 * - A subtle bound book-spine gutter crease on the left edge.
 *
 * Reuses [PdfInteractivePageItem] directly so word tap-to-translate, double-tap sentence lookup,
 * long-press multi-word drag selection, multi-color highlights, notes, and Read-Along sentence tracking
 * all work identically to Continuous Scroll mode.
 */
@Composable
fun PageFlipPdfCanvas(
    session: PdfBookSession?,
    totalPages: Int,
    pagerState: PagerState,
    zoomScale: Float,
    paperMode: String,
    tapTranslateEnabled: Boolean,
    activeSelection: ActivePdfSelection?,
    onZoomChange: (Float) -> Unit,
    onVisiblePageChanged: (Int) -> Unit,
    onSelectionCommitted: (ActivePdfSelection) -> Unit,
    onEmptyAreaTapped: () -> Unit,
    onRenderTimeMs: (Long) -> Unit,
    modifier: Modifier = Modifier,
    savedWordsForBook: List<WordEntryEntity> = emptyList(),
    activeReadAlongPageIndex: Int? = null,
    activeReadAlongSentenceIndex: Int? = null
) {
    val canvasBg = resolvePdfCanvasBg(paperMode)
    val colorFilter = rememberPdfColorFilter(paperMode)
    val reduceAnimations = LocalReduceAnimations.current
    val latestZoom by rememberUpdatedState(zoomScale)

    LaunchedEffect(pagerState) {
        snapshotFlow { pagerState.settledPage }
            .distinctUntilChanged()
            .collect { pageIdx ->
                session?.prefetchAdjacentPages(pageIdx)
                onVisiblePageChanged(pageIdx)
            }
    }

    // Paper back-flap palette for the curled leaf
    val (flapEdgeColor, flapRidgeColor, flapCreaseColor) = remember(paperMode) {
        when (paperMode) {
            "sepia" -> Triple(Color(0xFFE6DAC0), Color(0xFFFBF4E4), Color(0xFFC2B190))
            "night" -> Triple(Color(0xFF1A222E), Color(0xFF2B3748), Color(0xFF0B0F15))
            else -> Triple(Color(0xFFEDE8DD), Color(0xFFFFFEFA), Color(0xFFCFC8B8))
        }
    }

    BoxWithConstraints(
        modifier = modifier
            .fillMaxSize()
            .background(canvasBg)
            .pointerInput(Unit) {
                awaitEachGesture {
                    awaitFirstDown(requireUnconsumed = false)
                    var currentZoom = latestZoom
                    do {
                        val event = awaitPointerEvent()
                        val pressedCount = event.changes.count { it.pressed }
                        if (pressedCount >= 2) {
                            val zoomChange = event.calculateZoom()
                            if (abs(zoomChange - 1f) > 0.005f) {
                                currentZoom = (currentZoom * zoomChange).coerceIn(1f, 3.0f)
                                onZoomChange(currentZoom)
                                event.changes.forEach { it.consume() }
                            }
                        }
                    } while (event.changes.any { it.pressed })
                }
            }
    ) {
        val viewportWidth = maxWidth
        val viewportHeight = maxHeight

        if (session == null || totalPages <= 0) {
            Box(modifier = Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
                Column(
                    modifier = Modifier.padding(28.dp),
                    horizontalAlignment = Alignment.CenterHorizontally,
                    verticalArrangement = Arrangement.spacedBy(10.dp)
                ) {
                    CircularProgressIndicator(
                        color = PopoverEmeraldAccent,
                        strokeWidth = 2.5.dp,
                        modifier = Modifier.size(30.dp)
                    )
                    Text(
                        text = "Opening your book...",
                        style = MaterialTheme.typography.titleMedium
                    )
                    Text(
                        text = "Swipe horizontally to flip pages, or tap any word to translate.",
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                }
            }
        } else {
            val highlightsByPage = remember(savedWordsForBook) {
                savedWordsForBook.filter { it.hasHighlight }.groupBy { it.pageNumber }
            }

            HorizontalPager(
                state = pagerState,
                beyondViewportPageCount = 1,
                userScrollEnabled = zoomScale <= 1.02f,
                modifier = Modifier
                    .fillMaxSize()
                    .testTag("pdf_page_flip_pager")
            ) { pageIndex ->
                val isUpperTurningLeaf by remember(pagerState, pageIndex) {
                    derivedStateOf { pagerState.currentPage >= pageIndex }
                }
                val pageAspect = remember(session, pageIndex) {
                    session.getAspectRatio(pageIndex).coerceIn(0.45f, 1.8f)
                }

                // Fit page cleanly inside viewport at 1x zoom; expand smoothly when pinched > 1x
                val safeAvailHeight = (viewportHeight - 24.dp).coerceAtLeast(160.dp)
                val fittedBaseWidth = minOf(viewportWidth, safeAvailHeight * pageAspect)
                val zoomedWidth = fittedBaseWidth * zoomScale.coerceIn(1f, 3.0f)
                val hScroll = rememberScrollState()
                val vScroll = rememberScrollState()

                Box(
                    contentAlignment = Alignment.Center,
                    modifier = Modifier
                        .fillMaxSize()
                        .zIndex(if (isUpperTurningLeaf) 1f else 0f)
                        .graphicsLayer {
                            val rawOffset = (pagerState.currentPage - pageIndex) + pagerState.currentPageOffsetFraction
                            if (!reduceAnimations && abs(rawOffset) <= 1.05f) {
                                // Anchor both outgoing top leaf and incoming bottom leaf onto the same book frame
                                translationX = rawOffset * size.width
                            }
                        }
                        .drawWithContent {
                            val rawOffset = (pagerState.currentPage - pageIndex) + pagerState.currentPageOffsetFraction
                            if (reduceAnimations || abs(rawOffset) < 0.001f) {
                                drawContent()
                                // Subtle bound book-spine crease on the left margin
                                val spineW = (size.width * 0.035f).coerceIn(8f, 22f)
                                drawRect(
                                    brush = Brush.horizontalGradient(
                                        colors = listOf(
                                            Color.Black.copy(alpha = if (paperMode == "night") 0.34f else 0.14f),
                                            Color.Transparent
                                        ),
                                        startX = 0f,
                                        endX = spineW
                                    ),
                                    topLeft = Offset.Zero,
                                    size = Size(spineW, size.height)
                                )
                            } else if (rawOffset > 0f && rawOffset <= 1f) {
                                // UPPER LEAF peeling from right edge (p=0) toward left spine (p=1)
                                val p = rawOffset.coerceIn(0f, 1f)
                                val curlX = (size.width * (1f - p)).coerceIn(0f, size.width)
                                val sinWave = sin(p * PI).toFloat()
                                val flapWidth = (size.width * 0.14f * sinWave).coerceIn(0f, curlX)

                                // 1. Visible flat portion of the upper page [0 .. curlX]
                                if (curlX > 0.5f) {
                                    clipRect(left = 0f, top = 0f, right = curlX, bottom = size.height) {
                                        this@drawWithContent.drawContent()
                                    }
                                    // Spine gutter shadow at left edge
                                    val spineW = (size.width * 0.035f).coerceIn(8f, 22f).coerceAtMost(curlX)
                                    drawRect(
                                        brush = Brush.horizontalGradient(
                                            colors = listOf(
                                                Color.Black.copy(alpha = if (paperMode == "night") 0.36f else 0.16f),
                                                Color.Transparent
                                            ),
                                            startX = 0f,
                                            endX = spineW
                                        ),
                                        topLeft = Offset.Zero,
                                        size = Size(spineW, size.height)
                                    )
                                    // Pre-curl upward bend shading just left of the folded flap
                                    val bendStart = (curlX - flapWidth - size.width * 0.05f).coerceAtLeast(0f)
                                    val bendEnd = (curlX - flapWidth).coerceAtLeast(bendStart + 1f)
                                    drawRect(
                                        brush = Brush.horizontalGradient(
                                            colors = listOf(
                                                Color.Transparent,
                                                Color.Black.copy(alpha = 0.15f * sinWave)
                                            ),
                                            startX = bendStart,
                                            endX = bendEnd
                                        ),
                                        topLeft = Offset(bendStart, 0f),
                                        size = Size(bendEnd - bendStart, size.height)
                                    )
                                }

                                // 2. Curled 3D back-of-page cylinder flap [curlX - flapWidth .. curlX]
                                if (flapWidth > 1.5f) {
                                    val flapLeft = (curlX - flapWidth).coerceAtLeast(0f)
                                    // Soft shadow cast back onto the upper page by the folded flap lip
                                    val backShadowW = (flapWidth * 0.45f).coerceIn(4f, 26f)
                                    val bsLeft = (flapLeft - backShadowW).coerceAtLeast(0f)
                                    if (flapLeft > bsLeft) {
                                        drawRect(
                                            brush = Brush.horizontalGradient(
                                                colors = listOf(
                                                    Color.Transparent,
                                                    Color.Black.copy(alpha = 0.24f * sinWave)
                                                ),
                                                startX = bsLeft,
                                                endX = flapLeft
                                            ),
                                            topLeft = Offset(bsLeft, 0f),
                                            size = Size(flapLeft - bsLeft, size.height)
                                        )
                                    }
                                    // Folded paper back surface with cylindrical specular highlight ridge
                                    drawRect(
                                        brush = Brush.horizontalGradient(
                                            0.0f to flapCreaseColor,
                                            0.32f to flapRidgeColor,
                                            0.78f to flapEdgeColor,
                                            1.0f to flapCreaseColor,
                                            startX = flapLeft,
                                            endX = curlX
                                        ),
                                        topLeft = Offset(flapLeft, 0f),
                                        size = Size(curlX - flapLeft, size.height)
                                    )
                                }
                            } else if (rawOffset < 0f && rawOffset >= -1f) {
                                // LOWER REVEALED LEAF sitting underneath the curling upper leaf
                                drawContent()
                                val upperProgress = (1f + rawOffset).coerceIn(0f, 1f)
                                val curlX = (size.width * (1f - upperProgress)).coerceIn(0f, size.width)
                                val sinWave = sin(upperProgress * PI).toFloat()

                                // Ambient shade under the still-covered left portion
                                if (curlX > 0.5f) {
                                    drawRect(
                                        color = Color.Black.copy(alpha = 0.16f * (1f - upperProgress)),
                                        topLeft = Offset.Zero,
                                        size = Size(curlX, size.height)
                                    )
                                }
                                // Deep cast shadow sweeping right from curlX onto the newly revealed page
                                val castShadowW = (size.width * 0.16f * sinWave + 14f)
                                    .coerceAtMost((size.width - curlX).coerceAtLeast(0f))
                                if (castShadowW > 1f) {
                                    drawRect(
                                        brush = Brush.horizontalGradient(
                                            colors = listOf(
                                                Color.Black.copy(alpha = (0.42f * sinWave + 0.08f).coerceAtMost(0.48f)),
                                                Color.Black.copy(alpha = 0.12f * sinWave),
                                                Color.Transparent
                                            ),
                                            startX = curlX,
                                            endX = curlX + castShadowW
                                        ),
                                        topLeft = Offset(curlX, 0f),
                                        size = Size(castShadowW, size.height)
                                    )
                                }
                            } else {
                                drawContent()
                            }
                        }
                        .then(
                            if (zoomScale > 1.02f) {
                                Modifier
                                    .horizontalScroll(hScroll)
                                    .verticalScroll(vScroll)
                            } else {
                                Modifier
                            }
                        )
                ) {
                    PdfInteractivePageItem(
                        session = session,
                        pageIndex = pageIndex,
                        totalPages = totalPages,
                        colorFilter = colorFilter,
                        paperMode = paperMode,
                        tapTranslateEnabled = tapTranslateEnabled,
                        activeSelection = activeSelection?.takeIf { it.pageIndex == pageIndex },
                        savedHighlightsForPage = highlightsByPage[pageIndex].orEmpty(),
                        activeReadAlongSentenceIndex = if (activeReadAlongPageIndex == pageIndex) activeReadAlongSentenceIndex else null,
                        onSelectionCommitted = onSelectionCommitted,
                        onEmptyAreaTapped = onEmptyAreaTapped,
                        onRenderTimeMs = onRenderTimeMs,
                        zoomScale = zoomScale,
                        modifier = Modifier.width(zoomedWidth)
                    )
                }
            }
        }
    }
}

private val AUDIO_HIGHLIGHT_FILL = Color(0xFFF59E0B).copy(alpha = 0.34f)
private val AUDIO_HIGHLIGHT_UNDERLINE = Color(0xFFFBBF24).copy(alpha = 0.96f)
private val SELECTION_HIGHLIGHT_FILL = Color(0xFF10B981).copy(alpha = 0.28f)
private val SELECTION_HIGHLIGHT_UNDERLINE = Color(0xFF34D399).copy(alpha = 0.90f)
private val HIGHLIGHT_CORNER_5 = CornerRadius(5f, 5f)
private val HIGHLIGHT_CORNER_6 = CornerRadius(6f, 6f)

@Composable
private fun PdfInteractivePageItem(
    session: PdfBookSession,
    pageIndex: Int,
    totalPages: Int,
    colorFilter: ColorFilter?,
    paperMode: String,
    tapTranslateEnabled: Boolean,
    activeSelection: ActivePdfSelection?,
    onSelectionCommitted: (ActivePdfSelection) -> Unit,
    onEmptyAreaTapped: () -> Unit,
    onRenderTimeMs: (Long) -> Unit,
    modifier: Modifier = Modifier,
    savedHighlightsForPage: List<WordEntryEntity> = emptyList(),
    activeReadAlongSentenceIndex: Int? = null,
    zoomScale: Float = 1f
) {
    val haptic = LocalHapticFeedback.current
    var bitmap by remember(session, pageIndex) { mutableStateOf<Bitmap?>(session.getCachedBitmap(pageIndex)) }
    var textLayout by remember(session, pageIndex) { mutableStateOf<PdfPageTextLayout?>(session.getCachedTextLayout(pageIndex)) }
    var aspectRatio by remember(session, pageIndex) { mutableStateOf(session.getAspectRatio(pageIndex)) }
    var pagePixelSize by remember { mutableStateOf(IntSize.Zero) }

    var dragAnchorWordIndex by remember(pageIndex) { mutableStateOf<Int?>(null) }
    var dragCurrentWordIndex by remember(pageIndex) { mutableStateOf<Int?>(null) }

    LaunchedEffect(session, pageIndex) {
        if (bitmap == null || bitmap?.isRecycled == true) {
            val rendered = session.renderPage(pageIndex, targetWidthPx = 1200, onRenderTimeMs = onRenderTimeMs)
            bitmap = rendered
            aspectRatio = session.getAspectRatio(pageIndex)
        }
    }

    // Debounced high-DPI zoom render when user pinches in >= 1.45x
    LaunchedEffect(session, pageIndex, zoomScale) {
        if (zoomScale >= 1.45f) {
            kotlinx.coroutines.delay(220L)
            val targetW = (1200 * zoomScale.coerceIn(1.45f, 2.25f)).toInt()
            val cur = bitmap
            if (cur == null || cur.isRecycled || cur.width < (targetW * 0.85f).toInt()) {
                val sharp = session.renderPage(pageIndex, targetWidthPx = targetW, onRenderTimeMs = onRenderTimeMs)
                if (sharp != null && !sharp.isRecycled) {
                    bitmap = sharp
                }
            }
        }
    }

    LaunchedEffect(session, pageIndex) {
        if (textLayout == null) {
            // Brief deferral avoids burning PDFBox CPU on intermediate pages during rapid flings
            kotlinx.coroutines.delay(45L)
            textLayout = session.extractPageTextLayout(pageIndex)
        }
    }

    val highlightedWords: List<PdfWordBox> by remember(textLayout, activeSelection, dragAnchorWordIndex, dragCurrentWordIndex) {
        derivedStateOf {
            val layout = textLayout ?: return@derivedStateOf emptyList()
            val anchor = dragAnchorWordIndex
            val current = dragCurrentWordIndex
            when {
                anchor != null && current != null -> layout.rangeWords(anchor, current)
                activeSelection != null -> layout.rangeWords(activeSelection.startWordIndex, activeSelection.endWordIndex)
                else -> emptyList()
            }
        }
    }

    val pageSurfaceBg = when (paperMode) {
        "night" -> Color(0xFF14181E)
        "sepia" -> Color(0xFFF2E6D0)
        else -> Color.White
    }

    Box(
        modifier = modifier
            .fillMaxWidth()
            .aspectRatio(aspectRatio.coerceIn(0.45f, 1.8f))
            .background(pageSurfaceBg)
            .onSizeChanged { pagePixelSize = it }
            .pointerInput(pageIndex, textLayout, tapTranslateEnabled) {
                detectTapGestures(
                    onTap = { offset ->
                        val layout = textLayout
                        if (!tapTranslateEnabled || layout == null || layout.words.isEmpty() || pagePixelSize.width <= 0 || pagePixelSize.height <= 0) {
                            onEmptyAreaTapped()
                            return@detectTapGestures
                        }
                        val normX = offset.x / pagePixelSize.width.toFloat()
                        val normY = offset.y / pagePixelSize.height.toFloat()
                        val hit = layout.findWordAt(normX, normY)
                        if (hit != null) {
                            haptic.performHapticFeedback(HapticFeedbackType.TextHandleMove)
                            val sentence = layout.sentenceText(hit.sentenceIndex)
                            onSelectionCommitted(
                                ActivePdfSelection(
                                    pageIndex = pageIndex,
                                    startWordIndex = hit.index,
                                    endWordIndex = hit.index,
                                    selectedText = hit.cleanWord,
                                    contextSentence = sentence,
                                    sentenceIndex = hit.sentenceIndex,
                                    isSingleWord = true
                                )
                            )
                        } else {
                            onEmptyAreaTapped()
                        }
                    },
                    onDoubleTap = { offset ->
                        if (!tapTranslateEnabled) return@detectTapGestures
                        val layout = textLayout ?: return@detectTapGestures
                        if (layout.words.isEmpty() || pagePixelSize.width <= 0 || pagePixelSize.height <= 0) return@detectTapGestures
                        val normX = offset.x / pagePixelSize.width.toFloat()
                        val normY = offset.y / pagePixelSize.height.toFloat()
                        val hit = layout.findWordAt(normX, normY) ?: layout.findNearestWordForDrag(normX, normY)
                        if (hit != null) {
                            haptic.performHapticFeedback(HapticFeedbackType.LongPress)
                            val sentenceWords = layout.sentenceWords(hit.sentenceIndex)
                            val fullSentence = layout.sentenceText(hit.sentenceIndex).ifBlank { hit.rawText }
                            if (sentenceWords.isNotEmpty()) {
                                onSelectionCommitted(
                                    ActivePdfSelection(
                                        pageIndex = pageIndex,
                                        startWordIndex = sentenceWords.first().index,
                                        endWordIndex = sentenceWords.last().index,
                                        selectedText = fullSentence,
                                        contextSentence = fullSentence,
                                        sentenceIndex = hit.sentenceIndex,
                                        isSingleWord = false
                                    )
                                )
                            }
                        }
                    }
                )
            }
            .pointerInput(pageIndex, textLayout) {
                var currentPointer = Offset.Zero
                detectDragGesturesAfterLongPress(
                    onDragStart = { startOffset ->
                        val layout = textLayout ?: return@detectDragGesturesAfterLongPress
                        if (layout.words.isEmpty() || pagePixelSize.width <= 0 || pagePixelSize.height <= 0) return@detectDragGesturesAfterLongPress
                        currentPointer = startOffset
                        val normX = (startOffset.x / pagePixelSize.width.toFloat()).coerceIn(0f, 1f)
                        val normY = (startOffset.y / pagePixelSize.height.toFloat()).coerceIn(0f, 1f)
                        val startWord = layout.findWordAt(normX, normY) ?: layout.findNearestWordForDrag(normX, normY)
                        if (startWord != null) {
                            haptic.performHapticFeedback(HapticFeedbackType.LongPress)
                            dragAnchorWordIndex = startWord.index
                            dragCurrentWordIndex = startWord.index
                        }
                    },
                    onDrag = { change, dragAmount ->
                        change.consume()
                        currentPointer += dragAmount
                        val layout = textLayout ?: return@detectDragGesturesAfterLongPress
                        if (dragAnchorWordIndex == null || pagePixelSize.width <= 0 || pagePixelSize.height <= 0) return@detectDragGesturesAfterLongPress
                        val normX = (currentPointer.x / pagePixelSize.width.toFloat()).coerceIn(0f, 1f)
                        val normY = (currentPointer.y / pagePixelSize.height.toFloat()).coerceIn(0f, 1f)
                        val targetWord = layout.findNearestWordForDrag(normX, normY)
                        if (targetWord != null && targetWord.index != dragCurrentWordIndex) {
                            dragCurrentWordIndex = targetWord.index
                        }
                    },
                    onDragCancel = {
                        dragAnchorWordIndex = null
                        dragCurrentWordIndex = null
                    },
                    onDragEnd = {
                        val layout = textLayout
                        val anchor = dragAnchorWordIndex
                        val end = dragCurrentWordIndex
                        dragAnchorWordIndex = null
                        dragCurrentWordIndex = null
                        if (layout != null && anchor != null && end != null) {
                            val lo = minOf(anchor, end)
                            val hi = maxOf(anchor, end)
                            if (lo == hi) {
                                val word = layout.words.getOrNull(lo) ?: return@detectDragGesturesAfterLongPress
                                val sWords = layout.sentenceWords(word.sentenceIndex)
                                val sentence = layout.sentenceText(word.sentenceIndex).ifBlank { word.rawText }
                                if (sWords.isNotEmpty()) {
                                    onSelectionCommitted(
                                        ActivePdfSelection(
                                            pageIndex = pageIndex,
                                            startWordIndex = sWords.first().index,
                                            endWordIndex = sWords.last().index,
                                            selectedText = sentence,
                                            contextSentence = sentence,
                                            sentenceIndex = word.sentenceIndex,
                                            isSingleWord = false
                                        )
                                    )
                                }
                            } else {
                                val passage = layout.rangeText(lo, hi)
                                val sentenceIdx = layout.words.getOrNull(lo)?.sentenceIndex ?: 0
                                val ctx = layout.sentenceText(sentenceIdx).ifBlank { passage }
                                if (passage.isNotBlank()) {
                                    onSelectionCommitted(
                                        ActivePdfSelection(
                                            pageIndex = pageIndex,
                                            startWordIndex = lo,
                                            endWordIndex = hi,
                                            selectedText = passage,
                                            contextSentence = ctx,
                                            sentenceIndex = sentenceIdx,
                                            isSingleWord = false
                                        )
                                    )
                                }
                            }
                        }
                    }
                )
            }
    ) {
        val currentBitmap = bitmap
        val memoizedImageBitmap = remember(currentBitmap) {
            currentBitmap?.takeIf { !it.isRecycled }?.asImageBitmap()
        }
        if (memoizedImageBitmap != null) {
            Image(
                bitmap = memoizedImageBitmap,
                contentDescription = "PDF Page ${pageIndex + 1} of $totalPages",
                contentScale = ContentScale.FillBounds,
                colorFilter = colorFilter,
                modifier = Modifier.fillMaxSize()
            )
        } else {
            Box(modifier = Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
                Column(
                    horizontalAlignment = Alignment.CenterHorizontally,
                    verticalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    CircularProgressIndicator(
                        color = PopoverEmeraldAccent,
                        modifier = Modifier.size(24.dp),
                        strokeWidth = 2.dp
                    )
                    Text(
                        text = "Page ${pageIndex + 1}",
                        style = MaterialTheme.typography.labelSmall,
                        color = Color(0xFF94A3B8)
                    )
                }
            }
        }

        // Saved Multi-Color Highlights + Live Read-Along Active Sentence Highlight + Active Selection Overlay
        val layoutForHighlights = textLayout
        val readAlongWords: List<PdfWordBox> = remember(layoutForHighlights, activeReadAlongSentenceIndex) {
            if (layoutForHighlights != null && activeReadAlongSentenceIndex != null) {
                layoutForHighlights.sentenceWords(activeReadAlongSentenceIndex)
            } else {
                emptyList()
            }
        }
        if (highlightedWords.isNotEmpty() || readAlongWords.isNotEmpty() || (layoutForHighlights != null && savedHighlightsForPage.isNotEmpty())) {
            Canvas(modifier = Modifier.fillMaxSize()) {
                if (layoutForHighlights != null) {
                    for (entry in savedHighlightsForPage) {
                        val (savedFill, savedUnderline) = resolveHighlightColorPalette(entry.highlightColor)
                        val boxes = if (entry.startWordIndex >= 0 && entry.endWordIndex >= entry.startWordIndex) {
                            layoutForHighlights.rangeWords(entry.startWordIndex, entry.endWordIndex)
                        } else {
                            layoutForHighlights.words.filter { it.cleanWord.equals(entry.word, ignoreCase = true) }
                        }
                        for (w in boxes) {
                            val left = (w.left * size.width - 2f).coerceAtLeast(0f)
                            val top = (w.top * size.height - 2f).coerceAtLeast(0f)
                            val right = (w.right * size.width + 3f).coerceAtMost(size.width)
                            val bottom = (w.bottom * size.height + 2f).coerceAtMost(size.height)
                            val rectW = (right - left).coerceAtLeast(4f)
                            val rectH = (bottom - top).coerceAtLeast(4f)
                            drawRoundRect(
                                color = savedFill,
                                topLeft = Offset(left, top),
                                size = Size(rectW, rectH),
                                cornerRadius = HIGHLIGHT_CORNER_5
                            )
                            drawLine(
                                color = savedUnderline,
                                start = Offset(left, bottom),
                                end = Offset(right, bottom),
                                strokeWidth = 2.4f
                            )
                        }
                    }
                }

                // Live Read-Along Audiobook Active Sentence Highlight (Warm Luminous Amber)
                if (readAlongWords.isNotEmpty()) {
                    for (w in readAlongWords) {
                        val left = (w.left * size.width - 2f).coerceAtLeast(0f)
                        val top = (w.top * size.height - 2f).coerceAtLeast(0f)
                        val right = (w.right * size.width + 3f).coerceAtMost(size.width)
                        val bottom = (w.bottom * size.height + 2f).coerceAtMost(size.height)
                        val rectW = (right - left).coerceAtLeast(4f)
                        val rectH = (bottom - top).coerceAtLeast(4f)
                        drawRoundRect(
                            color = AUDIO_HIGHLIGHT_FILL,
                            topLeft = Offset(left, top),
                            size = Size(rectW, rectH),
                            cornerRadius = HIGHLIGHT_CORNER_6
                        )
                        drawLine(
                            color = AUDIO_HIGHLIGHT_UNDERLINE,
                            start = Offset(left, bottom),
                            end = Offset(right, bottom),
                            strokeWidth = 3.0f
                        )
                    }
                }

                for (w in highlightedWords) {
                    val left = (w.left * size.width - 2f).coerceAtLeast(0f)
                    val top = (w.top * size.height - 2f).coerceAtLeast(0f)
                    val right = (w.right * size.width + 3f).coerceAtMost(size.width)
                    val bottom = (w.bottom * size.height + 2f).coerceAtMost(size.height)
                    val rectW = (right - left).coerceAtLeast(4f)
                    val rectH = (bottom - top).coerceAtLeast(4f)

                    drawRoundRect(
                        color = SELECTION_HIGHLIGHT_FILL,
                        topLeft = Offset(left, top),
                        size = Size(rectW, rectH),
                        cornerRadius = HIGHLIGHT_CORNER_5
                    )
                    drawLine(
                        color = SELECTION_HIGHLIGHT_UNDERLINE,
                        start = Offset(left, bottom),
                        end = Offset(right, bottom),
                        strokeWidth = 2.6f
                    )
                }
            }
        }

    }
}

/**
 * Flagship Floating BoiPoka v9 Translation Popover Card.
 */
@OptIn(ExperimentalLayoutApi::class)
@Composable
fun FloatingLookupPopoverCard(
    visible: Boolean,
    selection: ActivePdfSelection?,
    lookupState: AiTaskState,
    activeLookup: LookupCardItem?,
    streamingLookupText: String = "",
    loadingStatusHint: String = "",
    translationMode: String,
    bnFontSize: Int,
    bnLineHeightMultiplier: Float = 1.6f,
    bnFontFamily: String = "sans",
    qcReviewing: Boolean,
    savedWordSet: Set<String>,
    ttsState: com.example.data.audio.TtsPlaybackState = com.example.data.audio.TtsPlaybackState(),
    activeHighlightColor: String = "",
    activePersonalNote: String = "",
    onExpandToSentence: () -> Unit,
    onSpeakSource: (String, String) -> Unit,
    onSpeakTarget: (String, String) -> Unit,
    onSaveWord: () -> Unit,
    onSelectHighlight: (String) -> Unit = {},
    onSavePersonalNote: (String, String) -> Unit = { _, _ -> },
    onSimplify: () -> Unit,
    onRetranslate: () -> Unit,
    onToggleEngine: () -> Unit,
    onDismiss: () -> Unit,
    onCopyNotice: (String) -> Unit,
    onShareQuoteCard: ((sourceQuote: String, banglaTranslation: String) -> Unit)? = null,
    modifier: Modifier = Modifier
) {
    val clipboard = LocalClipboardManager.current
    val resolvedBanglaFont = com.example.ui.theme.resolveBanglaFontFamily(bnFontFamily)
    var showNoteEditor by remember(selection?.selectedText) { mutableStateOf(false) }
    var noteDraft by remember(selection?.selectedText, activePersonalNote) { mutableStateOf(activePersonalNote) }

    AnimatedVisibility(
        visible = visible,
        enter = fadeIn() + slideInVertically(
            animationSpec = spring(stiffness = Spring.StiffnessMediumLow)
        ) { it / 3 },
        exit = fadeOut() + slideOutVertically { it / 3 },
        modifier = modifier
    ) {
        Surface(
            color = PopoverSurfaceObsidian,
            contentColor = Color(0xFFF1F5F9),
            shape = RoundedCornerShape(22.dp),
            border = BorderStroke(1.dp, PopoverBorderObsidian),
            shadowElevation = 18.dp,
            modifier = Modifier
                .fillMaxWidth()
                .widthIn(max = 460.dp)
                .testTag("floating_lookup_popover")
        ) {
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .heightIn(max = 410.dp)
                    .verticalScroll(rememberScrollState())
                    .padding(horizontal = 15.dp, vertical = 12.dp),
                verticalArrangement = Arrangement.spacedBy(10.dp)
            ) {
                // Subtle top handle indicator
                Box(
                    modifier = Modifier
                        .align(Alignment.CenterHorizontally)
                        .width(34.dp)
                        .height(3.5.dp)
                        .clip(CircleShape)
                        .background(Color(0xFF334155))
                )

                val queryText = selection?.selectedText?.takeIf { it.isNotBlank() }
                    ?: activeLookup?.queryText.orEmpty()
                val matchedLookup = activeLookup?.takeIf {
                    lookupState is AiTaskState.Idle &&
                        (queryText.isBlank() || it.queryText.equals(queryText, ignoreCase = true))
                }
                val isSaved = queryText.lowercase() in savedWordSet
                val isPassage = (selection?.isSingleWord == false) || queryText.contains(' ')
                val latencySec = matchedLookup?.latencyMs?.takeIf { it > 0 }?.let {
                    if (it < 1000L) "${it}ms" else "%.1fs".format(it / 1000.0)
                }

                // 1. Header Row: Engine Badge + Type + Actions
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(5.dp)
                ) {
                    Row(
                        modifier = Modifier.weight(1f),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(5.dp)
                    ) {
                        Surface(
                            color = PopoverEmeraldTop,
                            shape = RoundedCornerShape(8.dp),
                            border = BorderStroke(1.dp, PopoverEmeraldBorder),
                            modifier = Modifier.weight(1f, fill = false)
                        ) {
                            Row(
                                modifier = Modifier.padding(horizontal = 7.dp, vertical = 4.dp),
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.spacedBy(4.dp)
                            ) {
                                Icon(
                                    imageVector = Icons.AutoMirrored.Filled.MenuBook,
                                    contentDescription = null,
                                    tint = PopoverEmeraldAccent,
                                    modifier = Modifier.size(13.dp)
                                )
                                Text(
                                    text = buildString {
                                        append(matchedLookup?.engineLabel ?: if (translationMode == "book-ai") "Book-Grade AI" else "Instant")
                                        if (latencySec != null) append(" • $latencySec")
                                    },
                                    style = MaterialTheme.typography.labelSmall.copy(fontWeight = FontWeight.SemiBold),
                                    color = PopoverEmeraldAccent,
                                    maxLines = 1,
                                    overflow = TextOverflow.Ellipsis
                                )
                            }
                        }

                        Text(
                            text = if (isPassage) "(passage)" else "(word)",
                            style = MaterialTheme.typography.labelSmall,
                            color = Color(0xFF94A3B8),
                            maxLines = 1
                        )
                    }

                    PopoverIconBtn(
                        onClick = {
                            if (queryText.isNotBlank()) {
                                onSpeakSource(queryText, matchedLookup?.sourceLanguage ?: "en")
                            }
                        },
                        contentDescription = "Speak source text",
                        tag = "popover_speak_source"
                    ) {
                        Icon(
                            Icons.AutoMirrored.Filled.VolumeUp,
                            contentDescription = null,
                            tint = Color(0xFF60A5FA),
                            modifier = Modifier.size(17.dp)
                        )
                    }

                    PopoverIconBtn(
                        onClick = {
                            val toCopy = matchedLookup?.translatedText?.takeIf { it.isNotBlank() } ?: queryText
                            if (toCopy.isNotBlank()) {
                                clipboard.setText(AnnotatedString(toCopy))
                                onCopyNotice("Copied translation")
                            }
                        },
                        contentDescription = "Copy translation",
                        tag = "popover_copy"
                    ) {
                        Icon(
                            Icons.Default.ContentCopy,
                            contentDescription = null,
                            tint = Color(0xFFCBD5E1),
                            modifier = Modifier.size(15.dp)
                        )
                    }

                    PopoverIconBtn(
                        onClick = onSaveWord,
                        enabled = matchedLookup != null,
                        contentDescription = "Save to wordbook",
                        tag = "popover_save_word"
                    ) {
                        Icon(
                            imageVector = if (isSaved) Icons.Default.Bookmark else Icons.Default.BookmarkBorder,
                            contentDescription = null,
                            tint = if (isSaved) PopoverAmberNote else Color(0xFFCBD5E1),
                            modifier = Modifier.size(17.dp)
                        )
                    }

                    PopoverIconBtn(
                        onClick = onDismiss,
                        contentDescription = "Close translation popup",
                        tag = "popover_close"
                    ) {
                        Icon(
                            Icons.Default.Close,
                            contentDescription = null,
                            tint = Color(0xFF94A3B8),
                            modifier = Modifier.size(17.dp)
                        )
                    }
                }

                // 2. Source Text + Phonetic / Expand Sentence Chip
                Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(8.dp)
                    ) {
                        SelectionContainer(modifier = Modifier.weight(1f)) {
                            Text(
                                text = queryText,
                                style = MaterialTheme.typography.titleMedium.copy(
                                    fontWeight = FontWeight.Bold,
                                    lineHeight = 22.sp
                                ),
                                color = Color.White,
                                maxLines = 4,
                                overflow = TextOverflow.Ellipsis
                            )
                        }
                        if (selection?.isSingleWord == true && selection.contextSentence.length > queryText.length + 4) {
                            Surface(
                                color = Color(0xFF162430),
                                shape = RoundedCornerShape(50),
                                border = BorderStroke(1.dp, PopoverEmeraldBorder),
                                modifier = Modifier
                                    .clickable { onExpandToSentence() }
                                    .testTag("popover_expand_sentence")
                            ) {
                                Text(
                                    text = "+ Sentence",
                                    style = MaterialTheme.typography.labelSmall.copy(fontWeight = FontWeight.SemiBold),
                                    color = PopoverEmeraldAccent,
                                    modifier = Modifier.padding(horizontal = 10.dp, vertical = 5.dp)
                                )
                            }
                        }
                    }

                    val pos = matchedLookup?.partOfSpeech?.takeIf { it.isNotBlank() && it != "passage" }
                    val phon = matchedLookup?.pronunciation?.takeIf { it.isNotBlank() }
                    if (pos != null || phon != null) {
                        Text(
                            text = listOfNotNull(pos, phon?.let { "/$it/" }).joinToString("  •  "),
                            style = MaterialTheme.typography.labelSmall,
                            color = Color(0xFF94A3B8)
                        )
                    }
                }

                // 2B. Non-Clipping Smart Study Flow Action Bar (অর্থ দেখুন • Highlights • Note • + Wordbook • শুনুন)
                Column(
                    modifier = Modifier
                        .fillMaxWidth()
                        .testTag("popover_smart_study_bar"),
                    verticalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    FlowRow(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.spacedBy(6.dp),
                        verticalArrangement = Arrangement.spacedBy(6.dp)
                    ) {
                        // 1) অর্থ দেখুন (Contextual Bangla meaning)
                        Surface(
                            color = PopoverEmeraldTop,
                            shape = RoundedCornerShape(9.dp),
                            border = BorderStroke(1.dp, PopoverEmeraldBorder),
                            modifier = Modifier
                                .clickable(enabled = queryText.isNotBlank()) {
                                    onRetranslate()
                                }
                                .testTag("popover_action_meaning")
                        ) {
                            Row(
                                modifier = Modifier.padding(horizontal = 8.dp, vertical = 5.dp),
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.spacedBy(4.dp)
                            ) {
                                Icon(
                                    Icons.AutoMirrored.Filled.MenuBook,
                                    contentDescription = "অর্থ দেখুন",
                                    tint = PopoverEmeraldAccent,
                                    modifier = Modifier.size(13.dp)
                                )
                                Text(
                                    text = "অর্থ দেখুন",
                                    style = MaterialTheme.typography.labelSmall.copy(
                                        fontFamily = resolvedBanglaFont,
                                        fontWeight = FontWeight.SemiBold
                                    ),
                                    color = Color(0xFFA7F3D0),
                                    maxLines = 1,
                                    softWrap = false
                                )
                            }
                        }

                        // 2) Multi-Color Highlights (Emerald, Amber, Sky, Rose)
                        Surface(
                            color = Color(0xFF16202A),
                            shape = RoundedCornerShape(9.dp),
                            border = BorderStroke(1.dp, Color(0xFF283747)),
                            modifier = Modifier.testTag("popover_highlight_group")
                        ) {
                            Row(
                                modifier = Modifier.padding(horizontal = 5.dp, vertical = 2.dp),
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.spacedBy(2.dp)
                            ) {
                                val swatches = listOf(
                                    "emerald" to Color(0xFF10B981),
                                    "amber" to Color(0xFFF59E0B),
                                    "sky" to Color(0xFF38BDF8),
                                    "rose" to Color(0xFFFB7185)
                                )
                                swatches.forEach { (colorKey, swatchColor) ->
                                    val isSelected = activeHighlightColor.equals(colorKey, ignoreCase = true)
                                    Box(
                                        modifier = Modifier
                                            .size(24.dp)
                                            .clip(CircleShape)
                                            .clickable { onSelectHighlight(colorKey) }
                                            .testTag("popover_highlight_$colorKey"),
                                        contentAlignment = Alignment.Center
                                    ) {
                                        Box(
                                            modifier = Modifier
                                                .size(18.dp)
                                                .clip(CircleShape)
                                                .background(swatchColor.copy(alpha = if (isSelected) 1f else 0.72f)),
                                            contentAlignment = Alignment.Center
                                        ) {
                                            if (isSelected) {
                                                Icon(
                                                    Icons.Default.Check,
                                                    contentDescription = "Selected $colorKey highlight",
                                                    tint = Color(0xFF04130E),
                                                    modifier = Modifier.size(11.dp)
                                                )
                                            }
                                        }
                                    }
                                }
                            }
                        }

                        // 3) Personal Note
                        Surface(
                            color = if (showNoteEditor || activePersonalNote.isNotBlank()) Color(0xFF2B2212) else Color(0xFF18222C),
                            shape = RoundedCornerShape(9.dp),
                            border = BorderStroke(
                                1.dp,
                                if (showNoteEditor || activePersonalNote.isNotBlank()) PopoverAmberNote.copy(alpha = 0.75f) else Color(0xFF2D3C4E)
                            ),
                            modifier = Modifier
                                .clickable { showNoteEditor = !showNoteEditor }
                                .testTag("popover_action_note")
                        ) {
                            Row(
                                modifier = Modifier.padding(horizontal = 8.dp, vertical = 5.dp),
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.spacedBy(4.dp)
                            ) {
                                Icon(
                                    Icons.Default.EditNote,
                                    contentDescription = "Personal note",
                                    tint = PopoverAmberNote,
                                    modifier = Modifier.size(14.dp)
                                )
                                Text(
                                    text = if (activePersonalNote.isNotBlank()) "Note ✓" else "Note",
                                    style = MaterialTheme.typography.labelSmall.copy(fontWeight = FontWeight.SemiBold),
                                    color = if (activePersonalNote.isNotBlank()) PopoverAmberNote else Color(0xFFE2E8F0),
                                    maxLines = 1,
                                    softWrap = false
                                )
                            }
                        }

                        // 4) + Wordbook (Auto-Flashcard)
                        Surface(
                            color = if (isSaved) Color(0xFF2A2112) else Color(0xFF18222C),
                            shape = RoundedCornerShape(9.dp),
                            border = BorderStroke(
                                1.dp,
                                if (isSaved) PopoverAmberNote else Color(0xFF2D3C4E)
                            ),
                            modifier = Modifier
                                .clickable(enabled = queryText.isNotBlank()) { onSaveWord() }
                                .testTag("popover_action_wordbook")
                        ) {
                            Row(
                                modifier = Modifier.padding(horizontal = 8.dp, vertical = 5.dp),
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.spacedBy(4.dp)
                            ) {
                                Icon(
                                    imageVector = if (isSaved) Icons.Default.Bookmark else Icons.Default.BookmarkBorder,
                                    contentDescription = "Add to Wordbook",
                                    tint = if (isSaved) PopoverAmberNote else PopoverEmeraldAccent,
                                    modifier = Modifier.size(13.dp)
                                )
                                Text(
                                    text = if (isSaved) "✓ Wordbook" else "+ Wordbook",
                                    style = MaterialTheme.typography.labelSmall.copy(fontWeight = FontWeight.SemiBold),
                                    color = if (isSaved) PopoverAmberNote else Color(0xFFE2E8F0),
                                    maxLines = 1,
                                    softWrap = false
                                )
                            }
                        }

                        // 5) শুনুন (Read selection aloud)
                        Surface(
                            color = Color(0xFF142434),
                            shape = RoundedCornerShape(9.dp),
                            border = BorderStroke(1.dp, Color(0xFF234564)),
                            modifier = Modifier
                                .clickable(enabled = queryText.isNotBlank()) {
                                    val targetTxt = matchedLookup?.translatedText?.takeIf { it.isNotBlank() }
                                    if (targetTxt != null) {
                                        onSpeakTarget(targetTxt, matchedLookup.targetLanguage)
                                    } else {
                                        onSpeakSource(queryText, matchedLookup?.sourceLanguage ?: "en")
                                    }
                                }
                                .testTag("popover_action_listen")
                        ) {
                            Row(
                                modifier = Modifier.padding(horizontal = 8.dp, vertical = 5.dp),
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.spacedBy(4.dp)
                            ) {
                                Icon(
                                    Icons.AutoMirrored.Filled.VolumeUp,
                                    contentDescription = "শুনুন",
                                    tint = Color(0xFF7DD3FC),
                                    modifier = Modifier.size(13.dp)
                                )
                                Text(
                                    text = "শুনুন",
                                    style = MaterialTheme.typography.labelSmall.copy(
                                        fontFamily = resolvedBanglaFont,
                                        fontWeight = FontWeight.SemiBold
                                    ),
                                    color = Color(0xFFBAE6FD),
                                    maxLines = 1,
                                    softWrap = false
                                )
                            }
                        }

                        // 6) কোট কার্ড (Share Bangla-English Literary Quote Card PNG)
                        val shareableBangla = matchedLookup?.translatedText?.takeIf { it.isNotBlank() }
                        if (onShareQuoteCard != null && queryText.isNotBlank() && shareableBangla != null) {
                            Surface(
                                color = Color(0xFF281C2E),
                                shape = RoundedCornerShape(9.dp),
                                border = BorderStroke(1.dp, Color(0xFF5B3A70)),
                                modifier = Modifier
                                    .clickable { onShareQuoteCard(queryText, shareableBangla) }
                                    .testTag("popover_action_quote_card")
                            ) {
                                Row(
                                    modifier = Modifier.padding(horizontal = 8.dp, vertical = 5.dp),
                                    verticalAlignment = Alignment.CenterVertically,
                                    horizontalArrangement = Arrangement.spacedBy(4.dp)
                                ) {
                                    Icon(
                                        Icons.Default.Share,
                                        contentDescription = "কোট কার্ড শেয়ার",
                                        tint = Color(0xFFD8B4FE),
                                        modifier = Modifier.size(13.dp)
                                    )
                                    Text(
                                        text = "কোট কার্ড",
                                        style = MaterialTheme.typography.labelSmall.copy(
                                            fontFamily = resolvedBanglaFont,
                                            fontWeight = FontWeight.SemiBold
                                        ),
                                        color = Color(0xFFE9D5FF),
                                        maxLines = 1,
                                        softWrap = false
                                    )
                                }
                            }
                        }
                    }

                    // Collapsible inline Personal Note Editor
                    AnimatedVisibility(visible = showNoteEditor) {
                        Surface(
                            color = Color(0xFF151E28),
                            shape = RoundedCornerShape(12.dp),
                            border = BorderStroke(1.dp, Color(0xFF2C3D4F)),
                            modifier = Modifier.fillMaxWidth()
                        ) {
                            Column(
                                modifier = Modifier.padding(10.dp),
                                verticalArrangement = Arrangement.spacedBy(8.dp)
                            ) {
                                OutlinedTextField(
                                    value = noteDraft,
                                    onValueChange = { noteDraft = it },
                                    placeholder = {
                                        Text(
                                            "Add your personal reflection or study note...",
                                            style = MaterialTheme.typography.bodySmall
                                        )
                                    },
                                    maxLines = 3,
                                    textStyle = MaterialTheme.typography.bodySmall.copy(color = Color.White),
                                    modifier = Modifier
                                        .fillMaxWidth()
                                        .testTag("popover_note_input")
                                )
                                Row(
                                    modifier = Modifier.fillMaxWidth(),
                                    horizontalArrangement = Arrangement.End,
                                    verticalAlignment = Alignment.CenterVertically
                                ) {
                                    Surface(
                                        color = PopoverEmeraldTop,
                                        shape = RoundedCornerShape(8.dp),
                                        border = BorderStroke(1.dp, PopoverEmeraldBorder),
                                        modifier = Modifier
                                            .clickable {
                                                onSavePersonalNote(
                                                    noteDraft.trim(),
                                                    activeHighlightColor.ifBlank { "amber" }
                                                )
                                                showNoteEditor = false
                                            }
                                            .testTag("popover_note_save_button")
                                    ) {
                                        Text(
                                            text = "Save Note",
                                            style = MaterialTheme.typography.labelSmall.copy(fontWeight = FontWeight.SemiBold),
                                            color = PopoverEmeraldAccent,
                                            modifier = Modifier.padding(horizontal = 12.dp, vertical = 6.dp)
                                        )
                                    }
                                }
                            }
                        }
                    }

                    // Saved personal note preview pill
                    if (!showNoteEditor && activePersonalNote.isNotBlank()) {
                        Surface(
                            color = Color(0xFF221C11),
                            shape = RoundedCornerShape(10.dp),
                            border = BorderStroke(1.dp, PopoverAmberNote.copy(alpha = 0.55f)),
                            modifier = Modifier
                                .fillMaxWidth()
                                .clickable { showNoteEditor = true }
                                .testTag("popover_saved_note_text")
                        ) {
                            Row(
                                modifier = Modifier.padding(horizontal = 10.dp, vertical = 6.dp),
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.spacedBy(6.dp)
                            ) {
                                Icon(
                                    Icons.Default.EditNote,
                                    contentDescription = null,
                                    tint = PopoverAmberNote,
                                    modifier = Modifier.size(14.dp)
                                )
                                Text(
                                    text = activePersonalNote,
                                    style = MaterialTheme.typography.labelSmall,
                                    color = Color(0xFFFDE68A),
                                    maxLines = 2,
                                    overflow = TextOverflow.Ellipsis
                                )
                            }
                        }
                    }
                }

                // 3. Translation Card Body
                when (lookupState) {
                    is AiTaskState.Loading -> {
                        if (streamingLookupText.isNotBlank()) {
                            Surface(
                                color = Color.Transparent,
                                shape = RoundedCornerShape(14.dp),
                                border = BorderStroke(1.dp, PopoverEmeraldBorder),
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .testTag("popover_streaming_translation_card")
                            ) {
                                Column(
                                    modifier = Modifier
                                        .fillMaxWidth()
                                        .background(
                                            Brush.verticalGradient(listOf(PopoverEmeraldTop, PopoverEmeraldBottom))
                                        )
                                        .padding(14.dp),
                                    verticalArrangement = Arrangement.spacedBy(8.dp)
                                ) {
                                    Text(
                                        text = streamingLookupText,
                                        style = com.example.ui.theme.resolveBanglaBodyStyle(
                                            fontSizeSp = bnFontSize,
                                            lineHeightMultiplier = bnLineHeightMultiplier,
                                            fontFamilyKey = bnFontFamily
                                        ),
                                        color = Color(0xFFECFDF5),
                                        modifier = Modifier.testTag("popover_streaming_translation_text")
                                    )
                                    Row(
                                        verticalAlignment = Alignment.CenterVertically,
                                        horizontalArrangement = Arrangement.spacedBy(6.dp)
                                    ) {
                                        CircularProgressIndicator(
                                            modifier = Modifier.size(12.dp),
                                            strokeWidth = 1.6.dp,
                                            color = PopoverEmeraldAccent
                                        )
                                        Text(
                                            text = "Live streaming literary Bangla...",
                                            style = MaterialTheme.typography.labelSmall,
                                            color = PopoverEmeraldAccent
                                        )
                                    }
                                }
                            }
                        } else {
                            Box(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .clip(RoundedCornerShape(14.dp))
                                    .background(
                                        Brush.verticalGradient(listOf(PopoverEmeraldTop, PopoverEmeraldBottom))
                                    )
                                    .padding(14.dp)
                            ) {
                                Row(
                                    verticalAlignment = Alignment.CenterVertically,
                                    horizontalArrangement = Arrangement.spacedBy(10.dp)
                                ) {
                                    CircularProgressIndicator(
                                        modifier = Modifier.size(18.dp),
                                        strokeWidth = 2.dp,
                                        color = PopoverEmeraldAccent
                                    )
                                    Column(verticalArrangement = Arrangement.spacedBy(3.dp)) {
                                        Text(
                                            text = if (translationMode == "book-ai") {
                                                "Crafting literary Bangla translation..."
                                            } else {
                                                "Fetching instant translation..."
                                            },
                                            style = MaterialTheme.typography.bodySmall,
                                            color = Color(0xFFB7E4D8)
                                        )
                                        if (loadingStatusHint.isNotBlank()) {
                                            Text(
                                                text = loadingStatusHint,
                                                style = MaterialTheme.typography.labelSmall.copy(
                                                    fontFamily = resolvedBanglaFont
                                                ),
                                                color = Color(0xFFFDE68A),
                                                maxLines = 2,
                                                overflow = TextOverflow.Ellipsis
                                            )
                                        }
                                    }
                                }
                            }
                        }
                    }

                    is AiTaskState.Error -> {
                        val isAppCheckError = BuildConfig.DEBUG &&
                            lookupState.message.contains("App Check", ignoreCase = true)
                        val ctx = LocalContext.current
                        val debugToken = remember(isAppCheckError) {
                            if (isAppCheckError) getAppCheckDebugToken(ctx) else null
                        }
                        Surface(
                            color = Color(0xFF28161B),
                            shape = RoundedCornerShape(14.dp),
                            border = BorderStroke(1.dp, Color(0xFF6B2A34)),
                            modifier = Modifier.fillMaxWidth()
                        ) {
                            Column(
                                modifier = Modifier.padding(12.dp),
                                verticalArrangement = Arrangement.spacedBy(8.dp)
                            ) {
                                Text(
                                    text = lookupState.message,
                                    style = MaterialTheme.typography.bodySmall.copy(lineHeight = 19.sp),
                                    color = Color(0xFFFCA5A5)
                                )
                                if (isAppCheckError && debugToken != null) {
                                    Text(
                                        text = "Sideloaded debug APK: copy this phone's token & add it in Firebase Console → App Check → Manage debug tokens, then tap Retry (or use Switch to Instant).",
                                        style = MaterialTheme.typography.labelSmall.copy(lineHeight = 16.sp),
                                        color = Color(0xFFFDE68A)
                                    )
                                    Row(
                                        horizontalArrangement = Arrangement.spacedBy(8.dp),
                                        verticalAlignment = Alignment.CenterVertically
                                    ) {
                                        Surface(
                                            color = Color(0xFF3F1D26),
                                            shape = RoundedCornerShape(8.dp),
                                            border = BorderStroke(1.dp, Color(0xFF9F3A4C)),
                                            modifier = Modifier
                                                .clickable {
                                                    clipboard.setText(AnnotatedString(debugToken))
                                                    onCopyNotice("Copied Debug Token! Paste in Firebase App Check.")
                                                }
                                                .testTag("popover_copy_debug_token")
                                        ) {
                                            Text(
                                                text = "Copy Debug Token",
                                                style = MaterialTheme.typography.labelSmall.copy(fontWeight = FontWeight.SemiBold),
                                                color = Color(0xFFFECDD3),
                                                modifier = Modifier.padding(horizontal = 10.dp, vertical = 6.dp)
                                            )
                                        }
                                        Surface(
                                            color = Color(0xFF143C33),
                                            shape = RoundedCornerShape(8.dp),
                                            border = BorderStroke(1.dp, PopoverEmeraldBorder),
                                            modifier = Modifier
                                                .clickable {
                                                    runCatching {
                                                        val url = getFirebaseAppCheckConsoleUrl(ctx)
                                                        ctx.startActivity(Intent(Intent.ACTION_VIEW, Uri.parse(url)))
                                                    }
                                                }
                                                .testTag("popover_open_appcheck_console")
                                        ) {
                                            Text(
                                                text = "Open Console",
                                                style = MaterialTheme.typography.labelSmall.copy(fontWeight = FontWeight.SemiBold),
                                                color = PopoverEmeraldAccent,
                                                modifier = Modifier.padding(horizontal = 10.dp, vertical = 6.dp)
                                            )
                                        }
                                    }
                                }
                            }
                        }
                    }

                    AiTaskState.Idle -> {
                        if (matchedLookup != null) {
                            Surface(
                                color = Color.Transparent,
                                shape = RoundedCornerShape(14.dp),
                                border = BorderStroke(1.dp, PopoverEmeraldBorder),
                                modifier = Modifier.fillMaxWidth()
                            ) {
                                Column(
                                    modifier = Modifier
                                        .fillMaxWidth()
                                        .background(
                                            Brush.verticalGradient(listOf(PopoverEmeraldTop, PopoverEmeraldBottom))
                                        )
                                        .padding(13.dp),
                                    verticalArrangement = Arrangement.spacedBy(9.dp)
                                ) {
                                    // Top Row inside Emerald Box
                                    Row(
                                        modifier = Modifier.fillMaxWidth(),
                                        verticalAlignment = Alignment.CenterVertically,
                                        horizontalArrangement = Arrangement.spacedBy(6.dp)
                                    ) {
                                        Text(
                                            text = "TRANSLATION",
                                            style = MaterialTheme.typography.labelSmall.copy(
                                                letterSpacing = 1.0.sp,
                                                fontWeight = FontWeight.Bold
                                            ),
                                            color = PopoverEmeraldAccent
                                        )

                                        val qc = matchedLookup.qcRecord
                                        if (qcReviewing) {
                                            Surface(
                                                color = Color(0xFF162C38),
                                                shape = RoundedCornerShape(6.dp)
                                            ) {
                                                Text(
                                                    text = "QC...",
                                                    style = MaterialTheme.typography.labelSmall,
                                                    color = Color(0xFF7DD3FC),
                                                    modifier = Modifier.padding(horizontal = 6.dp, vertical = 2.dp)
                                                )
                                            }
                                        } else if (qc != null && qc.reviewStatus in setOf("verified", "corrected")) {
                                            Surface(
                                                color = Color(0xFF12313F),
                                                shape = RoundedCornerShape(6.dp),
                                                border = BorderStroke(1.dp, Color(0xFF1E5A70))
                                            ) {
                                                Row(
                                                    modifier = Modifier.padding(horizontal = 6.dp, vertical = 2.dp),
                                                    verticalAlignment = Alignment.CenterVertically,
                                                    horizontalArrangement = Arrangement.spacedBy(3.dp)
                                                ) {
                                                    Icon(
                                                        Icons.Default.Check,
                                                        contentDescription = null,
                                                        tint = Color(0xFF38BDF8),
                                                        modifier = Modifier.size(11.dp)
                                                    )
                                                    Text(
                                                        text = if (qc.reviewStatus == "corrected") "QC Refined" else "QC Verified",
                                                        style = MaterialTheme.typography.labelSmall,
                                                        color = Color(0xFF7DD3FC)
                                                    )
                                                }
                                            }
                                        }

                                        Spacer(Modifier.weight(1f))

                                        val isTargetLoading = ttsState.loading && ttsState.activeTag == "pop_tgt"
                                        val isTargetSpeaking = ttsState.speaking && ttsState.activeTag == "pop_tgt"
                                        Surface(
                                            color = if (isTargetSpeaking) PopoverEmeraldAccent else Color(0xFF143C33),
                                            shape = RoundedCornerShape(50),
                                            border = BorderStroke(1.dp, PopoverEmeraldBorder),
                                            modifier = Modifier
                                                .clickable {
                                                    onSpeakTarget(matchedLookup.translatedText, matchedLookup.targetLanguage)
                                                }
                                                .testTag("popover_listen_target")
                                        ) {
                                            Row(
                                                modifier = Modifier.padding(horizontal = 10.dp, vertical = 4.dp),
                                                verticalAlignment = Alignment.CenterVertically,
                                                horizontalArrangement = Arrangement.spacedBy(5.dp)
                                            ) {
                                                when {
                                                    isTargetLoading -> CircularProgressIndicator(
                                                        modifier = Modifier.size(12.dp),
                                                        strokeWidth = 1.8.dp,
                                                        color = PopoverEmeraldAccent
                                                    )
                                                    isTargetSpeaking -> Icon(
                                                        Icons.AutoMirrored.Filled.VolumeUp,
                                                        contentDescription = "Stop voice",
                                                        tint = Color(0xFF03241B),
                                                        modifier = Modifier.size(13.dp)
                                                    )
                                                    else -> Icon(
                                                        Icons.AutoMirrored.Filled.VolumeUp,
                                                        contentDescription = "Listen translation",
                                                        tint = PopoverEmeraldAccent,
                                                        modifier = Modifier.size(13.dp)
                                                    )
                                                }
                                                Text(
                                                    text = when {
                                                        isTargetLoading -> "Preparing..."
                                                        isTargetSpeaking -> "Stop"
                                                        else -> "Listen"
                                                    },
                                                    style = MaterialTheme.typography.labelSmall.copy(fontWeight = FontWeight.SemiBold),
                                                    color = if (isTargetSpeaking) Color(0xFF03241B) else PopoverEmeraldAccent
                                                )
                                            }
                                        }
                                    }

                                    // Bangla Literary Translation
                                    SelectionContainer {
                                        Text(
                                            text = matchedLookup.translatedText,
                                            style = MaterialTheme.typography.bodyLarge.copy(
                                                fontFamily = resolvedBanglaFont,
                                                fontSize = (bnFontSize + 1).sp,
                                                lineHeight = ((bnFontSize + 1) * bnLineHeightMultiplier.coerceIn(1.35f, 2.0f)).sp,
                                                fontWeight = FontWeight.Medium
                                            ),
                                            color = Color(0xFFF0FDF4)
                                        )
                                    }

                                    // Core Meaning Chips (for single-word lookups)
                                    if (!isPassage && matchedLookup.coreMeanings.size > 1) {
                                        FlowRow(
                                            horizontalArrangement = Arrangement.spacedBy(6.dp),
                                            verticalArrangement = Arrangement.spacedBy(6.dp)
                                        ) {
                                            matchedLookup.coreMeanings.take(4).forEach { meaning ->
                                                Surface(
                                                    color = Color(0xFF13332C),
                                                    shape = RoundedCornerShape(8.dp),
                                                    border = BorderStroke(0.8.dp, PopoverEmeraldBorder.copy(alpha = 0.7f))
                                                ) {
                                                    Text(
                                                        text = meaning,
                                                        style = MaterialTheme.typography.labelSmall.copy(
                                                            fontFamily = resolvedBanglaFont
                                                        ),
                                                        color = Color(0xFFA7F3D0),
                                                        modifier = Modifier.padding(horizontal = 8.dp, vertical = 3.dp)
                                                    )
                                                }
                                            }
                                        }
                                    }

                                    // Context Nuance Note
                                    if (matchedLookup.literaryNote.isNotBlank()) {
                                        HorizontalDivider(color = PopoverEmeraldBorder.copy(alpha = 0.55f))
                                        Row(
                                            verticalAlignment = Alignment.Top,
                                            horizontalArrangement = Arrangement.spacedBy(7.dp)
                                        ) {
                                            Icon(
                                                Icons.Default.Lightbulb,
                                                contentDescription = null,
                                                tint = PopoverAmberNote,
                                                modifier = Modifier
                                                    .padding(top = 2.dp)
                                                    .size(14.dp)
                                            )
                                            Text(
                                                text = matchedLookup.literaryNote,
                                                style = MaterialTheme.typography.bodySmall.copy(
                                                    fontFamily = resolvedBanglaFont,
                                                    lineHeight = (13f * bnLineHeightMultiplier.coerceIn(1.35f, 2.0f)).sp
                                                ),
                                                color = PopoverAmberNote
                                            )
                                        }
                                    }
                                }
                            }
                        }
                    }
                }

                // 4. Footer Row: [✨ আরও সহজ] + [🔄 Retry] + [Instant / Book-AI]
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Surface(
                        color = Color(0xFF19222C),
                        shape = RoundedCornerShape(10.dp),
                        border = BorderStroke(1.dp, Color(0xFF2E3C4C)),
                        modifier = Modifier
                            .clickable(enabled = queryText.isNotBlank()) {
                                onSimplify()
                            }
                            .testTag("popover_simplify")
                    ) {
                        Row(
                            modifier = Modifier.padding(horizontal = 10.dp, vertical = 7.dp),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(5.dp)
                        ) {
                            Icon(
                                Icons.Default.AutoAwesome,
                                contentDescription = null,
                                tint = PopoverAmberNote,
                                modifier = Modifier.size(14.dp)
                            )
                            Text(
                                text = "আরও সহজ",
                                style = MaterialTheme.typography.labelMedium,
                                color = Color(0xFFE2E8F0)
                            )
                        }
                    }

                    Surface(
                        color = Color(0xFF19222C),
                        shape = RoundedCornerShape(10.dp),
                        border = BorderStroke(1.dp, Color(0xFF2E3C4C)),
                        modifier = Modifier
                            .clickable(enabled = queryText.isNotBlank()) {
                                onRetranslate()
                            }
                            .testTag("popover_retranslate")
                    ) {
                        Row(
                            modifier = Modifier.padding(horizontal = 9.dp, vertical = 7.dp),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(4.dp)
                        ) {
                            Icon(
                                Icons.Default.Refresh,
                                contentDescription = "Re-translate fresh",
                                tint = Color(0xFF94A3B8),
                                modifier = Modifier.size(14.dp)
                            )
                            Text(
                                text = "Retry",
                                style = MaterialTheme.typography.labelMedium,
                                color = Color(0xFFCBD5E1)
                            )
                        }
                    }

                    Spacer(Modifier.weight(1f))

                    Surface(
                        color = Color(0xFF19222C),
                        shape = RoundedCornerShape(10.dp),
                        border = BorderStroke(1.dp, Color(0xFF2E3C4C)),
                        modifier = Modifier
                            .clickable { onToggleEngine() }
                            .testTag("popover_switch_engine")
                    ) {
                        Text(
                            text = if (translationMode == "book-ai") "Switch to Instant" else "Switch to Book-AI",
                            style = MaterialTheme.typography.labelMedium.copy(fontWeight = FontWeight.Medium),
                            color = if (translationMode == "book-ai") Color(0xFFCBD5E1) else PopoverEmeraldAccent,
                            modifier = Modifier.padding(horizontal = 10.dp, vertical = 7.dp)
                        )
                    }
                }
            }
        }
    }
}

@Composable
private fun PopoverIconBtn(
    onClick: () -> Unit,
    contentDescription: String,
    tag: String,
    enabled: Boolean = true,
    content: @Composable () -> Unit
) {
    Surface(
        color = Color(0xFF1A232E),
        shape = RoundedCornerShape(9.dp),
        modifier = Modifier
            .size(32.dp)
            .clip(RoundedCornerShape(9.dp))
            .clickable(enabled = enabled, onClick = onClick)
            .testTag(tag)
    ) {
        Box(contentAlignment = Alignment.Center) {
            content()
        }
    }
}

/**
 * Floating BoiPoka v11 bottom capsule toolbar with edge-to-edge navigationBarsPadding.
 * On compact mobile screens (< 430.dp), primary controls fit 100% inside the capsule
 * with zero horizontal clipping, and secondary AI/zoom presets open in a sleek floating popover.
 */
@Composable
fun FloatingReaderBottomBar(
    currentPage: Int,
    totalPages: Int,
    zoomScale: Float,
    tapTranslateEnabled: Boolean,
    onPrevPage: () -> Unit,
    onNextPage: () -> Unit,
    onOpenJumpDialog: () -> Unit,
    onZoomOut: () -> Unit,
    onZoomIn: () -> Unit,
    onFitWidth: () -> Unit,
    onToggleTapMode: () -> Unit,
    onPageTranslate: () -> Unit,
    onPageSummary: () -> Unit,
    onOpenStudio: () -> Unit,
    modifier: Modifier = Modifier,
    showToolsPopover: Boolean = false,
    onToggleToolsPopover: () -> Unit = {},
    onDismissToolsPopover: () -> Unit = {},
    isReadAlongActive: Boolean = false,
    onStartReadAlong: () -> Unit = {},
    onOpenAskBook: () -> Unit = {}
) {
    BoxWithConstraints(
        modifier = modifier
            .fillMaxWidth()
            .navigationBarsPadding()
            .padding(horizontal = 12.dp, vertical = 8.dp),
        contentAlignment = Alignment.BottomCenter
    ) {
        val isCompactMobile = maxWidth < 430.dp

        Column(
            horizontalAlignment = Alignment.CenterHorizontally,
            verticalArrangement = Arrangement.spacedBy(8.dp)
        ) {
            // Compact Mobile Overflow Popover (Zoom 125%/150% + Page AI Translate + Summary + Studio)
            AnimatedVisibility(
                visible = isCompactMobile && showToolsPopover,
                enter = fadeIn() + slideInVertically { it / 2 },
                exit = fadeOut() + slideOutVertically { it / 2 }
            ) {
                Surface(
                    color = FloatingBarBg,
                    contentColor = Color(0xFFE2E8F0),
                    shape = RoundedCornerShape(18.dp),
                    border = BorderStroke(1.dp, FloatingBarBorder),
                    shadowElevation = 14.dp,
                    modifier = Modifier
                        .fillMaxWidth()
                        .widthIn(max = 396.dp)
                        .testTag("reader_bottom_tools_popover")
                ) {
                    Column(
                        modifier = Modifier.padding(horizontal = 12.dp, vertical = 10.dp),
                        verticalArrangement = Arrangement.spacedBy(8.dp)
                    ) {
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.spacedBy(6.dp),
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            Surface(
                                color = PopoverEmeraldTop,
                                shape = RoundedCornerShape(10.dp),
                                border = BorderStroke(1.dp, PopoverEmeraldBorder),
                                modifier = Modifier
                                    .weight(1f)
                                    .clickable {
                                        onDismissToolsPopover()
                                        onPageTranslate()
                                    }
                                    .testTag("popover_page_translate_button")
                            ) {
                                Row(
                                    modifier = Modifier.padding(horizontal = 10.dp, vertical = 8.dp),
                                    verticalAlignment = Alignment.CenterVertically,
                                    horizontalArrangement = Arrangement.Center
                                ) {
                                    Icon(
                                        Icons.AutoMirrored.Filled.MenuBook,
                                        contentDescription = null,
                                        tint = PopoverEmeraldAccent,
                                        modifier = Modifier.size(14.dp)
                                    )
                                    Spacer(Modifier.width(5.dp))
                                    Text(
                                        text = "পৃষ্ঠা অনুবাদ",
                                        style = MaterialTheme.typography.labelSmall.copy(fontWeight = FontWeight.SemiBold),
                                        color = Color(0xFFA7F3D0),
                                        maxLines = 1,
                                        softWrap = false
                                    )
                                }
                            }

                            Surface(
                                color = Color(0xFF122536),
                                shape = RoundedCornerShape(10.dp),
                                border = BorderStroke(1.dp, Color(0xFF214B6E)),
                                modifier = Modifier
                                    .weight(1f)
                                    .clickable {
                                        onDismissToolsPopover()
                                        onPageSummary()
                                    }
                                    .testTag("popover_page_summary_button")
                            ) {
                                Row(
                                    modifier = Modifier.padding(horizontal = 10.dp, vertical = 8.dp),
                                    verticalAlignment = Alignment.CenterVertically,
                                    horizontalArrangement = Arrangement.Center
                                ) {
                                    Icon(
                                        Icons.Default.Description,
                                        contentDescription = null,
                                        tint = Color(0xFF7DD3FC),
                                        modifier = Modifier.size(14.dp)
                                    )
                                    Spacer(Modifier.width(5.dp))
                                    Text(
                                        text = "সারাংশ",
                                        style = MaterialTheme.typography.labelSmall.copy(fontWeight = FontWeight.SemiBold),
                                        color = Color(0xFFBAE6FD),
                                        maxLines = 1,
                                        softWrap = false
                                    )
                                }
                            }
                        }

                        // Row 2: Phase 4 Audiobook Read-Along + Phase 5 Ask Your Book triggers
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.spacedBy(6.dp),
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            Surface(
                                color = if (isReadAlongActive) Color(0xFF2B2112) else Color(0xFF17222D),
                                shape = RoundedCornerShape(10.dp),
                                border = BorderStroke(
                                    1.dp,
                                    if (isReadAlongActive) PopoverAmberNote.copy(alpha = 0.75f) else Color(0xFF334155)
                                ),
                                modifier = Modifier
                                    .weight(1f)
                                    .clickable {
                                        onDismissToolsPopover()
                                        onStartReadAlong()
                                    }
                                    .testTag("popover_read_along_button")
                            ) {
                                Row(
                                    modifier = Modifier.padding(horizontal = 10.dp, vertical = 8.dp),
                                    verticalAlignment = Alignment.CenterVertically,
                                    horizontalArrangement = Arrangement.Center
                                ) {
                                    Icon(
                                        Icons.Default.Headphones,
                                        contentDescription = null,
                                        tint = PopoverAmberNote,
                                        modifier = Modifier.size(14.dp)
                                    )
                                    Spacer(Modifier.width(5.dp))
                                    Text(
                                        text = if (isReadAlongActive) "অডিওবুক চালু" else "অডিওবুক শুনুন",
                                        style = MaterialTheme.typography.labelSmall.copy(fontWeight = FontWeight.SemiBold),
                                        color = Color(0xFFFDE68A),
                                        maxLines = 1,
                                        softWrap = false
                                    )
                                }
                            }

                            Surface(
                                color = Color(0xFF182433),
                                shape = RoundedCornerShape(10.dp),
                                border = BorderStroke(1.dp, Color(0xFF2E4B6E)),
                                modifier = Modifier
                                    .weight(1f)
                                    .clickable {
                                        onDismissToolsPopover()
                                        onOpenAskBook()
                                    }
                                    .testTag("popover_ask_book_button")
                            ) {
                                Row(
                                    modifier = Modifier.padding(horizontal = 10.dp, vertical = 8.dp),
                                    verticalAlignment = Alignment.CenterVertically,
                                    horizontalArrangement = Arrangement.Center
                                ) {
                                    Icon(
                                        Icons.Default.Forum,
                                        contentDescription = null,
                                        tint = PopoverEmeraldAccent,
                                        modifier = Modifier.size(14.dp)
                                    )
                                    Spacer(Modifier.width(5.dp))
                                    Text(
                                        text = "বইকে জিজ্ঞাসা",
                                        style = MaterialTheme.typography.labelSmall.copy(fontWeight = FontWeight.SemiBold),
                                        color = Color(0xFFA7F3D0),
                                        maxLines = 1,
                                        softWrap = false
                                    )
                                }
                            }
                        }

                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.SpaceBetween,
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            Text(
                                text = "Zoom: ${(zoomScale * 100).toInt()}%",
                                style = MaterialTheme.typography.labelSmall,
                                color = Color(0xFF94A3B8)
                            )
                            Surface(
                                color = Color(0xFF1F2937),
                                shape = RoundedCornerShape(10.dp),
                                border = BorderStroke(1.dp, Color(0xFF334155)),
                                modifier = Modifier
                                    .clickable {
                                        onDismissToolsPopover()
                                        onOpenStudio()
                                    }
                                    .testTag("popover_open_studio_button")
                            ) {
                                Row(
                                    modifier = Modifier.padding(horizontal = 12.dp, vertical = 6.dp),
                                    verticalAlignment = Alignment.CenterVertically,
                                    horizontalArrangement = Arrangement.spacedBy(5.dp)
                                ) {
                                    Icon(
                                        Icons.Default.Tune,
                                        contentDescription = "Open Full Studio Panel",
                                        tint = Color.White,
                                        modifier = Modifier.size(14.dp)
                                    )
                                    Text(
                                        text = "Open Full Studio",
                                        style = MaterialTheme.typography.labelSmall.copy(fontWeight = FontWeight.SemiBold),
                                        color = Color.White,
                                        maxLines = 1,
                                        softWrap = false
                                    )
                                }
                            }
                        }
                    }
                }
            }

            // Primary Floating Capsule Bar — clean, spacious touch targets without redundant zoom clutter!
            Surface(
                color = FloatingBarBg,
                contentColor = Color(0xFFE2E8F0),
                shape = RoundedCornerShape(50),
                border = BorderStroke(1.dp, FloatingBarBorder),
                shadowElevation = 14.dp,
                modifier = Modifier.testTag("floating_reader_bottom_bar")
            ) {
                Row(
                    modifier = Modifier.padding(horizontal = 10.dp, vertical = 6.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(6.dp)
                ) {
                    IconButton(
                        onClick = onPrevPage,
                        enabled = currentPage > 0,
                        modifier = Modifier
                            .size(38.dp)
                            .testTag("reader_prev_page_button")
                    ) {
                        Icon(
                            Icons.AutoMirrored.Filled.KeyboardArrowLeft,
                            contentDescription = "Previous page",
                            tint = if (currentPage > 0) Color.White else Color(0xFF4B5968),
                            modifier = Modifier.size(22.dp)
                        )
                    }

                    Surface(
                        color = Color(0xFF1B242F),
                        shape = RoundedCornerShape(12.dp),
                        border = BorderStroke(1.dp, Color(0xFF314155)),
                        modifier = Modifier
                            .clickable { onOpenJumpDialog() }
                            .testTag("reader_page_jump_pill")
                    ) {
                        Text(
                            text = "${currentPage + 1}/$totalPages",
                            style = MaterialTheme.typography.labelMedium.copy(fontWeight = FontWeight.Bold),
                            color = Color.White,
                            maxLines = 1,
                            softWrap = false,
                            modifier = Modifier.padding(horizontal = 12.dp, vertical = 8.dp)
                        )
                    }

                    IconButton(
                        onClick = onNextPage,
                        enabled = currentPage < totalPages - 1,
                        modifier = Modifier
                            .size(38.dp)
                            .testTag("reader_next_page_button")
                    ) {
                        Icon(
                            Icons.AutoMirrored.Filled.KeyboardArrowRight,
                            contentDescription = "Next page",
                            tint = if (currentPage < totalPages - 1) Color.White else Color(0xFF4B5968),
                            modifier = Modifier.size(22.dp)
                        )
                    }

                    BarDivider()

                    Surface(
                        color = if (tapTranslateEnabled) Color(0xFF2A2212) else Color(0xFF18222E),
                        shape = RoundedCornerShape(12.dp),
                        border = BorderStroke(
                            1.dp,
                            if (tapTranslateEnabled) PopoverAmberNote.copy(alpha = 0.65f) else Color(0xFF334155)
                        ),
                        modifier = Modifier
                            .clickable { onToggleTapMode() }
                            .testTag("pdf_tap_mode_toggle")
                    ) {
                        Row(
                            modifier = Modifier.padding(horizontal = 12.dp, vertical = 8.dp),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(5.dp)
                        ) {
                            Icon(
                                Icons.Default.TouchApp,
                                contentDescription = "Toggle tap to translate",
                                tint = if (tapTranslateEnabled) PopoverAmberNote else Color(0xFF94A3B8),
                                modifier = Modifier.size(16.dp)
                            )
                            Text(
                                text = "Tap",
                                style = MaterialTheme.typography.labelMedium.copy(fontWeight = FontWeight.SemiBold),
                                color = if (tapTranslateEnabled) PopoverAmberNote else Color(0xFFCBD5E1),
                                maxLines = 1,
                                softWrap = false
                            )
                        }
                    }

                    if (isCompactMobile) {
                        // Spacious AI & Tools popover trigger on phones (< 430.dp)
                        Surface(
                            color = if (showToolsPopover) PopoverEmeraldTop else Color(0xFF132A24),
                            shape = RoundedCornerShape(12.dp),
                            border = BorderStroke(
                                1.dp,
                                if (showToolsPopover) PopoverEmeraldAccent else PopoverEmeraldBorder
                            ),
                            modifier = Modifier
                                .clickable { onToggleToolsPopover() }
                                .testTag("bar_open_studio_button")
                        ) {
                            Row(
                                modifier = Modifier.padding(horizontal = 14.dp, vertical = 8.dp),
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.spacedBy(5.dp)
                            ) {
                                Icon(
                                    Icons.Default.AutoAwesome,
                                    contentDescription = "Open AI & Studio tools",
                                    tint = PopoverEmeraldAccent,
                                    modifier = Modifier.size(16.dp)
                                )
                                Text(
                                    text = "AI",
                                    style = MaterialTheme.typography.labelMedium.copy(fontWeight = FontWeight.Bold),
                                    color = Color(0xFFA7F3D0),
                                    maxLines = 1,
                                    softWrap = false
                                )
                            }
                        }
                    } else {
                        // Tablet / Wide viewport inline buttons
                        Surface(
                            color = PopoverEmeraldTop,
                            shape = RoundedCornerShape(12.dp),
                            border = BorderStroke(1.dp, PopoverEmeraldBorder),
                            modifier = Modifier
                                .clickable { onPageTranslate() }
                                .testTag("bar_page_translate_button")
                        ) {
                            Row(
                                modifier = Modifier.padding(horizontal = 12.dp, vertical = 8.dp),
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.spacedBy(5.dp)
                            ) {
                                Icon(
                                    Icons.AutoMirrored.Filled.MenuBook,
                                    contentDescription = null,
                                    tint = PopoverEmeraldAccent,
                                    modifier = Modifier.size(15.dp)
                                )
                                Text(
                                    text = "পৃষ্ঠা অনুবাদ",
                                    style = MaterialTheme.typography.labelMedium.copy(fontWeight = FontWeight.SemiBold),
                                    color = Color(0xFFA7F3D0),
                                    maxLines = 1,
                                    softWrap = false
                                )
                            }
                        }

                        Surface(
                            color = Color(0xFF122536),
                            shape = RoundedCornerShape(12.dp),
                            border = BorderStroke(1.dp, Color(0xFF214B6E)),
                            modifier = Modifier
                                .clickable { onPageSummary() }
                                .testTag("bar_page_summary_button")
                        ) {
                            Row(
                                modifier = Modifier.padding(horizontal = 12.dp, vertical = 8.dp),
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.spacedBy(5.dp)
                            ) {
                                Icon(
                                    Icons.Default.Description,
                                    contentDescription = null,
                                    tint = Color(0xFF7DD3FC),
                                    modifier = Modifier.size(15.dp)
                                )
                                Text(
                                    text = "সারাংশ",
                                    style = MaterialTheme.typography.labelMedium.copy(fontWeight = FontWeight.SemiBold),
                                    color = Color(0xFFBAE6FD),
                                    maxLines = 1,
                                    softWrap = false
                                )
                            }
                        }

                        Surface(
                            color = Color(0xFF1F2937),
                            shape = RoundedCornerShape(12.dp),
                            modifier = Modifier
                                .clickable { onOpenStudio() }
                                .testTag("bar_open_studio_button")
                        ) {
                            Row(
                                modifier = Modifier.padding(horizontal = 12.dp, vertical = 8.dp),
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.spacedBy(5.dp)
                            ) {
                                Icon(
                                    Icons.Default.Tune,
                                    contentDescription = "Open Studio panel",
                                    tint = Color.White,
                                    modifier = Modifier.size(15.dp)
                                )
                                Text(
                                    text = "Studio",
                                    style = MaterialTheme.typography.labelMedium.copy(fontWeight = FontWeight.SemiBold),
                                    color = Color.White,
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
private fun BarDivider() {
    Box(
        modifier = Modifier
            .padding(horizontal = 1.5.dp)
            .width(1.dp)
            .height(16.dp)
            .background(Color(0xFF2D3B4C))
    )
}
