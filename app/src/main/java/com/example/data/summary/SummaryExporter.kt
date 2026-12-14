package com.example.data.summary

import android.content.Context
import android.content.Intent
import androidx.core.content.FileProvider
import com.example.data.language.LanguageRegistry
import com.example.data.local.BookDao
import com.example.data.local.BookEntity
import com.example.data.pdf.ArticleAndTextImporter
import com.example.data.pdf.BanglaPdfGenerator
import com.example.data.pdf.BanglaPdfLayoutMode
import com.example.data.pdf.ConvertedPageContent
import com.example.data.pdf.SummaryPdfMetadata
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import java.io.File
import java.nio.charset.StandardCharsets
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale
import java.util.UUID

enum class SummaryExportFormat(
    val id: String,
    val label: String,
    val mimeType: String,
    val extension: String
) {
    TXT("txt", "Plain Text (.txt)", "text/plain", "txt"),
    MARKDOWN("md", "Markdown (.md)", "text/markdown", "md"),
    PRINTABLE_HTML("html", "Printable Web / HTML (.html)", "text/html", "html"),
    PDF("pdf", "Book PDF (.pdf)", "application/pdf", "pdf")
}

/**
 * Handles saving generated full-book summaries directly into BoiPoka's Bookshelf (as a native
 * readable EPUB book) and Android-safe UTF-8 / Printable HTML / Book PDF export via FileProvider.
 */
object SummaryExporter {

    private const val UTF8_BOM = "\uFEFF"

    suspend fun saveSummaryToBookshelf(
        context: Context,
        bookDao: BookDao,
        summaryState: FullBookSummaryUiState
    ): Result<BookEntity> = withContext(Dispatchers.IO) {
        if (summaryState.sections.isEmpty()) {
            return@withContext Result.failure(IllegalStateException("সেভ করার মতো কোনো অধ্যায় এখনো তৈরি হয়নি।"))
        }
        try {
            val langTag = summaryState.resolvedTargetLanguage
            val langShort = SummaryLanguageConfig.shortLanguageBadge(langTag)
            val title = "${summaryState.bookTitle.trim()} — সামারি ($langShort)"
            val author = buildString {
                if (summaryState.author.isNotBlank()) append(summaryState.author).append(" • ")
                append("BoiPoka Full Book Summary")
                summaryState.genre?.let { append(" • ").append(it.labelEn) }
            }
            val rawBody = buildString {
                summaryState.sections.forEachIndexed { idx, sec ->
                    if (idx > 0) append("\n\n")
                    append(sec.title.trim()).append(" (পৃষ্ঠা ${sec.startPage}–${sec.endPage})\n\n")
                    append(sec.story.trim())
                }
            }
            val booksDir = File(context.filesDir, "books").apply { mkdirs() }
            val imported = ArticleAndTextImporter.importFromText(
                context = context,
                title = title,
                author = author,
                rawText = rawBody,
                booksDir = booksDir
            ).getOrElse { return@withContext Result.failure(it) }

            val newBook = BookEntity(
                id = "summary_book_${UUID.randomUUID().toString().replace("-", "").take(14)}",
                title = title.take(120),
                author = author.take(120),
                localFilePath = imported.epubFile.absolutePath,
                totalPages = imported.pageCount.coerceAtLeast(1),
                currentPage = 0,
                shelfName = "AI Summaries",
                lastOpenedAtMillis = System.currentTimeMillis(),
                updatedAtMillis = System.currentTimeMillis(),
                pendingSync = true
            )
            bookDao.upsertBook(newBook)
            Result.success(newBook)
        } catch (e: Exception) {
            Result.failure(e)
        }
    }

    suspend fun exportSummaryFile(
        context: Context,
        summaryState: FullBookSummaryUiState,
        format: SummaryExportFormat
    ): Result<File> = withContext(Dispatchers.IO) {
        if (summaryState.sections.isEmpty()) {
            return@withContext Result.failure(IllegalStateException("এক্সপোর্ট করার মতো কোনো অধ্যায় তৈরি হয়নি।"))
        }
        try {
            val exportDir = File(context.filesDir, "exports").apply { mkdirs() }
            val safeStem = summaryState.bookTitle
                .replace(Regex("[^a-zA-Z0-9\\u0980-\\u09FF_\\- ]"), "")
                .trim()
                .replace(Regex("\\s+"), "_")
                .take(36)
                .ifBlank { "BoiPoka_Summary" }
            val langSlug = LanguageRegistry.canonicalize(summaryState.resolvedTargetLanguage)
                .lowercase(Locale.US)
                .replace(Regex("[^a-z0-9]"), "")
            val stamp = SimpleDateFormat("yyyyMMdd_HHmm", Locale.US).format(Date())

            if (format == SummaryExportFormat.PDF) {
                val pages = summaryState.sections.mapIndexed { idx, sec ->
                    ConvertedPageContent(
                        sourcePageNumberOneBased = idx + 1,
                        sourceText = "",
                        banglaText = "${sec.title}\n(মূল বই: পৃষ্ঠা ${sec.startPage}–${sec.endPage})\n\n${sec.story}",
                        engineBadge = summaryState.genre?.labelEn ?: "Full Book Summary"
                    )
                }
                val pdfRes = BanglaPdfGenerator.generateBanglaBookPdf(
                    context = context,
                    bookTitle = "${summaryState.bookTitle} (Summary)",
                    author = summaryState.author.ifBlank { "BoiPoka Full Book Summary" },
                    pages = pages,
                    layoutMode = BanglaPdfLayoutMode.CLEAN_BANGLA,
                    startPageOneBased = 1,
                    endPageOneBased = summaryState.sections.size,
                    engineSummaryLabel = "BoiPoka Full Book Summary Engine",
                    sourceLanguage = "auto",
                    targetLanguage = summaryState.resolvedTargetLanguage,
                    summaryMetadata = SummaryPdfMetadata(
                        totalChapters = summaryState.sections.size,
                        originalBookPages = summaryState.totalBookPages.coerceAtLeast(1),
                        editionLabel = summaryState.depthPreset.labelEn
                    )
                )
                return@withContext Result.success(pdfRes.outputFile)
            }

            val outFile = File(exportDir, "${safeStem}_summary_${langSlug}_$stamp.${format.extension}")
            val content = when (format) {
                SummaryExportFormat.TXT -> buildPlainText(summaryState)
                SummaryExportFormat.MARKDOWN -> buildMarkdown(summaryState)
                SummaryExportFormat.PRINTABLE_HTML -> buildPrintableHtml(summaryState)
                SummaryExportFormat.PDF -> error("Handled above")
            }
            outFile.writeBytes((UTF8_BOM + content).toByteArray(StandardCharsets.UTF_8))
            Result.success(outFile)
        } catch (e: Exception) {
            Result.failure(e)
        }
    }

    fun shareExportedFile(context: Context, file: File, format: SummaryExportFormat, bookTitle: String) {
        runCatching {
            val uri = FileProvider.getUriForFile(context, "${context.packageName}.fileprovider", file)
            val intent = Intent(Intent.ACTION_SEND).apply {
                type = format.mimeType
                putExtra(Intent.EXTRA_STREAM, uri)
                putExtra(Intent.EXTRA_SUBJECT, "$bookTitle — BoiPoka Full Book Summary")
                addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
            }
            val chooser = Intent.createChooser(intent, "Share or Save Summary (${format.label})").apply {
                addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
            }
            context.startActivity(chooser)
        }
    }

    internal fun buildPlainText(state: FullBookSummaryUiState): String = buildString {
        append(state.bookTitle).append("\n")
        if (state.author.isNotBlank()) append("By ").append(state.author).append("\n")
        state.genre?.let { append("Genre: ").append(it.labelEn).append(" | ") }
        append("Language: ").append(LanguageRegistry.displayName(state.resolvedTargetLanguage, includeNative = true)).append("\n")
        append("==================================================\n\n")
        state.sections.forEachIndexed { idx, sec ->
            if (idx > 0) append("\n\n--------------------------------------------------\n\n")
            append("${idx + 1}. ${sec.title} [Pages ${sec.startPage}–${sec.endPage}]\n\n")
            append(sec.story.trim())
        }
        append("\n")
    }

    internal fun buildMarkdown(state: FullBookSummaryUiState): String = buildString {
        append("# ").append(state.bookTitle).append("\n\n")
        if (state.author.isNotBlank()) append("**Author:** ").append(state.author).append("  \n")
        state.genre?.let { append("**Genre:** ").append(it.labelEn).append("  \n") }
        append("**Language:** ").append(LanguageRegistry.displayName(state.resolvedTargetLanguage, includeNative = true)).append("  \n")
        append("**Edition:** ").append(state.depthPreset.labelEn).append(" (~").append(state.targetPages).append(" pages)\n\n---\n\n")
        state.sections.forEachIndexed { idx, sec ->
            if (idx > 0) append("\n\n---\n\n")
            append("## ${idx + 1}. ${sec.title}\n")
            append("*Original Pages ${sec.startPage}–${sec.endPage}*\n\n")
            append(sec.story.trim())
        }
        append("\n")
    }

    internal fun buildPrintableHtml(state: FullBookSummaryUiState): String {
        val isRtl = SummaryLanguageConfig.isRtlLanguage(state.resolvedTargetLanguage)
        val dirAttr = if (isRtl) "rtl" else "ltr"
        val isIndic = SummaryLanguageConfig.isIndicScript(state.resolvedTargetLanguage)
        val lineHeight = if (isIndic) "1.9" else "1.75"
        fun esc(s: String): String = s
            .replace("&", "&amp;")
            .replace("<", "&lt;")
            .replace(">", "&gt;")
            .replace("\"", "&quot;")

        val bodyHtml = state.sections.mapIndexed { idx, sec ->
            val paras = sec.story.trim()
                .split(Regex("\\n{2,}|\\n"))
                .map { it.trim() }
                .filter { it.isNotBlank() }
                .joinToString("\n") { "<p>${esc(it)}</p>" }
            """
                <section class="chapter">
                  <div class="meta">Chapter ${idx + 1} • Original Pages ${sec.startPage}–${sec.endPage}</div>
                  <h2>${esc(sec.title)}</h2>
                  $paras
                </section>
            """.trimIndent()
        }.joinToString("\n<hr/>\n")

        return """
            <!DOCTYPE html>
            <html lang="${esc(state.resolvedTargetLanguage)}" dir="$dirAttr">
            <head>
              <meta charset="UTF-8" />
              <meta name="viewport" content="width=device-width, initial-scale=1.0" />
              <title>${esc(state.bookTitle)} — Summary</title>
              <style>
                body { font-family: 'Noto Sans Bengali', 'Hind Siliguri', Georgia, serif; max-width: 740px; margin: 32px auto; padding: 0 20px; line-height: $lineHeight; color: #1a202c; background: #faf9f5; font-size: 17px; }
                header { border-bottom: 2px solid #0ea5e9; padding-bottom: 16px; margin-bottom: 28px; }
                h1 { margin: 0 0 6px; font-size: 28px; color: #0f172a; }
                .sub { color: #475569; font-size: 14px; }
                .chapter { margin: 28px 0; }
                .meta { font-size: 12px; text-transform: uppercase; letter-spacing: 0.06em; color: #0284c7; font-weight: 700; }
                h2 { margin: 6px 0 14px; font-size: 21px; color: #0f172a; }
                p { margin: 0 0 14px; text-align: justify; }
                hr { border: none; border-top: 1px solid #cbd5e1; margin: 28px 0; }
                @media print { body { background: #fff; margin: 12mm; } }
              </style>
            </head>
            <body>
              <header>
                <h1>${esc(state.bookTitle)}</h1>
                <div class="sub">${esc(state.author)} • ${esc(state.genre?.labelEn ?: "Full Book Summary")} • BoiPoka Studio</div>
              </header>
              $bodyHtml
            </body>
            </html>
        """.trimIndent()
    }
}
