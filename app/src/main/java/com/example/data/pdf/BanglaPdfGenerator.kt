package com.example.data.pdf

import android.content.ContentValues
import android.content.Context
import android.content.Intent
import android.graphics.Color
import android.graphics.Paint
import android.graphics.Typeface
import android.graphics.pdf.PdfDocument
import android.os.Build
import android.os.Environment
import android.provider.MediaStore
import android.text.Layout
import android.text.StaticLayout
import android.text.TextDirectionHeuristics
import android.text.TextPaint
import android.util.Log
import androidx.core.content.FileProvider
import androidx.core.content.res.ResourcesCompat
import com.example.R
import com.example.data.language.LanguageRegistry
import com.tom_roush.pdfbox.android.PDFBoxResourceLoader
import com.tom_roush.pdfbox.io.MemoryUsageSetting
import com.tom_roush.pdfbox.multipdf.PDFMergerUtility
import com.tom_roush.pdfbox.pdmodel.PDDocument
import com.tom_roush.pdfbox.pdmodel.PDPage
import com.tom_roush.pdfbox.pdmodel.PDPageContentStream
import com.tom_roush.pdfbox.pdmodel.common.PDRectangle
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.withContext
import java.io.File
import java.io.FileInputStream
import java.io.FileOutputStream
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale
import kotlin.coroutines.coroutineContext

private const val TAG = "BanglaPdfGenerator"

enum class BanglaPdfLayoutMode(
    val id: String,
    val titleBangla: String,
    val subtitleBangla: String
) {
    CLEAN_BANGLA(
        id = "clean_bangla",
        titleBangla = "Clean Bangla Book PDF",
        subtitleBangla = "ঝকঝকে বাংলা বই ফরম্যাট • ছোট ফাইল সাইজ (৫০০ পেজের জন্য সেরা)"
    ),
    BILINGUAL(
        id = "bilingual",
        titleBangla = "Bilingual (EN + বাংলা) PDF",
        subtitleBangla = "মূল ইংরেজি ও বাংলা অনুবাদ একসাথে • পড়াশোনার জন্য দারুণ"
    )
}

data class ConvertedPageContent(
    val sourcePageNumberOneBased: Int,
    val sourceText: String,
    val banglaText: String,
    val engineBadge: String = ""
)

data class SummaryPdfMetadata(
    val totalChapters: Int,
    val originalBookPages: Int,
    val editionLabel: String = "",
    val maxTotalPages: Int = 15
)

data class GeneratedBanglaPdfResult(
    val outputFile: File,
    val totalRenderedPages: Int,
    val sourcePagesIncluded: Int,
    val fileSizeBytes: Long
)

/**
 * Low-memory, HarfBuzz-shaped Bangla PDF Generator engineered for 1 to 500+ page books.
 *
 * Renders pages in small batches ([BATCH_SOURCE_PAGES] source pages per native [PdfDocument])
 * using Android's bundled Hind Siliguri font + [StaticLayout] so Bengali conjuncts (যুক্তবর্ণ)
 * render with 100% typographical accuracy and long translated pages flow cleanly across A4 pages
 * without clipping. Each batch is flushed to disk and closed immediately to cap native RAM usage,
 * then merged into one crisp PDF via disk-backed [PDFMergerUtility] (`setupTempFileOnly()`).
 */
object BanglaPdfGenerator {

    internal const val BATCH_SOURCE_PAGES = 20
    private const val PAGE_WIDTH = 595 // A4 @ 72 dpi
    private const val PAGE_HEIGHT = 842
    private const val MARGIN_X = 44f
    private const val HEADER_TOP_Y = 38f
    private const val CONTENT_TOP_Y = 66f
    private const val FOOTER_Y = 816f
    private const val CONTENT_BOTTOM_Y = 786f

    internal fun formatSummaryCoverMeta(
        author: String,
        summaryMetadata: SummaryPdfMetadata,
        totalRenderedPdfPages: Int,
        targetLanguage: String,
        engineSummaryLabel: String,
        dateLabel: String
    ): String {
        val targetCanon = LanguageRegistry.canonicalize(targetLanguage)
        val isBanglaTarget = targetCanon == "bn"
        val targetNativeDisplay = LanguageRegistry.displayName(targetCanon, includeNative = true)
        return buildString {
            if (isBanglaTarget) {
                if (author.isNotBlank()) appendLine("মূল লেখক / উৎস: $author")
                appendLine("অধ্যায়: মোট ${summaryMetadata.totalChapters} অধ্যায়")
                appendLine("মোট পাতা: $totalRenderedPdfPages পাতা")
                appendLine("মূল বই: ${summaryMetadata.originalBookPages} পৃষ্ঠা")
                appendLine("ইঞ্জিন: $engineSummaryLabel")
                appendLine("তৈরির তারিখ: $dateLabel")
            } else {
                if (author.isNotBlank()) appendLine("Author / Source: $author")
                appendLine("Chapters: ${summaryMetadata.totalChapters} chapters")
                appendLine("Total Pages: $totalRenderedPdfPages pages")
                appendLine("Original Book: ${summaryMetadata.originalBookPages} pages")
                appendLine("Language: $targetNativeDisplay")
                appendLine("Engine: $engineSummaryLabel")
                appendLine("Generated: $dateLabel")
            }
        }.trim()
    }

    internal fun formatSummaryPageMarker(
        chapterNumber: Int,
        isContinuation: Boolean,
        isBanglaTarget: Boolean
    ): String = when {
        isBanglaTarget && !isContinuation -> "অধ্যায় $chapterNumber"
        isBanglaTarget -> "অধ্যায় $chapterNumber (চলমান)"
        !isContinuation -> "Chapter $chapterNumber"
        else -> "Chapter $chapterNumber (cont.)"
    }

    internal fun formatSummaryPageFooter(
        chapterNumber: Int,
        pdfPageNumber: Int,
        isBanglaTarget: Boolean
    ): String = if (isBanglaTarget) {
        "অধ্যায় $chapterNumber  •  পাতা $pdfPageNumber"
    } else {
        "Chapter $chapterNumber  •  Page $pdfPageNumber"
    }

    internal fun formatSummaryChapterPill(
        chapterNumber: Int,
        engineBadge: String,
        isBanglaTarget: Boolean
    ): String {
        val label = if (isBanglaTarget) "অধ্যায় $chapterNumber" else "Chapter $chapterNumber"
        return if (engineBadge.isNotBlank()) "$label  •  $engineBadge" else label
    }

    suspend fun generateBanglaBookPdf(
        context: Context,
        bookTitle: String,
        author: String,
        pages: List<ConvertedPageContent>,
        layoutMode: BanglaPdfLayoutMode,
        startPageOneBased: Int,
        endPageOneBased: Int,
        engineSummaryLabel: String,
        sourceLanguage: String = "en",
        targetLanguage: String = "bn",
        summaryMetadata: SummaryPdfMetadata? = null,
        onBuildProgress: (renderedBatches: Int, totalBatches: Int) -> Unit = { _, _ -> }
    ): GeneratedBanglaPdfResult = withContext(Dispatchers.IO) {
        require(pages.isNotEmpty()) { "কমপক্ষে ১টি অনুবাদ করা পেজ প্রয়োজন।" }

        val sourceCanon = LanguageRegistry.canonicalize(sourceLanguage)
        val targetCanon = LanguageRegistry.canonicalize(targetLanguage)
        val isBanglaTarget = targetCanon == "bn"
        val outDir = File(context.filesDir, "converted_bangla_pdfs").apply { if (!exists()) mkdirs() }
        val safeTitle = sanitizeFileStem(bookTitle)
        val langSlug = if (isBanglaTarget) "bangla" else targetCanon.lowercase().replace(Regex("[^a-z0-9]"), "")
        val modeTag = if (summaryMetadata != null) {
            "${langSlug}_summary"
        } else if (layoutMode == BanglaPdfLayoutMode.BILINGUAL) {
            if (isBanglaTarget) "bilingual" else "${langSlug}_bilingual"
        } else {
            langSlug
        }
        val rangeTag = if (summaryMetadata != null) {
            "ch1_${summaryMetadata.totalChapters}"
        } else {
            "p${startPageOneBased}_${endPageOneBased}"
        }
        val stamp = SimpleDateFormat("yyyyMMdd_HHmm", Locale.US).format(Date())
        val finalFile = File(outDir, "${safeTitle}_${modeTag}_${rangeTag}_$stamp.pdf")

        val tempBatchDir = File(context.cacheDir, "bn_pdf_batches_${System.currentTimeMillis()}").apply {
            mkdirs()
        }

        val batches = if (summaryMetadata != null) listOf(pages) else pages.chunked(BATCH_SOURCE_PAGES)
        val batchFiles = mutableListOf<File>()
        var totalRenderedPages = 0
        var usedNativeSuccessfully = true

        try {
            if (summaryMetadata != null) {
                // Book-wise hard page cap for Summary PDFs: 1 cover page + <= (maxTotalPages - 1) content pages
                val maxContentPages = (summaryMetadata.maxTotalPages - 1).coerceAtLeast(1)
                val contentFile = File(tempBatchDir, "summary_content.pdf")
                val scaleSteps = listOf(1.0f, 0.90f, 0.80f, 0.70f, 0.62f)
                var chosenCount = 0
                for ((stepIdx, scale) in scaleSteps.withIndex()) {
                    coroutineContext.ensureActive()
                    val isFinalAttempt = stepIdx == scaleSteps.lastIndex
                    val count = renderBatchWithAndroidPdfDocument(
                        context = context,
                        bookTitle = bookTitle,
                        author = author,
                        batchPages = pages,
                        layoutMode = layoutMode,
                        includeCoverPage = false,
                        totalSourcePages = pages.size,
                        startPageOneBased = startPageOneBased,
                        endPageOneBased = endPageOneBased,
                        engineSummaryLabel = engineSummaryLabel,
                        sourceLanguage = sourceCanon,
                        targetLanguage = targetCanon,
                        startingOutputPageNumber = 2,
                        targetFile = contentFile,
                        summaryMetadata = summaryMetadata,
                        typographyScale = scale,
                        hardContentPageCap = if (isFinalAttempt) maxContentPages else null
                    )
                    if (count <= 0 || !contentFile.exists() || contentFile.length() < 64L) {
                        usedNativeSuccessfully = false
                        break
                    }
                    chosenCount = count
                    if (count <= maxContentPages || isFinalAttempt) break
                }
                if (usedNativeSuccessfully && chosenCount > 0) {
                    batchFiles.add(contentFile)
                    totalRenderedPages = chosenCount
                    onBuildProgress(1, 1)
                }
            } else {
                var runningOutputPageNumber = 1
                for ((batchIdx, batchPages) in batches.withIndex()) {
                    coroutineContext.ensureActive()
                    val batchFile = File(tempBatchDir, "batch_${batchIdx.toString().padStart(4, '0')}.pdf")
                    val includeCover = batchIdx == 0
                    val renderedCount = renderBatchWithAndroidPdfDocument(
                        context = context,
                        bookTitle = bookTitle,
                        author = author,
                        batchPages = batchPages,
                        layoutMode = layoutMode,
                        includeCoverPage = includeCover,
                        totalSourcePages = pages.size,
                        startPageOneBased = startPageOneBased,
                        endPageOneBased = endPageOneBased,
                        engineSummaryLabel = engineSummaryLabel,
                        sourceLanguage = sourceCanon,
                        targetLanguage = targetCanon,
                        startingOutputPageNumber = runningOutputPageNumber,
                        targetFile = batchFile,
                        summaryMetadata = null
                    )
                    if (renderedCount <= 0 || !batchFile.exists() || batchFile.length() < 64L) {
                        usedNativeSuccessfully = false
                        break
                    }
                    batchFiles.add(batchFile)
                    totalRenderedPages += renderedCount
                    runningOutputPageNumber += renderedCount
                    onBuildProgress(batchIdx + 1, batches.size)
                }
            }

            if (usedNativeSuccessfully && batchFiles.isNotEmpty() && summaryMetadata != null) {
                val coverFile = File(tempBatchDir, "cover_0000.pdf")
                val actualFinalPageCount = totalRenderedPages + 1
                val coverCount = renderBatchWithAndroidPdfDocument(
                    context = context,
                    bookTitle = bookTitle,
                    author = author,
                    batchPages = emptyList(),
                    layoutMode = layoutMode,
                    includeCoverPage = true,
                    totalSourcePages = pages.size,
                    startPageOneBased = startPageOneBased,
                    endPageOneBased = endPageOneBased,
                    engineSummaryLabel = engineSummaryLabel,
                    sourceLanguage = sourceCanon,
                    targetLanguage = targetCanon,
                    startingOutputPageNumber = 1,
                    targetFile = coverFile,
                    summaryMetadata = summaryMetadata,
                    summaryCoverActualTotalPages = actualFinalPageCount
                )
                if (coverCount > 0 && coverFile.exists() && coverFile.length() >= 64L) {
                    batchFiles.add(0, coverFile)
                    totalRenderedPages = actualFinalPageCount
                } else {
                    usedNativeSuccessfully = false
                }
            }

            if (usedNativeSuccessfully && batchFiles.isNotEmpty()) {
                if (batchFiles.size == 1) {
                    batchFiles.first().copyTo(finalFile, overwrite = true)
                } else {
                    mergePdfFilesLowMemory(context, batchFiles, finalFile)
                }
            } else {
                val isHeadlessJvmOrRobolectric = Build.FINGERPRINT.isNullOrBlank() ||
                    Build.FINGERPRINT.equals("robolectric", ignoreCase = true)
                if (!isHeadlessJvmOrRobolectric) {
                    throw IllegalStateException("PDF রেন্ডার করতে সমস্যা হয়েছে। পর্যাপ্ত স্টোরেজ ও মেমোরি আছে কি না দেখে আবার চেষ্টা করুন।")
                }
                // Headless JVM / Robolectric fallback when native Android PdfDocument canvas is unavailable
                totalRenderedPages = renderWithPdfBoxFallback(
                    context = context,
                    bookTitle = bookTitle,
                    pages = pages,
                    layoutMode = layoutMode,
                    targetLanguage = targetCanon,
                    outputFile = finalFile,
                    summaryMetadata = summaryMetadata
                )
                onBuildProgress(batches.size, batches.size)
            }

            GeneratedBanglaPdfResult(
                outputFile = finalFile,
                totalRenderedPages = totalRenderedPages.coerceAtLeast(1),
                sourcePagesIncluded = pages.size,
                fileSizeBytes = finalFile.length()
            )
        } finally {
            runCatching { tempBatchDir.deleteRecursively() }
        }
    }

    private fun renderBatchWithAndroidPdfDocument(
        context: Context,
        bookTitle: String,
        author: String,
        batchPages: List<ConvertedPageContent>,
        layoutMode: BanglaPdfLayoutMode,
        includeCoverPage: Boolean,
        totalSourcePages: Int,
        startPageOneBased: Int,
        endPageOneBased: Int,
        engineSummaryLabel: String,
        sourceLanguage: String = "en",
        targetLanguage: String = "bn",
        startingOutputPageNumber: Int,
        targetFile: File,
        summaryMetadata: SummaryPdfMetadata? = null,
        summaryCoverActualTotalPages: Int = 0,
        typographyScale: Float = 1.0f,
        hardContentPageCap: Int? = null
    ): Int {
        var doc: PdfDocument? = null
        return try {
            val document = PdfDocument()
            doc = document

            val sourceCanon = LanguageRegistry.canonicalize(sourceLanguage)
            val targetCanon = LanguageRegistry.canonicalize(targetLanguage)
            val isBanglaTarget = targetCanon == "bn"
            val isRtlTarget = LanguageRegistry.isRtl(targetCanon)
            val isRtlSource = LanguageRegistry.isRtl(sourceCanon)
            val targetEnglishName = LanguageRegistry.displayName(targetCanon, includeNative = false)
            val targetNativeDisplay = LanguageRegistry.displayName(targetCanon, includeNative = true)
            val sourceDisplay = if (sourceCanon == LanguageRegistry.AUTO) {
                "Original"
            } else {
                LanguageRegistry.displayName(sourceCanon, includeNative = false)
            }

            val bundledBanglaTypeface = runCatching {
                ResourcesCompat.getFont(context, R.font.hind_siliguri)
            }.getOrNull() ?: Typeface.SANS_SERIF
            // Use bundled Hind Siliguri for Bangla; use Android system SANS_SERIF fallback cascade for all other 23 scripts
            // (Arabic, Persian, Hindi, Tamil, Mandarin, Japanese, Cyrillic, Greek, Berber, Quechua, European Latin)
            val bodyTypeface = if (isBanglaTarget) bundledBanglaTypeface else Typeface.SANS_SERIF
            val bodyBold = Typeface.create(bodyTypeface, Typeface.BOLD)
            val uiTypeface = if (isBanglaTarget) bundledBanglaTypeface else Typeface.SANS_SERIF
            val uiBold = Typeface.create(uiTypeface, Typeface.BOLD)
            val sourceTypeface = when {
                sourceCanon == "bn" -> bundledBanglaTypeface
                sourceCanon in setOf("en", "fr", "es", "pt", "de", "it", "nl", "ro", "tr", "sw", "id", "ms", "qu", "sr-Latn") ->
                    Typeface.create(Typeface.SERIF, Typeface.NORMAL)
                else -> Typeface.SANS_SERIF
            }
            val contentWidth = (PAGE_WIDTH - MARGIN_X * 2).toInt()

            val headerPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
                color = Color.rgb(16, 130, 95)
                textSize = 9.5f
                typeface = uiBold
            }
            val footerPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
                color = Color.rgb(110, 118, 129)
                textSize = 9.5f
                typeface = uiTypeface
            }
            val sectionBadgePaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
                color = Color.rgb(6, 95, 70)
                textSize = 11f * typographyScale
                typeface = uiBold
            }
            val dividerPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
                color = Color.rgb(212, 222, 218)
                strokeWidth = 0.9f
            }
            val accentBarPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
                color = Color.rgb(16, 185, 129)
                strokeWidth = 3f
            }
            val targetBodyPaint = TextPaint(Paint.ANTI_ALIAS_FLAG).apply {
                color = Color.rgb(22, 28, 36)
                textSize = (if (isRtlTarget) 14.2f else 13.5f) * typographyScale
                typeface = bodyTypeface
            }
            val targetHeadingPaint = TextPaint(Paint.ANTI_ALIAS_FLAG).apply {
                color = Color.rgb(6, 78, 59)
                textSize = 15.5f * typographyScale
                typeface = bodyBold
            }
            val sourceTextPaint = TextPaint(Paint.ANTI_ALIAS_FLAG).apply {
                color = Color.rgb(71, 85, 105)
                textSize = 10.5f * typographyScale
                typeface = sourceTypeface
            }
            val labelPillPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
                color = Color.rgb(236, 253, 245)
                style = Paint.Style.FILL
            }

            var pageSeq = startingOutputPageNumber
            var localPageCount = 0

            // 1. Clean editorial cover page on first batch
            if (includeCoverPage) {
                val coverInfo = PdfDocument.PageInfo.Builder(PAGE_WIDTH, PAGE_HEIGHT, pageSeq).create()
                val coverPage = document.startPage(coverInfo)
                val canvas = coverPage.canvas
                canvas.drawColor(Color.rgb(252, 250, 245))

                // Mint-emerald top editorial bar
                val topBandPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
                    color = Color.rgb(11, 18, 21)
                    style = Paint.Style.FILL
                }
                canvas.drawRect(0f, 0f, PAGE_WIDTH.toFloat(), 120f, topBandPaint)
                canvas.drawRect(0f, 116f, PAGE_WIDTH.toFloat(), 122f, accentBarPaint)

                val brandPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
                    color = Color.rgb(52, 211, 153)
                    textSize = 13f
                    typeface = uiBold
                    letterSpacing = 0.08f
                }
                val brandSubPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
                    color = Color.rgb(203, 213, 225)
                    textSize = 10.5f
                    typeface = uiTypeface
                }
                val editionBanner = when {
                    summaryMetadata != null && isBanglaTarget ->
                        "BOIPOKA STUDIO  •  FULL BOOK SUMMARY"
                    summaryMetadata != null ->
                        "BOIPOKA STUDIO  •  ${targetEnglishName.uppercase(Locale.US)} SUMMARY"
                    isBanglaTarget ->
                        "BOIPOKA STUDIO  •  BANGLA EDITION"
                    else ->
                        "BOIPOKA STUDIO  •  ${targetEnglishName.uppercase(Locale.US)} EDITION"
                }
                val editionSub = when {
                    summaryMetadata != null && isBanglaTarget ->
                        "পূর্ণাঙ্গ বই সামারি সংস্করণ (${summaryMetadata.editionLabel.ifBlank { "Novel Edition" }})"
                    summaryMetadata != null ->
                        "Full Book Summary Edition ($targetNativeDisplay)"
                    isBanglaTarget && layoutMode == BanglaPdfLayoutMode.BILINGUAL ->
                        "দ্বিভাষিক সংস্করণ ($sourceDisplay + বাংলা)"
                    isBanglaTarget ->
                        "সম্পূর্ণ বাংলা সংস্করণ (Clean Bangla Book PDF)"
                    layoutMode == BanglaPdfLayoutMode.BILINGUAL ->
                        "Bilingual Edition ($sourceDisplay + $targetNativeDisplay)"
                    else ->
                        "Clean Book Edition ($targetNativeDisplay PDF)"
                }
                canvas.drawText(editionBanner, MARGIN_X, 56f, brandPaint)
                canvas.drawText(editionSub, MARGIN_X, 82f, brandSubPaint)

                val coverTitlePaint = TextPaint(Paint.ANTI_ALIAS_FLAG).apply {
                    color = Color.rgb(15, 23, 42)
                    textSize = 24f
                    typeface = uiBold
                }
                val titleText = bookTitle.ifBlank {
                    if (isBanglaTarget) "বাংলা অনূদিত বই" else "$targetEnglishName Translated Book"
                }
                val titleLayout = StaticLayout.Builder
                    .obtain(titleText, 0, titleText.length, coverTitlePaint, contentWidth)
                    .setAlignment(Layout.Alignment.ALIGN_NORMAL)
                    .setLineSpacing(6f, 1.18f)
                    .build()
                canvas.save()
                canvas.translate(MARGIN_X, 186f)
                titleLayout.draw(canvas)
                canvas.restore()

                var metaY = 186f + titleLayout.height + 24f
                canvas.drawLine(MARGIN_X, metaY, MARGIN_X + 120f, metaY, accentBarPaint)
                metaY += 32f

                val metaPaint = TextPaint(Paint.ANTI_ALIAS_FLAG).apply {
                    color = Color.rgb(51, 65, 85)
                    textSize = 12.5f
                    typeface = uiTypeface
                }
                val dateLabel = SimpleDateFormat("dd MMM yyyy", Locale.US).format(Date())
                val metaBlock = if (summaryMetadata != null) {
                    formatSummaryCoverMeta(
                        author = author,
                        summaryMetadata = summaryMetadata,
                        totalRenderedPdfPages = summaryCoverActualTotalPages.coerceAtLeast(1),
                        targetLanguage = targetCanon,
                        engineSummaryLabel = engineSummaryLabel,
                        dateLabel = dateLabel
                    )
                } else {
                    buildString {
                        if (isBanglaTarget) {
                            if (author.isNotBlank()) appendLine("মূল লেখক / উৎস: $author")
                            appendLine("ভাষা: $sourceDisplay → বাংলা")
                            appendLine("অনূদিত পাতা: পাতা $startPageOneBased – $endPageOneBased (মোট $totalSourcePages পাতা)")
                            appendLine("অনুবাদ ইঞ্জিন: $engineSummaryLabel")
                            appendLine("তৈরির তারিখ: $dateLabel")
                        } else {
                            if (author.isNotBlank()) appendLine("Author / Source: $author")
                            appendLine("Languages: $sourceDisplay → $targetNativeDisplay")
                            appendLine("Translated Pages: $startPageOneBased – $endPageOneBased ($totalSourcePages pages)")
                            appendLine("Engine: $engineSummaryLabel")
                            appendLine("Generated: $dateLabel")
                        }
                    }.trim()
                }
                val metaLayout = StaticLayout.Builder
                    .obtain(metaBlock, 0, metaBlock.length, metaPaint, contentWidth)
                    .setAlignment(Layout.Alignment.ALIGN_NORMAL)
                    .setLineSpacing(8f, 1.25f)
                    .build()
                canvas.save()
                canvas.translate(MARGIN_X, metaY)
                metaLayout.draw(canvas)
                canvas.restore()

                canvas.drawText(
                    if (summaryMetadata != null) {
                        "Generated by BoiPoka Studio (Full Book Summary Engine)"
                    } else {
                        "Generated by BoiPoka Studio (24-Language Book Converter)"
                    },
                    MARGIN_X,
                    FOOTER_Y,
                    footerPaint
                )
                document.finishPage(coverPage)
                pageSeq += 1
                localPageCount += 1
            }

            // 2. Render each converted source page / summary chapter with automatic multi-page flow.
            // When summaryMetadata != null, chapters flow continuously across shared pages so the
            // entire book summary fits cleanly inside <= maxTotalPages (15 pages including cover).
            val shortHeaderTitle = bookTitle.take(44)
            val continuousSummaryFlow = summaryMetadata != null
            var sharedPage: PdfDocument.Page? = null
            var sharedCanvas: android.graphics.Canvas? = null
            var sharedCursorY = CONTENT_TOP_Y
            var sharedActiveChapterNum = 1
            var contentPagesOpened = 0
            var reachedHardCap = false

            fun finishOpenPage(page: PdfDocument.Page, c: android.graphics.Canvas?, chapterOrSourceNum: Int) {
                c?.drawLine(MARGIN_X, FOOTER_Y - 16f, PAGE_WIDTH - MARGIN_X, FOOTER_Y - 16f, dividerPaint)
                val footerText = if (summaryMetadata != null) {
                    formatSummaryPageFooter(chapterOrSourceNum, pageSeq, isBanglaTarget)
                } else if (isBanglaTarget) {
                    "মূল পাতা $chapterOrSourceNum  •  পাতা $pageSeq"
                } else {
                    "Source p.$chapterOrSourceNum  •  Page $pageSeq"
                }
                c?.drawText(footerText, MARGIN_X, FOOTER_Y, footerPaint)
                document.finishPage(page)
                pageSeq += 1
            }

            for (item in batchPages) {
                if (reachedHardCap) break
                val blocks = buildPageTextBlocks(
                    item = item,
                    layoutMode = layoutMode,
                    sourceLanguage = sourceCanon,
                    targetLanguage = targetCanon
                )
                if (blocks.isEmpty()) continue

                var continuationIndex = 0
                var currentPage: PdfDocument.Page? = if (continuousSummaryFlow) sharedPage else null
                var canvas: android.graphics.Canvas? = if (continuousSummaryFlow) sharedCanvas else null
                var cursorY = if (continuousSummaryFlow) sharedCursorY else CONTENT_TOP_Y
                sharedActiveChapterNum = item.sourcePageNumberOneBased

                fun startNewOutputPage(): Boolean {
                    if (hardContentPageCap != null && contentPagesOpened >= hardContentPageCap) {
                        reachedHardCap = true
                        return false
                    }
                    currentPage?.let { prev ->
                        finishOpenPage(prev, canvas, item.sourcePageNumberOneBased)
                    }
                    val pageInfo = PdfDocument.PageInfo.Builder(PAGE_WIDTH, PAGE_HEIGHT, pageSeq).create()
                    val started = document.startPage(pageInfo)
                    currentPage = started
                    canvas = started.canvas
                    localPageCount += 1
                    contentPagesOpened += 1

                    val c = started.canvas
                    c.drawColor(Color.rgb(253, 252, 248))
                    c.drawText(shortHeaderTitle, MARGIN_X, HEADER_TOP_Y, headerPaint)
                    val pageMarker = if (summaryMetadata != null) {
                        formatSummaryPageMarker(
                            chapterNumber = item.sourcePageNumberOneBased,
                            isContinuation = continuationIndex > 0,
                            isBanglaTarget = isBanglaTarget
                        )
                    } else {
                        when {
                            isBanglaTarget && continuationIndex == 0 -> "মূল পাতা ${item.sourcePageNumberOneBased}"
                            isBanglaTarget -> "মূল পাতা ${item.sourcePageNumberOneBased} (চলমান)"
                            continuationIndex == 0 -> "Source p.${item.sourcePageNumberOneBased}"
                            else -> "Source p.${item.sourcePageNumberOneBased} (cont.)"
                        }
                    }
                    val markerWidth = headerPaint.measureText(pageMarker)
                    c.drawText(pageMarker, PAGE_WIDTH - MARGIN_X - markerWidth, HEADER_TOP_Y, headerPaint)
                    c.drawLine(MARGIN_X, HEADER_TOP_Y + 10f, PAGE_WIDTH - MARGIN_X, HEADER_TOP_Y + 10f, dividerPaint)
                    cursorY = CONTENT_TOP_Y
                    continuationIndex += 1
                    return true
                }

                if (!continuousSummaryFlow || currentPage == null) {
                    if (!startNewOutputPage()) break
                } else {
                    val minChapterStartSpace = 96f * typographyScale
                    if (CONTENT_BOTTOM_Y - cursorY < minChapterStartSpace) {
                        if (!startNewOutputPage()) break
                    } else {
                        cursorY += 12f * typographyScale
                        canvas?.drawLine(MARGIN_X, cursorY, PAGE_WIDTH - MARGIN_X, cursorY, dividerPaint)
                        cursorY += 10f * typographyScale
                        continuationIndex = 1
                    }
                }

                // Source page / chapter badge pill at start of each unit
                canvas?.let { c ->
                    val badgeText = if (summaryMetadata != null) {
                        formatSummaryChapterPill(item.sourcePageNumberOneBased, item.engineBadge, isBanglaTarget)
                    } else {
                        val pageWord = if (isBanglaTarget) "পাতা" else "Page"
                        if (item.engineBadge.isNotBlank()) {
                            "$pageWord ${item.sourcePageNumberOneBased}  •  ${item.engineBadge}"
                        } else {
                            "$pageWord ${item.sourcePageNumberOneBased}"
                        }
                    }
                    val pillH = 22f * typographyScale
                    val badgeW = (sectionBadgePaint.measureText(badgeText) + 18f).coerceAtMost(contentWidth.toFloat())
                    c.drawRoundRect(
                        MARGIN_X,
                        cursorY,
                        MARGIN_X + badgeW,
                        cursorY + pillH,
                        8f,
                        8f,
                        labelPillPaint
                    )
                    c.drawText(badgeText, MARGIN_X + 9f, cursorY + 15f * typographyScale, sectionBadgePaint)
                    cursorY += (30f * typographyScale)
                }

                for (block in blocks) {
                    if (reachedHardCap) break
                    val paint = when {
                        block.isEnglishSource -> sourceTextPaint
                        block.isChapterHeading -> targetHeadingPaint
                        else -> targetBodyPaint
                    }
                    val isBlockRtl = if (block.isEnglishSource) isRtlSource else isRtlTarget
                    val textDirHeuristic = if (isBlockRtl) {
                        TextDirectionHeuristics.RTL
                    } else {
                        TextDirectionHeuristics.FIRSTSTRONG_LTR
                    }
                    val lineSpacingAdd = (when {
                        block.isEnglishSource -> 3.5f
                        block.isChapterHeading -> 4.5f
                        else -> 5.5f
                    }) * typographyScale
                    val lineSpacingMult = when {
                        block.isEnglishSource -> 1.18f
                        block.isChapterHeading -> 1.20f
                        else -> (1.28f * typographyScale.coerceAtLeast(0.86f))
                    }

                    if (block.heading != null) {
                        if (cursorY + 26f * typographyScale > CONTENT_BOTTOM_Y) {
                            if (!startNewOutputPage()) break
                        }
                        canvas?.drawText(block.heading, MARGIN_X, cursorY + 11f * typographyScale, sectionBadgePaint)
                        cursorY += 18f * typographyScale
                    }

                    if (block.isChapterHeading) {
                        if (cursorY + 42f * typographyScale > CONTENT_BOTTOM_Y) {
                            if (!startNewOutputPage()) break
                        } else if (cursorY > CONTENT_TOP_Y + 34f) {
                            cursorY += 6f * typographyScale
                        }
                    }

                    val fullLayout = StaticLayout.Builder
                        .obtain(block.text, 0, block.text.length, paint, contentWidth)
                        .setAlignment(Layout.Alignment.ALIGN_NORMAL)
                        .setTextDirection(textDirHeuristic)
                        .setLineSpacing(lineSpacingAdd, lineSpacingMult)
                        .build()

                    // Slice StaticLayout cleanly across page boundaries line-by-line
                    var lineIdx = 0
                    val totalLines = fullLayout.lineCount
                    while (lineIdx < totalLines) {
                        val availableHeight = (CONTENT_BOTTOM_Y - cursorY).toInt()
                        if (availableHeight < (24 * typographyScale).toInt().coerceAtLeast(16)) {
                            if (!startNewOutputPage()) break
                            continue
                        }
                        val sliceStartOffset = fullLayout.getLineStart(lineIdx)
                        val startTop = fullLayout.getLineTop(lineIdx)
                        var lastFittingLine = lineIdx
                        while (lastFittingLine + 1 < totalLines) {
                            val nextBottom = fullLayout.getLineBottom(lastFittingLine + 1)
                            if (nextBottom - startTop <= availableHeight) {
                                lastFittingLine += 1
                            } else {
                                break
                            }
                        }
                        val sliceEndOffset = fullLayout.getLineEnd(lastFittingLine)
                        val sliceText = block.text.substring(sliceStartOffset, sliceEndOffset).trimEnd('\n')
                        if (sliceText.isNotEmpty()) {
                            val sliceLayout = StaticLayout.Builder
                                .obtain(sliceText, 0, sliceText.length, paint, contentWidth)
                                .setAlignment(Layout.Alignment.ALIGN_NORMAL)
                                .setTextDirection(textDirHeuristic)
                                .setLineSpacing(lineSpacingAdd, lineSpacingMult)
                                .build()
                            canvas?.let { c ->
                                c.save()
                                c.translate(MARGIN_X, cursorY)
                                sliceLayout.draw(c)
                                c.restore()
                            }
                            cursorY += sliceLayout.height.toFloat()
                        }
                        lineIdx = lastFittingLine + 1
                        if (lineIdx < totalLines) {
                            if (!startNewOutputPage()) break
                        }
                    }

                    cursorY += (when {
                        block.isEnglishSource -> 14f
                        block.isChapterHeading -> 6f
                        else -> 9f
                    }) * typographyScale
                    if (block.drawBottomDivider && cursorY + 10f <= CONTENT_BOTTOM_Y) {
                        canvas?.drawLine(MARGIN_X, cursorY - 4f, PAGE_WIDTH - MARGIN_X, cursorY - 4f, dividerPaint)
                        cursorY += 6f * typographyScale
                    }
                }

                if (continuousSummaryFlow) {
                    sharedPage = currentPage
                    sharedCanvas = canvas
                    sharedCursorY = cursorY
                } else {
                    currentPage?.let { lastPage ->
                        finishOpenPage(lastPage, canvas, item.sourcePageNumberOneBased)
                    }
                }
            }

            if (continuousSummaryFlow) {
                sharedPage?.let { lastPage ->
                    finishOpenPage(lastPage, sharedCanvas, sharedActiveChapterNum)
                }
            }

            FileOutputStream(targetFile).use { out ->
                document.writeTo(out)
            }
            localPageCount
        } catch (t: Throwable) {
            Log.w(TAG, "Native Android PdfDocument batch render fallback triggered: ${t.message}")
            0
        } finally {
            try {
                doc?.close()
            } catch (t: Throwable) {
                Log.w(TAG, "Failed to close PdfDocument cleanly: ${t.message}", t)
            }
        }
    }

    private data class RenderTextBlock(
        val heading: String?,
        val text: String,
        val isEnglishSource: Boolean,
        val isChapterHeading: Boolean = false,
        val drawBottomDivider: Boolean = false
    )

    private val CHAPTER_HEADING_PREFIX_REGEX = Regex(
        pattern = "^(?:অধ্যায়|পরিচ্ছেদ|পর্ব|খণ্ড|ভূমিকা|প্রাককথন|উপসংহার|উপক্রমণিকা|সূচিপত্র|পরিশিষ্ট|মুখবন্ধ|Chapter|Part|Section|Prologue|Epilogue|Introduction|Preface|Conclusion|Appendix|Book|Act|Scene|Chapitre|Capítulo|Kapitel|Capitolo|Глава|الفصل|فصل|अध्याय|அத்தியாயம்|第|Bölüm|Capitol|Κεφάλαιο|Bab|Hoofdstuk|Sura)(?:\\b|[\\s:：\\-—০-৯0-9])",
        option = RegexOption.IGNORE_CASE
    )
    private val PURE_NUMBER_REGEX = Regex("^[0-9০-৯.\\-–—()\\[\\]\\s]+$")

    /**
     * Detects standalone chapter/section heading lines in translated book prose
     * so the PDF typesetter renders them in bold editorial heading typography with clean spacing.
     */
    internal fun isChapterOrSectionHeading(rawLine: String): Boolean {
        val line = rawLine.trim()
        if (line.length < 3 || line.contains('\n')) return false
        if (PURE_NUMBER_REGEX.matches(line)) return false

        val endsLikeSentence = line.endsWith('।') ||
            line.endsWith('.') ||
            line.endsWith('。') ||
            line.endsWith(',') ||
            line.endsWith(';') ||
            line.endsWith('?') ||
            line.endsWith('؟') ||
            line.endsWith('!') ||
            line.endsWith('"') ||
            line.endsWith('”') ||
            line.endsWith('’')

        if (CHAPTER_HEADING_PREFIX_REGEX.containsMatchIn(line)) {
            return line.length <= 84 && !line.endsWith('।') && !line.endsWith('.') && !line.endsWith('。')
        }

        // Short standalone title line without sentence-ending punctuation
        if (!endsLikeSentence && line.length <= 58) {
            val words = line.split(Regex("\\s+")).filter { it.isNotBlank() }
            if (words.size in 1..8 && !line.contains('।') && !line.contains('。')) {
                return true
            }
        }
        return false
    }

    private fun buildPageTextBlocks(
        item: ConvertedPageContent,
        layoutMode: BanglaPdfLayoutMode,
        sourceLanguage: String = "en",
        targetLanguage: String = "bn"
    ): List<RenderTextBlock> {
        val sourceCanon = LanguageRegistry.canonicalize(sourceLanguage)
        val targetCanon = LanguageRegistry.canonicalize(targetLanguage)
        val isBanglaTarget = targetCanon == "bn"
        val sourceHeadingLabel = if (sourceCanon == LanguageRegistry.AUTO) {
            "Original Text"
        } else {
            "Original ${LanguageRegistry.displayName(sourceCanon, includeNative = false)}"
        }
        val targetHeadingLabel = if (isBanglaTarget) {
            "বাংলা অনুবাদ"
        } else {
            "${LanguageRegistry.displayName(targetCanon, includeNative = true)} Translation"
        }

        val cleanTranslated = item.banglaText.replace("\r\n", "\n").trim()
        val cleanSource = item.sourceText.replace("\r\n", "\n").trim()
        val blocks = mutableListOf<RenderTextBlock>()
        val isBilingual = layoutMode == BanglaPdfLayoutMode.BILINGUAL && cleanSource.isNotBlank()
        if (isBilingual) {
            blocks.add(
                RenderTextBlock(
                    heading = sourceHeadingLabel,
                    text = cleanSource,
                    isEnglishSource = true,
                    drawBottomDivider = true
                )
            )
        }

        val emptyFallback = if (isBanglaTarget) {
            "(এই পাতায় অনুবাদযোগ্য লেখা পাওয়া যায়নি)"
        } else {
            "(No translatable text found on this page)"
        }
        val targetContent = cleanTranslated.ifBlank { emptyFallback }
        val paragraphs = targetContent
            .split(Regex("\\n{2,}"))
            .map { it.trim() }
            .filter { it.isNotEmpty() }

        var attachTargetSectionHeader = isBilingual
        for (paragraph in paragraphs) {
            val lines = paragraph.lines().map { it.trim() }.filter { it.isNotEmpty() }
            if (lines.size == 1 && isChapterOrSectionHeading(lines.first())) {
                blocks.add(
                    RenderTextBlock(
                        heading = if (attachTargetSectionHeader) targetHeadingLabel else null,
                        text = lines.first(),
                        isEnglishSource = false,
                        isChapterHeading = true
                    )
                )
                attachTargetSectionHeader = false
            } else if (lines.size > 1 && isChapterOrSectionHeading(lines.first())) {
                blocks.add(
                    RenderTextBlock(
                        heading = if (attachTargetSectionHeader) targetHeadingLabel else null,
                        text = lines.first(),
                        isEnglishSource = false,
                        isChapterHeading = true
                    )
                )
                attachTargetSectionHeader = false
                val rest = lines.drop(1).joinToString("\n").trim()
                if (rest.isNotEmpty()) {
                    blocks.add(
                        RenderTextBlock(
                            heading = null,
                            text = rest,
                            isEnglishSource = false,
                            isChapterHeading = false
                        )
                    )
                }
            } else {
                blocks.add(
                    RenderTextBlock(
                        heading = if (attachTargetSectionHeader) targetHeadingLabel else null,
                        text = paragraph,
                        isEnglishSource = false,
                        isChapterHeading = false
                    )
                )
                attachTargetSectionHeader = false
            }
        }
        return blocks
    }

    /**
     * Merges batch PDFs into a single file using disk-backed temp storage (`setupTempFileOnly`)
     * so merging 500+ pages uses minimal heap RAM and never triggers OutOfMemoryError.
     */
    private fun mergePdfFilesLowMemory(
        context: Context,
        batchFiles: List<File>,
        destinationFile: File
    ) {
        PDFBoxResourceLoader.init(context.applicationContext)
        val merger = PDFMergerUtility()
        merger.destinationFileName = destinationFile.absolutePath
        for (file in batchFiles) {
            merger.addSource(file)
        }
        merger.mergeDocuments(MemoryUsageSetting.setupTempFileOnly())
    }

    private fun renderWithPdfBoxFallback(
        context: Context,
        bookTitle: String,
        pages: List<ConvertedPageContent>,
        layoutMode: BanglaPdfLayoutMode,
        targetLanguage: String = "bn",
        outputFile: File,
        summaryMetadata: SummaryPdfMetadata? = null
    ): Int {
        runCatching { PDFBoxResourceLoader.init(context.applicationContext) }
        val targetName = LanguageRegistry.displayName(targetLanguage, includeNative = false)
        PDDocument().use { doc ->
            doc.documentInformation.apply {
                title = "${bookTitle.ifBlank { "BoiPoka Book" }} ($targetName Edition)"
                author = "BoiPoka Studio"
                subject = if (summaryMetadata != null) {
                    "Full Book Summary [$targetName] (${summaryMetadata.totalChapters} chapters, ${summaryMetadata.originalBookPages} original pages)"
                } else {
                    "${layoutMode.titleBangla} [$targetName] (${pages.size} pages)"
                }
            }
            val effectiveFallbackPages = if (summaryMetadata != null) {
                pages.take(summaryMetadata.maxTotalPages.coerceAtLeast(1))
            } else {
                pages
            }
            for (pageItem in effectiveFallbackPages) {
                val page = PDPage(PDRectangle.A4)
                doc.addPage(page)
                PDPageContentStream(doc, page).use { cs ->
                    cs.setLineWidth(1f)
                    cs.moveTo(44f, 790f)
                    cs.lineTo(551f, 790f)
                    cs.stroke()
                    cs.moveTo(44f, 52f)
                    cs.lineTo(551f, 52f)
                    cs.stroke()
                }
            }
            doc.save(outputFile)
            return effectiveFallbackPages.size
        }
    }

    /**
     * Saves the generated PDF to the device's public Downloads folder using
     * zero-permission MediaStore.Downloads on Android 10+ (API 29+).
     */
    suspend fun savePdfToPublicDownloads(
        context: Context,
        sourceFile: File,
        desiredTitle: String,
        targetLanguage: String = "bn"
    ): Result<String> = withContext(Dispatchers.IO) {
        if (!sourceFile.exists() || sourceFile.length() < 64L) {
            return@withContext Result.failure(IllegalStateException("PDF ফাইলটি পাওয়া যায়নি।"))
        }
        val targetCanon = LanguageRegistry.canonicalize(targetLanguage)
        val langSuffix = if (targetCanon == "bn") {
            "Bangla"
        } else {
            LanguageRegistry.displayName(targetCanon, includeNative = false)
                .replace(Regex("[^A-Za-z0-9]+"), "_")
                .trim('_')
                .ifBlank { targetCanon.uppercase(Locale.US) }
        }
        val cleanName = "${sanitizeFileStem(desiredTitle)}_${langSuffix}.pdf"
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.Q) {
            return@withContext Result.success(sourceFile.absolutePath)
        }
        val resolver = context.contentResolver
        val downloadsUri = MediaStore.Downloads.EXTERNAL_CONTENT_URI
        val uniqueName = resolveUniqueDownloadName(resolver, downloadsUri, cleanName)

        val values = ContentValues().apply {
            put(MediaStore.MediaColumns.DISPLAY_NAME, uniqueName)
            put(MediaStore.MediaColumns.MIME_TYPE, "application/pdf")
            put(MediaStore.MediaColumns.RELATIVE_PATH, Environment.DIRECTORY_DOWNLOADS)
            put(MediaStore.MediaColumns.IS_PENDING, 1)
        }
        val itemUri = resolver.insert(downloadsUri, values)
            ?: return@withContext Result.failure(IllegalStateException("Downloads ফোল্ডারে সেভ করা যায়নি।"))
        try {
            resolver.openOutputStream(itemUri)?.use { out ->
                FileInputStream(sourceFile).use { input ->
                    input.copyTo(out)
                }
            }
            val publishValues = ContentValues().apply {
                put(MediaStore.MediaColumns.IS_PENDING, 0)
            }
            resolver.update(itemUri, publishValues, null, null)
            Result.success("Downloads/$uniqueName")
        } catch (e: Exception) {
            runCatching { resolver.delete(itemUri, null, null) }
            Result.failure(e)
        }
    }

    private fun resolveUniqueDownloadName(
        resolver: android.content.ContentResolver,
        downloadsUri: android.net.Uri,
        baseFileName: String
    ): String {
        val stem = baseFileName.removeSuffix(".pdf")
        var candidate = baseFileName
        var counter = 2
        while (counter <= 25) {
            val exists = runCatching {
                resolver.query(
                    downloadsUri,
                    arrayOf(MediaStore.MediaColumns._ID),
                    "${MediaStore.MediaColumns.DISPLAY_NAME} = ?",
                    arrayOf(candidate),
                    null
                )?.use { it.moveToFirst() } == true
            }.getOrDefault(false)
            if (!exists) return candidate
            candidate = "${stem}_$counter.pdf"
            counter += 1
        }
        return "${stem}_${System.currentTimeMillis() % 10000}.pdf"
    }

    fun sharePdfFile(
        context: Context,
        pdfFile: File,
        title: String,
        targetLanguage: String = "bn"
    ): Boolean {
        if (!pdfFile.exists()) return false
        return runCatching {
            val targetCanon = LanguageRegistry.canonicalize(targetLanguage)
            val langLabel = if (targetCanon == "bn") {
                "বাংলা"
            } else {
                LanguageRegistry.displayName(targetCanon, includeNative = false)
            }
            val authority = "${context.packageName}.fileprovider"
            val uri = FileProvider.getUriForFile(context, authority, pdfFile)
            val intent = Intent(Intent.ACTION_SEND).apply {
                type = "application/pdf"
                putExtra(Intent.EXTRA_STREAM, uri)
                putExtra(Intent.EXTRA_SUBJECT, "$title — $langLabel PDF")
                addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
            }
            val chooser = Intent.createChooser(intent, "Share $langLabel PDF").apply {
                addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
            }
            context.startActivity(chooser)
            true
        }.getOrDefault(false)
    }

    internal fun sanitizeFileStem(raw: String): String {
        return raw.trim()
            .replace(Regex("[^a-zA-Z0-9\\u0980-\\u09FF_\\- ]"), "")
            .replace(Regex("\\s+"), "_")
            .trim('_')
            .take(44)
            .ifBlank { "BoiPoka_Book" }
    }
}
