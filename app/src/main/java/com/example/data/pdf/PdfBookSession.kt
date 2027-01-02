package com.example.data.pdf

import android.content.Context
import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.pdf.PdfRenderer
import android.os.ParcelFileDescriptor
import android.util.Log
import android.util.LruCache
import com.tom_roush.pdfbox.android.PDFBoxResourceLoader
import com.tom_roush.pdfbox.cos.COSDictionary
import com.tom_roush.pdfbox.io.MemoryUsageSetting
import com.tom_roush.pdfbox.pdmodel.PDDocument
import com.tom_roush.pdfbox.pdmodel.interactive.documentnavigation.outline.PDOutlineItem
import com.tom_roush.pdfbox.pdmodel.interactive.documentnavigation.outline.PDOutlineNode
import com.tom_roush.pdfbox.text.PDFTextStripper
import com.tom_roush.pdfbox.text.TextPosition
import androidx.compose.runtime.Immutable
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import java.io.File
import java.util.IdentityHashMap
import java.util.concurrent.ConcurrentHashMap
import java.util.concurrent.atomic.AtomicBoolean
import kotlin.math.abs
import kotlin.math.hypot
import kotlin.math.max
import kotlin.math.min

private const val TAG = "PdfBookSession"

@Immutable
data class PdfWordBox(
    val index: Int,
    val rawText: String,
    val cleanWord: String,
    val left: Float,
    val top: Float,
    val right: Float,
    val bottom: Float,
    val sentenceIndex: Int
)

@Immutable
data class PdfSearchMatch(
    val pageIndex: Int,
    val matchCount: Int,
    val snippet: String
)

@Immutable
data class PdfTocEntry(
    val title: String,
    val pageIndex: Int,
    val level: Int = 0
)

@Immutable
data class PdfPageTextLayout(
    val pageIndex: Int,
    val words: List<PdfWordBox>,
    val sentences: Map<Int, String>
) {
    fun findWordAt(normX: Float, normY: Float): PdfWordBox? {
        if (words.isEmpty()) return null
        val padX = 0.008f
        val padY = 0.008f

        // 1. Direct bounding box hit
        words.firstOrNull { w ->
            normX in (w.left - padX)..(w.right + padX) &&
                normY in (w.top - padY)..(w.bottom + padY)
        }?.let { return it }

        // 2. Forgiving nearest word within finger-touch tolerance
        var best: PdfWordBox? = null
        var bestDist = Float.MAX_VALUE
        for (w in words) {
            val clampedX = normX.coerceIn(w.left, w.right)
            val clampedY = normY.coerceIn(w.top, w.bottom)
            val dx = abs(normX - clampedX)
            val dy = abs(normY - clampedY)
            if (dx <= 0.045f && dy <= 0.025f) {
                val dist = hypot(dx, dy * 1.4f)
                if (dist < bestDist) {
                    bestDist = dist
                    best = w
                }
            }
        }
        return best
    }

    fun findNearestWordForDrag(normX: Float, normY: Float): PdfWordBox? {
        if (words.isEmpty()) return null
        var best: PdfWordBox? = null
        var bestScore = Float.MAX_VALUE
        for (w in words) {
            val centerY = (w.top + w.bottom) * 0.5f
            val clampedX = normX.coerceIn(w.left, w.right)
            val dy = abs(normY - centerY)
            val dx = abs(normX - clampedX)
            // Strongly prefer words on the same line, then closest horizontally
            val score = dy * 4.5f + dx
            if (score < bestScore) {
                bestScore = score
                best = w
            }
        }
        return best
    }

    fun sentenceWords(sentenceIndex: Int): List<PdfWordBox> {
        return words.filter { it.sentenceIndex == sentenceIndex }
    }

    fun sentenceText(sentenceIndex: Int): String {
        return sentences[sentenceIndex].orEmpty()
    }

    fun rangeWords(startIndex: Int, endIndex: Int): List<PdfWordBox> {
        if (words.isEmpty()) return emptyList()
        val lo = min(startIndex, endIndex).coerceIn(0, words.lastIndex)
        val hi = max(startIndex, endIndex).coerceIn(0, words.lastIndex)
        return words.subList(lo, hi + 1)
    }

    fun rangeText(startIndex: Int, endIndex: Int): String {
        return rangeWords(startIndex, endIndex)
            .joinToString(" ") { it.rawText }
            .replace(PdfBookSession.WHITESPACE_REGEX, " ")
            .trim()
    }
}

/**
 * High-performance per-book PDF session keeping a single PdfRenderer & lazy PDDocument
 * open for instant continuous scrolling across 250+ pages and real word/sentence hit-testing.
 */
class PdfBookSession(
    context: Context,
    private val file: File
) {
    private val appContext = context.applicationContext
    private val renderMutex = Mutex()
    private val textMutex = Mutex()
    private val closed = AtomicBoolean(false)
    private val prefetchScope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
    private var prefetchJob: Job? = null

    private var pfd: ParcelFileDescriptor? = null
    private var renderer: PdfRenderer? = null
    private var pdDocument: PDDocument? = null

    // Memory-bounded bitmap cache (capped at 1/6 heap or 32 MB) to prevent OOM on long PDFs
    private val bitmapCache = object : LruCache<Int, Bitmap>(
        minOf((Runtime.getRuntime().maxMemory() / 1024L / 6L).toInt(), 32 * 1024).coerceAtLeast(8 * 1024)
    ) {
        override fun sizeOf(key: Int, value: Bitmap): Int {
            return (value.allocationByteCount / 1024).coerceAtLeast(1)
        }
    }
    private val textLayoutCache = LruCache<Int, PdfPageTextLayout>(16)
    // Bounded plain-text LRU cache (200 pages) prevents unbounded RAM growth on 500+ page searches
    private val plainPageTextCache = LruCache<Int, String>(200)
    private val plainTextStripper: PDFTextStripper by lazy {
        ensurePdfBoxInit(appContext)
        PDFTextStripper().apply { sortByPosition = true }
    }
    private val aspectRatioMap = ConcurrentHashMap<Int, Float>()

    @Volatile
    var pageCount: Int = 0
        private set

    @Volatile
    var defaultAspectRatio: Float = 0.707f
        private set

    suspend fun open(): Boolean = withContext(Dispatchers.IO) {
        if (closed.get() || !file.exists()) return@withContext false
        renderMutex.withLock {
            if (renderer != null) return@withLock true
            var fd: ParcelFileDescriptor? = null
            var r: PdfRenderer? = null
            try {
                fd = ParcelFileDescriptor.open(file, ParcelFileDescriptor.MODE_READ_ONLY)
                r = PdfRenderer(fd)
                val openedCount = r.pageCount
                if (openedCount > 0) {
                    val p0 = r.openPage(0)
                    try {
                        val ratio = (p0.width.toFloat() / p0.height.coerceAtLeast(1).toFloat())
                            .coerceIn(0.45f, 1.8f)
                        defaultAspectRatio = ratio
                        aspectRatioMap[0] = ratio
                    } finally {
                        p0.close()
                    }
                }
                pfd = fd
                renderer = r
                pageCount = openedCount
                true
            } catch (e: kotlinx.coroutines.CancellationException) {
                throw e
            } catch (t: Throwable) {
                if (renderer == null) {
                    try { r?.close() } catch (e: Exception) { Log.w(TAG, "PdfRenderer close failed after open error: ${e.message}", e) }
                }
                if (pfd == null) {
                    try { fd?.close() } catch (e: Exception) { Log.w(TAG, "ParcelFileDescriptor close failed after open error: ${e.message}", e) }
                }
                Log.e(TAG, "Failed to open PdfRenderer for ${file.name}", t)
                false
            }
        }
    }

    fun getCachedBitmap(pageIndex: Int): Bitmap? = bitmapCache.get(pageIndex)

    fun getCachedTextLayout(pageIndex: Int): PdfPageTextLayout? = textLayoutCache.get(pageIndex)

    fun getAspectRatio(pageIndex: Int): Float = aspectRatioMap[pageIndex] ?: defaultAspectRatio

    /**
     * Pre-renders adjacent pages (N+1, N-1, N+2) and warms their text layouts in the background
     * so continuous scrolling and 3D Page Flip feel instantaneous at 120 Hz.
     */
    fun prefetchAdjacentPages(
        centerPage: Int,
        targetWidthPx: Int = 1200,
        includeTextLayout: Boolean = true
    ) {
        if (closed.get() || pageCount <= 1) return
        prefetchJob?.cancel()
        val total = pageCount
        val bitmapTargets = listOf(centerPage + 1, centerPage - 1, centerPage + 2)
            .filter { it in 0 until total }
        val textTargets = if (includeTextLayout) {
            listOf(centerPage + 1, centerPage - 1).filter { it in 0 until total }
        } else {
            emptyList()
        }
        prefetchJob = prefetchScope.launch {
            for (p in bitmapTargets) {
                currentCoroutineContext().ensureActive()
                if (closed.get()) return@launch
                val cached = bitmapCache.get(p)
                if (cached == null || cached.isRecycled) {
                    renderPage(p, targetWidthPx = targetWidthPx)
                }
            }
            for (p in textTargets) {
                currentCoroutineContext().ensureActive()
                if (closed.get()) return@launch
                if (textLayoutCache.get(p) == null) {
                    extractPageTextLayout(p)
                }
            }
        }
    }

    suspend fun renderPage(
        pageIndex: Int,
        targetWidthPx: Int = 1200,
        onRenderTimeMs: (Long) -> Unit = {}
    ): Bitmap? = withContext(Dispatchers.IO) {
        if (closed.get()) return@withContext null
        bitmapCache.get(pageIndex)?.let { cached ->
            if (!cached.isRecycled) return@withContext cached
        }

        val opened = if (renderer == null) open() else true
        if (!opened) return@withContext null

        renderMutex.withLock {
            if (closed.get()) return@withLock null
            bitmapCache.get(pageIndex)?.let { cached ->
                if (!cached.isRecycled) return@withLock cached
            }
            val r = renderer ?: return@withLock null
            if (pageIndex !in 0 until r.pageCount) return@withLock null

            val startMs = System.currentTimeMillis()
            var page: PdfRenderer.Page? = null
            try {
                page = r.openPage(pageIndex)
                val ratio = (page.width.toFloat() / page.height.coerceAtLeast(1).toFloat())
                    .coerceIn(0.45f, 1.8f)
                aspectRatioMap[pageIndex] = ratio

                val scale = targetWidthPx.toFloat() / page.width.coerceAtLeast(1).toFloat()
                val width = (page.width * scale).toInt().coerceIn(480, 1500)
                val height = (page.height * scale).toInt().coerceIn(480, 2400)

                val bitmap = Bitmap.createBitmap(width, height, Bitmap.Config.ARGB_8888)
                val canvas = Canvas(bitmap)
                canvas.drawColor(Color.WHITE)
                page.render(bitmap, null, null, PdfRenderer.Page.RENDER_MODE_FOR_DISPLAY)

                bitmapCache.put(pageIndex, bitmap)
                onRenderTimeMs((System.currentTimeMillis() - startMs).coerceAtLeast(1L))
                bitmap
            } catch (e: kotlinx.coroutines.CancellationException) {
                throw e
            } catch (t: Throwable) {
                Log.e(TAG, "Failed to render page $pageIndex", t)
                null
            } finally {
                try { page?.close() } catch (e: Exception) { Log.w(TAG, "PdfRenderer.Page close failed for page $pageIndex: ${e.message}", e) }
            }
        }
    }

    suspend fun extractPageTextLayout(pageIndex: Int): PdfPageTextLayout = withContext(Dispatchers.IO) {
        if (closed.get()) return@withContext PdfPageTextLayout(pageIndex, emptyList(), emptyMap())
        textLayoutCache.get(pageIndex)?.let { return@withContext it }

        val embeddedLayout = textMutex.withLock {
            if (closed.get()) return@withContext PdfPageTextLayout(pageIndex, emptyList(), emptyMap())
            textLayoutCache.get(pageIndex)?.let { return@withContext it }

            try {
                ensurePdfBoxInit(appContext)
                val doc = pdDocument ?: PDDocument.load(
                    file,
                    MemoryUsageSetting.setupTempFileOnly()
                ).also { pdDocument = it }

                extractPageTextLayoutFromDocument(doc, pageIndex)
            } catch (e: kotlinx.coroutines.CancellationException) {
                throw e
            } catch (t: Throwable) {
                Log.w(TAG, "Could not extract embedded text layout for page $pageIndex", t)
                PdfPageTextLayout(pageIndex, emptyList(), emptyMap())
            }
        }

        if (closed.get()) return@withContext embeddedLayout
        val finalLayout = if (embeddedLayout.words.isNotEmpty()) {
            embeddedLayout
        } else {
            // Run slow render + ML Kit OCR outside textMutex so other pages aren't blocked
            try {
                val rendered = bitmapCache.get(pageIndex) ?: renderPage(pageIndex, targetWidthPx = 1200)
                val ocrLayout = if (rendered != null) {
                    ScannedPdfOcrHelper.extractWordLayoutFromBitmap(pageIndex, rendered)
                } else null
                ocrLayout ?: embeddedLayout
            } catch (e: kotlinx.coroutines.CancellationException) {
                throw e
            } catch (t: Throwable) {
                Log.w(TAG, "Could not extract OCR text layout for page $pageIndex", t)
                embeddedLayout
            }
        }
        textLayoutCache.put(pageIndex, finalLayout)
        finalLayout
    }

    /**
     * Lightweight page-streamed plain-text extractor used by Full Book Summary & search pipelines.
     * Avoids allocating full [PdfWordBox] bounding-box layouts and recycles temporary OCR bitmaps
     * immediately without polluting [bitmapCache] — keeping RAM flat across 500+ page PDFs.
     */
    suspend fun extractPlainTextForPage(
        pageIndex: Int,
        allowOcrFallback: Boolean = true
    ): String = withContext(Dispatchers.IO) {
        if (closed.get()) return@withContext ""
        plainPageTextCache.get(pageIndex)?.let { cached ->
            if (cached.isNotBlank() || !allowOcrFallback) return@withContext cached
        }

        val embeddedText = textMutex.withLock {
            if (closed.get()) return@withLock ""
            try {
                ensurePdfBoxInit(appContext)
                val doc = pdDocument ?: PDDocument.load(
                    file,
                    MemoryUsageSetting.setupTempFileOnly()
                ).also { pdDocument = it }
                if (pageIndex in 0 until doc.numberOfPages) {
                    plainTextStripper.startPage = pageIndex + 1
                    plainTextStripper.endPage = pageIndex + 1
                    plainTextStripper.getText(doc).orEmpty().replace(WHITESPACE_REGEX, " ").trim()
                } else {
                    ""
                }
            } catch (e: kotlinx.coroutines.CancellationException) {
                throw e
            } catch (t: Throwable) {
                Log.w(TAG, "Plain text extraction failed on page $pageIndex", t)
                ""
            }
        }

        if (embeddedText.length >= 12 || !allowOcrFallback) {
            plainPageTextCache.put(pageIndex, embeddedText)
            return@withContext embeddedText
        }

        // Scanned / image-only PDF page fallback: render a temporary downsampled bitmap, run ML Kit OCR,
        // and recycle immediately in finally so 500 scanned pages never accumulate in RAM.
        val cachedBmp = bitmapCache.get(pageIndex)?.takeIf { !it.isRecycled }
        val ocrText = if (cachedBmp != null) {
            ScannedPdfOcrHelper.extractPlainTextFromBitmap(cachedBmp).trim()
        } else {
            val tempBitmap = renderTemporaryPageBitmap(pageIndex, targetWidthPx = 1000)
            if (tempBitmap != null) {
                try {
                    ScannedPdfOcrHelper.extractPlainTextFromBitmap(tempBitmap).trim()
                } finally {
                    if (!tempBitmap.isRecycled) {
                        tempBitmap.recycle()
                    }
                }
            } else {
                ""
            }
        }

        val finalText = ocrText.ifBlank { embeddedText }
        plainPageTextCache.put(pageIndex, finalText)
        finalText
    }

    private suspend fun renderTemporaryPageBitmap(
        pageIndex: Int,
        targetWidthPx: Int = 1000
    ): Bitmap? {
        if (closed.get()) return null
        val opened = if (renderer == null) open() else true
        if (!opened) return null

        return renderMutex.withLock {
            if (closed.get()) return@withLock null
            val r = renderer ?: return@withLock null
            if (pageIndex !in 0 until r.pageCount) return@withLock null
            var page: PdfRenderer.Page? = null
            var bitmap: Bitmap? = null
            try {
                page = r.openPage(pageIndex)
                val scale = targetWidthPx.toFloat() / page.width.coerceAtLeast(1).toFloat()
                val width = (page.width * scale).toInt().coerceIn(480, 1200)
                val height = (page.height * scale).toInt().coerceIn(480, 1900)
                bitmap = Bitmap.createBitmap(width, height, Bitmap.Config.ARGB_8888)
                Canvas(bitmap).drawColor(Color.WHITE)
                page.render(bitmap, null, null, PdfRenderer.Page.RENDER_MODE_FOR_DISPLAY)
                bitmap
            } catch (e: kotlinx.coroutines.CancellationException) {
                bitmap?.takeIf { !it.isRecycled }?.recycle()
                throw e
            } catch (t: Throwable) {
                bitmap?.takeIf { !it.isRecycled }?.recycle()
                Log.w(TAG, "Temp OCR render failed on page $pageIndex", t)
                null
            } finally {
                try { page?.close() } catch (e: Exception) { Log.w(TAG, "Temp OCR PdfRenderer.Page close failed for page $pageIndex: ${e.message}", e) }
            }
        }
    }

    /**
     * Searches across all pages of the currently opened PDF on Dispatchers.IO.
     * Caches extracted plain page text in a bounded LRU cache so repeated searches in the same book are instant.
     */
    suspend fun searchInBook(
        query: String,
        maxMatches: Int = 80,
        onProgress: (scannedPages: Int, totalPages: Int) -> Unit = { _, _ -> }
    ): List<PdfSearchMatch> = withContext(Dispatchers.IO) {
        val needle = query.trim()
        if (closed.get() || needle.length < 2) return@withContext emptyList()

        val total = pageCount.coerceAtLeast(0)
        if (total == 0) return@withContext emptyList()

        val matches = mutableListOf<PdfSearchMatch>()
        for (pageIdx in 0 until total) {
            currentCoroutineContext().ensureActive()
            if (closed.get()) break

            val pageText = extractPlainTextForPage(pageIdx, allowOcrFallback = false)

            if (pageText.isNotEmpty()) {
                buildSearchMatchForText(pageIdx, pageText, needle)?.let { match ->
                    matches.add(match)
                }
            }

            if ((pageIdx + 1) % 5 == 0 || pageIdx == total - 1) {
                onProgress(pageIdx + 1, total)
            }
            if (matches.size >= maxMatches) break
        }
        matches
    }

    /**
     * Extracts embedded PDF outline / Table of Contents entries (chapters and sub-chapters)
     * with 0-based page indices for instant one-tap chapter jumping.
     */
    suspend fun extractTableOfContents(maxEntries: Int = 120): List<PdfTocEntry> = withContext(Dispatchers.IO) {
        if (closed.get() || !file.exists()) return@withContext emptyList()
        ensurePdfBoxInit(appContext)
        textMutex.withLock {
            if (closed.get()) return@withLock emptyList()
            try {
                val doc = pdDocument ?: PDDocument.load(
                    file,
                    MemoryUsageSetting.setupTempFileOnly()
                ).also { pdDocument = it }
                val rootOutline = doc.documentCatalog?.documentOutline ?: return@withLock emptyList()
                val pageIndexMap = IdentityHashMap<COSDictionary, Int>(doc.numberOfPages)
                for (i in 0 until doc.numberOfPages) {
                    pageIndexMap[doc.pages.get(i).cosObject] = i
                }
                val visitedItems = HashSet<COSDictionary>()
                val entries = mutableListOf<PdfTocEntry>()

                fun collectNode(node: PDOutlineNode, level: Int) {
                    var current: PDOutlineItem? = node.firstChild
                    while (current != null && entries.size < maxEntries) {
                        val cosObj = current.cosObject
                        if (cosObj != null && !visitedItems.add(cosObj)) break
                        val title = current.title?.replace(Regex("\\s+"), " ")?.trim().orEmpty()
                        if (title.isNotEmpty()) {
                            val pageObj = try {
                                current.findDestinationPage(doc)
                            } catch (_: Exception) {
                                null
                            }
                            val pageIdx = pageObj?.cosObject?.let { pageIndexMap[it] } ?: -1
                            if (pageIdx in 0 until doc.numberOfPages) {
                                entries.add(PdfTocEntry(title = title, pageIndex = pageIdx, level = level.coerceAtMost(2)))
                            }
                        }
                        if (level < 2 && current.hasChildren()) {
                            collectNode(current, level + 1)
                        }
                        current = current.nextSibling
                    }
                }

                collectNode(rootOutline, 0)
                entries
            } catch (e: Exception) {
                Log.w(TAG, "Failed to extract PDF Table of Contents", e)
                emptyList()
            }
        }
    }

    fun close() {
        if (!closed.compareAndSet(false, true)) return
        prefetchJob?.cancel()
        prefetchScope.cancel()
        bitmapCache.evictAll()
        textLayoutCache.evictAll()
        plainPageTextCache.evictAll()
        // Close native handles safely on shared cleanup scope after any in-flight lock completes
        closeScope.launch {
            renderMutex.withLock {
                try { renderer?.close() } catch (e: Exception) { Log.w(TAG, "PdfRenderer close failed during session close: ${e.message}", e) }
                try { pfd?.close() } catch (e: Exception) { Log.w(TAG, "ParcelFileDescriptor close failed during session close: ${e.message}", e) }
                renderer = null
                pfd = null
            }
            textMutex.withLock {
                try { pdDocument?.close() } catch (e: Exception) { Log.w(TAG, "PDDocument close failed during session close: ${e.message}", e) }
                pdDocument = null
            }
        }
    }

    private class RawWordBuilder {
        val chars = StringBuilder()
        var left = 1f
        var top = 1f
        var right = 0f
        var bottom = 0f

        fun append(ch: String, l: Float, t: Float, r: Float, b: Float) {
            chars.append(ch)
            if (l < left) left = l
            if (t < top) top = t
            if (r > right) right = r
            if (b > bottom) bottom = b
        }
    }

    internal data class RawWordToken(
        val text: String,
        val left: Float,
        val top: Float,
        val right: Float,
        val bottom: Float
    )

    companion object {
        private val pdfBoxInitialized = AtomicBoolean(false)
        private val closeScope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
        internal val WHITESPACE_REGEX = Regex("\\s+")
        private val LEADING_DROP_CAP_TEXT_REGEX = Regex("(?m)^([B-HJ-Z])\\s+([a-z]{2,}\\b)")

        /**
         * Joins decorative chapter-opening Drop-Cap initials split by kerning/baseline offsets
         * (e.g. `"M ariam"` -> `"Mariam"`), while never touching valid words `"A"` or `"I"`.
         */
        internal fun normalizeLeadingDropCapText(text: String): String {
            if (text.length < 4) return text
            return LEADING_DROP_CAP_TEXT_REGEX.replace(text, "$1$2")
        }

        /**
         * Merges Drop-Cap initial glyph tokens (`"M"` + `"ariam"` -> `"Mariam"`, or tall 2-line `"A"` + `"fter"` -> `"After"`)
         * before word indices and sentence maps are constructed, without merging normal `"A book"` or `"I remember"`.
         */
        internal fun mergeDropCapTokens(tokens: List<RawWordToken>): List<RawWordToken> {
            if (tokens.size < 2) return tokens
            val merged = ArrayList<RawWordToken>(tokens.size)
            var i = 0
            while (i < tokens.size) {
                val cur = tokens[i]
                if (i + 1 < tokens.size && cur.text.length == 1 && cur.text[0] in 'A'..'Z') {
                    val next = tokens[i + 1]
                    val nextFirst = next.text.firstOrNull()
                    if (nextFirst != null && nextFirst in 'a'..'z' && next.text.length >= 2) {
                        val gapX = next.left - cur.right
                        val curH = (cur.bottom - cur.top).coerceAtLeast(0.004f)
                        val nextH = (next.bottom - next.top).coerceAtLeast(0.004f)
                        val verticallyAligned = min(cur.bottom, next.bottom) >= max(cur.top, next.top) - 0.015f ||
                            abs(cur.top - next.top) <= 0.055f
                        val horizontallyAdjacent = gapX in -0.025f..0.045f
                        val ch = cur.text[0]
                        val isTallDropCapVowel = (ch == 'A' || ch == 'I') && (curH >= nextH * 1.38f)
                        val isConsonantOrNonWordInitial = ch != 'A' && ch != 'I'
                        if (verticallyAligned && horizontallyAdjacent && (isConsonantOrNonWordInitial || isTallDropCapVowel)) {
                            merged.add(
                                RawWordToken(
                                    text = cur.text + next.text,
                                    left = min(cur.left, next.left),
                                    top = min(cur.top, next.top),
                                    right = max(cur.right, next.right),
                                    bottom = max(cur.bottom, next.bottom)
                                )
                            )
                            i += 2
                            continue
                        }
                    }
                }
                merged.add(cur)
                i += 1
            }
            return merged
        }

        private fun ensurePdfBoxInit(context: Context) {
            if (pdfBoxInitialized.compareAndSet(false, true)) {
                PDFBoxResourceLoader.init(context.applicationContext)
            }
        }

        internal fun extractPageTextLayoutFromDocument(doc: PDDocument, pageIndex: Int): PdfPageTextLayout {
            if (pageIndex !in 0 until doc.numberOfPages) {
                return PdfPageTextLayout(pageIndex, emptyList(), emptyMap())
            }

            val pdPage = doc.getPage(pageIndex)
            val mediaBox = pdPage.mediaBox
            val cropBox = pdPage.cropBox ?: mediaBox
            val cropWidth = cropBox.width.coerceAtLeast(1f)
            val cropHeight = cropBox.height.coerceAtLeast(1f)
            val offsetX = cropBox.lowerLeftX - mediaBox.lowerLeftX
            val offsetY = mediaBox.upperRightY - cropBox.upperRightY

            val rawWords = mutableListOf<RawWordBuilder>()

            val stripper = object : PDFTextStripper() {
                init {
                    sortByPosition = true
                    startPage = pageIndex + 1
                    endPage = pageIndex + 1
                }

                override fun writeString(text: String?, textPositions: MutableList<TextPosition>?) {
                    if (textPositions.isNullOrEmpty()) return
                    var current = RawWordBuilder()
                    var prevTp: TextPosition? = null

                    fun flushCurrent() {
                        if (current.chars.isNotEmpty()) {
                            rawWords.add(current)
                            current = RawWordBuilder()
                        }
                    }

                    for (tp in textPositions) {
                        val ch = tp.unicode
                        if (ch.isNullOrEmpty() || ch.all { it.isWhitespace() }) {
                            flushCurrent()
                            prevTp = null
                            continue
                        }

                        val previous = prevTp
                        if (previous != null && current.chars.isNotEmpty()) {
                            val prevRight = previous.xDirAdj + previous.widthDirAdj
                            val gapX = tp.xDirAdj - prevRight
                            val avgSpace = (previous.widthOfSpace.takeIf { it > 0f }
                                ?: (previous.fontSizeInPt * 0.28f)).coerceAtLeast(2f)
                            val jumpY = abs(tp.yDirAdj - previous.yDirAdj)
                            val lineTol = max(previous.heightDir, tp.heightDir).coerceAtLeast(6f) * 0.7f
                            if (gapX > avgSpace * 0.55f || jumpY > lineTol) {
                                flushCurrent()
                            }
                        }

                        val charLeft = ((tp.xDirAdj - offsetX) / cropWidth).coerceIn(0f, 1f)
                        val charRight = ((tp.xDirAdj + tp.widthDirAdj - offsetX) / cropWidth).coerceIn(0f, 1f)
                        val glyphH = tp.heightDir.coerceAtLeast(tp.fontSizeInPt * 0.7f).coerceAtLeast(6f)
                        val charTop = ((tp.yDirAdj - glyphH * 1.15f - offsetY) / cropHeight).coerceIn(0f, 1f)
                        val charBottom = ((tp.yDirAdj + glyphH * 0.28f - offsetY) / cropHeight).coerceIn(0f, 1f)

                        current.append(ch, charLeft, charTop, charRight, charBottom)
                        prevTp = tp
                    }
                    flushCurrent()
                }
            }

            stripper.getText(doc)

            val mergedTokens = mergeDropCapTokens(
                rawWords.mapNotNull { rw ->
                    val txt = rw.chars.toString().trim()
                    if (txt.isEmpty()) null else RawWordToken(txt, rw.left, rw.top, rw.right, rw.bottom)
                }
            )

            val builtWords = ArrayList<PdfWordBox>(mergedTokens.size)
            val sentenceBuckets = LinkedHashMap<Int, StringBuilder>()
            var sentenceIdx = 0
            var prevBottom = -1f
            var prevHeight = 0.015f

            mergedTokens.forEach { rw ->
                val raw = rw.text
                if (raw.isEmpty()) return@forEach

                if (prevBottom > 0f && (rw.top - prevBottom) > max(prevHeight * 2.1f, 0.025f)) {
                    if (sentenceBuckets[sentenceIdx]?.isNotEmpty() == true) {
                        sentenceIdx++
                    }
                }

                val clean = raw.trim { ch ->
                    !ch.isLetterOrDigit() && ch != '\'' && ch != '-' && ch != '\u2019'
                }.ifBlank { raw }

                val wordBox = PdfWordBox(
                    index = builtWords.size,
                    rawText = raw,
                    cleanWord = clean,
                    left = rw.left,
                    top = rw.top,
                    right = rw.right,
                    bottom = rw.bottom,
                    sentenceIndex = sentenceIdx
                )
                builtWords.add(wordBox)

                val sb = sentenceBuckets.getOrPut(sentenceIdx) { StringBuilder() }
                if (sb.isNotEmpty()) sb.append(' ')
                sb.append(raw)

                prevBottom = rw.bottom
                prevHeight = (rw.bottom - rw.top).coerceIn(0.008f, 0.05f)

                if (endsSentence(raw)) {
                    sentenceIdx++
                }
            }

            val sentenceMap = sentenceBuckets.mapValues { (_, sb) -> sb.toString().trim() }
            return PdfPageTextLayout(
                pageIndex = pageIndex,
                words = builtWords,
                sentences = sentenceMap
            )
        }

        private fun endsSentence(token: String): Boolean {
            val trimmed = token.trimEnd('"', '\'', '”', '’', ')', ']', '}')
            if (trimmed.isEmpty()) return false
            val last = trimmed.last()
            if (last == '!' || last == '?' || last == '।') return true
            if (last == '.') {
                val lower = trimmed.lowercase()
                // Common abbreviations that don't end sentences
                if (lower in setOf("mr.", "mrs.", "ms.", "dr.", "st.", "prof.", "jr.", "sr.", "vs.", "etc.", "e.g.", "i.e.")) {
                    return false
                }
                return true
            }
            return false
        }

        fun buildSearchMatchForText(
            pageIndex: Int,
            pageText: String,
            query: String
        ): PdfSearchMatch? {
            val needle = query.trim()
            if (needle.isEmpty() || pageText.isBlank()) return null

            val normalizedText = pageText.replace(WHITESPACE_REGEX, " ").trim()
            val firstIdx = normalizedText.indexOf(needle, ignoreCase = true)
            if (firstIdx < 0) return null

            var count = 0
            var cursor = firstIdx
            while (cursor >= 0) {
                count++
                cursor = normalizedText.indexOf(needle, startIndex = cursor + needle.length, ignoreCase = true)
            }

            val snippetStart = (firstIdx - 52).coerceAtLeast(0)
            val snippetEnd = (firstIdx + needle.length + 78).coerceAtMost(normalizedText.length)
            val prefix = if (snippetStart > 0) "…" else ""
            val suffix = if (snippetEnd < normalizedText.length) "…" else ""
            val snippet = "$prefix${normalizedText.substring(snippetStart, snippetEnd).trim()}$suffix"

            return PdfSearchMatch(
                pageIndex = pageIndex,
                matchCount = count,
                snippet = snippet
            )
        }
    }
}
